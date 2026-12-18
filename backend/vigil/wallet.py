"""Each account's money, history, notifications and connected AI agents, and the rules a payment has to pass.

The app only shows what this returns. It can't change a balance itself: it asks for a payment that was checked for fraud and
approved by its owner, both here, and the money moves in one database transaction or not at all.
The money isn't real. Every new account starts with the same sample balance and history (seed.py).
"""
from __future__ import annotations

import secrets
import time
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field, StringConstraints

from vigil import db, risk
from vigil.access import FOR_APP, Conn, bearer, limit
from vigil.config import RULES
from vigil.features import compute
from vigil.seed import CONTACTS, ME, NAMES, STARTER, START_POISHA, WORLD

router = APIRouter()
RULE = RULES["payments"]
_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")


# ---- Who is asking ----

@dataclass(frozen=True)
class Me:
    owner: str  # whose wallet: a phone number, or "demo:…" for the throwaway account of one debug build
    phone: str
    name_bn: str
    name_en: str
    demo: bool


def me(request: Request, c: Conn) -> Me:
    """The account this phone is logged in to. Proving who you are (people.py) is what starts and renews the login."""
    row = c.execute(
        "SELECT i.demo, i.token_hash, i.phone, p.name FROM installs i LEFT JOIN people p ON p.phone = i.phone "
        "WHERE i.token_hash = %s AND i.verified_at > now() - make_interval(hours => %s)", (bearer(request), RULES["identity"]["login_hours"])).fetchone()
    if row and row["demo"]:
        return Me(f"demo:{row['token_hash'][:32]}", ME, "ডেমো ইউজার", "Demo User", True)
    if not row or not row["name"]:
        raise HTTPException(403, {"reason": "log_in"})
    return Me(row["phone"], row["phone"], row["name"], row["name"], False)


Mine = Annotated[Me, Depends(me)]


# ---- The wallet ----

def ensure(c: db.Connection, owner: str, phone: str) -> None:
    """Opens the wallet with the sample data the first time it is needed."""
    if not c.execute("INSERT INTO wallets (owner, balance) VALUES (%s, %s) ON CONFLICT DO NOTHING", (owner, START_POISHA)).rowcount:
        return
    now = datetime.now(timezone.utc)
    for n, (days, kind, other, taka, note) in enumerate(reversed(STARTER), 1):
        bn, en = NAMES[other] if other != ME else ("আমার নম্বর", "My number")
        _entry(c, owner, f"TXN7K2M{n:02d}", kind, bn, en, phone if other == ME else other, taka * 100, note, now - timedelta(days=days))
    _notice(c, owner, "OmniPay-তে স্বাগতম", "Welcome to OmniPay", "এখন কথা বলেই ব্যাংকিং করুন, AI এজেন্টের সাথে।", "Bank by voice, with your AI agent.", now - timedelta(days=29), read=True)
    _notice(c, owner, "সিকিউরিটি টিপস", "Security tip", "OmniPay-র কেউ কখনো ফোনে বা মেসেজে আপনার PIN বা OTP চাইবে না। কাউকে বলবেন না।",
            "Nobody from OmniPay will ever call or message you for your PIN or OTP. Don't share them with anyone.", now - timedelta(days=2))
    _notice(c, owner, "টাকা পেয়েছেন", "Money received", "আব্বু আপনাকে ৳৩,০০০ পাঠিয়েছেন", "Abbu sent you ৳3,000", now - timedelta(hours=3))


def _entry(c, owner, ident, kind, bn, en, phone, amount, note, at=None) -> None:
    c.execute("INSERT INTO entries (owner, id, type, name_bn, name_en, phone, amount, note, created_at) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, coalesce(%s, now()))",
              (owner, ident, kind, bn, en, phone, amount, note, at))


def _notice(c, owner, title_bn, title_en, body_bn, body_en, at=None, read=False) -> None:
    c.execute("INSERT INTO notices (owner, title_bn, title_en, body_bn, body_en, created_at, read) VALUES (%s, %s, %s, %s, %s, coalesce(%s, now()), %s)",
              (owner, title_bn, title_en, body_bn, body_en, at, read))


def delete(c: db.Connection, owner: str) -> None:
    c.execute("DELETE FROM wallets WHERE owner = %s", (owner,))  # its entries and notices go with it. Connected agents stay


def _ms(column: str, name: str | None = None) -> str:
    return f"(extract(epoch FROM {column}) * 1000)::bigint AS {name or column}"


_ENTRY = f"id, type, name_bn, name_en, phone, amount, note, {_ms('created_at', 'timestamp')}"


def agent_requests(c: db.Connection, owner: str) -> list[dict]:
    """What AI agents are waiting for the owner to approve (agents.py). The app polls this, so it stays one cheap query."""
    rows = c.execute(
        f"SELECT id::text, kind, agent, {_ms('created_at')}, {_ms('expires_at')}, code, scopes, amount_poisha, receiver, note, receiver_name, risk "
        "FROM agent_requests WHERE owner = %s AND status = 'pending' AND expires_at > now() ORDER BY created_at", (owner,)).fetchall()
    return [{**r, "strong": r["amount_poisha"] is not None and needs_strong(r["amount_poisha"])} for r in rows]


def snapshot(c: db.Connection, my: Me) -> dict:
    """Everything the app shows about the account, in one answer."""
    ensure(c, my.owner, my.phone)

    def rows(sql: str) -> list[dict]:
        return c.execute(sql, (my.owner,)).fetchall()
    return {
        "account": {"name_bn": my.name_bn, "name_en": my.name_en, "phone": my.phone, "balance": rows("SELECT balance FROM wallets WHERE owner = %s")[0]["balance"]},
        "transactions": rows(f"SELECT {_ENTRY} FROM entries WHERE owner = %s ORDER BY created_at DESC, id LIMIT 300"),
        "notices": rows("SELECT id, title_bn, title_en, body_bn, body_en, read, (extract(epoch FROM created_at) * 1000)::bigint AS timestamp FROM notices WHERE owner = %s ORDER BY created_at DESC, id DESC LIMIT 100"),
        # A real account's contacts are the phone's own. POST /v1/people/lookup says which of them have OmniPay.
        "contacts": [{"id": f"c{n}", "name_bn": NAMES[p][0], "name_en": NAMES[p][1], "phone": p} for n, p in enumerate(CONTACTS, 1)] if my.demo else [],
        "agents": rows(f"SELECT id::text, name, scopes, {_ms('created_at')}, {_ms('last_used_at')} FROM agent_links "
                       "WHERE owner = %s AND revoked_at IS NULL ORDER BY created_at"),
        "agent_requests": agent_requests(c, my.owner),
    }


# ---- Paying ----

def needs_strong(amount_poisha: int) -> bool:
    """A face can be fooled more easily than a PIN or a finger, so it isn't enough for a large payment."""
    return amount_poisha >= RULE["strong_taka"] * 100


def on_omnipay(c: db.Connection, my: Me, phone: str) -> bool:
    """Money can only be sent to an OmniPay account. The demo account lives among the sample people instead."""
    if my.demo:
        return phone in WORLD
    return bool(c.execute("SELECT 1 FROM people WHERE phone = %s", (phone,)).fetchone())


def assess(c: db.Connection, model: risk.Model, my: Me, receiver: str, amount_poisha: int, kind: str, device_id: str) -> dict:
    """Judges a payment before it happens and keeps the check. Nothing here changes anyone's record. A payment needs the id this returns."""
    features = compute(db.history(c, my.phone, receiver), now=time.time(), amount=amount_poisha / 100, receiver=receiver, kind=kind, device=device_id)
    # A new account starts with sample payments that only its own history knows about. Don't deny what the owner can see there.
    if c.execute("SELECT 1 FROM entries WHERE owner = %s AND phone = %s AND type IN ('sent', 'payment') LIMIT 1", (my.owner, receiver)).fetchone():
        features["new_receiver"] = 0.0
    result = risk.assess(db.record(c, my.phone), db.record(c, receiver), features, model)
    ident = db.save_assessment(c, {"owner": my.owner, "sender": my.phone, "receiver": receiver, "amount_poisha": amount_poisha, "kind": kind, "device_id": device_id,
                                   "level": result["level"], "score": result["score"], "reasons": [r["code"] for r in result["reasons"]], "features": features})
    return {"assessment_id": ident, "strong": needs_strong(amount_poisha), **{k: result[k] for k in ("level", "reasons", "message")}}


def refusal(c: db.Connection, my: Me, kind: str, other: str, amount: int, level: str) -> str | None:
    """The rules every payment must pass, whoever asks for it. None if it may go ahead."""
    if level == "blocked" or "frozen" in (db.record(c, my.phone)["status"], db.record(c, other)["status"]):
        return "blocked"
    if kind == "send" and not on_omnipay(c, my, other):
        return "not_omnipay"
    if kind == "recharge" and not RULE["recharge_min_taka"] * 100 <= amount <= RULE["recharge_max_taka"] * 100:
        return "recharge_limit"
    if amount > RULE["max_taka"] * 100:
        return "limit"
    if kind != "recharge" and other == my.phone:
        return "self"
    return None


def money(poisha: int) -> tuple[str, str]:
    """Bangla and English, grouped the Bangladeshi way: ৳12,34,567.50."""
    whole, rest = divmod(poisha, 100)
    head, tail = str(whole)[:-3], str(whole)[-3:]
    while len(head) > 2:
        head, tail = head[:-2], f"{head[-2:]},{tail}"
    text = "৳" + (f"{head},{tail}" if head else tail) + (f".{rest:02d}" if rest else "")
    return text.translate(_BN), text


def _ke(name: str) -> str:
    """The Bangla object suffix: রহিমকে, but ০১৭…-কে."""
    name = name.translate(_BN)
    return f"{name}কে" if "ঁ" <= name[-1:] <= "য়" else f"{name}-কে"


Name = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=80)]


class Payment(BaseModel):
    assessment_id: UUID
    name_bn: Name  # what the payer calls the receiver, for their own history
    name_en: Name
    note: str | None = Field(None, max_length=200)
    accepted_risk: bool = False  # the user said yes again after a danger warning


def _new_id() -> str:
    return "TXN" + "".join(secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(7))


def _no(reason: str, **more) -> HTTPException:
    return HTTPException(409, {"reason": reason, **more})


def _paid(c: db.Connection, my: Me, ident: str) -> dict:
    return {"transaction": c.execute(f"SELECT {_ENTRY} FROM entries WHERE owner = %s AND id = %s", (my.owner, ident)).fetchone(), **snapshot(c, my)}


@router.post("/v1/payments", dependencies=FOR_APP, status_code=201)
def pay(p: Payment, request: Request, c: Conn, my: Mine):
    """Moves the money of one assessment, once. Repeating the call returns the same payment, so a lost answer is safe to retry."""
    limit(request, "pay", most=30)
    return transfer(c, my, p.assessment_id, p.name_bn, p.name_en, p.note, p.accepted_risk)


def transfer(c: db.Connection, my: Me, assessment_id: UUID | str, name_bn: str, name_en: str, note: str | None = None,
             accepted_risk: bool = False, agent: str | None = None) -> dict:
    """The one way money moves, for the app's own payments and for those an AI agent asked for (agents.py). Raises 409 with the reason."""
    a = c.execute(
        "SELECT *, created_at > now() - interval '5 minutes' AS fresh, coalesce(approved_at > now() - interval '2 minutes', false) AS approved "
        "FROM assessments WHERE id = %s AND owner = %s FOR UPDATE", (assessment_id, my.owner)).fetchone()  # the lock makes two taps wait in line
    if not a:
        raise HTTPException(404, {"reason": "no_assessment"})
    if done := c.execute("SELECT id FROM transactions WHERE assessment_id = %s", (a["id"],)).fetchone():
        return _paid(c, my, done["id"])

    amount, kind, other = a["amount_poisha"], a["kind"], a["receiver"]
    if not a["fresh"]:
        raise _no("expired")
    if why := refusal(c, my, kind, other, amount, a["level"]):
        raise _no(why)
    if a["level"] == "danger" and not accepted_risk:
        raise _no("risk")
    if not my.demo and not a["approved"]:
        raise _no("not_approved")

    # Another OmniPay user gets the money. The demo account's money never reaches a real account.
    payee = None if my.demo or kind == "recharge" else c.execute("SELECT phone FROM people WHERE phone = %s", (other,)).fetchone()
    owners = {my.owner: my.phone, **({other: other} if payee else {})}
    for owner in sorted(owners):  # always the same order, so two people paying each other can't block one another
        ensure(c, owner, owners[owner])
    c.execute("SELECT 1 FROM wallets WHERE owner = ANY(%s) ORDER BY owner FOR UPDATE", (list(owners),))
    if not c.execute("UPDATE wallets SET balance = balance - %s WHERE owner = %s AND balance >= %s", (amount, my.owner, amount)).rowcount:
        raise _no("balance")

    for phone in sorted({my.phone, other}):
        db.ensure_account(c, phone)
    c.execute("INSERT INTO devices (phone, device_id) VALUES (%s, %s) ON CONFLICT DO NOTHING", (my.phone, a["device_id"]))
    while not c.execute(  # the fraud record, which every later check looks at
            "INSERT INTO transactions (id, sender, receiver, amount_poisha, kind, assessment_id) VALUES (%s, %s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
            (ident := _new_id(), my.phone, other, amount, kind, a["id"])).rowcount:
        pass

    bn, en = money(amount)
    by_bn, by_en = (f"{agent}-এর অনুরোধে ", f", asked by {agent}") if agent else ("", "")
    _entry(c, my.owner, ident, {"send": "sent"}.get(kind, kind), name_bn, name_en, other, amount, note)
    if kind == "recharge":
        _notice(c, my.owner, "রিচার্জ সফল", "Recharge successful", f"{by_bn}{other.translate(_BN)} নম্বরে {bn} রিচার্জ হয়েছে", f"{en} recharged to {other}{by_en}")
    elif kind == "payment":
        _notice(c, my.owner, "পেমেন্ট সফল", "Payment successful", f"{_ke(name_bn)} {bn} পেমেন্ট করা হয়েছে", f"{en} paid to {name_en}")
    else:
        _notice(c, my.owner, "টাকা পাঠানো হয়েছে", "Money sent", f"{by_bn}{_ke(name_bn)} {bn} পাঠানো হয়েছে", f"{en} sent to {name_en}{by_en}")
    if payee:
        c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (amount, other))
        _entry(c, other, ident, "received", my.name_bn, my.name_en, my.phone, amount, note)
        _notice(c, other, "টাকা পেয়েছেন", "Money received", f"{my.name_bn} আপনাকে {bn} পাঠিয়েছেন", f"{my.name_en} sent you {en}")
        from vigil import push  # here, because push uses this module too
        push.money_received(other, f"{my.name_bn} আপনাকে {bn} পাঠিয়েছেন", f"{my.name_en} sent you {en}")
    return _paid(c, my, ident)


# ---- The rest of the account ----

class Read(BaseModel):
    ids: list[int] | None = Field(None, max_length=200)  # none means all


class NewName(BaseModel):
    name: Annotated[str, StringConstraints(strip_whitespace=True, min_length=2, max_length=48)]


@router.get("/v1/me", dependencies=FOR_APP)
def overview(c: Conn, my: Mine):
    return snapshot(c, my)


@router.post("/v1/me/notices/read", dependencies=FOR_APP)
def mark_read(r: Read, c: Conn, my: Mine):
    c.execute("UPDATE notices SET read = true WHERE owner = %s AND NOT read AND (%s::bigint[] IS NULL OR id = ANY(%s::bigint[]))", (my.owner, r.ids, r.ids))
    return snapshot(c, my)


@router.put("/v1/me/name", dependencies=FOR_APP)
def rename(n: NewName, request: Request, c: Conn, my: Mine):
    if my.demo:
        raise HTTPException(409, {"reason": "demo"})
    c.execute("UPDATE people SET name = %s WHERE phone = %s", (n.name, my.phone))
    return snapshot(c, me(request, c))


@router.post("/v1/me/reset", dependencies=FOR_APP)
def start_over(request: Request, c: Conn, my: Mine):
    """Back to the sample balance and history. Fraud records stay."""
    limit(request, "reset", most=20, seconds=3600)
    delete(c, my.owner)
    return snapshot(c, my)


@router.post("/v1/me/logout", dependencies=FOR_APP)
def log_out(request: Request, c: Conn):
    """The token stops opening the account until its owner proves themselves again. The phone's fingerprint key stays for that."""
    c.execute("UPDATE installs SET verified_at = NULL, demo = false WHERE token_hash = %s", (bearer(request),))
    return {"ok": True}


@router.post("/v1/demo", dependencies=FOR_APP, status_code=201)
def open_demo(request: Request, c: Conn):
    """For debug builds: an account without an NID or a PIN. It belongs to this install alone and can't pay a real account."""
    limit(request, "demo", most=20, seconds=3600)
    c.execute("DELETE FROM wallets WHERE owner LIKE 'demo:%' AND created_at < now() - interval '30 days'")
    c.execute("UPDATE installs SET demo = true, phone = NULL, finger_key = NULL, verified_at = now() WHERE token_hash = %s", (bearer(request),))
    return snapshot(c, me(request, c))

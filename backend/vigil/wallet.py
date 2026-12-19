"""Each account's money, history, notifications and connected AI agents, and the rules a payment has to pass.

The app only shows what this returns. It can't change a balance itself: it asks for a payment that was checked for fraud and
approved by its owner, both here, and the money moves in one database transaction or not at all.
The money isn't real. Every new account starts with the same sample balance and history (seed.py).

Money sent to a number without OmniPay is held here until that number signs up, and goes back to the sender if it doesn't
within a week (thresholds.yaml). Requests for money are in asks.py, bills in bills.py.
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
RULE, HELD = RULES["payments"], RULES["held"]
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
    notice(c, owner, "OmniPay-তে স্বাগতম", "Welcome to OmniPay", "এখন কথা বলেই ব্যাংকিং করুন, AI এজেন্টের সাথে।", "Bank by voice, with your AI agent.", now - timedelta(days=29), read=True)
    notice(c, owner, "সিকিউরিটি টিপস", "Security tip", "OmniPay-র কেউ কখনো ফোনে বা মেসেজে আপনার PIN বা OTP চাইবে না। কাউকে বলবেন না।",
            "Nobody from OmniPay will ever call or message you for your PIN or OTP. Don't share them with anyone.", now - timedelta(days=2))
    notice(c, owner, "টাকা পেয়েছেন", "Money received", "আব্বু আপনাকে ৳৩,০০০ পাঠিয়েছেন", "Abbu sent you ৳3,000", now - timedelta(hours=3))
    if owner.startswith("demo:"):
        from vigil import asks, schedules  # here, because they use this module too
        asks.sample(c, owner)
        schedules.sample(c, owner)


def _entry(c, owner, ident, kind, bn, en, phone, amount, note, at=None, status="done") -> None:
    c.execute("INSERT INTO entries (owner, id, type, name_bn, name_en, phone, amount, note, created_at, status) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, coalesce(%s, now()), %s)",
              (owner, ident, kind, bn, en, phone, amount, note, at, status))


def notice(c, owner, title_bn, title_en, body_bn, body_en, at=None, read=False) -> None:
    c.execute("INSERT INTO notices (owner, title_bn, title_en, body_bn, body_en, created_at, read) VALUES (%s, %s, %s, %s, %s, coalesce(%s, now()), %s)",
              (owner, title_bn, title_en, body_bn, body_en, at, read))


def delete(c: db.Connection, owner: str) -> None:
    from vigil import asks
    c.execute("DELETE FROM wallets WHERE owner = %s", (owner,))  # its entries and notices go with it. Connected agents stay
    c.execute("UPDATE held SET status = 'returned', settled_at = now() WHERE owner = %s AND status = 'held'", (owner,))  # the balance starts again anyway
    asks.forget(c, owner)
    for table in ("favourites", "schedules", "rewards", "orders", "bank_links", "loans", "savings"):  # a fresh start earns the cashback again, and a fresh bank
        c.execute(f"DELETE FROM {table} WHERE owner = %s", (owner,))


def _ms(column: str, name: str | None = None) -> str:
    return f"(extract(epoch FROM {column}) * 1000)::bigint AS {name or column}"


_ENTRY = (f"id, type, name_bn, name_en, phone, amount, note, status, {_ms('created_at', 'timestamp')}, "
          "(SELECT (extract(epoch FROM h.expires_at) * 1000)::bigint FROM held h WHERE h.id = entries.id AND h.owner = entries.owner AND entries.status = 'held') AS held_until")


def agent_requests(c: db.Connection, owner: str) -> list[dict]:
    """What AI agents are waiting for the owner to approve (agents.py). The app polls this, so it stays one cheap query."""
    rows = c.execute(
        f"SELECT id::text, kind, agent, {_ms('created_at')}, {_ms('expires_at')}, code, scopes, amount_poisha, receiver, note, receiver_name, risk "
        "FROM agent_requests WHERE owner = %s AND status = 'pending' AND expires_at > now() ORDER BY created_at", (owner,)).fetchall()
    return [{**r, "strong": r["amount_poisha"] is not None and needs_strong(r["amount_poisha"])} for r in rows]


def snapshot(c: db.Connection, my: Me) -> dict:
    """Everything the app shows about the account, in one answer."""
    from vigil import asks, banking, bills, credit, favourites, limits, offers, savings, schedules, store
    ensure(c, my.owner, my.phone)
    give_back(c, my.owner)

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
        "money_requests": asks.listed(c, my.owner),
        "bill_accounts": bills.accounts(c, my.owner),
        "favourites": favourites.listed(c, my),
        "schedules": schedules.listed(c, my.owner),
        "limits": limits.listed(c, my.owner),
        "offers": offers.listed(c, my.owner),
        "orders": store.listed(c, my.owner),
        "bank": banking.shown(c, my.owner),
        "loans": credit.listed(c, my.owner),
        "savings": savings.listed(c, my.owner),
    }


# ---- Paying ----

# Money between the wallet and the owner's own Kadam Bank account, loan or savings. Those that bring money in are INCOMING.
OWN_BANK = ("add_money", "bank", "loan", "loan_repay", "savings", "savings_out")
INCOMING = ("add_money", "loan", "savings_out")


def needs_strong(amount_poisha: int) -> bool:
    """A face can be fooled more easily than a PIN or a finger, so it isn't enough for a large payment."""
    return amount_poisha >= RULE["strong_taka"] * 100


def on_omnipay(c: db.Connection, my: Me, phone: str) -> bool:
    """Whether the number has an OmniPay account, which can be paid at once and asked for money. The demo account lives among the sample people instead."""
    if my.demo:
        return phone in WORLD
    return bool(c.execute("SELECT 1 FROM people WHERE phone = %s", (phone,)).fetchone())


def assess(c: db.Connection, model: risk.Model, my: Me, receiver: str, amount_poisha: int, kind: str, device_id: str, ref: str | None = None) -> dict:
    """Judges a payment before it happens and keeps the check. Nothing here changes anyone's record. A payment needs the id this returns.
    [ref] is what it settles: a request for money or a bill. "held" says the receiver has no OmniPay account yet, so the money would wait."""
    if kind in OWN_BANK:  # between the owner's own wallet and their bank: nobody else to be tricked into paying
        features, result = {}, {"level": "safe", "score": 0.0, "reasons": [], "message": risk.speech("safe", [])}
    else:
        features = compute(db.history(c, my.phone, receiver), now=time.time(), amount=amount_poisha / 100, receiver=receiver,
                           kind="payment" if kind in ("bill", "purchase", "donation", "cash_out") else kind, device=device_id)  # to the model, these are payments to a company
        # A new account starts with sample payments that only its own history knows about. Don't deny what the owner can see there.
        if c.execute("SELECT 1 FROM entries WHERE owner = %s AND phone = %s AND type IN ('sent', 'payment', 'cash_out') LIMIT 1", (my.owner, receiver)).fetchone():
            features["new_receiver"] = 0.0
        # A biller, seller, charity or agent has been checked to be one of OmniPay's own by now (main.assess): paying one for the
        # first time is no sign of a scam, so it isn't said to be.
        if kind in ("bill", "purchase", "donation", "cash_out"):
            features["new_receiver"] = 0.0
        result = risk.assess(db.record(c, my.phone), db.record(c, receiver), features, model)
    ident = db.save_assessment(c, {"owner": my.owner, "sender": my.phone, "receiver": receiver, "amount_poisha": amount_poisha, "kind": kind, "device_id": device_id,
                                   "level": result["level"], "score": result["score"], "reasons": [r["code"] for r in result["reasons"]], "features": features, "ref": ref})
    held = kind == "send" and not on_omnipay(c, my, receiver)
    from vigil import banking
    return {"assessment_id": ident, "strong": needs_strong(amount_poisha), "held": held, **({"held_days": HELD["days"]} if held else {}),
            **({"fee_poisha": banking.fee(amount_poisha)} if kind == "cash_out" else {}),
            **{k: result[k] for k in ("level", "reasons", "message")}}


def refusal(c: db.Connection, my: Me, kind: str, other: str, amount: int, level: str) -> str | None:
    """The rules every payment must pass, whoever asks for it. None if it may go ahead."""
    if level == "blocked" or "frozen" in (db.record(c, my.phone)["status"], db.record(c, other)["status"]):
        return "blocked"
    if why := size_refusal(kind, amount):
        return why
    if kind != "recharge" and other == my.phone:
        return "self"
    from vigil import limits
    return limits.refusal(c, my.owner, kind, amount)


def size_refusal(kind: str, amount: int) -> str | None:
    """Too big or too small for one payment of this kind. Checked when the payment is assessed and again when it is made."""
    if kind == "recharge" and not RULE["recharge_min_taka"] * 100 <= amount <= RULE["recharge_max_taka"] * 100:
        return "recharge_limit"
    # The owner's own savings come back whole, and a loan can be paid off whole even when it came to more than one payment may be.
    if amount > RULE["max_taka"] * 100 and kind not in ("savings_out", "loan_repay"):
        return "limit"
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
    """The one way money moves, for the app's own payments and for those an AI agent asked for (agents.py). Raises 409 with the reason.
    Money sent to a number without OmniPay waits for it (see give_back and claim). AI agents may only pay OmniPay accounts."""
    from vigil import asks, banking, bills, credit, offers, push, savings, schedules, store  # here, because they use this module too
    a = c.execute(
        "SELECT *, created_at > now() - interval '5 minutes' AS fresh, coalesce(approved_at > now() - interval '2 minutes', false) AS approved "
        "FROM assessments WHERE id = %s AND owner = %s FOR UPDATE", (assessment_id, my.owner)).fetchone()  # the lock makes two taps wait in line
    if not a:
        raise HTTPException(404, {"reason": "no_assessment"})
    if a["paid_id"]:
        return _paid(c, my, a["paid_id"])
    if done := c.execute("SELECT id FROM transactions WHERE assessment_id = %s", (a["id"],)).fetchone():  # paid before paid_id was kept
        return _paid(c, my, done["id"])

    amount, kind, other, ref = a["amount_poisha"], a["kind"], a["receiver"], a["ref"]
    if not a["fresh"]:
        raise _no("expired")
    # One payment at a time for each payer, until this one commits, so payments made at the same moment can't each pass the day's limit.
    c.execute("SELECT pg_advisory_xact_lock(hashtextextended(%s, 0))", (f"pay:{my.owner}",))
    if why := refusal(c, my, kind, other, amount, a["level"]):
        raise _no(why)
    if a["level"] == "danger" and not accepted_risk:
        raise _no("risk")
    if not my.demo and not a["approved"]:
        raise _no("not_approved")
    held = kind == "send" and not on_omnipay(c, my, other)
    if held and agent:
        raise _no("not_omnipay")
    if held and c.execute("SELECT count(*) n FROM held WHERE owner = %s AND status = 'held'", (my.owner,)).fetchone()["n"] >= HELD["per_sender"]:
        raise _no("too_many_held")
    if kind == "bill" and not (ref or "").startswith("bill:"):
        raise _no("bill_changed")
    if kind == "purchase" and not (ref or "").startswith("order:"):
        raise _no("order_changed")
    charity = store.CHARITY_BY_PHONE.get(other) if kind == "donation" else None
    if kind == "donation" and not charity:
        raise _no("not_charity")
    if (ref or "").startswith("request:"):
        asks.settle(c, my, ref)
    if (ref or "").startswith("schedule:"):
        schedules.settle(c, my.owner, ref)
    bill = bills.settle(c, my.owner, ref) if kind == "bill" else None
    if bill:  # the company's own name, and the account it was for
        name_bn, name_en, note = bill[0].name_bn, bill[0].name_en, bill[1]
    order = store.settle(c, my.owner, ref) if kind == "purchase" else None
    if order:  # the seller's own name, and the order's code
        name_bn, name_en, note = order["seller_bn"], order["seller_en"], order["code"]
    if charity:
        name_bn, name_en = charity.name_bn, charity.name_en
    if kind in OWN_BANK and other != banking.BANK.phone:
        raise _no("bank_changed")
    if kind in ("add_money", "bank"):
        if not (ref or "").startswith("bank:"):
            raise _no("bank_changed")
        name_bn, name_en = banking.BANK.name_bn, banking.BANK.name_en
        note = banking.note(c, my.owner, ref.split(":", 1)[1])
    agent_shop = banking.AGENT_BY_PHONE.get(other) if kind == "cash_out" else None
    if kind == "cash_out" and not agent_shop:
        raise _no("not_agent")
    if agent_shop:
        name_bn, name_en = agent_shop.name_bn, agent_shop.name_en
    charge = banking.fee(amount) if agent_shop else 0
    incoming = kind in INCOMING  # money from the owner's own bank account, a loan or savings
    plan_news = None
    if kind in ("loan", "loan_repay", "savings", "savings_out"):  # the loan or plan changes in the same transaction as the money
        if not (ref or "").startswith(("loan:", "savings:")):
            raise _no("loan_changed" if kind.startswith("loan") else "savings_changed")
        ident = _new_id()
        note, plan_news = credit.settle(c, my, kind, ref, amount, ident) if kind.startswith("loan") else savings.settle(c, my, kind, ref, amount)
        name_bn, name_en = banking.BANK.name_bn, banking.BANK.name_en

    # Another OmniPay user gets the money. The demo account's money never reaches a real account.
    payee = not my.demo and not held and kind in ("send", "payment") and on_omnipay(c, my, other)
    owners = {my.owner: my.phone, **({other: other} if payee else {})}
    for owner in sorted(owners):  # always the same order, so two people paying each other can't block one another
        ensure(c, owner, owners[owner])
    c.execute("SELECT 1 FROM wallets WHERE owner = ANY(%s) ORDER BY owner FOR UPDATE", (list(owners),))
    if incoming:
        if kind == "add_money":
            banking.take(c, my.owner, amount)
        c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (amount, my.owner))
    elif not c.execute("UPDATE wallets SET balance = balance - %s WHERE owner = %s AND balance >= %s", (amount + charge, my.owner, amount + charge)).rowcount:
        raise _no("balance")
    if kind == "bank":
        banking.give(c, my.owner, amount)

    if not plan_news:
        ident = _new_id()
    if my.demo:  # the demo account's play money stays out of the fraud record, which real numbers are judged by
        while c.execute("SELECT 1 FROM entries WHERE owner = %s AND id = %s", (my.owner, ident)).fetchone():
            if plan_news:
                raise _no("try_again")
            ident = _new_id()
    else:
        for phone in sorted({my.phone, other}):
            db.ensure_account(c, phone)
        c.execute("INSERT INTO devices (phone, device_id) VALUES (%s, %s) ON CONFLICT DO NOTHING", (my.phone, a["device_id"]))
    while not my.demo and not c.execute(  # the fraud record, which every later check looks at
            "INSERT INTO transactions (id, sender, receiver, amount_poisha, kind, assessment_id) VALUES (%s, %s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
            (ident, *((other, my.phone) if incoming else (my.phone, other)), amount, kind, a["id"])).rowcount:
        if plan_news:  # the loan already knows this id. A clash is one in a billion: say so rather than leave it pointing at nothing
            raise _no("try_again")
        ident = _new_id()

    bn, en = money(amount)
    number = other.translate(_BN)
    by_bn, by_en = (f"{agent}-এর অনুরোধে ", f", asked by {agent}") if agent else ("", "")
    _entry(c, my.owner, ident, {"send": "sent"}.get(kind, kind), name_bn, name_en, other, amount, note, status="held" if held else "done")
    if charge:  # the agent's fee, as its own line, so the cash and the charge are both plain to see
        _entry(c, my.owner, f"{ident}F", "fee", "ক্যাশ আউট চার্জ", "Cash out charge", other, charge, None, at=datetime.now(timezone.utc))
    if plan_news:
        notice(c, my.owner, *plan_news)
    elif kind == "add_money":
        notice(c, my.owner, "অ্যাড মানি সফল", "Money added", f"{name_bn}, {banking.source_name(c, my.owner, ref.split(':', 1)[1])[0]} থেকে {bn} আপনার OmniPay-তে এসেছে",
               f"{en} added from {name_en}, {banking.source_name(c, my.owner, ref.split(':', 1)[1])[1]}")
    elif kind == "bank":
        notice(c, my.owner, "ব্যাংকে পাঠানো হয়েছে", "Sent to your bank", f"{name_bn}, {banking.source_name(c, my.owner, 'account')[0]}-এ {bn} পাঠানো হয়েছে",
               f"{en} sent to {name_en}, {banking.source_name(c, my.owner, 'account')[1]}")
    elif agent_shop:
        cbn, cen = money(charge)
        tbn, ten = money(amount + charge)
        notice(c, my.owner, "ক্যাশ আউট সফল", "Cash out successful",
               f"{name_bn} ({agent_shop.area_bn}) থেকে {bn} নগদ নিন। চার্জ {cbn}, মোট কাটা হয়েছে {tbn}।",
               f"Collect {en} in cash from {name_en}, {agent_shop.area_en}. Charge {cen}, {ten} in all.")
    elif kind == "recharge":
        notice(c, my.owner, "রিচার্জ সফল", "Recharge successful", f"{by_bn}{number} নম্বরে {bn} রিচার্জ হয়েছে", f"{en} recharged to {other}{by_en}")
    elif kind == "payment":
        notice(c, my.owner, "পেমেন্ট সফল", "Payment successful", f"{_ke(name_bn)} {bn} পেমেন্ট করা হয়েছে", f"{en} paid to {name_en}")
    elif bill:
        month_bn, month_en = bills.month_name(bill[2])
        notice(c, my.owner, "বিল দেওয়া হয়েছে", "Bill paid", f"{name_bn}-এর {month_bn} মাসের বিল {bn} দেওয়া হয়েছে", f"{en} paid to {name_en} for {month_en}")
        bills.paid(c, my.owner, ref, ident)
    elif order:
        notice(c, my.owner, "কেনা হয়েছে", "Purchase complete", f"{order['seller_bn']}: {order['detail_bn']}। {bn}। কোড: {order['code']}",
               f"{order['seller_en']}: {order['detail_en']}. {en}. Code: {order['code']}")
        store.paid(c, order, ident)
    elif charity:
        notice(c, my.owner, "দানের জন্য ধন্যবাদ", "Thank you for your donation", f"{name_bn}-এ {bn} দান করেছেন। রসিদ নম্বর {ident}।",
               f"You gave {en} to {name_en}. Receipt number {ident}.")
    elif held:
        days = HELD["days"]
        notice(c, my.owner, "টাকা অপেক্ষায় আছে", "Money waiting", f"{_ke(name_bn)} {bn} পাঠানো হয়েছে। {number} নম্বরে এখনো OmniPay নেই। "
               f"{str(days).translate(_BN)} দিনের মধ্যে খুললে টাকাটা পাবেন, না খুললে আপনার কাছে ফিরে আসবে।",
               f"{en} sent to {name_en}. {other} has no OmniPay account yet: they get it if they join within {days} days, or it comes back to you.")
        c.execute("INSERT INTO held (id, owner, sender, sender_bn, sender_en, receiver, amount, note, claimable, expires_at) "
                  "VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, now() + make_interval(days => %s))",
                  (ident, my.owner, my.phone, my.name_bn, my.name_en, other, amount, note, not my.demo, days))
    else:
        notice(c, my.owner, "টাকা পাঠানো হয়েছে", "Money sent", f"{by_bn}{_ke(name_bn)} {bn} পাঠানো হয়েছে", f"{en} sent to {name_en}{by_en}")
    if payee:
        c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (amount, other))
        _entry(c, other, ident, "received", my.name_bn, my.name_en, my.phone, amount, note)
        notice(c, other, "টাকা পেয়েছেন", "Money received", f"{my.name_bn} আপনাকে {bn} পাঠিয়েছেন", f"{my.name_en} sent you {en}")
        push.money_received(other, f"{my.name_bn} আপনাকে {bn} পাঠিয়েছেন", f"{my.name_en} sent you {en}")
    if (ref or "").startswith("request:"):
        asks.paid(c, ref, ident)
    offers.reward(c, my.owner, kind, other, amount, ident)
    c.execute("UPDATE assessments SET paid_id = %s WHERE id = %s", (ident, a["id"]))
    return _paid(c, my, ident)


def give_back(c: db.Connection, owner: str) -> None:
    """Money a number didn't sign up for in time goes back to its sender. Done when the sender next looks, which is the first time it matters."""
    rows = c.execute("UPDATE held SET status = 'returned', settled_at = now() WHERE owner = %s AND status = 'held' AND expires_at <= now() "
                     "RETURNING id, receiver, amount", (owner,)).fetchall()
    for r in rows:
        bn, en = money(r["amount"])
        days = HELD["days"]
        c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (r["amount"], owner))
        c.execute("UPDATE entries SET status = 'returned' WHERE owner = %s AND id = %s", (owner, r["id"]))
        notice(c, owner, "টাকা ফেরত এসেছে", "Money returned",
               f"{r['receiver'].translate(_BN)} নম্বরে {str(days).translate(_BN)} দিনে OmniPay খোলা হয়নি, তাই {bn} আপনার কাছে ফিরে এসেছে",
               f"{r['receiver']} didn't join OmniPay within {days} days, so {en} came back to you")


def claim(c: db.Connection, phone: str) -> None:
    """A number just signed up: money that was waiting for it is now its own, and each sender is told."""
    from vigil import push
    rows = c.execute("UPDATE held SET status = 'claimed', settled_at = now() WHERE receiver = %s AND status = 'held' AND claimable AND expires_at > now() "
                     "RETURNING *", (phone,)).fetchall()
    if rows:
        ensure(c, phone, phone)
    for r in rows:
        bn, en = money(r["amount"])
        c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (r["amount"], phone))
        _entry(c, phone, r["id"], "received", r["sender_bn"], r["sender_en"], r["sender"], r["amount"], r["note"])
        notice(c, phone, "টাকা পেয়েছেন", "Money received", f"{r['sender_bn']} আপনাকে {bn} পাঠিয়েছিলেন। OmniPay খোলায় টাকাটা এখন আপনার।",
               f"{r['sender_en']} sent you {en} before you joined. It's yours now.")
        if c.execute("UPDATE entries SET status = 'done' WHERE owner = %s AND id = %s", (r["owner"], r["id"])).rowcount:
            body = (f"{phone.translate(_BN)} OmniPay খুলেছেন, আপনার পাঠানো {bn} পেয়ে গেছেন", f"{phone} joined OmniPay and got the {en} you sent")
            notice(c, r["owner"], "টাকা পৌঁছেছে", "Money delivered", *body)
            push.news(r["owner"], "টাকা পৌঁছেছে", "Money delivered", *body)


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
    """Back to the sample balance and history, for the demo account only. On a real account it would hand out the sample balance again,
    and wipe a loan still owed. Fraud records stay."""
    limit(request, "reset", most=20, seconds=3600)
    if not my.demo:
        raise HTTPException(409, {"reason": "demo_only"})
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

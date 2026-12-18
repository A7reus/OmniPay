"""Asking someone for money. Asking moves nothing. The person asked pays it like any payment (a fraud check, their yes, their
face, fingerprint or PIN), with the request's id, so it is marked paid in the same transaction. Or they decline it.

Only an OmniPay account can be asked. The demo account asks, and is asked by, its sample people only.
"""
from __future__ import annotations

from uuid import UUID

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, Field

from vigil import db, push, wallet
from vigil.access import FOR_APP, Conn, Phone, limit
from vigil.config import RULES
from vigil.seed import CONTACTS, NAMES
from vigil.wallet import Mine, Name

router = APIRouter()
RULE = RULES["requests"]


def _ms(column: str) -> str:
    return f"(extract(epoch FROM {column}) * 1000)::bigint"


def listed(c: db.Connection, owner: str) -> list[dict]:
    """Open requests to this account, and its own recent ones. Each names the other person and says which way it goes."""
    status = "CASE WHEN status = 'pending' AND expires_at <= now() THEN 'expired' ELSE status END"
    asked = c.execute(
        f"SELECT id::text, 'in' AS direction, phone, name_bn, name_en, amount, note, status, {_ms('created_at')} AS created_at, {_ms('expires_at')} AS expires_at "
        "FROM money_requests WHERE payer_owner = %s AND status = 'pending' AND expires_at > now() ORDER BY created_at DESC LIMIT 20", (owner,)).fetchall()
    mine = c.execute(
        f"SELECT id::text, 'out' AS direction, payer AS phone, payer_bn AS name_bn, payer_en AS name_en, amount, note, {status} AS status, "
        f"{_ms('created_at')} AS created_at, {_ms('expires_at')} AS expires_at "
        "FROM money_requests WHERE owner = %s AND created_at > now() - interval '30 days' ORDER BY created_at DESC LIMIT 20", (owner,)).fetchall()
    return asked + mine


def sample(c: db.Connection, owner: str) -> None:
    """The demo account starts with one request from a sample person, so there is something to pay or decline."""
    who = CONTACTS[5]
    c.execute("INSERT INTO money_requests (owner, phone, name_bn, name_en, payer_owner, payer, payer_bn, payer_en, amount, note, created_at, expires_at) "
              "VALUES (%s, %s, %s, %s, %s, %s, 'আমি', 'Me', 150000, 'ওষুধ', now() - interval '1 hour', now() + make_interval(days => %s))",
              (who, who, *NAMES[who], owner, wallet.ME, RULE["days"]))


def check(c: db.Connection, my: wallet.Me, receiver: str, amount: int, ident: UUID) -> str:
    """Before the fraud check: paying a request must pay exactly what was asked, to whoever asked. Returns what the payment settles."""
    r = c.execute("SELECT * FROM money_requests WHERE id = %s AND payer_owner = %s AND status = 'pending' AND expires_at > now()", (ident, my.owner)).fetchone()
    if not r:
        raise HTTPException(409, {"reason": "no_request"})
    if r["phone"] != receiver or r["amount"] != amount:
        raise HTTPException(409, {"reason": "request_changed"})
    return f"request:{ident}"


def settle(c: db.Connection, my: wallet.Me, ref: str) -> None:
    """Inside the payment, before any money moves: the request must still be open."""
    if not c.execute("SELECT 1 FROM money_requests WHERE id = %s AND payer_owner = %s AND status = 'pending' AND expires_at > now() FOR UPDATE",
                     (ref.removeprefix("request:"), my.owner)).fetchone():
        raise HTTPException(409, {"reason": "no_request"})


def paid(c: db.Connection, ref: str, transaction_id: str) -> None:
    c.execute("UPDATE money_requests SET status = 'paid', transaction_id = %s, answered_at = now() WHERE id = %s", (transaction_id, ref.removeprefix("request:")))


def forget(c: db.Connection, owner: str) -> None:
    """When an account is reset or deleted, its open requests close, both ways."""
    c.execute("UPDATE money_requests SET status = 'cancelled', answered_at = now() WHERE (owner = %s OR payer_owner = %s) AND status = 'pending'", (owner, owner))


class Ask(BaseModel):
    phone: Phone
    amount_poisha: int = Field(gt=0, le=RULES["payments"]["max_taka"] * 100)
    note: str | None = Field(None, max_length=200)
    name_bn: Name  # what the asker calls them, for the asker's own list
    name_en: Name


def _no(reason: str, status: int = 409) -> HTTPException:
    return HTTPException(status, {"reason": reason})


@router.post("/v1/money-requests", dependencies=FOR_APP, status_code=201)
def ask(a: Ask, request: Request, c: Conn, my: Mine):
    """Nothing moves, so no proof of who is asking is needed beyond the login. The person asked is told in the app and by a push."""
    limit(request, "ask", most=30)
    if a.phone == my.phone:
        raise _no("self")
    if not wallet.on_omnipay(c, my, a.phone):
        raise _no("not_omnipay")
    wallet.ensure(c, my.owner, my.phone)
    c.execute("SELECT 1 FROM wallets WHERE owner = %s FOR UPDATE", (my.owner,))  # so parallel requests can't beat the limit
    if c.execute("SELECT count(*) n FROM money_requests WHERE owner = %s AND created_at > now() - interval '1 day'", (my.owner,)).fetchone()["n"] >= RULE["per_day"]:
        raise _no("too_many")
    c.execute("INSERT INTO money_requests (owner, phone, name_bn, name_en, payer_owner, payer, payer_bn, payer_en, amount, note, expires_at) "
              "VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, now() + make_interval(days => %s))",
              (my.owner, my.phone, my.name_bn, my.name_en, a.phone, a.phone, a.name_bn, a.name_en, a.amount_poisha, a.note, RULE["days"]))
    if not my.demo:  # the demo account's sample people have no app to tell
        bn, en = wallet.money(a.amount_poisha)
        body = (f"{my.name_bn} আপনার কাছে {bn} চেয়েছেন", f"{my.name_en} asks you for {en}")
        wallet.ensure(c, a.phone, a.phone)
        wallet.notice(c, a.phone, "টাকার অনুরোধ", "Money request", *body)
        push.news(a.phone, "টাকার অনুরোধ", "Money request", *body)
    return wallet.snapshot(c, my)


def _open(c: db.Connection, ident: UUID, column: str, owner: str) -> dict:
    r = c.execute(f"SELECT *, expires_at <= now() AS late FROM money_requests WHERE id = %s AND {column} = %s FOR UPDATE", (ident, owner)).fetchone()
    if not r or r["status"] != "pending" or r["late"]:
        raise _no("no_request", 404)
    return r


@router.post("/v1/money-requests/{ident}/decline", dependencies=FOR_APP)
def decline(ident: UUID, c: Conn, my: Mine):
    """By the person asked. The asker is told."""
    r = _open(c, ident, "payer_owner", my.owner)
    c.execute("UPDATE money_requests SET status = 'declined', answered_at = now() WHERE id = %s", (ident,))
    if c.execute("SELECT 1 FROM wallets WHERE owner = %s", (r["owner"],)).fetchone():
        bn, en = wallet.money(r["amount"])
        body = (f"{r['payer_bn']} আপনার {bn}-র অনুরোধ নাকচ করেছেন", f"{r['payer_en']} declined your request for {en}")
        wallet.notice(c, r["owner"], "অনুরোধ নাকচ", "Request declined", *body)
        if not r["owner"].startswith("demo:"):
            push.news(r["owner"], "অনুরোধ নাকচ", "Request declined", *body)
    return wallet.snapshot(c, my)


@router.delete("/v1/money-requests/{ident}", dependencies=FOR_APP)
def cancel(ident: UUID, c: Conn, my: Mine):
    """By the asker, while it is still open."""
    _open(c, ident, "owner", my.owner)
    c.execute("UPDATE money_requests SET status = 'cancelled', answered_at = now() WHERE id = %s", (ident,))
    return wallet.snapshot(c, my)

"""AI agents acting for an account: connecting one, and the owner approving what it asks for.

An agent (Claude, for one) connects over OAuth (oauth.py) and acts through MCP (mcp_server.py). It can read what the owner
allowed, but it can only *ask* to connect or to move money. Each ask waits here until the owner opens OmniPay and approves it
with their face or fingerprint, never a PIN, which can be watched or talked out of someone. Payments then go through exactly
the same rules as the app's own (wallet.transfer).
"""
from __future__ import annotations

from typing import Literal
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from vigil import db, wallet
from vigil.access import FOR_APP, Conn, limit
from vigil.wallet import Mine, Name

router = APIRouter()
SCOPES = ("balance", "history", "payments")
Scope = Literal["balance", "history", "payments"]


def clean_name(text: str | None, default: str = "AI agent") -> str:
    """An agent names itself, so its name is only shown, never trusted, and kept short."""
    text = " ".join("".join(ch if ch.isprintable() else " " for ch in text or "").split())[:40]
    return text or default


def disconnect(c: db.Connection, link_id: UUID | str) -> None:
    """Its tokens stop working at once and what it was still asking for is dropped."""
    c.execute("UPDATE agent_links SET revoked_at = now() WHERE id = %s AND revoked_at IS NULL", (link_id,))
    c.execute("DELETE FROM agent_tokens WHERE link_id = %s", (link_id,))
    c.execute("UPDATE agent_requests SET status = 'cancelled' WHERE link_id = %s AND status = 'pending'", (link_id,))


class Answer(BaseModel):
    approve: bool
    name: Name | None = None  # what the owner calls the receiver, from their phone book
    scopes: list[Scope] | None = Field(None, min_length=1, max_length=3)  # a connection may be allowed less than it asked for


def _refuse(reason: str, status: int) -> JSONResponse:
    # Returned, not raised, so a failed payment is still marked as failed.
    return JSONResponse({"reason": reason}, status)


@router.get("/v1/me/agent-requests", dependencies=FOR_APP)
def waiting(c: Conn, my: Mine):
    """The app polls this every few seconds while it is open."""
    return {"requests": wallet.agent_requests(c, my.owner)}


@router.post("/v1/me/agent-requests/{ident}", dependencies=FOR_APP)
def answer(ident: UUID, a: Answer, request: Request, c: Conn, my: Mine):
    """Declining needs nothing. Approving needs POST /v1/verify with this request's id, by face or fingerprint, in the last 2 minutes."""
    limit(request, "pay", most=30)
    if my.demo:
        return _refuse("demo", 409)
    r = c.execute(
        "SELECT *, expires_at <= now() AS late, coalesce(verified_at > now() - interval '2 minutes', false) AS fresh "
        "FROM agent_requests WHERE id = %s AND owner = %s AND status = 'pending' FOR UPDATE", (ident, my.owner)).fetchone()
    if not r:
        return _refuse("no_request", 404)
    if r["late"]:
        c.execute("UPDATE agent_requests SET status = 'expired' WHERE id = %s", (ident,))
        return _refuse("expired", 409)
    if not a.approve:
        c.execute("UPDATE agent_requests SET status = 'declined' WHERE id = %s", (ident,))
        return wallet.snapshot(c, my)
    if not r["fresh"] or r["verified_by"] not in ("face", "fingerprint"):
        return _refuse("verify_first", 403)

    if r["kind"] == "link":
        scopes = [s for s in SCOPES if s in r["scopes"] and (a.scopes is None or s in a.scopes)]
        if not scopes:
            raise HTTPException(422, "Allow at least one thing it asked for")
        link = c.execute("INSERT INTO agent_links (owner, client_id, name, scopes) VALUES (%s, %s, %s, %s) RETURNING id",
                         (my.owner, r["client_id"], r["agent"], scopes)).fetchone()["id"]
        c.execute("UPDATE agent_requests SET status = 'approved', link_id = %s, scopes = %s WHERE id = %s", (link, scopes, ident))
        return wallet.snapshot(c, my)

    name = a.name or r["receiver"]  # the owner's own name for them, else the number: never what the agent called them
    try:
        with c.transaction():  # a savepoint: a refused payment leaves nothing behind but the refusal
            # The approval card showed the risk, so approving it is accepting it.
            paid = wallet.transfer(c, my, r["assessment_id"], name, name, r["note"], accepted_risk=True, agent=r["agent"])
    except HTTPException as e:
        if e.status_code != 409:
            raise
        c.execute("UPDATE agent_requests SET status = 'failed', reason = %s WHERE id = %s", (e.detail["reason"], ident))
        return _refuse(e.detail["reason"], 409)
    c.execute("UPDATE agent_requests SET status = 'done', transaction_id = %s WHERE id = %s", (paid["transaction"]["id"], ident))
    return paid


@router.delete("/v1/me/agents/{ident}", dependencies=FOR_APP)
def remove(ident: UUID, c: Conn, my: Mine):
    if c.execute("SELECT 1 FROM agent_links WHERE id = %s AND owner = %s", (ident, my.owner)).fetchone():
        disconnect(c, ident)
    return wallet.snapshot(c, my)

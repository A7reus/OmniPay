"""MCP for AI agents at POST /mcp: Streamable HTTP, stateless, plain JSON answers. Who may connect: oauth.py.

It speaks every protocol version the official SDK knows: the older ones start with `initialize`, 2026-07-28 sends its version
with every request. It is written by hand because it is small, and so it shares this service's tokens, limits and database.
Reading is immediate. Money only moves after the owner approves in the app (agents.py), so a payment tool waits a while for that,
holding no database connection, and otherwise says how to check later.
"""
from __future__ import annotations

import base64
import json
import threading
import time
from contextlib import contextmanager
from decimal import Decimal
from typing import Literal
from uuid import UUID

from fastapi import APIRouter, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse, Response
from psycopg.types.json import Jsonb
from pydantic import BaseModel, Field, ValidationError

from vigil import db, push, risk, wallet
from vigil.access import TypedPhone, hashed, limit
from vigil.config import RULES
from vigil.oauth import base

router = APIRouter()
RULE, PAY = RULES["agents"], RULES["payments"]
HANDSHAKE = ("2024-11-05", "2025-03-26", "2025-06-18", "2025-11-25")  # start with `initialize`
MODERN = ("2026-07-28",)  # every request carries its version in params._meta
VERSION_KEY, CAPABILITIES_KEY = "io.modelcontextprotocol/protocolVersion", "io.modelcontextprotocol/clientCapabilities"
SERVER = {"name": "OmniPay", "title": "OmniPay", "version": "1.0.0"}
INSTRUCTIONS = (
    "OmniPay is a mobile wallet in Bangladesh. Amounts are in taka (৳). Phone numbers have 11 digits, like 01712345678. "
    "Every payment and recharge you ask for waits for the user to approve it in the OmniPay app with their face or fingerprint: "
    "nothing moves until they do. When a request is pending, tell the user to open OmniPay and approve it, then check it with get_request_status. "
    f"Requests expire after {RULE['request_minutes']} minutes. Money can only be sent to numbers that have an OmniPay account.")
PARSE_ERROR, INVALID_REQUEST, NO_METHOD, INVALID_PARAMS, HEADER_MISMATCH, UNSUPPORTED_VERSION = -32700, -32600, -32601, -32602, -32020, -32022
HTTP_STATUS = {PARSE_ERROR: 400, INVALID_REQUEST: 400, INVALID_PARAMS: 400, HEADER_MISMATCH: 400, UNSUPPORTED_VERSION: 400, NO_METHOD: 404}


class RpcError(Exception):
    def __init__(self, code: int, message: str, data: dict | None = None):
        super().__init__(message)
        self.code, self.message, self.data = code, message, data


class Refused(Exception):
    """A tool that can't do what was asked. The agent gets the reason and a sentence it can pass on."""

    def __init__(self, reason: str, message: str):
        super().__init__(message)
        self.data = {"status": "refused", "reason": reason, "message": message}


@contextmanager
def _db(request: Request):
    """A short connection each time: the pool is small, and a payment tool may wait almost a minute."""
    with request.app.state.pool.connection() as c:
        yield c


# ---- The endpoint ----

@router.post("/mcp")
async def mcp(request: Request):
    body = await request.body()
    if len(body) > 1_000_000:
        return JSONResponse(_error(None, INVALID_REQUEST, "Too long"), 413)
    return await run_in_threadpool(_serve, request, body)


@router.api_route("/mcp", methods=["GET", "DELETE"], include_in_schema=False)
def no_stream():
    """Stateless: no event stream to open and no session to end."""
    return Response(status_code=405, headers={"Allow": "POST"})


def _agent(c: db.Connection, request: Request) -> dict | JSONResponse:
    """The connection the access token belongs to. It stops working when the owner disconnects it or deletes the account."""
    challenge = f'Bearer resource_metadata="{base(request)}/.well-known/oauth-protected-resource"'
    kind, _, token = request.headers.get("authorization", "").partition(" ")
    if kind.lower() != "bearer" or not token.strip():
        return JSONResponse({"error": "unauthorized", "error_description": "Connect with OAuth first"}, 401, headers={"WWW-Authenticate": challenge})
    row = c.execute(
        "SELECT l.id, l.owner, l.name AS agent, l.scopes, p.name FROM agent_tokens t JOIN agent_links l ON l.id = t.link_id JOIN people p ON p.phone = l.owner "
        "WHERE t.hash = %s AND t.kind = 'access' AND t.expires_at > now() AND l.revoked_at IS NULL", (hashed(token.strip()),)).fetchone()
    if not row:
        return JSONResponse({"error": "invalid_token", "error_description": "Unknown, expired or revoked token"}, 401,
                            headers={"WWW-Authenticate": f'{challenge}, error="invalid_token"'})
    c.execute("UPDATE agent_links SET last_used_at = now() WHERE id = %s AND (last_used_at IS NULL OR last_used_at < now() - interval '1 minute')", (row["id"],))
    return row


def _serve(request: Request, body: bytes) -> Response:
    limit(request, "mcp", most=120)
    with _db(request) as c:
        agent = _agent(c, request)
    if isinstance(agent, Response):
        return agent
    try:
        message = json.loads(body)
    except ValueError:
        return JSONResponse(_error(None, PARSE_ERROR, "Parse error"), 400)
    if isinstance(message, list) and message:  # a batch, as 2025-03-26 allowed
        replies = [r[0] for r in map(lambda m: _one(request, agent, m), message) if r]
        return JSONResponse(replies) if replies else Response(status_code=202)
    reply = _one(request, agent, message)
    return Response(status_code=202) if reply is None else JSONResponse(*reply)


def _error(ident, code: int, message: str, data: dict | None = None) -> dict:
    return {"jsonrpc": "2.0", "id": ident, "error": {"code": code, "message": message, **({"data": data} if data else {})}}


def _one(request: Request, agent: dict, m: object) -> tuple[dict, int] | None:
    """One JSON-RPC message. Notifications, and answers to questions this server never asks, get no reply."""
    if not isinstance(m, dict) or m.get("jsonrpc") != "2.0":
        return _error(m.get("id") if isinstance(m, dict) else None, INVALID_REQUEST, "Invalid request"), 400
    if "method" not in m or "id" not in m:
        return None
    ident, method, params = m["id"], m["method"], m.get("params") or {}
    meta = params.get("_meta") if isinstance(params, dict) else None
    modern = isinstance(meta, dict) and VERSION_KEY in meta
    try:
        if not isinstance(params, dict):
            raise RpcError(INVALID_PARAMS, "params must be an object")
        if modern:
            _check_envelope(request, method, params, meta)
        elif (v := request.headers.get("mcp-protocol-version")) and v not in HANDSHAKE + MODERN:
            raise RpcError(INVALID_REQUEST, f"Unsupported MCP-Protocol-Version: {v}")
        result = _call(request, agent, method, params, modern)
    except RpcError as e:
        return _error(ident, e.code, e.message, e.data), HTTP_STATUS.get(e.code, 200) if modern or e.code in (PARSE_ERROR, INVALID_REQUEST) else 200
    if modern:
        result = {**result, "resultType": "complete", "_meta": {"io.modelcontextprotocol/serverInfo": SERVER}}
    return {"jsonrpc": "2.0", "id": ident, "result": result}, 200


def _header(value: str | None) -> str | None:
    """Mcp-Name may come wrapped as =?base64?…?= when it isn't plain ASCII."""
    if value and value.startswith("=?base64?") and value.endswith("?="):
        try:
            return base64.b64decode(value[9:-2], validate=True).decode()
        except ValueError:
            return None
    return value


def _check_envelope(request: Request, method: str, params: dict, meta: dict) -> None:
    """2026-07-28: the version and capabilities are in each request, and the routing headers must say the same."""
    if CAPABILITIES_KEY not in meta:
        raise RpcError(INVALID_PARAMS, f"params._meta needs {CAPABILITIES_KEY}")
    version, h = meta[VERSION_KEY], request.headers
    if h.get("mcp-protocol-version") != version or h.get("mcp-method") != method:
        raise RpcError(HEADER_MISMATCH, "MCP-Protocol-Version and Mcp-Method must match the request")
    if method == "tools/call" and params.get("name") is not None and _header(h.get("mcp-name")) != params["name"]:
        raise RpcError(HEADER_MISMATCH, "Mcp-Name must match the tool's name")
    if version not in MODERN:
        raise RpcError(UNSUPPORTED_VERSION, "Unsupported protocol version", {"supported": [*HANDSHAKE, *MODERN], "requested": str(version)})


def _call(request: Request, agent: dict, method: str, params: dict, modern: bool) -> dict:
    capabilities = {"tools": {"listChanged": False}}
    if method == "initialize":
        asked = params.get("protocolVersion")
        return {"protocolVersion": asked if asked in HANDSHAKE else HANDSHAKE[-1], "capabilities": capabilities, "serverInfo": SERVER, "instructions": INSTRUCTIONS}
    if method == "server/discover":
        return {"supportedVersions": [*HANDSHAKE, *MODERN], "capabilities": capabilities, "instructions": INSTRUCTIONS, "ttlMs": 0, "cacheScope": "private"}
    if method == "ping":
        return {}
    if method == "tools/list":  # only what this connection was allowed
        return {"tools": [spec for scope, spec, _, _ in TOOLS.values() if scope in (None, *agent["scopes"])], **({"ttlMs": 0, "cacheScope": "private"} if modern else {})}
    if method == "tools/call":
        return _tool(request, agent, params)
    raise RpcError(NO_METHOD, f"Method not found: {method}")


def _result(data: dict, error: bool = False) -> dict:
    return {"content": [{"type": "text", "text": json.dumps(data, ensure_ascii=False)}], "structuredContent": data, "isError": error}


def _tool(request: Request, agent: dict, params: dict) -> dict:
    name, args = params.get("name"), params.get("arguments") or {}
    if name not in TOOLS:
        raise RpcError(INVALID_PARAMS, f"Unknown tool: {name}")
    scope, _, model, run = TOOLS[name]
    if scope and scope not in agent["scopes"]:
        return _result(Refused("not_allowed", f"This connection isn't allowed '{scope}'. The user can connect again in OmniPay and allow it.").data, True)
    try:
        return _result(run(request, agent, model.model_validate(args)))
    except ValidationError as e:
        return _result(Refused("bad_arguments", "; ".join(f"{'.'.join(map(str, x['loc'])) or 'arguments'}: {x['msg']}" for x in e.errors())).data, True)
    except Refused as e:
        return _result(e.data, True)


# ---- Tools ----

TOOLS: dict[str, tuple[str | None, dict, type[BaseModel], object]] = {}
PHONE = {"type": "string", "description": "Bangladeshi mobile number, 11 digits like 01712345678"}
REQUEST_ID = {"request_id": {"type": "string", "format": "uuid", "description": "From send_money or mobile_recharge"}}


def tool(name: str, scope: str | None, title: str, description: str, args: type[BaseModel], properties: dict, required: tuple = (), reads: bool = True):
    def add(run):
        spec = {"name": name, "title": title, "description": description,
                "inputSchema": {"type": "object", "properties": properties, **({"required": list(required)} if required else {})},
                "annotations": {"title": title, "readOnlyHint": reads, "destructiveHint": False, "openWorldHint": False}}
        TOOLS[name] = (scope, spec, args, run)
        return run
    return add


class Nothing(BaseModel):
    pass


class History(BaseModel):
    limit: int = Field(10, ge=1)
    type: Literal["sent", "received", "recharge", "payment", "bill"] | None = None


class Number(BaseModel):
    phone: TypedPhone


class Send(BaseModel):
    phone: TypedPhone
    amount_taka: Decimal = Field(gt=0, le=1_000_000, decimal_places=2)
    note: str | None = Field(None, max_length=200)
    receiver_name: str | None = Field(None, max_length=80)


class Recharge(BaseModel):
    phone: TypedPhone
    amount_taka: Decimal = Field(gt=0, le=1_000_000, decimal_places=2)


class RequestRef(BaseModel):
    request_id: UUID


def _me(agent: dict) -> wallet.Me:
    return wallet.Me(agent["owner"], agent["owner"], agent["name"], agent["name"], False)


def _balance(c: db.Connection, owner: str) -> int:
    wallet.ensure(c, owner, owner)
    return c.execute("SELECT balance FROM wallets WHERE owner = %s", (owner,)).fetchone()["balance"]


@tool("get_balance", "balance", "Balance", "The user's OmniPay balance, in taka (৳).", Nothing, {})
def get_balance(request: Request, agent: dict, _: Nothing) -> dict:
    with _db(request) as c:
        poisha = _balance(c, agent["owner"])
    return {"balance_taka": poisha / 100, "balance_text": wallet.money(poisha)[1]}


@tool("list_transactions", "history", "Transactions", "The user's recent OmniPay transactions, newest first. Amounts in taka (৳).", History, {
    "limit": {"type": "integer", "minimum": 1, "maximum": 50, "default": 10, "description": "How many, at most 50"},
    "type": {"type": "string", "enum": ["sent", "received", "recharge", "payment", "bill"], "description": "Only this kind"}})
def list_transactions(request: Request, agent: dict, a: History) -> dict:
    with _db(request) as c:
        wallet.ensure(c, agent["owner"], agent["owner"])
        rows = c.execute(
            "SELECT id, type, name_en, phone, amount, note, status, created_at FROM entries WHERE owner = %s AND (%s::text IS NULL OR type = %s) "
            "ORDER BY created_at DESC, id LIMIT %s", (agent["owner"], a.type, a.type, min(a.limit, 50))).fetchall()
    return {"transactions": [{"id": r["id"], "type": r["type"], "name": r["name_en"], "phone": r["phone"], "amount_taka": r["amount"] / 100,
                              "amount_text": wallet.money(r["amount"])[1], "note": r["note"], "time": r["created_at"].isoformat(),
                              **({"status": {"held": "waiting for the receiver to join OmniPay", "returned": "returned: the receiver didn't join OmniPay in time"}[r["status"]]} if r["status"] != "done" else {})} for r in rows]}


@tool("check_number", None, "Check a number", "Whether a Bangladeshi mobile number has an OmniPay account, and what OmniPay's fraud records "
      "say about it: safe, caution, danger or blocked, with reasons. Use it before paying a number for the first time.", Number, {"phone": PHONE}, ("phone",))
def check_number(request: Request, agent: dict, a: Number) -> dict:
    with _db(request) as c:
        found = risk.about(db.record(c, a.phone))
        on = bool(c.execute("SELECT 1 FROM people WHERE phone = %s", (a.phone,)).fetchone())
    return {"phone": a.phone, "on_omnipay": on, "level": found["level"], "reasons": [r["en"] for r in found["reasons"]]}


WAITS = f"Nothing moves until the user approves it in the OmniPay app with their face or fingerprint. This waits up to {RULE['wait_seconds']} seconds " \
        f"for that; if it is still pending, ask the user to open OmniPay and approve it, then call get_request_status. Requests expire after {RULE['request_minutes']} minutes."


@tool("send_money", "payments", "Send money", f"Ask to send money from the user's OmniPay account to another OmniPay account. {WAITS}", Send, {
    "phone": {**PHONE, "description": "The receiver's OmniPay number, 11 digits like 01712345678"},
    "amount_taka": {"type": "number", "exclusiveMinimum": 0, "maximum": PAY["max_taka"], "description": "Taka, up to 2 decimals"},
    "note": {"type": "string", "maxLength": 200, "description": "Optional, shown to both people"},
    "receiver_name": {"type": "string", "maxLength": 80, "description": "Optional: who the user means, shown on the approval card"}}, ("phone", "amount_taka"), reads=False)
def send_money(request: Request, agent: dict, a: Send) -> dict:
    return _ask(request, agent, "send", a.phone, a.amount_taka, a.note, a.receiver_name)


@tool("mobile_recharge", "payments", "Mobile recharge",
      f"Ask to top up the airtime of any Bangladeshi mobile number, ৳{PAY['recharge_min_taka']} to ৳{PAY['recharge_max_taka']:,}, from the user's balance. {WAITS}", Recharge, {
          "phone": PHONE, "amount_taka": {"type": "number", "minimum": PAY["recharge_min_taka"], "maximum": PAY["recharge_max_taka"], "description": "Taka"}},
      ("phone", "amount_taka"), reads=False)
def mobile_recharge(request: Request, agent: dict, a: Recharge) -> dict:
    return _ask(request, agent, "recharge", a.phone, a.amount_taka)


@tool("get_request_status", "payments", "Request status", "The outcome of a send_money or mobile_recharge request: done, declined, failed, expired, "
      f"cancelled or still pending. While pending it waits up to {RULE['wait_seconds']} seconds.", RequestRef, REQUEST_ID, ("request_id",))
def get_request_status(request: Request, agent: dict, a: RequestRef) -> dict:
    return _wait(request, agent, a.request_id)


@tool("cancel_request", "payments", "Cancel a request", "Cancel a send_money or mobile_recharge request that is still waiting for the user's approval.",
      RequestRef, REQUEST_ID, ("request_id",), reads=False)
def cancel_request(request: Request, agent: dict, a: RequestRef) -> dict:
    with _db(request) as c:
        c.execute("UPDATE agent_requests SET status = 'cancelled' WHERE id = %s AND link_id = %s AND status = 'pending'", (a.request_id, agent["id"]))
        return _status(c, agent, a.request_id)


# ---- Asking the owner, and waiting for the answer ----

SAY = {
    "not_omnipay": "{phone} has no OmniPay account. Money can only be sent to OmniPay accounts.",
    "blocked": "This payment can't be made: an account involved is frozen after a fraud review.",
    "recharge_limit": f"A recharge must be between ৳{PAY['recharge_min_taka']} and ৳{PAY['recharge_max_taka']:,}.",
    "limit": f"The most that can be sent at once is ৳{PAY['max_taka']:,}.",
    "self": "That is the user's own number.",
    "balance": "Not enough balance. The balance is {balance}.",
    "too_many": f"{RULE['pending_per_link']} requests are already waiting for the user's approval. Wait for them, or cancel one with cancel_request.",
    "expired": f"Nobody approved it within {RULE['request_minutes']} minutes, so it expired. Nothing was sent.",
    "risk": "The user didn't accept the fraud warning.",
    "not_approved": "The user's approval was missing or too old.",
}


def _ask(request: Request, agent: dict, kind: str, phone: str, amount_taka: Decimal, note: str | None = None, name: str | None = None) -> dict:
    """The same fraud check and rules as the app's own payments, then a request the owner sees in the app."""
    my, amount, why, balance = _me(agent), int(amount_taka * 100), None, None
    with _db(request) as c:
        c.execute("SELECT 1 FROM agent_links WHERE id = %s FOR UPDATE", (agent["id"],))  # one at a time per agent, so the limit holds
        if c.execute("SELECT count(*) n FROM agent_requests WHERE link_id = %s AND status = 'pending' AND expires_at > now()", (agent["id"],)).fetchone()["n"] >= RULE["pending_per_link"]:
            why = "too_many"
        elif kind == "send" and not wallet.on_omnipay(c, my, phone):
            why = "not_omnipay"
        else:  # kept, like every check, even when refused below
            check = wallet.assess(c, request.app.state.model, my, phone, amount, kind, f"agent:{str(agent['id'])[:8]}")
            why = wallet.refusal(c, my, kind, phone, amount, check["level"])
            if not why and (balance := _balance(c, my.owner)) < amount:
                why = "balance"
            if not why:
                ident = c.execute(
                    "INSERT INTO agent_requests (owner, kind, agent, link_id, assessment_id, amount_poisha, receiver, note, receiver_name, risk, expires_at) "
                    "VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, now() + make_interval(mins => %s)) RETURNING id",
                    (my.owner, kind, agent["agent"], agent["id"], check["assessment_id"], amount, phone, note, name,
                     Jsonb({"level": check["level"], "message": check["message"]}), RULE["request_minutes"])).fetchone()["id"]
    if why:
        raise Refused(why, SAY[why].format(phone=phone, balance=wallet.money(balance or 0)[1]))
    push.agent_request(my.owner, ident, kind, agent["agent"], RULE["request_minutes"], amount, phone)
    return _wait(request, agent, ident)


# A waiting call holds one of the server's worker threads, which the app needs too. Past this many, calls answer "pending" at once.
_waiters = threading.BoundedSemaphore(10)


def _wait(request: Request, agent: dict, ident: UUID) -> dict:
    may_wait = _waiters.acquire(blocking=False)
    try:
        deadline = time.monotonic() + (RULE["wait_seconds"] if may_wait else 0)
        while True:
            with _db(request) as c:
                out = _status(c, agent, ident)
            if out["status"] != "pending" or time.monotonic() >= deadline:
                return out
            time.sleep(1)
    finally:
        if may_wait:
            _waiters.release()


def _status(c: db.Connection, agent: dict, ident: UUID) -> dict:
    r = c.execute("SELECT *, expires_at <= now() AS late FROM agent_requests WHERE id = %s AND link_id = %s AND kind <> 'link'", (ident, agent["id"])).fetchone()
    if not r:
        raise Refused("no_request", "This connection made no request with that id.")
    if r["status"] == "pending" and r["late"]:
        c.execute("UPDATE agent_requests SET status = 'expired' WHERE id = %s AND status = 'pending'", (ident,))
        r["status"] = "expired"
    what = f"{wallet.money(r['amount_poisha'])[1]} {'to' if r['kind'] == 'send' else 'recharge for'} {r['receiver']}"
    out = {"request_id": str(r["id"]), "status": r["status"], "kind": r["kind"], "phone": r["receiver"], "amount_taka": r["amount_poisha"] / 100}
    if r["status"] == "pending":
        return {**out, "expires_at": r["expires_at"].isoformat(), "message": f"Waiting for the user to approve {what} in the OmniPay app with their face or "
                f"fingerprint. Ask them to open OmniPay and approve it, then call get_request_status with this request_id."}
    if r["status"] == "done":
        balance = _balance(c, agent["owner"])
        return {**out, "transaction_id": r["transaction_id"], "balance_taka": balance / 100, "balance_text": wallet.money(balance)[1],
                "message": f"Done: {what}. Transaction {r['transaction_id']}."}
    if r["status"] == "failed":
        return {**out, "reason": r["reason"], "message": f"It failed: {SAY.get(r['reason'], r['reason']).format(phone=r['receiver'], balance='too low')} Nothing was sent."}
    return {**out, "message": {"declined": "The user declined it in the OmniPay app. Nothing was sent.", "expired": SAY["expired"],
                               "cancelled": "Cancelled. Nothing was sent."}[r["status"]]}

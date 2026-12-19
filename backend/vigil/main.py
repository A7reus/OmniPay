"""The API. /v1 is for the app (a token per install), /admin is for analysts (X-Admin-Key). Interactive docs at /docs."""
from __future__ import annotations

import asyncio
import logging
import os
import secrets
from contextlib import asynccontextmanager
from typing import Annotated, Literal

from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import Response
from uuid import UUID

from pydantic import BaseModel, Field, ValidationError

from vigil import agents, asks, banking, bills, credit, db, favourites, limits, mcp_server, oauth, people, push, risk, savings, schedules, statements, store, wallet
from vigil.access import FOR_ADMIN, FOR_APP, Conn, Phone, bearer, hashed, install, limit
from vigil.assistant import MAX_BODY, Gemini, Turn
from vigil.config import RULES, require
from vigil.seed import WORLD, seed_demo
from vigil.wallet import Mine

log = logging.getLogger("uvicorn.error")


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.admin_key = require("VIGIL_ADMIN_KEY")
    app.state.identity_key = people.load_key()
    app.state.gemini = Gemini()
    app.state.model = risk.Model()
    app.state.pool = db.open_pool(require("DATABASE_URL"))
    push.current = push.Push(app.state.pool)
    if not push.current.ready:
        log.info("push notifications are off (no FIREBASE_SERVICE_ACCOUNT)")
    if os.getenv("VIGIL_SEED_DEMO") == "1":
        with app.state.pool.connection() as c:
            if seed_demo(c):
                log.info("loaded the demo accounts")
    reminders = asyncio.create_task(schedules.keep_telling(app.state.pool))
    yield
    reminders.cancel()
    await app.state.gemini.http.aclose()
    app.state.pool.close()


app = FastAPI(title="Vigil for OmniPay", version="2.0.0", lifespan=lifespan)
for module in (people, wallet, asks, bills, favourites, schedules, statements, store, banking, credit, savings, agents, oauth, mcp_server, push):
    app.include_router(module.router)

# What AI apps call, some of them from a web page (MCP Inspector, for one). They carry no cookies, so any site may.
OPEN = ("/.well-known/", "/oauth/register", "/oauth/token", "/oauth/revoke", "/mcp")


@app.middleware("http")
async def open_to_web_apps(request: Request, call_next):
    if not request.url.path.startswith(OPEN):
        return await call_next(request)
    if request.method == "OPTIONS":
        response = Response(status_code=204, headers={
            "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS", "Access-Control-Max-Age": "600",
            "Access-Control-Allow-Headers": request.headers.get("access-control-request-headers", "*")})
    else:
        response = await call_next(request)
    response.headers["Access-Control-Allow-Origin"] = "*"
    response.headers["Access-Control-Expose-Headers"] = "WWW-Authenticate, Mcp-Protocol-Version, Mcp-Session-Id"
    return response


Kind = Literal["send", "payment", "recharge", "bill", "purchase", "donation", "add_money", "bank", "cash_out", "loan", "loan_repay", "savings", "savings_out"]
Status = Literal["normal", "flagged", "frozen"]


class Transfer(BaseModel):
    receiver: Phone
    amount_poisha: int = Field(gt=0, le=10_00_000_00)  # one payment out is at most max_taka (wallet.refusal); a savings plan can pay back more
    kind: Kind
    device_id: str = Field(min_length=1, max_length=64)
    request_id: UUID | None = None  # a send that pays someone's request for money (asks.py)
    bill: bills.BillRef | None = None  # what a bill payment is for (bills.py)
    schedule_id: UUID | None = None  # a repeating payment that is due (schedules.py)
    order_id: UUID | None = None  # what a purchase pays for (store.py)
    source: Literal["account", "card"] | None = None  # where added money comes from (banking.py)
    plan_id: UUID | None = None  # the loan (credit.py) or savings plan (savings.py) it takes, repays, fills or closes


class Report(BaseModel):
    phone: Phone
    category: Literal["scam", "impersonation", "wrong_number", "other"] = "scam"


class StatusChange(BaseModel):
    status: Status
    reason: str = Field(min_length=3, max_length=500)
    analyst: str = Field(min_length=2, max_length=64)


@app.api_route("/health", methods=["GET", "HEAD"])
def health(c: Conn):
    c.execute("SELECT 1")
    return {"ok": True}


@app.post("/v1/installs", status_code=201)
def register(request: Request, c: Conn):
    """Gives a new install its own token. It tells installs apart and limits them; it doesn't prove who the user is."""
    limit(request, "installs", most=30, seconds=3600)
    token = secrets.token_urlsafe(32)
    c.execute("INSERT INTO installs (token_hash) VALUES (%s)", (hashed(token),))
    return {"token": token}


def _count_ai_call(request: Request) -> None:
    """Uses its own short connection, so a slow AI reply doesn't hold one."""
    with request.app.state.pool.connection() as c:
        install(request, c)
        if not request.app.state.gemini.ready:
            raise HTTPException(503, "Neither GEMINI_API_KEY nor GROQ_API_KEY is set on the server")
        # Only for someone logged in, counted per account (all its phones together) and per address, so fresh installs can't use up
        # everyone's share of the day.
        my = wallet.me(request, c)
        rule = RULES["assistant"]
        limit(request, "assistant_day", most=rule["per_address_per_day"], seconds=86400)
        c.execute("SELECT pg_advisory_xact_lock(20261218)")  # so parallel calls can't beat the limits
        today = c.execute(
            "SELECT coalesce(sum(ai_calls), 0) total, coalesce(sum(ai_calls) FILTER (WHERE token_hash = %s OR (NOT %s AND phone = %s)), 0) mine "
            "FROM installs WHERE ai_day = current_date", (bearer(request), my.demo, my.phone)).fetchone()
        if today["mine"] >= rule["per_install_per_day"] or today["total"] >= rule["per_day"]:
            raise HTTPException(429, "Daily AI limit reached")
        c.execute(
            "UPDATE installs SET ai_calls = CASE WHEN ai_day = current_date THEN ai_calls + 1 ELSE 1 END, ai_day = current_date WHERE token_hash = %s",
            (bearer(request),))


@app.post("/v1/assistant")
async def assistant(request: Request):
    """One turn of the voice assistant. Body: system, contents, tools (Gemini's formats). Returns Gemini's candidates, from Groq when Gemini can't answer."""
    await run_in_threadpool(_count_ai_call, request)
    body = bytearray()
    async for chunk in request.stream():
        body += chunk
        if len(body) > MAX_BODY:
            raise HTTPException(413, "Too long")
    try:
        turn = Turn.model_validate_json(bytes(body))
    except ValidationError as e:
        raise HTTPException(422, [x["msg"] for x in e.errors()][:5]) from None
    return await request.app.state.gemini.generate(turn)


@app.post("/v1/assess", dependencies=FOR_APP)
def assess(t: Transfer, request: Request, c: Conn, my: Mine):
    """Call before the user confirms. Nothing here changes anyone's record. A payment (wallet.py) needs the id this returns.
    "held": true means the receiver has no OmniPay account yet, so the money would wait for them. Say so before the user confirms."""
    ref, kind = None, t.kind
    # Only a shop is paid as a "payment". Anyone else is sent money, whatever the QR code was: that counts against the send limit, and
    # waits for a number without OmniPay instead of vanishing.
    if kind == "payment" and db.record(c, t.receiver)["kind"] != "merchant":
        kind = "send"
    if why := wallet.size_refusal(kind, t.amount_poisha):
        raise HTTPException(409, {"reason": why})
    if t.kind == "purchase":
        if not t.order_id:
            raise HTTPException(422, "A purchase needs the order")
        ref = store.check(c, my.owner, t.receiver, t.amount_poisha, t.order_id)
    elif t.kind in ("add_money", "bank", "cash_out"):
        ref = banking.check(c, my.owner, t.kind, t.receiver, t.amount_poisha, t.source)
    elif t.kind in ("loan", "loan_repay"):
        ref = credit.check(c, my.owner, t.kind, t.receiver, t.amount_poisha, t.plan_id)
    elif t.kind in ("savings", "savings_out"):
        ref = savings.check(c, my.owner, t.kind, t.receiver, t.amount_poisha, t.plan_id)
    elif t.kind == "donation":
        store.charity(c, t.receiver, t.amount_poisha)
    elif t.kind == "bill":
        if not t.bill:
            raise HTTPException(422, "A bill payment needs the biller and the account")
        ref = bills.check(c, my.owner, t.receiver, t.amount_poisha, t.bill)
    elif t.request_id:
        if t.kind != "send":
            raise HTTPException(422, "Only a send can pay a request")
        ref = asks.check(c, my, t.receiver, t.amount_poisha, t.request_id)
    elif t.schedule_id:
        if t.kind != "send":
            raise HTTPException(422, "Only a send can be scheduled")
        ref = schedules.check(c, my.owner, t.receiver, t.amount_poisha, t.schedule_id)
    if why := limits.refusal(c, my.owner, kind, t.amount_poisha):  # said before the yes, not after it
        raise HTTPException(409, {"reason": why})
    return wallet.assess(c, request.app.state.model, my, t.receiver, t.amount_poisha, kind, t.device_id, ref)


@app.post("/v1/reports", dependencies=FOR_APP, status_code=201)
def report(r: Report, c: Conn, my: Mine):
    """One report per person per number. A single report never triggers a warning by itself."""
    if my.phone == r.phone:
        raise HTTPException(422, "You can't report your own number")
    if my.demo and r.phone not in WORLD:  # anyone can open a demo account, so it may only report its own sample people
        raise HTTPException(409, {"reason": "demo"})
    db.ensure_account(c, my.phone)
    c.execute("SELECT 1 FROM accounts WHERE phone = %s FOR UPDATE", (my.phone,))  # so parallel reports can't beat the limit
    today = c.execute("SELECT count(*) n FROM reports WHERE reporter = %s AND created_at > now() - interval '1 day'", (my.phone,)).fetchone()["n"]
    if today >= RULES["reports"]["per_reporter_per_day"]:
        raise HTTPException(429, "Daily report limit reached")
    db.ensure_account(c, r.phone)
    new = c.execute("INSERT INTO reports (reporter, phone, category) VALUES (%s, %s, %s) ON CONFLICT DO NOTHING", (my.phone, r.phone, r.category)).rowcount
    return {"recorded": bool(new)}


@app.get("/v1/accounts/{phone}", dependencies=FOR_APP)
def look_up(phone: Phone, c: Conn):
    """"Is this number safe?" Shows the verdict and reasons, never who reported it or whom it deals with."""
    return risk.about(db.record(c, phone))


@app.get("/admin/accounts", dependencies=FOR_ADMIN)
def review_queue(c: Conn, limit: Annotated[int, Query(ge=1, le=200)] = 50):
    """Reported or flagged accounts, the most reported first."""
    phones = c.execute(
        "SELECT a.phone FROM accounts a LEFT JOIN reports r ON r.phone = a.phone AND r.created_at > coalesce(a.cleared_at, '-infinity') "
        "GROUP BY a.phone HAVING count(r.id) > 0 OR a.status <> 'normal' ORDER BY count(r.id) DESC, a.phone LIMIT %s", (limit,)).fetchall()
    return {"accounts": [db.record(c, p["phone"]) for p in phones]}


@app.get("/admin/accounts/{phone}", dependencies=FOR_ADMIN)
def case(phone: Phone, c: Conn):
    def rows(sql: str):
        return c.execute(sql, {"p": phone}).fetchall()
    return {
        "record": db.record(c, phone),
        "reports": rows("SELECT reporter, category, created_at FROM reports WHERE phone = %(p)s ORDER BY created_at DESC LIMIT 100"),
        "decisions": rows("SELECT status, reason, analyst, created_at FROM account_events WHERE phone = %(p)s ORDER BY created_at DESC"),
        "transactions": rows("SELECT id, sender, receiver, amount_poisha, kind, created_at FROM transactions WHERE sender = %(p)s OR receiver = %(p)s ORDER BY created_at DESC LIMIT 50"),
        "recent_checks": rows("SELECT sender, amount_poisha, level, score, reasons, created_at FROM assessments WHERE receiver = %(p)s ORDER BY created_at DESC LIMIT 50"),
    }


@app.post("/admin/accounts/{phone}/status", dependencies=FOR_ADMIN)
def decide(phone: Phone, change: StatusChange, c: Conn):
    """flagged = strong warning, frozen = payments blocked, normal = cleared (earlier reports stop counting)."""
    db.set_status(c, phone, change.status, change.reason, change.analyst)
    return db.record(c, phone)

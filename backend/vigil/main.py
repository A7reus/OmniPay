"""The API. /v1 is for the app (X-App-Key), /admin is for analysts (X-Admin-Key). Interactive docs at /docs."""
from __future__ import annotations

import logging
import os
import re
import secrets
import threading
import time
from collections import defaultdict, deque
from contextlib import asynccontextmanager
from typing import Annotated, Literal
from uuid import UUID

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request
from pydantic import AfterValidator, BaseModel, Field

from vigil import db, risk
from vigil.config import RULES, require
from vigil.features import compute
from vigil.seed import seed_demo

log = logging.getLogger("uvicorn.error")


@asynccontextmanager
async def lifespan(app: FastAPI):
    app.state.keys = {"app": require("VIGIL_APP_KEY"), "admin": require("VIGIL_ADMIN_KEY")}
    if app.state.keys["app"] == app.state.keys["admin"]:
        raise RuntimeError("VIGIL_APP_KEY ships inside the app, so VIGIL_ADMIN_KEY must be different.")
    app.state.model = risk.Model()
    app.state.pool = db.open_pool(require("DATABASE_URL"))
    if os.getenv("VIGIL_SEED_DEMO") == "1":
        with app.state.pool.connection() as c:
            if seed_demo(c):
                log.info("loaded the demo accounts")
    yield
    app.state.pool.close()


app = FastAPI(title="Vigil for OmniPay", version="1.0.0", lifespan=lifespan)


def _valid_phone(v: str) -> str:
    if not re.fullmatch(r"01[3-9]\d{8}", v):
        raise ValueError("must be an 11-digit Bangladeshi mobile number")
    return v


Phone = Annotated[str, AfterValidator(_valid_phone)]
Kind = Literal["send", "payment", "recharge"]
Status = Literal["normal", "flagged", "frozen"]


class Transfer(BaseModel):
    sender: Phone
    receiver: Phone
    amount_poisha: int = Field(gt=0, le=100_000_00)
    kind: Kind
    device_id: str = Field(min_length=1, max_length=64)


class Completed(Transfer):
    id: str = Field(min_length=4, max_length=40, pattern=r"^[A-Za-z0-9-]+$")
    assessment_id: UUID | None = None


class Report(BaseModel):
    reporter: Phone
    phone: Phone
    category: Literal["scam", "impersonation", "wrong_number", "other"] = "scam"


class StatusChange(BaseModel):
    status: Status
    reason: str = Field(min_length=3, max_length=500)
    analyst: str = Field(min_length=2, max_length=64)


_hits: dict[str, deque] = defaultdict(deque)
_hits_lock = threading.Lock()


def _limit(request: Request, per_minute: int = 120) -> None:
    """Simple per-address limit. It is per process, which is enough for one small instance."""
    ip, now = request.client.host if request.client else "?", time.monotonic()
    with _hits_lock:
        if len(_hits) > 10_000:
            _hits.clear()
        q = _hits[ip]
        while q and now - q[0] > 60:
            q.popleft()
        if len(q) >= per_minute:
            raise HTTPException(429, "Too many requests")
        q.append(now)


def app_key(request: Request, x_app_key: Annotated[str, Header()] = "") -> None:
    _limit(request)
    if not secrets.compare_digest(x_app_key.encode(), request.app.state.keys["app"].encode()):
        raise HTTPException(401, "Wrong or missing X-App-Key")


def admin_key(request: Request, x_admin_key: Annotated[str, Header()] = "") -> None:
    _limit(request)
    if not secrets.compare_digest(x_admin_key.encode(), request.app.state.keys["admin"].encode()):
        raise HTTPException(401, "Wrong or missing X-Admin-Key")


def connection(request: Request):
    with request.app.state.pool.connection() as c:
        yield c


Conn = Annotated[db.Connection, Depends(connection)]
FOR_APP, FOR_ADMIN = [Depends(app_key)], [Depends(admin_key)]


@app.api_route("/health", methods=["GET", "HEAD"])
def health(c: Conn):
    c.execute("SELECT 1")
    return {"ok": True}


@app.post("/v1/assess", dependencies=FOR_APP)
def assess(t: Transfer, request: Request, c: Conn):
    """Call before the user confirms. Nothing here changes anyone's record."""
    features = compute(db.history(c, t.sender, t.receiver), now=time.time(), amount=t.amount_poisha / 100, receiver=t.receiver, kind=t.kind, device=t.device_id)
    result = risk.assess(db.record(c, t.sender), db.record(c, t.receiver), features, request.app.state.model)
    codes = [r["code"] for r in result["reasons"]]
    ident = db.save_assessment(c, {**t.model_dump(), "level": result["level"], "score": result["score"], "reasons": codes, "features": features})
    return {"assessment_id": ident, **{k: result[k] for k in ("level", "reasons", "message")}}


@app.post("/v1/transactions", dependencies=FOR_APP, status_code=201)
def completed(t: Completed, c: Conn):
    """Call after the money moved. This is what builds each account's record. Safe to repeat."""
    if t.assessment_id:
        a = c.execute("SELECT sender, receiver, amount_poisha, kind FROM assessments WHERE id = %s", (t.assessment_id,)).fetchone()
        if a != {"sender": t.sender, "receiver": t.receiver, "amount_poisha": t.amount_poisha, "kind": t.kind}:
            raise HTTPException(409, "That assessment is for a different payment")
    db.ensure_account(c, t.sender)
    db.ensure_account(c, t.receiver)
    c.execute("INSERT INTO devices (phone, device_id) VALUES (%s, %s) ON CONFLICT DO NOTHING", (t.sender, t.device_id))
    new = c.execute(
        "INSERT INTO transactions (id, sender, receiver, amount_poisha, kind, assessment_id) VALUES (%s, %s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
        (t.id, t.sender, t.receiver, t.amount_poisha, t.kind, t.assessment_id)).rowcount
    return {"recorded": bool(new)}


@app.post("/v1/reports", dependencies=FOR_APP, status_code=201)
def report(r: Report, c: Conn):
    """One report per person per number. A single report never triggers a warning by itself."""
    if r.reporter == r.phone:
        raise HTTPException(422, "You can't report your own number")
    db.ensure_account(c, r.reporter)
    c.execute("SELECT 1 FROM accounts WHERE phone = %s FOR UPDATE", (r.reporter,))  # so parallel reports can't beat the limit
    today = c.execute("SELECT count(*) n FROM reports WHERE reporter = %s AND created_at > now() - interval '1 day'", (r.reporter,)).fetchone()["n"]
    if today >= RULES["reports"]["per_reporter_per_day"]:
        raise HTTPException(429, "Daily report limit reached")
    db.ensure_account(c, r.phone)
    new = c.execute("INSERT INTO reports (reporter, phone, category) VALUES (%s, %s, %s) ON CONFLICT DO NOTHING", (r.reporter, r.phone, r.category)).rowcount
    return {"recorded": bool(new)}


@app.get("/v1/accounts/{phone}", dependencies=FOR_APP)
def look_up(phone: Phone, c: Conn):
    """"Is this number safe?" Shows the verdict and reasons, never who reported it or whom it deals with."""
    found = risk.from_record(db.record(c, phone))
    level = max((x[0] for x in found), key=risk.LEVELS.index, default="safe")
    reasons = [{"code": code, "bn": risk.TEXT[code][0].format(**v).translate(risk._BN), "en": risk.TEXT[code][1].format(**v)} for _, code, v in found]
    return {"level": level, "reasons": reasons}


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

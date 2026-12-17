"""Who is calling: rate limits, install tokens and the admin key."""
from __future__ import annotations

import hashlib
import logging
import os
import re
import secrets
import threading
import time
from collections import defaultdict, deque
from typing import Annotated

from fastapi import Depends, Header, HTTPException, Request
from pydantic import AfterValidator

from vigil import db

log = logging.getLogger("uvicorn.error")


def _valid_phone(v: str) -> str:
    if not re.fullmatch(r"01[3-9]\d{8}", v):
        raise ValueError("must be an 11-digit Bangladeshi mobile number")
    return v


Phone = Annotated[str, AfterValidator(_valid_phone)]

hits: dict[tuple[str, str], deque] = defaultdict(deque)
_hits_lock = threading.Lock()


def _address(request: Request) -> str:
    """Render sits behind Cloudflare, which sets this header itself. Without it every user would share one limit."""
    if os.getenv("RENDER"):
        if ip := request.headers.get("cf-connecting-ip"):
            return ip
        log.warning("No CF-Connecting-IP header: callers share one rate limit")
    return request.client.host if request.client else "?"


def limit(request: Request, what: str = "any", most: int = 120, seconds: int = 60) -> None:
    """Simple per-address limit. It is per process, which is enough for one small instance."""
    key, now = (what, _address(request)), time.monotonic()
    with _hits_lock:
        if len(hits) > 10_000:
            hits.clear()
        q = hits[key]
        while q and now - q[0] > seconds:
            q.popleft()
        if len(q) >= most:
            raise HTTPException(429, "Too many requests")
        q.append(now)


def connection(request: Request):
    with request.app.state.pool.connection() as c:
        yield c


Conn = Annotated[db.Connection, Depends(connection)]


def hashed(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def bearer(request: Request) -> str:
    """The hash of the caller's install token, or "" without one."""
    kind, _, token = request.headers.get("authorization", "").partition(" ")
    return hashed(token) if kind.lower() == "bearer" and token else ""


def install(request: Request, c: Conn) -> None:
    limit(request)
    if not c.execute("SELECT 1 FROM installs WHERE token_hash = %s", (bearer(request),)).fetchone():
        raise HTTPException(401, "Unknown install")


def acts_for(request: Request, c: db.Connection, phone: str) -> None:
    """Once a number has an OmniPay account, only a phone logged in to it may pay or report as that number."""
    if c.execute(
        "SELECT 1 FROM people p WHERE phone = %s AND NOT EXISTS (SELECT 1 FROM installs i WHERE i.token_hash = %s AND i.phone = p.phone)",
        (phone, bearer(request))).fetchone():
        raise HTTPException(403, "This phone isn't logged in to that account")


def admin_key(request: Request, x_admin_key: Annotated[str, Header()] = "") -> None:
    limit(request)
    if not secrets.compare_digest(x_admin_key.encode(), request.app.state.admin_key.encode()):
        raise HTTPException(401, "Wrong or missing X-Admin-Key")


FOR_APP, FOR_ADMIN = [Depends(install)], [Depends(admin_key)]

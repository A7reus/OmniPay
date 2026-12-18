"""Payments that come round every month or week, such as rent or a parent's allowance.

A schedule never pays by itself. When one comes due, the owner is told (a notice, and a push for real accounts), and the app
offers to pay it: the usual read-back, fraud check, yes and face, fingerprint or PIN, with the schedule's id, so the payment is
for exactly that receiver and amount and moves the schedule on to its next date. The owner can also skip a date.
"""
from __future__ import annotations

import asyncio
import logging
from datetime import date, datetime, timedelta
from typing import Literal
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, Field, model_validator

from vigil import db, push, wallet
from vigil.access import FOR_APP, Conn, Phone, limit
from vigil.bills import DHAKA
from vigil.config import RULES
from vigil.wallet import Mine, Name

router = APIRouter()
RULE = RULES["schedules"]
log = logging.getLogger("uvicorn.error")
WEEKDAYS = [("সোমবার", "Monday"), ("মঙ্গলবার", "Tuesday"), ("বুধবার", "Wednesday"), ("বৃহস্পতিবার", "Thursday"), ("শুক্রবার", "Friday"), ("শনিবার", "Saturday"), ("রবিবার", "Sunday")]


def today() -> date:
    return datetime.now(DHAKA).date()


def following(every: str, day: int, after: date, include: bool = False) -> date:
    """The first date on the schedule after [after], or on it when [include]."""
    d = after if include else after + timedelta(days=1)
    while (d.day != day) if every == "month" else (d.weekday() != day):
        d += timedelta(days=1)
    return d


def sample(c: db.Connection, owner: str) -> None:
    """The demo account starts with the rent due today, and its landlady as a favourite, so there is something to show."""
    who = wallet.CONTACTS[7]
    day = min(today().day, 28)
    c.execute("INSERT INTO schedules (owner, phone, name_bn, name_en, amount, note, every, day, next_due) VALUES (%s, %s, %s, %s, 300000, 'বাসা ভাড়া', 'month', %s, %s)",
              (owner, who, *wallet.NAMES[who], day, today()))
    c.execute("INSERT INTO favourites (owner, phone, name_bn, name_en) VALUES (%s, %s, %s, %s) ON CONFLICT DO NOTHING", (owner, who, *wallet.NAMES[who]))


class NewSchedule(BaseModel):
    phone: Phone
    name_bn: Name
    name_en: Name
    amount_poisha: int = Field(gt=0, le=RULES["payments"]["max_taka"] * 100)
    note: str | None = Field(None, max_length=200)
    every: Literal["month", "week"]
    day: int = Field(ge=0, le=28)  # 1-28 for a month, 0-6 (Monday first) for a week

    @model_validator(mode="after")
    def _day(self):
        if (self.every == "month" and self.day < 1) or (self.every == "week" and self.day > 6):
            raise ValueError("day: 1-28 for a month, 0-6 for a week")
        return self


def listed(c: db.Connection, owner: str) -> list[dict]:
    rows = c.execute("SELECT id::text, phone, name_bn, name_en, amount, note, every, day, next_due FROM schedules WHERE owner = %s AND active ORDER BY next_due, created_at",
                     (owner,)).fetchall()
    now = today()
    return [{**r, "next_due": r["next_due"].isoformat(), "due": r["next_due"] <= now} for r in rows]


@router.post("/v1/schedules", dependencies=FOR_APP, status_code=201)
def create(s: NewSchedule, request: Request, c: Conn, my: Mine):
    """Moves no money, so the login is enough. If the day is today, it is due at once."""
    limit(request, "schedule", most=30)
    if s.phone == my.phone:
        raise HTTPException(409, {"reason": "self"})
    wallet.ensure(c, my.owner, my.phone)
    c.execute("SELECT 1 FROM wallets WHERE owner = %s FOR UPDATE", (my.owner,))
    if c.execute("SELECT count(*) n FROM schedules WHERE owner = %s AND active", (my.owner,)).fetchone()["n"] >= RULE["most"]:
        raise HTTPException(409, {"reason": "too_many_schedules"})
    c.execute("INSERT INTO schedules (owner, phone, name_bn, name_en, amount, note, every, day, next_due) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s)",
              (my.owner, s.phone, s.name_bn, s.name_en, s.amount_poisha, s.note, s.every, s.day, following(s.every, s.day, today(), include=True)))
    return wallet.snapshot(c, my)


def _mine(c: db.Connection, ident: UUID, owner: str) -> dict:
    r = c.execute("SELECT * FROM schedules WHERE id = %s AND owner = %s AND active FOR UPDATE", (ident, owner)).fetchone()
    if not r:
        raise HTTPException(404, {"reason": "no_schedule"})
    return r


@router.delete("/v1/schedules/{ident}", dependencies=FOR_APP)
def stop(ident: UUID, c: Conn, my: Mine):
    _mine(c, ident, my.owner)
    c.execute("UPDATE schedules SET active = false WHERE id = %s", (ident,))
    return wallet.snapshot(c, my)


@router.post("/v1/schedules/{ident}/skip", dependencies=FOR_APP)
def skip(ident: UUID, c: Conn, my: Mine):
    """Leaves out the date that is due (or the next one), without paying."""
    r = _mine(c, ident, my.owner)
    c.execute("UPDATE schedules SET next_due = %s WHERE id = %s", (following(r["every"], r["day"], r["next_due"]), ident))
    return wallet.snapshot(c, my)


def check(c: db.Connection, owner: str, receiver: str, amount: int, ident: UUID) -> str:
    """Before paying: it must be due, to that receiver, for that amount. The ref names the date, so it is paid once."""
    r = c.execute("SELECT * FROM schedules WHERE id = %s AND owner = %s AND active", (ident, owner)).fetchone()
    if not r or r["next_due"] > today():
        raise HTTPException(409, {"reason": "not_due"})
    if r["phone"] != receiver or r["amount"] != amount:
        raise HTTPException(409, {"reason": "schedule_changed"})
    return f"schedule:{ident}:{r['next_due'].isoformat()}"


def settle(c: db.Connection, owner: str, ref: str) -> None:
    """Inside the payment: moves the schedule on, or refuses if that date was paid or skipped meanwhile."""
    _, ident, due = ref.split(":")
    r = c.execute("SELECT * FROM schedules WHERE id = %s AND owner = %s AND active AND next_due = %s FOR UPDATE", (ident, owner, date.fromisoformat(due))).fetchone()
    if not r:
        raise HTTPException(409, {"reason": "not_due"})
    c.execute("UPDATE schedules SET next_due = %s WHERE id = %s", (following(r["every"], r["day"], max(r["next_due"], today())), ident))


def tell(c: db.Connection) -> int:
    """Tells each owner, once per date, about schedules that came due. Returns how many."""
    rows = c.execute("UPDATE schedules SET told = next_due WHERE active AND next_due <= %s AND (told IS NULL OR told < next_due) "
                     "RETURNING owner, name_bn, name_en, amount", (today(),)).fetchall()
    for r in rows:
        bn, en = wallet.money(r["amount"])
        body = (f"{r['name_bn']}-কে {bn} দেওয়ার দিন আজ। দিতে OmniPay খুলে \"হ্যাঁ\" বলুন।", f"Today {en} is due to {r['name_en']}. Open OmniPay and say yes to pay it.")
        wallet.notice(c, r["owner"], "পেমেন্টের দিন", "Payment due", *body)
        if not r["owner"].startswith("demo:"):
            push.news(r["owner"], "পেমেন্টের দিন", "Payment due", *body)
    return len(rows)


async def keep_telling(pool) -> None:
    """Runs for as long as the server does."""
    def once():
        with pool.connection() as c:
            return tell(c)
    while True:
        try:
            await asyncio.to_thread(once)
        except Exception:  # a bad minute must not stop the reminders for good
            log.exception("schedule reminders failed")
        await asyncio.sleep(RULE["check_minutes"] * 60)

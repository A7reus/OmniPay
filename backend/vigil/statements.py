"""A month's statement: every entry of the month, the money in and out, and the balance at its start and end.

The app turns it into a PDF to save or share. Balances are worked back from today's, since only the current one is stored.
Money that went out and came back (to a number that never joined OmniPay) counts as neither.
"""
from __future__ import annotations

from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query

from vigil import db, wallet
from vigil.access import FOR_APP, Conn
from vigil.bills import DHAKA, month_name
from vigil.wallet import Mine

router = APIRouter()
SIGN = "CASE WHEN status = 'returned' THEN 0 WHEN type = ANY(%(credits)s) THEN amount ELSE -amount END"


@router.get("/v1/me/statement", dependencies=FOR_APP)
def statement(c: Conn, my: Mine, month: Annotated[str, Query(pattern=r"^20[0-9]{2}-(0[1-9]|1[0-2])$")]):
    start = datetime.strptime(month, "%Y-%m").replace(tzinfo=DHAKA)
    end = start.replace(year=start.year + start.month // 12, month=start.month % 12 + 1)
    if start > datetime.now(DHAKA):
        raise HTTPException(422, "That month hasn't started")
    wallet.ensure(c, my.owner, my.phone)
    args = {"o": my.owner, "credits": list(db.CREDITS), "start": start, "end": end}
    balance = c.execute("SELECT balance FROM wallets WHERE owner = %(o)s", args).fetchone()["balance"]
    after = c.execute(f"SELECT coalesce(sum({SIGN}), 0) n FROM entries WHERE owner = %(o)s AND created_at >= %(end)s", args).fetchone()["n"]
    rows = c.execute(f"SELECT {wallet._ENTRY}, {SIGN} AS change FROM entries WHERE owner = %(o)s AND created_at >= %(start)s AND created_at < %(end)s "
                     "ORDER BY created_at, id", args).fetchall()
    closing = balance - after
    net = sum(r["change"] for r in rows)
    bn, en = month_name(month)
    return {"month": month, "month_bn": bn, "month_en": en, "name_bn": my.name_bn, "name_en": my.name_en, "phone": my.phone,
            "opening": closing - net, "closing": closing, "money_in": sum(r["change"] for r in rows if r["change"] > 0),
            "money_out": -sum(r["change"] for r in rows if r["change"] < 0), "transactions": rows}

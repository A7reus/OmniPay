"""Sample savings at Kadam Bank: a DPS (the same deposit every month) and an FDR (one deposit for a fixed time). Fictional, demo money.

Opening one is two steps, like a loan: POST /v1/savings makes the plan, and its first deposit is a payment to the bank (kind
"savings") with the usual check, yes and identity check. Each later DPS instalment is another such payment, asked for and approved
each time; nothing is ever taken by itself. Closing pays everything back to the wallet (kind "savings_out"). Before the end it pays
only part of the profit earned so far (thresholds.yaml, savings:). Profit is earned by the day, on what has been deposited.
A month here is 30 days.
"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone
from typing import Literal
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, Field

from vigil import db
from vigil.access import FOR_APP, Conn, limit
from vigil.banking import BANK
from vigil.config import RULES
from vigil.credit import _bn, _ms, code
from vigil.wallet import Me, Mine

router = APIRouter()
RULE = RULES["savings"]
DAY = 86400
NAMES = {"dps": ("ডিপিএস", "DPS"), "fdr": ("এফডিআর", "FDR")}


def _rates(kind: str) -> dict[int, int]:
    return {int(k): v for k, v in RULE[f"{kind}_rate_permille"].items()}


def terms() -> dict:
    """What can be opened, for GET /v1/credit."""
    return {"dps_monthly": [t * 100 for t in RULE["dps_monthly_taka"]],
            "dps": [{"months": m, "rate_permille": r} for m, r in _rates("dps").items()],
            "fdr": [{"months": m, "rate_permille": r} for m, r in _rates("fdr").items()],
            "fdr_min": RULE["fdr_min_taka"] * 100, "fdr_max": RULES["payments"]["max_taka"] * 100, "most": RULE["most"],
            "early_share_permille": RULE["early_share_permille"]}


def _day(t: datetime) -> int:
    return int(t.timestamp()) // DAY


def promised(kind: str, amount: int, months: int, rate: int) -> int:
    """What it pays at the end, if every deposit is made on time: one deposit kept the whole term, or one a month."""
    if kind == "fdr":
        return amount + amount * rate * months * 30 // 365_000
    return amount * months + amount * rate * 30 * (months * (months + 1) // 2) // 365_000


def view(x: dict, now: datetime | None = None) -> dict:
    now = now or datetime.now(timezone.utc)
    out = {"id": str(x["id"]), "code": x["code"], "type": x["type"], "amount": x["amount"], "months": x["months"], "rate_permille": x["rate_permille"],
           "paid_count": x["paid_count"], "paid": x["paid"], "status": x["status"], "created_at": _ms(x["created_at"]),
           "started_at": _ms(x["started_at"]), "closed_at": _ms(x["closed_at"]), "payout": x["payout"],
           "maturity_value": promised(x["type"], x["amount"], x["months"], x["rate_permille"])}
    if x["status"] != "active":
        return out
    ends = x["started_at"] + timedelta(days=30 * x["months"])
    today = min(_day(now), _day(ends))
    profit = max(0, (x["paid"] * today - x["deposit_days"]) * x["rate_permille"] // 365_000)
    matured = now >= ends and (x["type"] == "fdr" or x["paid_count"] == x["months"])
    early = profit * RULE["early_share_permille"] // 1000
    out |= {"matures_at": _ms(ends), "profit": profit, "matured": matured, "payout_now": x["paid"] + (profit if matured else early),
            "profit_now": profit if matured else early}
    if x["type"] == "dps" and x["paid_count"] < x["months"]:
        out["next_due_at"] = _ms(x["started_at"] + timedelta(days=30 * x["paid_count"]))
    return out


def listed(c: db.Connection, owner: str) -> list[dict]:
    rows = c.execute("(SELECT * FROM savings WHERE owner = %(o)s AND status = 'active' ORDER BY started_at) UNION ALL "
                     "(SELECT * FROM savings WHERE owner = %(o)s AND status = 'closed' ORDER BY closed_at DESC LIMIT 5)", {"o": owner}).fetchall()
    return [view(x) for x in rows]


class Plan(BaseModel):
    type: Literal["dps", "fdr"]
    amount_poisha: int = Field(gt=0)  # each month's, for a DPS
    months: int


@router.post("/v1/savings", dependencies=FOR_APP, status_code=201)
def open_plan(p: Plan, request: Request, c: Conn, my: Mine):
    """A new plan, waiting for its first deposit: a payment with kind "savings" and this id as plan_id."""
    limit(request, "savings", most=30, seconds=3600)
    rates = _rates(p.type)
    if p.months not in rates:
        raise HTTPException(409, {"reason": "savings_term"})
    if p.type == "dps" and p.amount_poisha not in [t * 100 for t in RULE["dps_monthly_taka"]]:
        raise HTTPException(409, {"reason": "savings_amount"})
    if p.type == "fdr" and p.amount_poisha < RULE["fdr_min_taka"] * 100:
        raise HTTPException(409, {"reason": "fdr_min"})
    if p.amount_poisha > RULES["payments"]["max_taka"] * 100:
        raise HTTPException(409, {"reason": "limit"})
    if c.execute("SELECT count(*) AS n FROM savings WHERE owner = %s AND status = 'active'", (my.owner,)).fetchone()["n"] >= RULE["most"]:
        raise HTTPException(409, {"reason": "savings_most"})
    x = c.execute("INSERT INTO savings (owner, code, type, amount, months, rate_permille, expires_at) "
                  "VALUES (%s, %s, %s, %s, %s, %s, now() + make_interval(mins => %s)) RETURNING *",
                  (my.owner, code(), p.type, p.amount_poisha, p.months, rates[p.months], RULES["credit"]["offer_minutes"])).fetchone()
    return view(x)


def _why(x: dict | None, kind: str, amount: int) -> str | None:
    """Why this deposit or closing can't be, or None."""
    if not x:
        return "savings_changed"
    if kind == "savings_out":
        return None if x["status"] == "active" and amount == view(x)["payout_now"] else "savings_changed"
    if x["status"] == "new":
        return None if x["fresh"] and amount == x["amount"] else "savings_changed"
    if x["status"] != "active" or x["type"] != "dps" or amount != x["amount"]:
        return "savings_changed"
    return "savings_done" if x["paid_count"] >= x["months"] else None


def check(c: db.Connection, owner: str, kind: str, receiver: str, amount: int, plan: UUID | None) -> str:
    if receiver != BANK.phone:
        raise HTTPException(409, {"reason": "bank_changed"})
    db.ensure_account(c, BANK.phone, kind="merchant")
    x = c.execute("SELECT *, expires_at > now() AS fresh FROM savings WHERE id = %s AND owner = %s", (plan, owner)).fetchone() if plan else None
    if why := _why(x, kind, amount):
        raise HTTPException(409, {"reason": why})
    return f"savings:{x['id']}"


def settle(c: db.Connection, my: Me, kind: str, ref: str, amount: int) -> tuple[str, tuple[str, str, str, str]]:
    """Inside the payment: the deposit or the closing. Returns the history note and the notice."""
    from vigil import wallet
    x = c.execute("SELECT *, expires_at > now() AS fresh FROM savings WHERE id = %s AND owner = %s FOR UPDATE", (ref.split(":", 1)[1], my.owner)).fetchone()
    if why := _why(x, kind, amount):
        raise HTTPException(409, {"reason": why})
    nbn, nen = NAMES[x["type"]]
    note = f"{nen} {x['code']}"
    bn, en = wallet.money(amount)
    if kind == "savings_out":
        v = view(x)
        c.execute("UPDATE savings SET status = 'closed', closed_at = now(), payout = %s WHERE id = %s", (amount, x["id"]))
        pbn, pen = wallet.money(v["profit_now"])
        return note, ("সঞ্চয় তোলা হয়েছে", "Savings closed", f"{nbn} {x['code']} বন্ধ করে {bn} আপনার OmniPay-তে এসেছে। এর মধ্যে মুনাফা {pbn}।",
                      f"{nen} {x['code']} is closed and {en} came to your OmniPay, with {pen} of profit.")
    today = _day(datetime.now(timezone.utc))
    # A DPS instalment paid ahead earns from its own month, not from today: paying them all on the first day mustn't nearly double the profit.
    due = _day(x["started_at"] + timedelta(days=30 * x["paid_count"])) if x["started_at"] else today
    x = c.execute("UPDATE savings SET status = 'active', started_at = coalesce(started_at, now()), paid_count = paid_count + 1, paid = paid + %s, "
                  "deposit_days = deposit_days + %s WHERE id = %s RETURNING *", (amount, amount * max(today, due), x["id"])).fetchone()
    mbn, men = wallet.money(view(x)["maturity_value"])
    rate_en = f"{x['rate_permille'] / 10:g}%"
    if x["paid_count"] > 1:
        return note, ("সঞ্চয়ে জমা হয়েছে", "Savings deposit made", f"{nbn} {x['code']}: {_bn(x['months'])}টার মধ্যে {_bn(x['paid_count'])}টা কিস্তি জমা হয়েছে।",
                      f"{nen} {x['code']}: {x['paid_count']} of {x['months']} instalments are in.")
    if x["type"] == "dps":
        return note, ("ডিপিএস খোলা হয়েছে", "DPS opened",
                      f"{BANK.name_bn}-এ প্রতি মাসে {bn}, {_bn(x['months'])} মাস, বছরে {rate_en.translate(_BN)} মুনাফা। প্রথম কিস্তি জমা হয়েছে। সব কিস্তি দিলে শেষে পাবেন {mbn}।",
                      f"{en} a month for {x['months']} months at {BANK.name_en}, {rate_en} a year. The first instalment is in. Pay them all and you get {men} at the end.")
    return note, ("এফডিআর খোলা হয়েছে", "FDR opened",
                  f"{BANK.name_bn}-এ {bn} {_bn(x['months'])} মাসের জন্য রাখা হয়েছে, বছরে {rate_en.translate(_BN)} মুনাফা। মেয়াদ শেষে পাবেন {mbn}।",
                  f"{en} kept at {BANK.name_en} for {x['months']} months, {rate_en} a year. At the end you get {men}.")


_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")

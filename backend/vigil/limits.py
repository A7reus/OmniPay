"""How much one account may pay in a day and a month, per kind of payment (thresholds.yaml, limits:).

Counted from the account's own history, so each demo install has its own. Money that came back (a payment to someone who
never joined) doesn't count. The app shows what is left (snapshot "limits"), and the assistant reads it out.
"""
from __future__ import annotations

from datetime import datetime

from vigil import db
from vigil.bills import DHAKA
from vigil.config import RULES

LIMITS = RULES["limits"]
NAMES = {"send": ("টাকা পাঠানো", "Send money"), "payment": ("পেমেন্ট আর বিল", "Payments and bills"), "recharge": ("মোবাইল রিচার্জ", "Mobile recharge"),
         "add_money": ("অ্যাড মানি", "Add money"), "bank": ("ব্যাংকে পাঠানো", "Transfer to bank"), "cash_out": ("ক্যাশ আউট", "Cash out"), "cash_in": ("ক্যাশ ইন", "Cash in")}
# Which limit a payment counts against, by the history entry it makes and by the kind the app asks for.
GROUP = {"sent": "send", "send": "send", "payment": "payment", "bill": "payment", "purchase": "payment", "donation": "payment", "recharge": "recharge",
         "add_money": "add_money", "bank": "bank", "cash_out": "cash_out", "cash_in": "cash_in"}


def _starts() -> tuple[datetime, datetime]:
    now = datetime.now(DHAKA)
    day = now.replace(hour=0, minute=0, second=0, microsecond=0)
    return day, day.replace(day=1)


def used(c: db.Connection, owner: str, group: str) -> dict:
    day, month = _starts()
    types = [t for t, g in GROUP.items() if g == group and t in db.TYPES]
    row = c.execute(
        "SELECT coalesce(sum(amount) FILTER (WHERE created_at >= %(day)s), 0) AS day, count(*) FILTER (WHERE created_at >= %(day)s) AS day_count, "
        "coalesce(sum(amount), 0) AS month FROM entries WHERE owner = %(o)s AND type = ANY(%(t)s) AND status <> 'returned' AND created_at >= %(month)s",
        {"o": owner, "t": types, "day": day, "month": month}).fetchone()
    return {k: int(v) for k, v in row.items()}


def refusal(c: db.Connection, owner: str, kind: str, amount: int) -> str | None:
    """"day_limit" or "month_limit" if this payment would go over, else None."""
    group = GROUP.get(kind)
    if not group:
        return None
    rule, u = LIMITS[group], used(c, owner, group)
    if u["day"] + amount > rule["day_taka"] * 100 or u["day_count"] >= rule["day_count"]:
        return "day_limit"
    if u["month"] + amount > rule["month_taka"] * 100:
        return "month_limit"
    return None


def listed(c: db.Connection, owner: str) -> list[dict]:
    """What has been used and what is left today and this month, for each kind, in poisha."""
    out = []
    for group, rule in LIMITS.items():
        u = used(c, owner, group)
        bn, en = NAMES[group]
        out.append({"kind": group, "name_bn": bn, "name_en": en, "per_payment": RULES["payments"]["recharge_max_taka" if group == "recharge" else "max_taka"] * 100,
                    "day": rule["day_taka"] * 100, "day_used": u["day"], "day_count": rule["day_count"], "day_count_used": u["day_count"],
                    "month": rule["month_taka"] * 100, "month_used": u["month"]})
    return out

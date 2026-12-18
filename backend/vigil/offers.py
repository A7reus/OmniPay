"""Cashback offers, in demo money (thresholds.yaml, offers:). A payment that qualifies gets its cashback at once, once per period.

The reward is a credit from "OmniPay Rewards" in the owner's history, with a notice. Nothing has to be claimed or typed in.
"""
from __future__ import annotations

from datetime import datetime

from vigil import db
from vigil.bills import DHAKA
from vigil.config import RULES

OFFERS = RULES["offers"]
FROM = ("OmniPay রিওয়ার্ড", "OmniPay Rewards")


def _period(per: str) -> str:
    now = datetime.now(DHAKA)
    return now.strftime("%Y-%m-%d" if per == "day" else "%Y-%m")


def _amount(offer: dict, paid: int) -> int:
    if paid < offer["min_taka"] * 100:
        return 0
    if "flat_taka" in offer:
        return offer["flat_taka"] * 100
    return min(paid * offer["percent"] // 100, offer["max_taka"] * 100)


def reward(c: db.Connection, owner: str, kind: str, receiver: str, paid: int, txn: str) -> int:
    """Gives the cashback a payment earned, if any, and says so. Returns it in poisha. Called inside the payment's own transaction."""
    from vigil import wallet
    total = 0
    for o in OFFERS:
        amount = _amount(o, paid) if kind in o["kinds"] else 0
        if not amount or (o.get("merchant") and db.record(c, receiver)["kind"] != "merchant"):
            continue
        if not c.execute("INSERT INTO rewards (owner, offer, period, transaction_id, amount) VALUES (%s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
                         (owner, o["id"], _period(o["per"]), txn, amount)).rowcount:
            continue  # already had it this period
        c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (amount, owner))
        wallet._entry(c, owner, f"{txn}C", "cashback", *FROM, "", amount, o["id"], at=datetime.now(DHAKA))  # just after the payment, so it lists above it
        bn, en = wallet.money(amount)
        wallet.notice(c, owner, "ক্যাশব্যাক পেয়েছেন", "Cashback", f"{bn} ক্যাশব্যাক আপনার ব্যালান্সে যোগ হয়েছে। {o['bn']}", f"{en} cashback was added to your balance. {o['en']}")
        total += amount
    return total


def listed(c: db.Connection, owner: str) -> list[dict]:
    """Every offer, and whether this period's cashback has been had already."""
    had = {(r["offer"], r["period"]) for r in c.execute("SELECT offer, period FROM rewards WHERE owner = %s", (owner,)).fetchall()}
    return [{"id": o["id"], "bn": o["bn"], "en": o["en"], "kinds": o["kinds"], "per": o["per"], "used": (o["id"], _period(o["per"])) in had} for o in OFFERS]

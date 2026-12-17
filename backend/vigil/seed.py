"""Fictional accounts that match the app's demo user, so every kind of warning can be tried. Numbers are patterned as fake."""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

from psycopg import Connection

from vigil import db

ME = "01710000000"
CONTACTS = ["01710000101", "01810000102", "01910000103", "01610000104", "01510000105", "01310000106", "01410000107", "01720000108"]
SHOPS = ["01730000201", "01830000202", "01930000203"]
REPORTED, SCAMMER, FROZEN, COLLECTOR = "01740000301", "01840000302", "01940000303", "01640000304"

# The same history the app shows for the demo user: (days ago, sender, receiver, taka, kind)
PAST = [
    (0.1, CONTACTS[6], ME, 3000, "send"), (0.3, ME, SHOPS[2], 120, "payment"), (1.1, ME, CONTACTS[2], 500, "send"),
    (2, ME, ME, 50, "recharge"), (3.2, ME, SHOPS[0], 845, "payment"), (5, ME, CONTACTS[5], 2000, "send"),
    (6.2, CONTACTS[4], ME, 750, "send"), (8, ME, SHOPS[1], 430, "payment"), (10.1, ME, CONTACTS[0], 1000, "send"),
    (12, ME, CONTACTS[5], 100, "recharge"), (15, CONTACTS[1], ME, 1500, "send"), (18, ME, CONTACTS[3], 650, "send"),
    (21.2, ME, SHOPS[0], 1260, "payment"), (25, ME, ME, 200, "recharge"), (29, CONTACTS[6], ME, 5000, "send"),
]


def seed_demo(c: Connection) -> bool:
    if c.execute("SELECT 1 FROM accounts LIMIT 1").fetchone():
        return False
    now = datetime.now(timezone.utc)

    def ago(days: float) -> datetime:
        return now - timedelta(days=days)

    people = [f"0155000{n:04d}" for n in range(1, 13)]  # bystanders who reported or were tricked
    for phone in [ME, *CONTACTS, *people]:
        db.ensure_account(c, phone, ago(400))
    for phone in SHOPS:
        db.ensure_account(c, phone, ago(600), "merchant")
    for phone, age in ((REPORTED, 40), (SCAMMER, 12), (FROZEN, 60), (COLLECTOR, 20)):
        db.ensure_account(c, phone, ago(age))

    def pay(n: str, days: float, sender: str, receiver: str, taka: float, kind: str) -> None:
        c.execute("INSERT INTO transactions (id, sender, receiver, amount_poisha, kind, created_at) VALUES (%s, %s, %s, %s, %s, %s)",
                  (n, sender, receiver, int(taka * 100), kind, ago(days)))

    for i, (days, sender, receiver, taka, kind) in enumerate(PAST):
        pay(f"DEMO-{i:03d}", days, sender, receiver, taka, kind)

    def reported(phone: str, by: list[str]) -> None:
        for i, reporter in enumerate(by):
            pay(f"DEMO-{phone}-{i}", 9 + i, reporter, phone, 1500 + 700 * i, "send")
            c.execute("INSERT INTO reports (reporter, phone, category, created_at) VALUES (%s, %s, 'scam', %s)", (reporter, phone, ago(1 + i / 2)))

    reported(REPORTED, people[:3])
    reported(SCAMMER, people[:7])
    reported(FROZEN, people[:9])
    db.set_status(c, SCAMMER, "flagged", "Demo: several victims with the same fake prize story", "demo")
    db.set_status(c, FROZEN, "frozen", "Demo: confirmed scam account", "demo")
    pay("DEMO-LINK-1", 4, SCAMMER, COLLECTOR, 8000, "send")
    pay("DEMO-LINK-2", 5, FROZEN, COLLECTOR, 12000, "send")
    return True

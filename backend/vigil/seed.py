"""Fictional data: what a new account starts with, and accounts with bad records, so every kind of warning can be tried.
Numbers are patterned as fake."""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

from psycopg import Connection

from vigil import db

ME = "01710000000"
CONTACTS = ["01710000101", "01810000102", "01910000103", "01610000104", "01510000105", "01310000106", "01410000107", "01720000108"]
SHOPS = ["01730000201", "01830000202", "01930000203"]
REPORTED, SCAMMER, FROZEN, COLLECTOR = "01740000301", "01840000302", "01940000303", "01640000304"
# The demo account's world: it can pay these, and only these, as if they had OmniPay accounts.
WORLD = frozenset([*CONTACTS, *SHOPS, REPORTED, SCAMMER, FROZEN, COLLECTOR])

NAMES = dict(zip(CONTACTS + SHOPS, [
    ("রহিম", "Rahim"), ("রহিম উদ্দিন", "Rahim Uddin"), ("করিম", "Karim"), ("ফাতেমা", "Fatema"), ("সুমি", "Sumi"), ("আম্মু", "Ammu"), ("আব্বু", "Abbu"),
    ("নাসরিন আক্তার", "Nasrin Akter"), ("মায়ের দোয়া স্টোর", "Mayer Doa Store"), ("সেবা ফার্মেসি", "Sheba Pharmacy"), ("বটতলা ক্যান্টিন", "Bottola Canteen"),
]))

# What every new account starts with, newest first: (days ago, type, other number, taka, note). ME stands for the owner's own number.
START_POISHA = 12_450_75
STARTER = [
    (0.125, "received", CONTACTS[6], 3000, "হাতখরচ"), (0.3, "payment", SHOPS[2], 120, None), (1.1, "sent", CONTACTS[2], 500, None),
    (2, "recharge", ME, 50, None), (3.2, "payment", SHOPS[0], 845, None), (5, "sent", CONTACTS[5], 2000, "বাজার খরচ"),
    (6.2, "received", CONTACTS[4], 750, None), (8, "payment", SHOPS[1], 430, None), (10.1, "sent", CONTACTS[0], 1000, None),
    (12, "recharge", CONTACTS[5], 100, None), (15, "received", CONTACTS[1], 1500, None), (18, "sent", CONTACTS[3], 650, None),
    (21.2, "payment", SHOPS[0], 1260, None), (25, "recharge", ME, 200, None), (29, "received", CONTACTS[6], 5000, None),
]
# The same history in the fraud records of the shared demo number: (days ago, sender, receiver, taka, kind)
PAST = [(days, other, ME, taka, "send") if kind == "received" else (days, ME, other, taka, "send" if kind == "sent" else kind)
        for days, kind, other, taka, _ in STARTER]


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

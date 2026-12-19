"""Money in and out of the wallet: a sample bank account and card, sample cash agents, and sample remittance from abroad.

Everything here is fictional: কদম ব্যাংক (Kadam Bank), the agent shops and the money transfer companies. Each account gets its
own linked Kadam Bank account and debit card, with a sample balance kept here, so "add money" and "transfer to bank" move
money between two places the owner can see, and never make any from nothing.

- Add money (bank or card to wallet) and transfer to bank go through the usual check, yes and identity check (wallet.transfer).
- Cash out at an agent too, with a fee. The cash itself is the agent's business.
- Cash in is the agent's side: in this demo the owner asks a sample agent to send it. Money only comes in, so it needs no check.
- A sample remittance can arrive once a day, with the government's 2.5% incentive on top.
"""
from __future__ import annotations

import hashlib
import secrets
from dataclasses import dataclass
from datetime import datetime
from typing import Literal

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, Field

from vigil import db
from vigil.access import FOR_APP, Conn, Phone, limit
from vigil.bills import DHAKA, SINCE
from vigil.config import RULES
from vigil.wallet import Mine

router = APIRouter()
RULE = RULES["banking"]
_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")


@dataclass(frozen=True)
class Place:
    key: str
    phone: str
    name_bn: str
    name_en: str


BANK = Place("kadam", "01593000701", "কদম ব্যাংক", "Kadam Bank")


@dataclass(frozen=True)
class Agent:
    key: str
    phone: str
    name_bn: str
    name_en: str
    area_bn: str
    area_en: str
    lat: float
    lng: float
    opens: int = 8  # hour, Bangladesh time; 0 to 24 is open day and night
    closes: int = 22


AGENTS = (
    Agent("a01", "01594000801", "নিউ সততা টেলিকম", "New Shototha Telecom", "মিরপুর ১০", "Mirpur 10", 23.8069, 90.3687),
    Agent("a02", "01594000802", "বন্ধু স্টোর", "Bondhu Store", "ধানমন্ডি ২৭", "Dhanmondi 27", 23.7561, 90.3747, 9, 21),
    Agent("a03", "01594000803", "গুলশান মোবাইল পয়েন্ট", "Gulshan Mobile Point", "গুলশান ১", "Gulshan 1", 23.7806, 90.4167, 10, 22),
    Agent("a04", "01594000804", "তিন রাস্তা স্টোর", "Tin Rasta Store", "মহাখালী", "Mohakhali", 23.7779, 90.4052),
    Agent("a05", "01594000805", "মতিঝিল মানি কর্নার", "Motijheel Money Corner", "মতিঝিল", "Motijheel", 23.7330, 90.4172, 9, 20),
    Agent("a06", "01594000806", "উত্তরা ডিজিটাল সেবা", "Uttara Digital Sheba", "উত্তরা ৭", "Uttara Sector 7", 23.8701, 90.3990),
    Agent("a07", "01594000807", "ফার্মগেট ফোন হাউস", "Farmgate Phone House", "ফার্মগেট", "Farmgate", 23.7577, 90.3895, 0, 24),  # open day and night
    Agent("a08", "01594000808", "ঘাটপাড় স্টোর", "Ghatpar Store", "সদরঘাট", "Sadarghat", 23.7055, 90.4110, 7, 21),
    Agent("a09", "01594000809", "জিইসি মোড় টেলিকম", "GEC Mor Telecom", "চট্টগ্রাম", "Chattogram", 22.3590, 91.8217, 0, 24),
    Agent("a10", "01594000810", "সুরমা পাড় স্টোর", "Surma Par Store", "সিলেট", "Sylhet", 24.8960, 91.8687),
)
AGENT_BY_PHONE = {a.phone: a for a in AGENTS}


@dataclass(frozen=True)
class Partner:
    key: str
    name_bn: str
    name_en: str
    city_bn: str
    city_en: str
    currency: str
    rate: float  # taka for one unit, a sample rate
    amount: int  # what the sample sender sends, in that currency
    sender_bn: str
    sender_en: str


PARTNERS = (
    Partner("morupoth", "মরুপথ রেমিট", "Morupoth Remit", "দুবাই", "Dubai", "AED", 33.10, 500, "রফিকুল ইসলাম", "Rafiqul Islam"),
    Partner("sagorpar", "সাগরপাড় মানি", "Sagorpar Money", "কুয়ালালামপুর", "Kuala Lumpur", "MYR", 27.40, 600, "জসিম উদ্দিন", "Jashim Uddin"),
    Partner("duradesh", "দূরদেশ এক্সচেঞ্জ", "Duradesh Exchange", "রিয়াদ", "Riyadh", "SAR", 32.60, 450, "শফিক মিয়া", "Shafiq Mia"),
)
PARTNER_BY_KEY = {p.key: p for p in PARTNERS}
REMIT_FROM = "01595000901"  # the companies' common account, in the fraud records


def is_open(a: Agent, now: datetime | None = None) -> bool:
    hour = (now or datetime.now(DHAKA)).hour
    return a.opens <= hour < a.closes


def _agent(a: Agent) -> dict:
    return {"key": a.key, "phone": a.phone, "name_bn": a.name_bn, "name_en": a.name_en, "area_bn": a.area_bn, "area_en": a.area_en,
            "lat": a.lat, "lng": a.lng, "opens": a.opens, "closes": a.closes, "open_now": is_open(a)}


def _partner(p: Partner) -> dict:
    taka = round(p.amount * p.rate * 100)
    return {"key": p.key, "name_bn": p.name_bn, "name_en": p.name_en, "city_bn": p.city_bn, "city_en": p.city_en, "currency": p.currency,
            "rate": p.rate, "sample_amount": p.amount, "sample_poisha": taka, "sample_incentive_poisha": incentive(taka)}


@router.get("/v1/banking", dependencies=FOR_APP)
def catalogue():
    """The same for everyone: the bank, the agents (the app sorts them by distance itself, so the phone's location stays on the phone),
    the remittance companies and the fees."""
    return {"bank": {"phone": BANK.phone, "name_bn": BANK.name_bn, "name_en": BANK.name_en}, "agents": [_agent(a) for a in AGENTS],
            "partners": [_partner(p) for p in PARTNERS], "cash_out_fee_permille": RULE["cash_out_fee_permille"],
            "cash_in_min_poisha": RULE["cash_in_min_taka"] * 100, "incentive_permille": RULE["incentive_permille"]}


def fee(amount: int) -> int:
    """The cash-out charge, rounded up to the next poisha."""
    return -(-amount * RULE["cash_out_fee_permille"] // 1000)


def incentive(amount: int) -> int:
    return amount * RULE["incentive_permille"] // 1000


def _percent() -> tuple[str, str]:
    """2.5% as Bangla and English."""
    en = f"{RULE['incentive_permille'] / 10:g}%"
    return en.translate(_BN), en


# ---- The linked bank account ----

def _digits(owner: str, n: int, salt: str) -> str:
    return str(int(hashlib.sha256(f"{salt}:{owner}".encode()).hexdigest(), 16))[:n]


def link(c: db.Connection, owner: str) -> dict:
    """The owner's sample Kadam Bank account and card, opened the first time they are needed."""
    c.execute("INSERT INTO bank_links (owner, account, card, balance) VALUES (%s, %s, %s, %s) ON CONFLICT DO NOTHING",
              (owner, "2050" + _digits(owner, 9, "account"), _digits(owner, 4, "card"), RULE["bank_start_taka"] * 100))
    return c.execute("SELECT account, card, balance FROM bank_links WHERE owner = %s", (owner,)).fetchone()


def shown(c: db.Connection, owner: str) -> dict:
    """For GET /v1/me. Only the last digits, as a bank's own app would show them."""
    b = link(c, owner)
    return {"phone": BANK.phone, "name_bn": BANK.name_bn, "name_en": BANK.name_en, "account": b["account"][-4:], "card": b["card"], "balance": b["balance"]}


def source_name(c: db.Connection, owner: str, source: str) -> tuple[str, str]:
    """What the history says the money came from or went to: "account ••4721" or "card ••9012"."""
    b = link(c, owner)
    last = b["account"][-4:] if source == "account" else b["card"]
    return (f"হিসাব ••{last.translate(_BN)}", f"account ••{last}") if source == "account" else (f"ডেবিট কার্ড ••{last.translate(_BN)}", f"debit card ••{last}")


def note(c: db.Connection, owner: str, source: str) -> str:
    """The history entry's note, the same in both languages, as bank statements write it: "A/C ••4721" or "Card ••9012"."""
    b = link(c, owner)
    return f"A/C ••{b['account'][-4:]}" if source == "account" else f"Card ••{b['card']}"


def take(c: db.Connection, owner: str, amount: int) -> None:
    """From the bank account to the wallet. 409 bank_balance if the account hasn't got it."""
    link(c, owner)
    if not c.execute("UPDATE bank_links SET balance = balance - %s WHERE owner = %s AND balance >= %s", (amount, owner, amount)).rowcount:
        raise HTTPException(409, {"reason": "bank_balance"})


def give(c: db.Connection, owner: str, amount: int) -> None:
    link(c, owner)
    c.execute("UPDATE bank_links SET balance = balance + %s WHERE owner = %s", (amount, owner))


def check(c: db.Connection, owner: str, kind: str, receiver: str, amount: int, source: str | None) -> str | None:
    """Before the yes: is this the bank, or an agent, and has the bank account got the money? Returns the assessment's ref."""
    if kind in ("add_money", "bank"):
        db.ensure_account(c, BANK.phone, SINCE, kind="merchant")
        if receiver != BANK.phone:
            raise HTTPException(409, {"reason": "bank_changed"})
        if kind == "add_money":
            if source not in ("account", "card"):
                raise HTTPException(422, "Add money needs the source: account or card")
            if link(c, owner)["balance"] < amount:
                raise HTTPException(409, {"reason": "bank_balance"})
            return f"bank:{source}"
        return "bank:account"
    if kind == "cash_out" and receiver not in AGENT_BY_PHONE:
        raise HTTPException(409, {"reason": "not_agent"})
    if kind == "cash_out" and not is_open(AGENT_BY_PHONE[receiver]):
        raise HTTPException(409, {"reason": "agent_closed"})
    db.ensure_account(c, receiver, SINCE, kind="merchant")  # a long-standing bank or agent shop, not a suspicious new account
    return None


# ---- Money that only comes in ----

def _credit(c: db.Connection, owner: str, phone: str, kind: str, sender: str, name: tuple[str, str], amount: int, note: str | None) -> str:
    from vigil import wallet
    wallet.ensure(c, owner, phone)
    c.execute("SELECT 1 FROM wallets WHERE owner = %s FOR UPDATE", (owner,))
    for p in sorted({sender, phone}):
        db.ensure_account(c, p, SINCE if p == sender else None, kind="merchant" if p == sender else "personal")
    while not c.execute("INSERT INTO transactions (id, sender, receiver, amount_poisha, kind) VALUES (%s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
                        (ident := wallet._new_id(), sender, phone, amount, kind)).rowcount:
        pass
    c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (amount, owner))
    wallet._entry(c, owner, ident, kind, *name, sender, amount, note)
    return ident


class CashIn(BaseModel):
    agent: Phone
    amount_poisha: int = Field(gt=0)


@router.post("/v1/cash-in", dependencies=FOR_APP, status_code=201)
def cash_in(r: CashIn, request: Request, c: Conn, my: Mine):
    """A sample agent puts cash into the wallet. In real life the owner hands over the cash and the agent sends it; here the owner asks."""
    from vigil import limits, push, wallet
    limit(request, "cash_in", most=20, seconds=3600)
    a = AGENT_BY_PHONE.get(r.agent)
    if not a:
        raise HTTPException(409, {"reason": "not_agent"})
    if not is_open(a):
        raise HTTPException(409, {"reason": "agent_closed"})
    if r.amount_poisha < RULE["cash_in_min_taka"] * 100:
        raise HTTPException(409, {"reason": "cash_in_min"})
    if r.amount_poisha > RULES["payments"]["max_taka"] * 100:
        raise HTTPException(409, {"reason": "limit"})
    wallet.ensure(c, my.owner, my.phone)
    c.execute("SELECT pg_advisory_xact_lock(hashtextextended(%s, 0))", (f"pay:{my.owner}",))  # one at a time, as payments are
    if why := limits.refusal(c, my.owner, "cash_in", r.amount_poisha):
        raise HTTPException(409, {"reason": why})
    ident = _credit(c, my.owner, my.phone, "cash_in", a.phone, (a.name_bn, a.name_en), r.amount_poisha, None)
    bn, en = wallet.money(r.amount_poisha)
    body = (f"{a.name_bn} ({a.area_bn}) থেকে {bn} ক্যাশ ইন হয়েছে", f"{en} cashed in at {a.name_en}, {a.area_en}")
    wallet.notice(c, my.owner, "ক্যাশ ইন সফল", "Cash in successful", *body)
    push.news(my.owner, "ক্যাশ ইন সফল", "Cash in successful", *body)
    return {"transaction_id": ident, **wallet._paid(c, my, ident)}


class Remit(BaseModel):
    partner: Literal["morupoth", "sagorpar", "duradesh"] | None = None


@router.post("/v1/remittance/sample", dependencies=FOR_APP, status_code=201)
def sample_remittance(r: Remit, request: Request, c: Conn, my: Mine):
    """Money from a sample relative abroad, through a sample company, with the 2.5% incentive. Once a day (Bangladesh time)."""
    from vigil import push, wallet
    limit(request, "remit", most=10, seconds=3600)
    wallet.ensure(c, my.owner, my.phone)
    c.execute("SELECT 1 FROM wallets WHERE owner = %s FOR UPDATE", (my.owner,))  # so two taps can't both get today's
    today = datetime.now(DHAKA).replace(hour=0, minute=0, second=0, microsecond=0)
    if c.execute("SELECT 1 FROM entries WHERE owner = %s AND type = 'remittance' AND created_at >= %s", (my.owner, today)).fetchone():
        raise HTTPException(409, {"reason": "remit_today"})
    p = PARTNER_BY_KEY[r.partner] if r.partner else secrets.choice(PARTNERS)
    amount = round(p.amount * p.rate * 100)
    extra = incentive(amount)
    note = f"{p.currency} {p.amount} × ৳{p.rate:.2f}"
    ident = _credit(c, my.owner, my.phone, "remittance", REMIT_FROM, (f"{p.sender_bn}, {p.name_bn}", f"{p.sender_en}, {p.name_en}"), amount, note)
    c.execute("UPDATE wallets SET balance = balance + %s WHERE owner = %s", (extra, my.owner))
    pbn, pen = _percent()
    wallet._entry(c, my.owner, f"{ident}I", "incentive", "সরকারি প্রণোদনা", "Government incentive", REMIT_FROM, extra, pen,
                  at=datetime.now(DHAKA))  # just after, so it lists above the remittance
    bn, en = wallet.money(amount)
    ibn, ien = wallet.money(extra)
    body = (f"{p.city_bn} থেকে {p.sender_bn} {p.name_bn}-এর মাধ্যমে {bn} পাঠিয়েছেন। সাথে {pbn} সরকারি প্রণোদনা {ibn}।",
            f"{p.sender_en} sent {en} from {p.city_en} through {p.name_en}, plus a {pen} government incentive of {ien}.")
    wallet.notice(c, my.owner, "রেমিট্যান্স এসেছে", "Remittance received", *body)
    push.news(my.owner, "রেমিট্যান্স এসেছে", "Remittance received", *body)
    return {"transaction_id": ident, "incentive_poisha": extra, **wallet._paid(c, my, ident)}

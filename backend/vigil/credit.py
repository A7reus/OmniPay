"""Kadam Bank's sample credit score and loans. Everything is fictional and the money is demo money.

The score is worked out from the account's own history every time it is asked for, so it always says why it is what it is:
how long the account has been used, money coming in, bills and payments, loans repaid on time, savings and the balance. A report
or a flag against the number takes points away. The score decides how much can be borrowed (thresholds.yaml, credit:).

A loan is two steps, like an order in the store: POST /v1/loans makes an offer for an amount and a number of months, and the
offer is taken through the usual check, yes and identity check (kind "loan", wallet.transfer), money that comes in from the bank.
Repaying is a payment to the bank (kind "loan_repay"). Interest is charged for each month started, so paying early costs less.
One loan at a time. A month here is 30 days.
"""
from __future__ import annotations

import secrets
from datetime import datetime, timedelta, timezone
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request
from pydantic import BaseModel, Field

from vigil import db
from vigil.access import FOR_APP, Conn, limit
from vigil.banking import BANK
from vigil.config import RULES
from vigil.wallet import Me, Mine

router = APIRouter()
RULE = RULES["credit"]
MONTH = timedelta(days=30)
_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")
INCOME = ["received", "remittance", "cash_in"]


def _bn(n: int | str) -> str:
    return str(n).translate(_BN)


def code() -> str:
    return "".join(secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(6))


# ---- The score ----

def _factor(key: str, points: int, most: int, name: tuple[str, str], said: tuple[str, str]) -> dict:
    return {"key": key, "points": points, "max": most, "name_bn": name[0], "name_en": name[1], "said_bn": said[0], "said_en": said[1]}


TIPS = {
    "history": ("OmniPay যত দিন ব্যবহার করবেন, স্কোর তত বাড়বে।", "Your score grows the longer you use OmniPay."),
    "income": ("নিয়মিত টাকা OmniPay-তে আনুন: বেতন, রেমিট্যান্স বা ক্যাশ ইন।", "Bring money in regularly: pay, remittance or cash in."),
    "payments": ("বিল OmniPay দিয়ে দিন।", "Pay your bills with OmniPay."),
    "loans": ("ছোট একটা লোন নিয়ে সময়মতো শোধ করুন।", "Take a small loan and repay it on time."),
    "savings": ("একটা DPS বা FDR খুলুন।", "Open a DPS or an FDR."),
    "balance": ("ব্যালান্সে কিছু টাকা রেখে দিন।", "Keep some money in your balance."),
    "overdue": ("বাকি পড়া কিস্তিটা দিয়ে দিন।", "Pay the loan instalment that's overdue."),
    "record": ("আপনার নম্বরে অভিযোগ আছে। ভুল হলে OmniPay-কে জানান।", "Your number has been reported. If that's a mistake, tell OmniPay."),
}


def score(c: db.Connection, my: Me) -> dict:
    """The score, its band, each part of it in plain words, and what would raise it."""
    from vigil import savings, wallet
    wallet.ensure(c, my.owner, my.phone)
    e = c.execute(
        "SELECT min(created_at) AS first, "
        "count(*) FILTER (WHERE type = ANY(%(in)s) AND created_at > now() - interval '90 days') AS income, "
        "count(DISTINCT floor(extract(epoch FROM now() - created_at) / 2592000)) FILTER (WHERE type = ANY(%(in)s) AND created_at > now() - interval '90 days') AS income_months, "
        "count(*) FILTER (WHERE type = 'bill' AND created_at > now() - interval '180 days') AS bills, "
        "count(*) FILTER (WHERE type IN ('payment', 'purchase', 'recharge') AND created_at > now() - interval '180 days') AS payments "
        "FROM entries WHERE owner = %(o)s AND status = 'done'", {"o": my.owner, "in": INCOME}).fetchone()
    days = int((datetime.now(timezone.utc) - e["first"]).total_seconds() // 86400) if e["first"] else 0
    balance = c.execute("SELECT balance FROM wallets WHERE owner = %s", (my.owner,)).fetchone()["balance"]
    loans = c.execute("SELECT * FROM loans WHERE owner = %s AND status IN ('active', 'repaid')", (my.owner,)).fetchall()
    repaid = sum(1 for x in loans if x["status"] == "repaid")
    overdue = any(view(x)["overdue"] for x in loans if x["status"] == "active")
    plans = c.execute("SELECT count(*) AS n, coalesce(sum(paid), 0) AS paid FROM savings WHERE owner = %s AND status = 'active'", (my.owner,)).fetchone()
    record = db.record(c, my.phone)
    penalty = 50 * min(record["reports"], 4) + {"flagged": 200, "frozen": 300}.get(record["status"], 0)

    bal_bn, bal_en = wallet.money(balance)
    saved_bn, saved_en = wallet.money(plans["paid"])
    factors = [
        _factor("history", min(80, 20 + days * 60 // 180) if e["first"] else 0, 80, ("কত দিনের লেনদেন", "History"),
                (f"{_bn(days)} দিন ধরে OmniPay ব্যবহার করছেন", f"{days} days of history")),
        _factor("income", min(3, e["income_months"]) * 30 + min(30, e["income"] * 3), 120, ("টাকা আসা", "Money coming in"),
                (f"গত ৯০ দিনে {_bn(e['income'])} বার টাকা এসেছে", f"Money came in {e['income']} times in the last 90 days")),
        _factor("payments", min(100, e["bills"] * 20 + e["payments"] * 5), 100, ("বিল আর পেমেন্ট", "Bills and payments"),
                (f"৬ মাসে {_bn(e['bills'])}টা বিল আর {_bn(e['payments'])}টা পেমেন্ট", f"{e['bills']} bills and {e['payments']} payments in 6 months")),
        _factor("loans", 0 if overdue else min(150, 75 + 40 * repaid), 150, ("লোন", "Loans"),
                ("একটা কিস্তি বাকি পড়েছে", "An instalment is overdue") if overdue else
                (f"{_bn(repaid)}টা লোন শোধ করেছেন", f"{repaid} loan{'s' if repaid != 1 else ''} repaid") if repaid else
                ("এখনো কোনো লোন শোধ করেননি", "No loans repaid yet")),
        _factor("savings", min(80, 40 + plans["paid"] // 500_00 * 4) if plans["n"] else 0, 80, ("সঞ্চয়", "Savings"),
                (f"{_bn(plans['n'])}টা সঞ্চয় চালু, জমা {saved_bn}", f"{plans['n']} savings plan{'s' if plans['n'] != 1 else ''}, {saved_en} saved") if plans["n"] else
                ("কোনো সঞ্চয় চালু নেই", "No savings plan")),
        _factor("balance", min(70, balance * 70 // 10_000_00), 70, ("ব্যালান্স", "Balance"), (f"ব্যালান্স {bal_bn}", f"Balance {bal_en}")),
        _factor("record", -penalty, 0, ("অভিযোগ", "Reports"),
                ("আপনার নম্বরে অভিযোগ আছে", "Your number has been reported") if penalty else ("কোনো অভিযোগ নেই", "No reports against you")),
    ]
    total = max(RULE["score_min"], min(RULE["score_max"], RULE["score_min"] + sum(f["points"] for f in factors)))
    weakest = sorted((f for f in factors if f["max"]), key=lambda f: f["points"] / f["max"])
    tips = (["record"] if penalty else []) + (["overdue"] if overdue else []) + [f["key"] for f in weakest if f["points"] < f["max"]]
    band = next(b for b in BANDS if total >= b[0])
    can, nxt = limit_for(total)
    active = next((x for x in loans if x["status"] == "active"), None)
    return {
        "score": total, "min": RULE["score_min"], "max": RULE["score_max"], "band": band[1], "band_bn": band[2], "band_en": band[3],
        "factors": factors, "tips": [{"bn": TIPS[k][0], "en": TIPS[k][1]} for k in dict.fromkeys(tips)][:2],
        "loan": {"limit": 0 if active else can, "score_limit": can, "active": active is not None, "min": RULE["loan_min_taka"] * 100,
                 "months": RULE["loan_months"], "rate_permille": RULE["loan_rate_permille"], **({"next": nxt} if nxt else {})},
        "savings": savings.terms(),
    }


BANDS = ((700, "very_good", "খুব ভালো", "very good"), (600, "good", "ভালো", "good"), (500, "fair", "মোটামুটি", "fair"), (0, "low", "দুর্বল", "low"))


def limit_for(points: int) -> tuple[int, dict | None]:
    """How much this score may borrow, and the next step up: the score that would allow more, and how much."""
    bands = sorted(RULE["loan_bands"], key=lambda b: b["score"])
    can = max((b["taka"] * 100 for b in bands if points >= b["score"]), default=0)
    up = next((b for b in bands if b["score"] > points), None)
    return can, ({"score": up["score"], "limit": up["taka"] * 100} if up else None)


@router.get("/v1/credit", dependencies=FOR_APP)
def credit(c: Conn, my: Mine):
    return score(c, my)


# ---- Loans ----

def _interest_month(x: dict) -> int:
    return -(-x["principal"] * x["rate_permille"] // 12000)


def view(x: dict, now: datetime | None = None) -> dict:
    """What the app shows of a loan: what it costs, what is paid, what is due next and what would settle it today."""
    now = now or datetime.now(timezone.utc)
    im = _interest_month(x)
    total = x["principal"] + im * x["months"]
    instalment = -(-total // x["months"])
    out = {"id": str(x["id"]), "code": x["code"], "principal": x["principal"], "months": x["months"], "rate_permille": x["rate_permille"],
           "interest": im * x["months"], "total": total, "instalment": instalment, "paid": x["paid"], "status": x["status"],
           "created_at": _ms(x["created_at"]), "started_at": _ms(x["started_at"]), "closed_at": _ms(x["closed_at"]), "overdue": False}
    if x["status"] != "active":
        return out
    started = max(1, min(x["months"], -(-int((now - x["started_at"]).total_seconds()) // int(MONTH.total_seconds()))))
    payoff = max(0, x["principal"] + im * started - x["paid"])
    n = next(n for n in range(1, x["months"] + 1) if x["paid"] < min(total, instalment * n))
    due_at = x["started_at"] + MONTH * n
    return {**out, "payoff": payoff, "saved": total - x["paid"] - payoff, "due_number": n, "due_at": _ms(due_at),
            "due": min(min(total, instalment * n) - x["paid"], payoff), "overdue": now > due_at}


def _ms(t: datetime | None) -> int | None:
    return int(t.timestamp() * 1000) if t else None


def listed(c: db.Connection, owner: str) -> list[dict]:
    """The loan running now and the last few repaid, for the snapshot."""
    rows = c.execute("(SELECT * FROM loans WHERE owner = %(o)s AND status = 'active') UNION ALL "
                     "(SELECT * FROM loans WHERE owner = %(o)s AND status = 'repaid' ORDER BY closed_at DESC LIMIT 5)", {"o": owner}).fetchall()
    return [view(x) for x in rows]


class Loan(BaseModel):
    amount_poisha: int = Field(gt=0)
    months: int


@router.post("/v1/loans", dependencies=FOR_APP, status_code=201)
def offer(r: Loan, request: Request, c: Conn, my: Mine):
    """An offer for this amount and term, at this score. Taken like a payment, with kind "loan" and its id as plan_id."""
    limit(request, "loans", most=30, seconds=3600)
    if r.months not in RULE["loan_months"]:
        raise HTTPException(409, {"reason": "loan_term"})
    c.execute("SELECT 1 FROM wallets WHERE owner = %s FOR UPDATE", (my.owner,))
    if c.execute("SELECT 1 FROM loans WHERE owner = %s AND status = 'active'", (my.owner,)).fetchone():
        raise HTTPException(409, {"reason": "loan_active"})
    if r.amount_poisha < RULE["loan_min_taka"] * 100:
        raise HTTPException(409, {"reason": "loan_min"})
    can = score(c, my)["loan"]["limit"]
    if r.amount_poisha > can:
        raise HTTPException(409, {"reason": "loan_limit", "limit": can})
    x = c.execute("INSERT INTO loans (owner, code, principal, months, rate_permille, expires_at) "
                  "VALUES (%s, %s, %s, %s, %s, now() + make_interval(mins => %s)) RETURNING *",
                  (my.owner, code(), r.amount_poisha, r.months, RULE["loan_rate_permille"], RULE["offer_minutes"])).fetchone()
    return view(x)


def check(c: db.Connection, owner: str, kind: str, receiver: str, amount: int, plan: UUID | None) -> str:
    """Before the yes. Returns the assessment's ref."""
    if receiver != BANK.phone:
        raise HTTPException(409, {"reason": "bank_changed"})
    db.ensure_account(c, BANK.phone, kind="merchant")
    x = c.execute("SELECT *, expires_at > now() AS fresh FROM loans WHERE id = %s AND owner = %s", (plan, owner)).fetchone() if plan else None
    if kind == "loan":
        if not x or x["status"] != "offered" or not x["fresh"] or x["principal"] != amount:
            raise HTTPException(409, {"reason": "loan_changed"})
        if c.execute("SELECT 1 FROM loans WHERE owner = %s AND status = 'active'", (owner,)).fetchone():
            raise HTTPException(409, {"reason": "loan_active"})
    else:
        if not x or x["status"] != "active":
            raise HTTPException(409, {"reason": "loan_changed"})
        if amount > view(x)["payoff"]:
            raise HTTPException(409, {"reason": "loan_amount", "payoff": view(x)["payoff"]})
    return f"loan:{x['id']}"


def settle(c: db.Connection, my: Me, kind: str, ref: str, amount: int, ident: str) -> tuple[str, tuple[str, str, str, str]]:
    """Inside the payment, before the money moves: the loan starts, or takes the repayment. Returns the history note and the notice."""
    from vigil import wallet
    x = c.execute("SELECT * FROM loans WHERE id = %s AND owner = %s FOR UPDATE", (ref.split(":", 1)[1], my.owner)).fetchone()
    if kind == "loan":
        if not x or x["status"] != "offered" or c.execute("SELECT 1 FROM loans WHERE owner = %s AND status = 'active'", (my.owner,)).fetchone():
            raise HTTPException(409, {"reason": "loan_changed"})
        x = c.execute("UPDATE loans SET status = 'active', started_at = now(), transaction_id = %s WHERE id = %s RETURNING *", (ident, x["id"])).fetchone()
        v = view(x)
        bn, en = wallet.money(amount)
        tbn, ten = wallet.money(v["total"])
        ibn, ien = wallet.money(v["due"])
        when = x["started_at"] + MONTH
        body = (f"{BANK.name_bn} থেকে {bn} লোন এসেছে। {_bn(x['months'])} মাসে মোট {tbn} শোধ করবেন। প্রথম কিস্তি {ibn}, {_bn(when.day)} {_MONTHS_BN[when.month - 1]}-এর মধ্যে।",
                f"{en} borrowed from {BANK.name_en}. Repay {ten} in all over {x['months']} month{'s' if x['months'] != 1 else ''}. "
                f"The first instalment of {ien} is due by {when.day} {when:%B}.")
        return f"Loan {x['code']}", ("লোন পেয়েছেন", "Loan received", *body)
    if not x or x["status"] != "active":
        raise HTTPException(409, {"reason": "loan_changed"})
    payoff = view(x)["payoff"]
    if amount > payoff:
        raise HTTPException(409, {"reason": "loan_amount", "payoff": payoff})
    done = amount == payoff
    x = c.execute("UPDATE loans SET paid = paid + %s, status = CASE WHEN %s THEN 'repaid' ELSE status END, closed_at = CASE WHEN %s THEN now() END "
                  "WHERE id = %s RETURNING *", (amount, done, done, x["id"])).fetchone()
    bn, en = wallet.money(amount)
    if done:
        return f"Loan {x['code']}", ("লোন শোধ হয়েছে", "Loan repaid", f"{bn} দিয়ে {BANK.name_bn}-এর লোন পুরো শোধ হয়েছে। এতে আপনার ক্রেডিট স্কোর বাড়বে।",
                                     f"{en} paid, and your {BANK.name_en} loan is repaid in full. That raises your credit score.")
    lbn, len_ = wallet.money(view(x)["payoff"])
    return f"Loan {x['code']}", ("কিস্তি দেওয়া হয়েছে", "Loan payment made", f"লোনের {bn} দেওয়া হয়েছে। আজ পুরো শোধ করতে লাগবে {lbn}।",
                                 f"{en} paid towards your loan. {len_} would settle it today.")


_MONTHS_BN = ("জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন", "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর")

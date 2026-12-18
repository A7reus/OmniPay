"""Paying bills to sample companies. They are made up, like the money: no real bill is paid and no real company is named.

Any account number of the right length has a bill for last month. Its amount and the customer's name come from the number
itself, so the same number always shows the same bill, until it is paid. Each bill can be paid once.
The app keeps the same list of billers (Biller in the app's Models.kt).
"""
from __future__ import annotations

import hashlib
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Literal

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field

from vigil import db
from vigil.access import FOR_APP, Conn
from vigil.wallet import Mine

router = APIRouter()
DHAKA = timezone(timedelta(hours=6))
_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")
MONTHS = [("জানুয়ারি", "January"), ("ফেব্রুয়ারি", "February"), ("মার্চ", "March"), ("এপ্রিল", "April"), ("মে", "May"), ("জুন", "June"),
          ("জুলাই", "July"), ("আগস্ট", "August"), ("সেপ্টেম্বর", "September"), ("অক্টোবর", "October"), ("নভেম্বর", "November"), ("ডিসেম্বর", "December")]
CUSTOMERS = [("মোঃ আব্দুল করিম", "Md. Abdul Karim"), ("নাসিমা বেগম", "Nasima Begum"), ("রফিকুল ইসলাম", "Rafiqul Islam"), ("শাহানা পারভীন", "Shahana Parvin"),
             ("জসিম উদ্দিন", "Jashim Uddin"), ("রোকসানা আক্তার", "Roksana Akter"), ("মোঃ হাবিবুর রহমান", "Md. Habibur Rahman"), ("তাসলিমা খাতুন", "Taslima Khatun")]


@dataclass(frozen=True)
class Biller:
    key: str
    phone: str  # its OmniPay merchant account, which receives the money; patterned as fake, like the sample people's
    name_bn: str
    name_en: str
    low: int  # taka
    high: int


BILLERS = {b.key: b for b in (
    Biller("electricity", "01790000401", "নদী বিদ্যুৎ", "Nodi Electric", 450, 3200),
    Biller("gas", "01890000402", "শাপলা গ্যাস", "Shapla Gas", 900, 1100),
    Biller("water", "01990000403", "মেঘ পানি", "Megh Water", 300, 1200),
    Biller("internet", "01690000404", "তারা নেট", "Tara Net", 500, 1500),
    Biller("education", "01590000405", "আলোঘর স্কুল", "Alorghor School", 1500, 4500),
    Biller("tax", "01390000406", "সবুজপুর পৌরসভা", "Sabujpur Municipality", 800, 2400),
    Biller("insurance", "01490000407", "ছায়া বিমা", "Chhaya Insurance", 1000, 3000),
    Biller("microfinance", "01790000408", "সমতা ক্ষুদ্রঋণ", "Somota Microfinance", 600, 2000),
    Biller("cable", "01890000409", "রংধনু ক্যাবল", "Rongdhonu Cable", 300, 600),
)}
SINCE = datetime(2015, 1, 1, tzinfo=timezone.utc)
Key = Literal["electricity", "gas", "water", "internet", "education", "tax", "insurance", "microfinance", "cable"]
Account = Field(pattern=r"^[0-9]{6,12}$", description="The customer's account or meter number")


class BillRef(BaseModel):
    biller: Key
    account: str = Account


def last_month(now: datetime | None = None) -> str:
    """Bills are for the month before, in Bangladesh time: "2026-11"."""
    first = (now or datetime.now(DHAKA)).astimezone(DHAKA).replace(day=1)
    return (first - timedelta(days=1)).strftime("%Y-%m")


def month_name(month: str) -> tuple[str, str]:
    year, m = month.split("-")
    bn, en = MONTHS[int(m) - 1]
    return f"{bn} {year.translate(_BN)}", f"{en} {year}"


def _scope(owner: str) -> str:
    """The demo account pays in a pretend world of its own, so its payments don't mark anyone else's bill as paid."""
    return owner if owner.startswith("demo:") else "real"


def bill(c: db.Connection, owner: str, ref: BillRef, month: str | None = None) -> dict:
    """The bill of one account for last month, and whether it has been paid."""
    b, month = BILLERS[ref.biller], month or last_month()
    seed = int.from_bytes(hashlib.sha256(f"{b.key}:{ref.account}:{month}".encode()).digest()[:8], "big")
    amount = b.low + seed % (b.high - b.low + 1)
    customer = CUSTOMERS[seed // 7919 % len(CUSTOMERS)]
    paid = c.execute("SELECT transaction_id FROM bill_payments WHERE scope = %s AND biller = %s AND account = %s AND month = %s",
                     (_scope(owner), b.key, ref.account, month)).fetchone()
    bn, en = month_name(month)
    return {"biller": b.key, "phone": b.phone, "name_bn": b.name_bn, "name_en": b.name_en, "account": ref.account,
            "customer_bn": customer[0], "customer_en": customer[1], "month": month, "month_bn": bn, "month_en": en,
            "amount_poisha": amount * 100, "paid": bool(paid), "transaction_id": paid and paid["transaction_id"]}


def accounts(c: db.Connection, owner: str) -> dict[str, str]:
    """The account last paid with each biller, so "pay my electricity bill" needs no number the second time."""
    rows = c.execute("SELECT DISTINCT ON (biller) biller, account FROM bill_payments WHERE owner = %s ORDER BY biller, created_at DESC", (owner,))
    return {r["biller"]: r["account"] for r in rows}


def check(c: db.Connection, owner: str, receiver: str, amount: int, ref: BillRef) -> str:
    """Before the fraud check: the payment must be exactly this month's unpaid bill. Returns what the payment settles."""
    found = bill(c, owner, ref)
    if found["paid"]:
        raise HTTPException(409, {"reason": "bill_paid"})
    if receiver != found["phone"] or amount != found["amount_poisha"]:
        raise HTTPException(409, {"reason": "bill_changed"})
    # A company of long standing, paid by all sorts of people. Neither is suspicious, though both would be for a new personal account.
    db.ensure_account(c, receiver, SINCE, kind="merchant")
    return f"bill:{ref.biller}:{ref.account}:{found['month']}"


def settle(c: db.Connection, owner: str, ref: str) -> tuple[Biller, str, str]:
    """Inside the payment: marks the bill paid, or refuses if someone paid it meanwhile. Returns the biller, account and month."""
    _, key, account, month = ref.split(":")
    if not c.execute("INSERT INTO bill_payments (scope, biller, account, month, owner) VALUES (%s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
                     (_scope(owner), key, account, month, owner)).rowcount:
        raise HTTPException(409, {"reason": "bill_paid"})
    return BILLERS[key], account, month


def paid(c: db.Connection, owner: str, ref: str, transaction_id: str) -> None:
    _, key, account, month = ref.split(":")
    c.execute("UPDATE bill_payments SET transaction_id = %s WHERE scope = %s AND biller = %s AND account = %s AND month = %s",
              (transaction_id, _scope(owner), key, account, month))


@router.post("/v1/bills/lookup", dependencies=FOR_APP)
def look_up(ref: BillRef, c: Conn, my: Mine):
    """What is owed. Nothing is paid here: that is an assessment of kind "bill" with this biller and account, then a payment."""
    return bill(c, my.owner, ref)

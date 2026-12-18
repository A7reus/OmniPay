"""Buying things with OmniPay: tickets, game top-ups, vouchers and data packs from sample sellers, donations to sample charities,
and "Pay with OmniPay" on a sample web shop. Every seller, charity and product here is made up, like the money.

Buying is two steps. First an order: the server prices it, holds the seats and says what it is (POST /v1/store/orders, or the
web shop's POST /shop/orders). Then the usual payment of kind "purchase" with the order's id: a fraud check, the buyer's yes, their
face, fingerprint or PIN, and POST /v1/payments, which marks the order paid in the same transaction and gives its code (a ticket's
PNR, a voucher's code). A web order can be paid by whoever scans its QR first; an order made in the app only by its buyer.

A donation is a payment of kind "donation" to one of the charities. The amount is the giver's own.
"""
from __future__ import annotations

import hashlib
import html
import io
import secrets
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Annotated, Literal
from urllib.parse import quote
from uuid import UUID

import segno
from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import HTMLResponse
from pydantic import BaseModel, Field

from vigil import db
from vigil.access import FOR_APP, Conn, limit, plain_phone
from vigil.bills import DHAKA, MONTHS, SINCE
from vigil.config import RULES
from vigil.wallet import Mine

router = APIRouter()
RULE = RULES["store"]
_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")
WEEKDAYS = [("সোমবার", "Mon"), ("মঙ্গলবার", "Tue"), ("বুধবার", "Wed"), ("বৃহস্পতিবার", "Thu"), ("শুক্রবার", "Fri"), ("শনিবার", "Sat"), ("রবিবার", "Sun")]


@dataclass(frozen=True)
class Seller:
    key: str
    phone: str  # its OmniPay merchant account, patterned as fake like the sample people's
    name_bn: str
    name_en: str


SELLERS = {s.key: s for s in (
    Seller("bus", "01591000501", "সোনার তরী পরিবহন", "Shonar Tori Paribahan"),
    Seller("train", "01391000502", "ঝিনুক রেল", "Jhinuk Rail"),
    Seller("cinema", "01491000503", "ছায়াবীথি সিনেপ্লেক্স", "Chhayabithi Cineplex"),
    Seller("game", "01791000504", "তারাযুদ্ধ গেমস", "Tarajuddho Games"),
    Seller("haatbazar", "01891000505", "হাটবাজার", "Haatbazar"),
    Seller("chaghor", "01991000506", "চা-ঘর", "Cha Ghor"),
    Seller("packs", "01691000507", "OmniPay প্যাক", "OmniPay Packs"),
)}
CHARITIES = {s.key: s for s in (
    Seller("ashar_alo", "01592000601", "আশার আলো ফাউন্ডেশন", "Ashar Alo Foundation"),
    Seller("food_for_all", "01392000602", "সবার জন্য খাবার", "Food for All"),
    Seller("flood_relief", "01492000603", "বন্যা ত্রাণ তহবিল", "Flood Relief Fund"),
    Seller("blood_bank", "01792000604", "জীবনধারা রক্তব্যাংক", "Jibondhara Blood Bank"),
)}
CHARITY_WORK = {
    "ashar_alo": ("গরিব শিশুদের পড়াশোনার খরচ", "School costs for children from poor families"),
    "food_for_all": ("রাস্তার মানুষের জন্য রাতের খাবার", "Evening meals for people living on the street"),
    "flood_relief": ("বন্যায় ঘর হারানো পরিবারের জন্য খাবার আর আশ্রয়", "Food and shelter for families who lost their homes to floods"),
    "blood_bank": ("বিনা খরচে রক্ত পরীক্ষা আর রক্তদান", "Free blood tests and donations"),
}
CHARITY_BY_PHONE = {s.phone: s for s in CHARITIES.values()}
CATEGORIES = {
    "bus": ("বাসের টিকিট", "Bus tickets"), "train": ("ট্রেনের টিকিট", "Train tickets"), "movie": ("সিনেমার টিকিট", "Movie tickets"),
    "game": ("গেম টপ-আপ", "Game top-ups"), "voucher": ("গিফট ভাউচার", "Gift vouchers"), "pack": ("ইন্টারনেট আর মিনিট প্যাক", "Data and minute packs"),
}


@dataclass(frozen=True)
class Item:
    id: str
    category: str  # a key of CATEGORIES, or "shop" for the web shop only
    seller: str
    bn: str
    en: str
    taka: int  # each
    about_bn: str = ""
    about_en: str = ""
    needs: Literal["none", "player_id", "phone"] = "none"
    seats: bool = False  # 1 to 4 can be bought at once
    hour: int | None = None  # a ticket's departure or show time, in Bangladesh time
    minute: int = 0
    days: int = 1  # a ticket is for tomorrow; a show is for today while there is time, else tomorrow (days=0)


ITEMS = {i.id: i for i in (
    Item("bus_ctg", "bus", "bus", "ঢাকা → চট্টগ্রাম, নন-এসি", "Dhaka → Chattogram, non-AC", 680, "রাত ১০:৩০, সায়েদাবাদ থেকে", "10:30 PM, from Sayedabad", seats=True, hour=22, minute=30),
    Item("bus_ctg_ac", "bus", "bus", "ঢাকা → চট্টগ্রাম, এসি", "Dhaka → Chattogram, AC", 1200, "রাত ১১:৪৫, সায়েদাবাদ থেকে", "11:45 PM, from Sayedabad", seats=True, hour=23, minute=45),
    Item("bus_syl", "bus", "bus", "ঢাকা → সিলেট, নন-এসি", "Dhaka → Sylhet, non-AC", 570, "সকাল ৭:০০, মহাখালী থেকে", "7:00 AM, from Mohakhali", seats=True, hour=7),
    Item("train_raj", "train", "train", "ঢাকা → রাজশাহী, শোভন চেয়ার", "Dhaka → Rajshahi, chair", 375, "দুপুর ২:৪০, কমলাপুর থেকে", "2:40 PM, from Kamalapur", seats=True, hour=14, minute=40),
    Item("train_khu", "train", "train", "ঢাকা → খুলনা, এসি চেয়ার", "Dhaka → Khulna, AC chair", 935, "সকাল ৬:২০, কমলাপুর থেকে", "6:20 AM, from Kamalapur", seats=True, hour=6, minute=20),
    Item("movie_river", "movie", "cinema", "নদীর গান", "River Song", 350, "বিকাল ৩:০০, হল ২", "3:00 PM, hall 2", seats=True, hour=15, days=0),
    Item("movie_sky", "movie", "cinema", "আকাশ ছোঁয়া", "Touch the Sky", 450, "রাত ৭:৩০, হল ১", "7:30 PM, hall 1", seats=True, hour=19, minute=30, days=0),
    Item("game_100", "game", "game", "তারাযুদ্ধ: ১০০ জেম", "Star Clash: 100 gems", 120, "আপনার প্লেয়ার আইডিতে সাথে সাথে", "Straight to your player ID", needs="player_id"),
    Item("game_520", "game", "game", "তারাযুদ্ধ: ৫২০ জেম", "Star Clash: 520 gems", 550, "আপনার প্লেয়ার আইডিতে সাথে সাথে", "Straight to your player ID", needs="player_id"),
    Item("voucher_haat_500", "voucher", "haatbazar", "হাটবাজার গিফট ভাউচার ৳৫০০", "Haatbazar gift voucher ৳500", 500, "হাটবাজারের যে কোনো কেনাকাটায়, ৬ মাস", "For anything at Haatbazar, for 6 months"),
    Item("voucher_cha_200", "voucher", "chaghor", "চা-ঘর ভাউচার ৳২০০", "Cha Ghor voucher ৳200", 200, "যে কোনো চা-ঘরে, ৩ মাস", "At any Cha Ghor, for 3 months"),
    Item("pack_10gb", "pack", "packs", "১০ জিবি ইন্টারনেট, ৭ দিন", "10 GB internet, 7 days", 199, "যে কোনো নম্বরে", "For any number", needs="phone"),
    Item("pack_300min", "pack", "packs", "৩০০ মিনিট, ৩০ দিন", "300 minutes, 30 days", 349, "যে কোনো নম্বরে", "For any number", needs="phone"),
    # The web shop's own goods (GET /shop). They are only sold there.
    Item("shop_cushion", "shop", "haatbazar", "নকশিকাঁথার কুশন কভার", "Nakshi kantha cushion cover", 650),
    Item("shop_teaset", "shop", "haatbazar", "মাটির চায়ের সেট", "Clay tea set", 1250),
    Item("shop_jute", "shop", "haatbazar", "পাটের ব্যাগ", "Jute bag", 320),
)}


def _public(i: Item) -> dict:
    s = SELLERS[i.seller]
    return {"id": i.id, "category": i.category, "name_bn": i.bn, "name_en": i.en, "amount_poisha": i.taka * 100, "about_bn": i.about_bn, "about_en": i.about_en,
            "needs": i.needs, "seats": i.seats, "seller_bn": s.name_bn, "seller_en": s.name_en, "phone": s.phone}


def charities() -> list[dict]:
    return [{"key": s.key, "phone": s.phone, "name_bn": s.name_bn, "name_en": s.name_en, "about_bn": CHARITY_WORK[s.key][0], "about_en": CHARITY_WORK[s.key][1]}
            for s in CHARITIES.values()]


@router.get("/v1/store", dependencies=FOR_APP)
def catalogue():
    """What can be bought in the app, and the charities. The same for everyone."""
    return {"categories": [{"key": k, "name_bn": bn, "name_en": en} for k, (bn, en) in CATEGORIES.items()],
            "items": [_public(i) for i in ITEMS.values() if i.category != "shop"], "charities": charities(),
            "donation_min_poisha": RULE["donation_min_taka"] * 100}


# ---- Orders ----

class NewOrder(BaseModel):
    item: str = Field(max_length=40)
    quantity: int = Field(1, ge=1, le=4)
    input: Annotated[str | None, Field(max_length=20)] = None  # a player ID or a mobile number, when the item needs one


def _when(i: Item, now: datetime) -> datetime:
    start = now.replace(hour=i.hour or 0, minute=i.minute, second=0, microsecond=0)
    if i.days:
        return start + timedelta(days=i.days)
    return start if start - timedelta(minutes=30) > now else start + timedelta(days=1)  # a show still bookable today, else tomorrow's


def _date(d: datetime) -> tuple[str, str]:
    bn_day, en_day = WEEKDAYS[d.weekday()]
    return f"{bn_day} {str(d.day).translate(_BN)} {MONTHS[d.month - 1][0]}", f"{en_day} {d.day} {MONTHS[d.month - 1][1]}"


def _seats(seed: str, n: int) -> list[str]:
    """Seats next to each other, from a row that depends on the order, so each order gets its own."""
    h = int(hashlib.sha256(seed.encode()).hexdigest()[:8], 16)
    row, first = "ABCDEFGHIJ"[h % 10], 1 + h // 10 % 8
    return [f"{row}{first + k}" for k in range(n)]


def _describe(i: Item, quantity: int, extra: str | None, ident: str) -> tuple[str, str]:
    """What the buyer gets, in a sentence, for the read-back, the receipt and the history."""
    bn, en = i.bn, i.en
    if i.hour is not None:
        d_bn, d_en = _date(_when(i, datetime.now(DHAKA)))
        seats = ", ".join(_seats(ident, quantity))
        word_bn, word_en = ("সিট", "seat" if quantity == 1 else "seats")
        return (f"{bn}, {d_bn}, {i.about_bn}, {str(quantity).translate(_BN)}টা {word_bn}: {seats}",
                f"{en}, {d_en}, {i.about_en}, {quantity} {word_en}: {seats}")
    if i.needs == "player_id":
        return f"{bn}, প্লেয়ার আইডি {extra.translate(_BN)}", f"{en}, player ID {extra}"
    if i.needs == "phone":
        return f"{bn}, {extra.translate(_BN)} নম্বরে", f"{en}, for {extra}"
    return bn, en


def _ms(column: str) -> str:
    return f"(extract(epoch FROM {column}) * 1000)::bigint AS {column}"


ORDER = (f"id::text, item, quantity, input, seller, amount, detail_bn, detail_en, status, code, transaction_id, web, "
         f"{_ms('created_at')}, {_ms('paid_at')}, {_ms('expires_at')}")


def _shown(o: dict) -> dict:
    s, i = SELLERS[o["seller"]], ITEMS[o["item"]]
    return {**o, "category": i.category, "name_bn": i.bn, "name_en": i.en, "seller_bn": s.name_bn, "seller_en": s.name_en, "phone": s.phone,
            "expired": o["status"] == "pending" and o["expires_at"] <= datetime.now(DHAKA).timestamp() * 1000}


def create(c: db.Connection, item: str, quantity: int, extra: str | None, owner: str | None, minutes: int) -> dict:
    i = ITEMS.get(item)
    if not i or (owner is not None) == (i.category == "shop"):  # the app sells the catalogue, the web shop its own goods
        raise HTTPException(404, {"reason": "no_item"})
    if quantity > 1 and not i.seats:
        raise HTTPException(422, {"reason": "one_only"})
    extra = plain_phone(extra) if i.needs == "phone" and extra else (extra or "").strip() or None
    if i.needs == "player_id" and not (extra and extra.isdigit() and 6 <= len(extra) <= 12):
        raise HTTPException(422, {"reason": "player_id"})
    if i.needs == "phone" and not (extra and len(extra) == 11 and extra.startswith("01") and extra[2] in "3456789" and extra.isdigit()):
        raise HTTPException(422, {"reason": "phone"})
    if i.needs == "none":
        extra = None
    c.execute("DELETE FROM orders WHERE status = 'pending' AND expires_at < now() - interval '1 day'")  # forgotten ones
    ident = str(c.execute("SELECT gen_random_uuid() AS id").fetchone()["id"])
    bn, en = _describe(i, quantity, extra, ident)
    c.execute("INSERT INTO orders (id, item, quantity, input, seller, amount, detail_bn, detail_en, owner, web, expires_at) "
              "VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, now() + make_interval(mins => %s))",
              (ident, i.id, quantity, extra, i.seller, i.taka * 100 * quantity, bn, en, owner, owner is None, minutes))
    return order(c, ident)


def order(c: db.Connection, ident: str) -> dict:
    return _shown(c.execute(f"SELECT {ORDER} FROM orders WHERE id = %s", (ident,)).fetchone())


@router.post("/v1/store/orders", dependencies=FOR_APP, status_code=201)
def new_order(o: NewOrder, request: Request, c: Conn, my: Mine):
    """Prices an order and holds it for a while. Nothing is paid: that is a payment of kind "purchase" with this order's id."""
    limit(request, "orders", most=30)
    return create(c, o.item, o.quantity, o.input, my.owner, RULE["order_minutes"])


@router.get("/v1/orders/{ident}", dependencies=FOR_APP)
def look_up(ident: UUID, c: Conn, my: Mine):
    """An order the app is about to pay: its own, or a web shop's from a QR code."""
    o = c.execute(f"SELECT {ORDER}, owner FROM orders WHERE id = %s", (str(ident),)).fetchone()
    if not o or o.pop("owner") not in (None, my.owner):
        raise HTTPException(404, {"reason": "no_order"})
    return _shown(o)


def check(c: db.Connection, owner: str, receiver: str, amount: int, ident: UUID) -> str:
    """Before the fraud check: the payment must be exactly this open order. Returns what the payment settles."""
    o = c.execute("SELECT *, expires_at <= now() AS expired FROM orders WHERE id = %s", (str(ident),)).fetchone()
    if not o or o["owner"] not in (None, owner):
        raise HTTPException(409, {"reason": "no_order"})
    if o["status"] == "paid":
        raise HTTPException(409, {"reason": "order_paid"})
    if o["expired"]:
        raise HTTPException(409, {"reason": "order_expired"})
    if receiver != SELLERS[o["seller"]].phone or amount != o["amount"]:
        raise HTTPException(409, {"reason": "order_changed"})
    db.ensure_account(c, receiver, SINCE, kind="merchant")  # a shop of long standing, not a suspicious new account
    return f"order:{ident}"


def charity(c: db.Connection, receiver: str, amount: int) -> None:
    """Before the fraud check of a donation."""
    if receiver not in CHARITY_BY_PHONE:
        raise HTTPException(409, {"reason": "not_charity"})
    if amount < RULE["donation_min_taka"] * 100:
        raise HTTPException(409, {"reason": "donation_min"})
    db.ensure_account(c, receiver, SINCE, kind="merchant")


def _code(i: Item) -> str:
    letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    pick = lambda n: "".join(secrets.choice(letters) for _ in range(n))  # noqa: E731
    if i.category in ("voucher",):
        return f"{i.seller[:2].upper()}-{pick(4)}-{pick(4)}"
    return pick(6)  # a ticket's PNR, or the reference of a top-up, a pack or a shop order


def settle(c: db.Connection, owner: str, ref: str) -> dict:
    """Inside the payment, before any money moves: takes the order for this payer, or refuses if it was paid or ran out meanwhile."""
    o = c.execute("UPDATE orders SET status = 'paid', owner = %s, paid_at = now() WHERE id = %s AND status = 'pending' AND expires_at > now() "
                  "AND (owner IS NULL OR owner = %s) RETURNING *", (owner, ref.removeprefix("order:"), owner)).fetchone()
    if not o:
        raise HTTPException(409, {"reason": "order_paid"})
    o["code"] = _code(ITEMS[o["item"]])
    return {**o, "seller_bn": SELLERS[o["seller"]].name_bn, "seller_en": SELLERS[o["seller"]].name_en}


def paid(c: db.Connection, o: dict, transaction_id: str) -> None:
    c.execute("UPDATE orders SET code = %s, transaction_id = %s WHERE id = %s", (o["code"], transaction_id, o["id"]))


def listed(c: db.Connection, owner: str) -> list[dict]:
    """The owner's purchases, newest first, with their codes."""
    rows = c.execute(f"SELECT {ORDER} FROM orders WHERE owner = %s AND status = 'paid' ORDER BY paid_at DESC LIMIT 30", (owner,)).fetchall()
    return [_shown(r) for r in rows]


# ---- The sample web shop, with "Pay with OmniPay" ----

class WebOrder(BaseModel):
    item: str = Field(max_length=40)


def payment_link(o: dict) -> str:
    """What the QR holds, and what the "Open OmniPay" button opens on a phone. The app pays it as a purchase of this order."""
    s = SELLERS[o["seller"]]
    taka = f"{o['amount'] // 100}" + (f".{o['amount'] % 100:02d}" if o["amount"] % 100 else "")
    return f"omnipay://pay?to={s.phone}&name={quote(s.name_en)}&amount={taka}&ref=order:{o['id']}"


def _qr(text: str) -> str:
    out = io.BytesIO()
    segno.make(text, error="m").save(out, kind="svg", scale=6, border=3, xmldecl=False, svgclass=None, lineclass=None, title="OmniPay QR")
    return out.getvalue().decode()


@router.post("/shop/orders", status_code=201)
def web_order(w: WebOrder, request: Request, c: Conn):
    """The web shop's checkout: an order anyone with OmniPay can pay by scanning its QR. No login: the payer is whoever pays it."""
    limit(request, "shop", most=RULE["web_orders_per_hour"], seconds=3600)
    o = create(c, w.item, 1, None, None, RULE["web_order_minutes"])
    link = payment_link(o)
    return {"id": o["id"], "amount_poisha": o["amount"], "name_bn": o["name_bn"], "name_en": o["name_en"], "expires_at": o["expires_at"], "link": link, "qr_svg": _qr(link)}


@router.get("/shop/orders/{ident}")
def web_status(ident: UUID, c: Conn):
    """What the checkout page polls. Says only whether it was paid, never by whom."""
    o = c.execute("SELECT status, web, expires_at <= now() AS expired FROM orders WHERE id = %s", (str(ident),)).fetchone()
    if not o or not o["web"]:
        raise HTTPException(404, "No such order")
    return {"status": o["status"] if o["status"] == "paid" or not o["expired"] else "expired"}


@router.get("/shop", response_class=HTMLResponse)
def shop_page():
    goods = [i for i in ITEMS.values() if i.category == "shop"]
    cards = "\n".join(
        f'<li class="card"><h2 lang="bn">{html.escape(i.bn)}</h2><p class="en">{html.escape(i.en)}</p>'
        f'<p class="price">৳{i.taka:,}</p><button type="button" data-item="{i.id}">OmniPay দিয়ে পেমেন্ট · Pay with OmniPay</button></li>' for i in goods)
    return HTML.replace("{cards}", cards)


HTML = """<!DOCTYPE html>
<html lang="bn">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>হাটবাজার · Haatbazar (sample shop)</title>
<style>
  :root { color-scheme: light; --green: #296a48; --pale: #e8f3ec; --ink: #1b1c1a; --grey: #5f5f68; }
  body { margin: 0; font: 17px/1.5 system-ui, "Noto Sans Bengali", sans-serif; color: var(--ink); background: #f6f8f5; }
  header, main, footer { max-width: 920px; margin: 0 auto; padding: 20px; }
  header h1 { margin: 0; color: var(--green); font-size: 32px; }
  .note { background: #fff4d6; border-radius: 12px; padding: 10px 14px; }
  ul { list-style: none; padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 16px; }
  .card { background: #fff; border-radius: 24px; padding: 20px; box-shadow: 0 1px 3px #0002; }
  .card h2 { margin: 0; font-size: 20px; } .en { margin: 0; color: var(--grey); } .price { font-size: 26px; font-weight: 700; margin: 8px 0 16px; }
  button, .open { font: inherit; font-weight: 600; border: 0; border-radius: 999px; padding: 12px 18px; background: var(--green); color: #fff; cursor: pointer; text-decoration: none; display: inline-block; }
  button:focus-visible, .open:focus-visible { outline: 3px solid #f2b705; outline-offset: 2px; }
  #checkout { background: #fff; border-radius: 28px; padding: 24px; text-align: center; box-shadow: 0 1px 3px #0002; }
  #checkout[hidden] { display: none; } #qr svg { width: 260px; height: 260px; }
  .paid { color: var(--green); font-size: 24px; font-weight: 700; } .muted { color: var(--grey); }
</style>
</head>
<body>
<header>
  <h1>হাটবাজার <span lang="en">· Haatbazar</span></h1>
  <p class="note">এটা OmniPay দেখানোর জন্য বানানো নমুনা দোকান। কিছু বিক্রি হয় না, টাকাও আসল নয়। · <span lang="en">A sample shop to show OmniPay. Nothing is sold and the money isn't real.</span></p>
</header>
<main>
  <section id="checkout" hidden aria-live="polite">
    <h2 id="what"></h2>
    <p>OmniPay অ্যাপে <b>স্ক্যান QR</b> দিয়ে কোডটা স্ক্যান করুন, অথবা এই ফোনেই OmniPay থাকলে বোতামটা চাপুন। · <span lang="en">Scan the code with <b>Scan QR</b> in the OmniPay app, or, on a phone with OmniPay, press the button.</span></p>
    <div id="qr" role="img" aria-label="OmniPay QR code"></div>
    <p><a class="open" id="open" href="#">OmniPay খুলে পেমেন্ট করুন · Open OmniPay</a></p>
    <p id="state" class="muted">পেমেন্টের অপেক্ষায়… · <span lang="en">Waiting for payment…</span></p>
    <p><button type="button" id="back">অন্য কিছু কিনুন · Buy something else</button></p>
  </section>
  <ul id="goods">
{cards}
  </ul>
</main>
<footer class="muted">নমুনা দোকান · Sample shop · OmniPay</footer>
<script>
const $ = (id) => document.getElementById(id);
let timer = null;
function show(paid, expired) {
  if (paid) $("state").innerHTML = '<span class="paid">পেমেন্ট হয়েছে, ধন্যবাদ! · <span lang="en">Paid. Thank you!</span></span>';
  else if (expired) $("state").textContent = "অর্ডারের সময় শেষ। আবার চেষ্টা করুন। · This order expired. Please try again.";
  if (paid || expired) { clearInterval(timer); $("qr").hidden = true; $("open").hidden = true; }
}
async function buy(item, label) {
  const r = await fetch("/shop/orders", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ item }) });
  if (!r.ok) { alert("দুঃখিত, এখন অর্ডার করা যাচ্ছে না। · Sorry, ordering isn't possible right now."); return; }
  const o = await r.json();
  $("what").textContent = label + " · ৳" + (o.amount_poisha / 100).toLocaleString("en-IN");
  $("qr").innerHTML = o.qr_svg; $("qr").hidden = false;
  $("open").href = o.link; $("open").hidden = false;
  $("state").innerHTML = 'পেমেন্টের অপেক্ষায়… · <span lang="en">Waiting for payment…</span>';
  $("goods").hidden = true; $("checkout").hidden = false; $("what").setAttribute("tabindex", "-1"); $("what").focus();
  clearInterval(timer);
  timer = setInterval(async () => {
    const s = await fetch("/shop/orders/" + o.id).then((x) => x.json()).catch(() => null);
    if (s) show(s.status === "paid", s.status === "expired");
  }, 2000);
}
document.querySelectorAll("[data-item]").forEach((b) => b.addEventListener("click", () => buy(b.dataset.item, b.closest(".card").querySelector("h2").textContent)));
$("back").addEventListener("click", () => { clearInterval(timer); $("checkout").hidden = true; $("goods").hidden = false; });
</script>
</body>
</html>
"""

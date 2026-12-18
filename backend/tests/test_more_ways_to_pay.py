"""Money for numbers without OmniPay, asking for money, and paying bills."""
from datetime import datetime

import pytest
from conftest import APP, logged_in, sql
from test_api import assess, pay
from test_people import PIN, new_phone, sign_up, verify
from test_wallet import FRIEND, approved, balance, me, owner, reason  # noqa: F401 (owner is a fixture)

from vigil import bills
from vigil.config import RULES
from vigil.seed import CONTACTS, NAMES, START_POISHA

NOBODY = "01788888888"  # never has an OmniPay account here, until it signs up


def entry(client, ident, headers=APP):
    return next(t for t in me(client, headers)["transactions"] if t["id"] == ident)


def ok(client, a, headers):
    """Approves a payment of an account that has no PIN in these tests, as a face or a fingerprint would."""
    sql(client, "UPDATE assessments SET approved_at = now() WHERE id = %s", a["assessment_id"])
    r = pay(client, a, headers)
    assert r.status_code == 201, r.text
    return r.json()


# ---- Money for a number without OmniPay ----

def test_money_waits_for_a_number_that_signs_up(client, owner):
    sent = pay(client, approved(client, NOBODY, 500)).json()["transaction"]
    assert (sent["status"], balance(client)) == ("held", START_POISHA - 500_00)
    assert sent["held_until"] > datetime.now().timestamp() * 1000 + 6 * 86400_000
    assert me(client)["notices"][0]["title_en"] == "Money waiting"

    theirs = new_phone(client)
    assert sign_up(client, theirs, phone=NOBODY).status_code == 201
    got = entry(client, sent["id"], theirs)
    assert (got["type"], got["name_en"], got["amount"], balance(client, theirs)) == ("received", "Demo Rahman", 500_00, START_POISHA + 500_00)
    assert (entry(client, sent["id"])["status"], entry(client, sent["id"])["held_until"]) == ("done", None)
    assert me(client)["notices"][0]["title_en"] == "Money delivered"
    assert balance(client) == START_POISHA - 500_00  # nothing comes back once it was claimed


def test_money_nobody_claims_in_time_comes_back(client, owner):
    sent = pay(client, approved(client, NOBODY, 500)).json()["transaction"]
    sql(client, "UPDATE held SET expires_at = now() - interval '1 minute'")
    assert balance(client) == START_POISHA
    assert entry(client, sent["id"])["status"] == "returned"
    assert me(client)["notices"][0]["title_en"] == "Money returned"
    assert balance(client) == START_POISHA  # once
    theirs = new_phone(client)
    sign_up(client, theirs, phone=NOBODY)
    assert balance(client, theirs) == START_POISHA


def test_an_account_can_only_have_so_much_waiting(client, owner, monkeypatch):
    monkeypatch.setitem(RULES["held"], "per_sender", 1)
    pay(client, approved(client, NOBODY, 100))
    assert reason(pay(client, approved(client, "01766666666", 100))) == "too_many_held"


def test_starting_over_drops_what_was_waiting(client, owner):
    pay(client, approved(client, NOBODY, 500))
    client.post("/v1/me/reset", headers=APP)
    sql(client, "UPDATE held SET expires_at = now() - interval '1 minute'")
    assert balance(client) == START_POISHA
    theirs = new_phone(client)
    sign_up(client, theirs, phone=NOBODY)
    assert balance(client, theirs) == START_POISHA


# ---- Asking for money ----

def requests(client, headers=APP, direction=None):
    return [r for r in me(client, headers)["money_requests"] if direction in (None, r["direction"])]


def ask(client, phone=FRIEND, taka=300, headers=APP, **more):
    return client.post("/v1/money-requests", headers=headers, json={"phone": phone, "amount_poisha": taka * 100, "name_bn": "বন্ধু", "name_en": "Friend", **more})


def test_someone_asked_for_money_pays_it_like_any_payment(client, owner):
    friend = logged_in(client, FRIEND, "Friend")
    r = ask(client, note="ভাড়া")
    assert r.status_code == 201, r.text
    mine = [x for x in r.json()["money_requests"] if x["direction"] == "out"]
    assert [(x["phone"], x["name_en"], x["amount"], x["status"]) for x in mine] == [(FRIEND, "Friend", 300_00, "pending")]

    theirs = requests(client, friend)
    assert [(x["direction"], x["phone"], x["name_en"], x["note"]) for x in theirs] == [("in", "01711111111", "Demo Rahman", "ভাড়া")]
    assert me(client, friend)["notices"][0]["body_en"] == "Demo Rahman asks you for ৳300"

    paid = ok(client, assess(client, "01711111111", 300, headers=friend, request_id=theirs[0]["id"]), friend)
    assert paid["money_requests"] == []
    assert requests(client, direction="out")[0]["status"] == "paid"
    assert balance(client) == START_POISHA + 300_00
    assert sql(client, "SELECT transaction_id FROM money_requests WHERE status = 'paid'")[0]["transaction_id"] == paid["transaction"]["id"]


def test_a_request_is_paid_exactly_and_only_once(client, owner):
    friend = logged_in(client, FRIEND, "Friend")
    ident = ask(client).json()["money_requests"][0]["id"]
    wrong = client.post("/v1/assess", headers=friend, json={"receiver": "01711111111", "amount_poisha": 200_00, "kind": "send", "device_id": "d", "request_id": ident})
    assert reason(wrong) == "request_changed"
    a, b = (assess(client, "01711111111", 300, headers=friend, request_id=ident) for _ in range(2))
    ok(client, a, friend)
    sql(client, "UPDATE assessments SET approved_at = now() WHERE id = %s", b["assessment_id"])
    assert reason(pay(client, b, friend)) == "no_request"
    assert balance(client) == START_POISHA + 300_00
    stranger = logged_in(client, "01733333333")
    assert reason(client.post("/v1/assess", headers=stranger, json={"receiver": "01711111111", "amount_poisha": 300_00, "kind": "send", "device_id": "d", "request_id": ident})) == "no_request"


def test_a_request_can_be_declined_or_taken_back(client, owner):
    friend = logged_in(client, FRIEND, "Friend")
    first = ask(client).json()["money_requests"][0]["id"]
    assert client.post(f"/v1/money-requests/{first}/decline", headers=friend).status_code == 200
    assert requests(client, direction="out")[0]["status"] == "declined"
    assert me(client)["notices"][0]["body_en"] == "Friend declined your request for ৳300"
    assert client.post(f"/v1/money-requests/{first}/decline", headers=friend).status_code == 404

    second = ask(client, taka=50).json()["money_requests"][0]["id"]
    assert client.post(f"/v1/money-requests/{second}/decline", headers=APP).status_code == 404  # only the one asked can decline
    assert client.delete(f"/v1/money-requests/{second}", headers=friend).status_code == 404  # only the asker can take it back
    assert client.delete(f"/v1/money-requests/{second}", headers=APP).status_code == 200
    assert requests(client, friend) == []


def test_only_an_omnipay_account_can_be_asked_and_not_too_often(client, owner, monkeypatch):
    assert reason(ask(client, NOBODY)) == "not_omnipay"
    assert reason(ask(client, "01711111111")) == "self"
    logged_in(client, FRIEND)
    monkeypatch.setitem(RULES["requests"], "per_day", 2)
    assert [ask(client).status_code for _ in range(3)] == [201, 201, 409]


def test_an_old_request_expires(client, owner):
    friend = logged_in(client, FRIEND, "Friend")
    ident = ask(client).json()["money_requests"][0]["id"]
    sql(client, "UPDATE money_requests SET expires_at = now() - interval '1 minute'")
    assert requests(client, friend) == []
    assert requests(client)[0]["status"] == "expired"
    assert reason(client.post("/v1/assess", headers=friend, json={"receiver": "01711111111", "amount_poisha": 300_00, "kind": "send", "device_id": "d", "request_id": ident})) == "no_request"


def test_the_demo_account_starts_with_a_request_from_a_sample_person(client):
    [r] = requests(client)
    assert (r["direction"], r["phone"], r["name_bn"], r["amount"]) == ("in", CONTACTS[5], NAMES[CONTACTS[5]][0], 1500_00)
    assert pay(client, assess(client, CONTACTS[5], 1500, request_id=r["id"])).status_code == 201
    assert requests(client) == [] and balance(client) == START_POISHA - 1500_00


# ---- Bills ----

def bill(client, biller="electricity", account="12345678", headers=APP):
    r = client.post("/v1/bills/lookup", headers=headers, json={"biller": biller, "account": account})
    assert r.status_code == 200, r.text
    return r.json()


def test_a_bill_is_looked_up_then_paid_once(client, owner):
    b = bill(client)
    assert b == bill(client)  # the same number always has the same bill
    assert (b["name_en"], b["month"], b["paid"]) == ("Nodi Electric", bills.last_month(), False)
    assert 450_00 <= b["amount_poisha"] <= 3200_00
    check = assess(client, b["phone"], b["amount_poisha"] / 100, "bill", bill={"biller": "electricity", "account": "12345678"})
    verify(client, "pin", pin=PIN, assessment_id=check["assessment_id"])
    paid = pay(client, check).json()
    t = paid["transaction"]
    assert (t["type"], t["name_en"], t["note"], t["phone"]) == ("bill", "Nodi Electric", "12345678", b["phone"])
    assert balance(client) == START_POISHA - b["amount_poisha"] + min(b["amount_poisha"] // 10, 50_00)  # with the bill cashback (offers.py)
    assert paid["bill_accounts"] == {"electricity": "12345678"}
    assert (bill(client)["paid"], bill(client)["transaction_id"]) == (True, t["id"])
    assert [n["title_en"] for n in me(client)["notices"][:2]] == ["Cashback", "Bill paid"]
    again = client.post("/v1/assess", headers=APP, json={"receiver": b["phone"], "amount_poisha": b["amount_poisha"], "kind": "bill", "device_id": "phone-1",
                                                         "bill": {"biller": "electricity", "account": "12345678"}})
    assert reason(again) == "bill_paid"
    assert client.get(f"/v1/accounts/{b['phone']}", headers=APP).json()["level"] == "safe"


def test_a_bill_is_paid_in_full_and_needs_an_account(client, owner):
    b = bill(client, "water", "556677")
    body = {"receiver": b["phone"], "amount_poisha": b["amount_poisha"] - 100, "kind": "bill", "device_id": "d", "bill": {"biller": "water", "account": "556677"}}
    assert reason(client.post("/v1/assess", headers=APP, json=body)) == "bill_changed"
    assert client.post("/v1/assess", headers=APP, json={**body, "bill": None}).status_code == 422
    assert client.post("/v1/bills/lookup", headers=APP, json={"biller": "water", "account": "12"}).status_code == 422
    assert client.post("/v1/bills/lookup", headers=APP, json={"biller": "phone", "account": "123456"}).status_code == 422


def test_the_demo_account_pays_bills_in_its_own_world(client, owner):
    demo = new_phone(client)
    client.post("/v1/demo", headers=demo)
    b = bill(client, "gas", "998877", demo)
    a = assess(client, b["phone"], b["amount_poisha"] / 100, "bill", demo, bill={"biller": "gas", "account": "998877"})
    assert pay(client, a, demo).status_code == 201
    assert bill(client, "gas", "998877", demo)["paid"] and not bill(client, "gas", "998877")["paid"]


@pytest.mark.parametrize("now, month", [(datetime(2027, 1, 5, 12), "2026-12"), (datetime(2026, 12, 1, 0, 30, tzinfo=bills.DHAKA), "2026-11")])
def test_bills_are_for_last_month_in_bangladesh(now, month):
    assert bills.last_month(now.replace(tzinfo=now.tzinfo or bills.DHAKA)) == month
    assert bills.month_name("2026-11") == ("নভেম্বর ২০২৬", "November 2026")

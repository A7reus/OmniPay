"""Group sends, favourites, repeating payments, limits, statements and cashback offers."""
from datetime import date, timedelta

from conftest import APP, sql
from test_api import assess, pay
from test_more_ways_to_pay import bill, ok
from test_people import PIN, new_phone, verify
from test_wallet import FRIEND, approved, balance, me, owner, reason  # noqa: F401 (owner is a fixture)

from vigil import schedules
from vigil.config import RULES
from vigil.seed import CONTACTS, SHOPS, START_POISHA


# ---- Group send: one proof for up to 7 payments ----

def test_one_proof_approves_every_payment_of_a_group(client, owner):
    group = [assess(client, p, 100) for p in CONTACTS[:3]]
    assert verify(client, "pin", pin=PIN, assessment_ids=[a["assessment_id"] for a in group]).status_code == 200
    for a in group:
        assert pay(client, a).status_code == 201
    assert balance(client) == START_POISHA - 300_00
    other = assess(client, CONTACTS[4], 100)
    assert reason(pay(client, other)) == "not_approved"  # only the ones it named


def test_a_face_is_not_enough_when_the_group_adds_up_to_a_large_amount(client, owner):
    group = [assess(client, p, 2000) for p in CONTACTS[:3]]  # ৳6,000 together, though each is under ৳5,000
    r = verify(client, "face", assessment_ids=[a["assessment_id"] for a in group], frames=[])
    assert reason(r) == "face_not_enough"
    assert reason(verify(client, "pin", pin=PIN, assessment_ids=[group[0]["assessment_id"], "00000000-0000-0000-0000-000000000000"])) == "no_assessment"
    assert client.post("/v1/verify", headers=APP, json={"phone": "01711111111", "method": "pin", "pin": PIN, "assessment_ids": [group[0]["assessment_id"]] * 8}).status_code == 422


# ---- Favourites ----

def test_favourites_are_kept_renamed_and_limited(client, owner, monkeypatch):
    put = lambda phone, name: client.put("/v1/me/favourites", headers=APP, json={"phone": phone, "name_bn": name, "name_en": name})  # noqa: E731
    assert put(FRIEND, "Rahim").status_code == 200
    assert put(FRIEND, "Rahim bhai").json()["favourites"] == [{"phone": FRIEND, "name_bn": "Rahim bhai", "name_en": "Rahim bhai", "on_omnipay": False}]
    assert reason(put("01711111111", "Me")) == "self"
    monkeypatch.setitem(RULES["favourites"], "most", 1)
    assert reason(put(CONTACTS[0], "Other")) == "too_many_favourites"
    assert client.delete(f"/v1/me/favourites/{FRIEND}", headers=APP).json()["favourites"] == []


# ---- Repeating payments ----

def schedule(client, day=None, every="month", taka=500, phone=None, headers=APP):
    day = date.today().day if day is None else day
    r = client.post("/v1/schedules", headers=headers, json={"phone": phone or CONTACTS[0], "name_bn": "রহিম", "name_en": "Rahim", "amount_poisha": taka * 100,
                                                             "note": "ভাড়া", "every": every, "day": day})
    assert r.status_code == 201, r.text
    return r.json()["schedules"][-1]


def test_a_schedule_is_due_on_its_day_and_paying_it_moves_it_on(client, owner):
    today = schedules.today()
    if today.day > 28:
        return  # months don't all have this day; tested with the next case
    s = schedule(client, today.day)
    assert s["due"] and s["next_due"] == today.isoformat()
    a = assess(client, CONTACTS[0], 500, schedule_id=s["id"])
    ok(client, a, APP)
    after = me(client)["schedules"][0]
    assert not after["due"] and after["next_due"] > today.isoformat()
    assert reason(client.post("/v1/assess", headers=APP, json={"receiver": CONTACTS[0], "amount_poisha": 50000, "kind": "send", "device_id": "p", "schedule_id": s["id"]})) == "not_due"
    assert pay(client, a).status_code == 201 and balance(client) == START_POISHA - 500_00  # the same payment again is the same payment


def test_a_schedule_is_paid_for_exactly_its_amount_and_receiver(client, owner):
    s = schedule(client, every="week", day=schedules.today().weekday())
    bad = client.post("/v1/assess", headers=APP, json={"receiver": CONTACTS[0], "amount_poisha": 99900, "kind": "send", "device_id": "p", "schedule_id": s["id"]})
    assert reason(bad) == "schedule_changed"
    a = assess(client, CONTACTS[0], 500, schedule_id=s["id"])
    client.post(f"/v1/schedules/{s['id']}/skip", headers=APP)  # skipped meanwhile: the payment no longer settles anything
    sql(client, "UPDATE assessments SET approved_at = now() WHERE id = %s", a["assessment_id"])
    assert reason(pay(client, a)) == "not_due"
    assert balance(client) == START_POISHA


def test_due_schedules_are_told_once(client, owner):
    s = schedule(client, every="week", day=schedules.today().weekday())
    from vigil.db import open_pool
    import os
    with open_pool(os.environ["DATABASE_URL"]).connection() as c:
        assert schedules.tell(c) == 2  # this one, and the rent of the demo account opened before the test
        assert schedules.tell(c) == 0
    assert me(client)["notices"][0]["title_en"] == "Payment due"
    client.delete(f"/v1/schedules/{s['id']}", headers=APP)
    assert me(client)["schedules"] == []


def test_the_demo_starts_with_rent_due_and_a_reset_brings_it_back(client):
    m = me(client)
    rent = m["schedules"][0]
    assert (rent["phone"], rent["amount"], rent["due"]) == (CONTACTS[7], 300000, True)
    assert [f["phone"] for f in m["favourites"]] == [CONTACTS[7]]
    client.delete(f"/v1/schedules/{rent['id']}", headers=APP)
    client.delete(f"/v1/me/favourites/{CONTACTS[7]}", headers=APP)
    assert me(client)["schedules"] == [] and me(client)["favourites"] == []
    client.post("/v1/me/reset", headers=APP)
    assert len(me(client)["schedules"]) == 1 and len(me(client)["favourites"]) == 1


def test_following_dates():
    assert schedules.following("month", 5, date(2026, 12, 5), include=True) == date(2026, 12, 5)
    assert schedules.following("month", 5, date(2026, 12, 5)) == date(2027, 1, 5)
    assert schedules.following("week", 0, date(2026, 12, 18)) == date(2026, 12, 21)  # a Friday, then Monday


def test_schedule_input_is_checked(client, owner):
    bad = {"phone": CONTACTS[0], "name_bn": "x", "name_en": "x", "amount_poisha": 100, "every": "month", "day": 0}
    assert client.post("/v1/schedules", headers=APP, json=bad).status_code == 422
    assert client.post("/v1/schedules", headers=APP, json={**bad, "every": "week", "day": 9}).status_code == 422


# ---- Limits ----

def test_daily_limits_are_said_before_the_yes(client, owner, monkeypatch):
    monkeypatch.setitem(RULES["limits"]["send"], "day_taka", 700)
    pay(client, approved(client, CONTACTS[0], 500))
    r = client.post("/v1/assess", headers=APP, json={"receiver": CONTACTS[1], "amount_poisha": 30000, "kind": "send", "device_id": "p"})
    assert reason(r) == "day_limit"
    send = next(x for x in me(client)["limits"] if x["kind"] == "send")
    assert (send["day"], send["day_used"], send["day_count_used"]) == (700_00, 500_00, 1)
    shown = {x["kind"]: x["per_payment"] for x in me(client)["limits"]}
    assert {k: shown[k] for k in ("send", "payment", "recharge")} == {"send": 25_000_00, "payment": 25_000_00, "recharge": 1_000_00}
    assert assess(client, CONTACTS[1], 200)  # what is left still goes


def test_a_limit_also_holds_at_payment_time(client, owner, monkeypatch):
    a = approved(client, CONTACTS[0], 500)
    monkeypatch.setitem(RULES["limits"]["send"], "month_taka", 100)
    assert reason(pay(client, a)) == "month_limit"


# ---- Statements ----

def test_a_statement_adds_up(client, owner):
    pay(client, approved(client, CONTACTS[0], 500))
    month = date.today().strftime("%Y-%m")
    s = client.get(f"/v1/me/statement?month={month}", headers=APP).json()
    assert s["closing"] == balance(client)
    assert s["opening"] + s["money_in"] - s["money_out"] == s["closing"]
    assert s["transactions"][-1]["change"] == -500_00
    earlier = (date.today().replace(day=1) - timedelta(days=1)).strftime("%Y-%m")
    before = client.get(f"/v1/me/statement?month={earlier}", headers=APP).json()
    assert before["closing"] == s["opening"]
    assert client.get("/v1/me/statement?month=2026-13", headers=APP).status_code == 422
    assert client.get("/v1/me/statement?month=2099-01", headers=APP).status_code == 422


# ---- Cashback offers ----

def test_a_bill_earns_cashback_once_a_month(client, owner):
    b = bill(client, "electricity", "12345678")
    ok(client, assess(client, b["phone"], b["amount_poisha"] / 100, "bill", bill={"biller": "electricity", "account": "12345678"}), APP)
    back = min(b["amount_poisha"] // 10, 50_00)
    assert balance(client) == START_POISHA - b["amount_poisha"] + back
    latest = me(client)["transactions"][0]
    assert (latest["type"], latest["amount"], latest["name_en"]) == ("cashback", back, "OmniPay Rewards")
    assert next(o for o in me(client)["offers"] if o["id"] == "bill_cashback")["used"]
    c = bill(client, "gas", "123456")
    ok(client, assess(client, c["phone"], c["amount_poisha"] / 100, "bill", bill={"biller": "gas", "account": "123456"}), APP)
    assert balance(client) == START_POISHA - b["amount_poisha"] + back - c["amount_poisha"]  # not twice in a month


def test_shop_cashback_is_only_for_shops(client, owner):
    from conftest import on_omnipay
    on_omnipay(client, SHOPS[0])
    sql(client, "UPDATE accounts SET kind = 'merchant' WHERE phone = %s", SHOPS[0])
    pay(client, approved(client, CONTACTS[0], 600, "payment"))
    assert balance(client) == START_POISHA - 600_00
    pay(client, approved(client, SHOPS[0], 600, "payment"))
    assert balance(client) == START_POISHA - 1200_00 + 25_00


def test_the_demo_account_gets_offers_too(client):
    demo = new_phone(client)
    client.post("/v1/demo", headers=demo)
    a = assess(client, "01810000102", 100, "recharge", demo)
    assert pay(client, a, demo).status_code == 201
    assert balance(client, demo) == START_POISHA - 100_00 + 10_00

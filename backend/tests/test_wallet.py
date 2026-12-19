from concurrent.futures import ThreadPoolExecutor

import pytest
from conftest import ADMIN, APP, logged_in, on_omnipay, sql
from test_api import STRANGER, assess, decide, pay
from test_people import OWNER, PHONE, PIN, by_face, new_phone, sign_up, verify

from vigil.config import RULES
from vigil.seed import CONTACTS, FROZEN, ME, SCAMMER, SHOPS, START_POISHA
from vigil.wallet import _ke, money

FRIEND = "01722222222"


def me(client, headers=APP):
    r = client.get("/v1/me", headers=headers)
    assert r.status_code == 200, r.text
    return r.json()


def balance(client, headers=APP):
    return me(client, headers)["account"]["balance"]


def approved(client, receiver, taka=500, kind="send", headers=APP):
    a = assess(client, receiver, taka, kind, headers)
    assert verify(client, "pin", headers, pin=PIN, assessment_id=a["assessment_id"]).status_code == 200
    return a


def reason(r):
    assert r.status_code in (403, 404, 409), r.text
    return r.json().get("reason") or r.json()["detail"]["reason"]


@pytest.fixture
def owner(client):
    sign_up(client)
    on_omnipay(client, STRANGER, SCAMMER, FROZEN, *CONTACTS)
    return APP


def test_a_new_account_starts_with_the_sample_data_under_its_own_number(client, owner):
    s = me(client)
    assert s["account"] == {"name_bn": "Demo Rahman", "name_en": "Demo Rahman", "phone": PHONE, "balance": START_POISHA}
    assert len(s["transactions"]) == 15 and s["transactions"][0]["id"] == "TXN7K2M15"
    assert [t["phone"] for t in s["transactions"] if t["name_en"] == "My number"] == [PHONE, PHONE]
    assert [t["timestamp"] for t in s["transactions"]] == sorted((t["timestamp"] for t in s["transactions"]), reverse=True)
    assert sum(not n["read"] for n in s["notices"]) == 2
    assert s["contacts"] == s["agents"] == s["agent_requests"] == []  # its contacts are the phone's own
    assert sql(client, "SELECT count(*) n FROM entries WHERE owner = %s", PHONE)[0]["n"] == 15  # opened once, not once per call
    # The sample history isn't evidence about a real number.
    assert client.get(f"/admin/accounts/{PHONE}", headers=ADMIN).json()["transactions"] == []


def test_someone_in_the_owners_own_history_is_not_called_new(client, owner):
    me(client)
    codes = lambda phone: [r["code"] for r in assess(client, phone, 5000)["reasons"]]
    assert "NEW_RECEIVER" not in codes("01910000103") and "NEW_RECEIVER" in codes(STRANGER)


def test_a_payment_moves_money_once(client, owner):
    a = approved(client, STRANGER, 500)
    first, again = pay(client, a, note="ভাড়া"), pay(client, a)
    assert first.json()["transaction"] == again.json()["transaction"]
    assert first.json()["transaction"]["note"] == "ভাড়া"
    assert balance(client) == START_POISHA - 500_00 == again.json()["account"]["balance"]
    assert me(client)["notices"][0]["body_bn"] == "কেউকে ৳৫০০ পাঠানো হয়েছে"
    assert len(client.get(f"/admin/accounts/{STRANGER}", headers=ADMIN).json()["transactions"]) == 1


def test_another_user_receives_the_money(client, owner):
    friend = logged_in(client, FRIEND, "Friend")
    pay(client, approved(client, FRIEND, 750))
    s = me(client, friend)
    assert s["account"]["balance"] == START_POISHA + 750_00
    assert {k: s["transactions"][0][k] for k in ("type", "name_en", "phone", "amount")} == {"type": "received", "name_en": "Demo Rahman", "phone": PHONE, "amount": 750_00}
    assert (s["notices"][0]["title_en"], s["notices"][0]["read"]) == ("Money received", False)
    pay(client, approved(client, FRIEND, 100, "recharge"))  # airtime isn't money in their account
    assert balance(client, friend) == START_POISHA + 750_00


def test_parallel_taps_and_crossing_payments_stay_correct(client, owner):
    friend = logged_in(client, FRIEND)
    a, b = approved(client, FRIEND, 1000), assess(client, PHONE, 300, headers=friend)
    sql(client, "UPDATE assessments SET approved_at = now()")
    with ThreadPoolExecutor(8) as pool:
        jobs = [pool.submit(pay, client, a) for _ in range(4)] + [pool.submit(pay, client, b, friend) for _ in range(4)]
        assert {j.result().status_code for j in jobs} == {201}
    assert (balance(client), balance(client, friend)) == (START_POISHA - 700_00, START_POISHA + 700_00)


def test_parallel_payments_cannot_overspend(client, owner):
    checks = [approved(client, STRANGER, 5000) for _ in range(4)]
    sql(client, "UPDATE assessments SET level = 'safe'")
    with ThreadPoolExecutor(4) as pool:
        assert sorted(pool.map(lambda a: pay(client, a).status_code, checks)) == [201, 201, 409, 409]
    assert balance(client) == START_POISHA - 10_000_00


def test_nothing_moves_without_the_owners_approval(client, owner):
    a = assess(client, STRANGER)
    assert reason(pay(client, a)) == "not_approved"
    verify(client, "pin", pin=PIN)  # logging in again approves no payment
    assert reason(pay(client, a)) == "not_approved"
    approved(client, STRANGER, 900)  # neither does approving another one
    assert reason(pay(client, a)) == "not_approved"
    verify(client, "pin", pin="00000", assessment_id=a["assessment_id"])
    assert reason(pay(client, a)) == "not_approved"
    verify(client, "pin", pin=PIN, assessment_id=a["assessment_id"])
    sql(client, "UPDATE assessments SET approved_at = now() - interval '3 minutes'")
    assert reason(pay(client, a)) == "not_approved"
    sql(client, "UPDATE assessments SET approved_at = now(), created_at = now() - interval '6 minutes'")
    assert reason(pay(client, a)) == "expired"
    assert balance(client) == START_POISHA


def test_a_large_payment_needs_more_than_a_face(client, owner):
    small, large = assess(client, STRANGER, 4999), assess(client, STRANGER, 5000)
    assert (small["strong"], large["strong"]) == (False, True)

    def face(a):
        return client.post("/v1/verify", headers=APP, json={"phone": PHONE, "method": "face", "frames": [OWNER] * 3, "assessment_id": a["assessment_id"]})
    assert face(small).status_code == 200
    assert pay(client, small).status_code == 201
    assert reason(face(large)) == "face_not_enough"
    assert reason(pay(client, large)) == "not_approved"
    verify(client, "pin", pin=PIN, assessment_id=large["assessment_id"])
    assert pay(client, large).status_code == 201


def test_the_fraud_result_is_binding(client, owner):
    danger = approved(client, SCAMMER)
    assert reason(pay(client, danger)) == "risk"
    assert pay(client, danger, accepted_risk=True).status_code == 201
    assert reason(pay(client, approved(client, FROZEN), accepted_risk=True)) == "blocked"
    a = approved(client, STRANGER)
    decide(client, STRANGER, "frozen")  # after the check, before the payment
    assert reason(pay(client, a)) == "blocked"
    b = approved(client, CONTACTS[0])
    decide(client, PHONE, "frozen")
    assert reason(pay(client, b)) == "blocked"


def test_limits(client, owner):
    me(client)  # opens the wallet
    sql(client, "UPDATE wallets SET balance = 99000000")
    for receiver, taka, kind, why in ((STRANGER, 25_001, "send", "limit"), (PHONE, 19, "recharge", "recharge_limit"), (PHONE, 1001, "recharge", "recharge_limit")):
        r = client.post("/v1/assess", headers=APP, json={"receiver": receiver, "amount_poisha": taka * 100, "kind": kind, "device_id": "phone-1"})
        assert reason(r) == why  # said before the yes
    assert reason(pay(client, approved(client, PHONE, 100), accepted_risk=True)) == "self"
    sql(client, "UPDATE wallets SET balance = 10000")
    assert reason(pay(client, approved(client, STRANGER, 101))) == "balance"
    assert pay(client, approved(client, STRANGER, 100)).status_code == 201
    assert balance(client) == 0


def test_nobody_else_can_see_or_use_a_payment(client, owner):
    a = approved(client, STRANGER)
    friend = logged_in(client, FRIEND)
    assert reason(pay(client, a, friend)) == "no_assessment"
    assert reason(verify(client, "pin", pin=PIN, assessment_id=assess(client, STRANGER, headers=friend)["assessment_id"])) == "no_assessment"
    assert client.get("/v1/me", headers=new_phone(client)).status_code == 403


def test_the_account_is_the_same_on_every_phone(client, owner):
    pay(client, approved(client, STRANGER, 500))
    other = new_phone(client)
    by_face(client, 0.9, headers=other)
    assert me(client, other) == me(client)


def test_notifications_name_and_reset(client, owner):
    unread = [n["id"] for n in me(client)["notices"] if not n["read"]]
    friend = logged_in(client, FRIEND)
    client.post("/v1/me/notices/read", headers=friend, json={"ids": unread})  # someone else's
    assert sum(not n["read"] for n in me(client)["notices"]) == 2
    assert sum(not n["read"] for n in client.post("/v1/me/notices/read", headers=APP, json={"ids": unread[:1]}).json()["notices"]) == 1
    assert not any(not n["read"] for n in client.post("/v1/me/notices/read", headers=APP, json={}).json()["notices"])

    assert client.put("/v1/me/name", headers=APP, json={"name": " New Name "}).json()["account"]["name_bn"] == "New Name"
    assert verify(client, "pin", pin=PIN).json()["name"] == "New Name"

    pay(client, approved(client, STRANGER, 500))
    # Starting over would hand a real account the sample balance again, and wipe a loan it owes.
    assert client.post("/v1/me/reset", headers=APP).json() == {"detail": {"reason": "demo_only"}}


def test_only_the_demo_account_starts_over(client):
    pay(client, assess(client, CONTACTS[0], 500))
    assert balance(client) == START_POISHA - 500_00
    s = client.post("/v1/me/reset", headers=APP).json()
    assert (s["account"]["balance"], len(s["transactions"])) == (START_POISHA, 15)


def test_deleting_the_account_deletes_its_money_and_history(client, owner):
    pay(client, approved(client, STRANGER, 500))
    client.delete("/v1/me", headers=APP)
    assert client.get("/v1/me", headers=APP).status_code == 403
    for table in ("wallets", "entries", "notices", "agent_links", "agent_requests"):
        assert sql(client, f"SELECT count(*) n FROM {table} WHERE owner = %s", PHONE)[0]["n"] == 0, table
    sign_up(client)
    assert balance(client) == START_POISHA


def test_the_demo_account_is_private_to_one_install_and_pays_nobody_real(client):
    other = new_phone(client)
    client.post("/v1/demo", headers=other)
    friend = logged_in(client, FRIEND)
    before = balance(client, friend)
    real = assess(client, FRIEND, 500)
    assert real["held"]  # outside its sample world, a number is as good as one without OmniPay
    assert pay(client, real).status_code == pay(client, assess(client, CONTACTS[0], 500)).status_code == 201  # it has no PIN to ask for
    assert (balance(client), balance(client, other), balance(client, friend)) == (START_POISHA - 1000_00, START_POISHA, before)
    assert sql(client, "SELECT claimable FROM held")[0] == {"claimable": False}
    assert me(client)["account"]["phone"] == ME
    assert [c["phone"] for c in me(client)["contacts"]] == CONTACTS
    assert client.put("/v1/me/name", headers=APP, json={"name": "Someone"}).status_code == 409


def test_money_text():
    assert money(12_34_567_50) == ("৳১২,৩৪,৫৬৭.৫০", "৳12,34,567.50")
    assert [money(x)[1] for x in (5, 500_00, 1_000_00, 25_000_00, 1_00_000_00)] == ["৳0.05", "৳500", "৳1,000", "৳25,000", "৳1,00,000"]
    assert (_ke("রহিম"), _ke("01712345678"), _ke("Rahim")) == ("রহিমকে", "০১৭১২৩৪৫৬৭৮-কে", "Rahim-কে")


def test_payments_at_the_same_moment_cant_beat_the_day_limit(client, owner, monkeypatch):
    monkeypatch.setitem(RULES["limits"]["send"], "day_taka", 1000)
    checks = [approved(client, STRANGER, 600) for _ in range(4)]
    sql(client, "UPDATE assessments SET level = 'safe'")
    with ThreadPoolExecutor(4) as pool:
        answers = list(pool.map(lambda a: pay(client, a), checks))
    assert sorted(r.status_code for r in answers) == [201, 409, 409, 409]
    assert {reason(r) for r in answers if r.status_code == 409} == {"day_limit"}


def test_paying_a_person_as_a_payment_is_a_send(client, owner):
    a = assess(client, "01788888888", 500, "payment")  # someone's own QR code, and no OmniPay account
    assert a["held"] is True  # waits for them, instead of vanishing
    assert sql(client, "SELECT kind FROM assessments WHERE id = %s", a["assessment_id"])[0]["kind"] == "send"
    assert sql(client, "SELECT kind FROM assessments WHERE id = %s", assess(client, SHOPS[0], 500, "payment")["assessment_id"])[0]["kind"] == "payment"


def test_a_group_member_over_the_limit_is_refused_before_the_yes(client, owner):
    r = client.post("/v1/assess", headers=APP, json={"receiver": STRANGER, "amount_poisha": 25_001_00, "kind": "send", "device_id": "phone-1"})
    assert reason(r) == "limit"


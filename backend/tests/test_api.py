from conftest import ADMIN, APP

from vigil import db
from vigil.seed import COLLECTOR, CONTACTS, FROZEN, ME, REPORTED, SCAMMER, SHOPS

STRANGER = "01799999999"


def assess(client, receiver, taka=500, kind="send", sender=ME, device="phone-1"):
    r = client.post("/v1/assess", headers=APP, json={"sender": sender, "receiver": receiver, "amount_poisha": taka * 100, "kind": kind, "device_id": device})
    assert r.status_code == 200, r.text
    return r.json()


def codes(a):
    return [r["code"] for r in a["reasons"]]


def report(client, reporter, phone):
    return client.post("/v1/reports", headers=APP, json={"reporter": reporter, "phone": phone})


def decide(client, phone, status):
    return client.post(f"/admin/accounts/{phone}/status", headers=ADMIN, json={"status": status, "reason": "reviewed", "analyst": "tester"})


def pay(client, txn, receiver, taka=500, **extra):
    return client.post("/v1/transactions", headers=APP, json={"id": txn, "sender": ME, "receiver": receiver, "amount_poisha": taka * 100, "kind": "send", "device_id": "phone-1", **extra})


def test_everyday_payments_are_silent(client):
    for receiver, taka, kind in ((CONTACTS[1], 500, "send"), (CONTACTS[5], 2000, "send"), (SHOPS[0], 900, "payment"), (ME, 100, "recharge"), (STRANGER, 500, "send")):
        a = assess(client, receiver, taka, kind)
        assert (a["level"], a["message"]["bn"]) == ("safe", ""), (receiver, a)


def test_each_kind_of_record_gives_its_own_warning(client):
    assert (assess(client, REPORTED)["level"], codes(assess(client, REPORTED))[0]) == ("caution", "REPORTED")
    assert (assess(client, SCAMMER)["level"], codes(assess(client, SCAMMER))[0]) == ("danger", "RECEIVER_FLAGGED")
    assert (assess(client, FROZEN)["level"], codes(assess(client, FROZEN))) == ("blocked", ["RECEIVER_FROZEN"])
    assert (assess(client, COLLECTOR)["level"], codes(assess(client, COLLECTOR))[0]) == ("caution", "FLAGGED_SENDERS")
    assert "৩ জন" in assess(client, REPORTED)["message"]["bn"]


def test_unusual_payment_is_explained_without_any_reports(client):
    a = assess(client, STRANGER, 10_000)
    assert a["level"] in ("caution", "danger")
    assert {"LARGE_AMOUNT", "NEW_RECEIVER"} <= set(codes(a))


def test_reports_build_up_and_one_person_cannot_condemn_a_number(client):
    assert report(client, CONTACTS[0], STRANGER).json() == {"recorded": True}
    assert report(client, CONTACTS[0], STRANGER).json() == {"recorded": False}
    assert assess(client, STRANGER)["level"] == "safe"
    report(client, CONTACTS[1], STRANGER)
    assert assess(client, STRANGER)["level"] == "caution"
    for c in CONTACTS[2:5]:
        report(client, c, STRANGER)
    assert assess(client, STRANGER)["level"] == "danger"


def test_reports_alone_never_block(client):
    for n in range(40):
        client.post("/v1/reports", headers=APP, json={"reporter": f"0166000{n:04d}", "phone": STRANGER})
    assert assess(client, STRANGER)["level"] == "danger"


def test_report_limits(client):
    assert report(client, ME, ME).status_code == 422
    assert [report(client, ME, f"0179000000{i}").status_code for i in range(6)] == [201] * 5 + [429]


def test_analyst_decision_applies_at_once_and_is_audited(client):
    assert decide(client, STRANGER, "frozen").status_code == 200
    assert assess(client, STRANGER)["level"] == "blocked"
    assert client.get(f"/admin/accounts/{STRANGER}", headers=ADMIN).json()["decisions"][0]["analyst"] == "tester"


def test_clearing_an_account_discards_old_reports_but_not_new_ones(client):
    decide(client, REPORTED, "normal")
    assert assess(client, REPORTED)["level"] == "safe"
    report(client, CONTACTS[0], REPORTED)  # people who reported before can't re-report, new ones can
    report(client, CONTACTS[1], REPORTED)
    assert assess(client, REPORTED)["level"] == "caution"


def test_a_frozen_sender_cannot_pay_anyone(client):
    decide(client, ME, "frozen")
    a = assess(client, CONTACTS[1])
    assert (a["level"], codes(a)) == ("blocked", ["SENDER_FROZEN"])


def test_victims_of_a_scammer_are_not_suspects(client):
    assert assess(client, "01550000001")["level"] == "safe"  # sent money to flagged accounts


def test_shops_may_have_many_customers_but_a_personal_number_is_questioned(client):
    for n in range(9):
        for receiver in (SHOPS[0], STRANGER):
            r = client.post("/v1/transactions", headers=APP, json={"id": f"T-{n}-{receiver}", "sender": f"0166000{n:04d}", "receiver": receiver, "amount_poisha": 50_000, "kind": "send", "device_id": "d"})
            assert r.status_code == 201
    assert "MANY_SENDERS" in codes(assess(client, STRANGER))
    assert "MANY_SENDERS" not in codes(assess(client, SHOPS[0]))


def test_checking_changes_nothing_but_completed_payments_do(client):
    for _ in range(5):
        assess(client, STRANGER)
    assert client.get(f"/v1/accounts/{STRANGER}", headers=APP).json()["level"] == "safe"
    assert client.get(f"/admin/accounts/{STRANGER}", headers=ADMIN).json()["transactions"] == []
    a = assess(client, STRANGER)
    assert pay(client, "TXN1", STRANGER, assessment_id=a["assessment_id"]).json() == {"recorded": True}
    assert pay(client, "TXN1", STRANGER, assessment_id=a["assessment_id"]).json() == {"recorded": False}
    assert len(client.get(f"/admin/accounts/{STRANGER}", headers=ADMIN).json()["transactions"]) == 1


def test_an_assessment_cannot_be_reused_for_another_payment(client):
    a = assess(client, CONTACTS[0], 100)
    assert pay(client, "TXN2", CONTACTS[0], 9000, assessment_id=a["assessment_id"]).status_code == 409


def test_look_up_never_reveals_reporters(client):
    body = client.get(f"/v1/accounts/{SCAMMER}", headers=APP)
    assert body.json()["level"] == "danger"
    assert "0155" not in body.text and "reporter" not in body.text


def test_keys(client):
    body = {"sender": ME, "receiver": STRANGER, "amount_poisha": 100, "kind": "send", "device_id": "d"}
    for wrong in ({}, ADMIN, {"Authorization": "Bearer nope"}, {"Authorization": "Bearer "}, {"Authorization": APP["Authorization"].removeprefix("Bearer ")}):
        assert client.post("/v1/assess", json=body, headers=wrong).status_code == 401, wrong
    assert client.get("/admin/accounts", headers=APP).status_code == 401
    assert client.get("/admin/accounts", headers={"X-Admin-Key": "nope"}).status_code == 401
    assert client.get("/health").json() == {"ok": True}


def test_installs_get_their_own_token_and_only_the_hash_is_stored(client):
    tokens = [client.post("/v1/installs").json()["token"] for _ in range(2)]
    assert len(set(tokens)) == 2
    with client.app.state.pool.connection() as c:
        stored = str(c.execute("SELECT * FROM installs").fetchall())
    assert not any(t in stored for t in tokens)
    assert 429 in [client.post("/v1/installs").status_code for _ in range(30)]


def test_behind_render_the_limit_is_per_caller(client, monkeypatch):
    monkeypatch.setenv("RENDER", "true")
    def new(ip):
        return client.post("/v1/installs", headers={"CF-Connecting-IP": ip, "X-Forwarded-For": "9.9.9.9"}).status_code
    assert [new("1.1.1.1") for _ in range(31)][-1] == 429
    assert new("2.2.2.2") == 201


def test_bad_input_is_refused(client):
    good = {"sender": ME, "receiver": STRANGER, "amount_poisha": 100, "kind": "send", "device_id": "d"}
    for bad in ({"amount_poisha": 0}, {"amount_poisha": -5}, {"amount_poisha": 10**12}, {"receiver": "123"}, {"receiver": "' OR 1=1 --"}, {"kind": "loan"}, {"device_id": ""}):
        assert client.post("/v1/assess", headers=APP, json={**good, **bad}).status_code == 422, bad


def test_review_queue_puts_the_most_reported_first(client):
    accounts = client.get("/admin/accounts", headers=ADMIN).json()["accounts"]
    assert [a["phone"] for a in accounts] == [FROZEN, SCAMMER, REPORTED]


def test_other_database_roles_see_nothing(client, url):
    """What Supabase's public web API would see: a role with every grant, but no row-level security policy."""
    import psycopg

    with psycopg.connect(url) as c:  # rolled back at the end
        c.execute("CREATE ROLE web_api_test")
        c.execute("GRANT ALL ON ALL TABLES IN SCHEMA public TO web_api_test")
        counts = [c.execute("SELECT count(*) FROM accounts").fetchone()[0]]
        c.execute("SET LOCAL ROLE web_api_test")
        counts += [c.execute(f"SELECT count(*) FROM {t}").fetchone()[0] for t in db.TABLES]
        c.rollback()
    assert counts[0] > 0 and counts[1:] == [0] * len(db.TABLES)


def test_a_new_user_is_not_warned_about_every_first_payment(client):
    new = "01711111111"
    assert assess(client, STRANGER, 500, sender=new)["level"] == "safe"
    assert assess(client, STRANGER, 9000, sender=new)["level"] == "caution"
    assert assess(client, SCAMMER, 500, sender=new)["level"] == "danger"  # the receiver's record still counts

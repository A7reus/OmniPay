from conftest import ADMIN, APP, logged_in, on_omnipay, sql

from vigil import db
from vigil.seed import COLLECTOR, CONTACTS, FROZEN, ME, REPORTED, SCAMMER, SHOPS

STRANGER = "01799999999"  # has no OmniPay account unless a test gives it one
NEW = CONTACTS[7]  # in the demo account's world, but it never paid them


def assess(client, receiver, taka=500, kind="send", headers=APP, device="phone-1", **more):
    r = client.post("/v1/assess", headers=headers, json={"receiver": receiver, "amount_poisha": round(taka * 100), "kind": kind, "device_id": device, **more})
    assert r.status_code == 200, r.text
    return r.json()


def codes(a):
    return [r["code"] for r in a["reasons"]]


def report(client, reporter, phone):
    return client.post("/v1/reports", headers=APP if reporter == ME else logged_in(client, reporter), json={"phone": phone})


def decide(client, phone, status):
    return client.post(f"/admin/accounts/{phone}/status", headers=ADMIN, json={"status": status, "reason": "reviewed", "analyst": "tester"})


def pay(client, assessment, headers=APP, **extra):
    return client.post("/v1/payments", headers=headers, json={"assessment_id": assessment["assessment_id"], "name_bn": "কেউ", "name_en": "Someone", **extra})


def test_everyday_payments_are_silent(client):
    for receiver, taka, kind in ((CONTACTS[1], 500, "send"), (CONTACTS[5], 2000, "send"), (SHOPS[0], 900, "payment"), (ME, 100, "recharge"), (NEW, 500, "send"), (STRANGER, 50, "recharge")):
        a = assess(client, receiver, taka, kind)
        assert (a["level"], a["message"]["bn"]) == ("safe", ""), (receiver, a)


def test_each_kind_of_record_gives_its_own_warning(client):
    assert (assess(client, REPORTED)["level"], codes(assess(client, REPORTED))[0]) == ("caution", "REPORTED")
    assert (assess(client, SCAMMER)["level"], codes(assess(client, SCAMMER))[0]) == ("danger", "RECEIVER_FLAGGED")
    assert (assess(client, FROZEN)["level"], codes(assess(client, FROZEN))) == ("blocked", ["RECEIVER_FROZEN"])
    assert (assess(client, COLLECTOR)["level"], codes(assess(client, COLLECTOR))[0]) == ("caution", "FLAGGED_SENDERS")
    assert "৩ জন" in assess(client, REPORTED)["message"]["bn"]


def test_unusual_payment_is_explained_without_any_reports(client):
    sql(client, "UPDATE accounts SET first_seen = now() WHERE phone = %s", NEW)  # an account opened today
    a = assess(client, NEW, 10_000)
    assert a["level"] in ("caution", "danger")
    assert {"LARGE_AMOUNT", "NEW_RECEIVER"} <= set(codes(a))


def test_reports_build_up_and_one_person_cannot_condemn_a_number(client):
    assert report(client, CONTACTS[0], NEW).json() == {"recorded": True}
    assert report(client, CONTACTS[0], NEW).json() == {"recorded": False}
    assert assess(client, NEW)["level"] == "safe"
    report(client, CONTACTS[1], NEW)
    assert assess(client, NEW)["level"] == "caution"
    for c in CONTACTS[2:5]:
        report(client, c, NEW)
    assert assess(client, NEW)["level"] == "danger"


def test_reports_alone_never_block(client):
    for n in range(40):
        report(client, f"0166000{n:04d}", NEW)
    assert assess(client, NEW)["level"] == "danger"


def test_report_limits(client):
    me = "01711111111"
    assert report(client, me, me).status_code == 422
    assert [report(client, me, f"0179000000{i}").status_code for i in range(6)] == [201] * 5 + [429]
    assert report(client, ME, "01790000099").status_code == 409  # anyone can open a demo account: it reports only its own sample people
    assert report(client, ME, SCAMMER).status_code == 201


def test_analyst_decision_applies_at_once_and_is_audited(client):
    assert decide(client, NEW, "frozen").status_code == 200
    assert assess(client, NEW)["level"] == "blocked"
    assert client.get(f"/admin/accounts/{NEW}", headers=ADMIN).json()["decisions"][0]["analyst"] == "tester"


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
    victim = "01550000001"  # sent money to flagged accounts
    on_omnipay(client, victim)
    assert assess(client, victim, headers=logged_in(client, "01711111111"))["level"] == "safe"


def test_shops_may_have_many_customers_but_a_personal_number_is_questioned(client):
    for n in range(9):
        for receiver in (SHOPS[0], NEW):
            sender = f"0166000{n:04d}"
            sql(client, "INSERT INTO accounts (phone) VALUES (%s), (%s) ON CONFLICT DO NOTHING", sender, receiver)
            sql(client, "INSERT INTO transactions (id, sender, receiver, amount_poisha, kind) VALUES (%s, %s, %s, 50000, 'send')", f"T-{n}-{receiver}", sender, receiver)
    assert "MANY_SENDERS" in codes(assess(client, NEW))
    assert "MANY_SENDERS" not in codes(assess(client, SHOPS[0]))


def test_checking_changes_nothing_but_completed_payments_do(client):
    for _ in range(5):
        assess(client, NEW)
    assert client.get(f"/v1/accounts/{NEW}", headers=APP).json()["level"] == "safe"
    assert client.get(f"/admin/accounts/{NEW}", headers=ADMIN).json()["transactions"] == []
    a = assess(client, NEW)
    assert [pay(client, a).status_code for _ in range(2)] == [201, 201]
    assert client.get(f"/admin/accounts/{NEW}", headers=ADMIN).json()["transactions"] == []  # the demo account's play money isn't on record
    real = logged_in(client, "01711111111")
    a = assess(client, NEW, headers=real)
    sql(client, "UPDATE assessments SET approved_at = now() WHERE id = %s", a["assessment_id"])
    assert [pay(client, a, real).status_code for _ in range(2)] == [201, 201]
    assert len(client.get(f"/admin/accounts/{NEW}", headers=ADMIN).json()["transactions"]) == 1


def test_look_up_never_reveals_reporters(client):
    body = client.get(f"/v1/accounts/{SCAMMER}", headers=APP)
    assert body.json()["level"] == "danger"
    assert "0155" not in body.text and "reporter" not in body.text


def test_keys(client):
    body = {"receiver": STRANGER, "amount_poisha": 100, "kind": "send", "device_id": "d"}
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
    good = {"receiver": STRANGER, "amount_poisha": 100, "kind": "send", "device_id": "d"}
    for bad in ({"amount_poisha": 0}, {"amount_poisha": -5}, {"amount_poisha": 10**12}, {"receiver": "123"}, {"receiver": "' OR 1=1 --"}, {"kind": "mortgage"}, {"device_id": ""}):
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
    new = logged_in(client, "01711111111")
    on_omnipay(client, STRANGER, SCAMMER)
    assert assess(client, STRANGER, 500, headers=new)["level"] == "safe"
    assert assess(client, STRANGER, 9000, headers=new)["level"] == "caution"
    assert assess(client, SCAMMER, 500, headers=new)["level"] == "danger"  # the receiver's record still counts

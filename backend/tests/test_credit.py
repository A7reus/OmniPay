"""The sample credit score, loans from Kadam Bank, and DPS and FDR savings."""
from conftest import APP, sql
from test_wallet import balance, me, reason

from vigil import banking, savings
from vigil.config import RULES
from vigil.seed import START_POISHA

BANK = banking.BANK.phone


def credit(client):
    r = client.get("/v1/credit", headers=APP)
    assert r.status_code == 200, r.text
    return r.json()


def take(client, kind, amount, plan=None, receiver=BANK):
    """Assesses and pays one payment to or from the bank. Returns the payment's answer."""
    a = client.post("/v1/assess", headers=APP, json={"receiver": receiver, "amount_poisha": amount, "kind": kind, "device_id": "p", "plan_id": plan})
    if a.status_code != 200:
        return a
    assert a.json()["level"] == "safe", a.json()
    return client.post("/v1/payments", headers=APP, json={"assessment_id": a.json()["assessment_id"], "name_bn": "কেউ", "name_en": "Someone"})


def factor(c, key):
    return next(f for f in c["factors"] if f["key"] == key)


def test_a_new_account_s_score_says_why(client):
    c = credit(client)
    assert 500 <= c["score"] < 600 and c["band"] == "fair", c
    assert [f["key"] for f in c["factors"]] == ["history", "income", "payments", "loans", "savings", "balance", "record"]
    assert c["score"] == 300 + sum(f["points"] for f in c["factors"])
    assert factor(c, "savings")["points"] == 0 and len(c["tips"]) == 2
    assert (c["loan"]["limit"], c["loan"]["next"]) == (5000_00, {"score": 620, "limit": 10000_00})
    assert [p["months"] for p in c["savings"]["dps"]] == [6, 12, 24]


def test_a_loan_comes_in_and_is_repaid_for_less_when_paid_early(client):
    assert reason(client.post("/v1/loans", headers=APP, json={"amount_poisha": 6000_00, "months": 3})) == "loan_limit"
    assert reason(client.post("/v1/loans", headers=APP, json={"amount_poisha": 1000_00, "months": 2})) == "loan_term"
    offer = client.post("/v1/loans", headers=APP, json={"amount_poisha": 5000_00, "months": 3}).json()
    assert (offer["status"], offer["interest"], offer["total"], offer["instalment"]) == ("offered", 112_50, 5112_50, 1704_17)
    assert reason(take(client, "loan", 4000_00, offer["id"])) == "loan_changed"  # not the amount offered
    assert take(client, "loan", 5000_00, offer["id"]).status_code == 201
    assert balance(client) == START_POISHA + 5000_00
    assert me(client)["transactions"][0]["type"] == "loan"
    assert reason(take(client, "loan", 5000_00, offer["id"])) == "loan_changed"  # once
    assert reason(client.post("/v1/loans", headers=APP, json={"amount_poisha": 1000_00, "months": 1})) == "loan_active"
    assert credit(client)["loan"]["limit"] == 0

    loan = me(client)["loans"][0]
    assert (loan["status"], loan["due_number"], loan["due"], loan["payoff"], loan["overdue"]) == ("active", 1, 1704_17, 5037_50, False)
    assert reason(take(client, "loan_repay", 5037_51, loan["id"])) == "loan_amount"
    assert take(client, "loan_repay", 1704_17, loan["id"]).status_code == 201
    loan = me(client)["loans"][0]
    assert (loan["paid"], loan["payoff"], loan["due_number"]) == (1704_17, 3333_33, 2)
    before = credit(client)
    assert take(client, "loan_repay", 3333_33, loan["id"]).status_code == 201
    loan = me(client)["loans"][0]
    assert (loan["status"], loan["paid"]) == ("repaid", 5037_50)  # two months' interest saved
    after = credit(client)
    assert factor(after, "loans")["points"] == factor(before, "loans")["points"] + 40
    assert after["loan"]["limit"] >= 5000_00


def test_an_overdue_instalment_costs_the_score(client):
    offer = client.post("/v1/loans", headers=APP, json={"amount_poisha": 1000_00, "months": 3}).json()
    assert take(client, "loan", 1000_00, offer["id"]).status_code == 201
    sql(client, "UPDATE loans SET started_at = now() - interval '40 days'")
    loan = me(client)["loans"][0]
    assert loan["overdue"] and loan["due_number"] == 1
    assert loan["payoff"] == 1000_00 + 2 * 7_50  # two months started
    c = credit(client)
    assert factor(c, "loans")["points"] == 0 and "overdue" in c["tips"][0]["en"]


def test_a_dps_takes_each_instalment_when_asked_and_closes_early_with_half_the_profit(client):
    assert reason(client.post("/v1/savings", headers=APP, json={"type": "dps", "amount_poisha": 700_00, "months": 12})) == "savings_amount"
    plan = client.post("/v1/savings", headers=APP, json={"type": "dps", "amount_poisha": 1000_00, "months": 12}).json()
    assert plan["status"] == "new" and plan["maturity_value"] == savings.promised("dps", 1000_00, 12, 70)
    assert reason(take(client, "savings", 900_00, plan["id"])) == "savings_changed"
    assert take(client, "savings", 1000_00, plan["id"]).status_code == 201
    assert take(client, "savings", 1000_00, plan["id"]).status_code == 201
    p = me(client)["savings"][0]
    assert (p["status"], p["paid_count"], p["paid"], p["matured"]) == ("active", 2, 2000_00, False)
    assert balance(client) == START_POISHA - 2000_00
    assert me(client)["transactions"][0]["note"] == f"DPS {p['code']}"
    assert factor(credit(client), "savings")["points"] > 0

    sql(client, "UPDATE savings SET deposit_days = deposit_days - paid * 73")  # as if deposited 73 days ago
    p = me(client)["savings"][0]
    # 7% for 73 days on the first ৳1,000, and for 43 on the second: it was paid a month early, so it earns from its own month.
    assert (p["profit"], p["profit_now"]) == (22_24, 11_12)  # half of it before the end
    assert reason(take(client, "savings_out", p["payout_now"] - 1, p["id"])) == "savings_changed"
    assert take(client, "savings_out", p["payout_now"], p["id"]).status_code == 201
    assert balance(client) == START_POISHA + 11_12
    p = me(client)["savings"][0]
    assert (p["status"], p["payout"]) == ("closed", 2011_12)
    assert me(client)["transactions"][0]["type"] == "savings_out"


def test_an_fdr_pays_its_full_profit_at_the_end(client):
    assert reason(client.post("/v1/savings", headers=APP, json={"type": "fdr", "amount_poisha": 1000_00, "months": 6})) == "fdr_min"
    plan = client.post("/v1/savings", headers=APP, json={"type": "fdr", "amount_poisha": 10000_00, "months": 6}).json()
    assert take(client, "savings", 10000_00, plan["id"]).status_code == 201
    assert reason(take(client, "savings", 10000_00, plan["id"])) == "savings_changed"  # an FDR is one deposit
    sql(client, "UPDATE savings SET started_at = started_at - interval '200 days', deposit_days = deposit_days - paid * 200")
    p = me(client)["savings"][0]
    assert p["matured"] and p["profit_now"] == p["profit"] == p["maturity_value"] - 10000_00 == 345_20
    assert take(client, "savings_out", p["payout_now"], p["id"]).status_code == 201
    assert balance(client) == START_POISHA + 345_20


def test_only_the_bank_and_only_your_own_plans(client):
    plan = client.post("/v1/savings", headers=APP, json={"type": "fdr", "amount_poisha": 5000_00, "months": 3}).json()
    assert reason(take(client, "savings", 5000_00, plan["id"], receiver="01710000101")) == "bank_changed"
    assert reason(take(client, "savings", 5000_00)) == "savings_changed"  # which plan?
    assert reason(take(client, "loan_repay", 100_00)) == "loan_changed"
    for _ in range(5):
        p = client.post("/v1/savings", headers=APP, json={"type": "dps", "amount_poisha": 500_00, "months": 6}).json()
        assert take(client, "savings", 500_00, p["id"]).status_code == 201
    assert reason(client.post("/v1/savings", headers=APP, json={"type": "dps", "amount_poisha": 500_00, "months": 6})) == "savings_most"
    client.post("/v1/me/reset", headers=APP)
    assert me(client)["savings"] == [] and me(client)["loans"] == []


def test_paying_every_dps_instalment_at_once_earns_no_more(client):
    plan = client.post("/v1/savings", headers=APP, json={"type": "dps", "amount_poisha": 1000_00, "months": 6}).json()
    for _ in range(6):
        assert take(client, "savings", 1000_00, plan["id"]).status_code == 201
    sql(client, "UPDATE savings SET started_at = started_at - interval '180 days', deposit_days = deposit_days - paid * 180")
    p = me(client)["savings"][0]
    assert p["matured"] and p["profit"] <= savings.promised("dps", 1000_00, 6, 60) - 6 * 1000_00


def test_the_largest_loan_can_be_paid_off_in_one_go(client, monkeypatch):
    monkeypatch.setitem(RULES["credit"], "loan_bands", [{"score": 300, "taka": 25000}])
    offer = client.post("/v1/loans", headers=APP, json={"amount_poisha": 25000_00, "months": 1}).json()
    assert take(client, "loan", 25000_00, offer["id"]).status_code == 201
    loan = me(client)["loans"][0]
    assert loan["payoff"] > 25000_00  # more than one payment may be
    assert take(client, "loan_repay", loan["payoff"], loan["id"]).status_code == 201
    assert me(client)["loans"][0]["status"] == "repaid"

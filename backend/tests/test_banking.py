"""Money in and out: the sample bank account and card, cash at sample agents, and sample remittance."""
from conftest import APP, sql
from test_api import assess, pay
from test_wallet import balance, me, reason

from vigil import banking
from vigil.config import RULES
from vigil.seed import CONTACTS, START_POISHA

BANK = banking.BANK.phone
AGENT = next(a for a in banking.AGENTS if a.closes - a.opens == 24)  # open whenever the tests run
BANK_START = RULES["banking"]["bank_start_taka"] * 100


def money(client, kind, taka, receiver=BANK, **more):
    return client.post("/v1/assess", headers=APP, json={"receiver": receiver, "amount_poisha": round(taka * 100), "kind": kind, "device_id": "p", **more})


def test_each_account_has_its_own_bank_account_and_card(client):
    b = me(client)["bank"]
    assert (b["name_en"], b["phone"], b["balance"]) == ("Kadam Bank", BANK, BANK_START)
    assert len(b["account"]) == 4 and len(b["card"]) == 4
    c = client.get("/v1/banking", headers=APP).json()
    assert len(c["agents"]) == 10 and {"lat", "lng", "open_now"} <= set(c["agents"][0])
    assert [p["key"] for p in c["partners"]] == ["morupoth", "sagorpar", "duradesh"]
    assert (c["cash_out_fee_permille"], c["incentive_permille"]) == (15, 25)


def test_money_moves_between_the_bank_and_the_wallet_and_is_never_made(client):
    a = money(client, "add_money", 5000, source="card")
    assert a.status_code == 200, a.text
    assert (a.json()["level"], a.json()["strong"]) == ("safe", True)
    assert pay(client, a.json()).status_code == 201
    assert balance(client) == START_POISHA + 5000_00
    t = me(client)["transactions"][0]
    assert (t["type"], t["name_en"], t["note"]) == ("add_money", "Kadam Bank", f"Card ••{me(client)['bank']['card']}")
    assert me(client)["bank"]["balance"] == BANK_START - 5000_00

    a = money(client, "bank", 2000).json()
    assert pay(client, a).status_code == 201
    assert balance(client) == START_POISHA + 3000_00
    assert me(client)["bank"]["balance"] == BANK_START - 3000_00
    assert me(client)["transactions"][0]["type"] == "bank"

    sql(client, "UPDATE bank_links SET balance = 100")
    assert reason(money(client, "add_money", 10, source="account")) == "bank_balance"
    assert money(client, "add_money", 10).status_code == 422  # where from?
    assert reason(money(client, "bank", 10, receiver=CONTACTS[0])) == "bank_changed"


def test_a_bank_transfer_needs_the_money_in_the_wallet(client):
    a = money(client, "bank", 13000).json()  # more than the wallet's ৳12,450.75
    assert reason(pay(client, a)) == "balance"
    assert me(client)["bank"]["balance"] == BANK_START


def test_cash_out_is_at_an_agent_and_has_a_fee(client):
    assert reason(money(client, "cash_out", 1000, receiver=CONTACTS[0])) == "not_agent"
    a = money(client, "cash_out", 1000, receiver=AGENT.phone).json()
    assert "NEW_RECEIVER" not in [r["code"] for r in a["reasons"]]  # an agent of OmniPay's own, not a stranger
    assert a["fee_poisha"] == 15_00, a
    r = pay(client, a)
    assert r.status_code == 201, (a, r.text)
    assert balance(client) == START_POISHA - 1015_00
    fee, cash = me(client)["transactions"][:2]
    assert (cash["type"], cash["amount"], cash["name_en"]) == ("cash_out", 1000_00, AGENT.name_en)
    assert (fee["type"], fee["amount"]) == ("fee", 15_00)
    assert banking.fee(333) == 5  # rounded up
    # The cash, not the fee, counts against the limit.
    assert next(x for x in me(client)["limits"] if x["kind"] == "cash_out")["day_used"] == 1000_00


def test_cash_in_at_an_agent_needs_no_check_but_has_limits(client):
    r = client.post("/v1/cash-in", headers=APP, json={"agent": AGENT.phone, "amount_poisha": 2000_00})
    assert r.status_code == 201, r.text
    assert balance(client) == START_POISHA + 2000_00
    assert me(client)["transactions"][0]["type"] == "cash_in"
    assert reason(client.post("/v1/cash-in", headers=APP, json={"agent": CONTACTS[0], "amount_poisha": 2000_00})) == "not_agent"
    assert reason(client.post("/v1/cash-in", headers=APP, json={"agent": AGENT.phone, "amount_poisha": 10_00})) == "cash_in_min"
    for _ in range(9):  # ৳2,000 each: ৳20,000 in all, under ৳30,000 a day but the tenth one today
        assert client.post("/v1/cash-in", headers=APP, json={"agent": AGENT.phone, "amount_poisha": 1000_00}).status_code == 201
    assert reason(client.post("/v1/cash-in", headers=APP, json={"agent": AGENT.phone, "amount_poisha": 1000_00})) == "day_limit"


def test_a_remittance_comes_with_its_incentive_once_a_day(client):
    r = client.post("/v1/remittance/sample", headers=APP, json={"partner": "morupoth"})
    assert r.status_code == 201, r.text
    amount = round(500 * 33.10 * 100)
    assert r.json()["incentive_poisha"] == amount * 25 // 1000
    assert balance(client) == START_POISHA + amount + amount * 25 // 1000
    extra, remit = me(client)["transactions"][:2]
    assert (remit["type"], remit["note"], extra["type"], extra["note"]) == ("remittance", "AED 500 × ৳33.10", "incentive", "2.5%")
    assert "Rafiqul Islam" in remit["name_en"]
    assert "Remittance received" in [n["title_en"] for n in me(client)["notices"]]
    assert reason(client.post("/v1/remittance/sample", headers=APP, json={})) == "remit_today"


def test_money_in_shows_in_the_statement_and_a_fresh_start_forgets_the_bank(client):
    from datetime import datetime

    from vigil.bills import DHAKA

    def net():  # this month's, which includes some of the sample history, depending on the date
        s = client.get(f"/v1/me/statement?month={datetime.now(DHAKA):%Y-%m}", headers=APP).json()
        return s["money_in"] - s["money_out"]
    before = net()
    client.post("/v1/remittance/sample", headers=APP, json={"partner": "sagorpar"})
    a = money(client, "cash_out", 100, receiver=AGENT.phone).json()
    pay(client, a)
    remit = round(600 * 27.40 * 100)
    assert net() - before == remit + remit * 25 // 1000 - 101_50
    pay(client, money(client, "bank", 100).json())
    assert client.post("/v1/me/reset", headers=APP).status_code == 200
    assert me(client)["bank"]["balance"] == BANK_START
    assess(client, BANK, 10, "add_money", source="account")  # still works after the reset


def test_a_closed_agent_can_t_be_used(client, monkeypatch):
    monkeypatch.setattr(banking, "is_open", lambda a, now=None: a.closes - a.opens == 24)  # late at night
    shut = banking.AGENTS[0]
    assert reason(money(client, "cash_out", 100, receiver=shut.phone)) == "agent_closed"
    assert reason(client.post("/v1/cash-in", headers=APP, json={"agent": shut.phone, "amount_poisha": 100_00})) == "agent_closed"
    assert money(client, "cash_out", 100, receiver=AGENT.phone).status_code == 200
    assert [a["open_now"] for a in client.get("/v1/banking", headers=APP).json()["agents"]].count(True) == 2

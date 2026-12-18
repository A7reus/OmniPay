"""Buying from sample sellers, the sample web shop's "Pay with OmniPay", donations and the new billers."""
from conftest import APP, sql
from test_api import assess, pay
from test_more_ways_to_pay import bill
from test_wallet import balance, me, owner, reason  # noqa: F401 (owner is a fixture)

from vigil import store
from vigil.seed import CONTACTS, START_POISHA

BUS = store.SELLERS["bus"].phone
GAME = store.SELLERS["game"].phone
SHOP = store.SELLERS["haatbazar"].phone
CHARITY = store.CHARITIES["ashar_alo"].phone


def order(client, item, quantity=1, extra=None, headers=APP):
    return client.post("/v1/store/orders", headers=headers, json={"item": item, "quantity": quantity, "input": extra})


def why(r):
    """A refused order: 422 for what the buyer typed, 404 for an item that isn't sold."""
    assert r.status_code in (404, 422), r.text
    return r.json()["detail"]["reason"]


def check(client, o, **more):
    return client.post("/v1/assess", headers=APP, json={"receiver": o["phone"], "amount_poisha": o["amount"], "kind": "purchase", "device_id": "p", "order_id": o["id"], **more})


def test_the_catalogue_has_everything_but_the_web_shops_goods(client):
    c = client.get("/v1/store", headers=APP).json()
    assert {x["key"] for x in c["categories"]} == {"bus", "train", "movie", "game", "voucher", "pack"}
    assert all(i["category"] != "shop" for i in c["items"]) and len(c["items"]) == 13
    assert [x["key"] for x in c["charities"]] == list(store.CHARITIES)


def test_a_ticket_is_priced_by_the_server_paid_once_and_has_a_code(client):
    r = order(client, "bus_ctg", 2)
    assert r.status_code == 201, r.text
    o = r.json()
    assert (o["amount"], o["phone"], o["status"], o["seller_en"]) == (1360_00, BUS, "pending", "Shonar Tori Paribahan")
    assert "2 seats" in o["detail_en"] and "সিট" in o["detail_bn"]
    a = check(client, o).json()
    assert pay(client, a).status_code == 201
    t = me(client)["transactions"][0] if me(client)["transactions"][0]["type"] == "purchase" else me(client)["transactions"][1]
    bought = me(client)["orders"][0]
    assert (t["type"], t["name_en"], t["note"]) == ("purchase", "Shonar Tori Paribahan", bought["code"])
    assert (bought["status"], bought["transaction_id"], len(bought["code"])) == ("paid", t["id"], 6)
    assert balance(client) == START_POISHA - 1360_00 + 25_00  # and the shop cashback, since it's over ৳500
    assert "Purchase complete" in [n["title_en"] for n in me(client)["notices"]]
    assert reason(check(client, o)) == "order_paid"


def test_an_order_is_paid_exactly_as_it_is_and_only_while_it_lasts(client):
    o = order(client, "game_100", extra="12345678").json()
    assert "12345678" in o["detail_en"]
    assert reason(check(client, {**o, "amount": o["amount"] - 100})) == "order_changed"
    assert reason(check(client, {**o, "phone": SHOP})) == "order_changed"
    assert client.post("/v1/assess", headers=APP, json={"receiver": GAME, "amount_poisha": 12000, "kind": "purchase", "device_id": "p"}).status_code == 422
    sql(client, "UPDATE orders SET expires_at = now() - interval '1 minute' WHERE id = %s", o["id"])
    assert reason(check(client, o)) == "order_expired"


def test_an_order_is_checked_when_it_is_made(client):
    assert why(order(client, "game_100")) == "player_id"
    assert why(order(client, "pack_10gb", extra="0123")) == "phone"
    assert order(client, "pack_10gb", extra="+880 1712-345678").json()["input"] == "01712345678"
    assert why(order(client, "voucher_cha_200", 2)) == "one_only"
    assert why(order(client, "shop_jute")) == "no_item"  # only on the web shop
    assert why(order(client, "casino")) == "no_item"
    assert order(client, "bus_ctg", 5).status_code == 422


def test_someone_elses_app_order_cant_be_paid(client, owner):
    mine = order(client, "voucher_cha_200").json()
    other = sql(client, "SELECT gen_random_uuid()::text AS id")[0]["id"]
    sql(client, "INSERT INTO orders (id, item, quantity, seller, amount, detail_bn, detail_en, owner, expires_at) "
                "VALUES (%s, 'voucher_cha_200', 1, 'chaghor', 20000, 'x', 'x', 'someone-else', now() + interval '5 minutes')", other)
    assert reason(check(client, {**mine, "id": other})) == "no_order"
    assert client.get(f"/v1/orders/{other}", headers=APP).status_code == 404
    assert client.get(f"/v1/orders/{mine['id']}", headers=APP).json()["name_en"] == "Cha Ghor voucher ৳200"


def test_the_web_shop_checkout_is_paid_by_whoever_scans_it(client):
    page = client.get("/shop")
    assert page.status_code == 200 and "Haatbazar" in page.text and "shop_cushion" in page.text
    assert client.post("/shop/orders", json={"item": "bus_ctg"}).status_code == 404  # the app's catalogue isn't sold there
    w = client.post("/shop/orders", json={"item": "shop_cushion"}).json()
    assert w["link"] == f"omnipay://pay?to={SHOP}&name=Haatbazar&amount=650&ref=order:{w['id']}"
    assert w["qr_svg"].startswith("<svg")
    assert client.get(f"/shop/orders/{w['id']}").json() == {"status": "pending"}
    seen = client.get(f"/v1/orders/{w['id']}", headers=APP).json()
    assert (seen["amount"], seen["web"], seen["name_en"]) == (650_00, True, "Nakshi kantha cushion cover")
    a = check(client, seen).json()
    assert pay(client, a).status_code == 201
    assert client.get(f"/shop/orders/{w['id']}").json() == {"status": "paid"}
    assert me(client)["orders"][0]["id"] == w["id"]
    sql(client, "UPDATE orders SET expires_at = now() - interval '1 minute' WHERE id = %s", w["id"])
    assert client.get(f"/shop/orders/{w['id']}").json() == {"status": "paid"}  # paid stays paid


def test_a_donation_goes_only_to_a_charity(client):
    a = assess(client, CHARITY, 500, "donation")
    assert pay(client, a).status_code == 201
    t = me(client)["transactions"][0]
    assert (t["type"], t["name_en"], t["amount"]) == ("donation", "Ashar Alo Foundation", 500_00)
    assert me(client)["notices"][0]["title_en"] == "Thank you for your donation"
    assert balance(client) == START_POISHA - 500_00  # no cashback on giving
    no = lambda receiver, taka: client.post("/v1/assess", headers=APP, json={"receiver": receiver, "amount_poisha": taka * 100, "kind": "donation", "device_id": "p"})  # noqa: E731
    assert reason(no(CONTACTS[0], 100)) == "not_charity"
    assert reason(no(CHARITY, 5)) == "donation_min"


def test_the_new_billers_have_bills(client):
    for key, name in (("education", "Alorghor School"), ("tax", "Sabujpur Municipality"), ("insurance", "Chhaya Insurance"),
                      ("microfinance", "Somota Microfinance"), ("cable", "Rongdhonu Cable")):
        b = bill(client, key)
        assert (b["name_en"], b["paid"]) == (name, False)


def test_starting_over_forgets_purchases(client):
    o = order(client, "voucher_cha_200").json()
    pay(client, check(client, o).json())
    assert me(client)["orders"]
    client.post("/v1/me/reset", headers=APP)
    assert me(client)["orders"] == []

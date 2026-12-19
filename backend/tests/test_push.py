"""Push notifications: the app's Firebase settings, its address for messages, and what is sent when (to a fake Google)."""
import base64
import json
import time

import httpx
import pytest
from conftest import APP, logged_in, sql
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from test_agents import ask, pkce, register, tool, waiting
from test_agents import connect as connect_agent
from test_people import PHONE, sign_up
from test_wallet import FRIEND, approved
from test_api import pay

from vigil import push

TOKEN = "phone-token-" + "x" * 40
APP_SETTINGS = {"project_id": "omnipay-test", "app_id": "1:2:android:3", "api_key": "AIza-test", "sender_id": "2"}


class Sent(list):
    """Messages Google accepted, and the tokens it says are gone."""
    def __init__(self):
        super().__init__()
        self.gone = set()


@pytest.fixture
def google(client, monkeypatch):
    """Firebase turned on, with Google replaced by a recorder. Yields the messages sent."""
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()).decode()
    account = {"type": "service_account", "project_id": "omnipay-test", "client_email": "push@test", "private_key": pem, "token_uri": "https://oauth2.test/token"}
    monkeypatch.setenv("FIREBASE_SERVICE_ACCOUNT", base64.b64encode(json.dumps(account).encode()).decode())
    monkeypatch.setenv("FIREBASE_APP", json.dumps(APP_SETTINGS))
    sent = Sent()
    gone = sent.gone

    def answer(request: httpx.Request) -> httpx.Response:
        if request.url.host == "oauth2.test":
            assert b"jwt-bearer" in request.content
            return httpx.Response(200, json={"access_token": "google-access", "expires_in": 3600})
        assert request.headers["authorization"] == "Bearer google-access"
        assert request.url.path == "/v1/projects/omnipay-test/messages:send"
        message = json.loads(request.content)["message"]
        if message["token"] in gone:
            return httpx.Response(404, json={"error": {"status": "NOT_FOUND", "details": [{"errorCode": "UNREGISTERED"}]}})
        sent.append(message)
        return httpx.Response(200, json={"name": "projects/omnipay-test/messages/1"})

    monkeypatch.setattr(push, "current", push.Push(client.app.state.pool, httpx.MockTransport(answer), delay=0))
    yield sent


def arrived(sent, count=1):
    """Pushes go out on a background thread; wait for them."""
    for _ in range(100):
        if len(sent) >= count:
            return sent
        time.sleep(0.02)
    return sent


def test_push_is_off_without_firebase(client):
    assert client.get("/v1/push/config", headers=APP).json() == {"reason": "off"}
    assert client.get("/v1/push/config").status_code == 401  # only the app asks


def test_the_app_gets_its_firebase_settings(client, google):
    assert client.get("/v1/push/config", headers=APP).json() == APP_SETTINGS


def test_a_token_belongs_to_one_phone(client, google):
    sign_up(client)
    assert client.put("/v1/me/push-token", headers=APP, json={"token": "short"}).status_code == 422
    assert client.put("/v1/me/push-token", headers=APP, json={"token": TOKEN}).json() == {"ok": True}
    other = logged_in(client, FRIEND)
    assert client.put("/v1/me/push-token", headers=other, json={"token": TOKEN}).status_code == 200  # the same phone, now logged in to another account
    assert sql(client, "SELECT phone FROM installs WHERE push_token = %s", TOKEN) == [{"phone": FRIEND}]


def test_money_received_reaches_the_receiver(client, google):
    sign_up(client)
    friend = logged_in(client, FRIEND, "Friend")
    client.put("/v1/me/push-token", headers=friend, json={"token": TOKEN})
    pay(client, approved(client, FRIEND, 750))
    [message] = arrived(google)
    assert message["token"] == TOKEN and message["android"] == {"priority": "high", "ttl": "86400s"}
    assert message["data"] == {"kind": "money", "title_bn": "টাকা পেয়েছেন", "title_en": "Money received",
                               "body_bn": "Demo Rahman আপনাকে ৳৭৫০ পাঠিয়েছেন", "body_en": "Demo Rahman sent you ৳750"}
    assert all(isinstance(v, str) for v in message["data"].values())  # FCM data must be strings


def test_a_logged_out_phone_hears_nothing(client, google):
    sign_up(client)
    friend = logged_in(client, FRIEND, "Friend")
    client.put("/v1/me/push-token", headers=friend, json={"token": TOKEN})
    client.post("/v1/me/logout", headers=friend)
    pay(client, approved(client, FRIEND, 750))
    time.sleep(0.5)
    assert google == []


def test_an_agent_request_reaches_the_owner(client, google, monkeypatch):
    from vigil.config import RULES
    monkeypatch.setitem(RULES["agents"], "wait_seconds", 0)
    sign_up(client)
    client.put("/v1/me/push-token", headers=APP, json={"token": TOKEN})

    client_id, (_, challenge) = register(client).json()["client_id"], pkce()
    ask(client, client_id, challenge)
    [link] = arrived(google)
    assert link["data"]["kind"] == "agent_request" and link["data"]["id"] == str(waiting(client)[-1]["id"])
    seconds = RULES["agents"]["request_minutes"] * 60
    assert (link["data"]["title_en"], link["data"]["expires_seconds"], link["android"]["ttl"]) == ("Claude wants to connect", str(seconds), f"{seconds}s")

    google.clear()
    sql(client, "INSERT INTO people (phone, name, nid_last4, pin_hash) VALUES (%s, 'Friend', '7890', '') ON CONFLICT DO NOTHING", FRIEND)
    token = connect_agent(client)["access_token"]
    google.clear()
    asked = tool(client, token, "send_money", phone=FRIEND, amount_taka=750)["structuredContent"]
    [send] = arrived(google)
    assert send["data"]["id"] == asked["request_id"]
    assert (send["data"]["title_en"], send["data"]["body_en"]) == ("Claude asks to send money", f"৳750 to {FRIEND}. Open OmniPay to approve or decline.")
    assert send["data"]["body_bn"].startswith("০১৭২২২২২২২২ নম্বরে ৳৭৫০")


def test_a_dead_token_is_forgotten(client, google):
    sign_up(client)
    client.put("/v1/me/push-token", headers=APP, json={"token": TOKEN})
    google.gone.add(TOKEN)
    push.money_received(PHONE, "bn", "en")
    for _ in range(100):
        if sql(client, "SELECT push_token FROM installs WHERE push_token IS NOT NULL") == []:
            break
        time.sleep(0.02)
    assert sql(client, "SELECT push_token FROM installs WHERE push_token IS NOT NULL") == []

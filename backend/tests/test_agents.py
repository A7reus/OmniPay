"""Phone contacts and which of them have OmniPay, then AI agents: OAuth, MCP, and the owner's approval in the app."""
import base64
import hashlib
import re
import secrets
import time
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import parse_qs, urlsplit

import anyio
import httpx2
import pytest
from conftest import APP, logged_in, on_omnipay, sql
from mcp import Client
from mcp.client.streamable_http import streamable_http_client
from test_api import STRANGER, assess, decide, pay
from test_people import OWNER, PHONE, PIN, add_finger, finger, new_phone, sign_up, verify  # noqa: F401 (finger is a fixture)
from test_wallet import FRIEND, balance, me, reason

from vigil.config import RULES
from vigil.seed import CONTACTS, FROZEN, SCAMMER, SHOPS, START_POISHA

REDIRECT = "http://localhost:33418/callback"


@pytest.fixture
def owner(client, monkeypatch):
    monkeypatch.setitem(RULES["agents"], "wait_seconds", 0)  # tools answer "pending" at once instead of waiting for the app
    sign_up(client)
    return APP


# ---- Part 1: real contacts, and money only to OmniPay accounts ----

def test_lookup_says_which_contacts_have_omnipay(client, owner):
    on_omnipay(client, FRIEND)
    asked = [FRIEND, STRANGER, CONTACTS[0], "123", 1712345678, None, "+8801722222222", FRIEND, PHONE]
    assert client.post("/v1/people/lookup", headers=APP, json={"phones": asked}).json() == {"on_omnipay": [FRIEND, PHONE]}
    assert client.post("/v1/people/lookup", headers=APP, json={"phones": [STRANGER] * 1001}).status_code == 422
    assert not sql(client, "SELECT 1 FROM people WHERE phone = %s", STRANGER)
    assert client.post("/v1/people/lookup", json={"phones": []}).status_code == 401


def test_the_demo_world_counts_as_on_omnipay(client):
    on_omnipay(client, FRIEND)
    got = client.post("/v1/people/lookup", headers=APP, json={"phones": [CONTACTS[0], SHOPS[1], STRANGER, FRIEND]}).json()
    assert got == {"on_omnipay": [CONTACTS[0], SHOPS[1], FRIEND]}
    assert [429] == [client.post("/v1/people/lookup", headers=APP, json={"phones": []}).status_code for _ in range(20)][-1:]


def test_money_to_a_number_without_omnipay_is_said_to_wait_before_the_user_confirms(client, owner):
    a = assess(client, STRANGER)
    assert (a["held"], a["held_days"]) == (True, RULES["held"]["days"])
    assert assess(client, STRANGER, 50, "recharge")["held"] is False  # any number can get airtime
    on_omnipay(client, STRANGER)
    assert assess(client, STRANGER)["held"] is False


# ---- Connecting an agent ----

def pkce():
    verifier = secrets.token_urlsafe(48)
    return verifier, base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip("=")


def register(client, *uris, name="Claude"):
    return client.post("/oauth/register", json={"redirect_uris": list(uris or [REDIRECT]), "client_name": name})


def params(client_id, challenge, **more):
    return {"response_type": "code", "client_id": client_id, "redirect_uri": REDIRECT, "code_challenge": challenge,
            "code_challenge_method": "S256", "state": "st4te", **more}


def ask(client, client_id, challenge, phone=PHONE, **more):
    """The browser: opens the page, types the number. Returns the waiting page's ticket and code."""
    page = client.get("/oauth/authorize", params=params(client_id, challenge, **more))
    assert page.status_code == 200 and 'lang="bn"' in page.text and '<label for="phone">' in page.text, page.text
    r = client.post("/oauth/authorize", data={**params(client_id, challenge, **more), "phone": phone})
    assert r.status_code == 200, r.text
    assert 'aria-live="polite"' in r.text and "Check again" in r.text and "approve with your face or fingerprint" in r.text
    return re.search(r'data-ticket="([^"]+)"', r.text)[1], re.search(r'class="code"><span aria-hidden="true">(\d{4})<', r.text)[1]


def waiting(client, headers=APP):
    return client.get("/v1/me/agent-requests", headers=headers).json()["requests"]


def answer(client, ident, approve=True, headers=APP, **more):
    return client.post(f"/v1/me/agent-requests/{ident}", headers=headers, json={"approve": approve, **more})


def by_face(client, ident, headers=APP):
    return verify(client, "face", headers, frames=[OWNER] * 3, agent_request_id=ident)


def redirected(client, ticket):
    status = client.get("/oauth/authorize/status", params={"ticket": ticket}).json()
    return status["status"], parse_qs(urlsplit(status.get("redirect", "")).query)


def exchange(client, client_id, code, verifier):
    return client.post("/oauth/token", data={"grant_type": "authorization_code", "code": code, "code_verifier": verifier, "client_id": client_id, "redirect_uri": REDIRECT})


def connect(client, scope=None, allow=None) -> dict:
    """The whole flow: register, the page, the app approves with a face, the code becomes tokens."""
    client_id, (verifier, challenge) = register(client).json()["client_id"], pkce()
    ticket, _ = ask(client, client_id, challenge, **({"scope": scope} if scope else {}))
    ident = waiting(client)[-1]["id"]
    assert by_face(client, ident).status_code == 200
    assert answer(client, ident, **({"scopes": allow} if allow else {})).status_code == 200
    _, query = redirected(client, ticket)
    tokens = exchange(client, client_id, query["code"][0], verifier).json()
    return {**tokens, "client_id": client_id}


def test_discovery(client, monkeypatch):
    for path in ("/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp"):
        assert client.get(path).json() == {"resource": "http://testserver/mcp", "authorization_servers": ["http://testserver"],
                                           "scopes_supported": ["balance", "history", "payments"], "bearer_methods_supported": ["header"], "resource_name": "OmniPay"}
    monkeypatch.setenv("PUBLIC_URL", "https://omnipay.example/")
    m = client.get("/.well-known/oauth-authorization-server").json()
    assert (m["issuer"], m["authorization_endpoint"], m["token_endpoint"], m["registration_endpoint"], m["revocation_endpoint"]) == (
        "https://omnipay.example", "https://omnipay.example/oauth/authorize", "https://omnipay.example/oauth/token",
        "https://omnipay.example/oauth/register", "https://omnipay.example/oauth/revoke")
    assert (m["code_challenge_methods_supported"], m["token_endpoint_auth_methods_supported"], m["grant_types_supported"]) == (
        ["S256"], ["none"], ["authorization_code", "refresh_token"])
    r = client.options("/oauth/token", headers={"Origin": "http://localhost:6274", "Access-Control-Request-Method": "POST"})
    assert (r.status_code, r.headers["access-control-allow-origin"]) == (204, "*")
    assert "access-control-allow-origin" not in client.get("/v1/me", headers=APP).headers


def test_registration(client):
    good = ["https://claude.ai/api/mcp/auth_callback", "http://localhost:6274/oauth/callback", "http://127.0.0.1:9/cb", "http://[::1]:8080/cb",
            "cursor://anysphere.cursor-retrieval/oauth/callback", "com.example.app:/callback"]
    r = register(client, *good, name="  Claude\n" + "x" * 100)
    assert r.status_code == 201
    body = r.json()
    assert (body["redirect_uris"], body["client_name"], body["token_endpoint_auth_method"]) == (good, "Claude " + "x" * 33, "none")
    assert body["client_id"] and body["client_id_issued_at"] > 0 and "client_secret" not in body
    assert client.post("/oauth/register", json={"redirect_uris": [REDIRECT]}).json()["client_name"] == "AI agent"
    for bad in ("javascript:alert(1)", "data:text/html,hi", "http://evil.example/cb", "file:///etc/passwd", "https://ok.example/cb#x",
                "vbscript:x", "https://", "", "not a url", "http://localhost.evil.example/cb"):
        r = register(client, bad)
        assert (r.status_code, r.json()["error"]) == (400, "invalid_redirect_uri"), bad
    assert client.post("/oauth/register", json={}).status_code == 400
    assert client.post("/oauth/register", json={"redirect_uris": [REDIRECT] * 11}).status_code == 400


def test_the_page_refuses_what_it_cannot_trust(client, owner):
    client_id, (_, challenge) = register(client).json()["client_id"], pkce()
    for bad in ({"client_id": "nope"}, {"redirect_uri": "https://evil.example/cb"}):
        r = client.get("/oauth/authorize", params={**params(client_id, challenge), **bad}, follow_redirects=False)
        assert r.status_code == 400 and "location" not in r.headers and 'role="alert"' in r.text  # never sent anywhere unchecked
    for bad, error in (({"code_challenge_method": "plain"}, "invalid_request"), ({"code_challenge": ""}, "invalid_request"),
                       ({"scope": "balance admin"}, "invalid_scope"), ({"response_type": "token"}, "unsupported_response_type")):
        r = client.get("/oauth/authorize", params={**params(client_id, challenge), **bad}, follow_redirects=False)
        query = parse_qs(urlsplit(r.headers["location"]).query)
        assert (r.status_code, r.headers["location"].split("?")[0], query["error"], query["state"]) == (303, REDIRECT, [error], ["st4te"])
    r = client.post("/oauth/authorize", data={**params(client_id, challenge), "phone": STRANGER})
    assert r.status_code == 404 and "No OmniPay account uses this number" in r.text
    assert client.post("/oauth/authorize", data={**params(client_id, challenge), "phone": "12345"}).status_code == 422
    assert r.headers["x-frame-options"] == "DENY" and "frame-ancestors 'none'" in r.headers["content-security-policy"]


def test_connecting_an_agent(client, owner):
    client_id, (verifier, challenge) = register(client).json()["client_id"], pkce()
    ticket, code = ask(client, client_id, challenge, phone=" +880 1711-111111", scope="balance history")
    [req] = waiting(client)
    assert {k: req[k] for k in ("kind", "agent", "code", "scopes", "amount_poisha", "receiver", "strong", "risk")} == {
        "kind": "link", "agent": "Claude", "code": code, "scopes": ["balance", "history"], "amount_poisha": None, "receiver": None, "strong": False, "risk": None}
    assert req["expires_at"] - req["created_at"] == RULES["agents"]["request_minutes"] * 60_000
    assert me(client)["agent_requests"] == [req]

    assert redirected(client, ticket)[0] == "pending"
    still = client.get("/oauth/authorize/wait", params={"ticket": ticket}, follow_redirects=False)  # without JavaScript
    assert still.status_code == 200 and "Not approved yet" in still.text
    assert (answer(client, req["id"]).status_code, answer(client, req["id"]).json()) == (403, {"reason": "verify_first"})
    assert verify(client, "pin", pin=PIN, agent_request_id=req["id"]).json() == {"reason": "biometric_only"}
    assert answer(client, req["id"]).json() == {"reason": "verify_first"}  # a PIN for something else doesn't count either
    assert by_face(client, req["id"]).status_code == 200
    s = answer(client, req["id"], scopes=["balance", "payments"]).json()  # allowed less than it asked for, and nothing more
    assert [(a["name"], a["scopes"], a["last_used_at"]) for a in s["agents"]] == [("Claude", ["balance"], None)]
    assert s["agent_requests"] == []

    r = client.get("/oauth/authorize/wait", params={"ticket": ticket}, follow_redirects=False)
    assert r.status_code == 303 and r.headers["location"].startswith(REDIRECT + "?code=")
    query = parse_qs(urlsplit(r.headers["location"]).query)
    assert query["state"] == ["st4te"]
    assert redirected(client, ticket)[0] == "gone"  # the code is handed over once
    assert exchange(client, "someone-else", query["code"][0], verifier).json()["error"] == "invalid_grant"
    assert exchange(client, client_id, query["code"][0], verifier).json()["error"] == "invalid_grant"  # used up by the wrong try

    tokens = connect(client, scope="balance")
    assert (tokens["token_type"], tokens["scope"], tokens["expires_in"]) == ("Bearer", "balance", 3600)
    assert not sql(client, "SELECT 1 FROM agent_tokens WHERE hash IN (%s, %s)", tokens["access_token"], tokens["refresh_token"])  # only hashes
    assert exchange(client, tokens["client_id"], "used-or-made-up", verifier).json()["error"] == "invalid_grant"


def test_a_wrong_verifier_gets_nothing(client, owner):
    client_id, (verifier, challenge) = register(client).json()["client_id"], pkce()
    ticket, _ = ask(client, client_id, challenge)
    ident = waiting(client)[0]["id"]
    by_face(client, ident)
    answer(client, ident)
    code = redirected(client, ticket)[1]["code"][0]
    r = exchange(client, client_id, code, pkce()[0])
    assert (r.status_code, r.json()["error"]) == (400, "invalid_grant")
    assert exchange(client, client_id, code, verifier).status_code == 400


def test_declining_a_connection_and_limits(client, owner):
    client_id, (_, challenge) = register(client).json()["client_id"], pkce()
    ticket, _ = ask(client, client_id, challenge)
    assert answer(client, waiting(client)[0]["id"], approve=False).json()["agents"] == []
    status, query = redirected(client, ticket)
    assert (status, query["error"], query["state"]) == ("denied", ["access_denied"], ["st4te"])
    for _ in range(RULES["agents"]["link_requests_per_hour"] - 1):
        ask(client, client_id, challenge)
    r = client.post("/oauth/authorize", data={**params(client_id, challenge), "phone": PHONE})
    assert r.status_code == 429 and "Too many tries" in r.text
    sql(client, "UPDATE agent_requests SET expires_at = now(), created_at = now() - interval '2 hours'")
    assert waiting(client) == []
    assert redirected(client, ask(client, client_id, challenge)[0])[0] == "pending"


def test_refresh_tokens_rotate(client, owner):
    def refresh(token, client_id):
        return client.post("/oauth/token", data={"grant_type": "refresh_token", "refresh_token": token, "client_id": client_id}).json()
    t = connect(client)
    assert refresh(t["refresh_token"], "someone-else")["error"] == "invalid_grant"  # and that used it up
    t = connect(client)
    fresh = refresh(t["refresh_token"], t["client_id"])
    assert fresh["access_token"] != t["access_token"] and fresh["scope"] == "balance history payments"
    assert refresh(t["refresh_token"], t["client_id"])["error"] == "invalid_grant"  # the old one stopped working
    assert refresh(fresh["refresh_token"], t["client_id"])["token_type"] == "Bearer"
    assert rpc(client, fresh["access_token"], "ping").status_code == 200
    assert rpc(client, t["access_token"], "ping").status_code == 200  # access tokens run out by themselves
    sql(client, "UPDATE agent_tokens SET expires_at = now()")
    assert rpc(client, t["access_token"], "ping").status_code == 401
    assert client.post("/oauth/token", data={"grant_type": "password"}).json()["error"] == "unsupported_grant_type"


def test_disconnecting(client, owner):
    t = connect(client)
    assert rpc(client, t["access_token"], "ping").status_code == 200
    s = me(client)
    assert s["agents"][0]["last_used_at"] is not None
    s = client.delete(f"/v1/me/agents/{s['agents'][0]['id']}", headers=APP).json()
    assert s["agents"] == []
    r = rpc(client, t["access_token"], "ping")
    assert r.status_code == 401 and 'error="invalid_token"' in r.headers["www-authenticate"]
    assert client.post("/oauth/token", data={"grant_type": "refresh_token", "refresh_token": t["refresh_token"], "client_id": t["client_id"]}).status_code == 400

    t = connect(client)  # the agent can let go by itself, too
    assert client.post("/oauth/revoke", data={"token": t["refresh_token"]}).status_code == 200
    assert me(client)["agents"] == [] and rpc(client, t["access_token"], "ping").status_code == 401

    t = connect(client)
    assert client.post("/v1/me/reset", headers=APP).json() == {"detail": {"reason": "demo_only"}}  # a real account can't start over
    assert rpc(client, t["access_token"], "ping").status_code == 200
    assert client.delete("/v1/me", headers=APP).json() == {"detail": {"reason": "verify_first"}}  # connecting was approved by face
    assert verify(client, "pin", pin=PIN).status_code == 200
    assert client.delete("/v1/me", headers=APP).json() == {"deleted": True}
    assert rpc(client, t["access_token"], "ping").status_code == 401
    for table in ("agent_links", "agent_requests"):
        assert not sql(client, f"SELECT 1 FROM {table} WHERE owner = %s", PHONE), table
    assert not sql(client, "SELECT 1 FROM agent_tokens")


# ---- MCP ----

def rpc(client, token, method, params=None, ident=1, headers=None):
    body = {"jsonrpc": "2.0", "method": method, **({"id": ident} if ident is not None else {}), **({"params": params} if params is not None else {})}
    return client.post("/mcp", json=body, headers={"Authorization": f"Bearer {token}", "Accept": "application/json, text/event-stream", **(headers or {})})


def tool(client, token, name, **arguments):
    r = rpc(client, token, "tools/call", {"name": name, "arguments": arguments})
    assert r.status_code == 200, r.text
    return r.json()["result"]


def test_mcp_needs_a_token(client):
    r = client.post("/mcp", json={"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}})
    assert r.status_code == 401
    assert r.headers["www-authenticate"] == 'Bearer resource_metadata="http://testserver/.well-known/oauth-protected-resource"'
    assert "invalid_token" in rpc(client, "made-up", "ping").headers["www-authenticate"]
    assert client.get("/mcp").status_code == 405


def test_mcp_protocol(client, owner):
    t = connect(client, scope="balance")["access_token"]
    init = rpc(client, t, "initialize", {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "test", "version": "1"}}).json()["result"]
    assert (init["protocolVersion"], init["serverInfo"]["name"], init["capabilities"]) == ("2025-06-18", "OmniPay", {"tools": {"listChanged": False}})
    assert "face or fingerprint" in init["instructions"]
    assert rpc(client, t, "initialize", {"protocolVersion": "1999-01-01"}).json()["result"]["protocolVersion"] == "2025-11-25"
    assert rpc(client, t, "notifications/initialized", ident=None).status_code == 202
    assert rpc(client, t, "ping").json() == {"jsonrpc": "2.0", "id": 1, "result": {}}
    assert rpc(client, t, "resources/list").json()["error"]["code"] == -32601
    assert client.post("/mcp", content=b"{nope", headers={"Authorization": f"Bearer {t}"}).json()["error"]["code"] == -32700
    assert rpc(client, t, "ping", headers={"MCP-Protocol-Version": "1999-01-01"}).status_code == 400

    tools = {x["name"] for x in rpc(client, t, "tools/list").json()["result"]["tools"]}
    assert tools == {"get_balance", "check_number"}  # only what the owner allowed
    assert tool(client, t, "get_balance")["structuredContent"] == {"balance_taka": START_POISHA / 100, "balance_text": "৳12,450.75"}
    refused = tool(client, t, "send_money", phone=FRIEND, amount_taka=10)
    assert refused["isError"] and refused["structuredContent"]["reason"] == "not_allowed"
    assert rpc(client, t, "tools/call", {"name": "rm -rf", "arguments": {}}).json()["error"]["code"] == -32602
    checked = tool(client, t, "check_number", phone=FROZEN)["structuredContent"]
    assert (checked["on_omnipay"], checked["level"], checked["reasons"][0]) == (False, "blocked", "This account was frozen after a fraud review.")
    assert tool(client, t, "check_number", phone="nope")["structuredContent"]["reason"] == "bad_arguments"

    every = connect(client)["access_token"]
    assert len(rpc(client, every, "tools/list").json()["result"]["tools"]) == 7
    history = tool(client, every, "list_transactions", limit=100, type="received")["structuredContent"]["transactions"]
    assert len(history) == 4 and {h["type"] for h in history} == {"received"} and history[0]["amount_text"] == "৳3,000"


def test_mcp_2026_requests_carry_their_own_version(client, owner):
    t = connect(client)["access_token"]
    meta = {"io.modelcontextprotocol/protocolVersion": "2026-07-28", "io.modelcontextprotocol/clientCapabilities": {}}
    heads = {"MCP-Protocol-Version": "2026-07-28", "Mcp-Method": "server/discover"}
    found = rpc(client, t, "server/discover", {"_meta": meta}, headers=heads).json()["result"]
    assert "2026-07-28" in found["supportedVersions"] and "2024-11-05" in found["supportedVersions"] and found["resultType"] == "complete"
    assert rpc(client, t, "server/discover", {"_meta": meta}, headers={**heads, "Mcp-Method": "ping"}).json()["error"]["code"] == -32020
    r = rpc(client, t, "tools/list", {"_meta": {**meta, "io.modelcontextprotocol/protocolVersion": "2099-01-01"}},
            headers={"MCP-Protocol-Version": "2099-01-01", "Mcp-Method": "tools/list"})
    assert (r.status_code, r.json()["error"]["code"]) == (400, -32022)


def test_sending_money_waits_for_the_owner(client, owner):
    on_omnipay(client, FRIEND, name="Friend")
    t = connect(client)["access_token"]
    asked = tool(client, t, "send_money", phone="01722-222222", amount_taka=750.5, note="ভাড়া", receiver_name="Rahim")["structuredContent"]
    assert asked["status"] == "pending" and "open OmniPay" in asked["message"]
    [req] = waiting(client)
    assert {k: req[k] for k in ("id", "kind", "agent", "code", "scopes", "amount_poisha", "receiver", "note", "receiver_name", "strong")} == {
        "id": asked["request_id"], "kind": "send", "agent": "Claude", "code": None, "scopes": None, "amount_poisha": 750_50, "receiver": FRIEND,
        "note": "ভাড়া", "receiver_name": "Rahim", "strong": False}
    assert req["risk"]["level"] == "safe" and set(req["risk"]["message"]) == {"bn", "en"}
    assert balance(client) == START_POISHA  # nothing moved yet

    assert by_face(client, req["id"]).status_code == 200
    s = answer(client, req["id"], name="Bondhu").json()
    assert (s["transaction"]["name_en"], s["transaction"]["amount"], s["transaction"]["note"]) == ("Bondhu", 750_50, "ভাড়া")
    assert s["notices"][0]["body_en"] == "৳750.50 sent to Bondhu, asked by Claude"
    assert s["notices"][0]["body_bn"] == "Claude-এর অনুরোধে Bondhu-কে ৳৭৫০.৫০ পাঠানো হয়েছে"
    assert balance(client) == START_POISHA - 750_50
    assert balance(client, logged_in(client, FRIEND)) == START_POISHA + 750_50
    done = tool(client, t, "get_request_status", request_id=asked["request_id"])["structuredContent"]
    assert (done["status"], done["transaction_id"], done["balance_taka"]) == ("done", s["transaction"]["id"], (START_POISHA - 750_50) / 100)
    assert answer(client, req["id"]).json() == {"reason": "no_request"}  # once


def test_the_tool_waits_for_the_answer(client, owner, monkeypatch):
    monkeypatch.setitem(RULES["agents"], "wait_seconds", 20)
    on_omnipay(client, FRIEND)
    t = connect(client)["access_token"]
    with ThreadPoolExecutor(1) as pool:
        job = pool.submit(tool, client, t, "mobile_recharge", phone=FRIEND, amount_taka=50)
        for _ in range(50):
            if requests := waiting(client):
                break
            time.sleep(0.1)
        by_face(client, requests[0]["id"])
        assert answer(client, requests[0]["id"]).status_code == 200
        out = job.result(timeout=20)["structuredContent"]
    assert (out["status"], out["kind"], out["balance_taka"]) == ("done", "recharge", (START_POISHA - 50_00) / 100)
    assert me(client)["notices"][0]["body_en"] == f"৳50 recharged to {FRIEND}, asked by Claude"


def test_declined_expired_and_cancelled(client, owner):
    on_omnipay(client, FRIEND)
    t = connect(client)["access_token"]
    ids = [tool(client, t, "send_money", phone=FRIEND, amount_taka=n)["structuredContent"]["request_id"] for n in (10, 20, 30)]
    too_many = tool(client, t, "send_money", phone=FRIEND, amount_taka=40)
    assert too_many["isError"] and too_many["structuredContent"]["reason"] == "too_many"

    assert answer(client, ids[0], approve=False).status_code == 200
    assert tool(client, t, "get_request_status", request_id=ids[0])["structuredContent"]["status"] == "declined"
    sql(client, "UPDATE agent_requests SET expires_at = now() WHERE id = %s", ids[1])
    assert [r["id"] for r in waiting(client)] == [ids[2]]
    assert tool(client, t, "get_request_status", request_id=ids[1])["structuredContent"]["status"] == "expired"
    assert verify(client, "face", frames=[OWNER] * 3, agent_request_id=ids[1]).json() == {"reason": "no_request"}
    assert answer(client, ids[1]).json() == {"reason": "no_request"}
    assert tool(client, t, "cancel_request", request_id=ids[2])["structuredContent"]["status"] == "cancelled"
    assert waiting(client) == [] and balance(client) == START_POISHA
    other = connect(client)["access_token"]  # another agent can't see these
    assert tool(client, other, "get_request_status", request_id=ids[2])["structuredContent"]["reason"] == "no_request"


def test_agents_are_refused_what_the_app_would_refuse(client, owner):
    on_omnipay(client, FRIEND, FROZEN)
    t = connect(client)["access_token"]

    def why(name="send_money", **args):
        out = tool(client, t, name, **args)
        assert out["isError"], out
        return out["structuredContent"]["reason"]
    assert why(phone=STRANGER, amount_taka=10) == "not_omnipay"
    assert why(phone=PHONE, amount_taka=10) == "self"
    assert why(phone=FRIEND, amount_taka=25_001) == "limit"
    assert why(phone=FRIEND, amount_taka=12_450.76) == "balance"
    assert why(phone=FRIEND, amount_taka=1.005) == "bad_arguments"
    assert why(phone=FROZEN, amount_taka=10) == "blocked"
    assert why("mobile_recharge", phone=STRANGER, amount_taka=10) == "recharge_limit"
    assert waiting(client) == []
    assert sql(client, "SELECT count(*) n FROM assessments WHERE owner = %s AND device_id LIKE 'agent:%%'", PHONE)[0]["n"] == 5  # every check is kept


def test_approving_needs_the_right_proof(client, owner, finger):
    on_omnipay(client, FRIEND)
    t = connect(client)["access_token"]
    ident = tool(client, t, "send_money", phone=FRIEND, amount_taka=6000)["structuredContent"]["request_id"]
    assert waiting(client)[0]["strong"] is True
    assert by_face(client, ident).json() == {"reason": "face_not_enough"}
    assert verify(client, "pin", pin=PIN, agent_request_id=ident).json() == {"reason": "biometric_only"}
    assert answer(client, ident).json() == {"reason": "verify_first"}
    assert add_finger(client, finger).json() == {"detail": {"reason": "verify_first"}}  # connecting was approved by face, which can't add one
    assert verify(client, "pin", pin=PIN).status_code == 200
    assert add_finger(client, finger).status_code == 200
    signature = finger[1](client.post("/v1/challenge", headers=APP).json()["challenge"])
    assert verify(client, "fingerprint", signature=signature, agent_request_id=ident).status_code == 200
    sql(client, "UPDATE agent_requests SET verified_at = now() - interval '3 minutes'")
    assert answer(client, ident).json() == {"reason": "verify_first"}  # too long ago
    sql(client, "UPDATE agent_requests SET verified_at = now()")
    sql(client, "UPDATE wallets SET balance = 100 WHERE owner = %s", PHONE)  # spent elsewhere meanwhile
    r = answer(client, ident)
    assert (r.status_code, r.json()) == (409, {"reason": "balance"})
    failed = tool(client, t, "get_request_status", request_id=ident)["structuredContent"]
    assert (failed["status"], failed["reason"]) == ("failed", "balance")
    assert sql(client, "SELECT count(*) n FROM entries WHERE owner = %s AND type = 'sent' AND amount = 600000", PHONE)[0]["n"] == 0
    demo = new_phone(client)
    client.post("/v1/demo", headers=demo)
    assert answer(client, ident, headers=demo).json() == {"reason": "demo"}


def test_the_official_sdk_client_works(client, owner):
    """Both ways the official Python SDK connects: the initialize handshake, and 2026-07-28's per-request version."""
    t = connect(client)["access_token"]

    async def session(mode):
        async with httpx2.AsyncClient(transport=httpx2.ASGITransport(app=client.app), base_url="http://testserver",
                                      headers={"Authorization": f"Bearer {t}"}, timeout=30) as http:
            async with Client(streamable_http_client("http://testserver/mcp", http_client=http), mode=mode) as mcp:
                tools = {x.name for x in (await mcp.list_tools()).tools}
                result = await mcp.call_tool("get_balance", {})
                refused = await mcp.call_tool("send_money", {"phone": STRANGER, "amount_taka": 5})
                return mcp.protocol_version, mcp.instructions, tools, result.structured_content, refused.is_error

    for mode, version in (("legacy", "2025-11-25"), ("auto", "2026-07-28")):
        got, instructions, tools, balance_now, refused = anyio.run(session, mode)
        assert got == version and "face or fingerprint" in instructions
        assert tools == {"get_balance", "list_transactions", "check_number", "send_money", "mobile_recharge", "get_request_status", "cancel_request"}
        assert balance_now == {"balance_taka": START_POISHA / 100, "balance_text": "৳12,450.75"} and refused


def test_every_version_the_sdk_knows_is_spoken():
    from mcp_types.version import SUPPORTED_PROTOCOL_VERSIONS

    from vigil.mcp_server import HANDSHAKE, MODERN
    assert set(SUPPORTED_PROTOCOL_VERSIONS) <= set(HANDSHAKE + MODERN)


def test_frozen_owner_and_danger(client, owner):
    """A danger warning was on the approval card, so approving accepts it. A frozen account still can't pay."""
    on_omnipay(client, SCAMMER)
    t = connect(client)["access_token"]
    ident = tool(client, t, "send_money", phone=SCAMMER, amount_taka=100)["structuredContent"]["request_id"]
    assert waiting(client)[0]["risk"]["level"] == "danger"
    by_face(client, ident)
    assert answer(client, ident).status_code == 200
    ident = tool(client, t, "send_money", phone=SCAMMER, amount_taka=100)["structuredContent"]["request_id"]
    decide(client, PHONE, "frozen")
    by_face(client, ident)
    assert answer(client, ident).json() == {"reason": "blocked"}


def test_the_official_sdk_connects_by_itself(client, owner):
    """Only the address is given: the SDK finds the OAuth server, registers, opens the page, and gets its tokens."""
    from mcp.client.auth import AuthorizationCodeResult, OAuthClientProvider
    from mcp.shared.auth import OAuthClientMetadata
    saved, came_back = {}, {}

    class Storage:
        async def get_tokens(self):
            return saved.get("tokens")

        async def set_tokens(self, tokens):
            saved["tokens"] = tokens

        async def get_client_info(self):
            return saved.get("client")

        async def set_client_info(self, info):
            saved["client"] = info

    def browser(url):
        """The person: types their number, then approves on the phone with their face."""
        query = {k: v[0] for k, v in parse_qs(urlsplit(url).query).items()}
        assert client.get(url).status_code == 200
        ticket = re.search(r'data-ticket="([^"]+)"', client.post("/oauth/authorize", data={**query, "phone": PHONE}).text)[1]
        ident = waiting(client)[0]["id"]
        by_face(client, ident)
        answer(client, ident)
        came_back.update({k: v[0] for k, v in redirected(client, ticket)[1].items()})

    async def redirect(url):
        await anyio.to_thread.run_sync(browser, url)

    async def callback():
        return AuthorizationCodeResult(code=came_back["code"], state=came_back.get("state"), iss=came_back.get("iss"))

    async def main():
        auth = OAuthClientProvider("http://testserver/mcp", OAuthClientMetadata(redirect_uris=[REDIRECT], client_name="SDK test"), Storage(), redirect, callback)
        async with httpx2.AsyncClient(transport=httpx2.ASGITransport(app=client.app), base_url="http://testserver", auth=auth, timeout=30) as http:
            async with Client(streamable_http_client("http://testserver/mcp", http_client=http)) as mcp:
                return (await mcp.call_tool("get_balance", {})).structured_content

    assert anyio.run(main) == {"balance_taka": START_POISHA / 100, "balance_text": "৳12,450.75"}
    assert [a["name"] for a in me(client)["agents"]] == ["SDK test"]

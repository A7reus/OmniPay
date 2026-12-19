import httpx
import pytest
from conftest import APP

import json

from vigil.assistant import Gemini, to_gemini, to_openai, Turn
from vigil.config import RULES

TURN = {"system": "Be brief.", "contents": [{"role": "user", "parts": [{"text": "hello"}]}], "tools": [{"name": "get_balance", "description": "x"}]}
OK = {"candidates": [{"content": {"role": "model", "parts": [{"text": "hi", "thoughtSignature": "s"}]}}], "usageMetadata": {"x": 1}}


@pytest.fixture
def gemini(client):
    """Replaces the network. `replies` are status codes to give, one per call; after that it answers normally."""
    class Fake:
        replies, sent = [], []
    def answer(request):
        Fake.sent.append(request)
        status = Fake.replies.pop(0) if Fake.replies else 200
        if status == "down":
            raise httpx.ConnectError("no")
        return httpx.Response(status, json=OK if status == 200 else {"error": {"message": "key test-gemini is bad"}})
    Fake.replies, Fake.sent = [], []
    client.app.state.gemini = Gemini(httpx.MockTransport(answer))
    return Fake


def ask(client, body=TURN, headers=APP):
    return client.post("/v1/assistant", json=body, headers=headers)


def test_the_key_goes_to_gemini_and_never_to_the_app(client, gemini):
    r = ask(client)
    assert r.json() == {"candidates": OK["candidates"]}
    assert gemini.sent[0].headers["x-goog-api-key"] == "test-gemini"
    gemini.replies = [400]
    r = ask(client)
    assert r.status_code == 502 and "test-gemini" not in r.text


def test_the_next_model_is_tried_when_one_is_busy(client, gemini):
    def models(*replies):
        gemini.sent.clear()
        gemini.replies = list(replies)
        assert ask(client).status_code == 200
        return [str(r.url).split("/")[-1].split(":")[0] for r in gemini.sent]
    first, second, third = client.app.state.gemini.models
    assert models(503) == [first, first]  # often over in a moment
    assert models(503, 503, "down") == [first, first, second, third]
    assert models(429) == [first, second]  # out of quota, so no second try
    gemini.sent.clear()
    gemini.replies = [400]  # our mistake, so another model won't help
    assert ask(client).status_code == 502 and len(gemini.sent) == 1


def test_only_installs_and_only_conversations(client, gemini):
    assert ask(client, headers={}).status_code == 401
    file = [{"role": "user", "parts": [{"fileData": {"fileUri": "https://example.com/x"}}]}]
    for bad in ({"contents": file}, {"contents": []}, {"system": ""}, {"contents": [{"role": "user", "parts": "x"}]}):
        assert ask(client, {**TURN, **bad}).status_code == 422, bad
    assert client.post("/v1/assistant", headers=APP, content=b"not json").status_code == 422
    assert ask(client, {**TURN, "contents": [{"role": "user", "parts": [{"text": "x" * 300_000}]}]}).status_code == 413
    assert not gemini.sent


def test_daily_limits(client, gemini, monkeypatch):
    other = {"Authorization": "Bearer " + client.post("/v1/installs").json()["token"]}
    assert ask(client, headers=other).status_code == 403  # only for someone logged in
    assert client.post("/v1/demo", headers=other).status_code == 201
    monkeypatch.setitem(RULES["assistant"], "per_install_per_day", 2)
    assert [ask(client).status_code for _ in range(3)] == [200, 200, 429]
    assert ask(client, headers=other).status_code == 200
    monkeypatch.setitem(RULES["assistant"], "per_day", 3)
    assert ask(client, headers=other).status_code == 429
    with client.app.state.pool.connection() as c:
        c.execute("UPDATE installs SET ai_day = ai_day - 1")
    assert ask(client).status_code == 200


def test_without_a_key_the_rest_still_works(client, monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "")
    monkeypatch.setenv("GROQ_API_KEY", "")
    client.app.state.gemini = Gemini()
    assert ask(client).status_code == 503
    assert client.get("/v1/accounts/01740000301", headers=APP).status_code == 200


GROQ_OK = {"choices": [{"message": {"role": "assistant", "content": None,
                                    "tool_calls": [{"id": "c1", "type": "function", "function": {"name": "get_balance", "arguments": "{}"}}]}}]}


def test_groq_answers_when_gemini_cant(client, monkeypatch):
    """Out of quota everywhere at Gemini: Groq gets the same turn, translated, and its answer comes back in Gemini's format."""
    monkeypatch.setenv("GROQ_API_KEY", "test-groq")
    sent = []

    def answer(request):
        sent.append(request)
        if request.url.host == "api.groq.com":
            return httpx.Response(200, json=GROQ_OK)
        return httpx.Response(429, json={"error": {"message": "quota"}})
    client.app.state.gemini = Gemini(httpx.MockTransport(answer))
    r = ask(client)
    assert r.status_code == 200
    assert r.json() == {"candidates": [{"content": {"role": "model", "parts": [{"functionCall": {"id": "c1", "name": "get_balance", "args": {}}}]}}]}
    groq = [x for x in sent if x.url.host == "api.groq.com"]
    assert len(groq) == 1 and groq[0].headers["authorization"] == "Bearer test-groq"
    body = json.loads(groq[0].content)
    assert body["messages"][0] == {"role": "system", "content": "Be brief."}
    assert body["tools"][0]["function"]["parameters"] == {"type": "object", "properties": {}}
    assert "test-groq" not in r.text


def test_a_conversation_survives_the_translation():
    turn = Turn(system="s", tools=[], contents=[
        {"role": "user", "parts": [{"text": "send 500 to Rahim"}]},
        {"role": "model", "parts": [{"text": "", "thought": True}, {"functionCall": {"name": "prepare_send_money", "args": {"recipient": "রহিম", "amount": 500}}, "thoughtSignature": "x"}]},
        {"role": "user", "parts": [{"functionResponse": {"name": "prepare_send_money", "response": {"ok": True}}}]},
        {"role": "model", "parts": [{"text": "Which Rahim?"}]},
        {"role": "user", "parts": [{"text": "রহিম উদ্দিন"}]},
    ])
    m = to_openai(turn)
    assert [x["role"] for x in m] == ["system", "user", "assistant", "tool", "assistant", "user"]
    call = m[2]["tool_calls"][0]
    assert json.loads(call["function"]["arguments"]) == {"recipient": "রহিম", "amount": 500}
    assert m[3]["tool_call_id"] == call["id"] and m[2]["content"] is None
    assert to_gemini({"choices": [{"message": {"content": "হ্যাঁ"}}]}) == {"candidates": [{"content": {"role": "model", "parts": [{"text": "হ্যাঁ"}]}}]}

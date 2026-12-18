"""The voice assistant's calls to Gemini, and to Groq when Gemini can't answer. The keys stay here, so the app carries none.
Conversations are never logged.

The app speaks Gemini's format only. For Groq (an OpenAI-style API) the turn is translated there and back, so the app
can't tell which one answered."""
from __future__ import annotations

import asyncio
import json
import logging
import time
import os

import httpx
from fastapi import HTTPException
from pydantic import BaseModel, Field, field_validator

log = logging.getLogger("uvicorn.error")

URL = "https://generativelanguage.googleapis.com/v1beta/models/{}:generateContent"
GROQ_URL = "https://api.groq.com/openai/v1/chat/completions"
BUDGET = 20  # seconds; the app stops waiting soon after this
GROQ_RESERVE = 8  # seconds of that kept for Groq, when there is a Groq key
MAX_BODY = 256_000  # bytes. A normal request is about 20,000
PARTS = {"text", "functionCall", "functionResponse", "thought", "thoughtSignature"}


class Turn(BaseModel):
    system: str = Field(min_length=1, max_length=40_000)
    contents: list[dict] = Field(min_length=1, max_length=200)
    tools: list[dict] = Field(max_length=96)

    @field_validator("contents")
    @classmethod
    def only_conversation(cls, v: list[dict]) -> list[dict]:
        """No files or links, so this can't be used to make Gemini fetch or process anything else."""
        for content in v:
            parts = content.get("parts")
            if set(content) - {"role", "parts"} or not isinstance(parts, list) or not all(isinstance(p, dict) and not set(p) - PARTS for p in parts):
                raise ValueError("only text and function calls are accepted")
        return v


class Gemini:
    def __init__(self, transport: httpx.AsyncBaseTransport | None = None):
        self.key = os.getenv("GEMINI_API_KEY", "").strip()
        self.groq_key = os.getenv("GROQ_API_KEY", "").strip()
        # Tried in order when one is overloaded, out of quota or retired.
        names = os.getenv("GEMINI_MODELS", "").strip() or "gemini-3.5-flash-lite,gemini-3.8-flash,gemini-3.6-flash"
        self.models = [m.strip() for m in names.split(",") if m.strip()]
        groq = os.getenv("GROQ_MODELS", "").strip() or "openai/gpt-oss-120b,qwen/qwen3.8-27b"
        self.groq_models = [m.strip() for m in groq.split(",") if m.strip()]
        # Short, so a model that hangs leaves time for the next one.
        self.http = httpx.AsyncClient(timeout=httpx.Timeout(8, connect=4), transport=transport)

    @property
    def ready(self) -> bool:
        return bool(self.key or self.groq_key)

    async def generate(self, turn: Turn) -> dict:
        end = time.monotonic() + BUDGET
        if self.key:
            gemini_end = end - (GROQ_RESERVE if self.groq_key else 0)
            try:
                async with asyncio.timeout(max(gemini_end - time.monotonic(), 1)):
                    answer = await self._gemini(turn)
                    if answer is not None:
                        return answer
            except TimeoutError:
                log.warning("Gemini took too long")
        if self.groq_key:
            try:
                async with asyncio.timeout(max(end - time.monotonic(), 1)):
                    answer = await self._groq(turn)
                    if answer is not None:
                        return answer
            except TimeoutError:
                log.warning("Groq took too long")
        raise HTTPException(502, "The AI service didn't answer")

    async def _gemini(self, turn: Turn) -> dict | None:
        body = {
            "systemInstruction": {"parts": [{"text": turn.system}]},
            "contents": turn.contents,
            "tools": [{"functionDeclarations": turn.tools}],
            "toolConfig": {"functionCallingConfig": {"mode": "AUTO"}},
            "generationConfig": {"thinkingConfig": {"thinkingLevel": "low"}, "maxOutputTokens": 4096},
        }
        # Overload often passes in a moment and the first model is the fastest, so it gets a second try.
        queue = [self.models[0], *self.models]
        while queue:
            model = queue.pop(0)
            try:
                r = await self.http.post(URL.format(model), json=body, headers={"x-goog-api-key": self.key})
            except httpx.HTTPError as e:
                log.warning("%s failed: %s", model, type(e).__name__)
                continue
            if r.status_code == 200:
                return {"candidates": r.json().get("candidates", [])}
            log.warning("%s failed: HTTP %s", model, r.status_code)
            if r.status_code in (404, 429):
                queue = [m for m in queue if m != model]  # gone or out of quota: asking again won't help
            if r.status_code not in (404, 429) and r.status_code < 500:
                break
        return None

    async def _groq(self, turn: Turn) -> dict | None:
        messages = to_openai(turn)
        tools = [{"type": "function", "function": {"name": t["name"], "description": t.get("description", ""),
                                                    "parameters": t.get("parameters") or {"type": "object", "properties": {}}}} for t in turn.tools]
        for model in self.groq_models:
            body = {"model": model, "messages": messages, "tools": tools, "tool_choice": "auto", "max_completion_tokens": 4096}
            if model.startswith("openai/gpt-oss"):
                body["reasoning_effort"] = "low"
            try:
                r = await self.http.post(GROQ_URL, json=body, headers={"Authorization": f"Bearer {self.groq_key}"})
            except httpx.HTTPError as e:
                log.warning("Groq %s failed: %s", model, type(e).__name__)
                continue
            if r.status_code == 200:
                try:
                    return to_gemini(r.json())
                except (KeyError, IndexError, TypeError, ValueError):
                    log.warning("Groq %s answered in an unexpected shape", model)
                    continue
            log.warning("Groq %s failed: HTTP %s", model, r.status_code)
        return None


def to_openai(turn: Turn) -> list[dict]:
    """Gemini's conversation as OpenAI-style messages. Calls without an id get one, and their answers are matched by name."""
    out: list[dict] = [{"role": "system", "content": turn.system}]
    waiting: list[tuple[str, str]] = []  # (name, id) of calls not answered yet
    for n, content in enumerate(turn.contents):
        parts = content["parts"]
        if content.get("role") == "model":
            text = "".join(p.get("text", "") for p in parts if "text" in p and not p.get("thought"))
            calls = []
            for m, p in enumerate(x for x in parts if "functionCall" in x):
                call = p["functionCall"]
                ident = str(call.get("id") or f"call_{n}_{m}")
                waiting.append((call.get("name", ""), ident))
                calls.append({"id": ident, "type": "function", "function": {"name": call.get("name", ""), "arguments": json.dumps(call.get("args") or {}, ensure_ascii=False)}})
            message: dict = {"role": "assistant", "content": text or None}
            if calls:
                message["tool_calls"] = calls
            out.append(message)
            continue
        texts = [p["text"] for p in parts if "text" in p]
        for p in parts:
            if "functionResponse" not in p:
                continue
            answer = p["functionResponse"]
            name, ident = answer.get("name", ""), answer.get("id")
            match = next((w for w in waiting if (ident and w[1] == ident) or (not ident and w[0] == name)), None)
            if match:
                waiting.remove(match)
            out.append({"role": "tool", "tool_call_id": str(ident or (match[1] if match else f"call_{name}")),
                        "content": json.dumps(answer.get("response", {}), ensure_ascii=False)})
        if texts:
            out.append({"role": "user", "content": "\n".join(texts)})
    return out


def to_gemini(answer: dict) -> dict:
    """An OpenAI-style answer as Gemini's candidates."""
    message = answer["choices"][0]["message"]
    parts: list[dict] = []
    if message.get("content"):
        parts.append({"text": message["content"]})
    for call in message.get("tool_calls") or []:
        parts.append({"functionCall": {"id": call["id"], "name": call["function"]["name"], "args": json.loads(call["function"].get("arguments") or "{}")}})
    return {"candidates": [{"content": {"role": "model", "parts": parts}}]}

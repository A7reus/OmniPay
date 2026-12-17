"""The voice assistant's calls to Gemini. The key stays here, so the app carries none. Conversations are never logged."""
from __future__ import annotations

import asyncio
import logging
import os

import httpx
from fastapi import HTTPException
from pydantic import BaseModel, Field, field_validator

log = logging.getLogger("uvicorn.error")

URL = "https://generativelanguage.googleapis.com/v1beta/models/{}:generateContent"
MAX_BODY = 256_000  # bytes. A normal request is about 20,000
PARTS = {"text", "functionCall", "functionResponse", "thought", "thoughtSignature"}


class Turn(BaseModel):
    system: str = Field(min_length=1, max_length=40_000)
    contents: list[dict] = Field(min_length=1, max_length=200)
    tools: list[dict] = Field(max_length=64)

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
        # Tried in order when one is overloaded, out of quota or retired.
        names = os.getenv("GEMINI_MODELS", "").strip() or "gemini-3.5-flash-lite,gemini-3.8-flash,gemini-3.6-flash"
        self.models = [m.strip() for m in names.split(",") if m.strip()]
        # Short, so a model that hangs leaves time for the next one.
        self.http = httpx.AsyncClient(timeout=httpx.Timeout(8, connect=4), transport=transport)

    async def generate(self, turn: Turn) -> dict:
        body = {
            "systemInstruction": {"parts": [{"text": turn.system}]},
            "contents": turn.contents,
            "tools": [{"functionDeclarations": turn.tools}],
            "toolConfig": {"functionCallingConfig": {"mode": "AUTO"}},
            "generationConfig": {"thinkingConfig": {"thinkingLevel": "low"}, "maxOutputTokens": 4096},
        }
        try:
            async with asyncio.timeout(20):  # the app stops waiting soon after this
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
        except TimeoutError:
            log.warning("Gemini took too long")
        raise HTTPException(502, "The AI service didn't answer")

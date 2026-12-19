"""Push notifications through Firebase Cloud Messaging, so an AI app's request, or money that arrived, reaches the owner
while OmniPay is closed.

Optional: without FIREBASE_SERVICE_ACCOUNT nothing is sent and everything else works. FIREBASE_APP holds the Android app's
public Firebase settings, which the app fetches from GET /v1/push/config, so the APK carries none.

Messages carry data only, with the text in both languages; the app picks one and shows it. They are sent in the background
a moment after the request, once its transaction is committed, and never hold up an answer.
"""
from __future__ import annotations

import base64
import json
import logging
import os
import threading
import time

import httpx
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
from fastapi import APIRouter, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from vigil.access import FOR_APP, Conn, bearer, limit

log = logging.getLogger("uvicorn.error")
router = APIRouter()
SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
SEND = "https://fcm.googleapis.com/v1/projects/{}/messages:send"


def _json_env(name: str) -> dict | None:
    """Plain JSON, or JSON in base64 (easier to paste into a hosting form)."""
    raw = os.getenv(name, "").strip()
    if not raw:
        return None
    try:
        return json.loads(raw if raw.startswith("{") else base64.b64decode(raw))
    except (ValueError, TypeError):
        log.warning("%s is not valid JSON; push notifications are off", name)
        return None


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


class Push:
    def __init__(self, pool=None, transport: httpx.BaseTransport | None = None, delay: float = 1.0):
        self.account = _json_env("FIREBASE_SERVICE_ACCOUNT")
        self.app = _json_env("FIREBASE_APP")
        self.pool, self.delay = pool, delay
        self.http = httpx.Client(timeout=10, transport=transport)
        self._token, self._expires, self._lock = "", 0.0, threading.Lock()

    @property
    def ready(self) -> bool:
        return bool(self.account and self.pool)

    def to(self, phone: str, data: dict[str, str], ttl_seconds: int) -> None:
        """Every phone logged in to [phone]'s account, soon and in the background."""
        if self.ready:
            threading.Thread(target=self._send, args=(phone, data, ttl_seconds), daemon=True).start()

    def _send(self, phone: str, data: dict[str, str], ttl_seconds: int) -> None:
        time.sleep(self.delay)  # let the caller's transaction commit, so the app finds what it is told about
        try:
            with self.pool.connection() as c:
                tokens = [r["push_token"] for r in c.execute("SELECT push_token FROM installs WHERE phone = %s AND push_token IS NOT NULL AND verified_at IS NOT NULL", (phone,))]
            for token in tokens:
                message = {"token": token, "data": data, "android": {"priority": "high", "ttl": f"{ttl_seconds}s"}}
                r = self.http.post(SEND.format(self.account["project_id"]), json={"message": message}, headers={"Authorization": f"Bearer {self._access()}"})
                if r.status_code == 404 or "UNREGISTERED" in r.text:  # the app was uninstalled, or the token replaced
                    with self.pool.connection() as c:
                        c.execute("UPDATE installs SET push_token = NULL WHERE push_token = %s", (token,))
                elif r.status_code != 200:
                    log.warning("Push failed: HTTP %s", r.status_code)
        except Exception as e:  # a push is a courtesy; it must never break anything
            log.warning("Push failed: %s", type(e).__name__)

    def _access(self) -> str:
        """A Google access token for FCM, made from the service account and reused until shortly before it expires."""
        with self._lock:
            if time.time() < self._expires - 300:
                return self._token
            now = int(time.time())
            head = _b64(json.dumps({"alg": "RS256", "typ": "JWT"}).encode())
            claims = _b64(json.dumps({"iss": self.account["client_email"], "scope": SCOPE, "aud": self.account["token_uri"], "iat": now, "exp": now + 3600}).encode())
            key = serialization.load_pem_private_key(self.account["private_key"].encode(), password=None)
            signature = _b64(key.sign(f"{head}.{claims}".encode(), padding.PKCS1v15(), hashes.SHA256()))
            r = self.http.post(self.account["token_uri"], data={"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer", "assertion": f"{head}.{claims}.{signature}"})
            r.raise_for_status()
            self._token, self._expires = r.json()["access_token"], now + r.json().get("expires_in", 3600)
            return self._token


current = Push()  # replaced at startup with one that has the database (main.py)


def agent_request(owner: str, ident: str, kind: str, agent: str, minutes: int, amount: int | None = None, receiver: str | None = None) -> None:
    """An AI app is waiting for the owner. The notification only says what; approving still happens in the app."""
    from vigil import wallet  # here, because wallet uses this module too

    if kind == "link":
        title = (f"{agent} কানেক্ট করতে চায়", f"{agent} wants to connect")
        body = ("OmniPay খুলে কোড মিলিয়ে অনুমতি দিন বা না বলুন।", "Open OmniPay to check the code, then approve or decline.")
    else:
        bn, en = wallet.money(amount or 0)
        number = (receiver or "").translate(wallet._BN)
        title = (f"{agent} টাকা পাঠাতে চায়", f"{agent} asks to send money") if kind == "send" else (f"{agent} রিচার্জ করতে চায়", f"{agent} asks to recharge")
        body = (f"{number} নম্বরে {bn}। OmniPay খুলে অনুমতি দিন বা না বলুন।", f"{en} to {receiver}. Open OmniPay to approve or decline.")
    data = {"kind": "agent_request", "id": str(ident), "title_bn": title[0], "title_en": title[1], "body_bn": body[0], "body_en": body[1], "expires_seconds": str(minutes * 60)}
    current.to(owner, data, minutes * 60)


def news(owner: str, title_bn: str, title_en: str, body_bn: str, body_en: str) -> None:
    """Something about the owner's money: it arrived, someone asks for some, a payment reached its receiver."""
    current.to(owner, {"kind": "money", "title_bn": title_bn, "title_en": title_en, "body_bn": body_bn, "body_en": body_en}, 24 * 3600)


def money_received(owner: str, body_bn: str, body_en: str) -> None:
    news(owner, "টাকা পেয়েছেন", "Money received", body_bn, body_en)


@router.get("/v1/push/config", dependencies=FOR_APP)
def config():
    """The Android app's Firebase settings. They aren't secret (every app with Firebase ships them); keeping them here keeps the APK free of any."""
    if not (current.app and current.account):
        return JSONResponse({"reason": "off"}, 404)
    return {k: current.app[k] for k in ("project_id", "app_id", "api_key", "sender_id")}


class Token(BaseModel):
    token: str = Field(min_length=20, max_length=4096)


@router.put("/v1/me/push-token", dependencies=FOR_APP)
def save_token(t: Token, request: Request, c: Conn):
    """This phone's address for push messages. Messages follow whichever account the phone is logged in to."""
    limit(request, "push", most=20, seconds=600)
    c.execute("UPDATE installs SET push_token = NULL WHERE push_token = %s AND token_hash <> %s", (t.token, bearer(request)))
    c.execute("UPDATE installs SET push_token = %s WHERE token_hash = %s", (t.token, bearer(request)))
    return {"ok": True}

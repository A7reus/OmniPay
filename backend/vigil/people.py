"""OmniPay accounts, and proving who someone is: by face, by fingerprint or by PIN.

What is stored:
- Face: 192 numbers the app makes from the camera, never a picture. Encrypted with IDENTITY_KEY, which is not in the database.
- PIN: a slow hash, mixed with IDENTITY_KEY, so a copy of the database alone can't be used to guess the 100,000 possible PINs.
- Fingerprint: Android never lets an app read one. The phone's secure chip makes a key that only the owner's finger unlocks,
  and this keeps the public half. The phone proves itself by signing a one-time challenge.
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import os
import re
import secrets
from typing import Annotated, Any, Literal
from uuid import UUID

import numpy as np
from cryptography.exceptions import InvalidSignature, InvalidTag
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from fastapi import APIRouter, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import AfterValidator, BaseModel, Field

from vigil import db, wallet
from vigil.access import FOR_ADMIN, FOR_APP, Conn, Phone, bearer, limit
from vigil.config import RULES, require
from vigil.seed import ME, WORLD
from vigil.wallet import Mine

router = APIRouter()
LENGTH = 192


def load_key() -> bytes:
    key = base64.b64decode(require("IDENTITY_KEY"))
    if len(key) != 32:
        raise RuntimeError("IDENTITY_KEY must be 32 bytes in base64: openssl rand -base64 32")
    return key


def _face(v: list[float]) -> list[float]:
    size = float(np.linalg.norm(np.asarray(v, dtype=np.float32)))
    if len(v) != LENGTH or not np.isfinite(size) or size < 1e-6:
        raise ValueError("not a face description")
    return v


def _pin(v: str) -> str:
    steps = {(int(b) - int(a)) % 10 for a, b in zip(v, v[1:])} if v.isascii() and v.isdigit() and len(v) == 5 else None
    if steps is None:
        raise ValueError("must be 5 digits")
    if steps in ({0}, {1}, {9}):  # 11111, 12345, 54321
        raise ValueError("too easy to guess")
    return v


Face = Annotated[list[float], AfterValidator(_face)]
NewPin = Annotated[str, AfterValidator(_pin)]


class SignUp(BaseModel):
    phone: Phone
    name: str = Field(min_length=2, max_length=48)
    nid_last4: str = Field(pattern=r"^[0-9]{4}$")
    pin: NewPin
    face: Face


class Proof(BaseModel):
    phone: Phone
    method: Literal["face", "fingerprint", "pin"]
    pin: str = Field("", max_length=8)
    frames: list[Face] = Field([], max_length=10)
    signature: str = Field("", max_length=200)
    assessment_id: UUID | None = None  # the payment this approves, if it is for one
    assessment_ids: list[UUID] = Field([], max_length=7)  # or the payments of a group send, approved together
    agent_request_id: UUID | None = None  # or what an AI agent asked for (agents.py)


class Phones(BaseModel):
    phones: list[Any] = Field(max_length=1000)


class FingerKey(BaseModel):
    public_key: str = Field(max_length=300)
    signature: str = Field(max_length=200)


class NewFace(BaseModel):
    face: Face


class ChangePin(BaseModel):
    pin: NewPin


# ---- Keeping secrets ----

def _seal(request: Request, phone: str, face: list[float]) -> bytes:
    v = np.asarray(face, dtype=np.float32)
    nonce = os.urandom(12)
    return nonce + AESGCM(request.app.state.identity_key).encrypt(nonce, (v / np.linalg.norm(v)).astype("<f4").tobytes(), phone.encode())


def _open(request: Request, phone: str, sealed: bytes) -> np.ndarray:
    return np.frombuffer(AESGCM(request.app.state.identity_key).decrypt(sealed[:12], sealed[12:], phone.encode()), dtype="<f4")


def _hash_pin(request: Request, phone: str, pin: str, salt: bytes | None = None) -> bytes:
    salt = salt or os.urandom(16)
    mixed = hmac.digest(request.app.state.identity_key, f"pin:{phone}:{pin}".encode(), "sha256")
    return salt + hashlib.scrypt(mixed, salt=salt, n=2**14, r=8, p=1)


# ---- Checking ----

def _same_pin(request: Request, person: dict, proof: Proof) -> bool:
    return hmac.compare_digest(_hash_pin(request, person["phone"], proof.pin, person["pin_hash"][:16]), person["pin_hash"])


def _same_face(request: Request, person: dict, proof: Proof) -> bool:
    """Several frames must match. The app has already checked that they come from one live person."""
    try:
        saved = _open(request, person["phone"], person["face"])
    except InvalidTag:
        return False
    frames = [np.asarray(f, dtype=np.float32) for f in proof.frames]
    close = sum(float(saved @ (f / np.linalg.norm(f))) >= RULES["identity"]["face_similarity"] for f in frames)
    return close >= RULES["identity"]["face_frames"]


def _signed(challenge: str | None, public_key: str, signature: str) -> bool:
    if not challenge:
        return False
    try:
        key = serialization.load_der_public_key(base64.b64decode(public_key))
        if not isinstance(key, ec.EllipticCurvePublicKey):
            return False
        key.verify(base64.b64decode(signature), challenge.encode(), ec.ECDSA(hashes.SHA256()))
        return True
    except (ValueError, InvalidSignature):
        return False


def _take_challenge(request: Request, c: db.Connection) -> str | None:
    """Each challenge works once, for two minutes."""
    row = c.execute("SELECT CASE WHEN challenge_at > now() - interval '2 minutes' THEN challenge END AS challenge FROM installs WHERE token_hash = %s FOR UPDATE", (bearer(request),)).fetchone()
    c.execute("UPDATE installs SET challenge = NULL WHERE token_hash = %s", (bearer(request),))
    return row and row["challenge"]


def _refuse(reason: str, status: int = 403, **more) -> JSONResponse:
    # Returned, not raised: raising would roll back the count of wrong tries.
    return JSONResponse({"reason": reason, **more}, status)


def _profile(c: db.Connection, request: Request, phone: str) -> dict:
    return c.execute(
        "SELECT p.name, p.nid_last4, p.face IS NOT NULL AS face, i.finger_key IS NOT NULL AS fingerprint "
        "FROM people p JOIN installs i ON i.token_hash = %s WHERE p.phone = %s", (bearer(request), phone)).fetchone()


def _log_in(c: db.Connection, request: Request, phone: str, method: str) -> None:
    """A fingerprint key belongs to one account on one phone, so switching accounts drops it, and so do this phone's own wrong tries."""
    c.execute(
        "UPDATE installs SET finger_key = CASE WHEN phone = %(p)s THEN finger_key END, "
        "pin_fails = CASE WHEN phone = %(p)s THEN pin_fails ELSE 0 END, face_fails = CASE WHEN phone = %(p)s THEN face_fails ELSE 0 END, "
        "phone = %(p)s, verified_at = now(), verified_by = %(m)s, demo = false WHERE token_hash = %(t)s",
        {"p": phone, "t": bearer(request), "m": method})


def _just_verified(c: db.Connection, request: Request) -> str:
    """Changing how someone proves who they are, or deleting the account, needs a fresh PIN or fingerprint. A face alone could be a
    video, and it must not be enough to set a new PIN, add another fingerprint, or swap the face."""
    row = c.execute(
        "SELECT i.phone FROM installs i JOIN people p USING (phone) WHERE token_hash = %s AND verified_at > now() - interval '10 minutes' "
        "AND verified_by IN ('pin', 'fingerprint', 'sign_up')", (bearer(request),)).fetchone()
    if not row:
        raise HTTPException(403, {"reason": "verify_first"})
    return row["phone"]


# ---- For the app ----

@router.get("/v1/people/{phone}", dependencies=FOR_APP)
def exists(phone: Phone, request: Request, c: Conn):
    """Asked before sign-up, so nobody scans an NID for a number that already has an account."""
    limit(request, "people", most=30, seconds=600)
    return {"exists": phone == ME or bool(c.execute("SELECT 1 FROM people WHERE phone = %s", (phone,)).fetchone())}


@router.post("/v1/people/lookup", dependencies=FOR_APP)
def lookup(p: Phones, request: Request, c: Conn, my: Mine):
    """Which of the phone's contacts have OmniPay, so the app offers to send only to them. The numbers are not kept."""
    limit(request, "lookup", most=20, seconds=600)
    asked = list(dict.fromkeys(x for x in p.phones if isinstance(x, str) and re.fullmatch(r"01[3-9]\d{8}", x)))
    found = {r["phone"] for r in c.execute("SELECT phone FROM people WHERE phone = ANY(%s)", (asked,))}
    if my.demo:
        found |= WORLD
    return {"on_omnipay": [x for x in asked if x in found]}


@router.post("/v1/people", dependencies=FOR_APP, status_code=201)
def sign_up(s: SignUp, request: Request, c: Conn):
    """Also logs this phone in. It never replaces an existing account."""
    limit(request, "sign_up", most=20, seconds=3600)
    new = s.phone != ME and c.execute(  # ME is the shared demo account of debug builds
        "INSERT INTO people (phone, name, nid_last4, pin_hash, face) VALUES (%s, %s, %s, %s, %s) ON CONFLICT DO NOTHING",
        (s.phone, s.name.strip(), s.nid_last4, _hash_pin(request, s.phone, s.pin), _seal(request, s.phone, s.face))).rowcount
    if not new:
        return _refuse("exists", 409)
    _log_in(c, request, s.phone, "sign_up")  # the PIN and the face were both just given
    wallet.claim(c, s.phone)  # money people sent before this number had OmniPay
    return _profile(c, request, s.phone)


@router.post("/v1/challenge", dependencies=FOR_APP)
def challenge(request: Request, c: Conn):
    text = secrets.token_urlsafe(32)
    c.execute("UPDATE installs SET challenge = %s, challenge_at = now() WHERE token_hash = %s", (text, bearer(request)))
    return {"challenge": text}


@router.post("/v1/verify", dependencies=FOR_APP)
def verify(proof: Proof, request: Request, c: Conn):
    """Logs in, unlocks or approves one payment. The answer never says how close a face was, so it can't be used to search for a match."""
    limit(request, "verify", most=30)
    rules = RULES["identity"]
    person = c.execute("SELECT *, greatest(0, extract(epoch FROM pin_locked_until - now()))::float8 AS wait FROM people WHERE phone = %s FOR UPDATE", (proof.phone,)).fetchone()
    if not person:
        return _refuse("no_account", 404)
    payments = [*proof.assessment_ids, *([proof.assessment_id] if proof.assessment_id else [])]
    if payments:
        found = c.execute("SELECT id, amount_poisha FROM assessments WHERE id = ANY(%s) AND owner = %s", (payments, proof.phone)).fetchall()
        if len(found) != len(set(payments)):
            return _refuse("no_assessment", 404)
        if proof.method == "face" and wallet.needs_strong(sum(p["amount_poisha"] for p in found)):  # a group counts as one payment of its total
            return _refuse("face_not_enough")
    ask = None
    if proof.agent_request_id:
        ask = c.execute("SELECT id, amount_poisha, assessment_id FROM agent_requests WHERE id = %s AND owner = %s AND status = 'pending' AND expires_at > now()",
                        (proof.agent_request_id, proof.phone)).fetchone()
        if not ask:
            return _refuse("no_request", 404)
        if proof.method == "pin":  # a PIN can be watched over a shoulder or talked out of someone; what an agent asks for needs the person
            return _refuse("biometric_only")
        if proof.method == "face" and ask["amount_poisha"] and wallet.needs_strong(ask["amount_poisha"]):
            return _refuse("face_not_enough")

    # Wrong tries count against this phone alone when it is the owner's own (it has logged in to the account before), and against all
    # other phones together otherwise. So a stranger who knows the number can't lock the owner out, and strangers still get few tries.
    own = c.execute("SELECT pin_fails, face_fails, greatest(0, extract(epoch FROM pin_locked_until - now()))::float8 AS wait "
                    "FROM installs WHERE token_hash = %s AND phone = %s FOR UPDATE", (bearer(request), proof.phone)).fetchone()
    tries = own or person
    where, key = ("installs", "token_hash = %s") if own else ("people", "phone = %s")
    who = bearer(request) if own else proof.phone
    if proof.method == "pin":
        if tries["wait"]:
            return _refuse("locked", minutes=int(tries["wait"] // 60) + 1)
        if not _same_pin(request, person, proof):
            left = rules["pin_tries"] - tries["pin_fails"] - 1
            if left <= 0:
                c.execute(f"UPDATE {where} SET pin_fails = 0, pin_locked_until = now() + make_interval(mins => %s) WHERE {key}", (rules["pin_lock_minutes"], who))
                return _refuse("locked", minutes=rules["pin_lock_minutes"])
            c.execute(f"UPDATE {where} SET pin_fails = pin_fails + 1 WHERE {key}", (who,))
            return _refuse("wrong", left=left)
    elif proof.method == "face":
        if person["face"] is None or tries["face_fails"] >= rules["face_tries"]:
            return _refuse("face_off")
        if not _same_face(request, person, proof):
            c.execute(f"UPDATE {where} SET face_fails = face_fails + 1 WHERE {key}", (who,))
            return _refuse("wrong")
    else:
        code = _take_challenge(request, c)
        mine = c.execute("SELECT finger_key FROM installs WHERE token_hash = %s AND phone = %s", (bearer(request), proof.phone)).fetchone()
        if not mine or not mine["finger_key"]:
            return _refuse("fingerprint_off")
        if not _signed(code, mine["finger_key"], proof.signature):
            return _refuse("wrong")

    # Too many wrong faces turn face login off until the owner proves themselves another way, which also turns it back on for new phones.
    face = proof.method == "face"
    c.execute(f"UPDATE {where} SET face_fails = 0, pin_fails = CASE WHEN %s THEN pin_fails ELSE 0 END, "
              f"pin_locked_until = CASE WHEN %s THEN pin_locked_until END WHERE {key}", (face, face, who))
    if own and not face:
        c.execute("UPDATE people SET face_fails = 0 WHERE phone = %s", (proof.phone,))
    _log_in(c, request, proof.phone, proof.method)
    if payments:
        c.execute("UPDATE assessments SET approved_at = now(), approved_by = %s WHERE id = ANY(%s)", (proof.method, payments))
    if ask:
        c.execute("UPDATE agent_requests SET verified_at = now(), verified_by = %s WHERE id = %s", (proof.method, ask["id"]))
        if ask["assessment_id"]:
            c.execute("UPDATE assessments SET approved_at = now(), approved_by = %s WHERE id = %s", (proof.method, ask["assessment_id"]))
    return _profile(c, request, proof.phone)


@router.put("/v1/me/fingerprint", dependencies=FOR_APP)
def add_fingerprint(k: FingerKey, request: Request, c: Conn):
    phone = _just_verified(c, request)
    if not _signed(_take_challenge(request, c), k.public_key, k.signature):
        return _refuse("wrong")
    c.execute("UPDATE installs SET finger_key = %s WHERE token_hash = %s", (k.public_key, bearer(request)))
    return _profile(c, request, phone)


@router.delete("/v1/me/fingerprint", dependencies=FOR_APP)
def remove_fingerprint(request: Request, c: Conn):
    c.execute("UPDATE installs SET finger_key = NULL WHERE token_hash = %s", (bearer(request),))
    return {"ok": True}


@router.put("/v1/me/face", dependencies=FOR_APP)
def change_face(n: NewFace, request: Request, c: Conn):
    phone = _just_verified(c, request)
    c.execute("UPDATE people SET face = %s, face_fails = 0 WHERE phone = %s", (_seal(request, phone, n.face), phone))
    c.execute("UPDATE installs SET face_fails = 0 WHERE phone = %s", (phone,))
    return _profile(c, request, phone)


@router.delete("/v1/me/face", dependencies=FOR_APP)
def remove_face(request: Request, c: Conn):
    phone = _just_verified(c, request)
    c.execute("UPDATE people SET face = NULL WHERE phone = %s", (phone,))
    return _profile(c, request, phone)


@router.put("/v1/me/pin", dependencies=FOR_APP)
def change_pin(n: ChangePin, request: Request, c: Conn):
    phone = _just_verified(c, request)
    c.execute("UPDATE people SET pin_hash = %s, pin_fails = 0, pin_locked_until = NULL WHERE phone = %s", (_hash_pin(request, phone, n.pin), phone))
    c.execute("UPDATE installs SET pin_fails = 0, pin_locked_until = NULL WHERE phone = %s", (phone,))
    return _profile(c, request, phone)


def _delete(c: db.Connection, phone: str) -> bool:
    c.execute("UPDATE installs SET phone = NULL, finger_key = NULL, verified_at = NULL WHERE phone = %s", (phone,))
    wallet.delete(c, phone)
    return bool(c.execute("DELETE FROM people WHERE phone = %s", (phone,)).rowcount)  # its agents, their tokens and requests go with it


@router.delete("/v1/me", dependencies=FOR_APP)
def delete_me(request: Request, c: Conn):
    """Removes the account, its balance and history, the face, the PIN and the fingerprint keys. Fraud records about the number stay, or scammers could wipe theirs."""
    return {"deleted": _delete(c, _just_verified(c, request))}


# ---- For the team ----

@router.delete("/admin/people/{phone}", dependencies=FOR_ADMIN)
def reset(phone: Phone, c: Conn):
    """For someone who has lost every way in. They can then sign up again."""
    return {"deleted": _delete(c, phone)}

import base64

import numpy as np
import pytest
from conftest import ADMIN, APP, on_omnipay, sql
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from vigil.config import RULES
from vigil.seed import ME

PHONE, PIN = "01711111111", "24680"


def face(seed, like=None, similarity=1.0):
    """A face description. With `like`, one exactly that similar to it."""
    v = np.random.default_rng(seed).normal(size=192)
    if like is not None:
        a = np.asarray(like) / np.linalg.norm(like)
        v -= (v @ a) * a
        v = similarity * a + (1 - similarity**2) ** 0.5 * v / np.linalg.norm(v)
    return (v / np.linalg.norm(v)).tolist()


OWNER = face(1)


def new_phone(client):
    return {"Authorization": "Bearer " + client.post("/v1/installs").json()["token"]}


def sign_up(client, headers=APP, **change):
    return client.post("/v1/people", headers=headers, json={"phone": PHONE, "name": "Demo Rahman", "nid_last4": "7890", "pin": PIN, "face": OWNER, **change})


def verify(client, method, headers=APP, **more):
    return client.post("/v1/verify", headers=headers, json={"phone": PHONE, "method": method, **more})


def by_face(client, similarity, frames=3, headers=APP):
    return verify(client, "face", headers, frames=[face(i + 10, OWNER, similarity) for i in range(frames)])


@pytest.fixture
def finger():
    key = ec.generate_private_key(ec.SECP256R1())
    public = base64.b64encode(key.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
    return public, lambda text: base64.b64encode(key.sign(text.encode(), ec.ECDSA(hashes.SHA256()))).decode()


def add_finger(client, finger, headers=APP):
    public, sign = finger
    return client.put("/v1/me/fingerprint", headers=headers, json={"public_key": public, "signature": sign(client.post("/v1/challenge", headers=headers).json()["challenge"])})


def test_sign_up_then_log_in_on_another_phone(client):
    assert client.get(f"/v1/people/{PHONE}", headers=APP).json() == {"exists": False}
    assert sign_up(client).json() == {"name": "Demo Rahman", "nid_last4": "7890", "face": True, "fingerprint": False}
    other = new_phone(client)
    assert client.get(f"/v1/people/{PHONE}", headers=other).json() == {"exists": True}
    assert by_face(client, 0.75, headers=other).json()["name"] == "Demo Rahman"
    assert verify(client, "pin", other, pin=PIN).status_code == 200


def test_an_account_is_never_taken_over_by_signing_up_again(client):
    sign_up(client)
    assert sign_up(client, new_phone(client), pin="97531", face=face(2)).status_code == 409
    assert verify(client, "pin", pin=PIN).status_code == 200
    assert sign_up(client, phone=ME).status_code == 409


def test_nothing_readable_is_stored(client):
    sign_up(client)
    row = sql(client, "SELECT * FROM people")[0]
    assert PIN.encode() not in row["pin_hash"]
    assert np.asarray(OWNER, dtype="<f4").tobytes()[:16] not in row["face"]
    sign_up(client, phone="01711111112")
    assert len({r["pin_hash"] for r in sql(client, "SELECT pin_hash FROM people")}) == 2
    # A face moved to another account in the database can't be opened there.
    sql(client, f"UPDATE people SET face = (SELECT face FROM people WHERE phone = '{PHONE}') WHERE phone = '01711111112'")
    assert client.post("/v1/verify", headers=APP, json={"phone": "01711111112", "method": "face", "frames": [OWNER] * 3}).status_code == 403


def test_faces(client):
    sign_up(client)
    assert by_face(client, 0.65).status_code == 200
    assert by_face(client, 0.55).json() == {"reason": "wrong"}  # and no hint of how close it was
    assert by_face(client, 0.9, frames=2).json() == {"reason": "wrong"}
    for _ in range(RULES["identity"]["face_tries"] - 2):
        by_face(client, 0.1)
    assert by_face(client, 0.99).json() == {"reason": "face_off"}
    assert verify(client, "pin", pin=PIN).status_code == 200
    assert by_face(client, 0.99).status_code == 200


def test_the_pin_locks_after_five_wrong_tries_even_across_phones(client):
    sign_up(client)
    assert [verify(client, "pin", new_phone(client), pin="00000").json() for _ in range(5)] == [
        {"reason": "wrong", "left": n} for n in (4, 3, 2, 1)] + [{"reason": "locked", "minutes": 15}]
    assert verify(client, "pin", new_phone(client), pin=PIN).json() == {"reason": "locked", "minutes": 15}  # strangers share their tries
    assert verify(client, "pin", pin=PIN).status_code == 200  # but they can't lock the owner's own phone out
    assert [verify(client, "pin", pin="00000").json()["reason"] for _ in range(5)] == ["wrong"] * 4 + ["locked"]  # which has its own
    assert by_face(client, 0.9).status_code == 200  # the owner isn't shut out
    assert verify(client, "pin", pin=PIN).json()["reason"] == "locked"
    sql(client, "UPDATE installs SET pin_locked_until = now()")
    assert verify(client, "pin", pin=PIN).status_code == 200


def test_a_face_alone_cant_change_how_the_account_is_proved(client, finger):
    sign_up(client)
    assert by_face(client, 0.9).status_code == 200  # a face can be a video
    for r in (client.put("/v1/me/pin", headers=APP, json={"pin": "13579"}), add_finger(client, finger),
              client.put("/v1/me/face", headers=APP, json={"face": OWNER}), client.delete("/v1/me/face", headers=APP), client.delete("/v1/me", headers=APP)):
        assert r.json() == {"detail": {"reason": "verify_first"}}
    assert verify(client, "pin", pin=PIN).status_code == 200
    assert add_finger(client, finger).status_code == 200
    by_face(client, 0.9)
    signature = finger[1](client.post("/v1/challenge", headers=APP).json()["challenge"])
    assert verify(client, "fingerprint", signature=signature).status_code == 200
    assert client.put("/v1/me/pin", headers=APP, json={"pin": "13579"}).status_code == 200


def test_easy_pins_and_bad_faces_are_refused(client):
    for pin in ("11111", "12345", "54321", "1234", "123456", "abcde", "১২৩৪৫"):
        assert sign_up(client, pin=pin).status_code == 422, pin
    for bad in ([0.0] * 192, [1.0] * 10, [1e39] * 192):
        assert sign_up(client, face=bad).status_code == 422


def test_fingerprint(client, finger):
    _, sign = finger
    assert add_finger(client, finger).status_code == 403  # nobody is logged in
    sign_up(client)
    assert verify(client, "fingerprint", signature=sign("x")).json() == {"reason": "fingerprint_off"}
    assert add_finger(client, finger).json()["fingerprint"] is True
    def challenge():
        return client.post("/v1/challenge", headers=APP).json()["challenge"]
    good = sign(challenge())
    assert verify(client, "fingerprint", signature=good).status_code == 200
    assert verify(client, "fingerprint", signature=good).json() == {"reason": "wrong"}  # a challenge works once
    challenge()
    assert verify(client, "fingerprint", signature="AAAA").json() == {"reason": "wrong"}
    assert verify(client, "fingerprint", new_phone(client), signature=good).json() == {"reason": "fingerprint_off"}


def test_changes_need_a_fresh_proof(client, finger):
    sign_up(client)
    sql(client, "UPDATE installs SET verified_at = now() - interval '11 minutes'")
    assert client.put("/v1/me/pin", headers=APP, json={"pin": "97531"}).json()["detail"] == {"reason": "verify_first"}
    assert client.delete("/v1/me", headers=APP).status_code == 403
    assert add_finger(client, finger).status_code == 403
    verify(client, "pin", pin=PIN)
    assert client.put("/v1/me/pin", headers=APP, json={"pin": "97531"}).status_code == 200
    assert verify(client, "pin", pin="97531").status_code == 200
    assert client.delete("/v1/me/face", headers=APP).json()["face"] is False
    assert by_face(client, 1.0).json() == {"reason": "face_off"}
    assert client.put("/v1/me/face", headers=APP, json={"face": OWNER}).json()["face"] is True
    assert by_face(client, 0.9).status_code == 200


def test_deleting_an_account(client, finger):
    sign_up(client)
    add_finger(client, finger)
    assert client.delete("/v1/me", headers=APP).json() == {"deleted": True}
    assert verify(client, "pin", pin=PIN).json() == {"reason": "no_account"}
    assert not sql(client, "SELECT 1 FROM installs WHERE phone IS NOT NULL OR finger_key IS NOT NULL")
    assert sign_up(client).status_code == 201
    assert client.delete(f"/admin/people/{PHONE}", headers=APP).status_code == 401
    assert client.delete(f"/admin/people/{PHONE}", headers=ADMIN).json() == {"deleted": True}


def test_only_a_logged_in_phone_acts_for_an_account(client):
    check = {"receiver": "01799999999", "amount_poisha": 100, "kind": "send", "device_id": "d"}
    sign_up(client)
    on_omnipay(client, "01799999999")
    other = new_phone(client)

    def allowed(headers):
        calls = (client.get("/v1/me", headers=headers), client.post("/v1/assess", headers=headers, json=check), client.post("/v1/reports", headers=headers, json={"phone": "01799999999"}))
        return {r.status_code < 300 for r in calls}
    assert allowed(APP) == {True}
    assert allowed(other) == {False}
    by_face(client, 0.9, headers=other)
    assert allowed(other) == {True}
    client.post("/v1/me/logout", headers=other)
    assert (allowed(other), allowed(APP)) == ({False}, {True})
    sql(client, "UPDATE installs SET verified_at = now() - interval '25 hours'")
    assert client.get("/v1/me", headers=APP).json()["detail"] == {"reason": "log_in"}


def test_logging_out_keeps_the_fingerprint_for_next_time(client, finger):
    sign_up(client)
    add_finger(client, finger)
    client.post("/v1/me/logout", headers=APP)
    assert client.put("/v1/me/pin", headers=APP, json={"pin": "97531"}).status_code == 403
    code = client.post("/v1/challenge", headers=APP).json()["challenge"]
    assert verify(client, "fingerprint", signature=finger[1](code)).status_code == 200
    assert client.get("/v1/me", headers=APP).status_code == 200

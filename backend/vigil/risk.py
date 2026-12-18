"""Turns an account's record and the model's score into one of four levels and words a user can act on.

  safe     nothing to say
  caution  say why, let the user decide
  danger   say why, and the app asks for a second yes
  blocked  only when a human analyst froze the account. Software alone never stops a payment.
"""
from __future__ import annotations

import joblib
import numpy as np

from vigil.config import ARTIFACTS, RULES
from vigil.features import COLUMNS

LEVELS = ["safe", "caution", "danger", "blocked"]
_BN = str.maketrans("0123456789", "০১২৩৪৫৬৭৮৯")

# code -> (Bangla, English). Short, because they are read aloud before every risky payment.
TEXT = {
    "SENDER_FROZEN": ("আপনার অ্যাকাউন্ট নিরাপত্তার জন্য ফ্রিজ করা আছে। সাপোর্টে যোগাযোগ করুন।", "Your account is frozen for safety. Please contact support."),
    "RECEIVER_FROZEN": ("এই অ্যাকাউন্ট প্রতারণার অভিযোগে ফ্রিজ করা হয়েছে।", "This account was frozen after a fraud review."),
    "RECEIVER_FLAGGED": ("আমাদের টিম এই নম্বরকে প্রতারক হিসেবে চিহ্নিত করেছে।", "Our team has marked this number as a scammer."),
    "REPORTED": ("{n} জন এই নম্বরের নামে প্রতারণার অভিযোগ করেছেন।", "{n} people have reported this number for fraud."),
    "FLAGGED_SENDERS": ("সন্দেহজনক অ্যাকাউন্ট থেকে এই নম্বরে টাকা এসেছে।", "This number has received money from suspicious accounts."),
    "MANY_SENDERS": ("গত এক ঘণ্টায় অনেকে এই নম্বরে টাকা পাঠিয়েছেন।", "Many people have sent money to this number in the last hour."),
    "NEW_DEVICE": ("এই ফোন থেকে আপনার অ্যাকাউন্ট আগে ব্যবহার হয়নি।", "Your account hasn't been used on this phone before."),
    "BURST": ("অল্প সময়ে অনেকগুলো লেনদেন হয়েছে।", "There have been many payments in a short time."),
    "LARGE_AMOUNT": ("টাকার পরিমাণ আপনার স্বাভাবিক লেনদেনের চেয়ে অনেক বেশি।", "The amount is much higher than you usually send."),
    "NEW_RECEIVER": ("এই নম্বরে আপনি আগে কখনো টাকা পাঠাননি।", "You have never sent money to this number before."),
    "UNUSUAL": ("লেনদেনটা আপনার স্বাভাবিক লেনদেনের মতো নয়।", "This payment is unusual for you."),
}
HEADLINE = {
    "safe": ("", ""),
    "caution": ("সাবধান।", "Be careful."),
    "danger": ("সতর্কবার্তা! প্রতারণার ঝুঁকি আছে।", "Warning! This may be a scam."),
    "blocked": ("টাকা পাঠানো যাবে না।", "This payment can't be made."),
}


class Model:
    def __init__(self) -> None:
        path = ARTIFACTS / "model.joblib"
        if not path.exists():
            raise RuntimeError("No trained model. Run: python -m vigil.train")
        data = joblib.load(path)
        if data["columns"] != COLUMNS:
            raise RuntimeError("The model was trained on other features. Run: python -m vigil.train")
        self._model, self._cuts = data["model"], data["cuts"]

    def score(self, features: dict[str, float]) -> float:
        return float(self._model.predict_proba(np.array([[features[c] for c in COLUMNS]]))[0, 1])

    def level(self, score: float) -> str:
        return "danger" if score >= self._cuts["danger"] else "caution" if score >= self._cuts["caution"] else "safe"


def from_record(r: dict) -> list[tuple[str, str, dict]]:
    """Facts about the receiver as (level, reason code, values), most serious first."""
    rep, links, fan = RULES["reports"], RULES["links"], RULES["fan_in"]
    found = []
    if r["status"] == "frozen":
        found.append(("blocked", "RECEIVER_FROZEN", {}))
    if r["status"] == "flagged":
        found.append(("danger", "RECEIVER_FLAGGED", {}))
    if r["reports"] >= rep["caution"]:
        found.append(("danger" if r["reports"] >= rep["danger"] else "caution", "REPORTED", {"n": r["reports"]}))
    if r["kind"] == "personal":  # a busy shop is paid by all sorts of people
        if r["flagged_senders"] >= links["caution"]:
            found.append(("caution", "FLAGGED_SENDERS", {}))
        if r["senders_1h"] >= fan["caution"]:
            found.append(("caution", "MANY_SENDERS", {}))
    return found


def about(record: dict) -> dict:
    """"Is this number safe?": the verdict on a receiver's record alone, with its reasons."""
    found = from_record(record)
    level = max((x[0] for x in found), key=LEVELS.index, default="safe")
    return {"level": level, "reasons": [{"code": code, "bn": TEXT[code][0].format(**v).translate(_BN), "en": TEXT[code][1].format(**v)} for _, code, v in found]}


def from_behaviour(f: dict[str, float]) -> list[str]:
    """Plain facts that go with a high model score. The model decides the level; these only explain it."""
    codes = []
    if f["new_device"]:
        codes.append("NEW_DEVICE")
    if f["sent_1h"] >= 3:
        codes.append("BURST")
    if f["amount_vs_avg"] >= 3:
        codes.append("LARGE_AMOUNT")
    if f["new_receiver"] and not f["is_recharge"]:
        codes.append("NEW_RECEIVER")
    return codes or ["UNUSUAL"]


def assess(sender: dict, receiver: dict, features: dict[str, float], model: Model) -> dict:
    score = model.score(features)
    found = from_record(receiver)
    if sender["status"] == "frozen":
        found.insert(0, ("blocked", "SENDER_FROZEN", {}))
    by_model = model.level(score)
    if features["history_len"] < RULES["new_sender"]["payments"]:
        # Nothing is "unusual for you" yet, and warning about every first payment would teach people to ignore warnings.
        by_model = "caution" if features["amount_log"] >= np.log1p(RULES["new_sender"]["caution_taka"]) else "safe"
    if by_model != "safe":
        found += [(by_model, code, {}) for code in from_behaviour(features)]
    level = max((x[0] for x in found), key=LEVELS.index, default="safe")
    reasons = [{"code": code, "bn": TEXT[code][0].format(**v).translate(_BN), "en": TEXT[code][1].format(**v)} for _, code, v in found]
    if level == "blocked":
        reasons = reasons[:1]
    return {"level": level, "score": round(score, 4), "reasons": reasons[:3], "message": speech(level, reasons)}


def speech(level: str, reasons: list[dict]) -> dict[str, str]:
    """Headline plus the two strongest reasons: enough to decide, short enough to listen to."""
    return {lang: " ".join([HEADLINE[level][i]] + [r[lang] for r in reasons[:2]]).strip() for i, lang in enumerate(("bn", "en"))}

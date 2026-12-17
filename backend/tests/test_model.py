import json

from vigil.config import ARTIFACTS
from vigil.features import DAY, HOUR, History, compute
from vigil.risk import TEXT

NOW = 1_780_000_000.0


def features(h=None, **kw):
    return compute(h or History(), **{"now": NOW, "amount": 500, "receiver": "R", "kind": "send", "device": "D", **kw})


def test_first_ever_payment_has_neutral_features():
    f = features()
    assert (f["amount_vs_avg"], f["new_device"], f["sent_1h"], f["new_receiver"]) == (1, 0, 0, 1)


def test_history_features():
    h = History(
        sent=[(NOW - 60, 100, "R"), (NOW - 2 * HOUR, 300, "Q")], devices={"old"},
        received=[(NOW - 60, "a"), (NOW - 2 * HOUR, "b"), (NOW - 2 * DAY, "c")], receiver_regulars={"a"}, receiver_first_seen=NOW - 10 * DAY)
    f = features(h, amount=1000)
    assert (f["amount_vs_avg"], f["sent_1h"], f["sent_24h"], f["times_paid"], f["new_receiver"], f["new_device"]) == (5, 1, 2, 1, 0, 1)
    assert (f["receiver_age_days"], f["receiver_senders_1h"], f["receiver_senders_24h"], f["receiver_stranger_share"]) == (10, 1, 2, 0.5)


def test_night_uses_bangladesh_time():
    midnight_utc = NOW - NOW % DAY
    assert features(now=midnight_utc + 18 * HOUR)["is_night"] == 1  # 00:00 in Dhaka
    assert features(now=midnight_utc + 6 * HOUR)["is_night"] == 0  # 12:00 in Dhaka


def test_trained_model_beats_the_simple_rule_and_keeps_false_alarms_low():
    m = json.loads((ARTIFACTS / "metrics.json").read_text())
    assert m["caution"]["false_alarm_rate"] <= 0.015
    assert m["danger"]["false_alarm_rate"] <= 0.003
    assert m["caution"]["fraud_caught"] > 3 * m["baseline_amount_over_5x_average"]["fraud_caught"]
    assert m["auc"] < 0.995, "suspiciously perfect: the synthetic data is leaking the answer"


def test_every_reason_is_written_in_both_languages():
    assert all(bn and en and "।" in bn for bn, en in TEXT.values())

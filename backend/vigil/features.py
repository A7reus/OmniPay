"""What the model looks at. Training and the live service both call compute(), so they can't drift apart.

Only the past is used: callers pass history from before the transfer being scored.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field

HOUR, DAY = 3600, 86400
DHAKA_OFFSET = 6 * HOUR  # Bangladesh is UTC+6 all year

COLUMNS = [
    "amount_log", "amount_vs_avg", "amount_vs_max", "is_night",
    "sent_1h", "sent_sum_1h_vs_avg", "sent_24h", "minutes_since_last", "history_len",
    "new_receiver", "times_paid", "new_device",
    "receiver_age_days", "receiver_senders_1h", "receiver_senders_24h", "receiver_stranger_share",
    "is_recharge", "is_payment",
]


@dataclass
class History:
    """Times are unix seconds, amounts are taka."""
    sent: list[tuple[float, float, str]] = field(default_factory=list)  # (time, amount, receiver)
    devices: set[str] = field(default_factory=set)
    received: list[tuple[float, str]] = field(default_factory=list)  # receiver's incoming, last 7 days
    receiver_regulars: set[str] = field(default_factory=set)  # who paid the receiver more than once
    receiver_first_seen: float | None = None


def compute(h: History, *, now: float, amount: float, receiver: str, kind: str, device: str) -> dict[str, float]:
    amounts = [a for _, a, _ in h.sent]
    avg = sum(amounts) / len(amounts) if amounts else amount
    last_hour = [a for t, a, _ in h.sent if now - t <= HOUR]
    times_paid = sum(1 for _, _, r in h.sent if r == receiver)
    senders_1h = {s for t, s in h.received if now - t <= HOUR}
    senders_24h = {s for t, s in h.received if now - t <= DAY}
    hour = ((now + DHAKA_OFFSET) % DAY) / HOUR
    strangers = len(senders_24h - h.receiver_regulars) / len(senders_24h) if senders_24h else 0.0
    return {
        "amount_log": math.log1p(amount),
        "amount_vs_avg": min(amount / max(avg, 1.0), 30.0),
        "amount_vs_max": min(amount / max(amounts, default=amount), 30.0),
        "is_night": float(hour >= 23 or hour < 5),
        "sent_1h": float(len(last_hour)),
        "sent_sum_1h_vs_avg": min(sum(last_hour) / max(avg, 1.0), 50.0),
        "sent_24h": float(sum(1 for t, _, _ in h.sent if now - t <= DAY)),
        "minutes_since_last": min((now - max(t for t, _, _ in h.sent)) / 60, 7 * 1440.0) if h.sent else 7 * 1440.0,
        "history_len": float(min(len(h.sent), 100)),
        "new_receiver": float(times_paid == 0),
        "times_paid": float(min(times_paid, 20)),
        # With no known device yet, "new" says nothing.
        "new_device": float(bool(h.devices) and device not in h.devices),
        "receiver_age_days": min((now - h.receiver_first_seen) / DAY, 365.0) if h.receiver_first_seen else 0.0,
        "receiver_senders_1h": float(len(senders_1h)),
        "receiver_senders_24h": float(len(senders_24h)),
        "receiver_stranger_share": strangers,
        "is_recharge": float(kind == "recharge"),
        "is_payment": float(kind == "payment"),
    }

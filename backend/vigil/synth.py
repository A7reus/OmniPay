"""Synthetic OmniPay transfers with known fraud, for training. No real people or data.

Adapted from Vigil's generator. Differences: people have regular contacts and shops (so "new receiver" means
something), amounts respect OmniPay's ৳25,000 limit, and the fraud is what a sender can still prevent:
  scam     - the user is talked into paying a stranger, usually a recently active account
  takeover - someone else uses the account from a new device and drains it quickly
Fraud and normal behaviour overlap on purpose, or the model would only learn the generator's tricks: new users,
home sellers paid by strangers, big one-off payments, new phones and late nights are mostly innocent, while many
crooks use ordinary old accounts and ask for ordinary amounts.
"""
from __future__ import annotations

import random
from collections import defaultdict

from vigil.features import DAY, DHAKA_OFFSET, HOUR, History, compute

START = 1_780_000_000 - (1_780_000_000 + DHAKA_OFFSET) % DAY  # midnight in Dhaka
LIMIT = 25_000.0


def _events(rng: random.Random, users: int, days: int, fraud_share: float):
    people = [f"P{i}" for i in range(users)]
    shops = [f"S{i}" for i in range(users // 20)]
    first_seen = {p: START - rng.uniform(0, 500) * DAY for p in people + shops}
    for p in rng.sample(people, users // 5):
        first_seen[p] = START + rng.uniform(0, days) * DAY  # joined recently
    sellers = rng.sample(people, users // 25)  # sell from home or Facebook: paid by strangers on a personal account
    device = {p: f"D-{p}" for p in people}
    typical = {p: rng.lognormvariate(6.6, 0.6) for p in people}
    friends = {p: rng.sample(people, rng.randint(3, 12)) for p in people}
    locals_ = {p: rng.sample(shops, 4) for p in people}
    rate = {p: rng.lognormvariate(-0.9, 0.7) for p in people}
    out = []

    def clock(day: int, night: float) -> float:
        h = rng.uniform(23, 29) if rng.random() < night else min(max(rng.gauss(15, 4), 5), 23)
        return START + day * DAY + h * HOUR

    for p in people:
        for day in range(max(0, int((first_seen[p] - START) // DAY) + 1), days):
            if rng.random() < 0.004:
                device[p] = f"D-{p}-{day}"  # bought a new phone
            for _ in range(min(int(rng.expovariate(1 / rate[p]) + 0.3), 6)):
                t, kind = clock(day, 0.06), rng.choices(["send", "payment", "recharge"], [45, 38, 17])[0]
                amount = typical[p] * rng.lognormvariate(0, 0.7)
                if kind == "recharge":
                    to, amount = (p if rng.random() < 0.7 else rng.choice(friends[p])), rng.choice([20, 30, 50, 100, 200, 300, 500])
                elif kind == "payment":
                    to = rng.choice(locals_[p]) if rng.random() < 0.8 else rng.choice(shops)
                else:
                    to = rng.choice(friends[p]) if rng.random() < 0.75 else rng.choice(sellers if rng.random() < 0.6 else people)
                    if rng.random() < 0.08:
                        amount *= rng.uniform(4, 15)  # rent, fees, a family emergency
                if to == p and kind != "recharge":
                    continue
                out.append((t, p, to, round(min(max(amount, 20), LIMIT), 2), kind, device[p], 0))

    target, made, n = int(len(out) * fraud_share), 0, 0
    while made < target:
        n += 1
        day = rng.randrange(1, days)
        if rng.random() < 0.45:
            crook = rng.choice(people)  # a rented, stolen or recruited account with a normal past
        else:
            crook = f"X{n}"
            first_seen[crook] = START + (day - rng.choice([0, 1, 3, 10, 60, 300])) * DAY
        begin = clock(day, 0.25)
        if rng.random() < 0.65:
            for victim in rng.sample(people, rng.choice([1, 1, 2, 2, 3, 5, 9])):
                amount = typical[victim] * rng.lognormvariate(1.0, 0.9)
                t = begin + rng.uniform(0, 72) * HOUR
                for _ in range(1 if rng.random() < 0.8 else 2):  # some victims are asked to pay twice
                    out.append((t, victim, crook, round(min(max(amount, 300), LIMIT), 2), "send" if rng.random() < 0.9 else "payment", device[victim], 1))
                    t += rng.uniform(5, 60) * 60
                    made += 1
        else:
            victim, t = rng.choice(people), begin
            for _ in range(rng.randint(1, 5)):
                amount = typical[victim] * rng.lognormvariate(1.3, 0.7)
                out.append((t, victim, crook if rng.random() < 0.7 else rng.choice(people), round(min(max(amount, 300), LIMIT), 2), "send", f"DX{n}" if rng.random() < 0.8 else device[victim], 1))
                t += rng.uniform(1, 15) * 60
                made += 1
    out.sort()
    return out, first_seen


def dataset(users: int = 3000, days: int = 75, fraud_share: float = 0.012, seed: int = 42):
    """Replays the transfers in time order. Returns (feature dicts, labels, warm) with past-only features."""
    events, first_seen = _events(random.Random(seed), users, days, fraud_share)
    sent, devices, received, pairs = defaultdict(list), defaultdict(set), defaultdict(list), defaultdict(lambda: defaultdict(int))
    rows, labels, warm = [], [], []
    for t, sender, receiver, amount, kind, device, label in events:
        if t < first_seen[receiver] or t < first_seen[sender]:
            continue
        received[receiver] = [x for x in received[receiver] if t - x[0] <= 7 * DAY]
        regulars = {s for s, c in pairs[receiver].items() if c > 1}
        h = History(sent[sender], devices[sender], received[receiver], regulars, first_seen[receiver])
        rows.append(compute(h, now=t, amount=amount, receiver=receiver, kind=kind, device=device))
        labels.append(label)
        warm.append(t >= START + 15 * DAY)  # let histories build up before learning from them
        sent[sender].append((t, amount, receiver))
        if not label:
            devices[sender].add(device)
        received[receiver].append((t, sender))
        pairs[receiver][sender] += 1
    return rows, labels, warm

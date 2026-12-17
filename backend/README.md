# Vigil for OmniPay

The fraud service. It keeps a record of every account (payments, reports, analyst decisions) and tells the app, before the user confirms, whether a payment looks risky and why, in Bangla and English.

Adapted from [Vigil](https://github.com/A7reus/Vigil), which was built for fraud analysts.

## Run

```bash
./make-env.sh                  # .env with random keys
docker compose up -d --build   # API on localhost:8000, Postgres on localhost:5433
curl localhost:8000/health     # interactive docs: http://localhost:8000/docs
docker compose down -v         # stop and wipe the data; the demo accounts are reloaded next time
```

Without Docker for the API (Python 3.12+; `docker compose up -d db` or your own Postgres):
```bash
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
python -m vigil.train          # about 10 seconds, writes artifacts/
uvicorn vigil.main:app --port 8000
pytest                         # uses a separate vigil_test database
```

| `.env` | |
|---|---|
| `DATABASE_URL` | Postgres. Tables are created on first start |
| `VIGIL_APP_KEY` | Sent by the app. It is inside the APK, so it only keeps out casual traffic |
| `VIGIL_ADMIN_KEY` | For analysts. Never put it in the app |
| `VIGIL_SEED_DEMO` | `1` loads fictional demo accounts into an empty database |

## How a payment is judged

1. **The receiver's record** (`vigil/risk.py`): analyst status, number of people who reported it, money received from flagged accounts, and a sudden crowd of senders.
2. **The sender's habits** (`vigil/features.py`): a model compares the payment with the sender's own history: amount, time, speed, new device, new receiver, receiver's age.

The more serious of the two wins. Limits are in `thresholds.yaml`.

Safeguards:
- Only a human can block an account. Reports and the model can warn, never block.
- One report alone does nothing, each person counts once per number, and each person can send 5 reports a day.
- Clearing an account (`normal`) cancels its earlier reports. Every decision is logged with who made it and why.
- People who *paid* a scammer aren't treated as suspects. Reporters' identities are never sent to the app.

## API

| For the app (`X-App-Key`) | |
|---|---|
| `POST /v1/assess` | Judge a payment before it happens. Changes no records |
| `POST /v1/transactions` | Record a finished payment. Safe to repeat |
| `POST /v1/reports` | Report a number |
| `GET /v1/accounts/{phone}` | What is known about a number |

| For analysts (`X-Admin-Key`) | |
|---|---|
| `GET /admin/accounts` | Reported and flagged accounts, most reported first |
| `GET /admin/accounts/{phone}` | Reports, payments, checks and past decisions |
| `POST /admin/accounts/{phone}/status` | Set `flagged`, `frozen` or `normal` |

```bash
. ./.env; curl -X POST localhost:8000/admin/accounts/01740000301/status -H "X-Admin-Key: $VIGIL_ADMIN_KEY" \
  -H 'Content-Type: application/json' -d '{"status":"frozen","reason":"Confirmed by two victims","analyst":"your-name"}'
```

## The model

Gradient boosting (scikit-learn), trained by `vigil/train.py` on **synthetic** payments from `vigil/synth.py`. On the last 20% of that data, which it never trained on:

| | Fraud caught | False alarms |
|---|---|---|
| Caution or above | 69% | 0.9% of normal payments |
| Danger | 42% | 0.06% |
| Simple rule: over 5× the user's average | 12% | 2.7% |

**These figures describe made-up data, not real fraud.** Real performance is unknown until it is tested on real, labelled payments. Every check is stored with its inputs in `assessments`, so a real training set can build up.

What changed from Vigil: live Postgres records replace the CSV history, reasons are written for users instead of analysts, and the anomaly detector was removed because it made results worse here (average precision 0.68 → 0.64). The analyst website, LLM narratives and retraining button were left out.

## Hosting

Any host that runs a Dockerfile and offers Postgres works. Set the variables above (the container listens on `$PORT`), then put the `https://` address in the app's `VIGIL_URL`. Use one instance: the rate limit is kept in memory. It needs about 150 MB of memory.

Before real users:
- **Sign-in.** The app's claim of who is paying isn't verified, so someone with the app key could send fake reports or payments.
- **Enforce on the server.** Once balances move to a backend, it must run this check itself.
- **Privacy.** Phone numbers and payment history are stored. Decide on consent, retention and access.

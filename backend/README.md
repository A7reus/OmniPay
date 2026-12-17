# Vigil for OmniPay

OmniPay's server. It does three things:
- **Accounts and identity:** sign-up, and checking who someone is by face, fingerprint or PIN.
- **The voice assistant:** it keeps the Gemini key and makes the AI calls.
- **Fraud:** it checks payments before they happen.

For fraud, it keeps a record of every account (payments, reports, analyst decisions) and tells the app, before the user confirms, whether a payment looks risky and why, in Bangla and English.

The fraud part is adapted from [Vigil](https://github.com/A7reus/Vigil), which was built for fraud analysts.

## Run

```bash
./make-env.sh                  # .env with random keys. Add your GEMINI_API_KEY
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
| `GEMINI_API_KEY` | For the voice assistant, from [AI Studio](https://aistudio.google.com). Without it the app only knows simple commands |
| `GEMINI_MODELS` | Optional. Models to try in order, separated by commas |
| `IDENTITY_KEY` | Protects faces and PINs: 32 random bytes in base64. The server won't start without it. **If it is lost or changed, everyone must sign up again** |
| `VIGIL_ADMIN_KEY` | For analysts. Never put it in the app |
| `VIGIL_SEED_DEMO` | `1` loads fictional demo accounts into an empty database |

## How a payment is judged

1. **The receiver's record** (`vigil/risk.py`): analyst status, number of people who reported it, money received from flagged accounts, and a sudden crowd of senders.
2. **The sender's habits** (`vigil/features.py`): a model compares the payment with the sender's own history: amount, time, speed, new device, new receiver, receiver's age.

Someone who has made fewer than 3 payments has no habits yet, so for them only the receiver's record and a large amount (৳5,000 or more) count.

The more serious of the two wins. Limits are in `thresholds.yaml`.

Safeguards:
- Only a human can block an account. Reports and the model can warn, never block.
- One report alone does nothing, each person counts once per number, and each person can send 5 reports a day.
- Clearing an account (`normal`) cancels its earlier reports. Every decision is logged with who made it and why.
- People who *paid* a scammer aren't treated as suspects. Reporters' identities are never sent to the app.

## The assistant

`POST /v1/assistant` passes one conversation turn to Gemini and returns the reply. If the model is overloaded it is asked once more, then the next ones are tried. The conversation is neither stored nor logged here. Only text and function calls are accepted, up to 256 KB.

Limits are in `thresholds.yaml`: 400 requests a day per install and 4,000 for everyone, so a misused token can't run up the bill. At the limit, the app falls back to simple commands.

## API

Each copy of the app gets a token from `POST /v1/installs` (no login, at most 30 an hour per address) and sends it as `Authorization: Bearer …`. Only a hash is stored.

| For the app (install token) | |
|---|---|
| `POST /v1/assistant` | One turn of the voice assistant |
| `POST /v1/assess` | Judge a payment before it happens. Changes no records |
| `POST /v1/transactions` | Record a finished payment. Safe to repeat |
| `POST /v1/reports` | Report a number |
| `GET /v1/accounts/{phone}` | What is known about a number |
| `GET /v1/people/{phone}` | Whether the number has an account |
| `POST /v1/people` | Sign up |
| `POST /v1/verify` | Prove who you are by face, fingerprint or PIN. Also logs this phone in |
| `POST /v1/challenge` | One-time text for the fingerprint key to sign |
| `PUT`, `DELETE` `/v1/me/…` | Change or remove the face, fingerprint or PIN, or delete the account. Needs a proof from the last 10 minutes |

Once a number has an account, only phones logged in to it can pay or report as that number. How identity works: [`docs/identity.md`](../docs/identity.md).

| For analysts (`X-Admin-Key`) | |
|---|---|
| `GET /admin/accounts` | Reported and flagged accounts, most reported first |
| `GET /admin/accounts/{phone}` | Reports, payments, checks and past decisions |
| `DELETE /admin/people/{phone}` | Remove an account, for someone who has lost every way in |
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

The team's copy runs at `https://omnipay-vigil.onrender.com`: a free Render web service in Singapore with a free Supabase database in Mumbai. Every push to `main` that touches `backend/` deploys itself.

To host your own:
1. **Supabase:** create a project, then Connect → **Session pooler** (port 5432). Add `?sslmode=require` to the end of that address. The direct address needs IPv6, which Render doesn't have, and the transaction pooler (6543) doesn't support prepared statements.
2. **Render:** New → Web Service → this repo. Root directory `backend`, runtime Docker, plan Free, health check path `/health`. Add the variables above, with that address as `DATABASE_URL` and a new random admin key (`openssl rand -hex 24`).
3. **App:** set `BACKEND_URL=https://<your-service>.onrender.com` in `local.properties`, then rebuild.

Good to know:
- **It sleeps.** Render's free plan stops the service after 15 minutes without traffic and takes about half a minute to start again. The app wakes it on launch. Until it's up, nobody can sign up or log in, the assistant only knows simple commands, and the app says the fraud check didn't work. An uptime monitor calling `/health` every 10 minutes prevents this (the team's copy has one), and also stops Supabase from pausing the database after a quiet week.
- **The tables are locked.** Supabase exposes tables through its own web API, so row-level security is on for all of them with no policies. Keep it on for any table you add (`TABLES` in `vigil/db.py`).
- **The demo account is shared.** Everyone who opens it is 01710000000, so they share its history and its limit of 5 reports a day. People who sign up have their own.
- **Run one instance.** The per-minute limits are kept in memory. On Render they use Cloudflare's `CF-Connecting-IP` header; on another host behind a proxy, change `_address` in `vigil/main.py`, or all users will share one limit. The service needs about 150 MB of memory.

Any other host that runs a Dockerfile and offers Postgres works too. The container listens on `$PORT`.

Before real users:
- **Check the caller.** Numbers with an account are protected, but anyone can get an install token and send made-up payments or reports as a number that has no account. Add Play Integrity, and refuse numbers without an account.
- **Prove the number.** There is no SMS code at sign-up. The other weak points of signing in are in [`docs/identity.md`](../docs/identity.md#weak-points).
- **Enforce on the server.** Once balances move to a backend, it must run this check itself.
- **Privacy.** Names, phone numbers, the last 4 NID digits, encrypted face numbers and payment history are stored. Decide on consent, retention and access.

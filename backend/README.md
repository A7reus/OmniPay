# Vigil for OmniPay

OmniPay's server. It does five things:
- **Accounts and identity:** sign-up, and checking who someone is by face, fingerprint or PIN.
- **Money:** each account's balance, history and notifications, and every payment.
- **The voice assistant:** it keeps the Gemini key and makes the AI calls.
- **Fraud:** it checks payments before they happen.
- **AI agents:** an MCP server, so an AI app such as Claude can check the balance and ask to pay. The owner approves each payment in the app.

For fraud, it keeps a record of every account (payments, reports, analyst decisions) and tells the app, before the user confirms, whether a payment looks risky and why, in Bangla and English.

The fraud part is adapted from [Vigil](https://github.com/A7reus/Vigil), which was built for fraud analysts.

## Run

```bash
./make-env.sh                  # .env with random keys. Add your GEMINI_API_KEY (GROQ_API_KEY, FIREBASE_* optional)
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
| `GROQ_API_KEY` | Optional. A [Groq](https://console.groq.com/keys) key, used when Gemini is overloaded, out of quota or unreachable |
| `GROQ_MODELS` | Optional. Groq models to try in order (default `openai/gpt-oss-120b,qwen/qwen3.8-27b`); they must support tool calls |
| `FIREBASE_SERVICE_ACCOUNT` | Optional. Turns on push notifications: the Firebase service account key (Project settings → Service accounts → Generate new private key), as JSON or base64 of it. **Secret** |
| `FIREBASE_APP` | With the above: the Android app's public Firebase settings, `{"project_id", "sender_id", "app_id", "api_key"}`, from its `google-services.json`. The app fetches them, so the APK carries none |
| `IDENTITY_KEY` | Protects faces and PINs: 32 random bytes in base64. The server won't start without it. **If it is lost or changed, everyone must sign up again** |
| `VIGIL_ADMIN_KEY` | For analysts. Never put it in the app |
| `VIGIL_SEED_DEMO` | `1` loads fictional demo accounts into an empty database |
| `PUBLIC_URL` | Optional. The server's own address, for the links it gives AI apps. Without it, the address each request came to |

## How a payment is judged

1. **The receiver's record** (`vigil/risk.py`): analyst status, number of people who reported it, money received from flagged accounts, and a sudden crowd of senders.
2. **The sender's habits** (`vigil/features.py`): a model compares the payment with the sender's own history: amount, time, speed, new device, new receiver, receiver's age.

Someone who has made fewer than 3 payments has no habits yet, so for them only the receiver's record and a large amount (৳5,000 or more) count. The sample history a new account starts with isn't evidence, but the people in it aren't called new either.

The more serious of the two wins. Limits are in `thresholds.yaml`.

Safeguards:
- Only a human can block an account. Reports and the model can warn, never block.
- One report alone does nothing, each person counts once per number, and each person can send 5 reports a day.
- Clearing an account (`normal`) cancels its earlier reports. Every decision is logged with who made it and why.
- People who *paid* a scammer aren't treated as suspects. Reporters' identities are never sent to the app.

## How a payment is made

`POST /v1/payments` (`vigil/wallet.py`) takes the id of a fraud check, not an amount or a number, so what is paid is always what was checked. It refuses unless:
- the check is less than 5 minutes old, belongs to this person and isn't "blocked" (for "danger", the app must also say that the person accepted the risk);
- a payment of a request or a bill matches it exactly (below);
- the person proved who they are **for this payment**. From `strong_taka` (৳5,000), a face isn't enough;
- the amount is within the limits and the balance, including the day's and month's (below).

The balance, both people's histories and notifications, and the fraud records change together or not at all. Repeating a request returns the first result. One account's payments are made one at a time (a lock per account), so payments sent together can't each pass the day's limit on their own.

`POST /v1/assess` already refuses an amount over the limit for one payment (`limit`, `recharge_limit`), so the app can say so before the read-back. A `payment` to a number that isn't a merchant is judged as a `send`, with a send's limits. Repaying a loan and taking money out of savings may be more than ৳25,000 at once, so the largest loan can be settled in one go.

A login lasts 24 hours (`login_hours`). After that, or after logging out, the person has to prove who they are again.

The demo account lives among the sample people (`WORLD` in `vigil/seed.py`). Money it sends to anyone else waits like money to a number without OmniPay (below), but nobody can collect it: it never reaches a real account. Its payments aren't added to the fraud records, it can only report sample numbers (`demo`), and only it can start over.

### Money to a number without OmniPay

Money can be sent to any number. If the number has no account, the money leaves the sender and **waits** (`held`, status `held` in both histories) for 7 days. `POST /v1/assess` already answers `"held": true, "held_days": 7`, so the app says so before the user confirms. When someone signs up with that number, everything waiting for it is credited to them at once, and each sender gets a notice and a push. After 7 days, money nobody collected goes back to the sender (status `returned`); this happens the next time the sender's account is read. One sender can have 10 payments waiting at once (`too_many_held`). AI agents may still only pay OmniPay accounts (`not_omnipay`). Limits are under `held:` in `thresholds.yaml`.

### Requests for money

`POST /v1/money-requests` with `{"phone", "amount_poisha", "note", "name_bn", "name_en"}` asks an OmniPay account for money. Nothing moves. The other person sees it in `money_requests` of `GET /v1/me` (`direction: "in"`), with a notice and a push. To pay it, the app sends `request_id` with an ordinary `POST /v1/assess`; the check refuses unless the receiver and amount are exactly the request's (`request_changed`), and the payment closes the request (`no_request` if it was already paid, declined, withdrawn or expired). `POST /v1/money-requests/{id}/decline` declines one, telling the asker; `DELETE /v1/money-requests/{id}` withdraws your own. Requests expire after 7 days; one account can ask 20 times a day (`too_many`), never itself or a number without OmniPay. The demo account starts with one from আম্মু for ৳1,500. Limits are under `requests:` in `thresholds.yaml`.

### Bills

`vigil/bills.py` has nine sample companies (fictional: নদী বিদ্যুৎ, শাপলা গ্যাস, মেঘ পানি, তারা নেট, আলোঘর স্কুল for school fees, সবুজপুর পৌরসভা for municipal tax, ছায়া বিমা for insurance, সমতা ক্ষুদ্রঋণ for microfinance instalments and রংধনু ক্যাবল for cable TV), each an OmniPay account. `POST /v1/bills/lookup` with `{"biller", "account"}` (6–12 digits) answers last month's bill: the customer's name and the amount are made up from the account number, the same every time, and whether it is paid. To pay, the app sends `"kind": "bill"` and `"bill": {"biller", "account"}` to `POST /v1/assess`; the server works out the company and amount itself (`bill_changed` if the app's differ) and pays each month's bill of an account once (`bill_paid`). The demo account's bills are its own, apart from real accounts'. `bill_accounts` in `GET /v1/me` is the last account paid with each company, so the app can offer it next time.

### Group sends

The app judges each payment of a group with its own `POST /v1/assess`, then proves who the person is once for all of them: `POST /v1/verify` takes `assessment_ids` (up to 7) instead of `assessment_id`. The proof approves exactly those checks; a face isn't enough when they add up to `strong_taka` (`face_not_enough`), and an id that isn't this person's live check refuses the whole proof (`no_assessment`). Each payment is then made on its own, so one refused payment doesn't stop the others.

### Repeating payments

`vigil/schedules.py`. `POST /v1/schedules` with `{"phone", "name_bn", "name_en", "amount_poisha", "note", "every": "month"|"week", "day"}` (day 1–28 of the month, or 0–6 with Monday first) keeps one; at most 10 (`too_many_schedules`), never to yourself. **A schedule never pays by itself.** A background task (every `check_minutes`) gives each owner a "Payment due" notice, and a push for real accounts, once per date. `schedules` in `GET /v1/me` lists them with `next_due` and `due`. To pay, the app sends `schedule_id` with an ordinary `POST /v1/assess` (send only): the receiver and amount must be the schedule's (`schedule_changed`) and it must be due (`not_due`); the payment moves `next_due` on, in the same transaction as the money. `POST /v1/schedules/{id}/skip` skips a date, `DELETE /v1/schedules/{id}` stops it. The demo account starts with ৳3,000 rent to নাসরিন আক্তার due today, and her as a favourite.

### Limits

`vigil/limits.py`, numbers under `limits:` in `thresholds.yaml`. Each day and month (Bangladesh time) has a limit for sending, for paying (shops, bills, purchases, donations), for recharging, for adding money, for transfers to the bank, for cash out and for cash in, and a number of payments a day. They count from the person's own history, apart from money that came back. `POST /v1/assess` refuses a payment over one before the app asks for a yes (409 `day_limit` or `month_limit`), and `POST /v1/payments` checks again. `limits` in `GET /v1/me` has what's used and what's allowed.

### Cashback

`vigil/offers.py`, the offers under `offers:` in `thresholds.yaml`. Right after a payment that qualifies, in the same transaction, the server credits the cashback as a `cashback` entry and sends a notice, once per offer and period (`rewards` table). `offers` in `GET /v1/me` lists them and whether this period's was had.

### Store, web shop and donations

`vigil/store.py`, numbers under `store:` in `thresholds.yaml`. All sellers, goods and charities are fictional, each seller and charity an OmniPay account.

- `GET /v1/store` is the catalogue: categories, items (bus, train and cinema tickets, game top-ups, vouchers, internet and minute packs, from seven sellers), the four charities and the smallest donation.
- `POST /v1/store/orders` with `{"item", "quantity", "input"}` prices and holds an order for 10 minutes. Tickets take 1–4 seats (`one_only` otherwise); a game top-up needs a 6–12 digit player ID (`player_id`) and a pack an 11-digit number (`phone`), both 422. `GET /v1/orders/{id}` is one's own order, or a web shop's (`no_order` otherwise).
- To pay, the app sends `"kind": "purchase"` and `"order_id"` to `POST /v1/assess`: the receiver and amount must be the order's (`order_changed`), it must still be waiting (`order_paid`, `order_expired`). The payment marks it paid in the same transaction, makes its code (a PNR, a voucher code `XX-XXXX-XXXX`, or a reference), puts the code in the entry's note and sends a notice. `orders` in `GET /v1/me` has the paid ones.
- `GET /shop` is a sample web shop with its own goods, for "Pay with OmniPay". `POST /shop/orders` with `{"item"}` (no login, 60 an hour per address) makes a checkout that lasts 30 minutes: its `link` is `omnipay://pay?to=…&name=…&amount=…&ref=order:<id>`, and `qr_svg` the same as a QR code. Whoever pays it first owns it. `GET /shop/orders/{id}` says `pending`, `paid` or `expired`, so the page can notice.
- `"kind": "donation"` pays one of the charities (`not_charity` otherwise), at least ৳10 (`donation_min`). The thank-you notice has the receipt number.

Purchases and donations count as paying for the limits, and a purchase of ৳500 or more gets the shop cashback.

### Bank, agents and remittance

`vigil/banking.py`, numbers under `banking:` in `thresholds.yaml`. The bank (কদম ব্যাংক, Kadam Bank), the ten agent shops and the three money transfer companies are fictional.

- Each account has its own sample bank account and debit card (`bank_links`), opened the first time they are needed, with ৳1,00,000 (`bank_start_taka`) in it. `bank` in `GET /v1/me` has the last 4 digits of each and the balance. Starting the demo over also starts the bank account over.
- `GET /v1/banking` is the same for everyone: the bank, the agents (area, place, hours and whether each is open now), the companies with their sample rates, and the fees. The app sorts the agents by distance itself, so the phone's location never reaches the server.
- `"kind": "add_money"` with `"source": "account"` or `"card"` moves money from the bank account to the wallet, and `"kind": "bank"` the other way; the receiver must be the bank's number (`bank_changed`). Both go through the usual check, yes and proof, but the fraud model is skipped: the money stays with its owner. Adding money needs the bank to have it (`bank_balance`), not the wallet. The entry's note is `A/C ••1234` or `Card ••1234`.
- `"kind": "cash_out"` pays one of the agents (`not_agent` otherwise) while it is open (`agent_closed`; two are open day and night), and to the model it is a payment to a shop. `POST /v1/assess` returns `fee_poisha`, 1.5% (`cash_out_fee_permille`) rounded up; the payment takes the amount and the fee, which is an entry of its own (`fee`).
- `POST /v1/cash-in` with `{"agent", "amount_poisha"}` is the agent's side: in real life the agent sends money for cash handed over; here the owner asks a sample agent, so it needs no check. The agent must be open (`agent_closed`). At least ৳50 (`cash_in_min`), at most ৳25,000, within the cash-in limits, 20 an hour.
- `POST /v1/remittance/sample` with an optional `{"partner"}` brings money from a sample relative abroad: the company's sample amount at its sample rate, plus a 2.5% government incentive (`incentive_permille`) as its own entry (`incentive`). Once a day, Bangladesh time (`remit_today`).

Add money, transfer to bank, cash out and cash in each have their own daily and monthly limits.

### Credit score, loans and savings

`vigil/credit.py` and `vigil/savings.py`, numbers under `credit:` and `savings:` in `thresholds.yaml`. The loans and savings are the same fictional bank's. A month is 30 days.

- `GET /v1/credit` works the score out from the account's own history each time: 300 plus points for how long it has been used, money coming in (`received`, `remittance`, `cash_in` in the last 90 days), bills and payments in the last 6 months, loans repaid (none overdue), savings open, and the balance, less points for reports or a flag on the number. It returns the score, its band, each part with its points and plain words (`factors`), up to two `tips`, the `loan` terms (`limit` is 0 while a loan runs; `next` is the score that would allow more) and the `savings` terms.
- `POST /v1/loans` with `{"amount_poisha", "months"}` makes an offer for 10 minutes: 1, 3 or 6 months (`loan_term`), from ৳500 (`loan_min`), within the score's limit (`loan_limit`, with `limit`), one loan at a time (`loan_active`). Interest is 9% a year on the amount, for each month started: `total`, `instalment`, and once it runs, `due`, `due_at`, `overdue` and `payoff` (what settles it today).
- To take it, the app sends `"kind": "loan"` with the offer's id as `"plan_id"` and its exact amount (`loan_changed` otherwise). The bank is the receiver (`bank_changed`). `"kind": "loan_repay"` pays up to `payoff` (`loan_amount`); paying exactly `payoff` repays it.
- `POST /v1/savings` with `{"type": "dps" | "fdr", "amount_poisha", "months"}` makes a plan for 10 minutes: a DPS of ৳500, ৳1,000, ৳2,000 or ৳5,000 a month (`savings_amount`) for 6, 12 or 24 months, or an FDR from ৳5,000 (`fdr_min`) for 3, 6 or 12 months (`savings_term`); at most 5 open (`savings_most`). `"kind": "savings"` with its `plan_id` pays the first deposit, which opens it, and each later DPS instalment (`savings_done` when all are in). Nothing is ever taken by itself.
- `"kind": "savings_out"` closes a plan for exactly its `payout_now` (`savings_changed` otherwise): what was put in, plus the profit earned by the day, all of it at the end, `early_share_permille` of it before. It may be more than one payment's limit.
- `loans` and `savings` in `GET /v1/me` list the running loan and open plans, then the last few closed. All four kinds skip the fraud model, like add money, and have no daily limits of their own; their entries' note is `Loan`, `DPS` or `FDR` and the code.

### Favourites and statements

`PUT /v1/me/favourites` with `{"phone", "name_bn", "name_en"}` keeps a favourite (at most 10, `too_many_favourites`; again renames it), `DELETE /v1/me/favourites/{phone}` removes one; `favourites` in `GET /v1/me` lists them with `on_omnipay`. `GET /v1/me/statement?month=YYYY-MM` adds up a month: opening and closing balance, money in and out, and its entries oldest first, each with its `change`; money that came back counts as no change. A month in the future is a 422. The app draws the PDF.

## Contacts

A real account's `contacts` in `GET /v1/me` is empty: the app reads the phone's own contacts. `POST /v1/people/lookup` with `{"phones": [...]}` (up to 1,000) answers `{"on_omnipay": [...]}`, the ones that have an account, so the app offers to send only to them. Numbers that aren't `01XXXXXXXXX` are skipped, and none are kept. For the demo account, the sample people count as having accounts.

## AI agents

An AI app (Claude, Claude Code, MCP Inspector, …) connects to `<server>/mcp` and acts for one account. A guide for people: [`docs/agents.md`](../docs/agents.md).

**Connecting** (`vigil/oauth.py`) is OAuth 2.1 as the MCP spec asks, so the app needs only the address. It finds the rest at `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server`, registers itself (`POST /oauth/register`, no secret) and must use PKCE (S256). Its sign-in page asks for the OmniPay number and shows a 4-digit code. The owner gets the request in the app, checks that the code matches, and approves with their face or fingerprint. The page then sends the browser back to the AI app with a code, which `POST /oauth/token` turns into an access token (1 hour) and a refresh token (30 days, replaced each time it is used). Only hashes of codes and tokens are kept.

**Acting** (`vigil/mcp_server.py`): `POST /mcp`, Streamable HTTP, stateless, JSON answers. It speaks every MCP version up to 2026-07-28. Each agent may do what it asked for and the owner approved (`scopes` in the approval can narrow it; the app approves all of them for now):

| Scope | Tools |
|---|---|
| any | `check_number`: does a number have OmniPay, and what the fraud records say |
| `balance` | `get_balance` |
| `history` | `list_transactions` |
| `payments` | `send_money`, `mobile_recharge`, `get_request_status`, `cancel_request` |

**Approving** (`vigil/agents.py`): a payment an agent asks for gets the same fraud check and rules as the app's own, and is refused at once if it would fail (no OmniPay account, blocked, over a limit, your own number, not enough balance). Otherwise it waits for the owner:
1. The app sees it in `agent_requests` of `GET /v1/me`, or `GET /v1/me/agent-requests` (polled while open), with the amount, receiver and risk.
2. The owner proves who they are with `POST /v1/verify` and `agent_request_id`. **Only a face or fingerprint counts, never the PIN**, and from ৳5,000 only the fingerprint.
3. `POST /v1/me/agent-requests/{id}` with `{"approve": true}` makes the payment through the same code as `POST /v1/payments`, within 2 minutes of that proof. A danger warning shown on the approval card counts as accepted. `{"approve": false}` declines.

The agent's call waits up to 45 seconds for this, then answers "pending" and asks again with `get_request_status`.

Every new request is also pushed to the owner's phones (below), so they hear about it with OmniPay closed.

Safeguards:
- Nothing moves without the owner's face or fingerprint in the app. A request expires after 5 minutes.
- An agent can have 3 requests waiting at once. An account gets at most 5 connection requests an hour.
- The agent names itself, so the app shows its name but the owner checks the 4-digit code.
- `DELETE /v1/me/agents/{id}` disconnects an agent: its tokens stop working at once. Deleting the account removes its agents. Starting over (`/v1/me/reset`) keeps them, but resets favourites, repeating payments and cashback.
- At most 10 calls wait for an answer at once; the rest answer "pending" straight away, so waiting agents can't hold up the app.

The numbers are under `agents:` in `thresholds.yaml`.

## Push notifications

`vigil/push.py` sends Firebase Cloud Messaging messages (HTTP v1, signed with the service account) when:
- an AI app asks to connect, send money or recharge (high priority, expires with the request), and
- money arrives in an account, someone asks for money or declines a request, or someone collects money that was waiting for them (expires after a day).

Messages carry data only, with the text in Bangla and English; the app shows it in the owner's language. They are sent from a background thread a second after the request, so they never slow an answer, and a failure is only logged. They only say what is waiting: approving still needs the app and the owner's face or fingerprint.

The app gets its Firebase settings from `GET /v1/push/config` (404 when push is off) and registers its address with `PUT /v1/me/push-token`. An address belongs to one install and follows whichever account it is logged in to. A phone that logged out, or whose login ran out, gets nothing until it logs in again. Google's "unregistered" answer clears it.

## The assistant

`POST /v1/assistant` passes one conversation turn to Gemini and returns the reply. If the model is overloaded it is asked once more, then the next ones are tried. If none can answer, or none within 12 seconds, and `GROQ_API_KEY` is set, the turn is translated to Groq's OpenAI-style format, Groq answers, and its reply is translated back, so the app can't tell the difference. The conversation is neither stored nor logged here. Only text and function calls are accepted, up to 256 KB.

Limits are in `thresholds.yaml`: 400 requests a day per install and 4,000 for everyone, so a misused token can't run up the bill. At the limit, the app falls back to simple commands.

## API

Each copy of the app gets a token from `POST /v1/installs` (no login, at most 30 an hour per address) and sends it as `Authorization: Bearer …`. Only a hash is stored.

| For the app (install token) | |
|---|---|
| `POST /v1/assistant` | One turn of the voice assistant |
| `POST /v1/assess` | Judge a payment before it happens. Moves no money |
| `POST /v1/payments` | Make the payment that was judged. Safe to repeat |
| `POST /v1/money-requests` | Ask an OmniPay account for money |
| `POST /v1/money-requests/{id}/decline`, `DELETE /v1/money-requests/{id}` | Decline a request to you, or withdraw your own |
| `POST /v1/bills/lookup` | Last month's bill of an account with a sample company |
| `GET /v1/store`, `POST /v1/store/orders`, `GET /v1/orders/{id}` | The store's catalogue and charities; order something; look up an order |
| `GET /v1/banking` | The sample bank, agents and remittance companies, and the fees |
| `POST /v1/cash-in` | Cash in at a sample agent |
| `POST /v1/remittance/sample` | Today's sample remittance, with the incentive |
| `GET /v1/credit` | The credit score with its reasons, the loan terms and the savings terms |
| `POST /v1/loans` | An offer for a loan, taken as a payment of kind `loan` |
| `POST /v1/savings` | A new DPS or FDR, opened by a payment of kind `savings` |
| `POST /v1/schedules`, `POST /v1/schedules/{id}/skip`, `DELETE /v1/schedules/{id}` | Keep, skip a date of, or stop a repeating payment |
| `PUT /v1/me/favourites`, `DELETE /v1/me/favourites/{phone}` | Add, rename or remove a favourite |
| `GET /v1/me/statement?month=YYYY-MM` | A month's statement |
| `GET /v1/me` | Balance, history, contacts (demo only), notifications, requests for money, bill accounts, favourites, repeating payments, limits, offers, paid orders, the sample bank account, connected agents and what they are asking for |
| `PUT /v1/me/name` | Change the name |
| `GET /v1/me/agent-requests` | What AI agents are waiting for the owner to approve |
| `POST /v1/me/agent-requests/{id}` | Approve (after a face or fingerprint) or decline one |
| `DELETE /v1/me/agents/{id}` | Disconnect an AI agent |
| `POST /v1/me/notices/read`, `/v1/me/reset`, `/v1/me/logout` | Mark as read, go back to the sample data (the demo account only, `demo_only` otherwise), log out |
| `POST /v1/demo` | Open this install's demo account (debug builds) |
| `GET /v1/push/config` | The app's public Firebase settings, or 404 when push is off |
| `PUT /v1/me/push-token` | This install's address for push messages |
| `POST /v1/reports` | Report a number |
| `GET /v1/accounts/{phone}` | What is known about a number |
| `GET /v1/people/{phone}` | Whether the number has an account |
| `POST /v1/people/lookup` | Which of these numbers have an account |
| `POST /v1/people` | Sign up |
| `POST /v1/verify` | Prove who you are by face, fingerprint or PIN, for one payment (`assessment_id`) or a group (`assessment_ids`). Also logs this phone in |
| `POST /v1/challenge` | One-time text for the fingerprint key to sign |
| `PUT`, `DELETE` `/v1/me/face`, `/pin`, `/fingerprint`, `DELETE /v1/me` | Change or remove a way in, or delete the account. Needs a PIN or fingerprint proof from the last 10 minutes; a face isn't enough (`verify_first`) |

| The sample web shop (no login) | |
|---|---|
| `GET /shop` | The shop's page |
| `POST /shop/orders`, `GET /shop/orders/{id}` | Start a checkout (link and QR code); whether it has been paid |

| For AI apps | |
|---|---|
| `GET /.well-known/oauth-protected-resource`, `/.well-known/oauth-authorization-server` | How to connect |
| `POST /oauth/register` | Register an app (RFC 7591), no secret |
| `GET`, `POST /oauth/authorize` | The page where the owner types their number. It waits for the approval in the app |
| `POST /oauth/token`, `/oauth/revoke` | Codes and refresh tokens for tokens; give a token back |
| `POST /mcp` | MCP, with `Authorization: Bearer <access token>` |

Checks, payments and reports always count for the account this phone is logged in to. The app can't name another sender. How identity works: [`docs/identity.md`](../docs/identity.md).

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
- **It sleeps.** Render's free plan stops the service after 15 minutes without traffic and takes about half a minute to start again. The app wakes it on launch. Until it's up, nobody can sign up or log in, and nobody can pay. An uptime monitor calling `/health` every 10 minutes prevents this (the team's copy has one), and also stops Supabase from pausing the database after a quiet week.
- **The tables are locked.** Supabase exposes tables through its own web API, so row-level security is on for all of them with no policies. Keep it on for any table you add (`TABLES` in `vigil/db.py`).
- **The demo account is partly shared.** Each install has its own balance and history for it, deleted after 30 days. In the fraud records everyone is 01710000000, so they share its habits and its limit of 5 reports a day. People who sign up have their own.
- **Links for AI apps say https** because uvicorn trusts the proxy's `X-Forwarded-Proto` (`--forwarded-allow-ips='*'` in the Dockerfile). That is safe only when a proxy is the one thing in front, as on Render. Elsewhere, set `PUBLIC_URL`.
- **Run one instance.** The per-minute limits are kept in memory. On Render they use Cloudflare's `CF-Connecting-IP` header; on another host behind a proxy, change `_address` in `vigil/main.py`, or all users will share one limit. The service needs about 150 MB of memory.

Any other host that runs a Dockerfile and offers Postgres works too. The container listens on `$PORT`.

Before real users:
- **Check the caller.** Anyone can get an install token, open a demo account and report numbers from it. Add Play Integrity, and remove `POST /v1/demo`.
- **Prove the number.** There is no SMS code at sign-up. The other weak points of signing in are in [`docs/identity.md`](../docs/identity.md#weak-points).
- **Use a real ledger.** Balances are simple totals with sample money. Real money needs double-entry books, a licensed partner and reconciliation.
- **Privacy.** Names, phone numbers, the last 4 NID digits, encrypted face numbers and payment history are stored. Decide on consent, retention and access.

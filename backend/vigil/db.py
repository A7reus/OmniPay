"""Postgres: every account's record, and how it got there."""
from __future__ import annotations

from datetime import datetime

from psycopg import Connection
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb
from psycopg_pool import ConnectionPool

from vigil.config import RULES
from vigil.features import History

SCHEMA = """
CREATE TABLE IF NOT EXISTS accounts (
  phone TEXT PRIMARY KEY,
  kind TEXT NOT NULL DEFAULT 'personal' CHECK (kind IN ('personal', 'merchant')),
  status TEXT NOT NULL DEFAULT 'normal' CHECK (status IN ('normal', 'flagged', 'frozen')),
  cleared_at TIMESTAMPTZ,              -- an analyst reviewed it; older reports no longer count
  first_seen TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS account_events (  -- audit trail of every analyst decision
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  phone TEXT NOT NULL REFERENCES accounts, status TEXT NOT NULL, reason TEXT NOT NULL, analyst TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS devices (
  phone TEXT NOT NULL REFERENCES accounts, device_id TEXT NOT NULL,
  first_seen TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (phone, device_id)
);
CREATE TABLE IF NOT EXISTS assessments (  -- every check, with what the model saw, for audit and later retraining
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  sender TEXT NOT NULL, receiver TEXT NOT NULL, amount_poisha BIGINT NOT NULL, kind TEXT NOT NULL, device_id TEXT NOT NULL,
  level TEXT NOT NULL, score REAL NOT NULL, reasons TEXT[] NOT NULL, features JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS assessments_recent ON assessments (created_at DESC);
CREATE TABLE IF NOT EXISTS transactions (
  id TEXT PRIMARY KEY,
  sender TEXT NOT NULL REFERENCES accounts, receiver TEXT NOT NULL REFERENCES accounts,
  amount_poisha BIGINT NOT NULL CHECK (amount_poisha > 0), kind TEXT NOT NULL,
  assessment_id UUID REFERENCES assessments, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS transactions_sender ON transactions (sender, created_at DESC);
CREATE INDEX IF NOT EXISTS transactions_receiver ON transactions (receiver, created_at DESC);
CREATE TABLE IF NOT EXISTS reports (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reporter TEXT NOT NULL REFERENCES accounts, phone TEXT NOT NULL REFERENCES accounts,
  category TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (reporter, phone), CHECK (reporter <> phone)
);
CREATE INDEX IF NOT EXISTS reports_phone ON reports (phone);
CREATE TABLE IF NOT EXISTS installs (  -- each copy of the app gets its own token; only its hash is kept
  token_hash TEXT PRIMARY KEY, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  ai_day DATE, ai_calls INT NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS people (  -- OmniPay accounts. How each column is protected: people.py
  phone TEXT PRIMARY KEY, name TEXT NOT NULL, nid_last4 TEXT NOT NULL, pin_hash BYTEA NOT NULL, face BYTEA,
  pin_fails INT NOT NULL DEFAULT 0, pin_locked_until TIMESTAMPTZ, face_fails INT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE installs  -- the account this phone is logged in to, and its fingerprint key
  ADD COLUMN IF NOT EXISTS phone TEXT, ADD COLUMN IF NOT EXISTS verified_at TIMESTAMPTZ, ADD COLUMN IF NOT EXISTS finger_key TEXT,
  ADD COLUMN IF NOT EXISTS challenge TEXT, ADD COLUMN IF NOT EXISTS challenge_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS demo BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE installs ADD COLUMN IF NOT EXISTS push_token TEXT;  -- where Firebase delivers this phone's notifications (push.py)
-- How this phone last proved who it is (people.py: changing the PIN, face or fingerprint needs the PIN or the fingerprint), and its own
-- wrong tries, so a stranger who knows the number can't lock the owner's own phone out.
ALTER TABLE assessments ADD COLUMN IF NOT EXISTS paid_id TEXT;  -- the payment it became, so a retry returns it (wallet.transfer)
ALTER TABLE installs ADD COLUMN IF NOT EXISTS verified_by TEXT, ADD COLUMN IF NOT EXISTS pin_fails INT NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS pin_locked_until TIMESTAMPTZ, ADD COLUMN IF NOT EXISTS face_fails INT NOT NULL DEFAULT 0;
ALTER TABLE assessments  -- whose payment it is, and when they approved it
  ADD COLUMN IF NOT EXISTS owner TEXT, ADD COLUMN IF NOT EXISTS approved_at TIMESTAMPTZ, ADD COLUMN IF NOT EXISTS approved_by TEXT;
CREATE INDEX IF NOT EXISTS transactions_assessment ON transactions (assessment_id);
CREATE TABLE IF NOT EXISTS wallets (  -- everything the app shows about an account: wallet.py
  owner TEXT PRIMARY KEY, balance BIGINT NOT NULL CHECK (balance >= 0), created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS entries (  -- one person's side of a payment, under the name they know the other by
  owner TEXT NOT NULL REFERENCES wallets ON DELETE CASCADE, id TEXT NOT NULL,
  type TEXT NOT NULL CHECK (type IN ('sent', 'received', 'recharge', 'payment')),
  name_bn TEXT NOT NULL, name_en TEXT NOT NULL, phone TEXT NOT NULL, amount BIGINT NOT NULL CHECK (amount > 0), note TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (owner, id)
);
CREATE INDEX IF NOT EXISTS entries_recent ON entries (owner, created_at DESC);
CREATE TABLE IF NOT EXISTS notices (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, owner TEXT NOT NULL REFERENCES wallets ON DELETE CASCADE,
  title_bn TEXT NOT NULL, title_en TEXT NOT NULL, body_bn TEXT NOT NULL, body_en TEXT NOT NULL,
  read BOOLEAN NOT NULL DEFAULT false, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS notices_recent ON notices (owner, created_at DESC);
DROP TABLE IF EXISTS agents;  -- the old placeholder for AI agents
CREATE TABLE IF NOT EXISTS agent_clients (  -- AI apps that registered themselves for OAuth. Public clients: no secret
  id TEXT PRIMARY KEY, name TEXT NOT NULL, redirect_uris TEXT[] NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS agent_links (  -- an AI agent the owner connected, and what it may do: agents.py
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), owner TEXT NOT NULL REFERENCES people ON DELETE CASCADE,
  client_id TEXT NOT NULL REFERENCES agent_clients, name TEXT NOT NULL, scopes TEXT[] NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), last_used_at TIMESTAMPTZ, revoked_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS agent_links_owner ON agent_links (owner);
CREATE TABLE IF NOT EXISTS agent_tokens (  -- OAuth codes and tokens, only their hashes
  hash TEXT PRIMARY KEY, link_id UUID NOT NULL REFERENCES agent_links ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK (kind IN ('code', 'access', 'refresh')), challenge TEXT, redirect_uri TEXT, expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS agent_tokens_link ON agent_tokens (link_id);
CREATE TABLE IF NOT EXISTS agent_requests (  -- what an agent asked for. Nothing happens until the owner approves it in the app
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), owner TEXT NOT NULL REFERENCES people ON DELETE CASCADE,
  kind TEXT NOT NULL CHECK (kind IN ('link', 'send', 'recharge')), agent TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'done', 'declined', 'failed', 'expired', 'cancelled')),
  client_id TEXT REFERENCES agent_clients, link_id UUID REFERENCES agent_links ON DELETE CASCADE,
  code TEXT, scopes TEXT[], ticket_hash TEXT UNIQUE, redirect_uri TEXT, challenge TEXT, state TEXT,  -- a link: the browser waiting for it
  assessment_id UUID REFERENCES assessments, amount_poisha BIGINT, receiver TEXT, note TEXT, receiver_name TEXT, risk JSONB,  -- a payment
  verified_at TIMESTAMPTZ, verified_by TEXT, reason TEXT, transaction_id TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS agent_requests_owner ON agent_requests (owner, created_at);
CREATE INDEX IF NOT EXISTS agent_requests_link ON agent_requests (link_id);
ALTER TABLE entries  -- 'held': waiting for a number without OmniPay to sign up; 'returned': it didn't, so the money came back
  ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'done' CHECK (status IN ('done', 'held', 'returned'));
ALTER TABLE entries DROP CONSTRAINT IF EXISTS entries_type_check;
ALTER TABLE entries ADD CONSTRAINT entries_type_check CHECK (type IN ({types}));
ALTER TABLE assessments ADD COLUMN IF NOT EXISTS ref TEXT;  -- what the payment settles: "request:<id>" or "bill:<biller>:<account>:<month>"
CREATE TABLE IF NOT EXISTS held (  -- money sent to a number without OmniPay, waiting for it to sign up: wallet.py
  id TEXT PRIMARY KEY,  -- the payment's id
  owner TEXT NOT NULL, sender TEXT NOT NULL, sender_bn TEXT NOT NULL, sender_en TEXT NOT NULL,
  receiver TEXT NOT NULL, amount BIGINT NOT NULL CHECK (amount > 0), note TEXT,
  claimable BOOLEAN NOT NULL,  -- false for the demo account, whose money never reaches a real one
  status TEXT NOT NULL DEFAULT 'held' CHECK (status IN ('held', 'claimed', 'returned')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), expires_at TIMESTAMPTZ NOT NULL, settled_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS held_receiver ON held (receiver) WHERE status = 'held';
CREATE INDEX IF NOT EXISTS held_owner ON held (owner) WHERE status = 'held';
CREATE TABLE IF NOT EXISTS money_requests (  -- one person asking another for money: asks.py
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  owner TEXT NOT NULL, phone TEXT NOT NULL, name_bn TEXT NOT NULL, name_en TEXT NOT NULL,  -- who asks, named as their account is
  payer_owner TEXT NOT NULL, payer TEXT NOT NULL, payer_bn TEXT NOT NULL, payer_en TEXT NOT NULL,  -- who is asked, named as the asker knows them
  amount BIGINT NOT NULL CHECK (amount > 0), note TEXT,
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'paid', 'declined', 'cancelled')),
  transaction_id TEXT, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), expires_at TIMESTAMPTZ NOT NULL, answered_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS money_requests_owner ON money_requests (owner, created_at DESC);
CREATE INDEX IF NOT EXISTS money_requests_payer ON money_requests (payer_owner, created_at DESC);
CREATE TABLE IF NOT EXISTS bill_payments (  -- each sample bill is paid once: bills.py
  scope TEXT NOT NULL,  -- 'real', or the demo account that paid it in its own pretend world
  biller TEXT NOT NULL, account TEXT NOT NULL, month TEXT NOT NULL,
  owner TEXT NOT NULL, transaction_id TEXT, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (scope, biller, account, month)
);
CREATE INDEX IF NOT EXISTS bill_payments_owner ON bill_payments (owner, biller, created_at DESC);
CREATE TABLE IF NOT EXISTS favourites (  -- people the owner pays often, first in the send screen
  owner TEXT NOT NULL, phone TEXT NOT NULL, name_bn TEXT NOT NULL, name_en TEXT NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (owner, phone)
);
CREATE TABLE IF NOT EXISTS schedules (  -- a payment that comes round every month or week. It is asked for, never made by itself: schedules.py
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  owner TEXT NOT NULL, phone TEXT NOT NULL, name_bn TEXT NOT NULL, name_en TEXT NOT NULL, amount BIGINT NOT NULL CHECK (amount > 0), note TEXT,
  every TEXT NOT NULL CHECK (every IN ('month', 'week')), day INT NOT NULL,  -- 1-28 for a month, 0-6 (Monday first) for a week
  next_due DATE NOT NULL, told DATE, active BOOLEAN NOT NULL DEFAULT true, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS schedules_owner ON schedules (owner) WHERE active;
CREATE TABLE IF NOT EXISTS orders (  -- something bought, in the app or on the sample web shop, and paid as a purchase: store.py
  id UUID PRIMARY KEY, item TEXT NOT NULL, quantity INT NOT NULL, input TEXT, seller TEXT NOT NULL, amount BIGINT NOT NULL CHECK (amount > 0),
  detail_bn TEXT NOT NULL, detail_en TEXT NOT NULL,
  owner TEXT,  -- who may pay it; for a web order, nobody until someone does
  web BOOLEAN NOT NULL DEFAULT false, status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'paid')),
  code TEXT, transaction_id TEXT, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), paid_at TIMESTAMPTZ, expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS orders_owner ON orders (owner, paid_at DESC) WHERE status = 'paid';
CREATE TABLE IF NOT EXISTS bank_links (  -- each account's sample Kadam Bank account and card: banking.py
  owner TEXT PRIMARY KEY, account TEXT NOT NULL, card TEXT NOT NULL, balance BIGINT NOT NULL CHECK (balance >= 0),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS loans (  -- sample loans from Kadam Bank: credit.py. 'offered' waits for its yes, then it runs until 'repaid'
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), owner TEXT NOT NULL, code TEXT NOT NULL,
  principal BIGINT NOT NULL CHECK (principal > 0), months INT NOT NULL, rate_permille INT NOT NULL, paid BIGINT NOT NULL DEFAULT 0,
  status TEXT NOT NULL DEFAULT 'offered' CHECK (status IN ('offered', 'active', 'repaid')), transaction_id TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), expires_at TIMESTAMPTZ NOT NULL, started_at TIMESTAMPTZ, closed_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX IF NOT EXISTS loans_one_running ON loans (owner) WHERE status = 'active';
CREATE TABLE IF NOT EXISTS savings (  -- sample DPS and FDR at Kadam Bank: savings.py. 'new' waits for its first deposit
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(), owner TEXT NOT NULL, code TEXT NOT NULL, type TEXT NOT NULL CHECK (type IN ('dps', 'fdr')),
  amount BIGINT NOT NULL CHECK (amount > 0), months INT NOT NULL, rate_permille INT NOT NULL,
  paid_count INT NOT NULL DEFAULT 0, paid BIGINT NOT NULL DEFAULT 0,
  deposit_days BIGINT NOT NULL DEFAULT 0,  -- the sum of each deposit times the day it was made, so profit by the day is one sum
  status TEXT NOT NULL DEFAULT 'new' CHECK (status IN ('new', 'active', 'closed')), payout BIGINT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), expires_at TIMESTAMPTZ NOT NULL, started_at TIMESTAMPTZ, closed_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS savings_owner ON savings (owner, status);
CREATE TABLE IF NOT EXISTS rewards (  -- cashback given, once per offer and period: offers.py
  owner TEXT NOT NULL, offer TEXT NOT NULL, period TEXT NOT NULL, transaction_id TEXT NOT NULL, amount BIGINT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(), PRIMARY KEY (owner, offer, period)
);
"""

# What a history entry can be. Money comes in with the CREDITS, and goes out with the rest.
CREDITS = ("received", "cashback", "add_money", "cash_in", "remittance", "incentive", "loan", "savings_out")
TYPES = ("sent", "recharge", "payment", "bill", "purchase", "donation", "bank", "cash_out", "fee", "loan_repay", "savings", *CREDITS)
SCHEMA = SCHEMA.replace("{types}", ", ".join(f"'{t}'" for t in TYPES))
TABLES = ("accounts", "account_events", "devices", "assessments", "transactions", "reports", "installs", "people", "wallets", "entries", "notices",
          "agent_clients", "agent_links", "agent_tokens", "agent_requests", "held", "money_requests", "bill_payments", "favourites", "schedules", "rewards", "orders", "bank_links", "loans", "savings")


def open_pool(url: str) -> ConnectionPool:
    # Hosted databases allow few connections and drop idle ones, so keep the pool small and test before use.
    pool = ConnectionPool(url, min_size=1, max_size=5, timeout=10, check=ConnectionPool.check_connection, kwargs={"row_factory": dict_row}, open=True)
    with pool.connection() as c:
        c.execute("SELECT pg_advisory_xact_lock(20261217)")  # two instances may start together
        c.execute(SCHEMA)
        # Supabase publishes tables through its own web API. With row-level security on and no policies, that API
        # sees nothing. This service owns the tables, so it isn't affected.
        for table in TABLES:
            c.execute(f"ALTER TABLE {table} ENABLE ROW LEVEL SECURITY")
    return pool


def ensure_account(c: Connection, phone: str, first_seen: datetime | None = None, kind: str = "personal") -> None:
    c.execute("INSERT INTO accounts (phone, kind, first_seen) VALUES (%s, %s, coalesce(%s, now())) ON CONFLICT DO NOTHING", (phone, kind, first_seen))


def history(c: Connection, sender: str, receiver: str) -> History:
    sent = c.execute(
        "SELECT extract(epoch FROM created_at)::float8 t, amount_poisha / 100.0::float8 a, receiver r FROM transactions "
        "WHERE sender = %s AND created_at > now() - interval '180 days' ORDER BY created_at DESC LIMIT 1000", (sender,)).fetchall()
    received = c.execute(
        "SELECT extract(epoch FROM created_at)::float8 t, sender s FROM transactions "
        "WHERE receiver = %s AND created_at > now() - interval '7 days' ORDER BY created_at DESC LIMIT 2000", (receiver,)).fetchall()
    regulars = c.execute(
        "SELECT sender FROM transactions WHERE receiver = %s AND sender = ANY(%s) GROUP BY sender HAVING count(*) > 1",
        (receiver, list({x["s"] for x in received}))).fetchall()
    seen = c.execute("SELECT extract(epoch FROM first_seen)::float8 t FROM accounts WHERE phone = %s", (receiver,)).fetchone()
    return History(
        sent=[(x["t"], x["a"], x["r"]) for x in sent],
        devices={x["device_id"] for x in c.execute("SELECT device_id FROM devices WHERE phone = %s", (sender,))},
        received=[(x["t"], x["s"]) for x in received],
        receiver_regulars={x["sender"] for x in regulars},
        receiver_first_seen=seen["t"] if seen else None,
    )


def record(c: Connection, phone: str) -> dict:
    """What is known about an account. An account nobody has used or reported is simply 'normal'."""
    row = c.execute(
        """
        SELECT a.phone, a.kind, a.status, a.cleared_at, a.first_seen,
          (SELECT count(*) FROM reports r WHERE r.phone = a.phone AND r.created_at > coalesce(a.cleared_at, '-infinity')
             AND r.created_at > now() - make_interval(days => %(rd)s)) AS reports,
          (SELECT count(DISTINCT t.sender) FROM transactions t JOIN accounts s ON s.phone = t.sender
             WHERE t.receiver = a.phone AND s.status <> 'normal' AND t.created_at > coalesce(a.cleared_at, '-infinity')
             AND t.created_at > now() - make_interval(days => %(ld)s)) AS flagged_senders,
          (SELECT count(DISTINCT t.sender) FROM transactions t
             WHERE t.receiver = a.phone AND t.kind <> 'recharge' AND t.created_at > now() - interval '1 hour') AS senders_1h
        FROM accounts a WHERE a.phone = %(p)s
        """, {"p": phone, "rd": RULES["reports"]["window_days"], "ld": RULES["links"]["window_days"]}).fetchone()
    return row or {"phone": phone, "kind": "personal", "status": "normal", "cleared_at": None, "first_seen": None, "reports": 0, "flagged_senders": 0, "senders_1h": 0}


def set_status(c: Connection, phone: str, status: str, reason: str, analyst: str) -> None:
    ensure_account(c, phone)
    c.execute("UPDATE accounts SET status = %s, cleared_at = CASE WHEN %s = 'normal' THEN now() ELSE cleared_at END WHERE phone = %s", (status, status, phone))
    c.execute("INSERT INTO account_events (phone, status, reason, analyst) VALUES (%s, %s, %s, %s)", (phone, status, reason, analyst))


def save_assessment(c: Connection, a: dict) -> str:
    return str(c.execute(
        "INSERT INTO assessments (owner, sender, receiver, amount_poisha, kind, device_id, level, score, reasons, features, ref) "
        "VALUES (%(owner)s, %(sender)s, %(receiver)s, %(amount_poisha)s, %(kind)s, %(device_id)s, %(level)s, %(score)s, %(reasons)s, %(features)s, %(ref)s) RETURNING id",
        {"ref": None, **a, "features": Jsonb(a["features"])}).fetchone()["id"])

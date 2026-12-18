"""Runs against a real Postgres, in a separate vigil_test database that is wiped before every test."""
import os
from urllib.parse import urlsplit, urlunsplit

import psycopg
import pytest
from fastapi.testclient import TestClient

from vigil import access, config, db, main

APP, ADMIN = {}, {"X-Admin-Key": "test-admin"}  # APP is a fresh install with the demo account open, before every test
TABLES = ", ".join(db.TABLES)


@pytest.fixture(scope="session")
def url():
    base = config.require("DATABASE_URL")
    with psycopg.connect(base, autocommit=True) as c:
        if not c.execute("SELECT 1 FROM pg_database WHERE datname = 'vigil_test'").fetchone():
            c.execute("CREATE DATABASE vigil_test")
    return urlunsplit(urlsplit(base)._replace(path="/vigil_test"))


@pytest.fixture
def client(url, monkeypatch):
    with psycopg.connect(url, autocommit=True) as c:
        c.execute(f"DROP TABLE IF EXISTS {TABLES} CASCADE")
    for k, v in {"DATABASE_URL": url, "GEMINI_API_KEY": "test-gemini", "VIGIL_ADMIN_KEY": "test-admin", "IDENTITY_KEY": "MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=", "VIGIL_SEED_DEMO": "1",
                 "GROQ_API_KEY": "", "FIREBASE_SERVICE_ACCOUNT": "", "FIREBASE_APP": ""}.items():  # never the real ones from .env
        monkeypatch.setitem(os.environ, k, v)
    access.hits.clear()
    with TestClient(main.app) as t:
        APP["Authorization"] = "Bearer " + t.post("/v1/installs").json()["token"]
        assert t.post("/v1/demo", headers=APP).status_code == 201
        yield t


def sql(client, query, *args):
    with client.app.state.pool.connection() as c:
        r = c.execute(query, args or None)
        return r.fetchall() if r.description else None


def on_omnipay(client, *phones, name="Test Person"):
    """Gives these numbers OmniPay accounts, without going through sign-up. Money can only be sent to those."""
    for phone in phones:
        sql(client, "INSERT INTO people (phone, name, nid_last4, pin_hash) VALUES (%s, %s, '7890', '') ON CONFLICT DO NOTHING", phone, name)


def logged_in(client, phone, name="Test Person"):
    """Headers of a phone logged in to [phone]'s account, without going through sign-up."""
    on_omnipay(client, phone, name=name)
    sql(client, "INSERT INTO installs (token_hash, phone, verified_at) VALUES (%s, %s, now()) ON CONFLICT DO NOTHING", access.hashed(phone), phone)
    return {"Authorization": f"Bearer {phone}"}

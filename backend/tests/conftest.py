"""Runs against a real Postgres, in a separate vigil_test database that is wiped before every test."""
import os
from urllib.parse import urlsplit, urlunsplit

import psycopg
import pytest
from fastapi.testclient import TestClient

from vigil import config, main

APP, ADMIN = {"X-App-Key": "test-app"}, {"X-Admin-Key": "test-admin"}
TABLES = "accounts, account_events, devices, assessments, transactions, reports"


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
        if c.execute("SELECT to_regclass('accounts') t").fetchone()[0]:
            c.execute(f"TRUNCATE {TABLES} CASCADE")
    for k, v in {"DATABASE_URL": url, "VIGIL_APP_KEY": "test-app", "VIGIL_ADMIN_KEY": "test-admin", "VIGIL_SEED_DEMO": "1"}.items():
        monkeypatch.setitem(os.environ, k, v)
    main._hits.clear()
    with TestClient(main.app) as t:
        yield t

"""Runs against a real Postgres, in a separate vigil_test database that is wiped before every test."""
import os
from urllib.parse import urlsplit, urlunsplit

import psycopg
import pytest
from fastapi.testclient import TestClient

from vigil import access, config, db, main

APP, ADMIN = {}, {"X-Admin-Key": "test-admin"}  # APP gets a fresh install token before every test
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
    for k, v in {"DATABASE_URL": url, "GEMINI_API_KEY": "test-gemini", "VIGIL_ADMIN_KEY": "test-admin", "IDENTITY_KEY": "MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=", "VIGIL_SEED_DEMO": "1"}.items():
        monkeypatch.setitem(os.environ, k, v)
    access.hits.clear()
    with TestClient(main.app) as t:
        APP["Authorization"] = "Bearer " + t.post("/v1/installs").json()["token"]
        yield t

#!/usr/bin/env python3
"""Fails if an APK contains a credential: any value from our own secret files, or anything shaped like a Google or GitHub key."""
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FILES = ("local.properties", "keystore.properties", "backend/.env", "backend/.env.production")
SHAPES = re.compile(rb"AIza[0-9A-Za-z_-]{35}|AQ\.[0-9A-Za-z_-]{30,}|gh[pousr]_[0-9A-Za-z]{36}|rnd_[0-9A-Za-z]{20,}|gsk_[0-9A-Za-z]{40,}|-----BEGIN [A-Z ]*PRIVATE KEY")

secrets = {}
for name in FILES:
    path = ROOT / name
    for line in path.read_text().splitlines() if path.exists() else ():
        key, _, value = line.partition("=")
        if re.search(r"KEY$|password|DATABASE_URL|SERVICE_ACCOUNT", key) and len(value.strip()) >= 8:
            secrets[f"{key} ({name})"] = value.strip()
            if key == "DATABASE_URL" and (m := re.search(r"://[^:]+:([^@]{8,})@", value)):
                secrets[f"database password ({name})"] = m[1]

# A password that is also printed in our public files can't be told apart from ordinary text, and is far too easy to guess.
public = (ROOT / "README.md").read_text()
for what in [w for w, value in secrets.items() if value in public]:
    print(f"! Not checked: {what} is the same as text in the public README. Change it.", file=sys.stderr)
    del secrets[what]

found = []
with zipfile.ZipFile(sys.argv[1]) as apk:
    for entry in apk.namelist():
        data = apk.read(entry)
        for what, value in secrets.items():
            if value.encode() in data or value.encode("utf-16-le") in data:
                found.append(f"{what} in {entry}")
        found += [f"something like a key in {entry}: {m[:8].decode()}…" for m in SHAPES.findall(data)]

if found:
    sys.exit("✗ Secrets in the APK:\n  " + "\n  ".join(found))
print(f"✓ No secrets in {sys.argv[1]} (looked for {len(secrets)} known values and common key formats)")

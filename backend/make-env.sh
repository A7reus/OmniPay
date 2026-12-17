#!/usr/bin/env bash
# Creates .env with a random admin key. Never overwrites an existing one.
set -euo pipefail
cd "$(dirname "$0")"
[ -e .env ] && { echo ".env already exists"; exit 0; }
key() { python3 -c 'import secrets; print(secrets.token_urlsafe(24))'; }
sed -e "s/^VIGIL_ADMIN_KEY=.*/VIGIL_ADMIN_KEY=$(key)/" .env.example > .env
chmod 600 .env
echo "Created backend/.env. Add your GEMINI_API_KEY to it for the voice assistant."

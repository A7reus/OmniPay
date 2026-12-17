"""Settings from the environment (or backend/.env) and thresholds.yaml."""
import os
from pathlib import Path

import yaml
from dotenv import load_dotenv

ROOT = Path(__file__).resolve().parent.parent
ARTIFACTS = ROOT / "artifacts"
load_dotenv(ROOT / ".env")

RULES = yaml.safe_load((ROOT / "thresholds.yaml").read_text())


def require(name: str) -> str:
    value = os.getenv(name, "").strip()
    if not value:
        raise RuntimeError(f"{name} is not set. Run ./make-env.sh, or see .env.example.")
    return value

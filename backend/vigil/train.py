"""Trains the behaviour model on synthetic data: python -m vigil.train

Time-ordered split: 60% train, 20% to pick the cut-offs, 20% only for the reported numbers.
"""
from __future__ import annotations

import json

import joblib
import numpy as np
from sklearn.ensemble import HistGradientBoostingClassifier
from sklearn.metrics import average_precision_score, roc_auc_score

from vigil.config import ARTIFACTS, RULES
from vigil.features import COLUMNS
from vigil.synth import dataset


def matrix(rows) -> np.ndarray:
    return np.array([[r[c] for c in COLUMNS] for r in rows], dtype=float)


def at(scores, y, cut) -> dict:
    flagged = scores >= cut
    return {
        "fraud_caught": round(float(flagged[y == 1].mean()), 3),
        "false_alarm_rate": round(float(flagged[y == 0].mean()), 4),
        "warnings_that_are_fraud": round(float(y[flagged].mean()), 3) if flagged.any() else None,
    }


def main() -> dict:
    rows, labels, warm = dataset()
    keep = np.array(warm)
    X, y = matrix(rows)[keep], np.array(labels)[keep]
    a, b = int(len(y) * 0.6), int(len(y) * 0.8)
    model = HistGradientBoostingClassifier(max_iter=250, max_depth=5, learning_rate=0.06, l2_regularization=1.0, random_state=0)
    model.fit(X[:a], y[:a])

    val = model.predict_proba(X[a:b])[:, 1]
    normal = val[y[a:b] == 0]
    cuts = {level: float(np.quantile(normal, 1 - RULES["model"][f"{level}_false_alarm_rate"])) for level in ("caution", "danger")}
    test, yt = model.predict_proba(X[b:])[:, 1], y[b:]
    metrics = {
        "data": "synthetic", "rows": int(len(y)), "test_rows": int(len(yt)), "test_fraud_rate": round(float(yt.mean()), 4),
        "auc": round(float(roc_auc_score(yt, test)), 4), "average_precision": round(float(average_precision_score(yt, test)), 4),
        "caution": at(test, yt, cuts["caution"]), "danger": at(test, yt, cuts["danger"]),
        "baseline_amount_over_5x_average": at(X[b:, COLUMNS.index("amount_vs_avg")], yt, 5.0),
    }
    ARTIFACTS.mkdir(exist_ok=True)
    joblib.dump({"model": model, "columns": COLUMNS, "cuts": cuts}, ARTIFACTS / "model.joblib")
    (ARTIFACTS / "metrics.json").write_text(json.dumps(metrics, indent=2))
    print(json.dumps({**metrics, "cuts": cuts}, indent=2))
    return metrics


if __name__ == "__main__":
    main()

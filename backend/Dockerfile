FROM python:3.14-slim
WORKDIR /app
# OpenMP, needed by scikit-learn's gradient boosting
RUN apt-get update && apt-get install -y --no-install-recommends libgomp1 && rm -rf /var/lib/apt/lists/*
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY thresholds.yaml .
COPY vigil vigil
# The training data is synthetic and seeded, so the image builds its own model. One CPU: the build machine
# reports none, and joblib's worker pool then hangs.
RUN LOKY_MAX_CPU_COUNT=1 OMP_NUM_THREADS=1 python -m vigil.train
RUN useradd --system vigil
USER vigil
EXPOSE 8000
# Render's proxy is the only thing in front, so its X-Forwarded-Proto can be trusted: links the server gives AI apps then say https.
CMD ["sh", "-c", "exec uvicorn vigil.main:app --host 0.0.0.0 --port ${PORT:-8000} --proxy-headers --forwarded-allow-ips='*'"]

FROM python:3.12-slim

WORKDIR /app

# Only the zero-dependency relay script is needed.
COPY tools/bolna_live_relay.py ./tools/bolna_live_relay.py

ENV PYTHONUNBUFFERED=1

# Cloud Run injects $PORT (default 8080).
CMD ["sh", "-c", "python3 tools/bolna_live_relay.py --host 0.0.0.0 --port ${PORT:-8080}"]

# DisasterNet Optional Internet Gateway

The Android app is 100% offline-first and does **not** require this backend. Run this service only when deploying an optional opt-in gateway for delayed synchronization over HTTPS/TLS.

## Endpoints (Blueprint Section 12)
- `POST /v1/messages` — Accepts signed public `SOS`/`RESOURCE`/`ACK` or end-to-end encrypted `CHAT`/`CHECKIN` envelopes (enforces 8 KiB cap, expiry, and rejects unencrypted private chat).
- `GET /v1/inbox?cursor=...` — Returns unexpired envelopes after the numeric sequence cursor.
- `POST /v1/receipts` — Idempotently stores end-to-end delivery receipts.
- `GET /v1/resources` — Returns active, unexpired resource reports (supports `?approved_only=true`).

## Running Locally
```bash
cd backend
export DISASTERNET_GATEWAY_TOKEN="replace-with-strong-secret"
uv run uvicorn main:app --host 0.0.0.0 --port 8080
```

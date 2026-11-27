from __future__ import annotations

import os
import time
from collections import defaultdict, deque
from typing import Deque, Dict

from fastapi import Depends, FastAPI, Header, HTTPException, Request, status

from models import (
    MAX_PACKET_BYTES,
    MAX_TTL_MS,
    InboxResponse,
    MessageEnvelopeIn,
    MessageKind,
    ReceiptIn,
    ResourcesResponse,
)
from storage import GatewayStorage


app = FastAPI(
    title="DisasterNet Optional Gateway",
    version="1.0.0",
    description="Optional opt-in delay-tolerant sync gateway. Offline P2P mesh operates independently.",
)

storage = GatewayStorage()
_rate_buckets: Dict[str, Deque[float]] = defaultdict(deque)
RATE_LIMIT_PER_MIN = 120


def verify_bearer_token(authorization: str | None = Header(default=None)) -> None:
    expected = os.environ.get("DISASTERNET_GATEWAY_TOKEN", "").strip()
    if not expected:
        return
    if not authorization or authorization != f"Bearer {expected}":
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid token")


def enforce_rate_limit(request: Request) -> None:
    client_ip = request.client.host if request.client else "unknown"
    now = time.time()
    bucket = _rate_buckets[client_ip]
    while bucket and bucket[0] < now - 60.0:
        bucket.popleft()
    if len(bucket) >= RATE_LIMIT_PER_MIN:
        raise HTTPException(status_code=status.HTTP_429_TOO_MANY_REQUESTS, detail="Rate limited")
    bucket.append(now)


@app.post("/v1/messages", dependencies=[Depends(verify_bearer_token), Depends(enforce_rate_limit)])
def submit_message(envelope: MessageEnvelopeIn) -> dict:
    raw_bytes = len(envelope.model_dump_json().encode("utf-8"))
    if raw_bytes > MAX_PACKET_BYTES:
        raise HTTPException(status_code=413, detail="Envelope exceeds 8 KiB limit")
    if envelope.version != 1:
        raise HTTPException(status_code=400, detail="Unsupported protocol version")
    now_ms = int(time.time() * 1000)
    if envelope.expiresAt <= now_ms:
        raise HTTPException(status_code=400, detail="Envelope already expired")
    if envelope.expiresAt - envelope.createdAt > MAX_TTL_MS:
        raise HTTPException(status_code=400, detail="Envelope TTL exceeds maximum")
    if envelope.recipientId != "BROADCAST" and envelope.kind in (MessageKind.CHAT, MessageKind.CHECKIN):
        if not envelope.encrypted:
            raise HTTPException(
                status_code=400,
                detail="Private CHAT/CHECKIN envelopes must be end-to-end encrypted",
            )
    inserted = storage.store_message_idempotent(envelope)
    return {"accepted": True, "duplicate": not inserted, "id": envelope.id}


@app.get("/v1/inbox", response_model=InboxResponse, dependencies=[Depends(verify_bearer_token), Depends(enforce_rate_limit)])
def get_inbox(cursor: str = "0") -> InboxResponse:
    messages, next_cursor = storage.fetch_inbox(cursor)
    return InboxResponse(messages=messages, nextCursor=next_cursor)


@app.post("/v1/receipts", dependencies=[Depends(verify_bearer_token), Depends(enforce_rate_limit)])
def submit_receipt(receipt: ReceiptIn) -> dict:
    inserted = storage.store_receipt_idempotent(receipt)
    return {"accepted": True, "duplicate": not inserted, "receiptId": receipt.receiptId}


@app.get("/v1/resources", response_model=ResourcesResponse, dependencies=[Depends(verify_bearer_token), Depends(enforce_rate_limit)])
def get_resources(approved_only: bool = False) -> ResourcesResponse:
    resources = storage.fetch_resources(approved_only=approved_only)
    return ResourcesResponse(resources=resources)

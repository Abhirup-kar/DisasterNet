from __future__ import annotations

import os
import tempfile
import time

from fastapi.testclient import TestClient

from main import app, storage


def test_gateway_roundtrip(tmp_path) -> None:
    db_file = os.path.join(tmp_path, "test_gateway.db")
    storage.db_path = db_file
    storage._init_schema()

    client = TestClient(app)
    now_ms = int(time.time() * 1000)

    # Reject unencrypted private chat
    bad_private = {
        "version": 1,
        "id": "msg-bad",
        "senderId": "sender-1",
        "senderSigningKey": "key-1",
        "recipientId": "peer-2",
        "kind": "CHAT",
        "createdAt": now_ms,
        "expiresAt": now_ms + 3600_000,
        "priority": 10,
        "body": "plaintext-leak",
        "encrypted": False,
        "signature": "sig",
        "hopsRemaining": 5,
    }
    assert client.post("/v1/messages", json=bad_private).status_code == 400

    # Accept SOS broadcast idempotently
    sos = {
        "version": 1,
        "id": "sos-1",
        "senderId": "sender-1",
        "senderSigningKey": "key-1",
        "recipientId": "BROADCAST",
        "kind": "SOS",
        "createdAt": now_ms,
        "expiresAt": now_ms + 3600_000,
        "priority": 100,
        "body": "{\"category\":\"MEDICAL\"}",
        "encrypted": False,
        "signature": "sig",
        "hopsRemaining": 5,
    }
    r1 = client.post("/v1/messages", json=sos)
    assert r1.status_code == 200 and r1.json()["duplicate"] is False
    r2 = client.post("/v1/messages", json=sos)
    assert r2.status_code == 200 and r2.json()["duplicate"] is True

    inbox = client.get("/v1/inbox?cursor=0")
    assert inbox.status_code == 200
    assert len(inbox.json()["messages"]) == 1

    rcpt = {
        "receiptId": "rcpt-1",
        "targetMessageId": "sos-1",
        "recipientId": "peer-2",
        "signature": "sig-r",
        "timestamp": now_ms,
    }
    assert client.post("/v1/receipts", json=rcpt).json()["duplicate"] is False
    assert client.post("/v1/receipts", json=rcpt).json()["duplicate"] is True

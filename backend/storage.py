from __future__ import annotations

import json
import os
import sqlite3
import time
from typing import List, Tuple

from models import MessageEnvelopeIn, ReceiptIn


class GatewayStorage:
    """Idempotent persistence layer (SQLite default; PostgreSQL compatible via DATABASE_URL)."""

    def __init__(self, db_path: str | None = None) -> None:
        self.database_url = os.environ.get("DATABASE_URL", "")
        self.db_path = db_path or os.environ.get("DISASTERNET_DB_PATH", "disasternet_gateway.db")
        self._init_schema()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path, check_same_thread=False)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_schema(self) -> None:
        with self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS gateway_messages (
                    seq INTEGER PRIMARY KEY AUTOINCREMENT,
                    id TEXT UNIQUE NOT NULL,
                    kind TEXT NOT NULL,
                    recipient_id TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    approved_resource INTEGER NOT NULL DEFAULT 0,
                    envelope_json TEXT NOT NULL,
                    created_at_server INTEGER NOT NULL
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS gateway_receipts (
                    receipt_id TEXT UNIQUE NOT NULL,
                    target_message_id TEXT NOT NULL,
                    recipient_id TEXT NOT NULL,
                    signature TEXT NOT NULL,
                    timestamp INTEGER NOT NULL
                )
                """
            )
            conn.commit()

    def store_message_idempotent(self, env: MessageEnvelopeIn) -> bool:
        now_ms = int(time.time() * 1000)
        envelope_json = env.model_dump_json()
        with self._connect() as conn:
            cur = conn.execute(
                """
                INSERT OR IGNORE INTO gateway_messages
                    (id, kind, recipient_id, expires_at, approved_resource, envelope_json, created_at_server)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    env.id,
                    env.kind.value,
                    env.recipientId,
                    env.expiresAt,
                    0,
                    envelope_json,
                    now_ms,
                ),
            )
            conn.commit()
            return cur.rowcount > 0

    def fetch_inbox(self, cursor: str, limit: int = 100) -> Tuple[List[MessageEnvelopeIn], str]:
        now_ms = int(time.time() * 1000)
        since_seq = int(cursor) if cursor.isdigit() else 0
        with self._connect() as conn:
            conn.execute("DELETE FROM gateway_messages WHERE expires_at <= ?", (now_ms,))
            conn.commit()
            rows = conn.execute(
                """
                SELECT seq, envelope_json FROM gateway_messages
                WHERE seq > ? AND expires_at > ?
                ORDER BY seq ASC LIMIT ?
                """,
                (since_seq, now_ms, limit),
            ).fetchall()
        messages = [MessageEnvelopeIn.model_validate_json(r["envelope_json"]) for r in rows]
        next_cursor = str(rows[-1]["seq"]) if rows else str(since_seq)
        return messages, next_cursor

    def store_receipt_idempotent(self, receipt: ReceiptIn) -> bool:
        with self._connect() as conn:
            cur = conn.execute(
                """
                INSERT OR IGNORE INTO gateway_receipts
                    (receipt_id, target_message_id, recipient_id, signature, timestamp)
                VALUES (?, ?, ?, ?, ?)
                """,
                (
                    receipt.receiptId,
                    receipt.targetMessageId,
                    receipt.recipientId,
                    receipt.signature,
                    receipt.timestamp,
                ),
            )
            conn.commit()
            return cur.rowcount > 0

    def fetch_resources(self, approved_only: bool = False) -> List[MessageEnvelopeIn]:
        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            query = (
                "SELECT envelope_json FROM gateway_messages "
                "WHERE kind = 'RESOURCE' AND expires_at > ? "
                + ("AND approved_resource = 1 " if approved_only else "")
                + "ORDER BY seq DESC LIMIT 200"
            )
            rows = conn.execute(query, (now_ms,)).fetchall()
        return [MessageEnvelopeIn.model_validate_json(r["envelope_json"]) for r in rows]

    def prune_expired(self) -> int:
        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            cur = conn.execute("DELETE FROM gateway_messages WHERE expires_at <= ?", (now_ms,))
            conn.commit()
            return cur.rowcount

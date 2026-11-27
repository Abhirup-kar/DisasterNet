from __future__ import annotations

from enum import Enum
from typing import List, Optional
from pydantic import BaseModel, Field


MAX_PACKET_BYTES = 8192
MAX_TTL_MS = 7 * 24 * 60 * 60 * 1000


class MessageKind(str, Enum):
    CHAT = "CHAT"
    SOS = "SOS"
    CHECKIN = "CHECKIN"
    RESOURCE = "RESOURCE"
    ACK = "ACK"


class MessageEnvelopeIn(BaseModel):
    version: int = 1
    id: str = Field(min_length=1, max_length=128)
    senderId: str = Field(min_length=1, max_length=128)
    senderSigningKey: str = Field(min_length=1, max_length=512)
    recipientId: str = Field(min_length=1, max_length=128)
    kind: MessageKind
    createdAt: int = Field(gt=0)
    expiresAt: int = Field(gt=0)
    priority: int = 0
    body: str = Field(max_length=MAX_PACKET_BYTES)
    encrypted: bool = False
    signature: str = Field(min_length=1, max_length=512)
    hopsRemaining: int = Field(ge=0, le=7, default=5)


class ReceiptIn(BaseModel):
    receiptId: str = Field(min_length=1, max_length=128)
    targetMessageId: str = Field(min_length=1, max_length=128)
    recipientId: str = Field(min_length=1, max_length=128)
    signature: str = Field(min_length=1, max_length=512)
    timestamp: int = Field(gt=0)


class InboxResponse(BaseModel):
    messages: List[MessageEnvelopeIn]
    nextCursor: str


class ResourcesResponse(BaseModel):
    resources: List[MessageEnvelopeIn]
    moderationNote: str = "Separate public resource moderation; private E2EE traffic is opaque."

"""
Pydantic schemas for the DocAssist RAG service.

These models define the API contract between the Java platform
(integration layer) and this Python service.
"""

from __future__ import annotations

from typing import Optional
from pydantic import BaseModel, Field


# ---------------------------------------------------------------------------
# Ingestion
# ---------------------------------------------------------------------------

class IngestRequest(BaseModel):
    """Payload sent by the Java platform when a document is created/updated."""
    document_id: str
    title: str
    category: str
    content: str = Field(description="Plain-text content extracted from the XML document")
    xml_content: Optional[str] = Field(default=None, description="Raw XML for reference")


class IngestResponse(BaseModel):
    success: bool
    document_id: str
    chunks_created: int
    message: str


# ---------------------------------------------------------------------------
# Query
# ---------------------------------------------------------------------------

class QueryRequest(BaseModel):
    """Question posed by the end user, forwarded by the Java platform."""
    question: str
    top_k: int = Field(default=3, ge=1, le=10)
    category: Optional[str] = Field(default=None)


class SourceChunk(BaseModel):
    document_id: str
    document_title: str
    chunk_text: str
    score: float


class QueryResponse(BaseModel):
    answer: str
    sources: list[SourceChunk]
    confidence: float
    model_used: str


# ---------------------------------------------------------------------------
# Health
# ---------------------------------------------------------------------------

class HealthResponse(BaseModel):
    status: str
    indexed_documents: int
    total_chunks: int
    llm_backend: str

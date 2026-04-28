"""
DocAssist RAG Service
FastAPI application exposing the Retrieval-Augmented Generation pipeline.

Endpoints:
  POST /api/rag/ingest         — ingest a document into the vector index
  POST /api/rag/query          — answer a question using the indexed docs
  DELETE /api/rag/index/{id}   — remove a document from the index
  GET  /health                 — health + stats probe
"""

import logging
import os
from contextlib import asynccontextmanager

from fastapi import FastAPI, HTTPException, Security, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.security.api_key import APIKeyHeader

from models.schemas import (
    HealthResponse,
    IngestRequest,
    IngestResponse,
    QueryRequest,
    QueryResponse,
    SourceChunk,
)
from services.ingestion import chunk_document
from services.llm_service import generate_answer
from services.retrieval import vector_index

# ---------------------------------------------------------------------------
# Logging
# ---------------------------------------------------------------------------
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s  %(levelname)-8s  %(name)s  %(message)s",
    datefmt="%H:%M:%S",
)
logger = logging.getLogger("docassist.rag")


# ---------------------------------------------------------------------------
# Security — simple API-key check matching the Java platform
# ---------------------------------------------------------------------------
API_KEY        = os.getenv("RAG_API_KEY", "internal-key")
api_key_header = APIKeyHeader(name="X-API-Key", auto_error=False)


def verify_api_key(key: str = Security(api_key_header)) -> str:
    if key != API_KEY:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing API key"
        )
    return key


# ---------------------------------------------------------------------------
# App lifecycle
# ---------------------------------------------------------------------------
@asynccontextmanager
async def lifespan(app: FastAPI):
    logger.info("DocAssist RAG Service starting up")
    logger.info("LLM backend: %s", os.getenv("LLM_BACKEND", "template"))
    yield
    logger.info("DocAssist RAG Service shutting down")


app = FastAPI(
    title="DocAssist RAG Service",
    description=(
        "Python-based Retrieval-Augmented Generation service for the "
        "DocAssist documentation platform."
    ),
    version="1.0.0",
    lifespan=lifespan,
    docs_url="/docs",
    redoc_url="/redoc",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:8080"],
    allow_methods=["*"],
    allow_headers=["*"],
)


# ---------------------------------------------------------------------------
# Health
# ---------------------------------------------------------------------------
@app.get("/health", response_model=HealthResponse, tags=["Ops"])
async def health():
    stats = vector_index.stats()
    return HealthResponse(
        status="ok",
        indexed_documents=stats["indexed_documents"],
        total_chunks=stats["total_chunks"],
        llm_backend=os.getenv("LLM_BACKEND", "template"),
    )


# ---------------------------------------------------------------------------
# Ingestion
# ---------------------------------------------------------------------------
@app.post(
    "/api/rag/ingest",
    response_model=IngestResponse,
    status_code=status.HTTP_200_OK,
    tags=["RAG"],
    dependencies=[Security(verify_api_key)],
)
async def ingest(request: IngestRequest):
    """
    Receives a document from the Java platform, chunks it, and adds
    the chunks to the in-memory TF-IDF index.
    """
    logger.info("Ingesting document id=%s title='%s'", request.document_id, request.title)

    chunks = chunk_document(
        document_id=request.document_id,
        title=request.title,
        category=request.category,
        content=request.content,
    )

    if not chunks:
        return IngestResponse(
            success=False,
            document_id=request.document_id,
            chunks_created=0,
            message="No content could be extracted from the document."
        )

    vector_index.add_chunks(chunks)

    return IngestResponse(
        success=True,
        document_id=request.document_id,
        chunks_created=len(chunks),
        message=f"Indexed {len(chunks)} chunk(s) successfully."
    )


# ---------------------------------------------------------------------------
# Query
# ---------------------------------------------------------------------------
@app.post(
    "/api/rag/query",
    response_model=QueryResponse,
    tags=["RAG"],
    dependencies=[Security(verify_api_key)],
)
async def query(request: QueryRequest):
    """
    Retrieves relevant documentation chunks for the question, then
    generates a grounded answer using the configured LLM backend.

    Pipeline:
      1. Retrieve top-k chunks via cosine similarity (TF-IDF)
      2. Pass chunks + question to the LLM service
      3. Return structured response with answer and source citations
    """
    logger.info("RAG query: '%s' (top_k=%d)", request.question, request.top_k)

    # Step 1: Retrieve
    results = vector_index.search(
        query=request.question,
        top_k=request.top_k,
        category=request.category or None,
    )

    # Step 2: Generate
    answer, model_used = generate_answer(request.question, results)

    # Step 3: Build response
    sources = [
        SourceChunk(
            document_id=r.chunk.document_id,
            document_title=r.chunk.document_title,
            chunk_text=r.chunk.text,
            score=round(r.score, 4),
        )
        for r in results
    ]

    confidence = max((r.score for r in results), default=0.0)

    return QueryResponse(
        answer=answer,
        sources=sources,
        confidence=round(confidence, 4),
        model_used=model_used,
    )


# ---------------------------------------------------------------------------
# Delete from index
# ---------------------------------------------------------------------------
@app.delete(
    "/api/rag/index/{document_id}",
    status_code=status.HTTP_204_NO_CONTENT,
    tags=["RAG"],
    dependencies=[Security(verify_api_key)],
)
async def delete_from_index(document_id: str):
    """Removes all chunks belonging to `document_id` from the index."""
    removed = vector_index.remove_document(document_id)
    logger.info("Removed document id=%s from index: %s", document_id, removed)
    # Returns 204 whether or not the document existed


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------
if __name__ == "__main__":
    import uvicorn
    uvicorn.run(
        "main:app",
        host="0.0.0.0",
        port=int(os.getenv("PORT", "8000")),
        reload=os.getenv("DEV", "false").lower() == "true",
        log_level="info",
    )

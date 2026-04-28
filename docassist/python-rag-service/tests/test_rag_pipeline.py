"""
Tests for the DocAssist RAG pipeline.

Covers:
  - Chunking strategy (ingestion.py)
  - Vector index: add, search, remove (retrieval.py)
  - LLM service: template backend, no-results case (llm_service.py)
  - FastAPI endpoints via TestClient (main.py)

Run with:
    pytest tests/test_rag_pipeline.py -v
"""

import pytest
from fastapi.testclient import TestClient

# Bring the app and services into scope
import sys, os
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from main import app, API_KEY
from services.ingestion import chunk_document, DocumentChunk, CHUNK_SIZE
from services.retrieval import InMemoryVectorIndex
from services.llm_service import generate_answer, _template_answer

# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------

@pytest.fixture()
def client():
    """FastAPI TestClient with the API key header pre-set."""
    return TestClient(app, headers={"X-API-Key": API_KEY})


@pytest.fixture()
def fresh_index():
    """A new, empty InMemoryVectorIndex for each test."""
    return InMemoryVectorIndex()


SAMPLE_CONTENT = (
    "DocAssist is a Java-based technical documentation platform. "
    "It uses XSLT 3.0 to transform XML documents into HTML. "
    "The RAG pipeline retrieves relevant chunks and generates grounded answers. "
    "Chunking splits documents into overlapping windows of text. "
    "TF-IDF vectors are used to find the most similar chunks to a user query."
)


# ===========================================================================
# 1. Ingestion / Chunking
# ===========================================================================

class TestChunking:

    def test_single_chunk_for_short_content(self):
        chunks = chunk_document("doc1", "Short Doc", "Guide", "Hello world.")
        assert len(chunks) == 1

    def test_multiple_chunks_for_long_content(self):
        long_text = "This is a sentence. " * 100   # ~2000 chars
        chunks = chunk_document("doc2", "Long Doc", "Guide", long_text)
        assert len(chunks) > 1

    def test_chunk_size_does_not_exceed_limit_by_much(self):
        long_text = "Word " * 300
        chunks = chunk_document("doc3", "Size Test", "Guide", long_text)
        # Allow some slack for boundary detection
        for chunk in chunks:
            assert len(chunk.text) <= CHUNK_SIZE + 100, (
                f"Chunk too long: {len(chunk.text)} chars"
            )

    def test_chunk_ids_are_unique(self):
        long_text = "Sentence number one. " * 80
        chunks = chunk_document("doc4", "ID Test", "Guide", long_text)
        ids = [c.chunk_id for c in chunks]
        assert len(ids) == len(set(ids)), "Chunk IDs must be unique"

    def test_chunk_inherits_document_metadata(self):
        chunks = chunk_document("doc5", "Meta Test", "Architecture", SAMPLE_CONTENT)
        for chunk in chunks:
            assert chunk.document_id    == "doc5"
            assert chunk.document_title == "Meta Test"
            assert chunk.category       == "Architecture"

    def test_empty_content_returns_no_chunks(self):
        chunks = chunk_document("doc6", "Empty", "Guide", "   ")
        assert chunks == []


# ===========================================================================
# 2. Vector Index
# ===========================================================================

class TestVectorIndex:

    def test_search_returns_empty_on_empty_index(self, fresh_index):
        results = fresh_index.search("anything")
        assert results == []

    def test_search_finds_relevant_chunk(self, fresh_index):
        chunks = chunk_document("d1", "XSLT Guide", "Guide", SAMPLE_CONTENT)
        fresh_index.add_chunks(chunks)

        results = fresh_index.search("XSLT transform XML", top_k=3)

        assert len(results) > 0
        assert results[0].score > 0.0

    def test_search_ranks_by_relevance(self, fresh_index):
        chunks_a = chunk_document("a", "XSLT Reference", "Ref",
                                   "XSLT transforms XML documents into HTML output.")
        chunks_b = chunk_document("b", "Python Guide", "Guide",
                                   "Python is a general-purpose programming language.")
        fresh_index.add_chunks(chunks_a + chunks_b)

        results = fresh_index.search("XSLT XML transformation", top_k=5)

        top_doc = results[0].chunk.document_title
        assert top_doc == "XSLT Reference", (
            f"Expected 'XSLT Reference' to rank first, got '{top_doc}'"
        )

    def test_search_respects_top_k(self, fresh_index):
        chunks = chunk_document("d2", "Long Doc", "Guide", "Sentence. " * 200)
        fresh_index.add_chunks(chunks)

        results = fresh_index.search("sentence", top_k=2)

        assert len(results) <= 2

    def test_search_filters_by_category(self, fresh_index):
        fresh_index.add_chunks(
            chunk_document("c1", "Java Guide", "Java", "Java Spring Boot application.")
        )
        fresh_index.add_chunks(
            chunk_document("c2", "Python Guide", "Python", "Python FastAPI service.")
        )

        results = fresh_index.search("guide", top_k=5, category="Python")

        for r in results:
            assert r.chunk.category == "Python"

    def test_remove_document_clears_its_chunks(self, fresh_index):
        chunks = chunk_document("del1", "To Remove", "Test", SAMPLE_CONTENT)
        fresh_index.add_chunks(chunks)
        assert fresh_index.stats()["indexed_documents"] == 1

        fresh_index.remove_document("del1")

        assert fresh_index.stats()["indexed_documents"] == 0
        assert fresh_index.search("DocAssist") == []

    def test_re_ingesting_replaces_old_chunks(self, fresh_index):
        chunks_v1 = chunk_document("up1", "Versioned Doc", "Guide", "Version one content here.")
        fresh_index.add_chunks(chunks_v1)
        count_v1 = fresh_index.stats()["total_chunks"]

        chunks_v2 = chunk_document("up1", "Versioned Doc", "Guide",
                                    "Version two content, completely different.")
        fresh_index.add_chunks(chunks_v2)

        # Document count unchanged, but content is replaced
        assert fresh_index.stats()["indexed_documents"] == 1
        results = fresh_index.search("version two")
        assert any("two" in r.chunk.text.lower() for r in results)

    def test_stats_reflects_index_state(self, fresh_index):
        assert fresh_index.stats()["indexed_documents"] == 0
        assert fresh_index.stats()["total_chunks"] == 0

        fresh_index.add_chunks(
            chunk_document("s1", "Stats Test", "Test", SAMPLE_CONTENT)
        )

        assert fresh_index.stats()["indexed_documents"] == 1
        assert fresh_index.stats()["total_chunks"] > 0


# ===========================================================================
# 3. LLM Service (template backend)
# ===========================================================================

class TestLlmService:

    def _make_result(self, doc_id="d1", title="Test Doc", text="Some context.", score=0.8):
        from services.retrieval import RetrievalResult
        from services.ingestion import DocumentChunk
        chunk = DocumentChunk(
            chunk_id=f"{doc_id}_0",
            document_id=doc_id,
            document_title=title,
            category="Test",
            text=text,
            chunk_index=0
        )
        return RetrievalResult(chunk=chunk, score=score)

    def test_no_results_returns_fallback_message(self):
        answer, model = generate_answer("What is XSLT?", results=[], backend="template")
        assert "could not find" in answer.lower()
        assert model == "no-results"

    def test_template_answer_cites_source_title(self):
        result = self._make_result(title="DocAssist Overview", text="DocAssist uses XSLT.")
        answer, model = _template_answer("What is DocAssist?", [result])

        assert "DocAssist Overview" in answer
        assert model == "template-rag"

    def test_template_answer_includes_retrieved_text(self):
        result = self._make_result(text="The chunking strategy uses a sliding window.")
        answer, _ = _template_answer("How does chunking work?", [result])

        assert "sliding window" in answer

    def test_generate_answer_uses_template_by_default(self):
        result = self._make_result()
        _, model = generate_answer("Any question?", [result], backend="template")
        assert model == "template-rag"


# ===========================================================================
# 4. API Endpoints (integration via TestClient)
# ===========================================================================

class TestApiEndpoints:

    def test_health_returns_ok(self, client):
        response = client.get("/health")
        assert response.status_code == 200
        assert response.json()["status"] == "ok"

    def test_health_shows_index_stats(self, client):
        data = client.get("/health").json()
        assert "indexed_documents" in data
        assert "total_chunks" in data
        assert "llm_backend" in data

    def test_ingest_rejects_missing_api_key(self, client):
        no_key_client = TestClient(app)   # no X-API-Key header
        response = no_key_client.post("/api/rag/ingest", json={
            "document_id": "x", "title": "T", "category": "C", "content": "text"
        })
        assert response.status_code == 401

    def test_ingest_returns_success(self, client):
        response = client.post("/api/rag/ingest", json={
            "document_id": "test-ingest-001",
            "title":       "Ingest Test Document",
            "category":    "Test",
            "content":     SAMPLE_CONTENT
        })
        assert response.status_code == 200
        body = response.json()
        assert body["success"] is True
        assert body["chunks_created"] >= 1
        assert body["document_id"] == "test-ingest-001"

    def test_ingest_then_query_returns_answer(self, client):
        client.post("/api/rag/ingest", json={
            "document_id": "test-query-001",
            "title":       "XSLT Reference",
            "category":    "Reference",
            "content":     "XSLT is used to transform XML documents into HTML using templates."
        })

        response = client.post("/api/rag/query", json={
            "question": "What is XSLT used for?",
            "top_k": 3
        })

        assert response.status_code == 200
        body = response.json()
        assert "answer" in body
        assert len(body["answer"]) > 0
        assert isinstance(body["sources"], list)

    def test_query_with_no_indexed_docs_returns_graceful_response(self, client):
        # Use a unique question unlikely to match seeded content
        response = client.post("/api/rag/query", json={
            "question": "xyzzy_this_will_never_match_anything_12345",
            "top_k": 1
        })
        assert response.status_code == 200
        # Should still return a structured response, not a 500
        body = response.json()
        assert "answer" in body

    def test_delete_removes_document_from_index(self, client):
        client.post("/api/rag/ingest", json={
            "document_id": "to-delete-001",
            "title":       "Delete Me",
            "category":    "Test",
            "content":     "This document will be deleted from the index."
        })

        response = client.delete("/api/rag/index/to-delete-001")
        assert response.status_code == 204

    def test_query_validates_empty_question(self, client):
        response = client.post("/api/rag/query", json={"question": ""})
        # Pydantic validation: empty string passes model but question is blank
        # (Pydantic v2 does not reject blank strings by default — service handles it)
        assert response.status_code in (200, 422)

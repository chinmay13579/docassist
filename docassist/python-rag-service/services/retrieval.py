"""
Vector retrieval service.

Maintains an in-memory TF-IDF index over document chunks and exposes
cosine-similarity retrieval.

Design notes:
  - scikit-learn TfidfVectorizer is used as a lightweight embedding layer.
    In a production system this would be replaced by a proper dense embedding
    model (e.g. sentence-transformers/all-MiniLM-L6-v2) and a vector store
    (e.g. pgvector, Qdrant, or Weaviate).
  - The index is rebuilt from scratch on each ingest call.  For production,
    incremental updates or an ANN index (FAISS/HNSW) would be preferable.
  - Thread safety: Python's GIL protects the dict reads/writes here;
    for true concurrency a lock or async-safe structure would be needed.
"""

import logging
import threading
from dataclasses import dataclass

import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.metrics.pairwise import cosine_similarity

from services.ingestion import DocumentChunk

logger = logging.getLogger(__name__)


@dataclass
class RetrievalResult:
    chunk:    DocumentChunk
    score:    float


class InMemoryVectorIndex:
    """
    Thread-safe in-memory retrieval index backed by TF-IDF vectors.

    Public interface:
      add_chunks(chunks)          — index a list of DocumentChunk objects
      remove_document(doc_id)     — remove all chunks for a document
      search(query, top_k, cat)   — retrieve top-k relevant chunks
      stats()                     — return index statistics
    """

    def __init__(self) -> None:
        self._lock    = threading.RLock()
        self._chunks: dict[str, DocumentChunk] = {}   # chunk_id -> chunk
        self._matrix  = None    # TF-IDF matrix (n_chunks x vocab)
        self._ids:    list[str] = []                  # ordered chunk IDs
        self._vectorizer = TfidfVectorizer(
            analyzer='word',
            ngram_range=(1, 2),
            min_df=1,
            sublinear_tf=True,
            strip_accents='unicode',
            stop_words='english'
        )
        self._fitted = False

    # ------------------------------------------------------------------
    # Ingestion
    # ------------------------------------------------------------------

    def add_chunks(self, chunks: list[DocumentChunk]) -> None:
        """Adds or replaces all chunks for the documents present in `chunks`."""
        if not chunks:
            return

        with self._lock:
            # Remove existing chunks for these documents
            doc_ids = {c.document_id for c in chunks}
            for doc_id in doc_ids:
                self._remove_document_unlocked(doc_id)

            # Add new chunks
            for chunk in chunks:
                self._chunks[chunk.chunk_id] = chunk

            self._rebuild_index()
        logger.info("Index updated: %d total chunks across %d documents",
                    len(self._chunks), len(self._unique_doc_ids()))

    def remove_document(self, document_id: str) -> bool:
        with self._lock:
            removed = self._remove_document_unlocked(document_id)
            if removed:
                self._rebuild_index()
        return removed

    # ------------------------------------------------------------------
    # Retrieval
    # ------------------------------------------------------------------

    def search(self, query: str, top_k: int = 3,
               category: str | None = None) -> list[RetrievalResult]:
        """
        Retrieves the most relevant chunks for `query`.

        Args:
            query:    Natural-language question
            top_k:    Maximum number of results to return
            category: If provided, restrict results to this document category

        Returns:
            List of RetrievalResult sorted by descending relevance score
        """
        with self._lock:
            if not self._fitted or not self._ids:
                logger.warning("Search called on empty index")
                return []

            # Apply category filter
            candidate_ids = self._ids
            if category:
                candidate_ids = [
                    cid for cid in self._ids
                    if self._chunks[cid].category.lower() == category.lower()
                ]
                if not candidate_ids:
                    # Fall back to full index if category yields no results
                    candidate_ids = self._ids

            # Vectorise query and compute similarities
            query_vec = self._vectorizer.transform([query])
            chunk_indices = [self._ids.index(cid) for cid in candidate_ids if cid in self._ids]
            if not chunk_indices:
                return []

            sub_matrix = self._matrix[chunk_indices]
            scores = cosine_similarity(query_vec, sub_matrix).flatten()

            # Rank and return top-k
            ranked = sorted(zip(candidate_ids, scores), key=lambda x: x[1], reverse=True)
            results = []
            for chunk_id, score in ranked[:top_k]:
                if score > 0.0:
                    results.append(RetrievalResult(
                        chunk=self._chunks[chunk_id],
                        score=float(score)
                    ))
            return results

    # ------------------------------------------------------------------
    # Stats
    # ------------------------------------------------------------------

    def stats(self) -> dict:
        with self._lock:
            return {
                "total_chunks":       len(self._chunks),
                "indexed_documents":  len(self._unique_doc_ids()),
                "index_built":        self._fitted
            }

    # ------------------------------------------------------------------
    # Private helpers
    # ------------------------------------------------------------------

    def _rebuild_index(self) -> None:
        """Rebuilds the TF-IDF matrix from the current chunk store."""
        if not self._chunks:
            self._fitted  = False
            self._matrix  = None
            self._ids     = []
            return

        self._ids = list(self._chunks.keys())
        texts     = [self._chunks[cid].text for cid in self._ids]
        self._matrix  = self._vectorizer.fit_transform(texts)
        self._fitted   = True

    def _remove_document_unlocked(self, document_id: str) -> bool:
        keys_to_remove = [
            k for k, v in self._chunks.items()
            if v.document_id == document_id
        ]
        for k in keys_to_remove:
            del self._chunks[k]
        return len(keys_to_remove) > 0

    def _unique_doc_ids(self) -> set[str]:
        return {c.document_id for c in self._chunks.values()}


# Module-level singleton — shared across all request handlers
vector_index = InMemoryVectorIndex()

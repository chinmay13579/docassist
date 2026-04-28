"""
Document ingestion service.

Responsibilities:
  1. Receive plain-text content from the Java platform
  2. Apply a chunking strategy to split it into overlapping windows
  3. Add chunks to the in-memory vector index via the retrieval service

Chunking strategy: fixed-size sliding window with overlap.
  - chunk_size   = 400 tokens (approximate character count)
  - overlap      = 80 characters  (context continuity across chunk boundaries)

In production, a sentence-aware splitter (e.g. spaCy) or a semantic
splitter would be preferred over this character-based approach.
"""

import logging
import re
from dataclasses import dataclass, field

logger = logging.getLogger(__name__)

CHUNK_SIZE = 400
OVERLAP    = 80


@dataclass
class DocumentChunk:
    """A single text chunk with its source metadata."""
    chunk_id:       str
    document_id:    str
    document_title: str
    category:       str
    text:           str
    chunk_index:    int


def chunk_document(document_id: str, title: str, category: str, content: str) -> list[DocumentChunk]:
    """
    Splits document content into overlapping text chunks.

    Args:
        document_id: Unique identifier of the source document
        title:       Human-readable document title
        category:    Document category (used for filtered retrieval)
        content:     Plain-text content

    Returns:
        List of DocumentChunk objects ready for indexing
    """
    normalized = _normalize(content)
    chunks = _split_into_chunks(normalized, CHUNK_SIZE, OVERLAP)

    result = []
    for idx, chunk_text in enumerate(chunks):
        if not chunk_text.strip():
            continue
        chunk = DocumentChunk(
            chunk_id=f"{document_id}_{idx}",
            document_id=document_id,
            document_title=title,
            category=category,
            text=chunk_text,
            chunk_index=idx
        )
        result.append(chunk)

    logger.info(
        "Chunked document id=%s into %d chunk(s) (total chars: %d)",
        document_id, len(result), len(normalized)
    )
    return result


def _normalize(text: str) -> str:
    """Collapses excess whitespace and normalises line endings."""
    text = re.sub(r'\r\n|\r', '\n', text)
    text = re.sub(r'\n{3,}', '\n\n', text)
    text = re.sub(r' {2,}', ' ', text)
    return text.strip()


def _split_into_chunks(text: str, size: int, overlap: int) -> list[str]:
    """
    Splits text into windows of `size` characters with `overlap` stride.

    Attempts to break at sentence or word boundaries when possible.
    """
    if len(text) <= size:
        return [text]

    chunks = []
    start = 0
    while start < len(text):
        end = start + size
        if end < len(text):
            # Try to find a sentence boundary near the end
            boundary = _find_boundary(text, end, lookback=60)
            end = boundary
        chunks.append(text[start:end].strip())
        start = max(start + 1, end - overlap)

    return [c for c in chunks if c]


def _find_boundary(text: str, pos: int, lookback: int = 60) -> int:
    """
    Looks backwards from `pos` for a sentence-ending punctuation
    followed by whitespace. Falls back to the nearest word boundary.
    """
    window = text[max(0, pos - lookback): pos]
    # Find last sentence boundary
    for i in range(len(window) - 1, -1, -1):
        if window[i] in '.!?' and i + 1 < len(window) and window[i + 1] == ' ':
            return pos - len(window) + i + 2
    # Fall back to word boundary
    for i in range(len(window) - 1, -1, -1):
        if window[i] == ' ':
            return pos - len(window) + i + 1
    return pos

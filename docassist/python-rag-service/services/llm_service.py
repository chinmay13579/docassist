"""
LLM service — generates a grounded answer from retrieved context.

Supports three backends (selected via the LLM_BACKEND env variable):
  template  — rule-based, no external API (default, works offline)
  openai    — OpenAI GPT (requires OPENAI_API_KEY)
  anthropic — Anthropic Claude (requires ANTHROPIC_API_KEY)

The template backend is intentionally useful for demo purposes:
it summarises the retrieved passages and clearly attributes each claim
to its source, demonstrating that grounding is happening even without
a real LLM call.
"""

import logging
import os
from typing import Optional

from services.retrieval import RetrievalResult

logger = logging.getLogger(__name__)


def generate_answer(question: str,
                    results: list[RetrievalResult],
                    backend: Optional[str] = None) -> tuple[str, str]:
    """
    Generates an answer to `question` using the retrieved context.

    Args:
        question: The user's natural-language question
        results:  Retrieved source chunks (ranked by relevance)
        backend:  Override the LLM_BACKEND env var

    Returns:
        (answer_text, model_name) tuple
    """
    backend = (backend or os.getenv("LLM_BACKEND", "template")).lower()

    if not results:
        return (
            "I could not find any relevant documentation to answer your question. "
            "Please ensure documents have been uploaded and indexed.",
            "no-results"
        )

    if backend == "openai":
        return _openai_answer(question, results)
    elif backend == "anthropic":
        return _anthropic_answer(question, results)
    else:
        return _template_answer(question, results)


# ---------------------------------------------------------------------------
# Template backend (no external API)
# ---------------------------------------------------------------------------

def _template_answer(question: str, results: list[RetrievalResult]) -> tuple[str, str]:
    """
    Constructs a structured, citation-grounded answer without calling an LLM.
    Demonstrates the retrieval layer is working and the context is well-formed.
    """
    top = results[0]
    intro = (
        f"Based on the documentation, here is what I found regarding "
        f'"{question}":\n\n'
    )

    passages = []
    for i, r in enumerate(results, 1):
        passages.append(
            f"[{i}] From \"{r.chunk.document_title}\" "
            f"(relevance: {r.score:.0%}):\n"
            f"{r.chunk.text.strip()}"
        )

    answer = intro + "\n\n".join(passages)
    answer += (
        "\n\n---\n"
        "Note: This answer was assembled from your documentation library. "
        "To enable natural-language summarisation, set LLM_BACKEND=openai "
        "or LLM_BACKEND=anthropic and provide the corresponding API key."
    )

    return answer, "template-rag"


# ---------------------------------------------------------------------------
# OpenAI backend
# ---------------------------------------------------------------------------

def _openai_answer(question: str, results: list[RetrievalResult]) -> tuple[str, str]:
    try:
        import openai  # type: ignore

        client  = openai.OpenAI(api_key=os.environ["OPENAI_API_KEY"])
        context = _build_context(results)
        prompt  = _build_system_prompt(context)

        response = client.chat.completions.create(
            model="gpt-4o-mini",
            messages=[
                {"role": "system", "content": prompt},
                {"role": "user",   "content": question}
            ],
            temperature=0.2,
            max_tokens=600
        )
        return response.choices[0].message.content, "gpt-4o-mini"

    except ImportError:
        logger.error("openai package not installed. Run: pip install openai")
        return _template_answer(question, results)
    except Exception as e:
        logger.error("OpenAI call failed: %s", e)
        return _template_answer(question, results)


# ---------------------------------------------------------------------------
# Anthropic backend
# ---------------------------------------------------------------------------

def _anthropic_answer(question: str, results: list[RetrievalResult]) -> tuple[str, str]:
    try:
        import anthropic  # type: ignore

        client  = anthropic.Anthropic(api_key=os.environ["ANTHROPIC_API_KEY"])
        context = _build_context(results)
        prompt  = _build_system_prompt(context)

        message = client.messages.create(
            model="claude-haiku-4-5-20251001",
            max_tokens=600,
            system=prompt,
            messages=[{"role": "user", "content": question}]
        )
        return message.content[0].text, "claude-haiku"

    except ImportError:
        logger.error("anthropic package not installed. Run: pip install anthropic")
        return _template_answer(question, results)
    except Exception as e:
        logger.error("Anthropic call failed: %s", e)
        return _template_answer(question, results)


# ---------------------------------------------------------------------------
# Shared helpers
# ---------------------------------------------------------------------------

def _build_context(results: list[RetrievalResult]) -> str:
    parts = []
    for i, r in enumerate(results, 1):
        parts.append(
            f"[Source {i}: {r.chunk.document_title}]\n{r.chunk.text.strip()}"
        )
    return "\n\n".join(parts)


def _build_system_prompt(context: str) -> str:
    return (
        "You are a helpful technical documentation assistant. "
        "Answer the user's question using ONLY the documentation excerpts below. "
        "If the answer is not in the provided context, say so clearly. "
        "Be concise and factual.\n\n"
        "DOCUMENTATION CONTEXT:\n"
        "----------------------\n"
        f"{context}\n"
        "----------------------"
    )

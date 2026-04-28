# DocAssist — arc42 Architecture Documentation

> arc42 template version 8.2
> Generated for the DocAssist prototype (interview reference document)

---

## Table of Contents

1. [Introduction and Goals](#1-introduction-and-goals)
2. [Architecture Constraints](#2-architecture-constraints)
3. [System Scope and Context](#3-system-scope-and-context)
4. [Solution Strategy](#4-solution-strategy)
5. [Building Block View](#5-building-block-view)
6. [Runtime View](#6-runtime-view)
7. [Deployment View](#7-deployment-view)
8. [Cross-cutting Concepts](#8-cross-cutting-concepts)
9. [Architecture Decisions](#9-architecture-decisions)
10. [Quality Requirements](#10-quality-requirements)
11. [Risks and Technical Debt](#11-risks-and-technical-debt)
12. [Glossary](#12-glossary)

---

## 1. Introduction and Goals

### 1.1 Purpose

DocAssist is a Java-based online help and technical documentation platform. It allows technical teams to author, publish, and search documentation written in a structured XML schema. An integrated Retrieval-Augmented Generation (RAG) pipeline enables users to ask natural-language questions and receive answers grounded in the documentation corpus.

### 1.2 Key Quality Goals

| Priority | Goal | Scenario |
|----------|------|----------|
| 1 | Correctness | RAG answers must be attributable to source documents; no hallucinated facts |
| 2 | Availability | The Java platform remains operational even when the Python RAG service is offline |
| 3 | Maintainability | XML/XSLT decouples content authoring from presentation; changing the stylesheet does not require code changes |
| 4 | Extensibility | Swapping the LLM backend (template → OpenAI → Anthropic) requires only a config change, no code changes |
| 5 | Usability | Non-technical authors can create documents through the web UI without writing XML manually |

### 1.3 Stakeholders

| Role | Expectation |
|------|-------------|
| Technical authors | Simple XML schema; WYSIWYG-like HTML preview |
| End users (developers, support engineers) | Fast, accurate answers to technical questions |
| Platform team | Easy deployment via Docker Compose; observable via Spring Actuator |
| Security team | API key authentication between services; no credentials in frontend |

---

## 2. Architecture Constraints

### Technical Constraints

| Constraint | Rationale |
|------------|-----------|
| Java 17+ / Spring Boot 3 | Aligns with the team's existing Java expertise and Eclipse IDE integration |
| Python 3.11+ / FastAPI | RAG/ML ecosystem; scikit-learn and LLM libraries are Python-native |
| XML + XSLT 3.0 (Saxon-HE) | Content-presentation separation; consistent with Eclipse Help's DITA/XML heritage |
| No external database (prototype) | Self-contained demo; in-memory stores for both Java and Python services |
| Docker Compose | Single-command startup for demo environments |

### Organisational Constraints

| Constraint | Rationale |
|------------|-----------|
| Must run offline (no mandatory external API) | Demo/interview setting; template LLM backend used by default |
| LLM backend must be swappable | Business requirement to evaluate multiple AI vendors |

---

## 3. System Scope and Context

### 3.1 Business Context

```
+------------------+       REST/JSON        +------------------------+
|                  | <--------------------> |                        |
|   Web Browser    |       HTML/CSS/JS       |  DocAssist Java        |
|  (End User /     |                        |  Platform              |
|   Tech Author)   |                        |  :8080                 |
+------------------+                        +----------+-------------+
                                                       |
                                                       | HTTP / REST
                                                       | (internal)
                                                       v
                                            +----------+-------------+
                                            |  DocAssist Python      |
                                            |  RAG Service           |
                                            |  :8000                 |
                                            +------------------------+
                                                       |
                                                       | (optional)
                                                       v
                                            +------------------------+
                                            |  External LLM API      |
                                            |  (OpenAI / Anthropic)  |
                                            +------------------------+
```

### 3.2 Technical Context

| Interface | Protocol | Direction | Description |
|-----------|----------|-----------|-------------|
| Browser ↔ Java | HTTP/REST + HTML | Bidirectional | UI assets served statically; API calls via `fetch` |
| Java ↔ Python | HTTP/REST (JSON) | Java initiates | Document ingestion and query forwarding |
| Python ↔ LLM | HTTPS/REST | Python initiates | Optional; falls back to template backend |

### 3.3 External Interfaces

- **OpenAI API** — GPT models for answer generation (optional)
- **Anthropic API** — Claude models for answer generation (optional)

---

## 4. Solution Strategy

### Core Design Decisions

| Decision | Chosen Approach | Alternative Considered |
|----------|-----------------|------------------------|
| Content format | XML + XSLT 3.0 | Markdown, AsciiDoc |
| Java ↔ Python communication | Synchronous HTTP REST | gRPC, message queue |
| Vector retrieval | TF-IDF (scikit-learn) | Dense embeddings (sentence-transformers) |
| Java HTTP client | Spring WebFlux WebClient | RestTemplate, Apache HttpClient |
| LLM integration | Strategy pattern (pluggable backends) | Hard-coded vendor |
| Frontend | Vanilla JS (no framework) | React, Vue |

### Rationale

1. **XML + XSLT** aligns with Eclipse Help's established tooling (DITA, DocBook) and makes the prototype immediately recognisable to the interviewing team.
2. **REST over gRPC** keeps the integration layer simple and observable (curl-testable) without requiring code generation.
3. **TF-IDF** is entirely offline, deterministic, and needs zero model downloads — ideal for a demo that must run anywhere.
4. **WebClient (reactive)** is the Spring Boot 3 idiomatic choice and demonstrates familiarity with modern reactive programming without adding unnecessary complexity.
5. **Vanilla JS** demonstrates raw HTML5/CSS3/JS skill as specified in the job description.

---

## 5. Building Block View

### 5.1 Level 1 — System Context

Two deployable units:

```
docassist/
├── java-platform/        Spring Boot application (port 8080)
└── python-rag-service/   FastAPI application (port 8000)
```

### 5.2 Level 2 — Java Platform

```
com.docassist
├── DocAssistApplication          Entry point
├── controller/
│   ├── DocumentController        REST endpoints for document CRUD + XSLT render
│   └── RagController             RAG query gateway + health probe
├── service/
│   ├── DocumentService           Document lifecycle, XSLT transformation, in-memory store
│   └── RagIntegrationService     HTTP client to Python RAG service
├── model/
│   ├── Document                  Domain entity
│   ├── RagQuery                  Inbound query DTO
│   ├── RagResponse               Outbound response DTO (with source citations)
│   └── ApiError                  Standardised error response
└── config/
    ├── WebConfig                 WebClient bean, CORS, static resources
    └── GlobalExceptionHandler    Maps domain exceptions to HTTP responses
```

**Key interactions within the Java platform:**

```
DocumentController
  └─uses─> DocumentService       (CRUD, XSLT)
  └─uses─> RagIntegrationService (ingest on save)

RagController
  └─uses─> RagIntegrationService (query forwarding)

DocumentService
  └─uses─> Saxon Transformer     (XSLT 3.0)
```

### 5.3 Level 2 — Python RAG Service

```
python-rag-service/
├── main.py               FastAPI app, API key security, route definitions
├── models/
│   └── schemas.py        Pydantic models (IngestRequest, QueryRequest, ...)
└── services/
    ├── ingestion.py      Chunking strategy (sliding window with overlap)
    ├── retrieval.py      InMemoryVectorIndex (TF-IDF + cosine similarity)
    └── llm_service.py    Pluggable LLM backends (template / OpenAI / Anthropic)
```

**RAG pipeline flow:**

```
ingest()
  ingestion.chunk_document()
    └─> DocumentChunk[]
  retrieval.vector_index.add_chunks()
    └─> TF-IDF rebuild

query()
  retrieval.vector_index.search()
    └─> RetrievalResult[]  (cosine similarity ranked)
  llm_service.generate_answer()
    └─> (answer_text, model_name)
  QueryResponse
```

---

## 6. Runtime View

### 6.1 UC-1: User opens documentation portal

```
Browser → GET / → Java (static: index.html)
Browser → GET /api/documents → Java DocumentController.list()
                                └─> DocumentService.findAll()
                                    └─> in-memory store → []Document
Browser ← 200 JSON []Document
JS renders document grid
```

### 6.2 UC-2: User views a document (XSLT rendering)

```
Browser → GET /api/documents/{id}/html
         → DocumentController.getHtml()
           └─> DocumentService.transformToHtml()
               ├─> ClassPathResource("xslt/doc-transform.xslt")
               ├─> Saxon Transformer.transform(xml, xslt)
               └─> HTML fragment
Browser ← 200 text/html (rendered article)
JS injects HTML into #docContent
```

### 6.3 UC-3: User asks a question (full RAG pipeline)

```
Browser  →  POST /api/rag/query {question, topK, category}
         →  Java RagController.query()
            └─> RagIntegrationService.query()
                └─> WebClient POST http://python:8000/api/rag/query
                    {question, top_k, category}
                    + header X-API-Key: ***

                    Python main.py  query()
                    ├─> vector_index.search(question, top_k)
                    │   ├─> TfidfVectorizer.transform(question)
                    │   └─> cosine_similarity → top-k RetrievalResults
                    └─> llm_service.generate_answer(question, results)
                        └─> template/openai/anthropic
                            └─> answer string

                    ← 200 JSON QueryResponse

         ←  200 JSON RagResponse (answer + sources)
Browser ← renders answer + source citations
```

### 6.4 UC-4: New document ingested with auto-indexing

```
Browser → POST /api/documents {title, category, xmlContent, ...}
        → DocumentController.create()
          ├─> DocumentService.save() → id assigned
          └─> RagIntegrationService.ingestDocument()
              ├─> extractTextFromXml(xmlContent)
              └─> WebClient POST /api/rag/ingest
                  Python: chunk_document() → add_chunks()
                  ← {success:true, chunks_created: N}
          DocumentService.markRagIndexed(id)
        ← 201 JSON Document (ragIndexed: true)
```

---

## 7. Deployment View

### 7.1 Docker Compose (single-host)

```yaml
services:
  java-platform:     # Spring Boot JAR, port 8080
  python-rag-service: # Uvicorn/FastAPI, port 8000

Networks:
  docassist-net (bridge) — services communicate by service name
```

```
Host machine
└── Docker Engine
    ├── java-platform   (0.0.0.0:8080 → container:8080)
    │     env: RAG_SERVICE_URL=http://python-rag-service:8000
    └── python-rag-service   (not exposed externally)
          env: RAG_API_KEY, LLM_BACKEND, OPENAI_API_KEY (optional)
```

### 7.2 Production deployment considerations

| Concern | Recommendation |
|---------|----------------|
| Vector index persistence | Replace InMemoryVectorIndex with pgvector or Qdrant |
| Document persistence | Replace HashMap with PostgreSQL via Spring Data JPA |
| Auth | Replace API key with JWT / OAuth 2.0 |
| Scalability | RAG service is stateless once index is externalised — scale horizontally |
| CI/CD | Jenkins pipeline: mvn package → docker build → push → deploy |
| Observability | Spring Actuator + Prometheus + Grafana; Uvicorn structured logs |

---

## 8. Cross-cutting Concepts

### 8.1 Error Handling

**Java:** All exceptions are caught by `GlobalExceptionHandler` (@RestControllerAdvice) and mapped to `ApiError` JSON responses with HTTP status, error type, and message. The RAG integration layer uses `.onErrorResume()` to gracefully degrade — if the Python service is down, queries return a polite fallback message instead of a 500.

**Python:** FastAPI's built-in exception handlers return structured JSON. The LLM service catches vendor SDK exceptions and falls back to the template backend, ensuring a response is always returned.

### 8.2 Security

- **API Key**: The Java platform authenticates to the Python service via the `X-API-Key` header. The key is configured via environment variables and never exposed to the frontend.
- **Input Validation**: Jakarta Bean Validation (`@Valid`) on all Java DTO endpoints. Pydantic v2 strict validation on all Python endpoints.
- **CORS**: Restricted to `localhost:8080` in the Python service to prevent direct browser access. The Java platform is the single entry point.
- **XSS Prevention**: The JavaScript frontend escapes all HTML via `escHtml()` before injecting user-controlled data into the DOM.

### 8.3 XML/XSLT Processing

- Saxon-HE 12 (XSLT 3.0 processor) is used instead of the JDK's default Xalan to support modern XSLT features and better error messages.
- The XSLT stylesheet (`doc-transform.xslt`) is loaded from the classpath and compiled on each request in the prototype (a `Templates` cache should be added in production).
- The XML document schema is purposely simple (section/heading/para/list/code/note) to cover the most common documentation patterns.

### 8.4 Chunking Strategy

Documents are split into overlapping windows (400 chars, 80-char overlap) with a sentence-boundary heuristic. Overlap ensures that answers to questions that span a chunk boundary are not lost. The chunk size was tuned for TF-IDF; dense embedding models typically use 256–512 token windows.

### 8.5 Logging

Both services use structured logging:
- Java: SLF4J + Logback (Spring Boot default); `com.docassist` package at DEBUG level.
- Python: Python `logging` module with timestamp/level/logger format.

Key operations (document save, RAG ingest, RAG query, XSLT transform) are logged at INFO. Errors include full stack traces at ERROR.

---

## 9. Architecture Decisions

### ADR-001: TF-IDF over Dense Embeddings for the Prototype

**Context:** The retrieval layer needs to match user questions to document chunks.

**Decision:** Use scikit-learn TfidfVectorizer + cosine similarity.

**Consequences:**
- (+) Zero model downloads, works fully offline, deterministic, fast to start
- (+) Explainable — scores correspond to term frequency overlap
- (-) Misses semantic similarity (synonyms, paraphrases)
- **Migration path:** Replace `InMemoryVectorIndex` with sentence-transformers + Qdrant/pgvector. The `search()` interface is unchanged — only the implementation swaps.

### ADR-002: Java Serves the Frontend (No Separate Frontend Build)

**Context:** Job description requires Java web application skills; interviewer should see frontend integration.

**Decision:** Place HTML/CSS/JS under `src/main/resources/static/` so Spring Boot serves them directly.

**Consequences:**
- (+) Single deployable unit; no Node.js build step needed for the demo
- (-) Not appropriate for large-scale SPAs that need a CDN; would split in production

### ADR-003: REST over Message Queue for Java–Python Integration

**Context:** Java platform must trigger RAG indexing when documents are saved.

**Decision:** Synchronous HTTP REST (WebClient, best-effort).

**Consequences:**
- (+) Simple, observable, no additional infrastructure (no Kafka/RabbitMQ)
- (+) `onErrorResume` ensures the Java operation succeeds even if RAG is down
- (-) Not guaranteed delivery; documents may be un-indexed if Python was down during save
- **Migration path:** Add a persistent outbox table and a background re-index job

### ADR-004: Pluggable LLM Backend via Environment Variable

**Context:** Team needs to evaluate multiple LLM vendors.

**Decision:** `LLM_BACKEND` env var selects between `template`, `openai`, `anthropic`.

**Consequences:**
- (+) No code changes to switch vendors; controlled by ops/deployment config
- (+) `template` mode works offline for demos and CI
- (-) Backend-specific parameters (temperature, model name) are currently hardcoded per backend

---

## 10. Quality Requirements

### 10.1 Quality Scenarios

| ID | Quality | Scenario | Response |
|----|---------|----------|----------|
| Q1 | Correctness | User asks a question; RAG service is up with 3+ documents indexed | Answer references at least one source chunk; `sources` array is non-empty |
| Q2 | Correctness | RAG service is called but no documents match the query | Answer clearly states "no relevant documentation found" rather than a hallucinated response |
| Q3 | Availability | Python RAG service is stopped while Java platform is running | `GET /api/rag/health` returns `ragServiceAvailable: false`; `POST /api/rag/query` returns a graceful fallback message; Java platform returns HTTP 200, not 500 |
| Q4 | Maintainability | Team wants to change the document rendering style | Edit `doc-transform.xslt` only; no Java code changes required |
| Q5 | Security | Frontend receives a document with malicious `<script>` in title | `escHtml()` in `app.js` escapes all user data before DOM injection; XSS is prevented |
| Q6 | Performance | 100 documents with average 2000 words each are indexed | TF-IDF rebuild completes in < 2s; query latency < 200ms (template backend) |

---

## 11. Risks and Technical Debt

| ID | Risk / Debt | Impact | Mitigation |
|----|-------------|--------|------------|
| R1 | In-memory store lost on restart | HIGH in production | Add persistent store (PostgreSQL + Spring Data JPA) |
| R2 | TF-IDF misses semantic matches | MEDIUM | Replace with dense embeddings (sentence-transformers) when moving to production |
| R3 | XSLT compiled on every request | LOW (prototype) | Cache `javax.xml.transform.Templates` instance in `DocumentService` |
| R4 | No re-index on document update (if RAG is down during save) | MEDIUM | Add outbox/re-try mechanism or document-level `ragIndexed` flag (already present in model) |
| R5 | API key is a shared secret | MEDIUM | Replace with JWT/mTLS for production service-to-service auth |
| R6 | No pagination on document list endpoint | LOW | Add `page`/`size` query params and Spring Data `Page<T>` |

---

## 12. Glossary

| Term | Definition |
|------|------------|
| **RAG** | Retrieval-Augmented Generation — an LLM pattern that grounds answers in retrieved documents to reduce hallucinations |
| **Chunk** | A sub-section of a document used as the unit of retrieval in the RAG pipeline |
| **TF-IDF** | Term Frequency–Inverse Document Frequency — a statistical measure used to represent text as sparse vectors |
| **Cosine Similarity** | A measure of similarity between two non-zero vectors; used to rank retrieved chunks |
| **XSLT** | Extensible Stylesheet Language Transformations — an XML-based language for transforming XML documents |
| **Saxon-HE** | An open-source XSLT 3.0 and XQuery processor for Java |
| **WebClient** | Spring WebFlux's non-blocking HTTP client, used by the integration layer |
| **arc42** | A lean, pragmatic software architecture documentation template with 12 sections |
| **ADR** | Architecture Decision Record — a short document capturing a design decision and its rationale |
| **Ingestion** | The process of chunking a document and adding it to the vector index |
| **Grounding** | Restricting an LLM's answer to information present in the provided context |

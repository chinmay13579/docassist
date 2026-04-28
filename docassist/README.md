# DocAssist — Technical Documentation Platform

A Java-based online help and technical documentation platform with an integrated
Python RAG (Retrieval-Augmented Generation) service for AI-powered Q&A.

Built as a full-stack prototype demonstrating:
- Java / Spring Boot 3 / OOP design patterns
- XML authoring + XSLT 3.0 transformation (Saxon-HE)
- REST API design with proper error handling and validation
- Python FastAPI RAG service (TF-IDF retrieval + pluggable LLM backends)
- Java–Python service integration (WebClient, API key auth)
- Responsive HTML5/CSS3/JS frontend (no framework)
- Docker Compose deployment

---

## Quick Start

```bash
# Clone and start everything
git clone <repo>
cd docassist
docker compose up --build
```

Open **http://localhost:8080** in your browser.

---

## Running Without Docker

### Python RAG Service

```bash
cd python-rag-service
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
python main.py
# Service starts at http://localhost:8000
# OpenAPI docs at http://localhost:8000/docs
```

### Java Platform

```bash
cd java-platform
./mvnw spring-boot:run
# Platform starts at http://localhost:8080
```

---

## Configuration

| Variable | Default | Description |
|----------|---------|-------------|
| `RAG_SERVICE_URL` | `http://localhost:8000` | Python RAG service URL (Java env) |
| `RAG_API_KEY` | `internal-key` | Shared secret between Java and Python |
| `LLM_BACKEND` | `template` | `template` / `openai` / `anthropic` |
| `OPENAI_API_KEY` | — | Required when `LLM_BACKEND=openai` |
| `ANTHROPIC_API_KEY` | — | Required when `LLM_BACKEND=anthropic` |

### Enabling a Real LLM

```bash
# OpenAI
export LLM_BACKEND=openai
export OPENAI_API_KEY=sk-...
python main.py

# Anthropic Claude
export LLM_BACKEND=anthropic
export ANTHROPIC_API_KEY=sk-ant-...
pip install anthropic
python main.py
```

---

## API Reference

### Java Platform (:8080)

| Method | Path | Description |
|--------|------|-------------|
| GET | `/api/documents` | List all documents |
| GET | `/api/documents?q=keyword` | Keyword search |
| GET | `/api/documents?category=X` | Filter by category |
| GET | `/api/documents/{id}` | Get document (JSON) |
| GET | `/api/documents/{id}/html` | Get document rendered via XSLT |
| POST | `/api/documents` | Create document |
| PUT | `/api/documents/{id}` | Update document |
| DELETE | `/api/documents/{id}` | Delete document |
| POST | `/api/documents/{id}/index` | Trigger RAG re-index |
| POST | `/api/rag/query` | Ask a question |
| GET | `/api/rag/health` | RAG availability check |
| GET | `/actuator/health` | Platform health |

### Python RAG Service (:8000)

| Method | Path | Description |
|--------|------|-------------|
| POST | `/api/rag/ingest` | Index a document |
| POST | `/api/rag/query` | Retrieve + generate answer |
| DELETE | `/api/rag/index/{id}` | Remove from index |
| GET | `/health` | Health + index stats |
| GET | `/docs` | Interactive OpenAPI UI |

---

## Project Structure

```
docassist/
├── arc42-documentation.md          Architecture documentation (arc42)
├── docker-compose.yml
├── java-platform/
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/docassist/
│       │   ├── DocAssistApplication.java
│       │   ├── controller/
│       │   │   ├── DocumentController.java   (CRUD + XSLT endpoint)
│       │   │   └── RagController.java        (Q&A gateway)
│       │   ├── service/
│       │   │   ├── DocumentService.java      (business logic + XSLT)
│       │   │   └── RagIntegrationService.java (HTTP client to Python)
│       │   ├── model/
│       │   │   ├── Document.java
│       │   │   ├── RagQuery.java
│       │   │   ├── RagResponse.java
│       │   │   └── ApiError.java
│       │   └── config/
│       │       ├── WebConfig.java
│       │       └── GlobalExceptionHandler.java
│       └── resources/
│           ├── application.yml
│           ├── xslt/doc-transform.xslt       (XSLT 3.0 stylesheet)
│           └── static/                       (frontend SPA)
│               ├── index.html
│               ├── css/styles.css
│               └── js/app.js
└── python-rag-service/
    ├── main.py                     FastAPI app + route definitions
    ├── requirements.txt
    ├── models/
    │   └── schemas.py              Pydantic request/response models
    └── services/
        ├── ingestion.py            Chunking strategy
        ├── retrieval.py            InMemoryVectorIndex (TF-IDF)
        └── llm_service.py          Pluggable LLM backends
```

---

## Architecture

See **[arc42-documentation.md](./arc42-documentation.md)** for the full arc42 architecture document covering:
- System context diagram
- Building block view (with component diagrams)
- Runtime view (4 key use-case sequence flows)
- Deployment view
- Architecture decisions (ADRs)
- Quality scenarios
- Risks and technical debt

---

## Technology Stack

| Layer | Technology |
|-------|-----------|
| Java platform | Spring Boot 3.2, Spring WebFlux (WebClient), Saxon-HE 12, Lombok |
| Python RAG service | FastAPI 0.109, Uvicorn, scikit-learn, NumPy, Pydantic v2 |
| Frontend | HTML5, CSS3 (custom properties, CSS Grid, Flexbox), ES6+ JS |
| XML/XSLT | DocAssist XML schema, XSLT 3.0 (Saxon) |
| DevOps | Docker, Docker Compose |
| Optional LLM | OpenAI GPT-4o-mini, Anthropic Claude Haiku |

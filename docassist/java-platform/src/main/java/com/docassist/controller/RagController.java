package com.docassist.controller;

import com.docassist.model.RagQuery;
import com.docassist.model.RagResponse;
import com.docassist.service.RagIntegrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST controller exposing the RAG-powered Q&A capability.
 *
 * The Java platform acts as a trusted gateway: it validates the request,
 * adds the API key header, and delegates to the Python RAG service.
 * Callers never communicate directly with the Python service.
 *
 * Endpoints:
 *   POST /api/rag/query    — ask a question, get a grounded answer
 *   GET  /api/rag/health   — check RAG service availability
 */
@Slf4j
@RestController
@RequestMapping("/api/rag")
@RequiredArgsConstructor
public class RagController {

    private final RagIntegrationService ragService;

    /**
     * Accepts a natural-language question and returns an AI-generated answer
     * grounded in the documentation corpus, with source citations.
     */
    @PostMapping("/query")
    public ResponseEntity<RagResponse> query(@Valid @RequestBody RagQuery query) {
        log.info("RAG query received: '{}'", query.getQuestion());
        RagResponse response = ragService.query(query);
        return ResponseEntity.ok(response);
    }

    /**
     * Convenience health probe — lets the frontend know if the AI feature
     * is currently available without exposing the Python service directly.
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        boolean healthy = ragService.isRagServiceHealthy();
        return ResponseEntity.ok(Map.of(
                "ragServiceAvailable", healthy,
                "status", healthy ? "ok" : "degraded"
        ));
    }
}

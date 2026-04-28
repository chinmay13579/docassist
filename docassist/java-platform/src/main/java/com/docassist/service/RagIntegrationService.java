package com.docassist.service;

import com.docassist.model.Document;
import com.docassist.model.RagQuery;
import com.docassist.model.RagResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Integration layer between the Java documentation platform and the
 * Python-based RAG service.
 *
 * Responsibilities:
 *  - Send documents to the RAG service for ingestion/indexing
 *  - Forward user questions and receive grounded answers
 *  - Handle authentication headers, timeouts, and error mapping
 *
 * Uses Spring WebFlux WebClient for non-blocking HTTP calls.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RagIntegrationService {

    private final WebClient.Builder webClientBuilder;

    @Value("${docassist.rag.base-url:http://localhost:8000}")
    private String ragBaseUrl;

    @Value("${docassist.rag.api-key:internal-key}")
    private String ragApiKey;

    @Value("${docassist.rag.timeout-seconds:30}")
    private int timeoutSeconds;

    // -----------------------------------------------------------------------
    // Query
    // -----------------------------------------------------------------------

    /**
     * Sends a question to the RAG service and returns an AI-generated answer
     * grounded in the documentation corpus.
     *
     * @param query the user's question and retrieval parameters
     * @return RAG response with answer and source citations
     */
    public RagResponse query(RagQuery query) {
        log.info("Forwarding RAG query: '{}'", query.getQuestion());

        Map<String, Object> payload = Map.of(
                "question", query.getQuestion(),
                "top_k", query.getTopK(),
                "category", query.getCategory() != null ? query.getCategory() : ""
        );

        try {
            return buildClient()
                    .post()
                    .uri("/api/rag/query")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(RagResponse.class)
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .onErrorResume(WebClientResponseException.class, ex -> {
                        log.error("RAG service returned HTTP {}: {}", ex.getStatusCode(), ex.getResponseBodyAsString());
                        return Mono.just(fallbackResponse(query.getQuestion(), "RAG service error: " + ex.getStatusCode()));
                    })
                    .onErrorResume(Exception.class, ex -> {
                        log.error("RAG service unreachable: {}", ex.getMessage());
                        return Mono.just(fallbackResponse(query.getQuestion(),
                                "RAG service is currently unavailable. Please ensure the Python service is running."));
                    })
                    .block();
        } catch (Exception e) {
            log.error("Unexpected error querying RAG service", e);
            return fallbackResponse(query.getQuestion(), "Unexpected error: " + e.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // Ingestion
    // -----------------------------------------------------------------------

    /**
     * Sends a document to the RAG service for chunking and indexing.
     * Called after a document is created or updated.
     *
     * @param document the document to index
     * @return true if indexing succeeded
     */
    public boolean ingestDocument(Document document) {
        log.info("Ingesting document id={} into RAG index", document.getId());

        Map<String, Object> payload = Map.of(
                "document_id", document.getId(),
                "title", document.getTitle(),
                "category", document.getCategory(),
                "content", extractTextFromXml(document.getXmlContent()),
                "xml_content", document.getXmlContent()
        );

        try {
            Map<?, ?> response = buildClient()
                    .post()
                    .uri("/api/rag/ingest")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(payload)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .block();

            boolean success = response != null && Boolean.TRUE.equals(response.get("success"));
            log.info("Ingestion result for doc id={}: success={}", document.getId(), success);
            return success;
        } catch (Exception e) {
            log.warn("Failed to ingest document id={}: {}", document.getId(), e.getMessage());
            return false;
        }
    }

    /**
     * Removes a document from the RAG index.
     */
    public boolean deleteFromIndex(String documentId) {
        try {
            buildClient()
                    .delete()
                    .uri("/api/rag/index/{id}", documentId)
                    .retrieve()
                    .bodyToMono(Void.class)
                    .timeout(Duration.ofSeconds(10))
                    .block();
            return true;
        } catch (Exception e) {
            log.warn("Failed to remove document id={} from RAG index: {}", documentId, e.getMessage());
            return false;
        }
    }

    /**
     * Checks whether the Python RAG service is healthy.
     */
    public boolean isRagServiceHealthy() {
        try {
            Map<?, ?> response = buildClient()
                    .get()
                    .uri("/health")
                    .retrieve()
                    .bodyToMono(Map.class)
                    .timeout(Duration.ofSeconds(5))
                    .block();
            return response != null && "ok".equals(response.get("status"));
        } catch (Exception e) {
            log.debug("RAG health check failed: {}", e.getMessage());
            return false;
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private WebClient buildClient() {
        return webClientBuilder
                .baseUrl(ragBaseUrl)
                .defaultHeader("X-API-Key", ragApiKey)
                .build();
    }

    /**
     * Strips XML tags to extract plain text for RAG ingestion.
     * A production implementation would use a proper XML parser.
     */
    private String extractTextFromXml(String xml) {
        return xml.replaceAll("<[^>]+>", " ")
                  .replaceAll("&amp;", "&")
                  .replaceAll("&lt;", "<")
                  .replaceAll("&gt;", ">")
                  .replaceAll("\\s+", " ")
                  .trim();
    }

    private RagResponse fallbackResponse(String question, String reason) {
        return RagResponse.builder()
                .answer("I was unable to answer your question at this time. " + reason)
                .sources(List.of())
                .confidence(0.0)
                .modelUsed("fallback")
                .build();
    }
}

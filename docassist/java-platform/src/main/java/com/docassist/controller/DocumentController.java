package com.docassist.controller;

import com.docassist.model.ApiError;
import com.docassist.model.Document;
import com.docassist.service.DocumentService;
import com.docassist.service.RagIntegrationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST controller for document management.
 *
 * Endpoints:
 *   GET    /api/documents              — list all documents
 *   GET    /api/documents?category=X   — filter by category
 *   GET    /api/documents?q=keyword    — keyword search
 *   GET    /api/documents/{id}         — get single document (JSON)
 *   GET    /api/documents/{id}/html    — get document rendered as HTML via XSLT
 *   POST   /api/documents              — create document
 *   PUT    /api/documents/{id}         — update document
 *   DELETE /api/documents/{id}         — delete document
 *   POST   /api/documents/{id}/index   — trigger RAG indexing for document
 */
@Slf4j
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final RagIntegrationService ragService;

    @GetMapping
    public ResponseEntity<List<Document>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q) {

        List<Document> docs;
        if (q != null && !q.isBlank()) {
            docs = documentService.search(q);
        } else if (category != null && !category.isBlank()) {
            docs = documentService.findByCategory(category);
        } else {
            docs = documentService.findAll();
        }
        return ResponseEntity.ok(docs);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getById(@PathVariable String id) {
        return documentService.findById(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiError.of(404, "Not Found", "Document not found: " + id)));
    }

    /**
     * Returns the document rendered as an HTML fragment via XSLT transformation.
     * Useful for embedding rendered content directly into the frontend.
     */
    @GetMapping(value = "/{id}/html", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<?> getHtml(@PathVariable String id) {
        try {
            String html = documentService.transformToHtml(id);
            return ResponseEntity.ok(html);
        } catch (DocumentService.DocumentNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ApiError.of(404, "Not Found", e.getMessage()));
        } catch (DocumentService.XsltTransformException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ApiError.of(500, "Transform Error", e.getMessage()));
        }
    }

    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody Document doc) {
        Document saved = documentService.save(doc);

        // Asynchronously index in RAG (best-effort — don't fail the save if RAG is down)
        boolean indexed = ragService.ingestDocument(saved);
        if (indexed) {
            documentService.markRagIndexed(saved.getId());
            saved.setRagIndexed(true);
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable String id, @Valid @RequestBody Document doc) {
        return documentService.findById(id)
                .<ResponseEntity<?>>map(existing -> {
                    doc.setId(id);
                    doc.setCreatedAt(existing.getCreatedAt());
                    Document updated = documentService.save(doc);
                    ragService.ingestDocument(updated); // re-index
                    return ResponseEntity.ok(updated);
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiError.of(404, "Not Found", "Document not found: " + id)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable String id) {
        if (documentService.delete(id)) {
            ragService.deleteFromIndex(id);
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of(404, "Not Found", "Document not found: " + id));
    }

    /**
     * Explicitly triggers (re-)indexing of a document in the RAG service.
     * Useful after bulk imports or if the initial index attempt failed.
     */
    @PostMapping("/{id}/index")
    public ResponseEntity<?> triggerIndex(@PathVariable String id) {
        return documentService.findById(id)
                .<ResponseEntity<?>>map(doc -> {
                    boolean success = ragService.ingestDocument(doc);
                    if (success) documentService.markRagIndexed(id);
                    return ResponseEntity.ok(
                            java.util.Map.of("success", success, "documentId", id));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiError.of(404, "Not Found", "Document not found: " + id)));
    }
}

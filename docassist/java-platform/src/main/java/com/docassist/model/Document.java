package com.docassist.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain model representing a technical documentation article.
 *
 * Documents are stored in XML format and can be transformed to HTML
 * via XSLT stylesheets. Each document belongs to a category and
 * is tracked with creation/modification timestamps.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Document {

    private String id;

    @NotBlank(message = "Title must not be blank")
    @Size(max = 255, message = "Title must not exceed 255 characters")
    private String title;

    @NotBlank(message = "Category must not be blank")
    private String category;

    /** Raw XML content conforming to the DocAssist document schema */
    @NotBlank(message = "XML content must not be blank")
    private String xmlContent;

    /** Human-readable summary for search result previews */
    @Size(max = 500, message = "Summary must not exceed 500 characters")
    private String summary;

    private String author;

    private String version;

    private Instant createdAt;

    private Instant updatedAt;

    /** Marks whether this document has been indexed in the RAG service */
    private boolean ragIndexed;

    /**
     * Factory method that creates a new Document with generated ID and timestamps.
     */
    public static Document create(String title, String category, String xmlContent,
                                   String summary, String author) {
        return Document.builder()
                .id(UUID.randomUUID().toString())
                .title(title)
                .category(category)
                .xmlContent(xmlContent)
                .summary(summary)
                .author(author)
                .version("1.0")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .ragIndexed(false)
                .build();
    }
}

package com.docassist.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * Request payload for querying the RAG service.
 */
@Data
public class RagQuery {

    @NotBlank(message = "Question must not be blank")
    private String question;

    /** Optional: restrict search to a specific document category */
    private String category;

    /** Number of source chunks to retrieve (default 3) */
    @Positive
    private int topK = 3;
}

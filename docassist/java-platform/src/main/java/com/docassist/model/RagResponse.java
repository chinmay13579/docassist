package com.docassist.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Response returned after a RAG query, containing the generated answer
 * and the source passages that were retrieved to produce it.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagResponse {

    private String answer;

    private List<SourceChunk> sources;

    private double confidence;

    private String modelUsed;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SourceChunk {
        private String documentId;
        private String documentTitle;
        private String chunkText;
        private double score;
    }
}

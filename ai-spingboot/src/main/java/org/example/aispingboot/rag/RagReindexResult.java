package org.example.aispingboot.rag;

public record RagReindexResult(
        int articleCount,
        int chunkCount,
        int successCount,
        int failureCount,
        long durationMs) {
}

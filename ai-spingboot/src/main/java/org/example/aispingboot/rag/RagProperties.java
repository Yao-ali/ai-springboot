package org.example.aispingboot.rag;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Data
@Component
@ConfigurationProperties(prefix = "rag")
public class RagProperties {
    private boolean enabled = true;
    private String embeddingModel;
    private int topK = 5;
    private int candidateTopK = 10;
    private double similarityThreshold = 0.65;
    private int maxChunksPerArticle = 2;
    private Duration retrievalTimeout = Duration.ofMillis(1500);
    private int chunkMinSize = 500;
    private int chunkSize = 700;
    private int chunkMaxSize = 800;
    private int chunkOverlap = 120;
    private String indexVersion = "v1";

    @PostConstruct
    void validate() {
        if (topK <= 0 || candidateTopK < topK) {
            throw new IllegalStateException("rag.candidate-top-k必须大于等于rag.top-k，且二者必须为正数");
        }
        if (similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalStateException("rag.similarity-threshold必须在0到1之间");
        }
        if (maxChunksPerArticle <= 0) {
            throw new IllegalStateException("rag.max-chunks-per-article必须为正数");
        }
        if (retrievalTimeout == null || retrievalTimeout.isZero() || retrievalTimeout.isNegative()) {
            throw new IllegalStateException("rag.retrieval-timeout必须为正时长");
        }
        if (chunkMinSize <= 0 || chunkMinSize > chunkSize || chunkSize > chunkMaxSize) {
            throw new IllegalStateException("RAG chunk大小必须满足0 < min <= target <= max");
        }
        if (chunkOverlap < 0 || chunkOverlap >= chunkMinSize) {
            throw new IllegalStateException("rag.chunk-overlap必须大于等于0且小于最小chunk大小");
        }
        if (embeddingModel == null || embeddingModel.isBlank()) {
            throw new IllegalStateException("rag.embedding-model不能为空");
        }
        if (indexVersion == null || indexVersion.isBlank()) {
            throw new IllegalStateException("rag.index-version不能为空");
        }
    }
}

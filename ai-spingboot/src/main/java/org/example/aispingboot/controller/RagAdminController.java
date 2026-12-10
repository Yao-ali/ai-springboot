package org.example.aispingboot.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.document.DocumentRagSources;
import org.example.aispingboot.rag.RagSource;
import org.example.aispingboot.rag.RagIndexService;
import org.example.aispingboot.rag.RagProperties;
import org.example.aispingboot.rag.RagReindexResult;
import org.example.aispingboot.rag.RagRetrievalResult;
import org.example.aispingboot.rag.RagRetrievalService;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.springframework.ai.document.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/rag/admin")
@RequiredArgsConstructor
public class RagAdminController {
    private final RagIndexService indexService;
    private final RagRetrievalService retrievalService;
    private final RagProperties properties;
    private final KnowledgeAccessService accessService;

    @PostMapping("/reindex")
    public Result<RagReindexResult> reindex(HttpServletRequest request) {
        accessService.requireAdmin(request);
        return Result.ok(indexService.reindexAllPublishedArticles());
    }

    @GetMapping("/retrieve-test")
    public Result<RagRetrieveTestResponse> retrieveTest(
            @RequestParam("q") String query,
            HttpServletRequest request) {
        accessService.requireAdmin(request);

        long startedAt = System.nanoTime();
        RagRetrievalResult retrievalResult = Mono.fromCallable(
                        () -> retrievalService.retrieve(query))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(properties.getRetrievalTimeout())
                .onErrorResume(error -> {
                    log.warn("RAG诊断检索降级 durationMs={}, errorType={}",
                            elapsedMillis(startedAt), error.getClass().getSimpleName());
                    return Mono.empty();
                })
                .block();
        if (retrievalResult == null) {
            return Result.ok(new RagRetrieveTestResponse(
                    query,
                    null,
                    0,
                    elapsedMillis(startedAt),
                    List.of()
            ));
        }

        List<RagRetrieveTestItem> results = retrievalResult.documents().stream()
                .map(this::toTestItem)
                .toList();
        return Result.ok(new RagRetrieveTestResponse(
                query,
                retrievalResult.candidateCount(),
                results.size(),
                elapsedMillis(startedAt),
                results
        ));
    }

    @GetMapping("/retrieve-scores")
    public Result<RagRawScoreResponse> retrieveScores(
            @RequestParam("q") String query,
            HttpServletRequest request) {
        accessService.requireAdmin(request);

        long startedAt = System.nanoTime();
        List<Document> documents = Mono.fromCallable(
                        () -> retrievalService.diagnoseRawScores(query))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(properties.getRetrievalTimeout())
                .onErrorResume(error -> {
                    log.warn("RAG原始分数诊断降级 durationMs={}, errorType={}",
                            elapsedMillis(startedAt), error.getClass().getSimpleName());
                    return Mono.just(List.<Document>of());
                })
                .block();
        if (documents == null) {
            documents = List.of();
        }

        List<RagRawScoreItem> results = documents.stream()
                .map(this::toRawScoreItem)
                .toList();
        return Result.ok(new RagRawScoreResponse(
                query,
                elapsedMillis(startedAt),
                results
        ));
    }

    private RagRetrieveTestItem toTestItem(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        return new RagRetrieveTestItem(
                metadataString(metadata, "articleId"),
                metadataString(metadata, "articleTitle"),
                metadataString(metadata, "categoryName"),
                metadataInteger(metadata, "chunkIndex"),
                document.getScore(),
                DocumentRagSources.isDocument(document) ? DocumentRagSources.source(document) : null
        );
    }

    private RagRawScoreItem toRawScoreItem(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        Double score = document.getScore();
        return new RagRawScoreItem(
                metadataString(metadata, "articleId"),
                metadataString(metadata, "articleTitle"),
                metadataString(metadata, "categoryName"),
                metadataInteger(metadata, "chunkIndex"),
                score,
                score != null && score >= properties.getSimilarityThreshold(),
                DocumentRagSources.isDocument(document) ? DocumentRagSources.source(document) : null
        );
    }

    private String metadataString(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private Integer metadataInteger(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    public record RagRetrieveTestResponse(
            String query,
            Integer candidateCount,
            int hitCount,
            long durationMs,
            List<RagRetrieveTestItem> results) {
    }

    public record RagRetrieveTestItem(
            String articleId,
            String articleTitle,
            String categoryName,
            Integer chunkIndex,
            Double score,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            RagSource documentSource) {
        public RagRetrieveTestItem(String articleId, String articleTitle, String categoryName,
                                   Integer chunkIndex, Double score) {
            this(articleId, articleTitle, categoryName, chunkIndex, score, null);
        }
    }

    public record RagRawScoreResponse(
            String query,
            long durationMs,
            List<RagRawScoreItem> results) {
    }

    public record RagRawScoreItem(
            String articleId,
            String articleTitle,
            String categoryName,
            Integer chunkIndex,
            Double score,
            boolean wouldPassCurrentThreshold,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            RagSource documentSource) {
        public RagRawScoreItem(String articleId, String articleTitle, String categoryName,
                               Integer chunkIndex, Double score, boolean wouldPassCurrentThreshold) {
            this(articleId, articleTitle, categoryName, chunkIndex, score, wouldPassCurrentThreshold, null);
        }
    }
}

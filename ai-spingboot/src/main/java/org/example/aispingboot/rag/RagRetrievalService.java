package org.example.aispingboot.rag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.document.DocumentRagSources;
import org.springframework.beans.factory.annotation.Autowired;
import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.enumClass.ArticleStatus;
import org.example.aispingboot.mapper.KnowledgeArticleMapper;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagRetrievalService {
    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final KnowledgeArticleMapper articleMapper;
    private final RagProperties properties;

    @Autowired(required = false)
    private DocumentRagSources documentSources;

    public RagRetrievalResult retrieve(String userMessage) {
        if (!properties.isEnabled() || !StringUtils.hasText(userMessage)) {
            return RagRetrievalResult.empty();
        }

        long startedAt = System.currentTimeMillis();
        SearchRequest request = SearchRequest.builder()
                .query(userMessage)
                .topK(properties.getCandidateTopK())
                .similarityThreshold(properties.getSimilarityThreshold())
                .filterExpression(searchFilter())
                .build();
        List<Document> candidates = vectorStoreProvider.getObject().similaritySearch(request);
        if (candidates == null || candidates.isEmpty()) {
            log.info("RAG检索完成 durationMs={}, candidateCount=0, hitCount=0",
                    System.currentTimeMillis() - startedAt);
            return RagRetrievalResult.empty();
        }

        Map<String, Integer> sourceChunkCounts = new LinkedHashMap<>();
        List<Document> accepted = new ArrayList<>();
        for (Document candidate : filterCurrentPublishedDocuments(candidates)) {
            String sourceId = DocumentRagSources.isDocument(candidate)
                    ? "document:" + metadataString(candidate, "documentId")
                    : "article:" + metadataString(candidate, "articleId");
            int currentCount = sourceChunkCounts.getOrDefault(sourceId, 0);
            if (currentCount >= properties.getMaxChunksPerArticle()) {
                continue;
            }
            accepted.add(candidate);
            sourceChunkCounts.put(sourceId, currentCount + 1);
            if (accepted.size() >= properties.getTopK()) {
                break;
            }
        }

        List<RagSource> sources = buildSources(accepted);
        log.info("RAG检索完成 durationMs={}, candidateCount={}, hitCount={}",
                System.currentTimeMillis() - startedAt, candidates.size(), accepted.size());
        return accepted.isEmpty()
                ? RagRetrievalResult.empty(candidates.size())
                : new RagRetrievalResult(accepted, sources, candidates.size());
    }

    public List<Document> diagnoseRawScores(String query) {
        if (!properties.isEnabled() || !StringUtils.hasText(query)) {
            return List.of();
        }

        long startedAt = System.currentTimeMillis();
        SearchRequest request = SearchRequest.builder()
                .query(query)
                .topK(properties.getCandidateTopK())
                .similarityThresholdAll()
                .filterExpression(searchFilter())
                .build();
        List<Document> candidates = vectorStoreProvider.getObject().similaritySearch(request);
        if (candidates == null || candidates.isEmpty()) {
            log.info("RAG原始分数诊断完成 durationMs={}, candidateCount=0, validCount=0",
                    System.currentTimeMillis() - startedAt);
            return List.of();
        }

        List<Document> validDocuments = filterCurrentPublishedDocuments(candidates);
        log.info("RAG原始分数诊断完成 durationMs={}, candidateCount={}, validCount={}",
                System.currentTimeMillis() - startedAt,
                candidates.size(),
                validDocuments.size());
        return List.copyOf(validDocuments);
    }

    private Filter.Expression searchFilter() {
        if (documentSources != null) return documentSources.searchFilter(RagDocumentFactory.SOURCE_TYPE);
        var filters = new FilterExpressionBuilder();
        return filters.and(filters.eq("sourceType", RagDocumentFactory.SOURCE_TYPE), filters.eq("status", 1)).build();
    }

    private List<Document> filterCurrentPublishedDocuments(List<Document> candidates) {
        Map<String, KnowledgeArticle> currentArticles = loadCurrentArticles(candidates);
        Set<String> documentKeys = documentSources == null ? Set.of() : documentSources.currentKeys(candidates);
        return candidates.stream()
                .filter(candidate -> DocumentRagSources.isDocument(candidate)
                        ? documentSources != null && documentSources.isCurrent(candidate, documentKeys)
                        : isCurrentPublishedDocument(candidate, currentArticles.get(metadataString(candidate, "articleId"))))
                .toList();
    }

    private Map<String, KnowledgeArticle> loadCurrentArticles(List<Document> candidates) {
        Set<String> articleIds = candidates.stream()
                .map(document -> metadataString(document, "articleId"))
                .filter(StringUtils::hasText)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (articleIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return articleMapper.selectBatchIds(articleIds).stream()
                .collect(Collectors.toMap(KnowledgeArticle::getId, Function.identity()));
    }

    private boolean isCurrentPublishedDocument(Document document, KnowledgeArticle article) {
        if (article == null || !ArticleStatus.PUBLISHED.getCode().equals(article.getStatus())) {
            return false;
        }
        Map<String, Object> metadata = document.getMetadata();
        if (!RagDocumentFactory.SOURCE_TYPE.equals(metadataString(document, "sourceType"))) {
            return false;
        }
        if (!isPublishedStatus(metadata.get("status"))) {
            return false;
        }
        if (!properties.getIndexVersion().equals(metadataString(document, "indexVersion"))) {
            return false;
        }
        if (!properties.getEmbeddingModel().equals(metadataString(document, "embeddingModel"))) {
            return false;
        }
        return RagDocumentFactory.formatDateTime(article.getUpdatedAt())
                .equals(metadataString(document, "articleUpdatedAt"));
    }

    private boolean isPublishedStatus(Object value) {
        if (value instanceof Number number) {
            return number.intValue() == ArticleStatus.PUBLISHED.getCode();
        }
        return ArticleStatus.PUBLISHED.getCode().toString().equals(String.valueOf(value));
    }

    private List<RagSource> buildSources(List<Document> accepted) {
        Map<String, RagSource> sources = new LinkedHashMap<>();
        for (Document document : accepted) {
            if (DocumentRagSources.isDocument(document)) {
                sources.putIfAbsent("document:" + document.getId(), DocumentRagSources.source(document));
                continue;
            }
            String articleId = metadataString(document, "articleId");
            if (!StringUtils.hasText(articleId)) {
                continue;
            }
            sources.putIfAbsent(articleId, new RagSource(
                    articleId,
                    metadataString(document, "articleTitle"),
                    metadataString(document, "categoryName")
            ));
        }
        return List.copyOf(sources.values());
    }

    private String metadataString(Document document, String key) {
        Object value = document.getMetadata().get(key);
        return value == null ? "" : String.valueOf(value);
    }
}

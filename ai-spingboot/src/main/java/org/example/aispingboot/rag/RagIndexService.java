package org.example.aispingboot.rag;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.entity.KnowledgeCategory;
import org.example.aispingboot.enumClass.ArticleStatus;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.KnowledgeArticleMapper;
import org.example.aispingboot.mapper.KnowledgeCategoryMapper;
import org.example.aispingboot.redis.RagReindexLockService;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagIndexService {
    private static final Pattern BEARER_CREDENTIAL = Pattern.compile(
            "(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*");
    private static final Pattern NAMED_SECRET = Pattern.compile(
            "(?i)((?:authorization|x-api-key|api[-_]?key|token|jwt|password)"
                    + "[\\\"']?\\s*[:=]\\s*[\\\"']?)([^\\s,\\\"'}]+)");
    private static final Pattern SILICONFLOW_STYLE_KEY = Pattern.compile(
            "\\bsk-[A-Za-z0-9_-]{8,}\\b");

    private final KnowledgeArticleMapper articleMapper;
    private final KnowledgeCategoryMapper categoryMapper;
    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final RagDocumentFactory documentFactory;
    private final RagProperties properties;
    private final RagReindexLockService reindexLockService;
    private final AtomicBoolean reindexing = new AtomicBoolean(false);
    private final Object[] articleLocks = java.util.stream.IntStream.range(0, 64)
            .mapToObj(index -> new Object()).toArray();

    public int indexArticle(String articleId) {
        if (articleId == null || articleId.isBlank()) { return 0; }
        // MQ and local fallback may overlap; serialize reconciliation for the same article.
        synchronized (articleLocks[Math.floorMod(articleId.hashCode(), articleLocks.length)]) {
            return indexCurrentArticle(articleId);
        }
    }

    private int indexCurrentArticle(String articleId) {
        if (!properties.isEnabled()) {
            return 0;
        }
        KnowledgeArticle article = articleMapper.selectById(articleId);
        if (article == null || !ArticleStatus.PUBLISHED.getCode().equals(article.getStatus())) {
            deleteArticleIndex(articleId);
            return 0;
        }

        deleteArticleIndex(articleId);
        KnowledgeCategory category = categoryMapper.selectById(article.getCategoryId());
        List<Document> documents = documentFactory.create(article, category);
        if (!documents.isEmpty()) {
            vectorStore().add(documents);
        }
        KnowledgeArticle latest = articleMapper.selectById(articleId);
        if (latest == null || !ArticleStatus.PUBLISHED.getCode().equals(latest.getStatus())) {
            deleteArticleIndex(articleId);
            return 0;
        }
        if (!java.util.Objects.equals(article.getUpdatedAt(), latest.getUpdatedAt())) {
            // Let the finite MQ retry rebuild the new version; realtime RAG already rejects stale metadata.
            throw new IllegalStateException("文章在索引期间发生变化，需要重试");
        }
        return documents.size();
    }

    public void deleteArticleIndex(String articleId) {
        if (!properties.isEnabled() || articleId == null || articleId.isBlank()) {
            return;
        }
        FilterExpressionBuilder filters = new FilterExpressionBuilder();
        vectorStore().delete(filters.eq("articleId", articleId).build());
    }

    public int reindexArticle(String articleId) {
        return indexArticle(articleId);
    }

    public RagReindexResult reindexAllPublishedArticles() {
        if (!properties.isEnabled()) {
            throw new BusinessException("RAG功能已关闭");
        }
        return reindexLockService.executeWithLock(this::reindexWithLocalGuard);
    }

    private RagReindexResult reindexWithLocalGuard() {
        if (!reindexing.compareAndSet(false, true)) {
            throw new BusinessException("知识库索引正在重建，请稍后再试");
        }

        long startedAt = System.currentTimeMillis();
        try {
            clearKnowledgeIndex();
            List<KnowledgeArticle> articles = articleMapper.selectList(
                    new LambdaQueryWrapper<KnowledgeArticle>()
                            .eq(KnowledgeArticle::getStatus, ArticleStatus.PUBLISHED.getCode())
                            .orderByAsc(KnowledgeArticle::getId)
            );

            int chunkCount = 0;
            int successCount = 0;
            int failureCount = 0;
            for (KnowledgeArticle article : articles) {
                try {
                    chunkCount += indexArticle(article.getId());
                    successCount++;
                } catch (Exception error) {
                    failureCount++;
                    Throwable rootCause = deepestCause(error);
                    log.warn(
                            "RAG全量重建文章失败 articleId={}, errorType={}, message={}, "
                                    + "rootCauseType={}, rootCauseMessage={}\n{}",
                            article.getId(),
                            error.getClass().getName(),
                            sanitize(error.getMessage()),
                            rootCause.getClass().getName(),
                            sanitize(rootCause.getMessage()),
                            sanitizedStackTrace(error));
                }
            }

            return new RagReindexResult(
                    articles.size(),
                    chunkCount,
                    successCount,
                    failureCount,
                    System.currentTimeMillis() - startedAt
            );
        } finally {
            reindexing.set(false);
        }
    }

    private void clearKnowledgeIndex() {
        FilterExpressionBuilder filters = new FilterExpressionBuilder();
        vectorStore().delete(filters.eq("sourceType", RagDocumentFactory.SOURCE_TYPE).build());
    }

    private VectorStore vectorStore() {
        return vectorStoreProvider.getObject();
    }

    private Throwable deepestCause(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private String sanitizedStackTrace(Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        return sanitize(writer.toString());
    }

    private String sanitize(String value) {
        if (value == null) {
            return "";
        }
        String sanitized = BEARER_CREDENTIAL.matcher(value).replaceAll("Bearer [REDACTED]");
        sanitized = NAMED_SECRET.matcher(sanitized).replaceAll("$1[REDACTED]");
        return SILICONFLOW_STYLE_KEY.matcher(sanitized).replaceAll("[REDACTED]");
    }
}

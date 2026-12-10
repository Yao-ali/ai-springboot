package org.example.aispingboot.rag;

import lombok.RequiredArgsConstructor;
import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.entity.KnowledgeCategory;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class RagDocumentFactory {
    public static final String SOURCE_TYPE = "knowledge_article";

    private final HtmlArticleChunker chunker;
    private final RagProperties properties;

    public List<Document> create(KnowledgeArticle article, KnowledgeCategory category) {
        List<RagChunk> chunks = chunker.chunk(article.getContent());
        List<Document> documents = new ArrayList<>(chunks.size());
        for (int index = 0; index < chunks.size(); index++) {
            RagChunk chunk = chunks.get(index);
            String chunkId = stableChunkId(article.getId(), index);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("chunkId", chunkId);
            metadata.put("articleId", article.getId());
            metadata.put("articleTitle", article.getTitle());
            putIfNotNull(metadata, "categoryId",
                    article.getCategoryId() == null ? null : String.valueOf(article.getCategoryId()));
            putIfNotNull(metadata, "categoryName",
                    category == null ? null : category.getCategoryName());
            metadata.put("chunkIndex", index);
            putIfNotNull(metadata, "publishedAt", formatDateTime(article.getPublishedAt()));
            putIfNotNull(metadata, "articleUpdatedAt", formatDateTime(article.getUpdatedAt()));
            putIfNotNull(metadata, "status", article.getStatus());
            metadata.put("sourceType", SOURCE_TYPE);
            metadata.put("indexVersion", properties.getIndexVersion());
            metadata.put("embeddingModel", properties.getEmbeddingModel());

            documents.add(Document.builder()
                    .id(chunkId)
                    .text(toDocumentText(article.getTitle(), chunk))
                    .metadata(metadata)
                    .build());
        }
        return documents;
    }

    public String stableChunkId(String articleId, int chunkIndex) {
        String source = SOURCE_TYPE + ":" + articleId + ":" + chunkIndex
                + ":" + properties.getIndexVersion();
        return UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private String toDocumentText(String articleTitle, RagChunk chunk) {
        StringBuilder text = new StringBuilder("文章标题：")
                .append(articleTitle)
                .append('\n');
        if (StringUtils.hasText(chunk.sectionTitle())) {
            text.append("当前小节：").append(chunk.sectionTitle()).append('\n');
        }
        return text.append("正文：\n").append(chunk.content()).toString();
    }

    public static String formatDateTime(LocalDateTime value) {
        return value == null ? null : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(value);
    }

    private void putIfNotNull(Map<String, Object> metadata, String key, Object value) {
        if (value != null) {
            metadata.put(key, value);
        }
    }
}

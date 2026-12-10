package org.example.aispingboot.rag;

import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.entity.KnowledgeCategory;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RagDocumentFactoryTests {
    @Test
    void createsStableDocumentIdAndScalarMetadata() {
        RagProperties properties = properties();
        RagDocumentFactory factory = new RagDocumentFactory(
                new HtmlArticleChunker(properties), properties);
        KnowledgeArticle article = KnowledgeArticle.builder()
                .id("550e8400-e29b-41d4-a716-446655440001")
                .categoryId(2L)
                .title("考试焦虑调节方法")
                .content("<h2>呼吸调节</h2><p>缓慢呼吸可以帮助身体恢复平稳。</p>")
                .status(1)
                .publishedAt(LocalDateTime.of(2026, 9, 27, 10, 0))
                .updatedAt(LocalDateTime.of(2026, 9, 27, 11, 0))
                .build();
        KnowledgeCategory category = KnowledgeCategory.builder()
                .id(2L)
                .categoryName("情绪管理")
                .build();

        List<Document> first = factory.create(article, category);
        List<Document> second = factory.create(article, category);

        assertThat(first).hasSize(1);
        assertThat(first.get(0).getId()).isEqualTo(second.get(0).getId());
        assertThat(first.get(0).getText()).contains("考试焦虑调节方法", "呼吸调节", "缓慢呼吸");
        first.forEach(document -> {
            Map<String, Object> metadata = document.getMetadata();
            assertThat(metadata)
                    .containsEntry("articleId", article.getId())
                    .containsEntry("categoryId", "2")
                    .containsEntry("status", 1)
                    .containsEntry("sourceType", "knowledge_article")
                    .containsEntry("indexVersion", "v1")
                    .containsEntry("embeddingModel", "BAAI/bge-m3");
            assertThat(metadata.get("chunkId")).isInstanceOf(String.class);
            assertThat(metadata.get("articleId")).isInstanceOf(String.class);
            assertThat(metadata.get("categoryId")).isInstanceOf(String.class);
            assertThat(metadata.get("chunkIndex")).isInstanceOf(Integer.class);
            assertThat(metadata.get("status")).isInstanceOf(Integer.class);
            assertThat(metadata.get("publishedAt")).isInstanceOf(String.class);
            assertThat(metadata.get("articleUpdatedAt")).isInstanceOf(String.class);
            assertThat(metadata.values()).noneMatch(value -> value instanceof Long
                    || value instanceof LocalDateTime
                    || value instanceof UUID
                    || value instanceof Enum<?>
                    || value instanceof List<?>
                    || value instanceof Map<?, ?>);
        });
    }

    private RagProperties properties() {
        RagProperties properties = new RagProperties();
        properties.setEmbeddingModel("BAAI/bge-m3");
        properties.validate();
        return properties;
    }
}

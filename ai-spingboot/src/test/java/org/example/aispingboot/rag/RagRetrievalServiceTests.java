package org.example.aispingboot.rag;

import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.mapper.KnowledgeArticleMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagRetrievalServiceTests {
    @Test
    void rejectsStaleAndOfflineDocumentsAndCapsChunksPerArticle() {
        VectorStore vectorStore = mock(VectorStore.class);
        KnowledgeArticleMapper articleMapper = mock(KnowledgeArticleMapper.class);
        RagProperties properties = properties();
        LocalDateTime currentTime = LocalDateTime.of(2026, 9, 27, 12, 0);
        KnowledgeArticle current = KnowledgeArticle.builder()
                .id("current")
                .status(1)
                .updatedAt(currentTime)
                .build();
        KnowledgeArticle offline = KnowledgeArticle.builder()
                .id("offline")
                .status(2)
                .updatedAt(currentTime)
                .build();

        List<Document> candidates = new ArrayList<>();
        candidates.add(document("current", 0, currentTime, "有效片段一"));
        candidates.add(document("current", 1, currentTime, "有效片段二"));
        candidates.add(document("current", 2, currentTime, "同文章第三片段"));
        candidates.add(document("offline", 0, currentTime, "已下架片段"));
        candidates.add(document("current", 3, currentTime.minusDays(1), "过期片段"));
        when(vectorStore.similaritySearch(any(org.springframework.ai.vectorstore.SearchRequest.class)))
                .thenReturn(candidates);
        when(articleMapper.selectBatchIds(any())).thenReturn(List.of(current, offline));

        @SuppressWarnings("unchecked")
        ObjectProvider<VectorStore> vectorStoreProvider = mock(ObjectProvider.class);
        when(vectorStoreProvider.getObject()).thenReturn(vectorStore);
        RagRetrievalResult result = new RagRetrievalService(
                vectorStoreProvider, articleMapper, properties).retrieve("考试焦虑怎么办");

        assertThat(result.documents()).extracting(Document::getText)
                .containsExactly("有效片段一", "有效片段二");
        assertThat(result.sources()).hasSize(1);
        assertThat(result.sources().get(0).articleId()).isEqualTo("current");
        assertThat(result.candidateCount()).isEqualTo(5);
    }

    @Test
    void diagnosesRawScoresWithoutProductionThresholdAndKeepsCurrentDocuments() {
        VectorStore vectorStore = mock(VectorStore.class);
        KnowledgeArticleMapper articleMapper = mock(KnowledgeArticleMapper.class);
        RagProperties properties = properties();
        LocalDateTime currentTime = LocalDateTime.of(2026, 9, 27, 12, 0);
        KnowledgeArticle current = KnowledgeArticle.builder()
                .id("current")
                .status(1)
                .updatedAt(currentTime)
                .build();
        KnowledgeArticle offline = KnowledgeArticle.builder()
                .id("offline")
                .status(2)
                .updatedAt(currentTime)
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                document("current", 0, currentTime, "有效片段一"),
                document("current", 1, currentTime, "有效片段二"),
                document("current", 2, currentTime, "有效片段三"),
                document("offline", 0, currentTime, "已下架片段"),
                document("current", 3, currentTime.minusDays(1), "过期片段")
        ));
        when(articleMapper.selectBatchIds(any())).thenReturn(List.of(current, offline));

        @SuppressWarnings("unchecked")
        ObjectProvider<VectorStore> vectorStoreProvider = mock(ObjectProvider.class);
        when(vectorStoreProvider.getObject()).thenReturn(vectorStore);
        RagRetrievalService service = new RagRetrievalService(
                vectorStoreProvider, articleMapper, properties);

        List<Document> result = service.diagnoseRawScores("考试焦虑怎么办");

        ArgumentCaptor<SearchRequest> requestCaptor =
                ArgumentCaptor.forClass(SearchRequest.class);
        org.mockito.Mockito.verify(vectorStore).similaritySearch(requestCaptor.capture());
        assertThat(requestCaptor.getValue().getTopK())
                .isEqualTo(properties.getCandidateTopK());
        assertThat(requestCaptor.getValue().getSimilarityThreshold()).isZero();
        assertThat(result).extracting(Document::getText)
                .containsExactly("有效片段一", "有效片段二", "有效片段三");
    }

    private Document document(
            String articleId,
            int chunkIndex,
            LocalDateTime updatedAt,
            String text) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("articleId", articleId);
        metadata.put("articleTitle", "测试文章");
        metadata.put("categoryName", "情绪管理");
        metadata.put("chunkIndex", chunkIndex);
        metadata.put("articleUpdatedAt", RagDocumentFactory.formatDateTime(updatedAt));
        metadata.put("status", 1);
        metadata.put("sourceType", RagDocumentFactory.SOURCE_TYPE);
        metadata.put("indexVersion", "v1");
        metadata.put("embeddingModel", "BAAI/bge-m3");
        return Document.builder()
                .id(java.util.UUID.randomUUID().toString())
                .text(text)
                .metadata(metadata)
                .build();
    }

    private RagProperties properties() {
        RagProperties properties = new RagProperties();
        properties.setEmbeddingModel("BAAI/bge-m3");
        properties.validate();
        return properties;
    }
}

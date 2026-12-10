package org.example.aispingboot.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.rag.RagIndexService;
import org.example.aispingboot.rag.RagProperties;
import org.example.aispingboot.rag.RagRetrievalResult;
import org.example.aispingboot.rag.RagRetrievalService;
import org.example.aispingboot.rag.RagSource;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RagAdminControllerTests {
    @Test
    void returnsOnlySafeMetadataAndRealDocumentScore() {
        RagIndexService indexService = mock(RagIndexService.class);
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        RagAdminController controller = new RagAdminController(
                indexService, retrievalService, properties(), accessService);
        Document document = Document.builder()
                .id("chunk-id")
                .text("不应由诊断响应返回的正文")
                .metadata(Map.of(
                        "articleId", "article-1",
                        "articleTitle", "考试焦虑应对",
                        "categoryName", "情绪管理",
                        "chunkIndex", 2
                ))
                .score(0.8125)
                .build();
        when(retrievalService.retrieve("考试紧张怎么办"))
                .thenReturn(new RagRetrievalResult(
                        List.of(document),
                        List.of(new RagSource(
                                "article-1", "考试焦虑应对", "情绪管理")),
                        4));

        Result<RagAdminController.RagRetrieveTestResponse> response =
                controller.retrieveTest("考试紧张怎么办", request);

        verify(accessService).requireAdmin(request);
        RagAdminController.RagRetrieveTestResponse data = response.getData();
        assertThat(data.query()).isEqualTo("考试紧张怎么办");
        assertThat(data.candidateCount()).isEqualTo(4);
        assertThat(data.hitCount()).isEqualTo(1);
        assertThat(data.durationMs()).isGreaterThanOrEqualTo(0);
        assertThat(data.results()).containsExactly(
                new RagAdminController.RagRetrieveTestItem(
                        "article-1", "考试焦虑应对", "情绪管理", 2, 0.8125));
    }

    @Test
    void rejectsNonAdminBeforeRetrieval() {
        RagIndexService indexService = mock(RagIndexService.class);
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        RagAdminController controller = new RagAdminController(
                indexService, retrievalService, properties(), accessService);
        when(accessService.requireAdmin(request))
                .thenThrow(new BusinessException("无权访问管理员接口"));

        assertThatThrownBy(() -> controller.retrieveTest("测试", request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无权访问管理员接口");
        verify(retrievalService, never()).retrieve("测试");
    }

    @Test
    void reportsUnavailableCandidateCountWhenRetrievalFallsBack() {
        RagIndexService indexService = mock(RagIndexService.class);
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        RagAdminController controller = new RagAdminController(
                indexService, retrievalService, properties(), accessService);
        when(retrievalService.retrieve("测试"))
                .thenThrow(new RuntimeException("vector store unavailable"));

        RagAdminController.RagRetrieveTestResponse data =
                controller.retrieveTest("测试", request).getData();

        assertThat(data.candidateCount()).isNull();
        assertThat(data.hitCount()).isZero();
        assertThat(data.results()).isEmpty();
    }

    @Test
    void returnsRawScoresAndCurrentThresholdDecision() {
        RagIndexService indexService = mock(RagIndexService.class);
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        RagAdminController controller = new RagAdminController(
                indexService, retrievalService, properties(), accessService);
        Document belowThreshold = scoredDocument("article-1", "焦虑管理", 0, 0.64);
        Document atThreshold = scoredDocument("article-2", "睡眠管理", 1, 0.65);
        when(retrievalService.diagnoseRawScores("测试"))
                .thenReturn(List.of(belowThreshold, atThreshold));

        RagAdminController.RagRawScoreResponse data =
                controller.retrieveScores("测试", request).getData();

        verify(accessService).requireAdmin(request);
        assertThat(data.query()).isEqualTo("测试");
        assertThat(data.durationMs()).isGreaterThanOrEqualTo(0);
        assertThat(data.results()).containsExactly(
                new RagAdminController.RagRawScoreItem(
                        "article-1", "焦虑管理", "情绪管理", 0, 0.64, false),
                new RagAdminController.RagRawScoreItem(
                        "article-2", "睡眠管理", "情绪管理", 1, 0.65, true)
        );
    }

    @Test
    void rejectsNonAdminRawScoreRequestBeforeRetrieval() {
        RagIndexService indexService = mock(RagIndexService.class);
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        RagAdminController controller = new RagAdminController(
                indexService, retrievalService, properties(), accessService);
        when(accessService.requireAdmin(request))
                .thenThrow(new BusinessException("无权访问管理员接口"));

        assertThatThrownBy(() -> controller.retrieveScores("测试", request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无权访问管理员接口");
        verify(retrievalService, never()).diagnoseRawScores("测试");
    }

    private Document scoredDocument(
            String articleId,
            String articleTitle,
            int chunkIndex,
            double score) {
        return Document.builder()
                .id(articleId + "-" + chunkIndex)
                .text("不应由诊断响应返回的正文")
                .metadata(Map.of(
                        "articleId", articleId,
                        "articleTitle", articleTitle,
                        "categoryName", "情绪管理",
                        "chunkIndex", chunkIndex
                ))
                .score(score)
                .build();
    }

    private RagProperties properties() {
        RagProperties properties = new RagProperties();
        properties.setEmbeddingModel("BAAI/bge-m3");
        return properties;
    }
}

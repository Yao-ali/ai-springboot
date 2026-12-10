package org.example.aispingboot.mq;

import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.mapper.*;
import org.example.aispingboot.rag.*;
import org.example.aispingboot.redis.RagReindexLockService;
import org.example.aispingboot.controller.RagAdminController;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.beans.factory.ObjectProvider;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RagIndexMqTests {
    private final KnowledgeArticleMapper articles = mock(KnowledgeArticleMapper.class);
    private final KnowledgeCategoryMapper categories = mock(KnowledgeCategoryMapper.class);
    private final RagDocumentFactory documents = mock(RagDocumentFactory.class);
    private final VectorStore vectorStore = mock(VectorStore.class);
    private final Map<String, Document> indexed = new HashMap<>();
    private final AtomicReference<KnowledgeArticle> current = new AtomicReference<>();
    private final RagProperties properties = new RagProperties();

    @Test
    void duplicatePublishedAndUpdatedEventsLeaveOneLatestVector() {
        current.set(KnowledgeArticle.builder().id("article").status(1).content("latest-fixture").build());
        RagIndexConsumer consumer = consumer();
        consumer.handle(event(KnowledgeArticleChangedEvent.EventType.PUBLISHED));
        consumer.handle(event(KnowledgeArticleChangedEvent.EventType.UPDATED));
        assertThat(indexed).hasSize(1);
        assertThat(indexed.get("stable-id").getText()).isEqualTo("latest-fixture");
        verify(vectorStore, times(2)).delete(any(Filter.Expression.class));
    }

    @Test
    void latePublishedEventCannotIndexCurrentlyOfflineArticle() {
        current.set(KnowledgeArticle.builder().id("article").status(2).build());
        consumer().handle(event(KnowledgeArticleChangedEvent.EventType.PUBLISHED));
        assertThat(indexed).isEmpty();
        verify(vectorStore).delete(any(Filter.Expression.class));
        verify(vectorStore, never()).add(anyList());
    }

    @Test
    void offlineAndDeletedRepeatedEventsDeleteSafely() {
        current.set(KnowledgeArticle.builder().id("article").status(2).build());
        RagIndexConsumer consumer = consumer();
        consumer.handle(event(KnowledgeArticleChangedEvent.EventType.OFFLINE));
        current.set(null);
        consumer.handle(event(KnowledgeArticleChangedEvent.EventType.DELETED));
        consumer.handle(event(KnowledgeArticleChangedEvent.EventType.DELETED));
        verify(vectorStore, times(3)).delete(any(Filter.Expression.class));
        assertThat(indexed).isEmpty();
    }

    @Test
    void lateOfflineEventCannotRemoveRepublishedLatestState() {
        current.set(KnowledgeArticle.builder().id("article").status(1).content("republished-fixture").build());
        consumer().handle(event(KnowledgeArticleChangedEvent.EventType.OFFLINE));
        assertThat(indexed.get("stable-id").getText()).isEqualTo("republished-fixture");
    }

    @Test
    void consumerExceptionEscapesForFiniteRetry() {
        RagIndexService failing = mock(RagIndexService.class);
        when(failing.reindexArticle("article")).thenThrow(new IllegalStateException("index unavailable"));
        assertThatThrownBy(() -> new RagIndexConsumer(failing).handle(event(KnowledgeArticleChangedEvent.EventType.UPDATED)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void articleGoingOfflineDuringEmbeddingCannotLeavePublishedVectors() {
        current.set(KnowledgeArticle.builder().id("article").status(1).content("fixture").build());
        RagIndexConsumer consumer = consumer();
        doAnswer(call -> {
            current.set(KnowledgeArticle.builder().id("article").status(2).build());
            return List.of(Document.builder().id("stable-id").text("fixture").build());
        }).when(documents).create(any(), any());
        consumer.handle(event(KnowledgeArticleChangedEvent.EventType.PUBLISHED));
        assertThat(indexed).isEmpty();
        verify(vectorStore, times(2)).delete(any(Filter.Expression.class));
    }

    @Test
    void localEventListenerPublishesMqAndRetainsLatestStateFallback() {
        AsyncEventPublisher publisher = mock(AsyncEventPublisher.class);
        RagIndexService index = mock(RagIndexService.class);
        RagIndexEventListener listener = new RagIndexEventListener(index, properties, publisher);
        listener.handle(new ArticleIndexEvent(ArticleIndexEvent.Action.DELETE, "article",
                KnowledgeArticleChangedEvent.EventType.OFFLINE, null));
        ArgumentCaptor<Runnable> fallback = ArgumentCaptor.forClass(Runnable.class);
        verify(publisher).publishArticle(argThat(e -> e.eventType() == KnowledgeArticleChangedEvent.EventType.OFFLINE),
                fallback.capture());
        verifyNoInteractions(index);
        fallback.getValue().run();
        verify(index).reindexArticle("article");
    }

    @Test
    void publisherErrorDoesNotEscapeArticleBusinessListener() {
        AsyncEventPublisher publisher = mock(AsyncEventPublisher.class);
        doThrow(new IllegalStateException("publisher failure")).when(publisher).publishArticle(any(), any());
        assertThatCode(() -> new RagIndexEventListener(mock(RagIndexService.class), properties, publisher)
                .handle(new ArticleIndexEvent(ArticleIndexEvent.Action.REINDEX, "article")))
                .doesNotThrowAnyException();
    }

    @Test
    void adminReindexStillUsesOriginalIndexService() {
        RagIndexService index = mock(RagIndexService.class);
        KnowledgeAccessService access = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        RagReindexResult result = new RagReindexResult(1, 2, 1, 0, 10);
        when(index.reindexAllPublishedArticles()).thenReturn(result);
        RagAdminController controller = new RagAdminController(index, mock(RagRetrievalService.class), properties, access);
        assertThat(controller.reindex(request).getData()).isEqualTo(result);
        verify(access).requireAdmin(request);
        verify(index).reindexAllPublishedArticles();
    }

    @SuppressWarnings("unchecked")
    private RagIndexConsumer consumer() {
        ObjectProvider<VectorStore> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(vectorStore);
        when(articles.selectById("article")).thenAnswer(call -> current.get());
        doAnswer(call -> { indexed.clear(); return null; }).when(vectorStore).delete(any(Filter.Expression.class));
        when(documents.create(any(), any())).thenAnswer(call -> List.of(Document.builder()
                .id("stable-id").text(((KnowledgeArticle)call.getArgument(0)).getContent()).build()));
        doAnswer(call -> {
            for (Document doc : (List<Document>) call.getArgument(0)) { indexed.put(doc.getId(), doc); }
            return null;
        }).when(vectorStore).add(anyList());
        return new RagIndexConsumer(new RagIndexService(articles, categories, provider,
                documents, properties, mock(RagReindexLockService.class)));
    }

    private KnowledgeArticleChangedEvent event(KnowledgeArticleChangedEvent.EventType type) {
        return KnowledgeArticleChangedEvent.create("article", type, null);
    }
}

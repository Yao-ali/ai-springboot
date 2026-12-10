package org.example.aispingboot.rag;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.example.aispingboot.DTO.response.ArticleResponseDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ArticleRagSyncAspectTests {
    @AfterEach
    void clearTransactionState() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void publishesOnlyAfterCommitWhenTransactionIsActive() throws Throwable {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        ArticleResponseDTO article = new ArticleResponseDTO();
        article.setId("article-1");
        article.setStatus(1);
        when(joinPoint.proceed()).thenReturn(article);
        Signature signature = mock(Signature.class);
        when(signature.getName()).thenReturn("updateArticle");
        when(joinPoint.getSignature()).thenReturn(signature);
        ArticleRagSyncAspect aspect = new ArticleRagSyncAspect(publisher);

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        aspect.synchronizeUpdatedArticle(joinPoint);

        verify(publisher, never()).publishEvent(new ArticleIndexEvent(
                ArticleIndexEvent.Action.REINDEX, "article-1"));
        for (TransactionSynchronization synchronization
                : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        verify(publisher).publishEvent(new ArticleIndexEvent(
                ArticleIndexEvent.Action.REINDEX, "article-1"));
    }

    @Test
    void publishUpdateOfflineAndDeleteProduceExpectedEventsOnlyAfterSuccess() throws Throwable {
        String[] methods = {"updateArticleStatus", "updateArticle", "deleteArticle", "createArticle"};
        org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType[] types = {
                org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.PUBLISHED,
                org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.UPDATED,
                org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.DELETED,
                org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.DRAFT_SAVED};
        for (int index = 0; index < methods.length; index++) {
            String method = methods[index];
            ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
            ArticleRagSyncAspect aspect = new ArticleRagSyncAspect(publisher);
            ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
            Signature signature = mock(Signature.class);
            when(signature.getName()).thenReturn(method);
            when(point.getSignature()).thenReturn(signature);
            when(point.getArgs()).thenReturn(new Object[] {"article"});
            ArticleResponseDTO article = new ArticleResponseDTO();
            article.setId("article");
            int status = method.equals("createArticle") ? 0 : 1;
            article.setStatus(status);
            when(point.proceed()).thenReturn(article);
            if (method.equals("deleteArticle")) { aspect.synchronizeDeletedArticle(point); }
            else if (method.equals("createArticle")) { aspect.synchronizeCreatedDraft(point); }
            else { aspect.synchronizeUpdatedArticle(point); }
            ArticleIndexEvent.Action action = method.equals("deleteArticle") || method.equals("createArticle")
                    ? ArticleIndexEvent.Action.DELETE : ArticleIndexEvent.Action.REINDEX;
            verify(publisher).publishEvent(new ArticleIndexEvent(action, "article", types[index], null));
        }
    }

    @Test
    void offlineProducesDeleteActionAndOfflineType() throws Throwable {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
        Signature signature = mock(Signature.class);
        when(signature.getName()).thenReturn("updateArticleStatus");
        when(point.getSignature()).thenReturn(signature);
        ArticleResponseDTO article = new ArticleResponseDTO();
        article.setId("article"); article.setStatus(2);
        when(point.proceed()).thenReturn(article);
        new ArticleRagSyncAspect(publisher).synchronizeUpdatedArticle(point);
        verify(publisher).publishEvent(new ArticleIndexEvent(ArticleIndexEvent.Action.DELETE, "article",
                org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.OFFLINE, null));
    }

    @Test
    void databaseFailureDoesNotPublishAnyEvent() throws Throwable {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
        when(point.proceed()).thenThrow(new IllegalStateException("database failed"));
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> new ArticleRagSyncAspect(publisher).synchronizeUpdatedArticle(point))
                .isInstanceOf(IllegalStateException.class);
        org.mockito.Mockito.verifyNoInteractions(publisher);
    }
}

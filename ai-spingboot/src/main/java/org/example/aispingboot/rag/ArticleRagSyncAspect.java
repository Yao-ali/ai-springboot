package org.example.aispingboot.rag;

import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.example.aispingboot.DTO.response.ArticleResponseDTO;
import org.example.aispingboot.enumClass.ArticleStatus;
import org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 100)
@RequiredArgsConstructor
public class ArticleRagSyncAspect {
    private final ApplicationEventPublisher eventPublisher;

    @Around("execution(* org.example.aispingboot.service.KnowledgeArticleService.createArticle(..))")
    public Object synchronizeCreatedDraft(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        if (result instanceof ArticleResponseDTO article) {
            publishAfterCommit(new ArticleIndexEvent(
                    ArticleIndexEvent.Action.DELETE, article.getId(),
                    EventType.DRAFT_SAVED, article.getUpdatedAt()));
        }
        return result;
    }

    @Around("execution(* org.example.aispingboot.service.KnowledgeArticleService.updateArticle(..)) || "
            + "execution(* org.example.aispingboot.service.KnowledgeArticleService.updateArticleStatus(..))")
    public Object synchronizeUpdatedArticle(ProceedingJoinPoint joinPoint) throws Throwable {
        Object result = joinPoint.proceed();
        if (result instanceof ArticleResponseDTO article) {
            ArticleIndexEvent.Action action = ArticleStatus.PUBLISHED.getCode().equals(article.getStatus())
                    ? ArticleIndexEvent.Action.REINDEX
                    : ArticleIndexEvent.Action.DELETE;
            boolean statusChange = "updateArticleStatus".equals(joinPoint.getSignature().getName());
            EventType type = action == ArticleIndexEvent.Action.REINDEX
                    ? (statusChange ? EventType.PUBLISHED : EventType.UPDATED)
                    : (ArticleStatus.OFFLINE.getCode().equals(article.getStatus())
                        ? EventType.OFFLINE : EventType.DRAFT_SAVED);
            publishAfterCommit(new ArticleIndexEvent(action, article.getId(), type, article.getUpdatedAt()));
        }
        return result;
    }

    @Around("execution(* org.example.aispingboot.service.KnowledgeArticleService.deleteArticle(..))")
    public Object synchronizeDeletedArticle(ProceedingJoinPoint joinPoint) throws Throwable {
        String articleId = String.valueOf(joinPoint.getArgs()[0]);
        Object result = joinPoint.proceed();
        publishAfterCommit(new ArticleIndexEvent(
                ArticleIndexEvent.Action.DELETE, articleId, EventType.DELETED, null));
        return result;
    }

    private void publishAfterCommit(ArticleIndexEvent event) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    eventPublisher.publishEvent(event);
                }
            });
            return;
        }
        eventPublisher.publishEvent(event);
    }
}

package org.example.aispingboot.rag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.mq.AsyncEventPublisher;
import org.example.aispingboot.mq.KnowledgeArticleChangedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RagIndexEventListener {
    private final RagIndexService indexService;
    private final RagProperties properties;
    private final AsyncEventPublisher eventPublisher;

    @EventListener
    public void handle(ArticleIndexEvent event) {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            KnowledgeArticleChangedEvent message = KnowledgeArticleChangedEvent.create(
                    event.articleId(), event.eventType(), event.articleUpdatedAt());
            eventPublisher.publishArticle(message, () -> indexService.reindexArticle(event.articleId()));
        } catch (Exception error) {
            log.warn("RAG增量同步失败 action={}, articleId={}, errorType={}",
                    event.action(), event.articleId(), error.getClass().getSimpleName());
        }
    }
}

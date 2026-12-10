package org.example.aispingboot.rag;

public record ArticleIndexEvent(Action action, String articleId,
        org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType eventType,
        java.time.LocalDateTime articleUpdatedAt) {
    public ArticleIndexEvent(Action action, String articleId) {
        this(action, articleId, action == Action.REINDEX
                ? org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.UPDATED
                : org.example.aispingboot.mq.KnowledgeArticleChangedEvent.EventType.OFFLINE, null);
    }
    public enum Action {
        REINDEX,
        DELETE
    }
}

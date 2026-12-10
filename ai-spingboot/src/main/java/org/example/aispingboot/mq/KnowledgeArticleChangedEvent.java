package org.example.aispingboot.mq;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record KnowledgeArticleChangedEvent(
        String eventId, String articleId, EventType eventType,
        LocalDateTime articleUpdatedAt, Instant occurredAt) {
    public enum EventType { DRAFT_SAVED, PUBLISHED, UPDATED, OFFLINE, DELETED }
    public static KnowledgeArticleChangedEvent create(
            String articleId, EventType eventType, LocalDateTime updatedAt) {
        return new KnowledgeArticleChangedEvent(UUID.randomUUID().toString(),
                articleId, eventType, updatedAt, Instant.now());
    }
}

package org.example.aispingboot.mq;

import java.time.Instant;
import java.util.UUID;

public record ConsultationCompletedEvent(
        String eventId, String eventType, Long userId, Long sessionId,
        Long userMessageId, Long assistantMessageId, Instant occurredAt) {
    public static ConsultationCompletedEvent create(
            Long userId, Long sessionId, Long userMessageId, Long assistantMessageId) {
        return new ConsultationCompletedEvent(UUID.randomUUID().toString(),
                "CONSULTATION_COMPLETED", userId, sessionId,
                userMessageId, assistantMessageId, Instant.now());
    }
}

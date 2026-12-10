package org.example.aispingboot.mq;

public final class RabbitMqConstants {
    public static final String EXCHANGE = "mental-health.events";
    public static final String EMOTION_QUEUE = "mental-health.emotion-analysis.queue";
    public static final String RAG_QUEUE = "mental-health.rag-index.queue";
    public static final String EMOTION_DLQ = "mental-health.emotion-analysis.dlq";
    public static final String RAG_DLQ = "mental-health.rag-index.dlq";
    public static final String CONSULTATION_COMPLETED = "consultation.completed";
    public static final String ARTICLE_CHANGED = "knowledge.article.changed";
    private RabbitMqConstants() { }
}

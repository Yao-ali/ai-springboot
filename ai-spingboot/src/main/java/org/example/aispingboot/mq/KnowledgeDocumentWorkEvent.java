package org.example.aispingboot.mq;

/** Only opaque identifiers are sent over RabbitMQ. */
public record KnowledgeDocumentWorkEvent(String documentId, String taskToken) {}

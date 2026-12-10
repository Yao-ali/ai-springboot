package org.example.aispingboot.mq;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.task.TaskExecutor;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AsyncEventPublisherTests {
    private final RabbitTemplate template = mock(RabbitTemplate.class);
    private final Runnable fallback = mock(Runnable.class);
    private final ConsultationCompletedEvent event = ConsultationCompletedEvent.create(1L, 2L, 3L, 4L);

    @Test
    void submissionDoesNotWaitForBrokerOrConsumer() {
        TaskExecutor executor = mock(TaskExecutor.class);
        new AsyncEventPublisher(template, executor, Runnable::run).publishConsultation(event, fallback);
        verify(executor).execute(any());
        verify(template, never()).convertAndSend(anyString(), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
        verifyNoInteractions(fallback);
    }

    @Test
    void sendFailureInvokesLocalFallbackWithoutEscaping() {
        doThrow(new AmqpException("unavailable")).when(template).convertAndSend(
                anyString(), anyString(), any(Object.class), any(MessagePostProcessor.class), any(CorrelationData.class));
        assertThatCode(() -> publisher().publishConsultation(event, fallback)).doesNotThrowAnyException();
        verify(fallback).run();
    }

    @Test
    void nackInvokesFallbackOnce() {
        mockConfirm(false, false);
        publisher().publishConsultation(event, fallback);
        verify(fallback, times(1)).run();
    }

    @Test
    void unroutableReturnInvokesFallbackDespiteAck() {
        mockConfirm(true, true);
        publisher().publishConsultation(event, fallback);
        verify(fallback).run();
    }

    @Test
    void ackSetsPersistentMessageAndDoesNotRunFallback() throws Exception {
        mockConfirm(true, false);
        publisher().publishConsultation(event, fallback);
        ArgumentCaptor<MessagePostProcessor> processor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        verify(template).convertAndSend(eq(RabbitMqConstants.EXCHANGE),
                eq(RabbitMqConstants.CONSULTATION_COMPLETED), eq(event), processor.capture(), any(CorrelationData.class));
        Message message = processor.getValue().postProcessMessage(new Message(new byte[0]));
        assertThat(message.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(message.getMessageProperties().getMessageId()).isEqualTo(event.eventId());
        verifyNoInteractions(fallback);
    }

    @Test
    void executorRejectionDoesNotFailPrimaryBusiness() {
        TaskExecutor rejected = task -> { throw new IllegalStateException("saturated"); };
        new AsyncEventPublisher(template, rejected, Runnable::run).publishConsultation(event, fallback);
        verify(fallback).run();
    }

    @Test
    void fallbackFailureAndFallbackSchedulingFailureAreContained() {
        doThrow(new IllegalStateException("local failure")).when(fallback).run();
        TaskExecutor rejected = task -> { throw new IllegalStateException("saturated"); };
        assertThatCode(() -> new AsyncEventPublisher(template, rejected, Runnable::run)
                .publishConsultation(event, fallback)).doesNotThrowAnyException();
        assertThatCode(() -> new AsyncEventPublisher(template, rejected, rejected)
                .publishConsultation(event, fallback)).doesNotThrowAnyException();
    }

    @Test
    void articleUsesOnlyArticleRoutingKey() {
        mockConfirm(true, false);
        KnowledgeArticleChangedEvent article = new KnowledgeArticleChangedEvent(
                "event-id", "article-id", KnowledgeArticleChangedEvent.EventType.PUBLISHED, null, Instant.now());
        publisher().publishArticle(article, fallback);
        verify(template).convertAndSend(eq(RabbitMqConstants.EXCHANGE), eq(RabbitMqConstants.ARTICLE_CHANGED),
                eq(article), any(MessagePostProcessor.class), any(CorrelationData.class));
    }

    private AsyncEventPublisher publisher() {
        return new AsyncEventPublisher(template, Runnable::run, Runnable::run);
    }

    private void mockConfirm(boolean ack, boolean returned) {
        doAnswer(call -> {
            CorrelationData data = call.getArgument(4);
            if (returned) {
                data.setReturned(new ReturnedMessage(new Message(new byte[0]), 312,
                        "NO_ROUTE", RabbitMqConstants.EXCHANGE, RabbitMqConstants.CONSULTATION_COMPLETED));
            }
            data.getFuture().complete(new CorrelationData.Confirm(ack, null));
            return null;
        }).when(template).convertAndSend(anyString(), anyString(), any(Object.class),
                any(MessagePostProcessor.class), any(CorrelationData.class));
    }
}

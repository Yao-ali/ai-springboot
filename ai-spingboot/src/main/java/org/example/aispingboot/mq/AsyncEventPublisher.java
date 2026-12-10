package org.example.aispingboot.mq;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class AsyncEventPublisher {
    private final RabbitTemplate rabbitTemplate;
    private final TaskExecutor publisherExecutor;
    private final TaskExecutor fallbackExecutor;
    public AsyncEventPublisher(RabbitTemplate rabbitTemplate,
            @Qualifier("mqPublisherExecutor") TaskExecutor publisherExecutor,
            @Qualifier("applicationTaskExecutor") TaskExecutor fallbackExecutor) {
        this.rabbitTemplate = rabbitTemplate;
        this.publisherExecutor = publisherExecutor;
        this.fallbackExecutor = fallbackExecutor;
        rabbitTemplate.setMandatory(true);
    }
    public void publishConsultation(ConsultationCompletedEvent event, Runnable fallback) {
        submit(event.eventId(), event.eventType(), RabbitMqConstants.CONSULTATION_COMPLETED, event, fallback);
    }
    public void publishArticle(KnowledgeArticleChangedEvent event, Runnable fallback) {
        submit(event.eventId(), event.eventType().name(), RabbitMqConstants.ARTICLE_CHANGED, event, fallback);
    }
    private void submit(String eventId, String eventType, String routingKey, Object event, Runnable fallback) {
        AtomicBoolean recovered = new AtomicBoolean();
        try {
            publisherExecutor.execute(() -> send(eventId, eventType, routingKey, event, fallback, recovered));
        } catch (RuntimeException error) {
            recover(eventId, eventType, fallback, recovered);
        }
    }
    private void send(String eventId, String eventType, String routingKey, Object event,
            Runnable fallback, AtomicBoolean recovered) {
        CorrelationData correlation = new CorrelationData(eventId);
        try {
            rabbitTemplate.convertAndSend(RabbitMqConstants.EXCHANGE, routingKey, event, message -> {
                message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                message.getMessageProperties().setMessageId(eventId);
                return message;
            }, correlation);
            correlation.getFuture().orTimeout(5, TimeUnit.SECONDS).whenComplete((confirm, error) -> {
                if (error != null || !confirm.isAck() || correlation.getReturned() != null) {
                    recover(eventId, eventType, fallback, recovered);
                } else {
                    log.info("RabbitMQ发布确认 eventId={}, eventType={}", eventId, eventType);
                }
            });
        } catch (RuntimeException error) {
            recover(eventId, eventType, fallback, recovered);
        }
    }
    private void recover(String eventId, String eventType, Runnable fallback, AtomicBoolean recovered) {
        if (!recovered.compareAndSet(false, true)) { return; }
        log.warn("RabbitMQ发布失败或确认超时，启动本地异步fallback eventId={}, eventType={}", eventId, eventType);
        try {
            fallbackExecutor.execute(() -> {
                try { fallback.run(); }
                catch (RuntimeException error) {
                    log.warn("RabbitMQ本地fallback失败 eventId={}, eventType={}, errorType={}",
                            eventId, eventType, error.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException error) {
            log.warn("RabbitMQ本地fallback调度失败，需人工恢复 eventId={}, eventType={}", eventId, eventType);
        }
    }
}

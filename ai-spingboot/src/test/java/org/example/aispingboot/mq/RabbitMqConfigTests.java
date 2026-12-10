package org.example.aispingboot.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.aopalliance.intercept.MethodInterceptor;
import org.example.aispingboot.config.RabbitMqConfig;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.aop.framework.ProxyFactory;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class RabbitMqConfigTests {
    private final RabbitMqConfig config = new RabbitMqConfig();

    @Test
    void topologyHasOneDurableTopicExchangeTwoQueuesTwoDlqs() {
        Declarables topology = config.mentalHealthTopology();
        List<Exchange> exchanges = topology.getDeclarablesByType(Exchange.class);
        assertThat(exchanges).hasSize(1);
        assertThat(exchanges.get(0).getName()).isEqualTo(RabbitMqConstants.EXCHANGE);
        assertThat(exchanges.get(0).getType()).isEqualTo("topic");
        assertThat(exchanges.get(0).isDurable()).isTrue();
        List<Queue> queues = topology.getDeclarablesByType(Queue.class);
        assertThat(queues).hasSize(4).allMatch(Queue::isDurable);
        assertThat(queues).allMatch(queue -> !queue.isAutoDelete());
        Queue emotion = queues.stream().filter(q -> q.getName().equals(RabbitMqConstants.EMOTION_QUEUE))
                .findFirst().orElseThrow();
        Queue rag = queues.stream().filter(q -> q.getName().equals(RabbitMqConstants.RAG_QUEUE))
                .findFirst().orElseThrow();
        assertThat(emotion.getArguments()).containsEntry("x-dead-letter-exchange", "")
                .containsEntry("x-dead-letter-routing-key", RabbitMqConstants.EMOTION_DLQ);
        assertThat(rag.getArguments()).containsEntry("x-dead-letter-routing-key", RabbitMqConstants.RAG_DLQ);
        assertThat(topology.getDeclarablesByType(Binding.class)).extracting(Binding::getRoutingKey)
                .containsExactlyInAnyOrder(RabbitMqConstants.CONSULTATION_COMPLETED, RabbitMqConstants.ARTICLE_CHANGED);
    }

    @Test
    void eventPayloadsContainOnlyAllowlistedFieldsAndRoundTripJson() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Jackson2JsonMessageConverter converter = config.rabbitJsonMessageConverter(mapper);
        ConsultationCompletedEvent event = ConsultationCompletedEvent.create(1L, 2L, 3L, 4L);
        Message message = converter.toMessage(event, new MessageProperties());
        assertThat(message.getMessageProperties().getContentType()).isEqualTo("application/json");
        Map<?, ?> payload = mapper.readValue(message.getBody(), Map.class);
        assertThat(payload.keySet().stream().map(Object::toString).toList()).containsExactlyInAnyOrder(
                "eventId", "eventType", "userId", "sessionId", "userMessageId", "assistantMessageId", "occurredAt");
        assertThat(converter.fromMessage(message)).isEqualTo(event);
        KnowledgeArticleChangedEvent article = KnowledgeArticleChangedEvent.create(
                "article", KnowledgeArticleChangedEvent.EventType.UPDATED, java.time.LocalDateTime.now());
        Message articleMessage = converter.toMessage(article, new MessageProperties());
        Map<?, ?> articlePayload = mapper.readValue(articleMessage.getBody(), Map.class);
        assertThat(articlePayload.keySet().stream().map(Object::toString).toList()).containsExactlyInAnyOrder(
                "eventId", "articleId", "eventType", "articleUpdatedAt", "occurredAt");
        assertThat(converter.fromMessage(articleMessage)).isEqualTo(article);
    }

    public interface FailingListener { void handle(com.rabbitmq.client.Channel channel, Message message); }

    @Test
    void actualRetryInterceptorAttemptsFourTimesThenRejectsWithoutRequeue() {
        AtomicInteger attempts = new AtomicInteger();
        FailingListener target = (channel, message) -> { attempts.incrementAndGet(); throw new IllegalStateException("failure"); };
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.addAdvice(config.rabbitConsumerRetryAdvice());
        FailingListener listener = (FailingListener) proxy.getProxy();
        assertThatThrownBy(() -> listener.handle(null, new Message(new byte[0])))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(attempts.get()).isEqualTo(4);
    }
}

package org.example.aispingboot.document;

import org.example.aispingboot.mq.KnowledgeDocumentWorkEvent;
import org.example.aispingboot.mq.RabbitMqConstants;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableRabbit
@EnableScheduling
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
class DocumentJobQueue {
    static final String QUEUE = "mental-health.document.work.queue";
    static final String DEAD = "mental-health.document.work.dlq";
    static final String KEY = "knowledge.document.work";

    @Bean
    Declarables documentTopology() {
        Queue queue = QueueBuilder.durable(QUEUE).deadLetterExchange("").deadLetterRoutingKey(DEAD).build();
        TopicExchange exchange = new TopicExchange(RabbitMqConstants.EXCHANGE, true, false);
        return new Declarables(queue, QueueBuilder.durable(DEAD).build(), BindingBuilder.bind(queue).to(exchange).with(KEY));
    }

    @Bean(defaultCandidate = false)
    SimpleRabbitListenerContainerFactory documentListenerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer, ConnectionFactory connectionFactory,
            Jackson2JsonMessageConverter converter) {
        var factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setMessageConverter(converter);
        factory.setAdviceChain();
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(1);
        factory.setPrefetchCount(1);
        factory.setDefaultRequeueRejected(false);
        factory.setMissingQueuesFatal(false);
        factory.setContainerCustomizer(container -> container.setPossibleAuthenticationFailureFatal(false));
        return factory;
    }
}

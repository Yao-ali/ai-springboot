package org.example.aispingboot.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.aopalliance.intercept.MethodInterceptor;
import org.example.aispingboot.mq.RabbitMqConstants;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Slf4j
@Configuration
public class RabbitMqConfig {
    @Bean
    public Declarables mentalHealthTopology() {
        TopicExchange exchange = new TopicExchange(RabbitMqConstants.EXCHANGE, true, false);
        Queue emotion = mainQueue(RabbitMqConstants.EMOTION_QUEUE, RabbitMqConstants.EMOTION_DLQ);
        Queue rag = mainQueue(RabbitMqConstants.RAG_QUEUE, RabbitMqConstants.RAG_DLQ);
        return new Declarables(exchange, emotion, rag,
                QueueBuilder.durable(RabbitMqConstants.EMOTION_DLQ).build(),
                QueueBuilder.durable(RabbitMqConstants.RAG_DLQ).build(),
                BindingBuilder.bind(emotion).to(exchange).with(RabbitMqConstants.CONSULTATION_COMPLETED),
                BindingBuilder.bind(rag).to(exchange).with(RabbitMqConstants.ARTICLE_CHANGED));
    }
    private Queue mainQueue(String name, String dlq) {
        // Dead letters use the existing default exchange, without extra business exchanges.
        return QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(dlq).build();
    }
    @Bean
    public Jackson2JsonMessageConverter rabbitJsonMessageConverter(ObjectMapper mapper) {
        return new Jackson2JsonMessageConverter(mapper.copy(), "org.example.aispingboot.mq");
    }
    @Bean
    public MethodInterceptor rabbitConsumerRetryAdvice() {
        return RetryInterceptorBuilder.stateless().maxAttempts(4)
                .backOffOptions(1000, 3.0, 10000)
                .recoverer((message, cause) -> {
                    log.warn("RabbitMQ消费重试耗尽 messageId={}, queue={}",
                            message.getMessageProperties().getMessageId(),
                            message.getMessageProperties().getConsumerQueue());
                    // Do not attach exceptions or message bodies that may contain provider data.
                    throw new AmqpRejectAndDontRequeueException("RabbitMQ消费重试耗尽");
                }).build();
    }
    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory,
            Jackson2JsonMessageConverter rabbitJsonMessageConverter,
            MethodInterceptor rabbitConsumerRetryAdvice) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setMessageConverter(rabbitJsonMessageConverter);
        factory.setAdviceChain(rabbitConsumerRetryAdvice);
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(1);
        factory.setPrefetchCount(1);
        factory.setMissingQueuesFatal(false);
        factory.setContainerCustomizer(container -> container.setPossibleAuthenticationFailureFatal(false));
        factory.setDefaultRequeueRejected(false);
        factory.setErrorHandler(error -> {
            log.warn("RabbitMQ消费拒绝 errorType={}", error.getClass().getSimpleName());
            throw new AmqpRejectAndDontRequeueException("RabbitMQ消费失败");
        });
        return factory;
    }
    @Bean
    public RabbitAdmin rabbitAdmin(ConnectionFactory connectionFactory) {
        RabbitAdmin admin = new RabbitAdmin(connectionFactory);
        admin.setIgnoreDeclarationExceptions(true);
        return admin;
    }
    @Bean(name = "mqPublisherExecutor", defaultCandidate = false)
    public ThreadPoolTaskExecutor mqPublisherExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("mq-publish-");
        return executor;
    }
}

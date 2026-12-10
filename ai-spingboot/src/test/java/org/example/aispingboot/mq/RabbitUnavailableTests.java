package org.example.aispingboot.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.aispingboot.config.RabbitMqConfig;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import java.net.ConnectException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RabbitUnavailableTests {
    @Test
    void missingBrokerDoesNotMakeListenerStartupFatal() {
        ConnectionFactory unavailable = mock(ConnectionFactory.class);
        when(unavailable.createConnection()).thenThrow(new AmqpConnectException(new ConnectException("unavailable")));
        RabbitMqConfig config = new RabbitMqConfig();
        var factory = config.rabbitListenerContainerFactory(
                mock(SimpleRabbitListenerContainerFactoryConfigurer.class), unavailable,
                config.rabbitJsonMessageConverter(new ObjectMapper().findAndRegisterModules()),
                config.rabbitConsumerRetryAdvice());
        SimpleMessageListenerContainer container = factory.createListenerContainer();
        container.setConnectionFactory(unavailable);
        container.setQueueNames(RabbitMqConstants.EMOTION_QUEUE);
        container.setMessageListener((org.springframework.amqp.core.MessageListener) message -> { });
        container.setConsumerStartTimeout(100);
        container.setRecoveryInterval(100);
        container.setDeclarationRetries(0);
        try {
            assertThatCode(container::start).doesNotThrowAnyException();
            assertThat(container.isRunning()).isTrue();
        } finally {
            container.stop();
        }
    }
}

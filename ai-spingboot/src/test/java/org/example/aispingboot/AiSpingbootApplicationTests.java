package org.example.aispingboot;

import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "rag.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.dynamic=false",
        "spring.ai.vectorstore.qdrant.host=203.0.113.1",
        "spring.ai.openai.api-key=test-only-key"
})
class AiSpingbootApplicationTests {
    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void disabledRagStartsWithoutQdrantVectorStore() {
        assertThat(applicationContext.getBeansOfType(VectorStore.class)).isEmpty();
        assertThat(applicationContext.getBean("applicationTaskExecutor"))
                .isInstanceOf(org.springframework.core.task.AsyncTaskExecutor.class);
    }

}

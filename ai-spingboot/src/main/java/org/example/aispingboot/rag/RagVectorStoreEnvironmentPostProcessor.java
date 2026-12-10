package org.example.aispingboot.rag;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * Prevents Qdrant auto-configuration from creating a client when the RAG
 * feature flag is disabled. Spring AI 1.0.0 enables Qdrant when its vector
 * store type is absent, so skipping calls in the advisor alone is not enough.
 */
public class RagVectorStoreEnvironmentPostProcessor
        implements EnvironmentPostProcessor, Ordered {
    private static final String PROPERTY_SOURCE_NAME = "ragFeatureFlagVectorStoreOverride";

    @Override
    public void postProcessEnvironment(
            ConfigurableEnvironment environment,
            SpringApplication application) {
        if (!environment.getProperty("rag.enabled", Boolean.class, true)) {
            environment.getPropertySources().addFirst(new MapPropertySource(
                    PROPERTY_SOURCE_NAME,
                    Map.of("spring.ai.vectorstore.type", "disabled")
            ));
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}

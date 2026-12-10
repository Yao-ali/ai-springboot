package org.example.aispingboot.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "redis-feature")
public class RedisFeatureProperties {
    private RateLimit rateLimit = new RateLimit();
    private RagLock ragLock = new RagLock();
    private KnowledgeCache knowledgeCache = new KnowledgeCache();

    @PostConstruct
    void validate() {
        if (rateLimit.maxRequests <= 0 || rateLimit.windowSeconds <= 0) {
            throw new IllegalStateException("Redis限流次数和窗口必须为正数");
        }
        if (isBlank(rateLimit.keyPrefix)) {
            throw new IllegalStateException("Redis限流key前缀不能为空");
        }
        if (ragLock.ttlSeconds <= 0 || isBlank(ragLock.key)) {
            throw new IllegalStateException("RAG锁key不能为空且TTL必须为正数");
        }
        if (knowledgeCache.ttlMinutes <= 0 || isBlank(knowledgeCache.key)) {
            throw new IllegalStateException("知识分类缓存key不能为空且TTL必须为正数");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Data
    public static class RateLimit {
        private boolean enabled = true;
        private String keyPrefix = "mental-health:rate:ai-chat:";
        private int maxRequests = 3;
        private int windowSeconds = 10;
    }

    @Data
    public static class RagLock {
        private String key = "mental-health:lock:rag-reindex";
        private int ttlSeconds = 600;
    }

    @Data
    public static class KnowledgeCache {
        private boolean enabled = true;
        private String key = "mental-health:cache:knowledge-category-tree";
        private int ttlMinutes = 30;
    }
}

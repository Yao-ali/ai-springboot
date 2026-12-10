package org.example.aispingboot.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.config.RedisFeatureProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiChatRateLimiter {
    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>("""
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final RedisFeatureProperties properties;

    public boolean isAllowed(Long userId) {
        RedisFeatureProperties.RateLimit config = properties.getRateLimit();
        if (!config.isEnabled()) {
            return true;
        }

        String key = config.getKeyPrefix() + userId;
        try {
            Long count = redisTemplate.execute(
                    INCREMENT_SCRIPT,
                    List.of(key),
                    String.valueOf(config.getWindowSeconds())
            );
            return count == null || count <= config.getMaxRequests();
        } catch (RuntimeException error) {
            log.warn("AI聊天限流Redis访问失败，当前请求降级放行 userId={}, errorType={}",
                    userId, error.getClass().getSimpleName());
            return true;
        }
    }
}

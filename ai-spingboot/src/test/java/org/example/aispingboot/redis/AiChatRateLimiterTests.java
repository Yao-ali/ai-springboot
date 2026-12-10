package org.example.aispingboot.redis;

import org.example.aispingboot.config.RedisFeatureProperties;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class AiChatRateLimiterTests {
    @Test
    void allowsFirstThreeRequestsAndRejectsFourth() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenReturn(1L, 2L, 3L, 4L);
        AiChatRateLimiter limiter = new AiChatRateLimiter(redisTemplate, properties());

        assertThat(limiter.isAllowed(12L)).isTrue();
        assertThat(limiter.isAllowed(12L)).isTrue();
        assertThat(limiter.isAllowed(12L)).isTrue();
        assertThat(limiter.isAllowed(12L)).isFalse();
    }

    @Test
    void allowsAgainWhenCounterResetsAfterTtl() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenReturn(4L, 1L);
        AiChatRateLimiter limiter = new AiChatRateLimiter(redisTemplate, properties());

        assertThat(limiter.isAllowed(12L)).isFalse();
        assertThat(limiter.isAllowed(12L)).isTrue();
    }

    @Test
    void failsOpenWhenRedisIsUnavailable() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        AiChatRateLimiter limiter = new AiChatRateLimiter(redisTemplate, properties());

        assertThat(limiter.isAllowed(12L)).isTrue();
    }

    private RedisFeatureProperties properties() {
        RedisFeatureProperties properties = new RedisFeatureProperties();
        properties.getRateLimit().setEnabled(true);
        properties.getRateLimit().setMaxRequests(3);
        properties.getRateLimit().setWindowSeconds(10);
        return properties;
    }
}

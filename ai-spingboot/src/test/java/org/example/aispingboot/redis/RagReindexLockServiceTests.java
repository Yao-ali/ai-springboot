package org.example.aispingboot.redis;

import org.example.aispingboot.config.RedisFeatureProperties;
import org.example.aispingboot.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class RagReindexLockServiceTests {
    @Test
    void firstRequestAcquiresLockRunsActionAndReleasesIt() {
        TestFixture fixture = fixture();
        when(fixture.valueOperations.setIfAbsent(
                eq("mental-health:lock:rag-reindex"),
                anyString(),
                eq(Duration.ofSeconds(600))))
                .thenReturn(true);
        when(fixture.redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenReturn(1L);

        String result = fixture.service.executeWithLock(() -> "done");

        assertThat(result).isEqualTo("done");
        verify(fixture.redisTemplate).execute(any(RedisScript.class), anyList(), any());
    }

    @Test
    void secondRequestIsRejectedImmediatelyWhenLockIsHeld() {
        TestFixture fixture = fixture();
        when(fixture.valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(false);
        AtomicBoolean actionCalled = new AtomicBoolean(false);

        assertThatThrownBy(() -> fixture.service.executeWithLock(() -> {
            actionCalled.set(true);
            return "unexpected";
        }))
                .isInstanceOf(BusinessException.class)
                .hasMessage("知识库索引正在重建，请稍后再试");
        assertThat(actionCalled).isFalse();
        verify(fixture.redisTemplate, never())
                .execute(any(RedisScript.class), anyList(), any());
    }

    @Test
    void nonOwnerTokenCannotReleaseAnotherOwnersLock() {
        TestFixture fixture = fixture();
        when(fixture.redisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenReturn(0L);

        assertThat(fixture.service.release("not-the-owner-token")).isFalse();
    }

    @Test
    void failsClosedWhenRedisIsUnavailable() {
        TestFixture fixture = fixture();
        when(fixture.valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("redis down"));

        assertThatThrownBy(() -> fixture.service.executeWithLock(() -> "must-not-run"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Redis暂时不可用，无法执行知识库索引重建");
    }

    @SuppressWarnings("unchecked")
    private TestFixture fixture() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        RedisFeatureProperties properties = new RedisFeatureProperties();
        properties.getRagLock().setKey("mental-health:lock:rag-reindex");
        properties.getRagLock().setTtlSeconds(600);
        return new TestFixture(
                redisTemplate,
                valueOperations,
                new RagReindexLockService(redisTemplate, properties));
    }

    private record TestFixture(
            StringRedisTemplate redisTemplate,
            ValueOperations<String, String> valueOperations,
            RagReindexLockService service) {
    }
}

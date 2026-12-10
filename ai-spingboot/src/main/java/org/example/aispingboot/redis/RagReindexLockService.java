package org.example.aispingboot.redis;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.config.RedisFeatureProperties;
import org.example.aispingboot.exception.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagReindexLockService {
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            else
                return 0
            end
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final RedisFeatureProperties properties;

    public <T> T executeWithLock(Supplier<T> action) {
        String lockToken = UUID.randomUUID().toString();
        boolean acquired;
        try {
            acquired = tryAcquire(lockToken);
        } catch (RuntimeException error) {
            log.warn("RAG全量重建Redis锁获取失败 errorType={}",
                    error.getClass().getSimpleName());
            throw new BusinessException("Redis暂时不可用，无法执行知识库索引重建");
        }
        if (!acquired) {
            throw new BusinessException("知识库索引正在重建，请稍后再试");
        }

        try {
            return action.get();
        } finally {
            safeRelease(lockToken);
        }
    }

    boolean tryAcquire(String lockToken) {
        RedisFeatureProperties.RagLock config = properties.getRagLock();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                config.getKey(),
                lockToken,
                Duration.ofSeconds(config.getTtlSeconds())
        );
        return Boolean.TRUE.equals(acquired);
    }

    boolean release(String lockToken) {
        Long deleted = redisTemplate.execute(
                RELEASE_SCRIPT,
                List.of(properties.getRagLock().getKey()),
                lockToken
        );
        return Long.valueOf(1L).equals(deleted);
    }

    private void safeRelease(String lockToken) {
        try {
            if (!release(lockToken)) {
                log.warn("RAG全量重建Redis锁未释放：锁已过期或持有者已变化");
            }
        } catch (RuntimeException error) {
            log.warn("RAG全量重建Redis锁释放失败，将等待TTL自动清理 errorType={}",
                    error.getClass().getSimpleName());
        }
    }
}

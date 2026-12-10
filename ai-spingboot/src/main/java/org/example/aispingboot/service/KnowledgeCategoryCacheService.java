package org.example.aispingboot.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.DTO.response.CategoryResponseDTO;
import org.example.aispingboot.config.RedisFeatureProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeCategoryCacheService {
    private static final TypeReference<List<CategoryResponseDTO>> CATEGORY_TREE_TYPE =
            new TypeReference<>() {
            };

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final KnowledgeCategoryService categoryService;
    private final RedisFeatureProperties properties;

    public List<CategoryResponseDTO> getPublicCategoryTree() {
        RedisFeatureProperties.KnowledgeCache config = properties.getKnowledgeCache();
        if (!config.isEnabled()) {
            return categoryService.getCategoryTree(false);
        }

        try {
            String cached = redisTemplate.opsForValue().get(config.getKey());
            if (StringUtils.hasText(cached)) {
                return objectMapper.readValue(cached, CATEGORY_TREE_TYPE);
            }
        } catch (RuntimeException | JsonProcessingException error) {
            log.warn("知识分类树Redis读取失败，降级查询数据库 errorType={}",
                    error.getClass().getSimpleName());
        }

        List<CategoryResponseDTO> categoryTree = categoryService.getCategoryTree(false);
        try {
            String json = objectMapper.writeValueAsString(categoryTree);
            redisTemplate.opsForValue().set(
                    config.getKey(),
                    json,
                    Duration.ofMinutes(config.getTtlMinutes())
            );
        } catch (RuntimeException | JsonProcessingException error) {
            log.warn("知识分类树Redis写入失败，继续返回数据库结果 errorType={}",
                    error.getClass().getSimpleName());
        }
        return categoryTree;
    }
}

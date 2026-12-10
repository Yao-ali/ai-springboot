package org.example.aispingboot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.aispingboot.DTO.response.CategoryResponseDTO;
import org.example.aispingboot.config.RedisFeatureProperties;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KnowledgeCategoryCacheServiceTests {
    @Test
    void cacheMissQueriesDatabaseAndWritesReadableJson() throws Exception {
        TestFixture fixture = fixture();
        List<CategoryResponseDTO> databaseResult = List.of(category(1L, "心理健康基础"));
        when(fixture.valueOperations.get(fixture.cacheKey)).thenReturn(null);
        when(fixture.categoryService.getCategoryTree(false)).thenReturn(databaseResult);

        List<CategoryResponseDTO> result = fixture.cacheService.getPublicCategoryTree();

        assertThat(result).isEqualTo(databaseResult);
        verify(fixture.categoryService).getCategoryTree(false);
        verify(fixture.valueOperations).set(
                fixture.cacheKey,
                fixture.objectMapper.writeValueAsString(databaseResult),
                Duration.ofMinutes(30));
    }

    @Test
    void cacheHitDoesNotQueryDatabase() throws Exception {
        TestFixture fixture = fixture();
        List<CategoryResponseDTO> cachedResult = List.of(category(2L, "情绪管理"));
        when(fixture.valueOperations.get(fixture.cacheKey))
                .thenReturn(fixture.objectMapper.writeValueAsString(cachedResult));

        List<CategoryResponseDTO> result = fixture.cacheService.getPublicCategoryTree();

        assertThat(result).usingRecursiveComparison().isEqualTo(cachedResult);
        verify(fixture.categoryService, never()).getCategoryTree(false);
    }

    @Test
    void redisFailureFallsBackToDatabase() {
        TestFixture fixture = fixture();
        List<CategoryResponseDTO> databaseResult = List.of(category(1L, "心理健康基础"));
        when(fixture.valueOperations.get(fixture.cacheKey))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        when(fixture.categoryService.getCategoryTree(false)).thenReturn(databaseResult);

        assertThat(fixture.cacheService.getPublicCategoryTree()).isEqualTo(databaseResult);
        verify(fixture.categoryService).getCategoryTree(false);
    }

    @SuppressWarnings("unchecked")
    private TestFixture fixture() {
        String cacheKey = "mental-health:cache:knowledge-category-tree";
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        KnowledgeCategoryService categoryService = mock(KnowledgeCategoryService.class);
        RedisFeatureProperties properties = new RedisFeatureProperties();
        properties.getKnowledgeCache().setKey(cacheKey);
        properties.getKnowledgeCache().setTtlMinutes(30);
        ObjectMapper objectMapper = new ObjectMapper();
        KnowledgeCategoryCacheService cacheService = new KnowledgeCategoryCacheService(
                redisTemplate, objectMapper, categoryService, properties);
        return new TestFixture(
                cacheKey,
                redisTemplate,
                valueOperations,
                categoryService,
                objectMapper,
                cacheService);
    }

    private CategoryResponseDTO category(Long id, String name) {
        CategoryResponseDTO category = new CategoryResponseDTO();
        category.setId(id);
        category.setCategoryName(name);
        category.setStatus(1);
        return category;
    }

    private record TestFixture(
            String cacheKey,
            StringRedisTemplate redisTemplate,
            ValueOperations<String, String> valueOperations,
            KnowledgeCategoryService categoryService,
            ObjectMapper objectMapper,
            KnowledgeCategoryCacheService cacheService) {
    }
}

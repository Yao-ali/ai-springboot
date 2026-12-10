package org.example.aispingboot.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.example.aispingboot.DTO.response.CategoryResponseDTO;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.example.aispingboot.service.KnowledgeCategoryCacheService;
import org.example.aispingboot.service.KnowledgeCategoryService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KnowledgeCategoryControllerTests {
    @Test
    void publicRequestUsesOnlyThePublicCategoryCache() {
        KnowledgeCategoryService categoryService = mock(KnowledgeCategoryService.class);
        KnowledgeCategoryCacheService cacheService = mock(KnowledgeCategoryCacheService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        KnowledgeCategoryController controller = new KnowledgeCategoryController(
                categoryService, cacheService, accessService);
        List<CategoryResponseDTO> cachedTree = List.of(new CategoryResponseDTO());
        when(cacheService.getPublicCategoryTree()).thenReturn(cachedTree);

        assertThat(controller.getCategoryTree(request).getData()).isSameAs(cachedTree);
        verify(categoryService, never()).getCategoryTree(true);
    }

    @Test
    void adminRequestBypassesPublicCacheToAvoidLeakingDisabledCategories() {
        KnowledgeCategoryService categoryService = mock(KnowledgeCategoryService.class);
        KnowledgeCategoryCacheService cacheService = mock(KnowledgeCategoryCacheService.class);
        KnowledgeAccessService accessService = mock(KnowledgeAccessService.class);
        HttpServletRequest request = mock(HttpServletRequest.class);
        KnowledgeCategoryController controller = new KnowledgeCategoryController(
                categoryService, cacheService, accessService);
        List<CategoryResponseDTO> adminTree = List.of(new CategoryResponseDTO());
        when(accessService.isCurrentAdmin(request)).thenReturn(true);
        when(categoryService.getCategoryTree(true)).thenReturn(adminTree);

        assertThat(controller.getCategoryTree(request).getData()).isSameAs(adminTree);
        verify(cacheService, never()).getPublicCategoryTree();
    }
}

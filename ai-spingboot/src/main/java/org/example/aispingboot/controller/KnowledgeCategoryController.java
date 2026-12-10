package org.example.aispingboot.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.response.CategoryResponseDTO;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.example.aispingboot.service.KnowledgeCategoryCacheService;
import org.example.aispingboot.service.KnowledgeCategoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/knowledge/category")
@RequiredArgsConstructor
public class KnowledgeCategoryController {
    private final KnowledgeCategoryService categoryService;
    private final KnowledgeCategoryCacheService categoryCacheService;
    private final KnowledgeAccessService accessService;

    @GetMapping("/tree")
    public Result<List<CategoryResponseDTO>> getCategoryTree(HttpServletRequest request) {
        boolean admin = accessService.isCurrentAdmin(request);
        return Result.ok(admin
                ? categoryService.getCategoryTree(true)
                : categoryCacheService.getPublicCategoryTree());
    }
}

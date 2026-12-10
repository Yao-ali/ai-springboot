package org.example.aispingboot.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.command.ArticleCreateDTO;
import org.example.aispingboot.DTO.command.ArticleStatusUpdateDTO;
import org.example.aispingboot.DTO.query.ArticleListQueryDTO;
import org.example.aispingboot.DTO.response.ArticleResponseDTO;
import org.example.aispingboot.DTO.response.ArticleSimpleResponseDTO;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.entity.User;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.example.aispingboot.service.KnowledgeArticleService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/knowledge/article")
@RequiredArgsConstructor
public class KnowledgeArticleController {
    private final KnowledgeArticleService articleService;
    private final KnowledgeAccessService accessService;

    @GetMapping("/page")
    public Result<IPage<ArticleSimpleResponseDTO>> getArticlePage(
            @Valid @ModelAttribute ArticleListQueryDTO queryDTO,
            HttpServletRequest request) {
        return Result.ok(articleService.getArticlePage(
                queryDTO,
                accessService.isCurrentAdmin(request)
        ));
    }

    @GetMapping("/{id}")
    public Result<ArticleResponseDTO> getArticleDetail(
            @PathVariable String id,
            HttpServletRequest request) {
        return Result.ok(articleService.getArticleDetail(
                id,
                accessService.isCurrentAdmin(request)
        ));
    }

    @PostMapping
    public Result<ArticleResponseDTO> createArticle(
            @Valid @RequestBody ArticleCreateDTO createDTO,
            HttpServletRequest request) {
        User admin = accessService.requireAdmin(request);
        return Result.ok(articleService.createArticle(createDTO, admin.getId()));
    }

    @PutMapping("/{id}")
    public Result<ArticleResponseDTO> updateArticle(
            @PathVariable String id,
            @Valid @RequestBody ArticleCreateDTO updateDTO,
            HttpServletRequest request) {
        accessService.requireAdmin(request);
        return Result.ok(articleService.updateArticle(id, updateDTO));
    }

    @DeleteMapping("/{id}")
    public Result<String> deleteArticle(
            @PathVariable String id,
            HttpServletRequest request) {
        accessService.requireAdmin(request);
        articleService.deleteArticle(id);
        return Result.ok("删除成功");
    }

    @PutMapping("/{id}/status")
    public Result<ArticleResponseDTO> updateArticleStatus(
            @PathVariable String id,
            @Valid @RequestBody ArticleStatusUpdateDTO statusDTO,
            HttpServletRequest request) {
        accessService.requireAdmin(request);
        return Result.ok(articleService.updateArticleStatus(id, statusDTO.getStatus()));
    }
}

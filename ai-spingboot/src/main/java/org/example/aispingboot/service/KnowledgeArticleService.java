package org.example.aispingboot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.command.ArticleCreateDTO;
import org.example.aispingboot.DTO.query.ArticleListQueryDTO;
import org.example.aispingboot.DTO.response.ArticleResponseDTO;
import org.example.aispingboot.DTO.response.ArticleSimpleResponseDTO;
import org.example.aispingboot.entity.KnowledgeArticle;
import org.example.aispingboot.entity.KnowledgeCategory;
import org.example.aispingboot.entity.User;
import org.example.aispingboot.enumClass.ArticleStatus;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.KnowledgeArticleMapper;
import org.example.aispingboot.mapper.KnowledgeCategoryMapper;
import org.example.aispingboot.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class KnowledgeArticleService {
    private final KnowledgeArticleMapper articleMapper;
    private final KnowledgeCategoryMapper categoryMapper;
    private final UserMapper userMapper;
    private final HtmlSanitizerService htmlSanitizerService;

    public IPage<ArticleSimpleResponseDTO> getArticlePage(
            ArticleListQueryDTO queryDTO,
            boolean admin) {
        LambdaQueryWrapper<KnowledgeArticle> wrapper = new LambdaQueryWrapper<>();

        if (StringUtils.hasText(queryDTO.getTitle())) {
            wrapper.like(KnowledgeArticle::getTitle, queryDTO.getTitle().trim());
        }
        if (queryDTO.getCategoryId() != null) {
            wrapper.eq(KnowledgeArticle::getCategoryId, queryDTO.getCategoryId());
        }
        if (admin) {
            if (queryDTO.getStatus() != null) {
                if (!ArticleStatus.isValid(queryDTO.getStatus())) {
                    throw new BusinessException("文章状态不正确");
                }
                wrapper.eq(KnowledgeArticle::getStatus, queryDTO.getStatus());
            }
        } else {
            wrapper.eq(KnowledgeArticle::getStatus, ArticleStatus.PUBLISHED.getCode());
        }

        applySorting(wrapper, queryDTO.getSortField(), queryDTO.getSortDirection());
        Page<KnowledgeArticle> entityPage = articleMapper.selectPage(
                new Page<>(queryDTO.getPageNum(), queryDTO.getPageSize()),
                wrapper
        );

        Map<Long, KnowledgeCategory> categories = loadCategories(entityPage.getRecords());
        Map<Long, User> authors = loadAuthors(entityPage.getRecords());
        List<ArticleSimpleResponseDTO> records = entityPage.getRecords().stream()
                .map(article -> toSimpleResponse(article, categories, authors))
                .toList();

        Page<ArticleSimpleResponseDTO> responsePage = new Page<>(
                entityPage.getCurrent(),
                entityPage.getSize(),
                entityPage.getTotal()
        );
        responsePage.setRecords(records);
        return responsePage;
    }

    @Transactional(rollbackFor = Exception.class)
    public ArticleResponseDTO getArticleDetail(String id, boolean admin) {
        KnowledgeArticle article = requireArticle(id);
        if (!admin && !ArticleStatus.PUBLISHED.getCode().equals(article.getStatus())) {
            throw new BusinessException("文章不存在或已下线");
        }

        if (!admin) {
            if (articleMapper.incrementReadCount(id) <= 0) {
                throw new BusinessException("文章不存在或已下线");
            }
            article = requireArticle(id);
        }
        return toDetailResponse(article);
    }

    @Transactional(rollbackFor = Exception.class)
    public ArticleResponseDTO createArticle(ArticleCreateDTO createDTO, Long authorId) {
        requireCategory(createDTO.getCategoryId());
        String articleId = StringUtils.hasText(createDTO.getId())
                ? createDTO.getId()
                : UUID.randomUUID().toString();
        if (articleMapper.selectById(articleId) != null) {
            throw new BusinessException("文章ID已存在");
        }

        KnowledgeArticle article = new KnowledgeArticle();
        article.setId(articleId);
        applyEditableFields(article, createDTO);
        article.setAuthorId(authorId);
        article.setReadCount(0);
        article.setStatus(ArticleStatus.DRAFT.getCode());
        article.setPublishedAt(null);
        if (articleMapper.insert(article) <= 0) {
            throw new BusinessException("创建文章失败");
        }
        return toDetailResponse(requireArticle(articleId));
    }

    @Transactional(rollbackFor = Exception.class)
    public ArticleResponseDTO updateArticle(String id, ArticleCreateDTO updateDTO) {
        KnowledgeArticle article = requireArticle(id);
        requireCategory(updateDTO.getCategoryId());
        applyEditableFields(article, updateDTO);
        if (articleMapper.updateById(article) <= 0) {
            throw new BusinessException("更新文章失败");
        }
        return toDetailResponse(requireArticle(id));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteArticle(String id) {
        requireArticle(id);
        if (articleMapper.deleteById(id) <= 0) {
            throw new BusinessException("删除文章失败");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public ArticleResponseDTO updateArticleStatus(String id, Integer status) {
        if (!ArticleStatus.isManageable(status)) {
            throw new BusinessException("仅允许发布或下线文章");
        }

        KnowledgeArticle article = requireArticle(id);
        article.setStatus(status);
        if (ArticleStatus.PUBLISHED.getCode().equals(status)) {
            article.setPublishedAt(LocalDateTime.now());
        }
        if (articleMapper.updateById(article) <= 0) {
            throw new BusinessException("更新文章状态失败");
        }
        return toDetailResponse(requireArticle(id));
    }

    private void applyEditableFields(KnowledgeArticle article, ArticleCreateDTO source) {
        String sanitizedContent = htmlSanitizerService.sanitize(source.getContent());
        if (!htmlSanitizerService.hasTextContent(sanitizedContent)) {
            throw new BusinessException("文章内容不能为空");
        }
        article.setTitle(source.getTitle().trim());
        article.setCategoryId(source.getCategoryId());
        article.setSummary(trimToNull(source.getSummary()));
        article.setContent(sanitizedContent);
        article.setCoverImage(trimToNull(source.getCoverImage()));
        article.setTags(normalizeTags(source.getTags()));
    }

    private void applySorting(
            LambdaQueryWrapper<KnowledgeArticle> wrapper,
            String sortField,
            String sortDirection) {
        if (!StringUtils.hasText(sortField)) {
            wrapper.orderByDesc(KnowledgeArticle::getUpdatedAt);
            return;
        }

        boolean ascending;
        if (!StringUtils.hasText(sortDirection) || "desc".equalsIgnoreCase(sortDirection)) {
            ascending = false;
        } else if ("asc".equalsIgnoreCase(sortDirection)) {
            ascending = true;
        } else {
            throw new BusinessException("排序方向只允许asc或desc");
        }

        if ("publishedAt".equals(sortField)) {
            wrapper.orderBy(true, ascending, KnowledgeArticle::getPublishedAt);
        } else if ("readCount".equals(sortField)) {
            wrapper.orderBy(true, ascending, KnowledgeArticle::getReadCount);
        } else {
            throw new BusinessException("不支持的排序字段");
        }
        wrapper.orderByDesc(KnowledgeArticle::getId);
    }

    private KnowledgeArticle requireArticle(String id) {
        KnowledgeArticle article = articleMapper.selectById(id);
        if (article == null) {
            throw new BusinessException("文章不存在");
        }
        return article;
    }

    private KnowledgeCategory requireCategory(Long categoryId) {
        KnowledgeCategory category = categoryMapper.selectById(categoryId);
        if (category == null) {
            throw new BusinessException("文章分类不存在");
        }
        return category;
    }

    private Map<Long, KnowledgeCategory> loadCategories(List<KnowledgeArticle> articles) {
        List<Long> ids = articles.stream()
                .map(KnowledgeArticle::getCategoryId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return categoryMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(KnowledgeCategory::getId, Function.identity()));
    }

    private Map<Long, User> loadAuthors(List<KnowledgeArticle> articles) {
        List<Long> ids = articles.stream()
                .map(KnowledgeArticle::getAuthorId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private ArticleSimpleResponseDTO toSimpleResponse(
            KnowledgeArticle article,
            Map<Long, KnowledgeCategory> categories,
            Map<Long, User> authors) {
        ArticleSimpleResponseDTO dto = new ArticleSimpleResponseDTO();
        dto.setId(article.getId());
        dto.setTitle(article.getTitle());
        dto.setSummary(article.getSummary());
        dto.setCoverImage(article.getCoverImage());
        dto.setCategoryId(article.getCategoryId());
        KnowledgeCategory category = categories.get(article.getCategoryId());
        dto.setCategoryName(category == null ? null : category.getCategoryName());
        dto.setAuthorId(article.getAuthorId());
        User author = authors.get(article.getAuthorId());
        dto.setAuthorName(author == null ? null : author.getDisplayName());
        dto.setReadCount(article.getReadCount() == null ? 0 : article.getReadCount());
        dto.setStatus(article.getStatus());
        dto.setPublishedAt(article.getPublishedAt());
        dto.setCreatedAt(article.getCreatedAt());
        dto.setUpdatedAt(article.getUpdatedAt());
        return dto;
    }

    private ArticleResponseDTO toDetailResponse(KnowledgeArticle article) {
        ArticleResponseDTO dto = new ArticleResponseDTO();
        dto.setId(article.getId());
        dto.setCategoryId(article.getCategoryId());
        KnowledgeCategory category = categoryMapper.selectById(article.getCategoryId());
        dto.setCategoryName(category == null ? null : category.getCategoryName());
        dto.setTitle(article.getTitle());
        dto.setSummary(article.getSummary());
        dto.setContent(article.getContent());
        dto.setCoverImage(article.getCoverImage());
        dto.setTags(article.getTags());
        dto.setTagArray(splitTags(article.getTags()));
        dto.setAuthorId(article.getAuthorId());
        User author = article.getAuthorId() == null ? null : userMapper.selectById(article.getAuthorId());
        dto.setAuthorName(author == null ? null : author.getDisplayName());
        dto.setReadCount(article.getReadCount() == null ? 0 : article.getReadCount());
        dto.setStatus(article.getStatus());
        dto.setPublishedAt(article.getPublishedAt());
        dto.setCreatedAt(article.getCreatedAt());
        dto.setUpdatedAt(article.getUpdatedAt());
        return dto;
    }

    private String normalizeTags(String tags) {
        List<String> normalized = splitTags(tags);
        return normalized.isEmpty() ? null : String.join(",", normalized);
    }

    private List<String> splitTags(String tags) {
        if (!StringUtils.hasText(tags)) {
            return Collections.emptyList();
        }
        return Arrays.stream(tags.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}

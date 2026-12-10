package org.example.aispingboot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.response.CategoryResponseDTO;
import org.example.aispingboot.entity.KnowledgeCategory;
import org.example.aispingboot.mapper.KnowledgeCategoryMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class KnowledgeCategoryService {
    private final KnowledgeCategoryMapper categoryMapper;

    public List<CategoryResponseDTO> getCategoryTree(boolean admin) {
        LambdaQueryWrapper<KnowledgeCategory> wrapper = new LambdaQueryWrapper<>();
        if (!admin) {
            wrapper.eq(KnowledgeCategory::getStatus, 1);
        }
        wrapper.orderByAsc(KnowledgeCategory::getSortOrder)
                .orderByAsc(KnowledgeCategory::getId);

        List<KnowledgeCategory> categories = categoryMapper.selectList(wrapper);
        Map<Long, CategoryResponseDTO> nodes = new LinkedHashMap<>();
        for (KnowledgeCategory category : categories) {
            CategoryResponseDTO dto = new CategoryResponseDTO();
            dto.setId(category.getId());
            dto.setParentId(category.getParentId());
            dto.setCategoryName(category.getCategoryName());
            dto.setCategoryCode(category.getCategoryCode());
            dto.setDescription(category.getDescription());
            dto.setSortOrder(category.getSortOrder());
            dto.setStatus(category.getStatus());
            nodes.put(dto.getId(), dto);
        }

        List<CategoryResponseDTO> roots = new ArrayList<>();
        for (CategoryResponseDTO node : nodes.values()) {
            Long parentId = node.getParentId();
            CategoryResponseDTO parent = parentId == null || parentId == 0 ? null : nodes.get(parentId);
            if (parent == null || parent == node) {
                roots.add(node);
            } else {
                parent.getChildren().add(node);
            }
        }
        return roots;
    }
}

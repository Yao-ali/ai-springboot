package org.example.aispingboot.DTO.response;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ArticleSimpleResponseDTO {
    private String id;
    private String title;
    private String summary;
    private String coverImage;
    private Long categoryId;
    private String categoryName;
    private Long authorId;
    private String authorName;
    private Integer readCount;
    private Integer status;
    private LocalDateTime publishedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

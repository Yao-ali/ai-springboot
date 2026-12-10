package org.example.aispingboot.DTO.query;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ArticleListQueryDTO {
    @Min(value = 1, message = "页码不能小于1")
    private Integer pageNum = 1;

    @Min(value = 1, message = "每页数量不能小于1")
    @Max(value = 100, message = "每页数量不能超过100")
    private Integer pageSize = 10;

    @Size(max = 200, message = "文章标题不能超过200个字符")
    private String title;

    private Long categoryId;

    @Min(value = 0, message = "文章状态不正确")
    @Max(value = 2, message = "文章状态不正确")
    private Integer status;

    private String sortField;
    private String sortDirection;
}

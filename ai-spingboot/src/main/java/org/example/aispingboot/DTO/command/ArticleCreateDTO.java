package org.example.aispingboot.DTO.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ArticleCreateDTO {
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
            message = "文章ID格式不正确"
    )
    private String id;

    @NotBlank(message = "文章标题不能为空")
    @Size(max = 200, message = "文章标题不能超过200个字符")
    private String title;

    @NotNull(message = "文章分类不能为空")
    private Long categoryId;

    @Size(max = 1000, message = "文章摘要不能超过1000个字符")
    private String summary;

    @NotBlank(message = "文章内容不能为空")
    @Size(max = 100000, message = "文章内容过长")
    private String content;

    @Size(max = 500, message = "封面路径不能超过500个字符")
    private String coverImage;

    @Size(max = 500, message = "文章标签不能超过500个字符")
    private String tags;
}

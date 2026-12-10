package org.example.aispingboot.DTO.command;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ArticleStatusUpdateDTO {
    @NotNull(message = "文章状态不能为空")
    private Integer status;
}

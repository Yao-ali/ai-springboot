package org.example.aispingboot.DTO.query;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

@Data
public class EmotionDiaryQueryDTO {
    @Min(value = 1, message = "页码不能小于1")
    private Integer pageNum = 1;

    @Min(value = 1, message = "每页数量不能小于1")
    @Max(value = 100, message = "每页数量不能超过100")
    private Integer pageSize = 10;

    private Long userId;

    @Min(value = 1, message = "最低情绪评分不能小于1")
    @Max(value = 10, message = "最低情绪评分不能大于10")
    private Integer moodScoreMin;

    @Min(value = 1, message = "最高情绪评分不能小于1")
    @Max(value = 10, message = "最高情绪评分不能大于10")
    private Integer moodScoreMax;
}

package org.example.aispingboot.DTO.command;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

@Data
public class EmotionDiaryCreateDTO {
    @NotNull(message = "日记日期不能为空")
    @PastOrPresent(message = "日记日期不能晚于今天")
    private LocalDate diaryDate;

    @NotNull(message = "请选择情绪评分")
    @Min(value = 1, message = "情绪评分不能低于1分")
    @Max(value = 10, message = "情绪评分不能高于10分")
    private Integer moodScore;

    @NotBlank(message = "请选择主要情绪")
    @Size(max = 50, message = "主要情绪不能超过50个字符")
    private String dominantEmotion;

    @Size(max = 1000, message = "情绪触发因素不能超过1000个字符")
    private String emotionTriggers;

    @NotBlank(message = "日记内容不能为空")
    @Size(max = 2000, message = "日记内容不能超过2000个字符")
    private String diaryContent;

    @Min(value = 1, message = "睡眠质量不能低于1")
    @Max(value = 5, message = "睡眠质量不能高于5")
    private Integer sleepQuality;

    @Min(value = 1, message = "压力水平不能低于1")
    @Max(value = 5, message = "压力水平不能高于5")
    private Integer stressLevel;
}

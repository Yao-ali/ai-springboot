package org.example.aispingboot.DTO.response;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class ConsultationEmotionResponseDTO {
    private String primaryEmotion;
    private Integer emotionScore;
    private Boolean isNegative;
    private Integer riskLevel;
    private String suggestion;
    private List<String> improvementSuggestions;
    private String riskDescription;
    private String label;
    private String icon;
    private List<String> keywords;
    private Long timestamp;

    public static ConsultationEmotionResponseDTO neutral() {
        ConsultationEmotionResponseDTO emotion = new ConsultationEmotionResponseDTO();
        emotion.setPrimaryEmotion("中性");
        emotion.setEmotionScore(50);
        emotion.setIsNegative(false);
        emotion.setRiskLevel(0);
        emotion.setSuggestion("情绪状态平稳，慢慢来就好");
        emotion.setImprovementSuggestions(new ArrayList<>());
        emotion.setRiskDescription("当前暂无需要特别关注的情绪风险");
        emotion.setLabel("中性");
        emotion.setIcon("😐");
        emotion.setKeywords(new ArrayList<>());
        emotion.setTimestamp(System.currentTimeMillis());
        return emotion;
    }

    public void normalize() {
        ConsultationEmotionResponseDTO defaults = neutral();
        if (primaryEmotion == null || primaryEmotion.isBlank()) {
            primaryEmotion = defaults.primaryEmotion;
        }
        if (emotionScore == null) {
            emotionScore = defaults.emotionScore;
        }
        emotionScore = Math.max(0, Math.min(100, emotionScore));
        if (isNegative == null) {
            isNegative = false;
        }
        if (riskLevel == null) {
            riskLevel = defaults.riskLevel;
        }
        riskLevel = Math.max(0, Math.min(3, riskLevel));
        if (suggestion == null || suggestion.isBlank()) {
            suggestion = defaults.suggestion;
        }
        if (improvementSuggestions == null) {
            improvementSuggestions = new ArrayList<>();
        }
        if (riskDescription == null || riskDescription.isBlank()) {
            riskDescription = defaults.riskDescription;
        }
        if (label == null || label.isBlank()) {
            label = primaryEmotion;
        }
        if (icon == null || icon.isBlank()) {
            icon = defaults.icon;
        }
        if (keywords == null) {
            keywords = new ArrayList<>();
        }
        if (timestamp == null) {
            timestamp = System.currentTimeMillis();
        }
    }
}

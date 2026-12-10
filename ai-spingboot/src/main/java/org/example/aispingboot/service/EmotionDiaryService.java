package org.example.aispingboot.service;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.DTO.command.EmotionDiaryCreateDTO;
import org.example.aispingboot.DTO.query.EmotionDiaryQueryDTO;
import org.example.aispingboot.DTO.response.ConsultationEmotionResponseDTO;
import org.example.aispingboot.DTO.response.EmotionDiaryResponseDTO;
import org.example.aispingboot.entity.EmotionDiary;
import org.example.aispingboot.entity.User;
import org.example.aispingboot.enumClass.UserType;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.EmotionDiaryMapper;
import org.example.aispingboot.mapper.UserMapper;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Objects;

@Slf4j
@Service
public class EmotionDiaryService {
    private static final int MAX_PAGE_SIZE = 100;

    private static final String EMOTION_ANALYSIS_PROMPT = """
            你是心理健康辅助应用中的情绪文本分析器。请根据用户的情绪日记进行非诊断性的情绪分析。
            只输出一个合法 JSON 对象，不要输出 Markdown、代码围栏或解释。
            JSON 至少包含：primaryEmotion、emotionScore(0-100)、isNegative、riskLevel(0-3)、
            suggestion、riskDescription、improvementSuggestions(字符串数组)、keywords(字符串数组)、
            label、icon、timestamp(当前毫秒时间戳)。
            如果文本出现明确的自伤、自杀、伤害他人或极端绝望表达，riskLevel 应为 3，
            建议用户立即联系可信赖的人、专业机构或当地紧急援助。
            不得给出抑郁症等确定性医疗诊断，应使用“文本表现出……”等辅助性表述。
            """;

    private final EmotionDiaryMapper emotionDiaryMapper;
    private final UserMapper userMapper;
    private final ChatClient emotionAnalysisClient;
    private final AsyncTaskExecutor taskExecutor;

    public EmotionDiaryService(
            EmotionDiaryMapper emotionDiaryMapper,
            UserMapper userMapper,
            @Qualifier("emotion-analysis-ai") ChatClient emotionAnalysisClient,
            @Qualifier("applicationTaskExecutor") AsyncTaskExecutor taskExecutor) {
        this.emotionDiaryMapper = emotionDiaryMapper;
        this.userMapper = userMapper;
        this.emotionAnalysisClient = emotionAnalysisClient;
        this.taskExecutor = taskExecutor;
    }

    public EmotionDiaryResponseDTO createDiary(
            Long currentUserId,
            EmotionDiaryCreateDTO createDTO) {
        ensureDiaryDateAvailable(currentUserId, createDTO);

        LocalDateTime now = LocalDateTime.now();
        EmotionDiary diary = EmotionDiary.builder()
                .userId(currentUserId)
                .diaryDate(createDTO.getDiaryDate())
                .moodScore(createDTO.getMoodScore())
                .dominantEmotion(createDTO.getDominantEmotion().trim())
                .emotionTriggers(trimToNull(createDTO.getEmotionTriggers()))
                .diaryContent(createDTO.getDiaryContent().trim())
                .sleepQuality(createDTO.getSleepQuality())
                .stressLevel(createDTO.getStressLevel())
                .createdAt(now)
                .updatedAt(now)
                .build();

        try {
            if (emotionDiaryMapper.insert(diary) <= 0) {
                throw new BusinessException("保存情绪日记失败");
            }
        } catch (DuplicateKeyException error) {
            // 防止并发请求绕过前置查询后由唯一索引抛出数据库异常。
            throw new BusinessException("今天已经填写过情绪日记");
        }

        try {
            taskExecutor.execute(() -> analyzeAndUpdate(diary.getId()));
        } catch (Exception error) {
            // 基础日记已经成功保存；调度失败不能改变创建结果。
            log.warn("情绪日记 {} 的AI分析任务未能启动：{}", diary.getId(), error.getMessage());
        }

        return toResponseDTO(diary);
    }

    public IPage<EmotionDiaryResponseDTO> getUserDiaryPage(
            Long currentUserId,
            EmotionDiaryQueryDTO queryDTO) {
        return queryDiaryPage(currentUserId, false, queryDTO);
    }

    public EmotionDiaryResponseDTO getUserDiaryDetail(Long id, Long currentUserId) {
        return toResponseDTO(getAccessibleDiary(id, currentUserId));
    }

    public void deleteUserDiary(Long id, Long currentUserId) {
        getAccessibleDiary(id, currentUserId);
        if (emotionDiaryMapper.deleteById(id) <= 0) {
            throw new BusinessException("删除情绪日记失败");
        }
    }

    public IPage<EmotionDiaryResponseDTO> getAdminDiaryPage(
            Integer roleType,
            EmotionDiaryQueryDTO queryDTO) {
        requireAdmin(roleType);
        return queryDiaryPage(null, true, queryDTO);
    }

    public void deleteAdminDiary(Long id, Integer roleType) {
        requireAdmin(roleType);
        EmotionDiary diary = emotionDiaryMapper.selectById(id);
        if (diary == null) {
            throw new BusinessException("情绪日记不存在");
        }
        if (emotionDiaryMapper.deleteById(id) <= 0) {
            throw new BusinessException("删除情绪日记失败");
        }
    }

    private IPage<EmotionDiaryResponseDTO> queryDiaryPage(
            Long currentUserId,
            boolean admin,
            EmotionDiaryQueryDTO queryDTO) {
        int pageNum = normalizePageNum(queryDTO.getPageNum());
        int pageSize = normalizePageSize(queryDTO.getPageSize());

        LambdaQueryWrapper<EmotionDiary> wrapper = new LambdaQueryWrapper<>();
        if (admin) {
            if (queryDTO.getUserId() != null) {
                wrapper.eq(EmotionDiary::getUserId, queryDTO.getUserId());
            }
        } else {
            wrapper.eq(EmotionDiary::getUserId, currentUserId);
        }
        if (queryDTO.getMoodScoreMin() != null) {
            wrapper.ge(EmotionDiary::getMoodScore, queryDTO.getMoodScoreMin());
        }
        if (queryDTO.getMoodScoreMax() != null) {
            wrapper.le(EmotionDiary::getMoodScore, queryDTO.getMoodScoreMax());
        }
        wrapper.orderByDesc(EmotionDiary::getCreatedAt)
                .orderByDesc(EmotionDiary::getId);

        return emotionDiaryMapper
                .selectPage(new Page<>(pageNum, pageSize), wrapper)
                .convert(this::toResponseDTO);
    }

    private EmotionDiary getAccessibleDiary(Long id, Long currentUserId) {
        EmotionDiary diary = emotionDiaryMapper.selectById(id);
        if (diary == null) {
            throw new BusinessException("情绪日记不存在");
        }
        if (!Objects.equals(diary.getUserId(), currentUserId)) {
            throw new BusinessException("无权访问该情绪日记");
        }
        return diary;
    }

    private void ensureDiaryDateAvailable(
            Long currentUserId,
            EmotionDiaryCreateDTO createDTO) {
        Long count = emotionDiaryMapper.selectCount(
                new LambdaQueryWrapper<EmotionDiary>()
                        .eq(EmotionDiary::getUserId, currentUserId)
                        .eq(EmotionDiary::getDiaryDate, createDTO.getDiaryDate())
        );
        if (count != null && count > 0) {
            throw new BusinessException("今天已经填写过情绪日记");
        }
    }

    private void requireAdmin(Integer roleType) {
        if (!UserType.ADMIN.getCode().equals(roleType)) {
            throw new BusinessException("无权访问管理员接口");
        }
    }

    private EmotionDiaryResponseDTO toResponseDTO(EmotionDiary diary) {
        EmotionDiaryResponseDTO response = new EmotionDiaryResponseDTO();
        response.setId(diary.getId());
        response.setUserId(diary.getUserId());
        response.setDiaryDate(diary.getDiaryDate());
        response.setMoodScore(diary.getMoodScore());
        response.setDominantEmotion(diary.getDominantEmotion());
        response.setEmotionTriggers(diary.getEmotionTriggers());
        response.setDiaryContent(diary.getDiaryContent());
        response.setSleepQuality(diary.getSleepQuality());
        response.setStressLevel(diary.getStressLevel());
        response.setAiEmotionAnalysis(diary.getAiEmotionAnalysis());
        response.setAiAnalysisUpdatedAt(diary.getAiAnalysisUpdatedAt());
        response.setCreatedAt(diary.getCreatedAt());
        response.setUpdatedAt(diary.getUpdatedAt());

        User user = userMapper.selectById(diary.getUserId());
        if (user != null) {
            response.setUsername(user.getUsername());
            response.setNickname(user.getDisplayName());
        }
        return response;
    }

    private void analyzeAndUpdate(Long diaryId) {
        try {
            EmotionDiary diary = emotionDiaryMapper.selectById(diaryId);
            if (diary == null) {
                return;
            }

            String rawContent = emotionAnalysisClient.prompt()
                    .system(EMOTION_ANALYSIS_PROMPT)
                    .user(buildAnalysisInput(diary))
                    .call()
                    .content();
            if (!StringUtils.hasText(rawContent)) {
                throw new IllegalStateException("AI未返回分析结果");
            }

            ConsultationEmotionResponseDTO analysis = JSONUtil.toBean(
                    extractJsonObject(rawContent),
                    ConsultationEmotionResponseDTO.class
            );
            analysis.normalize();

            EmotionDiary update = EmotionDiary.builder()
                    .id(diaryId)
                    .aiEmotionAnalysis(JSONUtil.toJsonStr(analysis))
                    .aiAnalysisUpdatedAt(LocalDateTime.now())
                    .build();
            emotionDiaryMapper.updateById(update);
        } catch (Exception error) {
            // 不记录日记正文或模型请求，只保留不含敏感信息的失败原因。
            log.warn("情绪日记 {} AI分析失败：{}", diaryId, error.getMessage());
        }
    }

    private String buildAnalysisInput(EmotionDiary diary) {
        return """
                用户自评情绪分数：%s/10
                用户选择的主要情绪：%s
                情绪触发因素：%s
                日记正文：%s
                睡眠质量：%s/5
                压力水平：%s/5
                """.formatted(
                diary.getMoodScore(),
                valueOrNone(diary.getDominantEmotion()),
                valueOrNone(diary.getEmotionTriggers()),
                valueOrNone(diary.getDiaryContent()),
                diary.getSleepQuality() == null ? "未填写" : diary.getSleepQuality(),
                diary.getStressLevel() == null ? "未填写" : diary.getStressLevel()
        );
    }

    private String extractJsonObject(String rawContent) {
        String content = rawContent.trim()
                .replaceFirst("^```(?:json)?\\s*", "")
                .replaceFirst("\\s*```$", "")
                .trim();
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("AI分析结果不是合法JSON对象");
        }
        return content.substring(start, end + 1);
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String valueOrNone(String value) {
        return StringUtils.hasText(value) ? value : "未填写";
    }

    private int normalizePageNum(Integer pageNum) {
        return pageNum == null || pageNum < 1 ? 1 : pageNum;
    }

    private int normalizePageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) {
            return 10;
        }
        return Math.min(pageSize, MAX_PAGE_SIZE);
    }
}

package org.example.aispingboot.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.DTO.command.ConsultationSessionCreateDTO;
import org.example.aispingboot.DTO.query.ConsultationSessionQueryDTO;
import org.example.aispingboot.DTO.response.ConsultationMessageResponseDTO;
import org.example.aispingboot.DTO.response.ConsultationEmotionResponseDTO;
import org.example.aispingboot.DTO.response.ConsultationSessionResponseDTO;
import org.example.aispingboot.entity.ConsultationSession;
import org.example.aispingboot.entity.User;
import org.example.aispingboot.enumClass.UserType;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.ConsultationSessionMapper;
import org.example.aispingboot.mapper.UserMapper;
import org.springframework.stereotype.Service;
import java.util.Objects;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.transaction.annotation.Transactional;
/**
 * 心理咨询会话 Service
 *
 * 负责：
 * 1. 创建心理咨询会话
 * 2. 分页查询会话列表
 * 3. 组装会话展示数据
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ConsultationSessionService {
    /**
     * 默认页码
     */
    private static final int DEFAULT_PAGE_NUM = 1;
    /**
     * 默认每页数量
     */
    private static final int DEFAULT_PAGE_SIZE = 10;
    /**
     * 防止一次查询过多数据
     */
    private static final int MAX_PAGE_SIZE = 50;
    /**
     * 默认会话标题的时间格式
     */
    private static final DateTimeFormatter SESSION_TITLE_FORMATTER =
            DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private final UserMapper userMapper;

    private final ConsultationSessionMapper consultationSessionMapper;

    private final ConsultationMessageService consultationMessageService;


    /**
     * 创建心理咨询会话
     *
     * @param userId    当前登录用户 ID
     * @param createDTO 创建会话参数
     * @return 新创建的会话
     */
    public ConsultationSession createSession(
            Long userId,
            ConsultationSessionCreateDTO createDTO) {

        // 1. 校验用户是否存在
        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new BusinessException("用户不存在");
        }

        // 2. 获取当前时间
        LocalDateTime now = LocalDateTime.now();

        // 3. 处理会话标题
        String sessionTitle = createDTO.getSessionTitle();

        if (StrUtil.isBlank(sessionTitle)) {
            sessionTitle =
                    "宁渡AI助手 - " +
                            now.format(SESSION_TITLE_FORMATTER);
        }

        // 4. 创建会话实体
        ConsultationSession session =
                ConsultationSession.builder()
                        .userId(userId)
                        .sessionTitle(sessionTitle)
                        .startedAt(now)
                        .build();

        // 5. 保存到数据库
        consultationSessionMapper.insert(session);

        return session;
    }


    /**
     * 分页查询心理咨询会话
     *
     * 普通用户只能查询自己的会话；
     * 管理员可以查询所有用户的会话。
     *
     * @param currentUserId 当前登录用户 ID
     * @param roleType      当前用户类型
     * @param queryDTO      查询条件
     * @return 分页后的会话数据
     */
    public IPage<ConsultationSessionResponseDTO> getSessionPage(
            Long currentUserId,
            Integer roleType,
            ConsultationSessionQueryDTO queryDTO) {

        // 1. 处理分页参数
        int pageNum =
                normalizePageNum(queryDTO.getPageNum());

        int pageSize =
                normalizePageSize(queryDTO.getPageSize());

        Page<ConsultationSession> page =
                new Page<>(pageNum, pageSize);

        // 2. 构造查询条件
        LambdaQueryWrapper<ConsultationSession> queryWrapper =
                new LambdaQueryWrapper<>();

        /*
         * 普通用户：
         * 只能看到自己的咨询记录。
         *
         * 管理员：
         * 可以看到全部咨询记录；
         * 如果指定 userId，则只查询指定用户。
         */
        if (UserType.ADMIN.getCode().equals(roleType)) {
            if (queryDTO.getUserId() != null) {
                queryWrapper.eq(
                        ConsultationSession::getUserId,
                        queryDTO.getUserId()
                );
            }
        } else {
            queryWrapper.eq(
                    ConsultationSession::getUserId,
                    currentUserId
            );
        }

        // 按会话创建时间倒序排列
        queryWrapper
                .orderByDesc(ConsultationSession::getStartedAt)
                .orderByDesc(ConsultationSession::getId);

        // 3. 执行分页查询
        IPage<ConsultationSession> sessionPage =
                consultationSessionMapper.selectPage(
                        page,
                        queryWrapper
                );

        // 4. Entity 转 ResponseDTO
        return sessionPage.convert(
                this::convertToResponseDTO
        );
    }


    /**
     * 将会话实体转换成前端需要的响应 DTO
     */
    private ConsultationSessionResponseDTO convertToResponseDTO(
            ConsultationSession session) {

        ConsultationSessionResponseDTO responseDTO =
                new ConsultationSessionResponseDTO();

        /*
         * ---------- 会话基本信息 ----------
         */
        responseDTO.setId(session.getId());
        responseDTO.setUserId(session.getUserId());
        responseDTO.setSessionTitle(session.getSessionTitle());
        responseDTO.setStartedAt(session.getStartedAt());

        /*
         * ---------- 用户信息 ----------
         */
        User user =
                userMapper.selectById(session.getUserId());

        if (user != null) {
            responseDTO.setUserNickname(
                    user.getDisplayName()
            );
        }

        /*
         * ---------- 消息数量 ----------
         */
        Integer messageCount =
                consultationMessageService
                        .getMessageCountBySessionId(
                                session.getId()
                        );

        responseDTO.setMessageCount(messageCount);

        /*
         * ---------- 最后一条消息 ----------
         */
        ConsultationMessageResponseDTO lastMessage =
                consultationMessageService
                        .getLastMessageBySessionId(
                                session.getId()
                        );

        if (lastMessage != null) {

            responseDTO.setLastMessageContent(
                    lastMessage.getContent()
            );

            responseDTO.setLastMessageTime(
                    lastMessage.getCreatedAt()
            );

            /*
             * 会话持续时间：
             *
             * 最后一条消息时间
             *      -
             * 会话开始时间
             */
            long durationMinutes = calculateDurationMinutes(
                            session.getStartedAt(),
                            lastMessage.getCreatedAt()
                    );

            responseDTO.setDurationMinutes(
                    durationMinutes
            );

        } else {

            /*
             * 新创建但还没发送消息的会话
             */
            responseDTO.setLastMessageContent(null);
            responseDTO.setLastMessageTime(null);
            responseDTO.setDurationMinutes(0L);
        }

        return responseDTO;
    }
    /**
     * 计算会话持续时间
     *
     * @param startedAt       会话开始时间
     * @param lastMessageTime 最后一条消息时间
     */
    private long calculateDurationMinutes(
            LocalDateTime startedAt,
            LocalDateTime lastMessageTime) {

        if (startedAt == null ||
                lastMessageTime == null) {
            return 0L;
        }

        long minutes =
                Duration.between(
                        startedAt,
                        lastMessageTime
                ).toMinutes();

        return Math.max(minutes, 0L);
    }
    /**
     * 页码参数处理
     */
    private int normalizePageNum(Integer pageNum) {

        if (pageNum == null || pageNum < 1) {
            return DEFAULT_PAGE_NUM;
        }

        return pageNum;
    }
    /**
     * 每页数量参数处理
     */
    private int normalizePageSize(Integer pageSize) {

        if (pageSize == null || pageSize < 1) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(pageSize, MAX_PAGE_SIZE);
    }
    /**
     * 获取当前用户有权访问的咨询会话
     *
     * 普通用户只能访问自己的会话，
     * 管理员可以访问所有会话。
     *
     * @param sessionId     会话 ID
     * @param currentUserId 当前登录用户 ID
     * @param roleType      当前用户角色
     * @return 会话实体
     */
    public ConsultationSession getAccessibleSession(
            Long sessionId,
            Long currentUserId,
            Integer roleType) {
        // 1. 查询会话是否存在
        ConsultationSession session = consultationSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("咨询会话不存在");
        }
        // 2. 管理员可以直接访问
        if (UserType.ADMIN.getCode().equals(roleType)) {
            return session;
        }
        // 3. 普通用户只能访问自己的会话
        if (!Objects.equals(
                session.getUserId(),
                currentUserId)) {
            throw new BusinessException(
                    "无权访问该咨询会话"
            );
        }
        return session;
    }

    /**
     * 获取当前会话的结构化情绪分析。历史数据为空或格式异常时返回中性默认值。
     */
    public ConsultationEmotionResponseDTO getEmotionAnalysis(
            Long sessionId,
            Long currentUserId,
            Integer roleType) {
        ConsultationSession session = getAccessibleSession(
                sessionId,
                currentUserId,
                roleType
        );
        if (StrUtil.isBlank(session.getLastEmotionAnalysis())) {
            return ConsultationEmotionResponseDTO.neutral();
        }

        try {
            ConsultationEmotionResponseDTO emotion = JSONUtil.toBean(
                    session.getLastEmotionAnalysis(),
                    ConsultationEmotionResponseDTO.class
            );
            emotion.normalize();
            return emotion;
        } catch (Exception error) {
            log.warn("会话 {} 的历史情绪数据无法解析：{}", sessionId, error.getMessage());
            return ConsultationEmotionResponseDTO.neutral();
        }
    }

    /**
     * 保存一轮咨询完成后的最新情绪分析。
     */
    public void updateEmotionAnalysis(Long sessionId, String emotionAnalysisJson) {
        ConsultationSession session = ConsultationSession.builder()
                .id(sessionId)
                .lastEmotionAnalysis(emotionAnalysisJson)
                .lastEmotionUpdatedAt(LocalDateTime.now())
                .build();
        int affectedRows = consultationSessionMapper.updateById(session);
        if (affectedRows <= 0) {
            throw new BusinessException("保存会话情绪分析失败");
        }
    }

    public ConsultationSession getSessionForEmotionAnalysis(Long sessionId) {
        return consultationSessionMapper.selectById(sessionId);
    }

    public boolean isEmotionAnalysisCurrent(ConsultationSession session, Long assistantMessageId) {
        if (StrUtil.isBlank(session.getLastEmotionAnalysis())) { return false; }
        try {
            Long analyzed = JSONUtil.parseObj(session.getLastEmotionAnalysis())
                    .getLong("analyzedThroughMessageId", 0L);
            return analyzed >= assistantMessageId;
        } catch (RuntimeException error) {
            return false;
        }
    }

    public boolean updateEmotionAnalysisIfNewer(Long sessionId, String json, Long assistantMessageId) {
        return consultationSessionMapper.updateEmotionIfNewer(sessionId, json, assistantMessageId) > 0;
    }

    /**
     * 删除心理咨询会话
     *
     * 删除前会校验当前用户是否有权操作该会话。
     * consultation_message 表配置了 ON DELETE CASCADE，
     * 因此删除会话后，对应聊天消息会由数据库自动删除。
     *
     * @param sessionId     会话 ID
     * @param currentUserId 当前登录用户 ID
     * @param roleType      当前用户角色
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteSession(Long sessionId, Long currentUserId, Integer roleType) {
        // 1. 校验会话是否存在，并检查当前用户是否有权限删除
        getAccessibleSession(sessionId, currentUserId, roleType);
        // 2. 删除会话
        int affectedRows = consultationSessionMapper.deleteById(sessionId);
        // 3. 判断删除是否成功
        if (affectedRows <= 0) {
            throw new BusinessException("删除咨询会话失败");
        }
    }
}

package org.example.aispingboot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.example.aispingboot.DTO.response.ConsultationMessageResponseDTO;
import org.example.aispingboot.entity.ConsultationMessage;
import org.example.aispingboot.mapper.ConsultationMessageMapper;
import org.example.aispingboot.exception.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
@Service
public class ConsultationMessageService {
    @Autowired
    private ConsultationMessageMapper consultationMessageMapper;

    public ConsultationMessage saveUserMessage(Long sessionId, String content, String emotion_tag) {
        // 构建用户消息实体
         ConsultationMessage userMessage = ConsultationMessage.builder()
            .sessionId(sessionId)
            .senderType(1)
            .messageType(1)
            .content(content)
            .emotionTag(emotion_tag)
            .createdAt(LocalDateTime.now())
            .build();

        if (consultationMessageMapper.insert(userMessage) <= 0 || userMessage.getId() == null) {
            throw new BusinessException("保存用户消息失败");
        }
        return userMessage;
    }

    public ConsultationMessage saveAiMessage(Long sessionId, String content, String aiModel) {
        ConsultationMessage message = ConsultationMessage.builder()
                .sessionId(sessionId)
                .senderType(2)
                .messageType(1)
                .content(content)
                .aiModel(aiModel)
                .createdAt(LocalDateTime.now())
                .build();
        // 插入数据库
        if (consultationMessageMapper.insert(message) <= 0 || message.getId() == null) {
            throw new BusinessException("保存AI消息失败");
        }
        return message;
    }

    public Integer getMessageCountBySessionId(Long sessionId) {
        LambdaQueryWrapper<ConsultationMessage> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(ConsultationMessage::getSessionId, sessionId);

       Long count = consultationMessageMapper.selectCount(queryWrapper);
       return count.intValue();
    }

    // 获取会话的最后一条消息
    public ConsultationMessageResponseDTO getLastMessageBySessionId(Long sessionId) {
        LambdaQueryWrapper<ConsultationMessage> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(ConsultationMessage::getSessionId, sessionId)
                .orderByDesc(ConsultationMessage::getCreatedAt)
                .orderByDesc(ConsultationMessage::getId)
                .last("limit 1");

        ConsultationMessage lastMessage = consultationMessageMapper.selectOne(queryWrapper);
        return lastMessage != null ? convertToResponseDTO(lastMessage) : null;

    }

    private ConsultationMessageResponseDTO convertToResponseDTO(ConsultationMessage message) {
        if (message == null) {
            return null;
        }

        // 手动逐字段赋值，确保转换的准确性和可控性
        ConsultationMessageResponseDTO responseDTO = new ConsultationMessageResponseDTO();
        responseDTO.setId(message.getId());
        responseDTO.setSessionId(message.getSessionId());
        responseDTO.setSenderType(message.getSenderType());
        responseDTO.setMessageType(message.getMessageType());
        responseDTO.setContent(message.getContent());
        responseDTO.setEmotionTag(message.getEmotionTag());
        responseDTO.setAiModel(message.getAiModel());
        responseDTO.setCreatedAt(message.getCreatedAt());

        // 设置描述字段（通过实体方法获取）
        responseDTO.setSenderTypeDesc(message.getSenderTypeDesc());
        responseDTO.setMessageTypeDesc(message.getMessageTypeDesc());

        // 计算消息长度
        responseDTO.calculateContentLength();

        return responseDTO;
    }
    /**
     * 获取指定会话的全部聊天记录
     *
     * 按消息创建时间正序排列，
     * 保证前端按照真实聊天顺序展示。
     *
     * @param sessionId 会话 ID
     * @return 聊天消息列表
     */
    public List<ConsultationMessageResponseDTO> getMessagesBySessionId(Long sessionId) {
        // 1. 构造查询条件
        LambdaQueryWrapper<ConsultationMessage> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper
                .eq(
                        ConsultationMessage::getSessionId,
                        sessionId
                )
                .orderByAsc(
                        ConsultationMessage::getCreatedAt
                )
                .orderByAsc(
                        ConsultationMessage::getId
                );
        // 2. 查询数据库
        List<ConsultationMessage> messageList = consultationMessageMapper.selectList(
                        queryWrapper
                );
        // 3. Entity 转 ResponseDTO
        return messageList.stream()
                .map(this::convertToResponseDTO)
                .toList();
    }

    /**
     * 获取最近的用户消息，并恢复成正序供情绪分析使用。
     */
    public List<String> getRecentUserMessageContents(Long sessionId) {
        return getRecentUserMessageContents(sessionId, null);
    }

    public ConsultationMessage getMessageById(Long messageId) {
        return consultationMessageMapper.selectById(messageId);
    }

    public List<String> getRecentUserMessageContents(Long sessionId, Long throughMessageId) {
        LambdaQueryWrapper<ConsultationMessage> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper
                .eq(ConsultationMessage::getSessionId, sessionId)
                .eq(ConsultationMessage::getSenderType, 1)
                .le(throughMessageId != null, ConsultationMessage::getId, throughMessageId)
                .orderByDesc(ConsultationMessage::getCreatedAt)
                .orderByDesc(ConsultationMessage::getId)
                .last("limit 10");

        List<ConsultationMessage> recentMessages =
                consultationMessageMapper.selectList(queryWrapper);
        Collections.reverse(recentMessages);
        return recentMessages.stream()
                .map(ConsultationMessage::getContent)
                .toList();
    }
}

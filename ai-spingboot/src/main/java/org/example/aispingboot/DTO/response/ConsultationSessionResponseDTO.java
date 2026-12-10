package org.example.aispingboot.DTO.response;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ConsultationSessionResponseDTO {
    /*会话ID*/
    /**
     *
     *
     */
    /**
     * 会话 ID
     */
    private Long id;

    /**
     * 用户 ID
     */
    private Long userId;

    /**
     * 用户昵称
     *
     * 后台咨询记录页面需要展示用户信息。
     */
    private String userNickname;

    /**
     * 会话标题
     */
    private String sessionTitle;

    /**
     * 会话开始时间
     */
    private LocalDateTime startedAt;

    /**
     * 当前会话最后一条消息内容
     */
    private String lastMessageContent;

    /**
     * 最后一条消息时间
     */
    private LocalDateTime lastMessageTime;

    /**
     * 当前会话消息总数
     */
    private Integer messageCount;

    /**
     * 会话持续时长，单位：分钟
     */
    private Long durationMinutes;
}

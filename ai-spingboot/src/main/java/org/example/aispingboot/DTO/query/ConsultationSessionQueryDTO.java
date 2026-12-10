package org.example.aispingboot.DTO.query;

import lombok.Data;
/**
 * 咨询会话分页查询参数
 */
@Data
public class ConsultationSessionQueryDTO {
    /**
     * 当前页码
     */
    private Integer pageNum = 1;

    /**
     * 每页数量
     */
    private Integer pageSize = 10;

    /**
     * 用户 ID
     *
     * 管理员查询时可以指定用户，
     * 普通用户查询时由后端根据 Token 获取，
     * 不信任前端传入的 userId。
     */
    private Long userId;
}

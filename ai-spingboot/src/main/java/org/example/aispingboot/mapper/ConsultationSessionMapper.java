package org.example.aispingboot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.example.aispingboot.entity.ConsultationSession;

@Mapper
public interface ConsultationSessionMapper extends BaseMapper<ConsultationSession> {
    @Update("""
            UPDATE consultation_session
            SET last_emotion_analysis = #{json}, last_emotion_updated_at = CURRENT_TIMESTAMP
            WHERE id = #{sessionId}
              AND COALESCE(CASE WHEN JSON_VALID(last_emotion_analysis)
                    THEN CAST(JSON_UNQUOTE(JSON_EXTRACT(last_emotion_analysis,
                         '$.analyzedThroughMessageId')) AS UNSIGNED)
                    ELSE 0 END, 0) < #{assistantMessageId}
            """)
    int updateEmotionIfNewer(@Param("sessionId") Long sessionId,
            @Param("json") String json, @Param("assistantMessageId") Long assistantMessageId);
}

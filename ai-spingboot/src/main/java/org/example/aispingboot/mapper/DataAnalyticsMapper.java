package org.example.aispingboot.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.aispingboot.DTO.response.DashboardOverviewResponseDTO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface DataAnalyticsMapper {

    @Select("""
            SELECT
                (SELECT COUNT(*)
                   FROM `user` u
                  WHERE u.user_type = 1) AS totalUsers,
                (SELECT COUNT(DISTINCT activity.user_id)
                   FROM (
                         SELECT ed.user_id
                           FROM emotion_diary ed
                           INNER JOIN `user` u1 ON u1.id = ed.user_id AND u1.user_type = 1
                          WHERE ed.diary_date >= #{trendStartDate}
                            AND ed.diary_date <= #{trendEndDate}
                         UNION ALL
                         SELECT cs.user_id
                           FROM consultation_session cs
                           INNER JOIN `user` u2 ON u2.id = cs.user_id AND u2.user_type = 1
                          WHERE cs.started_at >= #{trendStartTime}
                            AND cs.started_at < #{trendEndExclusive}
                        ) activity) AS activeUsers,
                (SELECT COUNT(*)
                   FROM emotion_diary ed
                   INNER JOIN `user` u3 ON u3.id = ed.user_id AND u3.user_type = 1) AS totalDiaries,
                (SELECT COUNT(*)
                   FROM emotion_diary ed
                   INNER JOIN `user` u4 ON u4.id = ed.user_id AND u4.user_type = 1
                  WHERE ed.created_at >= #{todayStart}
                    AND ed.created_at < #{tomorrowStart}) AS todayNewDiaries,
                (SELECT COUNT(*)
                   FROM consultation_session cs
                   INNER JOIN `user` u5 ON u5.id = cs.user_id AND u5.user_type = 1) AS totalSessions,
                (SELECT COUNT(*)
                   FROM consultation_session cs
                   INNER JOIN `user` u6 ON u6.id = cs.user_id AND u6.user_type = 1
                  WHERE cs.started_at >= #{todayStart}
                    AND cs.started_at < #{tomorrowStart}) AS todayNewSessions,
                (SELECT COALESCE(ROUND(AVG(ed.mood_score), 1), 0.0)
                   FROM emotion_diary ed
                   INNER JOIN `user` u7 ON u7.id = ed.user_id AND u7.user_type = 1) AS avgMoodScore
            """)
    DashboardOverviewResponseDTO.SystemOverview selectSystemOverview(
            @Param("trendStartDate") LocalDate trendStartDate,
            @Param("trendEndDate") LocalDate trendEndDate,
            @Param("trendStartTime") LocalDateTime trendStartTime,
            @Param("trendEndExclusive") LocalDateTime trendEndExclusive,
            @Param("todayStart") LocalDateTime todayStart,
            @Param("tomorrowStart") LocalDateTime tomorrowStart);

    @Select("""
            SELECT ed.diary_date AS date,
                   COALESCE(ROUND(AVG(ed.mood_score), 1), 0.0) AS avgMoodScore,
                   COUNT(*) AS recordCount
              FROM emotion_diary ed
              INNER JOIN `user` u ON u.id = ed.user_id AND u.user_type = 1
             WHERE ed.diary_date >= #{startDate}
               AND ed.diary_date <= #{endDate}
             GROUP BY ed.diary_date
             ORDER BY ed.diary_date ASC
            """)
    List<DashboardOverviewResponseDTO.EmotionTrendItem> selectEmotionTrend(
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Select("""
            SELECT COALESCE(ROUND(AVG(duration.duration_minutes), 1), 0.0)
              FROM (
                    SELECT cs.id,
                           GREATEST(
                               COALESCE(
                                   TIMESTAMPDIFF(MINUTE, cs.started_at, MAX(cm.created_at)),
                                   0
                               ),
                               0
                           ) AS duration_minutes
                      FROM consultation_session cs
                      INNER JOIN `user` u ON u.id = cs.user_id AND u.user_type = 1
                      LEFT JOIN consultation_message cm ON cm.session_id = cs.id
                     GROUP BY cs.id, cs.started_at
                   ) duration
            """)
    BigDecimal selectAverageDurationMinutes();

    @Select("""
            SELECT DATE(cs.started_at) AS date,
                   COUNT(*) AS sessionCount,
                   COUNT(DISTINCT cs.user_id) AS userCount
              FROM consultation_session cs
              INNER JOIN `user` u ON u.id = cs.user_id AND u.user_type = 1
             WHERE cs.started_at >= #{startTime}
               AND cs.started_at < #{endExclusive}
             GROUP BY DATE(cs.started_at)
             ORDER BY DATE(cs.started_at) ASC
            """)
    List<DashboardOverviewResponseDTO.ConsultationDailyItem> selectConsultationDailyTrend(
            @Param("startTime") LocalDateTime startTime,
            @Param("endExclusive") LocalDateTime endExclusive);

    @Select("""
            SELECT dates.activity_date AS date,
                   COALESCE(new_users.newUsers, 0) AS newUsers,
                   COALESCE(diary_users.diaryUsers, 0) AS diaryUsers,
                   COALESCE(consultation_users.consultationUsers, 0) AS consultationUsers,
                   COALESCE(active_users.activeUsers, 0) AS activeUsers
              FROM (
                    SELECT DATE(u.created_at) AS activity_date
                      FROM `user` u
                     WHERE u.user_type = 1
                       AND u.created_at >= #{startTime}
                       AND u.created_at < #{endExclusive}
                    UNION
                    SELECT ed.diary_date AS activity_date
                      FROM emotion_diary ed
                      INNER JOIN `user` u1 ON u1.id = ed.user_id AND u1.user_type = 1
                     WHERE ed.diary_date >= #{startDate}
                       AND ed.diary_date <= #{endDate}
                    UNION
                    SELECT DATE(cs.started_at) AS activity_date
                      FROM consultation_session cs
                      INNER JOIN `user` u2 ON u2.id = cs.user_id AND u2.user_type = 1
                     WHERE cs.started_at >= #{startTime}
                       AND cs.started_at < #{endExclusive}
                   ) dates
              LEFT JOIN (
                    SELECT DATE(u.created_at) AS activity_date,
                           COUNT(*) AS newUsers
                      FROM `user` u
                     WHERE u.user_type = 1
                       AND u.created_at >= #{startTime}
                       AND u.created_at < #{endExclusive}
                     GROUP BY DATE(u.created_at)
                   ) new_users ON new_users.activity_date = dates.activity_date
              LEFT JOIN (
                    SELECT ed.diary_date AS activity_date,
                           COUNT(DISTINCT ed.user_id) AS diaryUsers
                      FROM emotion_diary ed
                      INNER JOIN `user` u3 ON u3.id = ed.user_id AND u3.user_type = 1
                     WHERE ed.diary_date >= #{startDate}
                       AND ed.diary_date <= #{endDate}
                     GROUP BY ed.diary_date
                   ) diary_users ON diary_users.activity_date = dates.activity_date
              LEFT JOIN (
                    SELECT DATE(cs.started_at) AS activity_date,
                           COUNT(DISTINCT cs.user_id) AS consultationUsers
                      FROM consultation_session cs
                      INNER JOIN `user` u4 ON u4.id = cs.user_id AND u4.user_type = 1
                     WHERE cs.started_at >= #{startTime}
                       AND cs.started_at < #{endExclusive}
                     GROUP BY DATE(cs.started_at)
                   ) consultation_users ON consultation_users.activity_date = dates.activity_date
              LEFT JOIN (
                    SELECT activity.activity_date,
                           COUNT(DISTINCT activity.user_id) AS activeUsers
                      FROM (
                            SELECT ed.diary_date AS activity_date, ed.user_id
                              FROM emotion_diary ed
                              INNER JOIN `user` u5 ON u5.id = ed.user_id AND u5.user_type = 1
                             WHERE ed.diary_date >= #{startDate}
                               AND ed.diary_date <= #{endDate}
                            UNION ALL
                            SELECT DATE(cs.started_at) AS activity_date, cs.user_id
                              FROM consultation_session cs
                              INNER JOIN `user` u6 ON u6.id = cs.user_id AND u6.user_type = 1
                             WHERE cs.started_at >= #{startTime}
                               AND cs.started_at < #{endExclusive}
                           ) activity
                     GROUP BY activity.activity_date
                   ) active_users ON active_users.activity_date = dates.activity_date
             ORDER BY dates.activity_date ASC
            """)
    List<DashboardOverviewResponseDTO.UserActivityItem> selectUserActivity(
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("startTime") LocalDateTime startTime,
            @Param("endExclusive") LocalDateTime endExclusive);
}

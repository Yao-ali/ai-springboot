package org.example.aispingboot.service;

import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.response.DashboardOverviewResponseDTO;
import org.example.aispingboot.mapper.DataAnalyticsMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DataAnalyticsService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int TREND_DAYS = 30;
    private static final BigDecimal ZERO_DECIMAL = BigDecimal.ZERO.setScale(1);

    private final DataAnalyticsMapper dataAnalyticsMapper;

    public DashboardOverviewResponseDTO getOverview() {
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        LocalDate trendStartDate = today.minusDays(TREND_DAYS - 1L);
        LocalDateTime trendStartTime = trendStartDate.atStartOfDay();
        LocalDateTime tomorrowStart = today.plusDays(1).atStartOfDay();
        LocalDateTime todayStart = today.atStartOfDay();

        DashboardOverviewResponseDTO.SystemOverview systemOverview = normalizeSystemOverview(
                dataAnalyticsMapper.selectSystemOverview(
                        trendStartDate,
                        today,
                        trendStartTime,
                        tomorrowStart,
                        todayStart,
                        tomorrowStart
                )
        );

        List<DashboardOverviewResponseDTO.EmotionTrendItem> emotionTrend = fillEmotionTrend(
                trendStartDate,
                dataAnalyticsMapper.selectEmotionTrend(trendStartDate, today)
        );

        List<DashboardOverviewResponseDTO.ConsultationDailyItem> consultationDailyTrend =
                fillConsultationTrend(
                        trendStartDate,
                        dataAnalyticsMapper.selectConsultationDailyTrend(
                                trendStartTime,
                                tomorrowStart
                        )
                );

        List<DashboardOverviewResponseDTO.UserActivityItem> userActivity = fillUserActivity(
                trendStartDate,
                dataAnalyticsMapper.selectUserActivity(
                        trendStartDate,
                        today,
                        trendStartTime,
                        tomorrowStart
                )
        );

        DashboardOverviewResponseDTO.ConsultationStats consultationStats =
                DashboardOverviewResponseDTO.ConsultationStats.builder()
                        .totalSessions(systemOverview.getTotalSessions())
                        .avgDurationMinutes(decimalOrZero(
                                dataAnalyticsMapper.selectAverageDurationMinutes()
                        ))
                        .dailyTrend(consultationDailyTrend)
                        .build();

        return DashboardOverviewResponseDTO.builder()
                .systemOverview(systemOverview)
                .emotionTrend(emotionTrend)
                .consultationStats(consultationStats)
                .userActivity(userActivity)
                .build();
    }

    private DashboardOverviewResponseDTO.SystemOverview normalizeSystemOverview(
            DashboardOverviewResponseDTO.SystemOverview overview) {
        if (overview == null) {
            overview = new DashboardOverviewResponseDTO.SystemOverview();
        }
        overview.setTotalUsers(longOrZero(overview.getTotalUsers()));
        overview.setActiveUsers(longOrZero(overview.getActiveUsers()));
        overview.setTotalDiaries(longOrZero(overview.getTotalDiaries()));
        overview.setTodayNewDiaries(longOrZero(overview.getTodayNewDiaries()));
        overview.setTotalSessions(longOrZero(overview.getTotalSessions()));
        overview.setTodayNewSessions(longOrZero(overview.getTodayNewSessions()));
        overview.setAvgMoodScore(decimalOrZero(overview.getAvgMoodScore()));
        return overview;
    }

    private List<DashboardOverviewResponseDTO.EmotionTrendItem> fillEmotionTrend(
            LocalDate startDate,
            List<DashboardOverviewResponseDTO.EmotionTrendItem> queryResult) {
        Map<LocalDate, DashboardOverviewResponseDTO.EmotionTrendItem> valuesByDate = new HashMap<>();
        for (DashboardOverviewResponseDTO.EmotionTrendItem item : safeList(queryResult)) {
            if (item != null && item.getDate() != null) {
                item.setAvgMoodScore(decimalOrZero(item.getAvgMoodScore()));
                item.setRecordCount(longOrZero(item.getRecordCount()));
                valuesByDate.put(item.getDate(), item);
            }
        }

        return buildDates(startDate).stream()
                .map(date -> valuesByDate.getOrDefault(
                        date,
                        DashboardOverviewResponseDTO.EmotionTrendItem.builder()
                                .date(date)
                                .avgMoodScore(ZERO_DECIMAL)
                                .recordCount(0L)
                                .build()
                ))
                .toList();
    }

    private List<DashboardOverviewResponseDTO.ConsultationDailyItem> fillConsultationTrend(
            LocalDate startDate,
            List<DashboardOverviewResponseDTO.ConsultationDailyItem> queryResult) {
        Map<LocalDate, DashboardOverviewResponseDTO.ConsultationDailyItem> valuesByDate = new HashMap<>();
        for (DashboardOverviewResponseDTO.ConsultationDailyItem item : safeList(queryResult)) {
            if (item != null && item.getDate() != null) {
                item.setSessionCount(longOrZero(item.getSessionCount()));
                item.setUserCount(longOrZero(item.getUserCount()));
                valuesByDate.put(item.getDate(), item);
            }
        }

        return buildDates(startDate).stream()
                .map(date -> valuesByDate.getOrDefault(
                        date,
                        DashboardOverviewResponseDTO.ConsultationDailyItem.builder()
                                .date(date)
                                .sessionCount(0L)
                                .userCount(0L)
                                .build()
                ))
                .toList();
    }

    private List<DashboardOverviewResponseDTO.UserActivityItem> fillUserActivity(
            LocalDate startDate,
            List<DashboardOverviewResponseDTO.UserActivityItem> queryResult) {
        Map<LocalDate, DashboardOverviewResponseDTO.UserActivityItem> valuesByDate = new HashMap<>();
        for (DashboardOverviewResponseDTO.UserActivityItem item : safeList(queryResult)) {
            if (item != null && item.getDate() != null) {
                item.setActiveUsers(longOrZero(item.getActiveUsers()));
                item.setNewUsers(longOrZero(item.getNewUsers()));
                item.setDiaryUsers(longOrZero(item.getDiaryUsers()));
                item.setConsultationUsers(longOrZero(item.getConsultationUsers()));
                valuesByDate.put(item.getDate(), item);
            }
        }

        return buildDates(startDate).stream()
                .map(date -> valuesByDate.getOrDefault(
                        date,
                        DashboardOverviewResponseDTO.UserActivityItem.builder()
                                .date(date)
                                .activeUsers(0L)
                                .newUsers(0L)
                                .diaryUsers(0L)
                                .consultationUsers(0L)
                                .build()
                ))
                .toList();
    }

    private List<LocalDate> buildDates(LocalDate startDate) {
        return java.util.stream.IntStream.range(0, TREND_DAYS)
                .mapToObj(startDate::plusDays)
                .toList();
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? Collections.emptyList() : values;
    }

    private Long longOrZero(Long value) {
        return value == null ? 0L : value;
    }

    private BigDecimal decimalOrZero(BigDecimal value) {
        return value == null ? ZERO_DECIMAL : value.setScale(1, RoundingMode.HALF_UP);
    }
}

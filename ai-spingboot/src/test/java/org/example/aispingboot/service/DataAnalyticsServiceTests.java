package org.example.aispingboot.service;

import org.example.aispingboot.DTO.response.DashboardOverviewResponseDTO;
import org.example.aispingboot.mapper.DataAnalyticsMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataAnalyticsServiceTests {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    @Mock
    private DataAnalyticsMapper dataAnalyticsMapper;

    @InjectMocks
    private DataAnalyticsService dataAnalyticsService;

    @Test
    void getOverviewReturnsThirtyContinuousDaysAndZeroFillsMissingDates() {
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        LocalDate firstDate = today.minusDays(29);

        DashboardOverviewResponseDTO.SystemOverview overview =
                DashboardOverviewResponseDTO.SystemOverview.builder()
                        .totalUsers(3L)
                        .activeUsers(1L)
                        .totalDiaries(12L)
                        .todayNewDiaries(0L)
                        .totalSessions(5L)
                        .todayNewSessions(0L)
                        .avgMoodScore(new BigDecimal("6.25"))
                        .build();

        DashboardOverviewResponseDTO.EmotionTrendItem todayEmotion =
                DashboardOverviewResponseDTO.EmotionTrendItem.builder()
                        .date(today)
                        .avgMoodScore(new BigDecimal("7.04"))
                        .recordCount(2L)
                        .build();

        DashboardOverviewResponseDTO.ConsultationDailyItem todayConsultation =
                DashboardOverviewResponseDTO.ConsultationDailyItem.builder()
                        .date(today)
                        .sessionCount(2L)
                        .userCount(1L)
                        .build();

        DashboardOverviewResponseDTO.UserActivityItem todayActivity =
                DashboardOverviewResponseDTO.UserActivityItem.builder()
                        .date(today)
                        .activeUsers(1L)
                        .newUsers(0L)
                        .diaryUsers(1L)
                        .consultationUsers(1L)
                        .build();

        when(dataAnalyticsMapper.selectSystemOverview(
                any(), any(), any(), any(), any(), any()
        )).thenReturn(overview);
        when(dataAnalyticsMapper.selectEmotionTrend(any(), any()))
                .thenReturn(List.of(todayEmotion));
        when(dataAnalyticsMapper.selectConsultationDailyTrend(any(), any()))
                .thenReturn(List.of(todayConsultation));
        when(dataAnalyticsMapper.selectUserActivity(any(), any(), any(), any()))
                .thenReturn(List.of(todayActivity));
        when(dataAnalyticsMapper.selectAverageDurationMinutes())
                .thenReturn(new BigDecimal("1.25"));

        DashboardOverviewResponseDTO result = dataAnalyticsService.getOverview();

        assertThat(result.getEmotionTrend()).hasSize(30);
        assertThat(result.getConsultationStats().getDailyTrend()).hasSize(30);
        assertThat(result.getUserActivity()).hasSize(30);

        assertThat(result.getEmotionTrend().get(0).getDate()).isEqualTo(firstDate);
        assertThat(result.getEmotionTrend().get(29).getDate()).isEqualTo(today);
        assertThat(result.getConsultationStats().getDailyTrend().get(0).getDate())
                .isEqualTo(firstDate);
        assertThat(result.getUserActivity().get(29).getDate()).isEqualTo(today);

        assertThat(result.getEmotionTrend().get(0).getAvgMoodScore())
                .isEqualByComparingTo("0.0");
        assertThat(result.getEmotionTrend().get(0).getRecordCount()).isZero();
        assertThat(result.getConsultationStats().getDailyTrend().get(0).getSessionCount())
                .isZero();
        assertThat(result.getUserActivity().get(0).getActiveUsers()).isZero();

        assertThat(result.getEmotionTrend().get(29).getAvgMoodScore())
                .isEqualByComparingTo("7.0");
        assertThat(result.getConsultationStats().getAvgDurationMinutes())
                .isEqualByComparingTo("1.3");
        assertThat(result.getSystemOverview().getAvgMoodScore())
                .isEqualByComparingTo("6.3");
        assertThat(result.getConsultationStats().getTotalSessions()).isEqualTo(5L);
    }
}

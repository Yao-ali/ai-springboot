package org.example.aispingboot.service;

import org.example.aispingboot.entity.ConsultationSession;
import org.example.aispingboot.mapper.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConsultationEmotionProgressTests {
    @Test
    void persistentMarkerSkipsDuplicateAndOlderEventsButAllowsNextRound() {
        ConsultationSessionService service = new ConsultationSessionService(
                mock(UserMapper.class), mock(ConsultationSessionMapper.class), mock(ConsultationMessageService.class));
        ConsultationSession session = ConsultationSession.builder()
                .lastEmotionAnalysis("{\"primaryEmotion\":\"中性\",\"analyzedThroughMessageId\":20}").build();
        assertThat(service.isEmotionAnalysisCurrent(session, 20L)).isTrue();
        assertThat(service.isEmotionAnalysisCurrent(session, 19L)).isTrue();
        assertThat(service.isEmotionAnalysisCurrent(session, 21L)).isFalse();
    }

    @Test
    void historicalAndMalformedJsonAreAnalyzedAgain() {
        ConsultationSessionService service = new ConsultationSessionService(
                mock(UserMapper.class), mock(ConsultationSessionMapper.class), mock(ConsultationMessageService.class));
        for (String json : new String[] {null, "", "invalid-json", "{\"primaryEmotion\":\"中性\"}"}) {
            assertThat(service.isEmotionAnalysisCurrent(
                    ConsultationSession.builder().lastEmotionAnalysis(json).build(), 20L)).isFalse();
        }
    }

    @Test
    void updateUsesMonotonicConditionalMapperAndDoesNotInsertBusinessRows() {
        ConsultationSessionMapper mapper = mock(ConsultationSessionMapper.class);
        ConsultationSessionService service = new ConsultationSessionService(
                mock(UserMapper.class), mapper, mock(ConsultationMessageService.class));
        when(mapper.updateEmotionIfNewer(7L, "{}", 20L)).thenReturn(1, 0);
        assertThat(service.updateEmotionAnalysisIfNewer(7L, "{}", 20L)).isTrue();
        assertThat(service.updateEmotionAnalysisIfNewer(7L, "{}", 20L)).isFalse();
        verify(mapper, times(2)).updateEmotionIfNewer(7L, "{}", 20L);
        verify(mapper, never()).insert(org.mockito.ArgumentMatchers.any(ConsultationSession.class));
    }
}

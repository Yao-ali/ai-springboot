package org.example.aispingboot.AiService;

import org.example.aispingboot.entity.*;
import org.example.aispingboot.mq.*;
import org.example.aispingboot.service.*;
import org.example.aispingboot.DTO.response.ConsultationMessageResponseDTO;
import org.example.aispingboot.rag.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.*;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import reactor.core.publisher.Flux;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PsychologicalSupportMqTests {
    private final ChatClient chat = mock(ChatClient.class, RETURNS_DEEP_STUBS);
    private final ChatClient emotion = mock(ChatClient.class, RETURNS_DEEP_STUBS);
    private final ConsultationMessageService messages = mock(ConsultationMessageService.class);
    private final ConsultationSessionService sessions = mock(ConsultationSessionService.class);
    private final AsyncEventPublisher publisher = mock(AsyncEventPublisher.class);
    private final ChatMemory memory = mock(ChatMemory.class);
    private final ConsultationCompletedEvent event = ConsultationCompletedEvent.create(5L, 7L, 10L, 11L);

    @Test
    void completedChatPublishesOnceAfterSavingAiThenCompletesWithSources() {
        prepareStream();
        List<StructOutPut.StreamChatEvent> events = service(publisher)
                .streamPsychologicalChat(7L, "fixture-input", 5L, 1).collectList().block(Duration.ofSeconds(2));
        assertThat(events).extracting(StructOutPut.StreamChatEvent::event).containsExactly("message", "sources");
        assertThat(events.get(1).sources()).containsExactly(new RagSource("article", "title", "category"));
        ArgumentCaptor<ConsultationCompletedEvent> captor = ArgumentCaptor.forClass(ConsultationCompletedEvent.class);
        var order = inOrder(messages, publisher);
        order.verify(messages).saveUserMessage(7L, "fixture-input", null);
        order.verify(messages).saveAiMessage(7L, "fixture-answer", "openai");
        order.verify(publisher).publishConsultation(captor.capture(), any(Runnable.class));
        assertThat(captor.getValue().userMessageId()).isEqualTo(10L);
        assertThat(captor.getValue().assistantMessageId()).isEqualTo(11L);
        verify(publisher, times(1)).publishConsultation(any(), any());
        verifyNoInteractions(emotion);
    }

    @Test
    void brokerFailureDoesNotFailChatAndFallbackRunsIndependently() {
        prepareStream();
        RabbitTemplate template = mock(RabbitTemplate.class);
        doThrow(new AmqpException("unavailable")).when(template).convertAndSend(anyString(), anyString(),
                any(Object.class), any(MessagePostProcessor.class), any(CorrelationData.class));
        java.util.List<Runnable> queuedFallback = new java.util.ArrayList<>();
        AsyncEventPublisher realPublisher = new AsyncEventPublisher(template, Runnable::run, queuedFallback::add);
        List<StructOutPut.StreamChatEvent> events = service(realPublisher)
                .streamPsychologicalChat(7L, "fixture-input", 5L, 1).collectList().block(Duration.ofSeconds(2));
        assertThat(events).hasSize(2);
        assertThat(queuedFallback).hasSize(1);
        verifyNoInteractions(emotion);
    }

    @Test
    void initialUserMessageIsReusedInsteadOfPersistingItTwice() {
        prepareStream();
        when(messages.getMessageCountBySessionId(7L)).thenReturn(1);
        ConsultationMessageResponseDTO initial = new ConsultationMessageResponseDTO();
        initial.setId(10L); initial.setSenderType(1); initial.setContent("fixture-input");
        when(messages.getLastMessageBySessionId(7L)).thenReturn(initial);
        service(publisher).streamPsychologicalChat(7L, "fixture-input", 5L, 1).collectList().block();
        verify(messages, never()).saveUserMessage(anyLong(), anyString(), any());
        verify(publisher).publishConsultation(argThat(e -> e.userMessageId().equals(10L)), any());
    }

    @Test
    void emotionConsumerReusesAnalysisAndDuplicateDoesNotWriteTwice() {
        prepareAnalysis();
        when(sessions.isEmotionAnalysisCurrent(any(), eq(11L))).thenReturn(false, true);
        when(emotion.prompt().system(anyString()).user(anyString()).call().content()).thenReturn("{\"primaryEmotion\":\"中性\"}");
        PsychologicalSupportService service = service(publisher);
        EmotionAnalysisConsumer consumer = new EmotionAnalysisConsumer(service);
        consumer.handle(event);
        consumer.handle(event);
        verify(sessions, times(1)).updateEmotionAnalysisIfNewer(eq(7L),
                argThat(json -> json.contains("\"analyzedThroughMessageId\":11")), eq(11L));
        verify(messages, times(1)).getRecentUserMessageContents(7L, 10L);
    }

    @Test
    void analysisFailureEscapesConsumerForRetryWithoutPersistingResult() {
        prepareAnalysis();
        when(emotion.prompt().system(anyString()).user(anyString()).call().content())
                .thenThrow(new IllegalStateException("provider unavailable"));
        assertThatThrownBy(() -> new EmotionAnalysisConsumer(service(publisher)).handle(event))
                .isInstanceOf(IllegalStateException.class);
        verify(sessions, never()).updateEmotionAnalysisIfNewer(any(), any(), any());
    }

    @Test
    void oldEventAndDeletedSessionSkipAnalysis() {
        when(sessions.getSessionForEmotionAnalysis(7L)).thenReturn(
                ConsultationSession.builder().id(7L).userId(5L).build(), (ConsultationSession) null);
        when(sessions.isEmotionAnalysisCurrent(any(), any())).thenReturn(true);
        PsychologicalSupportService service = service(publisher);
        service.analyzeAndSaveEmotion(event); service.analyzeAndSaveEmotion(event);
        verifyNoInteractions(emotion, messages);
    }

    @Test
    void mismatchedMessageCannotAnalyzeAnotherSession() {
        prepareAnalysis();
        when(messages.getMessageById(10L)).thenReturn(ConsultationMessage.builder()
                .id(10L).sessionId(999L).senderType(1).build());
        assertThatThrownBy(() -> service(publisher).analyzeAndSaveEmotion(event))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(emotion);
    }

    @Test
    void documentCitationWithoutArticleIdOrPageSurvivesStreamingAndMessageSave() {
        RagSource document = RagSource.document("doc-1", "练习.docx", 2, null, "第二节", "chunk-1", "实际引用");
        prepareStream(List.of(document));

        var events = stream();

        assertThat(events).extracting(StructOutPut.StreamChatEvent::event).containsExactly("message", "sources");
        assertThat(events.get(1).sources()).containsExactly(document);
        assertThat(document.page()).isNull();
        verify(messages).saveAiMessage(7L, "fixture-answer", "openai");
    }

    @Test
    void mixedSourcesKeepRetrievalOrderAndDeduplicateOnlyTheSameArticleOrDocumentChunk() {
        RagSource first = RagSource.document("shared-id", "练习.pdf", 2, 4, "第一节", "chunk-1", "首条引用");
        RagSource article = new RagSource("shared-id", "原有文章", "心理健康基础");
        RagSource duplicate = RagSource.document("shared-id", "练习.pdf", 2, 4, "第一节", "chunk-1", "重复引用");
        RagSource next = RagSource.document("shared-id", "练习.pdf", 2, 5, "第二节", "chunk-2", "另一片段");
        RagSource other = RagSource.document("doc-2", "其他.pdf", 1, 3, "第三节", "chunk-1", "其他文档");
        prepareStream(List.of(first, article, duplicate, article, next, other));

        assertThat(stream().get(1).sources()).containsExactly(first, article, next, other);
    }

    @Test
    void invalidSourcesDoNotCreateAnEventOrInterruptTheAnswer() {
        prepareStream(List.of(
                new RagSource(null, "无标识", "心理健康基础"),
                new RagSource("article-no-title", " ", "心理健康基础"),
                RagSource.document("doc-1", "无片段.pdf", 1, 1, null, " ", null),
                RagSource.document(null, "无标识.pdf", 1, 1, null, "chunk-1", null),
                "不是来源"));

        assertThat(stream()).extracting(StructOutPut.StreamChatEvent::event).containsExactly("message");
        verify(messages).saveAiMessage(7L, "fixture-answer", "openai");
    }

    private List<StructOutPut.StreamChatEvent> stream() {
        return service(publisher).streamPsychologicalChat(7L, "fixture-input", 5L, 1)
                .collectList().block(Duration.ofSeconds(2));
    }

    private PsychologicalSupportService service(AsyncEventPublisher eventPublisher) {
        return new PsychologicalSupportService(chat, emotion, memory, sessions, messages, eventPublisher);
    }
    private void prepareStream() {
        prepareStream(List.of(new RagSource("article", "title", "category")));
    }

    @SuppressWarnings("unchecked")
    private void prepareStream(List<?> sources) {
        when(sessions.getAccessibleSession(7L, 5L, 1))
                .thenReturn(ConsultationSession.builder().id(7L).userId(5L).build());
        when(messages.getMessageCountBySessionId(7L)).thenReturn(0);
        when(messages.saveUserMessage(7L, "fixture-input", null)).thenReturn(user());
        when(messages.saveAiMessage(7L, "fixture-answer", "openai")).thenReturn(assistant());
        ChatClientResponse response = mock(ChatClientResponse.class, RETURNS_DEEP_STUBS);
        when(response.chatResponse().getResult().getOutput().getText()).thenReturn("fixture-answer");
        when(response.context()).thenReturn(Map.of(RagContextAdvisor.RAG_SOURCES_CONTEXT_KEY, sources));
        when(chat.prompt(any(Prompt.class)).user(anyString()).advisors(any(java.util.function.Consumer.class))
                .stream().chatClientResponse()).thenReturn(Flux.just(response));
    }
    private void prepareAnalysis() {
        when(sessions.getSessionForEmotionAnalysis(7L))
                .thenReturn(ConsultationSession.builder().id(7L).userId(5L).build());
        when(messages.getMessageById(10L)).thenReturn(user());
        when(messages.getMessageById(11L)).thenReturn(assistant());
        when(messages.getRecentUserMessageContents(7L, 10L)).thenReturn(List.of("fixture-input"));
    }
    private ConsultationMessage user() {
        return ConsultationMessage.builder().id(10L).sessionId(7L).senderType(1).content("fixture-input").build();
    }
    private ConsultationMessage assistant() {
        return ConsultationMessage.builder().id(11L).sessionId(7L).senderType(2).content("fixture-answer").build();
    }
}

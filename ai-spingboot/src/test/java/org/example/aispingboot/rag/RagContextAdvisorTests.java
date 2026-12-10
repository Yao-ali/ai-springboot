package org.example.aispingboot.rag;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RagContextAdvisorTests {
    @Test
    void disabledFeatureDoesNotCallRetrieval() {
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        RagProperties properties = properties(false);
        RagContextAdvisor advisor = new RagContextAdvisor(
                retrievalService, new RagContextFormatter(), properties);
        StreamAdvisorChain chain = mock(StreamAdvisorChain.class);
        when(chain.nextStream(any())).thenReturn(Flux.empty());
        ChatClientRequest request = request();

        advisor.adviseStream(request, chain).blockLast(Duration.ofSeconds(1));

        verify(retrievalService, never()).retrieve(any());
        verify(chain).nextStream(request);
    }

    @Test
    void retrievalFailureFallsBackToOriginalRequest() {
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        when(retrievalService.retrieve(any())).thenThrow(new IllegalStateException("qdrant down"));
        RagContextAdvisor advisor = new RagContextAdvisor(
                retrievalService, new RagContextFormatter(), properties(true));
        StreamAdvisorChain chain = mock(StreamAdvisorChain.class);
        when(chain.nextStream(any())).thenReturn(Flux.empty());
        ChatClientRequest request = request();

        advisor.adviseStream(request, chain).blockLast(Duration.ofSeconds(1));

        ArgumentCaptor<ChatClientRequest> captor = ArgumentCaptor.forClass(ChatClientRequest.class);
        verify(chain).nextStream(captor.capture());
        assertThat(captor.getValue()).isSameAs(request);
    }

    @Test
    void contextFormattingFailureFallsBackToOriginalRequest() {
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        RagRetrievalResult hit = new RagRetrievalResult(
                List.of(new Document("knowledge")), List.of());
        when(retrievalService.retrieve(any())).thenReturn(hit);
        RagContextFormatter formatter = mock(RagContextFormatter.class);
        when(formatter.format(hit)).thenThrow(new IllegalArgumentException("invalid metadata"));
        RagContextAdvisor advisor = new RagContextAdvisor(
                retrievalService, formatter, properties(true));
        StreamAdvisorChain chain = mock(StreamAdvisorChain.class);
        when(chain.nextStream(any())).thenReturn(Flux.empty());
        ChatClientRequest request = request();

        advisor.adviseStream(request, chain).blockLast(Duration.ofSeconds(1));

        ArgumentCaptor<ChatClientRequest> captor = ArgumentCaptor.forClass(ChatClientRequest.class);
        verify(chain).nextStream(captor.capture());
        assertThat(captor.getValue()).isSameAs(request);
    }

    @Test
    void successfulRetrievalAddsSourcesToTheSameRequestContextAndRunsOnce() {
        RagRetrievalService retrievalService = mock(RagRetrievalService.class);
        RagSource source = new RagSource("article-1", "焦虑情绪管理", "心理健康基础");
        RagRetrievalResult hit = new RagRetrievalResult(
                List.of(new Document("knowledge")), List.of(source));
        when(retrievalService.retrieve("我最近很焦虑")).thenReturn(hit);
        RagContextAdvisor advisor = new RagContextAdvisor(
                retrievalService, new RagContextFormatter(), properties(true));
        StreamAdvisorChain chain = mock(StreamAdvisorChain.class);
        when(chain.nextStream(any())).thenReturn(Flux.empty());

        advisor.adviseStream(request(), chain).blockLast(Duration.ofSeconds(1));

        ArgumentCaptor<ChatClientRequest> captor = ArgumentCaptor.forClass(ChatClientRequest.class);
        verify(chain).nextStream(captor.capture());
        verify(retrievalService, times(1)).retrieve("我最近很焦虑");
        assertThat(captor.getValue().context())
                .containsEntry(RagContextAdvisor.RAG_SOURCES_CONTEXT_KEY, List.of(source));
    }

    private ChatClientRequest request() {
        return ChatClientRequest.builder()
                .prompt(new Prompt(
                        new SystemMessage("原有安全规则"),
                        new UserMessage("我最近很焦虑")
                ))
                .build();
    }

    private RagProperties properties(boolean enabled) {
        RagProperties properties = new RagProperties();
        properties.setEnabled(enabled);
        properties.setEmbeddingModel("BAAI/bge-m3");
        properties.validate();
        return properties;
    }
}

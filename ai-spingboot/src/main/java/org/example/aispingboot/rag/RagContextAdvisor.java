package org.example.aispingboot.rag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RagContextAdvisor implements StreamAdvisor {
    public static final int ORDER = Advisor.DEFAULT_CHAT_MEMORY_PRECEDENCE_ORDER + 100;
    public static final String RAG_SOURCES_CONTEXT_KEY = "rag.sources";

    private final RagRetrievalService retrievalService;
    private final RagContextFormatter contextFormatter;
    private final RagProperties properties;

    @Override
    public Flux<ChatClientResponse> adviseStream(
            ChatClientRequest request,
            StreamAdvisorChain chain) {
        if (!properties.isEnabled()) {
            return chain.nextStream(request);
        }

        String userMessage = request.prompt().getUserMessage().getText();
        long startedAt = System.currentTimeMillis();
        return Mono.fromCallable(() -> augmentRequest(request, retrievalService.retrieve(userMessage)))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(properties.getRetrievalTimeout())
                .onErrorResume(error -> {
                    log.warn("RAG检索降级 durationMs={}, errorType={}, reason={}",
                            System.currentTimeMillis() - startedAt,
                            error.getClass().getSimpleName(),
                            fallbackReason(error));
                    return Mono.just(request);
                })
                .flatMapMany(chain::nextStream);
    }

    private ChatClientRequest augmentRequest(
            ChatClientRequest request,
            RagRetrievalResult result) {
        if (result.isEmpty()) {
            return request;
        }

        Prompt originalPrompt = request.prompt();
        List<Message> messages = new ArrayList<>(originalPrompt.getInstructions());
        int insertIndex = 0;
        while (insertIndex < messages.size() && messages.get(insertIndex) instanceof SystemMessage) {
            insertIndex++;
        }
        messages.add(insertIndex, new SystemMessage(contextFormatter.format(result)));
        Prompt augmentedPrompt = new Prompt(messages, originalPrompt.getOptions());
        return request.mutate()
                .prompt(augmentedPrompt)
                .context(RAG_SOURCES_CONTEXT_KEY, result.sources())
                .build();
    }

    private String fallbackReason(Throwable error) {
        return error instanceof java.util.concurrent.TimeoutException ? "timeout" : "retrieval_error";
    }

    @Override
    public String getName() {
        return RagContextAdvisor.class.getSimpleName();
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}

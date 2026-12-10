package org.example.aispingboot.AiService;

import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.DTO.command.ConsultationSessionCreateDTO;
import org.example.aispingboot.DTO.response.ConsultationEmotionResponseDTO;
import org.example.aispingboot.DTO.response.ConsultationMessageResponseDTO;
import org.example.aispingboot.entity.ConsultationSession;
import org.example.aispingboot.entity.ConsultationMessage;
import org.example.aispingboot.mq.AsyncEventPublisher;
import org.example.aispingboot.mq.ConsultationCompletedEvent;
import org.example.aispingboot.rag.RagContextAdvisor;
import org.example.aispingboot.rag.RagDocumentFactory;
import org.example.aispingboot.rag.RagSource;
import org.example.aispingboot.service.ConsultationMessageService;
import org.example.aispingboot.service.ConsultationSessionService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
public class PsychologicalSupportService {

    private static final String EMOTION_ANALYSIS_PROMPT = """
            你是心理咨询对话的情绪分析器。请只依据下面的用户近期消息判断用户当前情绪，
            不要把助手的措辞当作用户情绪。仅输出一个合法 JSON 对象，不要输出 Markdown 或解释。
            字段必须包含：primaryEmotion、emotionScore(0-100)、isNegative、riskLevel(0-3)、
            keywords(字符串数组)、suggestion、icon、label、riskDescription、
            improvementSuggestions(字符串数组)、timestamp(当前毫秒时间戳)。
            riskLevel 含义：0 正常，1 关注，2 预警，3 危机。
            若出现明确自伤、自杀或伤人表达，应将 riskLevel 设为 3，并在建议中明确寻求现实中的紧急帮助。
            """;

    private final ChatClient chatClient;
    private final ChatClient emotionAnalysisClient;
    private final ChatMemory chatMemory;
    private final ConsultationSessionService consultationSessionService;
    private final ConsultationMessageService consultationMessageService;
    private final AsyncEventPublisher eventPublisher;
    private final Object[] emotionLocks = java.util.stream.IntStream.range(0, 64)
            .mapToObj(index -> new Object()).toArray();

    public PsychologicalSupportService(
            @Qualifier("open-ai") ChatClient chatClient,
            @Qualifier("emotion-analysis-ai") ChatClient emotionAnalysisClient,
            ChatMemory chatMemory,
            ConsultationSessionService consultationSessionService,
            ConsultationMessageService consultationMessageService,
            AsyncEventPublisher eventPublisher) {
        this.chatClient = chatClient;
        this.emotionAnalysisClient = emotionAnalysisClient;
        this.chatMemory = chatMemory;
        this.consultationSessionService = consultationSessionService;
        this.consultationMessageService = consultationMessageService;
        this.eventPublisher = eventPublisher;
    }

    public StructOutPut.StreamChatSession startSession(
            Long userId,
            ConsultationSessionCreateDTO createDTO) {
        ConsultationSession consultationSession =
                consultationSessionService.createSession(userId, createDTO);
        consultationMessageService.saveUserMessage(
                consultationSession.getId(),
                createDTO.getInitialMessage(),
                null
        );

        return new StructOutPut.StreamChatSession(
                consultationSession.getId(),
                userId,
                createDTO.getInitialMessage(),
                System.currentTimeMillis(),
                System.currentTimeMillis() + 86400000L,
                1,
                "ACTIVE"
        );
    }

    public Flux<StructOutPut.StreamChatEvent> streamPsychologicalChat(
            Long sessionId,
            String userMessage,
            Long currentUserId,
            Integer roleType) {
        // 恢复原项目已验证的桥接方式：Spring AI 每产生一个 fragment，
        // 立即通过 FluxSink 向 Controller 发布，而不是替换原有流式边界。
        return Flux.create(sink -> {
            ConsultationSession session = consultationSessionService.getAccessibleSession(
                    sessionId,
                    currentUserId,
                    roleType
            );
            Long userMessageId = saveUserMessageUnlessInitial(sessionId, userMessage);

            String conversationId = "conversation_" + sessionId;
            List<Message> userMessages = new ArrayList<>();
            userMessages.add(new UserMessage(userMessage));
            chatMemory.add(conversationId, userMessages);

            StringBuilder fullResponse = new StringBuilder();
            AtomicReference<List<RagSource>> ragSources = new AtomicReference<>(List.of());
            Prompt prompt = new Prompt(List.of(
                    new SystemMessage(PromptManage.PSYCHOLOGICAL_SUPPORT_SYSTEM_PROMPT)
            ));

            chatClient.prompt(prompt)
                    .user(userMessage)
                    .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .stream()
                    .chatClientResponse()
                    .doOnNext(response -> {
                        List<RagSource> responseSources = extractRagSources(response);
                        if (!responseSources.isEmpty()) {
                            ragSources.set(responseSources);
                        }
                        String fragment = extractContent(response);
                        if (!StringUtils.hasText(fragment)) {
                            return;
                        }
                        fullResponse.append(fragment);
                        sink.next(StructOutPut.StreamChatEvent.message(fragment));
                    })
                    .doOnComplete(() -> {
                        try {
                            String completeResponse = fullResponse.toString();
                            if (!StringUtils.hasText(completeResponse)) {
                                sink.error(new IllegalStateException("AI未返回有效内容"));
                                return;
                            }
                            ConsultationMessage assistantMessage = consultationMessageService.saveAiMessage(
                                    sessionId,
                                    completeResponse,
                                    "openai"
                            );

                            List<Message> aiMessages = new ArrayList<>();
                            aiMessages.add(new AssistantMessage(completeResponse));
                            chatMemory.add(conversationId, aiMessages);

                            ConsultationCompletedEvent event = ConsultationCompletedEvent.create(
                                    session.getUserId(), sessionId, userMessageId, assistantMessage.getId());
                            eventPublisher.publishConsultation(event, () -> analyzeAndSaveEmotion(event));
                            if (!ragSources.get().isEmpty()) {
                                sink.next(StructOutPut.StreamChatEvent.sources(ragSources.get()));
                            }
                            sink.complete();
                        } catch (Exception error) {
                            sink.error(error);
                        }
                    })
                    .doOnError(sink::error)
                    .subscribe();
        });
    }

    private String extractContent(ChatClientResponse response) {
        if (response == null
                || response.chatResponse() == null
                || response.chatResponse().getResult() == null
                || response.chatResponse().getResult().getOutput() == null) {
            return "";
        }
        return response.chatResponse().getResult().getOutput().getText();
    }

    private List<RagSource> extractRagSources(ChatClientResponse response) {
        if (response == null || response.context() == null) {
            return List.of();
        }
        Object value = response.context().get(RagContextAdvisor.RAG_SOURCES_CONTEXT_KEY);
        if (!(value instanceof Iterable<?> rawSources)) {
            return List.of();
        }

        record SourceKey(String id, String chunkId) {}
        Map<SourceKey, RagSource> uniqueSources = new LinkedHashMap<>();
        for (Object rawSource : rawSources) {
            if (!(rawSource instanceof RagSource source) || !StringUtils.hasText(source.title())) {
                continue;
            }
            if (source.documentSource()) {
                if (StringUtils.hasText(source.documentId()) && StringUtils.hasText(source.chunkId())) {
                    uniqueSources.putIfAbsent(new SourceKey(source.documentId(), source.chunkId()), source);
                }
            } else if (StringUtils.hasText(source.articleId()) && !StringUtils.hasText(source.documentId())
                    && (!StringUtils.hasText(source.sourceType())
                    || RagDocumentFactory.SOURCE_TYPE.equals(source.sourceType()))) {
                uniqueSources.putIfAbsent(new SourceKey(source.articleId(), null), source);
            }
        }
        return List.copyOf(uniqueSources.values());
    }

    private Long saveUserMessageUnlessInitial(Long sessionId, String userMessage) {
        Integer messageCount = consultationMessageService.getMessageCountBySessionId(sessionId);
        if (messageCount == 1) {
            ConsultationMessageResponseDTO lastMessage =
                    consultationMessageService.getLastMessageBySessionId(sessionId);
            if (lastMessage != null
                    && Integer.valueOf(1).equals(lastMessage.getSenderType())
                    && Objects.equals(userMessage, lastMessage.getContent())) {
                return lastMessage.getId();
            }
        }
        return consultationMessageService.saveUserMessage(sessionId, userMessage, null).getId();
    }

    public void analyzeAndSaveEmotion(ConsultationCompletedEvent event) {
        if (event == null || event.sessionId() == null || event.userId() == null
                || event.userMessageId() == null || event.assistantMessageId() == null
                || !"CONSULTATION_COMPLETED".equals(event.eventType())) {
            throw new IllegalArgumentException("咨询事件标识不完整");
        }
        synchronized (emotionLocks[Math.floorMod(event.sessionId().hashCode(), emotionLocks.length)]) {
            ConsultationSession session = consultationSessionService.getSessionForEmotionAnalysis(event.sessionId());
            if (session == null) { return; }
            if (!Objects.equals(session.getUserId(), event.userId())) {
                throw new IllegalArgumentException("咨询事件用户与会话不匹配");
            }
            if (consultationSessionService.isEmotionAnalysisCurrent(session, event.assistantMessageId())) {
                log.info("跳过已完成的情绪分析 eventId={}, sessionId={}, messageId={}",
                        event.eventId(), event.sessionId(), event.assistantMessageId());
                return;
            }
            ConsultationMessage user = consultationMessageService.getMessageById(event.userMessageId());
            ConsultationMessage assistant = consultationMessageService.getMessageById(event.assistantMessageId());
            if (user == null || assistant == null) {
                throw new IllegalArgumentException("咨询事件消息不存在");
            }
            if (!Objects.equals(user.getSessionId(), event.sessionId())
                    || !Objects.equals(assistant.getSessionId(), event.sessionId())
                    || !Integer.valueOf(1).equals(user.getSenderType())
                    || !Integer.valueOf(2).equals(assistant.getSenderType())
                    || event.userMessageId() >= event.assistantMessageId()) {
                throw new IllegalArgumentException("咨询事件消息与会话不匹配");
            }
            List<String> recentUserMessages =
                    consultationMessageService.getRecentUserMessageContents(
                            event.sessionId(), event.userMessageId());
            if (recentUserMessages.isEmpty()) {
                return;
            }

            String analysisContent = emotionAnalysisClient.prompt()
                    .system(EMOTION_ANALYSIS_PROMPT)
                    .user(String.join("\n", recentUserMessages))
                    .call()
                    .content();

            ConsultationEmotionResponseDTO emotion = parseEmotion(analysisContent);
            cn.hutool.json.JSONObject result = JSONUtil.parseObj(emotion);
            result.set("analyzedThroughMessageId", event.assistantMessageId());
            consultationSessionService.updateEmotionAnalysisIfNewer(
                    event.sessionId(), result.toString(), event.assistantMessageId()
            );
        }
    }

    private ConsultationEmotionResponseDTO parseEmotion(String rawContent) {
        if (!StringUtils.hasText(rawContent)) {
            throw new IllegalArgumentException("情绪分析结果为空");
        }
        int jsonStart = rawContent.indexOf('{');
        int jsonEnd = rawContent.lastIndexOf('}');
        if (jsonStart < 0 || jsonEnd <= jsonStart) {
            throw new IllegalArgumentException("情绪分析结果不是合法JSON");
        }

        ConsultationEmotionResponseDTO emotion = JSONUtil.toBean(
                rawContent.substring(jsonStart, jsonEnd + 1),
                ConsultationEmotionResponseDTO.class
        );
        emotion.normalize();
        return emotion;
    }
}

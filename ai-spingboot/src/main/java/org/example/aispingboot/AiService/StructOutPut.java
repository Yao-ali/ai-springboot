package org.example.aispingboot.AiService;

import org.example.aispingboot.rag.RagSource;

import java.util.List;

public class StructOutPut {
    public record StreamChatSession(
            Long sessionId,
            Long userHash,
            String initialMessage,
            Long startTime,
            Long expiryTime,
            Integer messageCount,
            String status
    ) {}

    public record StreamChatEvent(
            String event,
            String content,
            List<RagSource> sources
    ) {
        public StreamChatEvent {
            sources = sources == null ? List.of() : List.copyOf(sources);
        }

        public static StreamChatEvent message(String content) {
            return new StreamChatEvent("message", content, List.of());
        }

        public static StreamChatEvent sources(List<RagSource> sources) {
            return new StreamChatEvent("sources", null, sources);
        }
    }
}

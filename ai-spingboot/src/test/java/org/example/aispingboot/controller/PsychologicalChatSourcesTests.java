package org.example.aispingboot.controller;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.example.aispingboot.AiService.PsychologicalSupportService;
import org.example.aispingboot.AiService.StructOutPut;
import org.example.aispingboot.DTO.command.ConsultationStreamDTO;
import org.example.aispingboot.rag.RagSource;
import org.example.aispingboot.service.ConsultationMessageService;
import org.example.aispingboot.service.ConsultationSessionService;
import org.example.aispingboot.util.JwtTokenUtil;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PsychologicalChatSourcesTests {

    @Test
    void streamsMessagesThenSanitizedSourcesThenDone() {
        PsychologicalSupportService supportService = mock(PsychologicalSupportService.class);
        PsychologicalChat controller = controller(supportService);
        ConsultationStreamDTO request = request();
        RagSource source = new RagSource("article-1", "焦虑情绪管理", "心理健康基础");
        when(supportService.streamPsychologicalChat(7L, "我最近很焦虑", 11L, 1))
                .thenReturn(Flux.just(
                        StructOutPut.StreamChatEvent.message("先慢慢呼吸"),
                        StructOutPut.StreamChatEvent.sources(List.of(source))
                ));

        List<ServerSentEvent<String>> events = authenticatedStream(controller, request);

        assertThat(events).extracting(ServerSentEvent::event)
                .containsExactly("message", "sources", "done");
        JSONObject payload = JSONUtil.parseObj(events.get(1).data());
        JSONObject sourceJson = payload.getJSONObject("data")
                .getJSONArray("sources")
                .getJSONObject(0);
        assertThat(sourceJson.getStr("articleId")).isEqualTo("article-1");
        assertThat(sourceJson.getStr("title")).isEqualTo("焦虑情绪管理");
        assertThat(sourceJson.getStr("categoryName")).isEqualTo("心理健康基础");
        assertThat(sourceJson.keySet()).containsExactlyInAnyOrder(
                "articleId", "title", "categoryName");
    }

    @Test
    void serializesMixedCitationsBetweenIncrementalMessagesAndDone() {
        PsychologicalSupportService supportService = mock(PsychologicalSupportService.class);
        RagSource pdf = RagSource.document("doc-1", "练习.pdf", 3, 2, "四步练习", "chunk-1", "暂停、观察");
        RagSource word = RagSource.document("doc-2", "练习.docx", 1, null, null, "chunk-2", null);
        RagSource article = new RagSource("article-1", "焦虑情绪管理", "心理健康基础");
        when(supportService.streamPsychologicalChat(7L, "我最近很焦虑", 11L, 1))
                .thenReturn(Flux.just(
                        StructOutPut.StreamChatEvent.message("先"),
                        StructOutPut.StreamChatEvent.message("慢慢呼吸"),
                        StructOutPut.StreamChatEvent.sources(List.of(pdf, article, word))
                ));

        List<ServerSentEvent<String>> events = authenticatedStream(controller(supportService), request());

        assertThat(events).extracting(ServerSentEvent::event)
                .containsExactly("message", "message", "sources", "done");
        assertThat(JSONUtil.parseObj(events.get(0).data()).getJSONObject("data").getStr("content")).isEqualTo("先");
        assertThat(JSONUtil.parseObj(events.get(1).data()).getJSONObject("data").getStr("content")).isEqualTo("慢慢呼吸");
        var sources = JSONUtil.parseObj(events.get(2).data()).getJSONObject("data").getJSONArray("sources");
        assertThat(sources).hasSize(3);
        assertThat((Map<String, Object>) sources.getJSONObject(0))
                .containsEntry("sourceType", "knowledge_document").containsEntry("documentId", "doc-1")
                .containsEntry("title", "练习.pdf").containsEntry("chunkId", "chunk-1")
                .containsEntry("documentVersion", 3).containsEntry("page", 2)
                .containsEntry("section", "四步练习").containsEntry("excerpt", "暂停、观察")
                .doesNotContainKey("articleId");
        assertThat((Map<String, Object>) sources.getJSONObject(1))
                .containsEntry("articleId", "article-1").containsEntry("title", "焦虑情绪管理")
                .containsEntry("categoryName", "心理健康基础");
        assertThat((Map<String, Object>) sources.getJSONObject(2)).containsEntry("chunkId", "chunk-2")
                .doesNotContainKeys("page", "section", "excerpt");
    }

    @Test
    void noHitDoesNotProduceSourcesEvent() {
        PsychologicalSupportService supportService = mock(PsychologicalSupportService.class);
        PsychologicalChat controller = controller(supportService);
        ConsultationStreamDTO request = request();
        when(supportService.streamPsychologicalChat(7L, "我最近很焦虑", 11L, 1))
                .thenReturn(Flux.just(StructOutPut.StreamChatEvent.message("我会继续陪着你")));

        List<ServerSentEvent<String>> events = authenticatedStream(controller, request);

        assertThat(events).extracting(ServerSentEvent::event)
                .containsExactly("message", "done");
    }

    private PsychologicalChat controller(PsychologicalSupportService supportService) {
        return new PsychologicalChat(
                supportService,
                mock(ConsultationSessionService.class),
                mock(ConsultationMessageService.class));
    }

    private ConsultationStreamDTO request() {
        ConsultationStreamDTO request = new ConsultationStreamDTO();
        request.setSessionId(7L);
        request.setUserMessage("我最近很焦虑");
        return request;
    }

    private List<ServerSentEvent<String>> authenticatedStream(
            PsychologicalChat controller,
            ConsultationStreamDTO request) {
        JwtTokenUtil.TokenVerificationResult user =
                new JwtTokenUtil.TokenVerificationResult(11L, "user", 1, true);
        try (MockedStatic<JwtTokenUtil> jwt = mockStatic(JwtTokenUtil.class)) {
            jwt.when(JwtTokenUtil::getCurrentToken).thenReturn("token");
            jwt.when(() -> JwtTokenUtil.validateToken("token")).thenReturn(user);
            return controller.streamChat(request)
                    .collectList()
                    .block(Duration.ofSeconds(2));
        }
    }
}

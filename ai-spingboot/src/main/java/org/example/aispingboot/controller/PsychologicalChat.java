package org.example.aispingboot.controller;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.AiService.PsychologicalSupportService;
import org.example.aispingboot.AiService.StructOutPut;
import org.example.aispingboot.DTO.command.ConsultationSessionCreateDTO;
import org.example.aispingboot.DTO.command.ConsultationStreamDTO;
import org.example.aispingboot.DTO.query.ConsultationSessionQueryDTO;
import org.example.aispingboot.DTO.response.ConsultationEmotionResponseDTO;
import org.example.aispingboot.DTO.response.ConsultationMessageResponseDTO;
import org.example.aispingboot.DTO.response.ConsultationSessionResponseDTO;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.common.ResultCode;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.service.ConsultationMessageService;
import org.example.aispingboot.service.ConsultationSessionService;
import org.example.aispingboot.util.JwtTokenUtil;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/psychological-chat")
@RequiredArgsConstructor
public class PsychologicalChat {

    private final PsychologicalSupportService psychologicalSupportService;
    private final ConsultationSessionService consultationSessionService;
    private final ConsultationMessageService consultationMessageService;

    @PostMapping("/session/start")
    public Result<StructOutPut.StreamChatSession> startSession(
            @Valid @RequestBody ConsultationSessionCreateDTO createDTO) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        return Result.ok(psychologicalSupportService.startSession(currentUser.getUserId(), createDTO));
    }

    @GetMapping("/sessions")
    public Result<IPage<ConsultationSessionResponseDTO>> getSessionPage(
            @ModelAttribute ConsultationSessionQueryDTO queryDTO) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        return Result.ok(consultationSessionService.getSessionPage(
                currentUser.getUserId(),
                currentUser.getRoleType(),
                queryDTO
        ));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> streamChat(
            @Valid @RequestBody ConsultationStreamDTO streamDTO) {
        JwtTokenUtil.TokenVerificationResult currentUser = currentUser();
        if (currentUser == null) {
            return Flux.just(errorEvent(ResultCode.UNAUTHORIZED.getMsg()));
        }

        Flux<ServerSentEvent<String>> responseEvents = psychologicalSupportService
                .streamPsychologicalChat(
                        streamDTO.getSessionId(),
                        streamDTO.getUserMessage(),
                        currentUser.getUserId(),
                        currentUser.getRoleType()
                )
                .map(this::toResponseEvent);

        return responseEvents
                .concatWith(Flux.just(ServerSentEvent.<String>builder()
                        .event("done")
                        .data("{}")
                        .build()))
                .onErrorResume(error -> Flux.just(errorEvent(toClientErrorMessage(error))))
                // 恢复原项目的逐事件异步调度边界，确保每个 SSE 事件独立写出。
                .delayElements(Duration.ofMillis(50));
    }

    ServerSentEvent<String> toResponseEvent(StructOutPut.StreamChatEvent streamEvent) {
        if ("sources".equals(streamEvent.event())) {
            return ServerSentEvent.<String>builder()
                    .event("sources")
                    .data(JSONUtil.toJsonStr(Result.ok(Map.of(
                            "sources", streamEvent.sources().stream()
                                    .map(org.example.aispingboot.rag.RagSource::toEventPayload)
                                    .toList()
                    ))))
                    .build();
        }
        return ServerSentEvent.<String>builder()
                .event("message")
                .data(JSONUtil.toJsonStr(Result.ok(Map.of(
                        "content", streamEvent.content(),
                        "type", "normal"
                ))))
                .build();
    }

    @GetMapping("/sessions/{sessionId}/messages")
    public Result<List<ConsultationMessageResponseDTO>> getSessionMessages(
            @PathVariable Long sessionId) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        consultationSessionService.getAccessibleSession(
                sessionId,
                currentUser.getUserId(),
                currentUser.getRoleType()
        );
        return Result.ok(consultationMessageService.getMessagesBySessionId(sessionId));
    }

    @DeleteMapping("/sessions/{sessionId}")
    public Result<String> deleteSession(@PathVariable Long sessionId) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        consultationSessionService.deleteSession(
                sessionId,
                currentUser.getUserId(),
                currentUser.getRoleType()
        );
        return Result.ok("删除成功");
    }

    @GetMapping("/session/{sessionId}/emotion")
    public Result<ConsultationEmotionResponseDTO> getSessionEmotion(
            @PathVariable Long sessionId) {
        JwtTokenUtil.TokenVerificationResult currentUser = requireCurrentUser();
        return Result.ok(consultationSessionService.getEmotionAnalysis(
                sessionId,
                currentUser.getUserId(),
                currentUser.getRoleType()
        ));
    }

    private JwtTokenUtil.TokenVerificationResult currentUser() {
        JwtTokenUtil.TokenVerificationResult tokenInfo =
                JwtTokenUtil.validateToken(JwtTokenUtil.getCurrentToken());
        return tokenInfo != null && tokenInfo.isValid() ? tokenInfo : null;
    }

    private JwtTokenUtil.TokenVerificationResult requireCurrentUser() {
        JwtTokenUtil.TokenVerificationResult tokenInfo = currentUser();
        if (tokenInfo == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED.getMsg());
        }
        return tokenInfo;
    }

    private ServerSentEvent<String> errorEvent(String message) {
        return ServerSentEvent.<String>builder()
                .event("error")
                .data(JSONUtil.toJsonStr(Result.error(
                        ResultCode.ERROR.getCode(),
                        message,
                        null
                )))
                .build();
    }

    private String toClientErrorMessage(Throwable error) {
        if (error instanceof BusinessException && error.getMessage() != null) {
            return error.getMessage();
        }
        return "AI服务暂时不可用，请稍后重试";
    }
}

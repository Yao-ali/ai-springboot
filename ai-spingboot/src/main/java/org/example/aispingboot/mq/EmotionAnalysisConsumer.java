package org.example.aispingboot.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.AiService.PsychologicalSupportService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class EmotionAnalysisConsumer {
    private final PsychologicalSupportService supportService;
    @RabbitListener(queues = RabbitMqConstants.EMOTION_QUEUE)
    public void handle(ConsultationCompletedEvent event) {
        supportService.analyzeAndSaveEmotion(event);
        log.info("RabbitMQ情绪分析消费完成 eventId={}, sessionId={}, messageId={}",
                event.eventId(), event.sessionId(), event.assistantMessageId());
    }
}

package org.example.aispingboot.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.rag.RagIndexService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class RagIndexConsumer {
    private final RagIndexService indexService;
    @RabbitListener(queues = RabbitMqConstants.RAG_QUEUE)
    public void handle(KnowledgeArticleChangedEvent event) {
        if (event == null || !StringUtils.hasText(event.articleId()) || event.eventType() == null) {
            throw new IllegalArgumentException("文章事件标识不完整");
        }
        // Even late OFFLINE/DELETE events reconcile against CURRENT MySQL state.
        indexService.reindexArticle(event.articleId());
        log.info("RabbitMQ文章索引消费完成 eventId={}, eventType={}, articleId={}",
                event.eventId(), event.eventType(), event.articleId());
    }
}

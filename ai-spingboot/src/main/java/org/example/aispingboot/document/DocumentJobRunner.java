package org.example.aispingboot.document;

import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.mq.KnowledgeDocumentWorkEvent;
import org.example.aispingboot.mq.RabbitMqConstants;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
class DocumentJobRunner {
    private final DocumentCatalog catalog;
    private final DocumentJobProcessor processor;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate tx;
    private final TransactionTemplate savepoint;

    DocumentJobRunner(DocumentCatalog catalog, DocumentJobProcessor processor, RabbitTemplate rabbit,
                      PlatformTransactionManager manager) {
        this.catalog = catalog;
        this.processor = processor;
        this.rabbit = rabbit;
        this.tx = new TransactionTemplate(manager);
        this.savepoint = new TransactionTemplate(manager);
        this.savepoint.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    @Scheduled(fixedDelayString = "${knowledge.documents.dispatch-delay-ms:5000}")
    void dispatch() {
        try {
            for (DocumentCatalog.Due due : catalog.due()) {
                boolean claimed = Boolean.TRUE.equals(tx.execute(status ->
                        catalog.lock(due.id(), true).isPresent() && catalog.delayDispatch(due)));
                if (!claimed) continue;
                var correlation = new CorrelationData(UUID.randomUUID().toString());
                rabbit.convertAndSend(RabbitMqConstants.EXCHANGE, DocumentJobQueue.KEY,
                        new KnowledgeDocumentWorkEvent(due.id(), due.taskToken()), message -> {
                            message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                            message.getMessageProperties().setMessageId(correlation.getId());
                            return message;
                        }, correlation);
                correlation.getFuture().orTimeout(5, TimeUnit.SECONDS).whenComplete((confirm, error) -> {
                    if (error != null || !confirm.isAck() || correlation.getReturned() != null) {
                        log.warn("文档任务投递未确认，稍后重新投递 documentId={}", due.id());
                    }
                });
            }
        } catch (RuntimeException error) {
            log.warn("文档任务投递暂不可用 errorType={}", error.getClass().getSimpleName());
        }
    }

    @RabbitListener(queues = DocumentJobQueue.QUEUE, containerFactory = "documentListenerFactory")
    public void handle(KnowledgeDocumentWorkEvent event) {
        if (event == null || !isUuid(event.documentId()) || !isUuid(event.taskToken())) {
            throw new AmqpRejectAndDontRequeueException("文档任务标识不合法");
        }
        boolean exhausted = Boolean.TRUE.equals(tx.execute(status ->
                catalog.lock(event.documentId(), true)
                        .filter(entry -> event.taskToken().equals(entry.taskToken()) && catalog.isRunnable(entry))
                        .map(this::process).orElse(false)));
        if (exhausted) throw new AmqpRejectAndDontRequeueException("文档任务重试耗尽");
    }

    private boolean process(DocumentCatalog.Entry entry) {
        try {
            // The row lock survives the savepoint rollback. The next consumer only sees the committed retry state.
            savepoint.executeWithoutResult(status -> processor.execute(entry));
            return false;
        } catch (RuntimeException error) {
            log.warn("文档任务失败 documentId={}, job={}, attempt={}, errorType={}",
                    entry.id(), entry.jobType(), entry.attempts() + 1, error.getClass().getSimpleName());
            String reason = error instanceof DocumentJobProcessor.JobFailure ? error.getMessage() : switch (entry.jobType()) {
                case PARSE -> "解析失败，请核对文件格式和内容";
                case OCR -> "OCR 重处理失败，请检查私有存储和 OCR 配置";
                case INDEX -> "向量化失败，请检查 Embedding、Qdrant 和服务配置";
                case OFFLINE, DELETE -> "清理失败，请检查 Qdrant 和私有存储";
            };
            return catalog.fail(entry, reason);
        }
    }

    private boolean isUuid(String value) {
        if (value == null || value.length() != 36) return false;
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException error) {
            return false;
        }
    }
}

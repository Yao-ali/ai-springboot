package org.example.aispingboot.document;

import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.entity.KnowledgeCategory;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.KnowledgeCategoryMapper;
import org.example.aispingboot.rag.RagProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.example.aispingboot.document.DocumentCatalog.Job;
import static org.example.aispingboot.document.DocumentContent.*;

@Service
@Slf4j
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
class DocumentManagementService {
    record Summary(String id, int version, String originalName, DocumentParser.Format format, long sizeBytes,
                   String sha256, long categoryId, String categoryName, LocalDateTime createdAt, LocalDateTime updatedAt,
                   String parseStatus, String indexStatus, int warningCount, int blockCount, int chunkCount,
                   int filteredCount, String reviewKey, String activeIndexVersion, boolean deleted, Job jobType,
                   boolean pending, int attempts, String failedReason) {}

    record Page(List<Summary> records, long total) {}
    record Publication(String reviewKey, boolean acknowledgeWarnings) {}
    record Download(Path path, String name, boolean png) {}

    private final DocumentCatalog catalog;
    private final DocumentStorage storage;
    private final KnowledgeCategoryMapper categories;
    private final RagProperties rag;
    private final TransactionTemplate tx;

    DocumentManagementService(DocumentCatalog catalog, DocumentStorage storage, KnowledgeCategoryMapper categories,
                              RagProperties rag, PlatformTransactionManager manager) {
        this.catalog = catalog;
        this.storage = storage;
        this.categories = categories;
        this.rag = rag;
        this.tx = new TransactionTemplate(manager);
    }

    Page list(int page, int limit) {
        List<DocumentCatalog.Entry> entries = catalog.list((page - 1) * limit, limit);
        List<Long> ids = entries.stream().map(DocumentCatalog.Entry::categoryId).distinct().toList();
        Map<Long, String> names = ids.isEmpty() ? Map.of() : categories.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(KnowledgeCategory::getId, KnowledgeCategory::getCategoryName));
        return new Page(entries.stream().map(entry -> summary(entry, names.get(entry.categoryId()))).toList(), catalog.count());
    }

    Summary detail(String id) {
        var entry = find(id);
        var category = categories.selectById(entry.categoryId());
        return summary(entry, category == null ? null : category.getCategoryName());
    }

    Summary upload(MultipartFile file, long categoryId, long user) {
        String id = UUID.randomUUID().toString();
        KnowledgeCategory category = category(categoryId);
        DocumentStorage.Original original = store(id, file);
        try {
            tx.executeWithoutResult(status -> catalog.insert(id, original, user, categoryId, token()));
        } catch (RuntimeException error) {
            discardIfUncommitted(id, original);
            throw translate(error);
        }
        return summary(find(id), category.getCategoryName());
    }

    Summary replace(String id, MultipartFile file, long categoryId, long user) {
        available(id);
        KnowledgeCategory category = category(categoryId);
        DocumentStorage.Original original = store(id, file);
        try {
            mutate(id, entry -> {
                requireAvailable(entry);
                requireIdle(entry);
                if (entry.sha256().equals(original.sha256())) throw new BusinessException("文件内容与当前版本相同");
                catalog.replace(entry, original, user, categoryId);
                catalog.enqueue(id, Job.PARSE, token(), "QUEUED", "UNPUBLISHED", false);
            });
        } catch (RuntimeException error) {
            discardIfUncommitted(id, original);
            throw error;
        }
        return summary(find(id), category.getCategoryName());
    }

    List<Block> blocks(String id, Kind kind, int page, int limit) {
        return tx.execute(status -> catalog.blocks(available(id), kind, (page - 1) * limit, limit));
    }

    List<DocumentCatalog.Chunk> chunks(String id, int page, int limit) {
        return tx.execute(status -> catalog.chunks(available(id), (page - 1) * limit, limit));
    }

    Download original(String id) throws IOException {
        var entry = available(id);
        return new Download(storage.original(id, entry.revision(), entry.format()), entry.originalName(), false);
    }

    Download image(String id, String image) throws IOException {
        var entry = available(id);
        if (!catalog.hasImage(entry, image)) throw new BusinessException("图片不存在");
        Path png = storage.image(id, entry.revision(), image, "png");
        return Files.isRegularFile(png) ? new Download(png, image + ".png", true)
                : new Download(storage.image(id, entry.revision(), image, "bin"), image + ".bin", false);
    }

    void publish(String id, Publication approval) {
        mutate(id, entry -> {
            requireAvailable(entry);
            requireIdle(entry);
            if (!rag.isEnabled()) throw new BusinessException("RAG 功能已关闭");
            if (!"READY".equals(entry.parseStatus()) || entry.chunkCount() == 0) {
                throw new BusinessException("请先确认解析成功且存在可索引内容");
            }
            if (entry.reviewKey() == null || !Objects.equals(entry.reviewKey(), approval.reviewKey())) {
                throw new BusinessException("解析内容已变化，请重新打开预览审核");
            }
            if (entry.warningCount() > 0 && !approval.acknowledgeWarnings()) {
                throw new BusinessException("请确认已检查需复核的表格、图片和公式");
            }
            catalog.enqueue(id, Job.INDEX, token(), entry.parseStatus(), "QUEUED", false);
        });
    }

    void retryOcr(String id) {
        mutate(id, entry -> {
            requireAvailable(entry);
            requireIdle(entry);
            if (!"READY".equals(entry.parseStatus()) || !containsRetryableImages(entry)) {
                throw new BusinessException("没有可重试的 OCR 图片");
            }
            catalog.enqueue(id, Job.OCR, token(), "QUEUED", "UNPUBLISHED", false);
        });
    }

    void offline(String id) {
        if (catalog.find(id).filter(this::alreadyOffline).isPresent()) return;
        mutate(id, entry -> {
            requireAvailable(entry);
            if (alreadyOffline(entry)) return;
            if (entry.jobType() != null && entry.jobType() != Job.INDEX) {
                throw new BusinessException("当前状态不能下线，请等待现有任务或重试清理");
            }
            if (!entry.vectorsDirty() && !"PUBLISHED".equals(entry.indexStatus())) {
                throw new BusinessException("文档尚未发布");
            }
            catalog.enqueue(id, Job.OFFLINE, token(), entry.parseStatus(), "OFFLINE", false);
        });
    }

    private boolean alreadyOffline(DocumentCatalog.Entry entry) {
        return !entry.deleted() && "OFFLINE".equals(entry.indexStatus())
                && (entry.jobType() == Job.OFFLINE || !entry.vectorsDirty());
    }

    void delete(String id) {
        if (catalog.find(id).filter(entry -> !entry.deleted()).isEmpty()) return;
        withLockedDocument(id, entry -> entry.filter(current -> !current.deleted()).ifPresent(current ->
                catalog.enqueue(id, Job.DELETE, token(), current.parseStatus(), "OFFLINE", true)));
    }

    void retry(String id) {
        mutate(id, entry -> {
            if (entry.jobType() == null || entry.runAfter() != null || entry.failedReason() == null) {
                throw new BusinessException("没有已终止的失败任务");
            }
            String parse = entry.jobType() == Job.PARSE || entry.jobType() == Job.OCR ? "QUEUED" : entry.parseStatus();
            String index = entry.jobType() == Job.INDEX ? "QUEUED" : entry.indexStatus();
            catalog.enqueue(id, entry.jobType(), token(), parse, index, entry.deleted());
        });
    }

    private boolean containsRetryableImages(DocumentCatalog.Entry entry) {
        for (int offset = 0;; offset += 50) {
            var batch = catalog.blocks(entry, Kind.IMAGE, offset, 50);
            if (batch.stream().anyMatch(DocumentJobProcessor::retryable)) return true;
            if (batch.size() < 50) return false;
        }
    }

    private void mutate(String id, Consumer<DocumentCatalog.Entry> action) {
        withLockedDocument(id, row -> action.accept(row.orElseThrow(() -> new BusinessException("文档不存在"))));
    }

    private void withLockedDocument(String id, Consumer<Optional<DocumentCatalog.Entry>> action) {
        try {
            tx.executeWithoutResult(status -> action.accept(catalog.lock(id, false)));
        } catch (DataAccessException error) {
            throw translate(error);
        }
    }

    private RuntimeException translate(RuntimeException error) {
        if (error instanceof DuplicateKeyException) return new BusinessException("该文件内容已存在（SHA-256 重复）");
        if (error instanceof DataAccessException data && data.getMostSpecificCause() instanceof SQLException sql
                && (sql.getErrorCode() == 3572 || sql.getErrorCode() == 1205 || sql.getErrorCode() == 1213)) {
            return new BusinessException("文档正在处理，请稍后重试");
        }
        return error;
    }

    private void discardIfUncommitted(String id, DocumentStorage.Original original) {
        try {
            if (catalog.find(id).filter(entry -> original.revision().equals(entry.revision())).isEmpty()) {
                storage.deleteRevision(id, original.revision());
            }
        } catch (RuntimeException | IOException ignored) {
            log.warn("暂无法确认或清理未提交文档文件 documentId={}", id);
        }
    }

    private DocumentStorage.Original store(String id, MultipartFile file) {
        try {
            return storage.store(id, file);
        } catch (IOException error) {
            throw new BusinessException("无法保存文件，请检查私有存储目录");
        }
    }

    private KnowledgeCategory category(long id) {
        KnowledgeCategory category = categories.selectById(id);
        if (category == null || !Integer.valueOf(1).equals(category.getStatus())) {
            throw new BusinessException("请选择有效的知识分类");
        }
        return category;
    }

    private DocumentCatalog.Entry find(String id) {
        return catalog.find(id).orElseThrow(() -> new BusinessException("文档不存在"));
    }

    private DocumentCatalog.Entry available(String id) {
        var entry = find(id);
        requireAvailable(entry);
        return entry;
    }

    private void requireAvailable(DocumentCatalog.Entry entry) {
        if (entry.deleted()) throw new BusinessException("文档已删除，等待后台清理");
    }

    private void requireIdle(DocumentCatalog.Entry entry) {
        if (entry.runAfter() != null) throw new BusinessException("请等待当前任务完成");
    }

    private Summary summary(DocumentCatalog.Entry entry, String category) {
        return new Summary(entry.id(), entry.version(), entry.originalName(), entry.format(), entry.sizeBytes(),
                entry.sha256(), entry.categoryId(), category, entry.createdAt(), entry.updatedAt(), entry.parseStatus(),
                entry.indexStatus(), entry.warningCount(), entry.blockCount(), entry.chunkCount(), entry.filteredCount(),
                entry.reviewKey(), entry.activeIndexVersion(), entry.deleted(), entry.jobType(), entry.runAfter() != null,
                entry.attempts(), entry.failedReason());
    }

    private String token() { return UUID.randomUUID().toString(); }
}

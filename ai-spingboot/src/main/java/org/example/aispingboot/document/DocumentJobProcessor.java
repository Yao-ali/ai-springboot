package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.example.aispingboot.rag.RagProperties;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.example.aispingboot.document.DocumentContent.*;

@Service
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
class DocumentJobProcessor {
    static final String SOURCE_TYPE = "knowledge_document";

    private final DocumentCatalog catalog;
    private final DocumentStorage storage;
    private final List<DocumentParser> parsers;
    private final DocumentImageService images;
    private final StructuredDocumentChunker chunker;
    private final RagProperties rag;
    private final ObjectProvider<VectorStore> vectorStore;
    private final DocumentVectorCleanup vectorCleanup;

    void execute(DocumentCatalog.Entry entry) {
        try {
            switch (entry.jobType()) {
                case PARSE -> parse(entry);
                case OCR -> retryOcr(entry);
                case INDEX -> index(entry);
                case OFFLINE -> {
                    deleteVectors(entry);
                    catalog.clearVectorIds(entry);
                    catalog.finish(entry.id(), entry.parseStatus(), "OFFLINE", null, null, null);
                }
                case DELETE -> {
                    deleteVectors(entry);
                    storage.deleteDocument(entry.id());
                    catalog.remove(entry.id());
                }
            }
        } catch (InvalidPasswordException encrypted) {
            throw new JobFailure("PDF 已加密，需要先解除密码");
        } catch (IOException failure) {
            throw new JobFailure(entry.jobType() == DocumentCatalog.Job.PARSE
                    ? "无法解析原文，请检查文件是否损坏、受保护或超出解析限制"
                    : "无法读写文档文件，请检查存储空间和目录权限");
        }
    }

    private void parse(DocumentCatalog.Entry entry) throws IOException {
        DocumentParser parser = parsers.stream().filter(item -> item.supports(entry.format())).findFirst()
                .orElseThrow(() -> new JobFailure("没有可用的文件解析器"));
        storage.clearImages(entry.id(), entry.revision());
        save(entry, parser.parse(storage.original(entry.id(), entry.revision(), entry.format()),
                entry.format(), images.session(entry.id(), entry.revision())));
    }

    private void retryOcr(DocumentCatalog.Entry entry) throws IOException {
        var session = images.session(entry.id(), entry.revision());
        List<Block> blocks = new java.util.ArrayList<>();
        for (int offset = 0;; offset += 50) {
            List<Block> page = catalog.blocks(entry, null, offset, 50);
            for (Block block : page) {
                blocks.add(retryable(block) ? session.retry(block) : block);
            }
            if (page.size() < 50) break;
        }
        save(entry, blocks);
    }

    static boolean retryable(Block block) {
        return block.image() != null && block.image().id() != null
                && List.of("FAILED", "NOT_CONFIGURED", "EMPTY").contains(block.image().ocrStatus());
    }

    private void save(DocumentCatalog.Entry entry, List<Block> blocks) {
        List<StructuredDocumentChunker.Draft> chunks = chunker.chunk(blocks);
        if (blocks.stream().noneMatch(block -> block.kind() != Kind.FILTER)) {
            throw new JobFailure("文档没有可提取的正文、表格或图片");
        }
        catalog.saveContent(entry, blocks, chunks, rag.getIndexVersion());
    }

    private void index(DocumentCatalog.Entry entry) {
        if (!rag.isEnabled()) throw new JobFailure("RAG 已关闭，启用后可重试");
        if (entry.chunkCount() == 0) throw new JobFailure("没有可索引内容，请先检查解析和 OCR");
        if (entry.vectorsDirty()) vectorCleanup.deleteForReindex(entry.id(), entry.version());
        VectorStore store = vectorStore.getObject();
        for (int offset = 0; offset < entry.chunkCount(); offset += 16) {
            List<DocumentCatalog.Chunk> chunks = catalog.chunks(entry, offset, 16);
            store.add(chunks.stream().map(chunk -> vector(entry, chunk)).toList());
            catalog.rememberVectors(chunks, entry.taskToken(), rag.getIndexVersion());
        }
        catalog.finish(entry.id(), entry.parseStatus(), "PUBLISHED", entry.taskToken(),
                rag.getIndexVersion(), rag.getEmbeddingModel());
    }

    private Document vector(DocumentCatalog.Entry entry, DocumentCatalog.Chunk chunk) {
        String id = DocumentCatalog.vectorId(entry.taskToken(), chunk.id());
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceType", SOURCE_TYPE);
        metadata.put("status", 1);
        metadata.put("documentId", entry.id());
        metadata.put("documentName", entry.originalName());
        metadata.put("documentVersion", entry.version());
        metadata.put("format", entry.format().name());
        metadata.put("indexVersion", rag.getIndexVersion());
        metadata.put("embeddingModel", rag.getEmbeddingModel());
        metadata.put("publicationKey", entry.taskToken());
        metadata.put("chunkId", chunk.id());
        metadata.put("chunkIndex", chunk.sortOrder());
        metadata.put("contentType", chunk.contentType().name());
        metadata.put("section", chunk.sectionTitle());
        if (chunk.pageNumber() != null) metadata.put("page", chunk.pageNumber());
        return Document.builder().id(id).text(chunk.content()).metadata(metadata).build();
    }

    private void deleteVectors(DocumentCatalog.Entry entry) {
        if (entry.vectorsDirty()) vectorCleanup.deleteDocument(entry.id());
    }

    static class JobFailure extends RuntimeException {
        JobFailure(String message) { super(message); }
    }
}

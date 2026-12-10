package org.example.aispingboot.document;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.example.aispingboot.document.DocumentContent.*;

@Repository
@RequiredArgsConstructor
class DocumentCatalog {
    enum Job { PARSE, OCR, INDEX, OFFLINE, DELETE }

    record Entry(String id, String revision, int version, String originalName, DocumentParser.Format format,
                 long sizeBytes, String sha256, long categoryId, long uploadedBy, LocalDateTime createdAt,
                 LocalDateTime updatedAt, String parseStatus, String indexStatus, int warningCount, int blockCount,
                 int chunkCount, int filteredCount, String reviewKey, String publicationKey, String activeIndexVersion,
                 String activeEmbeddingModel, boolean deleted, boolean vectorsDirty, Job jobType, String taskToken, int attempts,
                 LocalDateTime runAfter, LocalDateTime dispatchAfter, String failedReason) {}

    record Due(String id, String taskToken) {}

    record Chunk(String id, String documentId, int documentVersion, int sortOrder, Integer pageNumber,
                 String sectionTitle, Kind contentType, String content, String indexVersion, String vectorId) {}

    record StoredBlock(int sortOrder, String payload) {}

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate batch;
    private final ObjectMapper json;

    Optional<Entry> find(String id) {
        return jdbc.sql("SELECT * FROM knowledge_document WHERE id = :id")
                .param("id", id).query(Entry.class).optional();
    }

    Optional<Entry> lock(String id, boolean worker) {
        String mode = worker ? " SKIP LOCKED" : " NOWAIT";
        return jdbc.sql("SELECT * FROM knowledge_document WHERE id = :id FOR UPDATE" + mode)
                .param("id", id).query(Entry.class).optional();
    }

    List<Entry> list(int offset, int limit) {
        return jdbc.sql("SELECT * FROM knowledge_document ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset")
                .param("limit", limit).param("offset", offset).query(Entry.class).list();
    }

    long count() {
        return jdbc.sql("SELECT COUNT(*) FROM knowledge_document").query(Long.class).single();
    }

    void insert(String id, DocumentStorage.Original original, long user, long categoryId, String token) {
        jdbc.sql("""
                INSERT INTO knowledge_document
                    (id, revision, version, original_name, format, size_bytes, sha256, category_id, uploaded_by,
                     created_at, updated_at, parse_status, index_status, job_type, task_token, run_after, dispatch_after)
                VALUES (:id, :revision, 1, :name, :format, :size, :sha, :category, :user,
                    CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3), 'QUEUED', 'UNPUBLISHED', 'PARSE', :token,
                    CURRENT_TIMESTAMP(3), CURRENT_TIMESTAMP(3))
                """).param("id", id).param("revision", original.revision()).param("name", original.name())
                .param("format", original.format().name()).param("size", original.size()).param("sha", original.sha256())
                .param("category", categoryId).param("user", user).param("token", token).update();
    }

    void replace(Entry entry, DocumentStorage.Original original, long user, long categoryId) {
        jdbc.sql("""
                UPDATE knowledge_document SET revision=:revision, version=version+1, original_name=:name,
                    format=:format, size_bytes=:size, sha256=:sha, category_id=:category, uploaded_by=:user,
                    warning_count=0, block_count=0, chunk_count=0, filtered_count=0, review_key=NULL WHERE id=:id
                """).param("id", entry.id()).param("revision", original.revision()).param("name", original.name())
                .param("format", original.format().name()).param("size", original.size()).param("sha", original.sha256())
                .param("category", categoryId).param("user", user).update();
    }

    void enqueue(String id, Job job, String token, String parseStatus, String indexStatus, boolean deleted) {
        jdbc.sql("""
                UPDATE knowledge_document SET job_type=:job, task_token=:token, attempts=0, failed_reason=NULL,
                    run_after=CURRENT_TIMESTAMP(3), dispatch_after=CURRENT_TIMESTAMP(3), updated_at=CURRENT_TIMESTAMP(3),
                    parse_status=:parse, index_status=:status, deleted=:deleted, vectors_dirty=(vectors_dirty OR :writesVectors),
                    publication_key=NULL, active_index_version=NULL, active_embedding_model=NULL WHERE id=:id
                """).param("id", id).param("job", job.name()).param("token", token)
                .param("parse", parseStatus).param("status", indexStatus).param("deleted", deleted)
                .param("writesVectors", job == Job.INDEX).update();
    }

    List<Due> due() {
        return jdbc.sql("""
                SELECT id, task_token FROM knowledge_document WHERE dispatch_after <= CURRENT_TIMESTAMP(3)
                ORDER BY dispatch_after LIMIT 32
                """).query(Due.class).list();
    }

    boolean delayDispatch(Due due) {
        return jdbc.sql("""
                UPDATE knowledge_document SET dispatch_after=DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL 45 SECOND)
                WHERE id=:id AND task_token=:token AND dispatch_after <= CURRENT_TIMESTAMP(3)
                """).param("id", due.id()).param("token", due.taskToken()).update() == 1;
    }

    boolean isRunnable(Entry entry) {
        return entry.runAfter() != null && jdbc.sql("SELECT CURRENT_TIMESTAMP(3)")
                .query(LocalDateTime.class).single().compareTo(entry.runAfter()) >= 0;
    }

    boolean fail(Entry entry, String reason) {
        int attempts = entry.attempts() + 1;
        boolean exhausted = attempts >= 4;
        String next = exhausted ? "NULL" : "DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL :seconds SECOND)";
        var statement = jdbc.sql("""
                UPDATE knowledge_document SET attempts=:attempts, failed_reason=:reason,
                    run_after=%s, dispatch_after=%s, parse_status=:parse, index_status=:status,
                    updated_at=CURRENT_TIMESTAMP(3) WHERE id=:id
                """.formatted(next, next)).param("attempts", attempts).param("reason", reason)
                .param("parse", exhausted && (entry.jobType() == Job.PARSE || entry.jobType() == Job.OCR)
                        ? "FAILED" : entry.parseStatus())
                .param("status", exhausted && entry.jobType() == Job.INDEX ? "FAILED" : entry.indexStatus())
                .param("id", entry.id());
        if (!exhausted) statement.param("seconds", 5 * attempts * attempts);
        statement.update();
        return exhausted;
    }

    List<Block> blocks(Entry entry, Kind kind, int offset, int limit) {
        String filter = kind == null ? "" : " AND content_type=:kind";
        var query = jdbc.sql("""
                SELECT sort_order, payload FROM knowledge_document_block
                WHERE document_id=:id AND document_version=:version
                """ + filter + " ORDER BY sort_order LIMIT :limit OFFSET :offset")
                .param("id", entry.id()).param("version", entry.version()).param("limit", limit).param("offset", offset);
        if (kind != null) query.param("kind", kind.name());
        return query.query(StoredBlock.class).list().stream().map(row -> decode(row.payload())).toList();
    }

    boolean hasImage(Entry entry, String imageId) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM knowledge_document_block
                WHERE document_id=:id AND document_version=:version
                  AND (image_id=:image OR JSON_SEARCH(payload, 'one', :image, NULL,
                    '$.formulas[*].previewId', '$.table.rows[*].cells[*].formulas[*].previewId') IS NOT NULL)
                """).param("id", entry.id()).param("version", entry.version()).param("image", imageId)
                .query(Long.class).single() > 0;
    }

    List<Chunk> chunks(Entry entry, int offset, int limit) {
        return jdbc.sql("""
                SELECT * FROM knowledge_document_chunk WHERE document_id=:id AND document_version=:version
                ORDER BY sort_order LIMIT :limit OFFSET :offset
                """).param("id", entry.id()).param("version", entry.version()).param("limit", limit).param("offset", offset)
                .query(Chunk.class).list();
    }

    void saveContent(Entry entry, List<Block> blocks, List<StructuredDocumentChunker.Draft> chunks, String indexVersion) {
        jdbc.sql("DELETE FROM knowledge_document_block WHERE document_id=:id").param("id", entry.id()).update();
        jdbc.sql("DELETE FROM knowledge_document_chunk WHERE document_id=:id").param("id", entry.id()).update();
        List<MapSqlParameterSource> blockRows = new java.util.ArrayList<>(blocks.size());
        int warnings = 0;
        int filtered = 0;
        int order = 0;
        for (Block block : blocks) {
            if (block.table() != null && block.table().reviewRequired()) warnings++;
            warnings += Math.toIntExact(block.formulaWarnings());
            if (block.image() != null && !List.of("DONE", "EMPTY").contains(block.image().ocrStatus())) warnings++;
            if (block.filter() != null) filtered += block.filter().removed().size();
            blockRows.add(new MapSqlParameterSource().addValue("id", entry.id()).addValue("version", entry.version())
                    .addValue("order", ++order).addValue("kind", block.kind().name())
                    .addValue("image", block.image() == null ? null : block.image().id()).addValue("payload", encode(block)));
        }
        batchInsert("""
                INSERT INTO knowledge_document_block (document_id, document_version, sort_order, content_type, image_id, payload)
                VALUES (:id, :version, :order, :kind, :image, :payload)
                """, blockRows);
        List<MapSqlParameterSource> chunkRows = chunks.stream().map(chunk -> new MapSqlParameterSource()
                .addValue("chunkId", stableId(entry.id() + ":" + entry.version() + ":" + chunk.sequence()))
                .addValue("id", entry.id()).addValue("version", entry.version()).addValue("order", chunk.sequence())
                .addValue("page", chunk.page()).addValue("section", StructuredDocumentChunker.clip(chunk.section(), 512))
                .addValue("kind", chunk.kind().name()).addValue("content", chunk.text()).addValue("indexVersion", indexVersion)).toList();
        batchInsert("""
                INSERT INTO knowledge_document_chunk (id, document_id, document_version, sort_order, page_number,
                    section_title, content_type, content, index_version)
                VALUES (:chunkId, :id, :version, :order, :page, :section, :kind, :content, :indexVersion)
                """, chunkRows);
        jdbc.sql("""
                UPDATE knowledge_document SET block_count=:blocks, chunk_count=:chunks,
                    warning_count=:warnings, filtered_count=:filtered, review_key=:reviewKey WHERE id=:id
                """).param("id", entry.id()).param("blocks", blocks.size()).param("chunks", chunks.size())
                .param("warnings", warnings).param("filtered", filtered).param("reviewKey", entry.taskToken()).update();
        finish(entry.id(), "READY", "UNPUBLISHED", null, null, null);
    }

    List<String> publicationKeys(String indexVersion, String model) {
        return jdbc.sql("""
                SELECT publication_key FROM knowledge_document WHERE deleted=FALSE AND index_status='PUBLISHED'
                    AND publication_key IS NOT NULL AND active_index_version=:version AND active_embedding_model=:model
                """).param("version", indexVersion).param("model", model).query(String.class).list();
    }

    void rememberVectors(List<Chunk> chunks, String token, String version) {
        List<MapSqlParameterSource> entries = chunks.stream().map(chunk -> new MapSqlParameterSource()
                .addValue("id", chunk.id()).addValue("vector", vectorId(token, chunk.id())).addValue("version", version)).toList();
        batchInsert("UPDATE knowledge_document_chunk SET vector_id=:vector, index_version=:version WHERE id=:id", entries);
    }

    static String vectorId(String token, String chunkId) {
        return stableId(token + ":" + chunkId);
    }

    private static String stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    void finish(String id, String parse, String index, String publication, String version, String model) {
        jdbc.sql("""
                UPDATE knowledge_document SET job_type=NULL, task_token=NULL, attempts=0, failed_reason=NULL,
                    run_after=NULL, dispatch_after=NULL, updated_at=CURRENT_TIMESTAMP(3), parse_status=:parse,
                    index_status=:status, publication_key=:key, active_index_version=:version, active_embedding_model=:model
                WHERE id=:id
                """).param("id", id).param("parse", parse).param("status", index)
                .param("key", publication).param("version", version).param("model", model).update();
    }

    void clearVectorIds(Entry entry) {
        jdbc.sql("UPDATE knowledge_document_chunk SET vector_id=NULL WHERE document_id=:id")
                .param("id", entry.id()).update();
        jdbc.sql("UPDATE knowledge_document SET vectors_dirty=FALSE WHERE id=:id")
                .param("id", entry.id()).update();
    }

    void remove(String id) {
        jdbc.sql("DELETE FROM knowledge_document WHERE id=:id").param("id", id).update();
    }

    private void batchInsert(String sql, List<MapSqlParameterSource> rows) {
        for (int offset = 0; offset < rows.size(); offset += 100) {
            batch.batchUpdate(sql, rows.subList(offset, Math.min(offset + 100, rows.size())).toArray(MapSqlParameterSource[]::new));
        }
    }

    private String encode(Block block) {
        try {
            return json.writeValueAsString(block);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法序列化文档块", error);
        }
    }

    private Block decode(String payload) {
        try {
            return json.readValue(payload, Block.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法读取文档块", error);
        }
    }
}

package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.aispingboot.rag.RagProperties;
import org.example.aispingboot.rag.RagSource;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
@Slf4j
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
public class DocumentRagSources {
    public static final String TYPE = DocumentJobProcessor.SOURCE_TYPE;

    private final DocumentCatalog catalog;
    private final RagProperties rag;

    public Filter.Expression searchFilter(String articleType) {
        var filters = new FilterExpressionBuilder();
        var articles = filters.and(filters.eq("sourceType", articleType), filters.eq("status", 1));
        List<String> keys = activeKeys();
        if (keys.isEmpty()) return articles.build();
        var documents = filters.and(filters.eq("sourceType", TYPE), filters.in("publicationKey", keys.toArray()));
        return filters.or(articles, documents).build();
    }

    public Set<String> currentKeys(List<Document> candidates) {
        if (candidates.stream().noneMatch(DocumentRagSources::isDocument)) return Set.of();
        // Recheck against the database after vector search to exclude versions withdrawn during retrieval.
        return new HashSet<>(activeKeys());
    }

    public boolean isCurrent(Document document, Set<String> current) {
        return current.contains(metadata(document, "publicationKey"))
                && rag.getIndexVersion().equals(metadata(document, "indexVersion"))
                && rag.getEmbeddingModel().equals(metadata(document, "embeddingModel"));
    }

    public static boolean isDocument(Document document) {
        return TYPE.equals(metadata(document, "sourceType"));
    }

    public static RagSource source(Document vector) {
        Integer version = positiveInteger(vector.getMetadata().get("documentVersion"));
        Integer page = positiveInteger(vector.getMetadata().get("page"));
        return RagSource.document(metadata(vector, "documentId"), metadata(vector, "documentName"), version, page,
                metadata(vector, "section"), metadata(vector, "chunkId"),
                StructuredDocumentChunker.clip(vector.getText().replaceAll("\\s+", " ").strip(), 160));
    }

    private static Integer positiveInteger(Object value) {
        if (!(value instanceof Number number)) return null;
        try {
            int integer = new BigDecimal(number.toString()).intValueExact();
            return integer > 0 ? integer : null;
        } catch (ArithmeticException | NumberFormatException invalidNumber) {
            return null;
        }
    }

    private List<String> activeKeys() {
        try {
            return catalog.publicationKeys(rag.getIndexVersion(), rag.getEmbeddingModel());
        } catch (org.springframework.dao.DataAccessException error) {
            log.warn("文档发布状态暂不可用 errorType={}", error.getClass().getSimpleName());
            return List.of();
        }
    }

    private static String metadata(Document document, String key) {
        Object value = document.getMetadata().get(key);
        return value == null ? "" : String.valueOf(value);
    }
}

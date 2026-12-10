package org.example.aispingboot.rag;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RagSource(String articleId, String title, String categoryName, String sourceType,
                        String documentId, Integer documentVersion, Integer page, String section,
                        String chunkId, String excerpt) {
    private static final String DOCUMENT_TYPE = "knowledge_document";

    public RagSource(String articleId, String title, String categoryName) {
        this(articleId, title, categoryName, null, null, null, null, null, null, null);
    }

    public static RagSource document(String id, String title, Integer documentVersion, Integer page,
                                     String section, String chunkId, String excerpt) {
        return new RagSource(null, title, null, DOCUMENT_TYPE, id, documentVersion, page, section, chunkId, excerpt);
    }

    public boolean documentSource() {
        return DOCUMENT_TYPE.equals(sourceType);
    }

    public Map<String, Object> toEventPayload() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("title", title);
        if (!documentSource()) {
            result.put("articleId", articleId);
            if (categoryName != null) result.put("categoryName", categoryName);
            return result;
        }

        result.put("sourceType", sourceType);
        result.put("documentId", documentId);
        result.put("chunkId", chunkId);
        if (documentVersion != null) result.put("documentVersion", documentVersion);
        if (page != null) result.put("page", page);
        if (StringUtils.hasText(section)) result.put("section", section);
        if (StringUtils.hasText(excerpt)) result.put("excerpt", excerpt);
        return result;
    }
}

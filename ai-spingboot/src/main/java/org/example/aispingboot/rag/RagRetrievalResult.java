package org.example.aispingboot.rag;

import org.springframework.ai.document.Document;

import java.util.List;

public record RagRetrievalResult(
        List<Document> documents,
        List<RagSource> sources,
        int candidateCount) {
    public RagRetrievalResult {
        documents = documents == null ? List.of() : List.copyOf(documents);
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    public RagRetrievalResult(List<Document> documents, List<RagSource> sources) {
        this(documents, sources, documents == null ? 0 : documents.size());
    }

    public static RagRetrievalResult empty() {
        return empty(0);
    }

    public static RagRetrievalResult empty(int candidateCount) {
        return new RagRetrievalResult(List.of(), List.of(), candidateCount);
    }

    public boolean isEmpty() {
        return documents.isEmpty();
    }
}

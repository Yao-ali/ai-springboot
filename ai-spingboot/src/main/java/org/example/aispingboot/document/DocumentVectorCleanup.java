package org.example.aispingboot.document;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Points.DeletePoints;
import io.qdrant.client.grpc.Points.Filter;
import io.qdrant.client.grpc.Points.PointsSelector;
import io.qdrant.client.grpc.Points.Range;
import io.qdrant.client.grpc.Points.UpdateStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.vectorstore.qdrant.autoconfigure.QdrantVectorStoreProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import static io.qdrant.client.ConditionFactory.matchKeyword;
import static io.qdrant.client.ConditionFactory.range;

@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(QdrantVectorStoreProperties.class)
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
class DocumentVectorCleanup {
    private static final Duration DELETE_DEADLINE = Duration.ofSeconds(10);

    private final ObjectProvider<QdrantClient> clients;
    private final QdrantVectorStoreProperties properties;

    void deleteDocument(String documentId) {
        delete(documentFilter(documentId).build());
    }

    void deleteForReindex(String documentId, int version) {
        if (version < 1) throw new IllegalArgumentException("文档版本必须为正整数");
        // Remove superseded versions and partial points from retries of this version.
        delete(documentFilter(documentId).addMust(range("documentVersion",
                Range.newBuilder().setLte(version).build())).build());
    }

    private Filter.Builder documentFilter(String documentId) {
        if (documentId == null || !UUID.fromString(documentId).toString().equals(documentId)) {
            throw new IllegalArgumentException("文档 ID 必须是标准 UUID");
        }
        return Filter.newBuilder()
                .addMust(matchKeyword("sourceType", DocumentJobProcessor.SOURCE_TYPE))
                .addMust(matchKeyword("documentId", documentId));
    }

    private void delete(Filter filter) {
        var request = DeletePoints.newBuilder()
                .setCollectionName(properties.getCollectionName())
                .setPoints(PointsSelector.newBuilder().setFilter(filter))
                .setWait(true)
                .build();
        try {
            var result = clients.getObject().deleteAsync(request, DELETE_DEADLINE).get();
            if (result.getStatus() != UpdateStatus.Completed) {
                throw new IllegalStateException("Qdrant 尚未确认文档向量删除");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("文档向量删除被中断", error);
        } catch (ExecutionException error) {
            throw new IllegalStateException("Qdrant 文档向量删除失败", error.getCause());
        }
    }
}

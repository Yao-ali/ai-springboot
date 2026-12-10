package org.example.aispingboot.document;

import com.google.common.util.concurrent.Futures;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.grpc.Points.DeletePoints;
import io.qdrant.client.grpc.Points.UpdateResult;
import io.qdrant.client.grpc.Points.UpdateStatus;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class DocumentVectorCleanupTests {
    @Test
    void requiresQdrantCompletionAndUsesTheExistingCollectionSetting() {
        QdrantClient client = mock(QdrantClient.class);
        when(client.deleteAsync(any(DeletePoints.class), any(Duration.class)))
                .thenReturn(Futures.immediateFuture(UpdateResult.newBuilder().setStatus(UpdateStatus.Acknowledged).build()));
        String documentId = UUID.randomUUID().toString();

        new ApplicationContextRunner()
                .withUserConfiguration(DocumentVectorCleanup.class)
                .withBean(QdrantClient.class, () -> client)
                .withPropertyValues("knowledge.documents.enabled=true",
                        "spring.ai.vectorstore.qdrant.collection-name=qa02-unit")
                .run(context -> {
                    assertThat(context).hasSingleBean(DocumentVectorCleanup.class);
                    var cleanup = context.getBean(DocumentVectorCleanup.class);
                    assertThatThrownBy(() -> cleanup.deleteDocument("not-a-document-id"))
                            .isInstanceOf(IllegalArgumentException.class);
                    verifyNoInteractions(client);
                    assertThatThrownBy(() -> cleanup.deleteDocument(documentId))
                            .isInstanceOf(IllegalStateException.class).hasMessageContaining("尚未确认");
                    verify(client).deleteAsync(argThat((DeletePoints request) ->
                                    request.getCollectionName().equals("qa02-unit") && request.getWait()
                                            && request.getPoints().getFilter().getMustCount() == 2),
                            eq(Duration.ofSeconds(10)));
                });
    }
}

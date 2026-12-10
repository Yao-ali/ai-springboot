package org.example.aispingboot.document;

import com.sun.net.httpserver.HttpServer;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import io.qdrant.client.grpc.Collections.Distance;
import io.qdrant.client.grpc.Collections.VectorParams;
import io.qdrant.client.grpc.Points.Filter;
import io.qdrant.client.grpc.Points.PointStruct;
import org.example.aispingboot.mapper.KnowledgeCategoryMapper;
import org.example.aispingboot.mq.KnowledgeDocumentWorkEvent;
import org.example.aispingboot.rag.RagProperties;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.ai.vectorstore.qdrant.autoconfigure.QdrantVectorStoreProperties;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static io.qdrant.client.ConditionFactory.match;
import static io.qdrant.client.ConditionFactory.matchKeyword;
import static io.qdrant.client.PointIdFactory.id;
import static io.qdrant.client.ValueFactory.value;
import static io.qdrant.client.VectorsFactory.vectors;
import static org.assertj.core.api.Assertions.*;
import static org.example.aispingboot.document.DocumentCatalog.Job;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named = "qa02.qdrant.it", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DocumentVectorCleanupQdrantTests {
    private static final Duration RPC = Duration.ofSeconds(10);
    private static final int DIMENSIONS = 1024;
    private static final String DOCUMENT = "knowledge_document";
    private static final String ARTICLE = "knowledge_article";

    @TempDir Path files;
    private final AtomicInteger embeddingCalls = new AtomicInteger();
    private final String collection = "qa02_cleanup_" + UUID.randomUUID().toString().replace("-", "");
    private final QdrantVectorStoreProperties properties = new QdrantVectorStoreProperties();
    private QdrantClient qdrant;
    private HttpServer embeddingServer;
    private VectorStore oldVectorStore;
    private boolean collectionOwned;

    @BeforeAll
    void startFixtures() throws Exception {
        qdrant = client(Integer.getInteger("qa02.qdrant.grpc-port", 6334));
        properties.setCollectionName(collection);
        var created = qdrant.createCollectionAsync(collection,
                VectorParams.newBuilder().setSize(DIMENSIONS).setDistance(Distance.Cosine).build(), RPC).get();
        collectionOwned = created.getResult();
        assertThat(collectionOwned).isTrue();
        System.out.printf("QA02 collection created: %s, dimensions=%d%n", collection, DIMENSIONS);

        embeddingServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        embeddingServer.createContext("/v1/embeddings", exchange -> {
            embeddingCalls.incrementAndGet();
            try (exchange) {
                exchange.getRequestBody().transferTo(java.io.OutputStream.nullOutputStream());
                byte[] error = "{\"error\":{\"message\":\"QA-02 HTTP 402\"}}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(402, error.length);
                exchange.getResponseBody().write(error);
            }
        });
        embeddingServer.start();
        var api = OpenAiApi.builder().baseUrl("http://127.0.0.1:" + embeddingServer.getAddress().getPort())
                .apiKey("qa02-local-fixture").build();
        var embedding = new OpenAiEmbeddingModel(api, MetadataMode.EMBED,
                OpenAiEmbeddingOptions.builder().model("BAAI/bge-m3").build(),
                RetryTemplate.builder().maxAttempts(1).build());
        oldVectorStore = QdrantVectorStore.builder(qdrant, embedding)
                .collectionName(collection).initializeSchema(false).build();
        assertThatThrownBy(() -> oldVectorStore.delete("sourceType == 'qa02_calibration_no_points'"))
                .hasMessageContaining("402");
        assertThat(embeddingCalls.getAndSet(0)).isEqualTo(1);
        System.out.println("QA02 baseline calibration: Spring AI delete received HTTP 402; counter reset");
    }

    @AfterAll
    void closeFixtures() throws Exception {
        try {
            if (collectionOwned) {
                assertThat(qdrant.deleteCollectionAsync(collection, RPC).get().getResult()).isTrue();
                assertThat(qdrant.listCollectionsAsync(RPC).get()).doesNotContain(collection);
                System.out.println("QA02 collection removed and absent: " + collection);
            }
        } finally {
            if (embeddingServer != null) embeddingServer.stop(0);
            if (qdrant != null) qdrant.close();
        }
    }

    @AfterEach
    void neverUsesEmbeddingForCleanup() {
        int count = embeddingCalls.get();
        System.out.println("QA02 Embedding HTTP calls during cleanup test: " + count);
        assertThat(count).isZero();
    }

    @Test
    void offlineAndDeleteKeepOtherDocumentsAndArticlesDuring402() throws Exception {
        var flow = new Workflow();
        String first = flow.addDocument();
        String second = flow.addDocument();
        Path firstFile = flow.original(first);
        Path secondFile = flow.original(second);
        put(first, 1, DOCUMENT);
        put(second, 1, DOCUMENT);
        // Even an article carrying the same document ID must survive.
        put(first, 1, ARTICLE);
        assertThat(count(first, DOCUMENT, null)).isEqualTo(2);
        assertThat(count(second, DOCUMENT, null)).isEqualTo(2);
        assertThat(count(first, ARTICLE, null)).isEqualTo(2);

        flow.management.offline(first);
        var offline = flow.event(first);
        flow.management.offline(first);
        assertThat(flow.event(first)).isEqualTo(offline);
        assertThat(flow.row(first).publicationKey()).isNull();
        flow.runner.handle(offline);
        flow.runner.handle(offline);
        flow.management.offline(first);
        assertThat(flow.row(first).indexStatus()).isEqualTo("OFFLINE");
        assertThat(flow.row(first).jobType()).isNull();
        assertThat(firstFile).exists();
        assertThat(count(first, DOCUMENT, null)).isZero();
        assertThat(count(second, DOCUMENT, null)).isEqualTo(2);
        assertThat(count(first, ARTICLE, null)).isEqualTo(2);
        System.out.println("QA02 offline A/B/article point counts: 0/2/2");

        flow.management.delete(second);
        var delete = flow.event(second);
        flow.management.delete(second);
        assertThat(flow.event(second)).isEqualTo(delete);
        assertThat(secondFile).exists();
        flow.runner.handle(delete);
        flow.runner.handle(delete);
        flow.management.delete(second);
        assertThat(flow.row(second)).isNull();
        assertThat(secondFile).doesNotExist();
        assertThat(count(second, DOCUMENT, null)).isZero();
        assertThat(count(first, ARTICLE, null)).isEqualTo(2);
        System.out.println("QA02 repeated delete B/article point counts: 0/2");
    }

    @Test
    void reindexCleanupPreservesTheNewerDocumentVersion() throws Exception {
        String document = UUID.randomUUID().toString();
        put(document, 1, DOCUMENT);
        put(document, 2, DOCUMENT);
        cleanup(qdrant).deleteForReindex(document, 1);
        cleanup(qdrant).deleteForReindex(document, 1);
        assertThat(count(document, DOCUMENT, 1)).isZero();
        assertThat(count(document, DOCUMENT, 2)).isEqualTo(2);
        System.out.println("QA02 scoped index cleanup old/new point counts: 0/2");
    }

    @Test
    void actualConnectionFailureRetainsBothJobsAndRetryCompletesAfterRecovery() throws Exception {
        var flow = new Workflow();
        String offlineId = flow.addDocument();
        String deleteId = flow.addDocument();
        Path original = flow.original(deleteId);
        put(offlineId, 1, DOCUMENT);
        put(deleteId, 1, DOCUMENT);
        flow.management.offline(offlineId);
        flow.management.delete(deleteId);
        var oldOffline = flow.event(offlineId);
        var oldDelete = flow.event(deleteId);
        int closedPort;
        try (var socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", 0));
            closedPort = socket.getLocalPort();
        }
        try (var unavailable = client(closedPort)) {
            flow.clients.put("qdrant", unavailable);
            for (var event : List.of(oldOffline, oldDelete)) {
                for (int attempt = 1; attempt < 4; attempt++) {
                    flow.runner.handle(event);
                    assertThat(flow.row(event.documentId()).attempts()).isEqualTo(attempt);
                    assertThat(flow.row(event.documentId()).runAfter()).isNotNull();
                }
                assertThatThrownBy(() -> flow.runner.handle(event)).isInstanceOf(AmqpRejectAndDontRequeueException.class);
                var failed = flow.row(event.documentId());
                assertThat(failed.attempts()).isEqualTo(4);
                assertThat(failed.runAfter()).isNull();
                assertThat(failed.failedReason()).contains("Qdrant");
                assertThat(failed.vectorsDirty()).isTrue();
                assertThat(count(event.documentId(), DOCUMENT, null)).isEqualTo(2);
            }
            assertThat(original).exists();
            verify(flow.catalog, never()).remove(deleteId);
            verify(flow.catalog, never()).clearVectorIds(any());
            System.out.println("QA02 gRPC unavailable: four attempts per job; both point counts still 2, file retained");
        }

        flow.clients.put("qdrant", qdrant);
        flow.management.retry(offlineId);
        flow.management.retry(deleteId);
        assertThat(flow.event(offlineId)).isNotEqualTo(oldOffline);
        assertThat(flow.event(deleteId)).isNotEqualTo(oldDelete);
        flow.runner.handle(oldOffline);
        flow.runner.handle(oldDelete);
        assertThat(count(offlineId, DOCUMENT, null)).isEqualTo(2);
        assertThat(count(deleteId, DOCUMENT, null)).isEqualTo(2);
        flow.runner.handle(flow.event(offlineId));
        flow.runner.handle(flow.event(deleteId));
        assertThat(flow.row(offlineId).jobType()).isNull();
        assertThat(flow.row(offlineId).vectorsDirty()).isFalse();
        assertThat(flow.row(deleteId)).isNull();
        assertThat(original).doesNotExist();
        assertThat(count(offlineId, DOCUMENT, null)).isZero();
        assertThat(count(deleteId, DOCUMENT, null)).isZero();
        System.out.println("QA02 after reconnect and manual retry: offline/delete point counts 0/0");
    }

    private QdrantClient client(int port) {
        return new QdrantClient(QdrantGrpcClient.newBuilder("127.0.0.1", port, false).build());
    }

    private DocumentVectorCleanup cleanup(QdrantClient client) {
        var factory = new StaticListableBeanFactory(Map.of("qdrant", client));
        return new DocumentVectorCleanup(factory.getBeanProvider(QdrantClient.class), properties);
    }

    private void put(String document, int version, String source) throws Exception {
        List<PointStruct> points = new ArrayList<>();
        List<Float> vector = new ArrayList<>(Collections.nCopies(DIMENSIONS, 0f));
        vector.set(0, 1f);
        for (int n = 0; n < 2; n++) {
            String chunk = UUID.randomUUID().toString();
            UUID pointId = UUID.fromString(DocumentCatalog.vectorId(UUID.randomUUID().toString(), chunk));
            points.add(PointStruct.newBuilder().setId(id(pointId)).setVectors(vectors(vector))
                    .putAllPayload(Map.of("sourceType", value(source), "documentId", value(document),
                            "documentVersion", value(version), "chunkId", value(chunk), "contentType", value("TEXT")))
                    .build());
        }
        qdrant.upsertAsync(collection, points, RPC).get();
    }

    private long count(String document, String source, Integer version) throws Exception {
        var filter = Filter.newBuilder().addMust(matchKeyword("sourceType", source))
                .addMust(matchKeyword("documentId", document));
        if (version != null) filter.addMust(match("documentVersion", version));
        return qdrant.countAsync(collection, filter.build(), true, RPC).get();
    }

    // Only persistence and Rabbit delivery are simulated. Services, handler, files and Qdrant are real.
    private final class Workflow {
        private final DocumentCatalog catalog = mock(DocumentCatalog.class);
        private final Map<String, DocumentCatalog.Entry> rows = new HashMap<>();
        private final Map<String, Object> clients = new HashMap<>();
        private final DocumentStorage storage;
        private final DocumentManagementService management;
        private final DocumentJobRunner runner;

        Workflow() {
            clients.put("qdrant", qdrant);
            clients.put("vectorStore", oldVectorStore);
            var factory = new StaticListableBeanFactory(clients);
            var cleaner = new DocumentVectorCleanup(factory.getBeanProvider(QdrantClient.class), properties);
            var config = new DocumentProperties();
            config.setStorageRoot(files.toString());
            storage = new DocumentStorage(config);
            var rag = new RagProperties();
            var transaction = mock(PlatformTransactionManager.class);
            when(transaction.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
            management = new DocumentManagementService(catalog, storage, mock(KnowledgeCategoryMapper.class), rag, transaction);
            var processor = new DocumentJobProcessor(catalog, storage, List.of(), null, null, rag,
                    factory.getBeanProvider(VectorStore.class), cleaner);
            runner = new DocumentJobRunner(catalog, processor, mock(RabbitTemplate.class), transaction);

            when(catalog.find(anyString())).thenAnswer(call -> Optional.ofNullable(row(call.getArgument(0))));
            when(catalog.lock(anyString(), anyBoolean())).thenAnswer(call -> Optional.ofNullable(row(call.getArgument(0))));
            when(catalog.isRunnable(any())).thenAnswer(call -> ((DocumentCatalog.Entry) call.getArgument(0)).runAfter() != null);
            doAnswer(call -> {
                String id = call.getArgument(0);
                var old = row(id);
                rows.put(id, entry(id, old.revision(), call.getArgument(4), call.getArgument(5), old.vectorsDirty(),
                        call.getArgument(1), call.getArgument(2), 0, true, null));
                return null;
            }).when(catalog).enqueue(anyString(), any(), anyString(), anyString(), anyString(), anyBoolean());
            when(catalog.fail(any(), anyString())).thenAnswer(call -> {
                DocumentCatalog.Entry old = call.getArgument(0);
                int attempts = old.attempts() + 1;
                rows.put(old.id(), entry(old.id(), old.revision(), old.indexStatus(), old.deleted(), true,
                        old.jobType(), old.taskToken(), attempts, attempts < 4, call.getArgument(1)));
                return attempts == 4;
            });
            doAnswer(call -> {
                String id = call.getArgument(0);
                rows.put(id, entry(id, row(id).revision(), "OFFLINE", false, false, null, null, 0, false, null));
                return null;
            }).when(catalog).finish(anyString(), eq("READY"), eq("OFFLINE"), isNull(), isNull(), isNull());
            doAnswer(call -> rows.remove((String) call.getArgument(0))).when(catalog).remove(anyString());
        }

        String addDocument() throws Exception {
            String id = UUID.randomUUID().toString();
            rows.put(id, entry(id, UUID.randomUUID().toString(), "PUBLISHED", false, true,
                    null, null, 0, false, null));
            Path target = original(id);
            Files.createDirectories(target.getParent());
            Files.writeString(target, "QA-02");
            return id;
        }

        Path original(String id) throws Exception {
            return storage.original(id, row(id).revision(), DocumentParser.Format.TXT);
        }

        DocumentCatalog.Entry row(String id) { return rows.get(id); }

        KnowledgeDocumentWorkEvent event(String id) { return new KnowledgeDocumentWorkEvent(id, row(id).taskToken()); }

        private DocumentCatalog.Entry entry(String id, String revision, String index, boolean deleted, boolean dirty,
                                            Job job, String token, int attempts, boolean pending, String failure) {
            LocalDateTime now = LocalDateTime.now();
            return new DocumentCatalog.Entry(id, revision, 1, "qa02.txt", DocumentParser.Format.TXT, 5, "fixture",
                    1L, 1L, now, now, "READY", index, 0, 0, 2, 0, null,
                    "PUBLISHED".equals(index) ? UUID.randomUUID().toString() : null,
                    null, null, deleted, dirty, job, token, attempts, pending ? now : null, null, failure);
        }
    }
}

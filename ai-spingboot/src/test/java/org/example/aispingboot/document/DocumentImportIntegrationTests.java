package org.example.aispingboot.document;

import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.rag.RagContextFormatter;
import org.example.aispingboot.rag.RagProperties;
import org.example.aispingboot.rag.RagRetrievalResult;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.example.aispingboot.common.GlobarExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.aispingboot.document.DocumentContent.Kind;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class DocumentImportIntegrationTests {
    @TempDir Path directory;

    @Test
    @EnabledIfEnvironmentVariable(named = "KNOWLEDGE_DOCUMENTS_OCR_EXECUTABLE", matches = ".+")
    void invokesConfiguredTesseractOnRasterText() throws Exception {
        var config = new DocumentProperties();
        config.setStorageRoot(directory.resolve("private").toString());
        config.setOcrExecutable(System.getenv("KNOWLEDGE_DOCUMENTS_OCR_EXECUTABLE"));
        config.setOcrLanguages("eng");
        config.setOcrTessdataDir(System.getenv().getOrDefault("KNOWLEDGE_DOCUMENTS_OCR_TESSDATA_DIR", ""));
        var raster = new BufferedImage(780, 140, BufferedImage.TYPE_INT_RGB);
        var graphics = raster.createGraphics();
        try {
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(0, 0, raster.getWidth(), raster.getHeight());
            graphics.setColor(java.awt.Color.BLACK);
            graphics.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 46));
            graphics.drawString("BREATHE SLOWLY", 45, 90);
        } finally {
            graphics.dispose();
        }
        @SuppressWarnings("unchecked")
        ObjectProvider<ImageUnderstanding> visual = mock(ObjectProvider.class);
        var session = new DocumentImageService(config, new DocumentStorage(config), visual)
                .session(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        var result = session.save(raster, 2, "Relaxation", "Figure 1", "");
        assertThat(result.image().ocrStatus()).isEqualTo("DONE");
        assertThat(result.text().toUpperCase(java.util.Locale.ROOT)).contains("BREATHE SLOWLY");
    }

    @Test
    void extractsDocxStructureAndRealEmbeddedImageThroughStorageAndChunker() throws Exception {
        String documentId = UUID.randomUUID().toString();
        var config = new DocumentProperties();
        config.setStorageRoot(directory.resolve("private").toString());
        var storage = new DocumentStorage(config);
        @SuppressWarnings("unchecked")
        ObjectProvider<ImageUnderstanding> visual = mock(ObjectProvider.class);
        var imageService = new DocumentImageService(config, storage, visual);

        var bytes = new ByteArrayOutputStream();
        try (var word = new XWPFDocument()) {
            word.createHeader(HeaderFooterType.DEFAULT).createParagraph().createRun().setText("独立页眉");
            word.createParagraph().createRun().setText("压力调节正文");
            word.createParagraph().createRun().setText("表 1 调节方法");
            var table = word.createTable(3, 2);
            table.getRow(0).setRepeatHeader(true);
            table.getRow(0).getCell(0).setText("主题");
            table.getRow(0).getCell(1).setText("建议");
            table.getRow(1).getCell(0).setText("焦虑");
            table.getRow(1).getCell(1).setText("放慢呼吸");
            table.getRow(2).getCell(0).setText("小结");
            table.getRow(2).getCtRow().removeTc(1);
            table.getRow(2).getCell(0).getCTTc().addNewTcPr().addNewGridSpan().setVal(BigInteger.TWO);
            var png = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", png);
            word.createParagraph().createRun().addPicture(new ByteArrayInputStream(png.toByteArray()),
                    org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG, "illustration.png", 100000, 100000);
            word.createParagraph().createRun().setText("图 1 放松训练");
            word.write(bytes);
        }
        var original = storage.store(documentId, new MockMultipartFile("file", "worksheet.docx", null, bytes.toByteArray()));
        var converter = new MathTypeFormulaConverter(config, new com.fasterxml.jackson.databind.ObjectMapper());
        var blocks = new WordDocumentParser(new MathTypeFormulaExtractor(converter)).parse(storage.original(documentId, original.revision(), original.format()),
                original.format(), imageService.session(documentId, original.revision()));
        assertThat(blocks).anySatisfy(block -> {
            assertThat(block.kind()).isEqualTo(Kind.TABLE);
            assertThat(block.table().headers()).containsExactly("主题", "建议");
            assertThat(block.table().rows().get(2).cells().get(0).columnSpan()).isEqualTo(2);
        }).anySatisfy(block -> {
            assertThat(block.kind()).isEqualTo(Kind.IMAGE);
            assertThat(block.image().caption()).isEqualTo("图 1 放松训练");
            assertThat(block.image().ocrStatus()).isEqualTo("NOT_CONFIGURED");
        }).anySatisfy(block -> {
            assertThat(block.kind()).isEqualTo(Kind.FILTER);
            assertThat(block.filter().removed()).anyMatch(line -> line.contains("独立页眉"));
            assertThat(block.filter().after()).doesNotContain("独立页眉");
        });
        var image = blocks.stream().filter(block -> block.image() != null).findFirst().orElseThrow().image();
        assertThat(storage.image(documentId, original.revision(), image.id(), "png")).exists();
        assertThat(new StructuredDocumentChunker(new RagProperties()).chunk(blocks))
                .anyMatch(chunk -> chunk.text().contains("主题：焦虑") && chunk.text().contains("建议：放慢呼吸"));
    }

    @Test
    void onlyPublishedGenerationContributesToPromptAndSseCitation() {
        var catalog = mock(DocumentCatalog.class);
        var rag = new RagProperties();
        rag.setEmbeddingModel("BAAI/bge-m3");
        when(catalog.publicationKeys("v1", "BAAI/bge-m3")).thenReturn(List.of("live"));
        var sources = new DocumentRagSources(catalog, rag);
        var live = vector("live");
        var stale = vector("stale");
        assertThat(sources.searchFilter("knowledge_article").toString()).contains("knowledge_article", "live");
        Set<String> keys = sources.currentKeys(List.of(live, stale));
        assertThat(sources.isCurrent(live, keys)).isTrue();
        assertThat(sources.isCurrent(stale, keys)).isFalse();
        var source = DocumentRagSources.source(live);
        assertThat(source.toEventPayload()).containsEntry("title", "练习资料.pdf").containsEntry("page", 3)
                .containsEntry("documentVersion", 2).containsEntry("chunkId", "chunk-1")
                .containsEntry("section", "放松练习").containsEntry("excerpt", "循序练习")
                .doesNotContainKey("articleId");
        assertThat(new RagContextFormatter().format(new RagRetrievalResult(List.of(live), List.of(source), 1)))
                .contains("练习资料.pdf", "页码：3", "放松练习", "循序练习");
    }

    @Test
    void missingOrUnreliablePageDoesNotCreateAPageNumber() {
        var metadata = new java.util.HashMap<>(vector("live").getMetadata());
        metadata.remove("page");
        metadata.remove("documentVersion");
        var unpaginated = Document.builder().text("循序练习").metadata(metadata).build();
        assertThat(DocumentRagSources.source(unpaginated).toEventPayload())
                .containsEntry("documentId", "document-1").containsEntry("chunkId", "chunk-1")
                .doesNotContainKeys("page", "documentVersion");

        for (Number invalidPage : List.of(0, -1, 2.5, 4294967297L)) {
            metadata.put("page", invalidPage);
            var invalid = Document.builder().text("循序练习").metadata(metadata).build();
            assertThat(DocumentRagSources.source(invalid).toEventPayload()).doesNotContainKey("page");
        }
    }

    @Test
    void adminAuthorizationPrecedesUploadStorage() throws Exception {
        var management = mock(DocumentManagementService.class);
        var access = mock(KnowledgeAccessService.class);
        when(access.requireAdmin(any())).thenThrow(new BusinessException("无权访问管理员接口"));
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeDocumentController(management, access))
                .setControllerAdvice(new GlobarExceptionHandler()).build();
        mvc.perform(multipart("/api/admin/knowledge/documents")
                        .file(new MockMultipartFile("file", "guide.txt", "text/plain", new byte[] {65}))
                        .param("categoryId", "1"))
                .andExpect(jsonPath("$.msg").value("无权访问管理员接口"));
        verifyNoInteractions(management);
    }

    private Document vector(String generation) {
        return Document.builder().text("循序练习").metadata(Map.of(
                "sourceType", "knowledge_document", "documentId", "document-1", "documentName", "练习资料.pdf",
                "page", 3L, "documentVersion", 2L, "section", "放松练习", "chunkId", "chunk-1", "publicationKey", generation,
                "indexVersion", "v1", "embeddingModel", "BAAI/bge-m3")).build();
    }
}

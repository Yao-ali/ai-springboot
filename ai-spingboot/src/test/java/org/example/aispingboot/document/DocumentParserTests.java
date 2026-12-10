package org.example.aispingboot.document;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.rag.RagProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.example.aispingboot.document.DocumentContent.*;
import static org.mockito.Mockito.mock;

class DocumentParserTests {
    @TempDir Path directory;

    @Test
    void removesRecurringPdfMarginsAndPreservesGridSemanticsAndPage() throws Exception {
        Path path = directory.resolve("grid.pdf");
        try (var pdf = new PDDocument()) {
            for (int index = 0; index < 3; index++) {
                PDPage page = new PDPage();
                pdf.addPage(page);
                try (var stream = new PDPageContentStream(pdf, page)) {
                    text(stream, "Clinic worksheet", 60, 755, 10);
                    text(stream, "Page " + (index + 1), 60, 28, 10);
                    text(stream, "Unique chapter " + (index + 1), 60, 690, 17);
                    text(stream, "Body text about managing stress and emotions.", 60, 660, 10);
                    if (index == 0) {
                        text(stream, "Table 1 Mood strategies", 60, 625, 10);
                        for (int x : new int[] {60, 190, 410}) {
                            stream.moveTo(x, 530);
                            stream.lineTo(x, 609);
                        }
                        for (int y : new int[] {530, 556, 582, 609}) {
                            stream.moveTo(60, y);
                            stream.lineTo(410, y);
                        }
                        stream.stroke();
                        text(stream, "Mood", 65, 590, 10);
                        text(stream, "Strategy", 195, 590, 10);
                        text(stream, "Anxiety", 65, 565, 10);
                        text(stream, "Slow breathing", 195, 565, 10);
                        text(stream, "Stress", 65, 539, 10);
                        text(stream, "Take a break", 195, 539, 10);
                    }
                }
            }
            pdf.save(path.toFile());
        }
        var blocks = new PdfDocumentParser(new DocumentProperties()).parse(path, DocumentParser.Format.PDF, mock(Images.class));
        List<Filter> filters = blocks.stream().filter(block -> block.filter() != null).map(Block::filter).toList();
        assertThat(filters).hasSize(3).allSatisfy(filter -> {
            assertThat(filter.before()).contains("Clinic worksheet", "Page");
            assertThat(filter.after()).doesNotContain("Clinic worksheet", "Page").contains("Unique chapter");
            assertThat(filter.removed()).hasSize(2);
        });
        var table = blocks.stream().filter(block -> block.table() != null && !block.table().rows().isEmpty())
                .findFirst().orElseThrow();
        assertThat(table.table().headers()).containsExactly("Mood", "Strategy");
        assertThat(table.page()).isEqualTo(1);
        assertThat(new StructuredDocumentChunker(new RagProperties()).chunk(blocks))
                .anySatisfy(chunk -> {
                    assertThat(chunk.kind()).isEqualTo(Kind.TABLE);
                    assertThat(chunk.page()).isEqualTo(1);
                    assertThat(chunk.text()).contains("Mood：Anxiety", "Strategy：Slow breathing");
                });
    }

    @Test
    void chunksLargeTableByRowsAndRepeatsHeadersOnEachPage() {
        var rows = List.of(
                new Row(2, List.of(new Cell(0, 1, 1, "主题"), new Cell(1, 1, 1, "调节方法"))),
                new Row(2, List.of(new Cell(0, 1, 2, "焦虑"), new Cell(1, 1, 1, "呼吸训练".repeat(210)))),
                new Row(3, List.of(new Cell(1, 1, 1, "休息"))));
        var block = Block.table(2, "压力管理", new Table("应对建议", 1, rows, false, "测试表"));
        var chunks = new StructuredDocumentChunker(new RagProperties()).chunk(List.of(block));
        assertThat(chunks).hasSizeGreaterThan(2).allSatisfy(chunk -> {
            assertThat(chunk.text()).contains("表头：主题 | 调节方法");
            assertThat(chunk.text().length()).isLessThanOrEqualTo(800);
            assertThat(chunk.section()).isEqualTo("压力管理");
        });
        assertThat(chunks.get(chunks.size() - 1)).satisfies(chunk -> {
            assertThat(chunk.page()).isEqualTo(3);
            assertThat(chunk.text()).contains("主题：焦虑", "调节方法：休息");
        });
    }

    @Test
    void validatesActualContentAndUsesUuidPaths() throws Exception {
        var config = new DocumentProperties();
        config.setStorageRoot(directory.resolve("private").toString());
        var storage = new DocumentStorage(config);
        String id = UUID.randomUUID().toString();
        var valid = new MockMultipartFile("file", "..\\咨询说明.md", "text/plain",
                "# 说明\n中文".getBytes(StandardCharsets.UTF_8));
        var first = storage.store(id, valid);
        var second = storage.store(id, valid);
        assertThat(first.name()).isEqualTo("咨询说明.md");
        assertThat(first.sha256()).isEqualTo(second.sha256());
        assertThat(first.revision()).isNotEqualTo(second.revision());
        Path saved = storage.original(id, first.revision(), first.format());
        assertThat(Files.readString(saved)).contains("中文");
        assertThatThrownBy(() -> storage.original("../outside", first.revision(), first.format()))
                .isInstanceOf(IllegalArgumentException.class);
        var disguised = new MockMultipartFile("file", "fake.pdf", "application/pdf", valid.getBytes());
        assertThatThrownBy(() -> storage.store(id, disguised)).isInstanceOf(BusinessException.class);
    }

    private void text(PDPageContentStream stream, String value, float x, float y, float size) throws Exception {
        stream.beginText();
        stream.setFont(PDType1Font.HELVETICA, size);
        stream.newLineAtOffset(x, y);
        stream.showText(value);
        stream.endText();
    }
}

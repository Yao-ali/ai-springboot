package org.example.aispingboot.document;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xwpf.usermodel.VerticalAlign;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.example.aispingboot.rag.RagProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.aispingboot.document.DocumentContent.*;
import static org.mockito.Mockito.mock;

class MathTypeDocxTests {
    private static final List<String> HEADERS = List.of("Model", "MAE", "MAPE", "RMSE", "R²");

    @TempDir Path temporary;

    @Test
    void convertsRealMathTypeLayoutInAnonymizedFiveColumnTable() throws Exception {
        Path file = fixture();
        Parsed parsed = parse(file);
        Block table = metrics(parsed.blocks());
        assertThat(table.table().headers()).isEqualTo(HEADERS);
        assertThat(table.section()).isEqualTo("4.5.1 模型评估");
        assertThat(table.table().caption()).isEqualTo("表 1 模型评估指标");
        assertThat(table.table().width()).isEqualTo(5);
        assertThat(table.table().rows()).hasSize(11);
        assertThat(table.table().rows()).allSatisfy(row ->
                assertThat(row.cells()).extracting(Cell::column).containsExactly(0, 1, 2, 3, 4));
        for (int index = 1; index <= 10; index++) {
            String row = String.format(Locale.ROOT, "%02d", index);
            String mae = String.format(Locale.ROOT, "0.%04d", index);
            assertThat(table.table().rows().get(index).cells()).extracting(Cell::text)
                    .containsExactly("Model " + row, mae, index == 2 ? "10.0200" : "1." + row + "00",
                            "2." + row + "50", "0." + row + "90");
        }

        Formula formula = table.table().rows().get(0).cells().get(4).formulas().get(0);
        assertThat(formula.program()).isEqualTo("Equation.DSMT4");
        assertThat(formula.row()).isZero();
        assertThat(formula.column()).isEqualTo(4);
        assertThat(formula.objectId()).isNotBlank();
        assertThat(formula.relationshipId()).isNotEqualTo(formula.previewRelationshipId());
        assertThat(formula.previewFormat()).isEqualTo("wmf");
        assertThat(formula.status()).isEqualTo("CONVERTED");
        assertThat(formula.converter()).isEqualTo("MTEF");
        assertThat(formula.display()).isEqualTo("R²");
        assertThat(formula.text()).isEqualTo("R^2");
        assertThat(formula.latex()).isEqualTo("R^{2}");
        assertThat(formula.mathml()).contains("<msup><mi>R</mi><mn>2</mn></msup>");
        verifyPreview(parsed, formula, file);

        Block paragraph = parsed.blocks().stream().filter(block -> !block.formulas().isEmpty()).findFirst().orElseThrow();
        assertThat(paragraph.text()).isEqualTo("脱敏说明 R² 结束。");
        assertThat(paragraph.formulas().get(0).offset()).isEqualTo("脱敏说明 ".length());
        assertThat(parsed.blocks()).noneMatch(block -> block.kind() == Kind.IMAGE);
        assertThat(new StructuredDocumentChunker(new RagProperties()).chunk(parsed.blocks()))
                .filteredOn(chunk -> chunk.kind() == Kind.TABLE)
                .isNotEmpty()
                .allSatisfy(chunk -> assertThat(chunk.text()).contains("R²", "R^2", "R^{2}"));
        var json = new ObjectMapper();
        assertThat(json.readValue(json.writeValueAsBytes(table), Block.class)).isEqualTo(table);
        assertThat(json.readValue("""
                {"kind":"TEXT","section":"","text":"旧正文"}
                """, Block.class).formulas()).isEmpty();
        assertThat(json.readValue("""
                {"column":0,"columnSpan":1,"rowSpan":1,"text":"旧单元格"}
                """, Cell.class).formulas()).isEmpty();

        String export = System.getProperty("mathtype.preview-check-output");
        if (export != null) {
            Path directory = Path.of(export);
            Files.createDirectories(directory);
            json.writeValue(directory.resolve("table.json").toFile(), table.table());
            Files.copy(png(parsed, formula), directory.resolve("formula.png"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Test
    void unsupportedConversionRetainsMathTypePreviewWithoutInventingSearchText() throws Exception {
        Path original = fixture();
        Path invalid = temporary.resolve("unsupported.docx");
        try (var zip = new ZipFile(original.toFile()); var out = new ZipOutputStream(Files.newOutputStream(invalid))) {
            for (ZipEntry entry : zip.stream().toList()) {
                out.putNextEntry(new ZipEntry(entry.getName()));
                if (entry.getName().endsWith("embeddings/formula.bin")) {
                    try (var ole = new org.apache.poi.poifs.filesystem.POIFSFileSystem()) {
                        ole.createDocument(new java.io.ByteArrayInputStream(new byte[] {0, 0}), "Equation Native");
                        ole.writeFilesystem(out);
                    }
                } else {
                    try (var input = zip.getInputStream(entry)) { input.transferTo(out); }
                }
                out.closeEntry();
            }
        }
        Parsed parsed = parse(invalid);
        Block table = metrics(parsed.blocks());
        Cell lastHeader = table.table().rows().get(0).cells().get(4);
        assertThat(lastHeader.text()).isEmpty();
        assertThat(lastHeader.formulas()).hasSize(1);
        Formula formula = lastHeader.formulas().get(0);
        assertThat(formula.status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(formula.text()).isNull();
        assertThat(formula.latex()).isNull();
        assertThat(formula.mathml()).isNull();
        assertThat(table.formulaWarnings()).isOne();
        verifyPreview(parsed, formula, original);
        assertThat(new StructuredDocumentChunker(new RagProperties()).chunk(parsed.blocks()))
                .allSatisfy(chunk -> assertThat(chunk.text()).doesNotContain("R²", "R^2", "R^{2}"));

        String export = System.getProperty("mathtype.preview-check-output");
        if (export != null) {
            Path directory = Path.of(export);
            Files.createDirectories(directory);
            new ObjectMapper().writeValue(directory.resolve("review-table.json").toFile(), table.table());
        }
    }

    @Test
    void leavesNormalSuperscriptRunFormattingAndOtherCellTextOnPoiPath() throws Exception {
        Path file = temporary.resolve("normal-run.docx");
        try (var doc = new XWPFDocument(); var out = Files.newOutputStream(file)) {
            var cell = doc.createTable(1, 1).getRow(0).getCell(0);
            var paragraph = cell.getParagraphs().get(0);
            var base = paragraph.createRun();
            base.setBold(true);
            base.setText("x");
            var exponent = paragraph.createRun();
            exponent.setItalic(true);
            exponent.setSubscript(VerticalAlign.SUPERSCRIPT);
            exponent.setText("3");
            doc.write(out);
        }
        Cell cell = parse(file).blocks().stream().filter(block -> block.kind() == Kind.TABLE).findFirst().orElseThrow()
                .table().rows().get(0).cells().get(0);
        assertThat(cell.text()).isEqualTo("x3");
        assertThat(cell.formulas()).isEmpty();
    }

    @Test
    @EnabledIfSystemProperty(named = "mathtype.reference-docx", matches = ".+")
    void comparesOriginalDocxModelRowsExactlyWithoutPrintingPrivateValues() throws Exception {
        Path original = Path.of(System.getProperty("mathtype.reference-docx"));
        Block block = metrics(parse(original).blocks());
        assertThat(block.table().headers()).isEqualTo(HEADERS);
        assertThat(block.table().rows()).hasSize(11);
        assertThat(block.table().rows()).allSatisfy(row ->
                assertThat(row.cells()).extracting(Cell::column).containsExactly(0, 1, 2, 3, 4));
        try (var input = Files.newInputStream(original); var word = new XWPFDocument(input)) {
            var table = word.getTables().stream()
                    .filter(item -> item.getNumberOfRows() == 11 && item.getRow(0).getTableCells().size() == 5)
                    .filter(item -> "Model".equals(item.getRow(0).getCell(0).getText())
                            && "RMSE".equals(item.getRow(0).getCell(3).getText()))
                    .findFirst().orElseThrow();
            for (int row = 1; row <= 10; row++) {
                for (int column = 0; column < 5; column++) {
                    String expected = WordDocumentParser.cleanCharacters(table.getRow(row).getCell(column).getText()).strip();
                    assertThat(expected.equals(block.table().cellText(row, column)))
                            .as("row %d column %d unchanged", row, column).isTrue();
                }
            }
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "mathtype.sdk-path", matches = ".+")
    void convertsThroughInstalledMathTypeSdkWhenConfigured() throws Exception {
        Block table = metrics(parse(fixture(), sdkConfig()).blocks());
        Formula formula = table.table().rows().get(0).cells().get(4).formulas().get(0);
        assertThat(formula.converter()).isEqualTo("EXTERNAL");
        assertThat(formula.display()).isEqualTo("R²");
        assertThat(formula.text()).isEqualTo("R^2");
        assertThat(formula.latex()).contains("R^2");
        assertThat(formula.mathml()).contains("<msup>", "<mi>R</mi>", "<mn>2</mn>");
        assertThat(formula.previewId()).isNotBlank();
    }

    @Test
    @EnabledIfSystemProperty(named = "mathtype.sdk-path", matches = ".+")
    void convertsFractionScriptsAndGreekWithSdk() throws Exception {
        Path file = fixture("mathtype-fraction-scripts-greek.docx");
        Parsed parsed = parse(file, sdkConfig());
        Block paragraph = parsed.blocks().stream().filter(block -> !block.formulas().isEmpty())
                .findFirst().orElseThrow();
        Formula formula = paragraph.formulas().get(0);
        assertThat(formula.converter()).isEqualTo("EXTERNAL");
        assertThat(formula.latex()).contains("\\frac", "\\alpha", "_1^2", "\\beta").doesNotContain("\\[", "\\]");
        assertThat(formula.mathml()).contains("<mfrac>", "<msubsup>");
        assertThat(formula.text()).isEqualTo("(α_(1)^(2))/(β)");
        assertThat(formula.previewFormat()).isEqualTo("gif");
        assertThat(png(parsed, formula)).exists();
        assertThat(new StructuredDocumentChunker(new RagProperties()).chunk(parsed.blocks()))
                .anySatisfy(chunk -> assertThat(chunk.text()).contains(formula.text(), formula.latex()));
    }

    private DocumentProperties sdkConfig() {
        var config = new DocumentProperties();
        config.setMathTypeConverter("pwsh.exe");
        config.setMathTypeConverterArguments(List.of("-NoProfile", "-NonInteractive", "-File",
                Path.of("tools", "MathTypeSdkConverter.ps1").toAbsolutePath().toString(),
                "-Library", System.getProperty("mathtype.sdk-path")));
        return config;
    }

    private Path fixture() throws Exception {
        return fixture("mathtype-model-metrics.docx");
    }

    private Path fixture(String name) throws Exception {
        Path file = temporary.resolve(name);
        try (var input = MathTypeDocxTests.class.getResourceAsStream("/document/fixtures/" + name)) {
            Files.copy(input, file);
        }
        return file;
    }

    private Parsed parse(Path file) throws Exception {
        return parse(file, new DocumentProperties());
    }

    private Parsed parse(Path file, DocumentProperties config) throws Exception {
        config.setStorageRoot(temporary.resolve("private").toString());
        var storage = new DocumentStorage(config);
        @SuppressWarnings("unchecked")
        ObjectProvider<ImageUnderstanding> visual = mock(ObjectProvider.class);
        var images = new DocumentImageService(config, storage, visual);
        var extractor = new MathTypeFormulaExtractor(new MathTypeFormulaConverter(config, new ObjectMapper()));
        String id = UUID.randomUUID().toString();
        String revision = UUID.randomUUID().toString();
        var blocks = new WordDocumentParser(extractor).parse(file, DocumentParser.Format.DOCX, images.session(id, revision));
        return new Parsed(blocks, storage, id, revision);
    }

    private Block metrics(List<Block> blocks) {
        return blocks.stream().filter(block -> block.table() != null && block.table().width() == 5)
                .filter(block -> "Model".equals(block.table().cellText(0, 0))
                        && "RMSE".equals(block.table().cellText(0, 3))).findFirst().orElseThrow();
    }

    private void verifyPreview(Parsed parsed, Formula formula, Path source) throws Exception {
        assertThat(formula.previewId()).isNotBlank();
        try (var zip = new ZipFile(source.toFile()); var preview = zip.getInputStream(zip.getEntry("word/media/formula.wmf"))) {
            assertThat(Files.readAllBytes(parsed.storage().image(parsed.id(), parsed.revision(), formula.previewId(), "bin")))
                    .isEqualTo(preview.readAllBytes());
        }
        var raster = ImageIO.read(png(parsed, formula).toFile());
        int width = raster.getWidth();
        int height = raster.getHeight();
        long darkPixels = java.util.Arrays.stream(raster.getRGB(0, 0, width, height, null, 0, width))
                .filter(color -> (color & 255) < 128).count();
        assertThat(darkPixels).isPositive();
    }

    private Path png(Parsed parsed, Formula formula) throws Exception {
        return parsed.storage().image(parsed.id(), parsed.revision(), formula.previewId(), "png");
    }

    private record Parsed(List<Block> blocks, DocumentStorage storage, String id, String revision) {}
}

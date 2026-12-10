package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.usermodel.HeaderStories;
import org.apache.poi.hwpf.usermodel.Range;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.stereotype.Component;
import org.w3c.dom.Node;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.example.aispingboot.document.DocumentContent.*;

@Component
@RequiredArgsConstructor
class WordDocumentParser implements DocumentParser {
    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final Pattern HEADING = Pattern.compile("(?i)(?:heading|标题)\\s*[1-9]|title|标题");

    private final MathTypeFormulaExtractor formulas;

    @Override
    public boolean supports(Format format) {
        return format == Format.DOCX || format == Format.DOC;
    }

    @Override
    public List<Block> parse(Path file, Format format, Images images) throws IOException {
        return format == Format.DOCX ? parseDocx(file, images) : parseDoc(file, images);
    }

    private List<Block> parseDocx(Path file, Images images) throws IOException {
        try (var input = Files.newInputStream(file); var document = new XWPFDocument(input)) {
            List<String> removed = new ArrayList<>();
            document.getHeaderList().forEach(header -> addRemoved(removed, "页眉", header.getText()));
            document.getFooterList().forEach(footer -> addRemoved(removed, "页脚", footer.getText()));
            List<Block> blocks = new ArrayList<>();
            Set<String> attached = new HashSet<>();
            String section = "";
            List<IBodyElement> elements = document.getBodyElements();
            for (int index = 0; index < elements.size(); index++) {
                IBodyElement element = elements.get(index);
                String before = paragraph(elements, index - 1);
                String after = paragraph(elements, index + 1);
                if (element instanceof XWPFParagraph paragraph) {
                    var inline = formulas.read(List.of(paragraph), images, attached, null, null);
                    String text = inline.text();
                    if (!text.isBlank() || !inline.formulas().isEmpty()) {
                        Kind kind = isHeading(paragraph, document) ? Kind.HEADING : Kind.TEXT;
                        if (kind == Kind.HEADING && !text.isBlank()) section = text;
                        blocks.add(new Block(kind, null, section, text, null, null, null, inline.formulas()));
                    }
                    addDocxImages(paragraph, images, blocks, section,
                            caption(PdfDocumentParser.FIGURE, text, after, before), nearby(text, before, after), attached);
                } else if (element instanceof XWPFTable table) {
                    docxTable(table, images, blocks, section, caption(PdfDocumentParser.TABLE_CAPTION, before, after),
                            nearby(before, after), attached);
                }
            }
            for (var footnote : document.getFootnotes()) {
                for (var paragraph : footnote.getParagraphs()) {
                    String text = clean(paragraph.getText());
                    if (!text.isBlank()) blocks.add(Block.text(Kind.TEXT, null, "脚注", text));
                }
            }
            for (var endnote : document.getEndnotes()) {
                for (var paragraph : endnote.getParagraphs()) {
                    String text = clean(paragraph.getText());
                    if (!text.isBlank()) blocks.add(Block.text(Kind.TEXT, null, "尾注", text));
                }
            }
            for (var picture : document.getAllPictures()) {
                if (!attached.contains(picture.getPackagePart().getPartName().getName())) {
                    blocks.add(images.save(picture.getData(), null, "", "", ""));
                }
            }
            addWordFilter(blocks, removed);
            return blocks;
        }
    }

    private boolean isHeading(XWPFParagraph paragraph, XWPFDocument document) {
        if (child(child(paragraph.getCTP().getDomNode(), "pPr"), "outlineLvl") != null) return true;
        String styleId = paragraph.getStyle();
        if (styleId == null) return false;
        var style = document.getStyles() == null ? null : document.getStyles().getStyle(styleId);
        String name = style == null ? null : style.getName();
        return HEADING.matcher(styleId).matches() || name != null && HEADING.matcher(name).matches();
    }

    private String paragraph(List<IBodyElement> elements, int index) {
        if (index < 0 || index >= elements.size()) return "";
        return elements.get(index) instanceof XWPFParagraph paragraph ? clean(paragraph.getText()) : "";
    }

    private void addDocxImages(XWPFParagraph paragraph, Images images, List<Block> blocks, String section,
                               String caption, String nearby, Set<String> attached) throws IOException {
        for (XWPFRun run : paragraph.getRuns()) {
            for (var picture : run.getEmbeddedPictures()) {
                var data = picture.getPictureData();
                if (data != null) {
                    attached.add(data.getPackagePart().getPartName().getName());
                    String title = caption.isBlank() ? clean(picture.getDescription()) : caption;
                    blocks.add(images.save(data.getData(), null, section, title, nearby));
                }
            }
        }
    }

    private void docxTable(XWPFTable table, Images images, List<Block> blocks, String section,
                           String caption, String nearby, Set<String> attached) throws IOException {
        Grid grid = new Grid();
        List<Block> embedded = new ArrayList<>();
        int headers = 0;
        for (var row : table.getRows()) {
            if (row.isRepeatHeader() && headers == grid.rows.size()) headers++;
            Node rowProperties = child(row.getCtRow().getDomNode(), "trPr");
            int column = number(child(rowProperties, "gridBefore"), 0);
            grid.nextRow();
            for (var cell : row.getTableCells()) {
                Node properties = child(cell.getCTTc().getDomNode(), "tcPr");
                int span = Math.max(1, number(child(properties, "gridSpan"), 1));
                String vertical = merge(child(properties, "vMerge"));
                String horizontal = merge(child(properties, "hMerge"));
                var inline = formulas.read(cell.getParagraphs(), images, attached, grid.rows.size() - 1, column);
                String text = inline.text();
                grid.cell(column, span, text, vertical, horizontal, inline.formulas());
                column += span;
                for (XWPFParagraph paragraph : cell.getParagraphs()) {
                    addDocxImages(paragraph, images, embedded, section,
                            caption(PdfDocumentParser.FIGURE, clean(paragraph.getText())), nearby(text, nearby), attached);
                }
                for (XWPFTable nested : cell.getTables()) {
                    docxTable(nested, images, embedded, section, "", nearby(text, nearby), attached);
                }
            }
        }
        Node tableProperties = child(table.getCTTbl().getDomNode(), "tblPr");
        if (caption.isBlank()) caption = value(child(tableProperties, "tblCaption"));
        blocks.add(Block.table(null, section, grid.freeze(caption, headers, "DOCX")));
        blocks.addAll(embedded);
    }

    private List<Block> parseDoc(Path file, Images images) throws IOException {
        try (var input = Files.newInputStream(file); var document = new HWPFDocument(input)) {
            List<Block> blocks = new ArrayList<>();
            List<String> removed = new ArrayList<>();
            HeaderStories stories = new HeaderStories(document);
            addRanges(removed, "页眉", stories.getFirstHeaderSubrange(), stories.getOddHeaderSubrange(), stories.getEvenHeaderSubrange());
            addRanges(removed, "页脚", stories.getFirstFooterSubrange(), stories.getOddFooterSubrange(), stories.getEvenFooterSubrange());
            Range range = document.getRange();
            Set<Integer> attached = new HashSet<>();
            String section = "";
            for (int index = 0; index < range.numParagraphs();) {
                var paragraph = range.getParagraph(index);
                String text = clean(paragraph.text());
                String before = index > 0 ? clean(range.getParagraph(index - 1).text()) : "";
                if (paragraph.isInTable()) {
                    var table = range.getTable(paragraph);
                    Grid grid = new Grid();
                    int headers = 0;
                    for (int rowIndex = 0; rowIndex < table.numRows(); rowIndex++) {
                        var row = table.getRow(rowIndex);
                        if (row.isTableHeader() && headers == rowIndex) headers++;
                        grid.nextRow();
                        for (int column = 0; column < row.numCells(); column++) {
                            var cell = row.getCell(column);
                            grid.cell(column, 1, clean(cell.text()),
                                    cell.isFirstVerticallyMerged() ? "restart" : cell.isVerticallyMerged() ? "continue" : "",
                                    cell.isFirstMerged() ? "restart" : cell.isMerged() ? "continue" : "");
                        }
                    }
                    blocks.add(Block.table(null, section,
                            grid.freeze(caption(PdfDocumentParser.TABLE_CAPTION, before), headers, "DOC")));
                    int first = index;
                    while (index < range.numParagraphs() && range.getParagraph(index).getStartOffset() < table.getEndOffset()) {
                        var rowText = range.getParagraph(index++);
                        addDocImages(document, rowText, images, blocks, section, "", clean(rowText.text()), attached);
                    }
                    if (index == first) throw new IOException("DOC 表格范围无效");
                } else {
                    var style = document.getStyleSheet().getStyleDescription(paragraph.getStyleIndex());
                    String name = style == null ? "" : style.getName();
                    if (!text.isBlank()) {
                        Kind kind = name != null && HEADING.matcher(name).matches() ? Kind.HEADING : Kind.TEXT;
                        if (kind == Kind.HEADING) section = text;
                        blocks.add(Block.text(kind, null, section, text));
                    }
                    String after = index + 1 < range.numParagraphs() ? clean(range.getParagraph(index + 1).text()) : "";
                    addDocImages(document, paragraph, images, blocks, section,
                            caption(PdfDocumentParser.FIGURE, text, after, before), nearby(text, before, after), attached);
                    index++;
                }
            }
            for (var picture : document.getPicturesTable().getAllPictures()) {
                if (!attached.contains(picture.getStartOffset())) {
                    blocks.add(images.save(picture.getContent(), null, "", "", ""));
                }
            }
            String footnotes = clean(document.getFootnoteRange().text());
            if (!footnotes.isBlank()) blocks.add(Block.text(Kind.TEXT, null, "脚注", footnotes));
            addWordFilter(blocks, removed);
            return blocks;
        }
    }

    private void addDocImages(HWPFDocument document, Range paragraph, Images images, List<Block> blocks,
                              String section, String caption, String nearby, Set<Integer> attached) throws IOException {
        var pictures = document.getPicturesTable();
        for (int index = 0; index < paragraph.numCharacterRuns(); index++) {
            var run = paragraph.getCharacterRun(index);
            if (!pictures.hasPicture(run)) continue;
            var picture = pictures.extractPicture(run, true);
            if (picture != null) {
                attached.add(picture.getStartOffset());
                blocks.add(images.save(picture.getContent(), null, section, caption, nearby));
            }
        }
    }

    private static String clean(String value) {
        return cleanCharacters(value).strip();
    }

    static String cleanCharacters(String value) {
        return value == null ? "" : value.replace('\r', '\n').replaceAll("[\\p{Cc}&&[^\\n\\t]]", "");
    }

    private String caption(Pattern pattern, String... candidates) {
        for (String candidate : candidates) {
            if (pattern.matcher(candidate).matches()) return candidate;
        }
        return "";
    }

    private String nearby(String... values) {
        return String.join("\n", values).strip();
    }

    private void addRanges(List<String> removed, String label, Range... ranges) {
        for (Range range : ranges) {
            if (range != null) addRemoved(removed, label, range.text());
        }
    }

    private void addRemoved(List<String> removed, String label, String value) {
        String text = clean(value);
        if (!text.isBlank()) removed.add(label + "：" + text);
    }

    private void addWordFilter(List<Block> blocks, List<String> removed) {
        String body = blocks.stream().filter(block -> block.kind() == Kind.TEXT || block.kind() == Kind.HEADING)
                .map(Block::text).collect(java.util.stream.Collectors.joining("\n"));
        blocks.add(Block.filter(null, new Filter(removed.isEmpty() ? body : String.join("\n", removed) + "\n" + body,
                body, removed)));
    }

    private static Node child(Node parent, String localName) {
        if (parent == null) return null;
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (localName.equals(node.getLocalName()) && WORD_NS.equals(node.getNamespaceURI())) return node;
        }
        return null;
    }

    private static String value(Node node) {
        if (node == null) return "";
        Node value = node.getAttributes().getNamedItemNS(WORD_NS, "val");
        return value == null ? "" : value.getNodeValue();
    }

    private int number(Node node, int fallback) {
        String value = value(node);
        return value.isBlank() ? fallback : Integer.parseInt(value);
    }

    private String merge(Node node) {
        return node == null ? "" : value(node).equals("restart") ? "restart" : "continue";
    }

    private static final class Grid {
        private final List<List<MutableCell>> rows = new ArrayList<>();
        private Map<Integer, MutableCell> last = Map.of();
        private Map<Integer, MutableCell> current = Map.of();
        private MutableCell horizontalAnchor;
        private boolean review;

        void nextRow() {
            rows.add(new ArrayList<>());
            last = current;
            current = new HashMap<>();
            horizontalAnchor = null;
        }

        void cell(int column, int span, String text, String vertical, String horizontal) {
            cell(column, span, text, vertical, horizontal, List.of());
        }

        void cell(int column, int span, String text, String vertical, String horizontal, List<Formula> formulas) {
            if (column < 0 || span < 1 || (long) column + span > 512) {
                throw new IllegalArgumentException("Word 表格列布局超出范围");
            }
            if (horizontal.equals("continue") && horizontalAnchor != null && vertical.isEmpty()) {
                horizontalAnchor.columnSpan += span;
                horizontalAnchor.append(text, formulas);
                return;
            }
            if (horizontal.equals("continue") || !horizontal.isEmpty() && !vertical.isEmpty()) review = true;
            if (vertical.equals("continue")) {
                MutableCell prior = last.get(column);
                if (prior != null && prior.columnSpan == span) {
                    prior.rowSpan++;
                    prior.append(text, formulas);
                    current.put(column, prior);
                    return;
                }
                review = true;
            }
            MutableCell created = new MutableCell(column, span, text, formulas);
            rows.get(rows.size() - 1).add(created);
            if (!vertical.isEmpty()) current.put(column, created);
            horizontalAnchor = horizontal.equals("restart") ? created : null;
        }

        Table freeze(String caption, int headers, String format) {
            List<Row> result = rows.stream().map(row -> new Row(null, row.stream().map(MutableCell::freeze).toList())).toList();
            int actualHeaders = headers > 0 ? headers : result.size() > 1 ? 1 : 0;
            return new Table(caption, actualHeaders, result, review || result.isEmpty() || headers == 0 && result.size() > 1,
                    headers == 0 && result.size() > 1 ? format + "（首行推断为表头）" : format);
        }
    }

    private static final class MutableCell {
        private final int column;
        private int columnSpan;
        private int rowSpan = 1;
        private String text;
        private final List<Formula> formulas;

        MutableCell(int column, int columnSpan, String text, List<Formula> formulas) {
            this.column = column;
            this.columnSpan = columnSpan;
            this.text = text;
            this.formulas = new ArrayList<>(formulas);
        }

        void append(String extra, List<Formula> added) {
            String separator = extra.isBlank() || text.isBlank() ? "" : "\n";
            int offset = text.length() + separator.length();
            added.forEach(formula -> formulas.add(formula.withOffset(offset + formula.offset())));
            if (!extra.isBlank()) text += separator + extra;
        }

        Cell freeze() { return new Cell(column, columnSpan, rowSpan, text, formulas); }
    }
}

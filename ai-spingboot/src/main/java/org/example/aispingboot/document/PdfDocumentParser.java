package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;
import technology.tabula.ObjectExtractor;
import technology.tabula.Rectangle;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.example.aispingboot.document.DocumentContent.*;

@Component
@RequiredArgsConstructor
class PdfDocumentParser implements DocumentParser {
    static final Pattern FIGURE = Pattern.compile("(?i)^(图\\s*[0-9一二三四五六七八九十]|fig(?:ure)?[. ]+\\s*\\d).*");
    static final Pattern TABLE_CAPTION = Pattern.compile("(?i)^(表\\s*[0-9一二三四五六七八九十]|table\\s+\\d).*");
    private static final Pattern NUMBER = Pattern.compile("(?i)^(?:[-–—]\\s*)?(?:(?:page|第)\\s*)?\\d+(?:\\s*(?:页|/\\s*\\d+|of\\s+\\d+|[-–—]))?$");
    private static final Pattern SECTION = Pattern.compile("^(?:第[一二三四五六七八九十百\\d]+[章节目]|\\d+(?:\\.\\d+){1,3}\\s+).+");

    private final DocumentProperties properties;

    @Override
    public boolean supports(Format format) {
        return format == Format.PDF;
    }

    @Override
    public List<Block> parse(Path file, Format format, Images images) throws IOException {
        try (PDDocument pdf = PDDocument.load(file.toFile(), MemoryUsageSetting.setupMixed(32L * 1024 * 1024))) {
            int pageCount = pdf.getNumberOfPages();
            if (pageCount == 0 || pdf.isEncrypted()) throw new IOException("PDF 为空或需要密码");
            if (pageCount > properties.getMaxPdfPages()) throw new IOException("PDF 页数超过配置限制");
            List<PageText> pages = new ArrayList<>();
            for (int index = 0; index < pageCount; index++) {
                pages.add(readPage(pdf, index));
            }
            Map<String, Long> frequency = frequencies(pages);
            List<Block> result = new ArrayList<>();
            ObjectExtractor extractor = new ObjectExtractor(pdf);
            PdfTables tables = new PdfTables();
            String section = "";
            for (int index = 0; index < pages.size(); index++) {
                int number = index + 1;
                PageText page = pages.get(index);
                List<Line> kept = page.lines().stream().filter(line -> !repeated(page, line, frequency, pageCount)).toList();
                List<String> removed = page.lines().stream().filter(line -> repeated(page, line, frequency, pageCount))
                        .map(Line::text).toList();
                result.add(Block.filter(number, new Filter(join(page.lines()), join(kept), removed)));

                List<PdfTables.Located> pageTables = new ArrayList<>();
                int characters = kept.stream().mapToInt(line -> line.text().replaceAll("\\s", "").length()).sum();
                if (characters > 0) {
                    try {
                        pageTables.addAll(tables.extract(extractor.extract(number), number, kept, page.width() * page.height()));
                    } catch (IOException | RuntimeException error) {
                        result.add(Block.table(number, section,
                                new Table("", 0, List.of(), true, "PDF 表格分析失败，请对照原页")));
                    }
                }

                List<PlacedImage> pictures = new ArrayList<>();
                PDPage pdPage = pdf.getPage(index);
                new ImageCollector(pdPage, pictures).processPage(pdPage);
                List<Event> events = new ArrayList<>();
                // Ambiguous stream tables keep their source lines as an audit aid.
                for (Line line : kept) {
                    if (pageTables.stream().noneMatch(table -> !table.table().reviewRequired()
                            && table.bounds().intersects(line.bounds())
                            && line.x() >= table.bounds().getLeft() - 2
                            && line.right() <= table.bounds().getRight() + 2)) {
                        events.add(new Event(line.y(), line, null, null));
                    }
                }
                pageTables.forEach(table -> events.add(new Event(table.bounds().getTop(), null, table, null)));
                pictures.forEach(image -> events.add(new Event(image.top(), null, null, image)));
                events.sort(Comparator.comparingDouble(Event::y));
                StringBuilder paragraph = new StringBuilder();
                Line previous = null;
                for (Event event : events) {
                    Line line = event.line();
                    boolean heading = line != null && isHeading(page, line);
                    if (line == null || heading || (previous != null && line.y() - previous.y() > page.font() * 1.9)) {
                        flush(result, section, number, paragraph);
                    }
                    if (heading) {
                        section = line.text();
                        result.add(Block.text(Kind.HEADING, number, section, line.text()));
                    } else if (line != null) {
                        if (!paragraph.isEmpty()) paragraph.append('\n');
                        paragraph.append(line.text());
                    } else if (event.table() != null) {
                        tables.append(result, event.table(), number, section, page.height());
                    } else {
                        addImage(result, images, event.image(), number, section, kept);
                    }
                    previous = line;
                }
                flush(result, section, number, paragraph);
                if (characters < 20) {
                    if (pictures.stream().noneMatch(image -> image.area() > page.width() * page.height() * 0.65)) {
                        float scale = (float) Math.min(2.5, Math.sqrt(properties.getMaxImagePixels() /
                                Math.max(1, page.width() * page.height())));
                        result.add(images.save(new PDFRenderer(pdf).renderImage(index, scale), number, section,
                                "扫描页 " + number, join(kept)));
                    }
                    result.add(Block.table(number, section, new Table("", 0, List.of(), true,
                            "本页无可靠文字坐标，若原页有表格请人工复核")));
                }
            }
            return result;
        }
    }

    private void addImage(List<Block> result, Images images, PlacedImage image, int page,
                          String section, List<Line> lines) throws IOException {
        String caption = nearbyCaption(lines, FIGURE, image.top(), image.bottom());
        String nearby = lines.stream().filter(line -> !line.text().equals(caption))
                .sorted(Comparator.comparingDouble(line -> distance(line.y(), image.top(), image.bottom())))
                .limit(2).filter(line -> distance(line.y(), image.top(), image.bottom()) < 90)
                .map(Line::text).collect(Collectors.joining("\n"));
        PDImage raster = image.image();
        if ((long) raster.getWidth() * raster.getHeight() > properties.getMaxImagePixels()) {
            result.add(images.save((java.awt.image.BufferedImage) null, page, section, caption, nearby));
        } else {
            result.add(images.save(raster.getImage(), page, section, caption, nearby));
        }
    }

    static String nearbyCaption(List<Line> lines, Pattern pattern, float top, float bottom) {
        return lines.stream().filter(line -> pattern.matcher(line.text()).matches())
                .filter(line -> distance(line.y(), top, bottom) < 42)
                .min(Comparator.comparingDouble(line -> distance(line.y(), top, bottom)))
                .map(Line::text).orElse("");
    }

    private static double distance(float y, float top, float bottom) {
        return Math.min(Math.abs(y - top), Math.abs(y - bottom));
    }

    private boolean isHeading(PageText page, Line line) {
        if (FIGURE.matcher(line.text()).matches() || TABLE_CAPTION.matcher(line.text()).matches()) return false;
        return line.text().length() <= 90 && (SECTION.matcher(line.text()).matches() || line.font() > page.font() * 1.26);
    }

    private PageText readPage(PDDocument pdf, int index) throws IOException {
        LineStripper stripper = new LineStripper();
        stripper.setStartPage(index + 1);
        stripper.setEndPage(index + 1);
        stripper.getText(pdf);
        stripper.finish();
        PDPage page = pdf.getPage(index);
        boolean rotated = page.getRotation() % 180 != 0;
        float width = rotated ? page.getCropBox().getHeight() : page.getCropBox().getWidth();
        float height = rotated ? page.getCropBox().getWidth() : page.getCropBox().getHeight();
        List<Line> lines = stripper.lines;
        List<Float> fonts = lines.stream().map(Line::font).filter(size -> size > 0).sorted().toList();
        return new PageText(width, height, fonts.isEmpty() ? 10 : fonts.get(fonts.size() / 2), lines);
    }

    private Map<String, Long> frequencies(List<PageText> pages) {
        Map<String, Long> seen = new HashMap<>();
        for (PageText page : pages) {
            page.lines().stream().map(line -> marginKey(page, line)).filter(key -> key != null).distinct()
                    .forEach(key -> seen.merge(key, 1L, Long::sum));
        }
        return seen;
    }

    private boolean repeated(PageText page, Line line, Map<String, Long> frequency, int total) {
        String key = marginKey(page, line);
        return key != null && frequency.getOrDefault(key, 0L) >= Math.max(2, Math.ceil(total * properties.getPdfRepeatFraction()));
    }

    private String marginKey(PageText page, Line line) {
        if (line.font() > page.font() * 1.15 || line.text().length() > 120
                || SECTION.matcher(line.text()).matches()) return null;
        String part;
        if (line.y() <= page.height() * properties.getPdfTopFraction()) part = "T";
        else if (line.y() >= page.height() * (1 - properties.getPdfBottomFraction())) part = "B";
        else return null;
        String label = line.text().strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        if (NUMBER.matcher(label).matches()) label = "#page";
        return part + ":" + Math.round(line.x() / 18) + ":" + Math.round(line.y() / page.height() * 50) + ":" + label;
    }

    private static void flush(List<Block> blocks, String section, int page, StringBuilder paragraph) {
        if (!paragraph.isEmpty()) {
            blocks.add(Block.text(Kind.TEXT, page, section, paragraph.toString()));
            paragraph.setLength(0);
        }
    }

    private static String join(List<Line> lines) {
        return lines.stream().map(Line::text).collect(Collectors.joining("\n"));
    }

    record Line(String text, float x, float y, float right, float font) {
        Rectangle bounds() { return new Rectangle(y - font * 0.8f, x, Math.max(1, right - x), Math.max(1, font)); }
    }

    private record PageText(float width, float height, float font, List<Line> lines) {}

    private record Event(float y, Line line, PdfTables.Located table, PlacedImage image) {}

    private record PlacedImage(PDImage image, float top, float bottom, float area) {}

    private static final class LineStripper extends PDFTextStripper {
        private final List<Line> lines = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private float x = Float.MAX_VALUE, right, y, font;

        LineStripper() throws IOException { setSortByPosition(true); }

        @Override
        protected void writeString(String value, List<TextPosition> positions) {
            text.append(value);
            for (TextPosition position : positions) {
                x = Math.min(x, position.getX());
                right = Math.max(right, position.getX() + position.getWidth());
                y = Math.max(y, position.getY());
                font = Math.max(font, position.getFontSizeInPt());
            }
        }

        @Override protected void writeWordSeparator() { text.append(' '); }

        @Override protected void writeLineSeparator() { finish(); }

        void finish() {
            if (!text.toString().isBlank()) lines.add(new Line(text.toString().strip(), x, y, right, font));
            text.setLength(0);
            x = Float.MAX_VALUE;
            right = y = font = 0;
        }
    }

    private final class ImageCollector extends PDFGraphicsStreamEngine {
        private final PDPage page;
        private final List<PlacedImage> pictures;
        private Point2D point;

        ImageCollector(PDPage page, List<PlacedImage> pictures) {
            super(page);
            this.page = page;
            this.pictures = pictures;
        }

        @Override public void drawImage(PDImage image) throws IOException {
            if (pictures.size() >= properties.getMaxImages()) throw new IOException("PDF 单页图片数量超过限制");
            var matrix = getGraphicsState().getCurrentTransformationMatrix();
            var a = matrix.transformPoint(0, 0);
            var b = matrix.transformPoint(0, 1);
            var c = matrix.transformPoint(1, 0);
            var d = matrix.transformPoint(1, 1);
            float top = Math.min(Math.min(top(a), top(b)), Math.min(top(c), top(d)));
            float bottom = Math.max(Math.max(top(a), top(b)), Math.max(top(c), top(d)));
            float area = (float) (a.distance(b) * a.distance(c));
            pictures.add(new PlacedImage(image, top, bottom, area));
        }

        private float top(Point2D point) {
            var box = page.getCropBox();
            return (float) switch (page.getRotation()) {
                case 90 -> point.getX() - box.getLowerLeftX();
                case 180 -> point.getY() - box.getLowerLeftY();
                case 270 -> box.getUpperRightX() - point.getX();
                default -> box.getUpperRightY() - point.getY();
            };
        }

        @Override public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) { point = p0; }
        @Override public void clip(int windingRule) {}
        @Override public void moveTo(float x, float y) { point = new Point2D.Float(x, y); }
        @Override public void lineTo(float x, float y) { moveTo(x, y); }
        @Override public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) { moveTo(x3, y3); }
        @Override public Point2D getCurrentPoint() { return point; }
        @Override public void closePath() {}
        @Override public void endPath() { point = null; }
        @Override public void strokePath() { endPath(); }
        @Override public void fillPath(int windingRule) { endPath(); }
        @Override public void fillAndStrokePath(int windingRule) { endPath(); }
        @Override public void shadingFill(COSName shadingName) {}
    }
}

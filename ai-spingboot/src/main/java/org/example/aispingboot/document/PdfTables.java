package org.example.aispingboot.document;

import technology.tabula.Page;
import technology.tabula.Rectangle;
import technology.tabula.detectors.NurminenDetectionAlgorithm;
import technology.tabula.extractors.BasicExtractionAlgorithm;
import technology.tabula.extractors.SpreadsheetExtractionAlgorithm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.example.aispingboot.document.DocumentContent.*;

final class PdfTables {
    private record Previous(int page, float height, Located table, int blockIndex) {}
    record Located(Rectangle bounds, Table table) {}
    private Previous previous;

    List<Located> extract(Page page, int number, List<PdfDocumentParser.Line> lines, float area) throws IOException {
        List<Located> result = new ArrayList<>();
        for (technology.tabula.Table found : new SpreadsheetExtractionAlgorithm().extract(page)) {
            if (found.getRowCount() < 2 || found.getColCount() < 2) continue;
            List<technology.tabula.Cell> cells = new ArrayList<>();
            for (var row : found.getRows()) {
                for (var cell : row) {
                    if (cell instanceof technology.tabula.Cell region && !region.isPlaceholder()) cells.add(region);
                }
            }
            List<Float> x = edges(cells.stream().flatMap(cell -> java.util.stream.Stream.of(cell.getLeft(), cell.getRight())).toList());
            List<Float> y = edges(cells.stream().flatMap(cell -> java.util.stream.Stream.of(cell.getTop(), cell.getBottom())).toList());
            if (x.size() < 3 || y.size() < 3) continue;
            if (x.size() > 250 || y.size() > 1000) throw new IOException("PDF 表格过于复杂");
            List<Row> rows = new ArrayList<>();
            for (int row = 0; row < y.size() - 1; row++) {
                List<Cell> values = new ArrayList<>();
                for (var cell : cells) {
                    if (position(y, cell.getTop()) != row) continue;
                    int col = position(x, cell.getLeft());
                    values.add(new Cell(col, position(x, cell.getRight()) - col,
                            position(y, cell.getBottom()) - row, cell.getText().strip()));
                }
                values.sort(Comparator.comparingInt(Cell::column));
                rows.add(new Row(number, values));
            }
            boolean ambiguous = rows.get(0).cells().size() < x.size() - 1;
            int headers = ambiguous && rows.size() > 2 && rows.get(1).cells().size() == x.size() - 1 ? 2 : 1;
            result.add(new Located(found, new Table(caption(lines, found), headers, rows, ambiguous, "PDF 网格")));
        }

        if (area <= 2_500_000) {
            for (Rectangle region : new NurminenDetectionAlgorithm().detect(page)) {
                if (result.stream().anyMatch(table -> table.bounds().intersects(region))) continue;
                for (technology.tabula.Table found : new BasicExtractionAlgorithm().extract(page.getArea(region))) {
                    if (found.getRowCount() < 2 || found.getColCount() < 2) {
                        result.add(new Located(region, new Table(caption(lines, region), 0, List.of(), true,
                                "PDF 疑似表格，未能可靠划分单元格")));
                        continue;
                    }
                    List<Row> rows = new ArrayList<>();
                    for (var row : found.getRows()) {
                        List<Cell> cells = new ArrayList<>();
                        for (int column = 0; column < row.size(); column++) {
                            cells.add(new Cell(column, 1, 1, row.get(column).getText().strip()));
                        }
                        rows.add(new Row(number, cells));
                    }
                    result.add(new Located(region, new Table(caption(lines, region), 1, rows, true, "PDF 无框线推断")));
                }
            }
        }

        // A caption is useful evidence of a table even if neither extraction algorithm located its cells.
        for (PdfDocumentParser.Line line : lines) {
            if (PdfDocumentParser.TABLE_CAPTION.matcher(line.text()).matches()
                    && result.stream().noneMatch(table -> table.table().caption().equals(line.text()))) {
                result.add(new Located(line.bounds(), new Table(line.text(), 0, List.of(), true,
                        "PDF 仅识别到表题，请对照原页")));
            }
        }
        return result;
    }

    void append(List<Block> blocks, Located located, int page, String section, float height) {
        Table table = located.table();
        if (previous != null && previous.page() + 1 == page && located.bounds().getTop() < height * 0.35
                && previous.table().bounds().getBottom() > previous.height() * 0.65) {
            Block old = blocks.get(previous.blockIndex());
            Table start = old.table();
            if (!start.rows().isEmpty() && table.rows().size() > table.headerRows()
                    && start.width() == table.width() && start.headers().equals(table.headers())
                    && start.headerRows() == table.headerRows() && start.method().equals(table.method())
                    && (table.caption().isBlank() || table.caption().equals(start.caption()))
                    && section.equals(old.section())) {
                List<Row> merged = new ArrayList<>(start.rows());
                merged.addAll(table.rows().subList(table.headerRows(), table.rows().size()));
                blocks.set(previous.blockIndex(), Block.table(old.page(), section,
                        new Table(start.caption(), start.headerRows(), merged,
                                start.reviewRequired() || table.reviewRequired(), start.method())));
                previous = new Previous(page, height, located, previous.blockIndex());
                return;
            }
            if (start.width() > 1 && start.width() == table.width() && section.equals(old.section())) {
                blocks.set(previous.blockIndex(), Block.table(old.page(), old.section(), review(start)));
                table = review(table);
            }
        }
        previous = new Previous(page, height, located, blocks.size());
        blocks.add(Block.table(page, section, table));
    }

    private Table review(Table table) {
        return new Table(table.caption(), table.headerRows(), table.rows(), true, table.method());
    }

    private String caption(List<PdfDocumentParser.Line> lines, Rectangle table) {
        return PdfDocumentParser.nearbyCaption(lines, PdfDocumentParser.TABLE_CAPTION, table.getTop(), table.getBottom());
    }

    private List<Float> edges(List<Float> coordinates) {
        List<Float> edges = new ArrayList<>();
        coordinates.stream().sorted().forEach(value -> {
            if (edges.isEmpty() || value - edges.get(edges.size() - 1) > 1.5) edges.add(value);
        });
        return edges;
    }

    private int position(List<Float> coordinates, float value) {
        for (int index = 0; index < coordinates.size(); index++) {
            if (Math.abs(value - coordinates.get(index)) <= 1.5) return index;
        }
        throw new IllegalArgumentException("无法对齐 PDF 表格单元格");
    }
}

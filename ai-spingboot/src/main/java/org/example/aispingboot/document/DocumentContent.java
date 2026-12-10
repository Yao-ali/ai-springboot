package org.example.aispingboot.document;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class DocumentContent {
    private DocumentContent() {}

    public enum Kind { HEADING, TEXT, TABLE, IMAGE, FILTER }

    public record Formula(String id, String objectId, String program, String relationshipId,
                          String previewRelationshipId, String previewId, String previewFormat,
                          int paragraph, Integer row, Integer column, int offset, String display,
                          String text, String latex, String mathml, String status, String converter) {
        Formula withOffset(int value) {
            return new Formula(id, objectId, program, relationshipId, previewRelationshipId, previewId,
                    previewFormat, paragraph, row, column, value, display, text, latex, mathml, status, converter);
        }

        boolean needsReview() { return "REVIEW_REQUIRED".equals(status); }
    }

    public record Cell(int column, int columnSpan, int rowSpan, String text, List<Formula> formulas) {
        public Cell {
            formulas = formulas == null ? List.of() : List.copyOf(formulas);
        }

        public Cell(int column, int columnSpan, int rowSpan, String text) {
            this(column, columnSpan, rowSpan, text, List.of());
        }

        String searchText() { return searchable(text, formulas); }
    }

    public record Row(Integer page, List<Cell> cells) {}

    public record Table(String caption, int headerRows, List<Row> rows, boolean reviewRequired, String method) {
        public int width() {
            return rows.stream().flatMap(row -> row.cells().stream())
                    .mapToInt(cell -> cell.column() + cell.columnSpan()).max().orElse(0);
        }

        public List<String> headers() { return headers(false); }

        List<String> headers(boolean forSearch) {
            List<String> labels = new ArrayList<>();
            for (int column = 0; column < width(); column++) {
                List<String> names = new ArrayList<>();
                for (int n = 0; n < Math.min(rows.size(), headerRows); n++) {
                    Cell cell = coveringCell(n, column);
                    String text = cell == null ? "" : forSearch ? cell.searchText() : cell.text();
                    if (!text.isBlank() && !names.contains(text)) {
                        names.add(text);
                    }
                }
                labels.add(names.isEmpty() ? "第" + (column + 1) + "列" : String.join(" / ", names));
            }
            return labels;
        }

        public String cellText(int row, int column) {
            Cell cell = coveringCell(row, column);
            return cell == null ? "" : cell.text();
        }

        private Cell coveringCell(int row, int column) {
            for (int previous = 0; previous <= row; previous++) {
                for (Cell cell : rows.get(previous).cells()) {
                    if (previous + cell.rowSpan() > row && cell.column() <= column
                            && column < cell.column() + cell.columnSpan()) {
                        return cell;
                    }
                }
            }
            return null;
        }
    }

    public record Image(String id, String caption, String nearbyText, String ocrStatus, String ocrError,
                        String visualDescription) {}

    public record Filter(String before, String after, List<String> removed) {}

    public record Block(Kind kind, Integer page, String section, String text, Table table, Image image, Filter filter,
                        List<Formula> formulas) {
        public Block {
            formulas = formulas == null ? List.of() : List.copyOf(formulas);
        }

        public Block(Kind kind, Integer page, String section, String text, Table table, Image image, Filter filter) {
            this(kind, page, section, text, table, image, filter, List.of());
        }

        String searchText() { return searchable(text, formulas); }

        long formulaWarnings() {
            var nested = table == null ? java.util.stream.Stream.<Formula>empty()
                    : table.rows().stream().flatMap(row -> row.cells().stream()).flatMap(cell -> cell.formulas().stream());
            return java.util.stream.Stream.concat(formulas.stream(), nested).filter(Formula::needsReview).count();
        }

        static Block text(Kind kind, Integer page, String section, String text) {
            return new Block(kind, page, section, text, null, null, null);
        }

        static Block table(Integer page, String section, Table table) {
            return new Block(Kind.TABLE, page, section, "", table, null, null);
        }

        static Block filter(Integer page, Filter filter) {
            return new Block(Kind.FILTER, page, "", "", null, null, filter);
        }
    }

    private static String searchable(String text, List<Formula> formulas) {
        if (formulas.isEmpty()) return text;
        StringBuilder result = new StringBuilder();
        int copied = 0;
        for (Formula formula : formulas) {
            if (formula.needsReview()) continue;
            int end = formula.offset() + formula.display().length();
            result.append(text, copied, end);
            if (!formula.text().equals(formula.display())) result.append(" [").append(formula.text()).append(']');
            if (!formula.latex().equals(formula.text()) && !formula.latex().equals(formula.display())) {
                result.append(" [").append(formula.latex()).append(']');
            }
            copied = end;
        }
        return result.append(text, copied, text.length()).toString();
    }

    public interface Images {
        String saveFormulaPreview(byte[] original, BufferedImage rendered) throws IOException;
        Block save(BufferedImage image, Integer page, String section, String caption, String nearby) throws IOException;
        Block save(byte[] data, Integer page, String section, String caption, String nearby) throws IOException;
    }
}

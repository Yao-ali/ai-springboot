package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import org.example.aispingboot.rag.RagProperties;
import org.springframework.stereotype.Component;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static org.example.aispingboot.document.DocumentContent.*;

@Component
@RequiredArgsConstructor
class StructuredDocumentChunker {
    private final RagProperties properties;

    record Draft(int sequence, Integer page, String section, Kind kind, String text) {}

    List<Draft> chunk(List<Block> blocks) {
        List<Draft> chunks = new ArrayList<>();
        StringBuilder body = new StringBuilder();
        Integer page = null;
        String section = "";
        for (Block block : blocks) {
            if (block.kind() == Kind.FILTER) continue;
            if (block.kind() == Kind.TEXT || block.kind() == Kind.HEADING) {
                if (!java.util.Objects.equals(page, block.page()) || !section.equals(block.section())
                        || block.kind() == Kind.HEADING) {
                    splitBody(chunks, page, section, body);
                }
                if (!body.isEmpty()) body.append("\n\n");
                body.append(block.searchText());
                page = block.page();
                section = block.section();
            } else {
                splitBody(chunks, page, section, body);
                if (block.kind() == Kind.TABLE) {
                    tableChunks(chunks, block);
                } else if (block.image() != null) {
                    String text = labeled("图注", block.image().caption()) + labeled("图片文字", block.text())
                            + labeled("图片描述", block.image().visualDescription());
                    split(text.strip(), "", true, part -> append(chunks, block.page(), block.section(), Kind.IMAGE, part));
                }
            }
        }
        splitBody(chunks, page, section, body);
        return chunks;
    }

    private void splitBody(List<Draft> output, Integer page, String section, StringBuilder body) {
        split(body.toString(), "", true, part -> append(output, page, section, Kind.TEXT, part));
        body.setLength(0);
    }

    private void tableChunks(List<Draft> chunks, Block block) {
        Table table = block.table();
        if (table.rows().isEmpty()) return;
        List<String> headers = table.headers(true);
        int max = properties.getChunkMaxSize();
        String title = labeled("表格名称", clip(table.caption(), Math.min(100, max / 6)));
        String header = clip(String.join(" | ", headers), max / 3);
        String prefix = title + "表头：" + header + "\n";
        StringBuilder group = new StringBuilder();
        Integer page = block.page();
        int firstData = Math.min(table.headerRows(), table.rows().size() - 1);
        // Carry the starting cell into each vertically merged row without losing row/page provenance.
        Cell[] active = new Cell[headers.size()];
        int[] ends = new int[headers.size()];
        for (int row = 0; row < table.rows().size(); row++) {
            Row values = table.rows().get(row);
            for (Cell cell : values.cells()) {
                for (int column = cell.column(); column < cell.column() + cell.columnSpan(); column++) {
                    active[column] = cell;
                    ends[column] = row + cell.rowSpan();
                }
            }
            if (row < firstData) continue;
            StringBuilder semantic = new StringBuilder();
            Cell previous = null;
            for (int column = 0; column < headers.size(); column++) {
                Cell cell = row < ends[column] ? active[column] : null;
                if (cell == previous) continue;
                previous = cell;
                if (cell != null && !cell.text().isBlank()) {
                    int right = Math.min(headers.size(), column + cell.columnSpan());
                    semantic.append(String.join(" / ", headers.subList(column, right)))
                            .append("：").append(cell.searchText()).append("。\n");
                }
            }
            if (semantic.isEmpty()) continue;
            Integer rowPage = values.page() == null ? block.page() : values.page();
            if (!java.util.Objects.equals(rowPage, page) || prefix.length() + group.length() + semantic.length() > max) {
                flushTable(chunks, block, page, prefix, group);
            }
            page = rowPage;
            if (prefix.length() + semantic.length() > max) {
                split(semantic.toString(), prefix, false, part -> append(chunks, rowPage, block.section(), Kind.TABLE, part));
            } else {
                group.append(semantic).append('\n');
            }
        }
        flushTable(chunks, block, page, prefix, group);
    }

    private void flushTable(List<Draft> chunks, Block block, Integer page, String prefix, StringBuilder group) {
        if (!group.isEmpty()) {
            append(chunks, page, block.section(), Kind.TABLE, (prefix + group).strip());
            group.setLength(0);
        }
    }

    private void split(String text, String prefix, boolean overlap, Consumer<String> accept) {
        text = text.strip();
        if (text.isEmpty()) return;
        int hardLimit = properties.getChunkMaxSize() - prefix.length();
        int target = Math.min(hardLimit, properties.getChunkSize() - prefix.length());
        target = Math.max(1, target);
        BreakIterator sentences = BreakIterator.getSentenceInstance(Locale.SIMPLIFIED_CHINESE);
        sentences.setText(text);
        int start = 0;
        while (start < text.length()) {
            int end = text.length();
            if (end - start > hardLimit) {
                int ideal = start + target;
                int paragraph = text.lastIndexOf("\n", ideal);
                int sentence = sentences.preceding(ideal + 1);
                int boundary = Math.max(paragraph + 1, sentence);
                int minimum = Math.max(1, properties.getChunkMinSize() - prefix.length());
                end = boundary >= start + minimum ? boundary : ideal;
                if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
                    end = end > start + 1 ? end - 1 : end + 1;
                }
            }
            String fragment = text.substring(start, end).strip();
            if (!fragment.isEmpty()) accept.accept(prefix + fragment);
            if (end == text.length()) break;
            start = overlap ? Math.max(start + 1, end - properties.getChunkOverlap()) : end;
            if (Character.isLowSurrogate(text.charAt(start))) start++;
        }
    }

    private void append(List<Draft> output, Integer page, String section, Kind kind, String text) {
        output.add(new Draft(output.size() + 1, page, section, kind, text));
    }

    private String labeled(String label, String value) {
        return value == null || value.isBlank() ? "" : label + "：" + value.strip() + "\n";
    }

    static String clip(String text, int max) {
        if (text.length() <= max) return text;
        int end = Character.isLowSurrogate(text.charAt(max)) ? max - 1 : max;
        return text.substring(0, end);
    }
}

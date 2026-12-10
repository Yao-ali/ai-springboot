package org.example.aispingboot.rag;

import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class HtmlArticleChunker {
    private static final String STRUCTURAL_SELECTOR =
            "h1,h2,h3,h4,h5,h6,p,li,blockquote";
    private static final Pattern SENTENCE_BOUNDARY =
            Pattern.compile("(?<=[。！？；.!?;])\\s*|\\R+");
    private static final Pattern HORIZONTAL_WHITESPACE =
            Pattern.compile("[\\t\\x0B\\f\\r ]+");

    private final RagProperties properties;

    public List<RagChunk> chunk(String html) {
        if (!StringUtils.hasText(html)) {
            return List.of();
        }

        Element body = Jsoup.parseBodyFragment(html).body();
        List<TextUnit> units = extractUnits(body);
        if (units.isEmpty()) {
            String text = normalize(body.text());
            if (!StringUtils.hasText(text)) {
                return List.of();
            }
            units = splitOversized(new TextUnit("", text));
        }

        return assemble(units);
    }

    private List<TextUnit> extractUnits(Element body) {
        List<TextUnit> units = new ArrayList<>();
        String currentHeading = "";
        Elements elements = body.select(STRUCTURAL_SELECTOR);
        for (Element element : elements) {
            String tag = element.normalName();
            if (tag.matches("h[1-6]")) {
                currentHeading = normalize(element.text());
                continue;
            }
            if ("blockquote".equals(tag)
                    && !element.select("p,li,h1,h2,h3,h4,h5,h6").isEmpty()) {
                continue;
            }

            Element textElement = element.clone();
            if ("li".equals(tag)) {
                textElement.select("ul,ol").remove();
            }
            textElement.select("br").append("\\n");
            String text = normalize(textElement.wholeText());
            if (StringUtils.hasText(text)) {
                units.addAll(splitOversized(new TextUnit(currentHeading, text)));
            }
        }
        return units;
    }

    private List<TextUnit> splitOversized(TextUnit unit) {
        if (unit.text().length() <= properties.getChunkMaxSize()) {
            return List.of(unit);
        }

        List<TextUnit> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String sentence : SENTENCE_BOUNDARY.split(unit.text())) {
            String normalized = normalize(sentence);
            if (!StringUtils.hasText(normalized)) {
                continue;
            }
            if (normalized.length() > properties.getChunkMaxSize()) {
                flushUnit(parts, unit.heading(), current);
                splitByCharacterBoundary(parts, unit.heading(), normalized);
                continue;
            }
            if (!current.isEmpty()
                    && current.length() + 1 + normalized.length() > properties.getChunkMaxSize()) {
                flushUnit(parts, unit.heading(), current);
            }
            if (!current.isEmpty()) {
                current.append('\n');
            }
            current.append(normalized);
        }
        flushUnit(parts, unit.heading(), current);
        return parts;
    }

    private void splitByCharacterBoundary(List<TextUnit> parts, String heading, String text) {
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + properties.getChunkMaxSize(), text.length());
            parts.add(new TextUnit(heading, text.substring(start, end)));
            start = end;
        }
    }

    private void flushUnit(List<TextUnit> parts, String heading, StringBuilder current) {
        if (!current.isEmpty()) {
            parts.add(new TextUnit(heading, current.toString()));
            current.setLength(0);
        }
    }

    private List<RagChunk> assemble(List<TextUnit> units) {
        List<RagChunk> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        String primaryHeading = "";
        String lastHeading = null;

        for (TextUnit unit : units) {
            String addition = formatAddition(unit, lastHeading, current.isEmpty());
            boolean targetReached = current.length() >= properties.getChunkSize();
            boolean exceedsMaximum = !current.isEmpty()
                    && current.length() + 2 + addition.length() > properties.getChunkMaxSize();
            if (targetReached || exceedsMaximum) {
                addChunk(chunks, primaryHeading, current.toString());
                String overlap = overlapTail(current.toString());
                current.setLength(0);
                if (StringUtils.hasText(overlap)) {
                    current.append(overlap);
                }
                primaryHeading = unit.heading();
                lastHeading = null;
                addition = formatAddition(unit, lastHeading, current.isEmpty());
                if (!current.isEmpty()
                        && current.length() + 2 + addition.length() > properties.getChunkMaxSize()) {
                    current.setLength(0);
                    addition = formatAddition(unit, lastHeading, true);
                }
            }

            if (current.isEmpty()) {
                primaryHeading = unit.heading();
            } else {
                current.append("\n\n");
            }
            current.append(addition);
            lastHeading = unit.heading();
        }

        addChunk(chunks, primaryHeading, current.toString());
        return chunks;
    }

    private String formatAddition(TextUnit unit, String lastHeading, boolean empty) {
        if (!empty && StringUtils.hasText(unit.heading()) && !unit.heading().equals(lastHeading)) {
            return unit.heading() + "\n" + unit.text();
        }
        return unit.text();
    }

    private void addChunk(List<RagChunk> chunks, String heading, String content) {
        String normalized = normalize(content);
        if (StringUtils.hasText(normalized)) {
            chunks.add(new RagChunk(heading == null ? "" : heading, normalized));
        }
    }

    private String overlapTail(String content) {
        int overlap = properties.getChunkOverlap();
        if (overlap <= 0 || content.length() <= overlap) {
            return "";
        }
        int start = content.length() - overlap;
        String tail = content.substring(start);
        int boundary = firstSentenceBoundary(tail);
        if (boundary >= 0 && boundary < tail.length() / 2) {
            return tail.substring(boundary + 1).strip();
        }
        return tail.strip();
    }

    private int firstSentenceBoundary(String value) {
        for (int index = 0; index < value.length(); index++) {
            if ("。！？；.!?;".indexOf(value.charAt(index)) >= 0) {
                return index;
            }
        }
        return -1;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.replace('\u00A0', ' ')
                .replace("\\n", "\n");
        normalized = HORIZONTAL_WHITESPACE.matcher(normalized).replaceAll(" ");
        return normalized.replaceAll("\\n\\s*\\n+", "\n").strip();
    }

    private record TextUnit(String heading, String text) {
    }
}

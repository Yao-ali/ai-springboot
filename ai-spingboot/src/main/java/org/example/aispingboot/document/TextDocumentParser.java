package org.example.aispingboot.document;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.example.aispingboot.document.DocumentContent.*;

@Component
class TextDocumentParser implements DocumentParser {
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.+?)\\s*#*\\s*$");

    @Override
    public boolean supports(Format format) {
        return format == Format.TXT || format == Format.MD;
    }

    @Override
    public List<Block> parse(Path file, Format format, Images images) throws IOException {
        List<Block> blocks = new ArrayList<>();
        String section = "";
        StringBuilder paragraph = new StringBuilder();
        boolean fenced = false;
        for (String line : DocumentStorage.readText(file).split("\\R")) {
            if (format == Format.MD && line.stripLeading().startsWith("```")) {
                fenced = !fenced;
            }
            var heading = HEADING.matcher(line);
            if (!fenced && format == Format.MD && heading.matches()) {
                flush(blocks, section, paragraph);
                section = heading.group(1).strip();
                blocks.add(Block.text(Kind.HEADING, null, section, section));
            } else if (line.isBlank()) {
                flush(blocks, section, paragraph);
            } else {
                if (!paragraph.isEmpty()) paragraph.append('\n');
                paragraph.append(line.strip());
            }
        }
        flush(blocks, section, paragraph);
        return blocks;
    }

    private void flush(List<Block> blocks, String section, StringBuilder paragraph) {
        if (!paragraph.isEmpty()) {
            blocks.add(Block.text(Kind.TEXT, null, section, paragraph.toString()));
            paragraph.setLength(0);
        }
    }
}

package org.example.aispingboot.document;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public interface DocumentParser {
    enum Format {
        PDF("%PDF-"), DOCX("PK\u0003\u0004"), DOC(null), TXT(null), MD(null);
        private final String signature;

        Format(String signature) { this.signature = signature; }

        String signature() { return signature; }

        static Format fromName(String name) {
            int dot = name.lastIndexOf('.');
            if (dot < 1) {
                throw new IllegalArgumentException("请选择 PDF、DOCX、DOC、TXT 或 MD 文件");
            }
            try {
                return valueOf(name.substring(dot + 1).toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("请选择 PDF、DOCX、DOC、TXT 或 MD 文件");
            }
        }

        String extension() { return name().toLowerCase(Locale.ROOT); }
    }

    boolean supports(Format format);

    List<DocumentContent.Block> parse(Path file, Format format, DocumentContent.Images images) throws IOException;
}

package org.example.aispingboot.document;

import org.apache.poi.poifs.filesystem.POIFSFileSystem;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Strict subset of MTEF 5 for a literal base followed by a numeric superscript. */
final class MathTypeSuperscript {
    private static final String SUPERSCRIPT_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹";
    private static final String MATHML = "<math xmlns=\"http://www.w3.org/1998/Math/MathML\">";
    private static final int NATIVE_HEADER_SIZE = 28;
    private static final int MAX_NATIVE_BYTES = 64 * 1024;
    private static final int END = 0;
    private static final int LINE = 1;
    private static final int CHAR = 2;
    private static final int TEMPLATE = 3;
    private static final int SUPER_TEMPLATE = 28;
    private final ByteBuffer records;

    private MathTypeSuperscript(ByteBuffer records) {
        this.records = records;
    }

    static byte[] nativePayload(byte[] ole) {
        try (var filesystem = new POIFSFileSystem(new ByteArrayInputStream(ole));
             var input = filesystem.createDocumentInputStream("Equation Native")) {
            byte[] bytes = input.readNBytes(MAX_NATIVE_BYTES + 1);
            if (bytes.length < NATIVE_HEADER_SIZE || bytes.length > MAX_NATIVE_BYTES) return null;
            ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (Short.toUnsignedInt(data.getShort(0)) != NATIVE_HEADER_SIZE) return null;
            int recordLength = data.getInt(8);
            if (recordLength < 7 || recordLength > bytes.length - NATIVE_HEADER_SIZE) return null;
            return java.util.Arrays.copyOfRange(bytes, NATIVE_HEADER_SIZE, NATIVE_HEADER_SIZE + recordLength);
        } catch (IOException | RuntimeException error) {
            return null;
        }
    }

    static MathTypeFormulaConverter.Translation read(byte[] payload) {
        try {
            return new MathTypeSuperscript(ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)).readFormula();
        } catch (RuntimeException error) {
            return null;
        }
    }

    private MathTypeFormulaConverter.Translation readFormula() {
        require(next() == 5);
        skip(4);
        skipString();
        next(); // Equation options.
        require(nextContentRecord() == LINE && next() == 0);
        String base = readLiteral();
        require(base.matches("[A-Za-z0-9]{1,32}"));
        require(nextContentRecord() == TEMPLATE && next() == 0);
        require(next() == SUPER_TEMPLATE && next() == 0 && next() == 0);
        // The superscript template lists an empty subscript slot before the superscript slot.
        require(nextContentRecord() == LINE && next() == 1);
        require(nextContentRecord() == LINE && next() == 0);
        String exponent = readLiteral();
        require(exponent.matches("[0-9]{1,16}"));
        require(nextContentRecord() == END && nextContentRecord() == END
                && nextContentRecord() == END && nextContentRecord() == END && !records.hasRemaining());

        StringBuilder display = new StringBuilder(base);
        for (int i = 0; i < exponent.length(); i++) {
            display.append(SUPERSCRIPT_DIGITS.charAt(exponent.charAt(i) - '0'));
        }
        String element = base.matches("[0-9]+") ? "mn" : "mi";
        return new MathTypeFormulaConverter.Translation(display.toString(), base + "^" + exponent,
                base + "^{" + exponent + "}", MATHML + "<msup><" + element + ">" + base + "</" + element
                        + "><mn>" + exponent + "</mn></msup></math>");
    }

    private String readLiteral() {
        StringBuilder text = new StringBuilder();
        int type = nextContentRecord();
        while (type == CHAR) {
            require(next() == 0); // A plain MTCode character without positioning or embellishment.
            skipIndex();
            text.append((char) records.getShort());
            require(text.length() <= 32);
            type = nextContentRecord();
        }
        records.position(records.position() - 1);
        return text.toString();
    }

    private int nextContentRecord() {
        while (true) {
            int type = next();
            switch (type) {
                case 10, 11, 12, 13, 14 -> { } // Predefined equation sizes.
                case 17 -> {
                    skipIndex();
                    skipString();
                }
                case 18 -> skipPreferences();
                case 19 -> skipString();
                default -> { return type; }
            }
        }
    }

    private void skipPreferences() {
        require(next() == 0);
        skipDimensions();
        skipDimensions();
        int styles = next();
        for (int i = 0; i < styles; i++) {
            int index = next();
            if (index == 255) skip(2);
            if (index != 0) next();
        }
    }

    private void skipDimensions() {
        int remaining = next();
        while (remaining > 0) {
            int packed = next();
            if ((packed >> 4) == 15) remaining--;
            if (remaining > 0 && (packed & 15) == 15) remaining--;
        }
    }

    private void skipString() {
        while (next() != 0) { }
    }

    private void skipIndex() {
        if (next() == 255) skip(2);
    }

    private void skip(int bytes) {
        records.position(records.position() + bytes);
    }

    private int next() {
        return Byte.toUnsignedInt(records.get());
    }

    private static void require(boolean supported) {
        if (!supported) throw new IllegalArgumentException("Unsupported MathType equation");
    }
}

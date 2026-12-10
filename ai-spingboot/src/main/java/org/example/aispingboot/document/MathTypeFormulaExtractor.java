package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import org.apache.poi.hwmf.usermodel.HwmfPicture;
import org.apache.poi.hemf.usermodel.HemfPicture;
import org.apache.poi.openxml4j.opc.PackagePart;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFSDT;
import org.springframework.stereotype.Component;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import static org.example.aispingboot.document.DocumentContent.Formula;
import static org.example.aispingboot.document.DocumentContent.Images;

@Component
@RequiredArgsConstructor
class MathTypeFormulaExtractor {
    private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String OFFICE = "urn:schemas-microsoft-com:office:office";
    private static final String VML = "urn:schemas-microsoft-com:vml";
    private static final String DRAWING = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final int MAX_PART_BYTES = 4 * 1024 * 1024;
    private static final int MAX_RASTER_PIXELS = 2_000_000;
    private static final byte[] NO_DATA = new byte[0];
    private static final Part MISSING_PART = new Part(NO_DATA, "", "");

    private final MathTypeFormulaConverter converter;

    record Inline(String text, List<Formula> formulas) {}
    private record Embedded(Node object, Node container, int rawOffset) {}
    private record Part(byte[] bytes, String extension, String name) {}

    Inline read(List<XWPFParagraph> paragraphs, Images images, Set<String> attached,
                Integer row, Integer column) throws IOException {
        StringBuilder text = new StringBuilder();
        List<Formula> formulas = new ArrayList<>();
        for (int index = 0; index < paragraphs.size(); index++) {
            XWPFParagraph paragraph = paragraphs.get(index);
            String plain = paragraph.getText();
            int last = 0;
            for (Embedded embedded : embeddedObjects(paragraph)) {
                int offset = Math.min(plain.length(), Math.max(last, embedded.rawOffset()));
                text.append(WordDocumentParser.cleanCharacters(plain.substring(last, offset)));
                Formula formula = extract(paragraph.getPart().getPackagePart(), embedded, images,
                        attached, index, row, column, text.length());
                text.append(formula.display());
                formulas.add(formula);
                last = offset;
            }
            text.append(WordDocumentParser.cleanCharacters(plain.substring(last)));
        }
        String untrimmed = text.toString();
        String trimmed = untrimmed.strip();
        int leading = untrimmed.length() - untrimmed.stripLeading().length();
        return new Inline(trimmed, formulas.stream()
                .map(formula -> formula.withOffset(Math.max(0, Math.min(trimmed.length(), formula.offset() - leading))))
                .toList());
    }

    private List<Embedded> embeddedObjects(XWPFParagraph paragraph) {
        List<Embedded> embedded = new ArrayList<>();
        int offset = 0;
        for (var element : paragraph.getIRuns()) {
            if (element instanceof XWPFRun run) {
                if (run.getCTR().sizeOfDelTextArray() != 0) continue;
                Node runNode = run.getCTR().getDomNode();
                int index = 0;
                for (Node child = runNode.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (child.getNodeType() != Node.ELEMENT_NODE) continue;
                    Node object = find(child, MathTypeFormulaExtractor::isEmbeddedMathType);
                    if (object != null) {
                        Node container = child;
                        for (Node parent = object.getParentNode(); parent != null && parent != runNode;
                             parent = parent.getParentNode()) {
                            if (named(parent, WORD, "object") || named(parent, WORD, "pict")) {
                                container = parent;
                                break;
                            }
                        }
                        embedded.add(new Embedded(object, container, offset + runPrefix(run, paragraph, index)));
                    }
                    index++;
                }
                offset += run.toString().length();
            } else if (element instanceof XWPFSDT sdt) {
                offset += sdt.getContent().getText().length();
            } else {
                offset += element.toString().length();
            }
        }
        return embedded;
    }

    private int runPrefix(XWPFRun run, XWPFParagraph paragraph, int end) {
        var copy = (org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR) run.getCTR().copy();
        Node root = copy.getDomNode();
        int index = 0;
        for (Node child = root.getFirstChild(); child != null;) {
            Node next = child.getNextSibling();
            if (child.getNodeType() == Node.ELEMENT_NODE && index++ >= end) root.removeChild(child);
            child = next;
        }
        return new XWPFRun(copy, paragraph).toString().length();
    }

    private Formula extract(PackagePart source, Embedded embedded, Images images,
                            Set<String> attached, int paragraph, Integer row, Integer column, int offset) throws IOException {
        Node object = embedded.object();
        String relationship = attribute(object, REL, "id");
        String objectId = attribute(object, null, "ObjectID");
        String program = attribute(object, null, "ProgID");
        Part ole = readPart(source, relationship, "/word/embeddings/",
                "/oleObject");
        Node preview = find(embedded.container(), node -> named(node, VML, "imagedata") || named(node, DRAWING, "blip"));
        String previewRelationship = named(preview, VML, "imagedata") ? attribute(preview, REL, "id")
                : attribute(preview, REL, "embed");
        Part part = readPart(source, previewRelationship, "/word/media/", "/image");
        String previewId = part.bytes().length == 0 ? null
                : images.saveFormulaPreview(part.bytes(), rasterize(part));
        if (previewId != null) attached.add(part.name());
        var outcome = converter.translate(ole.bytes());
        var result = outcome == null ? null : outcome.translation();
        return new Formula(UUID.randomUUID().toString(), objectId, program, relationship, previewRelationship,
                previewId, part.extension(), paragraph, row, column, offset,
                result == null ? "" : result.display(), result == null ? null : result.text(),
                result == null ? null : result.latex(), result == null ? null : result.mathml(),
                result == null ? "REVIEW_REQUIRED" : "CONVERTED", outcome == null ? null : outcome.converter());
    }

    private Part readPart(PackagePart source, String id, String directory, String relationshipType) {
        if (id.isBlank()) return MISSING_PART;
        try {
            var rel = source.getRelationship(id);
            if (rel == null || rel.getTargetMode() != TargetMode.INTERNAL
                    || !rel.getRelationshipType().endsWith(relationshipType)) return MISSING_PART;
            PackagePart part = source.getRelatedPart(rel);
            String name = part.getPartName().getName();
            if (!name.startsWith(directory)) return MISSING_PART;
            try (var input = part.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_PART_BYTES + 1);
                String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                return new Part(bytes.length <= MAX_PART_BYTES ? bytes : NO_DATA, extension, name);
            }
        } catch (Exception invalidRelationship) {
            return MISSING_PART;
        }
    }

    private BufferedImage rasterize(Part part) {
        try (var input = new ByteArrayInputStream(part.bytes())) {
            if ("wmf".equals(part.extension())) {
                var metafile = new HwmfPicture(input);
                return renderVector(metafile.getBoundsInPoints(), metafile::draw);
            }
            if ("emf".equals(part.extension())) {
                var metafile = new HemfPicture(input);
                return renderVector(metafile.getBoundsInPoints(), metafile::draw);
            }
            try (var stream = ImageIO.createImageInputStream(input)) {
                if (stream == null) return null;
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) return null;
                var reader = readers.next();
                try {
                    reader.setInput(stream);
                    return (long) reader.getWidth(0) * reader.getHeight(0) <= MAX_RASTER_PIXELS ? reader.read(0) : null;
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | RuntimeException error) {
            return null;
        }
    }

    private BufferedImage renderVector(Rectangle2D bounds, BiConsumer<Graphics2D, Rectangle2D> draw) {
        double width = bounds.getWidth();
        double height = bounds.getHeight();
        if (!Double.isFinite(width) || !Double.isFinite(height) || width <= 0 || height <= 0) return null;
        double scale = Math.min(4, Math.min(1200 / width, 360 / height));
        var image = new BufferedImage((int) Math.ceil(width * scale), (int) Math.ceil(height * scale),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            draw.accept(graphics, new Rectangle2D.Double(0, 0, image.getWidth(), image.getHeight()));
            return image;
        } finally {
            graphics.dispose();
        }
    }

    private static boolean isEmbeddedMathType(Node node) {
        return named(node, OFFICE, "OLEObject") && "Embed".equalsIgnoreCase(attribute(node, null, "Type"))
                && attribute(node, null, "ProgID").toLowerCase(Locale.ROOT).startsWith("equation.dsmt");
    }

    private static Node find(Node root, Predicate<Node> match) {
        return find(root, match, 24);
    }

    private static Node find(Node root, Predicate<Node> match, int depth) {
        if (match.test(root)) return root;
        if (depth == 0) return null;
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            Node found = find(child, match, depth - 1);
            if (found != null) return found;
        }
        return null;
    }

    private static boolean named(Node node, String namespace, String name) {
        return node != null && namespace.equals(node.getNamespaceURI()) && name.equals(node.getLocalName());
    }

    private static String attribute(Node node, String namespace, String name) {
        if (node == null || node.getAttributes() == null) return "";
        Node attribute = namespace == null ? node.getAttributes().getNamedItem(name)
                : node.getAttributes().getNamedItemNS(namespace, name);
        return attribute == null ? "" : attribute.getNodeValue();
    }
}

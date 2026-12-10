package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.example.aispingboot.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import java.util.zip.ZipFile;

import static org.example.aispingboot.document.DocumentParser.Format;

@Component
@RequiredArgsConstructor
class DocumentStorage {
    private static final byte[] OLE = HexFormat.of().parseHex("d0cf11e0a1b11ae1");
    private final DocumentProperties properties;

    @Value("${file.upload-root:files}")
    private String publicRoot = "files";

    record Original(String name, Format format, String revision, long size, String sha256) {}

    Original store(String id, MultipartFile upload) throws IOException {
        if (upload.isEmpty()) throw new BusinessException("文件不能为空");
        long max = properties.getMaxSize().toBytes();
        if (upload.getSize() > max) throw new BusinessException("文件大小超过上传限制");
        String name = upload.getOriginalFilename();
        if (name == null) throw new BusinessException("文件名不能为空");
        name = name.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        if (name.length() > 255 || name.chars().anyMatch(Character::isISOControl)) {
            throw new BusinessException("文件名不合法或超过 255 字符");
        }

        Format format;
        try {
            format = Format.fromName(name);
        } catch (IllegalArgumentException error) {
            throw new BusinessException(error.getMessage());
        }

        String revision = UUID.randomUUID().toString();
        Path destination = original(id, revision, format);
        MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
        try {
            Files.createDirectories(destination.getParent());
            long total = 0;
            try (var input = new DigestInputStream(upload.getInputStream(), hash);
                 var output = Files.newOutputStream(destination, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                byte[] bytes = new byte[8192];
                for (int read; (read = input.read(bytes)) != -1;) {
                    total += read;
                    if (total > max) throw new BusinessException("文件大小超过上传限制");
                    output.write(bytes, 0, read);
                }
            }
            if (total == 0) throw new BusinessException("文件不能为空");
            try {
                validate(destination, format);
            } catch (IOException | IllegalArgumentException error) {
                throw new BusinessException("文件内容与扩展名不符、文件为空或文件已损坏");
            }
            return new Original(name, format, revision, total, HexFormat.of().formatHex(hash.digest()));
        } catch (IOException | RuntimeException error) {
            try {
                deleteTree(destination.getParent());
            } catch (IOException cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw error;
        }
    }

    private void validate(Path file, Format format) throws IOException {
        byte[] prefix;
        try (var in = Files.newInputStream(file)) {
            prefix = in.readNBytes(8);
        }
        if (format.signature() != null && !new String(prefix, StandardCharsets.US_ASCII).startsWith(format.signature())) {
            throw new IOException("文件签名不匹配");
        }
        switch (format) {
            case PDF -> {
                try (var pdf = new RandomAccessFile(file.toFile(), "r")) {
                    int count = (int) Math.min(4096, pdf.length());
                    pdf.seek(pdf.length() - count);
                    byte[] suffix = new byte[count];
                    pdf.readFully(suffix);
                    if (!new String(suffix, StandardCharsets.US_ASCII).contains("%%EOF")) {
                        throw new IOException("PDF 缺少结束标记");
                    }
                }
            }
            case DOCX -> {
                try (ZipFile zip = new ZipFile(file.toFile())) {
                    if (zip.getEntry("[Content_Types].xml") == null || zip.getEntry("word/document.xml") == null) {
                        throw new IOException("缺少 Word 包内容");
                    }
                }
            }
            case DOC -> {
                if (!Arrays.equals(prefix, OLE)) throw new IOException("不是 OLE 文件");
                try (var ole = new POIFSFileSystem(file.toFile(), true)) {
                    if (!ole.getRoot().hasEntry("WordDocument")) throw new IOException("缺少 Word 正文流");
                }
            }
            case TXT, MD -> {
                if (new String(prefix, StandardCharsets.US_ASCII).startsWith("%PDF-")) {
                    throw new IOException("PDF 不能按纯文本导入");
                }
                if (readText(file).isBlank()) throw new IOException("没有文本");
            }
        }
    }

    static String readText(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        Charset charset = StandardCharsets.UTF_8;
        int offset = 0;
        if (bytes.length >= 2) {
            if (bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xfe) {
                charset = StandardCharsets.UTF_16LE;
                offset = 2;
            } else if (bytes[0] == (byte) 0xfe && bytes[1] == (byte) 0xff) {
                charset = StandardCharsets.UTF_16BE;
                offset = 2;
            }
        }
        String text = charset.newDecoder().decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        if (text.chars().anyMatch(code -> Character.isISOControl(code) && code != '\n' && code != '\r' && code != '\t')) {
            throw new CharacterCodingException();
        }
        return text;
    }

    Path original(String id, String revision, Format format) throws IOException {
        return checked(documentDir(id).resolve(uuid(revision)).resolve(uuid(revision) + "." + format.extension()));
    }

    Path image(String id, String revision, String imageId, String extension) throws IOException {
        if (!extension.equals("png") && !extension.equals("bin")) throw new IllegalArgumentException("图片格式无效");
        return checked(documentDir(id).resolve(uuid(revision)).resolve("images").resolve(uuid(imageId) + "." + extension));
    }

    void writeImage(Path file, BufferedImage image) throws IOException {
        Files.createDirectories(file.getParent());
        if (!ImageIO.write(image, "png", file.toFile())) throw new IOException("PNG 编码不可用");
    }

    void clearImages(String id, String revision) throws IOException {
        deleteTree(checked(documentDir(id).resolve(uuid(revision)).resolve("images")));
    }

    void deleteRevision(String id, String revision) throws IOException {
        deleteTree(checked(documentDir(id).resolve(uuid(revision))));
    }

    void deleteDocument(String id) throws IOException {
        deleteTree(documentDir(id));
    }

    private void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        try (var tree = Files.walk(path)) {
            for (Path entry : tree.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(entry);
        }
    }

    private Path documentDir(String id) throws IOException {
        Path root = Path.of(properties.getStorageRoot()).toAbsolutePath().normalize();
        Path covers = Path.of(publicRoot).toAbsolutePath().normalize();
        // Reject overlap both ways, including roots whose existing ancestors resolve through junctions.
        Path resolvedRoot = resolveExistingAncestors(root);
        Path resolvedCovers = resolveExistingAncestors(covers);
        if (resolvedRoot.startsWith(resolvedCovers) || resolvedCovers.startsWith(resolvedRoot)) {
            throw new IOException("文档目录必须独立于公开图片目录");
        }
        return checked(resolvedRoot.resolve(uuid(id)));
    }

    private Path checked(Path path) throws IOException {
        Path root = resolveExistingAncestors(Path.of(properties.getStorageRoot()).toAbsolutePath().normalize());
        if (!path.startsWith(root) || !resolveExistingAncestors(path).equals(path)) {
            throw new IOException("文档存储路径无效");
        }
        return path;
    }

    private Path resolveExistingAncestors(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return path.toRealPath();
        if (path.getParent() == null) throw new IOException("存储盘不存在");
        return resolveExistingAncestors(path.getParent()).resolve(path.getFileName());
    }

    private String uuid(String id) {
        return UUID.fromString(id).toString();
    }
}

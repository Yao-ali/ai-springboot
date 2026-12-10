package org.example.aispingboot.document;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.example.aispingboot.document.DocumentContent.*;

@Component
@RequiredArgsConstructor
class DocumentImageService {
    private final DocumentProperties properties;
    private final DocumentStorage storage;
    private final ObjectProvider<ImageUnderstanding> understanding;

    Session session(String id, String revision) {
        return new Session(id, revision);
    }

    class Session implements Images {
        private final String id;
        private final String revision;
        private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(properties.getOcrBudgetSeconds());
        private int imageCount;

        Session(String id, String revision) {
            this.id = id;
            this.revision = revision;
        }

        @Override
        public Block save(BufferedImage input, Integer page, String section, String caption, String nearby) throws IOException {
            String imageId = nextId();
            if (input == null || (long) input.getWidth() * input.getHeight() > properties.getMaxImagePixels()) {
                return block(page, section, null, caption, nearby, "SKIPPED", "图片像素超过配置限制或无法解码", "", null);
            }
            Path file = storage.image(id, revision, imageId, "png");
            storage.writeImage(file, input);
            return recognize(file, imageId, page, section, caption, nearby);
        }

        @Override
        public Block save(byte[] bytes, Integer page, String section, String caption, String nearby) throws IOException {
            try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (readers.hasNext()) {
                    var reader = readers.next();
                    try {
                        reader.setInput(stream);
                        if ((long) reader.getWidth(0) * reader.getHeight(0) <= properties.getMaxImagePixels()) {
                            BufferedImage image = reader.read(0);
                            if (image != null) return save(image, page, section, caption, nearby);
                        }
                    } catch (RuntimeException | IOException decodeError) {
                        // Preserve the source picture for inspection when Java ImageIO cannot decode it.
                    } finally {
                        reader.dispose();
                    }
                }
            }
            String imageId = nextId();
            Path raw = storage.image(id, revision, imageId, "bin");
            Files.createDirectories(raw.getParent());
            Files.write(raw, bytes);
            return block(page, section, imageId, caption, nearby, "UNSUPPORTED", "图片格式不支持 OCR、文件损坏或像素超限", "", null);
        }

        @Override
        public String saveFormulaPreview(byte[] original, BufferedImage rendered) throws IOException {
            String imageId = nextId();
            Path raw = storage.image(id, revision, imageId, "bin");
            Files.createDirectories(raw.getParent());
            Files.write(raw, original);
            if (rendered != null && (long) rendered.getWidth() * rendered.getHeight() <= properties.getMaxImagePixels()) {
                storage.writeImage(storage.image(id, revision, imageId, "png"), rendered);
            }
            return imageId;
        }

        Block retry(Block existing) throws IOException {
            Image previous = existing.image();
            Path image = storage.image(id, revision, previous.id(), "png");
            return recognize(image, previous.id(), existing.page(), existing.section(), previous.caption(), previous.nearbyText());
        }

        private String nextId() throws IOException {
            if (++imageCount > properties.getMaxImages()) throw new IOException("文档图片数量超过配置限制");
            return UUID.randomUUID().toString();
        }

        private Block recognize(Path file, String imageId, Integer page, String section, String caption, String nearby)
                throws IOException {
            String description = null;
            ImageUnderstanding provider = understanding.getIfAvailable();
            if (provider != null) description = provider.describe(file, caption, nearby);
            OcrResult ocr = ocr(file);
            return block(page, section, imageId, caption, nearby, ocr.status(), ocr.error(), ocr.text(), description);
        }

        private OcrResult ocr(Path image) {
            if (properties.getOcrExecutable().isBlank()) return new OcrResult("NOT_CONFIGURED", "尚未配置 Tesseract", "");
            long remaining = Math.min(TimeUnit.SECONDS.toNanos(properties.getOcrTimeoutSeconds()), deadline - System.nanoTime());
            if (remaining <= 0) return new OcrResult("FAILED", "本次任务的 OCR 总时限已用完", "");

            Path output = null;
            Process process = null;
            try {
                output = Files.createTempFile(image.getParent(), ".ocr-", ".txt");
                List<String> arguments = new ArrayList<>(List.of(properties.getOcrExecutable(),
                        image.toString(), "stdout", "-l", properties.getOcrLanguages()));
                if (!properties.getOcrTessdataDir().isBlank()) {
                    arguments.add("--tessdata-dir");
                    arguments.add(properties.getOcrTessdataDir());
                }
                process = new ProcessBuilder(arguments)
                        .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                if (!process.waitFor(remaining, TimeUnit.NANOSECONDS)) {
                    return new OcrResult("FAILED", "Tesseract 识别超时", "");
                }
                if (process.exitValue() != 0) {
                    return new OcrResult("FAILED", "Tesseract 识别失败，请检查语言包与配置", "");
                }
                String text = Files.readString(output, StandardCharsets.UTF_8).strip();
                return new OcrResult(text.isBlank() ? "EMPTY" : "DONE", "", text);
            } catch (IOException error) {
                return new OcrResult("FAILED", "无法启动 Tesseract 或读取其输出", "");
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return new OcrResult("FAILED", "Tesseract 任务已中断", "");
            } finally {
                if (process != null && process.isAlive()) process.destroyForcibly();
                if (output != null) {
                    try {
                        Files.deleteIfExists(output);
                    } catch (IOException ignored) {
                        // Removed with the image directory on reparse or deletion.
                    }
                }
            }
        }
    }

    private static Block block(Integer page, String section, String id, String caption, String nearby,
                               String status, String error, String text, String description) {
        return new Block(Kind.IMAGE, page, section, text, null,
                new Image(id, caption, nearby, status, error, description), null);
    }

    private record OcrResult(String status, String error, String text) {}
}

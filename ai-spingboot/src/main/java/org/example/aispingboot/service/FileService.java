package org.example.aispingboot.service;

import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.response.FileUploadResponseDTO;
import org.example.aispingboot.entity.SysFileInfo;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.mapper.SysFileInfoMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileService {
    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "gif");
    private static final Map<String, Set<String>> ALLOWED_MIME_TYPES = Map.of(
            "jpg", Set.of("image/jpeg", "image/jpg"),
            "png", Set.of("image/png"),
            "gif", Set.of("image/gif"),
            "webp", Set.of("image/webp")
    );

    private final SysFileInfoMapper fileInfoMapper;

    @Value("${file.upload-root:files}")
    private String uploadRoot;

    @Transactional(rollbackFor = Exception.class)
    public FileUploadResponseDTO uploadArticleCover(
            MultipartFile file,
            String businessType,
            String businessId,
            String businessField,
            Long uploadUserId) {
        validateBusinessInfo(businessType, businessId, businessField);
        String originalName = validateOriginalName(file.getOriginalFilename());
        if (file.isEmpty() || file.getSize() <= 0) {
            throw new BusinessException("上传文件不能为空");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException("文件大小不能超过5MB");
        }

        String declaredExtension = getExtension(originalName);
        if (!ALLOWED_EXTENSIONS.contains(declaredExtension)) {
            throw new BusinessException("仅支持JPG、JPEG、PNG、WebP和GIF图片");
        }

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException("读取上传文件失败");
        }

        String actualFormat = detectImageFormat(content);
        String normalizedExtension = "jpeg".equals(declaredExtension) ? "jpg" : declaredExtension;
        if (!actualFormat.equals(normalizedExtension)) {
            throw new BusinessException("文件扩展名与实际图片格式不一致");
        }
        validateContentType(file.getContentType(), actualFormat);
        validateDecodableImage(content, actualFormat);

        Path root = Path.of(uploadRoot).toAbsolutePath().normalize();
        Path articleDirectory = root.resolve("bussiness").resolve("article").normalize();
        if (!articleDirectory.startsWith(root)) {
            throw new BusinessException("上传路径不合法");
        }

        String storedName = UUID.randomUUID() + "." + actualFormat;
        Path target = articleDirectory.resolve(storedName).normalize();
        if (!target.startsWith(articleDirectory)) {
            throw new BusinessException("上传路径不合法");
        }

        try {
            Files.createDirectories(articleDirectory);
            Files.write(target, content, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new BusinessException("保存上传文件失败");
        }

        String filePath = "/files/bussiness/article/" + storedName;
        SysFileInfo fileInfo = SysFileInfo.builder()
                .originalName(originalName)
                .filePath(filePath)
                .fileSize(file.getSize())
                .fileType("IMG")
                .businessType("ARTICLE")
                .businessId(businessId)
                .businessField("cover")
                .uploadUserId(uploadUserId)
                .isTemp(0)
                .status(1)
                .createTime(LocalDateTime.now())
                .build();

        try {
            if (fileInfoMapper.insert(fileInfo) <= 0) {
                throw new BusinessException("保存文件信息失败");
            }
        } catch (RuntimeException e) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
                // 数据库写入失败时尽力回滚磁盘文件。
            }
            throw e;
        }

        FileUploadResponseDTO response = new FileUploadResponseDTO();
        response.setId(fileInfo.getId());
        response.setOriginalName(fileInfo.getOriginalName());
        response.setFilePath(fileInfo.getFilePath());
        response.setFileSize(fileInfo.getFileSize());
        response.setFileType(fileInfo.getFileType());
        response.setBusinessType(fileInfo.getBusinessType());
        response.setBusinessId(fileInfo.getBusinessId());
        response.setBusinessField(fileInfo.getBusinessField());
        return response;
    }

    private void validateBusinessInfo(String businessType, String businessId, String businessField) {
        if (!"ARTICLE".equals(businessType) || !"cover".equals(businessField)) {
            throw new BusinessException("当前仅支持文章封面上传");
        }
        try {
            UUID.fromString(businessId);
        } catch (Exception e) {
            throw new BusinessException("文件业务ID格式不正确");
        }
    }

    private String validateOriginalName(String originalName) {
        if (originalName == null || originalName.isBlank()
                || originalName.contains("..")
                || originalName.contains("/")
                || originalName.contains("\\")
                || originalName.indexOf('\0') >= 0) {
            throw new BusinessException("文件名不合法");
        }
        return originalName;
    }

    private String getExtension(String fileName) {
        int separator = fileName.lastIndexOf('.');
        if (separator <= 0 || separator == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(separator + 1).toLowerCase(Locale.ROOT);
    }

    private String detectImageFormat(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return "png";
        }
        if (bytes.length >= 6) {
            String header = new String(bytes, 0, 6, StandardCharsets.US_ASCII);
            if ("GIF87a".equals(header) || "GIF89a".equals(header)) {
                return "gif";
            }
        }
        if (bytes.length >= 16
                && "RIFF".equals(new String(bytes, 0, 4, StandardCharsets.US_ASCII))
                && "WEBP".equals(new String(bytes, 8, 4, StandardCharsets.US_ASCII))) {
            String chunkType = new String(bytes, 12, 4, StandardCharsets.US_ASCII);
            if ("VP8 ".equals(chunkType) || "VP8L".equals(chunkType) || "VP8X".equals(chunkType)) {
                return "webp";
            }
        }
        throw new BusinessException("文件内容不是受支持的图片格式");
    }

    private void validateContentType(String contentType, String format) {
        String normalized = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        Set<String> allowed = ALLOWED_MIME_TYPES.get(format);
        if (allowed == null || !allowed.contains(normalized)) {
            throw new BusinessException("文件Content-Type与图片格式不一致");
        }
    }

    private void validateDecodableImage(byte[] content, String format) {
        if ("webp".equals(format)) {
            return;
        }
        try {
            if (ImageIO.read(new ByteArrayInputStream(content)) == null) {
                throw new BusinessException("图片内容无法解析");
            }
        } catch (IOException e) {
            throw new BusinessException("图片内容无法解析");
        }
    }
}

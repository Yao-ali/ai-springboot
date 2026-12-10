package org.example.aispingboot.document;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.exception.BusinessException;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/knowledge/documents")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "knowledge.documents", name = "enabled", havingValue = "true")
class KnowledgeDocumentController {
    private final DocumentManagementService documents;
    private final KnowledgeAccessService access;

    @GetMapping
    Result<DocumentManagementService.Page> list(HttpServletRequest request,
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        access.requireAdmin(request);
        return Result.ok(documents.list(page, size));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Result<DocumentManagementService.Summary> upload(HttpServletRequest request,
            @RequestParam("file") List<MultipartFile> files, @RequestParam @Min(1) long categoryId) {
        var user = access.requireAdmin(request);
        return Result.ok(documents.upload(onlyFile(files), categoryId, user.getId()));
    }

    @PutMapping(path = "/{id}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Result<DocumentManagementService.Summary> replace(HttpServletRequest request, @PathVariable UUID id,
            @RequestParam("file") List<MultipartFile> files, @RequestParam @Min(1) long categoryId) {
        var user = access.requireAdmin(request);
        return Result.ok(documents.replace(id.toString(), onlyFile(files), categoryId, user.getId()));
    }

    @GetMapping("/{id}")
    Result<DocumentManagementService.Summary> detail(HttpServletRequest request, @PathVariable UUID id) {
        access.requireAdmin(request);
        return Result.ok(documents.detail(id.toString()));
    }

    @GetMapping("/{id}/blocks")
    Result<List<DocumentContent.Block>> blocks(HttpServletRequest request, @PathVariable UUID id,
            @RequestParam(required = false) DocumentContent.Kind kind,
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(30) int size) {
        access.requireAdmin(request);
        return Result.ok(documents.blocks(id.toString(), kind, page, size));
    }

    @GetMapping("/{id}/chunks")
    Result<List<DocumentCatalog.Chunk>> chunks(HttpServletRequest request, @PathVariable UUID id,
            @RequestParam(defaultValue = "1") @Min(1) @Max(100000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        access.requireAdmin(request);
        return Result.ok(documents.chunks(id.toString(), page, size));
    }

    @GetMapping("/{id}/original")
    ResponseEntity<Resource> original(HttpServletRequest request, @PathVariable UUID id) throws IOException {
        access.requireAdmin(request);
        return download(documents.original(id.toString()));
    }

    @GetMapping("/{id}/images/{image}")
    ResponseEntity<Resource> image(HttpServletRequest request, @PathVariable UUID id, @PathVariable UUID image) throws IOException {
        access.requireAdmin(request);
        return download(documents.image(id.toString(), image.toString()));
    }

    @PostMapping("/{id}/publish")
    Result<Void> publish(HttpServletRequest request, @PathVariable UUID id,
                         @RequestBody DocumentManagementService.Publication approval) {
        access.requireAdmin(request);
        documents.publish(id.toString(), approval);
        return Result.ok();
    }

    @PostMapping("/{id}/offline")
    Result<Void> offline(HttpServletRequest request, @PathVariable UUID id) {
        access.requireAdmin(request);
        documents.offline(id.toString());
        return Result.ok();
    }

    @PostMapping("/{id}/retry")
    Result<Void> retry(HttpServletRequest request, @PathVariable UUID id) {
        access.requireAdmin(request);
        documents.retry(id.toString());
        return Result.ok();
    }

    @PostMapping("/{id}/retry-ocr")
    Result<Void> retryOcr(HttpServletRequest request, @PathVariable UUID id) {
        access.requireAdmin(request);
        documents.retryOcr(id.toString());
        return Result.ok();
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(HttpServletRequest request, @PathVariable UUID id) {
        access.requireAdmin(request);
        documents.delete(id.toString());
        return Result.ok();
    }

    private MultipartFile onlyFile(List<MultipartFile> files) {
        if (files.size() != 1) throw new BusinessException("每次请求只允许上传一个文档");
        return files.get(0);
    }

    private ResponseEntity<Resource> download(DocumentManagementService.Download file) throws IOException {
        if (!Files.isRegularFile(file.path())) throw new BusinessException("文件不存在或已清理");
        ContentDisposition.Builder disposition = file.png() ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(Files.size(file.path()))
                .contentType(file.png() ? MediaType.IMAGE_PNG : MediaType.APPLICATION_OCTET_STREAM)
                .body(new FileSystemResource(file.path()));
    }
}

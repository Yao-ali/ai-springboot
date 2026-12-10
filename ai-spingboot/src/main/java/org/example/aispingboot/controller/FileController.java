package org.example.aispingboot.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.response.FileUploadResponseDTO;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.entity.User;
import org.example.aispingboot.service.FileService;
import org.example.aispingboot.service.KnowledgeAccessService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/file")
@RequiredArgsConstructor
public class FileController {
    private final FileService fileService;
    private final KnowledgeAccessService accessService;

    @PostMapping("/upload")
    public Result<FileUploadResponseDTO> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam("businessType") String businessType,
            @RequestParam("businessId") String businessId,
            @RequestParam("businessField") String businessField,
            HttpServletRequest request) {
        User admin = accessService.requireAdmin(request);
        return Result.ok(fileService.uploadArticleCover(
                file,
                businessType,
                businessId,
                businessField,
                admin.getId()
        ));
    }
}

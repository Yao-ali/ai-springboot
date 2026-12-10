package org.example.aispingboot.DTO.response;

import lombok.Data;

@Data
public class FileUploadResponseDTO {
    private Long id;
    private String originalName;
    private String filePath;
    private Long fileSize;
    private String fileType;
    private String businessType;
    private String businessId;
    private String businessField;
}

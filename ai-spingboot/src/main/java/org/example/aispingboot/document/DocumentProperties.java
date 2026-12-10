package org.example.aispingboot.document;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@Data
@Validated
@Component
@ConfigurationProperties("knowledge.documents")
public class DocumentProperties {
    private boolean enabled;
    private String storageRoot = "private-knowledge-documents";
    @NotNull
    private DataSize maxSize = DataSize.ofMegabytes(30);
    @DecimalMin("0.0") @DecimalMax("0.25")
    private double pdfTopFraction = 0.10;
    @DecimalMin("0.0") @DecimalMax("0.25")
    private double pdfBottomFraction = 0.10;
    @DecimalMin("0.5") @DecimalMax("1.0")
    private double pdfRepeatFraction = 0.60;
    @Min(1)
    private int maxPdfPages = 300;
    @Min(1)
    private int maxImages = 500;
    @Min(1)
    private long maxImagePixels = 20_000_000;
    private String ocrExecutable = "";
    private String ocrLanguages = "chi_sim+eng";
    private String ocrTessdataDir = "";
    @Min(1)
    private int ocrTimeoutSeconds = 45;
    @Min(1)
    private int ocrBudgetSeconds = 300;
    private String mathTypeConverter = "";
    private List<String> mathTypeConverterArguments = List.of();
    @Min(1)
    private int mathTypeTimeoutSeconds = 10;
}

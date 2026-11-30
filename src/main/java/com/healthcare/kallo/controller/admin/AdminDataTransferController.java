package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.dto.response.admin.CsvImportResult;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.CsvExportService;
import com.healthcare.kallo.service.admin.CsvImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin CSV Transfer", description = "Admin CSV export and atomic two-step import")
public class AdminDataTransferController {

  private final CsvExportService exportService;
  private final CsvImportService importService;

  public AdminDataTransferController(
      CsvExportService exportService, CsvImportService importService) {
    this.exportService = exportService;
    this.importService = importService;
  }

  @GetMapping("/exports/{type}")
  @Operation(summary = "Export foods, ingredients, or food-ingredients as UTF-8 BOM CSV")
  public ResponseEntity<byte[]> exportCsv(@PathVariable String type) {
    byte[] csv = exportService.exportCsv(type);
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8));
    headers.setContentDisposition(
        ContentDisposition.attachment().filename(type + ".csv").build());
    return ResponseEntity.ok().headers(headers).body(csv);
  }

  @PostMapping(value = "/imports/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "Dry-run or execute atomic CSV import")
  public ApiResponse<CsvImportResult> importCsv(
      @PathVariable String type,
      @RequestParam(defaultValue = "true") boolean dryRun,
      @RequestPart("file") MultipartFile file,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        importService.importCsv(
            CurrentUser.id(authentication), type, file, dryRun, httpRequest.getRemoteAddr()));
  }
}

package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.dto.request.admin.UpdateAiClassRequest;
import com.healthcare.kallo.dto.response.admin.AdminAiClassResponse;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminAiClassService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/ai-classes")
@Tag(name = "Admin AI Classes", description = "Admin AI food recognition class mapping")
public class AdminAiClassController {

  private final AdminAiClassService aiClassService;

  public AdminAiClassController(AdminAiClassService aiClassService) {
    this.aiClassService = aiClassService;
  }

  @GetMapping
  @Operation(summary = "List all AI food recognition classes and assigned foods")
  public ApiResponse<List<AdminAiClassResponse>> list() {
    return ApiResponse.success(aiClassService.listAll());
  }

  @PutMapping("/{classId}")
  @Operation(summary = "Update AI class label and/or assigned shared food")
  public ApiResponse<AdminAiClassResponse> update(
      @PathVariable Integer classId,
      @Valid @RequestBody UpdateAiClassRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        aiClassService.updateMapping(
            CurrentUser.id(authentication), classId, request, httpRequest.getRemoteAddr()));
  }
}

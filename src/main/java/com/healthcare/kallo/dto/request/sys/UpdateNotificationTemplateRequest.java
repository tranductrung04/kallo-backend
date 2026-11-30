package com.healthcare.kallo.dto.request.sys;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateNotificationTemplateRequest(
    @NotNull Integer version,
    @NotBlank @Size(max = 100) String name,
    @Size(max = 500) String description,
    @NotBlank @Size(max = 200) String titleVi,
    @NotBlank @Size(max = 1000) String bodyVi,
    @Size(max = 200) String titleEn,
    @Size(max = 1000) String bodyEn,
    @Size(max = 200) String pushTitleVi,
    @Size(max = 1000) String pushBodyVi,
    @Size(max = 200) String pushTitleEn,
    @Size(max = 1000) String pushBodyEn,
    @Size(max = 200) String deepLink,
    @NotNull Boolean active,
    @Size(max = 500) String reason) {}

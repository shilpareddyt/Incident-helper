package com.incidenthelper.auth.audit;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("audit")
public record AuditProperties(@NotBlank String baseUrl, @NotBlank String apiKey) {
}

package com.incidenthelper.monitor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** All paths are relative to root. They are strings because Spring reads a Path of ".." as a classpath resource. */
@Validated
@ConfigurationProperties("monitor")
public record MonitorProperties(
        @NotBlank String root,
        @NotBlank String reports,
        @DefaultValue("false") boolean scanExisting,
        @NotEmpty Set<String> levels,
        @DefaultValue List<String> ignore,
        @NotBlank String applicationPackage,
        @NotEmpty List<@Valid Service> services,
        @DefaultValue List<String> sharedCode,
        @Valid @NotNull Agent agent) {

    public Path rootPath() {
        return Path.of(root);
    }

    public record Service(@NotBlank String name, @NotBlank String log, @NotBlank String code) {
    }

    public record Agent(
            @NotBlank String baseUrl,
            String apiKey,
            @NotBlank String model,
            @NotBlank String effort,
            @Min(3000) int maxInputTokens,
            @Min(1000) int maxOutputTokens,
            @Min(4) int maxTurns,
            @Min(1) int maxAnalysesPerHour,
            @Min(0) int reservedForErrors,
            @NotNull Duration warnDelay,
            @NotNull Duration repeatAfter) {
    }
}

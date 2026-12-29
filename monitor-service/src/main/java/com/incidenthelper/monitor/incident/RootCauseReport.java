package com.incidenthelper.monitor.incident;

import java.util.List;

public record RootCauseReport(
        String title,
        String rootCause,
        String rootCauseService,
        Category category,
        Confidence confidence,
        String impact,
        List<String> evidence,
        String suggestedFix,
        String model,
        long inputTokens,
        long outputTokens) {

    public enum Category { CODE_BUG, CONFIGURATION, INFRASTRUCTURE, EXTERNAL_DEPENDENCY, DATA, EXPECTED_BEHAVIOR, UNKNOWN }

    public enum Confidence { HIGH, MEDIUM, LOW }
}

package com.incidenthelper.auth.audit;

import java.time.Instant;

/** Body of POST /api/v1/audit-logs in audit-service. */
public record AuditEvent(
        Type eventType,
        String username,
        String sourceService,
        String ipAddress,
        String userAgent,
        String failureReason,
        Instant eventTime) {

    public enum Type { AUTH_SUCCESS, AUTH_FAILURE }

    /** Used in log messages. Control characters are replaced so a caller cannot forge extra log lines. */
    @Override
    public String toString() {
        return "eventType=%s username=\"%s\" ip=%s reason=%s userAgent=\"%s\" eventTime=%s"
                .formatted(eventType, username, ipAddress, failureReason, userAgent, eventTime)
                .replaceAll("[\\p{Cntrl}\\x{85}\\x{2028}\\x{2029}]", "_");
    }
}

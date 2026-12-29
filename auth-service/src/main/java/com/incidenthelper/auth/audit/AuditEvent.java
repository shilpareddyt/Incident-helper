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
}

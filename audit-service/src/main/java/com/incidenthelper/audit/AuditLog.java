package com.incidenthelper.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One audit record. It has no setters because records are never changed. */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32)
    private AuditEventType eventType;

    private String username;

    @Column(name = "source_service", nullable = false, length = 64)
    private String sourceService;

    @Column(name = "ip_address", length = 64)
    private String ipAddress;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "event_time", nullable = false)
    private Instant eventTime;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected AuditLog() {
    }

    public AuditLog(AuditEventType eventType, String username, String sourceService, String ipAddress,
                    String userAgent, String failureReason, Instant eventTime) {
        this.eventType = eventType;
        this.username = username;
        this.sourceService = sourceService;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
        this.failureReason = failureReason;
        this.eventTime = eventTime;
    }

    public Long getId() {
        return id;
    }

    public AuditEventType getEventType() {
        return eventType;
    }

    public String getUsername() {
        return username;
    }

    public String getSourceService() {
        return sourceService;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getEventTime() {
        return eventTime;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

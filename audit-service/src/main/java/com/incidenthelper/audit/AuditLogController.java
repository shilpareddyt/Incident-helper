package com.incidenthelper.audit;

import jakarta.persistence.criteria.Predicate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditLogController {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "eventTime", "id");

    private final AuditLogRepository auditLogs;

    public AuditLogController(AuditLogRepository auditLogs) {
        this.auditLogs = auditLogs;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AuditLogResponse create(@Valid @RequestBody CreateAuditLogRequest request) {
        return AuditLogResponse.from(auditLogs.save(new AuditLog(
                request.eventType(), request.username(), request.sourceService(), request.ipAddress(),
                request.userAgent(), request.failureReason(), request.eventTime())));
    }

    /** Newest first. Use page and size to page through the results. */
    @GetMapping
    public PagedModel<AuditLogResponse> search(@RequestParam(required = false) String username,
                                               @RequestParam(required = false) AuditEventType eventType,
                                               Pageable pageable) {
        Specification<AuditLog> filter = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (username != null) {
                predicates.add(cb.equal(root.get("username"), username));
            }
            if (eventType != null) {
                predicates.add(cb.equal(root.get("eventType"), eventType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST);
        return new PagedModel<>(auditLogs.findAll(filter, newestFirst).map(AuditLogResponse::from));
    }

    public record CreateAuditLogRequest(
            @NotNull AuditEventType eventType,
            @Size(max = 255) String username,
            @NotBlank @Size(max = 64) String sourceService,
            @Size(max = 64) String ipAddress,
            @Size(max = 512) String userAgent,
            @Size(max = 255) String failureReason,
            @NotNull Instant eventTime) {
    }

    public record AuditLogResponse(Long id, AuditEventType eventType, String username, String sourceService,
                                   String ipAddress, String userAgent, String failureReason,
                                   Instant eventTime, Instant createdAt) {

        static AuditLogResponse from(AuditLog log) {
            return new AuditLogResponse(log.getId(), log.getEventType(), log.getUsername(), log.getSourceService(),
                    log.getIpAddress(), log.getUserAgent(), log.getFailureReason(),
                    log.getEventTime(), log.getCreatedAt());
        }
    }
}

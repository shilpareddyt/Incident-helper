package com.incidenthelper.auth.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Logs and audits every username and password check, from both the login endpoint and HTTP Basic. */
@Component
public class AuthenticationAuditListener {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationAuditListener.class);

    private final AuditClient auditClient;
    private final String serviceName;

    public AuthenticationAuditListener(AuditClient auditClient,
                                       @Value("${spring.application.name}") String serviceName) {
        this.auditClient = auditClient;
        this.serviceName = serviceName;
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        record(AuditEvent.Type.AUTH_SUCCESS, event.getAuthentication().getName(), null);
    }

    @EventListener
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        // For example BadCredentialsException or DisabledException
        String reason = event.getException().getClass().getSimpleName();
        record(AuditEvent.Type.AUTH_FAILURE, event.getAuthentication().getName(), reason);
    }

    private void record(AuditEvent.Type type, String username, String reason) {
        // Read the request here: it is not available on the background thread.
        HttpServletRequest request =
                RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                        ? attributes.getRequest() : null;
        AuditEvent event = new AuditEvent(
                type,
                truncate(username, 255),
                serviceName,
                request == null ? null : request.getRemoteAddr(),
                request == null ? null : truncate(request.getHeader(HttpHeaders.USER_AGENT), 512),
                reason,
                Instant.now());
        if (type == AuditEvent.Type.AUTH_SUCCESS) {
            log.info("Login succeeded: {}", event);
        } else {
            log.warn("Login failed: {}", event);
        }
        try {
            auditClient.send(event);
        } catch (TaskRejectedException e) {
            log.error("Audit queue is full, event not delivered: {}", event);
        }
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}

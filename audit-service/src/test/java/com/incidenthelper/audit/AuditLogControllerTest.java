package com.incidenthelper.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AuditLogController.class, properties = {"audit.api-key=test-key", "slow-request-threshold=200ms"})
@ExtendWith(OutputCaptureExtension.class)
class AuditLogControllerTest {

    private static final String EVENT = """
            {"eventType":"AUTH_FAILURE","username":"alice","sourceService":"auth-service",
             "failureReason":"BadCredentialsException","eventTime":"2026-01-01T10:00:00Z"}
            """;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AuditLogRepository auditLogs;

    @Test
    void storesEvent() throws Exception {
        when(auditLogs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        mvc.perform(post("/api/v1/audit-logs").header(ApiKeyFilter.HEADER, "test-key")
                        .contentType(MediaType.APPLICATION_JSON).content(EVENT))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventType").value("AUTH_FAILURE"))
                .andExpect(jsonPath("$.eventTime").value("2026-01-01T10:00:00Z"));
    }

    @Test
    void logsSlowRequestsWithoutTheQuery(CapturedOutput output) throws Exception {
        when(auditLogs.save(any())).thenAnswer(invocation -> {
            Thread.sleep(250);
            return invocation.getArgument(0);
        });

        mvc.perform(get("/api/v1/audit-logs?username=fast"));
        mvc.perform(post("/api/v1/audit-logs?q=private").header(ApiKeyFilter.HEADER, "test-key")
                        .contentType(MediaType.APPLICATION_JSON).content(EVENT))
                .andExpect(status().isCreated());

        assertThat(output).containsOnlyOnce("Slow request: ")
                .contains("Slow request: POST /api/v1/audit-logs took ").doesNotContain("private");
    }

    @Test
    void rejectsIncompleteEvent() throws Exception {
        mvc.perform(post("/api/v1/audit-logs").header(ApiKeyFilter.HEADER, "test-key")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"alice\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsMissingOrWrongKey() throws Exception {
        mvc.perform(get("/api/v1/audit-logs")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/audit-logs").header(ApiKeyFilter.HEADER, "wrong")
                        .contentType(MediaType.APPLICATION_JSON).content(EVENT))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(auditLogs);
    }
}

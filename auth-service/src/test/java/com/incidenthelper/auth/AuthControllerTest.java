package com.incidenthelper.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenthelper.auth.audit.AuditClient;
import com.incidenthelper.auth.audit.AuditEvent;
import com.incidenthelper.auth.audit.AuthenticationAuditListener;
import com.incidenthelper.auth.config.SecurityConfig;
import com.incidenthelper.auth.user.AppUser;
import com.incidenthelper.auth.user.AppUserRepository;
import com.incidenthelper.auth.user.UserService;
import com.incidenthelper.auth.web.AuthController;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, UserService.class, AuthenticationAuditListener.class})
@ExtendWith(OutputCaptureExtension.class)
class AuthControllerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @MockitoBean
    AppUserRepository users;

    @MockitoBean
    AuditClient auditClient;

    @BeforeEach
    void alice() {
        when(users.findByUsername("alice"))
                .thenReturn(Optional.of(new AppUser("alice", passwordEncoder.encode("correct-horse"))));
    }

    @Test
    void loginSucceedsAndIsAuditedOnce() throws Exception {
        login("Alice", "correct-horse")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"));

        AuditEvent event = auditedEvent();
        assertThat(event.eventType()).isEqualTo(AuditEvent.Type.AUTH_SUCCESS);
        assertThat(event.username()).isEqualTo("alice");
        assertThat(event.ipAddress()).isNotBlank();
    }

    @Test
    void wrongPasswordIsRejectedAndAuditedOnce() throws Exception {
        login("alice", "wrong").andExpect(status().isUnauthorized());

        AuditEvent event = auditedEvent();
        assertThat(event.eventType()).isEqualTo(AuditEvent.Type.AUTH_FAILURE);
        assertThat(event.failureReason()).isEqualTo("BadCredentialsException");
    }

    @Test
    void unknownUserIsRejectedAndAudited() throws Exception {
        login("nobody", "whatever").andExpect(status().isUnauthorized());

        assertThat(auditedEvent().username()).isEqualTo("nobody");
    }

    @Test
    void everyAttemptIsLoggedWithoutThePassword(CapturedOutput output) throws Exception {
        login("alice", "correct-horse");
        login("alice", "wrong-secret");

        assertThat(output)
                .containsOnlyOnce("Login succeeded: eventType=AUTH_SUCCESS username=\"alice\"")
                .containsOnlyOnce("Login failed: eventType=AUTH_FAILURE username=\"alice\"")
                .contains("reason=BadCredentialsException")
                .doesNotContain("correct-horse", "wrong-secret");
    }

    @Test
    void usernameCannotForgeLogLines(CapturedOutput output) throws Exception {
        login("x\\r\\nLogin succeeded: admin", "wrong"); // JSON escapes for CR and LF

        assertThat(output).contains("username=\"x__Login succeeded: admin\"");
    }

    @Test
    void databaseOutageIsNotReportedAsBadCredentials() throws Exception {
        when(users.findByUsername("alice")).thenThrow(new DataAccessResourceFailureException("down"));

        login("alice", "correct-horse").andExpect(status().isServiceUnavailable());
    }

    @Test
    void httpBasicIsAuditedOnce() throws Exception {
        mvc.perform(get("/api/v1/auth/me").with(httpBasic("alice", "correct-horse"))).andExpect(status().isOk());

        assertThat(auditedEvent().eventType()).isEqualTo(AuditEvent.Type.AUTH_SUCCESS);
    }

    @Test
    void missingCredentialsAreRejectedWithoutAudit() throws Exception {
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());

        verify(auditClient, never()).send(any());
    }

    @Test
    void registerRejectsTakenUsernameAndBadInput() throws Exception {
        when(users.existsByUsername("alice")).thenReturn(true);

        send("/api/v1/auth/register", "Alice", "long-enough").andExpect(status().isConflict());
        send("/api/v1/auth/register", "bob", "short").andExpect(status().isBadRequest());
        send("/api/v1/auth/register", "bob", "é".repeat(40)).andExpect(status().isBadRequest());
    }

    private AuditEvent auditedEvent() {
        ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditClient).send(captor.capture());
        return captor.getValue();
    }

    private ResultActions login(String username, String password) throws Exception {
        return send("/api/v1/auth/login", username, password);
    }

    private ResultActions send(String path, String username, String password) throws Exception {
        return mvc.perform(post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)));
    }
}

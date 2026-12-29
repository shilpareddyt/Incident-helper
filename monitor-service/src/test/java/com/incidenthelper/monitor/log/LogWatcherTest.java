package com.incidenthelper.monitor.log;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.incident.IncidentService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogWatcherTest {

    @TempDir
    Path root;

    @Test
    void reportsErrorsAndWarningsButNotInfoOrIgnoredMessages() throws IOException {
        Files.writeString(root.resolve("x.log"), line("INFO", "Login succeeded") + line("WARN", "Login failed")
                + line("WARN", "HHH100123: hint") + line("ERROR", "boom"));
        IncidentService incidents = mock(IncidentService.class);
        LogWatcher watcher = new LogWatcher(new MonitorProperties(root.toString(), "reports", true,
                Set.of("ERROR", "WARN"), List.of("HHH100123"), "com.app",
                List.of(new MonitorProperties.Service("shop", "x.log", "shop")), List.of(),
                new MonitorProperties.Agent("http://x", "", "m", "high", 5000, 2500, 5, 5, 1, Duration.ZERO,
                        Duration.ofHours(1))), incidents);

        watcher.poll();
        watcher.poll();

        verify(incidents).report(eq("shop"), argThat(e -> e.message().equals("Login failed")), any());
        verify(incidents).report(eq("shop"), argThat(e -> e.message().equals("boom")), any());
        verifyNoMoreInteractions(incidents);
    }

    private static String line(String level, String message) {
        return "2026-01-01T10:00:01.000Z " + level + " 1 --- [shop] [main] c.S : " + message + "\n";
    }
}

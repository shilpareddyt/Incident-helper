package com.incidenthelper.monitor.incident;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.log.LogEntry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IncidentServiceTest {

    private static final RootCauseReport REPORT = new RootCauseReport("Cause", "Why", "stock", RootCauseReport.Category.CODE_BUG,
            RootCauseReport.Confidence.HIGH, "Impact", List.of("A.java:1"), "Fix", "model", 1, 1);

    @TempDir
    Path root;
    IncidentService service;
    Duration warnDelay = Duration.ZERO;

    @AfterEach
    void stop() {
        if (service != null) {
            service.stop();
        }
    }

    @Test
    void repeatsAreCountedNotAnalyzedAgain() throws Exception {
        AtomicInteger analyses = new AtomicInteger();
        service = service(10, incident -> {
            analyses.incrementAndGet();
            return REPORT;
        });
        service.report("shop", error("Order 1 failed"), List.of());
        service.report("shop", error("Order 2 failed"), List.of());
        await(Incident.Status.ANALYZED);

        assertThat(service.all()).singleElement().satisfies(i -> assertThat(i.occurrences()).isEqualTo(2));
        assertThat(analyses).hasValue(1);
        assertThat(reportFile()).content().contains("# Cause", "| Logged by | shop |", "| Root cause in | stock |", "Order 1 failed", "- A.java:1");
    }

    @Test
    void failuresCanBeRetriedWithinTheHourlyLimit() throws Exception {
        AtomicInteger analyses = new AtomicInteger();
        service = service(2, incident -> {
            if (analyses.incrementAndGet() == 1) {
                throw new IllegalStateException("no key");
            }
            return REPORT;
        });
        service.report("shop", error("a"), List.of());
        String id = service.all().getFirst().id();
        await(Incident.Status.FAILED);
        assertThat(service.all().getFirst().problem()).contains("no key");

        service.analyzeAgain(id);
        await(Incident.Status.ANALYZED);
        service.report("shop", error("b"), List.of());

        assertThat(service.all().getFirst().status()).isEqualTo(Incident.Status.SKIPPED);
        assertThat(analyses).hasValue(2);
    }

    @Test
    void anErrorSoonAfterAWarningLeadsTheSameIncident() throws Exception {
        warnDelay = Duration.ofMillis(300);
        AtomicInteger analyses = new AtomicInteger();
        service = service(5, incident -> {
            analyses.incrementAndGet();
            assertThat(incident.error().isError()).isTrue();
            return REPORT;
        });
        service.report("shop", entry("WARN", "HikariPool-1 - Failed to validate connection X"), List.of());
        service.report("shop", entry("WARN", "HikariPool-1 - Pool is empty"), List.of());
        service.report("shop", entry("ERROR", "Login failed (ORA-12541: no listener)"), List.of());
        await(Incident.Status.ANALYZED);

        assertThat(service.all()).singleElement().satisfies(i -> assertThat(i.occurrences()).isEqualTo(3));
        assertThat(analyses).hasValue(1);
    }

    @Test
    void anErrorAfterTheWarningWasAnalyzedIsAnalyzedToo() throws Exception {
        AtomicInteger analyses = new AtomicInteger();
        service = service(5, incident -> {
            analyses.incrementAndGet();
            return REPORT;
        });
        service.report("shop", entry("WARN", "HikariPool-1 - Pool is empty"), List.of());
        await(Incident.Status.ANALYZED);
        service.report("shop", error("Login failed (ORA-12541: no listener)"), List.of());
        await(Incident.Status.ANALYZED);

        assertThat(service.all()).hasSize(1);
        assertThat(analyses).hasValue(2);
    }

    @Test
    void aTimeoutWaitsForTheSlowServiceToLog() throws Exception {
        warnDelay = Duration.ofMillis(400);
        AtomicInteger analyses = new AtomicInteger();
        service = service(5, incident -> {
            analyses.incrementAndGet();
            return REPORT;
        });
        for (String user : List.of("a", "b")) {
            service.report("shop", LogEntry.parse(List.of("2026-01-01T10:00:01.000Z ERROR 1 --- [shop] [main] c.S : Not sent for " + user,
                    "java.net.http.HttpTimeoutException: request timed out")).getFirst(), List.of());
        }
        Thread.sleep(100);
        assertThat(analyses).hasValue(0);
        await(Incident.Status.ANALYZED);
        assertThat(service.all()).singleElement().satisfies(i -> assertThat(i.occurrences()).isEqualTo(2));
    }

    @Test
    void warningsLeaveRoomForErrors() throws Exception {
        service = service(2, incident -> REPORT); // one of the two is reserved
        service.report("shop", entry("WARN", "a"), List.of());
        service.report("shop", entry("WARN", "b"), List.of());
        assertThat(service.all().getFirst().status()).isEqualTo(Incident.Status.SKIPPED);

        service.report("shop", error("c"), List.of());
        await(Incident.Status.ANALYZED);
    }

    private IncidentService service(int perHour, RootCauseAnalyzer analyzer) {
        MonitorProperties properties = new MonitorProperties(root.toString(), "reports", false, Set.of("ERROR", "WARN"), List.of(), "com.app",
                List.of(new MonitorProperties.Service("shop", "x.log", "shop")), List.of(),
                new MonitorProperties.Agent("http://x", "", "m", "high", 5000, 2500, 5, perHour, 1, warnDelay, Duration.ofHours(1)));
        return new IncidentService(analyzer, new ReportWriter(properties), properties);
    }

    private Path reportFile() throws IOException, InterruptedException {
        for (int i = 0; i < 100; i++) { // written just after the status changes
            if (Files.isDirectory(root.resolve("reports"))) {
                try (Stream<Path> files = Files.list(root.resolve("reports"))) {
                    var file = files.filter(f -> f.toFile().length() > 0).findFirst();
                    if (file.isPresent()) {
                        return file.get();
                    }
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("No report file");
    }

    private void await(Incident.Status status) throws InterruptedException {
        for (int i = 0; i < 100 && service.all().getFirst().status() != status; i++) {
            Thread.sleep(50);
        }
        assertThat(service.all().getFirst().status()).isEqualTo(status);
    }

    private static LogEntry error(String message) {
        return entry("ERROR", message);
    }

    private static LogEntry entry(String level, String message) {
        return LogEntry.parse(List.of("2026-01-01T10:00:01.000Z " + level + " 1 --- [shop] [main] c.S : " + message)).getFirst();
    }
}

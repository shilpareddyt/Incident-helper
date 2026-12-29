package com.incidenthelper.monitor.incident;

import static org.assertj.core.api.Assertions.assertThat;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.log.LogEntry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IncidentServiceTest {

    private static final RootCauseReport REPORT = new RootCauseReport("Cause", "Why", RootCauseReport.Category.CODE_BUG,
            RootCauseReport.Confidence.HIGH, "Impact", List.of("A.java:1"), "Fix", "grok", 1, 1);

    @TempDir
    Path root;
    IncidentService service;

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
        assertThat(reportFile()).content().contains("# Cause", "Order 1 failed", "- A.java:1");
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

    private IncidentService service(int perHour, RootCauseAnalyzer analyzer) {
        MonitorProperties properties = new MonitorProperties(root.toString(), "reports", false, "com.app",
                List.of(new MonitorProperties.Service("shop", "x.log", "shop")), List.of(),
                new MonitorProperties.Agent("http://x", "", "m", "high", 5, perHour, Duration.ofHours(1)));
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
        return LogEntry.parse(List.of("2026-01-01T10:00:01.000Z ERROR 1 --- [shop] [main] c.S : " + message)).getFirst();
    }
}

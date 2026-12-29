package com.incidenthelper.monitor.incident;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.log.LogEntry;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Groups repeated errors into incidents and has each one analyzed, one at a time, in the background. */
@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);
    private static final int MAX_INCIDENTS = 500;

    private final RootCauseAnalyzer analyzer;
    private final ReportWriter reportWriter;
    private final MonitorProperties.Agent limits;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();

    // Guarded by this
    private final Map<String, Incident> incidents = new LinkedHashMap<>();
    private final Map<String, Open> openByFingerprint = new HashMap<>();
    private final Deque<Instant> analysisStarts = new ArrayDeque<>();
    private final Set<String> waiting = new HashSet<>(); // incidents whose analysis has not begun

    public IncidentService(RootCauseAnalyzer analyzer, ReportWriter reportWriter, MonitorProperties properties) {
        this.analyzer = analyzer;
        this.reportWriter = reportWriter;
        this.limits = properties.agent();
    }

    public synchronized void report(String service, LogEntry error, List<LogEntry> context) {
        String key = service + "|" + error.fingerprint();
        Open open = openByFingerprint.get(key);
        if (open != null && open.since.plus(limits.repeatAfter()).isAfter(Instant.now())
                && incidents.containsKey(open.incidentId)) {
            repeat(incidents.get(open.incidentId), error, context);
            return;
        }
        String id = UUID.randomUUID().toString().substring(0, 8);
        incidents.put(id, new Incident(id, service, Incident.Status.ANALYZING, 1,
                error.timestamp(), error.timestamp(), error, context, null, null));
        openByFingerprint.put(key, new Open(id, Instant.now()));
        if (incidents.size() > MAX_INCIDENTS) {
            incidents.remove(incidents.keySet().iterator().next());
        }
        log.info("Incident {} in {}: {}", id, service, error.message());
        start(id);
    }

    private void repeat(Incident known, LogEntry again, List<LogEntry> context) {
        Incident incident = known.repeated(again);
        boolean notBegun = waiting.contains(known.id());
        boolean escalated = again.isError() && !known.error().isError()
                && (notBegun || known.status() != Incident.Status.ANALYZING);
        incidents.put(known.id(), escalated ? incident.ledBy(again, context) : incident);
        if (escalated && !notBegun) {
            log.info("Incident {} now also has an ERROR: {}", known.id(), again.message());
            start(known.id());
        }
    }

    /** Newest first. */
    public synchronized List<Incident> all() {
        return new ArrayList<>(incidents.values()).reversed();
    }

    public synchronized Optional<Incident> find(String id) {
        return Optional.ofNullable(incidents.get(id));
    }

    /** Analyzes an incident again, unless that is already in progress. */
    public synchronized Optional<Incident> analyzeAgain(String id) {
        Incident incident = incidents.get(id);
        if (incident != null && incident.status() != Incident.Status.ANALYZING) {
            start(id);
        }
        return find(id);
    }

    private void start(String id) {
        Instant hourAgo = Instant.now().minus(Duration.ofHours(1));
        while (!analysisStarts.isEmpty() && analysisStarts.getFirst().isBefore(hourAgo)) {
            analysisStarts.removeFirst();
        }
        LogEntry entry = incidents.get(id).error();
        boolean error = entry.isError();
        // A slow service logs its slow request only once that ends, which is after the caller has timed out.
        boolean wait = !error || entry.isTimeout();
        int limit = limits.maxAnalysesPerHour() - (error ? 0 : limits.reservedForErrors());
        if (analysisStarts.size() >= limit) {
            log.warn("Incident {} not analyzed: limit of {} per hour reached", id, limit);
            update(id, Incident.Status.SKIPPED, null, "Hourly analysis limit reached");
            return;
        }
        analysisStarts.addLast(Instant.now());
        update(id, Incident.Status.ANALYZING, null, null);
        waiting.add(id);
        executor.schedule(() -> analyze(id), wait ? limits.warnDelay().toMillis() : 0, TimeUnit.MILLISECONDS);
    }

    private void analyze(String id) {
        Incident incident = begin(id);
        if (incident == null) {
            return;
        }
        try {
            RootCauseReport report = analyzer.analyze(incident);
            Incident done = update(id, Incident.Status.ANALYZED, report, null);
            log.info("Incident {} analyzed: {} (root cause in {}, {}, {} confidence)", id, report.title(), report.rootCauseService(), report.category(), report.confidence());
            if (done != null) {
                log.info("Report written to {}", reportWriter.write(done));
            }
        } catch (Exception e) {
            log.error("Incident {} could not be analyzed or saved", id, e);
            update(id, Incident.Status.FAILED, find(id).map(Incident::report).orElse(null), e.toString());
        }
    }

    private synchronized Incident begin(String id) {
        waiting.remove(id);
        return incidents.get(id);
    }

    private synchronized Incident update(String id, Incident.Status status, RootCauseReport report, String problem) {
        return incidents.computeIfPresent(id, (key, incident) -> incident.with(status, report, problem));
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }

    private record Open(String incidentId, Instant since) {
    }
}

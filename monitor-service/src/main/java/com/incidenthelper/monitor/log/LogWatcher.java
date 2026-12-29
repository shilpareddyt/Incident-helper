package com.incidenthelper.monitor.log;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.incident.IncidentService;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Follows the log of every configured service and reports each ERROR and WARN entry with the entries before it. */
@Component
public class LogWatcher {

    private static final Logger log = LoggerFactory.getLogger(LogWatcher.class);
    private static final int CONTEXT_ENTRIES = 30;

    private final List<Watched> watched = new ArrayList<>();
    private final IncidentService incidents;
    private final Set<String> levels;
    private final List<String> ignore;

    public LogWatcher(MonitorProperties properties, IncidentService incidents) throws IOException {
        this.incidents = incidents;
        this.levels = properties.levels();
        this.ignore = properties.ignore();
        for (MonitorProperties.Service service : properties.services()) {
            var file = properties.rootPath().resolve(service.log());
            watched.add(new Watched(service.name(), new LogTailer(file, properties.scanExisting()), new ArrayDeque<>()));
            log.info("Watching {} at {}", service.name(), file.toAbsolutePath().normalize());
        }
        log.info(properties.scanExisting()
                ? "Analyzing " + levels + " entries already in the logs, then new ones"
                : "Waiting for new " + levels + " entries. To include those already in the logs, start with MONITOR_SCAN_EXISTING=true");
        String apiKey = properties.agent().apiKey();
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("GROQ_API_KEY is not set: incidents will be recorded but not analyzed");
        }
    }

    @Scheduled(fixedDelayString = "${monitor.poll-interval}")
    public void poll() {
        for (Watched w : watched) {
            try {
                for (LogEntry entry : w.tailer.poll()) {
                    if (levels.contains(entry.level()) && ignore.stream().noneMatch(entry.message()::contains)) {
                        incidents.report(w.service, entry, List.copyOf(w.recent));
                    }
                    w.recent.addLast(entry);
                    if (w.recent.size() > CONTEXT_ENTRIES) {
                        w.recent.removeFirst();
                    }
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Could not read the log of {}, trying again: {}", w.service, e.toString());
            }
        }
    }

    private record Watched(String service, LogTailer tailer, Deque<LogEntry> recent) {
    }
}

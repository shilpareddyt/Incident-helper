package com.incidenthelper.monitor.incident;

import com.incidenthelper.monitor.log.LogEntry;
import java.util.List;

/** Immutable snapshot; IncidentService replaces it when something changes. */
public record Incident(
        String id,
        String service,
        Status status,
        int occurrences,
        String firstSeen,
        String lastSeen,
        LogEntry error,
        List<LogEntry> context,
        RootCauseReport report,
        String problem) {

    /** SKIPPED: the hourly limit was reached. FAILED: see problem. Both can be analyzed again on request. */
    public enum Status { ANALYZING, ANALYZED, FAILED, SKIPPED }

    Incident repeated(LogEntry again) {
        return new Incident(id, service, status, occurrences + 1, firstSeen, again.timestamp(), error, context, report, problem);
    }

    /** The ERROR behind a WARN says more, so it takes over as the main entry. */
    Incident ledBy(LogEntry newError, List<LogEntry> newContext) {
        return new Incident(id, service, status, occurrences, firstSeen, lastSeen, newError, newContext, report, problem);
    }

    Incident with(Status newStatus, RootCauseReport newReport, String newProblem) {
        return new Incident(id, service, newStatus, occurrences, firstSeen, lastSeen, error, context, newReport, newProblem);
    }
}

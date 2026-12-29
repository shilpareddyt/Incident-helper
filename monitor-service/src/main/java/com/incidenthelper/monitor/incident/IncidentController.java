package com.incidenthelper.monitor.incident;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentService incidents;

    public IncidentController(IncidentService incidents) {
        this.incidents = incidents;
    }

    @GetMapping
    public List<Summary> list() {
        return incidents.all().stream().map(Summary::from).toList();
    }

    @GetMapping("/{id}")
    public Incident get(@PathVariable String id) {
        return incidents.find(id).orElseThrow(IncidentController::notFound);
    }

    /** Runs the analysis again. Counts toward the hourly limit. */
    @PostMapping("/{id}/analyze")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Summary analyze(@PathVariable String id) {
        return incidents.analyzeAgain(id).map(Summary::from).orElseThrow(IncidentController::notFound);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such incident");
    }

    public record Summary(String id, String service, Incident.Status status, int occurrences, String firstSeen,
                          String lastSeen, String error, String rootCause, String rootCauseService,
                          String problem) {

        static Summary from(Incident i) {
            return new Summary(i.id(), i.service(), i.status(), i.occurrences(), i.firstSeen(), i.lastSeen(),
                    i.error().message(), i.report() == null ? null : i.report().title(),
                    i.report() == null ? null : i.report().rootCauseService(), i.problem());
        }
    }
}

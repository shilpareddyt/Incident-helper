package com.incidenthelper.monitor.incident;

import com.incidenthelper.monitor.MonitorProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Saves each finished report as a Markdown file. */
@Component
public class ReportWriter {

    private final MonitorProperties properties;

    public ReportWriter(MonitorProperties properties) {
        this.properties = properties;
    }

    public Path write(Incident incident) throws IOException {
        RootCauseReport r = incident.report();
        String markdown = """
                # %s

                | | |
                |---|---|
                | Logged by | %s |
                | Root cause in | %s |
                | First seen | %s |
                | Occurrences so far | %d |
                | Category | %s |
                | Confidence | %s |

                ## Root cause

                %s

                ## Impact

                %s

                ## Evidence

                %s

                ## Suggested fix

                %s

                ## Log entry

                ```
                %s
                ```

                Written by an AI agent (%s, %d input and %d output tokens). Check it before acting on it.
                """.formatted(r.title(), incident.service(), r.rootCauseService(), incident.firstSeen(), incident.occurrences(),
                r.category(), r.confidence(), r.rootCause(), r.impact(),
                r.evidence().stream().map(e -> "- " + e).collect(Collectors.joining("\n")),
                r.suggestedFix(), incident.error().condensed(properties.applicationPackage()),
                r.model(), r.inputTokens(), r.outputTokens());

        Path folder = properties.rootPath().resolve(properties.reports());
        Files.createDirectories(folder);
        String day = incident.firstSeen().substring(0, 10);
        Path file = folder.resolve(day + "-" + incident.service() + "-" + incident.id() + ".md");
        return Files.writeString(file, markdown).toAbsolutePath().normalize();
    }
}

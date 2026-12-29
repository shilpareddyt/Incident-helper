package com.incidenthelper.monitor.log;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One log record: its first line plus any stack trace below it. */
public record LogEntry(String timestamp, String level, String logger, String message, String text) {

    /** Spring Boot's default file format. */
    private static final Pattern HEADER = Pattern.compile(
            "^(\\d{4}-\\d\\d-\\d\\dT\\S+)\\s+(TRACE|DEBUG|INFO|WARN|ERROR)\\s+\\d+ --- (?:\\[[^\\]]*\\] ?)*(\\S+)\\s*: (.*)$");
    private static final Pattern EXCEPTION = Pattern.compile("^(?:Caused by: )?((?:[\\w$]+\\.)+[\\w$]+)(?::|$)");

    /** A lost or exhausted database connection. One outage writes many different entries like these. */
    private static final Pattern DATABASE_CONNECTION = Pattern.compile(
            "(?:ORA-|ErrorCode: )(?:17002|17008|17410|17800|12[15]\\d\\d|0?1033|0?1034|0?1089|0?3113|0?3114)\\b"
                    + "|HikariPool-\\d+ - (?:Connection is not available|Pool is empty|Failed to validate connection)");

    private static final Pattern TIMEOUT = Pattern.compile("\\b\\w*Timeout\\w*Exception\\b");

    public static boolean isHeader(String line) {
        return HEADER.matcher(line).matches();
    }

    /** Groups lines into entries. Lines before the first header are ignored. */
    public static List<LogEntry> parse(List<String> lines) {
        List<LogEntry> entries = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String line : lines) {
            if (isHeader(line)) {
                of(current).ifPresent(entries::add);
                current.clear();
            }
            current.add(line);
        }
        of(current).ifPresent(entries::add);
        return entries;
    }

    private static Optional<LogEntry> of(List<String> lines) {
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        Matcher m = HEADER.matcher(lines.getFirst());
        return m.matches()
                ? Optional.of(new LogEntry(m.group(1), m.group(2), m.group(3), m.group(4), String.join("\n", lines).strip()))
                : Optional.empty();
    }

    /**
     * Identifies repeats of the same problem: ids and numbers are ignored, the deepest exception type counts.
     * All entries about the database connection count as one problem, as do all timeouts of one class.
     */
    public String fingerprint() {
        if (DATABASE_CONNECTION.matcher(text).find()) {
            return "database connection";
        }
        if (isTimeout()) {
            return logger + "|timeout"; // the message often holds request data
        }
        String cause = "";
        for (String line : text.lines().skip(1).toList()) {
            Matcher m = EXCEPTION.matcher(line);
            if (m.find()) {
                cause = m.group(1);
            }
        }
        String normalized = message
                .replaceAll("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}", "#")
                .replaceAll("@[0-9a-f]+", "@#")
                .replaceAll("\"[^\"]*\"", "\"#\"")
                .replaceAll("\\d+", "#");
        return logger + "|" + normalized + "|" + cause;
    }

    public boolean isError() {
        return level.equals("ERROR");
    }

    /** Something this service called did not answer in time. The cause is usually in what it called. */
    public boolean isTimeout() {
        return TIMEOUT.matcher(text).find();
    }

    /** The entry with long runs of library stack frames shortened. Exceptions and application frames all stay. */
    public String condensed(String applicationPackage) {
        StringBuilder out = new StringBuilder();
        int run = 0;
        int omitted = 0;
        for (String line : text.lines().toList()) {
            boolean libraryFrame = line.startsWith("\tat ") && !line.contains(applicationPackage + ".");
            run = libraryFrame ? run + 1 : 0;
            if (run > 1) {
                omitted++;
                continue;
            }
            if (omitted > 0) {
                out.append("\t... ").append(omitted).append(" library frames omitted\n");
                omitted = 0;
            }
            out.append(line.startsWith("\tat ") ? line.replaceFirst(" ~?\\[[^\\]]*]$", "") : line).append('\n'); // without the jar name
        }
        if (omitted > 0) {
            out.append("\t... ").append(omitted).append(" library frames omitted\n");
        }
        return out.toString().stripTrailing();
    }
}

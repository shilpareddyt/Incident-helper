package com.incidenthelper.monitor.agent;

import com.incidenthelper.monitor.MonitorProperties;
import com.incidenthelper.monitor.log.LogEntry;
import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * What the agent can do: read code and logs, nothing else. Only the configured folders are readable,
 * and secrets are masked in every result.
 */
@Component
public class InvestigationTools {

    private static final int MAX_FILES = 300;
    private static final int MAX_MATCHES = 80;
    private static final int MAX_LINES = 400;
    private static final int MAX_LOG_ENTRIES = 40;
    private static final int MAX_LINE_LENGTH = 1000;
    private static final long MAX_FILE_SIZE = 1024 * 1024;
    private static final Duration NEARBY = Duration.ofMinutes(2);
    private static final Set<String> HIDDEN_FOLDERS = Set.of(".git", ".idea", ".mvn", "target", "build", "node_modules");
    private static final Pattern HIDDEN_FILES =
            Pattern.compile("(?i)\\.env.*|.*\\.(pem|key|jks|p12|pfx|keystore|jar|class|zip)|id_[a-z0-9]+|mvnw(\\.cmd)?");

    // Tool inputs. The model sees the matching definitions in agent-tools.json.

    public record ListFiles(String path) {
    }

    public record SearchCode(String text, String path) {
    }

    public record ReadFile(String path, int startLine, int endLine) {
    }

    public record SearchLogs(String service, String text) {
    }

    private final MonitorProperties properties;
    private final Path root;
    private final List<Path> readable;

    public InvestigationTools(MonitorProperties properties) throws IOException {
        this.properties = properties;
        this.root = properties.rootPath().toRealPath();
        List<Path> folders = new ArrayList<>();
        Stream.concat(properties.services().stream().map(MonitorProperties.Service::code), properties.sharedCode().stream())
                .map(root::resolve)
                .filter(Files::isDirectory)
                .forEach(folders::add);
        this.readable = new ArrayList<>();
        for (Path folder : folders) {
            readable.add(folder.toRealPath());
        }
    }

    String listFiles(ListFiles input) throws IOException {
        List<Path> files = files(resolve(input.path()));
        String list = files.stream().limit(MAX_FILES).map(this::relative).collect(Collectors.joining("\n"));
        return files.isEmpty() ? "No files" : list + more(files.size(), MAX_FILES, "files; list a subfolder");
    }

    String searchCode(SearchCode input) throws IOException {
        String wanted = required(input.text());
        List<String> matches = new ArrayList<>();
        for (Path file : files(resolve(input.path()))) {
            int number = 0;
            for (String line : lines(file)) {
                number++;
                if (line.toLowerCase(Locale.ROOT).contains(wanted)) {
                    matches.add(relative(file) + ":" + number + ": " + shorten(line.strip()));
                }
            }
        }
        String list = matches.stream().limit(MAX_MATCHES).collect(Collectors.joining("\n"));
        return matches.isEmpty() ? "No matches" : list + more(matches.size(), MAX_MATCHES, "matches; search for something more specific");
    }

    String readFile(ReadFile input) throws IOException {
        Path file = resolve(input.path());
        if (!Files.isRegularFile(file) || hidden(file)) {
            throw new IllegalArgumentException("Not a readable file: " + input.path());
        }
        List<String> lines = lines(file);
        int from = Math.max(1, input.startLine());
        int to = Math.min(lines.size(), Math.min(Math.max(from, input.endLine()), from + MAX_LINES - 1));
        StringBuilder out = new StringBuilder(relative(file) + ", " + lines.size() + " lines\n");
        for (int i = from; i <= to; i++) {
            out.append(i).append('\t').append(shorten(lines.get(i - 1))).append('\n');
        }
        return out.toString();
    }

    String searchLogs(SearchLogs input) throws IOException {
        String wanted = required(input.text());
        MonitorProperties.Service service = properties.services().stream()
                .filter(s -> s.name().equals(input.service())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown service. Known: "
                        + properties.services().stream().map(MonitorProperties.Service::name).toList()));
        Path file = root.resolve(service.log());
        if (!Files.exists(file)) {
            return "This service has no log file";
        }
        List<LogEntry> matches = entries(file).stream().filter(e -> e.text().toLowerCase(Locale.ROOT).contains(wanted)).toList();
        if (matches.isEmpty()) {
            return "No matches";
        }
        int skipped = Math.max(0, matches.size() - MAX_LOG_ENTRIES);
        return (skipped > 0 ? skipped + " older matches not shown\n" : "") + matches.stream().skip(skipped)
                .map(this::format).collect(Collectors.joining("\n"));
    }

    /**
     * Problems and slow requests that the other services logged within two minutes of an entry, in time order.
     * Of repeats only the nearest is shown. Slow requests get the space first.
     */
    String otherServices(String service, LogEntry around, int maxChars) throws IOException {
        Instant time = time(around);
        List<Nearby> found = new ArrayList<>();
        for (MonitorProperties.Service other : properties.services()) {
            Path file = root.resolve(other.log());
            if (other.name().equals(service) || !Files.exists(file)) {
                continue;
            }
            for (LogEntry entry : entries(file)) {
                boolean slow = entry.message().startsWith("Slow ");
                Duration distance = Duration.between(time, time(entry)).abs();
                if ((slow || Set.of("WARN", "ERROR").contains(entry.level())) && distance.compareTo(NEARBY) <= 0) {
                    found.add(new Nearby(other.name(), entry, slow, distance));
                }
            }
        }
        found.sort(Comparator.comparing((Nearby n) -> !n.slow).thenComparing(Nearby::distance));
        Set<String> seen = new HashSet<>();
        List<Nearby> shown = new ArrayList<>();
        int size = 0;
        for (Nearby n : found) {
            if (seen.add(n.service + n.entry.fingerprint()) && (size += n.text().length() + 1) <= maxChars) {
                shown.add(n);
            }
        }
        shown.sort(Comparator.comparing(n -> time(n.entry)));
        return shown.isEmpty() ? "No warnings, errors or slow requests"
                : shown.stream().map(Nearby::text).collect(Collectors.joining("\n"));
    }

    /** A log entry as it is shown to the agent. */
    String format(LogEntry entry) {
        return SecretMasker.mask(entry.condensed(properties.applicationPackage()));
    }

    private static List<LogEntry> entries(Path log) throws IOException {
        return LogEntry.parse(new String(Files.readAllBytes(log), StandardCharsets.UTF_8).lines().toList());
    }

    private static Instant time(LogEntry entry) {
        return OffsetDateTime.parse(entry.timestamp()).toInstant();
    }

    private record Nearby(String service, LogEntry entry, boolean slow, Duration distance) {

        String text() {
            String text = SecretMasker.mask(entry.text());
            return "[" + service + "] " + (text.length() <= 400 ? text : text.substring(0, 400) + "...");
        }
    }

    private Path resolve(String path) throws IOException {
        Path wanted = root.resolve(path == null ? "" : path).normalize();
        if (Files.exists(wanted)) {
            Path real = wanted.toRealPath(); // follows links, so a link cannot lead outside
            if (readable.stream().anyMatch(real::startsWith)) {
                return real;
            }
        }
        throw new IllegalArgumentException("Not found or not readable: " + path + ". Readable folders: "
                + readable.stream().map(this::relative).toList());
    }

    private List<Path> files(Path start) throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                return HIDDEN_FOLDERS.contains(dir.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.isRegularFile() && !hidden(file)) {
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(null);
        return files;
    }

    private boolean hidden(Path file) {
        for (Path part : root.relativize(file)) {
            if (HIDDEN_FOLDERS.contains(part.toString())) {
                return true;
            }
        }
        return HIDDEN_FILES.matcher(file.getFileName().toString()).matches();
    }

    /** Lines with secrets masked. Large and binary files count as empty. */
    private static List<String> lines(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE_SIZE) {
            return List.of();
        }
        try {
            String text = Files.readString(file);
            boolean source = file.toString().endsWith(".java");
            return (source ? SecretMasker.maskSource(text) : SecretMasker.mask(text)).lines().toList();
        } catch (MalformedInputException e) {
            return List.of();
        }
    }

    private String relative(Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static String required(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be empty");
        }
        return text.toLowerCase(Locale.ROOT);
    }

    private static String shorten(String line) {
        return line.length() <= MAX_LINE_LENGTH ? line : line.substring(0, MAX_LINE_LENGTH) + "... (line shortened)";
    }

    private static String more(int total, int shown, String what) {
        return total <= shown ? "" : "\n... " + (total - shown) + " more " + what;
    }
}

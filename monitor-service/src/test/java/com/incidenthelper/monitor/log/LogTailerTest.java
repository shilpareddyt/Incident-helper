package com.incidenthelper.monitor.log;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogTailerTest {

    @TempDir
    Path dir;
    Path file;

    @BeforeEach
    void file() {
        file = dir.resolve("app.log");
    }

    @Test
    void joinsStackTraceWrittenInTwoParts() throws IOException {
        LogTailer tailer = new LogTailer(file, false);
        write(line("ERROR", 1, "boom") + "java.lang.IllegalStateException: x\n");
        assertThat(tailer.poll()).isEmpty(); // may still be growing
        write("\tat a.B.c(B.java:1)\n");
        List<LogEntry> entries = drain(tailer);

        assertThat(entries).singleElement().satisfies(e -> {
            assertThat(e.level()).isEqualTo("ERROR");
            assertThat(e.logger()).isEqualTo("c.i.Some");
            assertThat(e.message()).isEqualTo("boom");
            assertThat(e.text()).contains("IllegalStateException").contains("B.java:1");
        });
    }

    @Test
    void startsAtTheEndUnlessToldOtherwise() throws IOException {
        write(line("ERROR", 1, "old"));

        assertThat(drain(new LogTailer(file, false))).isEmpty();
        assertThat(drain(new LogTailer(file, true))).extracting(LogEntry::message).containsExactly("old");
    }

    @Test
    void losesNothingWhenTheFileRollsOver() throws IOException {
        write(line("INFO", 1, "one"));
        LogTailer tailer = new LogTailer(file, true);
        List<LogEntry> seen = new ArrayList<>(tailer.poll());
        write(line("ERROR", 2, "just before"));
        Files.move(file, dir.resolve("app.2026-01-01.0.log"));
        write(line("ERROR", 3, "just after") + line("INFO", 4, "x".repeat(500))); // already longer than the old file
        seen.addAll(drain(tailer));

        assertThat(seen).extracting(LogEntry::message).startsWith("one", "just before", "just after").hasSize(4);
    }

    @Test
    void repeatsShareAFingerprintAndDifferentCausesDoNot() {
        assertThat(entry("Timeout after 30002ms", "a.X: 1").fingerprint())
                .isEqualTo(entry("Timeout after 30006ms", "a.X: 2").fingerprint())
                .isNotEqualTo(entry("Timeout after 30006ms", "a.Y: 2").fingerprint());
    }

    @Test
    void condensingKeepsCausesAndApplicationFrames() {
        LogEntry entry = LogEntry.parse((line("ERROR", 1, "boom") + "a.X: 1\n" + "\tat lib.A.b(A.java:1)\n".repeat(50)
                + "\tat com.app.C.d(C.java:7)\n" + "\tat lib.A.b(A.java:1)\n".repeat(9) + "Caused by: a.Y: root\n").lines().toList()).getFirst();

        assertThat(entry.condensed("com.app")).contains("C.java:7", "Caused by: a.Y: root", "49 library frames omitted")
                .satisfies(text -> assertThat(text.lines().count()).isLessThan(12));
    }

    private static LogEntry entry(String message, String cause) {
        return LogEntry.parse((line("ERROR", 1, message) + "java.lang.RuntimeException: r\nCaused by: " + cause).lines().toList()).getFirst();
    }

    private static List<LogEntry> drain(LogTailer tailer) throws IOException {
        List<LogEntry> entries = new ArrayList<>(tailer.poll());
        entries.addAll(tailer.poll());
        return entries;
    }

    private static String line(String level, int second, String message) {
        return "2026-01-01T10:00:0%d.000+04:00 %5s 123 --- [app] [           main] c.i.Some     : %s\n".formatted(second, level, message);
    }

    private void write(String text) throws IOException {
        Files.writeString(file, text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}

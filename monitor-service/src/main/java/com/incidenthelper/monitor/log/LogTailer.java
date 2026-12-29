package com.incidenthelper.monitor.log;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Returns the entries added to a log file since the last call, and follows the file when it rolls over.
 * The file is opened only while reading, and through NIO, because an ordinary open file on Windows
 * would stop the service from renaming its own log.
 */
public class LogTailer {

    private static final int HEAD_BYTES = 200;
    private static final int MAX_READ = 5 * 1024 * 1024;

    private final Path file;
    private byte[] head = new byte[0]; // the first bytes of the file, which tell a new file from the old one
    private long offset;
    private List<String> pending = new ArrayList<>(); // the last entry, which may still be growing

    public LogTailer(Path file, boolean fromStart) throws IOException {
        this.file = file;
        if (!fromStart && Files.exists(file)) {
            head = readHead(file);
            offset = Files.size(file);
        }
    }

    public List<LogEntry> poll() throws IOException {
        List<String> added = new ArrayList<>();
        if (Files.exists(file)) {
            if (rolledOver()) {
                Path old = findRolledFile();
                if (old != null) {
                    added.addAll(read(old)); // what was written just before the rollover
                }
                offset = 0;
            }
            head = readHead(file);
            added.addAll(read(file));
        }

        if (added.isEmpty()) { // nothing new since the last poll, so the pending entry is complete
            List<LogEntry> entries = LogEntry.parse(pending);
            pending = new ArrayList<>();
            return entries;
        }
        pending.addAll(added);
        int last = pending.size() - 1;
        while (last > 0 && !LogEntry.isHeader(pending.get(last))) {
            last--;
        }
        List<LogEntry> entries = LogEntry.parse(pending.subList(0, last));
        pending = new ArrayList<>(pending.subList(last, pending.size()));
        return entries;
    }

    private boolean rolledOver() throws IOException {
        return Files.size(file) < offset || !startsWithHead(file);
    }

    private boolean startsWithHead(Path candidate) throws IOException {
        byte[] other = readHead(candidate);
        return other.length >= head.length && Arrays.equals(Arrays.copyOf(other, head.length), head);
    }

    private Path findRolledFile() throws IOException {
        if (head.length == 0) {
            return null;
        }
        try (Stream<Path> siblings = Files.list(file.toAbsolutePath().getParent())) {
            for (Path p : siblings.filter(p -> p.toString().endsWith(".log")).toList()) {
                if (!p.getFileName().equals(file.getFileName()) && startsWithHead(p)) {
                    return p;
                }
            }
        }
        return null;
    }

    /** Reads complete lines from offset and moves offset past them. */
    private List<String> read(Path source) throws IOException {
        byte[] bytes = readBytes(source, offset, MAX_READ);
        int end = bytes.length;
        while (end > 0 && bytes[end - 1] != '\n') {
            end--;
        }
        if (end == 0 && bytes.length == MAX_READ) {
            end = bytes.length; // one enormous line
        }
        offset += end;
        return new String(bytes, 0, end, StandardCharsets.UTF_8).lines().toList();
    }

    private static byte[] readHead(Path source) throws IOException {
        return readBytes(source, 0, HEAD_BYTES);
    }

    private static byte[] readBytes(Path source, long from, int max) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(source)) {
            ByteBuffer buffer = ByteBuffer.allocate((int) Math.clamp(channel.size() - from, 0, max));
            channel.position(from);
            while (buffer.hasRemaining() && channel.read(buffer) >= 0) {
                // keep reading
            }
            return Arrays.copyOf(buffer.array(), buffer.position());
        }
    }
}

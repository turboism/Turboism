package dev.turboism.shell;

import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports a redacted diagnostic ZIP bundle containing {@code system-info.txt},
 * {@code plugins.json}, and recent session log files bounded by an uncompressed volume cap.
 */
final class DiagnosticsBundleExporter {

    /** Maximum total uncompressed log bytes written into a diagnostic ZIP archive (10 MiB). */
    static final long MAX_UNCOMPRESSED_LOG_BYTES = 10L * 1024L * 1024L;

    static final String SYSTEM_INFO_ENTRY = "system-info.txt";
    static final String PLUGINS_JSON_ENTRY = "plugins.json";
    static final String LOGS_DIR_PREFIX = "logs/";
    static final String FALLBACK_SESSION_LOG_ENTRY = LOGS_DIR_PREFIX + "current-session.log";

    private static final int MAX_LOG_WALK_DEPTH = 2;
    private static final byte[] TRUNCATION_NOTICE =
            "\n[truncated: diagnostic log volume limit reached]\n".getBytes(StandardCharsets.UTF_8);

    private DiagnosticsBundleExporter() {}

    /**
     * Writes a redacted diagnostic ZIP archive to {@code destination} using the default 10 MiB
     * uncompressed log volume cap.
     */
    static Path export(final Path destination, final ShellDiagnostics diagnostics, final RuntimeLogReader logs)
            throws IOException {
        return export(destination, diagnostics, logs, MAX_UNCOMPRESSED_LOG_BYTES);
    }

    /**
     * Writes a redacted diagnostic ZIP archive to {@code destination} with an explicit uncompressed
     * log byte budget.
     */
    static Path export(
            final Path destination,
            final ShellDiagnostics diagnostics,
            final RuntimeLogReader logs,
            final long maxUncompressedLogBytes)
            throws IOException {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(logs, "logs");
        if (maxUncompressedLogBytes < 0L) {
            throw new IllegalArgumentException("maxUncompressedLogBytes must not be negative");
        }
        final Path target = ensureZipExtension(destination).toAbsolutePath().normalize();
        final Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        final ShellDiagnostics.Snapshot snapshot = diagnostics.collect();
        final DiagnosticsRedactor redactor = diagnostics.redactor();
        final RuntimeLogReader.Snapshot logSnapshot = logs.snapshot();

        final Path tempFile = parent != null
                ? Files.createTempFile(parent, "turboism-diagnostics-", ".zip.tmp")
                : Files.createTempFile("turboism-diagnostics-", ".zip.tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tempFile), StandardCharsets.UTF_8)) {
                writeUtf8Entry(zip, SYSTEM_INFO_ENTRY, diagnostics.formatSystemInfoPlainText(snapshot));
                writeUtf8Entry(zip, PLUGINS_JSON_ENTRY, serializePluginsJson(snapshot.plugins(), redactor));
                writeRedactedLogs(zip, logSnapshot, redactor, maxUncompressedLogBytes);
            }
            Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
                // Best-effort cleanup of temp file on failed export.
            }
            throw failure;
        }
    }

    /** Appends {@code .zip} when the chosen path does not already end with it. */
    static Path ensureZipExtension(final Path path) {
        final Path fileName = path.getFileName();
        if (fileName == null) {
            return path;
        }
        final String name = fileName.toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            return path;
        }
        return path.resolveSibling(name + ".zip");
    }

    private static String serializePluginsJson(
            final List<ShellDiagnostics.PluginRecord> plugins, final DiagnosticsRedactor redactor) throws IOException {
        final List<Map<String, Object>> payload = new ArrayList<>(plugins.size());
        for (final ShellDiagnostics.PluginRecord plugin : plugins) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", redactor.redact(plugin.id()));
            item.put("name", redactor.redact(plugin.name()));
            item.put("version", redactor.redact(plugin.version()));
            item.put("effectiveState", redactor.redact(plugin.effectiveState()));
            item.put("desiredState", redactor.redact(plugin.desiredState()));
            item.put("core", plugin.core());
            item.put("runtimeKind", redactor.redact(plugin.runtimeKind()));
            plugin.pendingOperation().ifPresent(op -> item.put("pendingOperation", redactor.redact(op)));
            payload.add(item);
        }
        return RuntimeJson.canonical().writerWithDefaultPrettyPrinter().writeValueAsString(payload) + "\n";
    }

    private static void writeRedactedLogs(
            final ZipOutputStream zip,
            final RuntimeLogReader.Snapshot logSnapshot,
            final DiagnosticsRedactor redactor,
            final long maxUncompressedLogBytes)
            throws IOException {
        long remainingBudget = maxUncompressedLogBytes;
        int writtenLogFiles = 0;
        final Set<String> usedEntries = new HashSet<>();

        if (logSnapshot.directory().isPresent() && remainingBudget > 0L) {
            final Path logDir =
                    logSnapshot.directory().orElseThrow().toAbsolutePath().normalize();
            final Path activeFile = logSnapshot
                    .currentFile()
                    .map(path -> path.toAbsolutePath().normalize())
                    .orElse(null);
            final List<Path> candidates = discoverLogFiles(logDir, activeFile);
            for (final Path candidate : candidates) {
                if (remainingBudget <= 0L) {
                    break;
                }
                final String relative = logDir.relativize(candidate).toString().replace('\\', '/');
                final String entryName = LOGS_DIR_PREFIX + relative;
                if (!usedEntries.add(entryName)) {
                    continue;
                }
                remainingBudget = writeRedactedFileEntry(zip, entryName, candidate, redactor, remainingBudget);
                writtenLogFiles++;
            }
        }

        if (writtenLogFiles == 0 && !logSnapshot.lines().isEmpty() && remainingBudget > 0L) {
            writeRedactedLinesEntry(zip, FALLBACK_SESSION_LOG_ENTRY, logSnapshot.lines(), redactor, remainingBudget);
        }
    }

    private static List<Path> discoverLogFiles(final Path logDir, final Path activeFile) {
        if (!Files.isDirectory(logDir, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        final List<Path> discovered = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(logDir, MAX_LOG_WALK_DEPTH)) {
            walk.forEach(path -> {
                final Path normalized = path.toAbsolutePath().normalize();
                if (!normalized.startsWith(logDir)
                        || !Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)
                        || !isLogFile(normalized)) {
                    return;
                }
                discovered.add(normalized);
            });
        } catch (IOException unreadable) {
            return List.of();
        }
        discovered.sort(Comparator.comparing((Path path) -> !path.equals(activeFile))
                .thenComparing(DiagnosticsBundleExporter::lastModifiedSafe, Comparator.reverseOrder())
                .thenComparing(Path::toString));
        return discovered;
    }

    private static boolean isLogFile(final Path path) {
        final Path name = path.getFileName();
        if (name == null) {
            return false;
        }
        final String lower = name.toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".log") || lower.endsWith(".txt");
    }

    private static FileTime lastModifiedSafe(final Path path) {
        try {
            return Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException unreadable) {
            return FileTime.fromMillis(0L);
        }
    }

    private static long writeRedactedFileEntry(
            final ZipOutputStream zip,
            final String entryName,
            final Path source,
            final DiagnosticsRedactor redactor,
            final long budget)
            throws IOException {
        long remaining = budget;
        zip.putNextEntry(new ZipEntry(entryName));
        try (BufferedReader reader = Files.newBufferedReader(source, StandardCharsets.UTF_8)) {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                final String formatted = (first ? "" : "\n") + redactor.redact(line);
                first = false;
                final byte[] bytes = formatted.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > remaining) {
                    if (remaining > 0L) {
                        zip.write(bytes, 0, (int) remaining);
                    }
                    zip.write(TRUNCATION_NOTICE);
                    remaining = 0L;
                    break;
                }
                zip.write(bytes);
                remaining -= bytes.length;
            }
        } catch (IOException unreadable) {
            final byte[] notice = "[unreadable log file]\n".getBytes(StandardCharsets.UTF_8);
            zip.write(notice);
        } finally {
            zip.closeEntry();
        }
        return remaining;
    }

    private static void writeRedactedLinesEntry(
            final ZipOutputStream zip,
            final String entryName,
            final List<String> lines,
            final DiagnosticsRedactor redactor,
            final long budget)
            throws IOException {
        long remaining = budget;
        zip.putNextEntry(new ZipEntry(entryName));
        try {
            boolean first = true;
            for (final String line : lines) {
                final String formatted = (first ? "" : "\n") + redactor.redact(line);
                first = false;
                final byte[] bytes = formatted.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > remaining) {
                    if (remaining > 0L) {
                        zip.write(bytes, 0, (int) remaining);
                    }
                    zip.write(TRUNCATION_NOTICE);
                    break;
                }
                zip.write(bytes);
                remaining -= bytes.length;
            }
        } finally {
            zip.closeEntry();
        }
    }

    private static void writeUtf8Entry(final ZipOutputStream zip, final String entryName, final String content)
            throws IOException {
        zip.putNextEntry(new ZipEntry(entryName));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}

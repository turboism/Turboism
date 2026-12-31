package dev.turboism.adapter.cubism.performance;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.env.HostOperatingSystem;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Samples JVM heap, JVM non-heap, and host-OS process RSS memory in-process.
 *
 * <p>Uses {@link MemoryMXBean} for JVM heap and non-heap usage (matching the in-process
 * conventions of {@code RuntimePerformanceProbeService} and {@code ChartStore}), and reads
 * native/process RSS where available on the host OS:</p>
 * <ul>
 *   <li>Linux: parses {@code VmRSS} from {@code /proc/self/status} without spawning a process.</li>
 *   <li>macOS: invokes {@code ps -o rss= -p <pid>} with a bounded timeout and latches off on failure.</li>
 *   <li>Windows: invokes {@code tasklist /FI "PID eq <pid>" /FO CSV /NH} with a bounded timeout and latches off on failure.</li>
 * </ul>
 *
 * <p>If process RSS cannot be read or exceeds its sampling budget, sampling degrades gracefully
 * by returning {@link #UNAVAILABLE_BYTES} ({@code -1L}) for {@code processRssBytes}.</p>
 */
public final class ProcessMemorySampler {

    /** Sentinel indicating process RSS is unavailable on the current host OS. */
    public static final long UNAVAILABLE_BYTES = -1L;

    /** Exact number of bytes in one mebibyte (MiB). */
    public static final double BYTES_PER_MEBIBYTE = 1024.0 * 1024.0;

    private static final Path LINUX_PROC_STATUS = Path.of("/proc/self/status");
    private static final long BYTES_PER_KIBIBYTE = 1024L;
    private static final long COMMAND_TIMEOUT_MILLIS = 250L;
    private static final long RSS_PROBE_BUDGET_NANOS = 100_000_000L;

    private final MemorySource source;

    /** Creates a sampler backed by the current JVM's {@link MemoryMXBean} and host OS RSS reader. */
    public ProcessMemorySampler() {
        this(new PlatformMemorySource());
    }

    /**
     * Creates a sampler backed by a custom {@link MemorySource}, primarily for deterministic tests.
     *
     * @param source provider of point-in-time memory readings
     */
    public ProcessMemorySampler(final MemorySource source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Captures a single point-in-time memory reading.
     *
     * @return immutable sample covering JVM heap, JVM non-heap, and process RSS (or {@link #UNAVAILABLE_BYTES})
     */
    public MemorySample sample() {
        return source.sample();
    }

    /**
     * Captures a point-in-time memory reading without blocking on OS subprocesses or filesystem I/O.
     *
     * <p>Reads fresh in-process JVM heap and non-heap usage and reuses the latest cached process RSS
     * captured by {@link #sample()}, or {@link #UNAVAILABLE_BYTES} if no RSS reading has been cached.</p>
     *
     * @return immutable sample covering fresh JVM memory usage and cached process RSS
     */
    public MemorySample sampleNonBlocking() {
        return source.sampleNonBlocking();
    }

    /**
     * Converts a byte count to mebibytes (MiB).
     *
     * @param bytes byte count
     * @return value in MiB
     */
    public static double bytesToMebibytes(final long bytes) {
        return bytes / BYTES_PER_MEBIBYTE;
    }

    /**
     * Parses {@code VmRSS} in bytes from Linux {@code /proc/self/status} content.
     *
     * @param statusContent raw contents of {@code /proc/self/status}
     * @return resident set size in bytes, or {@link #UNAVAILABLE_BYTES} if absent or malformed
     */
    static long parseLinuxProcStatusRssBytes(final String statusContent) {
        if (statusContent == null || statusContent.isEmpty()) {
            return UNAVAILABLE_BYTES;
        }
        int lineStart = 0;
        final int length = statusContent.length();
        while (lineStart < length) {
            int lineEnd = statusContent.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                lineEnd = length;
            }
            if (statusContent.startsWith("VmRSS:", lineStart)) {
                final String remainder = statusContent
                        .substring(lineStart + "VmRSS:".length(), lineEnd)
                        .trim();
                final long kib = parseLeadingUnsignedLong(remainder);
                return kib < 0L ? UNAVAILABLE_BYTES : multiplySafely(kib, BYTES_PER_KIBIBYTE);
            }
            lineStart = lineEnd + 1;
        }
        return UNAVAILABLE_BYTES;
    }

    /**
     * Parses resident set size in bytes from POSIX {@code ps -o rss= -p <pid>} output (KiB).
     *
     * @param output stdout text from {@code ps}
     * @return resident set size in bytes, or {@link #UNAVAILABLE_BYTES} if unparseable
     */
    static long parsePosixPsRssBytes(final String output) {
        if (output == null || output.isBlank()) {
            return UNAVAILABLE_BYTES;
        }
        final long kib = parseLeadingUnsignedLong(output.trim());
        return kib < 0L ? UNAVAILABLE_BYTES : multiplySafely(kib, BYTES_PER_KIBIBYTE);
    }

    /**
     * Parses working-set size in bytes from Windows {@code tasklist /FI "PID eq <pid>" /FO CSV /NH} output.
     *
     * @param output stdout text from {@code tasklist}
     * @return working-set size in bytes, or {@link #UNAVAILABLE_BYTES} if unparseable
     */
    static long parseWindowsTasklistCsvRssBytes(final String output) {
        if (output == null || output.isBlank()) {
            return UNAVAILABLE_BYTES;
        }
        final String firstLine = output.strip().split("\\R", 2)[0].trim();
        if (!firstLine.startsWith("\"")) {
            return UNAVAILABLE_BYTES;
        }
        final int lastQuote = firstLine.lastIndexOf('"');
        if (lastQuote <= 0) {
            return UNAVAILABLE_BYTES;
        }
        final int prevQuote = firstLine.lastIndexOf('"', lastQuote - 1);
        if (prevQuote < 0) {
            return UNAVAILABLE_BYTES;
        }
        final String memoryField = firstLine.substring(prevQuote + 1, lastQuote).trim();
        final StringBuilder digits = new StringBuilder(memoryField.length());
        for (int i = 0; i < memoryField.length(); i++) {
            final char c = memoryField.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            }
        }
        if (digits.isEmpty()) {
            return UNAVAILABLE_BYTES;
        }
        try {
            final long kib = Long.parseLong(digits.toString());
            return multiplySafely(kib, BYTES_PER_KIBIBYTE);
        } catch (NumberFormatException ignored) {
            return UNAVAILABLE_BYTES;
        }
    }

    private static long parseLeadingUnsignedLong(final String text) {
        if (text.isEmpty()) {
            return -1L;
        }
        int end = 0;
        while (end < text.length() && text.charAt(end) >= '0' && text.charAt(end) <= '9') {
            end++;
        }
        if (end == 0) {
            return -1L;
        }
        try {
            return Long.parseLong(text.substring(0, end));
        } catch (NumberFormatException ignored) {
            return -1L;
        }
    }

    private static long multiplySafely(final long value, final long factor) {
        if (value < 0L || value > Long.MAX_VALUE / factor) {
            return UNAVAILABLE_BYTES;
        }
        return value * factor;
    }

    /**
     * Source of point-in-time memory readings.
     */
    @FunctionalInterface
    public interface MemorySource {
        /**
         * Reads the current memory usage.
         *
         * @return current {@link MemorySample}
         */
        MemorySample sample();

        /**
         * Reads the current memory usage without blocking on external processes or filesystem I/O.
         *
         * <p>Defaults to {@link #sample()} for lightweight or test implementations.</p>
         *
         * @return current {@link MemorySample}
         */
        default MemorySample sampleNonBlocking() {
            return sample();
        }
    }

    /**
     * Point-in-time snapshot of JVM and native/process memory usage in bytes.
     *
     * @param jvmHeapBytes    used JVM heap memory in bytes (non-negative)
     * @param jvmNonHeapBytes used JVM non-heap memory in bytes (non-negative)
     * @param processRssBytes OS process resident set size in bytes, or {@link #UNAVAILABLE_BYTES} when unavailable
     */
    public record MemorySample(long jvmHeapBytes, long jvmNonHeapBytes, long processRssBytes) {

        /**
         * Normalizes negative JVM memory readings to zero and negative RSS values to {@link #UNAVAILABLE_BYTES}.
         *
         * @param jvmHeapBytes    used JVM heap memory in bytes
         * @param jvmNonHeapBytes used JVM non-heap memory in bytes
         * @param processRssBytes OS process resident set size in bytes, or negative when unavailable
         */
        public MemorySample {
            jvmHeapBytes = Math.max(0L, jvmHeapBytes);
            jvmNonHeapBytes = Math.max(0L, jvmNonHeapBytes);
            processRssBytes = processRssBytes < 0L ? UNAVAILABLE_BYTES : processRssBytes;
        }

        /**
         * @return combined JVM heap and non-heap memory usage in bytes
         */
        public long totalJvmBytes() {
            return jvmHeapBytes + jvmNonHeapBytes;
        }

        /**
         * @return {@code true} when a valid host OS process RSS reading is present
         */
        public boolean hasProcessRss() {
            return processRssBytes >= 0L;
        }

        /**
         * @return process RSS in bytes when available, otherwise combined JVM heap + non-heap bytes
         */
        public long effectiveTotalBytes() {
            return hasProcessRss() ? processRssBytes : totalJvmBytes();
        }
    }

    private static final class PlatformMemorySource implements MemorySource {

        private enum OsKind {
            LINUX,
            MAC,
            WINDOWS,
            OTHER
        }

        private final MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        private final OsKind osKind = detectOs();
        private final long pid = ProcessHandle.current().pid();
        private final AtomicBoolean rssDisabled = new AtomicBoolean(osKind == OsKind.OTHER);
        private volatile long cachedProcessRssBytes = UNAVAILABLE_BYTES;

        @Override
        public MemorySample sample() {
            final long heap = memoryBean.getHeapMemoryUsage().getUsed();
            final long nonHeap = memoryBean.getNonHeapMemoryUsage().getUsed();
            final long rss = readProcessRssBytes();
            cachedProcessRssBytes = rss < 0L ? UNAVAILABLE_BYTES : rss;
            return new MemorySample(heap, nonHeap, rss);
        }

        @Override
        public MemorySample sampleNonBlocking() {
            final long heap = memoryBean.getHeapMemoryUsage().getUsed();
            final long nonHeap = memoryBean.getNonHeapMemoryUsage().getUsed();
            return new MemorySample(heap, nonHeap, cachedProcessRssBytes);
        }

        private long readProcessRssBytes() {
            if (rssDisabled.get()) {
                return UNAVAILABLE_BYTES;
            }
            if (osKind == OsKind.LINUX) {
                try {
                    final String status = Files.readString(LINUX_PROC_STATUS, StandardCharsets.UTF_8);
                    final long rss = parseLinuxProcStatusRssBytes(status);
                    if (rss < 0L) {
                        rssDisabled.set(true);
                    }
                    return rss;
                } catch (IOException | SecurityException ignored) {
                    rssDisabled.set(true);
                    return UNAVAILABLE_BYTES;
                }
            }
            final long startedNanos = System.nanoTime();
            final long rss = osKind == OsKind.MAC ? readMacRssBytes() : readWindowsRssBytes();
            if (rss < 0L || (System.nanoTime() - startedNanos) > RSS_PROBE_BUDGET_NANOS) {
                rssDisabled.set(true);
            }
            return rss;
        }

        private long readMacRssBytes() {
            final String output = runBoundedCommand("ps", "-o", "rss=", "-p", Long.toString(pid));
            return parsePosixPsRssBytes(output);
        }

        private long readWindowsRssBytes() {
            final String output = runBoundedCommand("tasklist", "/FI", "PID eq " + pid, "/FO", "CSV", "/NH");
            return parseWindowsTasklistCsvRssBytes(output);
        }

        private static String runBoundedCommand(final String... command) {
            Process process = null;
            try {
                process = new ProcessBuilder(command).redirectErrorStream(true).start();
                final boolean finished = process.waitFor(COMMAND_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
                if (!finished || process.exitValue() != 0) {
                    process.destroyForcibly();
                    return null;
                }
                return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                if (process != null) {
                    process.destroyForcibly();
                }
                return null;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (process != null) {
                    process.destroyForcibly();
                }
                return null;
            }
        }

        private static OsKind detectOs() {
            final String name = HostOperatingSystem.osName();
            if (HostOperatingSystem.isLinux(name)) {
                return OsKind.LINUX;
            }
            if (HostOperatingSystem.isMac(name)) {
                return OsKind.MAC;
            }
            if (HostOperatingSystem.isWindows(name)) {
                return OsKind.WINDOWS;
            }
            return OsKind.OTHER;
        }
    }
}

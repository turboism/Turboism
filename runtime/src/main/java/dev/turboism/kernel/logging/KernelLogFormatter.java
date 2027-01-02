package dev.turboism.kernel.logging;

import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import java.util.ArrayList;
import java.util.List;

/**
 * Internal formatting, sanitization, and bounded exception snapshot utilities for {@code KernelLog}.
 */
public final class KernelLogFormatter {

    /** Maximum character length for a sanitized log message. */
    public static final int MAX_MESSAGE_CHARS = 16_384;

    /** Maximum character length for a sanitized log component name. */
    public static final int MAX_COMPONENT_CHARS = 64;

    /** Maximum character length for a formatted stack frame line. */
    public static final int MAX_FRAME_CHARS = 512;

    /** Maximum causal depth captured in an exception chain. */
    public static final int MAX_CAUSE_DEPTH = 8;

    /** Maximum stack frames retained per throwable in a cause chain. */
    public static final int MAX_LOGGED_FRAMES = 24;

    private KernelLogFormatter() {}

    /**
     * Sanitizes a single-line string, truncating prior to replacement so giant inputs never
     * trigger huge intermediate string allocations.
     *
     * @param value input text, or {@code null}
     * @param maxChars maximum characters to retain before truncation
     * @return sanitized single-line string
     */
    public static String safe(final String value, final int maxChars) {
        if (value == null) return "";
        final String truncated = value.length() > maxChars ? value.substring(0, maxChars) + "... [truncated]" : value;
        return truncated.replace('\r', ' ').replace('\n', ' ');
    }

    /**
     * Sanitizes a multiline string, truncating prior to replacement so giant inputs never
     * trigger huge intermediate string allocations.
     *
     * @param value input text, or {@code null}
     * @param maxChars maximum characters to retain before truncation
     * @return sanitized multiline string using LF newlines
     */
    public static String safeMultiline(final String value, final int maxChars) {
        if (value == null) return "";
        final String truncated = value.length() > maxChars ? value.substring(0, maxChars) + "\n... [truncated]" : value;
        return truncated.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Single-pass snapshot of a failure cause chain into bounded formatted lines and a clean
     * throwable without retaining arbitrary external heap objects or giant stack traces.
     *
     * @param failure throwable to snapshot, or {@code null}
     * @return bounded failure snapshot
     */
    public static FailureSnapshot capture(final Throwable failure) {
        if (failure == null) {
            return new FailureSnapshot(List.of(), null, 0L);
        }

        final List<String> formattedLines = new ArrayList<>();
        final List<CleanCauseData> causes = new ArrayList<>(MAX_CAUSE_DEPTH);
        Throwable current = failure;
        int depth = 0;
        long estimatedBytes = 0L;

        while (current != null && depth < MAX_CAUSE_DEPTH) {
            final String rawClassName = current.getClass().getName();
            final String className = safe(rawClassName, 128);
            final String rawMessage = current.getMessage();
            final String safeMessage = safe(rawMessage, MAX_MESSAGE_CHARS);

            String diagnostic = null;
            if (current instanceof VerifiedAccessException verified) {
                diagnostic = " [alias=" + safe(verified.alias(), MAX_COMPONENT_CHARS) + ", failureKind="
                        + verified.failureKind() + "]";
            }

            final StringBuilder line = new StringBuilder(depth > 0 ? "caused by " : "")
                    .append(className)
                    .append(": ")
                    .append(safeMessage);
            if (diagnostic != null) {
                line.append(diagnostic);
            }
            final String headerLine = line.toString();
            formattedLines.add(headerLine);
            estimatedBytes += headerLine.length() * 2L + 48L;

            final StackTraceElement[] rawFrames = current.getStackTrace();
            final int frameCount = rawFrames == null ? 0 : rawFrames.length;
            final int loggedCount = Math.min(frameCount, MAX_LOGGED_FRAMES);
            final StackTraceElement[] cleanFrames = new StackTraceElement[loggedCount];

            for (int index = 0; index < loggedCount; index++) {
                final StackTraceElement raw = rawFrames[index];
                final String frameLine = "\tat " + safe(raw.toString(), MAX_FRAME_CHARS);
                formattedLines.add(frameLine);
                estimatedBytes += frameLine.length() * 2L + 48L;

                final String cleanClass = safe(raw.getClassName(), 128);
                final String cleanMethod = safe(raw.getMethodName(), 64);
                final String cleanFile = safe(raw.getFileName(), 64);
                cleanFrames[index] = new StackTraceElement(cleanClass, cleanMethod, cleanFile, raw.getLineNumber());
                estimatedBytes += (cleanClass.length() + cleanMethod.length() + cleanFile.length()) * 2L + 64L;
            }

            if (frameCount > MAX_LOGGED_FRAMES) {
                final String elidedLine = "\t... " + (frameCount - MAX_LOGGED_FRAMES) + " more";
                formattedLines.add(elidedLine);
                estimatedBytes += elidedLine.length() * 2L + 48L;
            }

            final String displayMsg = diagnostic == null ? safeMessage : (safeMessage + diagnostic);
            causes.add(new CleanCauseData(className, displayMsg, cleanFrames));
            estimatedBytes += className.length() * 2L + displayMsg.length() * 2L + 64L;

            current = current.getCause();
            depth++;
        }

        // Build CleanLogThrowable chain backwards from innermost to outermost cause
        CleanLogThrowable cleanThrowable = null;
        for (int i = causes.size() - 1; i >= 0; i--) {
            final CleanCauseData data = causes.get(i);
            cleanThrowable = new CleanLogThrowable(data.className, data.message, data.frames, cleanThrowable);
        }

        return new FailureSnapshot(List.copyOf(formattedLines), cleanThrowable, estimatedBytes);
    }

    /**
     * Immutable snapshot of formatted stack trace lines and a detached clean throwable.
     *
     * @param formattedLines bounded formatted stack trace lines
     * @param cleanThrowable detached throwable preserving class name, message, and frames, or {@code null}
     * @param estimatedMemoryBytes approximate retained memory footprint in bytes
     */
    public record FailureSnapshot(List<String> formattedLines, Throwable cleanThrowable, long estimatedMemoryBytes) {}

    private record CleanCauseData(String className, String message, StackTraceElement[] frames) {}

    /** Detached throwable representation that retains no plugin classloader or host object references. */
    public static final class CleanLogThrowable extends Throwable {
        /** Original throwable class name preserved for formatting. */
        private final String displayClassName;

        CleanLogThrowable(
                final String className, final String message, final StackTraceElement[] frames, final Throwable cause) {
            super(message, cause);
            this.displayClassName = className;
            setStackTrace(frames);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            // Avoid capturing the execution thread's stack trace
            return this;
        }

        @Override
        public String toString() {
            final String msg = getLocalizedMessage();
            return (msg != null && !msg.isEmpty()) ? (displayClassName + ": " + msg) : displayClassName;
        }
    }
}

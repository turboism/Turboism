package dev.turboism.script.host;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Package-private bounded ring buffer capturing recent stderr lines from a companion Python worker
 * process for startup and crash diagnostics.
 */
class PythonWorkerStderrTailBuffer {

    private final int maxLines;
    private final int maxLineChars;
    private final Deque<String> lines = new ArrayDeque<>();

    PythonWorkerStderrTailBuffer(final int maxLines, final int maxLineChars) {
        this.maxLines = maxLines;
        this.maxLineChars = maxLineChars;
    }

    synchronized void append(final String rawLine) {
        if (rawLine == null || rawLine.isBlank()) {
            return;
        }
        final String trimmed = rawLine.trim();
        final String bounded = trimmed.length() <= maxLineChars ? trimmed : trimmed.substring(0, maxLineChars);
        if (lines.size() >= maxLines) {
            lines.removeFirst();
        }
        lines.addLast(bounded);
    }

    synchronized String formatSummary() {
        if (lines.isEmpty()) {
            return "";
        }
        return String.join(" | ", lines);
    }
}

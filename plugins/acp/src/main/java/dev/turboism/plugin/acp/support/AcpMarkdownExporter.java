package dev.turboism.plugin.acp.support;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Pure-function Markdown serializer and filename sanitizer for ACP conversations. */
public final class AcpMarkdownExporter {
    private static final String DEFAULT_TITLE = "Conversation";
    private static final String DEFAULT_FILE_STEM = "conversation";
    private static final String MARKDOWN_EXTENSION = ".md";
    private static final String ALT_MARKDOWN_EXTENSION = ".markdown";
    private static final int MAX_FILE_STEM_LENGTH = 80;
    private static final Set<String> RESERVED_WINDOWS_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1",
            "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private AcpMarkdownExporter() {}

    /**
     * Normalized message record passed into the Markdown serializer.
     *
     * @param role message role ({@code user}, {@code assistant}, {@code tool}, {@code result},
     *     {@code attachment}, {@code user-attachment}, {@code switch}, {@code checkpoint})
     * @param agent agent display name
     * @param time ISO-8601 timestamp
     * @param text message body text
     * @param call optional tool call identifier
     * @param kind optional tool call kind
     * @param status optional tool call status
     * @param checkpointSteps number of Undo steps recorded for the turn
     * @param checkpointLabels representative operation labels
     */
    public record Entry(
            String role,
            String agent,
            String time,
            String text,
            String call,
            String kind,
            String status,
            int checkpointSteps,
            String checkpointLabels) {
        /**
         * Normalizes nullable fields to non-null defaults.
         *
         * @param role message role
         * @param agent agent display name
         * @param time ISO-8601 timestamp
         * @param text message body text
         * @param call optional tool call identifier
         * @param kind optional tool call kind
         * @param status optional tool call status
         * @param checkpointSteps number of Undo steps recorded for the turn
         * @param checkpointLabels representative operation labels
         */
        public Entry {
            role = Objects.requireNonNullElse(role, "");
            agent = Objects.requireNonNullElse(agent, "");
            time = Objects.requireNonNullElse(time, "");
            text = Objects.requireNonNullElse(text, "");
            call = Objects.requireNonNullElse(call, "");
            kind = Objects.requireNonNullElse(kind, "");
            status = Objects.requireNonNullElse(status, "");
            checkpointSteps = Math.max(0, checkpointSteps);
            checkpointLabels = Objects.requireNonNullElse(checkpointLabels, "");
        }
    }

    /**
     * Serialized Markdown export bundle ready for clipboard copy or file writing.
     *
     * @param sessionId durable session identifier
     * @param title conversation title
     * @param suggestedFileName sanitized {@code .md} file name
     * @param markdown rendered Markdown document
     */
    public record ExportedMarkdown(String sessionId, String title, String suggestedFileName, String markdown) {
        /**
         * Validates non-null export fields.
         *
         * @param sessionId durable session identifier
         * @param title conversation title
         * @param suggestedFileName sanitized {@code .md} file name
         * @param markdown rendered Markdown document
         */
        public ExportedMarkdown {
            sessionId = Objects.requireNonNullElse(sessionId, "");
            title = Objects.requireNonNullElse(title, "");
            suggestedFileName = Objects.requireNonNullElse(suggestedFileName, DEFAULT_FILE_STEM + MARKDOWN_EXTENSION);
            markdown = Objects.requireNonNullElse(markdown, "");
        }
    }

    /**
     * Renders a conversation summary and ordered message records into a readable Markdown document.
     *
     * @param summary optional session metadata
     * @param entries ordered conversation entries
     * @return rendered Markdown text ending with a newline
     */
    public static String toMarkdown(final AcpSessionSummary summary, final List<Entry> entries) {
        final String title =
                summary != null && !summary.title().isBlank() ? summary.title().strip() : DEFAULT_TITLE;
        final StringBuilder out = new StringBuilder();
        out.append("# ").append(title).append('\n');
        boolean hasMeta = false;
        if (summary != null && !summary.model().isBlank()) {
            out.append('\n')
                    .append("- **Model:** ")
                    .append(summary.model().strip())
                    .append('\n');
            hasMeta = true;
        }
        if (summary != null && !summary.updatedAt().isBlank()) {
            if (!hasMeta) out.append('\n');
            out.append("- **Updated:** ").append(summary.updatedAt().strip()).append('\n');
            hasMeta = true;
        }
        if (entries == null || entries.isEmpty()) {
            return out.toString();
        }
        for (Entry entry : entries) {
            if (entry == null) continue;
            out.append('\n');
            appendEntry(out, entry);
        }
        return out.toString();
    }

    /**
     * Builds an {@link ExportedMarkdown} payload for the supplied summary and entries.
     *
     * @param summary optional session metadata
     * @param entries ordered conversation entries
     * @return export bundle with Markdown content and safe suggested filename
     */
    public static ExportedMarkdown export(final AcpSessionSummary summary, final List<Entry> entries) {
        final String sessionId = summary == null ? "" : summary.sessionId();
        final String title =
                summary != null && !summary.title().isBlank() ? summary.title().strip() : DEFAULT_TITLE;
        return new ExportedMarkdown(
                sessionId, title, suggestedFileName(title, sessionId), toMarkdown(summary, entries));
    }

    /**
     * Produces a cross-platform safe {@code .md} filename from a session title and fallback id.
     *
     * @param title optional conversation title
     * @param sessionId optional session identifier used as fallback
     * @return safe filename ending in {@code .md}
     */
    public static String suggestedFileName(final String title, final String sessionId) {
        String stem = sanitizeStem(title);
        if (stem.isEmpty()) {
            final String idStem = sanitizeStem(sessionId);
            stem = idStem.isEmpty() ? DEFAULT_FILE_STEM : idStem;
        }
        if (RESERVED_WINDOWS_NAMES.contains(stem.toUpperCase(Locale.ROOT))) {
            stem = stem + "-chat";
        }
        return stem + MARKDOWN_EXTENSION;
    }

    /**
     * Ensures the given file path ends with {@code .md} (or {@code .markdown}).
     *
     * @param path chosen output path
     * @return path guaranteed to have a Markdown extension
     */
    public static Path ensureMarkdownExtension(final Path path) {
        Objects.requireNonNull(path, "path");
        final Path fileName = path.getFileName();
        if (fileName == null) {
            return path.resolve(DEFAULT_FILE_STEM + MARKDOWN_EXTENSION);
        }
        final String name = fileName.toString();
        final String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(MARKDOWN_EXTENSION) || lower.endsWith(ALT_MARKDOWN_EXTENSION)) {
            return path;
        }
        return path.resolveSibling(name + MARKDOWN_EXTENSION);
    }

    private static void appendEntry(final StringBuilder out, final Entry entry) {
        switch (entry.role()) {
            case "user" -> {
                appendHeading(out, "## User", entry.time());
                appendBody(out, entry.text());
            }
            case "assistant" -> {
                final String label = entry.agent().isBlank()
                        ? "## Assistant"
                        : "## Assistant (" + entry.agent().strip() + ")";
                appendHeading(out, label, entry.time());
                appendBody(out, entry.text());
                if (entry.checkpointSteps() > 0) {
                    out.append('\n');
                    appendCheckpointQuote(out, entry.checkpointSteps(), entry.checkpointLabels());
                }
            }
            case "tool", "result" -> {
                final StringBuilder header = new StringBuilder("### ");
                header.append("result".equals(entry.role()) ? "Tool Result" : "Tool");
                if (!entry.kind().isBlank()) {
                    header.append(" (`").append(entry.kind().strip()).append("`)");
                }
                if (!entry.call().isBlank()) {
                    header.append(" #").append(entry.call().strip());
                }
                if (!entry.status().isBlank()) {
                    header.append(" [").append(entry.status().strip()).append(']');
                }
                appendHeading(out, header.toString(), entry.time());
                if (!entry.text().isBlank()) {
                    appendCodeBlock(out, entry.text());
                }
            }
            case "attachment", "user-attachment" -> {
                final String label = "user-attachment".equals(entry.role()) ? "### User Attachment" : "### Attachment";
                appendHeading(out, label, entry.time());
                if (!entry.text().isBlank()) {
                    out.append("- ").append(entry.text().strip()).append('\n');
                }
            }
            case "switch" -> {
                out.append("> Switched harness");
                if (!entry.text().isBlank() && !entry.agent().isBlank()) {
                    out.append(": ")
                            .append(entry.text().strip())
                            .append(" -> ")
                            .append(entry.agent().strip());
                } else if (!entry.agent().isBlank()) {
                    out.append(" to ").append(entry.agent().strip());
                }
                if (!entry.time().isBlank()) {
                    out.append(" (").append(entry.time().strip()).append(')');
                }
                out.append('\n');
            }
            case "checkpoint" -> appendCheckpointQuote(out, entry.checkpointSteps(), entry.checkpointLabels());
            default -> {
                final String role =
                        entry.role().isBlank() ? "Message" : entry.role().strip();
                appendHeading(out, "## " + role, entry.time());
                appendBody(out, entry.text());
            }
        }
    }

    private static void appendHeading(final StringBuilder out, final String heading, final String time) {
        out.append(heading);
        if (!time.isBlank()) {
            out.append(" · ").append(time.strip());
        }
        out.append("\n\n");
    }

    private static void appendBody(final StringBuilder out, final String text) {
        final String normalized = text.replace("\r\n", "\n").replace('\r', '\n').stripTrailing();
        if (!normalized.isEmpty()) {
            out.append(normalized).append('\n');
        }
    }

    private static void appendCodeBlock(final StringBuilder out, final String text) {
        final String normalized = text.replace("\r\n", "\n").replace('\r', '\n').stripTrailing();
        final String fence = normalized.contains("```") ? "~~~~" : "```";
        out.append(fence)
                .append('\n')
                .append(normalized)
                .append('\n')
                .append(fence)
                .append('\n');
    }

    private static void appendCheckpointQuote(final StringBuilder out, final int steps, final String labels) {
        out.append("> Checkpoint: ").append(steps).append(steps == 1 ? " step" : " steps");
        if (!labels.isBlank()) {
            out.append(" (").append(labels.strip()).append(')');
        }
        out.append('\n');
    }

    private static String sanitizeStem(final String raw) {
        if (raw == null || raw.isBlank()) return "";
        String cleaned = raw.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ")
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^[.-]+|[.-]+$", "");
        if (cleaned.length() > MAX_FILE_STEM_LENGTH) {
            final int end = Character.isHighSurrogate(cleaned.charAt(MAX_FILE_STEM_LENGTH - 1))
                    ? MAX_FILE_STEM_LENGTH - 1
                    : MAX_FILE_STEM_LENGTH;
            cleaned = cleaned.substring(0, end).replaceAll("[.-]+$", "");
        }
        return cleaned;
    }
}

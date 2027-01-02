package dev.turboism.exportsettings.watermark;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves protected-export watermark templates and structured metadata into the canonical
 * payload string hashed into dual-channel forensic watermarks.
 *
 * <p>When no custom template is configured, {@link #DEFAULT_TEMPLATE} combines the export UTC
 * timestamp with the model GUID. Structured fields ({@code author}, {@code recipient},
 * {@code note}) substitute matching placeholders or append deterministically when omitted from
 * the template.</p>
 */
public final class ProtectedExportWatermarkTemplate {

    /** Default watermark payload template combining export timestamp and model GUID. */
    public static final String DEFAULT_TEMPLATE = "%time%-%guid%";

    /** Placeholder expanding to the UTC export timestamp ({@code yyyy-MM-dd'T'HH:mm:ss'Z'}). */
    public static final String TOKEN_TIME = "%time%";

    /** Placeholder expanding to the UTC export date ({@code yyyy-MM-dd}). */
    public static final String TOKEN_DATE = "%date%";

    /** Placeholder expanding to the model GUID (or fallback seed when absent). */
    public static final String TOKEN_GUID = "%guid%";

    /** Placeholder expanding to the model file stem without extension. */
    public static final String TOKEN_MODEL = "%model%";

    /** Placeholder expanding to the configured author or studio identifier. */
    public static final String TOKEN_AUTHOR = "%author%";

    /** Placeholder expanding to the configured recipient or order identifier. */
    public static final String TOKEN_RECIPIENT = "%recipient%";

    /** Placeholder expanding to optional additional notes or distribution channel metadata. */
    public static final String TOKEN_NOTE = "%note%";

    /** Ordered list of supported placeholder tokens for UI hints and validation. */
    public static final String PLACEHOLDER_SUMMARY = "%time%, %date%, %guid%, %model%, %author%, %recipient%, %note%";

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("%([a-zA-Z]+)%");
    private static final DateTimeFormatter UTC_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter UTC_DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
    private static final String KEY_TIME = "time";
    private static final String KEY_DATE = "date";
    private static final String KEY_GUID = "guid";
    private static final String KEY_MODEL = "model";
    private static final String KEY_AUTHOR = "author";
    private static final String KEY_RECIPIENT = "recipient";
    private static final String KEY_NOTE = "note";
    private static final String FIELD_SEPARATOR = "|";
    private static final char FIELD_KEY_VALUE_SEPARATOR = '=';
    private static final String DEFAULT_SEPARATOR = "-";
    private static final String CMO3_EXTENSION = ".cmo3";
    private static final int BUFFER_HEADROOM = 64;

    private ProtectedExportWatermarkTemplate() {}

    /**
     * Input metadata captured for one protected-export session.
     *
     * @param exportedAt the exported at
     * @param modelGuid the model guid
     * @param modelName the model name
     * @param author the author
     * @param recipient the recipient
     * @param note the note
     */
    public record Context(
            Instant exportedAt, String modelGuid, String modelName, String author, String recipient, String note) {

        /**
         * Normalizes null inputs so template expansion stays deterministic.
         *
         * @param exportedAt the exported at
         * @param modelGuid the model guid
         * @param modelName the model name
         * @param author the author
         * @param recipient the recipient
         * @param note the note
         */
        public Context {
            exportedAt = exportedAt == null ? Instant.now() : exportedAt;
            modelGuid = sanitize(modelGuid);
            modelName = sanitize(modelName);
            author = sanitize(author);
            recipient = sanitize(recipient);
            note = sanitize(note);
        }
    }

    /**
     * Resolved watermark payload string and flag classification for embedding and ledger recording.
     *
     * @param template the template
     * @param resolvedText the resolved text
     * @param flags the flags
     * @param exportedAtIso the exported at iso
     */
    public record ResolvedPayload(String template, String resolvedText, int flags, String exportedAtIso) {
        /**
         * Validates required fields of a resolved watermark payload.
         *
         * @param template the template
         * @param resolvedText the resolved text
         * @param flags the flags
         * @param exportedAtIso the exported at iso
         */
        public ResolvedPayload {
            template = Objects.requireNonNull(template, "template");
            resolvedText = Objects.requireNonNull(resolvedText, "resolvedText");
            exportedAtIso = Objects.requireNonNull(exportedAtIso, "exportedAtIso");
        }
    }

    /**
     * Expands {@code rawTemplate} against {@code context} and appends any non-blank structured
     * fields not explicitly referenced by a placeholder.
     *
     * @param rawTemplate the raw template
     * @param context the context
     * @return the resolve
     */
    public static ResolvedPayload resolve(final String rawTemplate, final Context context) {
        Objects.requireNonNull(context, "context");
        final String effectiveTemplate =
                (rawTemplate == null || rawTemplate.isBlank()) ? DEFAULT_TEMPLATE : rawTemplate.strip();
        final String timestamp = UTC_TIMESTAMP.format(context.exportedAt());
        final String date = UTC_DATE.format(context.exportedAt());

        boolean authorReferenced = false;
        boolean recipientReferenced = false;
        boolean noteReferenced = false;

        final Matcher matcher = PLACEHOLDER_PATTERN.matcher(effectiveTemplate);
        final StringBuilder expanded = new StringBuilder(effectiveTemplate.length() + BUFFER_HEADROOM);
        while (matcher.find()) {
            final String tokenName = matcher.group(1).toLowerCase(Locale.ROOT);
            final String replacement;
            switch (tokenName) {
                case KEY_TIME -> replacement = timestamp;
                case KEY_DATE -> replacement = date;
                case KEY_GUID -> replacement = context.modelGuid();
                case KEY_MODEL -> replacement = context.modelName();
                case KEY_AUTHOR -> {
                    authorReferenced = true;
                    replacement = context.author();
                }
                case KEY_RECIPIENT -> {
                    recipientReferenced = true;
                    replacement = context.recipient();
                }
                case KEY_NOTE -> {
                    noteReferenced = true;
                    replacement = context.note();
                }
                default -> replacement = matcher.group(0);
            }
            matcher.appendReplacement(expanded, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(expanded);

        if (!authorReferenced && !context.author().isEmpty()) {
            appendField(expanded, KEY_AUTHOR, context.author());
        }
        if (!recipientReferenced && !context.recipient().isEmpty()) {
            appendField(expanded, KEY_RECIPIENT, context.recipient());
        }
        if (!noteReferenced && !context.note().isEmpty()) {
            appendField(expanded, KEY_NOTE, context.note());
        }

        String resolved = expanded.toString().strip();
        if (resolved.isEmpty()) {
            resolved = context.modelGuid().isEmpty() ? timestamp : timestamp + DEFAULT_SEPARATOR + context.modelGuid();
        }

        final boolean defaultTemplateOnly = effectiveTemplate.equalsIgnoreCase(DEFAULT_TEMPLATE);
        final boolean hasDistributionMetadata = !defaultTemplateOnly
                || !context.recipient().isEmpty()
                || !context.note().isEmpty();
        final int flags = hasDistributionMetadata
                ? ProtectedExportWatermark.FLAG_RECIPIENT
                : ProtectedExportWatermark.FLAG_AUTHORSHIP;

        return new ResolvedPayload(effectiveTemplate, resolved, flags, timestamp);
    }

    /**
     * Expands supported placeholders in {@code rawTemplate} without appending unreferenced
     * structured fields, keeping visible texture-watermark labels concise.
     *
     * @param rawTemplate the raw template
     * @param context the context
     * @param fallbackTemplate the fallback template
     * @return the expand placeholders only
     */
    public static String expandPlaceholdersOnly(
            final String rawTemplate, final Context context, final String fallbackTemplate) {
        Objects.requireNonNull(context, "context");
        final String fallback =
                (fallbackTemplate == null || fallbackTemplate.isBlank()) ? DEFAULT_TEMPLATE : fallbackTemplate.strip();
        final String effectiveTemplate =
                (rawTemplate == null || rawTemplate.isBlank()) ? fallback : rawTemplate.strip();
        final String timestamp = UTC_TIMESTAMP.format(context.exportedAt());
        final String date = UTC_DATE.format(context.exportedAt());
        final String expanded = substitutePlaceholders(effectiveTemplate, context, timestamp, date)
                .strip();
        if (!expanded.isEmpty()) {
            return expanded;
        }
        return substitutePlaceholders(fallback, context, timestamp, date).strip();
    }

    private static String substitutePlaceholders(
            final String template, final Context context, final String timestamp, final String date) {
        final Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
        final StringBuilder out = new StringBuilder(template.length() + BUFFER_HEADROOM);
        while (matcher.find()) {
            final String tokenName = matcher.group(1).toLowerCase(Locale.ROOT);
            final String replacement =
                    switch (tokenName) {
                        case KEY_TIME -> timestamp;
                        case KEY_DATE -> date;
                        case KEY_GUID -> context.modelGuid();
                        case KEY_MODEL -> context.modelName();
                        case KEY_AUTHOR -> context.author();
                        case KEY_RECIPIENT -> context.recipient();
                        case KEY_NOTE -> context.note();
                        default -> matcher.group(0);
                    };
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Strips a trailing {@code .cmo3} extension from a filename for {@link #TOKEN_MODEL}.
     *
     * @param fileName the file name
     * @return the model stem
     */
    public static String modelStem(final String fileName) {
        final String clean = sanitize(fileName);
        if (clean.toLowerCase(Locale.ROOT).endsWith(CMO3_EXTENSION)) {
            return clean.substring(0, clean.length() - CMO3_EXTENSION.length());
        }
        return clean;
    }

    private static void appendField(final StringBuilder out, final String key, final String value) {
        if (out.length() > 0) {
            out.append(FIELD_SEPARATOR);
        }
        out.append(key).append(FIELD_KEY_VALUE_SEPARATOR).append(value);
    }

    private static String sanitize(final String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace('\r', ' ').replace('\n', ' ').strip();
    }
}

package dev.turboism.exportsettings.watermark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Local append-only forensic watermark ledger stored under the plugin's private data directory.
 *
 * <p>Records non-secret metadata for published protected exports so creators can trace dynamic
 * timestamped watermarks back to their exact export event during offline inspection. Never
 * persists {@code watermarkSecret} and never writes into published model directories.</p>
 */
public final class ProtectedExportWatermarkLedger {

    /** Ledger file name stored under the protected-export plugin's data root. */
    public static final String LEDGER_FILE_NAME = "watermark-ledger.jsonl";

    private static final int MAX_ENTRIES = 2_000;
    private static final long MAX_LEDGER_BYTES = 2L * 1024L * 1024L;
    private static final int MAX_FIELD_CHARS = 512;
    private static final String FIELD_TAG = "tag";
    private static final String FIELD_FLAGS = "flags";
    private static final String FIELD_EXPORTED_AT = "exportedAt";
    private static final String FIELD_MODEL_NAME = "modelName";
    private static final String FIELD_MODEL_GUID = "modelGuid";
    private static final String FIELD_AUTHOR = "author";
    private static final String FIELD_RECIPIENT = "recipient";
    private static final String FIELD_NOTE = "note";
    private static final String FIELD_TEMPLATE = "template";
    private static final String FIELD_RESOLVED_PAYLOAD = "resolvedPayload";
    private static final ObjectMapper JSON = RuntimeJson.standard();
    private static final Object LOCK = new Object();

    private ProtectedExportWatermarkLedger() {}

    /**
     * One recorded protected-export watermark publication entry (strictly secret-free).
     *
     * @param tagHex the tag hex
     * @param flags the flags
     * @param exportedAt the exported at
     * @param modelName the model name
     * @param modelGuid the model guid
     * @param author the author
     * @param recipient the recipient
     * @param note the note
     * @param template the template
     * @param resolvedPayload the resolved payload
     */
    public record Entry(
            String tagHex,
            int flags,
            String exportedAt,
            String modelName,
            String modelGuid,
            String author,
            String recipient,
            String note,
            String template,
            String resolvedPayload) {

        /**
         * Normalizes and bounds all fields before persistence.
         *
         * @param tagHex the tag hex
         * @param flags the flags
         * @param exportedAt the exported at
         * @param modelName the model name
         * @param modelGuid the model guid
         * @param author the author
         * @param recipient the recipient
         * @param note the note
         * @param template the template
         * @param resolvedPayload the resolved payload
         */
        public Entry {
            tagHex = bound(tagHex).toLowerCase(Locale.ROOT);
            exportedAt = bound(exportedAt);
            modelName = bound(modelName);
            modelGuid = bound(modelGuid);
            author = bound(author);
            recipient = bound(recipient);
            note = bound(note);
            template = bound(template);
            resolvedPayload = bound(resolvedPayload);
        }
    }

    /**
     * Atomically appends {@code entry} to the private ledger under {@code pluginDataDir}.
     *
     * @param pluginDataDir the plugin data dir
     * @param entry the entry
     * @throws java.io.IOException if an error occurs
     */
    public static void append(final Path pluginDataDir, final Entry entry) throws IOException {
        Objects.requireNonNull(pluginDataDir, "pluginDataDir");
        Objects.requireNonNull(entry, "entry");
        if (entry.tagHex().isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            final Path root = pluginDataDir.toAbsolutePath().normalize();
            Files.createDirectories(root);
            final Path ledger = root.resolve(LEDGER_FILE_NAME).normalize();
            if (!ledger.startsWith(root)) {
                throw new IOException("watermark ledger path escaped plugin data root");
            }
            if (Files.exists(ledger, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(ledger)) {
                throw new IOException("refusing to write symlinked watermark ledger");
            }

            final List<String> lines = new ArrayList<>();
            if (Files.isRegularFile(ledger, LinkOption.NOFOLLOW_LINKS) && Files.size(ledger) <= MAX_LEDGER_BYTES) {
                for (String existing : Files.readAllLines(ledger, StandardCharsets.UTF_8)) {
                    if (!existing.isBlank()) {
                        lines.add(existing);
                    }
                }
            }
            lines.add(serialize(entry));
            final int start = Math.max(0, lines.size() - MAX_ENTRIES);
            final StringBuilder content = new StringBuilder();
            for (int i = start; i < lines.size(); i++) {
                content.append(lines.get(i)).append('\n');
            }
            DurableFile.at(ledger)
                    .withOptions(WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED))
                    .replace(content.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Returns every ledger entry matching {@code tagHex}, ordered oldest to newest.
     *
     * @param pluginDataDir the plugin data dir
     * @param tagHex the tag hex
     * @return the by tag
     * @throws java.io.IOException if an error occurs
     */
    public static List<Entry> findByTag(final Path pluginDataDir, final String tagHex) throws IOException {
        if (pluginDataDir == null || tagHex == null || tagHex.isBlank()) {
            return List.of();
        }
        final Path root = pluginDataDir.toAbsolutePath().normalize();
        final Path ledger = root.resolve(LEDGER_FILE_NAME).normalize();
        if (!ledger.startsWith(root)
                || !Files.isRegularFile(ledger, LinkOption.NOFOLLOW_LINKS)
                || Files.size(ledger) > MAX_LEDGER_BYTES) {
            return List.of();
        }
        final String target = tagHex.strip().toLowerCase(Locale.ROOT);
        final List<Entry> matches = new ArrayList<>();
        for (String line : Files.readAllLines(ledger, StandardCharsets.UTF_8)) {
            if (line.isBlank()) {
                continue;
            }
            final Entry parsed = parseLine(line);
            if (parsed != null && target.equals(parsed.tagHex())) {
                matches.add(parsed);
            }
        }
        return List.copyOf(matches);
    }

    private static String serialize(final Entry entry) throws IOException {
        final ObjectNode node = JSON.createObjectNode();
        node.put(FIELD_TAG, entry.tagHex());
        node.put(FIELD_FLAGS, entry.flags());
        node.put(FIELD_EXPORTED_AT, entry.exportedAt());
        node.put(FIELD_MODEL_NAME, entry.modelName());
        node.put(FIELD_MODEL_GUID, entry.modelGuid());
        node.put(FIELD_AUTHOR, entry.author());
        node.put(FIELD_RECIPIENT, entry.recipient());
        node.put(FIELD_NOTE, entry.note());
        node.put(FIELD_TEMPLATE, entry.template());
        node.put(FIELD_RESOLVED_PAYLOAD, entry.resolvedPayload());
        return JSON.writeValueAsString(node);
    }

    private static Entry parseLine(final String line) {
        try {
            final JsonNode node = JSON.readTree(line);
            if (node == null || !node.isObject()) {
                return null;
            }
            return new Entry(
                    node.path(FIELD_TAG).asText(""),
                    node.path(FIELD_FLAGS).asInt(0),
                    node.path(FIELD_EXPORTED_AT).asText(""),
                    node.path(FIELD_MODEL_NAME).asText(""),
                    node.path(FIELD_MODEL_GUID).asText(""),
                    node.path(FIELD_AUTHOR).asText(""),
                    node.path(FIELD_RECIPIENT).asText(""),
                    node.path(FIELD_NOTE).asText(""),
                    node.path(FIELD_TEMPLATE).asText(""),
                    node.path(FIELD_RESOLVED_PAYLOAD).asText(""));
        } catch (IOException ignored) {
            return null;
        }
    }

    private static String bound(final String raw) {
        if (raw == null) {
            return "";
        }
        final String cleaned = raw.replace('\r', ' ').replace('\n', ' ').strip();
        return cleaned.length() > MAX_FIELD_CHARS ? cleaned.substring(0, MAX_FIELD_CHARS) : cleaned;
    }
}

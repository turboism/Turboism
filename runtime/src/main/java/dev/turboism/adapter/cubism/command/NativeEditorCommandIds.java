package dev.turboism.adapter.cubism.command;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.command.EditorCommand;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-only exact native identifiers; never exposed through the SDK.
 *
 * <p>Loaded once at class initialization from the externalized JSON resource {@value
 * #RESOURCE_PATH} so native command identifiers are never hardcoded in Java source.
 */
public final class NativeEditorCommandIds {

    /** Classpath resource path for the externalized native editor command identifier catalog. */
    public static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/command/native-editor-command-ids.json";

    private static final String EXPECTED_FORMAT = "turboism.native-editor-command-ids/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;

    private static final Catalog CATALOG = load();
    private static final Map<EditorCommand, String> IDS = CATALOG.ids();
    private static final Map<String, EditorCommand> BY_NATIVE_ID = CATALOG.byNativeId();

    static String id(final EditorCommand command) {
        return IDS.get(Objects.requireNonNull(command, "command"));
    }

    /**
     * Resolves a host native command identifier (such as {@code "CMD_SAVE"} from a Swing menu
     * item's action command) to its stable SDK {@link EditorCommand}, if mapped.
     *
     * @param nativeId raw native command id, may be {@code null} or blank
     * @return the matching {@link EditorCommand}, or empty if unrecognized
     */
    public static Optional<EditorCommand> commandForNativeId(final String nativeId) {
        if (nativeId == null || nativeId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_NATIVE_ID.get(nativeId.trim()));
    }

    /**
     * Resolves a host native command identifier to its canonical {@link EditorCommand#id()}, or
     * {@code ""} if unrecognized.
     *
     * @param nativeId raw native command id, may be {@code null} or blank
     * @return canonical editor command id, or empty string if unrecognized
     */
    public static String commandIdForNativeId(final String nativeId) {
        return commandForNativeId(nativeId).map(EditorCommand::id).orElse("");
    }

    private static Catalog load() {
        try (InputStream stream = NativeEditorCommandIds.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return Catalog.empty();
            }
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            if (!isValidHeader(root)) {
                return Catalog.empty();
            }
            return parseCommands(root.get("commands"));
        } catch (final IOException | IllegalArgumentException ignored) {
            return Catalog.empty();
        }
    }

    private static boolean isValidHeader(final JsonNode root) {
        if (root == null || !root.isObject()) {
            return false;
        }
        final JsonNode format = root.get("format");
        final JsonNode schemaVersion = root.get("schemaVersion");
        final JsonNode commands = root.get("commands");
        return format != null
                && EXPECTED_FORMAT.equals(format.asText())
                && schemaVersion != null
                && schemaVersion.isInt()
                && schemaVersion.asInt() == EXPECTED_SCHEMA_VERSION
                && commands != null
                && commands.isObject();
    }

    private static Catalog parseCommands(final JsonNode commandsNode) {
        final EnumMap<EditorCommand, String> byCommand = new EnumMap<>(EditorCommand.class);
        final Map<String, EditorCommand> byNative = new LinkedHashMap<>();
        final Iterator<Map.Entry<String, JsonNode>> fields = commandsNode.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            final String commandName = entry.getKey();
            final JsonNode valueNode = entry.getValue();
            if (valueNode == null || !valueNode.isTextual()) {
                return Catalog.empty();
            }
            final String nativeId = valueNode.asText().trim();
            if (nativeId.isEmpty() || byNative.containsKey(nativeId)) {
                return Catalog.empty();
            }
            final EditorCommand command = EditorCommand.valueOf(commandName);
            if (byCommand.put(command, nativeId) != null) {
                return Catalog.empty();
            }
            byNative.put(nativeId, command);
        }
        return new Catalog(Map.copyOf(byCommand), Map.copyOf(byNative));
    }

    private record Catalog(Map<EditorCommand, String> ids, Map<String, EditorCommand> byNativeId) {
        private static Catalog empty() {
            return new Catalog(Map.of(), Map.of());
        }
    }

    private NativeEditorCommandIds() {}
}

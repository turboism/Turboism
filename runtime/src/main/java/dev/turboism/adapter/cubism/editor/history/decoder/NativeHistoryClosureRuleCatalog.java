package dev.turboism.adapter.cubism.editor.history.decoder;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.CubismOperation;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable JSON-driven catalog for passive, read-only classification of {@code LambdaUndo} and
 * {@code UUUndo$LocalSimpleUndoImpl} closure metadata across reviewed Cubism Editor versions.
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/editor-history-closure-rules.json}. Fails
 * closed to an empty catalog if the resource cannot be parsed so runtime history decoding never
 * throws on startup and safely falls back to {@code DOCUMENT} / {@code EXECUTE_EDITOR_COMMAND}.</p>
 */
public final class NativeHistoryClosureRuleCatalog {

    private static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/editor-history-closure-rules.json";
    private static final String EXPECTED_FORMAT = "turboism.editor-history-closure-rules/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final NativeHistoryClosureRuleCatalog INSTANCE = load();

    private final boolean loaded;
    private final List<ClosureRule> rules;

    private NativeHistoryClosureRuleCatalog(final boolean loaded, final List<ClosureRule> rules) {
        this.loaded = loaded;
        this.rules = List.copyOf(rules);
    }

    /**
     * Returns the singleton catalog loaded from the bundled JSON resource.
     *
     * @return the immutable closure rule catalog instance
     */
    public static NativeHistoryClosureRuleCatalog instance() {
        return INSTANCE;
    }

    /**
     * Reports whether the bundled declarative JSON catalog loaded cleanly.
     *
     * @return {@code true} if the bundled catalog parsed without errors
     */
    public boolean isLoaded() {
        return loaded;
    }

    /**
     * Returns all declared closure classification rules.
     *
     * @return immutable list of declared closure rules
     */
    public List<ClosureRule> rules() {
        return rules;
    }

    /**
     * Looks up the first matching closure rule for an undo entry kind, admitted Cubism version,
     * and closure internal class name.
     */
    Optional<ClosureRule> match(
            final EntryKind entryKind, final String admittedVersion, final String closureInternalName) {
        if (entryKind == null
                || admittedVersion == null
                || closureInternalName == null
                || closureInternalName.isBlank()) {
            return Optional.empty();
        }
        final SemanticVersion version = SemanticVersion.parse(admittedVersion);
        if (version == null) {
            return Optional.empty();
        }
        for (final ClosureRule rule : rules) {
            if (rule.entryKind() != entryKind) {
                continue;
            }
            for (final VersionRange range : rule.versionRanges()) {
                if (range.contains(version) && range.closureClasses().contains(closureInternalName)) {
                    return Optional.of(rule);
                }
            }
        }
        return Optional.empty();
    }

    /** Parses a closure rule catalog from raw JSON text (used by unit tests). */
    static NativeHistoryClosureRuleCatalog parse(final String json) {
        try {
            return parseNode(RuntimeJson.strict().readTree(json));
        } catch (IOException | RuntimeException ignored) {
            return empty();
        }
    }

    private static NativeHistoryClosureRuleCatalog load() {
        try (InputStream stream = NativeHistoryClosureRuleCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return empty();
            }
            return parseNode(RuntimeJson.strict().readTree(stream));
        } catch (IOException | RuntimeException ignored) {
            return empty();
        }
    }

    private static NativeHistoryClosureRuleCatalog parseNode(final JsonNode root) {
        if (!EXPECTED_FORMAT.equals(root.path("format").asText(""))
                || root.path("schemaVersion").asInt(-1) != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported closure rule catalog format or schemaVersion");
        }
        final List<ClosureRule> parsedRules = new ArrayList<>();
        for (final JsonNode node : root.path("rules")) {
            final List<String> capturedFields = new ArrayList<>();
            for (final JsonNode fieldNode : node.path("capturedTargetFields")) {
                final String fieldName = fieldNode.asText("");
                if (!fieldName.isBlank()) {
                    capturedFields.add(fieldName);
                }
            }
            final List<VersionRange> versionRanges = new ArrayList<>();
            for (final JsonNode rangeNode : node.path("versionRanges")) {
                final SemanticVersion minVersion = SemanticVersion.parseRequired(text(rangeNode, "minVersion"));
                final SemanticVersion maxVersion = SemanticVersion.parseRequired(text(rangeNode, "maxVersion"));
                if (minVersion.compareTo(maxVersion) > 0) {
                    throw new IllegalArgumentException("Invalid version range: minVersion > maxVersion");
                }
                final Set<String> closureClasses = new LinkedHashSet<>();
                for (final JsonNode clsNode : rangeNode.path("closureClasses")) {
                    final String internalName = clsNode.asText("");
                    if (!internalName.isBlank()) {
                        closureClasses.add(internalName);
                    }
                }
                if (closureClasses.isEmpty()) {
                    throw new IllegalArgumentException("Empty closureClasses in version range");
                }
                versionRanges.add(new VersionRange(minVersion, maxVersion, Set.copyOf(closureClasses)));
            }
            if (versionRanges.isEmpty()) {
                throw new IllegalArgumentException("Missing versionRanges for rule");
            }
            parsedRules.add(new ClosureRule(
                    text(node, "id"),
                    EntryKind.valueOf(text(node, "entryKind")),
                    text(node, "targetType"),
                    text(node, "fallbackId"),
                    text(node, "property"),
                    CubismOperation.valueOf(text(node, "operation")),
                    List.copyOf(capturedFields),
                    List.copyOf(versionRanges)));
        }
        return new NativeHistoryClosureRuleCatalog(true, parsedRules);
    }

    private static NativeHistoryClosureRuleCatalog empty() {
        return new NativeHistoryClosureRuleCatalog(false, List.of());
    }

    private static String text(final JsonNode node, final String field) {
        final JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing required text field: " + field);
        }
        return value.asText();
    }

    /** Host undo entry kind matched by a closure classification rule. */
    public enum EntryKind {
        /** {@code com.live2d.cubism.doc.model.undo.LambdaUndo} closure-backed undo entry. */
        LAMBDA_UNDO,
        /** {@code com.live2d.util.UUUndo$LocalSimpleUndoImpl} closure-backed undo entry. */
        LOCAL_SIMPLE_UNDO
    }

    /** One declarative closure classification rule. */
    public record ClosureRule(
            String id,
            EntryKind entryKind,
            String targetType,
            String fallbackId,
            String property,
            CubismOperation operation,
            List<String> capturedTargetFields,
            List<VersionRange> versionRanges) {}

    /** Inclusive Cubism Editor version range mapped to obfuscated closure internal names. */
    public record VersionRange(SemanticVersion minVersion, SemanticVersion maxVersion, Set<String> closureClasses) {
        boolean contains(final SemanticVersion version) {
            return version.compareTo(minVersion) >= 0 && version.compareTo(maxVersion) <= 0;
        }
    }

    /** Parsed {@code major.minor.patch} Cubism Editor version tuple. */
    public record SemanticVersion(int major, int minor, int patch) implements Comparable<SemanticVersion> {

        static SemanticVersion parse(final String text) {
            if (text == null || text.isBlank()) {
                return null;
            }
            final String[] parts = text.strip().split("\\.");
            if (parts.length != 3) {
                return null;
            }
            try {
                return new SemanticVersion(
                        Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        static SemanticVersion parseRequired(final String text) {
            final SemanticVersion parsed = parse(text);
            if (parsed == null) {
                throw new IllegalArgumentException("Invalid semantic version: " + text);
            }
            return parsed;
        }

        @Override
        public int compareTo(final SemanticVersion other) {
            int cmp = Integer.compare(major, other.major);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(minor, other.minor);
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(patch, other.patch);
        }
    }
}

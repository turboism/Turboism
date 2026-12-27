package dev.turboism.plugin.mcp.support;

import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads the derived 21-version Cubism capability and operation-step matrix bundled with the MCP
 * plugin ({@value #RESOURCE}).
 *
 * <p>The matrix is generated offline by {@code scripts/derive_mcp_version_matrix.py} from
 * {@code compatibility/cubism/reviewed-releases.json}, {@code verification-src/*.json},
 * {@code version-boundaries.json}, and {@code target-classes/*.json}, eliminating hand-maintained
 * version lists in Java tool registrations.</p>
 */
public final class McpVersionMatrix {

    /** Classpath resource location for the derived MCP version matrix JSON. */
    public static final String RESOURCE = "META-INF/turboism/mcp-version-matrix.json";

    private static final String FORMAT = "turboism.mcp-version-matrix/v1";

    private final List<String> reviewedVersions;
    private final Map<String, List<String>> capabilities;
    private final Map<String, List<String>> operationSteps;

    private McpVersionMatrix(
            final List<String> reviewedVersions,
            final Map<String, List<String>> capabilities,
            final Map<String, List<String>> operationSteps) {
        this.reviewedVersions = reviewedVersions;
        this.capabilities = capabilities;
        this.operationSteps = operationSteps;
    }

    /**
     * Returns all reviewed Cubism versions declared by the bundled version matrix.
     *
     * @return immutable list of reviewed Cubism versions
     */
    public static List<String> reviewedVersions() {
        return Holder.INSTANCE.reviewedVersions;
    }

    /**
     * Returns the supported Cubism versions for the given capability identifier.
     *
     * @param capabilityId capability identifier in the version matrix
     * @return immutable list of supported Cubism versions
     */
    public static List<String> capability(final String capabilityId) {
        final String checked =
                Objects.requireNonNull(capabilityId, "capabilityId").strip();
        final List<String> versions = Holder.INSTANCE.capabilities.get(checked);
        if (versions == null || versions.isEmpty()) {
            throw new IllegalArgumentException("Unknown MCP version-matrix capability: " + checked);
        }
        return versions;
    }

    /**
     * Returns the supported Cubism versions for the given operation-step key.
     *
     * @param stepKey operation-step key in the version matrix
     * @return immutable list of supported Cubism versions
     */
    public static List<String> operationStep(final String stepKey) {
        final String checked = Objects.requireNonNull(stepKey, "stepKey").strip();
        final List<String> versions = Holder.INSTANCE.operationSteps.get(checked);
        if (versions == null || versions.isEmpty()) {
            throw new IllegalArgumentException("Unknown MCP version-matrix operation step: " + checked);
        }
        return versions;
    }

    /**
     * Returns the full map of capability identifiers to supported Cubism versions.
     *
     * @return immutable map of capability version lists
     */
    public static Map<String, List<String>> allCapabilities() {
        return Holder.INSTANCE.capabilities;
    }

    /**
     * Returns the full map of operation-step keys to supported Cubism versions.
     *
     * @return immutable map of operation-step version lists
     */
    public static Map<String, List<String>> allOperationSteps() {
        return Holder.INSTANCE.operationSteps;
    }

    private static McpVersionMatrix load() {
        try (InputStream input = McpVersionMatrix.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("MCP version matrix resource is missing: " + RESOURCE);
            }
            final Map<String, ?> root = Json.parseObject(input.readAllBytes());
            if (!FORMAT.equals(root.get("format"))) {
                throw new IllegalStateException("Unsupported MCP version matrix format: " + root.get("format"));
            }
            if (!(root.get("schemaVersion") instanceof Number version) || version.intValue() != 1) {
                throw new IllegalStateException("Unsupported MCP version matrix schemaVersion");
            }
            final List<String> reviewed = stringList(root.get("reviewedVersions"), "reviewedVersions");
            if (reviewed.isEmpty()) {
                throw new IllegalStateException("MCP version matrix reviewedVersions must not be empty");
            }
            final Map<String, List<String>> caps = versionMap(root.get("capabilities"), "capabilities", reviewed);
            final Map<String, List<String>> steps = versionMap(root.get("operationSteps"), "operationSteps", reviewed);
            return new McpVersionMatrix(reviewed, caps, steps);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read MCP version matrix resource", failure);
        }
    }

    private static Map<String, List<String>> versionMap(
            final Object value, final String field, final List<String> reviewed) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalStateException(field + " must be a JSON object");
        }
        final Map<String, List<String>> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key) || key.isBlank()) {
                throw new IllegalStateException(field + " key must be a non-blank string");
            }
            final List<String> versions = stringList(entry.getValue(), field + "." + key);
            if (!reviewed.containsAll(versions)) {
                throw new IllegalStateException(field + "." + key + " contains unreviewed versions");
            }
            result.put(key, versions);
        }
        return Collections.unmodifiableMap(result);
    }

    private static List<String> stringList(final Object value, final String field) {
        if (!(value instanceof List<?> raw)) {
            throw new IllegalStateException(field + " must be a JSON array");
        }
        return raw.stream()
                .map(item -> {
                    if (!(item instanceof String text) || text.isBlank()) {
                        throw new IllegalStateException(field + " must contain non-blank strings");
                    }
                    return text;
                })
                .toList();
    }

    private static final class Holder {
        private static final McpVersionMatrix INSTANCE = load();
    }
}

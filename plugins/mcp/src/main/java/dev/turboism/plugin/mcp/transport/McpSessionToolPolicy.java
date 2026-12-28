package dev.turboism.plugin.mcp.transport;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable session-scoped MCP tool exposure and boundary policy bound at {@code initialize}.
 *
 * @param shape the tool exposure shape ({@code minimal}, {@code grouped}, or {@code flat})
 * @param scope the capability scope preset
 * @param strictScope whether out-of-scope tool calls must be rejected at execution time
 */
public record McpSessionToolPolicy(McpToolShape shape, McpCapabilityScope scope, boolean strictScope) {

    /** Default backward-compatible session policy: flat full catalog, all capabilities, non-strict. */
    public static final McpSessionToolPolicy DEFAULT =
            new McpSessionToolPolicy(McpToolShape.FLAT, McpCapabilityScope.ALL, false);

    /**
     * Validates non-null shape and scope components.
     *
     * @param shape the tool exposure shape
     * @param scope the capability scope preset
     * @param strictScope whether strict scope enforcement is active
     */
    public McpSessionToolPolicy {
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(scope, "scope");
    }

    /**
     * Parses a strict-scope header or CLI flag value into a boolean.
     *
     * <p>A {@code null} or blank value defaults to {@code false}.</p>
     *
     * @param raw the raw header value
     * @return {@code true} or {@code false}
     * @throws IllegalArgumentException if the value is neither {@code true} nor {@code false}
     */
    public static boolean parseStrictScope(final String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw new IllegalArgumentException(
                "Unsupported strict scope value: '" + raw.strip() + "' (expected true or false)");
    }

    /**
     * Parses session tool policy values from raw HTTP headers.
     *
     * @param rawShape the raw {@code X-Turboism-Tool-Shape} header value
     * @param rawScope the raw {@code X-Turboism-Tool-Scope} header value
     * @param rawStrictScope the raw {@code X-Turboism-Strict-Scope} header value
     * @return the validated session tool policy
     * @throws IllegalArgumentException if any header value is invalid
     */
    public static McpSessionToolPolicy parse(
            final String rawShape, final String rawScope, final String rawStrictScope) {
        return new McpSessionToolPolicy(
                McpToolShape.parse(rawShape), McpCapabilityScope.parse(rawScope), parseStrictScope(rawStrictScope));
    }
}

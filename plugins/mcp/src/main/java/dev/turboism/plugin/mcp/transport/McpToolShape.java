package dev.turboism.plugin.mcp.transport;

import java.util.Locale;

/**
 * Orthogonal session-level MCP tool exposure shape negotiated at {@code initialize}.
 */
public enum McpToolShape {
    /** Minimal core read tools plus on-demand meta-discovery and generic dispatch tools. */
    MINIMAL("minimal"),
    /** Core direct tools, dynamically generated domain family tools, and on-demand meta-discovery tools. */
    GROUPED("grouped"),
    /** Full flat catalog of underlying tools (default for backward compatibility). */
    FLAT("flat");

    private final String wireName;

    McpToolShape(final String wireName) {
        this.wireName = wireName;
    }

    /**
     * Returns the canonical wire value for this tool shape.
     *
     * @return the lowercase wire name
     */
    public String wireName() {
        return wireName;
    }

    /**
     * Parses a wire header or CLI value into an {@link McpToolShape}.
     *
     * <p>A {@code null} or blank value defaults to {@link #FLAT} for backward compatibility.</p>
     *
     * @param raw the raw header or CLI value
     * @return the parsed tool shape
     * @throws IllegalArgumentException if the value is not a recognized tool shape
     */
    public static McpToolShape parse(final String raw) {
        if (raw == null || raw.isBlank()) {
            return FLAT;
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        for (final McpToolShape shape : values()) {
            if (shape.wireName.equals(normalized)) {
                return shape;
            }
        }
        throw new IllegalArgumentException(
                "Unsupported tool shape: '" + raw.strip() + "' (expected one of: minimal, grouped, flat)");
    }
}

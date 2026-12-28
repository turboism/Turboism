package dev.turboism.plugin.mcp.support;

/**
 * Shared MCP protocol and resource URI constants referenced by both transport and domain layers.
 */
public final class McpProtocolConstants {

    /** HTTP header requesting portable underscore tool names. */
    public static final String PORTABLE_HEADER = "X-Turboism-Portable-Names";

    /** HTTP header enforcing read-only access for MCP requests. */
    public static final String READ_ONLY_HEADER = "X-Turboism-Read-Only";

    /** HTTP header negotiating the session-level MCP tool exposure shape ({@code minimal}, {@code grouped}, or {@code flat}). */
    public static final String TOOL_SHAPE_HEADER = "X-Turboism-Tool-Shape";

    /** HTTP header negotiating the session-level MCP capability scope ({@code read_only}, {@code modeling}, {@code animation}, {@code authoring}, or {@code all}). */
    public static final String TOOL_SCOPE_HEADER = "X-Turboism-Tool-Scope";

    /** HTTP header enabling strict capability-scope enforcement for tool calls ({@code true} or {@code false}). */
    public static final String STRICT_SCOPE_HEADER = "X-Turboism-Strict-Scope";

    /** URI for the active model parameters resource. */
    public static final String PARAMETERS_URI = "turboism://active/model/parameters";

    /** Recovery hint included in stale-state resource errors. */
    public static final String STALE_RECOVERY_HINT = "Restart pagination from page 1 to obtain a fresh snapshotState.";

    /** Guide URI for the baseline modeling reference. */
    public static final String MODELING_REFERENCE = "turboism://guides/modeling-reference";

    /** Guide URI for advanced rigging reference. */
    public static final String ADVANCED_RIGGING_REFERENCE = "turboism://guides/advanced-rigging-reference";

    /** Guide URI for face and head refinement reference. */
    public static final String FACE_HEAD_REFINEMENT_REFERENCE = "turboism://guides/face-head-refinement-reference";

    /** Guide URI for Live2D concepts. */
    public static final String LIVE2D_CONCEPTS = "turboism://guides/live2d-concepts";

    /** Guide URI for Cubism 5 advanced features. */
    public static final String CUBISM5_ADVANCED_FEATURES = "turboism://guides/cubism5-advanced-features";

    /** Guide URI for Live2D animation reference. */
    public static final String LIVE2D_ANIMATION_REFERENCE = "turboism://guides/live2d-animation-reference";

    /** Guide URI for Turboism plugin development. */
    public static final String PLUGIN_DEVELOPMENT = "turboism://guides/plugin-development";

    private McpProtocolConstants() {}
}

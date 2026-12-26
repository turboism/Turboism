package dev.turboism.plugin.mcp.transport;
/** Execution boundary applied once for a standalone MCP invocation. */
public enum McpExecutionAffinity {
    /** Enum constant representing direct. */
    DIRECT,
    /** Enum constant representing ui thread. */
    UI_THREAD,
    /** Enum constant representing completion stage. */
    COMPLETION_STAGE
}

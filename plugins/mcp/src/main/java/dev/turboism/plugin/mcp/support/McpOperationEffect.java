package dev.turboism.plugin.mcp.support;
/** Observable side-effect class used for MCP transaction admission. */
public enum McpOperationEffect {
    /** Enum constant representing read. */
    READ,
    /** Enum constant representing undoable write. */
    UNDOABLE_WRITE,
    /** Enum constant representing history control. */
    HISTORY_CONTROL,
    /** Enum constant representing external side effect. */
    EXTERNAL_SIDE_EFFECT,
    /** Enum constant representing transaction control. */
    TRANSACTION_CONTROL
}

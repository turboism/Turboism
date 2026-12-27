package dev.turboism.plugin.mcp.support;

/** Base exception thrown when an MCP authoring operation requires an active model document. */
public class McpNoActiveModelException extends IllegalStateException {

    /** Creates a new {@code McpNoActiveModelException}. */
    public McpNoActiveModelException() {
        super();
    }
}

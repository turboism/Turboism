package dev.turboism.plugin.mcp.transport;

import java.util.List;
import java.util.Map;

/**
 * Transport-layer port for MCP tool discovery, lookup, and invocation.
 */
public interface McpToolDispatcher {

    /**
     * Returns advertised MCP tool definitions.
     *
     * @return immutable list of tool definition maps
     */
    List<Map<String, Object>> definitions();

    /**
     * Resolves a registered tool by canonical name.
     *
     * @param name canonical tool name
     * @return the registered tool metadata
     * @throws IllegalArgumentException if the tool name is unknown
     */
    McpRegisteredTool registration(String name);

    /**
     * Invokes a registered tool.
     *
     * @param name canonical tool name
     * @param arguments validated argument map
     * @return MCP tool response envelope
     */
    Map<String, Object> call(String name, Map<String, Object> arguments);

    /**
     * Reports whether a call should bypass write idempotency (for example, inline batch help).
     *
     * @param name canonical tool name
     * @param arguments raw call arguments
     * @return true if the invocation is read-only regardless of the tool's default effect
     */
    default boolean isReadOnlyCall(final String name, final Map<String, Object> arguments) {
        return false;
    }

    /** Exception thrown when tool call arguments violate the tool's input schema. */
    class SchemaMismatchException extends IllegalArgumentException {
        /**
         * Creates a new {@code SchemaMismatchException}.
         *
         * @param message validation failure message
         */
        public SchemaMismatchException(final String message) {
            super(message);
        }
    }
}

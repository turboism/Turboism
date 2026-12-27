package dev.turboism.plugin.mcp.transport;

import java.util.List;
import java.util.Map;

/**
 * Transport-layer port for MCP prompt listing and rendering.
 */
public interface McpPromptProvider {

    /**
     * Returns advertised prompt definitions.
     *
     * @return list of prompt definition maps
     */
    List<Map<String, Object>> definitions();

    /**
     * Renders a prompt by name.
     *
     * @param name prompt name
     * @param arguments prompt arguments
     * @return rendered prompt payload
     */
    Map<String, Object> get(String name, Map<String, Object> arguments);
}

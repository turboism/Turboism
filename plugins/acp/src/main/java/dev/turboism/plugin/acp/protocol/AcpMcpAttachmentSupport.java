package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpProjectAccess;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds MCP server attachment payloads for ACP sessions, including tool-shape flags. */
final class AcpMcpAttachmentSupport {

    static final String DEFAULT_MCP_TOOL_SHAPE = "grouped";
    private static final String SERVER_DEFAULT_TOOL_SHAPE = "server";
    private static final String TOOL_SHAPE_PREFIX = "--tool-shape=";
    private static final String PORTABLE_NAMES = "--portable-tool-names";
    private static final String ANTIGRAVITY_AGENT_NAME = "Antigravity ACP Server";

    private AcpMcpAttachmentSupport() {}

    static String normalizeToolShape(final String toolShape) {
        return toolShape == null || toolShape.isBlank() ? DEFAULT_MCP_TOOL_SHAPE : toolShape.strip();
    }

    static List<Object> mcpServers(
            final McpHttpConnection connection,
            final AcpClient.McpAttachment attachment,
            final Path directory,
            final String agentName,
            final String toolShape) {
        return switch (attachment) {
            case STDIO ->
                List.of(stdioMcpServer(connection.stdioLaunch().orElseThrow(), directory, agentName, toolShape));
            case HTTP_READ_ONLY -> List.of(httpMcpServer(connection));
            case NONE -> List.of();
        };
    }

    private static Map<String, Object> stdioMcpServer(
            final McpStdioLaunch launch, final Path directory, final String agentName, final String toolShape) {
        final LinkedHashMap<String, Object> server = new LinkedHashMap<>();
        server.put("name", "turboism");
        server.put("command", launch.command());
        final List<String> arguments = new ArrayList<>(launch.args());
        arguments.add(new AcpProjectAccess(directory).file().toString());
        if (ANTIGRAVITY_AGENT_NAME.equalsIgnoreCase(agentName)) arguments.add(PORTABLE_NAMES);
        if (toolShape != null && !toolShape.isBlank() && !SERVER_DEFAULT_TOOL_SHAPE.equalsIgnoreCase(toolShape)) {
            arguments.add(TOOL_SHAPE_PREFIX + toolShape);
        }
        server.put("args", arguments);
        server.put("env", List.of());
        return server;
    }

    private static Map<String, Object> httpMcpServer(final McpHttpConnection connection) {
        final LinkedHashMap<String, Object> server = new LinkedHashMap<>();
        server.put("type", "http");
        server.put("name", "turboism");
        server.put("url", connection.endpoint().toString());
        return server;
    }
}

package dev.turboism.plugin.mcp.ui;

import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure generator for ready-to-paste MCP client configuration snippets across supported AI clients.
 *
 * <p>Supports masked display views (replacing the bearer token with {@link #TOKEN_MASK}) and
 * unmasked copy views, injecting non-default {@link McpSessionToolPolicy} parameters as HTTP
 * headers or stdio bridge CLI arguments.</p>
 */
public final class McpClientConfigGenerator {

    /** Fixed visual mask substituted for bearer tokens in on-screen previews. */
    public static final String TOKEN_MASK = "••••••••••••••••";

    private static final String BRIDGE_FILE_NAME = "TurboismMcpBridge.java";
    private static final String SERVER_NAME = "turboism";
    private static final String TOOL_SHAPE_ARG_PREFIX = "--tool-shape=";
    private static final String TOOL_SCOPE_ARG_PREFIX = "--tool-scope=";
    private static final String STRICT_SCOPE_ARG = "--strict-scope";

    /** Supported MCP client configuration formats. */
    public enum ClientType {
        /** Claude Code CLI {@code claude mcp add --transport http} command. */
        CLAUDE_CODE,
        /** OpenAI Codex {@code [mcp_servers.turboism]} TOML configuration. */
        CODEX,
        /** Generic Streamable HTTP JSON configuration. */
        HTTP_JSON,
        /** Cross-platform Stdio bridge JSON configuration ({@code TurboismMcpBridge.java}). */
        STDIO
    }

    private McpClientConfigGenerator() {}

    /**
     * Generates a client configuration snippet for the given client type.
     *
     * @param client target client configuration format
     * @param endpoint loopback MCP HTTP endpoint URI
     * @param stateDir persistent MCP state directory containing {@code TurboismMcpBridge.java}
     * @param token bearer access token (may be {@code null} when unavailable)
     * @param policy desired session tool policy (defaults to {@link McpSessionToolPolicy#DEFAULT} when {@code null})
     * @param maskToken when {@code true}, substitutes {@link #TOKEN_MASK} for the bearer token
     * @return formatted configuration snippet, or an empty string when required connection inputs are unavailable
     */
    public static String generate(
            final ClientType client,
            final URI endpoint,
            final Path stateDir,
            final String token,
            final McpSessionToolPolicy policy,
            final boolean maskToken) {
        return generate(client, endpoint, stateDir, null, token, policy, maskToken);
    }

    /**
     * Generates a client configuration snippet with an optional prebuilt stdio config fallback when
     * {@code stateDir} is not supplied.
     *
     * @param client target client configuration format
     * @param endpoint loopback MCP HTTP endpoint URI
     * @param stateDir persistent MCP state directory (may be {@code null})
     * @param fallbackStdioConfig optional fallback stdio JSON snippet used when {@code stateDir} is absent
     * @param token bearer access token (may be {@code null} when unavailable)
     * @param policy desired session tool policy (defaults to {@link McpSessionToolPolicy#DEFAULT} when {@code null})
     * @param maskToken when {@code true}, substitutes {@link #TOKEN_MASK} for the bearer token
     * @return formatted configuration snippet, or an empty string when required connection inputs are unavailable
     */
    public static String generate(
            final ClientType client,
            final URI endpoint,
            final Path stateDir,
            final String fallbackStdioConfig,
            final String token,
            final McpSessionToolPolicy policy,
            final boolean maskToken) {
        Objects.requireNonNull(client, "client");
        final McpSessionToolPolicy effectivePolicy = policy != null ? policy : McpSessionToolPolicy.DEFAULT;
        return switch (client) {
            case CLAUDE_CODE -> generateClaudeCode(endpoint, token, effectivePolicy, maskToken);
            case CODEX -> generateCodex(endpoint, token, effectivePolicy, maskToken);
            case HTTP_JSON -> generateHttpJson(endpoint, token, effectivePolicy, maskToken);
            case STDIO -> generateStdio(stateDir, fallbackStdioConfig, effectivePolicy);
        };
    }

    /**
     * Generates the Stdio client JSON snippet for an explicit bridge file path string.
     *
     * @param bridgePath absolute path to {@code TurboismMcpBridge.java}
     * @param policy desired session tool policy
     * @return pretty-printed JSON snippet for stdio clients
     */
    public static String generateStdioForBridgePath(final String bridgePath, final McpSessionToolPolicy policy) {
        if (bridgePath == null || bridgePath.isBlank()) {
            return "";
        }
        final McpSessionToolPolicy effectivePolicy = policy != null ? policy : McpSessionToolPolicy.DEFAULT;
        final List<String> args = new ArrayList<>();
        args.add(bridgePath);
        if (effectivePolicy.shape() != McpToolShape.FLAT) {
            args.add(TOOL_SHAPE_ARG_PREFIX + effectivePolicy.shape().wireName());
        }
        if (effectivePolicy.scope() != McpCapabilityScope.ALL) {
            args.add(TOOL_SCOPE_ARG_PREFIX + effectivePolicy.scope().wireName());
        }
        if (effectivePolicy.strictScope()) {
            args.add(STRICT_SCOPE_ARG);
        }
        final StringBuilder out = new StringBuilder();
        out.append("{\n");
        out.append("  \"mcpServers\": {\n");
        out.append("    \"").append(SERVER_NAME).append("\": {\n");
        out.append("      \"command\": \"java\",\n");
        out.append("      \"args\": [\n");
        for (int index = 0; index < args.size(); index++) {
            out.append("        \"").append(escapeJson(args.get(index))).append('"');
            if (index + 1 < args.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        out.append("      ]\n");
        out.append("    }\n");
        out.append("  }\n");
        out.append('}');
        return out.toString();
    }

    private static String generateClaudeCode(
            final URI endpoint, final String token, final McpSessionToolPolicy policy, final boolean maskToken) {
        final Map<String, String> headers = buildHttpHeaders(endpoint, token, policy, maskToken);
        if (headers.isEmpty()) {
            return "";
        }
        final StringBuilder out = new StringBuilder();
        out.append("claude mcp add --transport http ")
                .append(SERVER_NAME)
                .append(" \"")
                .append(escapeDoubleQuoted(endpoint.toString()))
                .append('"');
        for (final Map.Entry<String, String> header : headers.entrySet()) {
            out.append(" --header \"")
                    .append(escapeDoubleQuoted(header.getKey() + ": " + header.getValue()))
                    .append('"');
        }
        return out.toString();
    }

    private static String generateCodex(
            final URI endpoint, final String token, final McpSessionToolPolicy policy, final boolean maskToken) {
        final Map<String, String> headers = buildHttpHeaders(endpoint, token, policy, maskToken);
        if (headers.isEmpty()) {
            return "";
        }
        final StringBuilder out = new StringBuilder();
        out.append("[mcp_servers.").append(SERVER_NAME).append("]\n");
        out.append("url = \"").append(escapeJson(endpoint.toString())).append("\"\n");
        out.append("http_headers = { ");
        int index = 0;
        for (final Map.Entry<String, String> header : headers.entrySet()) {
            if (index > 0) {
                out.append(", ");
            }
            out.append('"')
                    .append(escapeJson(header.getKey()))
                    .append("\" = \"")
                    .append(escapeJson(header.getValue()))
                    .append('"');
            index++;
        }
        out.append(" }");
        return out.toString();
    }

    private static String generateHttpJson(
            final URI endpoint, final String token, final McpSessionToolPolicy policy, final boolean maskToken) {
        final Map<String, String> headers = buildHttpHeaders(endpoint, token, policy, maskToken);
        if (headers.isEmpty()) {
            return "";
        }
        final StringBuilder out = new StringBuilder();
        out.append("{\n");
        out.append("  \"mcpServers\": {\n");
        out.append("    \"").append(SERVER_NAME).append("\": {\n");
        out.append("      \"type\": \"http\",\n");
        out.append("      \"url\": \"").append(escapeJson(endpoint.toString())).append("\",\n");
        out.append("      \"headers\": {\n");
        int index = 0;
        for (final Map.Entry<String, String> header : headers.entrySet()) {
            out.append("        \"")
                    .append(escapeJson(header.getKey()))
                    .append("\": \"")
                    .append(escapeJson(header.getValue()))
                    .append('"');
            if (index + 1 < headers.size()) {
                out.append(',');
            }
            out.append('\n');
            index++;
        }
        out.append("      }\n");
        out.append("    }\n");
        out.append("  }\n");
        out.append('}');
        return out.toString();
    }

    private static String generateStdio(
            final Path stateDir, final String fallbackStdioConfig, final McpSessionToolPolicy policy) {
        if (stateDir != null) {
            final String bridgePath = stateDir.resolve(BRIDGE_FILE_NAME)
                    .toAbsolutePath()
                    .normalize()
                    .toString();
            return generateStdioForBridgePath(bridgePath, policy);
        }
        if (fallbackStdioConfig == null || fallbackStdioConfig.isBlank()) {
            return "";
        }
        return fallbackStdioConfig;
    }

    private static Map<String, String> buildHttpHeaders(
            final URI endpoint, final String token, final McpSessionToolPolicy policy, final boolean maskToken) {
        if (endpoint == null || token == null || token.isBlank()) {
            return Map.of();
        }
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + (maskToken ? TOKEN_MASK : token));
        if (policy.shape() != McpToolShape.FLAT) {
            headers.put(McpProtocolConstants.TOOL_SHAPE_HEADER, policy.shape().wireName());
        }
        if (policy.scope() != McpCapabilityScope.ALL) {
            headers.put(McpProtocolConstants.TOOL_SCOPE_HEADER, policy.scope().wireName());
        }
        if (policy.strictScope()) {
            headers.put(McpProtocolConstants.STRICT_SCOPE_HEADER, "true");
        }
        return headers;
    }

    private static String escapeDoubleQuoted(final String raw) {
        final StringBuilder out = new StringBuilder(raw.length() + 8);
        for (int index = 0; index < raw.length(); index++) {
            final char ch = raw.charAt(index);
            if (ch == '\\' || ch == '"') {
                out.append('\\');
            }
            out.append(ch);
        }
        return out.toString();
    }

    private static String escapeJson(final String raw) {
        final StringBuilder out = new StringBuilder(raw.length() + 8);
        for (int index = 0; index < raw.length(); index++) {
            final char ch = raw.charAt(index);
            switch (ch) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        out.append(String.format("\\u%04x", (int) ch));
                    } else {
                        out.append(ch);
                    }
                }
            }
        }
        return out.toString();
    }
}

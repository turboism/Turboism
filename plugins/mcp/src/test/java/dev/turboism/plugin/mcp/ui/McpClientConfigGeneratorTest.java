package dev.turboism.plugin.mcp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import dev.turboism.sdk.json.Json;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpClientConfigGeneratorTest {

    private static final URI ENDPOINT = URI.create("http://127.0.0.1:43123/mcp");
    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    void claudeCodeOmitsDefaultPolicyHeadersAndRespectsMasking() {
        final String masked = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.CLAUDE_CODE,
                ENDPOINT,
                null,
                TOKEN,
                McpSessionToolPolicy.DEFAULT,
                true);
        assertEquals(
                "claude mcp add --transport http turboism \"http://127.0.0.1:43123/mcp\""
                        + " --header \"Authorization: Bearer "
                        + McpClientConfigGenerator.TOKEN_MASK
                        + "\"",
                masked);
        assertFalse(masked.contains(TOKEN));

        final String unmasked = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.CLAUDE_CODE,
                ENDPOINT,
                null,
                TOKEN,
                McpSessionToolPolicy.DEFAULT,
                false);
        assertTrue(unmasked.contains("Bearer " + TOKEN));
        assertFalse(unmasked.contains(McpProtocolConstants.TOOL_SHAPE_HEADER));
        assertFalse(unmasked.contains(McpProtocolConstants.TOOL_SCOPE_HEADER));
        assertFalse(unmasked.contains(McpProtocolConstants.STRICT_SCOPE_HEADER));
    }

    @Test
    void claudeCodeCodexAndHttpJsonInjectNonDefaultPolicyHeaders() {
        final McpSessionToolPolicy policy =
                new McpSessionToolPolicy(McpToolShape.GROUPED, McpCapabilityScope.MODELING, true);

        final String claude = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.CLAUDE_CODE, ENDPOINT, null, TOKEN, policy, false);
        assertTrue(claude.contains("--header \"Authorization: Bearer " + TOKEN + "\""));
        assertTrue(claude.contains("--header \"X-Turboism-Tool-Shape: grouped\""));
        assertTrue(claude.contains("--header \"X-Turboism-Tool-Scope: modeling\""));
        assertTrue(claude.contains("--header \"X-Turboism-Strict-Scope: true\""));

        final String codex = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.CODEX, ENDPOINT, null, TOKEN, policy, false);
        assertTrue(codex.startsWith("[mcp_servers.turboism]\n"));
        assertTrue(codex.contains("url = \"http://127.0.0.1:43123/mcp\""));
        assertTrue(codex.contains("\"Authorization\" = \"Bearer " + TOKEN + "\""));
        assertTrue(codex.contains("\"X-Turboism-Tool-Shape\" = \"grouped\""));
        assertTrue(codex.contains("\"X-Turboism-Tool-Scope\" = \"modeling\""));
        assertTrue(codex.contains("\"X-Turboism-Strict-Scope\" = \"true\""));

        final String httpJson = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.HTTP_JSON, ENDPOINT, null, TOKEN, policy, false);
        final Map<String, ?> parsed = Json.parseObject(httpJson);
        @SuppressWarnings("unchecked")
        final Map<String, Object> servers = (Map<String, Object>) parsed.get("mcpServers");
        @SuppressWarnings("unchecked")
        final Map<String, Object> turboism = (Map<String, Object>) servers.get("turboism");
        assertEquals("http", turboism.get("type"));
        assertEquals(ENDPOINT.toString(), turboism.get("url"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> headers = (Map<String, Object>) turboism.get("headers");
        assertEquals("Bearer " + TOKEN, headers.get("Authorization"));
        assertEquals("grouped", headers.get("X-Turboism-Tool-Shape"));
        assertEquals("modeling", headers.get("X-Turboism-Tool-Scope"));
        assertEquals("true", headers.get("X-Turboism-Strict-Scope"));
    }

    @Test
    void stdioInjectsCliPolicyFlagsAndEscapesWindowsAndPosixPathsWithSpaces() {
        final String windowsBridge = "C:\\Users\\Alice Smith\\AppData\\Roaming\\Turboism\\mcp\\TurboismMcpBridge.java";
        final McpSessionToolPolicy policy =
                new McpSessionToolPolicy(McpToolShape.MINIMAL, McpCapabilityScope.READ_ONLY, true);

        final String windowsJson = McpClientConfigGenerator.generateStdioForBridgePath(windowsBridge, policy);
        final Map<String, ?> parsedWin = Json.parseObject(windowsJson);
        @SuppressWarnings("unchecked")
        final Map<String, Object> winServer =
                (Map<String, Object>) ((Map<String, Object>) parsedWin.get("mcpServers")).get("turboism");
        assertEquals("java", winServer.get("command"));
        assertEquals(
                List.of(windowsBridge, "--tool-shape=minimal", "--tool-scope=read_only", "--strict-scope"),
                winServer.get("args"));

        final Path posixDir = Path.of("/tmp/turboism state dir/mcp");
        final String vibe = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.MISTRAL_VIBE, ENDPOINT, posixDir, TOKEN, policy, false);
        assertTrue(vibe.contains("[[mcp_servers]]"));
        assertTrue(vibe.contains("transport = \"stdio\""));
        assertTrue(vibe.endsWith(Json.stringify(List.of(
                posixDir.resolve("TurboismMcpBridge.java")
                        .toAbsolutePath()
                        .normalize()
                        .toString(),
                "--tool-shape=minimal",
                "--tool-scope=read_only",
                "--strict-scope"))));
        assertFalse(vibe.contains(TOKEN));
        final String posixJson = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.STDIO,
                ENDPOINT,
                posixDir,
                TOKEN,
                McpSessionToolPolicy.DEFAULT,
                true);
        final Map<String, ?> parsedPosix = Json.parseObject(posixJson);
        @SuppressWarnings("unchecked")
        final Map<String, Object> posixServer =
                (Map<String, Object>) ((Map<String, Object>) parsedPosix.get("mcpServers")).get("turboism");
        assertEquals(
                List.of(posixDir.resolve("TurboismMcpBridge.java")
                        .toAbsolutePath()
                        .normalize()
                        .toString()),
                posixServer.get("args"));
    }

    @Test
    void returnsEmptyStringWhenRequiredInputsAreMissing() {
        assertEquals(
                "",
                McpClientConfigGenerator.generate(
                        McpClientConfigGenerator.ClientType.CLAUDE_CODE,
                        null,
                        null,
                        TOKEN,
                        McpSessionToolPolicy.DEFAULT,
                        true));
        assertEquals(
                "",
                McpClientConfigGenerator.generate(
                        McpClientConfigGenerator.ClientType.CODEX,
                        ENDPOINT,
                        null,
                        "",
                        McpSessionToolPolicy.DEFAULT,
                        false));
        assertEquals(
                "",
                McpClientConfigGenerator.generate(
                        McpClientConfigGenerator.ClientType.HTTP_JSON,
                        ENDPOINT,
                        null,
                        null,
                        McpSessionToolPolicy.DEFAULT,
                        false));
        assertEquals(
                "",
                McpClientConfigGenerator.generate(
                        McpClientConfigGenerator.ClientType.STDIO,
                        ENDPOINT,
                        null,
                        null,
                        TOKEN,
                        McpSessionToolPolicy.DEFAULT,
                        false));
        for (final McpClientConfigGenerator.ClientType httpType : List.of(
                McpClientConfigGenerator.ClientType.WORKBUDDY,
                McpClientConfigGenerator.ClientType.CURSOR,
                McpClientConfigGenerator.ClientType.VSCODE_COPILOT,
                McpClientConfigGenerator.ClientType.OPENCODE,
                McpClientConfigGenerator.ClientType.GEMINI_CLI,
                McpClientConfigGenerator.ClientType.TRAE)) {
            assertEquals(
                    "",
                    McpClientConfigGenerator.generate(
                            httpType, null, null, TOKEN, McpSessionToolPolicy.DEFAULT, false));
            assertEquals(
                    "",
                    McpClientConfigGenerator.generate(
                            httpType, ENDPOINT, null, "", McpSessionToolPolicy.DEFAULT, false));
        }
    }

    @Test
    void newHttpClientPresetsEmitExpectedSchemasMaskingAndPolicyHeaders() {
        final McpSessionToolPolicy policy =
                new McpSessionToolPolicy(McpToolShape.GROUPED, McpCapabilityScope.MODELING, true);

        // WorkBuddy / CodeBuddy and TRAE use mcpServers + url + type=http; Cursor uses mcpServers + url (no type)
        for (final McpClientConfigGenerator.ClientType type : List.of(
                McpClientConfigGenerator.ClientType.WORKBUDDY,
                McpClientConfigGenerator.ClientType.CURSOR,
                McpClientConfigGenerator.ClientType.TRAE)) {
            final String masked =
                    McpClientConfigGenerator.generate(type, ENDPOINT, null, TOKEN, McpSessionToolPolicy.DEFAULT, true);
            assertFalse(masked.contains(TOKEN));
            assertTrue(masked.contains(McpClientConfigGenerator.TOKEN_MASK));

            final String unmasked = McpClientConfigGenerator.generate(type, ENDPOINT, null, TOKEN, policy, false);
            final Map<String, ?> root = Json.parseObject(unmasked);
            @SuppressWarnings("unchecked")
            final Map<String, Object> servers = (Map<String, Object>) root.get("mcpServers");
            @SuppressWarnings("unchecked")
            final Map<String, Object> turboism = (Map<String, Object>) servers.get("turboism");
            if (type == McpClientConfigGenerator.ClientType.CURSOR) {
                assertFalse(turboism.containsKey("type"));
            } else {
                assertEquals("http", turboism.get("type"));
            }
            assertEquals(ENDPOINT.toString(), turboism.get("url"));
            @SuppressWarnings("unchecked")
            final Map<String, Object> headers = (Map<String, Object>) turboism.get("headers");
            assertEquals("Bearer " + TOKEN, headers.get("Authorization"));
            assertEquals("grouped", headers.get("X-Turboism-Tool-Shape"));
            assertEquals("modeling", headers.get("X-Turboism-Tool-Scope"));
            assertEquals("true", headers.get("X-Turboism-Strict-Scope"));
        }

        // VS Code / Copilot uses "servers" root key + type=http + url
        final String vscode = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.VSCODE_COPILOT, ENDPOINT, null, TOKEN, policy, false);
        final Map<String, ?> vscodeRoot = Json.parseObject(vscode);
        assertTrue(vscodeRoot.containsKey("servers"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> vscodeServer =
                (Map<String, Object>) ((Map<String, Object>) vscodeRoot.get("servers")).get("turboism");
        assertEquals("http", vscodeServer.get("type"));
        assertEquals(ENDPOINT.toString(), vscodeServer.get("url"));

        // OpenCode uses "mcp" root key + type=remote + url
        final String opencode = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.OPENCODE, ENDPOINT, null, TOKEN, policy, false);
        final Map<String, ?> opencodeRoot = Json.parseObject(opencode);
        assertTrue(opencodeRoot.containsKey("mcp"));
        @SuppressWarnings("unchecked")
        final Map<String, Object> opencodeServer =
                (Map<String, Object>) ((Map<String, Object>) opencodeRoot.get("mcp")).get("turboism");
        assertEquals("remote", opencodeServer.get("type"));
        assertEquals(ENDPOINT.toString(), opencodeServer.get("url"));

        // Gemini CLI uses "mcpServers" root key + httpUrl (no type key)
        final String gemini = McpClientConfigGenerator.generate(
                McpClientConfigGenerator.ClientType.GEMINI_CLI, ENDPOINT, null, TOKEN, policy, false);
        final Map<String, ?> geminiRoot = Json.parseObject(gemini);
        @SuppressWarnings("unchecked")
        final Map<String, Object> geminiServer =
                (Map<String, Object>) ((Map<String, Object>) geminiRoot.get("mcpServers")).get("turboism");
        assertFalse(geminiServer.containsKey("type"));
        assertFalse(geminiServer.containsKey("url"));
        assertEquals(ENDPOINT.toString(), geminiServer.get("httpUrl"));
    }
}

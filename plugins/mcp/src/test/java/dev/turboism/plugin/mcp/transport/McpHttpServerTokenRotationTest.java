package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpHttpServerTokenRotationTest {

    @TempDir
    Path stateDir;

    @Test
    void rotateAccessTokenImmediatelyReplacesLiveBearerCredentialWithoutRestart() throws Exception {
        final McpHttpServerTestFixtures.CapturingLogger logger = new McpHttpServerTestFixtures.CapturingLogger();
        final McpHttpServer.TransportConfig config = new McpHttpServer.TransportConfig(
                logger, stateDir, 0, McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE, true, 30);
        try (McpHttpServer server = McpHttpServer.start(config, McpHttpServerTokenRotationTest::minimalSurface)) {
            final String originalToken = server.accessTokenValue();
            assertTrue(originalToken.matches("[0-9a-f]{64}"));

            final HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            final String sessionId = initializeSession(client, server);

            // Original token succeeds on authenticated read call
            assertEquals(200, toolsListStatus(client, server, sessionId, originalToken));

            // Rotate in place
            final String rotatedToken = server.rotateAccessToken();
            assertTrue(rotatedToken.matches("[0-9a-f]{64}"));
            assertNotEquals(originalToken, rotatedToken);
            assertEquals(rotatedToken, server.accessTokenValue());
            assertEquals(
                    rotatedToken,
                    Files.readString(stateDir.resolve(McpAccessToken.FILE_NAME), StandardCharsets.UTF_8)
                            .strip());

            // Old token is rejected immediately; rotated token succeeds immediately without restart
            assertEquals(401, toolsListStatus(client, server, sessionId, originalToken));
            assertEquals(200, toolsListStatus(client, server, sessionId, rotatedToken));

            // Neither token is ever emitted into server logs
            for (final String message : logger.messages()) {
                assertFalse(message.contains(originalToken), "Original token leaked to log");
                assertFalse(message.contains(rotatedToken), "Rotated token leaked to log");
            }
        }
    }

    @Test
    void rotateAccessTokenRejectsSymlinkWithoutOverwritingOrReplacingActiveToken() throws Exception {
        final McpHttpServerTestFixtures.CapturingLogger logger = new McpHttpServerTestFixtures.CapturingLogger();
        final McpHttpServer.TransportConfig config = new McpHttpServer.TransportConfig(
                logger, stateDir, 0, McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE, true, 30);
        try (McpHttpServer server = McpHttpServer.start(config, McpHttpServerTokenRotationTest::minimalSurface)) {
            final String originalToken = server.accessTokenValue();
            final Path outsideTarget = stateDir.resolve("outside-secret.txt");
            Files.writeString(outsideTarget, "do-not-overwrite", StandardCharsets.UTF_8);
            final Path tokenFile = stateDir.resolve(McpAccessToken.FILE_NAME);
            Files.delete(tokenFile);
            try {
                Files.createSymbolicLink(tokenFile, outsideTarget);
            } catch (UnsupportedOperationException | IOException symlinksUnsupported) {
                return;
            }

            assertThrows(IOException.class, server::rotateAccessToken);
            assertEquals(originalToken, server.accessTokenValue());
            assertEquals("do-not-overwrite", Files.readString(outsideTarget, StandardCharsets.UTF_8));
        }
    }

    private static String initializeSession(final HttpClient client, final McpHttpServer server) throws Exception {
        final HttpRequest init = HttpRequest.newBuilder(server.endpoint())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(
                        HttpRequest.BodyPublishers.ofString(
                                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\""
                                        + McpProtocol.VERSION
                                        + "\",\"capabilities\":{},\"clientInfo\":{\"name\":\"rotation-test\",\"version\":\"1.0\"}}}"))
                .build();
        final HttpResponse<String> response = client.send(init, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        final String sessionId = response.headers().firstValue("MCP-Session-Id").orElseThrow();
        final HttpRequest initialized = HttpRequest.newBuilder(server.endpoint())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Session-Id", sessionId)
                .header("MCP-Protocol-Version", McpProtocol.VERSION)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))
                .build();
        assertEquals(
                202,
                client.send(initialized, HttpResponse.BodyHandlers.ofString()).statusCode());
        return sessionId;
    }

    private static int toolsListStatus(
            final HttpClient client, final McpHttpServer server, final String sessionId, final String token)
            throws Exception {
        final HttpRequest request = HttpRequest.newBuilder(server.endpoint())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Session-Id", sessionId)
                .header("MCP-Protocol-Version", McpProtocol.VERSION)
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}"))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private static McpHttpServer.Surface minimalSurface() {
        final McpToolDispatcher tools = new McpToolDispatcher() {
            @Override
            public List<Map<String, Object>> definitions() {
                return List.of();
            }

            @Override
            public McpRegisteredTool registration(final String name) {
                throw new IllegalArgumentException("Unknown tool: " + name);
            }

            @Override
            public Map<String, Object> call(final String name, final Map<String, Object> arguments) {
                throw new IllegalArgumentException("Unknown tool: " + name);
            }
        };
        final McpResourceProvider resources = new McpResourceProvider() {
            @Override
            public List<Map<String, Object>> resources() {
                return List.of();
            }

            @Override
            public List<Map<String, Object>> templates() {
                return List.of();
            }

            @Override
            public boolean supportsUri(final String uri) {
                return false;
            }

            @Override
            public List<Map<String, Object>> read(final String uri) {
                return List.of();
            }
        };
        final McpPromptProvider prompts = new McpPromptProvider() {
            @Override
            public List<Map<String, Object>> definitions() {
                return List.of();
            }

            @Override
            public Map<String, Object> get(final String name, final Map<String, Object> arguments) {
                return Map.of();
            }
        };
        final McpEventBroker events = new McpEventBroker();
        final McpProtocol protocol = new McpProtocol(tools, resources, prompts, new McpRequestRegistry(), events);
        return new McpHttpServer.Surface(
                protocol, tools, new McpSessionRegistry(), new McpConnectionHistory(), events, List.of(), List.of());
    }
}

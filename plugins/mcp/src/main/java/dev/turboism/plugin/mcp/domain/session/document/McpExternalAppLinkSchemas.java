package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.List;
import java.util.Map;

/** Exact JSON Schemas for the independent external-application WebSocket MCP tool domain. */
public final class McpExternalAppLinkSchemas {

    public static final int MAX_TOKEN_LENGTH = 512;
    public static final int MAX_ORIGIN_LENGTH = 512;

    public static final List<String> READ_ACTIONS =
            List.of("status", "active_sessions", "list_authorized_clients", "get_auth");
    public static final List<String> WRITE_ACTIONS =
            List.of("start", "stop", "restart", "set_auth", "revoke_auth", "save_auth", "clear_old_auth", "reset_auth");

    private McpExternalAppLinkSchemas() {}

    static Map<String, Object> readInputSchema() {
        return object(
                properties(
                        entry("action", enumSchema(READ_ACTIONS)),
                        entry("clientToken", text(MAX_TOKEN_LENGTH)),
                        entry("origin", text(MAX_ORIGIN_LENGTH))),
                List.of("action"));
    }

    static Map<String, Object> writeInputSchema() {
        return object(
                properties(
                        entry("action", enumSchema(WRITE_ACTIONS)),
                        entry("port", integer(1, 65535)),
                        entry("allowRemote", booleanSchema()),
                        entry("clientToken", text(MAX_TOKEN_LENGTH)),
                        entry("origin", text(MAX_ORIGIN_LENGTH)),
                        entry("authorized", booleanSchema())),
                List.of("action"));
    }

    static Map<String, Object> linkStatusSchema() {
        return object(properties(
                entry("available", booleanSchema()),
                entry("connected", booleanSchema()),
                entry("port", integer(0, 65535)),
                entry("allowRemoteConnections", booleanSchema()),
                entry("activeSessionCount", nonNegativeInteger()),
                entry("hostVersion", stringSchema())));
    }

    static Map<String, Object> sessionSummarySchema() {
        return object(properties(
                entry("sessionId", stringSchema()),
                entry("clientName", stringSchema()),
                entry("maskedToken", stringSchema()),
                entry("origin", stringSchema()),
                entry("authorized", booleanSchema()),
                entry("connected", booleanSchema())));
    }

    static Map<String, Object> authorizedClientSchema() {
        return object(properties(
                entry("maskedToken", stringSchema()),
                entry("origin", stringSchema()),
                entry("authorized", booleanSchema())));
    }

    static Map<String, Object> authStateSchema() {
        return object(properties(
                entry("available", booleanSchema()),
                entry("known", booleanSchema()),
                entry("authorized", booleanSchema()),
                entry("message", stringSchema())));
    }

    static Map<String, Object> readOutputSchema() {
        return object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("action", stringSchema()),
                        entry("available", booleanSchema()),
                        entry("status", linkStatusSchema()),
                        entry("sessions", array(sessionSummarySchema())),
                        entry("clients", array(authorizedClientSchema())),
                        entry("auth", authStateSchema()),
                        entry("count", nonNegativeInteger()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok", "action"));
    }

    static Map<String, Object> writeOutputSchema() {
        return object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("action", stringSchema()),
                        entry("resultStatus", stringSchema()),
                        entry("message", stringSchema()),
                        entry("linkStatus", linkStatusSchema()),
                        entry("error", stringSchema())),
                List.of("ok", "action", "resultStatus", "message"));
    }
}

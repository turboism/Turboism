package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import dev.turboism.sdk.json.Json;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Independent MCP tool and resource domain for Cubism 5.1.00–5.3.05 external-application
 * WebSocket integration.
 *
 * <p>Exposes {@value #READ_TOOL}, {@value #WRITE_TOOL}, and the {@value #STATUS_RESOURCE}
 * resource. Raw client tokens are never echoed in responses or error messages.</p>
 */
public final class McpExternalAppLinkDomain {

    static final String READ_TOOL = "turboism.external_app.read";
    static final String WRITE_TOOL = "turboism.external_app.write";
    /** Cross-package constant or field for status resource. */
    public static final String STATUS_RESOURCE = "turboism://external-app/status";

    static final String PROVIDER_CAPABILITY_ID = "cubism.external-app.integration";
    static final int DEFAULT_PORT = 22033;

    private static final String JSON_MIME_TYPE = "application/json";
    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.1.00").stream().sorted().toList();
    private static final List<String> RESET_AUTH_SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.1.02").stream().sorted().toList();

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpExternalAppLinkDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpExternalAppLinkDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readToolDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        false,
                        readVersionSupport(),
                        execution,
                        args -> toolEnvelope(dispatchRead(args))),
                McpRegisteredTool.typed(
                        writeToolDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        writeVersionSupport(),
                        execution,
                        args -> toolEnvelope(dispatchWrite(args)))));
    }

    /**
     * Handles resources.
     *
     * @return the result
     */
    public McpResourceCatalog resources() {
        final List<Map<String, Object>> definitions = List.of(immutableMap(
                entry("uri", STATUS_RESOURCE),
                entry("name", "External application WebSocket status"),
                entry(
                        "description",
                        "Live Cubism 5.1.00+ external-application WebSocket server status, active sessions, and "
                                + "authorized client summary (tokens masked). Updated push-style via "
                                + "ExternalAppLinkStateChangedEvent."),
                entry("mimeType", JSON_MIME_TYPE)));
        return new McpResourceCatalog(definitions, List.of(), uri -> {
            if (!STATUS_RESOURCE.equals(uri)) {
                throw new McpResourceCatalog.ResourceNotFound(uri);
            }
            return List.of(immutableMap(
                    entry("uri", STATUS_RESOURCE),
                    entry("mimeType", JSON_MIME_TYPE),
                    entry("text", Json.stringify(readStatusResourcePayload()))));
        });
    }

    private Map<String, Object> readStatusResourcePayload() {
        final ExternalAppLinkService service = cubism.externalAppLink();
        final ExternalAppLinkStatus status = service.status();
        final List<ExternalAppSessionSummary> sessions = status.available() ? service.activeSessions() : List.of();
        final List<ExternalAppAuthorizedClient> clients =
                status.available() ? service.listAuthorizedClients() : List.of();
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("available", status.available());
        payload.put("connected", status.connected());
        payload.put("port", status.port());
        payload.put("allowRemoteConnections", status.allowRemoteConnections());
        payload.put("activeSessionCount", status.activeSessionCount());
        if (status.hostVersion() != null) {
            payload.put("hostVersion", status.hostVersion());
        }
        payload.put(
                "sessions",
                sessions.stream().map(McpExternalAppLinkDomain::sessionMap).toList());
        payload.put("authorizedClientCount", clients.size());
        return Collections.unmodifiableMap(payload);
    }

    private Map<String, Object> dispatchRead(final Map<String, Object> args) {
        final String action = requiredText(args, "action", 64);
        try {
            final ExternalAppLinkService service = cubism.externalAppLink();
            return switch (action) {
                case "status" -> {
                    final ExternalAppLinkStatus status = service.status();
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("available", status.available());
                    out.put("status", statusMap(status));
                    yield Collections.unmodifiableMap(out);
                }
                case "active_sessions" -> {
                    final List<ExternalAppSessionSummary> sessions = service.activeSessions();
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("available", service.isAvailable());
                    out.put("count", sessions.size());
                    out.put(
                            "sessions",
                            sessions.stream()
                                    .map(McpExternalAppLinkDomain::sessionMap)
                                    .toList());
                    yield Collections.unmodifiableMap(out);
                }
                case "list_authorized_clients" -> {
                    final List<ExternalAppAuthorizedClient> clients = service.listAuthorizedClients();
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("available", service.isAvailable());
                    out.put("count", clients.size());
                    out.put(
                            "clients",
                            clients.stream()
                                    .map(McpExternalAppLinkDomain::clientMap)
                                    .toList());
                    yield Collections.unmodifiableMap(out);
                }
                case "get_auth" -> {
                    final String token = requiredText(args, "clientToken", McpExternalAppLinkSchemas.MAX_TOKEN_LENGTH);
                    final String origin = optionalText(args, "origin", McpExternalAppLinkSchemas.MAX_ORIGIN_LENGTH);
                    final ExternalAppAuthState auth = service.getAuth(token, origin);
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("available", auth.available());
                    out.put("auth", authStateMap(auth));
                    yield Collections.unmodifiableMap(out);
                }
                default -> readError(action, "INVALID_ARGUMENT", "Unsupported read action: " + action);
            };
        } catch (RuntimeException failure) {
            return readError(action, failure.getClass().getSimpleName(), safeMessage(failure));
        }
    }

    private Map<String, Object> dispatchWrite(final Map<String, Object> args) {
        final String action = requiredText(args, "action", 64);
        try {
            final ExternalAppLinkService service = cubism.externalAppLink();
            final ExternalAppOperationResult result =
                    switch (action) {
                        case "start" -> service.start(readConfig(args));
                        case "stop" -> service.stop();
                        case "restart" -> service.restart(readConfig(args));
                        case "set_auth" -> {
                            final String token =
                                    requiredText(args, "clientToken", McpExternalAppLinkSchemas.MAX_TOKEN_LENGTH);
                            final String origin =
                                    optionalText(args, "origin", McpExternalAppLinkSchemas.MAX_ORIGIN_LENGTH);
                            final boolean authorized = requiredBoolean(args, "authorized");
                            yield service.setAuth(token, origin, authorized);
                        }
                        case "revoke_auth" -> {
                            final String token =
                                    requiredText(args, "clientToken", McpExternalAppLinkSchemas.MAX_TOKEN_LENGTH);
                            final String origin =
                                    optionalText(args, "origin", McpExternalAppLinkSchemas.MAX_ORIGIN_LENGTH);
                            yield service.revokeAuth(token, origin);
                        }
                        case "save_auth" -> service.saveAuth();
                        case "clear_old_auth" -> service.clearOldAuth();
                        case "reset_auth" -> service.resetAuth();
                        default ->
                            new ExternalAppOperationResult(
                                    ExternalAppOperationResult.Status.FAILED,
                                    "Unsupported write action: " + action,
                                    service.status());
                    };
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", result.succeeded());
            out.put("action", action);
            out.put("resultStatus", result.status().name());
            out.put("message", result.message() == null ? "" : result.message());
            out.put("linkStatus", statusMap(result.snapshot() != null ? result.snapshot() : service.status()));
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("action", action);
            out.put("resultStatus", ExternalAppOperationResult.Status.FAILED.name());
            out.put("error", failure.getClass().getSimpleName());
            out.put("message", safeMessage(failure));
            return Collections.unmodifiableMap(out);
        }
    }

    private static ExternalAppLinkConfig readConfig(final Map<String, Object> args) {
        final int port = optionalInt(args, "port", DEFAULT_PORT);
        final boolean allowRemote = optionalBoolean(args, "allowRemote", false);
        return new ExternalAppLinkConfig(port, allowRemote);
    }

    private static Map<String, Object> readError(final String action, final String error, final String message) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("action", action);
        out.put("error", error);
        out.put("message", message);
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> statusMap(final ExternalAppLinkStatus status) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("available", status.available());
        map.put("connected", status.connected());
        map.put("port", status.port());
        map.put("allowRemoteConnections", status.allowRemoteConnections());
        map.put("activeSessionCount", status.activeSessionCount());
        if (status.hostVersion() != null) {
            map.put("hostVersion", status.hostVersion());
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> sessionMap(final ExternalAppSessionSummary session) {
        final Map<String, Object> map = new LinkedHashMap<>();
        if (session.sessionId() != null) {
            map.put("sessionId", session.sessionId());
        }
        if (session.clientName() != null) {
            map.put("clientName", session.clientName());
        }
        if (session.maskedToken() != null) {
            map.put("maskedToken", session.maskedToken());
        }
        if (session.origin() != null) {
            map.put("origin", session.origin());
        }
        map.put("authorized", session.authorized());
        map.put("connected", session.connected());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> clientMap(final ExternalAppAuthorizedClient client) {
        final Map<String, Object> map = new LinkedHashMap<>();
        if (client.maskedToken() != null) {
            map.put("maskedToken", client.maskedToken());
        }
        if (client.origin() != null) {
            map.put("origin", client.origin());
        }
        map.put("authorized", client.authorized());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> authStateMap(final ExternalAppAuthState auth) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("available", auth.available());
        map.put("known", auth.known());
        map.put("authorized", auth.authorized());
        if (auth.message() != null) {
            map.put("message", auth.message());
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> structured) {
        final boolean isError = !Boolean.TRUE.equals(structured.get("ok"));
        return immutableMap(
                entry(
                        "content",
                        List.of(immutableMap(entry("type", "text"), entry("text", Json.stringify(structured))))),
                entry("structuredContent", structured),
                entry("isError", isError));
    }

    private static Map<String, Object> readToolDefinition() {
        return immutableMap(
                entry("name", READ_TOOL),
                entry("title", "Read External Application Link Status"),
                entry(
                        "description",
                        "Reads Cubism 5.1.00+ external-application WebSocket server status, active client sessions, "
                                + "authorized client entries (tokens masked), or per-token authorization state."),
                entry("inputSchema", McpExternalAppLinkSchemas.readInputSchema()),
                entry("outputSchema", McpExternalAppLinkSchemas.readOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true),
                                entry("openWorldHint", false))));
    }

    private static Map<String, Object> writeToolDefinition() {
        return immutableMap(
                entry("name", WRITE_TOOL),
                entry("title", "Manage External Application Link Lifecycle & Auth"),
                entry(
                        "description",
                        "Starts, stops, or restarts the Cubism 5.1.00+ external-application WebSocket server and "
                                + "manages client authorization entries (set_auth, revoke_auth, save_auth, "
                                + "clear_old_auth, reset_auth)."),
                entry("inputSchema", McpExternalAppLinkSchemas.writeInputSchema()),
                entry("outputSchema", McpExternalAppLinkSchemas.writeOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false),
                                entry("openWorldHint", false))));
    }

    private static McpVersionSupport readVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "status",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Read external-application WebSocket server status (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "active_sessions",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "List active WebSocket client sessions with masked tokens (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "list_authorized_clients",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "List remembered authorized client entries with masked tokens (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "get_auth",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Query authorization state for a client token and optional origin (Cubism 5.1.00+).")));
    }

    private static McpVersionSupport writeVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "start",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Start external-application WebSocket server with rollback on failure (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "stop",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Stop external-application WebSocket server (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "restart",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Restart external-application WebSocket server with new config and rollback (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "set_auth",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Grant or deny external-application client authorization (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "revoke_auth",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Revoke external-application client authorization (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "save_auth",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Persist external-application authorization table (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "clear_old_auth",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Prune expired external-application authorization entries (Cubism 5.1.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "reset_auth",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                RESET_AUTH_SUPPORTED_VERSIONS,
                                "Reset external-application authorization table via CExternalAppAuthManager.reset() (Cubism 5.1.02+).")));
    }

    private static String requiredText(final Map<String, Object> args, final String key, final int maxLength) {
        final Object raw = args.get(key);
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " is required and must be a string");
        }
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(key + " must not be blank");
        }
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + maxLength);
        }
        return trimmed;
    }

    private static String optionalText(final Map<String, Object> args, final String key, final int maxLength) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String trimmed = text.trim();
        if (trimmed.length() > maxLength) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + maxLength);
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean requiredBoolean(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " is required and must be a boolean");
        }
        return value;
    }

    private static boolean optionalBoolean(
            final Map<String, Object> args, final String key, final boolean defaultValue) {
        final Object raw = args.get(key);
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
    }

    private static int optionalInt(final Map<String, Object> args, final String key, final int defaultValue) {
        final Object raw = args.get(key);
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number value)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return value.intValue();
    }
}

package dev.turboism.plugin.mcp.transport;

import java.util.Objects;

/** Immutable terminal-transition notification for an asynchronous MCP job. */
public record McpJobEvent(String sessionId, String domain, String operationId, String state, String code, boolean ok) {

    /**
     * Creates a new {@code McpJobEvent} instance.
     *
     * @param sessionId the session id
     * @param domain the domain
     * @param operationId the operation id
     * @param state the state
     * @param code the code
     * @param ok the ok
     */
    public McpJobEvent {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        domain = Objects.requireNonNull(domain, "domain");
        operationId = Objects.requireNonNull(operationId, "operationId");
        state = Objects.requireNonNull(state, "state");
        code = code == null ? "" : code;
    }
}

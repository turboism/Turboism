package dev.turboism.plugin.mcp;

import java.util.Objects;

/** Immutable terminal-transition notification for an asynchronous MCP job. */
record McpJobEvent(String sessionId, String domain, String operationId, String state, String code, boolean ok) {

    McpJobEvent {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        domain = Objects.requireNonNull(domain, "domain");
        operationId = Objects.requireNonNull(operationId, "operationId");
        state = Objects.requireNonNull(state, "state");
        code = code == null ? "" : code;
    }
}

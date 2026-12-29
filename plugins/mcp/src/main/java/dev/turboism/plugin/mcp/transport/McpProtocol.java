package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpHelpCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Stateless MCP 2025-11-25 JSON-RPC dispatcher. */
public final class McpProtocol {

    /** Cross-package constant or field for version. */
    public static final String VERSION = "2025-11-25";

    static final Set<String> SUPPORTED_VERSIONS = Set.of(VERSION, "2025-06-18", "2025-03-26");
    private static final String RESOURCE_INSTRUCTIONS =
            "For Cubism tasks, discover resource URIs with resources/list and resources/templates/list. "
                    + "Read turboism://active/document for the current document or "
                    + "turboism://active/model/overview for the model and selection when the task needs them. "
                    + "Append ?contains=Eye&page=1&pageSize=10 to overview, clip-masks or parameters. Follow pagination.nextPage "
                    + "and pass documentId, modelId, historyGeneration, historyRevision from pagination.snapshotState on subsequent pages. "
                    + "Use turboism://active/document?view=full only for a full snapshot. "
                    + "For rigging guidance, read " + McpProtocolConstants.MODELING_REFERENCE
                    + " for the baseline workflow, " + McpProtocolConstants.ADVANCED_RIGGING_REFERENCE
                    + " for advanced masks, clothing, chest and joint physics, "
                    + McpProtocolConstants.FACE_HEAD_REFINEMENT_REFERENCE
                    + " for face artwork layers, chin masks, pose shadows, nose alignment and corner QA, and "
                    + McpProtocolConstants.LIVE2D_CONCEPTS
                    + " for file, parameter, interpolation, physics and SDK concepts "
                    + "when advertised. For Glue, Skinning, Apply 3D Rotation Expression, AI generation and Cubism 5.2/5.3 tools, read "
                    + McpProtocolConstants.CUBISM5_ADVANCED_FEATURES + ". "
                    + "For VTuber models, keep Target SDK 5.0 for VTube Studio, which currently supports only Cubism 5.0 SDK. "
                    + "For Live2D animation, read " + McpProtocolConstants.LIVE2D_ANIMATION_REFERENCE
                    + " for scene setup, keyframing, curves, seamless loops, physics baking and export. "
                    + "For Turboism plugin development, read " + McpProtocolConstants.PLUGIN_DEVELOPMENT
                    + " for the workflow and links to official documentation and the public SDK. "
                    + "Resource not found indicates an unknown URI. "
                    + "Read relevant resources before writes. Use stable Cubism IDs and respect returned "
                    + "generation and revision preconditions. Read the relevant resources again after writes.";

    /**
     * Default list page size. The full production catalog fits one page, so a client needs one
     * {@code tools/list} request instead of two.
     */
    public static final int DEFAULT_PAGE_SIZE = 256;

    private final McpToolDispatcher tools;
    private static final String CALL = "tools/call";
    private final McpToolSurfaceProjector projector;
    private final McpResourceProvider resources;
    private final McpPromptProvider prompts;
    private final McpRequestRegistry requests;
    private final McpEventBroker events;

    McpProtocol(final McpToolDispatcher tools, final McpResourceProvider resources, final McpPromptProvider prompts) {
        this(tools, resources, prompts, new McpRequestRegistry(), new McpEventBroker());
    }

    McpProtocol(
            final McpToolDispatcher tools,
            final McpResourceProvider resources,
            final McpPromptProvider prompts,
            final McpRequestRegistry requests) {
        this(tools, resources, prompts, requests, new McpEventBroker());
    }

    McpProtocol(
            final McpToolDispatcher tools,
            final McpResourceProvider resources,
            final McpPromptProvider prompts,
            final McpRequestRegistry requests,
            final McpEventBroker events) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.projector = new McpToolSurfaceProjector(this.tools);
        this.resources = Objects.requireNonNull(resources, "resources");
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.requests = Objects.requireNonNull(requests, "requests");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Handles for catalogs.
     *
     * @param tools the tools
     * @param resources the resources
     * @param prompts the prompts
     * @return the result
     */
    public static McpProtocol forCatalogs(
            final McpToolDispatcher tools, final McpResourceProvider resources, final McpPromptProvider prompts) {
        return new McpProtocol(tools, resources, prompts);
    }

    /**
     * Handles for catalogs.
     *
     * @param tools the tools
     * @param resources the resources
     * @param prompts the prompts
     * @param requests the requests
     * @return the result
     */
    public static McpProtocol forCatalogs(
            final McpToolDispatcher tools,
            final McpResourceProvider resources,
            final McpPromptProvider prompts,
            final McpRequestRegistry requests) {
        return new McpProtocol(tools, resources, prompts, requests);
    }

    /**
     * Handles for catalogs.
     *
     * @param tools the tools
     * @param resources the resources
     * @param prompts the prompts
     * @param requests the requests
     * @param events the events
     * @return the result
     */
    public static McpProtocol forCatalogs(
            final McpToolDispatcher tools,
            final McpResourceProvider resources,
            final McpPromptProvider prompts,
            final McpRequestRegistry requests,
            final McpEventBroker events) {
        return new McpProtocol(tools, resources, prompts, requests, events);
    }

    McpRequestRegistry requests() {
        return requests;
    }

    /**
     * Returns the immutable help catalog built from the live tool surface and bundled guides.
     *
     * @return the live help catalog
     */
    public McpHelpCatalog helpCatalog() {
        return projector.helpCatalog();
    }

    /**
     * Handles handle.
     *
     * @param message the message
     * @return the result
     */
    public Outcome handle(final Object message) {
        return handle(message, "local");
    }

    /**
     * Handles handle.
     *
     * @param message the message
     * @param sessionId the session id
     * @return the result
     */
    public Outcome handle(final Object message, final String sessionId) {
        return handle(message, sessionId, false);
    }

    /**
     * Handles handle.
     *
     * @param message the message
     * @param sessionId the session id
     * @param portable the portable
     * @return the result
     */
    public Outcome handle(final Object message, final String sessionId, final boolean portable) {
        return handle(message, sessionId, portable, McpSessionToolPolicy.DEFAULT, false);
    }

    /**
     * Handles a JSON-RPC MCP message using an explicit session tool policy and read-only mode.
     *
     * @param message the decoded JSON-RPC message object
     * @param sessionId the MCP session identifier
     * @param portable whether portable underscore tool names are active
     * @param policy the session tool exposure shape, capability scope, and strictness policy
     * @param readOnly whether read-only filtering is active for this request
     * @return the protocol handling outcome
     */
    public Outcome handle(
            final Object message,
            final String sessionId,
            final boolean portable,
            final McpSessionToolPolicy policy,
            final boolean readOnly) {
        final String cursorScope = Objects.requireNonNull(sessionId, "sessionId");
        final McpSessionToolPolicy effectivePolicy = policy == null ? McpSessionToolPolicy.DEFAULT : policy;
        if (!(message instanceof Map<?, ?> raw)) {
            return Outcome.response(200, error(null, -32600, "Invalid Request", null));
        }
        final Map<String, Object> request;
        try {
            request = stringMap(raw, "request");
        } catch (IllegalArgumentException failure) {
            return Outcome.response(200, error(null, -32600, "Invalid Request", failure.getMessage()));
        }
        final Object id = request.get("id");
        final boolean notification = !request.containsKey("id");
        if (!notification && !validRequestId(id)) {
            return Outcome.response(
                    200,
                    error(null, -32600, "Invalid Request", "id must be a string or an integer, and must not be null"));
        }
        if (!"2.0".equals(request.get("jsonrpc"))) {
            return notification
                    ? Outcome.accepted()
                    : Outcome.response(200, error(id, -32600, "Invalid Request", "jsonrpc must be 2.0"));
        }
        final Object methodValue = request.get("method");
        if (!(methodValue instanceof String method) || method.isBlank()) {
            return notification
                    ? Outcome.accepted()
                    : Outcome.response(200, error(id, -32600, "Invalid Request", "method is required"));
        }
        if (notification) {
            if ("notifications/cancelled".equals(method)) {
                try {
                    final Map<String, Object> params = params(request.get("params"));
                    only(params, "requestId", "reason", "_meta");
                    final Object requestId = params.get("requestId");
                    if (requestId == null) {
                        throw new IllegalArgumentException("requestId is required");
                    }
                    requests.cancel(cursorScope, requestId);
                } catch (IllegalArgumentException ignored) {
                    // JSON-RPC notifications never receive an error response.
                }
            }
            return Outcome.accepted();
        }

        if (CALL.equals(method)) {
            final Map<String, ?> resolved = resolveRequest(request, portable);
            return handleToolCall(cursorScope, id, resolved.get("params"), effectivePolicy, readOnly, portable);
        }

        try (McpRequestRegistry.Scope ignored = requests.enter(cursorScope, id)) {
            final Map<String, Object> params = params(request.get("params"));
            final Object result =
                    switch (method) {
                        case "initialize" -> initialize(params);
                        case "ping" -> Map.of();
                        case "tools/list" -> listTools(params, cursorScope, effectivePolicy, readOnly, portable);
                        case "resources/list" -> listResources(params, cursorScope);
                        case "resources/templates/list" -> listResourceTemplates(params, cursorScope);
                        case "resources/read" -> readResource(params);
                        case "resources/subscribe" -> subscribeResource(params, cursorScope);
                        case "resources/unsubscribe" -> unsubscribeResource(params, cursorScope);
                        case "prompts/list" -> listPrompts(params, cursorScope);
                        case "prompts/get" -> getPrompt(params);
                        default -> throw new MethodNotFound(method);
                    };
            return Outcome.response(200, success(id, result));
        } catch (McpResourceProvider.ResourceNotFoundException failure) {
            return Outcome.response(
                    200,
                    error(
                            id,
                            -32002,
                            "Resource not found",
                            failure.getMessage()
                                    + ". Discover valid URIs with resources/list and resources/templates/list before reading. "
                                    + "An unknown resource URI is not a connection failure and does not mean Cubism is closed."));
        } catch (McpResourceProvider.ResourceFailureException failure) {
            return Outcome.response(200, resourceFailure(id, failure));
        } catch (MethodNotFound failure) {
            return Outcome.response(200, error(id, -32601, "Method not found", failure.getMessage()));
        } catch (McpToolDispatcher.SchemaMismatchException failure) {
            return Outcome.response(200, error(id, -32602, failure.getMessage(), null));
        } catch (IllegalArgumentException failure) {
            return Outcome.response(200, error(id, -32602, "Invalid params", failure.getMessage()));
        } catch (java.util.concurrent.CancellationException failure) {
            return Outcome.response(200, error(id, -32800, "Request cancelled", null));
        } catch (RuntimeException failure) {
            return Outcome.response(200, error(id, -32603, "Internal error", "request failed"));
        }
    }

    private Outcome handleToolCall(
            final String sessionId,
            final Object id,
            final Object rawParams,
            final McpSessionToolPolicy policy,
            final boolean readOnly,
            final boolean portable) {
        final Map<String, Object> params;
        final String name;
        final Map<String, Object> arguments;
        try {
            params = params(rawParams);
            only(params, "name", "arguments", "_meta", "task");
            final Object nameValue = params.get("name");
            if (!(nameValue instanceof String toolName) || toolName.isBlank()) {
                throw new IllegalArgumentException("tool name is required");
            }
            name = toolName;
            arguments = params.containsKey("arguments")
                    ? stringMap(requiredMap(params.get("arguments"), "arguments"), "arguments")
                    : Map.of();
        } catch (IllegalArgumentException failure) {
            return Outcome.response(200, error(id, -32602, "Invalid params", failure.getMessage()));
        }

        if (McpToolSurfaceProjector.isMetaDiscoveryTool(name)) {
            try (McpRequestRegistry.Scope ignored = requests.enter(sessionId, id)) {
                final Map<String, Object> result =
                        switch (name) {
                            case McpToolSurfaceProjector.CATALOG_LIST_OPERATIONS ->
                                projector.listOperations(arguments, policy, readOnly);
                            case McpToolSurfaceProjector.CATALOG_GET_OPERATION ->
                                projector.getOperation(arguments, policy, readOnly, portable);
                            case McpToolSurfaceProjector.CATALOG_SEARCH ->
                                projector.searchCatalog(arguments, policy, readOnly);
                            case McpToolSurfaceProjector.CATALOG_GET_GUIDE_SECTION ->
                                projector.getGuideSection(arguments, policy, readOnly);
                            default -> throw new IllegalArgumentException("Unknown meta-discovery tool: " + name);
                        };
                return Outcome.response(200, success(id, result));
            } catch (IllegalArgumentException failure) {
                return Outcome.response(200, error(id, -32602, "Invalid params", failure.getMessage()));
            } catch (java.util.concurrent.CancellationException failure) {
                return Outcome.response(200, success(id, cancelledToolResult()));
            } catch (RuntimeException failure) {
                return Outcome.response(200, error(id, -32603, "Internal error", "request failed"));
            }
        }

        if (McpToolSurfaceProjector.isCatalogCallTool(name) || projector.isFamilyTool(name)) {
            try {
                projector.rejectUnresolvedMetaOrFamilyCall(name, arguments, portable);
            } catch (IllegalArgumentException failure) {
                return Outcome.response(200, error(id, -32602, "Invalid params", failure.getMessage()));
            }
        }

        final McpRegisteredTool registration;
        try {
            registration = tools.registration(name);
        } catch (IllegalArgumentException unknownTool) {
            return Outcome.response(200, error(id, -32602, "Invalid params", unknownTool.getMessage()));
        }

        final boolean readOnlyInvocation = registration.effect() == McpOperationEffect.READ
                || tools.isReadOnlyCall(registration.name(), arguments);
        if (readOnly && !readOnlyInvocation) {
            return Outcome.response(200, readOnlyDenied(id, registration));
        }
        if (policy.scope() == McpCapabilityScope.READ_ONLY && !readOnlyInvocation) {
            return Outcome.response(200, scopeDenied(id, registration, policy));
        }
        if (policy.strictScope() && !policy.scope().matches(registration)) {
            return Outcome.response(200, scopeDenied(id, registration, policy));
        }

        if (readOnlyInvocation) {
            try (McpRequestRegistry.Scope ignored = requests.enter(sessionId, id)) {
                return Outcome.response(
                        200,
                        success(
                                id,
                                McpRequestRegistry.withToolPolicy(
                                        policy, readOnly, () -> tools.call(registration.name(), arguments))));
            } catch (McpToolDispatcher.SchemaMismatchException failure) {
                return Outcome.response(200, error(id, -32602, failure.getMessage(), null));
            } catch (IllegalArgumentException failure) {
                return Outcome.response(200, error(id, -32602, "Invalid params", failure.getMessage()));
            } catch (java.util.concurrent.CancellationException failure) {
                return Outcome.response(200, success(id, cancelledToolResult()));
            } catch (RuntimeException failure) {
                return Outcome.response(200, error(id, -32603, "Internal error", "request failed"));
            }
        }

        final Object responseId = McpRequestRegistry.normalizeResponseId(id);
        final String requestDigest = McpDigests.canonicalJsonSha256Hex(
                linked(entry("name", registration.name()), entry("arguments", arguments)));
        final McpRequestRegistry.IdempotentEntry gate = requests.enterIdempotent(sessionId, id, requestDigest);
        if (gate instanceof McpRequestRegistry.IdempotentEntry.Conflict conflict) {
            return Outcome.response(200, idempotencyConflict(responseId, conflict.message()));
        }
        if (gate instanceof McpRequestRegistry.IdempotentEntry.Replay replay) {
            return withResponseId(replay.outcome(), responseId);
        }
        if (gate instanceof McpRequestRegistry.IdempotentEntry.InFlight inFlight) {
            return awaitInFlight(responseId, inFlight.future());
        }

        final McpRequestRegistry.IdempotentScope scope = ((McpRequestRegistry.IdempotentEntry.Execute) gate).scope();
        Outcome outcome = null;
        boolean cacheable = false;
        try {
            final Map<String, Object> result = McpRequestRegistry.withToolPolicy(
                    policy, readOnly, () -> tools.call(registration.name(), arguments));
            outcome = Outcome.response(200, success(responseId, result));
            cacheable = !isPreExecutionRejection(result);
            return outcome;
        } catch (McpToolDispatcher.SchemaMismatchException failure) {
            outcome = Outcome.response(200, error(responseId, -32602, failure.getMessage(), null));
            return outcome;
        } catch (IllegalArgumentException failure) {
            outcome = Outcome.response(200, error(responseId, -32602, "Invalid params", failure.getMessage()));
            return outcome;
        } catch (java.util.concurrent.CancellationException failure) {
            if (scope.isHostSubmitted()) {
                outcome = Outcome.response(200, success(responseId, unknownOutcomeAfterCancellationToolResult()));
                cacheable = true;
            } else if (scope.isCancelled()) {
                outcome = Outcome.response(200, success(responseId, cancelledToolResult()));
            } else {
                // Unsolicited CancellationException without a pre-commit cancellation signal:
                // cache a non-retryable receipt so a same-id retry cannot re-execute an ambiguous write.
                outcome = Outcome.response(200, success(responseId, nonRetryableCancelledToolResult()));
                cacheable = true;
            }
            return outcome;
        } catch (RuntimeException failure) {
            outcome = Outcome.response(200, error(responseId, -32603, "Internal error", "request failed"));
            return outcome;
        } finally {
            if (cacheable && outcome != null) {
                scope.complete(outcome);
            } else if (outcome != null) {
                scope.fail(outcome);
            } else {
                scope.close();
            }
        }
    }

    private static boolean isPreExecutionRejection(final Map<String, Object> toolResult) {
        if (!(toolResult.get("structuredContent") instanceof Map<?, ?> structured)) return false;
        return "REJECTED_REQUEST".equals(structured.get("outcome"));
    }

    private Outcome awaitInFlight(
            final Object responseId, final java.util.concurrent.CompletableFuture<Outcome> future) {
        final long timeoutMs = requests.inFlightWaitTimeout().toMillis();
        try {
            return withResponseId(future.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS), responseId);
        } catch (java.util.concurrent.TimeoutException timedOut) {
            return Outcome.response(200, requestInFlightError(responseId, timeoutMs));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            // Do not cancel the shared future; the underlying write continues to completion.
            return Outcome.response(200, requestInFlightError(responseId, timeoutMs));
        } catch (java.util.concurrent.CancellationException cancelled) {
            return Outcome.response(200, success(responseId, cancelledToolResult()));
        } catch (java.util.concurrent.ExecutionException failed) {
            if (failed.getCause() instanceof McpRequestRegistry.SessionDroppedException) {
                return Outcome.response(
                        200,
                        error(
                                responseId,
                                -32000,
                                "Session closed",
                                linked(
                                        entry("code", "SESSION_CLOSED"),
                                        entry(
                                                "message",
                                                "The MCP session was closed while the write request was in flight."))));
            }
            if (failed.getCause() instanceof java.util.concurrent.CancellationException) {
                return Outcome.response(200, success(responseId, cancelledToolResult()));
            }
            return Outcome.response(200, error(responseId, -32603, "Internal error", "request failed"));
        }
    }

    private static Outcome withResponseId(final Outcome outcome, final Object responseId) {
        if (outcome == null || outcome.body() == null) return outcome;
        if (Objects.equals(outcome.body().get("id"), responseId)) {
            return outcome;
        }
        final LinkedHashMap<String, Object> rewritten = new LinkedHashMap<>(outcome.body());
        rewritten.put("id", responseId);
        return Outcome.response(outcome.status(), rewritten);
    }

    private static Map<String, Object> requestInFlightError(final Object id, final long timeoutMs) {
        final long retryAfterMs = Math.max(100L, Math.min(1000L, timeoutMs));
        return error(
                id,
                -32000,
                "Request still in flight",
                linked(
                        entry("code", "REQUEST_IN_FLIGHT"),
                        entry("retryWithSameId", true),
                        entry("retryAfterMs", retryAfterMs),
                        entry(
                                "recovery",
                                "The original write request is still executing. Resend the exact original request "
                                        + "envelope with the same id to recover its outcome.")));
    }

    private static Map<String, Object> unknownOutcomeAfterCancellationToolResult() {
        final Map<String, Object> output = linked(
                entry("ok", false),
                entry("outcome", "OUTCOME_UNKNOWN"),
                entry("retryable", false),
                entry(
                        "error",
                        linked(
                                entry("code", "OUTCOME_UNKNOWN"),
                                entry(
                                        "message",
                                        "MCP request was cancelled after host submission; write outcome is unknown. "
                                                + "Do not retry with a new id; inspect current document state instead."))));
        return linked(
                entry(
                        "content",
                        java.util.List.of(linked(entry("type", "text"), entry("text", Json.stringify(output))))),
                entry("structuredContent", output),
                entry("isError", true));
    }

    private static Map<String, Object> nonRetryableCancelledToolResult() {
        final Map<String, Object> output = linked(
                entry("ok", false),
                entry("outcome", "OUTCOME_UNKNOWN"),
                entry("retryable", false),
                entry(
                        "error",
                        linked(
                                entry("code", "CANCELLED"),
                                entry(
                                        "message",
                                        "MCP write request was cancelled without a pre-commit guarantee; "
                                                + "write outcome is unknown. Do not retry with a new id; inspect "
                                                + "current document state instead."))));
        return linked(
                entry(
                        "content",
                        java.util.List.of(linked(entry("type", "text"), entry("text", Json.stringify(output))))),
                entry("structuredContent", output),
                entry("isError", true));
    }

    private static Map<String, Object> idempotencyConflict(final Object id, final String detail) {
        return error(
                id,
                -32602,
                "Idempotency conflict",
                linked(
                        entry("code", "IDEMPOTENCY_CONFLICT"),
                        entry("message", detail),
                        entry(
                                "recovery",
                                "Generate a new unique JSON-RPC request id for a different write request, "
                                        + "or resend the exact original request envelope with the same id to recover its outcome.")));
    }

    private static boolean validRequestId(final Object id) {
        if (id instanceof String) return true;
        if (!(id instanceof Number number)) return false;
        try {
            return new java.math.BigDecimal(number.toString())
                            .stripTrailingZeros()
                            .scale()
                    <= 0;
        } catch (NumberFormatException failure) {
            return false;
        }
    }

    static Map<String, Object> parseError(final String detail) {
        return error(null, -32700, "Parse error", detail);
    }

    static Map<String, Object> invalidHeaderParams(final Object id, final String detail) {
        return error(id, -32602, "Invalid params", detail);
    }

    private static Map<String, Object> readOnlyDenied(final Object id, final McpRegisteredTool registration) {
        return error(
                id,
                -32001,
                "Write tool denied in read-only mode",
                linked(
                        entry("code", "READ_ONLY_DENIED"),
                        entry("tool", registration.name()),
                        entry("domain", registration.domain()),
                        entry("effect", registration.effect().name()),
                        entry("readOnly", true),
                        entry(
                                "recovery",
                                "This request is running in read-only mode. Reconnect with write access enabled "
                                        + "to execute mutating tools.")));
    }

    private static Map<String, Object> scopeDenied(
            final Object id, final McpRegisteredTool registration, final McpSessionToolPolicy policy) {
        final String recovery = policy.scope() == McpCapabilityScope.READ_ONLY
                ? "This session uses capability scope 'read_only', which blocks all mutating tools. "
                        + "Reconnect with a writable X-Turboism-Tool-Scope (for example 'modeling', 'animation', "
                        + "'authoring', or 'all') to execute writes."
                : "This session enforces strict capability scope '"
                        + policy.scope().wireName()
                        + "'. Reconnect with an expanded X-Turboism-Tool-Scope (for example 'all') "
                        + "or set X-Turboism-Strict-Scope: false to permit on-demand cross-domain calls.";
        return error(
                id,
                -32602,
                "Tool outside session capability scope",
                linked(
                        entry("code", "SCOPE_DENIED"),
                        entry("tool", registration.name()),
                        entry("domain", registration.domain()),
                        entry("scope", policy.scope().wireName()),
                        entry("strictScope", policy.strictScope()),
                        entry("recovery", recovery)));
    }

    private static Map<String, Object> resourceFailure(
            final Object id, final McpResourceProvider.ResourceFailureException failure) {
        return switch (failure.failureKind()) {
            case INVALID_QUERY -> error(id, -32602, "Invalid params", failure.getMessage());
            case PERMISSION_DENIED -> error(id, -32001, "Resource permission denied", failure.getMessage());
            case UNAVAILABLE -> error(id, -32003, "Resource unavailable", failure.getMessage());
            case TIMEOUT -> error(id, -32004, "Resource read timed out", failure.getMessage());
            case STALE_STATE ->
                error(
                        id,
                        -32005,
                        "Resource state stale",
                        linked(
                                entry("code", "STALE_STATE"),
                                entry("message", failure.getMessage()),
                                entry("recovery", McpProtocolConstants.STALE_RECOVERY_HINT)));
            case FAILED -> error(id, -32603, "Internal error", "resource read failed");
        };
    }

    static java.util.Optional<String> negotiatedVersion(final Outcome outcome) {
        final Map<String, ?> envelope = outcome.body();
        if (envelope == null) return java.util.Optional.empty();
        if (!(envelope.get("result") instanceof Map<?, ?> result)) return java.util.Optional.empty();
        final Object value = result.get("protocolVersion");
        return value instanceof String version && SUPPORTED_VERSIONS.contains(version)
                ? java.util.Optional.of(version)
                : java.util.Optional.empty();
    }

    static Map<String, Object> unsupportedProtocolVersion(
            final String requested, final java.util.List<String> supported) {
        return error(
                null,
                -32022,
                "Unsupported protocol version",
                linked(
                        entry("requested", Objects.requireNonNull(requested, "requested")),
                        entry("supported", java.util.List.copyOf(supported))));
    }

    private Map<String, Object> initialize(final Map<String, Object> params) {
        only(params, "protocolVersion", "capabilities", "clientInfo", "_meta");
        final Object requested = params.get("protocolVersion");
        if (!(requested instanceof String version) || version.isBlank()) {
            throw new IllegalArgumentException("protocolVersion is required");
        }
        if (params.containsKey("capabilities") && !(params.get("capabilities") instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("capabilities must be an object");
        }
        if (params.containsKey("clientInfo") && !(params.get("clientInfo") instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("clientInfo must be an object");
        }
        final String negotiated = SUPPORTED_VERSIONS.contains(version) ? version : VERSION;
        return linked(
                entry("protocolVersion", negotiated),
                entry(
                        "capabilities",
                        linked(
                                entry("tools", linked(entry("listChanged", false))),
                                entry("resources", linked(entry("subscribe", true), entry("listChanged", true))),
                                entry("prompts", linked(entry("listChanged", false))))),
                entry(
                        "serverInfo",
                        linked(
                                entry("name", "turboism-mcp"),
                                entry("title", "Turboism MCP Server"),
                                entry("version", "0.2.0"),
                                entry(
                                        "description",
                                        "Typed Turboism Cubism resources, workflows, and authoring operations."))),
                entry("instructions", RESOURCE_INSTRUCTIONS));
    }

    /** Authorization and dispatch must see the same registered name. Nested tool arguments retain their original values. */
    Map<String, ?> canonicalRequest(final Map<String, ?> request) {
        return resolveRequest(request, true);
    }

    /**
     * Resolves portable tool names and unwraps {@code turboism.family.<domain>} and
     * {@code turboism.catalog.call} invocations into their underlying canonical tool name and
     * arguments so transport security, host-lane routing, and write idempotency see the exact
     * target operation.
     */
    Map<String, ?> resolveRequest(final Map<String, ?> request, final boolean portable) {
        return projector.resolveRequest(request, portable);
    }

    private Map<String, Object> listTools(
            final Map<String, Object> params,
            final String sessionId,
            final McpSessionToolPolicy policy,
            final boolean readOnly,
            final boolean portable) {
        return page("tools", projector.listDefinitions(policy, readOnly, portable), params, sessionId);
    }

    private Map<String, Object> listResources(final Map<String, Object> params, final String sessionId) {
        return page("resources", resources.resources(), params, sessionId);
    }

    private Map<String, Object> listResourceTemplates(final Map<String, Object> params, final String sessionId) {
        return page("resourceTemplates", resources.templates(), params, sessionId);
    }

    private Map<String, Object> readResource(final Map<String, Object> params) {
        only(params, "uri", "_meta");
        final String uri = McpToolArgParsers.requiredNonBlankString(params, "uri");
        return linked(entry("contents", resources.read(uri)));
    }

    private Map<String, Object> subscribeResource(final Map<String, Object> params, final String sessionId) {
        only(params, "uri", "_meta");
        final String uri = McpToolArgParsers.requiredNonBlankString(params, "uri");
        if (!resources.supportsUri(uri)) {
            throw new McpResourceProvider.ResourceNotFoundException(uri);
        }
        events.subscribe(sessionId, uri);
        return Map.of();
    }

    private Map<String, Object> unsubscribeResource(final Map<String, Object> params, final String sessionId) {
        only(params, "uri", "_meta");
        final String uri = McpToolArgParsers.requiredNonBlankString(params, "uri");
        if (!resources.supportsUri(uri)) {
            throw new McpResourceProvider.ResourceNotFoundException(uri);
        }
        events.unsubscribe(sessionId, uri);
        return Map.of();
    }

    private Map<String, Object> listPrompts(final Map<String, Object> params, final String sessionId) {
        return page("prompts", prompts.definitions(), params, sessionId);
    }

    private Map<String, Object> getPrompt(final Map<String, Object> params) {
        only(params, "name", "arguments", "_meta");
        final String name = McpToolArgParsers.requiredNonBlankString(params, "name");
        final Map<String, Object> arguments = params.containsKey("arguments")
                ? stringMap(requiredMap(params.get("arguments"), "arguments"), "arguments")
                : Map.of();
        return prompts.get(name, arguments);
    }

    private static Map<String, Object> page(
            final String key,
            final java.util.List<Map<String, Object>> values,
            final Map<String, Object> params,
            final String sessionId) {
        only(params, "cursor", "_meta");
        final int offset = cursorOffset(params.get("cursor"), key, sessionId, values.size());
        final int end = Math.min(offset + DEFAULT_PAGE_SIZE, values.size());
        final LinkedHashMap<String, Object> result = linked(entry(key, new ArrayList<>(values.subList(offset, end))));
        if (end < values.size()) {
            result.put("nextCursor", encodeCursor(sessionId, key, end));
        }
        return result;
    }

    private static int cursorOffset(final Object value, final String key, final String sessionId, final int size) {
        if (value == null) return 0;
        if (!(value instanceof String cursor) || cursor.isBlank()) {
            throw new IllegalArgumentException("cursor must be a non-blank string");
        }
        final String decoded;
        try {
            decoded = new String(
                    java.util.Base64.getUrlDecoder().decode(cursor), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("cursor is invalid", failure);
        }
        final String[] components = decoded.split("\\n", -1);
        if (components.length != 3 || !sessionId.equals(components[0]) || !key.equals(components[1])) {
            throw new IllegalArgumentException("cursor is not valid for this session and method");
        }
        try {
            final int offset = Integer.parseInt(components[2]);
            if (offset <= 0 || offset >= size) {
                throw new IllegalArgumentException("cursor offset is out of range");
            }
            return offset;
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("cursor offset is invalid", failure);
        }
    }

    private static String encodeCursor(final String sessionId, final String key, final int offset) {
        final byte[] payload =
                (sessionId + "\n" + key + "\n" + offset).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
    }

    private static Map<String, Object> params(final Object value) {
        if (value == null) return Map.of();
        return stringMap(requiredMap(value, "params"), "params");
    }

    private static Map<?, ?> requiredMap(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        return map;
    }

    private static Map<String, Object> stringMap(final Map<?, ?> raw, final String label) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " contains a non-string key");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final java.util.Set<String> names = java.util.Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) throw new IllegalArgumentException("unknown parameter: " + key);
        }
    }

    private static Map<String, Object> success(final Object id, final Object result) {
        return linked(entry("jsonrpc", "2.0"), entry("id", id), entry("result", result));
    }

    private static Map<String, Object> cancelledToolResult() {
        final Map<String, Object> output = linked(
                entry("ok", false),
                entry(
                        "error",
                        linked(
                                entry("code", "CANCELLED"),
                                entry("message", "MCP request was cancelled before host submission"))));
        return linked(
                entry(
                        "content",
                        java.util.List.of(linked(entry("type", "text"), entry("text", Json.stringify(output))))),
                entry("structuredContent", output),
                entry("isError", true));
    }

    private static Map<String, Object> error(final Object id, final int code, final String message, final Object data) {
        final LinkedHashMap<String, Object> failure = linked(entry("code", code), entry("message", message));
        if (data != null) failure.put("data", data);
        return linked(entry("jsonrpc", "2.0"), entry("id", id), entry("error", failure));
    }

    /** Cross-package type {@code Outcome}. */
    public record Outcome(int status, Map<String, ?> body) {
        static Outcome accepted() {
            return new Outcome(202, null);
        }

        static Outcome response(final int status, final Map<String, ?> body) {
            return new Outcome(status, Objects.requireNonNull(body, "body"));
        }
    }

    private static final class MethodNotFound extends RuntimeException {
        private MethodNotFound(final String method) {
            super("Unknown MCP method: " + method);
        }
    }
}

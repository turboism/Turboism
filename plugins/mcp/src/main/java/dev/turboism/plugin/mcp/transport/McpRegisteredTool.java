package dev.turboism.plugin.mcp.transport;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** One typed MCP registration with separate standalone and in-process invocation paths. */
public final class McpRegisteredTool {

    /** Cross-package type {@code Handler}. */
    @FunctionalInterface
    public interface Handler {
        /**
         * Handles call.
         *
         * @param arguments the arguments
         * @return the result
         */
        Map<String, Object> call(Map<String, Object> arguments);
    }

    /** Result of pre-EDT argument preparation: either a validated input or an early response envelope. */
    public sealed interface PrepareResult<P> {
        /** Cross-package type {@code Ready}. */
        record Ready<P>(P value) implements PrepareResult<P> {}

        /** Cross-package type {@code Complete}. */
        record Complete<P>(Map<String, Object> response) implements PrepareResult<P> {
            /**
             * Creates a new {@code Complete} instance.
             *
             * @param response the response
             */
            public Complete {
                Objects.requireNonNull(response, "response");
            }
        }
    }

    /** JSON-Pointer prefix that addresses a definition in the enclosing schema document root. */
    private static final String DEFINITIONS_POINTER = "#/$defs/";

    private static final int MAX_SCHEMA_DEPTH = 64;
    private static final String INPUT_SCHEMA = "inputSchema";
    private static final String OUTPUT_SCHEMA = "outputSchema";
    private static final String SCHEMA_TYPE = "type";
    private static final String OBJECT_TYPE = "object";
    private static final String NAMESPACE_PREFIX = "turboism.";
    private static final String DEFAULT_DOMAIN = "general";

    private final Map<String, Object> publicDefinition;
    private final String name;
    private final String domain;
    private final McpOperationEffect effect;
    private final java.util.Set<McpCapabilityScope> capabilityScopes;
    private final McpExecutionAffinity affinity;
    private final boolean transactionEligible;
    private final McpVersionSupport versionSupport;
    private final boolean exactOutputSchema;
    private final boolean supportsJobAwait;
    private final Handler rawHandler;
    private final Handler publicHandler;

    private McpRegisteredTool(
            final Map<String, Object> publicDefinition,
            final McpOperationEffect effect,
            final McpExecutionAffinity affinity,
            final boolean transactionEligible,
            final McpVersionSupport versionSupport,
            final boolean exactOutputSchema,
            final Handler rawHandler,
            final Handler publicHandler) {
        this.publicDefinition = immutableDefinition(publicDefinition);
        this.name = requiredText(this.publicDefinition, "name");
        this.domain = domainOf(this.name);
        this.effect = Objects.requireNonNull(effect, "effect");
        this.capabilityScopes = McpCapabilityScope.scopesFor(this.domain, this.effect);
        this.affinity = Objects.requireNonNull(affinity, "affinity");
        this.transactionEligible = transactionEligible;
        this.versionSupport = Objects.requireNonNull(versionSupport, "versionSupport");
        this.exactOutputSchema = exactOutputSchema;
        this.supportsJobAwait = declaresJobAwait(this.publicDefinition);
        this.rawHandler = Objects.requireNonNull(rawHandler, "rawHandler");
        this.publicHandler = Objects.requireNonNull(publicHandler, "publicHandler");
        validateRegistration();
    }

    /**
     * Handles typed.
     *
     * @param publicDefinition the public definition
     * @param effect the effect
     * @param affinity the affinity
     * @param transactionEligible the transaction eligible
     * @param versionSupport the version support
     * @param execution the execution
     * @param rawHandler the raw handler
     * @return the result
     */
    public static McpRegisteredTool typed(
            final Map<String, Object> publicDefinition,
            final McpOperationEffect effect,
            final McpExecutionAffinity affinity,
            final boolean transactionEligible,
            final McpVersionSupport versionSupport,
            final McpExecutionBridge execution,
            final Handler rawHandler) {
        final Map<String, Object> definition = immutableDefinition(publicDefinition);
        requiredText(definition, "name");
        requiredText(definition, "title");
        requiredText(definition, "description");
        requiredSchema(definition, INPUT_SCHEMA);
        requiredSchema(definition, OUTPUT_SCHEMA);
        final McpExecutionBridge checkedExecution = Objects.requireNonNull(execution, "execution");
        final Handler checkedRaw = Objects.requireNonNull(rawHandler, "rawHandler");
        final Handler standalone = arguments -> switch (Objects.requireNonNull(affinity, "affinity")) {
            case DIRECT -> checkedExecution.direct(() -> checkedRaw.call(arguments));
            case UI_THREAD -> checkedExecution.ui(() -> checkedRaw.call(arguments));
            case COMPLETION_STAGE ->
                checkedExecution.stage(() -> CompletableFuture.completedFuture(checkedRaw.call(arguments)));
        };
        return new McpRegisteredTool(
                definition,
                effect,
                affinity,
                transactionEligible,
                Objects.requireNonNull(versionSupport, "versionSupport"),
                isExactSchema(
                        definition.get(OUTPUT_SCHEMA),
                        0,
                        definitionsOf(definition.get(OUTPUT_SCHEMA)),
                        new java.util.HashSet<>()),
                checkedRaw,
                standalone);
    }

    /**
     * Registers a UI-thread tool split into a brief EDT snapshot phase and an off-EDT compute phase.
     *
     * <p>Standalone invocation keeps {@link McpExecutionAffinity#UI_THREAD} routing, runs only
     * {@code snapshot} on the UI scheduler, checks cancellation via
     * {@link McpRequestRegistry#throwIfCancelled()}, and executes {@code compute} on the calling
     * MCP worker thread. In-process {@link #invokeRaw(Map)} executes both phases sequentially on
     * the caller thread without re-enqueuing onto the UI scheduler.</p>
     * @param <S> the snapshot type
     * @param publicDefinition the public definition
     * @param effect the effect
     * @param transactionEligible the transaction eligible
     * @param versionSupport the version support
     * @param execution the execution
     * @param snapshot the snapshot
     * @param compute the compute
     * @return the result
     */
    public static <S> McpRegisteredTool typedUiSnapshot(
            final Map<String, Object> publicDefinition,
            final McpOperationEffect effect,
            final boolean transactionEligible,
            final McpVersionSupport versionSupport,
            final McpExecutionBridge execution,
            final Function<Map<String, Object>, S> snapshot,
            final Function<S, Map<String, Object>> compute) {
        return typedUiSnapshot(
                publicDefinition,
                effect,
                transactionEligible,
                versionSupport,
                execution,
                arguments -> new PrepareResult.Ready<>(arguments),
                snapshot,
                compute);
    }

    /**
     * Registers a UI-thread tool split into pre-EDT argument preparation, a brief EDT snapshot
     * phase, and an off-EDT compute phase.
     *
     * <p>When {@code prepare} returns {@link PrepareResult.Complete}, the standalone path returns
     * that response immediately on the calling MCP worker thread without hopping to the UI thread.</p>
     * @param <P> the prepared argument type
     * @param <S> the snapshot type
     * @param publicDefinition the public definition
     * @param effect the effect
     * @param transactionEligible the transaction eligible
     * @param versionSupport the version support
     * @param execution the execution
     * @param prepare the prepare
     * @param snapshot the snapshot
     * @param compute the compute
     * @return the result
     */
    public static <P, S> McpRegisteredTool typedUiSnapshot(
            final Map<String, Object> publicDefinition,
            final McpOperationEffect effect,
            final boolean transactionEligible,
            final McpVersionSupport versionSupport,
            final McpExecutionBridge execution,
            final Function<Map<String, Object>, PrepareResult<P>> prepare,
            final Function<P, S> snapshot,
            final Function<S, Map<String, Object>> compute) {
        final Map<String, Object> definition = immutableDefinition(publicDefinition);
        requiredText(definition, "name");
        requiredText(definition, "title");
        requiredText(definition, "description");
        requiredSchema(definition, INPUT_SCHEMA);
        requiredSchema(definition, OUTPUT_SCHEMA);
        final McpExecutionBridge checkedExecution = Objects.requireNonNull(execution, "execution");
        final Function<Map<String, Object>, PrepareResult<P>> checkedPrepare =
                Objects.requireNonNull(prepare, "prepare");
        final Function<P, S> checkedSnapshot = Objects.requireNonNull(snapshot, "snapshot");
        final Function<S, Map<String, Object>> checkedCompute = Objects.requireNonNull(compute, "compute");
        final Handler inProcess = arguments -> {
            final PrepareResult<P> prepared = Objects.requireNonNull(checkedPrepare.apply(arguments), "prepared");
            if (prepared instanceof PrepareResult.Complete<P> complete) {
                return complete.response();
            }
            final P input = ((PrepareResult.Ready<P>) prepared).value();
            return checkedCompute.apply(checkedSnapshot.apply(input));
        };
        final Handler standalone = arguments -> {
            McpRequestRegistry.throwIfCancelled();
            final PrepareResult<P> prepared = Objects.requireNonNull(checkedPrepare.apply(arguments), "prepared");
            if (prepared instanceof PrepareResult.Complete<P> complete) {
                return complete.response();
            }
            final P input = ((PrepareResult.Ready<P>) prepared).value();
            final S captured = checkedExecution.ui(() -> checkedSnapshot.apply(input));
            McpRequestRegistry.throwIfCancelled();
            return checkedCompute.apply(captured);
        };
        return new McpRegisteredTool(
                definition,
                effect,
                McpExecutionAffinity.UI_THREAD,
                transactionEligible,
                Objects.requireNonNull(versionSupport, "versionSupport"),
                isExactSchema(
                        definition.get(OUTPUT_SCHEMA),
                        0,
                        definitionsOf(definition.get(OUTPUT_SCHEMA)),
                        new java.util.HashSet<>()),
                inProcess,
                standalone);
    }

    /**
     * Handles legacy.
     *
     * @param publicDefinition the public definition
     * @param handler the handler
     * @return the result
     */
    public static McpRegisteredTool legacy(final Map<String, Object> publicDefinition, final Handler handler) {
        final Map<String, Object> definition = immutableDefinition(publicDefinition);
        final Handler checked = Objects.requireNonNull(handler, "handler");
        return new McpRegisteredTool(
                definition,
                inferLegacyEffect(definition),
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.unscoped(),
                false,
                checked,
                checked);
    }

    /**
     * Handles with public handler.
     *
     * @param handler the handler
     * @return the result
     */
    public McpRegisteredTool withPublicHandler(final Handler handler) {
        return withHandlers(Objects.requireNonNull(handler, "handler"), rawHandler);
    }

    /**
     * Handles with handlers.
     *
     * @param standaloneHandler the standalone handler
     * @param inProcessHandler the in process handler
     * @return the result
     */
    public McpRegisteredTool withHandlers(final Handler standaloneHandler, final Handler inProcessHandler) {
        return new McpRegisteredTool(
                publicDefinition,
                effect,
                affinity,
                transactionEligible,
                versionSupport,
                exactOutputSchema,
                Objects.requireNonNull(inProcessHandler, "inProcessHandler"),
                Objects.requireNonNull(standaloneHandler, "standaloneHandler"));
    }

    /**
     * Handles name.
     *
     * @return the result
     */
    public String name() {
        return name;
    }

    /**
     * Returns the normalized domain namespace derived from the tool name (for example {@code authoring}
     * for {@code turboism.authoring.meshes.read}).
     *
     * @return the normalized domain identifier
     */
    public String domain() {
        return domain;
    }

    /**
     * Returns the immutable set of capability scopes that include this tool.
     *
     * @return the matching capability scopes
     */
    public java.util.Set<McpCapabilityScope> capabilityScopes() {
        return capabilityScopes;
    }

    /**
     * Reports whether this tool belongs to the given capability scope.
     *
     * @param scope the capability scope
     * @return {@code true} if this tool is included in {@code scope}
     */
    public boolean matchesScope(final McpCapabilityScope scope) {
        return capabilityScopes.contains(Objects.requireNonNull(scope, "scope"));
    }

    /**
     * Derives the normalized tool domain prefix from a canonical MCP tool name.
     *
     * @param toolName canonical MCP tool name (for example {@code turboism.model_objects.read})
     * @return the normalized domain prefix
     */
    public static String domainOf(final String toolName) {
        final String trimmed = Objects.requireNonNull(toolName, "toolName").strip();
        final String remainder =
                trimmed.startsWith(NAMESPACE_PREFIX) ? trimmed.substring(NAMESPACE_PREFIX.length()) : trimmed;
        final int dot = remainder.indexOf('.');
        final String candidate = dot > 0 ? remainder.substring(0, dot) : remainder;
        return candidate.isBlank() ? DEFAULT_DOMAIN : candidate;
    }

    /**
     * Handles public definition.
     *
     * @return the result
     */
    public Map<String, Object> publicDefinition() {
        return publicDefinition;
    }

    /**
     * Handles effect.
     *
     * @return the result
     */
    public McpOperationEffect effect() {
        return effect;
    }

    /**
     * Handles affinity.
     *
     * @return the result
     */
    public McpExecutionAffinity affinity() {
        return affinity;
    }

    /**
     * Handles transaction eligible.
     *
     * @return the result
     */
    public boolean transactionEligible() {
        return transactionEligible;
    }

    /**
     * Handles version support.
     *
     * @return the result
     */
    public McpVersionSupport versionSupport() {
        return versionSupport;
    }

    /**
     * Handles exact output schema.
     *
     * @return the result
     */
    public boolean exactOutputSchema() {
        return exactOutputSchema;
    }

    boolean supportsJobAwait() {
        return supportsJobAwait;
    }

    /**
     * Handles invoke public.
     *
     * @param arguments the arguments
     * @return the result
     */
    public Map<String, Object> invokePublic(final Map<String, Object> arguments) {
        return publicHandler.call(arguments);
    }

    /**
     * Handles invoke raw.
     *
     * @param arguments the arguments
     * @return the result
     */
    public Map<String, Object> invokeRaw(final Map<String, Object> arguments) {
        return rawHandler.call(arguments);
    }

    private void validateRegistration() {
        if (transactionEligible && effect != McpOperationEffect.READ && effect != McpOperationEffect.UNDOABLE_WRITE) {
            throw new IllegalArgumentException("Transaction-eligible MCP tool must be READ or UNDOABLE_WRITE: " + name);
        }
        if (transactionEligible && !exactOutputSchema) {
            throw new IllegalArgumentException(
                    "Transaction-eligible MCP tool requires an exact output schema: " + name);
        }
        if (transactionEligible && affinity == McpExecutionAffinity.COMPLETION_STAGE) {
            throw new IllegalArgumentException(
                    "Completion-stage MCP tool cannot run inside a synchronous authoring transaction: " + name);
        }
        if (versionSupport.scoped()) {
            final String capabilityId = versionSupport.providerCapabilityId();
            if (effect == McpOperationEffect.READ && capabilityId.endsWith(".write")) {
                throw new IllegalArgumentException("READ MCP tool cannot declare a .write provider capability: "
                        + name
                        + " ("
                        + capabilityId
                        + ")");
            }
            if (effect == McpOperationEffect.UNDOABLE_WRITE && capabilityId.endsWith(".read")) {
                throw new IllegalArgumentException(
                        "UNDOABLE_WRITE MCP tool cannot declare a .read provider capability: "
                                + name
                                + " ("
                                + capabilityId
                                + ")");
            }
            final List<McpVersionSupport.OperationSupport> operations = versionSupport.operations();
            if (!operations.isEmpty()) {
                if (transactionEligible) {
                    boolean anyEligible = false;
                    for (McpVersionSupport.OperationSupport operation : operations) {
                        if (operation.availability() == McpVersionSupport.Availability.AVAILABLE
                                && operation.transactionEligible()) {
                            anyEligible = true;
                        }
                    }
                    if (!anyEligible) {
                        throw new IllegalArgumentException(
                                "Transaction-eligible MCP tool has no transaction-eligible available operation: "
                                        + name);
                    }
                } else {
                    for (McpVersionSupport.OperationSupport operation : operations) {
                        if (operation.transactionEligible()) {
                            throw new IllegalArgumentException(
                                    "Non-transaction-eligible MCP tool declares transaction-eligible operation: "
                                            + name
                                            + " ("
                                            + operation.operation()
                                            + ")");
                        }
                    }
                }
            }
        }
    }

    private static boolean declaresJobAwait(final Map<String, Object> definition) {
        if (!(definition.get(INPUT_SCHEMA) instanceof Map<?, ?> schema)) {
            return false;
        }
        if (!(schema.get("properties") instanceof Map<?, ?> properties)) {
            return false;
        }
        return properties.containsKey(McpJobAwait.PARAM);
    }

    private static McpOperationEffect inferLegacyEffect(final Map<String, Object> definition) {
        final String name = requiredText(definition, "name");
        final Object annotationsValue = definition.get("annotations");
        if (annotationsValue instanceof Map<?, ?> annotations && Boolean.TRUE.equals(annotations.get("readOnlyHint"))) {
            return McpOperationEffect.READ;
        }
        if (name.startsWith("turboism.history.")) {
            return McpOperationEffect.HISTORY_CONTROL;
        }
        return McpOperationEffect.EXTERNAL_SIDE_EFFECT;
    }

    /**
     * Reports whether {@code value} pins every member of a projection.
     *
     * @param definitions the enclosing document definitions, or {@code null} when none apply
     */
    private static boolean isExactSchema(
            final Object value,
            final int depth,
            final Map<String, Object> definitions,
            final java.util.Set<String> activeRefs) {
        if (!(value instanceof Map<?, ?> schema) || depth > MAX_SCHEMA_DEPTH) return false;

        if (schema.get("$ref") instanceof String pointer) {
            if (definitions == null || !pointer.startsWith(DEFINITIONS_POINTER)) return false;
            final String key = pointer.substring(DEFINITIONS_POINTER.length());
            if (!definitions.containsKey(key)) return false;
            if (!activeRefs.add(key)) return true;
            try {
                return isExactSchema(definitions.get(key), depth + 1, definitions, activeRefs);
            } finally {
                activeRefs.remove(key);
            }
        }

        final Object oneOf = schema.get("oneOf");
        if (oneOf instanceof java.util.List<?> alternatives) {
            return !alternatives.isEmpty()
                    && alternatives.stream()
                            .allMatch(alternative -> isExactSchema(alternative, depth + 1, definitions, activeRefs));
        }

        final Object type = schema.get("type");
        if (type instanceof java.util.List<?> alternatives) {
            if (alternatives.isEmpty()) return false;
            for (Object alternative : alternatives) {
                final LinkedHashMap<Object, Object> narrowed = new LinkedHashMap<>(schema);
                narrowed.put("type", alternative);
                if (!isExactSchema(narrowed, depth + 1, definitions, activeRefs)) return false;
            }
            return true;
        }

        if ("object".equals(type) || schema.containsKey("properties")) {
            if (!Boolean.FALSE.equals(schema.get("additionalProperties"))) return false;
            final Object propertiesValue = schema.get("properties");
            if (!(propertiesValue instanceof Map<?, ?> properties)) return false;
            for (Object propertySchema : properties.values()) {
                if (!isExactSchema(propertySchema, depth + 1, definitions, activeRefs)) return false;
            }
            return true;
        }

        if ("array".equals(type) || schema.containsKey("items")) {
            return isExactSchema(schema.get("items"), depth + 1, definitions, activeRefs);
        }

        if (type instanceof String primitive) {
            return switch (primitive) {
                case "null", "boolean", "integer", "number", "string" -> true;
                default -> false;
            };
        }
        return schema.containsKey("const") || schema.get("enum") instanceof java.util.List<?>;
    }

    /** Returns the definitions a schema root advertises, or an empty map when it declares none. */
    private static Map<String, Object> definitionsOf(final Object value) {
        if (!(value instanceof Map<?, ?> schema)) return Map.of();
        if (!(schema.get("$defs") instanceof Map<?, ?> definitions)) return Map.of();
        final Map<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : definitions.entrySet()) {
            if (entry.getKey() instanceof String key) {
                copy.put(key, entry.getValue());
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Map<String, Object> immutableDefinition(final Map<String, Object> value) {
        Objects.requireNonNull(value, "publicDefinition");
        final LinkedHashMap<String, Object> definition = new LinkedHashMap<>(value);
        definition.computeIfPresent(INPUT_SCHEMA, McpRegisteredTool::toolObjectSchema);
        definition.computeIfPresent(OUTPUT_SCHEMA, McpRegisteredTool::toolObjectSchema);
        return Collections.unmodifiableMap(definition);
    }

    /** Declares the object root required by MCP while preserving the schema constraints. */
    private static Map<?, ?> toolObjectSchema(final String field, final Object value) {
        if (!(value instanceof Map<?, ?> schema)) {
            throw new IllegalArgumentException("MCP tool definition requires object " + field);
        }
        if (schema.containsKey(SCHEMA_TYPE)) {
            if (!OBJECT_TYPE.equals(schema.get(SCHEMA_TYPE))) {
                throw new IllegalArgumentException("MCP tool schema requires an object root: " + field);
            }
            return schema;
        }
        final LinkedHashMap<Object, Object> declared = new LinkedHashMap<>();
        declared.put(SCHEMA_TYPE, OBJECT_TYPE);
        declared.putAll(schema);
        return Collections.unmodifiableMap(declared);
    }

    private static String requiredText(final Map<String, Object> definition, final String field) {
        final Object value = definition.get(field);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("MCP tool definition requires " + field);
        }
        return text;
    }

    private static Map<?, ?> requiredSchema(final Map<String, Object> definition, final String field) {
        final Object value = definition.get(field);
        if (!(value instanceof Map<?, ?> schema)) {
            throw new IllegalArgumentException("MCP tool definition requires object " + field);
        }
        return schema;
    }
}

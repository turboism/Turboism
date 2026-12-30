package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.geometry.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/** Executes a bounded sequence of explicitly transaction-eligible MCP operations. */
public final class McpTransactionDomain {

    /** Cross-package constant or field for transaction execute. */
    public static final String TRANSACTION_EXECUTE = "turboism.transaction.execute";
    /** Cross-package constant or field for read-only batch execution. */
    public static final String TRANSACTION_READ_BATCH = "turboism.transaction.read_batch";

    /** Constant or field for max steps. */
    public static final int MAX_STEPS = 64;
    /** Constant or field for max read-only batch steps. */
    public static final int MAX_READ_BATCH_STEPS = 32;
    /** Constant or field for max value depth. */
    public static final int MAX_VALUE_DEPTH = 32;

    private static final int MAX_STEP_RESULT_BYTES = 256 * 1024;
    /** Constant or field for step id. */
    public static final Pattern STEP_ID = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{0,63}$");
    /** Constant or field for allowed effects. */
    public static final Set<McpOperationEffect> ALLOWED_EFFECTS =
            Set.of(McpOperationEffect.READ, McpOperationEffect.UNDOABLE_WRITE);

    private static final ThreadLocal<Boolean> IN_TRANSACTION = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Boolean> IN_DRY_RUN = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ThreadLocal<Boolean> OUTER_GEOMETRY_GATE_ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * Handles is in transaction.
     *
     * @return result of is in transaction
     */
    public static boolean isInTransaction() {
        return Boolean.TRUE.equals(IN_TRANSACTION.get());
    }

    /**
     * Handles is in dry run.
     *
     * @return result of is in dry run
     */
    public static boolean isInDryRun() {
        return Boolean.TRUE.equals(IN_DRY_RUN.get());
    }

    /**
     * Returns whether an outer transaction or draft boundary is currently enforcing
     * {@link McpPreCommitGeometryGate} on this thread.
     *
     * @return {@code true} when an outer pre-commit geometry gate is active
     */
    public static boolean isOuterGeometryGateActive() {
        return Boolean.TRUE.equals(OUTER_GEOMETRY_GATE_ACTIVE.get());
    }

    /**
     * Handles execute or join.
     *
     * @param <T> the transaction result type
     * @param transactions the transactions
     * @param options the options
     * @param action the action
     * @return the result
     */
    public static <T> AuthoringTransactionResult<T> executeOrJoin(
            final AuthoringTransactionService transactions,
            final AuthoringTransactionOptions options,
            final AuthoringTransactionWork<T> action) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(action, "action");
        if (!isInTransaction()) {
            return Objects.requireNonNull(transactions, "transactions").execute(options, action);
        }
        final AuthoringTransactionReceipt joinedReceipt = new AuthoringTransactionReceipt(
                "joined",
                options.label(),
                HistorySnapshot.unavailable(),
                HistorySnapshot.unavailable(),
                Optional.of("joined"));
        try {
            final T value = action.run();
            return AuthoringTransactionResult.committed(value, joinedReceipt);
        } catch (Exception failure) {
            final AuthoringTransactionReceipt failedReceipt = new AuthoringTransactionReceipt(
                    "joined",
                    options.label(),
                    HistorySnapshot.unavailable(),
                    HistorySnapshot.unavailable(),
                    Optional.empty());
            return AuthoringTransactionResult.rolledBack(failedReceipt, "mcp.transaction.joined_step_failed");
        }
    }

    private final ToolSource tools;
    private final AuthoringTransactionService transactions;
    private final CubismFacade cubism;
    private final McpPreCommitGeometryGate geometryGate;

    /**
     * Creates a new {@link McpTransactionDomain} instance.
     *
     * @param tools tools
     * @param transactions transactions
     */
    public McpTransactionDomain(final McpToolCatalog tools, final AuthoringTransactionService transactions) {
        this(new CatalogToolSource(tools), transactions, null);
    }

    /**
     * Creates a new {@link McpTransactionDomain} instance with pre-commit geometry safety gating.
     *
     * @param tools tools
     * @param transactions transactions
     * @param cubism Cubism facade used to capture baseline/candidate geometry snapshots (may be {@code null})
     */
    public McpTransactionDomain(
            final McpToolCatalog tools, final AuthoringTransactionService transactions, final CubismFacade cubism) {
        this(new CatalogToolSource(tools), transactions, cubism);
    }

    /**
     * Creates a new {@link McpTransactionDomain} instance.
     *
     * @param tools tools
     * @param transactions transactions
     */
    public McpTransactionDomain(final ToolSource tools, final AuthoringTransactionService transactions) {
        this(tools, transactions, null);
    }

    /**
     * Creates a new {@link McpTransactionDomain} instance with pre-commit geometry safety gating.
     *
     * @param tools tools
     * @param transactions transactions
     * @param cubism Cubism facade used to capture baseline/candidate geometry snapshots (may be {@code null})
     */
    public McpTransactionDomain(
            final ToolSource tools, final AuthoringTransactionService transactions, final CubismFacade cubism) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.cubism = cubism;
        this.geometryGate = new McpPreCommitGeometryGate();
    }

    /**
     * Handles tools.
     *
     * @param execution execution
     * @return result of tools
     */
    public McpToolCatalog tools(final McpExecutionBridge execution) {
        final McpExecutionBridge checkedExecution = Objects.requireNonNull(execution, "execution");
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final McpVersionSupport readBatchSupport =
                McpVersionSupport.exact("cubism.editor-model.objects.read", versions);
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        toolDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.unscoped(),
                        checkedExecution,
                        arguments -> call(TRANSACTION_EXECUTE, arguments)),
                McpRegisteredTool.typedUiSnapshot(
                        McpTransactionSchemas.readBatchToolDefinition(),
                        McpOperationEffect.READ,
                        false,
                        readBatchSupport,
                        checkedExecution,
                        this::prepareReadBatch,
                        this::snapshotReadBatch,
                        this::computeReadBatch)));
    }

    /**
     * Handles attach.
     *
     * @param baseTools the base tools
     * @param transactions the transactions
     * @param execution the execution
     * @param observer the observer
     * @return the result
     */
    public static McpToolCatalog attach(
            final McpToolCatalog baseTools,
            final AuthoringTransactionService transactions,
            final McpExecutionBridge execution,
            final UnaryOperator<McpToolCatalog> observer) {
        return attach(baseTools, transactions, execution, observer, null);
    }

    /**
     * Handles attach.
     *
     * @param baseTools the base tools
     * @param transactions the transactions
     * @param execution the execution
     * @param observer the observer
     * @param extraCatalogFactory the extra catalog factory
     * @return the result
     */
    public static McpToolCatalog attach(
            final McpToolCatalog baseTools,
            final AuthoringTransactionService transactions,
            final McpExecutionBridge execution,
            final UnaryOperator<McpToolCatalog> observer,
            final java.util.function.Function<ToolSource, McpToolCatalog> extraCatalogFactory) {
        return attach(baseTools, transactions, execution, observer, extraCatalogFactory, null);
    }

    /**
     * Handles attach with pre-commit geometry safety gating.
     *
     * @param baseTools the base tools
     * @param transactions the transactions
     * @param execution the execution
     * @param observer the observer
     * @param extraCatalogFactory the extra catalog factory
     * @param cubism Cubism facade used for pre-commit geometry safety gating (may be {@code null})
     * @return the result
     */
    public static McpToolCatalog attach(
            final McpToolCatalog baseTools,
            final AuthoringTransactionService transactions,
            final McpExecutionBridge execution,
            final UnaryOperator<McpToolCatalog> observer,
            final java.util.function.Function<ToolSource, McpToolCatalog> extraCatalogFactory,
            final CubismFacade cubism) {
        final McpToolCatalog checkedBase = Objects.requireNonNull(baseTools, "baseTools");
        final UnaryOperator<McpToolCatalog> checkedObserver = Objects.requireNonNull(observer, "observer");
        final AtomicReference<McpToolCatalog> observed = new AtomicReference<>();
        final ToolSource deferred = new ToolSource() {
            @Override
            public Optional<ToolDescriptor> descriptor(final String name) {
                return new CatalogToolSource(requireObserved(observed)).descriptor(name);
            }

            @Override
            public Map<String, Object> callRaw(final String name, final Map<String, Object> arguments) {
                return requireObserved(observed).callRaw(name, arguments);
            }
        };
        final McpTransactionDomain domain = new McpTransactionDomain(deferred, transactions, cubism);
        final McpCapabilitiesDomain capabilities = new McpCapabilitiesDomain(() -> requireObserved(observed));
        final McpToolCatalog combined = extraCatalogFactory == null
                ? McpToolCatalog.combine(checkedBase, domain.tools(execution), capabilities.tools())
                : McpToolCatalog.combine(
                        checkedBase,
                        domain.tools(execution),
                        Objects.requireNonNull(extraCatalogFactory.apply(deferred), "extraCatalog"),
                        capabilities.tools());
        final McpToolCatalog decorated = Objects.requireNonNull(checkedObserver.apply(combined), "observer result");
        observed.set(decorated);
        return decorated;
    }

    private static McpToolCatalog requireObserved(final AtomicReference<McpToolCatalog> observed) {
        final McpToolCatalog catalog = observed.get();
        if (catalog == null) {
            throw new IllegalStateException("transaction tool catalog is not fully initialized");
        }
        return catalog;
    }

    /**
     * Handles call.
     *
     * @param name name
     * @param arguments arguments
     * @return result of call
     */
    public Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        if (TRANSACTION_READ_BATCH.equals(name)) {
            final McpRegisteredTool.PrepareResult<ReadBatchRequest> prepared =
                    prepareReadBatch(arguments == null ? Map.of() : arguments);
            if (prepared instanceof McpRegisteredTool.PrepareResult.Complete<ReadBatchRequest> complete) {
                return complete.response();
            }
            return computeReadBatch(
                    snapshotReadBatch(((McpRegisteredTool.PrepareResult.Ready<ReadBatchRequest>) prepared).value()));
        }
        if (!TRANSACTION_EXECUTE.equals(name)) {
            return envelope(rejected("mcp.transaction.unknown_tool"));
        }
        try {
            return envelope(execute(arguments == null ? Map.of() : arguments));
        } catch (RequestRejected rejection) {
            return envelope(rejected(rejection.diagnosticId));
        } catch (RuntimeException failure) {
            return envelope(rejected("mcp.transaction.internal_failure"));
        }
    }

    private McpRegisteredTool.PrepareResult<ReadBatchRequest> prepareReadBatch(final Map<String, Object> arguments) {
        try {
            final Map<String, Object> safeArgs = arguments == null ? Map.of() : arguments;
            requireDepth(safeArgs);
            only(safeArgs, "steps", "expectedState");
            final Object rawSteps = safeArgs.get("steps");
            if (rawSteps instanceof List<?> list && list.size() > MAX_READ_BATCH_STEPS) {
                throw rejectedRequest("mcp.transaction.invalid_request");
            }
            final List<StepPlan> plans = parseReadOnlySteps(tools, rawSteps, List.of());
            final McpExpectedState.Snapshot expectedState =
                    safeArgs.containsKey("expectedState") && safeArgs.get("expectedState") != null
                            ? McpExpectedState.parseRequired(safeArgs.get("expectedState"))
                            : null;
            return new McpRegisteredTool.PrepareResult.Ready<>(new ReadBatchRequest(plans, expectedState));
        } catch (RequestRejected rejection) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(readBatchRejected(rejection.diagnosticId, null)));
        } catch (McpExpectedState.ValidationException invalidState) {
            return new McpRegisteredTool.PrepareResult.Complete<>(envelope(readBatchError(
                    "REJECTED_REQUEST",
                    invalidState.code(),
                    "mcp.transaction.invalid_request",
                    invalidState.getMessage(),
                    null,
                    List.of())));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(readBatchRejected("mcp.transaction.internal_failure", null)));
        }
    }

    private ReadBatchSnapshot snapshotReadBatch(final ReadBatchRequest request) {
        final List<Map<String, Object>> executed = new ArrayList<>();
        McpExpectedState.Snapshot before = null;
        try {
            if (cubism != null) {
                if (request.expectedState() != null) {
                    before = McpExpectedState.verify(
                            cubism,
                            request.expectedState(),
                            "Retry turboism.transaction.read_batch with the latest state.");
                } else {
                    before = McpExpectedState.captureOptional(cubism);
                }
            } else if (request.expectedState() != null) {
                return ReadBatchSnapshot.error(readBatchError(
                        "REJECTED_REQUEST",
                        "UNAVAILABLE",
                        "mcp.transaction.invalid_request",
                        "Cannot verify expectedState without an active Cubism facade.",
                        null,
                        List.of()));
            }
            final List<Map<String, Object>> results = runStepsInternal(tools, request.plans(), executed, null, null);
            if (cubism != null) {
                final McpExpectedState.Snapshot after = McpExpectedState.captureOptional(cubism);
                if (!Objects.equals(before, after)) {
                    return ReadBatchSnapshot.error(readBatchError(
                            "REJECTED_STALE",
                            "STALE_STATE",
                            "mcp.transaction.stale_state",
                            "Model state changed during read_batch execution; retry with a fresh snapshot.",
                            null,
                            List.of()));
                }
            }
            return ReadBatchSnapshot.completed(before != null ? before.toMap() : null, results);
        } catch (McpExpectedState.ValidationException stateFailure) {
            final boolean stale = "STALE_STATE".equals(stateFailure.code());
            return ReadBatchSnapshot.error(readBatchError(
                    stale ? "REJECTED_STALE" : "REJECTED_REQUEST",
                    stateFailure.code(),
                    stale ? "mcp.transaction.stale_state" : "mcp.transaction.invalid_request",
                    stateFailure.getMessage(),
                    null,
                    List.of()));
        } catch (StepFailed failed) {
            if (cubism != null) {
                final McpExpectedState.Snapshot after = McpExpectedState.captureOptional(cubism);
                if (!Objects.equals(before, after)) {
                    return ReadBatchSnapshot.error(readBatchError(
                            "REJECTED_STALE",
                            "STALE_STATE",
                            "mcp.transaction.stale_state",
                            "Model state changed during read_batch execution; retry with a fresh snapshot.",
                            null,
                            List.of()));
                }
            }
            String diagnosticId = "mcp.transaction.step_failed";
            if (!executed.isEmpty()) {
                final Object lastDiag = executed.get(executed.size() - 1).get("diagnosticId");
                if (lastDiag instanceof String text && !text.isBlank()) {
                    diagnosticId = text;
                }
            }
            return ReadBatchSnapshot.error(readBatchError(
                    "STEP_FAILED",
                    readBatchCodeForDiagnostic(diagnosticId),
                    diagnosticId,
                    failed.getMessage(),
                    before != null ? before.toMap() : null,
                    List.copyOf(executed)));
        } catch (RequestRejected rejection) {
            return ReadBatchSnapshot.error(
                    readBatchRejected(rejection.diagnosticId, before != null ? before.toMap() : null));
        } catch (Exception failure) {
            final String message = failure instanceof RuntimeException runtime
                    ? safeMessage(runtime)
                    : Objects.requireNonNullElse(failure.getMessage(), "Read batch execution failed");
            return ReadBatchSnapshot.error(readBatchError(
                    "REJECTED_REQUEST",
                    "INTERNAL_FAILURE",
                    "mcp.transaction.internal_failure",
                    message,
                    before != null ? before.toMap() : null,
                    List.of()));
        }
    }

    private Map<String, Object> computeReadBatch(final ReadBatchSnapshot snapshot) {
        if (snapshot.errorPayload() != null) {
            return envelope(snapshot.errorPayload());
        }
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("outcome", "COMPLETED");
        output.put("state", snapshot.state());
        output.put("steps", snapshot.steps());
        return envelope(Collections.unmodifiableMap(output));
    }

    private static Map<String, Object> readBatchRejected(final String diagnosticId, final Map<String, Object> state) {
        return readBatchError(
                "REJECTED_REQUEST", readBatchCodeForDiagnostic(diagnosticId), diagnosticId, null, state, List.of());
    }

    private static Map<String, Object> readBatchError(
            final String outcome,
            final String code,
            final String diagnosticId,
            final String message,
            final Map<String, Object> state,
            final List<Map<String, Object>> steps) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", false);
        output.put("outcome", outcome);
        output.put("state", state);
        output.put("steps", steps);
        if (code != null) output.put("code", code);
        if (diagnosticId != null) output.put("diagnosticId", diagnosticId);
        if (message != null && !message.isBlank()) output.put("message", message);
        return Collections.unmodifiableMap(output);
    }

    private static String readBatchCodeForDiagnostic(final String diagnosticId) {
        return switch (diagnosticId) {
            case "mcp.transaction.scope_denied" -> "SCOPE_DENIED";
            case "mcp.transaction.tool_not_eligible" -> "TOOL_NOT_ELIGIBLE";
            case "mcp.transaction.tool_unknown" -> "TOOL_UNKNOWN";
            case "mcp.transaction.invalid_reference" -> "INVALID_REFERENCE";
            case "mcp.transaction.reference_schema_incompatible" -> "REFERENCE_SCHEMA_INCOMPATIBLE";
            case "mcp.transaction.input_schema_mismatch", "mcp.transaction.step_input_schema_mismatch" ->
                "INPUT_SCHEMA_MISMATCH";
            case "mcp.transaction.payload_too_deep", "mcp.transaction.step_output_too_deep" -> "PAYLOAD_TOO_DEEP";
            case "mcp.transaction.step_output_too_large" -> "OUTPUT_TOO_LARGE";
            case "mcp.transaction.step_output_schema_mismatch" -> "OUTPUT_SCHEMA_MISMATCH";
            case "mcp.transaction.stale_state" -> "STALE_STATE";
            case "mcp.transaction.step_failed" -> "STEP_FAILED";
            case "mcp.transaction.internal_failure" -> "INTERNAL_FAILURE";
            default -> "INVALID_REQUEST";
        };
    }

    private record ReadBatchRequest(List<StepPlan> plans, McpExpectedState.Snapshot expectedState) {}

    private record ReadBatchSnapshot(
            Map<String, Object> state, List<Map<String, Object>> steps, Map<String, Object> errorPayload) {
        static ReadBatchSnapshot completed(final Map<String, Object> state, final List<Map<String, Object>> steps) {
            return new ReadBatchSnapshot(state, steps, null);
        }

        static ReadBatchSnapshot error(final Map<String, Object> errorPayload) {
            return new ReadBatchSnapshot(null, List.of(), errorPayload);
        }
    }

    private Map<String, Object> execute(final Map<String, Object> arguments) {
        requireDepth(arguments);
        only(arguments, "label", "steps", "geometrySafety");
        final AuthoringTransactionOptions options;
        final McpPreCommitGeometryGate.Policy policy;
        try {
            options = AuthoringTransactionOptions.of(requiredString(arguments, "label"));
            policy = McpPreCommitGeometryGate.Policy.parse(arguments.get("geometrySafety"));
        } catch (IllegalArgumentException failure) {
            throw rejectedRequest("mcp.transaction.invalid_request");
        }
        final List<StepPlan> plans = parseSteps(arguments.get("steps"));
        final List<Map<String, Object>> executed = new ArrayList<>();
        final AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef = new AtomicReference<>();
        final AtomicReference<McpPreCommitGeometryGate.GeometrySafetyRejectedException> geometryRejectedRef =
                new AtomicReference<>();

        final AuthoringTransactionResult<List<Map<String, Object>>> result = transactions.execute(options, () -> {
            final McpPreCommitGeometryGate.Scope preScope = McpTransactionGeometryGateSupport.fromStepPlans(plans);
            final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> baseline =
                    McpTransactionGeometryGateSupport.captureBaseline(cubism, preScope);
            final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations =
                    baseline.isPresent() ? new ArrayList<>(plans.size()) : null;
            final List<Map<String, Object>> stepResults =
                    runSteps(tools, plans, executed, recordedInvocations, baseline.isPresent());
            if (baseline.isPresent()) {
                McpTransactionGeometryGateSupport.evaluateAndEnforce(
                        geometryGate,
                        cubism,
                        baseline.get(),
                        preScope,
                        recordedInvocations,
                        policy,
                        safetyReportRef,
                        geometryRejectedRef);
            }
            return stepResults;
        });
        return transactionOutput(result, executed, safetyReportRef.get(), geometryRejectedRef.get(), policy);
    }

    private List<StepPlan> parseSteps(final Object rawSteps) {
        return parseSteps(tools, rawSteps, List.of());
    }

    /**
     * Handles parse steps.
     *
     * @param tools tools
     * @param rawSteps raw steps
     * @param existingSteps existing steps
     * @return result of parse steps
     */
    public static List<StepPlan> parseSteps(
            final ToolSource tools, final Object rawSteps, final List<StepPlan> existingSteps) {
        return parseSteps(tools, rawSteps, existingSteps, ALLOWED_EFFECTS);
    }

    /**
     * Handles parse read only steps.
     *
     * @param tools tools
     * @param rawSteps raw steps
     * @param existingSteps existing steps
     * @return result of parse read only steps
     */
    public static List<StepPlan> parseReadOnlySteps(
            final ToolSource tools, final Object rawSteps, final List<StepPlan> existingSteps) {
        return parseSteps(tools, rawSteps, existingSteps, Set.of(McpOperationEffect.READ));
    }

    private static List<StepPlan> parseSteps(
            final ToolSource tools,
            final Object rawSteps,
            final List<StepPlan> existingSteps,
            final Set<McpOperationEffect> allowedEffects) {
        if (!(rawSteps instanceof List<?> list) || list.isEmpty() || existingSteps.size() + list.size() > MAX_STEPS) {
            throw rejectedRequest("mcp.transaction.invalid_request");
        }
        final List<StepPlan> plans = new ArrayList<>(list.size());
        final Set<String> priorIds = new LinkedHashSet<>();
        final Map<String, ToolDescriptor> priorDescriptors = new LinkedHashMap<>();
        for (StepPlan existing : existingSteps) {
            priorIds.add(existing.id());
            priorDescriptors.put(existing.id(), existing.descriptor());
        }
        for (Object rawStep : list) {
            if (!(rawStep instanceof Map<?, ?> map)) {
                throw rejectedRequest("mcp.transaction.invalid_request");
            }
            final Map<String, Object> step = stringKeyedMap(map);
            only(step, "id", "tool", "arguments");
            final String id = requiredString(step, "id");
            if (!STEP_ID.matcher(id).matches() || !priorIds.add(id)) {
                throw rejectedRequest("mcp.transaction.invalid_request");
            }
            final String tool = requiredString(step, "tool");
            final ToolDescriptor descriptor =
                    tools.descriptor(tool).orElseThrow(() -> rejectedRequest("mcp.transaction.tool_unknown"));
            final Map<String, Object> childArguments =
                    step.containsKey("arguments") ? stringKeyedMap(requiredMap(step.get("arguments"))) : Map.of();
            if (!descriptor.transactionEligible()
                    || !descriptor.operationSupportTransactionEligible(childArguments)
                    || !allowedEffects.contains(descriptor.effect())) {
                throw rejectedRequest("mcp.transaction.tool_not_eligible");
            }
            if (!isPermittedByPolicy(tool, descriptor)) {
                throw rejectedRequest("mcp.transaction.scope_denied");
            }
            requireDepth(childArguments);
            validateReferences(childArguments, descriptor.inputSchema(), priorDescriptors, id);
            if (!containsReference(childArguments)
                    && !descriptor.inputSchema().isEmpty()
                    && !McpJsonSchema.validates(childArguments, descriptor.inputSchema())) {
                throw rejectedRequest("mcp.transaction.input_schema_mismatch");
            }
            final Map<String, Object> immutableArgs = immutableCopyMap(childArguments);
            plans.add(new StepPlan(id, tool, immutableArgs, descriptor));
            priorDescriptors.put(id, descriptor);
        }
        return List.copyOf(plans);
    }

    private List<Map<String, Object>> runSteps(final List<StepPlan> plans, final List<Map<String, Object>> executed)
            throws Exception {
        return runSteps(tools, plans, executed);
    }

    /**
     * Handles run steps.
     *
     * @param tools tools
     * @param plans plans
     * @param executed executed
     * @return result of run steps
     * @throws Exception if a transaction step fails
     */
    public static List<Map<String, Object>> runSteps(
            final ToolSource tools, final List<StepPlan> plans, final List<Map<String, Object>> executed)
            throws Exception {
        return runSteps(tools, plans, executed, null, false);
    }

    /**
     * Executes transaction steps while optionally recording resolved invocations and marking an
     * outer pre-commit geometry gate active on the current thread.
     *
     * @param tools tools
     * @param plans plans
     * @param executed executed
     * @param recordedInvocations optional sink for resolved step invocations
     * @param outerGeometryGateActive whether an outer geometry gate will run before commit
     * @return result of run steps
     * @throws Exception if a transaction step fails
     */
    public static List<Map<String, Object>> runSteps(
            final ToolSource tools,
            final List<StepPlan> plans,
            final List<Map<String, Object>> executed,
            final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations,
            final boolean outerGeometryGateActive)
            throws Exception {
        final Boolean previous = IN_TRANSACTION.get();
        final Boolean previousOuterGate = OUTER_GEOMETRY_GATE_ACTIVE.get();
        IN_TRANSACTION.set(Boolean.TRUE);
        if (outerGeometryGateActive) {
            OUTER_GEOMETRY_GATE_ACTIVE.set(Boolean.TRUE);
        }
        try {
            return runStepsInternal(tools, plans, executed, null, recordedInvocations);
        } finally {
            OUTER_GEOMETRY_GATE_ACTIVE.set(previousOuterGate);
            IN_TRANSACTION.set(previous);
        }
    }

    /**
     * Handles run dry run steps.
     *
     * @param tools tools
     * @param plans plans
     * @param executed executed
     * @param imageContents image contents
     * @return result of run dry run steps
     * @throws Exception if a dry-run step fails
     */
    public static List<Map<String, Object>> runDryRunSteps(
            final ToolSource tools,
            final List<StepPlan> plans,
            final List<Map<String, Object>> executed,
            final List<Map<String, Object>> imageContents)
            throws Exception {
        return runDryRunSteps(tools, plans, executed, imageContents, null, false);
    }

    /**
     * Executes dry-run steps while optionally recording resolved invocations and marking an outer
     * pre-commit geometry gate active on the current thread.
     *
     * @param tools tools
     * @param plans plans
     * @param executed executed
     * @param imageContents image contents
     * @param recordedInvocations optional sink for resolved step invocations
     * @param outerGeometryGateActive whether an outer geometry gate will run before rollback
     * @return result of run dry run steps
     * @throws Exception if a dry-run step fails
     */
    public static List<Map<String, Object>> runDryRunSteps(
            final ToolSource tools,
            final List<StepPlan> plans,
            final List<Map<String, Object>> executed,
            final List<Map<String, Object>> imageContents,
            final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations,
            final boolean outerGeometryGateActive)
            throws Exception {
        final Boolean previousTx = IN_TRANSACTION.get();
        final Boolean previousDryRun = IN_DRY_RUN.get();
        final Boolean previousOuterGate = OUTER_GEOMETRY_GATE_ACTIVE.get();
        IN_TRANSACTION.set(Boolean.TRUE);
        IN_DRY_RUN.set(Boolean.TRUE);
        if (outerGeometryGateActive) {
            OUTER_GEOMETRY_GATE_ACTIVE.set(Boolean.TRUE);
        }
        try {
            return runStepsInternal(tools, plans, executed, imageContents, recordedInvocations);
        } finally {
            OUTER_GEOMETRY_GATE_ACTIVE.set(previousOuterGate);
            IN_DRY_RUN.set(previousDryRun);
            IN_TRANSACTION.set(previousTx);
        }
    }

    /**
     * Handles is permitted by policy.
     *
     * @param toolName tool name
     * @param descriptor descriptor
     * @return result of is permitted by policy
     */
    public static boolean isPermittedByPolicy(final String toolName, final ToolDescriptor descriptor) {
        return McpRequestRegistry.currentToolPolicyGuard()
                .permits(McpRegisteredTool.domainOf(toolName), descriptor.effect());
    }

    private static List<Map<String, Object>> runStepsInternal(
            final ToolSource tools,
            final List<StepPlan> plans,
            final List<Map<String, Object>> executed,
            final List<Map<String, Object>> imageContents,
            final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations)
            throws Exception {
        final Map<String, Map<String, Object>> outputs = new LinkedHashMap<>();
        for (StepPlan plan : plans) {
            if (!isPermittedByPolicy(plan.tool(), plan.descriptor())) {
                final Map<String, Object> output = immutableMap(
                        entry("ok", false),
                        entry("code", "SCOPE_DENIED"),
                        entry("message", "Child tool '" + plan.tool() + "' is denied by active session tool policy"));
                executed.add(stepOutput(plan, output, "mcp.transaction.scope_denied"));
                throw new StepFailed(plan.id(), null);
            }
            final Map<String, Object> resolved = stringKeyedMap(requiredMap(resolveValue(plan.arguments(), outputs)));
            if (!plan.descriptor().inputSchema().isEmpty()
                    && !McpJsonSchema.validates(resolved, plan.descriptor().inputSchema())) {
                final Map<String, Object> output = immutableMap(
                        entry("ok", false),
                        entry("code", "INPUT_SCHEMA_MISMATCH"),
                        entry("message", "Resolved child arguments do not match the declared input schema"));
                executed.add(stepOutput(plan, output, "mcp.transaction.step_input_schema_mismatch"));
                throw new StepFailed(plan.id(), null);
            }
            final Map<String, Object> childEnvelope;
            try {
                childEnvelope =
                        Objects.requireNonNull(tools.callRaw(plan.tool(), resolved), "transaction child tool envelope");
            } catch (RuntimeException failure) {
                final Map<String, Object> output = immutableMap(
                        entry("ok", false), entry("code", "TOOL_EXCEPTION"), entry("message", safeMessage(failure)));
                executed.add(stepOutput(plan, output, "mcp.transaction.step_failed"));
                throw new StepFailed(plan.id(), failure);
            }

            final Object structured = childEnvelope.get("structuredContent");
            if (!(structured instanceof Map<?, ?> map)) {
                final Map<String, Object> output = immutableMap(
                        entry("ok", false),
                        entry("code", "INVALID_TOOL_OUTPUT"),
                        entry("message", "Child tool returned no structuredContent object"));
                executed.add(stepOutput(plan, output, "mcp.transaction.step_failed"));
                throw new StepFailed(plan.id(), null);
            }
            final Map<String, Object> output = stringKeyedMap(map);
            if (McpTransactionSchemas.valueDepthExceeds(output, MAX_VALUE_DEPTH)) {
                executed.add(stepOutput(plan, output, "mcp.transaction.step_output_too_deep"));
                throw new StepFailed(plan.id(), null);
            }
            final int outputBytes = McpJsonSupport.stringify(output).getBytes(StandardCharsets.UTF_8).length;
            if (outputBytes > MAX_STEP_RESULT_BYTES) {
                executed.add(stepOutput(plan, output, "mcp.transaction.step_output_too_large"));
                throw new StepFailed(plan.id(), null);
            }
            if (!plan.descriptor().outputSchema().isEmpty()
                    && !McpJsonSchema.validates(output, plan.descriptor().outputSchema())) {
                executed.add(stepOutput(plan, output, "mcp.transaction.step_output_schema_mismatch"));
                throw new StepFailed(plan.id(), null);
            }
            outputs.put(plan.id(), output);
            if (!Boolean.TRUE.equals(output.get("ok"))) {
                executed.add(stepOutput(plan, output, "mcp.transaction.step_failed"));
                throw new StepFailed(plan.id(), null);
            }
            if (imageContents != null && childEnvelope.get("content") instanceof List<?> blocks) {
                for (Object block : blocks) {
                    if (block instanceof Map<?, ?> blockMap && "image".equals(blockMap.get("type"))) {
                        imageContents.add(immutableCopyMap(stringKeyedMap(blockMap)));
                    }
                }
            }
            if (recordedInvocations != null) {
                recordedInvocations.add(new McpGeometryScopeResolver.StepInvocation(
                        plan.tool(), plan.descriptor().effect(), resolved));
            }
            executed.add(stepOutput(plan, output, null));
        }
        return List.copyOf(executed);
    }

    private static Map<String, Object> transactionOutput(
            final AuthoringTransactionResult<List<Map<String, Object>>> result,
            final List<Map<String, Object>> executed,
            final McpPreCommitGeometryGate.SafetyReport safetyReport,
            final McpPreCommitGeometryGate.GeometrySafetyRejectedException geometryRejected,
            final McpPreCommitGeometryGate.Policy policy) {
        return McpTransactionSchemas.transactionOutput(result, executed, safetyReport, geometryRejected, policy);
    }

    private static Map<String, Object> stepOutput(
            final StepPlan plan, final Map<String, Object> output, final String diagnosticId) {
        final Map<String, Object> step = new LinkedHashMap<>();
        step.put("id", plan.id());
        step.put("tool", plan.tool());
        step.put("output", deepCopy(output));
        if (diagnosticId != null) step.put("diagnosticId", diagnosticId);
        return Collections.unmodifiableMap(step);
    }

    /**
     * Handles receipt payload.
     *
     * @param receipt receipt
     * @return result of receipt payload
     */
    public static Map<String, Object> receiptPayload(final AuthoringTransactionReceipt receipt) {
        return McpTransactionSchemas.receiptPayload(receipt);
    }

    private static Object resolveValue(final Object value, final Map<String, Map<String, Object>> outputs) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> object = stringKeyedMap(map);
            if (object.size() == 1 && object.containsKey("$ref")) {
                final Reference reference = parseReference(object.get("$ref"));
                final Map<String, Object> source = outputs.get(reference.step());
                if (source == null) {
                    throw rejectedRequest("mcp.transaction.invalid_reference");
                }
                return deepCopy(resolvePointer(source, reference.pointer()));
            }
            final Map<String, Object> resolved = new LinkedHashMap<>();
            object.forEach((key, item) -> resolved.put(key, resolveValue(item, outputs)));
            return Collections.unmodifiableMap(resolved);
        }
        if (value instanceof List<?> list) {
            final List<Object> resolved = new ArrayList<>(list.size());
            for (Object item : list) resolved.add(resolveValue(item, outputs));
            return List.copyOf(resolved);
        }
        return value;
    }

    private static void validateReferences(
            final Object value,
            final Map<String, Object> inputSchema,
            final Map<String, ToolDescriptor> priorDescriptors,
            final String currentId) {
        validateReferences(value, inputSchema, priorDescriptors, currentId, List.of());
    }

    private static void validateReferences(
            final Object value,
            final Map<String, Object> inputSchema,
            final Map<String, ToolDescriptor> priorDescriptors,
            final String currentId,
            final List<String> path) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> object = stringKeyedMap(map);
            if (object.size() == 1 && object.containsKey("$ref")) {
                final Reference reference = parseReference(object.get("$ref"));
                final ToolDescriptor source = priorDescriptors.get(reference.step());
                if (currentId.equals(reference.step()) || source == null) {
                    throw rejectedRequest("mcp.transaction.invalid_reference");
                }
                if (!source.outputSchema().isEmpty() && !inputSchema.isEmpty()) {
                    final List<Map<String, Object>> sourceSchemas =
                            McpJsonSchema.schemasAtPath(source.outputSchema(), pointerTokens(reference.pointer()));
                    final List<Map<String, Object>> destinationSchemas = McpJsonSchema.schemasAtPath(inputSchema, path);
                    if (!McpJsonSchema.compatible(sourceSchemas, destinationSchemas)) {
                        throw rejectedRequest("mcp.transaction.reference_schema_incompatible");
                    }
                }
                return;
            }
            for (Map.Entry<String, Object> entry : object.entrySet()) {
                validateReferences(
                        entry.getValue(), inputSchema, priorDescriptors, currentId, append(path, entry.getKey()));
            }
        } else if (value instanceof List<?> list) {
            for (int index = 0; index < list.size(); index++) {
                validateReferences(
                        list.get(index),
                        inputSchema,
                        priorDescriptors,
                        currentId,
                        append(path, Integer.toString(index)));
            }
        }
    }

    private static boolean containsReference(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> object = stringKeyedMap(map);
            if (object.size() == 1 && object.containsKey("$ref")) return true;
            return object.values().stream().anyMatch(McpTransactionDomain::containsReference);
        }
        if (value instanceof List<?> list) {
            return list.stream().anyMatch(McpTransactionDomain::containsReference);
        }
        return false;
    }

    private static List<String> append(final List<String> path, final String token) {
        final ArrayList<String> result = new ArrayList<>(path.size() + 1);
        result.addAll(path);
        result.add(token);
        return List.copyOf(result);
    }

    private static Reference parseReference(final Object value) {
        if (value instanceof String shorthand) {
            final int separator = shorthand.indexOf('#');
            if (separator <= 0) throw rejectedRequest("mcp.transaction.invalid_reference");
            return new Reference(shorthand.substring(0, separator), shorthand.substring(separator + 1));
        }
        final Map<String, Object> object = stringKeyedMap(requiredMap(value));
        only(object, "step", "pointer");
        return new Reference(requiredString(object, "step"), requiredString(object, "pointer"));
    }

    private static Object resolvePointer(final Object root, final String pointer) {
        validatePointer(pointer);
        if (pointer.isEmpty()) return root;
        Object current = root;
        for (String encoded : pointer.substring(1).split("/", -1)) {
            final String token = decodePointerToken(encoded);
            if (current instanceof Map<?, ?> map) {
                if (!map.containsKey(token)) {
                    throw rejectedRequest("mcp.transaction.invalid_reference");
                }
                current = map.get(token);
            } else if (current instanceof List<?> list) {
                if (!token.matches("0|[1-9][0-9]*")) {
                    throw rejectedRequest("mcp.transaction.invalid_reference");
                }
                final int index;
                try {
                    index = Integer.parseInt(token);
                } catch (NumberFormatException failure) {
                    throw rejectedRequest("mcp.transaction.invalid_reference");
                }
                if (index >= list.size()) {
                    throw rejectedRequest("mcp.transaction.invalid_reference");
                }
                current = list.get(index);
            } else {
                throw rejectedRequest("mcp.transaction.invalid_reference");
            }
        }
        return current;
    }

    private static void validatePointer(final String pointer) {
        pointerTokens(pointer);
    }

    private static List<String> pointerTokens(final String pointer) {
        if (pointer == null || (!pointer.isEmpty() && !pointer.startsWith("/"))) {
            throw rejectedRequest("mcp.transaction.invalid_reference");
        }
        if (pointer.isEmpty()) return List.of();
        final ArrayList<String> result = new ArrayList<>();
        for (String token : pointer.substring(1).split("/", -1)) {
            result.add(decodePointerToken(token));
        }
        return List.copyOf(result);
    }

    private static String decodePointerToken(final String encoded) {
        final StringBuilder decoded = new StringBuilder(encoded.length());
        for (int index = 0; index < encoded.length(); index++) {
            final char character = encoded.charAt(index);
            if (character != '~') {
                decoded.append(character);
                continue;
            }
            if (++index >= encoded.length()) {
                throw rejectedRequest("mcp.transaction.invalid_reference");
            }
            final char escape = encoded.charAt(index);
            if (escape == '0') decoded.append('~');
            else if (escape == '1') decoded.append('/');
            else throw rejectedRequest("mcp.transaction.invalid_reference");
        }
        return decoded.toString();
    }

    private static Map<String, Object> rejected(final String diagnosticId) {
        return immutableMap(
                entry("ok", false),
                entry("outcome", "REJECTED_REQUEST"),
                entry("steps", List.of()),
                entry("diagnosticId", diagnosticId));
    }

    private static Map<String, Object> toolDefinition() {
        return McpTransactionSchemas.toolDefinition();
    }

    /**
     * Handles history snapshot output schema.
     *
     * @return result of history snapshot output schema
     */
    public static Map<String, Object> historySnapshotOutputSchema() {
        return McpTransactionSchemas.historySnapshotOutputSchema();
    }

    /**
     * Handles receipt output schema.
     *
     * @return result of receipt output schema
     */
    public static Map<String, Object> receiptOutputSchema() {
        return McpTransactionSchemas.receiptOutputSchema();
    }

    /**
     * Handles executed step output schema.
     *
     * @return result of executed step output schema
     */
    public static Map<String, Object> executedStepOutputSchema() {
        return McpTransactionSchemas.executedStepOutputSchema();
    }

    private static Map<String, Object> stringKeyedMap(final Map<?, ?> source) {
        final Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw rejectedRequest("mcp.transaction.invalid_request");
            }
            copy.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Map<?, ?> requiredMap(final Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw rejectedRequest("mcp.transaction.invalid_request");
        }
        return map;
    }

    private static String requiredString(final Map<String, Object> values, final String field) {
        final Object value = values.get(field);
        if (!(value instanceof String text) || text.isBlank()) {
            throw rejectedRequest("mcp.transaction.invalid_request");
        }
        return text;
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> admitted = Set.of(allowed);
        if (!admitted.containsAll(values.keySet())) {
            throw rejectedRequest("mcp.transaction.invalid_request");
        }
    }

    private static void requireDepth(final Object value) {
        if (McpTransactionSchemas.valueDepthExceeds(value, MAX_VALUE_DEPTH, 0)) {
            throw rejectedRequest("mcp.transaction.payload_too_deep");
        }
    }

    // deepCopy preserves Map<String, Object> structure for map inputs.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> immutableCopyMap(final Map<String, Object> map) {
        return (Map<String, Object>) McpTransactionSchemas.deepCopy(map);
    }

    private static Object deepCopy(final Object value) {
        return McpTransactionSchemas.deepCopy(value);
    }

    private static RequestRejected rejectedRequest(final String diagnosticId) {
        return new RequestRejected(diagnosticId);
    }

    /** Cross-package type {@code ToolSource}. */
    public interface ToolSource {
        /**
         * Handles descriptor.
         *
         * @param name the name
         * @return the result
         */
        Optional<ToolDescriptor> descriptor(String name);

        /**
         * Handles call raw.
         *
         * @param name the name
         * @param arguments the arguments
         * @return the result
         */
        Map<String, Object> callRaw(String name, Map<String, Object> arguments);
    }

    /** ToolDescriptor definition for tool descriptor. */
    public record ToolDescriptor(
            McpOperationEffect effect,
            boolean transactionEligible,
            McpVersionSupport versionSupport,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema) {
        /**
         * Creates a new {@link ToolDescriptor} instance.
         *
         * @param effect effect
         * @param transactionEligible transaction eligible
         * @param versionSupport version support
         * @param inputSchema input schema
         * @param outputSchema output schema
         */
        public ToolDescriptor {
            effect = Objects.requireNonNull(effect, "effect");
            versionSupport = Objects.requireNonNull(versionSupport, "versionSupport");
            inputSchema = Map.copyOf(Objects.requireNonNull(inputSchema, "inputSchema"));
            outputSchema = Map.copyOf(Objects.requireNonNull(outputSchema, "outputSchema"));
        }

        /**
         * Creates a new {@link ToolDescriptor} instance.
         *
         * @param effect effect
         * @param transactionEligible transaction eligible
         * @param inputSchema input schema
         * @param outputSchema output schema
         */
        public ToolDescriptor(
                final McpOperationEffect effect,
                final boolean transactionEligible,
                final Map<String, Object> inputSchema,
                final Map<String, Object> outputSchema) {
            this(effect, transactionEligible, McpVersionSupport.unscoped(), inputSchema, outputSchema);
        }

        boolean operationSupportTransactionEligible(final Map<String, Object> arguments) {
            if (!versionSupport.scoped() || versionSupport.operations().isEmpty()) {
                return true;
            }
            boolean anyEligible = false;
            boolean anyIneligible = false;
            for (McpVersionSupport.OperationSupport operation : versionSupport.operations()) {
                if (operation.availability() == McpVersionSupport.Availability.AVAILABLE) {
                    if (operation.transactionEligible()) {
                        anyEligible = true;
                    } else {
                        anyIneligible = true;
                    }
                }
            }
            if (!anyEligible) {
                return false;
            }
            if (!anyIneligible) {
                return true;
            }
            final Object rawOperation = arguments.get("operation");
            if (!(rawOperation instanceof String requestedOperation) || requestedOperation.isBlank()) {
                return false;
            }
            for (McpVersionSupport.OperationSupport operation : versionSupport.operations()) {
                if (operation.availability() == McpVersionSupport.Availability.AVAILABLE
                        && requestedOperation.equals(operation.operation())) {
                    return operation.transactionEligible();
                }
            }
            return false;
        }
    }

    /** StepPlan definition for step plan. */
    public record StepPlan(String id, String tool, Map<String, Object> arguments, ToolDescriptor descriptor) {}

    private record Reference(String step, String pointer) {
        Reference {
            if (!STEP_ID.matcher(Objects.requireNonNull(step, "step")).matches()) {
                throw rejectedRequest("mcp.transaction.invalid_reference");
            }
            validatePointer(Objects.requireNonNull(pointer, "pointer"));
        }
    }

    private static final class CatalogToolSource implements ToolSource {
        private final McpToolCatalog catalog;

        private CatalogToolSource(final McpToolCatalog catalog) {
            this.catalog = Objects.requireNonNull(catalog, "catalog");
        }

        @Override
        // Registered MCP tool descriptor schema maps always have String keys.
        @SuppressWarnings("unchecked")
        public Optional<ToolDescriptor> descriptor(final String name) {
            final McpRegisteredTool registration;
            try {
                registration = catalog.registration(name);
            } catch (IllegalArgumentException unknownTool) {
                return Optional.empty();
            }
            return Optional.of(new ToolDescriptor(
                    registration.effect(),
                    registration.transactionEligible(),
                    registration.versionSupport(),
                    (Map<String, Object>) registration.publicDefinition().get("inputSchema"),
                    (Map<String, Object>) registration.publicDefinition().get("outputSchema")));
        }

        @Override
        public Map<String, Object> callRaw(final String name, final Map<String, Object> arguments) {
            return catalog.callRaw(name, arguments);
        }
    }

    /** RequestRejected definition for request rejected. */
    public static final class RequestRejected extends IllegalArgumentException {
        /** Constant or field for diagnostic id. */
        public final String diagnosticId;

        private RequestRejected(final String diagnosticId) {
            super(diagnosticId);
            this.diagnosticId = diagnosticId;
        }
    }

    private static final class StepFailed extends Exception {
        private StepFailed(final String stepId, final Throwable cause) {
            super("transaction step failed: " + stepId, cause);
        }
    }
}

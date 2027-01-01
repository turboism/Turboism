package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;

import dev.turboism.plugin.mcp.geometry.pose.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative authoring intent compilation and atomic execution domain.
 *
 * <p>Exposes {@value #COMPILE} (strictly read-only intent compiler) and {@value #APPLY}
 * (single-transaction atomic executor with CAS {@code expectedState} verification and
 * {@link McpPreCommitGeometryGate} enforcement).</p>
 */
public final class McpAuthoringIntentDomain {

    /** Tool name for read-only declarative authoring intent compilation. */
    public static final String COMPILE = McpDomainConstants.AUTHORING_INTENT_COMPILE_TOOL;
    /** Tool name for atomic declarative authoring intent execution. */
    public static final String APPLY = McpDomainConstants.AUTHORING_INTENT_APPLY_TOOL;

    private final McpTransactionDomain.ToolSource tools;
    private final AuthoringTransactionService transactions;
    private final CubismFacade cubism;
    private final McpPreCommitGeometryGate geometryGate = new McpPreCommitGeometryGate();

    /**
     * Creates a new {@link McpAuthoringIntentDomain} instance.
     *
     * @param tools deferred tool source providing access to registered transaction-eligible tools
     * @param transactions authoring transaction service for atomic undoable commits
     * @param cubism Cubism facade for active model inspection, state capture, and geometry gating
     */
    public McpAuthoringIntentDomain(
            final McpTransactionDomain.ToolSource tools,
            final AuthoringTransactionService transactions,
            final CubismFacade cubism) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.cubism = Objects.requireNonNull(cubism, "cubism");
    }

    /**
     * Returns the MCP tool catalog containing {@value #COMPILE} and {@value #APPLY}.
     *
     * @param execution execution bridge dispatching UI-thread callbacks
     * @return the tool catalog
     */
    public McpToolCatalog tools(final McpExecutionBridge execution) {
        final McpExecutionBridge checked = Objects.requireNonNull(execution, "execution");
        final String readCapabilityId = "cubism.editor-model.read";
        final List<String> readVersions = McpVersionMatrix.capability(readCapabilityId);
        final String writeCapabilityId = "cubism.editor-model.write";
        final List<String> writeVersions = McpVersionMatrix.capability(writeCapabilityId);
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpAuthoringIntentSchemas.compileDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                readCapabilityId,
                                readVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "compile_authoring_intent",
                                                McpOperationEffect.READ,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                readVersions,
                                                "Compiles a declarative axis or physics authoring intent into schema-validated transaction steps without mutating the model."))),
                        checked,
                        this::compile),
                McpRegisteredTool.typed(
                        McpAuthoringIntentSchemas.applyDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                writeCapabilityId,
                                writeVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "apply_authoring_intent",
                                                McpOperationEffect.TRANSACTION_CONTROL,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                writeVersions,
                                                "Compiles and atomically applies a declarative axis or physics authoring intent in one named Undo transaction."))),
                        checked,
                        this::apply)));
    }

    private Map<String, Object> compile(final Map<String, Object> arguments) {
        try {
            final McpAuthoringIntentCompiler.CompiledIntent compiled =
                    McpAuthoringIntentCompiler.compile(cubism, tools, arguments == null ? Map.of() : arguments, false);
            final LinkedHashMap<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("intent", compiled.intent());
            output.put("label", compiled.label());
            output.put("summary", compiled.summary());
            output.put("capturedState", compiled.capturedState().toMap());
            output.put("steps", compiled.steps());
            output.put("diagnostics", compiled.diagnostics());
            return envelope(Collections.unmodifiableMap(output));
        } catch (McpAuthoringIntentCompiler.CompileException failure) {
            return envelope(
                    compileError(failure.code(), safeMessage(failure), failure.diagnosticId(), failure.diagnostics()));
        } catch (RuntimeException failure) {
            return envelope(compileError(
                    "INTERNAL_ERROR", safeMessage(failure), "mcp.authoring_intent.internal_failure", List.of()));
        }
    }

    private Map<String, Object> apply(final Map<String, Object> arguments) {
        final Map<String, Object> args = arguments == null ? Map.of() : arguments;
        final McpPreCommitGeometryGate.Policy policy;
        try {
            policy = McpPreCommitGeometryGate.Policy.parse(args.get("geometrySafety"));
        } catch (IllegalArgumentException failure) {
            return envelope(applyError(
                    "REJECTED_REQUEST",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    null,
                    List.of(),
                    null,
                    "mcp.authoring_intent.invalid_request",
                    null));
        }

        final McpAuthoringIntentCompiler.CompiledIntent compiled;
        try {
            compiled = McpAuthoringIntentCompiler.compile(cubism, tools, args, true);
        } catch (McpAuthoringIntentCompiler.CompileException failure) {
            final String outcome =
                    switch (failure.code()) {
                        case "STALE_STATE" -> "REJECTED_STALE";
                        case "SCOPE_DENIED" -> "REJECTED_SCOPE";
                        default -> "REJECTED_REQUEST";
                    };
            return envelope(applyError(
                    outcome,
                    failure.code(),
                    safeMessage(failure),
                    null,
                    List.of(),
                    null,
                    failure.diagnosticId(),
                    null));
        } catch (RuntimeException failure) {
            return envelope(applyError(
                    "REJECTED_REQUEST",
                    "INTERNAL_ERROR",
                    safeMessage(failure),
                    null,
                    List.of(),
                    null,
                    "mcp.authoring_intent.internal_failure",
                    null));
        }

        final AuthoringTransactionOptions options = AuthoringTransactionOptions.of(compiled.label());
        final List<Map<String, Object>> executed = new ArrayList<>();
        final AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef = new AtomicReference<>();
        final AtomicReference<McpPreCommitGeometryGate.GeometrySafetyRejectedException> geometryRejectedRef =
                new AtomicReference<>();
        final AtomicReference<String> staleInsideTxRef = new AtomicReference<>();

        final AuthoringTransactionResult<List<Map<String, Object>>> result = transactions.execute(options, () -> {
            try {
                McpExpectedState.verify(cubism, compiled.capturedState().toMap());
            } catch (McpExpectedState.ValidationException stale) {
                staleInsideTxRef.set(safeMessage(stale));
                throw stale;
            }
            final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> baseline =
                    McpPreCommitGeometryGate.captureBaseline(cubism);
            final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations = baseline.isPresent()
                    ? new ArrayList<>(compiled.parsedSteps().size())
                    : null;
            final List<Map<String, Object>> stepResults = McpTransactionDomain.runSteps(
                    tools, compiled.parsedSteps(), executed, recordedInvocations, baseline.isPresent());
            if (baseline.isPresent()) {
                final McpPreCommitGeometryGate.Scope scope =
                        McpGeometryScopeResolver.fromStepInvocations(recordedInvocations);
                final McpPreCommitGeometryGate.SafetyReport report =
                        geometryGate.evaluate(baseline.get(), cubism, scope, policy);
                safetyReportRef.set(report);
                try {
                    McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
                } catch (McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected) {
                    geometryRejectedRef.set(rejected);
                    throw rejected;
                }
            }
            return stepResults;
        });

        if (staleInsideTxRef.get() != null) {
            return envelope(applyError(
                    "REJECTED_STALE",
                    "STALE_STATE",
                    staleInsideTxRef.get(),
                    compiled,
                    executed,
                    result.receipt().orElse(null),
                    "mcp.authoring_intent.stale_state",
                    null));
        }

        if (geometryRejectedRef.get() != null) {
            final McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected = geometryRejectedRef.get();
            return envelope(applyError(
                    result.outcome().name(),
                    McpPreCommitGeometryGate.ERROR_CODE,
                    safeMessage(rejected),
                    compiled,
                    executed,
                    result.receipt().orElse(null),
                    result.diagnosticId().orElse("mcp.authoring_intent.geometry_safety_rejected"),
                    rejected.report().toMap()));
        }

        if (result.successful()) {
            final McpExpectedState.Snapshot postState = capturePostState(compiled.capturedState(), result.receipt());
            final LinkedHashMap<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("outcome", result.outcome().name());
            output.put("intent", compiled.intent());
            output.put("label", compiled.label());
            output.put("summary", compiled.summary());
            output.put("capturedState", compiled.capturedState().toMap());
            output.put("postState", postState.toMap());
            output.put("steps", List.copyOf(executed));
            output.put("compiledSteps", compiled.steps());
            result.receipt().ifPresent(receipt -> output.put("receipt", McpTransactionDomain.receiptPayload(receipt)));
            if (safetyReportRef.get() != null) {
                final McpPreCommitGeometryGate.SafetyReport report = safetyReportRef.get();
                output.put(
                        "safetyReport",
                        policy == McpPreCommitGeometryGate.Policy.WARN_ONLY && !report.safe()
                                ? report.toMap()
                                : report.toSummaryMap());
            }
            output.put("diagnostics", compiled.diagnostics());
            return envelope(Collections.unmodifiableMap(output));
        }

        final String code =
                switch (result.outcome()) {
                    case REJECTED_STALE -> "STALE_STATE";
                    case ROLLED_BACK -> "ROLLED_BACK";
                    case REJECTED_SCOPE -> "REJECTED_SCOPE";
                    case UNAVAILABLE -> "UNAVAILABLE";
                    case RECOVERY_FAILED -> "RECOVERY_FAILED";
                    default -> "APPLY_FAILED";
                };
        return envelope(applyError(
                result.outcome().name(),
                code,
                result.diagnosticId()
                        .orElse("Authoring intent apply failed ("
                                + result.outcome().name() + ")"),
                compiled,
                executed,
                result.receipt().orElse(null),
                result.diagnosticId().orElse(null),
                null));
    }

    private McpExpectedState.Snapshot capturePostState(
            final McpExpectedState.Snapshot baseState, final Optional<AuthoringTransactionReceipt> receipt) {
        final McpExpectedState.Snapshot live = McpExpectedState.captureOptional(cubism);
        if (live != null) {
            return live;
        }
        if (receipt.isPresent()) {
            final HistorySnapshot after = receipt.get().historyAfter();
            if (after.availability() == HistorySnapshot.Availability.AVAILABLE) {
                return new McpExpectedState.Snapshot(
                        baseState.documentId(), baseState.modelId(), after.generation(), after.revision());
            }
        }
        return baseState;
    }

    private static Map<String, Object> compileError(
            final String code,
            final String message,
            final String diagnosticId,
            final List<Map<String, Object>> diagnostics) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("code", code);
        payload.put("message", message);
        if (diagnosticId != null && !diagnosticId.isBlank()) {
            payload.put("diagnosticId", diagnosticId);
        }
        if (!diagnostics.isEmpty()) {
            payload.put("diagnostics", List.copyOf(diagnostics));
        }
        return Collections.unmodifiableMap(payload);
    }

    private static Map<String, Object> applyError(
            final String outcome,
            final String code,
            final String message,
            final McpAuthoringIntentCompiler.CompiledIntent compiled,
            final List<Map<String, Object>> executed,
            final AuthoringTransactionReceipt receipt,
            final String diagnosticId,
            final Map<String, Object> safetyReport) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("outcome", outcome);
        payload.put("code", code);
        payload.put("message", message);
        if (compiled != null) {
            payload.put("intent", compiled.intent());
            payload.put("label", compiled.label());
            payload.put("summary", compiled.summary());
            payload.put("capturedState", compiled.capturedState().toMap());
            payload.put("compiledSteps", compiled.steps());
            payload.put("diagnostics", compiled.diagnostics());
        }
        payload.put("steps", List.copyOf(executed));
        if (receipt != null) {
            payload.put("receipt", McpTransactionDomain.receiptPayload(receipt));
        }
        if (safetyReport != null) {
            payload.put("safetyReport", safetyReport);
        }
        if (diagnosticId != null && !diagnosticId.isBlank()) {
            payload.put("diagnosticId", diagnosticId);
        }
        return Collections.unmodifiableMap(payload);
    }
}

package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Session-owned, event-driven MCP draft lifecycle.
 *
 * <p>Exposes {@value #DRAFT_CREATE}, {@value #DRAFT_STAGE}, {@value #DRAFT_PREVIEW},
 * {@value #DRAFT_PUBLISH}, and {@value #DRAFT_CANCEL} so agents can stage, inspect, and
 * abandon multi-turn edits with zero Cubism Undo pollution, and publish atomically in one
 * named Undo step with optimistic revision pinning.</p>
 */
public final class McpDraftDomain {

    /** Cross-package constant or field for draft create. */
    public static final String DRAFT_CREATE = "turboism.draft.create";
    /** Cross-package constant or field for draft stage. */
    public static final String DRAFT_STAGE = "turboism.draft.stage";
    /** Cross-package constant or field for draft reset from baseline. */
    public static final String DRAFT_RESET_FROM_BASELINE = "turboism.draft.reset_from_baseline";
    /** Cross-package constant or field for draft preview. */
    public static final String DRAFT_PREVIEW = "turboism.draft.preview";
    /** Cross-package constant or field for draft publish. */
    public static final String DRAFT_PUBLISH = "turboism.draft.publish";
    /** Cross-package constant or field for draft cancel. */
    public static final String DRAFT_CANCEL = "turboism.draft.cancel";

    /** Constant or field for preview mode structural. */
    public static final String PREVIEW_MODE_STRUCTURAL = "STRUCTURAL_NON_MUTATING";
    /** Constant or field for preview mode evaluated dry run. */
    public static final String PREVIEW_MODE_EVALUATED_DRY_RUN = "EVALUATED_DRY_RUN";

    private static final int MAX_DRAFT_ID_LENGTH = 128;
    private static final List<String> TARGET_KEYS = List.of(
            "parameterId",
            "id",
            "objectId",
            "targetId",
            "glueId",
            "artPathId",
            "artMeshId",
            "drawableId",
            "deformerId",
            "partId",
            "groupId",
            "atlasId",
            "imageId",
            "rawImageId",
            "snapshotId");

    private final McpTransactionDomain.ToolSource tools;
    private final AuthoringTransactionService transactions;
    private final CubismFacade cubism;
    private final McpDraftStore drafts;
    private final McpAuthoringSnapshotStore snapshots;
    private final McpPreCommitGeometryGate geometryGate = new McpPreCommitGeometryGate();

    /**
     * Creates a new {@code McpDraftDomain} instance.
     *
     * @param tools the tools
     * @param transactions the transactions
     * @param cubism the cubism
     * @param drafts the drafts
     * @param snapshots the snapshots
     */
    public McpDraftDomain(
            final McpTransactionDomain.ToolSource tools,
            final AuthoringTransactionService transactions,
            final CubismFacade cubism,
            final McpDraftStore drafts,
            final McpAuthoringSnapshotStore snapshots) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.drafts = Objects.requireNonNull(drafts, "drafts");
        this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
    }

    /**
     * Handles tools.
     *
     * @param execution the execution
     * @return the result
     */
    public McpToolCatalog tools(final McpExecutionBridge execution) {
        final McpExecutionBridge checked = Objects.requireNonNull(execution, "execution");
        final String capabilityId = "cubism.editor-model.write";
        final List<String> versions = McpVersionMatrix.capability(capabilityId);
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        createDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        draftVersionSupport(
                                capabilityId, versions, "create", "Creates a session-owned authoring draft"),
                        checked,
                        this::create),
                McpRegisteredTool.typed(
                        stageDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.DIRECT,
                        false,
                        draftVersionSupport(
                                capabilityId, versions, "stage", "Stages transaction-eligible steps into a draft"),
                        checked,
                        this::stage),
                McpRegisteredTool.typed(
                        resetFromBaselineDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.DIRECT,
                        false,
                        draftVersionSupport(
                                capabilityId,
                                versions,
                                "reset_from_baseline",
                                "Replaces staged draft steps from the captured baseline"),
                        checked,
                        this::resetFromBaseline),
                McpRegisteredTool.typed(
                        previewDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        draftVersionSupport(
                                capabilityId,
                                versions,
                                "preview",
                                "Previews staged draft mutations without committing"),
                        checked,
                        this::preview),
                McpRegisteredTool.typed(
                        publishDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        draftVersionSupport(
                                capabilityId, versions, "publish", "Publishes staged draft steps in one Undo step"),
                        checked,
                        this::publish),
                McpRegisteredTool.typed(
                        cancelDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.DIRECT,
                        false,
                        draftVersionSupport(
                                capabilityId, versions, "cancel", "Discards a session-owned authoring draft"),
                        checked,
                        this::cancel)));
    }

    private static McpVersionSupport draftVersionSupport(
            final String capabilityId, final List<String> versions, final String operation, final String reason) {
        return McpVersionSupport.exact(
                capabilityId,
                versions,
                List.of(McpVersionSupport.OperationSupport.available(
                        operation,
                        McpOperationEffect.TRANSACTION_CONTROL,
                        false,
                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                        versions,
                        reason)));
    }

    Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        final Map<String, Object> args = arguments == null ? Map.of() : arguments;
        return switch (Objects.requireNonNull(name, "name")) {
            case DRAFT_CREATE -> create(args);
            case DRAFT_STAGE -> stage(args);
            case DRAFT_RESET_FROM_BASELINE -> resetFromBaseline(args);
            case DRAFT_PREVIEW -> preview(args);
            case DRAFT_PUBLISH -> publish(args);
            case DRAFT_CANCEL -> cancel(args);
            default -> envelope(errorPayload("UNKNOWN_TOOL", "Unknown draft tool: " + name));
        };
    }

    // ---- create -------------------------------------------------------------

    private Map<String, Object> create(final Map<String, Object> arguments) {
        try {
            final Map<String, Object> checked = stringKeyedMap(arguments);
            only(checked, "label", "expectedState");
            final String label = optionalLabel(checked.get("label"));
            final McpExpectedState.Snapshot baseState = checked.containsKey("expectedState")
                    ? McpExpectedState.verify(cubism, checked.get("expectedState"))
                    : McpExpectedState.capture(cubism);
            final int baseBytes = utf8Bytes(baseState.toMap()) + (label == null ? 0 : utf8Bytes(label));
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpDraftStore.Draft created = drafts.create(sessionId, baseState, label, baseBytes);
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("draftId", created.draftId());
            result.put("draftSequence", created.draftSequence());
            result.put("baseState", created.baseState().toMap());
            if (created.label() != null) {
                result.put("label", created.label());
            }
            result.put("stepCount", 0);
            result.put("stale", false);
            return envelope(Collections.unmodifiableMap(result));
        } catch (McpExpectedState.ValidationException failure) {
            return envelope(errorPayload(failure.code(), safeMessage(failure)));
        } catch (McpDraftStore.BudgetExceededException failure) {
            return envelope(errorPayload("BUDGET_EXCEEDED", safeMessage(failure)));
        } catch (IllegalArgumentException failure) {
            return envelope(errorPayload("INVALID_ARGUMENT", safeMessage(failure)));
        } catch (RuntimeException failure) {
            return envelope(errorPayload("INTERNAL_FAILURE", safeMessage(failure)));
        }
    }

    // ---- stage --------------------------------------------------------------

    private Map<String, Object> stage(final Map<String, Object> arguments) {
        String draftId = null;
        try {
            final Map<String, Object> checked = stringKeyedMap(arguments);
            only(checked, "draftId", "steps", "expectedDraftSequence");
            draftId = requireDraftId(checked.get("draftId"));
            final Long expectedSequence = optionalDraftSequence(checked.get("expectedDraftSequence"));
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpDraftStore.Draft existing = drafts.get(draftId, sessionId, expectedSequence);
            if (existing.stale()) {
                return envelope(errorPayload(
                        "STALE_STATE", existing.staleReason() == null ? "Draft is stale" : existing.staleReason()));
            }
            final List<McpTransactionDomain.StepPlan> added =
                    McpTransactionDomain.parseSteps(tools, checked.get("steps"), existing.steps());
            final int addedBytes = utf8Bytes(checked.get("steps"));
            final McpDraftStore.Draft updated = drafts.stage(draftId, sessionId, added, addedBytes, expectedSequence);
            final List<String> stepIds = updated.steps().stream()
                    .map(McpTransactionDomain.StepPlan::id)
                    .toList();
            return envelope(immutableMap(
                    entry("ok", true),
                    entry("draftId", updated.draftId()),
                    entry("draftSequence", updated.draftSequence()),
                    entry("stagedSteps", added.size()),
                    entry("totalSteps", updated.steps().size()),
                    entry("stepIds", stepIds),
                    entry("encodedBytes", updated.encodedBytes()),
                    entry("stale", updated.stale())));
        } catch (NoSuchElementException unknown) {
            return envelope(errorPayload("UNKNOWN_DRAFT", "Unknown or expired draft"));
        } catch (McpDraftStore.StaleDraftSequenceException mismatch) {
            return envelope(staleSequenceError(draftId, mismatch));
        } catch (McpDraftStore.StaleDraftException stale) {
            return envelope(errorPayload("STALE_STATE", safeMessage(stale)));
        } catch (McpDraftStore.BudgetExceededException budget) {
            return envelope(errorPayload("BUDGET_EXCEEDED", safeMessage(budget)));
        } catch (McpTransactionDomain.RequestRejected rejected) {
            return envelope(errorPayload(mapTransactionRejection(rejected.diagnosticId), rejected.diagnosticId));
        } catch (IllegalArgumentException failure) {
            return envelope(errorPayload("INVALID_ARGUMENT", safeMessage(failure)));
        } catch (RuntimeException failure) {
            return envelope(errorPayload("INTERNAL_FAILURE", safeMessage(failure)));
        }
    }

    // ---- reset_from_baseline ------------------------------------------------

    private Map<String, Object> resetFromBaseline(final Map<String, Object> arguments) {
        String draftId = null;
        try {
            final Map<String, Object> checked = stringKeyedMap(arguments);
            only(checked, "draftId", "steps", "expectedDraftSequence");
            draftId = requireDraftId(checked.get("draftId"));
            final Long expectedSequence = optionalDraftSequence(checked.get("expectedDraftSequence"));
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpDraftStore.Draft existing = drafts.get(draftId, sessionId, expectedSequence);
            if (existing.stale()) {
                return envelope(errorPayload(
                        "STALE_STATE", existing.staleReason() == null ? "Draft is stale" : existing.staleReason()));
            }
            final List<McpTransactionDomain.StepPlan> replacement;
            final int replacementBytes;
            final Object rawSteps = checked.get("steps");
            if (rawSteps == null || (rawSteps instanceof List<?> list && list.isEmpty())) {
                replacement = List.of();
                replacementBytes = 0;
            } else {
                replacement = McpTransactionDomain.parseSteps(tools, rawSteps, List.of());
                replacementBytes = utf8Bytes(rawSteps);
            }
            final McpDraftStore.Draft updated =
                    drafts.resetFromBaseline(draftId, sessionId, replacement, replacementBytes, expectedSequence);
            final List<String> stepIds = updated.steps().stream()
                    .map(McpTransactionDomain.StepPlan::id)
                    .toList();
            return envelope(immutableMap(
                    entry("ok", true),
                    entry("draftId", updated.draftId()),
                    entry("draftSequence", updated.draftSequence()),
                    entry("reset", true),
                    entry("totalSteps", updated.steps().size()),
                    entry("stepIds", stepIds),
                    entry("encodedBytes", updated.encodedBytes()),
                    entry("stale", updated.stale())));
        } catch (NoSuchElementException unknown) {
            return envelope(errorPayload("UNKNOWN_DRAFT", "Unknown or expired draft"));
        } catch (McpDraftStore.StaleDraftSequenceException mismatch) {
            return envelope(staleSequenceError(draftId, mismatch));
        } catch (McpDraftStore.StaleDraftException stale) {
            return envelope(errorPayload("STALE_STATE", safeMessage(stale)));
        } catch (McpDraftStore.BudgetExceededException budget) {
            return envelope(errorPayload("BUDGET_EXCEEDED", safeMessage(budget)));
        } catch (McpTransactionDomain.RequestRejected rejected) {
            return envelope(errorPayload(mapTransactionRejection(rejected.diagnosticId), rejected.diagnosticId));
        } catch (IllegalArgumentException failure) {
            return envelope(errorPayload("INVALID_ARGUMENT", safeMessage(failure)));
        } catch (RuntimeException failure) {
            return envelope(errorPayload("INTERNAL_FAILURE", safeMessage(failure)));
        }
    }

    // ---- preview ------------------------------------------------------------

    private Map<String, Object> preview(final Map<String, Object> arguments) {
        String draftId = null;
        try {
            final Map<String, Object> checked = stringKeyedMap(arguments);
            only(checked, "draftId", "expectedDraftSequence", "mode", "readSteps", "geometrySafety");
            draftId = requireDraftId(checked.get("draftId"));
            final Long expectedSequence = optionalDraftSequence(checked.get("expectedDraftSequence"));
            final String mode = optionalPreviewMode(checked.get("mode"));
            final McpPreCommitGeometryGate.Policy policy =
                    McpPreCommitGeometryGate.Policy.parse(checked.get("geometrySafety"));
            final boolean hasReadSteps = checked.containsKey("readSteps") && checked.get("readSteps") != null;
            if (PREVIEW_MODE_STRUCTURAL.equals(mode) && hasReadSteps) {
                throw new IllegalArgumentException(
                        "readSteps is only supported when mode is " + PREVIEW_MODE_EVALUATED_DRY_RUN);
            }
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpDraftStore.Draft draft = drafts.get(draftId, sessionId, expectedSequence);
            if (PREVIEW_MODE_EVALUATED_DRY_RUN.equals(mode)) {
                return previewEvaluatedDryRun(draft, sessionId, checked.get("readSteps"), policy);
            }

            boolean stale = draft.stale();
            String staleReason = draft.staleReason();
            McpExpectedState.Snapshot currentState = null;
            try {
                currentState = McpExpectedState.capture(cubism);
                if (!stale && !sameState(draft.baseState(), currentState)) {
                    stale = true;
                    staleReason = "Active document, model, or history revision changed since draft creation";
                    drafts.markStale(draftId, sessionId, staleReason);
                }
            } catch (McpExpectedState.ValidationException unavailable) {
                if (!stale) {
                    stale = true;
                    staleReason = safeMessage(unavailable);
                }
            }

            final Optional<ModelSnapshot> modelSnapshot = activeModelSnapshot();
            final Map<String, ProjectedParameter> projectedParameters = new LinkedHashMap<>();
            final Map<String, ProjectedObject> projectedObjects = new LinkedHashMap<>();
            modelSnapshot.ifPresent(model -> {
                for (ParameterSnapshot param : model.parameters()) {
                    projectedParameters.put(param.id(), ProjectedParameter.from(param));
                }
                for (ModelObjectSnapshot obj : model.objects()) {
                    projectedObjects.put(obj.id(), new ProjectedObject(obj.id(), obj.name()));
                }
            });

            final List<Map<String, Object>> stepPreviews =
                    new ArrayList<>(draft.steps().size());
            final Set<String> affectedTools = new LinkedHashSet<>();
            final Set<String> affectedTargets = new LinkedHashSet<>();
            int readSteps = 0;
            int writeSteps = 0;

            for (McpTransactionDomain.StepPlan step : draft.steps()) {
                final boolean mutates = step.descriptor().effect() == McpOperationEffect.UNDOABLE_WRITE;
                if (mutates) {
                    writeSteps++;
                } else {
                    readSteps++;
                }
                affectedTools.add(step.tool());
                final List<String> targets = extractTargets(step.arguments());
                affectedTargets.addAll(targets);

                final List<Map<String, Object>> changes =
                        projectStepChanges(step, sessionId, projectedParameters, projectedObjects);
                final LinkedHashMap<String, Object> row = new LinkedHashMap<>();
                row.put("id", step.id());
                row.put("tool", step.tool());
                row.put("effect", step.descriptor().effect().name());
                row.put("mutatesState", mutates);
                if (step.arguments().get("operation") instanceof String op && !op.isBlank()) {
                    row.put("operation", op);
                }
                row.put("targets", targets);
                row.put("changes", changes);
                stepPreviews.add(Collections.unmodifiableMap(row));
            }

            final Map<String, Object> summary = immutableMap(
                    entry("totalSteps", draft.steps().size()),
                    entry("readSteps", readSteps),
                    entry("writeSteps", writeSteps),
                    entry("affectedTools", List.copyOf(affectedTools)),
                    entry("affectedTargets", List.copyOf(affectedTargets)),
                    entry("estimatedUndoEntries", writeSteps > 0 ? 1 : 0),
                    entry("previewMode", PREVIEW_MODE_STRUCTURAL));

            final LinkedHashMap<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("draftId", draft.draftId());
            output.put("draftSequence", draft.draftSequence());
            output.put("baseState", draft.baseState().toMap());
            if (currentState != null) {
                output.put("currentState", currentState.toMap());
            }
            output.put("stale", stale);
            if (stale && staleReason != null) {
                output.put("staleReason", staleReason);
            }
            output.put("summary", summary);
            output.put("steps", List.copyOf(stepPreviews));
            return envelope(Collections.unmodifiableMap(output));
        } catch (NoSuchElementException unknown) {
            return envelope(errorPayload("UNKNOWN_DRAFT", "Unknown or expired draft"));
        } catch (McpDraftStore.StaleDraftSequenceException mismatch) {
            return envelope(staleSequenceError(draftId, mismatch));
        } catch (McpTransactionDomain.RequestRejected rejected) {
            return envelope(errorPayload(mapTransactionRejection(rejected.diagnosticId), rejected.diagnosticId));
        } catch (IllegalArgumentException failure) {
            return envelope(errorPayload("INVALID_ARGUMENT", safeMessage(failure)));
        } catch (RuntimeException failure) {
            return envelope(errorPayload("INTERNAL_FAILURE", safeMessage(failure)));
        }
    }

    private Map<String, Object> previewEvaluatedDryRun(
            final McpDraftStore.Draft draft,
            final String sessionId,
            final Object rawReadSteps,
            final McpPreCommitGeometryGate.Policy policy) {
        final String draftId = draft.draftId();
        if (draft.stale()) {
            return envelope(
                    errorPayload("STALE_STATE", draft.staleReason() == null ? "Draft is stale" : draft.staleReason()));
        }
        try {
            McpExpectedState.verify(cubism, draft.baseState().toMap());
        } catch (McpExpectedState.ValidationException failure) {
            if ("STALE_STATE".equals(failure.code())) {
                drafts.markStale(draftId, sessionId, safeMessage(failure));
            }
            return envelope(errorPayload(failure.code(), safeMessage(failure)));
        }

        final List<McpTransactionDomain.StepPlan> readPlans;
        if (rawReadSteps == null || (rawReadSteps instanceof List<?> list && list.isEmpty())) {
            readPlans = List.of();
        } else {
            readPlans = McpTransactionDomain.parseReadOnlySteps(tools, rawReadSteps, draft.steps());
        }

        final List<McpTransactionDomain.StepPlan> combinedPlans =
                new ArrayList<>(draft.steps().size() + readPlans.size());
        combinedPlans.addAll(draft.steps());
        combinedPlans.addAll(readPlans);
        for (final McpTransactionDomain.StepPlan step : combinedPlans) {
            if (!McpTransactionDomain.isPermittedByPolicy(step.tool(), step.descriptor())) {
                return envelope(errorPayload(
                        "SCOPE_DENIED",
                        "Staged step '" + step.id() + "' (" + step.tool()
                                + ") is denied by active session tool policy"));
            }
        }

        final String effectiveLabel =
                draft.label() != null ? draft.label() : "MCP Draft Dry-Run #" + draft.draftSequence();
        final AuthoringTransactionOptions options = AuthoringTransactionOptions.of(effectiveLabel);
        final List<Map<String, Object>> executed = new ArrayList<>();
        final List<Map<String, Object>> imageContents = new ArrayList<>();
        final boolean[] staleInsideDryRun = new boolean[] {false};
        final String[] staleMessageInsideDryRun = new String[] {null};
        final AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef = new AtomicReference<>();

        final AuthoringTransactionResult<List<Map<String, Object>>> result;
        drafts.beginPreview(draftId);
        try {
            result = transactions.executeDryRun(options, () -> {
                try {
                    McpExpectedState.verify(cubism, draft.baseState().toMap());
                } catch (McpExpectedState.ValidationException failure) {
                    staleInsideDryRun[0] = true;
                    staleMessageInsideDryRun[0] = safeMessage(failure);
                    throw failure;
                }
                final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> baseline =
                        McpPreCommitGeometryGate.captureBaseline(cubism);
                final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations =
                        baseline.isPresent() ? new ArrayList<>(combinedPlans.size()) : null;
                final List<Map<String, Object>> stepResults = McpTransactionDomain.runDryRunSteps(
                        tools, combinedPlans, executed, imageContents, recordedInvocations, baseline.isPresent());
                if (baseline.isPresent()) {
                    final McpPreCommitGeometryGate.Scope scope =
                            McpGeometryScopeResolver.fromStepInvocations(recordedInvocations);
                    safetyReportRef.set(geometryGate.evaluate(baseline.get(), cubism, scope, policy));
                }
                return stepResults;
            });
        } finally {
            drafts.endPreview(draftId);
        }

        if (result.outcome() == AuthoringTransactionOutcome.RECOVERY_FAILED) {
            final String reason = "Dry-run preview recovery failed; draft is unusable ("
                    + result.diagnosticId().orElse("RECOVERY_FAILED") + ")";
            drafts.markStale(draftId, sessionId, reason);
            return envelope(dryRunError(
                    "RECOVERY_FAILED",
                    reason,
                    draft,
                    result.outcome().name(),
                    result.receipt().orElse(null),
                    result.diagnosticId().orElse("mcp.draft.dry_run_recovery_failed"),
                    List.of(),
                    List.of()));
        }

        if (result.receipt().isPresent()) {
            final AuthoringTransactionReceipt receipt = result.receipt().get();
            if (!receipt.historyBefore().equals(receipt.historyAfter())) {
                final String reason = "Dry-run preview history snapshot mismatch; draft is unusable";
                drafts.markStale(draftId, sessionId, reason);
                return envelope(dryRunError(
                        "RECOVERY_FAILED",
                        reason,
                        draft,
                        AuthoringTransactionOutcome.RECOVERY_FAILED.name(),
                        receipt,
                        "mcp.draft.dry_run_history_mismatch",
                        List.of(),
                        List.of()));
            }
        }

        if (staleInsideDryRun[0]) {
            final String reason = staleMessageInsideDryRun[0] == null
                    ? "Active state changed before dry-run preview"
                    : staleMessageInsideDryRun[0];
            drafts.markStale(draftId, sessionId, reason);
            return envelope(dryRunError(
                    "STALE_STATE",
                    reason,
                    draft,
                    "REJECTED_STALE",
                    result.receipt().orElse(null),
                    "mcp.draft.stale_state",
                    List.of(),
                    List.of()));
        }

        final McpDraftStore.Draft afterDraft = drafts.get(draftId, sessionId);
        if (afterDraft.stale()) {
            final String reason = afterDraft.staleReason() == null
                    ? "External document or history change occurred during dry-run preview"
                    : afterDraft.staleReason();
            return envelope(dryRunError(
                    "STALE_STATE",
                    reason,
                    afterDraft,
                    "REJECTED_STALE",
                    result.receipt().orElse(null),
                    "mcp.draft.stale_state",
                    List.of(),
                    List.of()));
        }

        final McpExpectedState.Snapshot afterState;
        try {
            afterState = McpExpectedState.capture(cubism);
        } catch (McpExpectedState.ValidationException unavailable) {
            drafts.markStale(draftId, sessionId, safeMessage(unavailable));
            return envelope(dryRunError(
                    unavailable.code(),
                    safeMessage(unavailable),
                    draft,
                    "REJECTED_STALE",
                    result.receipt().orElse(null),
                    "mcp.draft.stale_state",
                    List.of(),
                    List.of()));
        }
        if (!sameState(draft.baseState(), afterState)) {
            final String reason = "Active document, model, or history changed during dry-run preview";
            drafts.markStale(draftId, sessionId, reason);
            return envelope(dryRunError(
                    "STALE_STATE",
                    reason,
                    draft,
                    "REJECTED_STALE",
                    result.receipt().orElse(null),
                    "mcp.draft.stale_state",
                    List.of(),
                    List.of()));
        }

        final int stagedLimit = Math.min(executed.size(), draft.steps().size());
        final List<Map<String, Object>> stagedResults = List.copyOf(executed.subList(0, stagedLimit));
        final List<Map<String, Object>> readResults =
                executed.size() > draft.steps().size()
                        ? List.copyOf(executed.subList(draft.steps().size(), executed.size()))
                        : List.of();

        if (!result.successful()) {
            final String code =
                    switch (result.outcome()) {
                        case REJECTED_STALE -> "STALE_STATE";
                        case ROLLED_BACK -> "ROLLED_BACK";
                        case REJECTED_SCOPE -> "REJECTED_SCOPE";
                        case UNAVAILABLE -> "UNAVAILABLE";
                        case RECOVERY_FAILED -> "RECOVERY_FAILED";
                        default -> "DRY_RUN_FAILED";
                    };
            return envelope(dryRunError(
                    code,
                    result.diagnosticId()
                            .orElse("Dry-run preview did not complete ("
                                    + result.outcome().name() + ")"),
                    draft,
                    result.outcome().name(),
                    result.receipt().orElse(null),
                    result.diagnosticId().orElse(null),
                    stagedResults,
                    readResults));
        }

        final Set<String> affectedTools = new LinkedHashSet<>();
        final Set<String> affectedTargets = new LinkedHashSet<>();
        int stagedReadCount = 0;
        int stagedWriteCount = 0;
        for (McpTransactionDomain.StepPlan step : draft.steps()) {
            if (step.descriptor().effect() == McpOperationEffect.UNDOABLE_WRITE) {
                stagedWriteCount++;
            } else {
                stagedReadCount++;
            }
            affectedTools.add(step.tool());
            affectedTargets.addAll(extractTargets(step.arguments()));
        }

        final Map<String, Object> summary = immutableMap(
                entry("totalSteps", draft.steps().size()),
                entry("readSteps", stagedReadCount + readPlans.size()),
                entry("writeSteps", stagedWriteCount),
                entry("affectedTools", List.copyOf(affectedTools)),
                entry("affectedTargets", List.copyOf(affectedTargets)),
                entry("estimatedUndoEntries", 0),
                entry("previewMode", PREVIEW_MODE_EVALUATED_DRY_RUN));

        final LinkedHashMap<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("draftId", draft.draftId());
        output.put("draftSequence", draft.draftSequence());
        output.put("baseState", draft.baseState().toMap());
        output.put("currentState", afterState.toMap());
        output.put("stale", false);
        output.put("previewMode", PREVIEW_MODE_EVALUATED_DRY_RUN);
        output.put("outcome", result.outcome().name());
        output.put("rolledBack", true);
        output.put("summary", summary);
        output.put("stagedSteps", stagedResults);
        output.put("readSteps", readResults);
        result.receipt().ifPresent(receipt -> output.put("receipt", McpTransactionDomain.receiptPayload(receipt)));
        if (safetyReportRef.get() != null) {
            output.put("safetyReport", safetyReportRef.get().toMap());
        }
        return envelopeWithImages(Collections.unmodifiableMap(output), imageContents);
    }

    // ---- publish ------------------------------------------------------------

    private Map<String, Object> publish(final Map<String, Object> arguments) {
        String draftId = null;
        try {
            final Map<String, Object> checked = stringKeyedMap(arguments);
            only(checked, "draftId", "label", "expectedDraftSequence", "geometrySafety");
            draftId = requireDraftId(checked.get("draftId"));
            final String overrideLabel = optionalLabel(checked.get("label"));
            final Long expectedSequence = optionalDraftSequence(checked.get("expectedDraftSequence"));
            final McpPreCommitGeometryGate.Policy policy =
                    McpPreCommitGeometryGate.Policy.parse(checked.get("geometrySafety"));
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpDraftStore.Draft draft = drafts.get(draftId, sessionId, expectedSequence);

            if (draft.stale()) {
                return envelope(publishError(
                        "REJECTED_STALE",
                        "STALE_STATE",
                        draft.staleReason() == null ? "Draft is stale" : draft.staleReason(),
                        draft,
                        List.of(),
                        null,
                        "mcp.draft.stale_state"));
            }
            if (draft.steps().isEmpty()) {
                return envelope(publishError(
                        "REJECTED_REQUEST",
                        "EMPTY_DRAFT",
                        "Draft has no staged steps to publish",
                        draft,
                        List.of(),
                        null,
                        "mcp.draft.empty"));
            }

            try {
                McpExpectedState.verify(cubism, draft.baseState().toMap());
            } catch (McpExpectedState.ValidationException failure) {
                if ("STALE_STATE".equals(failure.code())) {
                    drafts.markStale(draftId, sessionId, safeMessage(failure));
                    return envelope(publishError(
                            "REJECTED_STALE",
                            "STALE_STATE",
                            safeMessage(failure),
                            draft,
                            List.of(),
                            null,
                            "mcp.draft.stale_state"));
                }
                return envelope(publishError(
                        "REJECTED_REQUEST",
                        failure.code(),
                        safeMessage(failure),
                        draft,
                        List.of(),
                        null,
                        "mcp.draft.precondition_failed"));
            }

            for (final McpTransactionDomain.StepPlan step : draft.steps()) {
                if (!McpTransactionDomain.isPermittedByPolicy(step.tool(), step.descriptor())) {
                    return envelope(publishError(
                            "REJECTED_REQUEST",
                            "SCOPE_DENIED",
                            "Staged step '" + step.id() + "' (" + step.tool()
                                    + ") is denied by active session tool policy",
                            draft,
                            List.of(),
                            null,
                            "mcp.transaction.scope_denied"));
                }
            }

            final String effectiveLabel = overrideLabel != null
                    ? overrideLabel
                    : (draft.label() != null ? draft.label() : "MCP Draft #" + draft.draftSequence());
            final AuthoringTransactionOptions options = AuthoringTransactionOptions.of(effectiveLabel);
            final List<Map<String, Object>> executed = new ArrayList<>();
            final boolean[] staleInsideTransaction = new boolean[] {false};
            final String[] staleMessageInsideTransaction = new String[] {null};
            final AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef = new AtomicReference<>();
            final AtomicReference<McpPreCommitGeometryGate.GeometrySafetyRejectedException> geometryRejectedRef =
                    new AtomicReference<>();

            final AuthoringTransactionResult<List<Map<String, Object>>> result;
            drafts.beginPublish(draftId);
            try {
                result = transactions.execute(options, () -> {
                    try {
                        McpExpectedState.verify(cubism, draft.baseState().toMap());
                    } catch (McpExpectedState.ValidationException failure) {
                        staleInsideTransaction[0] = true;
                        staleMessageInsideTransaction[0] = safeMessage(failure);
                        throw failure;
                    }
                    final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> baseline =
                            McpPreCommitGeometryGate.captureBaseline(cubism);
                    final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations =
                            baseline.isPresent() ? new ArrayList<>(draft.steps().size()) : null;
                    final List<Map<String, Object>> stepResults = McpTransactionDomain.runSteps(
                            tools, draft.steps(), executed, recordedInvocations, baseline.isPresent());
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
            } finally {
                drafts.endPublish(draftId);
            }

            if (staleInsideTransaction[0]) {
                drafts.markStale(draftId, sessionId, staleMessageInsideTransaction[0]);
                return envelope(publishError(
                        "REJECTED_STALE",
                        "STALE_STATE",
                        staleMessageInsideTransaction[0],
                        draft,
                        executed,
                        result.receipt().orElse(null),
                        "mcp.draft.stale_state"));
            }

            if (geometryRejectedRef.get() != null) {
                final McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected = geometryRejectedRef.get();
                return envelope(publishError(
                        result.outcome().name(),
                        McpPreCommitGeometryGate.ERROR_CODE,
                        rejected.getMessage(),
                        draft,
                        executed,
                        result.receipt().orElse(null),
                        result.diagnosticId().orElse("mcp.draft.geometry_safety_rejected"),
                        rejected.report().toMap()));
            }

            if (result.successful()) {
                drafts.removeIfPublished(draftId, sessionId);
                final McpExpectedState.Snapshot postState = capturePostState(draft.baseState(), result.receipt());
                final LinkedHashMap<String, Object> output = new LinkedHashMap<>();
                output.put("ok", true);
                output.put("outcome", result.outcome().name());
                output.put("draftId", draft.draftId());
                output.put("draftSequence", draft.draftSequence());
                output.put("baseState", draft.baseState().toMap());
                output.put("postState", postState.toMap());
                output.put("steps", List.copyOf(executed));
                result.receipt()
                        .ifPresent(receipt -> output.put("receipt", McpTransactionDomain.receiptPayload(receipt)));
                if (safetyReportRef.get() != null) {
                    final McpPreCommitGeometryGate.SafetyReport report = safetyReportRef.get();
                    output.put(
                            "safetyReport",
                            policy == McpPreCommitGeometryGate.Policy.WARN_ONLY && !report.safe()
                                    ? report.toMap()
                                    : report.toSummaryMap());
                }
                return envelope(Collections.unmodifiableMap(output));
            }

            final String code =
                    switch (result.outcome()) {
                        case REJECTED_STALE -> "STALE_STATE";
                        case ROLLED_BACK -> "ROLLED_BACK";
                        case REJECTED_SCOPE -> "REJECTED_SCOPE";
                        case UNAVAILABLE -> "UNAVAILABLE";
                        case RECOVERY_FAILED -> "RECOVERY_FAILED";
                        default -> "PUBLISH_FAILED";
                    };
            return envelope(publishError(
                    result.outcome().name(),
                    code,
                    result.diagnosticId()
                            .orElse("Draft publish failed (" + result.outcome().name() + ")"),
                    draft,
                    executed,
                    result.receipt().orElse(null),
                    result.diagnosticId().orElse(null)));
        } catch (NoSuchElementException unknown) {
            return envelope(publishError(
                    "REJECTED_REQUEST",
                    "UNKNOWN_DRAFT",
                    "Unknown or expired draft",
                    null,
                    List.of(),
                    null,
                    "mcp.draft.unknown"));
        } catch (McpDraftStore.StaleDraftSequenceException mismatch) {
            final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
            payload.put("ok", false);
            payload.put("outcome", "REJECTED_STALE");
            payload.put("code", "STALE_DRAFT_SEQUENCE");
            payload.put("message", safeMessage(mismatch));
            if (draftId != null) {
                payload.put("draftId", draftId);
            }
            payload.put("draftSequence", mismatch.actualSequence());
            payload.put("expectedDraftSequence", mismatch.expectedSequence());
            payload.put("steps", List.of());
            payload.put("diagnosticId", "mcp.draft.stale_sequence");
            return envelope(Collections.unmodifiableMap(payload));
        } catch (IllegalArgumentException failure) {
            return envelope(publishError(
                    "REJECTED_REQUEST",
                    "INVALID_ARGUMENT",
                    safeMessage(failure),
                    null,
                    List.of(),
                    null,
                    "mcp.draft.invalid_request"));
        } catch (RuntimeException failure) {
            return envelope(publishError(
                    "REJECTED_REQUEST",
                    "INTERNAL_FAILURE",
                    safeMessage(failure),
                    null,
                    List.of(),
                    null,
                    "mcp.draft.internal_failure"));
        }
    }

    // ---- cancel -------------------------------------------------------------

    private Map<String, Object> cancel(final Map<String, Object> arguments) {
        try {
            final Map<String, Object> checked = stringKeyedMap(arguments);
            only(checked, "draftId");
            final String draftId = requireDraftId(checked.get("draftId"));
            final String sessionId = McpRequestRegistry.currentSessionId();
            final McpDraftStore.Draft cancelled = drafts.cancel(draftId, sessionId);
            return envelope(immutableMap(
                    entry("ok", true),
                    entry("draftId", cancelled.draftId()),
                    entry("draftSequence", cancelled.draftSequence()),
                    entry("cancelled", true),
                    entry("discardedSteps", cancelled.steps().size())));
        } catch (NoSuchElementException unknown) {
            return envelope(errorPayload("UNKNOWN_DRAFT", "Unknown or expired draft"));
        } catch (IllegalArgumentException failure) {
            return envelope(errorPayload("INVALID_ARGUMENT", safeMessage(failure)));
        } catch (RuntimeException failure) {
            return envelope(errorPayload("INTERNAL_FAILURE", safeMessage(failure)));
        }
    }

    // ---- preview diff projection --------------------------------------------

    private List<Map<String, Object>> projectStepChanges(
            final McpTransactionDomain.StepPlan step,
            final String sessionId,
            final Map<String, ProjectedParameter> projectedParameters,
            final Map<String, ProjectedObject> projectedObjects) {
        if (step.descriptor().effect() == McpOperationEffect.READ) {
            return List.of();
        }
        final List<Map<String, Object>> changes = new ArrayList<>();
        final Map<String, Object> args = step.arguments();

        if (McpParameterDomain.PARAMETERS_WRITE.equals(step.tool())
                || McpParameterDomain.PARAMETERS_UPDATE_DEFINITION.equals(step.tool())) {
            projectParameterChanges(step.tool(), args, projectedParameters, changes);
        } else if (McpProductionDomainCatalog.WRITE.equals(step.tool())) {
            projectModelObjectChanges(args, projectedObjects, changes);
        } else {
            projectSnapshotDiffIfPresent(args, sessionId, changes);
            if (changes.isEmpty()) {
                projectGenericWriteChange(step.tool(), args, changes);
            }
        }
        return List.copyOf(changes);
    }

    private static void projectParameterChanges(
            final String tool,
            final Map<String, Object> args,
            final Map<String, ProjectedParameter> projectedParameters,
            final List<Map<String, Object>> changes) {
        if (McpParameterDomain.PARAMETERS_UPDATE_DEFINITION.equals(tool)) {
            final String paramId = firstString(args, "parameterId", "id");
            final ProjectedParameter before = paramId == null ? null : projectedParameters.get(paramId);
            final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
            final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
            if (before != null) {
                beforeFields.put("name", before.name);
                beforeFields.put("minValue", before.minValue);
                beforeFields.put("defaultValue", before.defaultValue);
                beforeFields.put("maxValue", before.maxValue);
            }
            final Object defObj = args.get("definition") instanceof Map<?, ?> m ? m : args;
            if (defObj instanceof Map<?, ?> def) {
                copyIfPresent(def, afterFields, "name", "name");
                copyIfPresent(def, afterFields, "minimumValue", "minValue");
                copyIfPresent(def, afterFields, "minValue", "minValue");
                copyIfPresent(def, afterFields, "defaultValue", "defaultValue");
                copyIfPresent(def, afterFields, "maximumValue", "maxValue");
                copyIfPresent(def, afterFields, "maxValue", "maxValue");
            }
            if (paramId != null && before != null) {
                projectedParameters.put(
                        paramId,
                        new ProjectedParameter(
                                paramId,
                                afterFields.get("name") instanceof String s ? s : before.name,
                                before.value,
                                numberOr(afterFields.get("defaultValue"), before.defaultValue),
                                numberOr(afterFields.get("minValue"), before.minValue),
                                numberOr(afterFields.get("maxValue"), before.maxValue)));
            }
            changes.add(changeEntry("parameter_definition", paramId, "update_definition", beforeFields, afterFields));
            return;
        }
        final Object rawOps = args.get("operations");
        if (rawOps instanceof List<?> operations) {
            for (Object rawOp : operations) {
                if (!(rawOp instanceof Map<?, ?> opMap)) {
                    continue;
                }
                final String op = opMap.get("operation") instanceof String s ? s : "write";
                final String paramId = firstString(opMap, "parameterId", "id");
                final ProjectedParameter before = paramId == null ? null : projectedParameters.get(paramId);
                final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
                final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
                if ("set_value".equals(op)) {
                    if (before != null) {
                        beforeFields.put("value", before.value);
                    }
                    if (opMap.get("value") instanceof Number number) {
                        afterFields.put("value", number.doubleValue());
                        if (paramId != null && before != null) {
                            projectedParameters.put(
                                    paramId,
                                    new ProjectedParameter(
                                            paramId,
                                            before.name,
                                            number.doubleValue(),
                                            before.defaultValue,
                                            before.minValue,
                                            before.maxValue));
                        }
                    }
                } else if ("reset_default".equals(op) && before != null) {
                    beforeFields.put("value", before.value);
                    afterFields.put("value", before.defaultValue);
                    projectedParameters.put(
                            paramId,
                            new ProjectedParameter(
                                    paramId,
                                    before.name,
                                    before.defaultValue,
                                    before.defaultValue,
                                    before.minValue,
                                    before.maxValue));
                } else {
                    copyKnownFields(opMap, afterFields);
                }
                changes.add(changeEntry("parameter", paramId, op, beforeFields, afterFields));
            }
            return;
        }
        projectGenericWriteChange(tool, args, changes);
    }

    private static void projectModelObjectChanges(
            final Map<String, Object> args,
            final Map<String, ProjectedObject> projectedObjects,
            final List<Map<String, Object>> changes) {
        final String op = args.get("operation") instanceof String s ? s : "write";
        final String id = firstString(args, "id", "objectId", "targetId");
        final ProjectedObject before = id == null ? null : projectedObjects.get(id);
        final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
        final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
        if (before != null) {
            beforeFields.put("name", before.name);
        }
        if ("rename".equals(op) && args.get("name") instanceof String newName) {
            afterFields.put("name", newName);
            if (id != null) {
                projectedObjects.put(id, new ProjectedObject(id, newName));
            }
        } else if ("create".equals(op)) {
            copyIfPresent(args, afterFields, "kind", "kind");
            copyIfPresent(args, afterFields, "name", "name");
            copyIfPresent(args, afterFields, "parentId", "parentId");
        } else if ("delete".equals(op)) {
            afterFields.put("deleted", true);
            if (id != null) {
                projectedObjects.remove(id);
            }
        } else {
            copyKnownFields(args, afterFields);
        }
        changes.add(changeEntry("model_object", id, op, beforeFields, afterFields));
    }

    private void projectSnapshotDiffIfPresent(
            final Map<String, Object> args, final String sessionId, final List<Map<String, Object>> changes) {
        final String snapshotId = firstString(args, "snapshotId");
        if (snapshotId == null) {
            return;
        }
        try {
            final McpAuthoringSnapshotStore.Entry entry = snapshots.get(snapshotId, sessionId);
            final LinkedHashMap<String, Object> beforeFields = new LinkedHashMap<>();
            beforeFields.put("snapshotId", entry.snapshotId());
            beforeFields.put("kind", entry.kind());
            beforeFields.put("objectId", entry.objectId());
            beforeFields.put("rowCount", entry.rows().size());
            final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
            copyKnownFields(args, afterFields);
            final String op = args.get("operation") instanceof String s ? s : "snapshot_write";
            changes.add(changeEntry(entry.kind(), entry.objectId(), op, beforeFields, afterFields));
        } catch (NoSuchElementException ignored) {
            // Snapshot may be produced by an earlier step or absent; fall back to generic structural diff.
        }
    }

    private static void projectGenericWriteChange(
            final String tool, final Map<String, Object> args, final List<Map<String, Object>> changes) {
        final String op = args.get("operation") instanceof String s ? s : "write";
        final String target = firstString(args, TARGET_KEYS.toArray(String[]::new));
        final LinkedHashMap<String, Object> afterFields = new LinkedHashMap<>();
        copyKnownFields(args, afterFields);
        changes.add(changeEntry(tool, target, op, Map.of(), afterFields));
    }

    private static Map<String, Object> changeEntry(
            final String kind,
            final String targetId,
            final String operation,
            final Map<String, Object> before,
            final Map<String, Object> expectedAfter) {
        final LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
        entry.put("kind", kind);
        if (targetId != null && !targetId.isBlank()) {
            entry.put("targetId", targetId);
        }
        entry.put("operation", operation);
        entry.put("before", Map.copyOf(before));
        entry.put("expectedAfter", Map.copyOf(expectedAfter));
        return Collections.unmodifiableMap(entry);
    }

    private static void copyKnownFields(final Map<?, ?> source, final Map<String, Object> destination) {
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                continue;
            }
            if ("expectedState".equals(key) || "operation".equals(key)) {
                continue;
            }
            final Object value = entry.getValue();
            if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                destination.put(key, value);
            } else if (value instanceof List<?> list) {
                destination.put(key + "Count", list.size());
            } else if (value instanceof Map<?, ?> map) {
                destination.put(
                        key + "Fields",
                        map.keySet().stream().map(String::valueOf).toList());
            }
        }
    }

    private static void copyIfPresent(
            final Map<?, ?> source,
            final Map<String, Object> destination,
            final String sourceKey,
            final String targetKey) {
        final Object value = source.get(sourceKey);
        if (value instanceof String || value instanceof Number || value instanceof Boolean) {
            destination.put(targetKey, value);
        }
    }

    private static double numberOr(final Object raw, final double fallback) {
        return raw instanceof Number number ? number.doubleValue() : fallback;
    }

    private static List<String> extractTargets(final Map<String, Object> args) {
        final Set<String> targets = new LinkedHashSet<>();
        for (String key : TARGET_KEYS) {
            if (args.get(key) instanceof String text && !text.isBlank()) {
                targets.add(text);
            }
        }
        if (args.get("operations") instanceof List<?> ops) {
            for (Object rawOp : ops) {
                if (rawOp instanceof Map<?, ?> opMap) {
                    for (String key : TARGET_KEYS) {
                        if (opMap.get(key) instanceof String text && !text.isBlank()) {
                            targets.add(text);
                        }
                    }
                }
            }
        }
        return List.copyOf(targets);
    }

    private static String firstString(final Map<?, ?> map, final String... keys) {
        for (String key : keys) {
            if (map.get(key) instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    private Optional<ModelSnapshot> activeModelSnapshot() {
        try {
            return cubism.activeDocument().flatMap(DocumentSnapshot::model);
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private McpExpectedState.Snapshot capturePostState(
            final McpExpectedState.Snapshot baseState, final Optional<AuthoringTransactionReceipt> receipt) {
        try {
            return McpExpectedState.capture(cubism);
        } catch (RuntimeException unavailable) {
            if (receipt.isPresent()) {
                final HistorySnapshot after = receipt.get().historyAfter();
                return new McpExpectedState.Snapshot(
                        baseState.documentId(), baseState.modelId(), after.generation(), after.revision());
            }
            return baseState;
        }
    }

    private static boolean sameState(final McpExpectedState.Snapshot a, final McpExpectedState.Snapshot b) {
        return a.documentId().equals(b.documentId())
                && a.modelId().equals(b.modelId())
                && a.historyGeneration() == b.historyGeneration()
                && a.historyRevision() == b.historyRevision();
    }

    private static String mapTransactionRejection(final String diagnosticId) {
        return switch (diagnosticId) {
            case "mcp.transaction.tool_unknown" -> "TOOL_UNKNOWN";
            case "mcp.transaction.tool_not_eligible" -> "TOOL_NOT_ELIGIBLE";
            case "mcp.transaction.scope_denied" -> "SCOPE_DENIED";
            case "mcp.transaction.input_schema_mismatch" -> "INPUT_SCHEMA_MISMATCH";
            case "mcp.transaction.invalid_reference" -> "INVALID_REFERENCE";
            case "mcp.transaction.reference_schema_incompatible" -> "REFERENCE_SCHEMA_INCOMPATIBLE";
            case "mcp.transaction.payload_too_deep" -> "PAYLOAD_TOO_DEEP";
            default -> "INVALID_ARGUMENT";
        };
    }

    private static Map<String, Object> errorPayload(final String code, final String message) {
        return immutableMap(entry("ok", false), entry("code", code), entry("message", message));
    }

    private static Map<String, Object> staleSequenceError(
            final String draftId, final McpDraftStore.StaleDraftSequenceException mismatch) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("code", "STALE_DRAFT_SEQUENCE");
        payload.put("message", safeMessage(mismatch));
        if (draftId != null) {
            payload.put("draftId", draftId);
        }
        payload.put("draftSequence", mismatch.actualSequence());
        payload.put("expectedDraftSequence", mismatch.expectedSequence());
        return Collections.unmodifiableMap(payload);
    }

    private static Map<String, Object> dryRunError(
            final String code,
            final String message,
            final McpDraftStore.Draft draft,
            final String outcome,
            final AuthoringTransactionReceipt receipt,
            final String diagnosticId,
            final List<Map<String, Object>> stagedResults,
            final List<Map<String, Object>> readResults) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("code", code);
        payload.put("message", message);
        payload.put("previewMode", PREVIEW_MODE_EVALUATED_DRY_RUN);
        payload.put("outcome", outcome);
        if (draft != null) {
            payload.put("draftId", draft.draftId());
            payload.put("draftSequence", draft.draftSequence());
            payload.put("baseState", draft.baseState().toMap());
        }
        payload.put("stagedSteps", List.copyOf(stagedResults));
        payload.put("readSteps", List.copyOf(readResults));
        if (receipt != null) {
            payload.put("receipt", McpTransactionDomain.receiptPayload(receipt));
        }
        if (diagnosticId != null && !diagnosticId.isBlank()) {
            payload.put("diagnosticId", diagnosticId);
        }
        return Collections.unmodifiableMap(payload);
    }

    private static Map<String, Object> envelopeWithImages(
            final Map<String, Object> output, final List<Map<String, Object>> imageContents) {
        if (imageContents == null || imageContents.isEmpty()) {
            return envelope(output);
        }
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final List<Map<String, Object>> content = new ArrayList<>(1 + imageContents.size());
        content.add(immutableMap(entry("type", "text"), entry("text", Json.stringify(safe))));
        content.addAll(imageContents);
        return immutableMap(
                entry("content", List.copyOf(content)),
                entry("structuredContent", safe),
                entry("isError", !Boolean.TRUE.equals(safe.get("ok"))));
    }

    private static Map<String, Object> publishError(
            final String outcome,
            final String code,
            final String message,
            final McpDraftStore.Draft draft,
            final List<Map<String, Object>> steps,
            final AuthoringTransactionReceipt receipt,
            final String diagnosticId) {
        return publishError(outcome, code, message, draft, steps, receipt, diagnosticId, null);
    }

    private static Map<String, Object> publishError(
            final String outcome,
            final String code,
            final String message,
            final McpDraftStore.Draft draft,
            final List<Map<String, Object>> steps,
            final AuthoringTransactionReceipt receipt,
            final String diagnosticId,
            final Map<String, Object> safetyReport) {
        final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", false);
        payload.put("outcome", outcome);
        payload.put("code", code);
        payload.put("message", message);
        if (draft != null) {
            payload.put("draftId", draft.draftId());
            payload.put("draftSequence", draft.draftSequence());
            payload.put("baseState", draft.baseState().toMap());
        }
        payload.put("steps", List.copyOf(steps));
        if (receipt != null) {
            payload.put("receipt", McpTransactionDomain.receiptPayload(receipt));
        }
        if (diagnosticId != null && !diagnosticId.isBlank()) {
            payload.put("diagnosticId", diagnosticId);
        }
        if (safetyReport != null) {
            payload.put("safetyReport", safetyReport);
        }
        return Collections.unmodifiableMap(payload);
    }

    private static Map<String, Object> stringKeyedMap(final Map<String, Object> source) {
        if (source == null) {
            return Map.of();
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("Argument key must not be null");
            }
            copy.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> admitted = Set.of(allowed);
        for (String key : values.keySet()) {
            if (!admitted.contains(key)) {
                throw new IllegalArgumentException("Unknown argument: " + key);
            }
        }
    }

    private static String requireDraftId(final Object raw) {
        if (!(raw instanceof String text) || text.isBlank() || text.length() > MAX_DRAFT_ID_LENGTH) {
            throw new IllegalArgumentException("draftId must be a non-blank string");
        }
        return text;
    }

    private static String optionalLabel(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("label must be a non-blank string");
        }
        AuthoringTransactionOptions.of(text);
        return text;
    }

    private static Long optionalDraftSequence(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("expectedDraftSequence must be a positive integer");
        }
        final double asDouble = number.doubleValue();
        final long value = number.longValue();
        if (!Double.isFinite(asDouble) || Math.rint(asDouble) != asDouble || value < 1L) {
            throw new IllegalArgumentException("expectedDraftSequence must be a positive integer");
        }
        return value;
    }

    private static String optionalPreviewMode(final Object raw) {
        if (raw == null) {
            return PREVIEW_MODE_STRUCTURAL;
        }
        if (!(raw instanceof String text)
                || (!PREVIEW_MODE_STRUCTURAL.equals(text) && !PREVIEW_MODE_EVALUATED_DRY_RUN.equals(text))) {
            throw new IllegalArgumentException(
                    "mode must be " + PREVIEW_MODE_STRUCTURAL + " or " + PREVIEW_MODE_EVALUATED_DRY_RUN);
        }
        return text;
    }

    private static int utf8Bytes(final Object value) {
        return McpJsonSupport.stringify(Map.of("v", value)).getBytes(StandardCharsets.UTF_8).length;
    }

    // ---- tool definitions & schemas -----------------------------------------

    private static Map<String, Object> createDefinition() {
        return immutableMap(
                entry("name", DRAFT_CREATE),
                entry("title", "Create staged MCP draft"),
                entry(
                        "description",
                        "Creates a session-owned MCP draft pinned to the active document, model, and Undo history "
                                + "revision without mutating Cubism state or locking the editor UI."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "label",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry(
                                                                        "maxLength",
                                                                        AuthoringTransactionOptions.MAX_LABEL_LENGTH))),
                                                entry("expectedState", McpExpectedState.schema()))),
                                entry("additionalProperties", false))),
                entry("outputSchema", createOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> stepInputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "id",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("pattern", McpTransactionDomain.STEP_ID.pattern()))),
                                entry("tool", immutableMap(entry("type", "string"), entry("minLength", 1))),
                                entry("arguments", immutableMap(entry("type", "object"))))),
                entry("required", List.of("id", "tool")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> stageDefinition() {
        final Map<String, Object> step = stepInputSchema();
        return immutableMap(
                entry("name", DRAFT_STAGE),
                entry("title", "Stage steps into MCP draft"),
                entry(
                        "description",
                        "Validates and appends transaction-eligible MCP steps to an open session-owned draft "
                                + "without mutating Cubism state or recording Undo entries. Increments draftSequence by 1."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "steps",
                                                        immutableMap(
                                                                entry("type", "array"),
                                                                entry("minItems", 1),
                                                                entry("maxItems", McpDraftStore.MAX_STEPS_PER_DRAFT),
                                                                entry("items", step))))),
                                entry("required", List.of("draftId", "steps")),
                                entry("additionalProperties", false))),
                entry("outputSchema", stageOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> resetFromBaselineDefinition() {
        final Map<String, Object> step = stepInputSchema();
        return immutableMap(
                entry("name", DRAFT_RESET_FROM_BASELINE),
                entry("title", "Reset staged MCP draft from baseline"),
                entry(
                        "description",
                        "Clears or atomically replaces all staged steps of an open session-owned draft back to "
                                + "its pinned baseState without mutating Cubism state or recording Undo entries. "
                                + "Increments draftSequence by 1."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "steps",
                                                        immutableMap(
                                                                entry("type", "array"),
                                                                entry("minItems", 0),
                                                                entry("maxItems", McpDraftStore.MAX_STEPS_PER_DRAFT),
                                                                entry("items", step))))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", resetOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> previewDefinition() {
        final Map<String, Object> step = stepInputSchema();
        return immutableMap(
                entry("name", DRAFT_PREVIEW),
                entry("title", "Preview staged MCP draft diffs or evaluated dry-run"),
                entry(
                        "description",
                        "Computes non-mutating before/expected-after candidate diff summaries (default "
                                + "STRUCTURAL_NON_MUTATING) or runs an isolated mandatory-rollback EVALUATED_DRY_RUN "
                                + "with optional read-only query, validation, and render steps while preserving live "
                                + "Cubism state and Undo history."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "mode",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry(
                                                                        "enum",
                                                                        List.of(
                                                                                PREVIEW_MODE_STRUCTURAL,
                                                                                PREVIEW_MODE_EVALUATED_DRY_RUN)))),
                                                entry(
                                                        "readSteps",
                                                        immutableMap(
                                                                entry("type", "array"),
                                                                entry("minItems", 0),
                                                                entry("maxItems", McpDraftStore.MAX_STEPS_PER_DRAFT),
                                                                entry("items", step))),
                                                entry("geometrySafety", McpPreCommitGeometryGate.policyInputSchema()))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", previewOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> publishDefinition() {
        return immutableMap(
                entry("name", DRAFT_PUBLISH),
                entry("title", "Publish staged MCP draft atomically"),
                entry(
                        "description",
                        "Verifies the draft's pinned expectedState and executes all staged steps inside one "
                                + "synchronous AuthoringTransactionService group, recording one named Undo entry or "
                                + "rolling back completely on error."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(
                                                entry(
                                                        "draftId",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry("maxLength", MAX_DRAFT_ID_LENGTH))),
                                                entry(
                                                        "expectedDraftSequence",
                                                        immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                                entry(
                                                        "label",
                                                        immutableMap(
                                                                entry("type", "string"),
                                                                entry("minLength", 1),
                                                                entry(
                                                                        "maxLength",
                                                                        AuthoringTransactionOptions.MAX_LABEL_LENGTH))),
                                                entry("geometrySafety", McpPreCommitGeometryGate.policyInputSchema()))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", publishOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> cancelDefinition() {
        return immutableMap(
                entry("name", DRAFT_CANCEL),
                entry("title", "Cancel staged MCP draft"),
                entry(
                        "description",
                        "Discards an open session-owned draft immediately with zero Cubism UI mutations and "
                                + "zero Undo entries."),
                entry(
                        "inputSchema",
                        immutableMap(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        immutableMap(entry(
                                                "draftId",
                                                immutableMap(
                                                        entry("type", "string"),
                                                        entry("minLength", 1),
                                                        entry("maxLength", MAX_DRAFT_ID_LENGTH))))),
                                entry("required", List.of("draftId")),
                                entry("additionalProperties", false))),
                entry("outputSchema", cancelOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> createOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("baseState", McpExpectedState.schema()),
                                entry("label", immutableMap(entry("type", "string"))),
                                entry("stepCount", immutableMap(entry("type", "integer"))),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> stageOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("stagedSteps", immutableMap(entry("type", "integer"))),
                                entry("totalSteps", immutableMap(entry("type", "integer"))),
                                entry(
                                        "stepIds",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("encodedBytes", immutableMap(entry("type", "integer"))),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> resetOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("reset", immutableMap(entry("type", "boolean"))),
                                entry("totalSteps", immutableMap(entry("type", "integer"))),
                                entry(
                                        "stepIds",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("encodedBytes", immutableMap(entry("type", "integer"))),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> previewOutputSchema() {
        final Map<String, Object> change = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("kind", immutableMap(entry("type", "string"))),
                                entry("targetId", immutableMap(entry("type", "string"))),
                                entry("operation", immutableMap(entry("type", "string"))),
                                entry("before", immutableMap(entry("type", "object"))),
                                entry("expectedAfter", immutableMap(entry("type", "object"))))),
                entry("required", List.of("kind", "operation", "before", "expectedAfter")),
                entry("additionalProperties", false));
        final Map<String, Object> step = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("id", immutableMap(entry("type", "string"))),
                                entry("tool", immutableMap(entry("type", "string"))),
                                entry("effect", immutableMap(entry("type", "string"))),
                                entry("mutatesState", immutableMap(entry("type", "boolean"))),
                                entry("operation", immutableMap(entry("type", "string"))),
                                entry(
                                        "targets",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("changes", immutableMap(entry("type", "array"), entry("items", change))))),
                entry("required", List.of("id", "tool", "effect", "mutatesState", "targets", "changes")),
                entry("additionalProperties", false));
        final Map<String, Object> executedStep = McpTransactionDomain.executedStepOutputSchema();
        final Map<String, Object> receipt = McpTransactionDomain.receiptOutputSchema();
        final Map<String, Object> summary = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("totalSteps", immutableMap(entry("type", "integer"))),
                                entry("readSteps", immutableMap(entry("type", "integer"))),
                                entry("writeSteps", immutableMap(entry("type", "integer"))),
                                entry(
                                        "affectedTools",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry(
                                        "affectedTargets",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", immutableMap(entry("type", "string"))))),
                                entry("estimatedUndoEntries", immutableMap(entry("type", "integer"))),
                                entry("previewMode", immutableMap(entry("type", "string"))))),
                entry(
                        "required",
                        List.of(
                                "totalSteps",
                                "readSteps",
                                "writeSteps",
                                "affectedTools",
                                "affectedTargets",
                                "estimatedUndoEntries",
                                "previewMode")),
                entry("additionalProperties", false));
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("baseState", McpExpectedState.schema()),
                                entry("currentState", McpExpectedState.schema()),
                                entry("stale", immutableMap(entry("type", "boolean"))),
                                entry("staleReason", immutableMap(entry("type", "string"))),
                                entry("previewMode", immutableMap(entry("type", "string"))),
                                entry("outcome", immutableMap(entry("type", "string"))),
                                entry("rolledBack", immutableMap(entry("type", "boolean"))),
                                entry("summary", summary),
                                entry("steps", immutableMap(entry("type", "array"), entry("items", step))),
                                entry(
                                        "stagedSteps",
                                        immutableMap(entry("type", "array"), entry("items", executedStep))),
                                entry("readSteps", immutableMap(entry("type", "array"), entry("items", executedStep))),
                                entry("receipt", receipt),
                                entry("safetyReport", McpPreCommitGeometryGate.safetyReportSchema()),
                                entry("diagnosticId", immutableMap(entry("type", "string"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> publishOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("outcome", immutableMap(entry("type", "string"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("expectedDraftSequence", immutableMap(entry("type", "integer"))),
                                entry("baseState", McpExpectedState.schema()),
                                entry("postState", McpExpectedState.schema()),
                                entry(
                                        "steps",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("items", McpTransactionDomain.executedStepOutputSchema()))),
                                entry("receipt", McpTransactionDomain.receiptOutputSchema()),
                                entry("safetyReport", McpPreCommitGeometryGate.safetyReportSchema()),
                                entry("diagnosticId", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok", "outcome", "steps")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> cancelOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry("draftId", immutableMap(entry("type", "string"))),
                                entry("draftSequence", immutableMap(entry("type", "integer"))),
                                entry("cancelled", immutableMap(entry("type", "boolean"))),
                                entry("discardedSteps", immutableMap(entry("type", "integer"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok")),
                entry("additionalProperties", false));
    }

    private record ProjectedParameter(
            String id, String name, double value, double defaultValue, double minValue, double maxValue) {
        private static ProjectedParameter from(final ParameterSnapshot snapshot) {
            return new ProjectedParameter(
                    snapshot.id(),
                    snapshot.name(),
                    snapshot.value(),
                    snapshot.defaultValue(),
                    snapshot.minValue(),
                    snapshot.maxValue());
        }
    }

    private record ProjectedObject(String id, String name) {}
}

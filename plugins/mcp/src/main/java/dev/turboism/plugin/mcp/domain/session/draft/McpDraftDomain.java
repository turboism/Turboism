package dev.turboism.plugin.mcp.domain.session.draft;

import static dev.turboism.plugin.mcp.domain.session.draft.McpDraftProjectionSupport.*;
import static dev.turboism.plugin.mcp.domain.session.draft.McpDraftSchemas.*;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.envelope;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.support.McpExpectedState;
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

    static final int MAX_DRAFT_ID_LENGTH = 128;
    static final List<String> TARGET_KEYS = List.of(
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
                        projectStepChanges(snapshots, step, sessionId, projectedParameters, projectedObjects);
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
                return McpDraftGeometrySupport.runDryRunStepsWithGeometryGate(
                        cubism, tools, combinedPlans, executed, imageContents, geometryGate, policy, safetyReportRef);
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
                    return McpDraftGeometrySupport.runPublishStepsWithGeometryGate(
                            cubism,
                            tools,
                            draft.steps(),
                            executed,
                            geometryGate,
                            policy,
                            safetyReportRef,
                            geometryRejectedRef);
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
                return envelope(McpDraftGeometrySupport.publishError(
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
                    output.put(
                            "safetyReport",
                            McpDraftGeometrySupport.safetyReportForSuccess(safetyReportRef.get(), policy));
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
}

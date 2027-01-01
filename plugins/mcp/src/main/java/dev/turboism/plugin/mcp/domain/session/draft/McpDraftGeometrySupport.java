package dev.turboism.plugin.mcp.domain.session.draft;

import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;
import static java.util.Map.entry;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.common.McpTransactionGeometryGateSupport;
import dev.turboism.plugin.mcp.geometry.pose.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Package-private pre-commit geometry gate and error payload helpers for {@link McpDraftDomain}.
 */
public final class McpDraftGeometrySupport {

    private McpDraftGeometrySupport() {}

    static List<Map<String, Object>> runDryRunStepsWithGeometryGate(
            final CubismFacade cubism,
            final McpTransactionDomain.ToolSource tools,
            final List<McpTransactionDomain.StepPlan> combinedPlans,
            final List<Map<String, Object>> executed,
            final List<Map<String, Object>> imageContents,
            final McpPreCommitGeometryGate geometryGate,
            final McpPreCommitGeometryGate.Policy policy,
            final AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef)
            throws Exception {
        final McpPreCommitGeometryGate.Scope preScope = McpTransactionGeometryGateSupport.fromStepPlans(combinedPlans);
        final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> baseline =
                McpTransactionGeometryGateSupport.captureBaseline(cubism, preScope);
        final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations =
                baseline.isPresent() ? new ArrayList<>(combinedPlans.size()) : null;
        final List<Map<String, Object>> stepResults = McpTransactionDomain.runDryRunSteps(
                tools, combinedPlans, executed, imageContents, recordedInvocations, baseline.isPresent());
        if (baseline.isPresent()) {
            final McpPreCommitGeometryGate.Scope scope =
                    McpGeometryScopeResolver.fromStepInvocations(recordedInvocations);
            safetyReportRef.set(McpTransactionGeometryGateSupport.evaluateCandidate(
                    geometryGate, cubism, baseline.get(), preScope, scope, policy));
        }
        return stepResults;
    }

    static List<Map<String, Object>> runPublishStepsWithGeometryGate(
            final CubismFacade cubism,
            final McpTransactionDomain.ToolSource tools,
            final List<McpTransactionDomain.StepPlan> steps,
            final List<Map<String, Object>> executed,
            final McpPreCommitGeometryGate geometryGate,
            final McpPreCommitGeometryGate.Policy policy,
            final AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef,
            final AtomicReference<McpPreCommitGeometryGate.GeometrySafetyRejectedException> geometryRejectedRef)
            throws Exception {
        final McpPreCommitGeometryGate.Scope preScope = McpTransactionGeometryGateSupport.fromStepPlans(steps);
        final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> baseline =
                McpTransactionGeometryGateSupport.captureBaseline(cubism, preScope);
        final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations =
                baseline.isPresent() ? new ArrayList<>(steps.size()) : null;
        final List<Map<String, Object>> stepResults =
                McpTransactionDomain.runSteps(tools, steps, executed, recordedInvocations, baseline.isPresent());
        if (baseline.isPresent()) {
            final McpPreCommitGeometryGate.Scope scope =
                    McpGeometryScopeResolver.fromStepInvocations(recordedInvocations);
            final McpPreCommitGeometryGate.SafetyReport report = McpTransactionGeometryGateSupport.evaluateCandidate(
                    geometryGate, cubism, baseline.get(), preScope, scope, policy);
            safetyReportRef.set(report);
            try {
                McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
            } catch (McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected) {
                geometryRejectedRef.set(rejected);
                throw rejected;
            }
        }
        return stepResults;
    }

    static Map<String, Object> safetyReportForSuccess(
            final McpPreCommitGeometryGate.SafetyReport report, final McpPreCommitGeometryGate.Policy policy) {
        return policy == McpPreCommitGeometryGate.Policy.WARN_ONLY && !report.safe()
                ? report.toMap()
                : report.toSummaryMap();
    }

    static Map<String, Object> dryRunError(
            final String previewMode,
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
        payload.put("previewMode", previewMode);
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

    static Map<String, Object> publishError(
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

    static Map<String, Object> publishOutputSchema() {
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

    static Map<String, Object> cancelOutputSchema() {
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
}

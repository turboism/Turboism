package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.geometry.pose.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.sdk.cubism.CubismFacade;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Pre-commit geometry gate scope pre-analysis and candidate evaluation helpers shared by
 * {@link McpTransactionDomain} and draft execution paths.
 */
public final class McpTransactionGeometryGateSupport {

    private McpTransactionGeometryGateSupport() {}

    /**
     * Statically pre-analyzes parsed transaction or draft step plans to determine whether a closed
     * incremental geometry scope can be used for scoped snapshot capture.
     *
     * @param plans parsed transaction or draft step plans
     * @return closed static scope, or {@link McpPreCommitGeometryGate.Scope#empty()} for full-model fallback
     */
    public static McpPreCommitGeometryGate.Scope fromStepPlans(final List<McpTransactionDomain.StepPlan> plans) {
        if (plans == null || plans.isEmpty()) {
            return McpPreCommitGeometryGate.Scope.empty();
        }
        final List<McpGeometryScopeResolver.StepInvocation> planned = new ArrayList<>(plans.size());
        for (McpTransactionDomain.StepPlan plan : plans) {
            if (plan == null || plan.descriptor() == null) {
                continue;
            }
            planned.add(new McpGeometryScopeResolver.StepInvocation(
                    plan.tool(), plan.descriptor().effect(), plan.arguments()));
        }
        return McpGeometryScopeResolver.fromPlannedSteps(planned);
    }

    /**
     * Captures a pre-mutation geometry baseline using {@code preScope} when it is closed, or a
     * full-model baseline otherwise.
     *
     * @param cubism Cubism facade
     * @param preScope statically pre-analyzed scope
     * @return optional baseline snapshot
     */
    public static Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> captureBaseline(
            final CubismFacade cubism, final McpPreCommitGeometryGate.Scope preScope) {
        final boolean scopedCapture = preScope != null && preScope.hasExplicitTargets() && !preScope.fullScan();
        return McpPreCommitGeometryGate.captureBaseline(cubism, scopedCapture ? preScope : null);
    }

    /**
     * Evaluates the post-mutation candidate model against {@code baseline}, preserving full-model
     * diffing whenever the baseline fell back to a full-model snapshot.
     *
     * @param geometryGate pre-commit geometry gate
     * @param cubism Cubism facade holding the mutated model
     * @param baseline pre-mutation baseline snapshot
     * @param preScope statically pre-analyzed scope used during baseline capture
     * @param scope post-execution resolved step scope
     * @param policy enforcement policy
     * @return evaluated safety report
     */
    public static McpPreCommitGeometryGate.SafetyReport evaluateCandidate(
            final McpPreCommitGeometryGate geometryGate,
            final CubismFacade cubism,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpPreCommitGeometryGate.Scope preScope,
            final McpPreCommitGeometryGate.Scope scope,
            final McpPreCommitGeometryGate.Policy policy) {
        final boolean scopedCapture = preScope != null && preScope.hasExplicitTargets() && !preScope.fullScan();
        if (scopedCapture) {
            return geometryGate.evaluate(baseline, cubism, scope, policy);
        }
        final Optional<McpSoftwarePoseEvaluator.ModelPoseSnapshot> candidate =
                McpPreCommitGeometryGate.captureBaseline(cubism);
        if (candidate.isEmpty()) {
            return McpPreCommitGeometryGate.emptyReport(policy);
        }
        return geometryGate.evaluate(baseline, candidate.get(), scope, policy);
    }

    /**
     * Resolves the post-execution scope from recorded invocations, evaluates the candidate model,
     * records the safety report, and enforces the policy if required.
     *
     * @param geometryGate pre-commit geometry gate
     * @param cubism Cubism facade holding the mutated model
     * @param baseline pre-mutation baseline snapshot
     * @param preScope statically pre-analyzed scope used during baseline capture
     * @param recordedInvocations step invocations recorded during execution
     * @param policy enforcement policy
     * @param safetyReportRef output holder for the evaluated safety report
     * @param geometryRejectedRef output holder for any rejection exception
     */
    public static void evaluateAndEnforce(
            final McpPreCommitGeometryGate geometryGate,
            final CubismFacade cubism,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpPreCommitGeometryGate.Scope preScope,
            final List<McpGeometryScopeResolver.StepInvocation> recordedInvocations,
            final McpPreCommitGeometryGate.Policy policy,
            final java.util.concurrent.atomic.AtomicReference<McpPreCommitGeometryGate.SafetyReport> safetyReportRef,
            final java.util.concurrent.atomic.AtomicReference<McpPreCommitGeometryGate.GeometrySafetyRejectedException>
                    geometryRejectedRef) {
        final McpPreCommitGeometryGate.Scope scope = McpGeometryScopeResolver.fromStepInvocations(recordedInvocations);
        final McpPreCommitGeometryGate.SafetyReport report =
                evaluateCandidate(geometryGate, cubism, baseline, preScope, scope, policy);
        safetyReportRef.set(report);
        try {
            McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
        } catch (McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected) {
            geometryRejectedRef.set(rejected);
            throw rejected;
        }
    }
}

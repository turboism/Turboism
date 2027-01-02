package dev.turboism.bootstrap.contributor.mesh;

import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.policy.ReportedHookContributor;
import dev.turboism.runtime.log.RuntimeDiagnostics;

/**
 * Declarative contributor for the verified mesh interpolation optimization.
 * The transformer must observe the host's interpolation classes before they
 * load, so it installs in {@link Phase#PREMAIN} and closes on the
 * process-exit path. The installer also carries the model-serialization
 * feature flag, so admission passes when either feature is enabled.
 */
public final class MeshInterpolationHookContributor implements ReportedHookContributor {

    /** Constant {@code INTERPOLATION_POLICY_ID}. */
    public static final String INTERPOLATION_POLICY_ID = NativeOptimizationPolicy.MESH_INTERPOLATION_POLICY_ID;
    /** Constant {@code SERIALIZATION_POLICY_ID}. */
    public static final String SERIALIZATION_POLICY_ID = NativeOptimizationPolicy.MODEL_SERIALIZATION_POLICY_ID;

    @Override
    public String id() {
        return "TURBOISM_MESH_INTERPOLATION";
    }

    @Override
    public String policyId() {
        return INTERPOLATION_POLICY_ID;
    }

    @Override
    public Phase phase() {
        return Phase.PREMAIN;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public boolean closesOnProcessExit() {
        return true;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        final dev.turboism.config.RuntimeStartupConfig policy = environment.startupPolicy();
        if (policy == null) {
            dev.turboism.config.NativeOptimizationDiagnostics.installed(id(), "not-installed", "policy-missing");
            return false;
        }
        final boolean requested = NativeOptimizationPolicy.meshInterpolationEnabled(environment);
        final boolean interpolation = NativeOptimizationPolicy.meshInterpolationAdmitted(policy, requested);
        final boolean serialization = NativeOptimizationPolicy.modelSerializationAdmitted(
                policy, NativeOptimizationPolicy.modelSerializationRequested());
        final boolean admitted = interpolation || serialization;
        if (!interpolation) {
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    id(), "not-installed", requested ? "policy-disabled" : "preference-disabled");
        }
        return admitted;
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final dev.turboism.config.RuntimeStartupConfig policy = environment.startupPolicy();
        final boolean requested = NativeOptimizationPolicy.meshInterpolationEnabled(environment);
        final boolean interpolation = NativeOptimizationPolicy.meshInterpolationAdmitted(policy, requested);
        final boolean serialization = NativeOptimizationPolicy.modelSerializationAdmitted(
                policy, NativeOptimizationPolicy.modelSerializationRequested());

        if (interpolation) {
            dev.turboism.config.NativeOptimizationDiagnostics.installed(id(), "pending", "waiting-class-load");
        } else {
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    id(), "not-installed", requested ? "policy-disabled" : "preference-disabled");
        }

        final java.util.function.Consumer<String> diagnosticCallback = code -> {
            RuntimeDiagnostics.debug("mesh-interpolation", code);
            if (interpolation) {
                if (code.startsWith("MESH_INTERPOLATION_PATCHED_")) {
                    dev.turboism.config.NativeOptimizationDiagnostics.installed(
                            id(), "installed", code.substring("MESH_INTERPOLATION_".length()));
                } else if (code.startsWith("MESH_INTERPOLATION_DECLINED_")) {
                    dev.turboism.config.NativeOptimizationDiagnostics.installed(
                            id(), "not-installed", code.substring("MESH_INTERPOLATION_".length()));
                }
            }
        };

        try {
            final var handle =
                    dev.turboism.adapter.cubism.optimization.interpolation.VerifiedMeshInterpolationInstaller.install(
                            environment.instrumentation(), diagnosticCallback, interpolation, serialization);
            if (handle != null) {
                return () -> {
                    try {
                        handle.close();
                    } finally {
                        dev.turboism.config.NativeOptimizationDiagnostics.installed(id(), "not-installed", "closed");
                    }
                };
            } else {
                dev.turboism.config.NativeOptimizationDiagnostics.installed(
                        id(), "not-installed", requested ? "declined" : "preference-disabled");
                return () -> {};
            }
        } catch (final RuntimeException | LinkageError failure) {
            RuntimeDiagnostics.error("mesh-interpolation", "Interpolation optimization admission declined", failure);
            dev.turboism.config.NativeOptimizationDiagnostics.installed(id(), "not-installed", "failed");
            return () -> {};
        }
    }
}

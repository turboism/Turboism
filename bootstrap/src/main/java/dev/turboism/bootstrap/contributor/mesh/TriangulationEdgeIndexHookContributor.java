package dev.turboism.bootstrap.contributor.mesh;

import dev.turboism.adapter.cubism.optimization.triangulation.VerifiedTriangulationEdgeIndexInstaller;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.ReportedHookContributor;
import dev.turboism.config.TriangulationEdgeIndexPreference;
import dev.turboism.runtime.log.RuntimeDiagnostics;

/**
 * Declarative contributor for the verified triangulation edge-index weave. The
 * transformer must observe the host's {@code TriangleList} before it loads, so
 * it installs in {@link Phase#PREMAIN} and closes on the process-exit path.
 */
public final class TriangulationEdgeIndexHookContributor implements ReportedHookContributor {

    /** Startup policy identifier governing the triangulation edge-index hook. */
    public static final String HOOK_POLICY_ID = "cubism.mesh.triangulation-edge-index";

    @Override
    public String id() {
        return "TURBOISM_TRIANGULATION_EDGE_INDEX";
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

    /**
     * Evaluates whether the triangulation edge-index hook is enabled by startup policy and persisted preference.
     *
     * @param policy loaded startup policy, or {@code null}
     * @param turboismHome Turboism home directory
     * @return {@code true} when both policy and preference enable the hook
     */
    public static boolean enabled(
            final dev.turboism.config.RuntimeStartupConfig policy, final java.nio.file.Path turboismHome) {
        return policy != null
                && policy.hookEnabled(HOOK_POLICY_ID)
                && TriangulationEdgeIndexPreference.read(turboismHome);
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        final boolean requested = environment
                .plan()
                .choice(dev.turboism.config.optimization.OptimizationCatalog.TRIANGULATION_EDGE_INDEX)
                .enabled();
        final boolean admitted = environment.startupPolicy() != null
                && environment.startupPolicy().hookEnabled(HOOK_POLICY_ID)
                && requested;
        if (!admitted)
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    id(), "not-installed", requested ? "policy-disabled" : "preference-disabled");
        return admitted;
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        try {
            final VerifiedTriangulationEdgeIndexInstaller.Installation installation =
                    VerifiedTriangulationEdgeIndexInstaller.install(environment.instrumentation(), code -> {
                        if (code.startsWith("TRIANGULATION_MEMBERSHIP_PATCHED ")
                                || code.startsWith("TRIANGULATION_FRESH_EDGE_PATCHED ")
                                || code.startsWith("TRIANGULATION_LAZY_EDGE_")
                                || code.startsWith("TRIANGULATION_NATIVE_MESH_")) {
                            RuntimeDiagnostics.info("triangulation-edge-index", code);
                        } else {
                            RuntimeDiagnostics.debug("triangulation-edge-index", code);
                        }
                    });
            RuntimeDiagnostics.debug("bootstrap", "Triangulation edge index status=" + installation.status());
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    id(),
                    "INSTALLED".equals(installation.status().name()) ? "installed" : "not-installed",
                    installation.status().name());
            return () -> {
                try {
                    installation.close();
                } finally {
                    dev.turboism.config.NativeOptimizationDiagnostics.installed(id(), "not-installed", "closed");
                }
            };
        } catch (final Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            dev.turboism.config.NativeOptimizationDiagnostics.installed(
                    id(), "failed", failure.getClass().getSimpleName());
            RuntimeDiagnostics.error("triangulation-edge-index", "Triangulation edge index disabled safely", failure);
            return () -> {};
        }
    }
}

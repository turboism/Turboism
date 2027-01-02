package dev.turboism.bootstrap.contributor.probe;

import dev.turboism.bootstrap.installer.probe.VerifiedPerformanceProbeInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.WeaveDeferral;

/** Declarative contributor for the validation performance probe. */
public final class PerformanceProbeHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_PERFORMANCE_PROBE";
    }

    @Override
    public Phase phase() {
        return Phase.RUNTIME_STARTED;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public boolean defersWeave() {
        return true;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted() && environment.options().performanceProbeInstall();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final var options = environment.options();
        final VerifiedPerformanceProbeInstaller installer = new VerifiedPerformanceProbeInstaller(
                environment.instrumentation(),
                host.artifact(),
                host.classLoader(),
                options.home().resolve("lib/performance-probe-carrier.jar"),
                options.performanceProbeScenario(),
                environment.admittedRuntimeGeneration(),
                environment.loadedClasses(),
                environment.startupTimeline().orElse(null));
        installer.install(
                options.performanceProbeCapture(),
                options.performanceProbeScenario(),
                java.time.Duration.ofSeconds(options.performanceProbeDelaySeconds()),
                java.time.Duration.ofSeconds(options.performanceProbeDurationSeconds()),
                options.performanceProbeOutput(),
                options.performanceProbeRunId(),
                options.performanceProbeRollbackOutput());
        WeaveDeferral.afterWeave(() -> environment
                .runtime()
                .ifPresent(runtime -> runtime.info(
                        "bootstrap",
                        "Turboism validation performance probe installed; capture="
                                + options.performanceProbeCapture())));
        return installer;
    }
}

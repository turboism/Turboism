package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTarget;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTransformer;

/**
 * Contributor for the input-path elision transform, in two modes. Validation
 * mode: {@code -Dturboism.validation.inputPathElision=true}, a per-leg
 * diagnostic whose gate is driven by the workload; the hook policy is not
 * consulted. Production mode:
 * {@code -Dturboism.optimization.inputPathElision=true} (default off), armed
 * unconditionally, gated by the persisted preference and the startup hook
 * policy ({@code cubism.render.input-path-elision}). When both flags are set
 * the validation mode wins — the harness owns the gate — and the mode is
 * logged. The {@code elision=ACTIVE} log marker, not
 * {@code installation=COMPLETE} alone, is the driver's evidence that the
 * reviewed {@code CWidget} methods were actually rewritten; the close marker
 * reports the per-site counters for reconciliation with the workload-side
 * {@code leg.N.inputPath.*} report keys.
 */
final class InputPathElisionHookContributor extends NativeOptimizationHookContributor {

    InputPathElisionHookContributor() {
        super("TURBOISM_INPUT_PATH", VerifiedInputPathElisionInstaller.HOOK_ID);
    }

    @Override
    AutoCloseable installAdmitted(final HookEnvironment environment) throws Exception {
        final boolean validation = Boolean.getBoolean(InputPathElisionTransformer.ENABLE_PROPERTY);
        final boolean production = NativeOptimizationPolicy.inputPathElisionEnabled(environment);
        if (!validation && !production) {
            debug(environment, id() + " installation=NOT_ADMITTED");
            return refused("preference-disabled");
        }
        // The launch startup policy snapshot, never a re-read of config.json: a hook that re-read the
        // home directory could admit differently from the agent that gated it.
        final InstallContext context = InstallContext.of(environment);
        if (production && !validation && !VerifiedInputPathElisionInstaller.admitted(context)) {
            debug(environment, id() + " installation=NOT_ADMITTED");
            return refused(VerifiedInstall.ADMISSION_REFUSED);
        }
        final VerifiedInputPathElisionInstaller installer = new VerifiedInputPathElisionInstaller(context);
        installer.install(production && !validation);
        WeaveDeferral.afterWeave(() -> log(
                environment,
                id() + " elision=ACTIVE sites=" + installer.sites()
                        + " mode=" + (validation ? "validation" : "production")
                        + " targets=" + InputPathElisionTarget.OWNER + '.'
                        + InputPathElisionTarget.FOCUS_METHOD
                        + InputPathElisionTarget.FOCUS_DESCRIPTOR
                        + '+' + InputPathElisionTarget.CURSOR_METHOD
                        + InputPathElisionTarget.CURSOR_DESCRIPTOR));
        return installer;
    }
}

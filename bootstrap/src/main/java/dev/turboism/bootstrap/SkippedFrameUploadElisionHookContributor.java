package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTarget;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.mapping.verification.HostArtifactDigest;

/**
 * Contributor for the skipped-frame upload elision path, in two modes.
 * Validation mode: {@code -Dturboism.validation.skippedFrameUploadElision=true},
 * a per-leg diagnostic whose gate and compare mode are driven by the workload;
 * the hook policy is not consulted. Production mode:
 * {@code -Dturboism.optimization.uploadElision=true} (default on; disable with {@code =false}), content
 * compare armed unconditionally, gated by the persisted preference, the
 * startup hook policy ({@code cubism.render.upload-elision}) and the two
 * declared relations of its catalogue row: the model-update-skip dependency and
 * the uniform-location-cache conflict. When both flags are set the validation mode
 * wins — the harness owns the gate — and the mode is logged. The
 * {@code elision=ACTIVE} log marker, not {@code installation=COMPLETE} alone,
 * is the driver's evidence that the two reviewed mesh wrappers were actually
 * rewritten; the close marker reports the counters for reconciliation with
 * the workload-side {@code leg.N.uploadElision.*} report keys.
 */
final class SkippedFrameUploadElisionHookContributor extends NativeOptimizationHookContributor {

    SkippedFrameUploadElisionHookContributor() {
        super("TURBOISM_UPLOAD_ELISION", VerifiedSkippedFrameUploadElisionInstaller.HOOK_ID);
    }

    @Override
    AutoCloseable installAdmitted(final HookEnvironment environment) throws Exception {
        final boolean validation = Boolean.getBoolean(SkippedFrameUploadElisionTransformer.ENABLE_PROPERTY);
        final boolean production = NativeOptimizationPolicy.uploadElisionEnabled(environment);
        if (!validation && !production) {
            debug(environment, id() + " installation=NOT_ADMITTED");
            return refused("preference-disabled");
        }
        if (production && !validation) {
            // The two cross-entry constraints - the unchanged-frame skip this
            // weave needs and the uniform-location cache it cannot compose with
            // - are declared by the catalogue and decided by the launch plan.
            final var relation = environment.plan().relationRefusal(OptimizationCatalog.UPLOAD_ELISION);
            if (relation.isPresent()) {
                debug(
                        environment,
                        id() + " installation=NOT_ADMITTED reason="
                                + relation.get().reasonCode());
                return refused(relation.get().reasonCode());
            }
        }
        final var host = environment.host().orElseThrow();
        // The launch startup policy snapshot, never a re-read of config.json: a hook that re-read the
        // home directory could admit differently from the agent that gated it.
        if (production
                && !validation
                && !VerifiedSkippedFrameUploadElisionInstaller.admitted(
                        HostArtifactDigest.cached(host.artifact()),
                        environment.plan().policy(),
                        true,
                        Runtime.version().feature())) {
            debug(environment, id() + " installation=NOT_ADMITTED");
            return refused(VerifiedInstall.ADMISSION_REFUSED);
        }
        final VerifiedSkippedFrameUploadElisionInstaller installer = new VerifiedSkippedFrameUploadElisionInstaller(
                InstallContext.of(environment), production && !validation);
        installer.install();
        WeaveDeferral.afterWeave(() -> log(
                environment,
                id() + " elision=ACTIVE sites=" + installer.sites()
                        + " mode=" + (validation ? "validation" : "production")
                        + " targets=" + SkippedFrameUploadElisionTarget.FLOAT_OWNER + "{,c}."
                        + SkippedFrameUploadElisionTarget.METHOD
                        + SkippedFrameUploadElisionTarget.DESCRIPTOR));
        return installer;
    }
}

package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintTarget;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintTransformer;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified Parameter Palette incremental row sync and repaint elision weave.
 */
final class VerifiedParameterRowRepaintInstaller implements VerifiedHookInstaller {

    static final String HOOK_ID = "cubism.ui.parameter-row-repaint";

    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    static final int EXPECTED_MATCHES = 4;

    static final int EXPECTED_OWNERS = 4;

    private static final String FEATURE_NAME = "parameter row repaint";
    private static final String SITES_PREFIX = "sites=";
    private static final String REFUSED_MESSAGE = "parameter row repaint refused: host-not-supported-or-hook-disabled";

    static final WeaveSpec<ParameterRowRepaintTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedParameterRowRepaintInstaller::resolve,
            new WeavePlan<>(
                    VerifiedParameterRowRepaintInstaller::targets, VerifiedParameterRowRepaintInstaller::sitesProven),
            (target, launch) -> {
                final ParameterRowRepaintBridge bridge = new ParameterRowRepaintBridge(launch.hostLoader(), target);
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private VerifiedInstall<ParameterRowRepaintTarget> hook;

    VerifiedParameterRowRepaintInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Digest-only admission: the exact reviewed artifact or nothing.
     *
     * <p>The launch gate {@link #admitted(InstallContext)} additionally reaches the reviewed
     * generation the compatibility binding declared, so this overload stays the narrower truth table
     * of a session that bound no generation.</p>
     */
    static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm)
            throws IOException {
        return VerifiedInstall.admits(ADMISSION, config, requested, jvm)
                && ParameterRowRepaintTarget.of(HostArtifactDigest.cached(artifact))
                        .isPresent();
    }

    private static Optional<ParameterRowRepaintTarget> resolve(final InstallContext context) throws Exception {
        return context.hostProfile(ParameterRowRepaintTarget::of, ParameterRowRepaintTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final ParameterRowRepaintTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> controllerOwner = source.load(target.controllerOwner());
        for (final ParameterRowRepaintTarget.MethodDep dep : target.methodDependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        for (final ParameterRowRepaintTarget.FieldDep dep : target.fieldDependencies()) {
            HostMemberVerifier.requireField(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final List<String> owners = target.rewrittenOwners();
        final List<Class<?>> loadedOwners = new java.util.ArrayList<>(owners.size());
        for (final String owner : owners) {
            loadedOwners.add(target.controllerOwner().equals(owner) ? controllerOwner : source.load(owner));
        }
        final ParameterRowRepaintTransformer transformer = new ParameterRowRepaintTransformer(
                source.loader(), source.artifact(), source.referenceBytes(controllerOwner), target);
        final List<WeaveTarget> weaveTargets = new java.util.ArrayList<>(owners.size());
        for (int i = 0; i < owners.size(); i++) {
            final String owner = owners.get(i);
            weaveTargets.add(WeaveTarget.single(
                    loadedOwners.get(i), transformer, 1, () -> transformer.matchesFor(owner), transformer::failure));
        }
        return weaveTargets;
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final ParameterRowRepaintTransformer transformer =
                targets.get(0).transformer(ParameterRowRepaintTransformer.class);
        final int sites = transformer.sites();
        final int expected = transformer.expectedTotalSites();
        return sites == expected ? null : SITES_PREFIX + sites + "/" + expected;
    }

    /**
     * Admission for one launch, including the reviewed generation the compatibility binding declared.
     *
     * <p>The generation branch reaches the same resolution {@link #resolve} performs, so a
     * compatibility-bound host is admitted exactly when this installer could bind its contract. The
     * shared gate runs first, so a refused launch never opens the artifact.</p>
     *
     * @param context the launch facts for this attempt
     * @return whether the installer's reviewed contract admits the host
     */
    static boolean admitted(final InstallContext context) {
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature())) {
            return false;
        }
        try {
            return resolve(context).isPresent();
        } catch (final Exception unreadable) {
            return false;
        }
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context);
    }

    @Override
    public synchronized void install() throws Exception {
        if (hook != null) {
            return;
        }
        if (!(VerifiedInstall.install(SPEC, context)
                instanceof VerifiedInstall.Attempt.Installed<ParameterRowRepaintTarget> installed)) {
            throw new IllegalStateException(REFUSED_MESSAGE);
        }
        hook = installed.hook();
    }

    @Override
    public synchronized void close() {
        if (hook != null) {
            hook.close();
        }
    }

    boolean restored() {
        return hook != null && hook.restored();
    }
}

package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheBridge;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheTarget;
import dev.turboism.adapter.cubism.optimization.scenehandler.SceneHandlerCacheTransformer;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.HostArtifactDigest;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified scene mouse-handler traversal cache and selective invalidator.
 */
final class VerifiedSceneHandlerCacheInstaller implements VerifiedHookInstaller {

    static final String HOOK_ID = "cubism.input.scene-handler-cache";

    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    static final int EXPECTED_MATCHES = 3;

    static final int EXPECTED_OWNERS = 3;

    private static final int EXPECTED_SITES = 8;

    private final InstallContext context;
    private VerifiedInstall<SceneHandlerCacheTarget> hook;

    VerifiedSceneHandlerCacheInstaller(final InstallContext context) {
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
                && SceneHandlerCacheTarget.of(HostArtifactDigest.cached(artifact))
                        .isPresent();
    }

    private WeaveSpec<SceneHandlerCacheTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "scene handler cache",
                VerifiedSceneHandlerCacheInstaller::resolve,
                new WeavePlan<>(
                        VerifiedSceneHandlerCacheInstaller::targets, VerifiedSceneHandlerCacheInstaller::sitesProven),
                (target, launch) -> {
                    final SceneHandlerCacheBridge bridge = new SceneHandlerCacheBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<SceneHandlerCacheTarget> resolve(final InstallContext context) throws Exception {
        return context.hostProfile(SceneHandlerCacheTarget::of, SceneHandlerCacheTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final SceneHandlerCacheTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> viewOwner = source.load(SceneHandlerCacheTarget.VIEW_CONTEXT_OWNER);
        final Class<?> entitiesOwner = source.load(SceneHandlerCacheTarget.ENTITIES_OWNER);
        final Class<?> componentsOwner = source.load(SceneHandlerCacheTarget.COMPONENTS_OWNER);
        source.load(SceneHandlerCacheTarget.MOUSE_HANDLER_OWNER);
        for (final SceneHandlerCacheTarget.Dep dep : target.dependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final SceneHandlerCacheTransformer transformer = new SceneHandlerCacheTransformer(
                source.loader(),
                source.artifact(),
                target,
                source.referenceBytes(viewOwner),
                source.referenceBytes(entitiesOwner),
                source.referenceBytes(componentsOwner));
        return List.of(
                new WeaveTarget(viewOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(
                        entitiesOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(
                        componentsOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites =
                targets.get(0).transformer(SceneHandlerCacheTransformer.class).sites();
        return sites == EXPECTED_SITES ? null : "sites=" + sites;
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
        if (hook != null) return;
        if (!(VerifiedInstall.install(spec(), context)
                instanceof VerifiedInstall.Attempt.Installed<SceneHandlerCacheTarget> installed)) {
            throw new IllegalStateException("scene handler cache refused: host-not-supported-or-hook-disabled");
        }
        hook = installed.hook();
    }

    @Override
    public synchronized void close() {
        if (hook != null) hook.close();
    }

    boolean restored() {
        return hook != null && hook.restored();
    }
}

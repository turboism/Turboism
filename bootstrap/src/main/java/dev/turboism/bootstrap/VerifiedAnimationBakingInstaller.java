package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTransformer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Verified admission, reference-validated bytecode weaving, and restoration for animation baking
 * acceleration.
 *
 * <p>Resolves the exact {@link AnimationBakingTarget} for the located host artifact, loads and
 * attests target classes from {@link AnimationBakingTarget#targetOwners()}, publishes
 * {@link AnimationBakingBridge} through {@link BridgeLayer} before retransformation, and restores
 * original bytecode and unpublishes bridge slots on {@link #close()}.</p>
 */
final class VerifiedAnimationBakingInstaller implements AutoCloseable {

    static final String HOOK_ID = AnimationBakingHookContributor.HOOK_POLICY_ID;

    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);
    private static final Admission VALIDATION_ADMISSION =
            new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    private static final String FEATURE_NAME = "animation baking";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage(FEATURE_NAME);

    private final InstallContext context;
    private final AnimationBakingTarget resolvedTarget;
    private final boolean validationForced;
    private final VerifiedHookHandle<AnimationBakingTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    VerifiedAnimationBakingInstaller(final InstallContext context) {
        this(context, null, false);
    }

    VerifiedAnimationBakingInstaller(
            final InstallContext context, final AnimationBakingTarget resolvedTarget, final boolean validationForced) {
        this.context = Objects.requireNonNull(context, "context");
        this.resolvedTarget = resolvedTarget;
        this.validationForced = validationForced;
    }

    private Optional<AnimationBakingTarget> resolve(final InstallContext launch) throws Exception {
        if (resolvedTarget != null) {
            return Optional.of(resolvedTarget);
        }
        return launch.hostProfile(AnimationBakingTarget::of, AnimationBakingTarget::forReviewedVersion);
    }

    private WeaveSpec<AnimationBakingTarget> spec() {
        return new WeaveSpec<>(
                validationForced ? VALIDATION_ADMISSION : ADMISSION,
                FEATURE_NAME,
                this::resolve,
                new WeavePlan<>(
                        VerifiedAnimationBakingInstaller::targets, VerifiedAnimationBakingInstaller::sitesProven),
                (target, launch) ->
                        BridgeLayer.of(() -> AnimationBakingBridge.publish(true), AnimationBakingBridge::unpublish),
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final AnimationBakingTarget target, final WeaveSource source)
            throws Exception {
        final Set<String> owners = target.targetOwners();
        final Map<String, Class<?>> loadedClasses = new LinkedHashMap<>(owners.size());
        final Map<String, byte[]> references = new LinkedHashMap<>(owners.size());
        for (final String internalName : owners) {
            final Class<?> loaded = source.load(internalName);
            loadedClasses.put(internalName, loaded);
            references.put(internalName, source.referenceBytes(loaded));
        }
        final AnimationBakingTransformer transformer =
                new AnimationBakingTransformer(source.loader(), source.artifact(), references, target);
        final List<WeaveTarget> weaveTargets = new ArrayList<>(loadedClasses.size());
        for (final Map.Entry<String, Class<?>> entry : loadedClasses.entrySet()) {
            final String internalName = entry.getKey();
            final int expected = transformer.expectedMatchesFor(internalName);
            if (expected <= 0) {
                continue;
            }
            weaveTargets.add(WeaveTarget.single(
                    entry.getValue(),
                    transformer,
                    expected,
                    () -> transformer.matchesFor(internalName),
                    transformer::failure));
        }
        return weaveTargets;
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        if (targets.isEmpty()) {
            return VerifiedInstall.SITES_PREFIX + "0";
        }
        final AnimationBakingTransformer transformer = targets.get(0).transformer(AnimationBakingTransformer.class);
        final int sites = transformer.transformedSites();
        return sites > 0 ? null : VerifiedInstall.SITES_PREFIX + sites;
    }

    synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
    }

    synchronized AnimationBakingTransformer transformer() {
        final VerifiedInstall<AnimationBakingTarget> installed = handle.get();
        if (installed == null || installed.targets().isEmpty()) {
            return null;
        }
        return installed.targets().get(0).transformer(AnimationBakingTransformer.class);
    }

    boolean restored() {
        return handle.restored();
    }

    @Override
    public synchronized void close() {
        handle.close();
    }
}

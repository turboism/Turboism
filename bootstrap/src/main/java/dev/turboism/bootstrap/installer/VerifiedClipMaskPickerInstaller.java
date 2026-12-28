package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.clipmaskpicker.ClipMaskPickerBridge;
import dev.turboism.adapter.cubism.optimization.clipmaskpicker.ClipMaskPickerTarget;
import dev.turboism.adapter.cubism.optimization.clipmaskpicker.ClipMaskPickerTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.VerifiedHookHandle;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSource;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified Clipping Mask object-picker tree popup acceleration weave.
 */
public final class VerifiedClipMaskPickerInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.ui.clip-mask-picker";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 3;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 3;

    private static final String FEATURE_NAME = "clip mask picker";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage(FEATURE_NAME);

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    ClipMaskPickerTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.rewrittenOwners());
                        for (final ClipMaskPickerTarget.MethodDep dep : target.methodDependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> target.methodDependencies().stream()
                            .map(dep -> new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()))
                            .toList(),
                    target -> List.of(
                            target.popupOwner(),
                            target.rendererOwner(),
                            target.openedOwner(),
                            target.treeNodeChildrenMethod()));

    static final WeaveSpec<ClipMaskPickerTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedClipMaskPickerInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedClipMaskPickerInstaller::targets, VerifiedClipMaskPickerInstaller::sitesProven),
            (target, launch) -> {
                final ClipMaskPickerBridge bridge = new ClipMaskPickerBridge(launch.hostLoader(), target);
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ClipMaskPickerTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedClipMaskPickerInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedClipMaskPickerInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Admits a host archive whose target classes and method signatures match a reviewed contract.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm)
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    private static Optional<ClipMaskPickerTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, ClipMaskPickerTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final ClipMaskPickerTarget target, final WeaveSource source)
            throws Exception {
        for (final ClipMaskPickerTarget.MethodDep dep : target.methodDependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        for (final ClipMaskPickerTarget.FieldDep dep : target.fieldDependencies()) {
            HostMemberVerifier.requireField(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final List<String> owners = target.rewrittenOwners();
        final List<Class<?>> loadedOwners = new ArrayList<>(owners.size());
        for (final String owner : owners) {
            loadedOwners.add(source.load(owner));
        }
        final ClipMaskPickerTransformer transformer =
                new ClipMaskPickerTransformer(source.loader(), source.artifact(), target);
        final List<WeaveTarget> weaveTargets = new ArrayList<>(owners.size());
        for (int i = 0; i < owners.size(); i++) {
            final String owner = owners.get(i);
            weaveTargets.add(WeaveTarget.single(
                    loadedOwners.get(i), transformer, 1, () -> transformer.matchesFor(owner), transformer::failure));
        }
        return weaveTargets;
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final ClipMaskPickerTransformer transformer = targets.get(0).transformer(ClipMaskPickerTransformer.class);
        final int sites = transformer.sites();
        return sites == ClipMaskPickerTransformer.EXPECTED_SITES
                ? null
                : VerifiedInstall.SITES_PREFIX + sites + "/" + ClipMaskPickerTransformer.EXPECTED_SITES;
    }

    /**
     * Admission for one launch, including the reviewed generation the compatibility binding declared.
     *
     * @param context the context
     * @return the result
     */
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedClipMaskPickerInstaller::resolve);
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context);
    }

    @Override
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(SPEC, context));
    }

    @Override
    public synchronized void close() {
        handle.close();
    }

    /**
     * Executes {@code restored}.
     *
     * @return the result
     */
    public boolean restored() {
        return handle.restored();
    }
}

package dev.turboism.bootstrap.installer.lifecycle;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.memory.MemoryLeakMitigationBridge;
import dev.turboism.adapter.cubism.optimization.memory.MemoryLeakMitigationTarget;
import dev.turboism.adapter.cubism.optimization.memory.MemoryLeakMitigationTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Installs and restores the verified memory, GL buffer/texture, undo, image resource, and UI
 * lifecycle leak mitigations across reviewed Cubism artifacts.
 */
public final class VerifiedMemoryLeakMitigationInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.memory-leak-mitigation";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 34;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 34;

    private static final String VOID_DESCRIPTOR = "()V";

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    MemoryLeakMitigationTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.targetClasses());
                        owners.addAll(target.rewrittenOwners());
                        return owners;
                    },
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    MemoryLeakMitigationTarget.PARTS_PANEL_OWNER,
                                    MemoryLeakMitigationTarget.PARTS_REBUILD_METHOD,
                                    MemoryLeakMitigationTarget.PARTS_BOOLEAN_PAIR_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    MemoryLeakMitigationTarget.PARTS_PANEL_OWNER,
                                    MemoryLeakMitigationTarget.PARTS_UPDATE_METHOD,
                                    MemoryLeakMitigationTarget.PARTS_BOOLEAN_PAIR_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    MemoryLeakMitigationTarget.PARTS_PANEL_OWNER,
                                    target.partsCloseMethod(),
                                    VOID_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.deformerPanelOwner(), target.deformerCloseMethod(), VOID_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.partsTraversalOwner(),
                                    MemoryLeakMitigationTarget.PARTS_TRAVERSAL_METHOD,
                                    target.partsTraversalDescriptor())),
                    target -> List.of(
                            target.keyRegistryOwner(),
                            target.renderingCacheOwner(),
                            target.partsCloseMethod(),
                            target.deformerPanelOwner(),
                            target.deformerCloseMethod(),
                            target.deformerInitFlagField(),
                            target.staticHolders(),
                            target.targetClasses()));

    private final InstallContext context;
    private final VerifiedHookHandle<MemoryLeakMitigationTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("memory leak mitigation")));

    /**
     * Creates a new {@code VerifiedMemoryLeakMitigationInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedMemoryLeakMitigationInstaller(final InstallContext context) {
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

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<MemoryLeakMitigationTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedMemoryLeakMitigationInstaller::targets, VerifiedMemoryLeakMitigationInstaller::sitesProven);

    private WeaveSpec<MemoryLeakMitigationTarget> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "memory leak mitigation",
                VerifiedMemoryLeakMitigationInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    final MemoryLeakMitigationBridge bridge =
                            new MemoryLeakMitigationBridge(launch.hostLoader(), target);
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<MemoryLeakMitigationTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, MemoryLeakMitigationTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final MemoryLeakMitigationTarget target, final WeaveSource source)
            throws Exception {
        final List<String> owners = target.rewrittenOwners();
        final Set<String> rewritten = Set.copyOf(owners);
        for (final String dependency : target.targetClasses()) {
            if (!rewritten.contains(dependency)) {
                source.verifyClass(dependency);
            }
        }
        final MemoryLeakMitigationTransformer transformer =
                new MemoryLeakMitigationTransformer(source.loader(), source.artifact(), target);
        final List<WeaveTarget> weaveTargets = new ArrayList<>(owners.size());
        for (final String owner : owners) {
            weaveTargets.add(
                    source.target(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        }
        return weaveTargets;
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites = targets.get(0)
                .transformer(MemoryLeakMitigationTransformer.class)
                .sites();
        return sites == MemoryLeakMitigationTransformer.EXPECTED_SITES ? null : "sites=" + sites;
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
    public static boolean admitted(final InstallContext context) {
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedMemoryLeakMitigationInstaller::resolve);
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context);
    }

    @Override
    public synchronized void install() throws Exception {
        handle.installOnce(() -> VerifiedInstall.install(spec(), context));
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

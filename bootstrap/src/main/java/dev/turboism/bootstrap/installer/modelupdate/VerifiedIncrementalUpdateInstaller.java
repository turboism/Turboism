package dev.turboism.bootstrap.installer.modelupdate;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateBridge;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTarget;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.config.optimization.OptimizationCatalog;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact incremental-update admission, dependency-body verification and restoration.
 *
 * <p>Five host classes are rewritten: the updater singleton (three methods) and the three
 * interpolated-form classes and the common source rebuild entry (one method each).
 * Every dependency the bridge resolves is verified against the official artifact bytecode via {@link ReviewedMethodShape} before
 * installation; any absent, renamed or changed member fails closed. On close
 * {@link VerifiedInstall} removes the transformer and retransforms every touched class so the JVM
 * restores its original definition.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}: the one transformer declares one target
 * per rewritten class, so the routine registers it once, retransforms all five classes in one call
 * and restores each of them on close. The glue-affecter sub-mode is reported from
 * {@link WeaveEffects}, i.e. only once the weave is proven and never after the handle closed.</p>
 */
public final class VerifiedIncrementalUpdateInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.model-update.incremental";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The transformer's matched sites across all five rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 7;

    /** The close proof restores all five rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 5;

    /** Frame-update core entry method name on the updater singleton. */
    private static final String CORE_ENTRY_METHOD = hostSymbol("coreEntryMethod");

    private static final ModelUpdateDependencyVerifier DEPENDENCY_VERIFIER = new ModelUpdateDependencyVerifier(
            "incremental-update class unmodifiable",
            "incremental-update inspection absent",
            "incremental-update dependency body changed: ",
            "abstract incremental-update dependency absent or concrete: ");

    private static final List<ReviewedHostContract.Candidate<IncrementalUpdateTarget>> CANDIDATES =
            ReviewedHostContract.candidatesWithMethods(
                    IncrementalUpdateTarget.targetClasses(),
                    version ->
                            IncrementalUpdateTarget.forReviewedVersion(version).orElse(null),
                    version -> IncrementalUpdateTarget.forReviewedVersion(version)
                            .map(target -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                                    target.updater(), CORE_ENTRY_METHOD, target.coreDescriptor())))
                            .orElse(List.of()));

    private final InstallContext context;
    private IncrementalUpdateBridge bridge;
    private boolean affectersReported;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<IncrementalUpdateTarget>> handle =
            new VerifiedHookHandle<>(
                    () -> new IllegalStateException(VerifiedInstall.refusedMessage("incremental update")));

    /**
     * Creates a new {@code VerifiedIncrementalUpdateInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedIncrementalUpdateInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm) {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    private static Optional<ReviewedHostContract.Bound<IncrementalUpdateTarget>> resolve(final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES)
                        instanceof ReviewedHostContract.Bound<IncrementalUpdateTarget> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<ReviewedHostContract.Bound<IncrementalUpdateTarget>> PLAN = WeavePlan.parallelPrepare(
            VerifiedIncrementalUpdateInstaller::targets, VerifiedIncrementalUpdateInstaller::everyClassTouched);

    /**
     * @return the hook's spec, whose side effects report the glue-affecter sub-mode from the point where
     *     this installer decides it: the incremental weave owns it, so the bridge's host glue class and
     *     affecter switch are the only remaining gates once the entry classes are verified
     */
    private WeaveSpec<ReviewedHostContract.Bound<IncrementalUpdateTarget>> spec() {
        return new WeaveSpec<ReviewedHostContract.Bound<IncrementalUpdateTarget>>(
                ADMISSION,
                "incremental update",
                VerifiedIncrementalUpdateInstaller::resolve,
                PLAN,
                (contract, launch) -> {
                    bridge = new IncrementalUpdateBridge(contract.contract(), launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                new WeaveEffects<ReviewedHostContract.Bound<IncrementalUpdateTarget>>() {
                    @Override
                    public void confirmed(
                            final VerifiedInstall<ReviewedHostContract.Bound<IncrementalUpdateTarget>> installed) {
                        reportAffecters();
                    }

                    @Override
                    public void withdrawn(
                            final VerifiedInstall<ReviewedHostContract.Bound<IncrementalUpdateTarget>> closing) {
                        reportAffectersClosed();
                    }
                });
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<IncrementalUpdateTarget> contract, final WeaveSource source)
            throws Exception {
        final IncrementalUpdateTarget target = contract.contract();
        final String[] entryOwners = {
            target.updater(),
            IncrementalUpdateTarget.ROTATION_FORM,
            IncrementalUpdateTarget.WARP_FORM,
            IncrementalUpdateTarget.MESH_FORM,
            IncrementalUpdateTarget.REINIT_SOURCE,
        };
        final Map<String, byte[]> referenceBytesByOwner = new HashMap<>();
        final List<byte[]> references = new ArrayList<>(entryOwners.length);
        for (final String owner : entryOwners) {
            final byte[] referenceBytes = source.referenceBytes(owner);
            references.add(referenceBytes);
            referenceBytesByOwner.put(owner, referenceBytes);
        }
        final IncrementalUpdateTransformer transformer =
                new IncrementalUpdateTransformer(source.loader(), source.artifact(), references, target);
        DEPENDENCY_VERIFIER.verifyDependencies(
                source::loadedOrNull,
                source::referenceBytes,
                (types, unmodifiable, absent) -> VerifiedHookInstallerSupport.captureLoadedBytes(
                        source.instrumentation(), types, unmodifiable, absent, null),
                source::verifyMethod,
                target.dependencies(),
                IncrementalUpdateTarget.Dep::owner,
                IncrementalUpdateTarget.Dep::name,
                IncrementalUpdateTarget.Dep::descriptor,
                referenceBytesByOwner);
        contract.requireUnchanged(source.artifact());
        final List<WeaveTarget> targets = new ArrayList<>(entryOwners.length);
        for (final String owner : entryOwners) {
            targets.add(
                    source.target(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        }
        return targets;
    }

    /** All five entry classes must have been rewritten, not merely the reviewed methods matched. */
    private static String everyClassTouched(final List<WeaveTarget> targets) {
        final int touched = targets.get(0)
                .transformer(IncrementalUpdateTransformer.class)
                .touchedClasses()
                .size();
        return touched == EXPECTED_OWNERS ? null : "touched=" + touched;
    }

    /** Reports the glue-affecter sub-mode once the weave is proven. */
    private void reportAffecters() {
        final String refusal = bridge.affecterReuseRefusal();
        if (refusal != null) {
            NativeOptimizationDiagnostics.installed(
                    OptimizationCatalog.PROTOCOL_INCREMENTAL_UPDATE_AFFECTERS, "not-installed", refusal);
            return;
        }
        affectersReported = true;
        NativeOptimizationDiagnostics.installed(
                OptimizationCatalog.PROTOCOL_INCREMENTAL_UPDATE_AFFECTERS, "installed", "verified");
    }

    /** The sub-mode cannot survive the weave it rides, so a closed installer proves nothing. */
    private void reportAffectersClosed() {
        if (!affectersReported) return;
        affectersReported = false;
        NativeOptimizationDiagnostics.installed(
                OptimizationCatalog.PROTOCOL_INCREMENTAL_UPDATE_AFFECTERS, "not-installed", "closed");
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true, context.jvmFeature());
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted incremental-update host
     * @throws Exception when registration, retransformation or the match proof fails
     */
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

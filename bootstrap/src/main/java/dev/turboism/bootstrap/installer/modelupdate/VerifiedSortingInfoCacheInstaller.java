package dev.turboism.bootstrap.installer.modelupdate;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.sorting.MeshContainerLookupTransformer;
import dev.turboism.adapter.cubism.optimization.sorting.SortingInfoCacheTarget;
import dev.turboism.adapter.cubism.optimization.sorting.SortingInfoCacheTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeFactory;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Exact-host admission, rewrite and verified restoration for the skipped-frame
 * sorting-info cache and allocation-free {@code GMeshRenderer.getMeshContainer()} lookup.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's two targets and
 * their dependency-shape proof. Both transforms own one class each, so the routine retransforms both
 * in one call and restores both on close.</p>
 */
public final class VerifiedSortingInfoCacheInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.sorting-info-cache";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** Constant {@code ENABLE_PROPERTY}. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.sortingInfoCache";

    /** Each transformer rewrites exactly one site; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores both rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 2;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    SortingInfoCacheTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(SortingInfoCacheTarget.SORTING_OWNER);
                        owners.add(SortingInfoCacheTarget.MESH_RENDERER_OWNER);
                        for (final SortingInfoCacheTarget.Dep dep : target.dependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> {
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                SortingInfoCacheTarget.SORTING_OWNER,
                                SortingInfoCacheTarget.SORTING_METHOD,
                                SortingInfoCacheTarget.SORTING_DESCRIPTOR));
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                SortingInfoCacheTarget.MESH_RENDERER_OWNER,
                                SortingInfoCacheTarget.MESH_CONTAINER_METHOD,
                                SortingInfoCacheTarget.MESH_CONTAINER_DESCRIPTOR));
                        for (final SortingInfoCacheTarget.Dep dep : target.dependencies()) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()));
                        }
                        return required;
                    },
                    ignored -> HOOK_ID);

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<SortingInfoCacheTarget> SPEC = new WeaveSpec<SortingInfoCacheTarget>(
            ADMISSION,
            "sorting-info cache",
            VerifiedSortingInfoCacheInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedSortingInfoCacheInstaller::targets, WeavePlan.PostCheck.NONE),
            BridgeFactory.none(),
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<SortingInfoCacheTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("sorting-info cache")));

    /**
     * Creates a new {@code VerifiedSortingInfoCacheInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedSortingInfoCacheInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Admits a host archive whose target classes and method signatures match a reviewed contract.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @return the result
     * @throws java.io.IOException if the operation fails
     */
    public static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested)
            throws java.io.IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                Runtime.version().feature(),
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedSortingInfoCacheInstaller::resolve);
    }

    private static Optional<SortingInfoCacheTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, SortingInfoCacheTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final SortingInfoCacheTarget target, final WeaveSource source)
            throws Exception {
        final String sortingOwner = SortingInfoCacheTarget.SORTING_OWNER;
        final String meshRendererOwner = SortingInfoCacheTarget.MESH_RENDERER_OWNER;
        for (final SortingInfoCacheTarget.Dep dep : target.dependencies()) {
            source.verifyMethod(dep.owner(), dep.name(), dep.descriptor());
        }
        final SortingInfoCacheTransformer sortingTransformer = new SortingInfoCacheTransformer(
                source.loader(), source.artifact(), source.referenceBytes(sortingOwner), target);
        final MeshContainerLookupTransformer containerTransformer = new MeshContainerLookupTransformer(
                source.loader(), source.artifact(), source.referenceBytes(meshRendererOwner));
        return List.of(
                source.target(
                        sortingOwner,
                        sortingTransformer,
                        EXPECTED_MATCHES,
                        sortingTransformer::matches,
                        sortingTransformer::failure),
                source.target(
                        meshRendererOwner,
                        containerTransformer,
                        EXPECTED_MATCHES,
                        containerTransformer::matches,
                        containerTransformer::failure));
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed sorting-info host
     * @throws Exception when registration, retransformation or the match proof fails
     */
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

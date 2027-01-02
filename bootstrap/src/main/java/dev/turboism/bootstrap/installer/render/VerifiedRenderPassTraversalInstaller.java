package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderEntityMaterialTransformer;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderPassSceneInvalidationTransformer;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalBridge;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalTarget;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalTransformer;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderTextureColorPoolTransformer;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Installs and restores the verified render-pass traversal, scene-invalidation, and draw-label
 * allocation weave.
 */
public final class VerifiedRenderPassTraversalInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.render-pass-traversal";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 1;

    /**
     * Maximum reviewed distinct owners: render system, GRenderTexture, pool manager, GEntity,
     * GMaterial, Entities, GComponent, AGRenderer, ACDrawable, OnionSkinForFormAnimation,
     * OnionSkinForModel, CPart, and CAlias.
     */
    public static final int EXPECTED_OWNERS = 13;

    private static final String FEATURE_NAME = "render pass traversal";
    private static final String POOL_SITES_PREFIX = "pool-sites=";
    private static final String ENTITY_MATERIAL_SITES_PREFIX = "entity-material-sites=";
    private static final String INVALIDATION_SITES_PREFIX = "invalidation-sites=";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("render pass traversal");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    RenderPassTraversalTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(target.renderSystemOwner());
                        owners.add(target.shaderHelperOwner());
                        owners.add(RenderTextureColorPoolTransformer.RENDER_TEXTURE_OWNER);
                        owners.add(RenderPassTraversalTarget.ENTITY_OWNER);
                        owners.add(RenderEntityMaterialTransformer.MATERIAL_OWNER);
                        if (target.hasRecursiveTraverseMethod()) {
                            owners.add(RenderTextureColorPoolTransformer.POOL_LEASE_OWNER);
                        }
                        owners.addAll(RenderPassSceneInvalidationTransformer.targetOwners(target));
                        for (final RenderPassTraversalTarget.Dep dep : target.dependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> {
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                target.renderSystemOwner(),
                                RenderPassTraversalTarget.RENDER_IMPL_METHOD,
                                target.renderImplDescriptor()));
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                target.shaderHelperOwner(),
                                RenderPassTraversalTarget.SHADER_DEFAULT_METHOD,
                                target.shaderDefaultDescriptor()));
                        required.add(new ReviewedHostContract.MethodSignatureSpec(
                                RenderTextureColorPoolTransformer.RENDER_TEXTURE_OWNER,
                                RenderTextureColorPoolTransformer.GET_PRESET_COLOR_TYPE_METHOD,
                                RenderTextureColorPoolTransformer.GET_PRESET_COLOR_TYPE_DESCRIPTOR));
                        if (target.hasRecursiveTraverseMethod()) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    RenderTextureColorPoolTransformer.POOL_LEASE_OWNER,
                                    RenderTextureColorPoolTransformer.ACQUIRE_LEASE_METHOD,
                                    RenderTextureColorPoolTransformer.ACQUIRE_LEASE_DESCRIPTOR));
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    RenderEntityMaterialTransformer.MATERIAL_OWNER,
                                    RenderEntityMaterialTransformer.CLEAR_VALUES_METHOD,
                                    RenderEntityMaterialTransformer.CLEAR_VALUES_DESCRIPTOR));
                        }
                        return required;
                    },
                    target -> List.of(
                            target.renderSystemOwner(),
                            target.renderImplDescriptor(),
                            target.shaderHelperOwner(),
                            target.hasRecursiveTraverseMethod(),
                            target.hasIgnoreGroupRenderer(),
                            target.hasPartRelativeDrawOrder(),
                            target.hasAliasRelativeDrawOrder(),
                            target.matrixValuesMethod(),
                            target.matrixValuesDescriptor(),
                            target.sortingLayerType(),
                            target.expectedSites()));

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<RenderPassTraversalTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedRenderPassTraversalInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedRenderPassTraversalInstaller::targets, VerifiedRenderPassTraversalInstaller::sitesProven),
            (target, launch) -> {
                final RenderPassTraversalBridge bridge =
                        new RenderPassTraversalBridge(launch.hostLoader(), target.matrixValuesMethod(), true);
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<RenderPassTraversalTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedRenderPassTraversalInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedRenderPassTraversalInstaller(final InstallContext context) {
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

    private static Optional<RenderPassTraversalTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, RenderPassTraversalTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final RenderPassTraversalTarget target, final WeaveSource source)
            throws Exception {
        final String renderSystemOwner = target.renderSystemOwner();
        source.verifyClass(RenderPassTraversalTarget.GROUP_RENDERER_OWNER);
        source.verifyClass(RenderPassTraversalTarget.CARRAY_LIST_OWNER);
        source.verifyClass(RenderPassTraversalTarget.SORTING_INFO_OWNER);
        source.verifyMethod(
                target.shaderHelperOwner(),
                RenderPassTraversalTarget.SHADER_DEFAULT_METHOD,
                target.shaderDefaultDescriptor());
        for (final RenderPassTraversalTarget.Dep dep : target.dependencies()) {
            source.verifyMethod(dep.owner(), dep.name(), dep.descriptor());
        }
        final RenderPassTraversalTransformer transformer = new RenderPassTraversalTransformer(
                source.loader(), source.artifact(), source.referenceBytes(renderSystemOwner), target);

        final String renderTextureOwner = RenderTextureColorPoolTransformer.RENDER_TEXTURE_OWNER;
        source.verifyClass(RenderTextureColorPoolTransformer.PRESET_COLOR_TYPE_OWNER);
        source.verifyMethod(
                renderTextureOwner,
                RenderTextureColorPoolTransformer.GET_PRESET_COLOR_TYPE_METHOD,
                RenderTextureColorPoolTransformer.GET_PRESET_COLOR_TYPE_DESCRIPTOR);

        final String poolLeaseOwner =
                target.hasRecursiveTraverseMethod() ? RenderTextureColorPoolTransformer.POOL_LEASE_OWNER : null;
        if (poolLeaseOwner != null) {
            source.verifyMethod(
                    poolLeaseOwner,
                    RenderTextureColorPoolTransformer.ACQUIRE_LEASE_METHOD,
                    RenderTextureColorPoolTransformer.ACQUIRE_LEASE_DESCRIPTOR);
        }
        final RenderTextureColorPoolTransformer poolTransformer = new RenderTextureColorPoolTransformer(
                source.loader(),
                source.artifact(),
                source.referenceBytes(renderTextureOwner),
                poolLeaseOwner == null ? null : source.referenceBytes(poolLeaseOwner));
        final int expectedPoolMatches = poolTransformer.expectedMatches();

        final String entityOwner = RenderPassTraversalTarget.ENTITY_OWNER;
        final String materialOwner = RenderEntityMaterialTransformer.MATERIAL_OWNER;
        final byte[] materialReference = source.referenceBytes(materialOwner);
        final boolean declaresClearValues = ReviewedMethodShape.declaresMethod(
                materialReference,
                materialOwner,
                RenderEntityMaterialTransformer.CLEAR_VALUES_METHOD,
                RenderEntityMaterialTransformer.CLEAR_VALUES_DESCRIPTOR);
        if (target.hasRecursiveTraverseMethod()) {
            source.verifyMethod(
                    materialOwner,
                    RenderEntityMaterialTransformer.CLEAR_VALUES_METHOD,
                    RenderEntityMaterialTransformer.CLEAR_VALUES_DESCRIPTOR);
        }
        final boolean rewriteMaterial = target.hasRecursiveTraverseMethod() && declaresClearValues;
        final RenderEntityMaterialTransformer entityMaterialTransformer = new RenderEntityMaterialTransformer(
                source.loader(),
                source.artifact(),
                source.referenceBytes(entityOwner),
                rewriteMaterial ? materialReference : null);
        final int expectedEntityMaterialMatches = entityMaterialTransformer.expectedMatches();

        final List<String> invalidationOwners = RenderPassSceneInvalidationTransformer.targetOwners(target);
        final Map<String, byte[]> invalidationReferences = new LinkedHashMap<>();
        for (final String owner : invalidationOwners) {
            invalidationReferences.put(owner, source.referenceBytes(owner));
        }
        final RenderPassSceneInvalidationTransformer invalidationTransformer =
                new RenderPassSceneInvalidationTransformer(
                        source.loader(), source.artifact(), target, invalidationReferences);
        final int expectedInvalidationMatches = invalidationTransformer.expectedMatches();

        final var targets = new java.util.ArrayList<WeaveTarget>();
        targets.add(source.target(
                renderSystemOwner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        targets.add(source.target(
                renderTextureOwner,
                poolTransformer,
                expectedPoolMatches,
                poolTransformer::matches,
                poolTransformer::failure));
        if (poolLeaseOwner != null) {
            targets.add(source.target(
                    poolLeaseOwner,
                    poolTransformer,
                    expectedPoolMatches,
                    poolTransformer::matches,
                    poolTransformer::failure));
        }
        targets.add(source.target(
                entityOwner,
                entityMaterialTransformer,
                expectedEntityMaterialMatches,
                entityMaterialTransformer::matches,
                entityMaterialTransformer::failure));
        if (rewriteMaterial) {
            targets.add(source.target(
                    materialOwner,
                    entityMaterialTransformer,
                    expectedEntityMaterialMatches,
                    entityMaterialTransformer::matches,
                    entityMaterialTransformer::failure));
        }
        for (final String invalidationOwner : invalidationOwners) {
            targets.add(source.target(
                    invalidationOwner,
                    invalidationTransformer,
                    expectedInvalidationMatches,
                    invalidationTransformer::matches,
                    invalidationTransformer::failure));
        }
        return List.copyOf(targets);
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final RenderPassTraversalTransformer transformer =
                targets.get(0).transformer(RenderPassTraversalTransformer.class);
        final int actual = transformer.sites();
        final int expected = transformer.expectedSites();
        if (actual != expected) {
            return VerifiedInstall.SITES_PREFIX + actual;
        }
        final RenderTextureColorPoolTransformer poolTransformer =
                targets.get(1).transformer(RenderTextureColorPoolTransformer.class);
        final int poolSites = poolTransformer.sites();
        if (poolSites != poolTransformer.expectedMatches()) {
            return POOL_SITES_PREFIX + poolSites;
        }
        final int entityTargetIndex = poolTransformer.expectedMatches() > 1 ? 3 : 2;
        final RenderEntityMaterialTransformer entityMaterialTransformer =
                targets.get(entityTargetIndex).transformer(RenderEntityMaterialTransformer.class);
        final int entityMaterialSites = entityMaterialTransformer.sites();
        if (entityMaterialSites != entityMaterialTransformer.expectedMatches()) {
            return ENTITY_MATERIAL_SITES_PREFIX + entityMaterialSites;
        }
        final RenderPassSceneInvalidationTransformer invalidationTransformer =
                targets.get(targets.size() - 1).transformer(RenderPassSceneInvalidationTransformer.class);
        final int invalidationSites = invalidationTransformer.sites();
        return invalidationSites == invalidationTransformer.expectedSites()
                ? null
                : INVALIDATION_SITES_PREFIX + invalidationSites;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedRenderPassTraversalInstaller::resolve);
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

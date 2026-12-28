package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.hittest.MeshHitTestTarget;
import dev.turboism.adapter.cubism.optimization.hittest.MeshHitTestTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeFactory;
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
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified allocation-free mesh bounding-box hit-test weave.
 */
public final class VerifiedMeshHitTestInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.mesh.hit-test";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 1;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final String FEATURE_NAME = "mesh hit test";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("mesh hit test");
    private static final String SUBCLASS_ERROR_PREFIX = "unexpected mesh subclass contract: ";

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    MeshHitTestTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(MeshHitTestTarget.OWNER);
                        owners.add(MeshHitTestTarget.GMESH2_OWNER);
                        owners.add(MeshHitTestTarget.GMESH3_OWNER);
                        owners.add(MeshHitTestTarget.BOUNDS_OWNER);
                        for (final MeshHitTestTarget.MethodDep dep : target.methodDependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> target.methodDependencies().stream()
                            .map(dep -> new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()))
                            .toList(),
                    ignored -> HOOK_ID);

    static final WeaveSpec<MeshHitTestTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedMeshHitTestInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedMeshHitTestInstaller::targets, VerifiedMeshHitTestInstaller::sitesProven),
            BridgeFactory.none(),
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<MeshHitTestTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedMeshHitTestInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedMeshHitTestInstaller(final InstallContext context) {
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
            throws IOException {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                Runtime.version().feature(),
                () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    private static Optional<MeshHitTestTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(context, CANDIDATES, MeshHitTestTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final MeshHitTestTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> owner = source.load(MeshHitTestTarget.OWNER);
        final Class<?> gmesh2 = source.load(MeshHitTestTarget.GMESH2_OWNER);
        final Class<?> gmesh3 = source.load(MeshHitTestTarget.GMESH3_OWNER);
        final Class<?> bounds = source.load(MeshHitTestTarget.BOUNDS_OWNER);
        verifyFinalSubclass(gmesh2, owner);
        verifyFinalSubclass(gmesh3, owner);
        for (final MeshHitTestTarget.MethodDep dep : target.methodDependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final byte[] ownerBytes = source.referenceBytes(owner);
        final byte[] gmesh2Bytes = source.referenceBytes(gmesh2);
        final byte[] gmesh3Bytes = source.referenceBytes(gmesh3);
        final byte[] boundsBytes = source.referenceBytes(bounds);
        final String helperOwner = MeshHitTestTransformer.resolveBoundsHelperOwner(boundsBytes);
        final Class<?> helper = source.load(helperOwner);
        final byte[] helperBytes = source.referenceBytes(helper);
        final MeshHitTestTransformer transformer = new MeshHitTestTransformer(
                source.loader(),
                source.artifact(),
                ownerBytes,
                gmesh2Bytes,
                gmesh3Bytes,
                boundsBytes,
                helperBytes,
                target);
        return List.of(
                WeaveTarget.single(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static void verifyFinalSubclass(final Class<?> subclass, final Class<?> expectedSuper) {
        if (subclass.getSuperclass() != expectedSuper || !Modifier.isFinal(subclass.getModifiers())) {
            throw new IllegalStateException(SUBCLASS_ERROR_PREFIX + subclass.getName());
        }
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites =
                targets.get(0).transformer(MeshHitTestTransformer.class).sites();
        return sites == MeshHitTestTransformer.EXPECTED_SITES ? null : VerifiedInstall.SITES_PREFIX + sites;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedMeshHitTestInstaller::resolve);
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

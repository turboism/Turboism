package dev.turboism.bootstrap.installer.render;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.image.TextureUploadPreparationBridge;
import dev.turboism.adapter.cubism.optimization.image.TextureUploadPreparationTarget;
import dev.turboism.adapter.cubism.optimization.image.TextureUploadPreparationTransformer;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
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
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostClassCache;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Owns exact Editor/JOGL/JVM admission and restoration for native texture preparation.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * contract table and its JOGL-artifact gate. Its JVM predicate stays {@code == 17}: the launcher can
 * start a user-supplied GraalVM, and this weave was never measured on one.</p>
 */
public final class VerifiedTextureUploadPreparationInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.texture-upload-preparation";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.EXACTLY_17);

    /** The one factory method this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    /** The factory method name rewritten by {@link TextureUploadPreparationTransformer}. */
    private static final String FACTORY_METHOD = hostSymbol("factoryMethod");

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidatesWithMethods(
                    TextureUploadPreparationTransformer.targetClasses(),
                    version -> HOOK_ID,
                    version -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                            TextureUploadPreparationTransformer.ownerForVersion(version),
                            FACTORY_METHOD,
                            TextureUploadPreparationTransformer.METHOD_DESCRIPTOR)));

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC = new WeaveSpec<
            ReviewedHostContract.Bound<String>>(
            ADMISSION,
            "texture upload preparation",
            VerifiedTextureUploadPreparationInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedTextureUploadPreparationInstaller::targets, WeavePlan.PostCheck.NONE),
            (contract, launch) -> {
                final TextureUploadPreparationBridge bridge = new TextureUploadPreparationBridge(HostClassCache.load(
                        launch.hostLoader(),
                        VerifiedHookInstallerSupport.toBinaryName(TextureUploadPreparationTarget.PROFILE_OWNER),
                        false));
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("texture upload preparation")));

    /**
     * Creates a new {@code VerifiedTextureUploadPreparationInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedTextureUploadPreparationInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvmFeature the jvmFeature
     * @return the result
     */
    public static boolean admitted(Path artifact, RuntimeStartupConfig config, boolean requested, int jvmFeature) {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvmFeature, () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    private static Optional<ReviewedHostContract.Bound<String>> resolve(final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES) instanceof ReviewedHostContract.Bound<String> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<String> contract, final WeaveSource source) throws Exception {
        final Path jogl = TextureUploadPreparationTarget.requireReviewedJogl(source.artifact());
        final String factoryOwner = TextureUploadPreparationTransformer.ownerForVersion(contract.sourceVersion());
        final Class<?> target = source.load(factoryOwner);
        final Class<?> profile = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(TextureUploadPreparationTarget.PROFILE_OWNER),
                false);
        VerifiedHookInstallerSupport.attestClassSource(
                profile, source.loader(), jogl, "texture factory/profile loader or code source mismatch");
        final TextureUploadPreparationTransformer transformer = new TextureUploadPreparationTransformer(
                source.loader(), source.artifact(), source.referenceBytes(target), factoryOwner);
        contract.requireUnchanged(source.artifact());
        return List.of(
                WeaveTarget.single(target, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true, context.jvmFeature());
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted texture-preparation host
     * @throws Exception when registration, retransformation or the match proof fails
     */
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

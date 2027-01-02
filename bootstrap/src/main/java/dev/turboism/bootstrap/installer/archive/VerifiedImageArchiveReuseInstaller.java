package dev.turboism.bootstrap.installer.archive;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.image.ImageArchiveReuseBridge;
import dev.turboism.adapter.cubism.optimization.image.ImageArchiveReuseTarget;
import dev.turboism.adapter.cubism.optimization.image.ImageArchiveReuseTransformer;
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
 * Owns one opt-in, exact-5.3.02 PNG archive optimization and its bytecode restoration.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * contract table. Its transformer reads the official bytes itself, so the target factory only
 * attests the two classes the weave and its bridge name.</p>
 */
public final class VerifiedImageArchiveReuseInstaller implements VerifiedHookInstaller {
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.image-archive-reuse";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** The one resource class this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidates(ImageArchiveReuseTransformer.targetClasses(), version -> HOOK_ID);

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC =
            new WeaveSpec<ReviewedHostContract.Bound<String>>(
                    ADMISSION,
                    "image archive reuse",
                    VerifiedImageArchiveReuseInstaller::resolve,
                    WeavePlan.parallelPrepare(VerifiedImageArchiveReuseInstaller::targets, WeavePlan.PostCheck.NONE),
                    (contract, context) -> {
                        final ImageArchiveReuseBridge bridge = new ImageArchiveReuseBridge(
                                load(context, ImageArchiveReuseTarget.RESOURCE_OWNER),
                                load(context, ImageArchiveReuseTarget.IMAGE_OWNER));
                        return BridgeLayer.of(bridge::install, bridge);
                    },
                    WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("image archive reuse")));

    /**
     * Creates a new {@code VerifiedImageArchiveReuseInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedImageArchiveReuseInstaller(final InstallContext context) {
        this.context = context;
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @return the result
     */
    public static boolean admitted(final Path artifact, final RuntimeStartupConfig config, final boolean requested) {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                Runtime.version().feature(),
                () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    private static Optional<ReviewedHostContract.Bound<String>> resolve(final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES) instanceof ReviewedHostContract.Bound<String> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    private static Class<?> load(final InstallContext context, final String internalName) throws Exception {
        return HostClassCache.load(
                context.hostLoader(), VerifiedHookInstallerSupport.toBinaryName(internalName), false);
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<String> contract, final WeaveSource source) throws Exception {
        final Class<?> target = source.load(ImageArchiveReuseTarget.RESOURCE_OWNER);
        // The callback writes the image class's own fields, so it must come from the same loader. The
        // hand-rolled protocol pinned the loader only, and the bridge re-checks both names.
        final Class<?> image = HostClassCache.load(
                source.loader(), VerifiedHookInstallerSupport.toBinaryName(ImageArchiveReuseTarget.IMAGE_OWNER), false);
        if (image.getClassLoader() != source.loader()) {
            throw new IllegalArgumentException("image archive host loader or source mismatch");
        }
        final ImageArchiveReuseTransformer transformer =
                new ImageArchiveReuseTransformer(source.loader(), source.artifact());
        contract.requireUnchanged(source.artifact());
        return List.of(
                WeaveTarget.single(target, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true);
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted image-archive host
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

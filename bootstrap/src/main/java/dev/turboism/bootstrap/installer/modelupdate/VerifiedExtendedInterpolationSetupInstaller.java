package dev.turboism.bootstrap.installer.modelupdate;

import dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupBridge;
import dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupTarget;
import dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, weaving and restoration for the incremental
 * {@code CModelSource.setup()} optimization.
 *
 * <p>Admission is the reviewed artifact digest plus the artifact's own anchor proof: exactly two
 * forced extended-interpolation rebuilds in {@code setup()}, each preceded by the four reviewed
 * default arguments. An unreviewed artifact, a repackaged class or any changed anchor refuses the
 * hook and leaves the official setup path untouched.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}: on close, it removes the transformer and
 * retransforms the setup owner so the JVM restores its original definition.</p>
 */
public final class VerifiedExtendedInterpolationSetupInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.editor-model.extended-interpolation-incremental-setup";

    /** The admission row this hook froze: the contributor's preference is the only switch. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.ANY);

    /** The two forced rebuild call sites of {@code setup()}; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = ExtendedInterpolationSetupTarget.EXPECTED_CALL_SITES;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private final InstallContext context;
    private volatile ExtendedInterpolationSetupBridge bridge;
    private final VerifiedHookHandle<String> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("incremental setup")));

    /**
     * Creates a new {@code VerifiedExtendedInterpolationSetupInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedExtendedInterpolationSetupInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        context = InstallContext.of(instrumentation, artifact, loader);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<String> PLAN =
            WeavePlan.parallelPrepare(VerifiedExtendedInterpolationSetupInstaller::targets, WeavePlan.PostCheck.NONE);

    private WeaveSpec<String> spec() {
        return new WeaveSpec<String>(
                ADMISSION,
                "incremental setup",
                VerifiedExtendedInterpolationSetupInstaller::resolve,
                PLAN,
                (version, launch) -> {
                    bridge = new ExtendedInterpolationSetupBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<String> resolve(final InstallContext context) throws Exception {
        final Path artifact = context.artifact();
        return ReviewedHostArtifacts.cubismVersionOf(HostArtifactDigestCache.cached(artifact));
    }

    private static List<WeaveTarget> targets(final String cubismVersion, final WeaveSource source) throws Exception {
        final String target = ExtendedInterpolationSetupTarget.MODEL_SOURCE;
        final ExtendedInterpolationSetupTransformer transformer = new ExtendedInterpolationSetupTransformer(
                source.loader(), source.artifact(), source.referenceBytes(target));
        return List.of(source.target(target, transformer, EXPECTED_MATCHES, transformer::sites, transformer::failure));
    }

    /**
     * Executes {@code sites}.
     *
     * @return the result
     */
    public int sites() {
        return transformer().sites();
    }

    /**
     * Executes {@code cubismVersion}.
     *
     * @return the result
     */
    public String cubismVersion() {
        return handle.get().contract();
    }

    /**
     * Executes {@code failure}.
     *
     * @return the result
     */
    public String failure() {
        return transformer().failure();
    }

    /**
     * Executes {@code snapshot}.
     *
     * @return the result
     */
    public Map<String, Long> snapshot() {
        final ExtendedInterpolationSetupBridge activeBridge = bridge;
        return activeBridge == null ? Map.of() : activeBridge.snapshot();
    }

    private ExtendedInterpolationSetupTransformer transformer() {
        return handle.get().targets().get(0).transformer(ExtendedInterpolationSetupTransformer.class);
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed incremental-setup host
     * @throws Exception when registration, retransformation or the anchor proof fails
     */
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

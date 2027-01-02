package dev.turboism.bootstrap.installer.archive;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.serialization.FloatArrayParseBridge;
import dev.turboism.adapter.cubism.optimization.serialization.FloatArrayParseTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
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
import dev.turboism.config.RuntimeStartupConfig;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Exact native serializer admission, callback lifetime and verified bytecode restoration.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * contract table and owns the one slot bridge the rewritten parser calls.</p>
 */
public final class VerifiedFloatArrayParseCacheInstaller implements VerifiedHookInstaller {
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.float-array-parse-cache";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** The one parser method this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidates(FloatArrayParseTransformer.targetClasses(), version -> HOOK_ID);

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC =
            new WeaveSpec<ReviewedHostContract.Bound<String>>(
                    ADMISSION,
                    "float array parse cache",
                    VerifiedFloatArrayParseCacheInstaller::resolve,
                    WeavePlan.parallelPrepare(VerifiedFloatArrayParseCacheInstaller::targets, WeavePlan.PostCheck.NONE),
                    (contract, context) -> {
                        final FloatArrayParseBridge bridge = new FloatArrayParseBridge();
                        return BridgeLayer.of(bridge::install, bridge);
                    },
                    WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("float array parse cache")));

    /**
     * Creates a new {@code VerifiedFloatArrayParseCacheInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedFloatArrayParseCacheInstaller(final InstallContext context) {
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

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<String> contract, final WeaveSource source) throws Exception {
        final String target = FloatArrayParseTransformer.TARGET;
        final FloatArrayParseTransformer transformer =
                new FloatArrayParseTransformer(source.loader(), source.artifact(), source.referenceBytes(target));
        contract.requireUnchanged(source.artifact());
        return List.of(
                source.target(target, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true);
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted float-array host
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

package dev.turboism.bootstrap.installer.modelupdate;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.pair.ReinitPairElisionTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeFactory;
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
 * Exact-host admission, one-shot rewrite and verified restoration for the reinit Pair elision.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed contract
 * table and, for the slice that migrates it, the install surface its contributor already used. Its
 * contract payload is the {@link ReviewedHostContract.Bound bound} resolution itself, because the
 * reference bytes are read after binding and must still come from the bound snapshot.</p>
 */
public final class VerifiedReinitPairElisionInstaller implements VerifiedHookInstaller {
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.model.reinit-pair-elision";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidates(ReinitPairElisionTransformer.targetClasses(), version -> HOOK_ID);

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC = new WeaveSpec<>(
            ADMISSION,
            "reinit Pair elision",
            VerifiedReinitPairElisionInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedReinitPairElisionInstaller::targets, WeavePlan.PostCheck.NONE),
            BridgeFactory.none(),
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("reinit Pair elision")));

    /**
     * Creates a new {@code VerifiedReinitPairElisionInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedReinitPairElisionInstaller(final InstallContext context) {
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
        final var transformer = new ReinitPairElisionTransformer(
                source.loader(), source.artifact(), source.referenceBytes(ReinitPairElisionTransformer.OWNER));
        contract.requireUnchanged(source.artifact());
        return List.of(source.target(
                ReinitPairElisionTransformer.OWNER, transformer, 1, transformer::matches, transformer::failure));
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true);
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted reinit Pair host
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
}

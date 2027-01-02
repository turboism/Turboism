package dev.turboism.bootstrap.installer.archive;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.psd.PsdPassThroughBlendTransformer;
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
 * Installs and restores the verified PSD Pass Through blend lookup fix across reviewed Cubism
 * artifacts.
 */
public final class VerifiedPsdPassThroughBlendInstaller implements VerifiedHookInstaller {
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.psd.pass-through-blend";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    private static final int EXPECTED_MATCHES = 1;
    private static final String DESCRIPTION = "PSD Pass Through blend fix";
    private static final String REFUSAL_MESSAGE = VerifiedInstall.refusedMessage("PSD Pass Through blend fix");

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidates(PsdPassThroughBlendTransformer.targetClasses(), version -> HOOK_ID);

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC = new WeaveSpec<>(
            ADMISSION,
            DESCRIPTION,
            VerifiedPsdPassThroughBlendInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedPsdPassThroughBlendInstaller::targets, WeavePlan.PostCheck.NONE),
            BridgeFactory.none(),
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSAL_MESSAGE));

    /**
     * Creates a new {@code VerifiedPsdPassThroughBlendInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedPsdPassThroughBlendInstaller(final InstallContext context) {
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
        return ReviewedHostContract.resolve(context.artifact(), CANDIDATES)
                        instanceof ReviewedHostContract.Bound<String> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<String> contract, final WeaveSource source) throws Exception {
        final var transformer = new PsdPassThroughBlendTransformer(
                source.loader(), source.artifact(), source.referenceBytes(PsdPassThroughBlendTransformer.OWNER));
        contract.requireUnchanged(source.artifact());
        return List.of(source.target(
                PsdPassThroughBlendTransformer.OWNER,
                transformer,
                EXPECTED_MATCHES,
                transformer::matches,
                transformer::failure));
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true);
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

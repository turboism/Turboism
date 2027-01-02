package dev.turboism.bootstrap.installer.modelupdate;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.extinterpsibling.ExtendedInterpolationSiblingTarget;
import dev.turboism.adapter.cubism.optimization.extinterpsibling.ExtendedInterpolationSiblingTransformer;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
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
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified sibling extended-interpolation update elision weave.
 */
public final class VerifiedExtendedInterpolationSiblingInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.editor-model.extended-interpolation-sibling-elision";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.ANY);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 1;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final String FEATURE_NAME = "sibling extended-interpolation elision";
    private static final String REFUSED_MESSAGE =
            VerifiedInstall.refusedMessage("sibling extended-interpolation elision");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    ExtendedInterpolationSiblingTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>();
                        owners.add(ExtendedInterpolationSiblingTarget.OWNER);
                        owners.add(ExtendedInterpolationSiblingTarget.GUID_OWNER);
                        for (final ExtendedInterpolationSiblingTarget.MethodDep dep : target.methodDependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> target.methodDependencies().stream()
                            .map(dep -> new ReviewedHostContract.MethodSignatureSpec(
                                    dep.owner(), dep.name(), dep.descriptor()))
                            .toList(),
                    ignored -> HOOK_ID);

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ExtendedInterpolationSiblingTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedExtendedInterpolationSiblingInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedExtendedInterpolationSiblingInstaller::targets,
                    VerifiedExtendedInterpolationSiblingInstaller::sitesProven),
            BridgeFactory.none(),
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ExtendedInterpolationSiblingTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedExtendedInterpolationSiblingInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedExtendedInterpolationSiblingInstaller(final InstallContext context) {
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

    private static Optional<ExtendedInterpolationSiblingTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, ExtendedInterpolationSiblingTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final ExtendedInterpolationSiblingTarget target, final WeaveSource source)
            throws Exception {
        final String owner = ExtendedInterpolationSiblingTarget.OWNER;
        source.verifyClass(ExtendedInterpolationSiblingTarget.GUID_OWNER);
        for (final ExtendedInterpolationSiblingTarget.MethodDep dep : target.methodDependencies()) {
            source.verifyMethod(dep.owner(), dep.name(), dep.descriptor());
        }
        final ExtendedInterpolationSiblingTransformer transformer = new ExtendedInterpolationSiblingTransformer(
                source.loader(), source.artifact(), source.referenceBytes(owner), target);
        return List.of(source.target(owner, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites = targets.get(0)
                .transformer(ExtendedInterpolationSiblingTransformer.class)
                .sites();
        return sites == ExtendedInterpolationSiblingTransformer.EXPECTED_SITES
                ? null
                : VerifiedInstall.SITES_PREFIX + sites;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedExtendedInterpolationSiblingInstaller::resolve);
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

package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintBridge;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintTarget;
import dev.turboism.adapter.cubism.optimization.paramrow.ParameterRowRepaintTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Installs and restores the verified Parameter Palette incremental row sync and repaint elision weave.
 */
public final class VerifiedParameterRowRepaintInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.ui.parameter-row-repaint";

    /** Reviewed admission contract for this installer. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Constant {@code EXPECTED_MATCHES}. */
    public static final int EXPECTED_MATCHES = 7;

    /** Constant {@code EXPECTED_OWNERS}. */
    public static final int EXPECTED_OWNERS = 7;

    private static final String FEATURE_NAME = "parameter row repaint";
    private static final String REFUSED_MESSAGE = VerifiedInstall.refusedMessage("parameter row repaint");

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    ParameterRowRepaintTarget::forReviewedVersion,
                    target -> {
                        final List<String> owners = new ArrayList<>(target.rewrittenOwners());
                        for (final ParameterRowRepaintTarget.MethodDep dep : target.methodDependencies()) {
                            owners.add(dep.owner());
                        }
                        return owners;
                    },
                    target -> List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.controllerOwner(),
                                    ParameterRowRepaintTarget.UPDATE_METHOD,
                                    ParameterRowRepaintTarget.UPDATE_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.controllerOwner(),
                                    ParameterRowRepaintTarget.VALUE_SYNC_METHOD,
                                    ParameterRowRepaintTarget.VALUE_SYNC_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    target.controllerOwner(),
                                    target.showKeyformsMethod(),
                                    ParameterRowRepaintTarget.BOOLEAN_GETTER_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    ParameterRowRepaintTarget.ROW_INFO_BASE_OWNER,
                                    ParameterRowRepaintTarget.GET_KEYS_LIST_METHOD,
                                    ParameterRowRepaintTarget.CARRAY_LIST_GETTER_DESCRIPTOR)),
                    target -> List.of(target.controllerOwner(), target.highlightField(), target.showKeyformsMethod()));

    static final WeaveSpec<ParameterRowRepaintTarget> SPEC = new WeaveSpec<>(
            ADMISSION,
            FEATURE_NAME,
            VerifiedParameterRowRepaintInstaller::resolve,
            WeavePlan.parallelPrepare(
                    VerifiedParameterRowRepaintInstaller::targets, VerifiedParameterRowRepaintInstaller::sitesProven),
            (target, launch) -> {
                final ParameterRowRepaintBridge bridge = new ParameterRowRepaintBridge(launch.hostLoader(), target);
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ParameterRowRepaintTarget> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(REFUSED_MESSAGE));

    /**
     * Creates a new {@code VerifiedParameterRowRepaintInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedParameterRowRepaintInstaller(final InstallContext context) {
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

    private static Optional<ParameterRowRepaintTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, ParameterRowRepaintTarget::forReviewedVersion);
    }

    private static List<WeaveTarget> targets(final ParameterRowRepaintTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> controllerOwner = source.load(target.controllerOwner());
        for (final ParameterRowRepaintTarget.MethodDep dep : target.methodDependencies()) {
            HostMemberVerifier.requireMethod(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        for (final ParameterRowRepaintTarget.FieldDep dep : target.fieldDependencies()) {
            HostMemberVerifier.requireField(source.load(dep.owner()), dep.name(), dep.descriptor());
        }
        final List<String> owners = target.rewrittenOwners();
        final List<Class<?>> loadedOwners = new java.util.ArrayList<>(owners.size());
        for (final String owner : owners) {
            loadedOwners.add(target.controllerOwner().equals(owner) ? controllerOwner : source.load(owner));
        }
        final ParameterRowRepaintTransformer transformer = new ParameterRowRepaintTransformer(
                source.loader(), source.artifact(), source.referenceBytes(controllerOwner), target);
        final List<WeaveTarget> weaveTargets = new java.util.ArrayList<>(owners.size());
        for (int i = 0; i < owners.size(); i++) {
            final String owner = owners.get(i);
            weaveTargets.add(WeaveTarget.single(
                    loadedOwners.get(i), transformer, 1, () -> transformer.matchesFor(owner), transformer::failure));
        }
        return weaveTargets;
    }

    private static String sitesProven(final List<WeaveTarget> targets) {
        final ParameterRowRepaintTransformer transformer =
                targets.get(0).transformer(ParameterRowRepaintTransformer.class);
        final int sites = transformer.sites();
        final int expected = transformer.expectedTotalSites();
        return sites == expected ? null : VerifiedInstall.SITES_PREFIX + sites + "/" + expected;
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedParameterRowRepaintInstaller::resolve);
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

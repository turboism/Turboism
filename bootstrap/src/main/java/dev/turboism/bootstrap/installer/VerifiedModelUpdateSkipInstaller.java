package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTarget;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
import dev.turboism.bootstrap.HookEnvironment;
import dev.turboism.bootstrap.InstallContext;
import dev.turboism.bootstrap.JvmCheck;
import dev.turboism.bootstrap.PolicyCheck;
import dev.turboism.bootstrap.VerifiedHookHandle;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.VerifiedInstall;
import dev.turboism.bootstrap.WeaveEffects;
import dev.turboism.bootstrap.WeavePlan;
import dev.turboism.bootstrap.WeaveSource;
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.bootstrap.installer.modelupdate.ModelUpdateDependencyVerifier;
import dev.turboism.config.RuntimeStartupConfig;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact model-update entry admission, dependency-body verification and restoration.
 *
 * <p>Every getter the predicate or probe reads is verified against the official artifact
 * bytecode via {@link ReviewedMethodShape} before the entry method is rewritten; any
 * absent, renamed or changed dependency fails the installation closed. On close
 * {@link VerifiedInstall} removes the transformer and retransforms the entry class so the JVM
 * restores its original definition.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * contract table and its dependency-body proof.</p>
 */
public final class VerifiedModelUpdateSkipInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.model-update.unchanged-frame-skip";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The entry and color-chooser classes this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 2;

    /** The close proof restores both rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 2;

    private static final ModelUpdateDependencyVerifier DEPENDENCY_VERIFIER = new ModelUpdateDependencyVerifier(
            "model-update dependency unmodifiable",
            "model-update dependency inspection absent",
            "model-update dependency body changed: ",
            "abstract model-update dependency absent or concrete: ");

    private static final List<ReviewedHostContract.Candidate<ModelUpdateSkipTarget>> CANDIDATES =
            ReviewedHostContract.candidatesWithMethods(
                    ModelUpdateSkipTarget.targetClasses(),
                    version -> ModelUpdateSkipTarget.forReviewedVersion(version).orElse(null),
                    version -> ModelUpdateSkipTarget.forReviewedVersion(version)
                            .map(target -> List.of(
                                    new ReviewedHostContract.MethodSignatureSpec(
                                            target.owner(), ModelUpdateSkipTarget.METHOD, target.methodDescriptor()),
                                    new ReviewedHostContract.MethodSignatureSpec(
                                            target.owner(),
                                            ModelUpdateSkipTarget.METHOD,
                                            target.directUpdateDescriptor()),
                                    new ReviewedHostContract.MethodSignatureSpec(
                                            ModelUpdateSkipTarget.COLOR_CHOOSER_OWNER,
                                            ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_METHOD,
                                            ModelUpdateSkipTarget.COLOR_CHOOSER_NOTIFY_DESCRIPTOR)))
                            .orElse(List.of()));

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> handle =
            new VerifiedHookHandle<>(
                    () -> new IllegalStateException(VerifiedInstall.refusedMessage("model-update skip")));
    private ProjectFileLifecycleCoordinator projectFileLifecycle;
    private ModelUpdateSkipBridge bridge;

    /**
     * Creates a new {@code VerifiedModelUpdateSkipInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedModelUpdateSkipInstaller(final InstallContext context) {
        this(context, null);
    }

    /**
     * Creates a new {@code VerifiedModelUpdateSkipInstaller} instance.
     *
     * @param context the context
     * @param projectFileLifecycle the projectFileLifecycle
     */
    public VerifiedModelUpdateSkipInstaller(
            final InstallContext context, final ProjectFileLifecycleCoordinator projectFileLifecycle) {
        this.context = context;
        this.projectFileLifecycle = projectFileLifecycle;
    }

    static final WeavePlan<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> PLAN =
            WeavePlan.parallelPrepare(VerifiedModelUpdateSkipInstaller::targets, WeavePlan.PostCheck.NONE);

    private WeaveSpec<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "model-update skip",
                VerifiedModelUpdateSkipInstaller::resolve,
                PLAN,
                (contract, launch) -> {
                    final ModelUpdateSkipBridge created =
                            new ModelUpdateSkipBridge(contract.contract(), launch.hostLoader(), projectFileLifecycle);
                    this.bridge = created;
                    return BridgeLayer.of(created::install, created);
                },
                WeaveEffects.none());
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(
            final Path artifact, final RuntimeStartupConfig config, final boolean requested, final int jvm) {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    private static Optional<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> resolve(final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES)
                        instanceof ReviewedHostContract.Bound<ModelUpdateSkipTarget> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    /**
     * Declares every dependency owner verified during installation so the phase pass can
     * pre-capture their loaded bytes in a single batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature(), () -> true)) {
            return List.of();
        }
        final Optional<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> resolved = resolve(context);
        if (resolved.isEmpty()) {
            return List.of();
        }
        final ModelUpdateSkipTarget target = resolved.get().contract();
        return ModelUpdateDependencyVerifier.collectPrecaptureTargets(
                target.dependencies(),
                ModelUpdateSkipTarget.Dep::owner,
                owner -> VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), owner),
                (targets, type) ->
                        VerifiedHookInstallerSupport.addPrecaptureClass(targets, context.instrumentation(), type));
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<ModelUpdateSkipTarget> contract, final WeaveSource source)
            throws Exception {
        final ModelUpdateSkipTarget target = contract.contract();
        final Class<?> entry = source.load(target.owner());
        final Class<?> colorChooser = source.load(ModelUpdateSkipTarget.COLOR_CHOOSER_OWNER);
        final byte[] entryReference = source.referenceBytes(entry);
        final byte[] colorChooserReference = source.referenceBytes(colorChooser);
        final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
        referenceBytesByType.put(entry, entryReference);
        referenceBytesByType.put(colorChooser, colorChooserReference);
        final ModelUpdateSkipTransformer transformer = new ModelUpdateSkipTransformer(
                source.loader(), source.artifact(), entryReference, colorChooserReference, target);
        DEPENDENCY_VERIFIER.captureAndVerifyDependencies(
                ModelUpdateDependencyVerifier.VerificationSource.of(
                        source::load,
                        source::referenceBytes,
                        (types, unmodifiable, absent) -> VerifiedHookInstallerSupport.captureLoadedBytes(
                                source.instrumentation(), types, unmodifiable, absent, null),
                        (type, unmodifiable, absent) -> VerifiedHookInstallerSupport.captureLoadedBytes(
                                source.instrumentation(), type, unmodifiable, absent)),
                target.dependencies(),
                ModelUpdateSkipTarget.Dep::owner,
                ModelUpdateSkipTarget.Dep::name,
                ModelUpdateSkipTarget.Dep::descriptor,
                referenceBytesByType);
        contract.requireUnchanged(source.artifact());
        return List.of(
                WeaveTarget.single(entry, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                WeaveTarget.single(
                        colorChooser, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true, context.jvmFeature());
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted model-update host
     * @throws Exception when registration, retransformation or the match proof fails
     */
    @Override
    public synchronized void install() throws Exception {
        boolean installed = false;
        try {
            handle.installOnce(() -> VerifiedInstall.install(spec(), context));
            installed = true;
        } finally {
            if (!installed) {
                bridge = null;
            }
        }
    }

    @Override
    public synchronized void bind(final HookEnvironment environment) {
        if (environment == null) {
            return;
        }
        environment
                .runtime()
                .map(runtime -> runtime.hostAccess().projectFileLifecycle())
                .ifPresent(this::bindProjectFileLifecycle);
    }

    /**
     * Executes {@code bindProjectFileLifecycle}.
     *
     * @param lifecycle the lifecycle
     */
    public synchronized void bindProjectFileLifecycle(final ProjectFileLifecycleCoordinator lifecycle) {
        if (lifecycle == null) {
            return;
        }
        this.projectFileLifecycle = lifecycle;
        if (bridge != null) {
            bridge.attachProjectFileLifecycle(lifecycle);
        }
    }

    /**
     * Executes {@code projectFileLifecycle}.
     *
     * @return the result
     */
    public synchronized ProjectFileLifecycleCoordinator projectFileLifecycle() {
        return projectFileLifecycle;
    }

    @Override
    public synchronized void close() {
        handle.close();
        bridge = null;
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

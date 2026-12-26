package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipBridge;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTarget;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateSkipTransformer;
import dev.turboism.config.RuntimeStartupConfig;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
final class VerifiedModelUpdateSkipInstaller implements VerifiedHookInstaller {

    static final String HOOK_ID = "cubism.model-update.unchanged-frame-skip";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The entry and color-chooser classes this hook rewrites; pinned by {@code WeaveSpecTest}. */
    static final int EXPECTED_MATCHES = 2;

    /** The close proof restores both rewritten classes; pinned by {@code WeaveSpecTest}. */
    static final int EXPECTED_OWNERS = 2;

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

    VerifiedModelUpdateSkipInstaller(final InstallContext context) {
        this(context, null);
    }

    VerifiedModelUpdateSkipInstaller(
            final InstallContext context, final ProjectFileLifecycleCoordinator projectFileLifecycle) {
        this.context = context;
        this.projectFileLifecycle = projectFileLifecycle;
    }

    private WeaveSpec<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "model-update skip",
                VerifiedModelUpdateSkipInstaller::resolve,
                new WeavePlan<>(VerifiedModelUpdateSkipInstaller::targets, WeavePlan.PostCheck.NONE),
                (contract, launch) -> {
                    final ModelUpdateSkipBridge created =
                            new ModelUpdateSkipBridge(contract.contract(), launch.hostLoader(), projectFileLifecycle);
                    this.bridge = created;
                    return BridgeLayer.of(created::install, created);
                },
                WeaveEffects.none());
    }

    static boolean admitted(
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
     */
    static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature(), () -> true)) {
            return List.of();
        }
        final Optional<ReviewedHostContract.Bound<ModelUpdateSkipTarget>> resolved = resolve(context);
        if (resolved.isEmpty()) {
            return List.of();
        }
        final ModelUpdateSkipTarget target = resolved.get().contract();
        final Set<Class<?>> targets = new LinkedHashSet<>();
        for (final ModelUpdateSkipTarget.Dep dep : target.dependencies()) {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    context.instrumentation(),
                    VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), dep.owner()));
        }
        return targets;
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<ModelUpdateSkipTarget> contract, final WeaveSource source)
            throws Exception {
        final ModelUpdateSkipTarget target = contract.contract();
        final Class<?> entry = source.load(target.owner());
        final Class<?> colorChooser = source.load(ModelUpdateSkipTarget.COLOR_CHOOSER_OWNER);
        final ModelUpdateSkipTransformer transformer = new ModelUpdateSkipTransformer(
                source.loader(),
                source.artifact(),
                source.referenceBytes(entry),
                source.referenceBytes(colorChooser),
                target);
        final Map<Class<?>, byte[]> observed = new HashMap<>();
        final List<Class<?>> dependencyOwners =
                new java.util.ArrayList<>(target.dependencies().size());
        for (final ModelUpdateSkipTarget.Dep dep : target.dependencies()) {
            dependencyOwners.add(source.load(dep.owner()));
        }
        // One retransformation observes every dependency; verifying them one at a time paid one
        // retransformation per class.
        observed.putAll(VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                dependencyOwners,
                "model-update dependency unmodifiable",
                "model-update dependency inspection absent",
                null));
        for (final ModelUpdateSkipTarget.Dep dep : target.dependencies()) {
            final Class<?> owner = source.load(dep.owner());
            verifyMethod(source, owner, dep.name(), dep.descriptor(), observed);
        }
        contract.requireUnchanged(source.artifact());
        return List.of(
                WeaveTarget.single(entry, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                WeaveTarget.single(
                        colorChooser, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static void verifyMethod(
            final WeaveSource source,
            final Class<?> type,
            final String name,
            final String descriptor,
            final Map<Class<?>, byte[]> observed)
            throws Exception {
        byte[] actual = observed.get(type);
        if (actual == null) {
            actual = VerifiedHookInstallerSupport.captureLoadedBytes(
                    source.instrumentation(),
                    type,
                    "model-update dependency unmodifiable",
                    "model-update dependency inspection absent");
            observed.put(type, actual);
        }
        final String owner = WeaveTarget.internalName(type);
        final var expected = ReviewedMethodShape.read(source.referenceBytes(type), owner, name, descriptor);
        if (expected == null) {
            // Abstract dependencies have no body to compare; the reviewed table pins the
            // signature and the loaded declaration must still be abstract on the attested class.
            verifyAbstract(type, name, descriptor);
            return;
        }
        if (!expected.equals(ReviewedMethodShape.read(actual, owner, name, descriptor))) {
            throw new IllegalStateException("model-update dependency body changed: " + owner + "." + name);
        }
    }

    private static void verifyAbstract(final Class<?> type, final String name, final String descriptor)
            throws NoSuchMethodException {
        for (final java.lang.reflect.Method method : type.getMethods()) {
            if (!method.getName().equals(name)) continue;
            final String actual = java.lang.invoke.MethodType.methodType(
                            method.getReturnType(), method.getParameterTypes())
                    .descriptorString();
            if (actual.equals(descriptor) && java.lang.reflect.Modifier.isAbstract(method.getModifiers())) {
                return;
            }
        }
        throw new NoSuchMethodException(
                "abstract model-update dependency absent or concrete: " + type.getName() + "." + name + descriptor);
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

    synchronized void bindProjectFileLifecycle(final ProjectFileLifecycleCoordinator lifecycle) {
        if (lifecycle == null) {
            return;
        }
        this.projectFileLifecycle = lifecycle;
        if (bridge != null) {
            bridge.attachProjectFileLifecycle(lifecycle);
        }
    }

    synchronized ProjectFileLifecycleCoordinator projectFileLifecycle() {
        return projectFileLifecycle;
    }

    @Override
    public synchronized void close() {
        handle.close();
        bridge = null;
    }

    boolean restored() {
        return handle.restored();
    }
}

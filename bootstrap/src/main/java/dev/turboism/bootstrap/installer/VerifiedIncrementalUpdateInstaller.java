package dev.turboism.bootstrap.installer;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateBridge;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTarget;
import dev.turboism.adapter.cubism.optimization.modelupdate.incremental.IncrementalUpdateTransformer;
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
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.config.optimization.OptimizationCatalog;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Exact incremental-update admission, dependency-body verification and restoration.
 *
 * <p>Five host classes are rewritten: the updater singleton (three methods) and the three
 * interpolated-form classes and the common source rebuild entry (one method each).
 * Every dependency the bridge resolves is verified against the official artifact bytecode via {@link ReviewedMethodShape} before
 * installation; any absent, renamed or changed member fails closed. On close
 * {@link VerifiedInstall} removes the transformer and retransforms every touched class so the JVM
 * restores its original definition.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}: the one transformer declares one target
 * per rewritten class, so the routine registers it once, retransforms all five classes in one call
 * and restores each of them on close. The glue-affecter sub-mode is reported from
 * {@link WeaveEffects}, i.e. only once the weave is proven and never after the handle closed.</p>
 */
public final class VerifiedIncrementalUpdateInstaller implements VerifiedHookInstaller {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.model-update.incremental";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The transformer's matched sites across all five rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 7;

    /** The close proof restores all five rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 5;

    /** Frame-update core entry method name on the updater singleton. */
    private static final String CORE_ENTRY_METHOD = hostSymbol("coreEntryMethod");

    private static final List<ReviewedHostContract.Candidate<IncrementalUpdateTarget>> CANDIDATES =
            ReviewedHostContract.candidatesWithMethods(
                    IncrementalUpdateTarget.targetClasses(),
                    version ->
                            IncrementalUpdateTarget.forReviewedVersion(version).orElse(null),
                    version -> IncrementalUpdateTarget.forReviewedVersion(version)
                            .map(target -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                                    target.updater(), CORE_ENTRY_METHOD, target.coreDescriptor())))
                            .orElse(List.of()));

    private final InstallContext context;
    private IncrementalUpdateBridge bridge;
    private boolean affectersReported;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<IncrementalUpdateTarget>> handle =
            new VerifiedHookHandle<>(
                    () -> new IllegalStateException(VerifiedInstall.refusedMessage("incremental update")));

    /**
     * Creates a new {@code VerifiedIncrementalUpdateInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedIncrementalUpdateInstaller(final InstallContext context) {
        this.context = context;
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

    private static Optional<ReviewedHostContract.Bound<IncrementalUpdateTarget>> resolve(final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES)
                        instanceof ReviewedHostContract.Bound<IncrementalUpdateTarget> bound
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
        final Optional<ReviewedHostContract.Bound<IncrementalUpdateTarget>> resolved = resolve(context);
        if (resolved.isEmpty()) {
            return List.of();
        }
        final IncrementalUpdateTarget target = resolved.get().contract();
        final Set<Class<?>> targets = new LinkedHashSet<>();
        for (final IncrementalUpdateTarget.Dep dep : target.dependencies()) {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    context.instrumentation(),
                    VerifiedHookInstallerSupport.loadClassForPrecapture(context.hostLoader(), dep.owner()));
        }
        return targets;
    }

    static final WeavePlan<ReviewedHostContract.Bound<IncrementalUpdateTarget>> PLAN = WeavePlan.parallelPrepare(
            VerifiedIncrementalUpdateInstaller::targets, VerifiedIncrementalUpdateInstaller::everyClassTouched);

    /**
     * @return the hook's spec, whose side effects report the glue-affecter sub-mode from the point where
     *     this installer decides it: the incremental weave owns it, so the bridge's host glue class and
     *     affecter switch are the only remaining gates once the entry classes are verified
     */
    private WeaveSpec<ReviewedHostContract.Bound<IncrementalUpdateTarget>> spec() {
        return new WeaveSpec<ReviewedHostContract.Bound<IncrementalUpdateTarget>>(
                ADMISSION,
                "incremental update",
                VerifiedIncrementalUpdateInstaller::resolve,
                PLAN,
                (contract, launch) -> {
                    bridge = new IncrementalUpdateBridge(contract.contract(), launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                new WeaveEffects<ReviewedHostContract.Bound<IncrementalUpdateTarget>>() {
                    @Override
                    public void confirmed(
                            final VerifiedInstall<ReviewedHostContract.Bound<IncrementalUpdateTarget>> installed) {
                        reportAffecters();
                    }

                    @Override
                    public void withdrawn(
                            final VerifiedInstall<ReviewedHostContract.Bound<IncrementalUpdateTarget>> closing) {
                        reportAffectersClosed();
                    }
                });
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<IncrementalUpdateTarget> contract, final WeaveSource source)
            throws Exception {
        final IncrementalUpdateTarget target = contract.contract();
        final Class<?>[] entries = {
            source.load(target.updater()),
            source.load(IncrementalUpdateTarget.ROTATION_FORM),
            source.load(IncrementalUpdateTarget.WARP_FORM),
            source.load(IncrementalUpdateTarget.MESH_FORM),
            source.load(IncrementalUpdateTarget.REINIT_SOURCE),
        };
        final Map<Class<?>, byte[]> observed = new HashMap<>();
        final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
        final List<byte[]> references = new ArrayList<>(entries.length);
        for (final Class<?> entry : entries) {
            final byte[] referenceBytes = source.referenceBytes(entry);
            references.add(referenceBytes);
            referenceBytesByType.put(entry, referenceBytes);
        }
        final IncrementalUpdateTransformer transformer =
                new IncrementalUpdateTransformer(source.loader(), source.artifact(), references, target);
        final List<Class<?>> dependencyOwners =
                new ArrayList<>(target.dependencies().size());
        for (final IncrementalUpdateTarget.Dep dep : target.dependencies()) {
            dependencyOwners.add(source.load(dep.owner()));
        }
        observed.putAll(VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                dependencyOwners,
                "incremental-update class unmodifiable",
                "incremental-update inspection absent",
                null));
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
        final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
        for (final IncrementalUpdateTarget.Dep dep : target.dependencies()) {
            final Class<?> owner = source.load(dep.owner());
            verifyMethod(
                    source,
                    owner,
                    dep.name(),
                    dep.descriptor(),
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
        }
        contract.requireUnchanged(source.artifact());
        final List<String> owners = transformer.classNames();
        final List<WeaveTarget> targets = new ArrayList<>(entries.length);
        for (int i = 0; i < entries.length; i++) {
            targets.add(new WeaveTarget(
                    entries[i], transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        }
        return targets;
    }

    private static void verifyMethod(
            final WeaveSource source,
            final Class<?> type,
            final String name,
            final String descriptor,
            final Map<Class<?>, byte[]> observed,
            final Map<Class<?>, byte[]> referenceBytesByType,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType,
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType)
            throws Exception {
        byte[] actual = observed.get(type);
        if (actual == null) {
            actual = VerifiedHookInstallerSupport.captureLoadedBytes(
                    source.instrumentation(),
                    type,
                    "incremental-update class unmodifiable",
                    "incremental-update inspection absent");
            observed.put(type, actual);
        }
        final String owner = WeaveTarget.internalName(type);
        ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByType.get(type);
        if (referenceShapes == null) {
            byte[] referenceBytes = referenceBytesByType.get(type);
            if (referenceBytes == null) {
                referenceBytes = source.referenceBytes(type);
                referenceBytesByType.put(type, referenceBytes);
            }
            referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
            referenceShapesByType.put(type, referenceShapes);
        }
        final var expected = referenceShapes.read(name, descriptor);
        if (expected == null) {
            verifyAbstract(type, name, descriptor);
            return;
        }
        ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(type);
        if (observedShapes == null) {
            observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
            observedShapesByType.put(type, observedShapes);
        }
        if (!expected.equals(observedShapes.read(name, descriptor))) {
            throw new IllegalStateException("incremental-update dependency body changed: " + owner + "." + name);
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
        throw new NoSuchMethodException("abstract incremental-update dependency absent or concrete: " + type.getName()
                + "." + name + descriptor);
    }

    /** All five entry classes must have been rewritten, not merely the reviewed methods matched. */
    private static String everyClassTouched(final List<WeaveTarget> targets) {
        final int touched = targets.get(0)
                .transformer(IncrementalUpdateTransformer.class)
                .touchedClasses()
                .size();
        return touched == EXPECTED_OWNERS ? null : "touched=" + touched;
    }

    /** Reports the glue-affecter sub-mode once the weave is proven. */
    private void reportAffecters() {
        final String refusal = bridge.affecterReuseRefusal();
        if (refusal != null) {
            NativeOptimizationDiagnostics.installed(
                    OptimizationCatalog.PROTOCOL_INCREMENTAL_UPDATE_AFFECTERS, "not-installed", refusal);
            return;
        }
        affectersReported = true;
        NativeOptimizationDiagnostics.installed(
                OptimizationCatalog.PROTOCOL_INCREMENTAL_UPDATE_AFFECTERS, "installed", "verified");
    }

    /** The sub-mode cannot survive the weave it rides, so a closed installer proves nothing. */
    private void reportAffectersClosed() {
        if (!affectersReported) return;
        affectersReported = false;
        NativeOptimizationDiagnostics.installed(
                OptimizationCatalog.PROTOCOL_INCREMENTAL_UPDATE_AFFECTERS, "not-installed", "closed");
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true, context.jvmFeature());
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted incremental-update host
     * @throws Exception when registration, retransformation or the match proof fails
     */
    @Override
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

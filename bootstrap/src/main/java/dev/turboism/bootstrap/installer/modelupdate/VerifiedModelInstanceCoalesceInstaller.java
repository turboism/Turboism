package dev.turboism.bootstrap.installer.modelupdate;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceDependencies;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceTarget;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceTransformer;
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
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, static dependency-body verification and load-time lazy weaving for the native
 * model-instance coalescer.
 *
 * <p>The three rewritten classes are pinned through the existing reviewed model-update class
 * evidence. Unloaded host classes are verified statically from raw JAR bytecode and routed to
 * load-time lazy weaving, while already-loaded classes are retransformed eagerly and restored on
 * close.</p>
 */
public final class VerifiedModelInstanceCoalesceInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.model-instance-update-coalesce";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    /** Four matched sites across the three rewritten owners. */
    public static final int EXPECTED_MATCHES = 4;

    private static final String DOCUMENT = ModelInstanceCoalesceDependencies.DOCUMENT_OWNER;
    private static final String UNDO_GROUP = ModelInstanceCoalesceDependencies.UNDO_GROUP_OWNER;

    private static final List<String> VERIFICATION_OWNERS = List.of(
            ModelInstanceCoalesceTarget.SOURCE_OWNER,
            DOCUMENT,
            ModelInstanceCoalesceTarget.EDIT_MODE_OWNER,
            ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER,
            UNDO_GROUP);

    private static final List<ReviewedHostContract.Candidate<ModelInstanceCoalesceTarget>> CANDIDATES =
            ReviewedHostContract.candidates(
                    ModelInstanceCoalesceTarget.targetClasses(), ModelInstanceCoalesceTarget::new);

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<ReviewedHostContract.Bound<ModelInstanceCoalesceTarget>> PLAN =
            WeavePlan.parallelPrepare(VerifiedModelInstanceCoalesceInstaller::targets, WeavePlan.PostCheck.NONE);

    private final InstallContext context;
    private final ModelInstanceCoalesceTarget target;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<ModelInstanceCoalesceTarget>> handle =
            new VerifiedHookHandle<>(
                    () -> new IllegalStateException(VerifiedInstall.refusedMessage("model-instance coalescing")));
    private ModelInstanceCoalesceBridge bridge;

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(final Path artifact, final boolean requested, final int jvm) {
        // This hook's switch is the persisted preference, so the startup policy is never consulted.
        return VerifiedInstall.admits(
                ADMISSION, null, requested, jvm, () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    /**
     * Creates a new {@code VerifiedModelInstanceCoalesceInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     * @throws Exception if the operation fails
     */
    public VerifiedModelInstanceCoalesceInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) throws Exception {
        this(new InstallContext(
                instrumentation,
                artifact,
                loader,
                new RuntimeStartupConfig(false, false, false, false),
                Runtime.version().feature()));
    }

    /**
     * Creates a new {@code VerifiedModelInstanceCoalesceInstaller} instance from an {@link InstallContext}.
     *
     * @param context the launch install context
     * @throws Exception if the artifact is not an admitted host or retransformation is unavailable
     */
    public VerifiedModelInstanceCoalesceInstaller(final InstallContext context) throws Exception {
        final var contract = ReviewedHostContract.requireBound(
                ReviewedHostContract.resolve(context.artifact(), CANDIDATES), "model-instance coalescing");
        if (context.jvmFeature() < 17) {
            throw new IllegalArgumentException("model-instance coalescing requires JVM17+");
        }
        if (!context.instrumentation().isRetransformClassesSupported()) {
            throw new IllegalStateException("retransform unavailable");
        }
        this.context = context;
        this.target = contract.contract();
    }

    private static Optional<ReviewedHostContract.Bound<ModelInstanceCoalesceTarget>> resolve(
            final InstallContext context) {
        return ReviewedHostContract.resolve(context.artifact(), CANDIDATES)
                        instanceof ReviewedHostContract.Bound<ModelInstanceCoalesceTarget> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    private WeaveSpec<ReviewedHostContract.Bound<ModelInstanceCoalesceTarget>> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "model-instance coalescing",
                VerifiedModelInstanceCoalesceInstaller::resolve,
                PLAN,
                (contract, launch) -> {
                    final ModelInstanceCoalesceBridge created = new ModelInstanceCoalesceBridge(launch.hostLoader());
                    this.bridge = created;
                    return BridgeLayer.of(created::install, created);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<ModelInstanceCoalesceTarget> contract, final WeaveSource source)
            throws Exception {
        final Map<String, byte[]> referenceBytesByOwner = new HashMap<>(VERIFICATION_OWNERS.size());
        final Map<String, Class<?>> loadedByOwner = new HashMap<>(VERIFICATION_OWNERS.size());
        final List<Class<?>> loadedCaptureTargets = new ArrayList<>(VERIFICATION_OWNERS.size());
        for (final String owner : VERIFICATION_OWNERS) {
            referenceBytesByOwner.put(owner, source.referenceBytes(owner));
            final Class<?> loaded = source.loadedOrNull(owner);
            loadedByOwner.put(owner, loaded);
            if (loaded != null) {
                loadedCaptureTargets.add(loaded);
            }
        }
        final Map<Class<?>, byte[]> observed = loadedCaptureTargets.isEmpty()
                ? Map.of()
                : VerifiedHookInstallerSupport.captureLoadedBytes(
                        source.instrumentation(),
                        loadedCaptureTargets,
                        "model-instance coalescer dependency unmodifiable",
                        "model-instance coalescer dependency inspection absent",
                        null);
        for (final String owner : VERIFICATION_OWNERS) {
            verifyOwner(owner, referenceBytesByOwner.get(owner), loadedByOwner.get(owner), observed);
        }
        final ModelInstanceCoalesceTransformer transformer = new ModelInstanceCoalesceTransformer(
                source.loader(),
                source.artifact(),
                referenceBytesByOwner.get(ModelInstanceCoalesceTarget.SOURCE_OWNER),
                referenceBytesByOwner.get(ModelInstanceCoalesceTarget.EDIT_MODE_OWNER),
                referenceBytesByOwner.get(ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER));
        contract.requireUnchanged(source.artifact());
        return List.of(
                source.target(
                        ModelInstanceCoalesceTarget.SOURCE_OWNER,
                        transformer,
                        EXPECTED_MATCHES,
                        transformer::matches,
                        transformer::failure),
                source.target(
                        ModelInstanceCoalesceTarget.EDIT_MODE_OWNER,
                        transformer,
                        EXPECTED_MATCHES,
                        transformer::matches,
                        transformer::failure),
                source.target(
                        ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER,
                        transformer,
                        EXPECTED_MATCHES,
                        transformer::matches,
                        transformer::failure));
    }

    private static void verifyOwner(
            final String owner,
            final byte[] referenceBytes,
            final Class<?> loadedType,
            final Map<Class<?>, byte[]> observed) {
        final var members = ModelInstanceCoalesceDependencies.forOwner(owner);
        if (members.isEmpty()) {
            return;
        }
        final ReviewedMethodShape.ClassShapes referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
        final ReviewedMethodShape.ClassShapes observedShapes;
        if (loadedType != null) {
            final byte[] actual = observed.get(loadedType);
            if (actual == null) {
                throw new IllegalStateException(
                        "model-instance coalescer dependency inspection absent: " + loadedType.getName());
            }
            observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
        } else {
            observedShapes = null;
        }
        for (final var member : members) {
            final List<String> expected = referenceShapes.read(member.name(), member.descriptor());
            if (expected == null) {
                throw new IllegalStateException(
                        "reviewed coalescer dependency absent: " + owner + "." + member.name() + member.descriptor());
            }
            if (observedShapes != null && !expected.equals(observedShapes.read(member.name(), member.descriptor()))) {
                throw new IllegalStateException(
                        "model-instance coalescer dependency body changed: " + owner + "." + member.name());
            }
        }
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws Exception if verification, registration, or retransformation fails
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

    /**
     * Reviewed generation bound to the actual artifact.
     *
     * @return the result
     */
    public String sourceVersion() {
        return target.version();
    }

    /**
     * Coalescer counters for the installation log.
     *
     * @return the result
     */
    public Map<String, Long> snapshot() {
        return bridge == null ? Map.of() : bridge.snapshot();
    }
}

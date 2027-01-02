package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.bytecode.ClassfileMethodTable;
import dev.turboism.adapter.cubism.optimization.HostCodeSource;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchBridge;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTransformer;
import dev.turboism.adapter.cubism.optimization.geometry.RenderMatrixTransformer;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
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
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.mapping.verification.HostBindingTable;
import java.lang.instrument.ClassFileTransformer;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Exact-host, explicitly requested installation of invocation-local matrix scratch storage.
 *
 * <p>Three transformers are registered: a guard that observes every class the weave reads and
 * retires the admission on any changed body, the transform that rewrites one parent-matrix
 * traversal, and the render-matrix transform for {@code GMeshRenderer} and {@code GLineRenderer}.
 * Unloaded host classes are verified statically from raw JAR bytecode and routed to load-time lazy
 * weaving, while already-loaded classes are retransformed eagerly and restored on close.</p>
 */
public final class VerifiedMatrixScratchInstaller implements AutoCloseable {
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.matrix-scratch";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The primary parent-traversal site on {@code GTransform}; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The three rewritten classes ({@code GTransform}, {@code GMeshRenderer}, {@code GLineRenderer}); pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 3;

    private static final HostBindingTable.Table BINDINGS = HostBindingTable.load("matrix-scratch");
    private static final List<String> DEPENDENCY_BINDING_KEYS = List.of(
            "transformGetLocalToParent",
            "transformGetPosition",
            "transformGetEulerAngles",
            "transformGetScale",
            "vectorGetX",
            "vectorGetY",
            "vectorGetZ",
            "componentGetEntity",
            "entityGetParent",
            "entityGetTransform",
            "containerGetMesh",
            "cameraGetTransform",
            "productMultiply");
    private static final String FEATURE_NAME = "matrix scratch";
    private static final String MATRIX_INIT = "<init>";
    private static final String MATRIX_INIT_DESC = "()V";
    private static final String GET_MESH_CONTAINER = "getMeshContainer";
    private static final String GET_POSITIONS = "getPositions";
    private static final String GET_STEP = "getStep";
    private static final String GET_WORLD_TO_CAMERA = "getWorldToCameraMatrix";
    private static final String MATERIAL_SETUP = RenderMatrixTransformer.MATERIAL_SETUP_METHOD;
    private static final String MATERIAL_SETUP_DESCRIPTOR = RenderMatrixTransformer.MATERIAL_SETUP_DESCRIPTOR;

    private final InstallContext context;
    private MatrixScratchBridge bridge;
    private final AtomicBoolean admission = new AtomicBoolean();
    private final AtomicReference<Throwable> dependencyRejection = new AtomicReference<>();
    private volatile Map<String, List<Body>> dependenciesByOwner = Map.of();
    private volatile Map<String, byte[]> verifiedBytesByOwner = Map.of();
    private Properties properties;
    private boolean closed;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(VerifiedInstall.refusedMessage("matrix scratch")));

    private record Body(String name, String descriptor, List<String> shape) {}

    private record Requirement(String owner, String name, String descriptor) {}

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidatesWithMethods(
                    MatrixScratchTransformer.targetClasses(),
                    version -> HOOK_ID,
                    version -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                            MatrixScratchTransformer.OWNER,
                            MatrixScratchTransformer.METHOD,
                            MatrixScratchTransformer.DESCRIPTOR)));

    /**
     * Creates a new {@code VerifiedMatrixScratchInstaller} instance without eagerly loading host classes.
     *
     * @param context the context
     * @throws Exception if the artifact is not an admitted host or retransformation is unavailable
     */
    public VerifiedMatrixScratchInstaller(final InstallContext context) throws Exception {
        this.context = context;
        final Path source = context.artifact().toAbsolutePath().normalize();
        ReviewedHostContract.requireBound(ReviewedHostContract.resolve(source, CANDIDATES), FEATURE_NAME);
        if (context.jvmFeature() < 17 || !context.instrumentation().isRetransformClassesSupported()) {
            throw new IllegalStateException("matrix scratch requires JVM17+ retransformation");
        }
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
    public static boolean admitted(Path artifact, RuntimeStartupConfig config, boolean requested, int jvm) {
        return VerifiedInstall.admits(
                ADMISSION, config, requested, jvm, () -> ReviewedHostContract.resolved(artifact, CANDIDATES));
    }

    private static Optional<ReviewedHostContract.Bound<String>> resolve(final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES) instanceof ReviewedHostContract.Bound<String> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    /**
     * Returns the parallel-prepare weave plan for the matrix scratch optimization.
     *
     * @return weave plan for this installer
     */
    public WeavePlan<ReviewedHostContract.Bound<String>> plan() {
        return WeavePlan.parallelPrepare(this::targets, this::unchanged);
    }

    private WeaveSpec<ReviewedHostContract.Bound<String>> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedMatrixScratchInstaller::resolve,
                plan(),
                (contract, launch) -> {
                    this.bridge = new MatrixScratchBridge(launch.hostLoader(), admission);
                    return BridgeLayer.of(this::publish, this::withdraw);
                },
                new WeaveEffects<ReviewedHostContract.Bound<String>>() {
                    @Override
                    public void confirmed(final VerifiedInstall<ReviewedHostContract.Bound<String>> installed) {
                        arm();
                    }

                    @Override
                    public void withdrawn(final VerifiedInstall<ReviewedHostContract.Bound<String>> closing) {
                        // Disarm both the admission gate and bridge before restoring original bytecode.
                        admission.set(false);
                        final MatrixScratchBridge activeBridge = bridge;
                        if (activeBridge != null) {
                            activeBridge.deactivate();
                        }
                    }
                });
    }

    private List<WeaveTarget> targets(final ReviewedHostContract.Bound<String> contract, final WeaveSource source)
            throws Exception {
        final Path artifact = source.artifact().toAbsolutePath().normalize();
        final ClassLoader loader = source.loader();
        source.verifyFinal(
                RenderMatrixTransformer.SHADER_OWNER, "GShader must be final for non-escaping render scratch: ");
        source.verifyMethod(
                RenderMatrixTransformer.MESH_RENDERER_OWNER,
                GET_MESH_CONTAINER,
                "()L" + RenderMatrixTransformer.MESH_CONTAINER_OWNER + ";");
        source.verifyMethod(RenderMatrixTransformer.MESH_OWNER, GET_POSITIONS, "()[F");
        source.verifyMethod(RenderMatrixTransformer.MESH_OWNER, GET_STEP, "()I");
        source.verifyMethod(
                RenderMatrixTransformer.CAMERA_OWNER,
                GET_WORLD_TO_CAMERA,
                "()L" + MatrixScratchTransformer.MATRIX + ";");

        final List<Requirement> requirements = new ArrayList<>();
        requirements.add(new Requirement(
                MatrixScratchTransformer.OWNER, MatrixScratchTransformer.METHOD, MatrixScratchTransformer.DESCRIPTOR));
        for (final String bindingKey : DEPENDENCY_BINDING_KEYS) {
            final HostBindingTable.BindingSpec candidate =
                    BINDINGS.bindingCandidates(bindingKey).get(0);
            requirements.add(new Requirement(candidate.owner(), candidate.member(), candidate.descriptor()));
        }
        requirements.add(
                new Requirement(RenderMatrixTransformer.MATERIAL_OWNER, MATERIAL_SETUP, MATERIAL_SETUP_DESCRIPTOR));
        // The original product uses scalar accessors; the candidate uses backing arrays.
        // Verify all matrix method bodies, not just the new multiplication descriptor.
        requirements.add(new Requirement(MatrixScratchTransformer.MATRIX, MATRIX_INIT, MATRIX_INIT_DESC));

        final Map<String, List<Requirement>> requirementsByOwner = new LinkedHashMap<>();
        for (final Requirement requirement : requirements) {
            requirementsByOwner
                    .computeIfAbsent(requirement.owner(), ignored -> new ArrayList<>())
                    .add(requirement);
        }

        final Map<String, Class<?>> loadedByOwner = new LinkedHashMap<>(requirementsByOwner.size());
        final List<Class<?>> loadedCaptureTargets = new ArrayList<>(requirementsByOwner.size());
        for (final String owner : requirementsByOwner.keySet()) {
            final Class<?> loaded = source.loadedOrNull(owner);
            loadedByOwner.put(owner, loaded);
            if (loaded != null) {
                loadedCaptureTargets.add(loaded);
            }
        }
        final Map<Class<?>, byte[]> captured = loadedCaptureTargets.isEmpty()
                ? Map.of()
                : VerifiedHookInstallerSupport.captureLoadedBytes(
                        source.instrumentation(),
                        loadedCaptureTargets,
                        "matrix dependency is not modifiable",
                        "matrix class capture missing",
                        "matrix inspection observer removal failed");

        final Map<String, byte[]> referenceBytesByOwner = new LinkedHashMap<>(requirementsByOwner.size() + 2);
        final Map<String, List<Body>> preparedDependencies = new LinkedHashMap<>(requirementsByOwner.size());
        final Map<String, byte[]> preparedVerifiedBytes = new LinkedHashMap<>(requirementsByOwner.size());
        for (final var entry : requirementsByOwner.entrySet()) {
            final String owner = entry.getKey();
            final byte[] referenceBytes = readReferenceBytesOnce(source, referenceBytesByOwner, owner);
            final List<Requirement> ownerRequirements = MatrixScratchTransformer.MATRIX.equals(owner)
                    ? withDeclaredReferenceMethods(owner, entry.getValue(), referenceBytes)
                    : entry.getValue();
            final Class<?> loadedType = loadedByOwner.get(owner);
            final byte[] actual = loadedType == null ? null : captured.get(loadedType);
            if (loadedType != null && actual == null) {
                throw new IllegalStateException("matrix class capture missing: " + loadedType.getName());
            }
            requireAll(owner, referenceBytes, ownerRequirements, actual, preparedDependencies, preparedVerifiedBytes);
        }
        final Map<String, List<Body>> guardedDependencies = Map.copyOf(preparedDependencies);
        this.dependenciesByOwner = guardedDependencies;
        this.verifiedBytesByOwner = Map.copyOf(preparedVerifiedBytes);

        final byte[] targetReferenceBytes =
                readReferenceBytesOnce(source, referenceBytesByOwner, MatrixScratchTransformer.OWNER);
        final MatrixScratchTransformer transformer = new MatrixScratchTransformer(
                loader, artifact, Arrays.copyOf(targetReferenceBytes, targetReferenceBytes.length));
        final byte[] meshRendererReferenceBytes =
                readReferenceBytesOnce(source, referenceBytesByOwner, RenderMatrixTransformer.MESH_RENDERER_OWNER);
        final byte[] lineRendererReferenceBytes =
                readReferenceBytesOnce(source, referenceBytesByOwner, RenderMatrixTransformer.LINE_RENDERER_OWNER);
        final RenderMatrixTransformer renderTransformer = new RenderMatrixTransformer(
                loader,
                artifact,
                Arrays.copyOf(meshRendererReferenceBytes, meshRendererReferenceBytes.length),
                Arrays.copyOf(lineRendererReferenceBytes, lineRendererReferenceBytes.length));

        final ClassFileTransformer dependencyGuard = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader definingLoader,
                    final String name,
                    final Class<?> redefined,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                if (name == null) {
                    return null;
                }
                final List<Body> bodies = guardedDependencies.get(name);
                if (bodies == null) {
                    return null;
                }
                try {
                    if (redefined != null) {
                        VerifiedHookInstallerSupport.attestClassSource(
                                redefined,
                                definingLoader,
                                artifact,
                                "matrix dependency loader/source mismatch: " + redefined.getName());
                    } else if (definingLoader != loader || !HostCodeSource.matchesArtifact(domain, artifact)) {
                        throw new IllegalStateException("matrix dependency loader/source mismatch: " + name);
                    }
                    verifyBodies(name, bytes, bodies);
                } catch (Exception | LinkageError rejected) {
                    dependencyRejection.compareAndSet(null, rejected);
                    admission.set(false);
                }
                return null;
            }
        };

        contract.requireUnchanged(artifact);
        return List.of(
                WeaveTarget.registeredOnlyInternalNames(dependencyGuard, guardedDependencies.keySet()),
                source.target(
                        MatrixScratchTransformer.OWNER,
                        transformer,
                        EXPECTED_MATCHES,
                        transformer::matches,
                        transformer::failure),
                source.target(
                        RenderMatrixTransformer.MESH_RENDERER_OWNER,
                        renderTransformer,
                        RenderMatrixTransformer.EXPECTED_MATCHES,
                        renderTransformer::matches,
                        renderTransformer::failure),
                source.target(
                        RenderMatrixTransformer.LINE_RENDERER_OWNER,
                        renderTransformer,
                        RenderMatrixTransformer.EXPECTED_MATCHES,
                        renderTransformer::matches,
                        renderTransformer::failure));
    }

    /**
     * @return the failure detail of a dependency body that changed after preparation
     */
    private String unchanged(final List<WeaveTarget> targets) {
        final Throwable rejected = dependencyRejection.get();
        return rejected == null ? null : "dependencies changed during installation: " + rejected;
    }

    private static List<Requirement> withDeclaredReferenceMethods(
            final String owner, final List<Requirement> base, final byte[] referenceBytes) {
        final ClassfileMethodTable table = ClassfileMethodTable.parse(referenceBytes);
        if (table == null) {
            throw new IllegalStateException("matrix reference classfile could not be parsed: " + owner);
        }
        final List<Requirement> all = new ArrayList<>(base);
        for (final ClassfileMethodTable.MethodKey key : table.methodKeys()) {
            if (!"<init>".equals(key.name()) && !"<clinit>".equals(key.name())) {
                all.add(new Requirement(owner, key.name(), key.descriptor()));
            }
        }
        return all;
    }

    private static byte[] readReferenceBytesOnce(
            final WeaveSource source, final Map<String, byte[]> referenceBytesByOwner, final String owner)
            throws Exception {
        final byte[] existing = referenceBytesByOwner.get(owner);
        if (existing != null) {
            return existing;
        }
        final byte[] bytes = source.referenceBytes(owner);
        referenceBytesByOwner.put(owner, bytes);
        return bytes;
    }

    private static void requireAll(
            final String owner,
            final byte[] referenceBytes,
            final List<Requirement> ownerRequirements,
            final byte[] actual,
            final Map<String, List<Body>> preparedDependencies,
            final Map<String, byte[]> preparedVerifiedBytes) {
        final ReviewedMethodShape.ClassShapes referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
        final ReviewedMethodShape.ClassShapes actualShapes =
                actual == null ? null : ReviewedMethodShape.inspectClass(actual, owner);
        final List<Body> bodies = new ArrayList<>(ownerRequirements.size());
        for (final Requirement requirement : ownerRequirements) {
            final List<String> expected = referenceShapes.read(requirement.name(), requirement.descriptor());
            if (expected == null
                    || (actualShapes != null
                            && !expected.equals(actualShapes.read(requirement.name(), requirement.descriptor())))) {
                throw new IllegalStateException("matrix dependency body mismatch: " + owner + "." + requirement.name()
                        + requirement.descriptor());
            }
            bodies.add(new Body(requirement.name(), requirement.descriptor(), expected));
        }
        if (actual != null) {
            preparedVerifiedBytes.put(owner, actual);
        }
        preparedDependencies.put(owner, List.copyOf(bodies));
    }

    private static void verifyBodies(final String owner, final byte[] actual, final List<Body> bodies) {
        final ReviewedMethodShape.ClassShapes observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
        for (final Body body : bodies) {
            if (body.shape() == null || !body.shape().equals(observedShapes.read(body.name(), body.descriptor()))) {
                throw new IllegalStateException(
                        "matrix dependency body mismatch: " + owner + "." + body.name() + body.descriptor());
            }
        }
    }

    /**
     * Publishes the admission slot and re-verifies any already-loaded dependencies before the first
     * transformer is registered.
     */
    private void publish() throws Exception {
        properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(MatrixScratchTransformer.ADMISSION_PROPERTY)
                    || properties.containsKey(MatrixScratchBridge.CALLBACK_PROPERTY)
                    || properties.containsKey(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY)
                    || properties.containsKey(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY)
                    || properties.containsKey(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY)
                    || properties.containsKey(MatrixScratchBridge.SORT_BATCH_END_PROPERTY)
                    || properties.containsKey(MatrixScratchBridge.STATS_PROPERTY)) {
                throw new IllegalStateException("matrix admission slot is occupied");
            }
            HostSlotRegistry.put(properties, MatrixScratchTransformer.ADMISSION_PROPERTY, admission);
            HostSlotRegistry.put(properties, MatrixScratchBridge.CALLBACK_PROPERTY, bridge.callback());
            HostSlotRegistry.put(properties, MatrixScratchBridge.RENDER_CALLBACK_PROPERTY, bridge.renderCallback());
            HostSlotRegistry.put(properties, MatrixScratchBridge.SORTING_CALLBACK_PROPERTY, bridge.sortingCallback());
            HostSlotRegistry.put(
                    properties, MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY, bridge.sortBatchBeginCallback());
            HostSlotRegistry.put(
                    properties, MatrixScratchBridge.SORT_BATCH_END_PROPERTY, bridge.sortBatchEndCallback());
            HostSlotRegistry.put(properties, MatrixScratchBridge.STATS_PROPERTY, bridge.statistics());
        }
        // Re-sample loaded classes freshly to close any TOCTOU window between prepareTargets() and guard registration.
        final LoadedClassIndex index =
                VerifiedHookInstallerSupport.captureFreshLoadedClasses(context.instrumentation());
        final Map<String, List<Body>> currentDependencies = dependenciesByOwner;
        final Map<String, byte[]> currentVerifiedBytes = verifiedBytesByOwner;
        final Map<Class<?>, String> loadedOwners = new LinkedHashMap<>();
        for (final String owner : currentDependencies.keySet()) {
            final String binaryName = VerifiedHookInstallerSupport.toBinaryName(owner);
            for (final Class<?> candidate : index.named(binaryName)) {
                if (candidate.getClassLoader() == context.hostLoader()) {
                    loadedOwners.put(candidate, owner);
                    break;
                }
            }
        }
        if (loadedOwners.isEmpty()) {
            return;
        }
        final Map<Class<?>, byte[]> recheck = VerifiedHookInstallerSupport.captureLoadedBytes(
                context.instrumentation(),
                loadedOwners.keySet(),
                "matrix dependency is not modifiable",
                "matrix class capture missing",
                "matrix inspection observer removal failed");
        for (final var entry : loadedOwners.entrySet()) {
            final Class<?> type = entry.getKey();
            final String owner = entry.getValue();
            final byte[] current = recheck.get(type);
            if (current == null) {
                throw new IllegalStateException("matrix class capture missing: " + type.getName());
            }
            if (!Arrays.equals(currentVerifiedBytes.get(owner), current)) {
                verifyBodies(owner, current, currentDependencies.get(owner));
            }
        }
    }

    /** Disarms reuse and withdraws the admission slot, if this installation still owns it. */
    private void withdraw() {
        admission.set(false);
        final MatrixScratchBridge activeBridge = bridge;
        if (activeBridge != null) {
            activeBridge.close();
        }
        final Properties installed = properties;
        if (installed == null || activeBridge == null) return;
        synchronized (installed) {
            if (installed.get(MatrixScratchTransformer.ADMISSION_PROPERTY) == admission) {
                HostSlotRegistry.remove(installed, MatrixScratchTransformer.ADMISSION_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.CALLBACK_PROPERTY) == activeBridge.callback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.CALLBACK_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY) == activeBridge.renderCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.RENDER_CALLBACK_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY) == activeBridge.sortingCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.SORTING_CALLBACK_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY) == activeBridge.sortBatchBeginCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.SORT_BATCH_END_PROPERTY) == activeBridge.sortBatchEndCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.SORT_BATCH_END_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.STATS_PROPERTY) == activeBridge.statistics()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.STATS_PROPERTY);
            }
        }
    }

    /** Arms reuse, but only if the slot is still ours and no guard invocation rejected a dependency. */
    private void arm() {
        final Properties installed = properties;
        synchronized (installed) {
            // Identity comparison checks that this installer still owns every published slot.
            @SuppressWarnings("ReferenceEquality")
            boolean ownershipChanged = HostSlotRegistry.backingProperties() != installed
                    || installed.get(MatrixScratchTransformer.ADMISSION_PROPERTY) != admission
                    || installed.get(MatrixScratchBridge.CALLBACK_PROPERTY) != bridge.callback()
                    || installed.get(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY) != bridge.renderCallback()
                    || installed.get(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY) != bridge.sortingCallback()
                    || installed.get(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY) != bridge.sortBatchBeginCallback()
                    || installed.get(MatrixScratchBridge.SORT_BATCH_END_PROPERTY) != bridge.sortBatchEndCallback()
                    || installed.get(MatrixScratchBridge.STATS_PROPERTY) != bridge.statistics();
            if (ownershipChanged) {
                throw new IllegalStateException("matrix admission ownership changed");
            }
            admission.set(true);
            bridge.activate();
            // A guard invocation racing arming cannot revive a rejected dependency.
            if (dependencyRejection.get() != null) {
                admission.set(false);
                bridge.deactivate();
                throw new IllegalStateException(
                        "matrix dependencies changed during installation", dependencyRejection.get());
            }
        }
    }

    /**
     * Binds the hook and installs the weave through {@link VerifiedInstall}. The handle is kept before
     * the weave runs, so a failed installation can still prove the restoration of what it rewrote.
     *
     * @throws IllegalStateException when the installer is closed or the artifact is not an admitted
     *     matrix-scratch host
     * @throws Exception when the admission slot is taken, a dependency changed, or the weave is not
     *     proven
     */
    public synchronized void install() throws Exception {
        if (closed) throw new IllegalStateException("matrix installer is closed");
        handle.installOnceWoven(() -> VerifiedInstall.bind(spec(), context));
    }

    @Override
    public synchronized void close() {
        closed = true;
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
     * Returns the immutable set of verified host dependency internal class names guarded by this installer.
     *
     * @return the guarded dependency internal class names
     */
    public Set<String> dependencyOwners() {
        return Set.copyOf(dependenciesByOwner.keySet());
    }

    /**
     * Returns the currently loaded subset of verified host dependency classes guarded by this installer.
     *
     * @return the loaded guarded dependency classes
     */
    public Set<Class<?>> dependencyTypes() {
        final LoadedClassIndex index = context.loadedClassIndex();
        final Set<Class<?>> loaded = new LinkedHashSet<>();
        for (final String owner : dependenciesByOwner.keySet()) {
            final String binaryName = VerifiedHookInstallerSupport.toBinaryName(owner);
            for (final Class<?> candidate : index.named(binaryName)) {
                if (candidate.getClassLoader() == context.hostLoader()) {
                    loaded.add(candidate);
                    break;
                }
            }
        }
        return Set.copyOf(loaded);
    }
}

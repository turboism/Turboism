package dev.turboism.bootstrap.installer;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.HostMemberVerifier;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchBridge;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTarget;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTransformer;
import dev.turboism.adapter.cubism.optimization.geometry.RenderMatrixTransformer;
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
import dev.turboism.bootstrap.WeaveSpec;
import dev.turboism.bootstrap.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostSlotRegistry;
import java.lang.instrument.ClassFileTransformer;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarFile;

/**
 * Exact-host, explicitly requested installation of invocation-local matrix scratch storage.
 *
 * <p>Two transformers are registered: a guard that observes every class the weave reads and retires the
 * admission on any changed body, and the transform that rewrites one parent-matrix traversal. The
 * admission slot is published before either of them is registered (so a woven site never finds it
 * absent) and is only armed after the weave and every dependency re-verification have been proven.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}: the guard is a registration without a class
 * of its own, the rewritten traversal is restored on close by removing every registration and
 * retransforming the owner, and a failed removal keeps the handle open for a retry instead of reporting a
 * settled installation.</p>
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

    private static final String FEATURE_NAME = "matrix scratch";
    private static final String PRODUCT_CLASS =
            VerifiedHookInstallerSupport.toBinaryName(MatrixScratchTarget.PRODUCT_OWNER);
    private static final String PRODUCT_METHOD = MatrixScratchTarget.PRODUCT_METHOD;
    private static final String GET_LOCAL_TO_PARENT = hostSymbol("gTransform.getLocalToParentMatrix");
    private static final String GET_ENTITY = hostSymbol("gComponent.getEntity");
    private static final String GET_PARENT_ENTITY = hostSymbol("gEntity.getParentEntity");
    private static final String GET_TRANSFORM = hostSymbol("gCamera.getTransform");
    private static final String GET_POSITION = hostSymbol("modelingGuide.guidePositionGetter");
    private static final String GET_EULER_ANGLES = hostSymbol("gTransform.getEulerAngles");
    private static final String GET_SCALE = hostSymbol("gTransform.getScale");
    private static final String VECTOR_GET_X = hostSymbol("gVector2.getX");
    private static final String VECTOR_GET_Y = hostSymbol("gVector2.getY");
    private static final String VECTOR_GET_Z = hostSymbol("gVector3.getZ");
    private static final String MATRIX_INIT = "<init>";
    private static final String MATRIX_INIT_DESC = "()V";
    private static final String GET_MESH_CONTAINER = "getMeshContainer";
    private static final String GET_MESH = hostSymbol("mFace.getMesh");
    private static final String GET_POSITIONS = "getPositions";
    private static final String GET_STEP = "getStep";
    private static final String GET_WORLD_TO_CAMERA = "getWorldToCameraMatrix";
    private static final String MATERIAL_SETUP = RenderMatrixTransformer.MATERIAL_SETUP_METHOD;
    private static final String MATERIAL_SETUP_DESCRIPTOR = RenderMatrixTransformer.MATERIAL_SETUP_DESCRIPTOR;

    private final InstallContext context;
    private final Class<?> target;
    private final MatrixScratchTransformer transformer;
    private final RenderMatrixTransformer renderTransformer;
    private final MatrixScratchBridge bridge;
    private final AtomicBoolean admission = new AtomicBoolean();
    private final AtomicReference<Throwable> dependencyRejection = new AtomicReference<>();
    private final Map<Class<?>, List<Body>> dependencies = new LinkedHashMap<>();
    private final Map<Class<?>, byte[]> verifiedBytes = new LinkedHashMap<>();
    private final List<WeaveTarget> targets = new ArrayList<>();
    private final ClassFileTransformer dependencyGuard;
    private Properties properties;
    private boolean closed;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle =
            new VerifiedHookHandle<>(() -> new IllegalStateException(VerifiedInstall.refusedMessage("matrix scratch")));

    private record Body(String name, String descriptor, List<String> shape) {}

    private record Requirement(Class<?> type, String name, String descriptor) {}

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidatesWithMethods(
                    MatrixScratchTransformer.targetClasses(),
                    version -> HOOK_ID,
                    version -> List.of(new ReviewedHostContract.MethodSignatureSpec(
                            MatrixScratchTransformer.OWNER,
                            MatrixScratchTransformer.METHOD,
                            MatrixScratchTransformer.DESCRIPTOR)));

    /**
     * Creates a new {@code VerifiedMatrixScratchInstaller} instance.
     *
     * @param context the context
     * @throws Exception if the operation fails
     */
    public VerifiedMatrixScratchInstaller(final InstallContext context) throws Exception {
        this.context = context;
        final var instrumentation = context.instrumentation();
        final Path source = context.artifact().toAbsolutePath().normalize();
        final ClassLoader loader = context.hostLoader();
        final var contract =
                ReviewedHostContract.requireBound(ReviewedHostContract.resolve(source, CANDIDATES), FEATURE_NAME);
        if (context.jvmFeature() < 17 || !instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("matrix scratch requires JVM17+ retransformation");
        }
        target = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(MatrixScratchTransformer.OWNER), false);
        Class<?> matrix = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(MatrixScratchTransformer.MATRIX), false);
        Class<?> product = HostClassCache.load(loader, PRODUCT_CLASS, false);
        Class<?> meshRenderer = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.MESH_RENDERER_OWNER), false);
        Class<?> lineRenderer = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.LINE_RENDERER_OWNER), false);
        Class<?> meshContainer = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.MESH_CONTAINER_OWNER), false);
        Class<?> mesh = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.MESH_OWNER), false);
        Class<?> camera = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.CAMERA_OWNER), false);
        Class<?> material = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.MATERIAL_OWNER), false);
        Class<?> shader = HostClassCache.load(
                loader, VerifiedHookInstallerSupport.toBinaryName(RenderMatrixTransformer.SHADER_OWNER), false);
        if (!Modifier.isFinal(shader.getModifiers())) {
            throw new IllegalStateException("GShader must be final for non-escaping render scratch");
        }
        HostMemberVerifier.requireMethod(
                meshRenderer, GET_MESH_CONTAINER, "()L" + RenderMatrixTransformer.MESH_CONTAINER_OWNER + ";");
        HostMemberVerifier.requireMethod(mesh, GET_POSITIONS, "()[F");
        HostMemberVerifier.requireMethod(mesh, GET_STEP, "()I");
        HostMemberVerifier.requireMethod(camera, GET_WORLD_TO_CAMERA, "()L" + MatrixScratchTransformer.MATRIX + ";");
        final List<Requirement> requirements = new ArrayList<>();
        requirements.add(new Requirement(target, MatrixScratchTransformer.METHOD, MatrixScratchTransformer.DESCRIPTOR));
        addRequirement(requirements, HostHandleBinder.publicMethod(target, GET_LOCAL_TO_PARENT));
        final Method position = HostHandleBinder.publicMethod(target, GET_POSITION);
        addRequirement(requirements, position);
        addRequirement(requirements, HostHandleBinder.publicMethod(target, GET_EULER_ANGLES));
        addRequirement(requirements, HostHandleBinder.publicMethod(target, GET_SCALE));
        final Class<?> vector = position.getReturnType();
        addRequirement(requirements, HostHandleBinder.publicMethod(vector, VECTOR_GET_X));
        addRequirement(requirements, HostHandleBinder.publicMethod(vector, VECTOR_GET_Y));
        addRequirement(requirements, HostHandleBinder.publicMethod(vector, VECTOR_GET_Z));
        final Method entity = HostHandleBinder.publicMethod(target, GET_ENTITY);
        addRequirement(requirements, entity);
        addRequirement(requirements, HostHandleBinder.publicMethod(entity.getReturnType(), GET_PARENT_ENTITY));
        addRequirement(requirements, HostHandleBinder.publicMethod(entity.getReturnType(), GET_TRANSFORM));
        addRequirement(requirements, HostHandleBinder.publicMethod(meshContainer, GET_MESH));
        addRequirement(requirements, HostHandleBinder.publicMethod(camera, GET_TRANSFORM));
        requirements.add(new Requirement(material, MATERIAL_SETUP, MATERIAL_SETUP_DESCRIPTOR));
        // The original product uses scalar accessors; the candidate uses backing arrays.
        // Verify all matrix method bodies, not just the new multiplication descriptor.
        requirements.add(new Requirement(matrix, MATRIX_INIT, MATRIX_INIT_DESC));
        for (Method method : HostHandleBinder.declaredMethods(matrix)) {
            addRequirement(requirements, method);
        }
        addRequirement(requirements, HostHandleBinder.publicMethod(product, PRODUCT_METHOD, matrix, matrix));

        final Map<Class<?>, List<Requirement>> requirementsByType = new LinkedHashMap<>();
        for (final Requirement requirement : requirements) {
            requirementsByType
                    .computeIfAbsent(requirement.type(), ignored -> new ArrayList<>())
                    .add(requirement);
        }
        for (final Class<?> requiredType : requirementsByType.keySet()) {
            VerifiedHookInstallerSupport.attestClassSource(
                    requiredType,
                    loader,
                    source,
                    "matrix dependency loader/source mismatch: " + requiredType.getName());
        }
        final Map<Class<?>, byte[]> captured = VerifiedHookInstallerSupport.captureLoadedBytes(
                instrumentation,
                requirementsByType.keySet(),
                "matrix dependency is not modifiable",
                "matrix class capture missing",
                "matrix inspection observer removal failed");
        try (var jarHandle = dev.turboism.mapping.verification.ArtifactJarSession.openJar(source)) {
            final JarFile jar = jarHandle.jar();
            final Map<Class<?>, byte[]> referenceBytesByType = new LinkedHashMap<>(requirementsByType.size() + 2);
            for (final var entry : requirementsByType.entrySet()) {
                final Class<?> requiredType = entry.getKey();
                final byte[] actual = captured.get(requiredType);
                if (actual == null) {
                    throw new IllegalStateException("matrix class capture missing: " + requiredType.getName());
                }
                final byte[] referenceBytes = readReferenceBytesOnce(jar, referenceBytesByType, requiredType);
                requireAll(requiredType, referenceBytes, entry.getValue(), actual);
            }
            final byte[] targetReferenceBytes = readReferenceBytesOnce(jar, referenceBytesByType, target);
            transformer = new MatrixScratchTransformer(
                    loader, source, Arrays.copyOf(targetReferenceBytes, targetReferenceBytes.length));
            final byte[] meshRendererReferenceBytes = readReferenceBytesOnce(jar, referenceBytesByType, meshRenderer);
            final byte[] lineRendererReferenceBytes = readReferenceBytesOnce(jar, referenceBytesByType, lineRenderer);
            renderTransformer = new RenderMatrixTransformer(
                    loader,
                    source,
                    Arrays.copyOf(meshRendererReferenceBytes, meshRendererReferenceBytes.length),
                    Arrays.copyOf(lineRendererReferenceBytes, lineRendererReferenceBytes.length));
            bridge = new MatrixScratchBridge(loader, admission);
        }
        dependencyGuard = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    Module module,
                    ClassLoader definingLoader,
                    String name,
                    Class<?> redefined,
                    ProtectionDomain domain,
                    byte[] bytes) {
                List<Body> bodies = dependencies.get(redefined);
                if (bodies == null) return null;
                try {
                    VerifiedHookInstallerSupport.attestClassSource(
                            redefined,
                            definingLoader,
                            source,
                            "matrix dependency loader/source mismatch: " + redefined.getName());
                    verifyBodies(redefined, bytes, bodies);
                } catch (Exception | LinkageError rejected) {
                    dependencyRejection.compareAndSet(null, rejected);
                    admission.set(false);
                }
                return null;
            }
        };
        targets.add(WeaveTarget.registeredOnly(dependencyGuard, dependencies.keySet()));
        targets.add(
                WeaveTarget.single(target, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        targets.add(new WeaveTarget(
                meshRenderer,
                renderTransformer,
                RenderMatrixTransformer.EXPECTED_MATCHES,
                renderTransformer::matches,
                renderTransformer::failure));
        targets.add(new WeaveTarget(
                lineRenderer,
                renderTransformer,
                RenderMatrixTransformer.EXPECTED_MATCHES,
                renderTransformer::matches,
                renderTransformer::failure));
        contract.requireUnchanged(source);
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
     * Declares every host class verified during constructor preparation and publish re-checks so
     * the phase pass can pre-capture their loaded bytes in a single batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature(), () -> true)
                || resolve(context).isEmpty()) {
            return List.of();
        }
        final ClassLoader loader = context.hostLoader();
        final var instrumentation = context.instrumentation();
        final Set<Class<?>> targets = new LinkedHashSet<>();
        final Class<?> target =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, MatrixScratchTransformer.OWNER);
        final Class<?> matrix =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, MatrixScratchTransformer.MATRIX);
        final Class<?> product =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, MatrixScratchTarget.PRODUCT_OWNER);
        final Class<?> meshContainer = VerifiedHookInstallerSupport.loadClassForPrecapture(
                loader, RenderMatrixTransformer.MESH_CONTAINER_OWNER);
        final Class<?> camera =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, RenderMatrixTransformer.CAMERA_OWNER);
        final Class<?> material =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, RenderMatrixTransformer.MATERIAL_OWNER);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, target);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, matrix);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, product);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, meshContainer);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, camera);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, material);
        if (target != null) {
            addMethodOwner(targets, instrumentation, target, GET_LOCAL_TO_PARENT);
            addMethodOwner(targets, instrumentation, target, GET_EULER_ANGLES);
            addMethodOwner(targets, instrumentation, target, GET_SCALE);
            try {
                final Method position = HostHandleBinder.publicMethod(target, GET_POSITION);
                VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, position.getDeclaringClass());
                final Class<?> vector = position.getReturnType();
                VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, vector);
                addMethodOwner(targets, instrumentation, vector, VECTOR_GET_X);
                addMethodOwner(targets, instrumentation, vector, VECTOR_GET_Y);
                addMethodOwner(targets, instrumentation, vector, VECTOR_GET_Z);
            } catch (NoSuchMethodException | LinkageError ignored) {
                // Bind handles missing methods fail-closed.
            }
            try {
                final Method entity = HostHandleBinder.publicMethod(target, GET_ENTITY);
                VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, entity.getDeclaringClass());
                final Class<?> entityType = entity.getReturnType();
                VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, entityType);
                addMethodOwner(targets, instrumentation, entityType, GET_PARENT_ENTITY);
                addMethodOwner(targets, instrumentation, entityType, GET_TRANSFORM);
            } catch (NoSuchMethodException | LinkageError ignored) {
                // Bind handles missing methods fail-closed.
            }
        }
        if (meshContainer != null) {
            addMethodOwner(targets, instrumentation, meshContainer, GET_MESH);
        }
        if (camera != null) {
            addMethodOwner(targets, instrumentation, camera, GET_TRANSFORM);
        }
        if (product != null && matrix != null) {
            try {
                VerifiedHookInstallerSupport.addPrecaptureClass(
                        targets,
                        instrumentation,
                        HostHandleBinder.publicMethod(product, PRODUCT_METHOD, matrix, matrix)
                                .getDeclaringClass());
            } catch (NoSuchMethodException | LinkageError ignored) {
                // Bind handles missing methods fail-closed.
            }
        }
        return targets;
    }

    private static void addMethodOwner(
            final Collection<Class<?>> targets,
            final java.lang.instrument.Instrumentation instrumentation,
            final Class<?> type,
            final String methodName) {
        try {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    instrumentation,
                    HostHandleBinder.publicMethod(type, methodName).getDeclaringClass());
        } catch (NoSuchMethodException | LinkageError ignored) {
            // Bind handles missing methods fail-closed.
        }
    }

    WeavePlan<ReviewedHostContract.Bound<String>> plan() {
        return WeavePlan.parallelPrepare((contract, source) -> List.copyOf(targets), this::unchanged);
    }

    /**
     * @return the hook's spec: the dependencies were verified and the restoration baseline captured by
     *     the constructor, so the plan only hands the two registrations over in the order the
     *     hand-rolled protocol used
     */
    private WeaveSpec<ReviewedHostContract.Bound<String>> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                FEATURE_NAME,
                VerifiedMatrixScratchInstaller::resolve,
                plan(),
                (contract, launch) -> BridgeLayer.of(this::publish, this::withdraw),
                new WeaveEffects<ReviewedHostContract.Bound<String>>() {
                    @Override
                    public void confirmed(final VerifiedInstall<ReviewedHostContract.Bound<String>> installed) {
                        arm();
                    }

                    @Override
                    public void withdrawn(final VerifiedInstall<ReviewedHostContract.Bound<String>> closing) {
                        // Disarm both the admission gate and bridge before restoring original bytecode.
                        admission.set(false);
                        bridge.deactivate();
                    }
                });
    }

    /**
     * @return the failure detail of a dependency body that changed after the constructor's preparation
     */
    private String unchanged(final List<WeaveTarget> targets) {
        final Throwable rejected = dependencyRejection.get();
        return rejected == null ? null : "dependencies changed during installation: " + rejected;
    }

    private static void addRequirement(final List<Requirement> requirements, final Method method) {
        requirements.add(new Requirement(
                method.getDeclaringClass(),
                method.getName(),
                MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                        .descriptorString()));
    }

    private static byte[] readReferenceBytesOnce(
            final JarFile jar, final Map<Class<?>, byte[]> referenceBytesByType, final Class<?> type) throws Exception {
        final byte[] existing = referenceBytesByType.get(type);
        if (existing != null) {
            return existing;
        }
        final byte[] bytes = VerifiedHookInstallerSupport.readReferenceBytes(
                jar, type, "matrix reference class missing: " + type.getName());
        referenceBytesByType.put(type, bytes);
        return bytes;
    }

    private void requireAll(
            final Class<?> type,
            final byte[] referenceBytes,
            final List<Requirement> typeRequirements,
            final byte[] actual) {
        if (actual == null) {
            throw new IllegalStateException("matrix class capture missing: " + type.getName());
        }
        final String owner = WeaveTarget.internalName(type);
        final ReviewedMethodShape.ClassShapes referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
        final ReviewedMethodShape.ClassShapes actualShapes = ReviewedMethodShape.inspectClass(actual, owner);
        final List<Body> bodies = new ArrayList<>(typeRequirements.size());
        for (final Requirement requirement : typeRequirements) {
            final List<String> expected = referenceShapes.read(requirement.name(), requirement.descriptor());
            if (expected == null || !expected.equals(actualShapes.read(requirement.name(), requirement.descriptor()))) {
                throw new IllegalStateException("matrix dependency body mismatch: " + owner + "." + requirement.name()
                        + requirement.descriptor());
            }
            bodies.add(new Body(requirement.name(), requirement.descriptor(), expected));
        }
        verifiedBytes.put(type, actual);
        dependencies.computeIfAbsent(type, ignored -> new ArrayList<>()).addAll(bodies);
    }

    private static void verifyBodies(final Class<?> type, final byte[] actual, final List<Body> bodies) {
        final String owner = type.getName().replace('.', '/');
        final ReviewedMethodShape.ClassShapes observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
        for (final Body body : bodies) {
            if (body.shape() == null || !body.shape().equals(observedShapes.read(body.name(), body.descriptor()))) {
                throw new IllegalStateException(
                        "matrix dependency body mismatch: " + owner + "." + body.name() + body.descriptor());
            }
        }
    }

    /**
     * Publishes the admission slot and re-verifies every live dependency, both before the first
     * transformer is registered: preparation can precede installation, so the bodies are checked again
     * against the definitions the host is running now.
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
        final Map<Class<?>, byte[]> recheck = VerifiedHookInstallerSupport.captureLoadedBytes(
                context.instrumentation(),
                dependencies.keySet(),
                "matrix dependency is not modifiable",
                "matrix class capture missing",
                "matrix inspection observer removal failed");
        for (final var dependency : dependencies.entrySet()) {
            final Class<?> type = dependency.getKey();
            final byte[] current = recheck.get(type);
            if (current == null) {
                throw new IllegalStateException("matrix class capture missing: " + type.getName());
            }
            if (!Arrays.equals(verifiedBytes.get(type), current)) {
                verifyBodies(type, current, dependency.getValue());
            }
        }
    }

    /** Disarms reuse and withdraws the admission slot, if this installation still owns it. */
    private void withdraw() {
        admission.set(false);
        bridge.close();
        final Properties installed = properties;
        if (installed == null) return;
        synchronized (installed) {
            if (installed.get(MatrixScratchTransformer.ADMISSION_PROPERTY) == admission) {
                HostSlotRegistry.remove(installed, MatrixScratchTransformer.ADMISSION_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.CALLBACK_PROPERTY) == bridge.callback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.CALLBACK_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY) == bridge.renderCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.RENDER_CALLBACK_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY) == bridge.sortingCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.SORTING_CALLBACK_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY) == bridge.sortBatchBeginCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.SORT_BATCH_END_PROPERTY) == bridge.sortBatchEndCallback()) {
                HostSlotRegistry.remove(installed, MatrixScratchBridge.SORT_BATCH_END_PROPERTY);
            }
            if (installed.get(MatrixScratchBridge.STATS_PROPERTY) == bridge.statistics()) {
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
     * Returns the immutable set of verified host dependency classes guarded by this installer.
     *
     * @return the guarded dependency classes
     */
    public Set<Class<?>> dependencyTypes() {
        return Set.copyOf(dependencies.keySet());
    }
}

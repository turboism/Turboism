package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTarget;
import dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTransformer;
import dev.turboism.adapter.cubism.optimization.shader.ShaderUniformTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationCallSiteTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationHookBridge;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationLifecycleTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationTarget;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
import dev.turboism.bootstrap.policy.HookEnvironment;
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
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarFile;

/**
 * Target-verified installation with an independently pinned JOGL artifact.
 *
 * <p>One shader-query class and the four lifecycle roles are prepared and attested here — in
 * registration order, shader query first — and then handed to {@link VerifiedInstall}, which publishes
 * the callbacks, registers every transformer, retransforms the five classes in one call, proves one
 * rewritten site per class and restores each of them on close. An installation or restoration
 * failure never becomes a silent success.</p>
 *
 * <p>The preparation stays in the constructor on purpose: the restored baseline of every class is the
 * definition this installer <em>observes</em>, which may already be composed by the shader-uniform or
 * glGetError-elision hook, so the JVM replays the upstream chain over the original bytes on close.</p>
 */
public final class VerifiedUniformLocationInstaller implements AutoCloseable {
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.uniform-location-cache";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** Each of the five transformers rewrites exactly one site; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /**
     * The shader query and the four lifecycle roles are all restored on close; pinned by
     * {@code WeaveSpecTest}.
     */
    public static final int EXPECTED_OWNERS = 5;

    private static final List<ReviewedHostContract.Candidate<Map<UniformLocationLifecycleTransformer.Role, String>>>
            CANDIDATES = ReviewedHostContract.candidatesWithMethods(
                    UniformLocationLifecycleTransformer.targetClasses(),
                    version -> {
                        final Map<UniformLocationLifecycleTransformer.Role, String> owners = new HashMap<>();
                        for (final var role : UniformLocationLifecycleTransformer.Role.values()) {
                            owners.put(role, role.ownerForVersion(version));
                        }
                        return Map.copyOf(owners);
                    },
                    version -> {
                        final String errorOwner =
                                UniformLocationLifecycleTransformer.Role.ERROR.ownerForVersion(version);
                        final List<ReviewedHostContract.MethodSignatureSpec> required = new ArrayList<>();
                        for (final var entry : UniformLocationLifecycleTransformer.Role.ERROR
                                .methods()
                                .entrySet()) {
                            required.add(new ReviewedHostContract.MethodSignatureSpec(
                                    errorOwner, entry.getKey(), entry.getValue()));
                        }
                        return List.copyOf(required);
                    });

    private final InstallContext context;
    private final UniformLocationHookBridge bridge;
    /** Registration order, which is load-bearing: the shader query first, then {@code Role.values()}. */
    private final List<WeaveTarget> targets = new ArrayList<>();

    private final boolean seamComposed;
    private boolean closed;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<Map<UniformLocationLifecycleTransformer.Role, String>>>
            handle = new VerifiedHookHandle<>(
                    () -> new IllegalStateException(VerifiedInstall.refusedMessage("uniform cache")));

    /**
     * Creates a new {@code VerifiedUniformLocationInstaller} instance.
     *
     * @param context the context
     * @throws Exception if the operation fails
     */
    public VerifiedUniformLocationInstaller(final InstallContext context) throws Exception {
        this.context = context;
        final Path artifact = context.artifact();
        final ClassLoader loader = context.hostLoader();
        final var contract =
                ReviewedHostContract.requireBound(ReviewedHostContract.resolve(artifact, CANDIDATES), "uniform cache");
        final String editorVersion = contract.sourceVersion();
        final HostArtifactDigest editor = HostArtifactDigestCache.cached(artifact);
        if (!ADMISSION.jvmCheck().admits(context.jvmFeature())
                || !context.instrumentation().isRetransformClassesSupported()) {
            throw new IllegalStateException("uniform cache requires JVM17+ retransformation");
        }
        final Path joglArtifact = VerifiedHookInstallerSupport.resolveBundledJoglArtifact(artifact);
        if (!Files.isRegularFile(joglArtifact)) {
            throw new IllegalArgumentException("uniform cache bundled JOGL artifact missing: " + joglArtifact);
        }
        bridge = new UniformLocationHookBridge(loader);
        Map<Class<?>, byte[]> observed = new HashMap<>();
        try (var cubismHandle = dev.turboism.mapping.verification.jar.ArtifactJarSession.openJar(artifact);
                var joglHandle = dev.turboism.mapping.verification.jar.ArtifactJarSession.openJar(joglArtifact)) {
            final JarFile cubism = cubismHandle.jar();
            final JarFile jogl = joglHandle.jar();
            verifyMutationInventory(jogl);
            final Class<?> shader = HostClassCache.load(
                    loader, VerifiedHookInstallerSupport.toBinaryName(UniformLocationCallSiteTransformer.OWNER), false);
            VerifiedHookInstallerSupport.attestClassSource(
                    shader, loader, artifact, "uniform dependency loader/source mismatch: " + shader.getName());
            final var roles = UniformLocationLifecycleTransformer.Role.values();
            final Class<?>[] roleTypes = new Class<?>[roles.length];
            final Path[] roleSources = new Path[roles.length];
            final ClassLoader[] roleLoaders = new ClassLoader[roles.length];
            final List<Class<?>> captureTargets = new ArrayList<>(roles.length + 4);
            captureTargets.add(shader);
            for (int index = 0; index < roles.length; index++) {
                final var role = roles[index];
                final Class<?> type = HostClassCache.load(
                        loader, VerifiedHookInstallerSupport.toBinaryName(role.ownerForVersion(editorVersion)), false);
                final Path source = role.programMutations() ? joglArtifact : artifact;
                final ClassLoader ownerLoader = role.programMutations() ? type.getClassLoader() : loader;
                VerifiedHookInstallerSupport.attestClassSource(
                        type, ownerLoader, source, "uniform dependency loader/source mismatch: " + type.getName());
                roleTypes[index] = type;
                roleSources[index] = source;
                roleLoaders[index] = ownerLoader;
                captureTargets.add(type);
            }
            final Class<?> glOwner = HostClassCache.load(loader, UniformLocationTarget.GL_OWNER, false);
            VerifiedHookInstallerSupport.attestClassSource(
                    glOwner,
                    glOwner.getClassLoader(),
                    artifact,
                    "uniform dependency loader/source mismatch: " + glOwner.getName());
            captureTargets.add(glOwner);
            final Class<?> glImplOwner = HostClassCache.load(loader, UniformLocationTarget.GL_IMPL_OWNER, false);
            VerifiedHookInstallerSupport.attestClassSource(
                    glImplOwner,
                    glImplOwner.getClassLoader(),
                    joglArtifact,
                    "uniform dependency loader/source mismatch: " + glImplOwner.getName());
            captureTargets.add(glImplOwner);
            final Class<?> contextOwner = HostClassCache.load(loader, UniformLocationTarget.CONTEXT_OWNER, false);
            VerifiedHookInstallerSupport.attestClassSource(
                    contextOwner,
                    contextOwner.getClassLoader(),
                    joglArtifact,
                    "uniform dependency loader/source mismatch: " + contextOwner.getName());
            captureTargets.add(contextOwner);
            observed.putAll(VerifiedHookInstallerSupport.captureLoadedBytes(
                    context.instrumentation(),
                    captureTargets,
                    "uniform target is not modifiable",
                    "uniform class capture absent",
                    null));
            final Map<Class<?>, byte[]> referenceBytesByType = new HashMap<>();
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType = new HashMap<>();
            final Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType = new HashMap<>();
            final byte[] before = observed.get(shader);
            final byte[] shaderReference = readReferenceBytesOnce(cubism, referenceBytesByType, shader);
            final List<String> composedQuery = composedQueryShape(loader, shaderReference);
            seamComposed = composedQuery != null;
            verify(
                    cubism,
                    shader,
                    before,
                    UniformLocationCallSiteTransformer.METHOD,
                    UniformLocationCallSiteTransformer.DESCRIPTOR,
                    composedQuery,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
            final UniformLocationCallSiteTransformer query =
                    new UniformLocationCallSiteTransformer(loader, artifact, shaderReference);
            if (composedQuery != null) {
                query.acceptComposedShape(
                        composedQuery,
                        ShaderUniformTransformer.BRIDGE_OWNER,
                        ShaderUniformTransformer.BRIDGE_LOOKUP,
                        ShaderUniformTransformer.BRIDGE_LOOKUP_DESCRIPTOR);
            }
            targets.add(WeaveTarget.single(shader, query, EXPECTED_MATCHES, query::matches, query::failure));
            for (int index = 0; index < roles.length; index++) {
                final var role = roles[index];
                final Class<?> type = roleTypes[index];
                final Path source = roleSources[index];
                final ClassLoader ownerLoader = roleLoaders[index];
                final byte[] actual = observed.get(type);
                final JarFile jar = role.programMutations() ? jogl : cubism;
                final byte[] roleReference = readReferenceBytesOnce(jar, referenceBytesByType, type);
                final Map<String, List<String>> composed =
                        composedShapes(roleReference, type, source, ownerLoader, role, editor);
                for (final var method : role.methods().entrySet()) {
                    verify(
                            jar,
                            type,
                            actual,
                            method.getKey(),
                            method.getValue(),
                            composed.get(method.getKey()),
                            referenceBytesByType,
                            referenceShapesByType,
                            observedShapesByType);
                }
                final UniformLocationLifecycleTransformer transformer = new UniformLocationLifecycleTransformer(
                        ownerLoader, source, roleReference, role, editorVersion);
                composed.forEach(transformer::acceptComposedShape);
                transformer.onRejection(bridge::retire);
                targets.add(WeaveTarget.single(
                        type, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
            }
            verifyDependency(
                    cubism,
                    artifact,
                    loader,
                    UniformLocationTarget.GL_OWNER,
                    UniformLocationTarget.GL_ACCESSOR,
                    UniformLocationTarget.GL_ACCESSOR_DESCRIPTOR,
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
            verifyDependency(
                    jogl,
                    joglArtifact,
                    loader,
                    UniformLocationTarget.GL_IMPL_OWNER,
                    UniformLocationTarget.CONTEXT_ACCESSOR,
                    UniformLocationTarget.CONTEXT_ACCESSOR_DESCRIPTOR,
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
            verifyDependency(
                    jogl,
                    joglArtifact,
                    loader,
                    UniformLocationTarget.CONTEXT_OWNER,
                    UniformLocationTarget.CURRENT_ACCESSOR,
                    UniformLocationTarget.CURRENT_ACCESSOR_DESCRIPTOR,
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
            verifyDependency(
                    jogl,
                    joglArtifact,
                    loader,
                    UniformLocationTarget.CONTEXT_OWNER,
                    UniformLocationTarget.SHARED_ACCESSOR,
                    UniformLocationTarget.BOOLEAN_ACCESSOR_DESCRIPTOR,
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
            verifyDependency(
                    jogl,
                    joglArtifact,
                    loader,
                    UniformLocationTarget.CONTEXT_OWNER,
                    UniformLocationTarget.CREATED_ACCESSOR,
                    UniformLocationTarget.BOOLEAN_ACCESSOR_DESCRIPTOR,
                    observed,
                    referenceBytesByType,
                    referenceShapesByType,
                    observedShapesByType);
        }
        contract.requireUnchanged(artifact);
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

    private static Optional<ReviewedHostContract.Bound<Map<UniformLocationLifecycleTransformer.Role, String>>> resolve(
            final InstallContext context) {
        final Path artifact = context.artifact();
        return ReviewedHostContract.resolve(artifact, CANDIDATES)
                        instanceof
                        ReviewedHostContract.Bound<Map<UniformLocationLifecycleTransformer.Role, String>> bound
                ? Optional.of(bound)
                : Optional.empty();
    }

    /**
     * Declares the shader, lifecycle role and GL/JOGL dependency classes verified during
     * constructor preparation so the phase pass can pre-capture their loaded bytes in a single
     * batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = environment.installContext();
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature(), () -> true)) {
            return List.of();
        }
        final Optional<ReviewedHostContract.Bound<Map<UniformLocationLifecycleTransformer.Role, String>>> resolved =
                resolve(context);
        if (resolved.isEmpty()) {
            return List.of();
        }
        final String editorVersion = resolved.get().sourceVersion();
        final ClassLoader loader = context.hostLoader();
        final var instrumentation = context.instrumentation();
        final Set<Class<?>> targets = new LinkedHashSet<>();
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                instrumentation,
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, UniformLocationCallSiteTransformer.OWNER));
        for (final var role : UniformLocationLifecycleTransformer.Role.values()) {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    instrumentation,
                    VerifiedHookInstallerSupport.loadClassForPrecapture(loader, role.ownerForVersion(editorVersion)));
        }
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                instrumentation,
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, UniformLocationTarget.GL_OWNER));
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                instrumentation,
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, UniformLocationTarget.GL_IMPL_OWNER));
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                instrumentation,
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, UniformLocationTarget.CONTEXT_OWNER));
        return targets;
    }

    WeavePlan<ReviewedHostContract.Bound<Map<UniformLocationLifecycleTransformer.Role, String>>> plan() {
        return WeavePlan.parallelPrepare((contract, source) -> List.copyOf(targets), WeavePlan.PostCheck.NONE);
    }

    /**
     * @return the hook's spec: the targets were attested and their restoration baselines captured by
     *     the constructor, so the plan only hands them over in registration order
     */
    private WeaveSpec<ReviewedHostContract.Bound<Map<UniformLocationLifecycleTransformer.Role, String>>> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "uniform location cache",
                VerifiedUniformLocationInstaller::resolve,
                plan(),
                (contract, launch) -> BridgeLayer.of(this::publish, bridge),
                WeaveEffects.none());
    }

    /** Confirms the attested mutation coverage and then publishes every owned slot. */
    private void publish() {
        bridge.confirmMutationCoverage();
        bridge.install();
    }

    /**
     * Executes {@code verifyMutationInventory}.
     *
     * @param jar the jar
     * @throws Exception if the operation fails
     */
    public static void verifyMutationInventory(JarFile jar) throws Exception {
        UniformLocationLifecycleTransformer.verifyMutationInventory(jar);
    }

    /**
     * Computes the exact method shape the reviewed shader-uniform rewrite leaves
     * on the official {@code preDraw_exe} body. That hook is registered
     * retransformation-incapable and owns the same query seam, so when it patched
     * this definition its output <em>is</em> the retransformation baseline this
     * installer observes. The shape is derived by running the shader hook's own
     * rewrite over the attested JAR reference, never by trusting the observed
     * bytes; a hook that did not patch this loader's definition, or a rewrite the
     * probe cannot reproduce, leaves the acceptance set empty and the strict
     * check unchanged.
     *
     * @return the composed shape, or {@code null} when nothing composed this seam
     */
    private static List<String> composedQueryShape(ClassLoader loader, byte[] reference) {
        if (!ShaderUniformTransformer.isPatched(loader, UniformLocationCallSiteTransformer.OWNER)) {
            return null;
        }
        return ShaderUniformTransformer.composedShape(reference);
    }

    /**
     * @return whether the shader query seam was admitted in its reviewed composed
     *     form, i.e. taken over from the shader-uniform hook
     */
    public boolean seamComposed() {
        return seamComposed;
    }

    private static byte[] readReferenceBytesOnce(
            final JarFile jar, final Map<Class<?>, byte[]> referenceBytesByType, final Class<?> type) throws Exception {
        final byte[] existing = referenceBytesByType.get(type);
        if (existing != null) {
            return existing;
        }
        final byte[] bytes = VerifiedHookInstallerSupport.readReferenceBytes(
                jar, type, "uniform reference class missing: " + type.getName());
        referenceBytesByType.put(type, bytes);
        return bytes;
    }

    private void verifyDependency(
            JarFile jar,
            Path source,
            ClassLoader lookupLoader,
            String name,
            String method,
            String descriptor,
            Map<Class<?>, byte[]> observed,
            Map<Class<?>, byte[]> referenceBytesByType,
            Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType,
            Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType)
            throws Exception {
        Class<?> type = HostClassCache.load(lookupLoader, name, false);
        VerifiedHookInstallerSupport.attestClassSource(
                type, type.getClassLoader(), source, "uniform dependency loader/source mismatch: " + type.getName());
        byte[] actual = observed.get(type);
        if (actual == null) {
            actual = VerifiedHookInstallerSupport.captureLoadedBytes(
                    context.instrumentation(),
                    type,
                    "uniform target is not modifiable: " + type.getName(),
                    "uniform class capture absent: " + type.getName());
            observed.put(type, actual);
        }
        verify(
                jar,
                type,
                actual,
                method,
                descriptor,
                null,
                referenceBytesByType,
                referenceShapesByType,
                observedShapesByType);
    }

    /**
     * Computes the exact method shapes the reviewed glGetError elision produces
     * on the official bodies, for the ERROR role only. The elision transform is
     * registered upstream of this one in the retransform chain, so when it is
     * installed the ERROR owner legitimately arrives already elided; the shape
     * is derived by running the elision's own probe over the attested JAR
     * reference, never by trusting the observed chain output. An elision that
     * is not installed, an unreviewed host artifact, or a shape the probe
     * cannot produce all leave the acceptance set empty — the strict check
     * stays fail-closed.
     */
    private static Map<String, List<String>> composedShapes(
            byte[] referenceBytes,
            Class<?> type,
            Path source,
            ClassLoader ownerLoader,
            UniformLocationLifecycleTransformer.Role role,
            HostArtifactDigest editor)
            throws Exception {
        if (role != UniformLocationLifecycleTransformer.Role.ERROR) return Map.of();
        var elision = GlGetErrorElisionTarget.of(editor);
        // The marker is keyed by the elision target's own owner; admitting the
        // composed shape also requires this role's class to be that owner.
        if (elision.isEmpty()
                || !elision.get().owner().equals(role.owner(editor))
                || !GlGetErrorElisionTransformer.isInstalled(
                        ownerLoader, elision.get().owner())) {
            return Map.of();
        }
        Map<String, List<String>> composed = new HashMap<>();
        for (var method : role.methods().entrySet()) {
            if (!elision.get().method().equals(method.getKey())
                    || !elision.get().descriptor().equals(method.getValue())) {
                continue;
            }
            List<String> shape = GlGetErrorElisionTransformer.composedShape(
                    ownerLoader, source, referenceBytes, elision.get(), type);
            if (shape != null) composed.put(method.getKey(), shape);
        }
        return composed;
    }

    private static void verify(
            JarFile jar,
            Class<?> type,
            byte[] actual,
            String name,
            String descriptor,
            List<String> composed,
            Map<Class<?>, byte[]> referenceBytesByType,
            Map<Class<?>, ReviewedMethodShape.ClassShapes> referenceShapesByType,
            Map<Class<?>, ReviewedMethodShape.ClassShapes> observedShapesByType)
            throws Exception {
        if (actual == null) {
            throw new IllegalStateException("uniform class capture absent: " + type.getName());
        }
        String owner = type.getName().replace('.', '/');
        ReviewedMethodShape.ClassShapes referenceShapes = referenceShapesByType.get(type);
        if (referenceShapes == null) {
            referenceShapes =
                    ReviewedMethodShape.inspectClass(readReferenceBytesOnce(jar, referenceBytesByType, type), owner);
            referenceShapesByType.put(type, referenceShapes);
        }
        ReviewedMethodShape.ClassShapes observedShapes = observedShapesByType.get(type);
        if (observedShapes == null) {
            observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
            observedShapesByType.put(type, observedShapes);
        }
        List<String> expected = referenceShapes.read(name, descriptor);
        List<String> observed = observedShapes.read(name, descriptor);
        if (expected == null || (!expected.equals(observed) && (composed == null || !composed.equals(observed)))) {
            throw new IllegalStateException("uniform dependency body mismatch: " + owner + "." + name);
        }
    }

    /**
     * Binds the hook and installs the weave through {@link VerifiedInstall}. The handle is kept before
     * the weave runs, so a failed installation can still prove the restoration of the classes it
     * rewrote.
     *
     * @throws IllegalStateException when the installer is closed or the artifact is not an admitted
     *     uniform-cache host
     * @throws Exception when registration, retransformation or the rewrite proof fails
     */
    public synchronized void install() throws Exception {
        if (closed) throw new IllegalStateException("uniform installer is closed");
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
}

package dev.turboism.bootstrap.installer;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionBridge;
import dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionTarget;
import dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionTransformer;
import dev.turboism.adapter.cubism.optimization.interpolation.MeshInterpolationTransformer;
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
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Exact native pure-accessor/consumer admission and verified restoration.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * contract table and its dependency-body proof. It requires Java 17 or newer.</p>
 */
public final class VerifiedWarpPositionProjectionInstaller implements VerifiedHookInstaller {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_HELPER_OVERLOAD_METHOD = hostSymbol("helperOverloadMethod");

    private static final String HOST_REFS_ACCESSOR_METHOD = hostSymbol("refsAccessorMethod");
    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.warp-position-projection";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The one consumer method this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final List<ReviewedHostContract.Candidate<String>> CANDIDATES =
            ReviewedHostContract.candidates(WarpPositionProjectionTransformer.targetClasses(), version -> HOOK_ID);

    static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC = new WeaveSpec<ReviewedHostContract.Bound<String>>(
            ADMISSION,
            "warp position projection",
            VerifiedWarpPositionProjectionInstaller::resolve,
            WeavePlan.parallelPrepare(VerifiedWarpPositionProjectionInstaller::targets, WeavePlan.PostCheck.NONE),
            (contract, context) -> {
                final WarpPositionProjectionBridge bridge = new WarpPositionProjectionBridge(
                        load(context, WarpPositionProjectionTarget.FORM_OWNER),
                        load(context, WarpPositionProjectionTarget.VECTOR_OWNER));
                return BridgeLayer.of(bridge::install, bridge);
            },
            WeaveEffects.none());

    private final InstallContext context;
    private final VerifiedHookHandle<ReviewedHostContract.Bound<String>> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("warp position projection")));

    /**
     * Creates a new {@code VerifiedWarpPositionProjectionInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedWarpPositionProjectionInstaller(final InstallContext context) {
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
     * Declares the form, vector, point-refs and helper classes (plus reflected declaring owners)
     * verified during installation so the phase pass can pre-capture their loaded bytes in a single
     * batch.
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
        final Class<?> form =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, WarpPositionProjectionTarget.FORM_OWNER);
        final Class<?> vector =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, WarpPositionProjectionTarget.VECTOR_OWNER);
        final Class<?> refs =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, WarpPositionProjectionTarget.REFS_OWNER);
        final Class<?> helper =
                VerifiedHookInstallerSupport.loadClassForPrecapture(loader, WarpPositionProjectionTarget.HELPER_OWNER);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, form);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, vector);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, refs);
        VerifiedHookInstallerSupport.addPrecaptureClass(targets, instrumentation, helper);
        if (form != null) {
            addMethodOwner(targets, instrumentation, form, "getPositions");
            addMethodOwner(targets, instrumentation, form, "getSource");
            addMethodOwner(targets, instrumentation, form, "get_source$cubism");
            addMethodOwner(targets, instrumentation, form, "getAllPointRef");
        }
        if (refs != null) {
            addMethodOwner(targets, instrumentation, refs, "getPos");
        }
        if (vector != null) {
            addMethodOwner(targets, instrumentation, vector, "setX", float.class);
            addMethodOwner(targets, instrumentation, vector, "setY", float.class);
        }
        if (helper != null && vector != null) {
            addMethodOwner(
                    targets,
                    instrumentation,
                    helper,
                    HOST_HELPER_OVERLOAD_METHOD,
                    float[].class,
                    int.class,
                    int.class,
                    vector,
                    int.class,
                    Object.class);
            addMethodOwner(
                    targets,
                    instrumentation,
                    helper,
                    HOST_HELPER_OVERLOAD_METHOD,
                    float[].class,
                    int.class,
                    int.class,
                    vector);
        }
        return targets;
    }

    private static void addMethodOwner(
            final Collection<Class<?>> targets,
            final java.lang.instrument.Instrumentation instrumentation,
            final Class<?> type,
            final String methodName,
            final Class<?>... parameterTypes) {
        try {
            VerifiedHookInstallerSupport.addPrecaptureClass(
                    targets,
                    instrumentation,
                    HostHandleBinder.publicMethod(type, methodName, parameterTypes)
                            .getDeclaringClass());
        } catch (NoSuchMethodException | LinkageError ignored) {
            // Bind handles missing methods fail-closed.
        }
    }

    private static Class<?> load(final InstallContext context, final String internalName) throws Exception {
        return HostClassCache.load(
                context.hostLoader(), VerifiedHookInstallerSupport.toBinaryName(internalName), false);
    }

    private static List<WeaveTarget> targets(
            final ReviewedHostContract.Bound<String> contract, final WeaveSource source) throws Exception {
        final Class<?> target = source.load(WarpPositionProjectionTransformer.TARGET);
        final byte[] referenceBytes = source.referenceBytes(target);
        List<String> composedShape = null;
        if (MeshInterpolationTransformer.OWNER.equals(WarpPositionProjectionTransformer.TARGET)) {
            try {
                composedShape = MeshInterpolationTransformer.composedShape(referenceBytes);
            } catch (RuntimeException ignored) {
                composedShape = null;
            }
        }
        final WarpPositionProjectionTransformer transformer = new WarpPositionProjectionTransformer(
                source.loader(), source.artifact(), referenceBytes, composedShape);
        final Class<?> form = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(WarpPositionProjectionTarget.FORM_OWNER),
                false);
        final Class<?> vector = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(WarpPositionProjectionTarget.VECTOR_OWNER),
                false);
        final Class<?> refs = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(WarpPositionProjectionTarget.REFS_OWNER),
                false);
        final Class<?> helper = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(WarpPositionProjectionTarget.HELPER_OWNER),
                false);
        final Method[] methods = new Method[] {
            HostHandleBinder.publicMethod(form, hostSymbol("warpDeformerForm.getPositions")),
            HostHandleBinder.publicMethod(form, hostSymbol("warpDeformerForm.getSource")),
            HostHandleBinder.publicMethod(form, hostSymbol("form.getSourceCubism")),
            HostHandleBinder.publicMethod(form, hostSymbol("warpDeformerForm.getAllPointRef")),
            HostHandleBinder.publicMethod(refs, hostSymbol("pointRef.getPos")),
            HostHandleBinder.publicMethod(vector, hostSymbol("gVector2.setX"), float.class),
            HostHandleBinder.publicMethod(vector, hostSymbol("gVector2.setY"), float.class),
            HostHandleBinder.publicMethod(
                    helper,
                    HOST_HELPER_OVERLOAD_METHOD,
                    float[].class,
                    int.class,
                    int.class,
                    vector,
                    int.class,
                    Object.class),
            HostHandleBinder.publicMethod(
                    helper, HOST_HELPER_OVERLOAD_METHOD, float[].class, int.class, int.class, vector)
        };
        final Set<Class<?>> dependencyOwners = new LinkedHashSet<>();
        for (final Method method : methods) {
            final Class<?> owner = method.getDeclaringClass();
            if (dependencyOwners.add(owner)) {
                VerifiedHookInstallerSupport.attestClassSource(
                        owner, source.loader(), source.artifact(), "warp dependency loader/source mismatch");
            }
        }
        if (dependencyOwners.add(vector)) {
            VerifiedHookInstallerSupport.attestClassSource(
                    vector, source.loader(), source.artifact(), "warp dependency loader/source mismatch");
        }
        if (dependencyOwners.add(refs)) {
            VerifiedHookInstallerSupport.attestClassSource(
                    refs, source.loader(), source.artifact(), "warp dependency loader/source mismatch");
        }
        final Map<Class<?>, byte[]> observed = new HashMap<>(VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                dependencyOwners,
                "warp dependency unmodifiable",
                "warp dependency inspection absent",
                null));
        for (final Method method : methods) {
            final Class<?> owner = method.getDeclaringClass();
            verifyMethod(
                    source,
                    owner,
                    method.getName(),
                    MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                            .descriptorString(),
                    observed);
        }
        verifyMethod(source, vector, "<init>", "(FF)V", observed);
        verifyMethod(source, vector, "<init>", "()V", observed);
        final Class<?> origin = HostHandleBinder.publicMethod(form, hostSymbol("warpDeformerForm.getSource"))
                .getReturnType();
        verifyMethod(
                source,
                refs,
                "<init>",
                MethodType.methodType(void.class, origin, int.class, form).descriptorString(),
                observed);
        verifyMethod(
                source,
                refs,
                HOST_REFS_ACCESSOR_METHOD,
                MethodType.methodType(void.class, form).descriptorString(),
                observed);
        verifyMethod(source, refs, HOST_REFS_ACCESSOR_METHOD, "()I", observed);
        contract.requireUnchanged(source.artifact());
        return List.of(
                WeaveTarget.single(target, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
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
                    "warp dependency unmodifiable",
                    "warp dependency inspection absent");
            observed.put(type, actual);
        }
        final String owner = WeaveTarget.internalName(type);
        final var expected = ReviewedMethodShape.read(source.referenceBytes(type), owner, name, descriptor);
        if (expected == null || !expected.equals(ReviewedMethodShape.read(actual, owner, name, descriptor))) {
            throw new IllegalStateException("warp dependency body changed: " + owner + "." + name);
        }
    }

    @Override
    public boolean admits(final InstallContext context) {
        return admitted(context.artifact(), context.policy(), true, context.jvmFeature());
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not an admitted warp-projection host
     * @throws Exception when registration, retransformation or the match proof fails
     */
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

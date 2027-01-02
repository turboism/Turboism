package dev.turboism.bootstrap.installer.warp;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionBridge;
import dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionTarget;
import dev.turboism.adapter.cubism.optimization.geometry.WarpPositionProjectionTransformer;
import dev.turboism.adapter.cubism.optimization.interpolation.MeshInterpolationTransformer;
import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
import dev.turboism.bootstrap.installer.VerifiedHookInstaller;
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
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.contract.HostBindingTable;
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
 * Exact native pure-accessor/consumer admission and verified restoration.
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's reviewed
 * contract table and its dependency-body proof. It requires Java 17 or newer.</p>
 */
public final class VerifiedWarpPositionProjectionInstaller implements VerifiedHookInstaller {
    private static final HostBindingTable.Table BINDINGS = HostBindingTable.load("warp-position-projection");
    private static final List<String> DEPENDENCY_BINDING_KEYS = List.of(
            "getPositions",
            "getSource",
            "getSourceCubism",
            "getAllPointRef",
            "refsGetPos",
            "vectorSetX",
            "vectorSetY",
            "helperInterpolate",
            "helperInterpolateLegacy");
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

    /** Declarative weave specification for this verified installer. */
    public static final WeaveSpec<ReviewedHostContract.Bound<String>> SPEC = new WeaveSpec<
            ReviewedHostContract.Bound<String>>(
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
        final InstallContext context = environment.installContext();
        if (!VerifiedInstall.admits(ADMISSION, context.policy(), true, context.jvmFeature(), () -> true)
                || resolve(context).isEmpty()) {
            return List.of();
        }
        final ClassLoader loader = context.hostLoader();
        final var instrumentation = context.instrumentation();
        final Set<Class<?>> targets = new LinkedHashSet<>();
        addPrecapture(targets, instrumentation, loader, WarpPositionProjectionTarget.FORM_OWNER);
        addPrecapture(targets, instrumentation, loader, WarpPositionProjectionTarget.VECTOR_OWNER);
        addPrecapture(targets, instrumentation, loader, WarpPositionProjectionTarget.REFS_OWNER);
        addPrecapture(targets, instrumentation, loader, WarpPositionProjectionTarget.HELPER_OWNER);
        for (final String bindingKey : DEPENDENCY_BINDING_KEYS) {
            final String owner = BINDINGS.bindingCandidates(bindingKey).get(0).owner();
            addPrecapture(targets, instrumentation, loader, owner);
        }
        return targets;
    }

    private static void addPrecapture(
            final Collection<Class<?>> targets,
            final java.lang.instrument.Instrumentation instrumentation,
            final ClassLoader loader,
            final String internalName) {
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets, instrumentation, VerifiedHookInstallerSupport.loadClassForPrecapture(loader, internalName));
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
        final Class<?> vector = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(WarpPositionProjectionTarget.VECTOR_OWNER),
                false);
        final Class<?> refs = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(WarpPositionProjectionTarget.REFS_OWNER),
                false);
        record DeclaredMethod(Class<?> owner, String name, String descriptor) {}
        final List<DeclaredMethod> methods = new ArrayList<>(DEPENDENCY_BINDING_KEYS.size());
        final Set<Class<?>> dependencyOwners = new LinkedHashSet<>();
        for (final String bindingKey : DEPENDENCY_BINDING_KEYS) {
            final HostBindingTable.BindingSpec candidate =
                    BINDINGS.bindingCandidates(bindingKey).get(0);
            final Class<?> owner = HostClassCache.load(
                    source.loader(), VerifiedHookInstallerSupport.toBinaryName(candidate.owner()), false);
            methods.add(new DeclaredMethod(owner, candidate.member(), candidate.descriptor()));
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
        for (final DeclaredMethod method : methods) {
            verifyMethod(source, method.owner(), method.name(), method.descriptor(), observed);
        }
        verifyMethod(source, vector, "<init>", "(FF)V", observed);
        verifyMethod(source, vector, "<init>", "()V", observed);
        final String getSourceDesc =
                BINDINGS.bindingCandidates("getSource").get(0).descriptor();
        final String originDesc = getSourceDesc.substring(getSourceDesc.indexOf(')') + 1);
        verifyMethod(
                source,
                refs,
                "<init>",
                "(" + originDesc + "IL" + WarpPositionProjectionTarget.FORM_OWNER + ";)V",
                observed);
        verifyMethod(
                source,
                refs,
                HOST_REFS_ACCESSOR_METHOD,
                "(L" + WarpPositionProjectionTarget.FORM_OWNER + ";)V",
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

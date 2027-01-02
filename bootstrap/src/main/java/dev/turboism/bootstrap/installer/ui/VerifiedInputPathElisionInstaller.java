package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionBridge;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTarget;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTransformer;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.ReviewedTargetContractSupport;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, dependency verification and restoration for the input-path elision transform,
 * in its validation and production modes. One host class is rewritten —
 * {@code com/live2d/ui/CWidget}, inside {@code requestFocus()V} and
 * {@code setCursor(Lcom/live2d/type/CCursor;)V}. The bridge reads
 * {@code CWidget.getJComponent()} and {@code CCursor.getJCursor()}; every such
 * dependency body is verified against the official artifact before any rewrite.
 * On close {@link VerifiedInstall} removes the transformer and retransforms the
 * class so the JVM restores its original definition.
 *
 * <p>Composition: the transform touches only {@code ui/CWidget}; the
 * upload-elision transform targets {@code mesh/a/*}, the glGetError elision
 * {@code shader/A.a(GL,String,Z)} and the uniform-location hooks
 * {@code shader/*} plus JOGL classes — disjoint owners, so this experiment
 * coexists with all of them.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}. The validation mode never consults the
 * startup policy — the harness owns its gate — while the production mode keeps the kill switch.</p>
 */
public final class VerifiedInputPathElisionInstaller implements AutoCloseable {

    /** Startup hook id used by the safe-mode / disabledHooks policy. */
    public static final String HOOK_ID = "cubism.render.input-path-elision";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17);

    /** The validation-mode row: the harness's system property is the only switch. */
    private static final Admission VALIDATION_ADMISSION =
            new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    /** The one rewritten entry method; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private static final List<ReviewedHostContract.Candidate<Object>> CANDIDATES =
            ReviewedTargetContractSupport.candidates(
                    InputPathElisionTarget::forReviewedVersion,
                    List.of(InputPathElisionTarget.OWNER, InputPathElisionTarget.CURSOR_OWNER),
                    List.of(
                            new ReviewedHostContract.MethodSignatureSpec(
                                    InputPathElisionTarget.OWNER,
                                    InputPathElisionTarget.FOCUS_METHOD,
                                    InputPathElisionTarget.FOCUS_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    InputPathElisionTarget.OWNER,
                                    InputPathElisionTarget.CURSOR_METHOD,
                                    InputPathElisionTarget.CURSOR_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    InputPathElisionTarget.OWNER,
                                    InputPathElisionTarget.COMPONENT_METHOD,
                                    InputPathElisionTarget.COMPONENT_DESCRIPTOR),
                            new ReviewedHostContract.MethodSignatureSpec(
                                    InputPathElisionTarget.CURSOR_OWNER,
                                    InputPathElisionTarget.CURSOR_ACCESSOR,
                                    InputPathElisionTarget.CURSOR_ACCESSOR_DESCRIPTOR)),
                    HOOK_ID);

    /**
     * Admits a host archive whose target classes and method signatures match a reviewed contract.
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
                ADMISSION, config, requested, jvm, () -> ReviewedTargetContractSupport.resolved(artifact, CANDIDATES));
    }

    /**
     * Digest-keyed admission overload retained for parity matrix tests.
     *
     * @param digest the digest
     * @param config the config
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(
            final HostArtifactDigest digest,
            final RuntimeStartupConfig config,
            final boolean requested,
            final Runtime.Version jvm) {
        return VerifiedInstall.admits(
                ADMISSION,
                config,
                requested,
                jvm.feature(),
                () -> InputPathElisionTarget.of(digest).isPresent());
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
        return VerifiedInstall.admitsLaunch(ADMISSION, context, VerifiedInputPathElisionInstaller::resolve);
    }

    private final InstallContext context;
    private InputPathElisionBridge bridge;
    private final VerifiedHookHandle<InputPathElisionTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("input path elision")));

    /**
     * Creates a new {@code VerifiedInputPathElisionInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedInputPathElisionInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        this(InstallContext.of(instrumentation, artifact, loader));
    }

    /**
     * Creates a new {@code VerifiedInputPathElisionInstaller} instance.
     *
     * @param context the context
     */
    public VerifiedInputPathElisionInstaller(final InstallContext context) {
        this.context = context;
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<InputPathElisionTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedInputPathElisionInstaller::targets, VerifiedInputPathElisionInstaller::sitesProven);

    private WeaveSpec<InputPathElisionTarget> spec(final boolean production) {
        return new WeaveSpec<InputPathElisionTarget>(
                production ? ADMISSION : VALIDATION_ADMISSION,
                "input path elision",
                VerifiedInputPathElisionInstaller::resolve,
                PLAN,
                (target, launch) -> {
                    bridge = new InputPathElisionBridge(launch.hostLoader());
                    return BridgeLayer.of(() -> bridge.install(production), bridge);
                },
                WeaveEffects.none());
    }

    private static Optional<InputPathElisionTarget> resolve(final InstallContext context) {
        return ReviewedTargetContractSupport.resolveTarget(
                context, CANDIDATES, InputPathElisionTarget::forReviewedVersion);
    }

    /**
     * Declares the widget and cursor classes verified during installation so the phase pass can
     * pre-capture their loaded bytes in a single batch.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = environment.installContext();
        final boolean validation = NativeOptimizationPolicy.validationMode(InputPathElisionTransformer.ENABLE_PROPERTY);
        final Admission admission = validation ? VALIDATION_ADMISSION : ADMISSION;
        if (!VerifiedInstall.admits(admission, context.policy(), true, context.jvmFeature(), () -> true)
                || resolve(context).isEmpty()) {
            return List.of();
        }
        final List<Class<?>> targets = new ArrayList<>(2);
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(
                        context.hostLoader(), InputPathElisionTarget.OWNER));
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(
                        context.hostLoader(), InputPathElisionTarget.CURSOR_OWNER));
        return targets;
    }

    private static List<WeaveTarget> targets(final InputPathElisionTarget target, final WeaveSource source)
            throws Exception {
        final Class<?> entry = source.load(InputPathElisionTarget.OWNER);
        final Class<?> cursor = source.load(InputPathElisionTarget.CURSOR_OWNER);
        final byte[] entryReference = source.referenceBytes(entry);
        final byte[] cursorReference = source.referenceBytes(cursor);
        final InputPathElisionTransformer transformer =
                new InputPathElisionTransformer(source.loader(), source.artifact(), entryReference);
        final Map<Class<?>, byte[]> observed = VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                List.of(entry, cursor),
                "input path elision class unmodifiable",
                "input path elision dependency inspection absent",
                null);
        verify(
                entry,
                entryReference,
                observed.get(entry),
                InputPathElisionTarget.OWNER,
                InputPathElisionTarget.COMPONENT_METHOD,
                InputPathElisionTarget.COMPONENT_DESCRIPTOR);
        verify(
                cursor,
                cursorReference,
                observed.get(cursor),
                InputPathElisionTarget.CURSOR_OWNER,
                InputPathElisionTarget.CURSOR_ACCESSOR,
                InputPathElisionTarget.CURSOR_ACCESSOR_DESCRIPTOR);
        return List.of(
                WeaveTarget.single(entry, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    private static void verify(
            final Class<?> type,
            final byte[] referenceBytes,
            final byte[] actual,
            final String owner,
            final String method,
            final String descriptor) {
        if (actual == null) {
            throw new IllegalStateException("input path elision dependency inspection absent: " + type.getName());
        }
        final ReviewedMethodShape.ClassShapes referenceShapes = ReviewedMethodShape.inspectClass(referenceBytes, owner);
        final ReviewedMethodShape.ClassShapes observedShapes = ReviewedMethodShape.inspectClass(actual, owner);
        final List<String> expected = referenceShapes.read(method, descriptor);
        if (expected == null || !expected.equals(observedShapes.read(method, descriptor))) {
            throw new IllegalStateException("input path elision dependency body mismatch: " + owner + "." + method);
        }
    }

    /** The experiment injects exactly two consult sites, one per rewritten method. */
    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites =
                targets.get(0).transformer(InputPathElisionTransformer.class).sites();
        return sites == 2 ? null : "sites=" + sites;
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        install(false);
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @param production whether the bridge arms its consult immediately and the kill switch applies
     * @throws IllegalStateException when the artifact is not a reviewed input-path host
     * @throws Exception when registration, retransformation or the proof fails
     */
    public synchronized void install(final boolean production) throws Exception {
        handle.installOnceWoven(() -> VerifiedInstall.bind(spec(production), context));
    }

    /**
     * Injected consult count for the install marker log.
     *
     * @return the result
     */
    public int sites() {
        return handle.get()
                .targets()
                .get(0)
                .transformer(InputPathElisionTransformer.class)
                .sites();
    }

    @Override
    public synchronized void close() {
        if (!handle.bound()) return;
        final Map<String, Long> stats = bridge.snapshot();
        try {
            handle.close();
        } catch (RuntimeException | Error failure) {
            log(stats, false);
            throw failure;
        }
        log(stats, handle.restored());
    }

    private static void log(final Map<String, Long> stats, final boolean restored) {
        RuntimeDiagnostics.info("bootstrap", "TURBOISM_INPUT_PATH closed" + report(stats) + " restored=" + restored);
    }

    /** Per-site counters for the close marker; gauges stay absolute. */
    private static String report(final Map<String, Long> stats) {
        return " focusCalls=" + stats.get("focusCalls")
                + " focusElided=" + stats.get("focusElided")
                + " focusPassed=" + stats.get("focusPassed")
                + " cursorCalls=" + stats.get("cursorCalls")
                + " cursorElided=" + stats.get("cursorElided")
                + " cursorPassed=" + stats.get("cursorPassed")
                + " observerFailures=" + stats.get("observerFailures");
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

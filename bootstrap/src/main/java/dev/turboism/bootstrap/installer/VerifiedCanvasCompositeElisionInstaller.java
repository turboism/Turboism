package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.ReviewedMethodShape;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionBridge;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTarget;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTransformer;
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
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, dependency verification and restoration for the test-only
 * canvas-composite elision experiment. Two classes are rewritten by one transformer —
 * {@code javax/swing/RepaintManager$PaintManager} (bootstrap-loaded
 * java.desktop class, attested against the running VM's own jrt bytes) and
 * {@code com/formdev/flatlaf/ui/FlatPanelUI} (FlatLaf JAR beside the host
 * artifact, host class loader, code-source pinned). The JDK caller
 * {@code RepaintManager.paint(...)} is shape-verified as a dependency because
 * the elision relies on its direct-paint fallback. On close {@link VerifiedInstall} removes the
 * transformer and retransforms both classes so the JVM restores their original definitions.
 *
 * <p>Composition: this transform touches java.desktop and flatlaf classes
 * only — disjoint from the host-jar ({@code ui/CWidget}), mesh and shader
 * targets of the other experiments.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}. Its admission row never consults the
 * startup policy — the sole switch is {@code -Dturboism.validation.canvasCompositeElision=true} — and
 * its reference bytes come from the running VM and the FlatLaf jar rather than from the admitted
 * Editor artifact, so the target factory does its own loading and attestation.</p>
 */
public final class VerifiedCanvasCompositeElisionInstaller implements AutoCloseable {

    /** The admission row this hook froze: no kill switch of its own, JVM17+ for the flatlaf entry. */
    public static final Admission ADMISSION =
            new Admission("TURBOISM_CANVAS_COMPOSITE", PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    /** The transformer's matched sites across both rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 2;

    /** The close proof restores both rewritten classes; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 2;

    private static final String PAINT_JRT = "/modules/java.desktop/javax/swing/RepaintManager$PaintManager.class";
    private static final String PAINT_CALLER_JRT = "/modules/java.desktop/javax/swing/RepaintManager.class";

    private final InstallContext context;
    private CanvasCompositeElisionBridge bridge;
    private final VerifiedHookHandle<CanvasCompositeElisionTarget> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("canvas composite elision")));

    /**
     * Creates a new {@code VerifiedCanvasCompositeElisionInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedCanvasCompositeElisionInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        context = InstallContext.of(instrumentation, artifact, loader);
    }

    private static Optional<CanvasCompositeElisionTarget> resolve(final InstallContext context) throws Exception {
        return context.hostProfile(CanvasCompositeElisionTarget::of, CanvasCompositeElisionTarget::forReviewedVersion);
    }

    /**
     * Declares the JDK fallback caller class verified during installation so the phase pass can
     * pre-capture its loaded bytes alongside sibling hooks.
     * @param environment the environment
     * @return the result
     */
    public static Collection<Class<?>> precaptureTargets(final HookEnvironment environment) {
        final InstallContext context = InstallContext.of(environment);
        try {
            if (resolve(context).isEmpty()) {
                return List.of();
            }
        } catch (Exception unavailable) {
            return List.of();
        }
        final List<Class<?>> targets = new ArrayList<>(1);
        VerifiedHookInstallerSupport.addPrecaptureClass(
                targets,
                context.instrumentation(),
                VerifiedHookInstallerSupport.loadClassForPrecapture(
                        null, CanvasCompositeElisionTarget.PAINT_CALLER_OWNER));
        return targets;
    }

    static final WeavePlan<CanvasCompositeElisionTarget> PLAN = WeavePlan.parallelPrepare(
            VerifiedCanvasCompositeElisionInstaller::targets, VerifiedCanvasCompositeElisionInstaller::sitesProven);

    private WeaveSpec<CanvasCompositeElisionTarget> spec(final boolean production) {
        return new WeaveSpec<CanvasCompositeElisionTarget>(
                ADMISSION,
                "canvas composite elision",
                VerifiedCanvasCompositeElisionInstaller::resolve,
                PLAN,
                (contract, launch) -> {
                    bridge = new CanvasCompositeElisionBridge(launch.hostLoader());
                    return BridgeLayer.of(() -> bridge.install(production), bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final CanvasCompositeElisionTarget contract, final WeaveSource source)
            throws Exception {
        final Path flatlaf = flatlafArtifact(source.artifact());
        final byte[] paintReference = jrt(PAINT_JRT);
        final byte[] fillReference;
        try (var jar = new java.util.jar.JarFile(flatlaf.toFile())) {
            fillReference = jar.getInputStream(jar.getJarEntry("com/formdev/flatlaf/ui/FlatPanelUI.class"))
                    .readAllBytes();
        }
        final Class<?> paintClass = HostClassCache.load(
                null, VerifiedHookInstallerSupport.toBinaryName(CanvasCompositeElisionTarget.PAINT_OWNER), false);
        VerifiedHookInstallerSupport.attestJdkClass(
                paintClass, "canvas composite elision JDK target attestation failed: " + paintClass.getName());
        final Class<?> fillClass = HostClassCache.load(
                source.loader(),
                VerifiedHookInstallerSupport.toBinaryName(CanvasCompositeElisionTarget.FILL_OWNER),
                false);
        VerifiedHookInstallerSupport.attestClassSource(
                fillClass,
                source.loader(),
                flatlaf,
                "canvas composite elision dependency loader/source mismatch: " + fillClass.getName());
        final CanvasCompositeElisionTransformer transformer =
                new CanvasCompositeElisionTransformer(source.loader(), flatlaf, paintReference, fillReference);
        verifyCaller(source);
        return List.of(
                new WeaveTarget(paintClass, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure),
                new WeaveTarget(fillClass, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    /**
     * The elision relies on the JDK's direct-paint fallback: verify the caller's shape so a JDK
     * without it is refused.
     */
    private static void verifyCaller(final WeaveSource source) throws Exception {
        final byte[] caller = jrt(PAINT_CALLER_JRT);
        final ReviewedMethodShape.ClassShapes expectedShapes =
                ReviewedMethodShape.inspectClass(caller, CanvasCompositeElisionTarget.PAINT_CALLER_OWNER);
        final List<String> expected = expectedShapes.read(
                CanvasCompositeElisionTarget.PAINT_CALLER_METHOD, CanvasCompositeElisionTarget.PAINT_CALLER_DESCRIPTOR);
        final Class<?> callerClass = HostClassCache.load(
                null,
                VerifiedHookInstallerSupport.toBinaryName(CanvasCompositeElisionTarget.PAINT_CALLER_OWNER),
                false);
        VerifiedHookInstallerSupport.attestJdkClass(
                callerClass, "canvas composite elision JDK target attestation failed: " + callerClass.getName());
        final byte[] actual = VerifiedHookInstallerSupport.captureLoadedBytes(
                source.instrumentation(),
                callerClass,
                "canvas composite elision class unmodifiable: " + callerClass.getName(),
                "canvas composite elision inspection absent: " + callerClass.getName());
        final ReviewedMethodShape.ClassShapes observedShapes =
                ReviewedMethodShape.inspectClass(actual, CanvasCompositeElisionTarget.PAINT_CALLER_OWNER);
        if (expected == null
                || !expected.equals(observedShapes.read(
                        CanvasCompositeElisionTarget.PAINT_CALLER_METHOD,
                        CanvasCompositeElisionTarget.PAINT_CALLER_DESCRIPTOR))) {
            throw new IllegalStateException("canvas composite elision fallback caller mismatch: "
                    + CanvasCompositeElisionTarget.PAINT_CALLER_OWNER);
        }
    }

    /** The experiment injects exactly two consult sites, one per rewritten entry. */
    private static String sitesProven(final List<WeaveTarget> targets) {
        final int sites = targets.get(0)
                .transformer(CanvasCompositeElisionTransformer.class)
                .sites();
        return sites == 2 ? null : "sites=" + sites;
    }

    private static Path flatlafArtifact(final Path artifact) throws Exception {
        final Path lib = artifact.toAbsolutePath().normalize().getParent();
        try (var stream = Files.list(lib)) {
            final List<Path> matches = stream.filter(p -> {
                        final String name = p.getFileName().toString();
                        return name.startsWith("flatlaf-")
                                && name.endsWith(".jar")
                                && !name.startsWith("flatlaf-extras");
                    })
                    .sorted()
                    .toList();
            if (matches.size() != 1) {
                throw new IllegalStateException(
                        "canvas composite elision requires exactly one flatlaf jar: " + matches);
            }
            return matches.get(0).toAbsolutePath().normalize();
        }
    }

    private static byte[] jrt(final String path) throws Exception {
        return Files.readAllBytes(FileSystems.getFileSystem(URI.create("jrt:/")).getPath(path));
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
     * @param production whether the bridge arms its consult immediately
     * @throws IllegalStateException when the artifact is not a reviewed canvas-composite host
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
                .transformer(CanvasCompositeElisionTransformer.class)
                .sites();
    }

    @Override
    public synchronized void close() {
        if (!handle.bound()) return;
        final Map<String, Long> stats = bridge.snapshot();
        try {
            handle.close();
        } catch (RuntimeException | Error failure) {
            RuntimeDiagnostics.info(
                    "bootstrap", "TURBOISM_CANVAS_COMPOSITE closed" + report(stats) + " restored=false");
            throw failure;
        }
        RuntimeDiagnostics.info(
                "bootstrap", "TURBOISM_CANVAS_COMPOSITE closed" + report(stats) + " restored=" + handle.restored());
    }

    /** Per-site counters for the close marker; gauges stay absolute. */
    private static String report(final Map<String, Long> stats) {
        return " paintCalls=" + stats.get("paintCalls")
                + " paintElided=" + stats.get("paintElided")
                + " paintPassed=" + stats.get("paintPassed")
                + " fillCalls=" + stats.get("fillCalls")
                + " fillElided=" + stats.get("fillElided")
                + " fillPassed=" + stats.get("fillPassed")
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

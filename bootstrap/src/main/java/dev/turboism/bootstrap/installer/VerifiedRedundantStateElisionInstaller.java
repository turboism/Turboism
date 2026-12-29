package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionBridge;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTarget;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTransformer;
import dev.turboism.bootstrap.Admission;
import dev.turboism.bootstrap.BridgeLayer;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Verifies and installs redundant GL state elision on bundled JOGL {@code GL4bcImpl}.
 *
 * <p>Admission requires a regular JOGL archive, matching {@code CodeSource} attestation, and exact
 * pre-rewrite bytecode verification in {@link RedundantStateElisionTransformer}. Closing removes
 * the transformer and retransforms {@code GL4bcImpl} to restore its original definition.</p>
 */
public final class VerifiedRedundantStateElisionInstaller implements AutoCloseable {

    /** The admission row this hook froze: no kill switch of its own, no JVM predicate. */
    public static final Admission ADMISSION = new Admission("TURBOISM_STATE_ELISION", PolicyCheck.SKIP, JvmCheck.ANY);

    /** The one JOGL class target this hook rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 1;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private final InstallContext context;
    private RedundantStateElisionBridge bridge;
    private final VerifiedHookHandle<Path> handle =
            new VerifiedHookHandle<>(() -> new IllegalArgumentException("state elision bundled JOGL artifact missing"));
    private boolean installed;

    /**
     * Creates a new {@code VerifiedRedundantStateElisionInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedRedundantStateElisionInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        this.context = InstallContext.of(instrumentation, artifact, loader);
    }

    static final WeavePlan<Path> PLAN =
            WeavePlan.parallelPrepare(VerifiedRedundantStateElisionInstaller::targets, WeavePlan.PostCheck.NONE);

    private WeaveSpec<Path> spec() {
        return new WeaveSpec<>(
                ADMISSION,
                "state elision",
                VerifiedRedundantStateElisionInstaller::resolve,
                PLAN,
                (jogl, launch) -> {
                    bridge = new RedundantStateElisionBridge();
                    return BridgeLayer.of(bridge::install, bridge::uninstall);
                },
                new WeaveEffects<>() {
                    @Override
                    public void confirmed(final VerifiedInstall<Path> installedHook) {
                        final RedundantStateElisionTransformer transformer =
                                installedHook.targets().get(0).transformer(RedundantStateElisionTransformer.class);
                        for (final var site : transformer.invalidatorNames().entrySet()) {
                            bridge.tracker().registerInvalidator(site.getKey(), site.getValue());
                        }
                    }
                });
    }

    private static Optional<Path> resolve(final InstallContext context) {
        final Path jogl = VerifiedHookInstallerSupport.resolveBundledJoglArtifact(context.artifact());
        return Files.isRegularFile(jogl) ? Optional.of(jogl) : Optional.empty();
    }

    private static List<WeaveTarget> targets(final Path jogl, final WeaveSource source) throws Exception {
        final Class<?> entry = HostClassCache.load(
                source.loader(), VerifiedHookInstallerSupport.toBinaryName(RedundantStateElisionTarget.OWNER), false);
        VerifiedHookInstallerSupport.attestClassSource(
                entry, entry.getClassLoader(), jogl, "state elision loader/source mismatch: " + entry.getName());
        final byte[] reference;
        try (var jarHandle = dev.turboism.mapping.verification.ArtifactJarSession.openJar(jogl)) {
            reference = VerifiedHookInstallerSupport.readReferenceBytes(
                    jarHandle.jar(), entry, "state elision reference class missing");
        }
        final RedundantStateElisionTransformer transformer =
                new RedundantStateElisionTransformer(entry.getClassLoader(), jogl, reference);
        return List.of(
                WeaveTarget.single(entry, transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (installed) return;
        handle.installOnceWoven(() -> VerifiedInstall.bind(spec(), context));
        installed = true;
    }

    /**
     * Total instrumented methods (tracked + invalidators) of the last rewrite.
     *
     * @return the result
     */
    public int sites() {
        return handle.get()
                .targets()
                .get(0)
                .transformer(RedundantStateElisionTransformer.class)
                .sites();
    }

    @Override
    public synchronized void close() {
        if (!handle.bound()) {
            RuntimeDiagnostics.info("bootstrap", "TURBOISM_STATE_ELISION closed installed=false");
            return;
        }
        final Map<String, Long> stats = bridge.tracker().snapshot(false);
        try {
            handle.close();
        } catch (RuntimeException | Error failure) {
            RuntimeDiagnostics.info(
                    "bootstrap",
                    "TURBOISM_STATE_ELISION closed " + report(stats) + " restored=false reason=" + failure);
            throw failure;
        }
        installed = false;
        RuntimeDiagnostics.info(
                "bootstrap", "TURBOISM_STATE_ELISION closed " + report(stats) + " restored=" + handle.restored());
    }

    /** Per-method elision counters plus invalidation and clear diagnostics. */
    private static String report(final Map<String, Long> stats) {
        final StringBuilder line = new StringBuilder();
        stats.forEach((key, value) -> line.append(key).append('=').append(value).append(' '));
        return line.toString().trim();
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

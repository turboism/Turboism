package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionBridge;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTarget;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTransformer;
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

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<Path> PLAN =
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
        final byte[] reference = source.referenceBytes(RedundantStateElisionTarget.OWNER, jogl);
        final RedundantStateElisionTransformer transformer =
                new RedundantStateElisionTransformer(source.loader(), jogl, reference);
        return List.of(source.target(
                RedundantStateElisionTarget.OWNER,
                jogl,
                transformer,
                EXPECTED_MATCHES,
                transformer::matches,
                transformer::failure));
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

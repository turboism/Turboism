package dev.turboism.bootstrap.installer.render;

import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskDeduplicationBridge;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskDeduplicationTarget;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskDeduplicationTransformer;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskScissorBridge;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedHookHandle;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exact admission, weaving and restoration for the zero-quality-loss clipping-mask
 * deduplication optimization.
 *
 * <p>One reviewed render-system class is rewritten at the three mask-pass call sites; on close
 * {@link VerifiedInstall} removes the transformer and retransforms the class so the JVM restores its
 * original definition. The scissor-limited clear sub-mode rides the dedupe weave, so it is reported
 * from {@link WeaveEffects}: only once the weave is proven, and withdrawn before restoration.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}; this class keeps the hook's own two bridges
 * and the sub-mode decision it owns.</p>
 */
public final class VerifiedClipMaskDeduplicationInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.render.clip-mask-dedupe";

    /** The admission row this hook froze: the contributor's preference is the only switch. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.ANY);

    /** Mask-pass call sites the one transformer rewrites; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_MATCHES = 3;

    /** The close proof restores the one rewritten class; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 1;

    private final InstallContext context;
    private volatile ClipMaskDeduplicationBridge bridge;
    private volatile ClipMaskScissorBridge scissorBridge;
    private volatile String scissorFailure;
    /** True while the scissor sub-mode is reported as installed, so closing reports itself. */
    private volatile boolean scissorReported;

    private volatile boolean weaveConfirmed;

    private final VerifiedHookHandle<String> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("clip mask dedupe")));

    /**
     * Creates a new {@code VerifiedClipMaskDeduplicationInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedClipMaskDeduplicationInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        context = InstallContext.of(instrumentation, artifact, loader);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<String> PLAN =
            WeavePlan.parallelPrepare(VerifiedClipMaskDeduplicationInstaller::targets, WeavePlan.PostCheck.NONE);

    /**
     * @return the hook's spec, whose bridge publishes the dedupe slots and then the scissor sub-mode's,
     *     and whose side effects report the sub-mode from the point where this installer decides it
     */
    private WeaveSpec<String> spec() {
        return new WeaveSpec<String>(
                ADMISSION,
                "clip mask dedupe",
                VerifiedClipMaskDeduplicationInstaller::resolve,
                PLAN,
                (version, launch) -> {
                    bridge = new ClipMaskDeduplicationBridge(launch.hostLoader(), version);
                    try {
                        scissorBridge = new ClipMaskScissorBridge(launch.hostLoader(), version);
                    } catch (Exception | LinkageError refused) {
                        scissorFailure = refused.toString();
                    }
                    bridge.attachScissorBridge(scissorBridge);
                    return BridgeLayer.of(this::publish, this::withdraw);
                },
                new WeaveEffects<String>() {
                    @Override
                    public void confirmed(final VerifiedInstall<String> installed) {
                        weaveConfirmed = true;
                        if (bridge != null) {
                            reportScissor();
                        }
                    }

                    @Override
                    public void withdrawn(final VerifiedInstall<String> closing) {
                        weaveConfirmed = false;
                        reportScissorClosed();
                    }
                });
    }

    private static Optional<String> resolve(final InstallContext context) throws Exception {
        return context.hostProfile(
                ReviewedHostArtifacts::cubismVersionOf,
                generation -> ClipMaskDeduplicationTarget.forReviewedVersion(generation)
                        .map(ignored -> generation));
    }

    private static List<WeaveTarget> targets(final String cubismVersion, final WeaveSource source) throws Exception {
        final String renderSystemOwner = ClipMaskDeduplicationTarget.renderSystemOwner(cubismVersion);
        final String renderMethodDescriptor = ClipMaskDeduplicationTarget.renderMethodDescriptor(cubismVersion);
        final Map<String, byte[]> references = new LinkedHashMap<>();
        references.put(renderSystemOwner, source.referenceBytes(renderSystemOwner));
        final ClipMaskDeduplicationTransformer transformer = new ClipMaskDeduplicationTransformer(
                source.loader(), source.artifact(), renderSystemOwner, renderMethodDescriptor, references);
        return List.of(source.target(
                renderSystemOwner, transformer, EXPECTED_MATCHES, transformer::sites, transformer::failure));
    }

    /** Publishes the dedupe slots and then the scissor sub-mode's, in that order. */
    private void publish() throws Exception {
        bridge.install();
        if (scissorBridge != null) {
            try {
                scissorBridge.install();
            } catch (Exception | LinkageError refused) {
                scissorFailure = refused.toString();
                bridge.attachScissorBridge(null);
                try {
                    scissorBridge.close();
                } catch (Exception | LinkageError ignored) {
                    // The bridge refused installation before owning any slot.
                }
                scissorBridge = null;
            }
        }
        if (weaveConfirmed && !scissorReported) {
            reportScissor();
        }
    }

    /** Withdraws the sub-mode first and the dedupe slots last, as the hand-rolled close did. */
    private void withdraw() throws Exception {
        try {
            if (scissorBridge != null) scissorBridge.close();
        } finally {
            bridge.close();
        }
    }

    /**
     * Reports the scissor-limited clear sub-mode from the point where this installer decides
     * it: the sub-mode rides the dedupe weave, so only the bridge's own switch and whether it
     * claimed its slots can still refuse it.
     */
    private void reportScissor() {
        if (scissorBridge == null) {
            NativeOptimizationDiagnostics.installed(
                    OptimizationCatalog.PROTOCOL_CLIP_MASK_SCISSOR_CLEAR,
                    "not-installed",
                    scissorFailure == null ? "not-attempted" : "refused");
        } else if (!ClipMaskScissorBridge.enabledByPreference()) {
            NativeOptimizationDiagnostics.installed(
                    OptimizationCatalog.PROTOCOL_CLIP_MASK_SCISSOR_CLEAR, "not-installed", "disabled-by-property");
        } else {
            scissorReported = true;
            NativeOptimizationDiagnostics.installed(
                    OptimizationCatalog.PROTOCOL_CLIP_MASK_SCISSOR_CLEAR, "installed", "verified");
        }
    }

    /** The sub-mode cannot survive the weave it rides, so a closed installer proves nothing. */
    private void reportScissorClosed() {
        if (!scissorReported) return;
        scissorReported = false;
        NativeOptimizationDiagnostics.installed(
                OptimizationCatalog.PROTOCOL_CLIP_MASK_SCISSOR_CLEAR, "not-installed", "closed");
    }

    /**
     * Executes {@code sites}.
     *
     * @return the result
     */
    public int sites() {
        return transformer().sites();
    }

    /**
     * Executes {@code cubismVersion}.
     *
     * @return the result
     */
    public String cubismVersion() {
        return handle.get().contract();
    }

    /**
     * Executes {@code failure}.
     *
     * @return the result
     */
    public String failure() {
        return transformer().failure();
    }

    /**
     * Executes {@code scissorFailure}.
     *
     * @return the result
     */
    public String scissorFailure() {
        return scissorFailure;
    }

    /**
     * Executes {@code snapshot}.
     *
     * @return the result
     */
    public Map<String, Long> snapshot() {
        final ClipMaskDeduplicationBridge activeBridge = bridge;
        if (activeBridge == null) {
            return Map.of("scissor.active", 0L);
        }
        final Map<String, Long> merged = new LinkedHashMap<>(activeBridge.snapshot());
        final ClipMaskScissorBridge activeScissor = scissorBridge;
        if (activeScissor != null) {
            activeScissor.snapshot().forEach((key, value) -> merged.put("scissor." + key, value));
        } else {
            merged.put("scissor.active", 0L);
        }
        return Map.copyOf(merged);
    }

    private ClipMaskDeduplicationTransformer transformer() {
        return handle.get().targets().get(0).transformer(ClipMaskDeduplicationTransformer.class);
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed clip-mask-dedupe host
     * @throws Exception when registration, retransformation or the site proof fails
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
}

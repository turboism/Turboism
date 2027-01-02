package dev.turboism.bootstrap.installer.ui;

import dev.turboism.adapter.cubism.optimization.inspector.InspectorPropertyBypassBridge;
import dev.turboism.adapter.cubism.optimization.inspector.InspectorPropertyBypassTarget;
import dev.turboism.adapter.cubism.optimization.inspector.InspectorPropertyBypassTransformer;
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
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.jar.JarFile;

/**
 * Exact admission, weaving and restoration for the inspector visual-property bypass.
 *
 * <p>The hook is limited to reviewed Cubism 5.3 artifacts whose inspector wrappers expose the
 * reviewed alpha/colour composition setters. Every setter is verified against the official bytes
 * in the running artifact before it is rewritten; an absent seam, a changed method body or a
 * missing drawable shader entry refuses the whole hook and leaves native behaviour untouched.</p>
 *
 * <p>The protocol itself lives in {@link VerifiedInstall}: it retransforms the six reviewed setter
 * classes in one call, and on close removes the transformer and retransforms every owner so a failed
 * restoration is reported instead of passing as complete.</p>
 */
public final class VerifiedInspectorPropertyBypassInstaller implements AutoCloseable {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.editor-model.inspector-property-bypass";

    /** The admission row this hook froze: policy id, kill-switch semantics and JVM predicate. */
    public static final Admission ADMISSION = new Admission(HOOK_ID, PolicyCheck.SKIP, JvmCheck.AT_LEAST_17);

    /**
     * One rewritten setter per reviewed seam — the alpha and colour composition setters of the
     * ArtMesh, Part and Alias wrappers; pinned by {@code WeaveSpecTest}.
     */
    public static final int EXPECTED_MATCHES = 6;

    /** The close proof restores all six rewritten setters; pinned by {@code WeaveSpecTest}. */
    public static final int EXPECTED_OWNERS = 6;

    private final InstallContext context;
    private volatile InspectorPropertyBypassBridge bridge;
    private final VerifiedHookHandle<String> handle = new VerifiedHookHandle<>(
            () -> new IllegalStateException(VerifiedInstall.refusedMessage("inspector bypass")));

    /**
     * Creates a new {@code VerifiedInspectorPropertyBypassInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     */
    public VerifiedInspectorPropertyBypassInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) {
        context = InstallContext.of(instrumentation, artifact, loader);
    }

    /**
     * Executes {@code admitted}.
     *
     * @param artifact the artifact
     * @param requested the requested
     * @param jvm the jvm
     * @return the result
     */
    public static boolean admitted(final Path artifact, final boolean requested, final int jvm) {
        // This hook's switch is the preference/validation flag, so the startup policy is never consulted.
        if (!VerifiedInstall.admits(ADMISSION, null, requested, jvm)) return false;
        try {
            return resolve(artifact).isPresent();
        } catch (Exception | LinkageError rejected) {
            return false;
        }
    }

    private static Optional<String> resolve(final InstallContext context) throws Exception {
        final Optional<String> version = context.hostProfile(
                ReviewedHostArtifacts::cubismVersionOf,
                generation -> InspectorPropertyBypassTarget.supports(generation)
                        ? Optional.of(generation)
                        : Optional.empty());
        if (version.isEmpty() || !InspectorPropertyBypassTarget.supports(version.get())) return Optional.empty();
        return verifySeamsPresent(context.artifact(), version.get());
    }

    /**
     * @return the reviewed generation when the artifact is a reviewed 5.3 host carrying every setter
     *     seam this hook rewrites
     */
    private static Optional<String> resolve(final Path artifact) throws Exception {
        final String version = ReviewedHostArtifacts.cubismVersionOf(HostArtifactDigestCache.cached(artifact))
                .orElse("");
        if (!InspectorPropertyBypassTarget.supports(version)) return Optional.empty();
        return verifySeamsPresent(artifact, version);
    }

    private static Optional<String> verifySeamsPresent(final Path artifact, final String version) throws Exception {
        try (var jarHandle = dev.turboism.mapping.verification.jar.ArtifactJarSession.openJar(artifact)) {
            final JarFile jar = jarHandle.jar();
            for (final InspectorPropertyBypassTarget.Seam seam : InspectorPropertyBypassTarget.SEAMS) {
                if (jar.getJarEntry(seam.owner() + ".class") == null) return Optional.empty();
            }
        }
        return Optional.of(version);
    }

    /** Declarative weave plan for this verified installer. */
    public static final WeavePlan<String> PLAN =
            WeavePlan.parallelPrepare(VerifiedInspectorPropertyBypassInstaller::targets, WeavePlan.PostCheck.NONE);

    private WeaveSpec<String> spec() {
        return new WeaveSpec<String>(
                ADMISSION,
                "inspector bypass",
                VerifiedInspectorPropertyBypassInstaller::resolve,
                PLAN,
                (version, launch) -> {
                    bridge = new InspectorPropertyBypassBridge(launch.hostLoader());
                    return BridgeLayer.of(bridge::install, bridge);
                },
                WeaveEffects.none());
    }

    private static List<WeaveTarget> targets(final String cubismVersion, final WeaveSource source) throws Exception {
        final Map<String, byte[]> references = new LinkedHashMap<>();
        for (final InspectorPropertyBypassTarget.Seam seam : InspectorPropertyBypassTarget.SEAMS) {
            references.put(seam.owner(), source.referenceBytes(seam.owner()));
        }
        final InspectorPropertyBypassTransformer transformer =
                new InspectorPropertyBypassTransformer(source.loader(), source.artifact(), references);
        final List<WeaveTarget> targets = new ArrayList<>(InspectorPropertyBypassTarget.SEAMS.size());
        for (final InspectorPropertyBypassTarget.Seam seam : InspectorPropertyBypassTarget.SEAMS) {
            targets.add(source.target(
                    seam.owner(), transformer, EXPECTED_MATCHES, transformer::matches, transformer::failure));
        }
        return targets;
    }

    /**
     * Installs the weave through {@link VerifiedInstall}.
     *
     * @throws IllegalStateException when the artifact is not a reviewed inspector-bypass host
     * @throws Exception when registration, retransformation or the seam proof fails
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

    /**
     * Reviewed generation bound to the actual artifact.
     *
     * @return the result
     */
    public String cubismVersion() {
        return handle.get().contract();
    }

    /**
     * Rewritten landscape.
     *
     * @return the result
     */
    public int sites() {
        return handle.get()
                .targets()
                .get(0)
                .transformer(InspectorPropertyBypassTransformer.class)
                .matches();
    }

    /**
     * Executes {@code failure}.
     *
     * @return the result
     */
    public String failure() {
        return handle.get()
                .targets()
                .get(0)
                .transformer(InspectorPropertyBypassTransformer.class)
                .failure();
    }

    /**
     * Executes {@code snapshot}.
     *
     * @return the result
     */
    public Map<String, Long> snapshot() {
        final InspectorPropertyBypassBridge activeBridge = bridge;
        return activeBridge == null ? Map.of() : activeBridge.snapshot();
    }
}

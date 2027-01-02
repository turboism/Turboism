package dev.turboism.bootstrap.installer.probe;

import dev.turboism.adapter.cubism.performance.ClipMaskProbeBridge;
import dev.turboism.adapter.cubism.performance.ClipMaskProbeMethodTransformer;
import dev.turboism.adapter.cubism.performance.ClipMaskProbeTargets;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;

/**
 * Exact admission, weaving and restoration for the measurement-only clipping-mask
 * probe.
 */
public final class VerifiedClipMaskProbeInstaller implements AutoCloseable {

    private static final Admission ADMISSION = new Admission("cubism.clip-mask.probe", PolicyCheck.SKIP, JvmCheck.ANY);

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final String cubismVersion;
    private final String artifactSha256;
    private final List<ClipMaskProbeTargets.Slot> slots;
    private final Set<String> owners;
    private final ClipMaskProbeMethodTransformer transformer;
    private final ClipMaskProbeBridge bridge;
    private final LoadedClassIndex loadedClasses;
    private VerifiedInstall<String> handle;
    private volatile Set<String> pendingOwners = Set.of();
    private boolean installed;
    private boolean restored;

    /**
     * Creates a new {@code VerifiedClipMaskProbeInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     * @throws Exception if the operation fails
     */
    public VerifiedClipMaskProbeInstaller(
            final Instrumentation instrumentation, final Path artifact, final ClassLoader loader) throws Exception {
        this(instrumentation, artifact, loader, null);
    }

    /**
     * @param loadedClasses the loaded-class snapshot of this install phase, or {@code null} to
     *     enumerate the loaded classes on install
     * @param instrumentation the instrumentation
     * @param artifact the artifact
     * @param loader the loader
     * @throws Exception if the operation fails
     */
    public VerifiedClipMaskProbeInstaller(
            final Instrumentation instrumentation,
            final Path artifact,
            final ClassLoader loader,
            final LoadedClassIndex loadedClasses)
            throws Exception {
        this.instrumentation = instrumentation;
        this.hostClassLoader = loader;
        this.loadedClasses = loadedClasses;
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(artifact);
        cubismVersion = ReviewedHostArtifacts.cubismVersionOf(digest)
                .orElseThrow(() -> new IllegalArgumentException("clip mask probe unsupported host artifact"));
        artifactSha256 = digest.sha256();
        slots = ClipMaskProbeTargets.forVersion(cubismVersion);
        owners = Set.copyOf(ClipMaskProbeMethodTransformer.owners(slots));
        if (!instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("clip mask probe requires class retransformation");
        }
        final Map<String, byte[]> references = new LinkedHashMap<>();
        try (var jarHandle = dev.turboism.mapping.verification.jar.ArtifactJarSession.openJar(artifact)) {
            final JarFile jar = jarHandle.jar();
            for (final String owner : owners) {
                final var entry = jar.getJarEntry(owner + ".class");
                if (entry == null) {
                    throw new IllegalArgumentException("clip mask probe selector owner absent: " + owner);
                }
                try (var input = jar.getInputStream(entry)) {
                    references.put(owner, input.readAllBytes());
                }
            }
        }
        transformer = new ClipMaskProbeMethodTransformer(loader, artifact, references, slots);
        bridge = new ClipMaskProbeBridge(loader);
    }

    /**
     * Executes {@code install}.
     * @throws Exception if the operation fails
     */
    public synchronized void install() throws Exception {
        if (installed) return;
        final WeaveSpec<String> spec = new WeaveSpec<>(
                ADMISSION,
                "clip mask probe",
                ctx -> Optional.of(cubismVersion),
                new WeavePlan<>(
                        (ignoredVersion, source) -> {
                            final Set<String> pending = new TreeSet<>(owners);
                            final List<WeaveTarget> targets = new ArrayList<>();
                            for (final Class<?> loaded :
                                    source.loadedClassIndex().select(hostClassLoader, type -> true)) {
                                final String owner = loaded.getName().replace('.', '/');
                                if (!owners.contains(owner)) {
                                    continue;
                                }
                                pending.remove(owner);
                                if (instrumentation.isModifiableClass(loaded)) {
                                    targets.add(WeaveTarget.single(loaded, transformer, -1, () -> 0, () -> null));
                                }
                            }
                            pendingOwners = pending;
                            targets.add(WeaveTarget.registeredOnlyInternalNames(transformer, owners));
                            return List.copyOf(targets);
                        },
                        WeavePlan.PostCheck.NONE),
                (ignoredVersion, ctx) -> BridgeLayer.of(bridge::install, () -> {}),
                WeaveEffects.none(),
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("clip mask probe requires class retransformation")
                        .restoreFailureMessage("clip mask probe restoration failed")
                        .build());
        final InstallContext context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
            installed = true;
        }
    }

    /** @return how many consults were injected so far */
    public int sites() {
        return transformer.sites();
    }

    /** @return the owners that were not loaded at install time and will be woven on load */
    public Set<String> pendingOwners() {
        return pendingOwners;
    }

    /**
     * @return the owners already woven; an owner absent from this set either has not
     *     loaded yet or failed its shape gate
     */
    public Set<String> wovenOwners() {
        return new TreeSet<>(transformer.wovenOwners());
    }

    /** @return the latest refusal reason, or {@code null} when every transform matched */
    public String failure() {
        return transformer.failure();
    }

    /**
     * Executes {@code cubismVersion}.
     *
     * @return the result
     */
    public String cubismVersion() {
        return cubismVersion;
    }

    /**
     * Executes {@code artifactSha256}.
     *
     * @return the result
     */
    public String artifactSha256() {
        return artifactSha256;
    }

    @Override
    public synchronized void close() {
        final Map<String, Long> stats = bridge.snapshot();
        bridge.close();
        if (!installed || restored || handle == null) {
            installed = false;
            return;
        }
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        installed = false;
        try {
            toClose.close();
            restored = true;
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "bootstrap",
                    "TURBOISM_CLIP_MASK_PROBE closed" + ClipMaskProbeBridge.report(stats) + " restored=true");
        } catch (RuntimeException | Error failure) {
            restored = false;
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "bootstrap",
                    "TURBOISM_CLIP_MASK_PROBE closed" + ClipMaskProbeBridge.report(stats) + " restored=false");
            throw failure;
        }
    }

    /** @return whether every woven class was restored to its original definition on close */
    public boolean restored() {
        return restored;
    }
}

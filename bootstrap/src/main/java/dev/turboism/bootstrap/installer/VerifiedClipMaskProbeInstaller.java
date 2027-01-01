package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.performance.ClipMaskProbeBridge;
import dev.turboism.adapter.cubism.performance.ClipMaskProbeMethodTransformer;
import dev.turboism.adapter.cubism.performance.ClipMaskProbeTargets;
import dev.turboism.adapter.cubism.weaving.BatchRetransform;
import dev.turboism.bootstrap.HookInstrumentation;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarFile;

/**
 * Exact admission, weaving and restoration for the measurement-only clipping-mask
 * probe.
 *
 * <p>The probe observes the reviewed render path on every admitted Cubism version. It
 * is not a product optimization: the woven bytes only consult JDK functional-interface
 * slots, so a refused or failed installation leaves the host byte-identical and merely
 * measures nothing. Admission still fails closed — the artifact must be a reviewed
 * digest, the loader and code source must be attested, and every selector's
 * {@code ReviewedMethodShape} must equal the official artifact's reference shape.</p>
 *
 * <p>Owners load with the modeling document rather than the agent, so the transformer
 * is registered retransformation-capable: already-loaded owners are retransformed now
 * and later ones are woven on load. The install marker therefore reports which owners
 * are still pending; the workload-side {@code clipMask.active} counter is the real
 * evidence that the probe is live.</p>
 */
public final class VerifiedClipMaskProbeInstaller implements AutoCloseable {

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final String cubismVersion;
    private final String artifactSha256;
    private final List<ClipMaskProbeTargets.Slot> slots;
    private final Set<String> owners;
    private final ClipMaskProbeMethodTransformer transformer;
    private final ClipMaskProbeBridge bridge;
    private final LoadedClassIndex loadedClasses;
    private final Set<Class<?>> retransformed = new LinkedHashSet<>();
    private List<Class<?>> stagedTargets = List.of();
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
        BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return instrumentation;
            }

            @Override
            public List<Class<?>> prepareAndRegister() {
                return VerifiedClipMaskProbeInstaller.this.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() {
                VerifiedClipMaskProbeInstaller.this.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                VerifiedClipMaskProbeInstaller.this.weaveInline();
            }

            @Override
            public void resetAfterBatchRollback() {
                VerifiedClipMaskProbeInstaller.this.resetAfterBatchRollback();
            }
        });
    }

    private synchronized List<Class<?>> prepareAndRegister() {
        if (installed) {
            return List.of();
        }
        bridge.install();
        HookInstrumentation.addTargetedTransformer(instrumentation, transformer, true, owners);
        final Set<String> pending = new TreeSet<>(owners);
        final List<Class<?>> targets = new ArrayList<>();
        for (final Class<?> loaded : loadedClasses().select(hostClassLoader, type -> true)) {
            final String owner = loaded.getName().replace('.', '/');
            if (!owners.contains(owner)) {
                continue;
            }
            pending.remove(owner);
            if (instrumentation.isModifiableClass(loaded)) {
                targets.add(loaded);
            }
        }
        pendingOwners = pending;
        stagedTargets = List.copyOf(targets);
        installed = true;
        return stagedTargets;
    }

    private synchronized void finishAfterRetransform() {
        retransformed.addAll(stagedTargets);
        stagedTargets = List.of();
    }

    private synchronized void weaveInline() throws Exception {
        if (installed) return;
        try {
            final List<Class<?>> targets = prepareAndRegister();
            if (!targets.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, targets);
            }
            finishAfterRetransform();
        } catch (Exception | Error failure) {
            VerifiedHookInstallerSupport.closeOnInstallFailure(failure, this);
            throw failure;
        }
    }

    private synchronized void resetAfterBatchRollback() {
        close();
        restored = false;
        retransformed.clear();
        stagedTargets = List.of();
        pendingOwners = Set.of();
    }

    private LoadedClassIndex loadedClasses() {
        return loadedClasses != null ? loadedClasses : LoadedClassIndex.snapshot(instrumentation);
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
        if (!installed || restored) {
            installed = false;
            return;
        }
        instrumentation.removeTransformer(transformer);
        Throwable failure = null;
        final Set<String> woven = transformer.wovenOwners();
        final List<Class<?>> verify = new ArrayList<>(retransformed);
        // Restoration must observe owners defined after the install snapshot, so it enumerates
        // again instead of reusing the phase snapshot.
        for (final Class<?> loaded : LoadedClassIndex.snapshot(instrumentation).select(hostClassLoader, type -> true)) {
            if (woven.contains(loaded.getName().replace('.', '/'))
                    && instrumentation.isModifiableClass(loaded)
                    && !verify.contains(loaded)) {
                verify.add(loaded);
            }
        }
        if (BatchRetransform.isRestoreBatchActive()) {
            installed = false;
            BatchRetransform.restoreOrDefer(
                    instrumentation,
                    verify,
                    () -> {
                        synchronized (VerifiedClipMaskProbeInstaller.this) {
                            restored = true;
                        }
                        dev.turboism.runtime.log.RuntimeDiagnostics.info(
                                "bootstrap",
                                "TURBOISM_CLIP_MASK_PROBE closed"
                                        + ClipMaskProbeBridge.report(stats)
                                        + " restored=true");
                    },
                    problem -> new IllegalStateException("clip mask probe restoration failed", problem));
            return;
        }
        try {
            VerifiedHookInstallerSupport.retransformAll(
                    instrumentation,
                    verify.stream().filter(instrumentation::isModifiableClass).toList());
        } catch (Exception | Error problem) {
            // @containment-exempt: problem is merged and rethrown below with fatal error prioritized
            failure = dev.turboism.core.runtime.work.FatalErrors.mergeForCleanup(failure, problem);
        }
        installed = false;
        restored = failure == null;
        dev.turboism.runtime.log.RuntimeDiagnostics.info(
                "bootstrap",
                "TURBOISM_CLIP_MASK_PROBE closed" + ClipMaskProbeBridge.report(stats) + " restored=" + restored);
        if (failure != null) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("clip mask probe restoration failed", failure);
        }
    }

    /** @return whether every woven class was restored to its original definition on close */
    public boolean restored() {
        return restored;
    }
}

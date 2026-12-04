package dev.turboism.mapping.verification;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Binds runtime owner CodeSource and exposed class-resource bytes to the verified artifact. */
final class HostClassSourceAttestor {

    /** Owner attestations one launch runs concurrently; each is an independent host class read. */
    private static final int ATTESTATION_THREADS = 4;

    /** Below this many owners the sequential pass costs less than starting a pool. */
    private static final int PARALLEL_ATTESTATION_THRESHOLD = 8;

    /** Bound on how long one attestation pass waits for its workers. */
    private static final long ATTESTATION_TIMEOUT_MINUTES = 2L;

    void attest(final Path verifiedArtifact, final ClassLoader hostClassLoader, final List<StaticSelector> selectors)
            throws IOException {
        Objects.requireNonNull(verifiedArtifact, "verifiedArtifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(selectors, "selectors");
        final Set<String> distinctOwners = new LinkedHashSet<>();
        for (final StaticSelector selector : selectors) {
            distinctOwners.add(selector.ownerInternalName());
        }
        final List<String> pending = new ArrayList<>(distinctOwners.size());
        for (final String owner : distinctOwners) {
            if (!ArtifactJarSession.isOwnerAttested(verifiedArtifact, hostClassLoader, owner)) {
                pending.add(owner);
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        final Path expectedRealPath = verifiedArtifact.toRealPath();
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(verifiedArtifact)) {
            final JarFile jar = handle.jar();
            if (pending.size() < PARALLEL_ATTESTATION_THRESHOLD) {
                for (final String owner : pending) {
                    attestOwner(expectedRealPath, jar, hostClassLoader, owner);
                    ArtifactJarSession.markOwnerAttested(verifiedArtifact, hostClassLoader, owner);
                }
                return;
            }
            attestConcurrently(verifiedArtifact, expectedRealPath, jar, hostClassLoader, pending);
        }
    }

    /**
     * Attests owners on worker threads. Every worker reads through the caller's archive handle, which
     * is safe because {@link JarFile} serializes its own entry reads.
     */
    private void attestConcurrently(
            final Path verifiedArtifact,
            final Path expectedRealPath,
            final JarFile jar,
            final ClassLoader hostClassLoader,
            final List<String> pending)
            throws IOException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicInteger index = new AtomicInteger();
        final ExecutorService pool =
                Executors.newFixedThreadPool(Math.min(ATTESTATION_THREADS, pending.size()), runnable -> {
                    final Thread thread = new Thread(runnable, "turboism-attest-" + index.incrementAndGet());
                    thread.setDaemon(true);
                    // The agent's defining loader is null; host classes must resolve through the
                    // system loader the same way the bootstrap thread resolves them.
                    thread.setContextClassLoader(ClassLoader.getSystemClassLoader());
                    return thread;
                });
        try {
            for (final String owner : pending) {
                pool.execute(() -> {
                    if (failure.get() != null) {
                        return;
                    }
                    try {
                        attestOwner(expectedRealPath, jar, hostClassLoader, owner);
                        ArtifactJarSession.markOwnerAttested(verifiedArtifact, hostClassLoader, owner);
                    } catch (Throwable problem) {
                        failure.compareAndSet(null, problem);
                    }
                });
            }
        } finally {
            pool.shutdown();
            try {
                if (!pool.awaitTermination(ATTESTATION_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                    pool.shutdownNow();
                }
            } catch (InterruptedException interrupted) {
                pool.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        final Throwable problem = failure.get();
        if (problem instanceof IOException unreadable) {
            throw unreadable;
        }
        if (problem instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (problem instanceof Error error) {
            throw error;
        }
        if (problem != null) {
            throw new IOException("host class attestation failed", problem);
        }
    }

    private void attestOwner(
            final Path expectedRealPath,
            final JarFile jar,
            final ClassLoader hostClassLoader,
            final String ownerInternalName)
            throws IOException {
        final String entryName = ownerInternalName + ".class";
        final JarEntry entry = jar.getJarEntry(entryName);
        if (entry == null) {
            throw new IllegalArgumentException("verified artifact is missing selector owner " + ownerInternalName);
        }
        final Class<?> runtimeOwner;
        try {
            runtimeOwner = Class.forName(ownerInternalName.replace('/', '.'), false, hostClassLoader);
        } catch (ClassNotFoundException | LinkageError exception) {
            throw new IllegalArgumentException("runtime selector owner is unavailable " + ownerInternalName);
        }
        if (runtimeOwner.getClassLoader() != hostClassLoader) {
            throw new IllegalArgumentException(
                    "runtime selector owner was not defined by the attested host classloader");
        }
        final java.security.CodeSource codeSource =
                runtimeOwner.getProtectionDomain().getCodeSource();
        if (codeSource == null || codeSource.getLocation() == null) {
            throw new IllegalArgumentException("runtime selector owner has no attestable code source");
        }
        final Path runtimeSource;
        try {
            runtimeSource = Path.of(codeSource.getLocation().toURI()).toRealPath();
        } catch (java.net.URISyntaxException exception) {
            throw new IllegalArgumentException("runtime selector owner code source is invalid");
        }
        if (!runtimeSource.equals(expectedRealPath)) {
            throw new IllegalArgumentException("runtime selector owner code source is not the verified artifact: "
                    + ownerInternalName + " loaded from " + runtimeSource);
        }
        try (InputStream expected = jar.getInputStream(entry);
                InputStream actual = runtimeOwner.getResourceAsStream("/" + entryName)) {
            if (actual == null) {
                throw new IllegalArgumentException("runtime selector owner bytes are unavailable for attestation");
            }
            if (!Arrays.equals(expected.readAllBytes(), actual.readAllBytes())) {
                throw new IllegalArgumentException(
                        "runtime selector owner bytes do not match the verified artifact: " + ownerInternalName);
            }
        }
    }
}

package dev.turboism.mapping.verification.jar;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Binds runtime owner CodeSource and exposed class-resource bytes to the verified artifact. */
public final class HostClassSourceAttestor {

    /** Owner attestations one launch runs concurrently; each is an independent host class read. */
    private static final int ATTESTATION_THREADS = 4;

    /** Below this many owners the sequential pass costs less than starting a pool. */
    private static final int PARALLEL_ATTESTATION_THRESHOLD = 8;

    /** Bound on how long one attestation pass waits for its workers. */
    private static final long ATTESTATION_TIMEOUT_MINUTES = 2L;

    /** Exact class name of the built-in JDK 9+ application/system classloader. */
    private static final String BUILTIN_APP_CLASSLOADER_NAME = "jdk.internal.loader.ClassLoaders$AppClassLoader";

    /**
     * Attests that every selector owner class loaded by {@code hostClassLoader} originates from
     * {@code verifiedArtifact}.
     *
     * @param verifiedArtifact path to the statically verified host JAR archive
     * @param hostClassLoader runtime class loader supplying host classes
     * @param selectors selectors whose owner classes must be attested
     * @throws IOException if the archive or class resources cannot be read
     */
    public void attest(
            final Path verifiedArtifact, final ClassLoader hostClassLoader, final List<StaticSelector> selectors)
            throws IOException {
        Objects.requireNonNull(verifiedArtifact, "verifiedArtifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(selectors, "selectors");
        final Set<String> distinctOwners = new LinkedHashSet<>();
        for (final StaticSelector selector : selectors) {
            distinctOwners.add(selector.ownerInternalName());
        }
        final Set<String> attestedOwners = ArtifactJarSession.attestedOwners(verifiedArtifact, hostClassLoader);
        final List<String> pending = new ArrayList<>(distinctOwners.size());
        for (final String owner : distinctOwners) {
            if (attestedOwners == null || !attestedOwners.contains(owner)) {
                pending.add(owner);
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        final Path expectedRealPath = verifiedArtifact.toRealPath();
        final Map<String, Path> resolvedCodeSources = new ConcurrentHashMap<>();
        try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(verifiedArtifact)) {
            final JarFile jar = handle.jar();
            if (pending.size() < PARALLEL_ATTESTATION_THRESHOLD || ArtifactJarSession.isVerificationLaneWorker()) {
                for (final String owner : pending) {
                    attestOwner(expectedRealPath, jar, hostClassLoader, owner, resolvedCodeSources);
                    if (attestedOwners != null) {
                        attestedOwners.add(owner);
                    }
                }
                return;
            }
            attestConcurrently(expectedRealPath, jar, hostClassLoader, pending, attestedOwners, resolvedCodeSources);
        }
    }

    /**
     * Attests owners on worker threads while sharing the parent's attested-owner set and resolved
     * CodeSource cache. Reuses the active {@link ArtifactJarSession} verification lane when
     * present instead of allocating a temporary pool per slice.
     */
    private void attestConcurrently(
            final Path expectedRealPath,
            final JarFile jar,
            final ClassLoader hostClassLoader,
            final List<String> pending,
            final Set<String> attestedOwners,
            final Map<String, Path> resolvedCodeSources)
            throws IOException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final ArtifactJarSession.Scope parentScope = ArtifactJarSession.capture();
        final ExecutorService sharedLane = ArtifactJarSession.verificationLane();
        if (sharedLane != null) {
            attestOnSharedLane(
                    sharedLane,
                    parentScope,
                    expectedRealPath,
                    jar,
                    hostClassLoader,
                    pending,
                    attestedOwners,
                    resolvedCodeSources,
                    failure);
        } else {
            attestOnTemporaryPool(
                    parentScope,
                    expectedRealPath,
                    jar,
                    hostClassLoader,
                    pending,
                    attestedOwners,
                    resolvedCodeSources,
                    failure);
        }
        rethrowIfFailed(failure.get());
    }

    private void attestOnSharedLane(
            final ExecutorService sharedLane,
            final ArtifactJarSession.Scope parentScope,
            final Path expectedRealPath,
            final JarFile jar,
            final ClassLoader hostClassLoader,
            final List<String> pending,
            final Set<String> attestedOwners,
            final Map<String, Path> resolvedCodeSources,
            final AtomicReference<Throwable> failure)
            throws IOException {
        final AtomicInteger nextIndex = new AtomicInteger();
        final int workerTasks = Math.min(ATTESTATION_THREADS, pending.size());
        final CountDownLatch completed = new CountDownLatch(workerTasks);
        int submitted = 0;
        for (int i = 0; i < workerTasks; i++) {
            try {
                sharedLane.execute(() -> {
                    try (ArtifactJarSession ignored = ArtifactJarSession.join(parentScope)) {
                        drainPendingOwners(
                                nextIndex,
                                pending,
                                expectedRealPath,
                                jar,
                                hostClassLoader,
                                attestedOwners,
                                resolvedCodeSources,
                                failure);
                    } catch (Throwable problem) {
                        // @containment-exempt: the calling thread rethrows fatal errors after the pass
                        recordFailure(failure, problem);
                    } finally {
                        completed.countDown();
                    }
                });
                submitted++;
            } catch (RejectedExecutionException saturated) {
                completed.countDown();
            }
        }
        if (submitted < workerTasks) {
            drainPendingOwners(
                    nextIndex,
                    pending,
                    expectedRealPath,
                    jar,
                    hostClassLoader,
                    attestedOwners,
                    resolvedCodeSources,
                    failure);
        }
        try {
            if (!completed.await(ATTESTATION_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                throw new IOException("host class attestation timed out");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("host class attestation interrupted", interrupted);
        }
    }

    private void attestOnTemporaryPool(
            final ArtifactJarSession.Scope parentScope,
            final Path expectedRealPath,
            final JarFile jar,
            final ClassLoader hostClassLoader,
            final List<String> pending,
            final Set<String> attestedOwners,
            final Map<String, Path> resolvedCodeSources,
            final AtomicReference<Throwable> failure) {
        final ExecutorService pool = RuntimeThreads.fixedLane(
                Math.min(ATTESTATION_THREADS, pending.size()),
                pending.size(),
                RuntimeThreads.daemonThreads(
                        "turboism-attest", RuntimeThreads.contextClassLoader(HostClassSourceAttestor.class)));
        try {
            for (final String owner : pending) {
                pool.execute(() -> {
                    if (failure.get() != null) {
                        return;
                    }
                    try (ArtifactJarSession ignored = ArtifactJarSession.join(parentScope)) {
                        attestOwner(expectedRealPath, jar, hostClassLoader, owner, resolvedCodeSources);
                        if (attestedOwners != null) {
                            attestedOwners.add(owner);
                        }
                    } catch (Throwable problem) {
                        // @containment-exempt: the calling thread rethrows fatal errors after the pass
                        recordFailure(failure, problem);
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
    }

    private void drainPendingOwners(
            final AtomicInteger nextIndex,
            final List<String> pending,
            final Path expectedRealPath,
            final JarFile jar,
            final ClassLoader hostClassLoader,
            final Set<String> attestedOwners,
            final Map<String, Path> resolvedCodeSources,
            final AtomicReference<Throwable> failure) {
        while (failure.get() == null) {
            final int index = nextIndex.getAndIncrement();
            if (index >= pending.size()) {
                return;
            }
            final String owner = pending.get(index);
            try {
                attestOwner(expectedRealPath, jar, hostClassLoader, owner, resolvedCodeSources);
                if (attestedOwners != null) {
                    attestedOwners.add(owner);
                }
            } catch (Throwable problem) {
                // @containment-exempt: the calling thread rethrows fatal errors after the pass
                recordFailure(failure, problem);
                return;
            }
        }
    }

    private static void recordFailure(final AtomicReference<Throwable> failure, final Throwable problem) {
        failure.accumulateAndGet(problem, FatalErrors::mergeForCleanup);
    }

    private static void rethrowIfFailed(final Throwable problem) throws IOException {
        FatalErrors.rethrowIfFatal(problem);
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
            final String ownerInternalName,
            final Map<String, Path> resolvedCodeSources)
            throws IOException {
        final String entryName = ownerInternalName + ".class";
        final JarEntry entry = jar.getJarEntry(entryName);
        if (entry == null) {
            throw new IllegalArgumentException("verified artifact is missing selector owner " + ownerInternalName);
        }
        final Class<?> runtimeOwner;
        try {
            runtimeOwner = HostClassCache.load(hostClassLoader, ownerInternalName.replace('/', '.'), false);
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
        final Path runtimeSource = resolveCodeSourcePath(codeSource.getLocation(), resolvedCodeSources);
        if (!runtimeSource.equals(expectedRealPath)) {
            throw new IllegalArgumentException("runtime selector owner code source is not the verified artifact: "
                    + ownerInternalName + " loaded from " + runtimeSource);
        }
        // Standard URLClassLoader reads class bytes directly from the verified CodeSource archive.
        if (hostClassLoader.getClass() == URLClassLoader.class) {
            return;
        }
        final URL resourceUrl = hostClassLoader.getResource(entryName);
        // Unmodified JDK 9+ system classloader (AppClassLoader) reads directly from its classpath
        // archive when both CodeSource and the exposed class resource resolve to the verified JAR.
        if (isStandardSystemClassLoader(hostClassLoader)) {
            if (!resourceMatchesVerifiedArchive(resourceUrl, entryName, expectedRealPath, resolvedCodeSources)) {
                throw new IllegalArgumentException(
                        "runtime selector owner resource is not from the verified artifact: " + ownerInternalName);
            }
            return;
        }
        if (resourceUrl != null
                && !resourceMatchesVerifiedArchive(resourceUrl, entryName, expectedRealPath, resolvedCodeSources)) {
            throw new IllegalArgumentException(
                    "runtime selector owner resource is not from the verified artifact: " + ownerInternalName);
        }
        final byte[] expectedBytes = ArtifactJarSession.readClassBytesReadOnly(jar, entryName);
        if (expectedBytes == null) {
            throw new IllegalArgumentException("verified artifact is missing selector owner " + ownerInternalName);
        }
        try (InputStream actual = runtimeOwner.getResourceAsStream("/" + entryName)) {
            if (actual == null) {
                throw new IllegalArgumentException("runtime selector owner bytes are unavailable for attestation");
            }
            if (!Arrays.equals(expectedBytes, actual.readAllBytes())) {
                throw new IllegalArgumentException(
                        "runtime selector owner bytes do not match the verified artifact: " + ownerInternalName);
            }
        }
    }

    /**
     * Reports whether {@code hostClassLoader} is the standard built-in JDK application class loader.
     *
     * @param hostClassLoader class loader to inspect
     * @return {@code true} when {@code hostClassLoader} is the built-in system application loader
     */
    public static boolean isStandardSystemClassLoader(final ClassLoader hostClassLoader) {
        return hostClassLoader == ClassLoader.getSystemClassLoader()
                && hostClassLoader.getClass().getClassLoader() == null
                && BUILTIN_APP_CLASSLOADER_NAME.equals(
                        hostClassLoader.getClass().getName());
    }

    /**
     * Checks whether a {@code jar:} resource URL resolves to {@code entryName} inside {@code expectedRealPath}.
     *
     * @param resourceUrl candidate class resource URL
     * @param entryName expected JAR entry path
     * @param expectedRealPath canonical filesystem path of the verified archive
     * @param resolvedCodeSources memoized map of raw archive paths to canonical paths
     * @return {@code true} when the resource URL matches the verified archive and entry
     */
    public static boolean resourceMatchesVerifiedArchive(
            final URL resourceUrl,
            final String entryName,
            final Path expectedRealPath,
            final Map<String, Path> resolvedCodeSources) {
        if (resourceUrl == null || !"jar".equalsIgnoreCase(resourceUrl.getProtocol())) {
            return false;
        }
        final String spec = resourceUrl.getFile();
        final int separator = spec.indexOf("!/");
        if (separator <= 0) {
            return false;
        }
        if (!entryName.equals(spec.substring(separator + 2))) {
            return false;
        }
        final String archiveSpec = spec.substring(0, separator);
        final Path archivePath = resolveArchiveSpecPath(archiveSpec, resolvedCodeSources);
        return expectedRealPath.equals(archivePath);
    }

    private static Path resolveArchiveSpecPath(final String archiveSpec, final Map<String, Path> cache) {
        final Path cached = cache.get(archiveSpec);
        if (cached != null) {
            return cached;
        }
        final URI archiveUri;
        try {
            archiveUri = URI.create(archiveSpec);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
        if (!"file".equalsIgnoreCase(archiveUri.getScheme())) {
            return null;
        }
        final Path resolved;
        try {
            resolved = Path.of(archiveUri).toRealPath();
        } catch (IllegalArgumentException | FileSystemNotFoundException | IOException unreadable) {
            return null;
        }
        cache.putIfAbsent(archiveSpec, resolved);
        return resolved;
    }

    private static Path resolveCodeSourcePath(final URL location, final Map<String, Path> cache) throws IOException {
        final String key = location.toExternalForm();
        final Path cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        final Path resolved;
        try {
            resolved = Path.of(location.toURI()).toRealPath();
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("runtime selector owner code source is invalid");
        }
        cache.putIfAbsent(key, resolved);
        return resolved;
    }
}

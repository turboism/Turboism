package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.bytecode.RuntimeTransformerLifecycle;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.reflect.HostClassCache;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Locates the Cubism Editor host anchor class, its defining class loader, and its backing JAR artifact. */
public final class HostClassLocator {

    /**
     * Waits up to {@code timeout} for the host anchor class to be loaded and resolves its artifact.
     *
     * @param instrumentation active JVM instrumentation instance
     * @param hostClassName fully-qualified host anchor class name
     * @param timeout maximum duration to wait for class loading
     * @return located host metadata, or empty if not loaded before timeout
     * @throws InterruptedException if interrupted while awaiting class load
     */
    public Optional<LocatedHost> await(
            final Instrumentation instrumentation, final String hostClassName, final Duration timeout)
            throws InterruptedException {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassName, "hostClassName");
        Objects.requireNonNull(timeout, "timeout");
        final Optional<LocatedHost> immediate = findLoaded(instrumentation, hostClassName);
        if (immediate.isPresent() || timeout.isZero() || timeout.isNegative()) {
            return immediate;
        }
        final String hostInternalName = hostClassName.replace('.', '/');
        final Set<String> targetNames = Set.of(hostInternalName);
        final CountDownLatch hostClassDefined = new CountDownLatch(1);
        final AtomicReference<ClassLoader> observedLoader = new AtomicReference<>();
        final ClassFileTransformer observer = new TargetedClassFileTransformer() {
            @Override
            public Set<String> targetInternalNames() {
                return targetNames;
            }

            @Override
            public boolean matchesExpectedLoader(final ClassLoader loader) {
                return loader != null;
            }

            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> classBeingRedefined,
                    final ProtectionDomain protectionDomain,
                    final byte[] classfileBuffer) {
                if (hostInternalName.equals(className)) {
                    if (loader != null) {
                        observedLoader.compareAndSet(null, loader);
                    }
                    hostClassDefined.countDown();
                }
                return null;
            }

            @Override
            public byte[] transform(
                    final Module module,
                    final ClassLoader loader,
                    final String className,
                    final Class<?> classBeingRedefined,
                    final ProtectionDomain protectionDomain,
                    final byte[] classfileBuffer) {
                return transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
            }
        };
        try {
            RuntimeTransformerLifecycle.register(instrumentation, observer, false);
        } catch (RuntimeException unsupported) {
            return findLoaded(instrumentation, hostClassName);
        }
        try {
            final long deadline = System.nanoTime() + timeout.toNanos();
            final Optional<LocatedHost> afterRegister = findLoaded(instrumentation, hostClassName);
            if (afterRegister.isPresent()) {
                return afterRegister;
            }
            final long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0L) {
                return Optional.empty();
            }
            if (hostClassDefined.await(remainingNanos, TimeUnit.NANOSECONDS)) {
                final ClassLoader loader = observedLoader.get();
                if (loader != null) {
                    final Optional<LocatedHost> resolved = resolveFromLoader(hostClassName, loader);
                    if (resolved.isPresent()) {
                        return resolved;
                    }
                }
            }
            return findLoaded(instrumentation, hostClassName);
        } finally {
            try {
                instrumentation.removeTransformer(observer);
            } catch (RuntimeException ignored) {
                // Best-effort cleanup for test stubs.
            }
        }
    }

    /**
     * Searches already-loaded JVM classes for {@code hostClassName}.
     *
     * @param instrumentation active JVM instrumentation instance
     * @param hostClassName fully-qualified host anchor class name
     * @return located host metadata, or empty if not yet loaded
     */
    public Optional<LocatedHost> findLoaded(final Instrumentation instrumentation, final String hostClassName) {
        final Class<?>[] loadedClasses = instrumentation.getAllLoadedClasses();
        if (loadedClasses == null) {
            return Optional.empty();
        }
        for (final Class<?> loadedClass : loadedClasses) {
            if (loadedClass != null && hostClassName.equals(loadedClass.getName())) {
                return Optional.of(toLocatedHost(loadedClass));
            }
        }
        return Optional.empty();
    }

    private static Optional<LocatedHost> resolveFromLoader(final String hostClassName, final ClassLoader loader) {
        try {
            final Class<?> hostClass = HostClassCache.load(loader, hostClassName, false);
            return Optional.of(toLocatedHost(hostClass));
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return Optional.empty();
        }
    }

    private static LocatedHost toLocatedHost(final Class<?> hostClass) {
        final ClassLoader classLoader = hostClass.getClassLoader();
        if (classLoader == null) {
            throw new IllegalStateException("Cubism host class was loaded by the bootstrap classloader");
        }
        return new LocatedHost(hostClass, classLoader, artifactPath(hostClass));
    }

    private static Path artifactPath(final Class<?> hostClass) {
        if (hostClass.getProtectionDomain() == null
                || hostClass.getProtectionDomain().getCodeSource() == null
                || hostClass.getProtectionDomain().getCodeSource().getLocation() == null) {
            throw new IllegalStateException("Cubism host class has no code-source artifact");
        }
        try {
            final URI location = hostClass
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation()
                    .toURI();
            return Path.of(location).toAbsolutePath().normalize();
        } catch (URISyntaxException | IllegalArgumentException exception) {
            throw new IllegalStateException("Cubism host artifact path is invalid", exception);
        }
    }

    /**
     * Located Cubism host class, its defining class loader, and the backing JAR artifact path.
     *
     * @param hostClass resolved Cubism host anchor class
     * @param classLoader class loader owning the Cubism host classes
     * @param artifact filesystem path to the Cubism host JAR artifact
     */
    public record LocatedHost(Class<?> hostClass, ClassLoader classLoader, Path artifact) {
        /**
         * Validates that host class, class loader, and artifact path are non-null.
         *
         * @param hostClass resolved Cubism host anchor class
         * @param classLoader class loader owning the Cubism host classes
         * @param artifact filesystem path to the Cubism host JAR artifact
         */
        public LocatedHost {
            hostClass = Objects.requireNonNull(hostClass, "hostClass");
            classLoader = Objects.requireNonNull(classLoader, "classLoader");
            artifact = Objects.requireNonNull(artifact, "artifact");
        }
    }
}

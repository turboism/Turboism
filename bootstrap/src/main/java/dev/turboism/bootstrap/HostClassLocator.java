package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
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

final class HostClassLocator {

    Optional<LocatedHost> await(
            final Instrumentation instrumentation, final String hostClassName, final Duration timeout)
            throws InterruptedException {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassName, "hostClassName");
        Objects.requireNonNull(timeout, "timeout");
        final Optional<LocatedHost> immediate = findLoaded(instrumentation, hostClassName);
        if (immediate.isPresent()) {
            return immediate;
        }
        final long timeoutNanos = timeout.toNanos();
        if (timeoutNanos <= 0L) {
            return Optional.empty();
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
                    final Module module,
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
        };
        try {
            instrumentation.addTransformer(observer, false);
        } catch (RuntimeException unsupported) {
            return findLoaded(instrumentation, hostClassName);
        }
        try {
            final long deadline = System.nanoTime() + timeoutNanos;
            final Optional<LocatedHost> loadedAfterRegister = findLoaded(instrumentation, hostClassName);
            if (loadedAfterRegister.isPresent()) {
                return loadedAfterRegister;
            }
            final long remainingNanos = deadline - System.nanoTime();
            if (remainingNanos <= 0L) {
                return Optional.empty();
            }
            if (!hostClassDefined.await(remainingNanos, TimeUnit.NANOSECONDS)) {
                return findLoaded(instrumentation, hostClassName);
            }
            return resolveObserved(instrumentation, hostClassName, observedLoader.get());
        } finally {
            try {
                instrumentation.removeTransformer(observer);
            } catch (RuntimeException ignored) {
                // Best-effort cleanup for test stubs.
            }
        }
    }

    private Optional<LocatedHost> resolveObserved(
            final Instrumentation instrumentation, final String hostClassName, final ClassLoader observedLoader) {
        if (observedLoader != null) {
            try {
                return Optional.of(toLocatedHost(Class.forName(hostClassName, false, observedLoader)));
            } catch (ClassNotFoundException | LinkageError ignored) {
                // Fall back to a single loaded-class scan when the observed loader cannot resolve the class directly.
            }
        }
        return findLoaded(instrumentation, hostClassName);
    }

    Optional<LocatedHost> findLoaded(final Instrumentation instrumentation, final String hostClassName) {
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

    private static LocatedHost toLocatedHost(final Class<?> loadedClass) {
        final ClassLoader classLoader = loadedClass.getClassLoader();
        if (classLoader == null) {
            throw new IllegalStateException("Cubism host class was loaded by the bootstrap classloader");
        }
        return new LocatedHost(loadedClass, classLoader, artifactPath(loadedClass));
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

    record LocatedHost(Class<?> hostClass, ClassLoader classLoader, Path artifact) {
        LocatedHost {
            hostClass = Objects.requireNonNull(hostClass, "hostClass");
            classLoader = Objects.requireNonNull(classLoader, "classLoader");
            artifact = Objects.requireNonNull(artifact, "artifact");
        }
    }
}

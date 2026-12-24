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

final class HostClassLocator {

    private static final long FALLBACK_POLL_INTERVAL_MILLIS = 50L;
    private static final long POST_SIGNAL_RETRY_MILLIS = 5L;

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
        final String hostInternalName = hostClassName.replace('.', '/');
        final Set<String> targetNames = Set.of(hostInternalName);
        final CountDownLatch hostClassDefined = new CountDownLatch(1);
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
                    hostClassDefined.countDown();
                }
                return null;
            }
        };
        boolean registered = false;
        try {
            instrumentation.addTransformer(observer, false);
            registered = true;
        } catch (RuntimeException unsupported) {
            // Fall back to bounded polling when a test stub rejects transformer registration.
        }
        try {
            final long deadline = System.nanoTime() + timeout.toNanos();
            do {
                final Optional<LocatedHost> located = findLoaded(instrumentation, hostClassName);
                if (located.isPresent()) {
                    return located;
                }
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    break;
                }
                if (registered && hostClassDefined.getCount() > 0L) {
                    final long waitNanos =
                            Math.min(remainingNanos, TimeUnit.MILLISECONDS.toNanos(FALLBACK_POLL_INTERVAL_MILLIS));
                    // ast-grep-ignore: no-sleep-polling-loop (bounded premain classloader attach retry)
                    if (hostClassDefined.await(waitNanos, TimeUnit.NANOSECONDS)) {
                        // Allow the JVM to finish publishing the newly defined class to the system dictionary.
                        // ast-grep-ignore: no-sleep-polling-loop (bounded premain classloader attach retry)
                        Thread.sleep(Math.min(
                                POST_SIGNAL_RETRY_MILLIS,
                                Math.max(1L, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))));
                    }
                } else {
                    final long sleepMillis = Math.min(
                            registered ? POST_SIGNAL_RETRY_MILLIS : FALLBACK_POLL_INTERVAL_MILLIS,
                            Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos)));
                    // ast-grep-ignore: no-sleep-polling-loop (bounded premain classloader attach retry)
                    Thread.sleep(sleepMillis);
                }
            } while (System.nanoTime() < deadline);
            return findLoaded(instrumentation, hostClassName);
        } finally {
            if (registered) {
                try {
                    instrumentation.removeTransformer(observer);
                } catch (RuntimeException ignored) {
                    // Best-effort cleanup for test stubs.
                }
            }
        }
    }

    Optional<LocatedHost> findLoaded(final Instrumentation instrumentation, final String hostClassName) {
        for (Class<?> loadedClass : LoadedClassIndex.snapshot(instrumentation).named(hostClassName)) {
            final ClassLoader classLoader = loadedClass.getClassLoader();
            if (classLoader == null) {
                throw new IllegalStateException("Cubism host class was loaded by the bootstrap classloader");
            }
            return Optional.of(new LocatedHost(loadedClass, classLoader, artifactPath(loadedClass)));
        }
        return Optional.empty();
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

package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.test.Stubs;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostClassLocatorTest {

    @TempDir
    Path tempDir;

    @Test
    void awaitReturnsImmediatelyWhenHostClassAlreadyLoadedWithoutRegisteringTransformer() throws Exception {
        final AtomicInteger scanCount = new AtomicInteger();
        final AtomicInteger addTransformerCount = new AtomicInteger();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HostClassLocatorTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> {
                        scanCount.incrementAndGet();
                        yield new Class<?>[] {null, String.class, HostClassLocatorTest.class};
                    }
                    case "addTransformer" -> {
                        addTransformerCount.incrementAndGet();
                        yield null;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });

        final Optional<HostClassLocator.LocatedHost> located = new HostClassLocator()
                .await(instrumentation, HostClassLocatorTest.class.getName(), Duration.ofSeconds(2));

        assertTrue(located.isPresent(), "preloaded host class must be found immediately");
        assertEquals(HostClassLocatorTest.class, located.orElseThrow().hostClass());
        assertEquals(1, scanCount.get(), "preloaded host class must require only a single loaded-class scan");
        assertEquals(0, addTransformerCount.get(), "preloaded host class must not register a transformer");
    }

    @Test
    void awaitWakesPromptlyWhenTransformerObservesHostClassAndRemovesObserver() throws Exception {
        final AtomicReference<ClassFileTransformer> registered = new AtomicReference<>();
        final AtomicBoolean removed = new AtomicBoolean();
        final AtomicInteger scanCount = new AtomicInteger();
        final CountDownLatch observerRegistered = new CountDownLatch(1);
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HostClassLocatorTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> {
                        scanCount.incrementAndGet();
                        yield new Class<?>[0];
                    }
                    case "addTransformer" -> {
                        registered.set((ClassFileTransformer) args[0]);
                        observerRegistered.countDown();
                        yield null;
                    }
                    case "removeTransformer" -> {
                        if (args[0] == registered.get()) {
                            removed.set(true);
                            yield true;
                        }
                        yield false;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });

        final String targetName = HostClassLocatorTest.class.getName();
        final String targetInternalName = targetName.replace('.', '/');
        final Thread notifier = new Thread(() -> {
            try {
                if (observerRegistered.await(2, TimeUnit.SECONDS)) {
                    registered
                            .get()
                            .transform(
                                    null,
                                    HostClassLocatorTest.class.getClassLoader(),
                                    targetInternalName,
                                    null,
                                    null,
                                    null);
                }
            } catch (Exception ignored) {
                Thread.currentThread().interrupt();
            }
        });
        notifier.start();
        try {
            final Optional<HostClassLocator.LocatedHost> located =
                    new HostClassLocator().await(instrumentation, targetName, Duration.ofSeconds(2));
            assertTrue(located.isPresent(), "locator must observe the notified host class");
            assertEquals(HostClassLocatorTest.class, located.orElseThrow().hostClass());
            assertEquals(
                    HostClassLocatorTest.class.getClassLoader(),
                    located.orElseThrow().classLoader());
            assertTrue(removed.get(), "locator must remove its temporary transformer");
            assertEquals(
                    2,
                    scanCount.get(),
                    "event-driven wait must resolve via observed ClassLoader with only pre- and post-register scans");
        } finally {
            notifier.join(2_000L);
        }
    }

    @Test
    void awaitReturnsEmptyOnTimeoutWithoutPollingAndRemovesObserver() throws Exception {
        final AtomicReference<ClassFileTransformer> registered = new AtomicReference<>();
        final AtomicBoolean removed = new AtomicBoolean();
        final AtomicInteger scanCount = new AtomicInteger();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HostClassLocatorTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> {
                        scanCount.incrementAndGet();
                        yield new Class<?>[0];
                    }
                    case "addTransformer" -> {
                        registered.set((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        if (args[0] == registered.get()) {
                            removed.set(true);
                            yield true;
                        }
                        yield false;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });

        final Optional<HostClassLocator.LocatedHost> located = new HostClassLocator()
                .await(instrumentation, "dev.turboism.nonexistent.NeverLoadedHost", Duration.ofMillis(120));

        assertTrue(located.isEmpty(), "unobserved host class must time out to empty");
        assertTrue(removed.get(), "locator must remove its temporary transformer on timeout");
        assertEquals(
                3,
                scanCount.get(),
                "timeout path must not poll; only immediate, post-register, and final scans are allowed");
    }

    @Test
    void awaitDegradesDeterministicallyWithoutPollingWhenAddTransformerFails() throws Exception {
        final AtomicInteger scanCount = new AtomicInteger();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HostClassLocatorTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> {
                        scanCount.incrementAndGet();
                        yield new Class<?>[0];
                    }
                    case "addTransformer" -> throw new UnsupportedOperationException("transformer unsupported");
                    default -> Stubs.defaultValue(method.getReturnType());
                });

        final long startNanos = System.nanoTime();
        final Optional<HostClassLocator.LocatedHost> located = new HostClassLocator()
                .await(instrumentation, "dev.turboism.nonexistent.NeverLoadedHost", Duration.ofSeconds(5));
        final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertTrue(located.isEmpty(), "unloaded host class must return empty when transformer registration fails");
        assertEquals(
                2,
                scanCount.get(),
                "failed transformer registration must perform only the immediate and single fallback scan");
        assertTrue(elapsedMillis < 500L, "failed transformer registration must not sleep or poll for timeout");
    }

    @Test
    void findLoadedRejectsBootstrapClassLoaderHostClass() {
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HostClassLocatorTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" -> new Class<?>[] {String.class};
                    default -> Stubs.defaultValue(method.getReturnType());
                });

        assertThrows(
                IllegalStateException.class,
                () -> new HostClassLocator().findLoaded(instrumentation, String.class.getName()));
    }

    @Test
    void extractVerificationRecordSkipsRewriteWhenBytesMatchAndRepairsDrift() throws Exception {
        final String recordName = "cubism-5.3.05-project-workspace.json";
        final Path first = HookEnvironment.extractVerificationRecord(tempDir, recordName);
        final FileTime sentinelTime = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
        Files.setLastModifiedTime(first, sentinelTime);

        final Path second = HookEnvironment.extractVerificationRecord(tempDir, recordName);
        assertEquals(first, second);
        assertEquals(sentinelTime, Files.getLastModifiedTime(second), "unchanged record must not be rewritten");

        Files.writeString(second, "corrupted");
        HookEnvironment.extractVerificationRecord(tempDir, recordName);
        assertTrue(Files.size(second) > "corrupted".length(), "drifted record must be overwritten");
    }
}

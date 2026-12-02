package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostClassLocatorTest {

    @TempDir
    Path tempDir;

    @Test
    void awaitWakesPromptlyWhenTransformerObservesHostClassAndRemovesObserver() throws Exception {
        final AtomicReference<ClassFileTransformer> registered = new AtomicReference<>();
        final AtomicBoolean removed = new AtomicBoolean();
        final AtomicBoolean loaded = new AtomicBoolean();
        final CountDownLatch observerRegistered = new CountDownLatch(1);
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HostClassLocatorTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAllLoadedClasses" ->
                        loaded.get() ? new Class<?>[] {HostClassLocatorTest.class} : new Class<?>[0];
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
                    loaded.set(true);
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
            assertTrue(removed.get(), "locator must remove its temporary transformer");
        } finally {
            notifier.join(2_000L);
        }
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

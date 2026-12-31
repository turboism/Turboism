package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.reflect.HostSlotRegistry;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

final class HistoryHookLifecycleTest {

    private static final String CALLBACK_KEY = "dev.turboism.test.history-hook-lifecycle.slot";
    private static final String PRIMARY_INTERNAL = "dev/turboism/test/LifecyclePrimaryTarget";
    private static final String SECONDARY_INTERNAL = "dev/turboism/test/LifecycleSecondaryTarget";

    private static final HistoryHookLifecycle.Messages MESSAGES = new HistoryHookLifecycle.Messages(
            "Test hook installation failed",
            "Test callback slot already owned",
            "Test target not modifiable: ",
            "Test hook retransformation failed: ",
            "Test target not patched: ",
            "Test hook cleanup failed");

    @AfterEach
    void cleanupSlot() {
        System.getProperties().remove(CALLBACK_KEY);
    }

    @Test
    void installAndCloseAreIdempotentAndPublishSlot() throws Exception {
        final TestLoader loader = new TestLoader();
        final Class<?> primary = loader.defineEmpty(PRIMARY_INTERNAL);
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        final Object receiver = new Object();
        assertFalse(lifecycle.isInstalled());
        assertEquals(List.of(), lifecycle.retransformedClassNames());

        lifecycle.install(receiver);
        assertTrue(lifecycle.isInstalled());
        assertEquals(List.of(primary.getName()), lifecycle.retransformedClassNames());
        assertSame(receiver, System.getProperties().get(CALLBACK_KEY));
        assertEquals(1, inst.addCalls.get());
        assertEquals(1, inst.retransformBatches.size());

        // Second install is a no-op
        lifecycle.install(new Object());
        assertEquals(1, inst.addCalls.get());
        assertSame(receiver, System.getProperties().get(CALLBACK_KEY));

        lifecycle.close();
        assertFalse(lifecycle.isInstalled());
        assertEquals(List.of(), lifecycle.retransformedClassNames());
        assertNull(System.getProperties().get(CALLBACK_KEY));
        assertEquals(1, inst.removeCalls.get());
        assertEquals(2, inst.retransformBatches.size());

        // Second close is a no-op
        lifecycle.close();
        assertEquals(1, inst.removeCalls.get());
        assertEquals(2, inst.retransformBatches.size());
    }

    @Test
    void unavailableRetransformationResetsInstalledFlag() {
        final TestLoader loader = new TestLoader();
        loader.defineEmpty(PRIMARY_INTERNAL);
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));
        inst.retransformSupported.set(false);

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.JOINED_TARGETS,
                MESSAGES);

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> lifecycle.install(new Object()));
        assertEquals("Class retransformation is unavailable.", error.getMessage());
        assertFalse(lifecycle.isInstalled());
        assertEquals(0, inst.addCalls.get());
        assertNull(System.getProperties().get(CALLBACK_KEY));
    }

    @Test
    void slotConflictFailsAndPreservesExistingOwner() {
        final TestLoader loader = new TestLoader();
        loader.defineEmpty(PRIMARY_INTERNAL);
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));

        final Object existingOwner = new Object();
        assertNull(HostSlotRegistry.putIfAbsent(CALLBACK_KEY, existingOwner));

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> lifecycle.install(new Object()));
        assertEquals(MESSAGES.slotAlreadyOwned(), error.getMessage());
        assertFalse(lifecycle.isInstalled());
        assertSame(existingOwner, System.getProperties().get(CALLBACK_KEY));
        assertEquals(0, inst.addCalls.get());
    }

    @Test
    void optionalSecondaryTargetToleratesClassNotFoundWhileRequiredTargetFails() throws Exception {
        final TestLoader loader = new TestLoader();
        final Class<?> primary = loader.defineEmpty(PRIMARY_INTERNAL);
        // SECONDARY_INTERNAL is intentionally not defined in loader
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));

        final HistoryHookLifecycle<Object> optionalSecondary = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(
                        new HistoryHookLifecycle.Target(
                                PRIMARY_INTERNAL, true, () -> transformer.countFor(PRIMARY_INTERNAL)),
                        new HistoryHookLifecycle.Target(
                                SECONDARY_INTERNAL, false, () -> transformer.countFor(SECONDARY_INTERNAL))),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.JOINED_TARGETS,
                MESSAGES);

        optionalSecondary.install(new Object());
        assertTrue(optionalSecondary.isInstalled());
        assertEquals(List.of(primary.getName()), optionalSecondary.retransformedClassNames());
        optionalSecondary.close();

        final HistoryHookLifecycle<Object> requiredMissing = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(
                        SECONDARY_INTERNAL, true, () -> transformer.countFor(SECONDARY_INTERNAL))),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.JOINED_TARGETS,
                MESSAGES);

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> requiredMissing.install(new Object()));
        assertTrue(error.getMessage().contains(SECONDARY_INTERNAL.replace('/', '.')));
        assertFalse(requiredMissing.isInstalled());
    }

    @Test
    void partialPrepareFailureRollsBackAlreadyLoadedTarget() {
        final TestLoader loader = new TestLoader();
        final Class<?> primary = loader.defineEmpty(PRIMARY_INTERNAL);
        // SECONDARY_INTERNAL is intentionally missing so target 2 fails during prepareAndRegister
        final CountingTransformer t1 = new CountingTransformer();
        final CountingTransformer t2 = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(t1, t2));

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(t1, t2),
                List.of(
                        new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, t1::count),
                        new HistoryHookLifecycle.Target(SECONDARY_INTERNAL, true, t2::count)),
                HistoryHookLifecycle.RestoreMode.UNFILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> lifecycle.install(new Object()));
        assertTrue(error.getMessage().contains(SECONDARY_INTERNAL.replace('/', '.')));
        assertFalse(lifecycle.isInstalled());
        assertEquals(List.of(), lifecycle.retransformedClassNames());
        assertNull(System.getProperties().get(CALLBACK_KEY));
        assertEquals(2, inst.removeCalls.get(), "both transformers must be removed during rollback");
        assertTrue(inst.active.isEmpty(), "no transformers may remain active after rollback");
        assertEquals(
                List.of(List.of(primary)),
                inst.retransformBatches,
                "rollback must retransform and restore target 1 that loaded before target 2 failed");
    }

    @Test
    void deferredBatchWeaveAndRollbackResetStateCleanly() throws Exception {
        final TestLoader loader = new TestLoader();
        final Class<?> primary = loader.defineEmpty(PRIMARY_INTERNAL);
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        final List<BatchRetransform.Participant> deferred = new ArrayList<>();
        try (AutoCloseable ignored = BatchRetransform.openWeaveSink(new BatchRetransform.WeaveSink() {
            @Override
            public void defer(final BatchRetransform.Participant participant) {
                deferred.add(participant);
            }

            @Override
            public void afterWeave(final Runnable action) {
                action.run();
            }
        })) {
            lifecycle.install(new Object());
        }

        assertEquals(1, deferred.size());
        assertEquals(0, inst.addCalls.get(), "deferred install must not register transformer until prepareAndRegister");

        final BatchRetransform.Participant participant = deferred.get(0);
        final List<Class<?>> targets = participant.prepareAndRegister();
        assertEquals(List.of(primary), targets);
        assertEquals(1, inst.addCalls.get());
        assertNotNull(System.getProperties().get(CALLBACK_KEY));

        // Simulate batch rollback
        participant.resetAfterBatchRollback();
        assertFalse(lifecycle.isInstalled());
        assertEquals(List.of(), lifecycle.retransformedClassNames());
        assertNull(System.getProperties().get(CALLBACK_KEY));
        assertEquals(1, inst.removeCalls.get());
    }

    @Test
    void installRollbackAttachesCleanupFailureAsSuppressed() {
        final TestLoader loader = new TestLoader();
        loader.defineEmpty(PRIMARY_INTERNAL);
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));
        inst.retransformFailure = classes -> new IllegalStateException("weave failed");
        inst.removeFailure = t -> new IllegalStateException("remove failed");

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> lifecycle.install(new Object()));
        assertTrue(error.getMessage().startsWith(MESSAGES.retransformationFailedPrefix()));
        assertEquals(1, error.getSuppressed().length, "cleanup failure must be attached as suppressed");
        assertEquals(MESSAGES.cleanupFailed(), error.getSuppressed()[0].getMessage());
        assertFalse(lifecycle.isInstalled());
        assertNull(System.getProperties().get(CALLBACK_KEY));
    }

    @Test
    void closeAggregatesMultiTransformerRemovalAndRestorationFailures() throws Exception {
        final TestLoader loader = new TestLoader();
        loader.defineEmpty(PRIMARY_INTERNAL);
        loader.defineEmpty(SECONDARY_INTERNAL);
        final CountingTransformer t1 = new CountingTransformer();
        final CountingTransformer t2 = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(t1, t2));

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(t1, t2),
                List.of(
                        new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, t1::count),
                        new HistoryHookLifecycle.Target(SECONDARY_INTERNAL, true, t2::count)),
                HistoryHookLifecycle.RestoreMode.UNFILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        lifecycle.install(new Object());
        assertTrue(lifecycle.isInstalled());

        inst.removeFailure = t -> t == t1 ? new IllegalStateException("remove t1 failed") : null;
        inst.retransformFailure = classes -> new IllegalStateException("restore failed");

        final IllegalStateException error = assertThrows(IllegalStateException.class, lifecycle::close);
        assertEquals(MESSAGES.cleanupFailed(), error.getMessage());
        assertNotNull(error.getCause());
        assertEquals("remove t1 failed", error.getCause().getMessage());
        assertEquals(1, error.getCause().getSuppressed().length);
        assertEquals("restore failed", error.getCause().getSuppressed()[0].getMessage());
        assertEquals(2, inst.removeCalls.get(), "both transformers must be attempted on close");
        assertNull(System.getProperties().get(CALLBACK_KEY), "slot must still be cleared");
    }

    @Test
    void fatalErrorDuringInstallOrClosePropagatesImmediately() throws Exception {
        final TestLoader loader = new TestLoader();
        loader.defineEmpty(PRIMARY_INTERNAL);
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));
        inst.retransformFailure = classes -> new OutOfMemoryError("fatal during weave");

        final HistoryHookLifecycle<Object> installFatal = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        assertThrows(OutOfMemoryError.class, () -> installFatal.install(new Object()));
        // Clean up the slot left by fatal abort before testing close fatal error
        System.getProperties().remove(CALLBACK_KEY);

        inst.retransformFailure = null;
        final HistoryHookLifecycle<Object> closeFatal = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);
        closeFatal.install(new Object());
        inst.retransformFailure = classes -> new OutOfMemoryError("fatal during close");
        assertThrows(OutOfMemoryError.class, closeFatal::close);
    }

    @Test
    void restoreModesPreserveDirectFilteredAndUnfilteredSemantics() throws Exception {
        final TestLoader loader = new TestLoader();
        final Class<?> primary = loader.defineEmpty(PRIMARY_INTERNAL);
        final Class<?> secondary = loader.defineEmpty(SECONDARY_INTERNAL);

        // 1. DIRECT_RETRANSFORM: invokes retransformClasses directly without per-class fallback
        final CountingTransformer directTx = new CountingTransformer();
        final RecordingInstrumentation directInst = new RecordingInstrumentation(loader, List.of(directTx));
        final HistoryHookLifecycle<Object> direct = new HistoryHookLifecycle<>(
                directInst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(directTx),
                List.of(
                        new HistoryHookLifecycle.Target(
                                PRIMARY_INTERNAL, true, () -> directTx.countFor(PRIMARY_INTERNAL)),
                        new HistoryHookLifecycle.Target(
                                SECONDARY_INTERNAL, true, () -> directTx.countFor(SECONDARY_INTERNAL))),
                HistoryHookLifecycle.RestoreMode.DIRECT_RETRANSFORM,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);
        direct.install(new Object());
        directInst.retransformBatches.clear();
        directInst.retransformFailure = classes -> new IllegalStateException("direct batch failed");
        assertThrows(IllegalStateException.class, direct::close);
        assertEquals(
                1,
                directInst.retransformBatches.size(),
                "DIRECT_RETRANSFORM must call instrumentation.retransformClasses directly without per-class fallback");

        // 2. FILTERED_FALLBACK: filters non-modifiable classes and skips restoreOrDefer when empty
        final CountingTransformer filteredTx = new CountingTransformer();
        final RecordingInstrumentation filteredInst = new RecordingInstrumentation(loader, List.of(filteredTx));
        final HistoryHookLifecycle<Object> filtered = new HistoryHookLifecycle<>(
                filteredInst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(filteredTx),
                List.of(
                        new HistoryHookLifecycle.Target(
                                PRIMARY_INTERNAL, true, () -> filteredTx.countFor(PRIMARY_INTERNAL)),
                        new HistoryHookLifecycle.Target(
                                SECONDARY_INTERNAL, true, () -> filteredTx.countFor(SECONDARY_INTERNAL))),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.JOINED_TARGETS,
                MESSAGES);
        filtered.install(new Object());
        filteredInst.modifiablePredicate = c -> false;
        try (BatchRetransform.RestoreBatch batch = BatchRetransform.beginRestoreBatch(Function.identity())) {
            batch.beginOwner("filtered");
            filtered.close();
            assertFalse(
                    batch.endOwner(), "FILTERED_FALLBACK must skip restoreOrDefer when no modifiable classes remain");
        }

        // 2b. FILTERED_FALLBACK outside restore batch uses retransformWithFallback (per-class fallback on failure)
        filteredInst.modifiablePredicate = c -> true;
        filtered.install(new Object());
        filteredInst.retransformBatches.clear();
        filteredInst.retransformFailure = classes -> classes.length > 1
                ? new IllegalStateException("batch failed")
                : (classes[0] == secondary ? new IllegalStateException("secondary failed") : null);
        assertThrows(IllegalStateException.class, filtered::close);
        assertEquals(
                3,
                filteredInst.retransformBatches.size(),
                "FILTERED_FALLBACK must fall back to per-class retransformClasses on batch failure");
        assertEquals(List.of(primary, secondary), filteredInst.retransformBatches.get(0));
        assertEquals(List.of(primary), filteredInst.retransformBatches.get(1));
        assertEquals(List.of(secondary), filteredInst.retransformBatches.get(2));

        // 3. UNFILTERED_FALLBACK: still invokes restoreOrDefer even when no modifiable classes remain
        final CountingTransformer unfilteredTx = new CountingTransformer();
        final RecordingInstrumentation unfilteredInst = new RecordingInstrumentation(loader, List.of(unfilteredTx));
        final HistoryHookLifecycle<Object> unfiltered = new HistoryHookLifecycle<>(
                unfilteredInst.proxy(),
                loader,
                CALLBACK_KEY,
                List.of(unfilteredTx),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, unfilteredTx::count)),
                HistoryHookLifecycle.RestoreMode.UNFILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);
        unfiltered.install(new Object());
        unfilteredInst.modifiablePredicate = c -> false;
        try (BatchRetransform.RestoreBatch batch = BatchRetransform.beginRestoreBatch(Function.identity())) {
            batch.beginOwner("unfiltered");
            unfiltered.close();
            assertTrue(
                    batch.endOwner(),
                    "UNFILTERED_FALLBACK must still delegate to restoreOrDefer without prior empty-list skipping");
            batch.flush(null, null);
        }
    }

    private static final class CountingTransformer implements ClassFileTransformer {
        private final AtomicLong total = new AtomicLong();
        private final Map<String, AtomicLong> byOwner = new ConcurrentHashMap<>();
        private final AtomicBoolean incrementOnTransform = new AtomicBoolean(true);

        @Override
        public byte[] transform(
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer) {
            if (!incrementOnTransform.get()) {
                return null;
            }
            total.incrementAndGet();
            byOwner.computeIfAbsent(className, k -> new AtomicLong()).incrementAndGet();
            return classfileBuffer;
        }

        long count() {
            return total.get();
        }

        long countFor(final String ownerInternalName) {
            final AtomicLong counter = byOwner.get(ownerInternalName);
            return counter == null ? 0L : counter.get();
        }
    }

    private static final class RecordingInstrumentation {
        private final TestLoader loader;
        private final List<ClassFileTransformer> active = new ArrayList<>();
        private final AtomicBoolean retransformSupported = new AtomicBoolean(true);
        private final AtomicInteger addCalls = new AtomicInteger();
        private final AtomicInteger removeCalls = new AtomicInteger();
        private final List<List<Class<?>>> retransformBatches = new ArrayList<>();
        private Predicate<Class<?>> modifiablePredicate = c -> true;
        private Function<Class<?>[], Throwable> retransformFailure;
        private Function<ClassFileTransformer, Throwable> removeFailure;

        private RecordingInstrumentation(final TestLoader loader, final List<ClassFileTransformer> unused) {
            this.loader = loader;
        }

        private Instrumentation proxy() {
            return (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported" -> retransformSupported.get();
                        case "getAllLoadedClasses" -> loader.loadedClasses();
                        case "isModifiableClass" -> modifiablePredicate.test((Class<?>) args[0]);
                        case "addTransformer" -> {
                            addCalls.incrementAndGet();
                            active.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> {
                            removeCalls.incrementAndGet();
                            final ClassFileTransformer tx = (ClassFileTransformer) args[0];
                            final Throwable fail = removeFailure == null ? null : removeFailure.apply(tx);
                            if (fail != null) {
                                throw fail;
                            }
                            yield active.remove(tx);
                        }
                        case "retransformClasses" -> {
                            final Class<?>[] classes = (Class<?>[]) args[0];
                            retransformBatches.add(List.of(classes));
                            final Throwable fail =
                                    retransformFailure == null ? null : retransformFailure.apply(classes);
                            if (fail != null) {
                                throw fail;
                            }
                            for (final Class<?> clazz : classes) {
                                final String internal = clazz.getName().replace('.', '/');
                                final byte[] bytes = loader.bytesByInternal.get(internal);
                                for (final ClassFileTransformer tx : List.copyOf(active)) {
                                    tx.transform(clazz.getModule(), loader, internal, clazz, null, bytes);
                                }
                            }
                            yield null;
                        }
                        case "toString" -> "RecordingInstrumentation";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    @Test
    void unloadedTargetIsStaticallyVerifiedWithoutLoadingWovenLazilyAndRestoredOnClose(@TempDir final Path tempDir)
            throws Exception {
        final Path jar = writeSyntheticHostJar(tempDir.resolve("host.jar"), List.of(PRIMARY_INTERNAL));
        final TestLoader loader = new TestLoader();
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                jar,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        lifecycle.install(new Object());
        assertTrue(lifecycle.isInstalled());
        assertTrue(loader.loadClassCalls.isEmpty(), "unloaded target must not trigger ClassLoader.loadClass");
        assertTrue(inst.retransformBatches.isEmpty(), "unloaded target must not be eagerly retransformed");
        assertEquals(1, inst.active.size(), "lazy transformer must stay registered");

        // Simulate first-time class load triggering the registered transformer.
        final Class<?> lazyLoaded = loader.defineEmptyWithTransform(PRIMARY_INTERNAL, inst.active);
        assertEquals(1, transformer.count());

        lifecycle.close();
        assertFalse(lifecycle.isInstalled());
        assertTrue(inst.active.isEmpty(), "close must remove registered transformer");
        assertEquals(
                List.of(List.of(lazyLoaded)),
                inst.retransformBatches,
                "close must fresh-discover and restore lazily woven target");
    }

    @Test
    void unloadedTargetMissingFromHostArtifactFailsClosedForRequiredAndSkipsOptional(@TempDir final Path tempDir)
            throws Exception {
        final Path jar = writeSyntheticHostJar(tempDir.resolve("host-missing.jar"), List.of(PRIMARY_INTERNAL));
        final TestLoader loader = new TestLoader();
        final CountingTransformer transformer = new CountingTransformer();
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(transformer));

        final HistoryHookLifecycle<Object> requiredMissing = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                jar,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(new HistoryHookLifecycle.Target(SECONDARY_INTERNAL, true, transformer::count)),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        final IllegalStateException error =
                assertThrows(IllegalStateException.class, () -> requiredMissing.install(new Object()));
        assertTrue(error.getMessage().contains(SECONDARY_INTERNAL.replace('/', '.')));
        assertFalse(requiredMissing.isInstalled());
        assertTrue(inst.active.isEmpty(), "failed required target must roll back transformers");
        assertNull(System.getProperties().get(CALLBACK_KEY));

        final HistoryHookLifecycle<Object> optionalMissing = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                jar,
                CALLBACK_KEY,
                List.of(transformer),
                List.of(
                        new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, transformer::count),
                        new HistoryHookLifecycle.Target(SECONDARY_INTERNAL, false, transformer::count)),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);

        optionalMissing.install(new Object());
        assertTrue(optionalMissing.isInstalled());
        optionalMissing.close();
    }

    @Test
    void lazyVerificationFailureTriggersFailClosedCloseAndCallback(@TempDir final Path tempDir) throws Exception {
        final Path jar = writeSyntheticHostJar(tempDir.resolve("host-fail.jar"), List.of(PRIMARY_INTERNAL));
        final TestLoader loader = new TestLoader();
        final CountingTransformer nonMatching = new CountingTransformer();
        nonMatching.incrementOnTransform.set(false);
        final RecordingInstrumentation inst = new RecordingInstrumentation(loader, List.of(nonMatching));
        final AtomicInteger failureCallbackCount = new AtomicInteger();

        final HistoryHookLifecycle<Object> lifecycle = new HistoryHookLifecycle<>(
                inst.proxy(),
                loader,
                jar,
                CALLBACK_KEY,
                List.of(nonMatching),
                List.of(new HistoryHookLifecycle.Target(PRIMARY_INTERNAL, true, nonMatching::count)),
                HistoryHookLifecycle.RestoreMode.FILTERED_FALLBACK,
                HistoryHookLifecycle.InlineFailureFormat.FIRST_TARGET,
                MESSAGES);
        lifecycle.setLazyFailureCallback(failureCallbackCount::incrementAndGet);

        lifecycle.install(new Object());
        assertTrue(lifecycle.isInstalled());

        loader.defineEmptyWithTransform(PRIMARY_INTERNAL, inst.active);
        assertFalse(lifecycle.isInstalled(), "lazy verification failure must close lifecycle");
        assertTrue(inst.active.isEmpty(), "lazy verification failure must remove transformers");
        assertNull(System.getProperties().get(CALLBACK_KEY), "lazy verification failure must clear callback slot");
        assertEquals(1, failureCallbackCount.get(), "lazy failure callback must fire once");
    }

    private static Path writeSyntheticHostJar(final Path jarPath, final List<String> internalNames) throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (final String internalName : internalNames) {
                out.putNextEntry(new JarEntry(internalName + ".class"));
                out.write(emptyClassBytes(internalName));
                out.closeEntry();
            }
        }
        return jarPath;
    }

    private static byte[] emptyClassBytes(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final var init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class TestLoader extends ClassLoader {
        private final Map<String, byte[]> bytesByInternal = new LinkedHashMap<>();
        private final List<Class<?>> definedClasses = new ArrayList<>();
        private final Set<String> loadClassCalls = ConcurrentHashMap.newKeySet();

        private TestLoader() {
            super(HistoryHookLifecycleTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            loadClassCalls.add(name);
            return super.loadClass(name, resolve);
        }

        private Class<?>[] loadedClasses() {
            return definedClasses.toArray(Class<?>[]::new);
        }

        private Class<?> defineEmpty(final String internalName) {
            final byte[] bytes = emptyClassBytes(internalName);
            bytesByInternal.put(internalName, bytes);
            final Class<?> defined = defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
            definedClasses.add(defined);
            return defined;
        }

        private Class<?> defineEmptyWithTransform(
                final String internalName, final List<ClassFileTransformer> transformers) throws Exception {
            byte[] bytes = emptyClassBytes(internalName);
            bytesByInternal.put(internalName, bytes);
            for (final ClassFileTransformer tx : List.copyOf(transformers)) {
                final byte[] next = tx.transform(null, this, internalName, null, null, bytes);
                if (next != null) {
                    bytes = next;
                }
            }
            final Class<?> defined = defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
            definedClasses.add(defined);
            return defined;
        }
    }
}

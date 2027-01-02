package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.test.Stubs;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

final class HookInstallSessionTest {

    @Test
    void selectsOnlyHostLoaderFromSameNameCollisionBucketOnInstallAndRestore() throws Exception {
        final DefiningLoader hostLoader = new DefiningLoader();
        final DefiningLoader siblingLoader = new DefiningLoader();
        final byte[] targetBytes = readClassBytes(CollisionTarget.class);
        final Class<?> hostTarget = hostLoader.define(CollisionTarget.class.getName(), targetBytes);
        final Class<?> siblingTarget = siblingLoader.define(CollisionTarget.class.getName(), targetBytes);
        assertNotSame(hostTarget, siblingTarget);
        assertEquals(hostTarget.getName(), siblingTarget.getName());

        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(
                () -> new Class<?>[] {siblingTarget, hostTarget, OtherTarget.class}, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final HookInstallSession session = HookInstallSession.builder(
                        instrumentation, hostLoader, List.of(CollisionTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .afterRetransform(afterTargets::addAll)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .build();

        session.install();
        assertEquals(List.of(hostTarget), afterTargets);
        assertEquals(List.of(hostTarget), retransformed);

        retransformed.clear();
        session.close();
        assertEquals(List.of(hostTarget), retransformed);
    }

    @Test
    void deduplicatesTargetClassNamesPreservingOrderOnInstallAndRestore() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(
                () -> new Class<?>[] {OtherTarget.class, CollisionTarget.class}, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final HookInstallSession session = HookInstallSession.builder(
                        instrumentation,
                        CollisionTarget.class.getClassLoader(),
                        List.of(
                                CollisionTarget.class.getName(),
                                OtherTarget.class.getName(),
                                CollisionTarget.class.getName(),
                                OtherTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .afterRetransform(afterTargets::addAll)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .build();

        session.install();
        assertEquals(List.of(CollisionTarget.class, OtherTarget.class), afterTargets);
        assertEquals(List.of(CollisionTarget.class, OtherTarget.class), retransformed);

        retransformed.clear();
        session.close();
        assertEquals(List.of(CollisionTarget.class, OtherTarget.class), retransformed);
    }

    @Test
    void handlesEmptyTargetClassNamesWithoutRetransforming() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation =
                fakeInstrumentation(() -> new Class<?>[] {CollisionTarget.class}, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final HookInstallSession session = HookInstallSession.builder(
                        instrumentation, CollisionTarget.class.getClassLoader(), List.of())
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .afterRetransform(afterTargets::addAll)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .build();

        session.install();
        assertTrue(afterTargets.isEmpty());
        assertTrue(retransformed.isEmpty());

        session.close();
        assertTrue(retransformed.isEmpty());
    }

    @Test
    void rejectsNullElementInTargetClassNames() {
        final Instrumentation instrumentation = fakeInstrumentation(() -> new Class<?>[0], type -> true, List.of());
        final List<String> withNull = Arrays.asList(CollisionTarget.class.getName(), null);

        assertThrows(
                NullPointerException.class,
                () -> HookInstallSession.builder(instrumentation, CollisionTarget.class.getClassLoader(), withNull)
                        .transformer(new ClassFileTransformer() {})
                        .build());
    }

    @Test
    void filtersUnmodifiableClassesOnBothInstallAndRestore() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(
                () -> new Class<?>[] {CollisionTarget.class, OtherTarget.class},
                type -> type != OtherTarget.class,
                retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final List<Class<?>> afterTargets = new ArrayList<>();
        final HookInstallSession session = HookInstallSession.builder(
                        instrumentation,
                        CollisionTarget.class.getClassLoader(),
                        List.of(CollisionTarget.class.getName(), OtherTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .afterRetransform(afterTargets::addAll)
                .restorePolicy(HookInstallSession.RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE)
                .build();

        session.install();
        assertEquals(List.of(CollisionTarget.class), afterTargets);
        assertEquals(List.of(CollisionTarget.class), retransformed);

        retransformed.clear();
        session.close();
        assertEquals(List.of(CollisionTarget.class), retransformed);
    }

    @Test
    void resolvesExactTargetsAccuratelyAmongManyUnrelatedLoadedClasses() throws Exception {
        final DefiningLoader hostLoader = new DefiningLoader();
        final DefiningLoader otherLoader = new DefiningLoader();
        final byte[] templateBytes = readClassBytes(Unrelated0000.class);
        final int unrelatedCount = 1500;
        final Class<?>[] loaded = new Class<?>[unrelatedCount + 3];
        for (int index = 0; index < unrelatedCount; index++) {
            final String suffix = String.format("Unrelated%04d", index);
            final String binaryName = Unrelated0000.class.getName().replace("Unrelated0000", suffix);
            final byte[] patched = replaceAscii(templateBytes, "Unrelated0000", suffix);
            loaded[index] = hostLoader.define(binaryName, patched);
        }
        final byte[] targetBytes = readClassBytes(CollisionTarget.class);
        final byte[] otherBytes = readClassBytes(OtherTarget.class);
        final Class<?> hostTarget = hostLoader.define(CollisionTarget.class.getName(), targetBytes);
        final Class<?> wrongLoaderTarget = otherLoader.define(CollisionTarget.class.getName(), targetBytes);
        final Class<?> hostOther = hostLoader.define(OtherTarget.class.getName(), otherBytes);
        loaded[unrelatedCount] = wrongLoaderTarget;
        loaded[unrelatedCount + 1] = hostTarget;
        loaded[unrelatedCount + 2] = hostOther;

        final AtomicReference<Class<?>[]> liveClasses = new AtomicReference<>(loaded);
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(liveClasses::get, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final HookInstallSession session = HookInstallSession.builder(
                        instrumentation,
                        hostLoader,
                        List.of(CollisionTarget.class.getName(), OtherTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .build();

        session.install();
        assertEquals(List.of(hostTarget, hostOther), retransformed);

        retransformed.clear();
        session.close();
        assertEquals(List.of(hostTarget, hostOther), retransformed);
    }

    @Test
    void restoreUsesSnapshotWhenConfiguredAndFreshEnumerationOtherwise() throws Exception {
        final AtomicReference<Class<?>[]> liveClasses = new AtomicReference<>(new Class<?>[] {CollisionTarget.class});
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(liveClasses::get, type -> true, retransformed);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final HookInstallSession snapshotRestoreSession = HookInstallSession.builder(
                        instrumentation,
                        CollisionTarget.class.getClassLoader(),
                        Set.of(CollisionTarget.class.getName(), OtherTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .useSnapshotOnRestore()
                .build();

        snapshotRestoreSession.install();
        assertEquals(List.of(CollisionTarget.class), retransformed);

        // Load a second target class after install; useSnapshotOnRestore must still consult the snapshot.
        liveClasses.set(new Class<?>[] {CollisionTarget.class, OtherTarget.class});
        retransformed.clear();
        snapshotRestoreSession.close();
        assertEquals(List.of(CollisionTarget.class), retransformed);

        // Without useSnapshotOnRestore, restore takes a fresh snapshot and sees both loaded targets.
        final HookInstallSession freshRestoreSession = HookInstallSession.builder(
                        instrumentation,
                        CollisionTarget.class.getClassLoader(),
                        List.of(CollisionTarget.class.getName(), OtherTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformer(new ClassFileTransformer() {})
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .build();

        retransformed.clear();
        freshRestoreSession.install();
        assertEquals(List.of(CollisionTarget.class), retransformed);

        retransformed.clear();
        freshRestoreSession.close();
        assertEquals(List.of(CollisionTarget.class, OtherTarget.class), retransformed);
    }

    @Test
    void deferredParticipantSupportsParallelPrepareAndBuildsTransformersOnce() throws Exception {
        final List<Class<?>> retransformed = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                HookInstallSessionTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[] {CollisionTarget.class};
                    case "isModifiableClass" -> true;
                    case "addTransformer" -> {
                        events.add("addTransformer");
                        yield null;
                    }
                    case "removeTransformer" -> {
                        events.add("removeTransformer");
                        yield true;
                    }
                    case "retransformClasses" -> {
                        retransformed.addAll(List.of((Class<?>[]) arguments[0]));
                        yield null;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);
        final java.util.concurrent.atomic.AtomicInteger factoryCalls = new java.util.concurrent.atomic.AtomicInteger();
        final HookInstallSession session = HookInstallSession.builder(
                        instrumentation,
                        CollisionTarget.class.getClassLoader(),
                        List.of(CollisionTarget.class.getName()))
                .loadedClasses(snapshot)
                .transformerFactory(() -> {
                    factoryCalls.incrementAndGet();
                    events.add("buildTransformer");
                    return List.of(new ClassFileTransformer() {});
                })
                .bridge(() -> events.add("installBridge"), () -> events.add("uninstallBridge"))
                .afterRetransform(targets -> events.add("afterRetransform:" + targets.size()))
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .build();

        final List<dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant> deferred = new ArrayList<>();
        try (AutoCloseable ignored = dev.turboism.adapter.cubism.optimization.BatchRetransform.openWeaveSink(
                new dev.turboism.adapter.cubism.optimization.BatchRetransform.WeaveSink() {
                    @Override
                    public void defer(
                            final dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant participant) {
                        deferred.add(participant);
                    }

                    @Override
                    public void afterWeave(final Runnable action) {}
                })) {
            session.install();
        }

        assertEquals(1, deferred.size());
        final var participant = deferred.get(0);
        assertTrue(participant.supportsParallelPrepare());

        // prepareReadOnly must only build transformers, never touch bridges or Instrumentation.addTransformer.
        participant.prepareReadOnly();
        assertEquals(1, factoryCalls.get());
        assertEquals(List.of("buildTransformer"), events);

        // prepareAndRegister must reuse prepared transformers, install bridge, and register transformer.
        final List<Class<?>> targets = participant.prepareAndRegister();
        assertEquals(List.of(CollisionTarget.class), targets);
        assertEquals(1, factoryCalls.get(), "transformerFactory must not be invoked twice");
        assertEquals(List.of("buildTransformer", "installBridge", "addTransformer"), events);

        participant.finishAfterRetransform();
        assertEquals(List.of("buildTransformer", "installBridge", "addTransformer", "afterRetransform:1"), events);

        // Rollback must reset state so a replay builds fresh transformers cleanly.
        participant.resetAfterBatchRollback();
        participant.weave();
        assertEquals(2, factoryCalls.get());
        session.close();
    }

    private static Instrumentation fakeInstrumentation(
            final java.util.function.Supplier<Class<?>[]> loadedClasses,
            final Predicate<Class<?>> modifiable,
            final List<Class<?>> retransformed) {
        return (Instrumentation) Proxy.newProxyInstance(
                HookInstallSessionTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> loadedClasses.get();
                    case "isModifiableClass" -> modifiable.test((Class<?>) arguments[0]);
                    case "addTransformer" -> null;
                    case "removeTransformer" -> true;
                    case "retransformClasses" -> {
                        retransformed.addAll(List.of((Class<?>[]) arguments[0]));
                        yield null;
                    }
                    default -> Stubs.defaultValue(method.getReturnType());
                });
    }

    private static byte[] readClassBytes(final Class<?> type) throws IOException {
        final String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream input = type.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("Missing class resource: " + resource);
            }
            return input.readAllBytes();
        }
    }

    private static byte[] replaceAscii(final byte[] source, final String target, final String replacement) {
        final byte[] find = target.getBytes(StandardCharsets.US_ASCII);
        final byte[] replace = replacement.getBytes(StandardCharsets.US_ASCII);
        assertEquals(find.length, replace.length);
        final byte[] copy = source.clone();
        for (int i = 0; i <= copy.length - find.length; i++) {
            boolean match = true;
            for (int j = 0; j < find.length; j++) {
                if (copy[i + j] != find[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                System.arraycopy(replace, 0, copy, i, replace.length);
                i += find.length - 1;
            }
        }
        return copy;
    }

    private static final class DefiningLoader extends ClassLoader {
        DefiningLoader() {
            super(HookInstallSessionTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }

    static final class CollisionTarget {}

    static final class OtherTarget {}

    static final class Unrelated0000 {}
}

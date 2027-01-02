package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.PremainLifecycleHookSession;
import dev.turboism.test.Stubs;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

final class PremainLifecycleHookSessionTest {

    private static final PremainLifecycleHookSession.Labels LABELS = new PremainLifecycleHookSession.Labels(
            "Fixture hook",
            "fixture",
            BridgeFixture.class,
            "FIXTURE_TARGET_DUPLICATE",
            "FIXTURE_LOADER_MISMATCH",
            "FIXTURE_TARGET_UNMODIFIABLE",
            "FIXTURE_ENUMERATION_FAILED",
            "FIXTURE_TRANSFORM_DELTA_MISMATCH");

    @Test
    void restoreSelectsOnlyHostLoaderFromSameNameCollisionBucket() throws Exception {
        final DefiningLoader hostLoader = new DefiningLoader();
        final DefiningLoader siblingLoader = new DefiningLoader();
        final byte[] ownerBytes = readClassBytes(PrimaryOwner.class);
        final Class<?> hostOwner = hostLoader.define(PrimaryOwner.class.getName(), ownerBytes);
        final Class<?> siblingOwner = siblingLoader.define(PrimaryOwner.class.getName(), ownerBytes);
        assertNotSame(hostOwner, siblingOwner);
        assertEquals(hostOwner.getName(), siblingOwner.getName());

        final AtomicReference<Class<?>[]> liveClasses = new AtomicReference<>(new Class<?>[] {hostOwner});
        final AtomicInteger transformedCount = new AtomicInteger();
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation =
                fakeInstrumentation(liveClasses::get, type -> true, retransformed, transformedCount);

        final PremainLifecycleHookSession session = new PremainLifecycleHookSession(
                instrumentation,
                AttachmentMode.PREMAIN,
                hostLoader,
                new ClassFileTransformer() {},
                List.of(PrimaryOwner.class.getName().replace('.', '/')),
                () -> transformedCount.set(0),
                transformedCount::get,
                () -> {},
                () -> {},
                null,
                LABELS);

        session.install();
        assertEquals(List.of(hostOwner), retransformed);

        // Introduce a same-name class from another loader before close; restore must only select hostOwner.
        liveClasses.set(new Class<?>[] {siblingOwner, hostOwner, SecondaryOwner.class});
        retransformed.clear();
        session.close();
        assertEquals(List.of(hostOwner), retransformed);
    }

    @Test
    void deduplicatesTargetInternalNamesAndPreservesOrderOnRestore() throws Exception {
        final AtomicInteger transformedCount = new AtomicInteger();
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(
                () -> new Class<?>[] {PrimaryOwner.class, SecondaryOwner.class},
                type -> true,
                retransformed,
                transformedCount);

        final String primaryInternal = PrimaryOwner.class.getName().replace('.', '/');
        final String secondaryInternal = SecondaryOwner.class.getName().replace('.', '/');
        final PremainLifecycleHookSession session = new PremainLifecycleHookSession(
                instrumentation,
                AttachmentMode.PREMAIN,
                PrimaryOwner.class.getClassLoader(),
                new ClassFileTransformer() {},
                List.of(primaryInternal, secondaryInternal, primaryInternal, secondaryInternal),
                () -> transformedCount.set(0),
                transformedCount::get,
                () -> {},
                () -> {},
                null,
                LABELS);

        session.install();
        assertEquals(List.of(PrimaryOwner.class, SecondaryOwner.class), retransformed);

        retransformed.clear();
        session.close();
        assertEquals(List.of(PrimaryOwner.class, SecondaryOwner.class), retransformed);
    }

    @Test
    void restoreFailsWithUnmodifiableCodeWhenTargetBecomesUnmodifiable() throws Exception {
        final AtomicBoolean modifiable = new AtomicBoolean(true);
        final AtomicInteger transformedCount = new AtomicInteger();
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(
                () -> new Class<?>[] {PrimaryOwner.class}, type -> modifiable.get(), retransformed, transformedCount);

        final PremainLifecycleHookSession session = new PremainLifecycleHookSession(
                instrumentation,
                AttachmentMode.PREMAIN,
                PrimaryOwner.class.getClassLoader(),
                new ClassFileTransformer() {},
                List.of(PrimaryOwner.class.getName().replace('.', '/')),
                () -> transformedCount.set(0),
                transformedCount::get,
                () -> {},
                () -> {},
                null,
                LABELS);

        session.install();
        assertEquals(List.of(PrimaryOwner.class), retransformed);

        modifiable.set(false);
        retransformed.clear();
        final IllegalStateException failure = assertThrows(IllegalStateException.class, session::close);
        assertEquals("fixture bytecode restore failed", failure.getMessage());
        assertTrue(failure.getCause() instanceof IllegalStateException);
        assertEquals(LABELS.targetUnmodifiableCode(), failure.getCause().getMessage());
        assertTrue(retransformed.isEmpty());
    }

    @Test
    void restoreResolvesExactTargetsAmongManyUnrelatedLoadedClasses() throws Exception {
        final DefiningLoader hostLoader = new DefiningLoader();
        final byte[] templateBytes = readClassBytes(Unrelated0000.class);
        final int unrelatedCount = 1500;
        final Class<?>[] loaded = new Class<?>[unrelatedCount + 2];
        for (int index = 0; index < unrelatedCount; index++) {
            final String suffix = String.format("Unrelated%04d", index);
            final String binaryName = Unrelated0000.class.getName().replace("Unrelated0000", suffix);
            final byte[] patched = replaceAscii(templateBytes, "Unrelated0000", suffix);
            loaded[index] = hostLoader.define(binaryName, patched);
        }
        final Class<?> hostPrimary =
                hostLoader.define(PrimaryOwner.class.getName(), readClassBytes(PrimaryOwner.class));
        final Class<?> hostSecondary =
                hostLoader.define(SecondaryOwner.class.getName(), readClassBytes(SecondaryOwner.class));
        loaded[unrelatedCount] = hostPrimary;
        loaded[unrelatedCount + 1] = hostSecondary;

        final AtomicInteger transformedCount = new AtomicInteger();
        final List<Class<?>> retransformed = new ArrayList<>();
        final Instrumentation instrumentation =
                fakeInstrumentation(() -> loaded, type -> true, retransformed, transformedCount);
        final LoadedClassIndex snapshot = LoadedClassIndex.captureFresh(instrumentation);

        final PremainLifecycleHookSession session = new PremainLifecycleHookSession(
                instrumentation,
                AttachmentMode.PREMAIN,
                hostLoader,
                new ClassFileTransformer() {},
                List.of(
                        PrimaryOwner.class.getName().replace('.', '/'),
                        SecondaryOwner.class.getName().replace('.', '/')),
                () -> transformedCount.set(0),
                transformedCount::get,
                () -> {},
                () -> {},
                snapshot,
                LABELS);

        session.install();
        assertEquals(List.of(hostPrimary, hostSecondary), retransformed);

        retransformed.clear();
        session.close();
        assertEquals(List.of(hostPrimary, hostSecondary), retransformed);
    }

    private static Instrumentation fakeInstrumentation(
            final java.util.function.Supplier<Class<?>[]> loadedClasses,
            final Predicate<Class<?>> modifiable,
            final List<Class<?>> retransformed,
            final AtomicInteger transformedCount) {
        return (Instrumentation) Proxy.newProxyInstance(
                PremainLifecycleHookSessionTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> loadedClasses.get();
                    case "isModifiableClass" -> modifiable.test((Class<?>) arguments[0]);
                    case "addTransformer" -> null;
                    case "removeTransformer" -> true;
                    case "retransformClasses" -> {
                        final Class<?>[] targets = (Class<?>[]) arguments[0];
                        retransformed.addAll(List.of(targets));
                        transformedCount.addAndGet(targets.length);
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
            super(PremainLifecycleHookSessionTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }

    public static final class BridgeFixture {}

    static final class PrimaryOwner {}

    static final class SecondaryOwner {}

    static final class Unrelated0000 {}
}

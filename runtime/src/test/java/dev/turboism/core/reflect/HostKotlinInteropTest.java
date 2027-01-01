package dev.turboism.core.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.TestKotlinMutableProperty;
import java.lang.annotation.Annotation;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.Unit;
import kotlin.reflect.KCallable;
import kotlin.reflect.KParameter;
import kotlin.reflect.KType;
import kotlin.reflect.KTypeParameter;
import kotlin.reflect.KVisibility;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link HostKotlinInterop} property reflection helpers and per-loader caching. */
final class HostKotlinInteropTest {

    private static final String UNIT_CLASS = "kotlin.Unit";
    private static final String K_CALLABLE_CLASS = "kotlin.reflect.KCallable";
    private static final String K_PROPERTY1_CLASS = "kotlin.reflect.KProperty1";

    @Test
    void propertyNameAndReadPropertyResolveKotlinPropertyThroughHostClassLoader() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);

        assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(loader, lengthProp));
        final HostKotlinInterop.PropertyRead read = HostKotlinInterop.readProperty(loader, lengthProp, "hello");
        assertTrue(read.succeeded());
        assertEquals(5, read.value());
    }

    @Test
    void readPropertyPreservesLegitimateNullValue() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final TestKotlinMutableProperty<Object, Object> nullableProp =
                new TestKotlinMutableProperty<>("memo", receiver -> null);

        final HostKotlinInterop.PropertyRead read = HostKotlinInterop.readProperty(loader, nullableProp, new Object());
        assertTrue(read.succeeded());
        assertNull(read.value());
    }

    @Test
    void failsClosedWhenClassLoaderMissingOrGetterThrowsOrNotKotlinProperty() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final ClassLoader isolatedLoader = new ClassLoader(null) {};
        final TestKotlinMutableProperty<Object, Object> throwingProp =
                new TestKotlinMutableProperty<>("memo", receiver -> {
                    throw new IllegalStateException("boom");
                });

        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(null, throwingProp));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(loader, null));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(loader, "not-a-kcallable"));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolatedLoader, throwingProp));

        assertFalse(
                HostKotlinInterop.readProperty(null, throwingProp, new Object()).succeeded());
        assertFalse(HostKotlinInterop.readProperty(loader, null, new Object()).succeeded());
        assertFalse(HostKotlinInterop.readProperty(loader, "not-a-kproperty", new Object())
                .succeeded());
        assertFalse(HostKotlinInterop.readProperty(isolatedLoader, throwingProp, new Object())
                .succeeded());
        assertFalse(HostKotlinInterop.readProperty(loader, throwingProp, new Object())
                .succeeded());
    }

    @Test
    void cachesKotlinUnitAndPropertyLookupsIndependentlyPerClassLoader() {
        final CountingClassLoader loader = new CountingClassLoader(HostKotlinInteropTest.class.getClassLoader());
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);

        for (int i = 0; i < 5; i++) {
            assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnit(loader, "ui-callback-" + i));
            assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnitOrNull(loader));
        }
        assertEquals(1, loader.lookupCount(UNIT_CLASS));
        assertEquals(0, loader.lookupCount(K_CALLABLE_CLASS));
        assertEquals(0, loader.lookupCount(K_PROPERTY1_CLASS));

        for (int i = 0; i < 5; i++) {
            assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(loader, lengthProp));
        }
        assertEquals(1, loader.lookupCount(K_CALLABLE_CLASS));
        assertEquals(0, loader.lookupCount(K_PROPERTY1_CLASS));

        for (int i = 0; i < 5; i++) {
            final HostKotlinInterop.PropertyRead read = HostKotlinInterop.readProperty(loader, lengthProp, "hello");
            assertTrue(read.succeeded());
            assertEquals(5, read.value());
        }
        assertEquals(1, loader.lookupCount(UNIT_CLASS));
        assertEquals(1, loader.lookupCount(K_CALLABLE_CLASS));
        assertEquals(1, loader.lookupCount(K_PROPERTY1_CLASS));
    }

    @Test
    void negativeCachesMissingKotlinRuntimeAndPreservesPerCallContextLabel() {
        final CountingClassLoader isolatedLoader = new CountingClassLoader(null);
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);

        assertNull(HostKotlinInterop.kotlinUnitOrNull(isolatedLoader));
        assertNull(HostKotlinInterop.kotlinUnitOrNull(isolatedLoader));
        final IllegalStateException firstFailure = assertThrows(
                IllegalStateException.class, () -> HostKotlinInterop.kotlinUnit(isolatedLoader, "top-menu callback"));
        final IllegalStateException secondFailure = assertThrows(
                IllegalStateException.class, () -> HostKotlinInterop.kotlinUnit(isolatedLoader, "toolbar callback"));
        assertEquals("Kotlin Unit is unavailable for top-menu callback", firstFailure.getMessage());
        assertEquals("Kotlin Unit is unavailable for toolbar callback", secondFailure.getMessage());
        assertNotNull(firstFailure.getCause());
        assertSame(firstFailure.getCause(), secondFailure.getCause());
        assertEquals(1, isolatedLoader.lookupCount(UNIT_CLASS));

        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolatedLoader, lengthProp));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolatedLoader, lengthProp));
        assertEquals(1, isolatedLoader.lookupCount(K_CALLABLE_CLASS));

        assertFalse(HostKotlinInterop.readProperty(isolatedLoader, lengthProp, "hello")
                .succeeded());
        assertFalse(HostKotlinInterop.readProperty(isolatedLoader, lengthProp, "hello")
                .succeeded());
        assertEquals(1, isolatedLoader.lookupCount(K_PROPERTY1_CLASS));

        // Bootstrap (null) ClassLoader lookup is also supported and preserves per-call contextLabel.
        assertNull(HostKotlinInterop.kotlinUnitOrNull(null));
        final IllegalStateException bootstrapFirst =
                assertThrows(IllegalStateException.class, () -> HostKotlinInterop.kotlinUnit(null, "bootstrap-first"));
        final IllegalStateException bootstrapSecond =
                assertThrows(IllegalStateException.class, () -> HostKotlinInterop.kotlinUnit(null, "bootstrap-second"));
        assertEquals("Kotlin Unit is unavailable for bootstrap-first", bootstrapFirst.getMessage());
        assertEquals("Kotlin Unit is unavailable for bootstrap-second", bootstrapSecond.getMessage());
        assertNotNull(bootstrapFirst.getCause());
        assertSame(bootstrapFirst.getCause(), bootstrapSecond.getCause());
    }

    @Test
    void isolatesCachedBindingsAcrossClassLoaders() {
        final CountingClassLoader loaderA = new CountingClassLoader(HostKotlinInteropTest.class.getClassLoader());
        final CountingClassLoader isolatedLoader = new CountingClassLoader(null);
        final CountingClassLoader loaderB = new CountingClassLoader(HostKotlinInteropTest.class.getClassLoader());
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);

        assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnit(loaderA, "loader-a"));
        assertNull(HostKotlinInterop.kotlinUnitOrNull(isolatedLoader));
        assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnit(loaderB, "loader-b"));

        assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(loaderA, lengthProp));
        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolatedLoader, lengthProp));
        assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(loaderB, lengthProp));

        assertEquals(
                5, HostKotlinInterop.readProperty(loaderA, lengthProp, "hello").value());
        assertFalse(HostKotlinInterop.readProperty(isolatedLoader, lengthProp, "hello")
                .succeeded());
        assertEquals(
                5, HostKotlinInterop.readProperty(loaderB, lengthProp, "hello").value());

        assertEquals(1, loaderA.lookupCount(UNIT_CLASS));
        assertEquals(1, isolatedLoader.lookupCount(UNIT_CLASS));
        assertEquals(1, loaderB.lookupCount(UNIT_CLASS));
        assertEquals(1, loaderA.lookupCount(K_CALLABLE_CLASS));
        assertEquals(1, isolatedLoader.lookupCount(K_CALLABLE_CLASS));
        assertEquals(1, loaderB.lookupCount(K_CALLABLE_CLASS));
        assertEquals(1, loaderA.lookupCount(K_PROPERTY1_CLASS));
        assertEquals(1, isolatedLoader.lookupCount(K_PROPERTY1_CLASS));
        assertEquals(1, loaderB.lookupCount(K_PROPERTY1_CLASS));
    }

    @Test
    void allowsTemporaryClassLoadersToBeGarbageCollected() throws Exception {
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);
        WeakReference<ClassLoader> delegatingRef;
        WeakReference<ClassLoader> isolatedRef;
        {
            URLClassLoader delegating = new URLClassLoader(new URL[0], HostKotlinInteropTest.class.getClassLoader());
            URLClassLoader isolated = new URLClassLoader(new URL[0], null);
            delegatingRef = new WeakReference<>(delegating);
            isolatedRef = new WeakReference<>(isolated);

            assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnit(delegating, "transient"));
            assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(delegating, lengthProp));
            assertTrue(HostKotlinInterop.readProperty(delegating, lengthProp, "hello")
                    .succeeded());

            assertNull(HostKotlinInterop.kotlinUnitOrNull(isolated));
            assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolated, lengthProp));
            assertFalse(HostKotlinInterop.readProperty(isolated, lengthProp, "hello")
                    .succeeded());

            delegating.close();
            isolated.close();
            delegating = null;
            isolated = null;
        }

        boolean collected = false;
        for (int attempt = 0; attempt < 30; attempt++) {
            System.gc();
            if (delegatingRef.get() == null && isolatedRef.get() == null) {
                collected = true;
                break;
            }
            Thread.sleep(20);
        }
        assertTrue(collected, "HostKotlinInterop caches must not strongly retain temporary ClassLoader keys");
    }

    @Test
    void failsClosedWhenCallableNameThrowsAndPropagatesFatalErrors() {
        final ClassLoader loader = HostKotlinInteropTest.class.getClassLoader();
        final KCallable<Object> throwingNameCallable = new ThrowingNameCallable(new IllegalStateException("bad name"));
        final KCallable<Object> fatalNameCallable = new ThrowingNameCallable(new StackOverflowError("fatal name"));
        final TestKotlinMutableProperty<Object, Object> fatalGetterProp =
                new TestKotlinMutableProperty<>("fatal", receiver -> {
                    throw new StackOverflowError("fatal getter");
                });

        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(loader, throwingNameCallable));
        assertThrows(StackOverflowError.class, () -> HostKotlinInterop.propertyName(loader, fatalNameCallable));
        assertThrows(
                StackOverflowError.class, () -> HostKotlinInterop.readProperty(loader, fatalGetterProp, new Object()));
    }

    @Test
    void supportsConcurrentAccessAcrossThreads() throws Exception {
        final CountingClassLoader delegating = new CountingClassLoader(HostKotlinInteropTest.class.getClassLoader());
        final CountingClassLoader isolated = new CountingClassLoader(null);
        final TestKotlinMutableProperty<String, Integer> lengthProp =
                new TestKotlinMutableProperty<>("length", String::length);

        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<Void>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                final int threadId = t;
                futures.add(pool.submit((Callable<Void>) () -> {
                    start.await(5, TimeUnit.SECONDS);
                    for (int i = 0; i < 200; i++) {
                        assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnit(delegating, "t-" + threadId));
                        assertSame(Unit.INSTANCE, HostKotlinInterop.kotlinUnitOrNull(delegating));
                        assertEquals(Optional.of("length"), HostKotlinInterop.propertyName(delegating, lengthProp));
                        final HostKotlinInterop.PropertyRead read =
                                HostKotlinInterop.readProperty(delegating, lengthProp, "hello");
                        assertTrue(read.succeeded());
                        assertEquals(5, read.value());

                        assertNull(HostKotlinInterop.kotlinUnitOrNull(isolated));
                        assertEquals(Optional.empty(), HostKotlinInterop.propertyName(isolated, lengthProp));
                        assertFalse(HostKotlinInterop.readProperty(isolated, lengthProp, "hello")
                                .succeeded());
                    }
                    return null;
                }));
            }
            start.countDown();
            for (final Future<Void> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static final class CountingClassLoader extends ClassLoader {
        private final ConcurrentHashMap<String, AtomicInteger> lookups = new ConcurrentHashMap<>();

        private CountingClassLoader(final ClassLoader parent) {
            super(parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            lookups.computeIfAbsent(name, ignored -> new AtomicInteger()).incrementAndGet();
            return super.loadClass(name, resolve);
        }

        private int lookupCount(final String className) {
            final AtomicInteger count = lookups.get(className);
            return count == null ? 0 : count.get();
        }
    }

    private static final class ThrowingNameCallable implements KCallable<Object> {
        private final Throwable failure;

        private ThrowingNameCallable(final Throwable failure) {
            this.failure = failure;
        }

        @Override
        public String getName() {
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(failure);
        }

        @Override
        public List<KParameter> getParameters() {
            return List.of();
        }

        @Override
        public KType getReturnType() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<KTypeParameter> getTypeParameters() {
            return List.of();
        }

        @Override
        public Object call(final Object... args) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object callBy(final Map<KParameter, ?> args) {
            throw new UnsupportedOperationException();
        }

        @Override
        public KVisibility getVisibility() {
            return KVisibility.PUBLIC;
        }

        @Override
        public boolean isFinal() {
            return true;
        }

        @Override
        public boolean isOpen() {
            return false;
        }

        @Override
        public boolean isAbstract() {
            return false;
        }

        @Override
        public boolean isSuspend() {
            return false;
        }

        @Override
        public List<Annotation> getAnnotations() {
            return List.of();
        }
    }
}

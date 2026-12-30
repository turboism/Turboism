package dev.turboism.adapter.cubism.editor.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class EditorDynamicCallSiteTableTest {

    private static final String OWNER = HostFixture.class.getName().replace('.', '/');

    @Test
    void validatesConstructorArguments() {
        final VerifiedMemberResolver resolver = createResolver();
        assertThrows(NullPointerException.class, () -> new EditorDynamicCallSiteTable(null, "TestOwner"));
        assertThrows(NullPointerException.class, () -> new EditorDynamicCallSiteTable(resolver, null));
        assertThrows(IllegalArgumentException.class, () -> new EditorDynamicCallSiteTable(resolver, "   "));
    }

    @Test
    void lazilyBindsCachesAndInvokesAllHandleCategories() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorDynamicCallSiteTable table = new EditorDynamicCallSiteTable(resolver, "TestCallSites")) {
            assertFalse(table.isClosed());

            final HostFixture fixture = new HostFixture();
            assertEquals("m0", table.invoke("method.0", fixture));
            assertEquals("m1:a", table.invoke("method.1", fixture, "a"));
            assertEquals("m2:a:b", table.invoke("method.2", fixture, "a", "b"));
            assertEquals("m3:a:b:c", table.invoke("method.3", fixture, "a", "b", "c"));
            assertEquals("m4:a:b:c:d", table.invoke("method.4", fixture, "a", "b", "c", "d"));
            assertEquals("m5:a:b:c:d:e", table.invoke("method.5", fixture, "a", "b", "c", "d", "e"));

            final VerifiedMethodCallSite firstHandle = table.requireMethod("method.0");
            final VerifiedMethodCallSite secondHandle = table.requireMethod("method.0");
            assertSame(firstHandle, secondHandle);
            assertEquals("m0", firstHandle.invoke(fixture));

            assertEquals("s0", table.invokeStatic("static.0"));
            assertEquals("s1:a", table.invokeStatic("static.1", "a"));
            assertEquals("s2:a:b", table.invokeStatic("static.2", "a", "b"));
            assertEquals("s3:a:b:c", table.invokeStatic("static.3", "a", "b", "c"));
            assertEquals("s4:a:b:c:d", table.invokeStatic("static.4", "a", "b", "c", "d"));
            assertEquals("s5:a:b:c:d:e", table.invokeStatic("static.5", "a", "b", "c", "d", "e"));

            assertEquals("c0", ((HostFixture) table.construct("ctor.0")).label);
            assertEquals("c1:a", ((HostFixture) table.construct("ctor.1", "a")).label);
            assertEquals("c2:a:b", ((HostFixture) table.construct("ctor.2", "a", "b")).label);
            assertEquals("c3:a:b:c", ((HostFixture) table.construct("ctor.3", "a", "b", "c")).label);
            assertEquals("c4:a:b:c:d", ((HostFixture) table.construct("ctor.4", "a", "b", "c", "d")).label);
            assertEquals("c5:a:b:c:d:e", ((HostFixture) table.construct("ctor.5", "a", "b", "c", "d", "e")).label);

            assertEquals("c0", table.readField("field.label", fixture));
            final VerifiedAccessException nonWritableField = assertThrows(
                    VerifiedAccessException.class, () -> table.writeField("field.label", fixture, "updated"));
            assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, nonWritableField.failureKind());
            assertEquals("Verified instance field handle is not writable.", nonWritableField.getMessage());
            assertEquals("c0", table.readField("field.label", fixture));
            assertEquals("static-value", table.readStaticField("field.static"));

            final HostFixture subclass = new SubHostFixture();
            assertTrue(table.isInstance("class.host", fixture));
            assertTrue(table.isInstance("class.host", subclass));
            assertFalse(table.isInstance("class.host", "not-a-host"));
            assertFalse(table.isInstance("class.host", null));

            assertTrue(table.isExactInstance("class.host", fixture));
            assertFalse(table.isExactInstance("class.host", subclass));
            assertFalse(table.isExactInstance("class.host", "not-a-host"));
            assertFalse(table.isExactInstance("class.host", null));

            final VerifiedAccessException nonClass =
                    assertThrows(VerifiedAccessException.class, () -> table.isExactInstance("method.0", fixture));
            assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, nonClass.failureKind());
            assertEquals("Verified host selector is not a class.", nonClass.getMessage());
        }
    }

    @Test
    void supportsConcurrentLazyBindingAndInvocation() throws Exception {
        final VerifiedMemberResolver resolver = createResolver();
        final int threads = 8;
        final ExecutorService executor = Executors.newFixedThreadPool(threads);
        try (EditorDynamicCallSiteTable table = new EditorDynamicCallSiteTable(resolver, "ConcurrentCallSites")) {
            final CyclicBarrier barrier = new CyclicBarrier(threads);
            final List<Future<VerifiedMethodCallSite>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int index = i;
                final Callable<VerifiedMethodCallSite> task = () -> {
                    barrier.await();
                    final HostFixture instance = (HostFixture) table.construct("ctor.1", "t" + index);
                    assertEquals("c1:t" + index, table.readField("field.label", instance));
                    assertEquals("m1:t" + index, table.invoke("method.1", instance, "t" + index));
                    assertEquals("s1:t" + index, table.invokeStatic("static.1", "t" + index));
                    assertEquals("static-value", table.readStaticField("field.static"));
                    assertTrue(table.isInstance("class.host", instance));
                    assertTrue(table.isExactInstance("class.host", instance));
                    return table.requireMethod("method.0");
                };
                futures.add(executor.submit(task));
            }
            VerifiedMethodCallSite canonical = null;
            for (final Future<VerifiedMethodCallSite> future : futures) {
                final VerifiedMethodCallSite handle = future.get();
                if (canonical == null) {
                    canonical = handle;
                } else {
                    assertSame(canonical, handle);
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void closeReleasesHandlesClearsCachesAndThrowsWithCustomOwnerName() {
        final VerifiedMemberResolver resolver = createResolver();
        final EditorDynamicCallSiteTable table = new EditorDynamicCallSiteTable(resolver, "CustomOwnerCallSites");
        final HostFixture fixture = new HostFixture();

        final VerifiedMethodCallSite boundMethod = table.requireMethod("method.0");
        assertEquals("m0", table.invoke("method.0", fixture));
        assertEquals("s0", table.invokeStatic("static.0"));
        assertTrue(table.isExactInstance("class.host", fixture));
        assertFalse(boundMethod.isClosed());

        table.close();
        assertTrue(table.isClosed());
        assertTrue(boundMethod.isClosed());

        final VerifiedAccessException closedMethod =
                assertThrows(VerifiedAccessException.class, () -> table.invoke("method.0", fixture));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, closedMethod.failureKind());
        assertEquals("CustomOwnerCallSites has been closed.", closedMethod.getMessage());

        final VerifiedAccessException closedExact =
                assertThrows(VerifiedAccessException.class, () -> table.isExactInstance("class.host", fixture));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, closedExact.failureKind());
        assertEquals("CustomOwnerCallSites has been closed.", closedExact.getMessage());
    }

    @Test
    void supportsWritableFieldsPolymorphicLookupsAndBoundHandleCount() {
        final VerifiedMemberResolver resolver = createResolver();
        try (EditorDynamicCallSiteTable table = new EditorDynamicCallSiteTable(resolver, "LazyCountCallSites")) {
            assertEquals(0, table.boundHandleCount());

            final HostFixture fixture = new HostFixture();
            final VerifiedMethodCallSite instanceMethod = table.requireMethodOrStaticMethod("method.0");
            assertSame(instanceMethod, table.requireMethod("method.0"));
            assertEquals("m0", instanceMethod.invoke(fixture));
            assertEquals(1, table.boundHandleCount());

            final VerifiedMethodCallSite staticMethod = table.requireMethodOrStaticMethod("static.0");
            assertSame(staticMethod, table.requireStaticMethod("static.0"));
            assertEquals("s0", staticMethod.invokeStatic());
            assertEquals(2, table.boundHandleCount());

            final var instanceField = table.requireFieldOrStaticField("field.label");
            assertSame(instanceField, table.requireField("field.label"));
            assertEquals("c0", instanceField.read(fixture));
            assertEquals(3, table.boundHandleCount());

            final var staticField = table.requireFieldOrStaticField("field.static");
            assertSame(staticField, table.requireStaticField("field.static"));
            assertEquals("static-value", staticField.readStatic());
            assertEquals(4, table.boundHandleCount());

            final var writableField = table.requireWritableField("field.label");
            assertSame(writableField, table.requireWritableField("field.label"));
            writableField.write(fixture, "mutated");
            assertEquals("mutated", instanceField.read(fixture));
            assertEquals(5, table.boundHandleCount());

            assertSame(table.requireConstructor("ctor.0"), table.requireConstructor("ctor.0"));
            assertSame(table.requireClassCheck("class.host"), table.requireClassCheck("class.host"));
            assertEquals(7, table.boundHandleCount());

            table.close();
            assertEquals(0, table.boundHandleCount());
            assertThrows(VerifiedAccessException.class, () -> table.requireWritableField("field.label"));
            assertThrows(VerifiedAccessException.class, () -> table.requireMethodOrStaticMethod("method.0"));
            assertThrows(VerifiedAccessException.class, () -> table.requireFieldOrStaticField("field.static"));
        }
    }

    @Test
    void doesNotPinResolverStronglyAndReportsUnavailableAfterCollection() {
        VerifiedMemberResolver resolver = createResolver();
        final WeakReference<VerifiedMemberResolver> probe = new WeakReference<>(resolver);
        try (EditorDynamicCallSiteTable table = new EditorDynamicCallSiteTable(resolver, "WeakRefCallSites")) {
            resolver = null;
            for (int attempt = 0; attempt < 50 && probe.get() != null; attempt++) {
                System.gc();
                try {
                    Thread.sleep(10);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            assertTrue(probe.get() == null, "Expected VerifiedMemberResolver to be garbage-collected");

            final VerifiedAccessException unavailable =
                    assertThrows(VerifiedAccessException.class, () -> table.invoke("method.0", new HostFixture()));
            assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, unavailable.failureKind());
            assertEquals("Verified host selector is unavailable in the access plan.", unavailable.getMessage());
        }
    }

    private static VerifiedMemberResolver createResolver() {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("class.host", OWNER),
                method("method.0", "m0", "()Ljava/lang/String;"),
                method("method.1", "m1", "(Ljava/lang/String;)Ljava/lang/String;"),
                method("method.2", "m2", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                method("method.3", "m3", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                method(
                        "method.4",
                        "m4",
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                method(
                        "method.5",
                        "m5",
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                staticMethod("static.0", "s0", "()Ljava/lang/String;"),
                staticMethod("static.1", "s1", "(Ljava/lang/String;)Ljava/lang/String;"),
                staticMethod("static.2", "s2", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                staticMethod(
                        "static.3", "s3", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                staticMethod(
                        "static.4",
                        "s4",
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                staticMethod(
                        "static.5",
                        "s5",
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"),
                ctor("ctor.0", "()V"),
                ctor("ctor.1", "(Ljava/lang/String;)V"),
                ctor("ctor.2", "(Ljava/lang/String;Ljava/lang/String;)V"),
                ctor("ctor.3", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"),
                ctor("ctor.4", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"),
                ctor(
                        "ctor.5",
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V"),
                instanceField("field.label", "label", "Ljava/lang/String;"),
                staticField("field.static", "STATIC_LABEL", "Ljava/lang/String;"));
        return TestVerifiedResolvers.create(
                "adapter.editor.host.test",
                Set.of("editor.host"),
                selectors,
                EditorDynamicCallSiteTableTest.class.getClassLoader());
    }

    private static StaticSelector method(final String alias, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.METHOD,
                OWNER,
                name,
                descriptor,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC);
    }

    private static StaticSelector staticMethod(final String alias, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.METHOD,
                OWNER,
                name,
                descriptor,
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0);
    }

    private static StaticSelector ctor(final String alias, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.CONSTRUCTOR,
                OWNER,
                "<init>",
                descriptor,
                StaticSelector.ACCESS_PUBLIC,
                0);
    }

    private static StaticSelector instanceField(final String alias, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.FIELD,
                OWNER,
                name,
                descriptor,
                StaticSelector.ACCESS_PUBLIC,
                StaticSelector.ACCESS_STATIC | java.lang.reflect.Modifier.FINAL);
    }

    private static StaticSelector staticField(final String alias, final String name, final String descriptor) {
        return new StaticSelector(
                alias,
                alias,
                StaticSelector.Kind.FIELD,
                OWNER,
                name,
                descriptor,
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0);
    }

    public static class HostFixture {
        public static final String STATIC_LABEL = "static-value";
        public String label;

        public HostFixture() {
            this.label = "c0";
        }

        public HostFixture(final String a) {
            this.label = "c1:" + a;
        }

        public HostFixture(final String a, final String b) {
            this.label = "c2:" + a + ":" + b;
        }

        public HostFixture(final String a, final String b, final String c) {
            this.label = "c3:" + a + ":" + b + ":" + c;
        }

        public HostFixture(final String a, final String b, final String c, final String d) {
            this.label = "c4:" + a + ":" + b + ":" + c + ":" + d;
        }

        public HostFixture(final String a, final String b, final String c, final String d, final String e) {
            this.label = "c5:" + a + ":" + b + ":" + c + ":" + d + ":" + e;
        }

        public String m0() {
            return "m0";
        }

        public String m1(final String a) {
            return "m1:" + a;
        }

        public String m2(final String a, final String b) {
            return "m2:" + a + ":" + b;
        }

        public String m3(final String a, final String b, final String c) {
            return "m3:" + a + ":" + b + ":" + c;
        }

        public String m4(final String a, final String b, final String c, final String d) {
            return "m4:" + a + ":" + b + ":" + c + ":" + d;
        }

        public String m5(final String a, final String b, final String c, final String d, final String e) {
            return "m5:" + a + ":" + b + ":" + c + ":" + d + ":" + e;
        }

        public static String s0() {
            return "s0";
        }

        public static String s1(final String a) {
            return "s1:" + a;
        }

        public static String s2(final String a, final String b) {
            return "s2:" + a + ":" + b;
        }

        public static String s3(final String a, final String b, final String c) {
            return "s3:" + a + ":" + b + ":" + c;
        }

        public static String s4(final String a, final String b, final String c, final String d) {
            return "s4:" + a + ":" + b + ":" + c + ":" + d;
        }

        public static String s5(final String a, final String b, final String c, final String d, final String e) {
            return "s5:" + a + ":" + b + ":" + c + ":" + d + ":" + e;
        }
    }

    public static final class SubHostFixture extends HostFixture {}
}

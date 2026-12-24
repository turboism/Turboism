package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class HookInstrumentationTest {

    @Test
    void logsOncePerHookAndClassAndPreservesRemovalAndFatalErrors() throws Exception {
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<Boolean> canRetransformFlags = new ArrayList<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("addTransformer")) {
                        registered.add((ClassFileTransformer) args[0]);
                        canRetransformFlags.add(args.length > 1 && (Boolean) args[1]);
                        return null;
                    }
                    if (method.getName().equals("removeTransformer")) return registered.remove(args[0]);
                    throw new UnsupportedOperationException(method.getName());
                });
        final List<Throwable> failures = new ArrayList<>();
        final LinkageError failure = new NoClassDefFoundError("broken transformer");
        final ClassFileTransformer transformer = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String name,
                    final Class<?> type,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                if ("fatal".equals(name)) throw new OutOfMemoryError("fatal");
                throw failure;
            }
        };
        RuntimeDiagnostics.clear();
        RuntimeDiagnostics.install((level, component, message, thrown) -> failures.add(thrown));
        try {
            final Instrumentation first = HookInstrumentation.wrap(raw, "first");
            first.addTransformer(transformer, true);
            first.addTransformer(transformer);
            assertEquals(2, registered.size());
            assertEquals(List.of(true, false), canRetransformFlags);
            assertNull(registered.get(0).transform(null, "Example", null, null, new byte[0]));
            assertNull(registered.get(1).transform(getClass().getModule(), null, "Example", null, null, new byte[0]));
            assertEquals(1, failures.size());
            assertSame(failure, failures.get(0));
            HookInstrumentation.wrap(raw, "second").addTransformer(transformer);
            assertEquals(2, registered.size(), "multiplexer must reuse the two JVM lanes across hooks");
            assertNull(registered.get(1).transform(null, "Example", null, null, new byte[0]));
            assertNull(registered.get(0).transform(null, "Other", null, null, new byte[0]));
            assertEquals(3, failures.size());
            assertThrows(
                    OutOfMemoryError.class, () -> registered.get(0).transform(null, "fatal", null, null, new byte[0]));
            assertTrue(first.removeTransformer(transformer));
        } finally {
            RuntimeDiagnostics.clear();
        }
    }

    @Test
    void routesExactTargetsInO1AndPreservesGlobalOrderWithWildcards() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final AtomicReference<ClassFileTransformer> prefixTarget = new AtomicReference<>();
        final AtomicReference<String> prefixValue = new AtomicReference<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    case "setNativeMethodPrefix" -> {
                        prefixTarget.set((ClassFileTransformer) args[0]);
                        prefixValue.set((String) args[1]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final List<String> order = new ArrayList<>();
        final AtomicInteger exactCalls = new AtomicInteger();

        final ClassFileTransformer exactFirst = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        exactCalls.incrementAndGet();
                        order.add("exactFirst");
                        return new byte[] {1};
                    }
                },
                Set.of("com/example/Target"));

        final ClassFileTransformer wildcardMiddle = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> redefining,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                order.add("wildcardMiddle:" + className);
                return bytes.length == 1 && bytes[0] == 1 ? new byte[] {2} : null;
            }
        };

        final ClassFileTransformer exactLast = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        exactCalls.incrementAndGet();
                        order.add("exactLast");
                        return new byte[] {(byte) (bytes[0] + 10)};
                    }
                },
                Set.of("com/example/Target"));

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "order-test");
        wrapped.addTransformer(exactFirst, true);
        wrapped.addTransformer(wildcardMiddle, true);
        wrapped.addTransformer(exactLast, true);

        assertEquals(1, lanes.size(), "all retransform-capable registrations share one lane");

        // Unrelated class must never invoke exact-target transformers.
        assertNull(lanes.get(0).transform(null, "com/example/Unrelated", null, null, new byte[] {0}));
        assertEquals(0, exactCalls.get());
        assertEquals(List.of("wildcardMiddle:com/example/Unrelated"), order);

        order.clear();
        final byte[] result = lanes.get(0).transform(null, "com/example/Target", null, null, new byte[] {0});
        assertArrayEquals(new byte[] {12}, result);
        assertEquals(List.of("exactFirst", "wildcardMiddle:com/example/Target", "exactLast"), order);

        // setNativeMethodPrefix delegates to the active lane transformer.
        wrapped.setNativeMethodPrefix(exactFirst, "turbo_");
        assertSame(lanes.get(0), prefixTarget.get());
        assertEquals("turbo_", prefixValue.get());

        // Removing all transformers detaches the lane cleanly.
        assertTrue(wrapped.removeTransformer(exactFirst));
        assertTrue(wrapped.removeTransformer(wildcardMiddle));
        assertTrue(wrapped.removeTransformer(exactLast));
        assertFalse(wrapped.removeTransformer(exactLast));
        assertTrue(lanes.isEmpty());
    }

    @Test
    void autoDeregistersLoadTimeExactTargetOnlyAfterExpectedLoaderSeesAllTargets() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final AtomicInteger delegateRemovals = new AtomicInteger();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        delegateRemovals.incrementAndGet();
                        yield lanes.remove(args[0]);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final AtomicInteger calls = new AtomicInteger();
        final ClassFileTransformer loadTime = new TargetedClassFileTransformer() {
            @Override
            public Set<String> targetInternalNames() {
                return Set.of("com/example/A", "com/example/B");
            }

            @Override
            public boolean matchesExpectedLoader(final ClassLoader loader) {
                return loader != null;
            }

            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> redefining,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                calls.incrementAndGet();
                return null;
            }
        };

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "auto-deregister");
        wrapped.addTransformer(loadTime, false);
        assertEquals(1, lanes.size());

        // Bootstrap loader (null) does not satisfy matchesExpectedLoader -> must NOT deregister.
        lanes.get(0).transform(null, "com/example/A", null, null, new byte[0]);
        lanes.get(0).transform(null, "com/example/B", null, null, new byte[0]);
        assertEquals(2, calls.get());

        try (URLClassLoader appLoader = new URLClassLoader(new URL[0], null)) {
            // Retransform (redefining != null) must NOT auto-deregister a load-time entry.
            lanes.get(0).transform(appLoader, "com/example/A", String.class, null, new byte[0]);
            lanes.get(0).transform(appLoader, "com/example/B", String.class, null, new byte[0]);
            assertEquals(4, calls.get());

            // Expected loader loads A, then B -> auto-deregisters after B without calling delegate.removeTransformer.
            lanes.get(0).transform(appLoader, "com/example/A", null, null, new byte[0]);
            lanes.get(0).transform(appLoader, "com/example/B", null, null, new byte[0]);
            assertEquals(6, calls.get());
            assertEquals(0, delegateRemovals.get(), "auto-deregistration must not call delegate.removeTransformer");

            // Subsequent loads of A or B must no longer invoke the deregistered entry.
            lanes.get(0).transform(appLoader, "com/example/A", null, null, new byte[0]);
            lanes.get(0).transform(appLoader, "com/example/B", null, null, new byte[0]);
            assertEquals(6, calls.get());
        }
    }

    @Test
    void routesPackagePrefixesInO1IncludingAncestorPackagesAndSkipsUnrelated() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final List<String> seen = new ArrayList<>();
        final ClassFileTransformer prefixTransformer = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        seen.add(className);
                        return null;
                    }
                },
                Set.of(),
                Set.of("com/live2d/util/", "com/live2d/cubism/appCtrlImpl/"));

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "prefix-test");
        wrapped.addTransformer(prefixTransformer, false);

        assertEquals(0, HookInstrumentation.wildcardCount(wrapped, false));
        assertEquals(1, HookInstrumentation.entryCount(wrapped, false));

        // Unrelated packages and near-miss prefixes must be rejected without invoking the transformer.
        for (final String unrelated : List.of(
                "java/lang/String",
                "javax/swing/JPanel",
                "kotlin/Unit",
                "dev/turboism/Bootstrap",
                "com/live2d/other/Foo",
                "com/live2d/utilOther/Bar",
                "DefaultPackageClass")) {
            assertNull(lanes.get(0).transform(null, unrelated, null, null, new byte[0]));
        }
        assertTrue(seen.isEmpty(), "unrelated classes must not reach prefix-routed transformer");

        // Direct children and nested subpackages under registered ancestor prefixes must match.
        final List<String> matching = List.of(
                "com/live2d/util/Direct",
                "com/live2d/util/d/g",
                "com/live2d/util/a/b/c/Deep",
                "com/live2d/cubism/appCtrlImpl/Controller",
                "com/live2d/cubism/appCtrlImpl/sub/Nested");
        for (final String target : matching) {
            lanes.get(0).transform(null, target, null, null, new byte[0]);
        }
        assertEquals(matching, seen);

        assertTrue(wrapped.removeTransformer(prefixTransformer));
        assertEquals(0, HookInstrumentation.entryCount(wrapped, false));
        assertTrue(lanes.isEmpty());
    }

    @Test
    void preservesGlobalOrderAndDeduplicatesAcrossExactPrefixAndWildcard() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final List<String> order = new ArrayList<>();
        final ClassFileTransformer exactFirst = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        order.add("exactFirst");
                        return new byte[] {1};
                    }
                },
                Set.of("com/live2d/util/Target"));

        final ClassFileTransformer bothSecond = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        order.add("bothSecond");
                        return new byte[] {(byte) (bytes[0] + 2)};
                    }
                },
                Set.of("com/live2d/util/Target"),
                Set.of("com/live2d/util/"));

        final ClassFileTransformer wildcardThird = new ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> redefining,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                order.add("wildcardThird");
                return new byte[] {(byte) (bytes[0] + 4)};
            }
        };

        final ClassFileTransformer prefixFourth = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        order.add("prefixFourth");
                        return new byte[] {(byte) (bytes[0] + 8)};
                    }
                },
                Set.of(),
                Set.of("com/live2d/util/"));

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "mixed-order");
        wrapped.addTransformer(exactFirst, true);
        wrapped.addTransformer(bothSecond, true);
        wrapped.addTransformer(wildcardThird, true);
        wrapped.addTransformer(prefixFourth, true);

        assertEquals(1, HookInstrumentation.wildcardCount(wrapped, true));
        assertEquals(4, HookInstrumentation.entryCount(wrapped, true));

        final byte[] out = lanes.get(0).transform(null, "com/live2d/util/Target", null, null, new byte[] {0});
        assertArrayEquals(new byte[] {15}, out);
        assertEquals(
                List.of("exactFirst", "bothSecond", "wildcardThird", "prefixFourth"),
                order,
                "transformer matching both exact and prefix must run exactly once in registration order");

        assertTrue(wrapped.removeTransformer(exactFirst));
        assertTrue(wrapped.removeTransformer(bothSecond));
        assertTrue(wrapped.removeTransformer(wildcardThird));
        assertTrue(wrapped.removeTransformer(prefixFourth));
        assertTrue(lanes.isEmpty());
    }

    @Test
    void doesNotAutoDeregisterLoadTimeTransformerWithPackagePrefixes() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final AtomicInteger calls = new AtomicInteger();
        final ClassFileTransformer router = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        calls.incrementAndGet();
                        return null;
                    }
                },
                Set.of("com/live2d/exact/OnlyOne"),
                Set.of("com/live2d/util/"),
                loader -> loader != null);

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "prefix-no-auto-deregister");
        wrapped.addTransformer(router, false);

        try (URLClassLoader appLoader = new URLClassLoader(new URL[0], null)) {
            lanes.get(0).transform(appLoader, "com/live2d/exact/OnlyOne", null, null, new byte[0]);
            lanes.get(0).transform(appLoader, "com/live2d/exact/OnlyOne", null, null, new byte[0]);
            lanes.get(0).transform(appLoader, "com/live2d/util/Dynamic", null, null, new byte[0]);
            assertEquals(3, calls.get());
            assertEquals(1, HookInstrumentation.entryCount(wrapped, false));
        }
    }

    @Test
    void compressedPrefixTrieRejectsNonMatchingComNamespacesAndPreservesNestedSequenceOrder() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final List<String> order = new ArrayList<>();
        final ClassFileTransformer broadFirst = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        order.add("broadFirst");
                        return new byte[] {1};
                    }
                },
                Set.of(),
                Set.of("com/live2d/", "com/live2d/util/"));

        final ClassFileTransformer deepSecond = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        order.add("deepSecond");
                        return new byte[] {(byte) (bytes[0] + 2)};
                    }
                },
                Set.of(),
                Set.of("com/live2d/util/sub/"));

        final ClassFileTransformer midThird = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        order.add("midThird");
                        return new byte[] {(byte) (bytes[0] + 4)};
                    }
                },
                Set.of(),
                Set.of("com/live2d/util/"));

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "nested-trie-order");
        wrapped.addTransformer(broadFirst, false);
        wrapped.addTransformer(deepSecond, false);
        wrapped.addTransformer(midThird, false);

        // Non-live2d com/ namespaces must be rejected without invoking any transformer.
        for (final String rejected : List.of(
                "com/sun/Foo",
                "com/jogamp/opengl/GL3",
                "com/google/common/collect/ImmutableList",
                "com/live2dOther/Bar")) {
            assertNull(lanes.get(0).transform(null, rejected, null, null, new byte[] {0}));
        }
        assertTrue(order.isEmpty(), "non-matching com/ namespaces must be rejected directly by prefix trie");

        // Multi-level nested prefix match must run each matching entry once in strict registration order.
        final byte[] out = lanes.get(0).transform(null, "com/live2d/util/sub/Leaf", null, null, new byte[] {0});
        assertArrayEquals(new byte[] {7}, out);
        assertEquals(List.of("broadFirst", "deepSecond", "midThird"), order);

        // Removing the broad prefix must immediately reject com/live2d/other/Bar while keeping com/live2d/util/.
        assertTrue(wrapped.removeTransformer(broadFirst));
        order.clear();
        assertNull(lanes.get(0).transform(null, "com/live2d/other/Bar", null, null, new byte[] {0}));
        assertTrue(order.isEmpty(), "com/live2d/other/Bar must be rejected once com/live2d/ is removed");

        final byte[] outAfterRemoval =
                lanes.get(0).transform(null, "com/live2d/util/sub/Leaf", null, null, new byte[] {0});
        assertArrayEquals(new byte[] {6}, outAfterRemoval);
        assertEquals(List.of("deepSecond", "midThird"), order);
    }

    @Test
    void autoDeregistersLoadTimePrefixTransformerOnceExactAndPrefixWorkComplete() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final AtomicInteger delegateRemovals = new AtomicInteger();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        delegateRemovals.incrementAndGet();
                        yield lanes.remove(args[0]);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final AtomicInteger calls = new AtomicInteger();
        final AtomicBoolean prefixDone = new AtomicBoolean();
        final ClassFileTransformer completable = new TargetedClassFileTransformer() {
            @Override
            public Set<String> targetInternalNames() {
                return Set.of("com/live2d/exact/One");
            }

            @Override
            public Set<String> targetPackagePrefixes() {
                return Set.of("com/live2d/util/");
            }

            @Override
            public boolean matchesExpectedLoader(final ClassLoader loader) {
                return loader != null;
            }

            @Override
            public boolean isPrefixWorkComplete(final ClassLoader loader) {
                return loader != null && prefixDone.get();
            }

            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> redefining,
                    final ProtectionDomain domain,
                    final byte[] bytes) {
                calls.incrementAndGet();
                if ("com/live2d/util/Target".equals(className) && loader != null) {
                    prefixDone.set(true);
                }
                return null;
            }
        };

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "prefix-auto-deregister");
        wrapped.addTransformer(completable, false);
        assertEquals(1, HookInstrumentation.entryCount(wrapped, false));

        try (URLClassLoader appLoader = new URLClassLoader(new URL[0], null)) {
            // Exact target loads first, but prefix target is still pending -> stays registered.
            lanes.get(0).transform(appLoader, "com/live2d/exact/One", null, null, new byte[0]);
            assertEquals(1, HookInstrumentation.entryCount(wrapped, false));

            // Non-matching prefix class does not complete prefix work -> stays registered.
            lanes.get(0).transform(appLoader, "com/live2d/util/Other", null, null, new byte[0]);
            assertEquals(1, HookInstrumentation.entryCount(wrapped, false));

            // Target prefix class completes prefix work -> auto-deregisters without delegate.removeTransformer.
            lanes.get(0).transform(appLoader, "com/live2d/util/Target", null, null, new byte[0]);
            assertEquals(0, HookInstrumentation.entryCount(wrapped, false));
            assertEquals(0, delegateRemovals.get(), "auto-deregistration must not call delegate.removeTransformer");
            assertEquals(3, calls.get());

            // Subsequent classes under the same prefix or exact name must no longer invoke the transformer.
            lanes.get(0).transform(appLoader, "com/live2d/util/Later", null, null, new byte[0]);
            lanes.get(0).transform(appLoader, "com/live2d/exact/One", null, null, new byte[0]);
            assertEquals(3, calls.get());
        }
    }

    @Test
    void nonMatchingComClassesAllocateZeroBytesInPrefixTrieLookup() throws Exception {
        final List<ClassFileTransformer> lanes = new ArrayList<>();
        final Instrumentation raw = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addTransformer" -> {
                        lanes.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> lanes.remove(args[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final ClassFileTransformer prefixTransformer = TargetedClassFileTransformer.of(
                new ClassFileTransformer() {
                    @Override
                    public byte[] transform(
                            final ClassLoader loader,
                            final String className,
                            final Class<?> redefining,
                            final ProtectionDomain domain,
                            final byte[] bytes) {
                        return null;
                    }
                },
                Set.of("com/live2d/serialize/UUSerialize"),
                Set.of(
                        "com/live2d/util/",
                        "com/live2d/graphics3d/shader/",
                        "com/live2d/cubism/appCtrlImpl/",
                        "com/live2d/cubism/doc/model/exporter/"));

        final Instrumentation wrapped = HookInstrumentation.wrap(raw, "zero-alloc-bench");
        wrapped.addTransformer(prefixTransformer, false);
        final ClassFileTransformer loadLane = lanes.get(0);

        final String[] unrelatedComClasses = new String[2048];
        for (int i = 0; i < unrelatedComClasses.length; i++) {
            unrelatedComClasses[i] = switch (i & 3) {
                case 0 -> "com/sun/proxy/ProxyClass" + i;
                case 1 -> "com/jogamp/opengl/GL3Impl" + i;
                case 2 -> "com/google/common/base/Helper" + i;
                default -> "com/live2d/other/Unrelated" + i;
            };
        }
        final byte[] emptyBytes = new byte[0];

        // Warm up JIT before measuring heap allocations.
        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < unrelatedComClasses.length; i++) {
                if (loadLane.transform(null, unrelatedComClasses[i], null, null, emptyBytes) != null) {
                    throw new AssertionError("Unexpected transformation for " + unrelatedComClasses[i]);
                }
            }
        }

        final var osThreadBean = ManagementFactory.getThreadMXBean();
        if (osThreadBean instanceof com.sun.management.ThreadMXBean sunBean
                && sunBean.isThreadAllocatedMemorySupported()) {
            sunBean.setThreadAllocatedMemoryEnabled(true);
            // Prime ThreadMXBean measurement path before capturing allocation delta.
            sunBean.getCurrentThreadAllocatedBytes();
            long minAllocated = Long.MAX_VALUE;
            for (int round = 0; round < 5; round++) {
                final long before = sunBean.getCurrentThreadAllocatedBytes();
                for (int i = 0; i < unrelatedComClasses.length; i++) {
                    if (loadLane.transform(null, unrelatedComClasses[i], null, null, emptyBytes) != null) {
                        throw new AssertionError("Unexpected transformation for " + unrelatedComClasses[i]);
                    }
                }
                final long after = sunBean.getCurrentThreadAllocatedBytes();
                minAllocated = Math.min(minAllocated, after - before);
            }
            assertEquals(
                    0L,
                    minAllocated,
                    "Routing non-matching com/ classes through the compressed prefix trie must allocate 0 bytes");
        }
    }
}

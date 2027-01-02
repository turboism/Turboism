package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.warpalt.WarpAltMirrorHostProfile;
import dev.turboism.bootstrap.installer.warp.VerifiedWarpAltMirrorHookInstaller;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedWarpAltMirrorHookCloseTest {

    @Test
    void closeRestoresEveryLoadedTransformedTarget() throws Exception {
        assertRestoration(false);
    }

    @Test
    void failedRestorationIsReportedAfterOtherTargetsAreAttempted() throws Exception {
        assertRestoration(true);
    }

    @Test
    void directCloseWithdrawsCapabilitiesBeforeTransformerRemoval() {
        final List<String> events = new ArrayList<>();
        final VerifiedWarpAltMirrorHookInstaller installer = installer(events, false);
        installer.install();
        installer.onClose(() -> events.add("withdraw"));

        installer.close();
        installer.close();

        assertEquals(List.of("withdraw", "remove"), events);
    }

    @Test
    void failedRemovalStillPermanentlyWithdrawsCapabilities() {
        final List<String> events = new ArrayList<>();
        final VerifiedWarpAltMirrorHookInstaller installer = installer(events, true);
        installer.install();
        installer.onClose(() -> events.add("withdraw"));

        assertThrows(IllegalStateException.class, installer::close);
        installer.close();

        assertEquals(List.of("withdraw", "remove"), events);
    }

    @Test
    void runtimeBindingAfterCloseImmediatelyWithdrawsCapabilities() {
        final List<String> events = new ArrayList<>();
        final VerifiedWarpAltMirrorHookInstaller installer = installer(events, false);
        installer.close();

        installer.onClose(() -> events.add("withdraw"));

        assertEquals(List.of("withdraw"), events);
    }

    @Test
    void defineLazyTargetsDoesNotEagerlyLoadUnloadedTargetsAndStaticallyVerifiesJar(@TempDir final Path tempDir)
            throws Exception {
        final var profile = new WarpAltMirrorHostProfile(
                Point.class.getName().replace('.', '/'),
                "move",
                "(Ljava/lang/Object;F)V",
                Drag.class.getName().replace('.', '/'),
                "drag",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                "fixture/UnusedStrip",
                "mount",
                "()V",
                "layout",
                "()V",
                "fixture/UnusedGreen",
                "tick",
                "()V",
                "fixture/UnusedSelector",
                "add",
                "(Ljava/lang/Object;FZ)Z",
                "setWeight",
                "(Ljava/lang/Object;F)V",
                "fixture/UnusedActionDispatch",
                "dispatch",
                "(Ljava/lang/Object;)V",
                "claim",
                "(Ljava/lang/Object;)V",
                "fixture/UnusedInputIngress",
                "ingress",
                "(Ljava/lang/Object;)V",
                "fixtureGroupField",
                "fixtureGreenDelta");
        final Path jar = tempDir.resolve("warp-alt-host.jar");
        final List<String> owners = List.of(
                Point.class.getName().replace('.', '/'),
                Drag.class.getName().replace('.', '/'),
                "fixture/UnusedStrip",
                "fixture/UnusedGreen",
                "fixture/UnusedSelector",
                "fixture/UnusedActionDispatch",
                "fixture/UnusedInputIngress",
                "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRefEx");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (final String owner : owners) {
                out.putNextEntry(new JarEntry(owner + ".class"));
                out.write(new byte[] {(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
                out.closeEntry();
            }
        }
        final AtomicInteger loadCalls = new AtomicInteger();
        final ClassLoader trackingLoader = new ClassLoader(null) {
            @Override
            protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
                loadCalls.incrementAndGet();
                throw new AssertionError("defineLazyTargets must not call loadClass: " + name);
            }
        };
        final List<String> events = new ArrayList<>();
        final ClassFileTransformer[] registered = {null};
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    case "addTransformer" -> {
                        registered[0] = (ClassFileTransformer) args[0];
                        yield null;
                    }
                    case "removeTransformer" -> {
                        events.add("remove");
                        yield true;
                    }
                    default -> throw new AssertionError(method.getName());
                });
        final var installer = new VerifiedWarpAltMirrorHookInstaller(instrumentation, trackingLoader, null, profile);
        installer.install();
        installer.onClose(() -> events.add("withdraw"));

        installer.defineLazyTargets(trackingLoader, jar);
        assertEquals(0, loadCalls.get(), "defineLazyTargets must not eagerly load unloaded targets");

        // Triggering a lazy transform failure on first load must close the installer and withdraw capabilities.
        assertNull(registered[0].transform(
                null, trackingLoader, Point.class.getName().replace('.', '/'), null, null, new byte[] {0, 1}));
        assertEquals(List.of("withdraw", "remove"), events);
    }

    private static VerifiedWarpAltMirrorHookInstaller installer(final List<String> events, final boolean failRemoval) {
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
                    case "addTransformer" -> null;
                    case "removeTransformer" -> {
                        events.add("remove");
                        if (failRemoval) throw new IllegalStateException("removal failed");
                        yield true;
                    }
                    default -> throw new AssertionError(method.getName());
                });
        return new VerifiedWarpAltMirrorHookInstaller(
                instrumentation,
                null,
                null,
                WarpAltMirrorHostProfile.forReviewedVersion("5.3.02").orElseThrow());
    }

    private static void assertRestoration(final boolean failFirstTarget) throws Exception {
        final List<String> events = new ArrayList<>();
        final ClassFileTransformer[] transformer = {null};
        final boolean[] targetsLoaded = {false};
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> true;
                    case "getAllLoadedClasses" ->
                        targetsLoaded[0] ? new Class<?>[] {Point.class, Drag.class, String.class} : new Class<?>[0];
                    case "addTransformer" -> {
                        transformer[0] = (ClassFileTransformer) args[0];
                        yield null;
                    }
                    case "removeTransformer" -> {
                        events.add("remove");
                        yield true;
                    }
                    case "retransformClasses" -> {
                        for (final Class<?> type : (Class<?>[]) args[0]) {
                            events.add("restore:" + type.getSimpleName());
                            if (failFirstTarget && type == Point.class) {
                                throw new IllegalStateException("point restoration failed");
                            }
                        }
                        yield null;
                    }
                    default -> throw new AssertionError(method.getName());
                });
        final var profile = new WarpAltMirrorHostProfile(
                Point.class.getName().replace('.', '/'),
                "move",
                "(Ljava/lang/Object;F)V",
                Drag.class.getName().replace('.', '/'),
                "drag",
                "(Ljava/lang/Object;Ljava/lang/Object;)V",
                "fixture/UnusedStrip",
                "mount",
                "()V",
                "layout",
                "()V",
                "fixture/UnusedGreen",
                "tick",
                "()V",
                "fixture/UnusedSelector",
                "add",
                "(Ljava/lang/Object;FZ)Z",
                "setWeight",
                "(Ljava/lang/Object;F)V",
                "fixture/UnusedActionDispatch",
                "dispatch",
                "(Ljava/lang/Object;)V",
                "claim",
                "(Ljava/lang/Object;)V",
                "fixture/UnusedInputIngress",
                "ingress",
                "(Ljava/lang/Object;)V",
                "fixtureGroupField",
                "fixtureGreenDelta");
        final var installer =
                new VerifiedWarpAltMirrorHookInstaller(instrumentation, Point.class.getClassLoader(), null, profile);
        installer.install();
        for (final Class<?> type : List.of(Point.class, Drag.class)) {
            final String owner = type.getName().replace('.', '/');
            try (var input = type.getResourceAsStream("/" + owner + ".class")) {
                assertNotNull(input);
                assertNotNull(transformer[0].transform(
                        type.getModule(),
                        type.getClassLoader(),
                        owner,
                        null,
                        type.getProtectionDomain(),
                        input.readAllBytes()));
            }
        }
        targetsLoaded[0] = true;
        assertThrows(
                IllegalStateException.class,
                () -> installer.defineLazyTargets(new ClassLoader(Point.class.getClassLoader()) {}),
                "binding must use the same loader as the resolved runtime host");
        installer.onClose(() -> events.add("withdraw"));

        if (failFirstTarget) assertThrows(IllegalStateException.class, installer::close);
        else installer.close();
        assertEquals(List.of("withdraw", "remove", "restore:Point", "restore:Drag"), events);
        installer.close();
    }

    public static final class Point {
        public void move(final Object target, final float weight) {}
    }

    public static final class Drag {
        public void drag(final Object target, final Object event) {}
    }
}

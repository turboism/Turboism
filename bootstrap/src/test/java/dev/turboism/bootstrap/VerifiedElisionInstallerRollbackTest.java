package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTarget;
import dev.turboism.adapter.cubism.optimization.composite.CanvasCompositeElisionTransformer;
import dev.turboism.adapter.cubism.optimization.inputpath.InputPathElisionTransformer;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTarget;
import dev.turboism.adapter.cubism.optimization.stateelision.RedundantStateElisionTransformer;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTarget;
import dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionTransformer;
import dev.turboism.bootstrap.installer.render.VerifiedCanvasCompositeElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedRedundantStateElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedSkippedFrameUploadElisionInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedInputPathElisionInstaller;
import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

/** Replays the JVM retransform protocol over licensed reference bytes; never runs Editor code. */
@HostAppLibArtifactTest(reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
class VerifiedElisionInstallerRollbackTest {
    enum Hook {
        UPLOAD(SkippedFrameUploadElisionTransformer.class, "turboism.upload-elision."),
        INPUT(InputPathElisionTransformer.class, "turboism.input-path."),
        COMPOSITE(CanvasCompositeElisionTransformer.class, "turboism.canvas-composite."),
        STATE(RedundantStateElisionTransformer.class, "turboism.state-elision.");
        final Class<?> transformer;
        final String prefix;

        Hook(Class<?> transformer, String prefix) {
            this.transformer = transformer;
            this.prefix = prefix;
        }
    }

    interface Install {
        void run() throws Exception;
    }

    record Installer(Install install, AutoCloseable handle, BooleanSupplier restored) {}

    @Test
    void successfulInstallRestoresEveryChangedClass() throws Exception {
        for (Hook hook : Hook.values()) {
            try (Fixture f = fixture(hook)) {
                Installer installer = f.installer();
                installer.install.run();
                assertFalse(f.rewritten.isEmpty(), hook.toString());
                installer.handle.close();
                assertTrue(installer.restored.getAsBoolean(), hook.toString());
                f.assertRestored();
                installer.handle.close();
            }
        }
    }

    @Test
    void secondClassAdmissionRejectionRestoresFirstClass() throws Exception {
        for (Hook hook : List.of(Hook.UPLOAD, Hook.COMPOSITE)) {
            try (Fixture f = fixture(hook)) {
                Installer installer = f.installer();
                f.rejectAt = 2;
                Exception failure = assertThrows(Exception.class, installer.install::run);
                assertTrue(failure.getMessage().contains("not admitted"), failure.toString());
                assertEquals(1, f.rewritten.size(), "first class really received changed bytes");
                assertTrue(installer.restored.getAsBoolean());
                f.assertRestored();
            }
        }
    }

    @Test
    void failureAfterRewriteRollsBackSingleClassInstallers() throws Exception {
        for (Hook hook : List.of(Hook.INPUT, Hook.STATE)) {
            try (Fixture f = fixture(hook)) {
                Installer installer = f.installer();
                f.throwAfter = 1;
                assertThrows(UnmodifiableClassException.class, installer.install::run);
                assertEquals(1, f.rewritten.size());
                assertTrue(installer.restored.getAsBoolean());
                f.assertRestored();
            }
        }
    }

    @Test
    void restorationFailureDoesNotAbandonOtherClassesAndCanBeRetried() throws Exception {
        for (Hook hook : List.of(Hook.UPLOAD, Hook.COMPOSITE)) {
            try (Fixture f = fixture(hook)) {
                Installer installer = f.installer();
                f.throwAfter = 2;
                f.failFirstRestore = true;
                Exception failure = assertThrows(UnmodifiableClassException.class, installer.install::run);
                assertEquals(1, failure.getSuppressed().length, "cleanup failure preserves install failure");
                assertFalse(installer.restored.getAsBoolean());
                assertEquals(2, f.rewritten.size());
                assertEquals(
                        1,
                        f.rewritten.stream().filter(f::isRestored).count(),
                        "the other class must still be restored after the first restoration fails");
                assertTrue(f.active.isEmpty());
                f.clearRestoreFailures();
                installer.handle.close();
                assertTrue(installer.restored.getAsBoolean());
                f.assertRestored();
            }
        }
    }

    @Test
    void fatalRestorationFailureDoesNotAbandonOtherClassesAndCanBeRetried() throws Exception {
        for (Hook hook : List.of(Hook.UPLOAD, Hook.COMPOSITE)) {
            try (Fixture f = fixture(hook)) {
                Installer installer = f.installer();
                f.throwAfter = 2;
                f.failFatalRestore = true;
                OutOfMemoryError failure = assertThrows(OutOfMemoryError.class, installer.install::run);
                assertEquals(
                        1, failure.getSuppressed().length, "install failure is suppressed on fatal cleanup failure");
                assertTrue(failure.getSuppressed()[0] instanceof UnmodifiableClassException);
                assertFalse(installer.restored.getAsBoolean());
                assertEquals(2, f.rewritten.size());
                assertEquals(
                        1,
                        f.rewritten.stream().filter(f::isRestored).count(),
                        "the other class must still be restored after the first restoration fails");
                assertTrue(f.active.isEmpty());
                f.clearRestoreFailures();
                installer.handle.close();
                assertTrue(installer.restored.getAsBoolean());
                f.assertRestored();
            }
        }
    }

    private static Fixture fixture(Hook hook) throws Exception {
        String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(supplied != null && !supplied.isBlank(), "exact reference artifact not supplied");
        return new Fixture(Path.of(supplied), hook);
    }

    private static final class Fixture implements AutoCloseable {
        final Path artifact;
        final Hook hook;
        final URLClassLoader loader;
        final List<ClassFileTransformer> active = new ArrayList<>();
        final Set<Class<?>> loadedClasses = new LinkedHashSet<>();
        final Map<Class<?>, byte[]> original = new LinkedHashMap<>(), installed = new LinkedHashMap<>();
        final Set<Class<?>> rewritten = new LinkedHashSet<>();
        final Instrumentation instrumentation;
        int hookClasses, rejectAt, throwAfter;
        boolean failFirstRestore, failFatalRestore;
        Class<?> pinnedRestoreFailureTarget;

        Fixture(Path artifact, Hook hook) throws Exception {
            this.artifact = artifact;
            this.hook = hook;
            List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(artifact.getParent(), 3)) {
                for (Path path :
                        files.filter(p -> p.toString().endsWith(".jar")).toList()) {
                    urls.add(path.toUri().toURL());
                }
            }
            loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader()) {
                @Override
                protected Class<?> findClass(final String name) throws ClassNotFoundException {
                    final Class<?> defined = super.findClass(name);
                    loadedClasses.add(defined);
                    return defined;
                }
            };
            preloadTargetsForEagerRollback(hook);
            instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported", "isModifiableClass" -> true;
                        case "getAllLoadedClasses" -> loadedClasses.toArray(Class<?>[]::new);
                        case "addTransformer" -> {
                            active.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> active.remove(args[0]);
                        case "retransformClasses" -> {
                            for (Class<?> type : (Class<?>[]) args[0]) retransform(type);
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private void preloadTargetsForEagerRollback(final Hook targetHook) throws Exception {
            switch (targetHook) {
                case UPLOAD -> {
                    for (final String owner : SkippedFrameUploadElisionTarget.OWNERS) {
                        loader.loadClass(owner.replace('/', '.'));
                    }
                }
                case COMPOSITE -> {
                    loadedClasses.add(
                            Class.forName(CanvasCompositeElisionTarget.PAINT_OWNER.replace('/', '.'), false, null));
                    loader.loadClass(CanvasCompositeElisionTarget.FILL_OWNER.replace('/', '.'));
                }
                case STATE -> loader.loadClass(RedundantStateElisionTarget.OWNER.replace('/', '.'));
                case INPUT -> {}
            }
        }

        Installer installer() throws Exception {
            return switch (hook) {
                case UPLOAD -> {
                    var i = new VerifiedSkippedFrameUploadElisionInstaller(instrumentation, artifact, loader);
                    yield new Installer(i::install, i, i::restored);
                }
                case INPUT -> {
                    var i = new VerifiedInputPathElisionInstaller(instrumentation, artifact, loader);
                    yield new Installer(i::install, i, i::restored);
                }
                case COMPOSITE -> {
                    var i = new VerifiedCanvasCompositeElisionInstaller(instrumentation, artifact, loader);
                    yield new Installer(i::install, i, i::restored);
                }
                case STATE -> {
                    var i = new VerifiedRedundantStateElisionInstaller(instrumentation, artifact, loader);
                    yield new Installer(i::install, i, i::restored);
                }
            };
        }

        void clearRestoreFailures() {
            failFirstRestore = false;
            failFatalRestore = false;
            pinnedRestoreFailureTarget = null;
        }

        void retransform(Class<?> type) throws Exception {
            boolean hooking = active.stream().anyMatch(hook.transformer::isInstance);
            if (hooking) hookClasses++;
            if (!hooking && rewritten.contains(type) && (failFirstRestore || failFatalRestore)) {
                if (pinnedRestoreFailureTarget == null) {
                    pinnedRestoreFailureTarget = type;
                }
                if (type.equals(pinnedRestoreFailureTarget)) {
                    if (failFatalRestore) {
                        throw new OutOfMemoryError("injected fatal restoration failure");
                    }
                    throw new UnmodifiableClassException("injected restoration failure");
                }
            }
            byte[] bytes;
            try (var input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
                bytes = input.readAllBytes();
            }
            original.putIfAbsent(type, bytes.clone());
            for (ClassFileTransformer transformer : List.copyOf(active)) {
                byte[] next = transformer.transform(
                        type.getModule(),
                        type.getClassLoader(),
                        type.getName().replace('.', '/'),
                        type,
                        hooking && hookClasses == rejectAt ? null : type.getProtectionDomain(),
                        bytes);
                if (next != null) {
                    bytes = next;
                    if (hook.transformer.isInstance(transformer)) rewritten.add(type);
                }
            }
            installed.put(type, bytes);
            if (hooking && hookClasses == throwAfter) {
                throw new UnmodifiableClassException("injected post-rewrite failure");
            }
        }

        boolean isRestored(Class<?> type) {
            return Arrays.equals(original.get(type), installed.get(type));
        }

        void assertRestored() {
            assertTrue(active.isEmpty(), "all owned registrations removed");
            for (Class<?> type : rewritten) assertTrue(isRestored(type), type.getName());
            assertFalse(
                    System.getProperties().keySet().stream()
                            .anyMatch(key -> key.toString().startsWith(hook.prefix)),
                    "bridge slots unpublished");
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }
}

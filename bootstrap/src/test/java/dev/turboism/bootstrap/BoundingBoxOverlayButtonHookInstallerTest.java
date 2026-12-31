package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.installer.BoundingBoxOverlayButtonHookInstaller;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Executable coverage for {@link BoundingBoxOverlayButtonHookInstaller} close restoration,
 * including an owner that loads only after installation: close must fresh-discover it and
 * retransform it back to the exact original bytes after the transformer is removed.
 */
class BoundingBoxOverlayButtonHookInstallerTest {

    private static final String OWNER = "com/live2d/cubism/view/context/boundingBox/BoundingBoxDrawEntity";
    private static final String OWNER_DOT = "com.live2d.cubism.view.context.boundingBox.BoundingBoxDrawEntity";
    private static final String OFFSET = "com/live2d/graphics3d/type/GVector2";
    private static final String OFFSET_DOT = "com.live2d.graphics3d.type.GVector2";
    /** JVM access flag: the setup helper is declared {@code private}. */
    private static final int ACCESS_PRIVATE = 0x0002;
    /** JVM access flag: the setup helper is declared {@code final}. */
    private static final int ACCESS_FINAL = 0x0010;

    private static final String UPDATE_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String HELPER_NAME = "update$setupButton";
    private static final String HELPER_DESCRIPTOR = "(Lcom/live2d/cubism/view/context/actionManager/N;"
            + "Lcom/live2d/cubism/view/context/boundingBox/ACBoundingBox;"
            + "Ljava/util/List;"
            + "Lcom/live2d/graphics3d/sceneGraph/GSceneGraph;"
            + "Lcom/live2d/cubism/view/context/guiEntity/GIconButtonEntity;"
            + "Lcom/live2d/graphics3d/type/GVector2;)V";

    @Test
    void initiallyUnloadedOwnerIsTransformedOnLoadAndRestoredToExactOriginalBytesOnClose() throws Exception {
        final byte[] original = fixtureBytes();
        final FakeInstrumentation fake = new FakeInstrumentation();
        final HostFixtureLoader loader = new HostFixtureLoader(fake, original);
        final Registration registration =
                install(new BoundingBoxOverlayButtonHookInstaller(fake.instrumentation()), loader);
        assertEquals(List.of("add"), fake.calls, "owner is initially absent");

        // The owner loads after installation and the initial-load path transforms it.
        loader.allowOwner(true);
        final Class<?> owner = loader.loadClass(OWNER_DOT);
        assertFalse(
                Arrays.equals(original, fake.currentBytes.get(owner)),
                "initial-load path must transform the late-loaded owner");

        // Close fresh-discovers the owner and retransforms it to the exact original bytes.
        registration.close();
        assertTrue(
                Arrays.equals(original, fake.currentBytes.get(owner)),
                "close must restore the exact original bytes of the late-loaded owner");
        assertEquals(List.of("add", "remove", "retransform"), fake.calls);
    }

    @Test
    void loadedAtInstallOwnerIsRetransformedAtInstallAndRestoredOnClose() throws Exception {
        final byte[] original = fixtureBytes();
        final FakeInstrumentation fake = new FakeInstrumentation();
        final HostFixtureLoader loader = new HostFixtureLoader(fake, original);
        loader.allowOwner(true);
        final Class<?> owner = loader.loadClass(OWNER_DOT);
        final Registration registration =
                install(new BoundingBoxOverlayButtonHookInstaller(fake.instrumentation()), loader);
        assertEquals(List.of("add", "retransform"), fake.calls, "install retransforms the loaded owner");

        registration.close();
        assertTrue(
                Arrays.equals(original, fake.currentBytes.get(owner)), "close must restore the exact original bytes");
        assertEquals(List.of("add", "retransform", "remove", "retransform"), fake.calls);
    }

    @Test
    void unmodifiableTransformedOwnerIsAStructuredCleanupFailure() throws Exception {
        final byte[] original = fixtureBytes();
        final FakeInstrumentation fake = new FakeInstrumentation();
        final HostFixtureLoader loader = new HostFixtureLoader(fake, original);
        final Registration registration =
                install(new BoundingBoxOverlayButtonHookInstaller(fake.instrumentation()), loader);

        loader.allowOwner(true);
        loader.loadClass(OWNER_DOT);
        fake.modifiable = false;

        final IllegalStateException failure = assertThrows(IllegalStateException.class, registration::close);
        assertTrue(
                failure.getMessage().contains("not modifiable"),
                "restoration failure must be structured: " + failure.getMessage());
        assertEquals(List.of("add", "remove"), fake.calls);
    }

    @Test
    void retransformFailureIsAStructuredCleanupFailure() throws Exception {
        final byte[] original = fixtureBytes();
        final FakeInstrumentation fake = new FakeInstrumentation();
        final HostFixtureLoader loader = new HostFixtureLoader(fake, original);
        final Registration registration =
                install(new BoundingBoxOverlayButtonHookInstaller(fake.instrumentation()), loader);

        loader.allowOwner(true);
        loader.loadClass(OWNER_DOT);
        fake.retransformThrows = true;

        final IllegalStateException failure = assertThrows(IllegalStateException.class, registration::close);
        assertTrue(
                failure.getMessage().contains("restore exact original bytes"),
                "restoration failure must be structured: " + failure.getMessage());
        assertTrue(failure.getCause() instanceof IllegalStateException);
    }

    private static Registration install(
            final BoundingBoxOverlayButtonHookInstaller installer, final ClassLoader loader) {
        return installer.install(
                loader,
                StaticSelector.method(
                        BoundingBoxOverlayButtonHookInstaller.UPDATE_ALIAS,
                        OWNER,
                        "update",
                        UPDATE_DESCRIPTOR,
                        StaticSelector.ACCESS_PUBLIC | ACCESS_FINAL),
                StaticSelector.staticMethod(
                        BoundingBoxOverlayButtonHookInstaller.SETUP_BUTTON_ALIAS,
                        OWNER,
                        HELPER_NAME,
                        HELPER_DESCRIPTOR,
                        ACCESS_PRIVATE | ACCESS_FINAL),
                StaticSelector.method(
                        BoundingBoxOverlayButtonHookInstaller.VECTOR_TIMES_ALIAS,
                        OFFSET,
                        "times",
                        "(F)L" + OFFSET + ";",
                        StaticSelector.ACCESS_PUBLIC | ACCESS_FINAL),
                StaticSelector.method(
                        BoundingBoxOverlayButtonHookInstaller.VECTOR_PLUS_ALIAS,
                        OFFSET,
                        "plus",
                        "(L" + OFFSET + ";)L" + OFFSET + ";",
                        StaticSelector.ACCESS_PUBLIC | ACCESS_FINAL));
    }

    /** Reads the compiled exact-owner fixture bytes, so no test-side bytecode writer is needed. */
    private static byte[] fixtureBytes() {
        return fixtureClassBytes(OWNER);
    }

    /** Reads the compiled offset fixture bytes the augmentation resolves its selectors against. */
    private static byte[] offsetBytes() {
        return fixtureClassBytes(OFFSET);
    }

    private static byte[] fixtureClassBytes(final String internalName) {
        final String resource = internalName + ".class";
        try (InputStream stream =
                BoundingBoxOverlayButtonHookInstallerTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("fixture class is missing from the test classpath: " + resource);
            }
            return stream.readAllBytes();
        } catch (IOException failure) {
            throw new IllegalStateException("fixture class could not be read: " + resource, failure);
        }
    }

    /**
     * Simulates the JVM instrumentation pipeline: transform-on-initial-load through the
     * registered transformers and retransformation against the current bytes.
     */
    private static final class FakeInstrumentation {
        private final List<ClassFileTransformer> transformers = new ArrayList<>();
        private final Map<Class<?>, byte[]> currentBytes = new IdentityHashMap<>();
        private final Map<Class<?>, byte[]> originalBytes = new IdentityHashMap<>();
        private final List<String> calls = new ArrayList<>();
        private boolean modifiable = true;
        private boolean retransformThrows;

        private Instrumentation instrumentation() {
            return (Instrumentation) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, arguments) -> switch (method.getName()) {
                        case "isRetransformClassesSupported" -> true;
                        case "getAllLoadedClasses" -> originalBytes.keySet().toArray(Class<?>[]::new);
                        case "addTransformer" -> {
                            transformers.add((ClassFileTransformer) arguments[0]);
                            calls.add("add");
                            yield null;
                        }
                        case "removeTransformer" -> {
                            transformers.remove(arguments[0]);
                            calls.add("remove");
                            yield true;
                        }
                        case "isModifiableClass" -> modifiable;
                        case "retransformClasses" -> {
                            calls.add("retransform");
                            if (retransformThrows) {
                                throw new IllegalStateException("injected retransform failure");
                            }
                            for (Class<?> type : (Class<?>[]) arguments[0]) {
                                // Retransformation resets the class to its original defining
                                // bytes and then applies the registered transformers.
                                byte[] bytes = originalBytes.get(type);
                                for (ClassFileTransformer transformer : transformers) {
                                    final byte[] next = transformer.transform(
                                            null,
                                            type.getClassLoader(),
                                            type.getName().replace('.', '/'),
                                            type,
                                            null,
                                            bytes);
                                    if (next != null) {
                                        bytes = next;
                                    }
                                }
                                currentBytes.put(type, bytes);
                            }
                            yield null;
                        }
                        default -> defaultValue(method.getReturnType());
                    });
        }

        private byte[] instrumentInitial(final ClassLoader loader, final String internalName, final byte[] bytes)
                throws java.lang.instrument.IllegalClassFormatException {
            byte[] result = bytes;
            for (ClassFileTransformer transformer : List.copyOf(transformers)) {
                final byte[] next = transformer.transform(null, loader, internalName, null, null, result);
                if (next != null) {
                    result = next;
                }
            }
            return result;
        }

        private static Object defaultValue(final Class<?> type) {
            return Stubs.defaultValue(type);
        }
    }

    @Test
    void unloadedOwnerWithHostArtifactDoesNotInvokeLoadClassAndRestoresAfterLazyWeave(@TempDir final Path tempDir)
            throws Exception {
        final byte[] original = fixtureBytes();
        final Path jar = writeOwnerJar(tempDir.resolve("bbox-host.jar"), original);
        final FakeInstrumentation fake = new FakeInstrumentation();
        final HostFixtureLoader hostLoader = new HostFixtureLoader(fake, original);
        final var installer = new BoundingBoxOverlayButtonHookInstaller(fake.instrumentation());

        final Registration registration = install(installer, hostLoader, jar, HELPER_NAME);
        assertEquals(0, hostLoader.ownerLoadAttempts.get(), "install must not eagerly load unloaded owner");
        assertEquals(List.of("add"), fake.calls, "unloaded owner must not trigger eager retransform");

        hostLoader.allowOwner(true);
        final Class<?> owner = Class.forName(OWNER_DOT, false, hostLoader);
        assertFalse(Arrays.equals(original, fake.currentBytes.get(owner)), "lazy load must weave owner");

        registration.close();
        assertTrue(Arrays.equals(original, fake.currentBytes.get(owner)), "close must restore lazily woven owner");
    }

    @Test
    void lazyLoadTimeTransformMismatchRevokesHookAndFiresFailureCallback(@TempDir final Path tempDir) throws Exception {
        final byte[] original = fixtureBytes();
        final Path jar = writeOwnerJar(tempDir.resolve("bbox-mismatch.jar"), original);
        final FakeInstrumentation fake = new FakeInstrumentation();
        final HostFixtureLoader hostLoader = new HostFixtureLoader(fake, original);
        final var installer = new BoundingBoxOverlayButtonHookInstaller(fake.instrumentation());
        final AtomicBoolean callbackFired = new AtomicBoolean();
        final List<dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant> captured = new ArrayList<>();
        final Registration registration;
        try (AutoCloseable ignored = dev.turboism.adapter.cubism.optimization.BatchRetransform.openWeaveSink(
                new dev.turboism.adapter.cubism.optimization.BatchRetransform.WeaveSink() {
                    @Override
                    public void defer(
                            final dev.turboism.adapter.cubism.optimization.BatchRetransform.Participant participant) {
                        captured.add(participant);
                    }

                    @Override
                    public void afterWeave(final Runnable action) {}
                })) {
            registration = install(installer, hostLoader, jar, "nonExistentHelper");
        }
        assertEquals(1, captured.size());
        final var participant = captured.get(0);
        participant.setLazyFailureCallback(() -> callbackFired.set(true));
        participant.weave();

        hostLoader.allowOwner(true);
        final Class<?> owner = Class.forName(OWNER_DOT, false, hostLoader);
        assertTrue(Arrays.equals(original, fake.currentBytes.get(owner)), "mismatched class must stay unpatched");
        assertTrue(callbackFired.get(), "lazy load-time mismatch must fire failure callback");
        assertTrue(fake.transformers.isEmpty(), "lazy failure must remove transformer");
        registration.close();
    }

    private static Registration install(
            final BoundingBoxOverlayButtonHookInstaller installer,
            final ClassLoader loader,
            final Path hostArtifact,
            final String helperName) {
        return installer.install(
                loader,
                hostArtifact,
                StaticSelector.method(
                        BoundingBoxOverlayButtonHookInstaller.UPDATE_ALIAS,
                        OWNER,
                        "update",
                        UPDATE_DESCRIPTOR,
                        StaticSelector.ACCESS_PUBLIC | ACCESS_FINAL),
                StaticSelector.staticMethod(
                        BoundingBoxOverlayButtonHookInstaller.SETUP_BUTTON_ALIAS,
                        OWNER,
                        helperName,
                        HELPER_DESCRIPTOR,
                        ACCESS_PRIVATE | ACCESS_FINAL),
                StaticSelector.method(
                        BoundingBoxOverlayButtonHookInstaller.VECTOR_TIMES_ALIAS,
                        OFFSET,
                        "times",
                        "(F)L" + OFFSET + ";",
                        StaticSelector.ACCESS_PUBLIC | ACCESS_FINAL),
                StaticSelector.method(
                        BoundingBoxOverlayButtonHookInstaller.VECTOR_PLUS_ALIAS,
                        OFFSET,
                        "plus",
                        "(L" + OFFSET + ";)L" + OFFSET + ";",
                        StaticSelector.ACCESS_PUBLIC | ACCESS_FINAL));
    }

    private static Path writeOwnerJar(final Path jarPath, final byte[] bytes) throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            out.putNextEntry(new JarEntry(OWNER + ".class"));
            out.write(bytes);
            out.closeEntry();
        }
        return jarPath;
    }

    /** Host-style loader: the owner is absent until {@link #allowOwner(boolean)}. */
    private static final class HostFixtureLoader extends ClassLoader {
        private final FakeInstrumentation fake;
        private final byte[] originalBytes;
        private final AtomicInteger ownerLoadAttempts = new AtomicInteger();
        private boolean allowOwner;

        private HostFixtureLoader(final FakeInstrumentation fake, final byte[] originalBytes) {
            super(BoundingBoxOverlayButtonHookInstallerTest.class.getClassLoader());
            this.fake = fake;
            this.originalBytes = originalBytes;
        }

        private void allowOwner(final boolean allowed) {
            allowOwner = allowed;
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (OWNER_DOT.equals(name)) {
                ownerLoadAttempts.incrementAndGet();
            }
            try {
                return loadClassInternal(name);
            } catch (java.lang.instrument.IllegalClassFormatException exception) {
                throw new ClassNotFoundException(name, exception);
            }
        }

        private Class<?> loadClassInternal(final String name)
                throws ClassNotFoundException, java.lang.instrument.IllegalClassFormatException {
            final boolean resolveClass = false;
            synchronized (getClassLoadingLock(name)) {
                final Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                if (OWNER_DOT.equals(name)) {
                    if (!allowOwner) {
                        throw new ClassNotFoundException(name);
                    }
                    final byte[] transformed = fake.instrumentInitial(this, OWNER, originalBytes);
                    final Class<?> defined = defineClass(name, transformed, 0, transformed.length);
                    fake.originalBytes.put(defined, originalBytes);
                    fake.currentBytes.put(defined, transformed);
                    return defined;
                }
                if (OFFSET_DOT.equals(name)) {
                    final Class<?> defined = defineClass(name, offsetBytes(), 0, offsetBytes().length);
                    return defined;
                }
                return super.loadClass(name, resolveClass);
            }
        }
    }
}

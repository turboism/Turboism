package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.bootstrap.contributor.ui.CanvasOverlayHookContributor;
import dev.turboism.bootstrap.installer.ui.CanvasOverlayHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.mapping.verification.CanvasOverlayVerificationManifest;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.overlay.NativeCanvasOverlayBridge;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link CanvasOverlayHookInstaller}, {@link CanvasOverlayHookContributor}, and static
 * bytecode verification of canvas overlay hooks across all 21 reviewed Cubism Editor releases.
 */
final class VerifiedCanvasOverlayHookInstallerTest {

    private static final String CONTRACT_ID = "canvas-overlay";

    @AfterEach
    void clearBridgeSlots() {
        NativeCanvasOverlayBridge.deactivateCallbacks();
        System.getProperties().remove(NativeCanvasOverlayBridge.UPDATE_SCENE_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.MOUSE_ACTION_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.KEY_PRESSED_PROPERTY);
        System.getProperties().remove(NativeCanvasOverlayBridge.FAILURE_PROPERTY);
    }

    @Test
    void contributorDeclaresRuntimeStartedPhaseDeferredWeaveAndRuntimeAdmission() {
        final CanvasOverlayHookContributor contributor = new CanvasOverlayHookContributor();
        assertEquals("TURBOISM_CANVAS_OVERLAY_HOOK", contributor.id());
        assertEquals(HookContributor.Phase.RUNTIME_STARTED, contributor.phase());
        assertTrue(contributor.defersWeave());

        final String sampleVersion =
                ReviewedHostArtifacts.reviewedCubismVersions().iterator().next();
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final HookEnvironment admittedEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .fullRuntimeAdmission(true)
                .profile(sampleVersion)
                .host(new HostClassLocator.LocatedHost(
                        Object.class, getClass().getClassLoader(), Path.of("synthetic.jar")))
                .build();
        assertTrue(contributor.admitted(admittedEnv));

        final HookEnvironment missingProfileEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .fullRuntimeAdmission(true)
                .host(new HostClassLocator.LocatedHost(
                        Object.class, getClass().getClassLoader(), Path.of("synthetic.jar")))
                .build();
        assertFalse(contributor.admitted(missingProfileEnv));

        final HookEnvironment unadmittedEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .fullRuntimeAdmission(false)
                .profile(sampleVersion)
                .host(new HostClassLocator.LocatedHost(
                        Object.class, getClass().getClassLoader(), Path.of("synthetic.jar")))
                .build();
        assertFalse(contributor.admitted(unadmittedEnv));
    }

    @Test
    void installRetransformsLoadedOwnersAndCloseRestoresOriginalBytecode(@TempDir final Path tempDir) throws Exception {
        final String sampleVersion =
                ReviewedHostArtifacts.reviewedCubismVersions().iterator().next();
        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.load(CONTRACT_ID);
        final BytecodeContractTable.MethodContract updateScene = contract.method("updateScene", sampleVersion);
        final BytecodeContractTable.MethodContract keyPressed = contract.method("keyPressed", sampleVersion);
        final BytecodeContractTable.MethodContract mouseAction = contract.method("mouseAction", sampleVersion);

        final StaticSelector updateSceneSelector = StaticSelector.method(
                CanvasOverlayHookInstaller.UPDATE_SCENE_ALIAS,
                updateScene.owner(),
                updateScene.method(),
                updateScene.descriptor(),
                Modifier.PUBLIC);
        final StaticSelector keyPressedSelector = StaticSelector.method(
                CanvasOverlayHookInstaller.KEY_PRESSED_ALIAS,
                keyPressed.owner(),
                keyPressed.method(),
                keyPressed.descriptor(),
                Modifier.PUBLIC);
        final StaticSelector mouseActionSelector = StaticSelector.method(
                CanvasOverlayHookInstaller.MOUSE_ACTION_ALIAS,
                mouseAction.owner(),
                mouseAction.method(),
                mouseAction.descriptor(),
                Modifier.PUBLIC);

        final Map<String, byte[]> rawClasses = compileSyntheticHostClasses(
                tempDir,
                Map.of(
                        updateScene.owner(),
                        List.of(
                                new MethodSpec(updateScene.method(), updateScene.descriptor()),
                                new MethodSpec(keyPressed.method(), keyPressed.descriptor())),
                        mouseAction.owner(),
                        List.of(new MethodSpec(mouseAction.method(), mouseAction.descriptor()))));
        final byte[] rawModelingView = rawClasses.get(updateScene.owner());
        final byte[] rawActionManager = rawClasses.get(mouseAction.owner());
        assertNotNull(rawModelingView);
        assertNotNull(rawActionManager);

        final SyntheticHostClassLoader loader =
                new SyntheticHostClassLoader(getClass().getClassLoader(), rawClasses);
        final Class<?> modelingViewClass = loader.loadClass(updateScene.owner().replace('/', '.'));
        final Class<?> actionManagerClass = loader.loadClass(mouseAction.owner().replace('/', '.'));

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        instrumentation.loadedClasses = new Class<?>[] {modelingViewClass, actionManagerClass};
        instrumentation.rawBytesByClass = Map.of(
                modelingViewClass, rawModelingView,
                actionManagerClass, rawActionManager);

        final CanvasOverlayHookInstaller installer = new CanvasOverlayHookInstaller(instrumentation.proxy());
        final Registration registration =
                installer.install(loader, updateSceneSelector, keyPressedSelector, mouseActionSelector);

        assertEquals(1, instrumentation.activeTransformers.size(), "expected one registered transformer");
        assertEquals(1, instrumentation.retransformBatches.size(), "install() must retransform loaded owners");
        assertEquals(
                Set.of(modelingViewClass, actionManagerClass), Set.copyOf(instrumentation.retransformBatches.get(0)));

        final byte[] wovenModelingView = instrumentation.lastTransformedBytes.get(modelingViewClass);
        final byte[] wovenActionManager = instrumentation.lastTransformedBytes.get(actionManagerClass);
        assertNotNull(wovenModelingView);
        assertNotNull(wovenActionManager);
        assertFalse(Arrays.equals(rawModelingView, wovenModelingView));
        assertFalse(Arrays.equals(rawActionManager, wovenActionManager));
        assertNoTurboismReference(wovenModelingView);
        assertNoTurboismReference(wovenActionManager);

        registration.close();

        assertTrue(instrumentation.activeTransformers.isEmpty(), "close() must remove transformer");
        assertEquals(2, instrumentation.retransformBatches.size(), "close() must restore original bytes");
        assertEquals(
                Set.of(modelingViewClass, actionManagerClass), Set.copyOf(instrumentation.retransformBatches.get(1)));
        assertArrayEquals(rawModelingView, instrumentation.lastTransformedBytes.get(modelingViewClass));
        assertArrayEquals(rawActionManager, instrumentation.lastTransformedBytes.get(actionManagerClass));
    }

    @Test
    @ReviewedCubismArtifactTest
    void staticVerificationWeavesAndRestoresCanvasOverlayAcrossAll21ReviewedReleases() throws Exception {
        final Path refRoot = ReviewedCubismArtifactTestPaths.root();
        Assumptions.assumeTrue(Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.load(CONTRACT_ID);
        final CanvasOverlayHookContributor contributor = new CanvasOverlayHookContributor();
        int verifiedReleases = 0;

        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final CanvasOverlayVerificationManifest.AdmissionEvidence admission =
                    CanvasOverlayVerificationManifest.admissionForArtifact(artifact);
            final String version = admission.cubismVersion();
            final Path jarPath = ReviewedCubismArtifactTestPaths.jar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);
            assertEquals(artifact, HostArtifactDigest.from(jarPath), "Artifact digest mismatch for " + version);

            final BytecodeContractTable.MethodContract updateScene = contract.method("updateScene", version);
            final BytecodeContractTable.MethodContract keyPressed = contract.method("keyPressed", version);
            final BytecodeContractTable.MethodContract mouseAction = contract.method("mouseAction", version);
            assertEquals(updateScene.owner(), keyPressed.owner(), version);

            final StaticSelector updateSceneSelector = StaticSelector.method(
                    CanvasOverlayHookInstaller.UPDATE_SCENE_ALIAS,
                    updateScene.owner(),
                    updateScene.method(),
                    updateScene.descriptor(),
                    Modifier.PUBLIC);
            final StaticSelector keyPressedSelector = StaticSelector.method(
                    CanvasOverlayHookInstaller.KEY_PRESSED_ALIAS,
                    keyPressed.owner(),
                    keyPressed.method(),
                    keyPressed.descriptor(),
                    Modifier.PUBLIC);
            final StaticSelector mouseActionSelector = StaticSelector.method(
                    CanvasOverlayHookInstaller.MOUSE_ACTION_ALIAS,
                    mouseAction.owner(),
                    mouseAction.method(),
                    mouseAction.descriptor(),
                    Modifier.PUBLIC);

            final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
            final HookEnvironment env = HookEnvironment.builder()
                    .instrumentation(instrumentation.proxy())
                    .fullRuntimeAdmission(true)
                    .profile(version)
                    .host(new HostClassLocator.LocatedHost(
                            Object.class, getClass().getClassLoader(), jarPath))
                    .build();
            assertTrue(contributor.admitted(env), "contributor must admit reviewed release " + version);

            try (URLClassLoader hostLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()},
                            VerifiedCanvasOverlayHookInstallerTest.class.getClassLoader());
                    JarFile jarFile = new JarFile(jarPath.toFile())) {
                final byte[] rawModelingView = readClassEntry(jarFile, updateScene.owner(), version);
                final byte[] rawActionManager = readClassEntry(jarFile, mouseAction.owner(), version);
                instrumentation.rawBytesByInternalName = Map.of(
                        updateScene.owner(), rawModelingView,
                        mouseAction.owner(), rawActionManager);

                final CanvasOverlayHookInstaller installer = new CanvasOverlayHookInstaller(instrumentation.proxy());
                final Registration registration =
                        installer.install(hostLoader, updateSceneSelector, keyPressedSelector, mouseActionSelector);
                try {
                    assertEquals(1, instrumentation.activeTransformers.size(), version);
                    final ClassFileTransformer registered = instrumentation.activeTransformers.get(0);

                    final byte[] wovenModelingView =
                            registered.transform(null, hostLoader, updateScene.owner(), null, null, rawModelingView);
                    assertNotNull(wovenModelingView, "Failed to weave modeling view in " + version);
                    assertFalse(Arrays.equals(rawModelingView, wovenModelingView), version);
                    assertNoTurboismReference(wovenModelingView);

                    final byte[] wovenActionManager =
                            registered.transform(null, hostLoader, mouseAction.owner(), null, null, rawActionManager);
                    assertNotNull(wovenActionManager, "Failed to weave action manager in " + version);
                    assertFalse(Arrays.equals(rawActionManager, wovenActionManager), version);
                    assertNoTurboismReference(wovenActionManager);
                } finally {
                    registration.close();
                    assertTrue(
                            instrumentation.activeTransformers.isEmpty(),
                            "close() must remove registered transformer for " + version);
                }
            }
            verifiedReleases++;
        }

        assertEquals(ReviewedHostArtifacts.all().size(), verifiedReleases);
    }

    private static byte[] readClassEntry(final JarFile jarFile, final String internalName, final String version)
            throws Exception {
        final JarEntry entry = jarFile.getJarEntry(internalName + ".class");
        assertNotNull(entry, "Missing " + internalName + " in " + version);
        try (InputStream in = jarFile.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static void assertNoTurboismReference(final byte[] bytecode) {
        final String raw = new String(bytecode, StandardCharsets.ISO_8859_1);
        assertFalse(
                raw.contains("dev/turboism") || raw.contains("dev.turboism"),
                "Woven host bytecode must not reference dev.turboism classes");
    }

    private record MethodSpec(String name, String descriptor) {}

    private static Map<String, byte[]> compileSyntheticHostClasses(
            final Path tempDir, final Map<String, List<MethodSpec>> ownerMethods) throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler required to synthesize host fixture classes");

        final Path srcDir = tempDir.resolve("src");
        final Path outDir = tempDir.resolve("classes");
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);

        final Set<String> paramInternalTypes = new LinkedHashSet<>();
        for (final List<MethodSpec> specs : ownerMethods.values()) {
            for (final MethodSpec spec : specs) {
                paramInternalTypes.add(extractSingleObjectParamInternalName(spec.descriptor()));
            }
        }

        final List<String> sourcePaths = new ArrayList<>();
        for (final String paramInternal : paramInternalTypes) {
            if (ownerMethods.containsKey(paramInternal)) {
                continue;
            }
            final int lastSlash = paramInternal.lastIndexOf('/');
            final String pkg = paramInternal.substring(0, lastSlash).replace('/', '.');
            final String simpleName = paramInternal.substring(lastSlash + 1);
            final Path javaFile = srcDir.resolve(paramInternal + ".java");
            Files.createDirectories(javaFile.getParent());
            Files.writeString(
                    javaFile,
                    "package " + pkg + ";\npublic final class " + simpleName + " {}\n",
                    StandardCharsets.UTF_8);
            sourcePaths.add(javaFile.toString());
        }

        for (final Map.Entry<String, List<MethodSpec>> entry : ownerMethods.entrySet()) {
            final String ownerInternal = entry.getKey();
            final int lastSlash = ownerInternal.lastIndexOf('/');
            final String pkg = ownerInternal.substring(0, lastSlash).replace('/', '.');
            final String simpleName = ownerInternal.substring(lastSlash + 1);
            final StringBuilder src = new StringBuilder();
            src.append("package ").append(pkg).append(";\n");
            src.append("public final class ").append(simpleName).append(" {\n");
            for (final MethodSpec spec : entry.getValue()) {
                final String paramType =
                        extractSingleObjectParamInternalName(spec.descriptor()).replace('/', '.');
                src.append("    public void ")
                        .append(spec.name())
                        .append("(")
                        .append(paramType)
                        .append(" arg) {}\n");
            }
            src.append("}\n");
            final Path javaFile = srcDir.resolve(ownerInternal + ".java");
            Files.createDirectories(javaFile.getParent());
            Files.writeString(javaFile, src.toString(), StandardCharsets.UTF_8);
            sourcePaths.add(javaFile.toString());
        }

        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        args.addAll(sourcePaths);
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "javac failed");

        final Map<String, byte[]> compiled = new LinkedHashMap<>();
        for (final String paramInternal : paramInternalTypes) {
            compiled.put(paramInternal, Files.readAllBytes(outDir.resolve(paramInternal + ".class")));
        }
        for (final String ownerInternal : ownerMethods.keySet()) {
            compiled.put(ownerInternal, Files.readAllBytes(outDir.resolve(ownerInternal + ".class")));
        }
        return compiled;
    }

    private static String extractSingleObjectParamInternalName(final String descriptor) {
        assertTrue(
                descriptor.startsWith("(L") && descriptor.endsWith(";)V"),
                "Unexpected method descriptor: " + descriptor);
        return descriptor.substring(2, descriptor.length() - 3);
    }

    private static final class SyntheticHostClassLoader extends ClassLoader {
        private final Map<String, byte[]> rawClasses;

        private SyntheticHostClassLoader(final ClassLoader parent, final Map<String, byte[]> rawClasses) {
            super(parent);
            this.rawClasses = rawClasses;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] raw = rawClasses.get(name.replace('.', '/'));
            if (raw == null) {
                return super.findClass(name);
            }
            return defineClass(name, raw, 0, raw.length);
        }
    }

    private static final class RecordingInstrumentation implements InvocationHandler {
        private final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
        private final List<List<Class<?>>> retransformBatches = new ArrayList<>();
        private final Map<Class<?>, byte[]> lastTransformedBytes = new LinkedHashMap<>();
        private Class<?>[] loadedClasses = new Class<?>[0];
        private Map<Class<?>, byte[]> rawBytesByClass = Map.of();
        private Map<String, byte[]> rawBytesByInternalName = Map.of();
        private final Instrumentation proxyInstance;

        private RecordingInstrumentation() {
            this.proxyInstance = (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(), new Class<?>[] {Instrumentation.class}, this);
        }

        Instrumentation proxy() {
            return proxyInstance;
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
            return switch (method.getName()) {
                case "isRetransformClassesSupported" -> true;
                case "isModifiableClass" -> true;
                case "getAllLoadedClasses" -> loadedClasses.clone();
                case "addTransformer" -> {
                    activeTransformers.add((ClassFileTransformer) args[0]);
                    yield null;
                }
                case "removeTransformer" -> activeTransformers.remove((ClassFileTransformer) args[0]);
                case "retransformClasses" -> {
                    final Class<?>[] classes = (Class<?>[]) args[0];
                    retransformBatches.add(List.of(classes));
                    for (final Class<?> type : classes) {
                        final String internal = type.getName().replace('.', '/');
                        final byte[] original = rawBytesByClass.containsKey(type)
                                ? rawBytesByClass.get(type)
                                : rawBytesByInternalName.get(internal);
                        if (original != null) {
                            byte[] current = original;
                            for (final ClassFileTransformer transformer : activeTransformers) {
                                final byte[] next = transformer.transform(
                                        null, type.getClassLoader(), internal, type, null, current);
                                if (next != null) {
                                    current = next;
                                }
                            }
                            lastTransformedBytes.put(type, current);
                        } else {
                            throw new IllegalStateException("Missing raw bytes for " + type.getName());
                        }
                    }
                    yield null;
                }
                default -> throw new UnsupportedOperationException("Unexpected Instrumentation call: " + method);
            };
        }
    }
}

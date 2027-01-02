package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.bytecode.ui.HostDefaultsReadyMethodTransformer;
import dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess;
import dev.turboism.bootstrap.contributor.ui.HostDefaultsReadyHookContributor;
import dev.turboism.bootstrap.installer.ui.VerifiedHostDefaultsReadyHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.ui.appearance.SwingFlatLafHostOperations;
import java.awt.Color;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.ColorUIResource;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link VerifiedHostDefaultsReadyHookInstaller}, {@link HostDefaultsReadyHookContributor},
 * and static verification of dark/light theme {@code setup()Z} targets across every reviewed
 * Cubism Editor release.
 */
final class VerifiedHostDefaultsReadyHookInstallerTest {

    private static final String OFF_CANVAS_KEY = "CubismCommon.gl.viewArea.background";
    private static final String NATIVE_OFF_CANVAS_KEY = "Turboism.native.CubismCommon.gl.viewArea.background";

    @AfterEach
    void tearDown() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            UIManager.getDefaults().remove(OFF_CANVAS_KEY);
            UIManager.getDefaults().remove(NATIVE_OFF_CANVAS_KEY);
        });
    }

    @Test
    void wovenDarkAndLightThemeSetupUnblockOffCanvasCaptureOnlyOnSuccess(@TempDir final Path tempDir) throws Exception {
        final String sampleVersion =
                ReviewedHostArtifacts.reviewedCubismVersions().iterator().next();
        final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets =
                OffCanvasBackgroundHostAccess.defaultsReadyTargets(sampleVersion);
        assertEquals(2, targets.size());

        final Map<String, byte[]> rawClasses = compileSyntheticThemeClasses(tempDir, targets);
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final SyntheticThemeClassLoader loader =
                new SyntheticThemeClassLoader(getClass().getClassLoader(), rawClasses, instrumentation);
        try (VerifiedHostDefaultsReadyHookInstaller installer =
                new VerifiedHostDefaultsReadyHookInstaller(instrumentation.proxy(), null, loader, targets, null)) {
            installer.install();
            assertEquals(1, instrumentation.activeTransformers.size(), "expected one ClassFileTransformer");

            for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
                final Class<?> wovenTheme =
                        loader.loadClass(target.ownerInternalName().replace('/', '.'));
                final Method setup = wovenTheme.getMethod(target.methodName());

                // Returning false must NOT notify host defaults readiness or unblock capture.
                final Color expected = new Color(51, 62, 73);
                final AtomicReference<Color> dynamicColor = new AtomicReference<>();
                SwingUtilities.invokeAndWait(() -> {
                    UIManager.getDefaults().remove(NATIVE_OFF_CANVAS_KEY);
                    UIManager.put(OFF_CANVAS_KEY, (UIDefaults.ActiveValue) table -> dynamicColor.get());
                });
                final CompletableFuture<Void> capture =
                        CompletableFuture.runAsync(VerifiedHostDefaultsReadyHookInstallerTest::captureWithBoundedWait);
                Thread.sleep(60L);
                assertFalse(capture.isDone());

                dynamicColor.set(expected);
                wovenTheme.getField("nextResult").setBoolean(null, false);
                assertFalse((Boolean) setup.invoke(null), "setup() should return false when configured");
                Thread.sleep(100L);
                assertFalse(capture.isDone(), "failed setup() returning false must not notify defaults ready");

                // Returning true must invoke SwingFlatLafHostOperations.notifyHostDefaultsReady() immediately.
                wovenTheme.getField("nextResult").setBoolean(null, true);
                assertTrue((Boolean) setup.invoke(null), "setup() should return true when configured");
                capture.get(2, TimeUnit.SECONDS);
                assertEquals(new ColorUIResource(expected), UIManager.get(NATIVE_OFF_CANVAS_KEY));
            }
            assertEquals(2, installer.matches(), "both dark and light theme classes must be woven");
        }
        assertTrue(instrumentation.activeTransformers.isEmpty(), "close() must remove the ClassFileTransformer");
    }

    @Test
    void installRetransformsLoadedThemeClassesAndCloseRestoresOriginalBytecode(@TempDir final Path tempDir)
            throws Exception {
        final String sampleVersion =
                ReviewedHostArtifacts.reviewedCubismVersions().iterator().next();
        final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets =
                OffCanvasBackgroundHostAccess.defaultsReadyTargets(sampleVersion);
        final Map<String, byte[]> rawClasses = compileSyntheticThemeClasses(tempDir, targets);

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final SyntheticThemeClassLoader preloadedLoader =
                new SyntheticThemeClassLoader(getClass().getClassLoader(), rawClasses, null);
        final List<Class<?>> preloadedClasses = new ArrayList<>();
        for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
            preloadedClasses.add(
                    preloadedLoader.loadClass(target.ownerInternalName().replace('/', '.')));
        }
        instrumentation.loadedClasses = preloadedClasses.toArray(Class<?>[]::new);
        instrumentation.rawBytesByClass = new LinkedHashMap<>();
        for (int i = 0; i < targets.size(); i++) {
            instrumentation.rawBytesByClass.put(
                    preloadedClasses.get(i), rawClasses.get(targets.get(i).ownerInternalName()));
        }

        final VerifiedHostDefaultsReadyHookInstaller installer = new VerifiedHostDefaultsReadyHookInstaller(
                instrumentation.proxy(), null, preloadedLoader, targets, null);
        installer.install();

        assertEquals(1, instrumentation.activeTransformers.size());
        assertEquals(1, instrumentation.retransformBatches.size(), "install() must retransform already-loaded classes");
        assertEquals(Set.copyOf(preloadedClasses), Set.copyOf(instrumentation.retransformBatches.get(0)));
        for (final Class<?> preloaded : preloadedClasses) {
            final byte[] afterInstall = instrumentation.lastTransformedBytes.get(preloaded);
            assertNotNull(afterInstall, "install() retransform must weave " + preloaded.getName());
            assertFalse(
                    Arrays.equals(instrumentation.rawBytesByClass.get(preloaded), afterInstall),
                    "install() retransform must rewrite " + preloaded.getName());
        }

        installer.close();

        assertTrue(instrumentation.activeTransformers.isEmpty(), "close() must remove the ClassFileTransformer");
        assertEquals(
                2,
                instrumentation.retransformBatches.size(),
                "close() must retransform loaded theme classes after removing the transformer");
        assertEquals(Set.copyOf(preloadedClasses), Set.copyOf(instrumentation.retransformBatches.get(1)));
        for (final Class<?> preloaded : preloadedClasses) {
            assertTrue(
                    Arrays.equals(
                            instrumentation.rawBytesByClass.get(preloaded),
                            instrumentation.lastTransformedBytes.get(preloaded)),
                    "close() retransform must restore the original theme class bytecode for " + preloaded.getName());
        }
    }

    @Test
    void contributorEnforcesHostResolvedPhaseExactAdmissionAndKillSwitch(@TempDir final Path tempDir) throws Exception {
        final HostDefaultsReadyHookContributor contributor = new HostDefaultsReadyHookContributor();
        assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase());
        assertEquals(HostDefaultsReadyHookContributor.HOOK_ID, contributor.policyId());
        assertFalse(contributor.requiredInSafeMode());

        final Path unreviewedJar = Files.writeString(tempDir.resolve("unreviewed.jar"), "not-a-reviewed-jar");
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final String reviewedVersion =
                ReviewedHostArtifacts.reviewedCubismVersions().iterator().next();
        final HookEnvironment unreviewedEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .fullRuntimeAdmission(true)
                .profile(reviewedVersion)
                .host(new HostClassLocator.LocatedHost(Object.class, getClass().getClassLoader(), unreviewedJar))
                .build();
        assertFalse(contributor.admitted(unreviewedEnv), "unreviewed host artifact must fail closed");
        assertThrows(
                IllegalArgumentException.class,
                () -> new VerifiedHostDefaultsReadyHookInstaller(
                        instrumentation.proxy(), unreviewedJar, getClass().getClassLoader(), null));

        final RuntimeStartupConfig disabledPolicy = new RuntimeStartupConfig(
                false, false, false, false, false, false, false, Set.of(HostDefaultsReadyHookContributor.HOOK_ID));
        final HookEnvironment disabledEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .startupPolicy(disabledPolicy)
                .build();
        final String disabledRefusal = NativeOptimizationPolicy.startupPolicyRefusal(contributor, disabledEnv);
        assertNotNull(disabledRefusal, "hooks.disabledIds must refuse HostDefaultsReadyHookContributor");
        assertTrue(disabledRefusal.contains(HostDefaultsReadyHookContributor.HOOK_ID), disabledRefusal);

        final HookEnvironment safeModeEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .safeMode(true)
                .build();
        assertNotNull(
                NativeOptimizationPolicy.startupPolicyRefusal(contributor, safeModeEnv),
                "safe mode must refuse HostDefaultsReadyHookContributor");
    }

    @Test
    @ReviewedCubismArtifactTest
    void staticVerificationConfirmsSetupSignatureAndWeavingAcrossAllReviewedReleases() throws Exception {
        final Path refRoot = ReviewedCubismArtifactTestPaths.root();
        Assumptions.assumeTrue(Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        final HostDefaultsReadyHookContributor contributor = new HostDefaultsReadyHookContributor();
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        int verifiedReleases = 0;
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = ReviewedCubismArtifactTestPaths.jar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);

            final HookEnvironment exactEnv = HookEnvironment.builder()
                    .instrumentation(instrumentation.proxy())
                    .fullRuntimeAdmission(true)
                    .profile(version)
                    .host(new HostClassLocator.LocatedHost(
                            Object.class, getClass().getClassLoader(), jarPath))
                    .build();
            assertTrue(contributor.admitted(exactEnv), "exact reviewed release must be admitted: " + version);

            final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets =
                    OffCanvasBackgroundHostAccess.defaultsReadyTargets(version);
            assertEquals(2, targets.size(), "expected dark and light theme targets for " + version);

            try (URLClassLoader loader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()},
                            VerifiedHostDefaultsReadyHookInstallerTest.class.getClassLoader());
                    JarFile jarFile = new JarFile(jarPath.toFile())) {
                final HostDefaultsReadyMethodTransformer transformer =
                        new HostDefaultsReadyMethodTransformer(targets, loader, null);
                for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
                    final JarEntry entry = jarFile.getJarEntry(target.ownerInternalName() + ".class");
                    assertNotNull(entry, "Missing theme class " + target.ownerInternalName() + " in " + version);
                    final byte[] originalBytes;
                    try (InputStream in = jarFile.getInputStream(entry)) {
                        originalBytes = in.readAllBytes();
                    }
                    final byte[] wovenBytes =
                            transformer.transform(null, loader, target.ownerInternalName(), null, null, originalBytes);
                    assertNotNull(wovenBytes, "Transformer refused " + target.ownerInternalName() + " in " + version);
                    assertFalse(
                            Arrays.equals(originalBytes, wovenBytes),
                            "Woven bytecode must differ from original for " + target.ownerInternalName() + " in "
                                    + version);
                }
                assertEquals(2, transformer.matches(), "expected 2 woven classes for " + version);
            }
            verifiedReleases++;
        }
        assertEquals(ReviewedHostArtifacts.all().size(), verifiedReleases);
    }

    private static void captureWithBoundedWait() {
        try {
            final Method method =
                    SwingFlatLafHostOperations.class.getDeclaredMethod("captureNativeOffCanvasBackground", long.class);
            method.setAccessible(true);
            method.invoke(null, 3_000L);
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Map<String, byte[]> compileSyntheticThemeClasses(
            final Path tempDir, final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets)
            throws Exception {
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler must be available");
        final Path srcDir = tempDir.resolve("src");
        final Path outDir = tempDir.resolve("out");
        Files.createDirectories(outDir);
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
            final int lastSlash = target.ownerInternalName().lastIndexOf('/');
            final String pkg =
                    target.ownerInternalName().substring(0, lastSlash).replace('/', '.');
            final String simpleName = target.ownerInternalName().substring(lastSlash + 1);
            final Path sourceFile = srcDir.resolve(target.ownerInternalName() + ".java");
            Files.createDirectories(sourceFile.getParent());
            Files.writeString(
                    sourceFile,
                    "package " + pkg + ";\n"
                            + "public final class " + simpleName + " {\n"
                            + "    public static boolean nextResult;\n"
                            + "    public static boolean " + target.methodName() + "() {\n"
                            + "        return nextResult;\n"
                            + "    }\n"
                            + "}\n",
                    StandardCharsets.UTF_8);
            args.add(sourceFile.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "synthetic theme compile failed");
        final Map<String, byte[]> compiled = new LinkedHashMap<>();
        for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
            compiled.put(
                    target.ownerInternalName(),
                    Files.readAllBytes(outDir.resolve(target.ownerInternalName() + ".class")));
        }
        return compiled;
    }

    /** Synthetic host class loader that applies registered transformers on class load. */
    private static final class SyntheticThemeClassLoader extends ClassLoader {
        private final Map<String, byte[]> rawClasses;
        private final RecordingInstrumentation instrumentation;

        private SyntheticThemeClassLoader(
                final ClassLoader parent,
                final Map<String, byte[]> rawClasses,
                final RecordingInstrumentation instrumentation) {
            super(parent);
            this.rawClasses = rawClasses;
            this.instrumentation = instrumentation;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final byte[] raw = rawClasses.get(internal);
            if (raw == null) {
                return super.findClass(name);
            }
            byte[] current = raw;
            if (instrumentation != null) {
                for (final ClassFileTransformer transformer : instrumentation.activeTransformers) {
                    try {
                        final byte[] next = transformer.transform(null, this, internal, null, null, current);
                        if (next != null) {
                            current = next;
                        }
                    } catch (final Exception failure) {
                        throw new ClassNotFoundException(name, failure);
                    }
                }
            }
            return defineClass(name, current, 0, current.length);
        }
    }

    /** Minimal fake {@link Instrumentation} capturing transformer registration and retransform calls. */
    private static final class RecordingInstrumentation implements InvocationHandler {
        private final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
        private final List<List<Class<?>>> retransformBatches = new ArrayList<>();
        private final Map<Class<?>, byte[]> lastTransformedBytes = new LinkedHashMap<>();
        private Class<?>[] loadedClasses = new Class<?>[0];
        private Map<Class<?>, byte[]> rawBytesByClass = Map.of();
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
                        final byte[] original = rawBytesByClass.get(type);
                        if (original != null) {
                            byte[] current = original;
                            final String internal = type.getName().replace('.', '/');
                            for (final ClassFileTransformer transformer : activeTransformers) {
                                final byte[] next = transformer.transform(
                                        null, type.getClassLoader(), internal, type, null, current);
                                if (next != null) {
                                    current = next;
                                }
                            }
                            lastTransformedBytes.put(type, current);
                        }
                    }
                    yield null;
                }
                default -> throw new UnsupportedOperationException("Unexpected Instrumentation call: " + method);
            };
        }
    }
}

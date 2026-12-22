package dev.turboism.adapter.cubism.optimization.baking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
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
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class VerifiedAnimationBakingInstallerTest {

    @TempDir
    static Path sharedTempDir;

    private static Path fixtureJar;
    private static Map<String, byte[]> compiledClasses;

    @BeforeAll
    static void buildFixtureJar() throws Exception {
        final Path outDir = sharedTempDir.resolve("classes");
        compiledClasses = compileFixtureClasses(sharedTempDir.resolve("src"), outDir);
        fixtureJar = sharedTempDir.resolve("cubism-baking-fixture.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(fixtureJar))) {
            for (final Map.Entry<String, byte[]> entry : compiledClasses.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
    }

    @AfterEach
    void tearDown() {
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void installsWithReferenceValidationAndRestoresCleanlyOnClose() throws Exception {
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<List<Class<?>>> retransformedBatches = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();

        try (URLClassLoader loader = new URLClassLoader(
                new URL[] {fixtureJar.toUri().toURL()}, getClass().getClassLoader())) {
            final Instrumentation instrumentation =
                    fakeInstrumentation(true, registered, retransformedBatches, compiledClasses);

            final VerifiedAnimationBakingInstaller.Installation installation = VerifiedAnimationBakingInstaller.install(
                    instrumentation, loader, fixtureJar, target, diagnostics::add);

            assertEquals(VerifiedAnimationBakingInstaller.Status.INSTALLED, installation.status());
            assertEquals(AnimationBakingTransformer.Outcome.PATCHED, installation.transformOutcome());
            assertEquals(7, installation.transformedClasses());
            assertEquals(9, installation.transformedSites());
            assertEquals(1, registered.size());
            assertEquals(1, retransformedBatches.size());
            assertEquals(7, retransformedBatches.get(0).size());
            assertTrue(AnimationBakingBridge.isPublished());
            assertEquals(List.of("ANIMATION_BAKING_INSTALLED"), diagnostics);

            installation.close();
            assertEquals(VerifiedAnimationBakingInstaller.Status.CLOSED, installation.status());
            assertTrue(installation.restored());
            assertTrue(registered.isEmpty());
            assertEquals(2, retransformedBatches.size());
            assertEquals(7, retransformedBatches.get(1).size());
            assertFalse(AnimationBakingBridge.isPublished());
        }
    }

    @Test
    void failsClosedWhenLoadedBytesFailReviewedShapeCheck() throws Exception {
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<List<Class<?>>> retransformedBatches = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();

        final Map<String, byte[]> corruptedLoadedBytes = new LinkedHashMap<>(compiledClasses);
        corruptedLoadedBytes.put(
                AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER,
                Arrays.copyOf(compiledClasses.get(AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER), 16));

        try (URLClassLoader loader = new URLClassLoader(
                new URL[] {fixtureJar.toUri().toURL()}, getClass().getClassLoader())) {
            final Instrumentation instrumentation =
                    fakeInstrumentation(true, registered, retransformedBatches, corruptedLoadedBytes);

            final VerifiedAnimationBakingInstaller.Installation installation = VerifiedAnimationBakingInstaller.install(
                    instrumentation, loader, fixtureJar, target, diagnostics::add);

            assertEquals(VerifiedAnimationBakingInstaller.Status.INSTALL_FAILED, installation.status());
            assertTrue(
                    installation.diagnostic().contains(AnimationBakingTarget.APP_CTRL_COMMANDS_OWNER),
                    "Expected diagnostic to name rejected owner, got: " + installation.diagnostic());
            assertTrue(registered.isEmpty(), "Failed install must remove transformer");
            assertFalse(AnimationBakingBridge.isPublished(), "Failed install must leave bridge unpublished");
            assertEquals(List.of("ANIMATION_BAKING_INSTALL_FAILED"), diagnostics);
        }
    }

    @Test
    void refusesWhenTargetIsNullOrRetransformationUnsupported() throws Exception {
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<List<Class<?>>> retransformedBatches = new ArrayList<>();
        final List<String> diagnostics = new ArrayList<>();

        final Instrumentation noRetransform =
                fakeInstrumentation(false, registered, retransformedBatches, compiledClasses);
        final AnimationBakingTarget target =
                AnimationBakingTarget.forReviewedVersion("5.3.03").orElseThrow();

        final VerifiedAnimationBakingInstaller.Installation refusedNoRetransform =
                VerifiedAnimationBakingInstaller.install(
                        noRetransform,
                        getClass().getClassLoader(),
                        fixtureJar,
                        compiledClasses,
                        target,
                        diagnostics::add);
        assertEquals(VerifiedAnimationBakingInstaller.Status.REFUSED, refusedNoRetransform.status());
        assertTrue(registered.isEmpty());
        assertFalse(AnimationBakingBridge.isPublished());

        final Instrumentation retransformCapable =
                fakeInstrumentation(true, registered, retransformedBatches, compiledClasses);
        final VerifiedAnimationBakingInstaller.Installation refusedNullTarget =
                VerifiedAnimationBakingInstaller.install(
                        retransformCapable, getClass().getClassLoader(), fixtureJar, null, diagnostics::add);
        assertEquals(VerifiedAnimationBakingInstaller.Status.REFUSED, refusedNullTarget.status());
        assertTrue(registered.isEmpty());
        assertFalse(AnimationBakingBridge.isPublished());
        assertEquals(List.of("ANIMATION_BAKING_REFUSED", "ANIMATION_BAKING_REFUSED"), diagnostics);
    }

    private static Instrumentation fakeInstrumentation(
            final boolean retransformSupported,
            final List<ClassFileTransformer> registered,
            final List<List<Class<?>>> retransformedBatches,
            final Map<String, byte[]> classBytes) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> retransformSupported;
                    case "isModifiableClass" -> true;
                    case "addTransformer" -> {
                        registered.add((ClassFileTransformer) args[0]);
                        yield null;
                    }
                    case "removeTransformer" -> registered.remove(args[0]);
                    case "retransformClasses" -> {
                        final Class<?>[] classes = (Class<?>[]) args[0];
                        retransformedBatches.add(List.of(classes));
                        for (final Class<?> type : classes) {
                            final String internal = type.getName().replace('.', '/');
                            final byte[] current = classBytes.get(internal);
                            for (final ClassFileTransformer transformer : List.copyOf(registered)) {
                                transformer.transform(
                                        type.getClassLoader(), internal, type, type.getProtectionDomain(), current);
                            }
                        }
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Map<String, byte[]> compileFixtureClasses(final Path srcDir, final Path outDir) throws IOException {
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);

        final Map<String, String> sources = new LinkedHashMap<>();
        sources.put("com/live2d/cubism/CEAppCtrl.java", """
                package com.live2d.cubism;
                public final class CEAppCtrl {}
                """);
        sources.put("com/live2d/cubism/appCtrlImpl/a.java", """
                package com.live2d.cubism.appCtrlImpl;
                import com.live2d.cubism.CEAppCtrl;
                public final class a {
                    public static void e(CEAppCtrl ctrl) {}
                    public static void f(CEAppCtrl ctrl) {}
                    public static void g(CEAppCtrl ctrl) {}
                    public static void h(CEAppCtrl ctrl) {}
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/CSceneInstance.java", """
                package com.live2d.cubism.doc.animation;
                public final class CSceneInstance {
                    public void updateSceneForBake() {}
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/track/CMvTrack_Group_Instance.java", """
                package com.live2d.cubism.doc.animation.movie.track;
                public final class CMvTrack_Group_Instance {
                    public void updateTrackInstance_testImpl_forFA() {}
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/track/CMvTrack_Live2DModel_Instance.java", """
                package com.live2d.cubism.doc.animation.movie.track;
                public final class CMvTrack_Live2DModel_Instance {
                    public Object findParameterTrack(String id) { return id; }
                    public Object findCurveBuilder(Object track) { return track; }
                }
                """);
        sources.put("com/live2d/cubism/doc/animation/movie/effect/attr/CMvAttrF.java", """
                package com.live2d.cubism.doc.animation.movie.effect.attr;
                public final class CMvAttrF {}
                """);
        sources.put("com/live2d/cubism/view/palette/timeline/insidePanel/headerPanel/HeaderRowEditPanel.java", """
                package com.live2d.cubism.view.palette.timeline.insidePanel.headerPanel;
                import java.awt.Graphics2D;
                public final class HeaderRowEditPanel {
                    public void paint_exe(Graphics2D g) {}
                }
                """);
        sources.put("com/live2d/cubism/view/palette/timeline/insidePanel/graphEditor/GraphEditor.java", """
                package com.live2d.cubism.view.palette.timeline.insidePanel.graphEditor;
                import java.awt.Graphics2D;
                public final class GraphEditor {
                    public void paint_exe(Graphics2D g) {}
                }
                """);
        sources.put("com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper.java", """
                package com.live2d.graphics3d.view.glWrapper;
                public final class GLJPanelWrapper {
                    public static final class c {
                        public GLJPanelWrapper a;
                        public void display() {}
                    }
                }
                """);

        final List<Path> javaFiles = new ArrayList<>();
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            final Path file = srcDir.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
            javaFiles.add(file);
        }

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler);
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final Boolean ok = compiler.getTask(
                            null,
                            fileManager,
                            null,
                            List.of("-d", outDir.toString(), "--release", "17"),
                            null,
                            fileManager.getJavaFileObjectsFromPaths(javaFiles))
                    .call();
            assertTrue(Boolean.TRUE.equals(ok));
        }

        final Map<String, byte[]> classes = new LinkedHashMap<>();
        try (var stream = Files.walk(outDir)) {
            for (final Path path :
                    stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                final String rel = outDir.relativize(path).toString().replace('\\', '/');
                classes.put(rel.substring(0, rel.length() - ".class".length()), Files.readAllBytes(path));
            }
        }
        return Map.copyOf(classes);
    }
}

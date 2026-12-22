package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.config.RuntimeStartupConfig;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class AnimationBakingHookContributorTest {

    @AfterEach
    void tearDown() {
        System.clearProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        System.clearProperty(AnimationBakingBridge.ENABLE_PROPERTY);
        AnimationBakingBridge.unpublish();
        AnimationBakingBridge.resetForTesting();
    }

    @Test
    void declaresHostResolvedPhaseAndStableIdentity() {
        final AnimationBakingHookContributor contributor = new AnimationBakingHookContributor();
        assertEquals("TURBOISM_ANIMATION_BAKING", contributor.id());
        assertEquals("cubism.animation.baking", contributor.policyId());
        assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase());
        assertTrue(contributor.closesOnProcessExit());
    }

    @Test
    void respectsPolicyKillSwitchAndValidationOverride(@TempDir final Path home) {
        final RuntimeStartupConfig enabledPolicy =
                new RuntimeStartupConfig(false, false, false, false, false, false, false, Set.of());
        assertTrue(AnimationBakingHookContributor.enabled(enabledPolicy, home));

        final RuntimeStartupConfig disabledPolicy = new RuntimeStartupConfig(
                false, false, false, false, false, false, false, Set.of(AnimationBakingHookContributor.HOOK_POLICY_ID));
        assertFalse(AnimationBakingHookContributor.enabled(disabledPolicy, home));

        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "true");
        assertTrue(AnimationBakingHookContributor.enabled(disabledPolicy, home));

        System.setProperty(AnimationBakingBridge.VALIDATION_PROPERTY, "false");
        assertFalse(AnimationBakingHookContributor.enabled(enabledPolicy, home));
    }

    @Test
    void refusesUnreviewedArtifactWithoutPublishingBridge(@TempDir final Path tempDir) throws Exception {
        final Path unreviewedJar = tempDir.resolve("unreviewed-host.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(unreviewedJar))) {
            jar.putNextEntry(new JarEntry("META-INF/MANIFEST.MF"));
            jar.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        final List<ClassFileTransformer> registered = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(registered, new ArrayList<>(), Map.of());
        final RuntimeStartupConfig enabledPolicy =
                new RuntimeStartupConfig(false, false, false, false, false, false, false, Set.of());
        final HookEnvironment env = HookEnvironment.builder()
                .instrumentation(instrumentation)
                .startupPolicy(enabledPolicy)
                .host(new HostClassLocator.LocatedHost(Object.class, getClass().getClassLoader(), unreviewedJar))
                .profile("5.9.99")
                .fullRuntimeAdmission(false)
                .build();

        final AnimationBakingHookContributor contributor = new AnimationBakingHookContributor();
        try (AutoCloseable handle = contributor.install(env)) {
            assertFalse(AnimationBakingBridge.isPublished(), "Unreviewed artifact must not publish bridge");
            assertTrue(registered.isEmpty(), "Unreviewed artifact must not register transformer");
        }
    }

    @Test
    void installsVerifiedWeaveAndRestoresOnClose(@TempDir final Path tempDir) throws Exception {
        final Map<String, byte[]> classes = compileFixtureClasses(tempDir.resolve("src"), tempDir.resolve("out"));
        final Path hostJar = tempDir.resolve("cubism-5.3.03-fixture.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(hostJar))) {
            for (final Map.Entry<String, byte[]> entry : classes.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }

        final List<ClassFileTransformer> registered = new ArrayList<>();
        final List<List<Class<?>>> retransformedBatches = new ArrayList<>();
        final Instrumentation instrumentation = fakeInstrumentation(registered, retransformedBatches, classes);
        final RuntimeStartupConfig enabledPolicy =
                new RuntimeStartupConfig(false, false, false, false, false, false, false, Set.of());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[] {hostJar.toUri().toURL()}, getClass().getClassLoader())) {
            final Class<?> anchor = loader.loadClass("com.live2d.cubism.CEAppCtrl");
            final HookEnvironment env = HookEnvironment.builder()
                    .instrumentation(instrumentation)
                    .startupPolicy(enabledPolicy)
                    .host(new HostClassLocator.LocatedHost(anchor, loader, hostJar))
                    .profile("5.3.03")
                    .fullRuntimeAdmission(true)
                    .build();

            final AnimationBakingHookContributor contributor = new AnimationBakingHookContributor();
            final AutoCloseable handle = contributor.install(env);

            assertTrue(AnimationBakingBridge.isPublished());
            assertEquals(1, registered.size());
            assertEquals(1, retransformedBatches.size());
            assertEquals(7, retransformedBatches.get(0).size());

            handle.close();
            assertFalse(AnimationBakingBridge.isPublished());
            assertTrue(registered.isEmpty());
            assertEquals(2, retransformedBatches.size());
            assertEquals(7, retransformedBatches.get(1).size());
        }
    }

    private static Instrumentation fakeInstrumentation(
            final List<ClassFileTransformer> registered,
            final List<List<Class<?>>> retransformedBatches,
            final Map<String, byte[]> classBytes) {
        return (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "isModifiableClass" -> true;
                    case "getAllLoadedClasses" -> new Class<?>[0];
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

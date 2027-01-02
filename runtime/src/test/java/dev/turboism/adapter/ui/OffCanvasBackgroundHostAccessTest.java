package dev.turboism.adapter.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import java.awt.Color;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OffCanvasBackgroundHostAccessTest {

    private static final String BACKGROUND = "CubismCommon.gl.viewArea.background";

    @Test
    void rejectsUnreviewedArtifactsBeforeResolvingHostClasses(@TempDir final Path directory) throws Exception {
        final Path artifact = Files.writeString(directory.resolve("unknown.jar"), "unreviewed");
        assertThrows(
                IllegalArgumentException.class,
                () -> new OffCanvasBackgroundHostAccess(artifact, getClass().getClassLoader()));
    }

    @Test
    void resolvesMaterialSignatureAcrossEveryReviewedVersion() throws Exception {
        for (String version :
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions()) {
            // Bytecode inspection of every reviewed artifact puts the signature change here.
            final boolean indexed =
                    dev.turboism.internal.ReviewedVersions.since("5.3.00").contains(version);
            final Class<?> material = indexed ? IndexedMaterial.class : LegacyMaterial.class;
            assertEquals(
                    indexed ? 3 : 2,
                    OffCanvasBackgroundHostAccess.materialColorSetter(version, material, Color.class)
                            .getParameterCount(),
                    version);
        }
    }

    /**
     * Pins the appearance settings class of every reviewed release.
     *
     * <p>javap on every reviewed jar places the class at {@code bG} on 5.0.x, {@code bJ} on 5.1.x,
     * {@code bO} on 5.2.00–5.2.02, {@code bR} on 5.2.03–5.3.02, {@code bS} on 5.3.03 and
     * {@code bT} from 5.3.04 on. The table's class scope must name exactly that class, so a
     * table edit that disagrees with the Java resolution fails here.</p>
     */
    @Test
    void everyReviewedReleaseResolvesItsAppearanceSettingsClass() {
        for (final String version :
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions()) {
            final String expected = "com.live2d.cubism.view.context." + expectedAppearanceOwner(version) + "$a";
            assertEquals(expected, OffCanvasBackgroundHostAccess.appearanceClass(version), version);
            assertTrue(
                    dev.turboism.adapter.cubism.weaving.TargetClassTable.classes("off-canvas-background", version)
                            .contains(expected.replace('.', '/')),
                    version);
        }
    }

    @Test
    void everyReviewedReleaseResolvesDefaultsReadyHookTargets() {
        for (final String version :
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions()) {
            final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets =
                    OffCanvasBackgroundHostAccess.defaultsReadyTargets(version);
            assertEquals(2, targets.size(), version);
            assertEquals(
                    "com/live2d/ui/FlatLaF/CubismDarkTheme/CubismDarkTheme",
                    targets.get(0).ownerInternalName(),
                    version);
            assertEquals(
                    "com/live2d/ui/FlatLaF/CubismLightTheme/CubismLightTheme",
                    targets.get(1).ownerInternalName(),
                    version);
            for (OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
                assertEquals("setup", target.methodName(), version);
                assertEquals("()Z", target.methodDescriptor(), version);
            }
        }
    }

    private static String expectedAppearanceOwner(final String version) {
        if (version.compareTo("5.1.00") < 0) return "bG";
        if (version.compareTo("5.2.00") < 0) return "bJ";
        if (version.compareTo("5.2.03") < 0) return "bO";
        if (version.compareTo("5.3.03") < 0) return "bR";
        return version.compareTo("5.3.04") < 0 ? "bS" : "bT";
    }

    @Test
    void probesIndexedSignatureWithoutInferringTheMinorLine() throws Exception {
        assertEquals(
                3,
                OffCanvasBackgroundHostAccess.materialColorSetter("5.4.00", IndexedMaterial.class, Color.class)
                        .getParameterCount());
        assertEquals(
                2,
                OffCanvasBackgroundHostAccess.materialColorSetter("5.3.02", LegacyMaterial.class, Color.class)
                        .getParameterCount());
    }

    @Test
    void rejectsAbsentAmbiguousStaticAndWrongReturnSignatures() {
        for (Class<?> material :
                List.of(Object.class, AmbiguousMaterial.class, StaticMaterial.class, WrongReturn.class)) {
            assertThrows(
                    NoSuchMethodException.class,
                    () -> OffCanvasBackgroundHostAccess.materialColorSetter("5.3.02", material, Color.class),
                    material.getName());
        }
    }

    @Test
    void updateCachedColorMutatesKotlinLazyAcrossRepeatedCalls() throws Exception {
        final Color initial = new Color(240, 224, 229);
        final Color dark = new Color(36, 41, 51);
        final Color light = new Color(224, 239, 245);
        final kotlin.Lazy<Color> lazy = kotlin.LazyKt.lazy(() -> initial);
        assertEquals(initial, lazy.getValue());

        OffCanvasBackgroundHostAccess.updateCachedColor(lazy, dark);
        assertEquals(dark, lazy.getValue());

        OffCanvasBackgroundHostAccess.updateCachedColor(lazy, light);
        assertEquals(light, lazy.getValue());

        OffCanvasBackgroundHostAccess.updateCachedColor(lazy, initial);
        assertEquals(initial, lazy.getValue());
    }

    @Test
    void updateCachedColorInitializesUncomputedLazyBeforeOverwriting() throws Exception {
        final Color initial = new Color(10, 20, 30);
        final Color updated = new Color(40, 50, 60);
        final kotlin.Lazy<Color> lazy = kotlin.LazyKt.lazy(() -> initial);

        OffCanvasBackgroundHostAccess.updateCachedColor(lazy, updated);
        assertEquals(updated, lazy.getValue());
    }

    @Test
    void updateCachedColorRejectsNullAndUnsupportedObjects() {
        final Color color = new Color(12, 34, 56);
        assertThrows(NullPointerException.class, () -> OffCanvasBackgroundHostAccess.updateCachedColor(null, color));
        assertThrows(
                IllegalArgumentException.class,
                () -> OffCanvasBackgroundHostAccess.updateCachedColor(new Object(), color));
        assertThrows(
                IllegalArgumentException.class,
                () -> OffCanvasBackgroundHostAccess.updateCachedColor(kotlin.LazyKt.lazy(() -> "not-a-color"), color));
    }

    public static class LegacyMaterial {
        public void setColor(final String name, final Color value) {}
    }

    public static class IndexedMaterial {
        public void setColor(final String name, final Color value, final Integer index) {}
    }

    public static class AmbiguousMaterial extends LegacyMaterial {
        public void setColor(final String name, final Color value, final Integer index) {}
    }

    public static class StaticMaterial {
        public static void setColor(final String name, final Color value, final Integer index) {}
    }

    public static class WrongReturn {
        public Color setColor(final String name, final Color value, final Integer index) {
            return value;
        }
    }

    /** Opt-in real-class regression; licensed jars remain external to the repository. */
    @Test
    @HostAppLibArtifactTest(
            reason =
                    "Requires TURBOISM_OFF_CANVAS_EVIDENCE and TURBOISM_OFF_CANVAS_JOGL installed Cubism app/lib evidence.")
    void refreshesExistingAndFutureBackgroundMaterialsAcrossReviewedHosts() throws Exception {
        final String evidence = System.getenv("TURBOISM_OFF_CANVAS_EVIDENCE");
        final String jogl = System.getenv("TURBOISM_OFF_CANVAS_JOGL");
        assumeTrue(evidence != null && jogl != null, "requires separately installed Cubism and JOGL evidence");
        final Object previous = UIManager.get(BACKGROUND);
        try {
            for (String version :
                    dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions()) {
                final Path directory = Path.of(evidence, version);
                final List<URL> urls = new ArrayList<>();
                for (Path root : List.of(directory, Path.of(jogl))) {
                    try (var files = Files.list(root)) {
                        for (Path jar : files.filter(path -> path.toString().endsWith(".jar"))
                                .toList()) {
                            urls.add(jar.toUri().toURL());
                        }
                    }
                }
                try (var loader = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
                    verifySwitchAndRestore(directory.resolve("Live2D_Cubism.jar"), loader);
                }
            }
        } finally {
            UIManager.put(BACKGROUND, previous);
        }
    }

    private static void verifySwitchAndRestore(final Path jar, final ClassLoader loader) throws Exception {
        final Color initial = new Color(240, 224, 229);
        final Color dark = new Color(36, 41, 51);
        final Color light = new Color(224, 239, 245);
        UIManager.put(BACKGROUND, initial);
        final var access = new OffCanvasBackgroundHostAccess(jar, loader);
        final Class<?> colors = loader.loadClass("com.live2d.cubism.view.gl.SGFramework.h$d");
        final Object singleton = colors.getField("a").get(null);
        final var readColor = colors.getMethod("c");
        assertEquals(initial, readColor.invoke(singleton));
        final var lazyField = colors.getDeclaredField("d");
        lazyField.setAccessible(true);
        final Object lazy = lazyField.get(null);
        final Class<?> settings = loader.loadClass("com.live2d.cubism.view.context.CEViewContext")
                .getMethod("getAppearanceSetting")
                .getReturnType();
        final Object first = settings.getConstructor().newInstance();
        final Object second = settings.getConstructor().newInstance();
        final Class<?> nativeMaterial = loader.loadClass("com.live2d.graphics3d.material.GMaterial");
        final Class<?> nativeColor = loader.loadClass("com.live2d.type.CColor");
        final boolean indexed =
                OffCanvasBackgroundHostAccess.materialColorSetter("evidence", nativeMaterial, nativeColor)
                                .getParameterCount()
                        == 3;
        assertEquals(initial, materialColor(first, indexed));

        for (Color next : List.of(dark, light, initial)) {
            UIManager.put(BACKGROUND, next);
            OffCanvasBackgroundHostAccess.updateCachedColor(lazy, next);
            access.updateAppearance(first, next);
            access.updateAppearance(second, next);
            assertEquals(next, readColor.invoke(singleton), jar.toString());
            assertEquals(next, materialColor(first, indexed), "first existing view: " + jar);
            assertEquals(next, materialColor(second, indexed), "second existing view: " + jar);
            assertEquals(next, materialColor(settings.getConstructor().newInstance(), indexed), "new view: " + jar);
        }
    }

    private static Color materialColor(final Object settings, final boolean indexed) throws Exception {
        final Object panel = settings.getClass().getMethod("f").invoke(settings);
        final Object renderer = panel.getClass().getMethod("getMeshRenderer").invoke(panel);
        final Object material = renderer.getClass().getMethod("getMaterial").invoke(renderer);
        final Object color = indexed
                ? material.getClass()
                        .getMethod("getColor", String.class, Integer.class)
                        .invoke(material, "baseColor", null)
                : material.getClass().getMethod("getColor", String.class).invoke(material, "baseColor");
        return (Color) color.getClass().getMethod("getJColor").invoke(color);
    }
}

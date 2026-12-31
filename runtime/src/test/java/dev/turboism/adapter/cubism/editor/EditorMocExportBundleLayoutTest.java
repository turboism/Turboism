package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
import dev.turboism.sdk.cubism.model.CubismNizimaExportBundle;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EditorMocExportBundleLayoutTest {

    @Test
    void computesSdkTexturePathsFromFirstTextureWidthAndFallsBackTo2048WhenEmpty() {
        final CubismMocExportSettings sdkSettings = settings(Optional.of(CubismMocExportType.SDK));
        for (int width : List.of(512, 1024, 2048, 4096, 8192)) {
            final CubismExportTexture page0 = new CubismExportTexture(width, 1, new int[width]);
            final CubismExportTexture page1 = new CubismExportTexture(256, 1, new int[256]);
            final EditorMocExportBundleLayout layout = EditorMocExportBundleLayout.of(
                    "hero", sdkSettings, List.of(page0, page1), true, false, false, false, false, false);
            assertEquals("hero." + width, layout.textureDirectoryName());
            assertEquals(
                    List.of("hero." + width + "/texture_00.png", "hero." + width + "/texture_01.png"),
                    layout.texturePaths());
        }

        final EditorMocExportBundleLayout emptyTexturesLayout =
                EditorMocExportBundleLayout.of("hero", sdkSettings, List.of(), true, false, false, false, false, false);
        assertEquals("hero.2048", emptyTexturesLayout.textureDirectoryName());
        assertTrue(emptyTexturesLayout.texturePaths().isEmpty());
    }

    @Test
    void computesNizimaTexturePathsRegardlessOfTextureWidth() {
        final CubismMocExportSettings nizimaSettings = settings(Optional.of(CubismMocExportType.NIZIMA));
        final CubismExportTexture page0 = new CubismExportTexture(1024, 1, new int[1024]);
        final CubismExportTexture page1 = new CubismExportTexture(4096, 1, new int[4096]);
        final EditorMocExportBundleLayout layout = EditorMocExportBundleLayout.of(
                "hero", nizimaSettings, List.of(page0, page1), true, false, false, false, false, false);
        assertEquals("textures", layout.textureDirectoryName());
        assertEquals(List.of("textures/texture_00.png", "textures/texture_01.png"), layout.texturePaths());
    }

    @Test
    void computesNizimaThreeBundleLayoutAndSanitizesModelName() {
        assertEquals("export.zip", EditorMocExportBundleLayout.NIZIMA_EXPORT_ZIP);
        assertEquals("preview.zip", EditorMocExportBundleLayout.NIZIMA_PREVIEW_ZIP);
        assertEquals("original.zip", EditorMocExportBundleLayout.NIZIMA_ORIGINAL_ZIP);

        assertEquals(
                "model",
                EditorMocExportBundleLayout.resolveNizimaModelName(
                        settings(Optional.of(CubismMocExportType.NIZIMA)).withNizimaModelName(null)));
        assertEquals(
                "model",
                EditorMocExportBundleLayout.resolveNizimaModelName(
                        settings(Optional.of(CubismMocExportType.NIZIMA)).withNizimaModelName("   ")));
        assertEquals(
                "hero_avatar",
                EditorMocExportBundleLayout.resolveNizimaModelName(
                        settings(Optional.of(CubismMocExportType.NIZIMA)).withNizimaModelName("hero avatar")));

        final byte[] moc = new byte[64];
        moc[0] = 'M';
        moc[1] = 'O';
        moc[2] = 'C';
        moc[3] = '3';
        final CubismMocExportSettings nizimaSettings = settings(Optional.of(CubismMocExportType.NIZIMA)).toBuilder()
                .nizimaModelName("hero avatar")
                .nizimaPreviewTextureScale(2)
                .includePhysicsJson(true)
                .build();
        final CubismNizimaExportBundle bundle = new CubismNizimaExportBundle(
                "hero_avatar",
                List.of(new CubismExportTexture(512, 1, new int[512])),
                Optional.of("{\"model\":\"preview\"}"),
                "hero_src.cmo3",
                new byte[] {1, 2, 3});
        final CubismMocExport export = new CubismMocExport(
                moc,
                List.of(new CubismExportTexture(1024, 1, new int[1024])),
                nizimaSettings,
                Optional.empty(),
                Optional.of("{\"model\":\"main\"}"),
                Optional.of("{\"physics\":1}"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(bundle));

        final EditorMocExportBundleLayout.NizimaThreeBundleLayout three = EditorMocExportBundleLayout.forNizima(export);
        assertEquals("hero_avatar", three.modelName());
        assertEquals("hero_avatar.moc3", three.mainLayout().mocFileName());
        assertEquals("hero_avatar.moc3", three.previewLayout().mocFileName());
        assertEquals(List.of("textures/texture_00.png"), three.mainLayout().texturePaths());
        assertEquals(List.of("textures/texture_00.png"), three.previewLayout().texturePaths());
        assertEquals("hero_src.cmo3", three.originalCmo3EntryName());
        assertEquals(
                Map.of(
                        "hero_avatar.model3.json",
                        "{\"model\":\"main\"}",
                        "hero_avatar.physics3.json",
                        "{\"physics\":1}"),
                three.mainLayout().companionJsonFiles(export));
        assertEquals(
                Map.of(
                        "hero_avatar.model3.json",
                        "{\"model\":\"preview\"}",
                        "hero_avatar.physics3.json",
                        "{\"physics\":1}"),
                three.companionJsonFilesForPreview(export));

        // Reject non-NIZIMA export.
        final CubismMocExport sdkExport = new CubismMocExport(
                moc,
                List.of(new CubismExportTexture(1024, 1, new int[1024])),
                settings(Optional.of(CubismMocExportType.SDK)),
                Optional.empty(),
                Optional.of("{\"model\":\"main\"}"),
                Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> EditorMocExportBundleLayout.forNizima(sdkExport));
    }

    @Test
    void mapsAllSixCompanionJsonPayloadsAndSanitizesBaseName() {
        assertEquals("model", EditorMocExportBundleLayout.sanitizeBaseName(null));
        assertEquals("model", EditorMocExportBundleLayout.sanitizeBaseName("   "));
        assertEquals("model", EditorMocExportBundleLayout.sanitizeBaseName("."));
        assertEquals("model", EditorMocExportBundleLayout.sanitizeBaseName(".."));
        assertEquals("my_model", EditorMocExportBundleLayout.sanitizeBaseName("my model"));
        assertEquals("my_model", EditorMocExportBundleLayout.deriveBaseNameFromMocPath(Path.of("my model.MOC3")));

        final byte[] moc = new byte[64];
        moc[0] = 'M';
        moc[1] = 'O';
        moc[2] = 'C';
        moc[3] = '3';
        final CubismMocExportSettings allSettings = new CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                false,
                true,
                Optional.empty(),
                true,
                true,
                true,
                true,
                false,
                1,
                false,
                true,
                true,
                Optional.of(CubismMocExportType.SDK));
        final CubismMocExport export = new CubismMocExport(
                moc,
                List.of(new CubismExportTexture(1024, 1, new int[1024])),
                allSettings,
                Optional.of("{\"cdi\":1}"),
                Optional.of("{\"model\":1}"),
                Optional.of("{\"physics\":1}"),
                Optional.of("{\"motionSync\":1}"),
                Optional.of("{\"userData\":1}"),
                Optional.of("{\"trackCursor\":1}"));
        final EditorMocExportBundleLayout layout = EditorMocExportBundleLayout.fromExport("avatar", export);
        assertEquals("avatar.moc3", layout.mocFileName());
        assertEquals(List.of("avatar.1024/texture_00.png"), layout.texturePaths());
        assertEquals(
                Map.of(
                        "avatar.model3.json", "{\"model\":1}",
                        "avatar.physics3.json", "{\"physics\":1}",
                        "avatar.cdi3.json", "{\"cdi\":1}",
                        "avatar.userdata3.json", "{\"userData\":1}",
                        "avatar.motionsync3.json", "{\"motionSync\":1}",
                        "avatar.ctc3.json", "{\"trackCursor\":1}"),
                layout.companionJsonFiles(export));
        assertEquals(
                Path.of("/tmp/bundle/avatar.1024/texture_00.png"),
                EditorMocExportBundleLayout.resolve(Path.of("/tmp/bundle"), "avatar.1024/texture_00.png"));
    }

    @Test
    void bindsExplicitMocFileNameAndRejectsInvalidLeafNames() {
        final CubismMocExportSettings sdkSettings = settings(Optional.of(CubismMocExportType.SDK));
        final List<CubismExportTexture> textures = List.of(new CubismExportTexture(512, 1, new int[512]));

        final Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("My Model.moc3", "My_Model");
        cases.put("模型.moc3", "__");
        cases.put("avatar.MOC3", "avatar");
        cases.put("foo", "foo");

        for (Map.Entry<String, String> entry : cases.entrySet()) {
            final String targetLeaf = entry.getKey();
            final String expectedStem = entry.getValue();
            final EditorMocExportBundleLayout layout = EditorMocExportBundleLayout.of(
                    expectedStem, targetLeaf, sdkSettings, textures, true, false, false, false, false, false);
            assertEquals(targetLeaf, layout.mocFileName());
            assertEquals(expectedStem, layout.baseName());
            assertEquals(Optional.of(expectedStem + ".model3.json"), layout.modelJsonPath());
            assertEquals(List.of(expectedStem + ".512/texture_00.png"), layout.texturePaths());
            try {
                assertEquals(expectedStem, EditorMocExportBundleLayout.deriveBaseNameFromMocPath(Path.of(targetLeaf)));
            } catch (java.nio.file.InvalidPathException ignoredInPosixLocale) {
                // Non-UTF-8 POSIX locales cannot encode CJK filenames in Path; String sanitization still ran above.
            }
        }

        for (String invalidLeaf : List.of("", "   ", ".", "..", "sub/model.moc3", "sub\\model.moc3", "bad\0.moc3")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorMocExportBundleLayout.of(
                            "hero", invalidLeaf, sdkSettings, textures, true, false, false, false, false, false),
                    "must reject invalid mocFileName: " + invalidLeaf);
        }
    }

    @Test
    void resolveFailsClosedOnTraversalEmptyDotAndBackslashSegments() {
        final Path bundleRoot = Path.of("/tmp/bundle");
        for (String invalidPath : List.of(
                "",
                ".",
                "..",
                "../escape.moc3",
                "a/../b.moc3",
                "a/./b.moc3",
                "a//b.png",
                "/abs/path.png",
                "a/b/",
                "a\\b.png",
                "a\0b.png")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EditorMocExportBundleLayout.resolve(bundleRoot, invalidPath),
                    "must reject relativePath: " + invalidPath);
        }
    }

    private static CubismMocExportSettings settings(final Optional<CubismMocExportType> exportType) {
        return new CubismMocExportSettings(
                0f,
                0f,
                100f,
                false,
                false,
                false,
                false,
                false,
                false,
                Optional.empty(),
                true,
                false,
                false,
                false,
                false,
                1,
                false,
                true,
                false,
                exportType);
    }
}

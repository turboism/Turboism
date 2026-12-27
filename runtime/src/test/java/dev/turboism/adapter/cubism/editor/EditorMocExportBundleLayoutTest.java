package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocExportType;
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

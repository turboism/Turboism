package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class CubismMocExportTest {
    private static final CubismMocExportSettings SETTINGS =
            new CubismMocExportSettings(512, 256, 100, false, false, false, false, false);

    @Test
    void ownsBytesPixelsAndTextureOrder() {
        byte[] bytes = moc();
        int[] pixels = {0xff123456};
        var texture = new CubismExportTexture(1, 1, pixels);
        var textures = new ArrayList<>(List.of(texture));
        var export = new CubismMocExport(bytes, textures, SETTINGS);
        bytes[0] = 0;
        pixels[0] = 0;
        textures.clear();
        export.moc3()[0] = 0;
        export.textures().get(0).argb()[0] = 0;
        assertEquals('M', export.moc3()[0]);
        assertEquals(0xff123456, export.textures().get(0).argb()[0]);
        assertThrows(
                UnsupportedOperationException.class, () -> export.textures().clear());
        var equal =
                new CubismMocExport(moc(), List.of(new CubismExportTexture(1, 1, new int[] {0xff123456})), SETTINGS);
        assertEquals(equal, export);
        assertEquals(equal.hashCode(), export.hashCode());
    }

    @Test
    void rejectsInvalidOriginScaleAndHeader() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExportSettings(Float.NaN, 0, 100, false, false, false, false, false));
        for (float scale : new float[] {0, -1, Float.POSITIVE_INFINITY}) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new CubismMocExportSettings(0, 0, scale, false, false, false, false, false));
        }
        assertThrows(IllegalArgumentException.class, () -> new CubismMocExport(new byte[64], List.of(), SETTINGS));
        assertThrows(IllegalArgumentException.class, () -> new CubismMocExport(new byte[0], List.of(), SETTINGS));
    }

    @Test
    void enforcesTextureBudgetsBeforeCopyingData() {
        assertThrows(IllegalArgumentException.class, () -> new CubismExportTexture(8193, 1, new int[0]));
        assertThrows(IllegalArgumentException.class, () -> new CubismExportTexture(8192, 8192, new int[0]));
        assertThrows(IllegalArgumentException.class, () -> new CubismExportTexture(2, 2, new int[1]));
        var texture = new CubismExportTexture(1, 1, new int[1]);
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(moc(), java.util.Collections.nCopies(33, texture), SETTINGS));
    }

    @Test
    void admitsTwoPageAggregateAndRejectsOverflowWithoutChangingPerPageLimit() {
        // Reuse immutable texture values to exercise the aggregate arithmetic
        // without allocating two full 4096-square pages in the unit test.
        var small = new CubismExportTexture(1024, 1024, new int[1024 * 1024]);
        var result = new CubismMocExport(moc(), java.util.Collections.nCopies(32, small), SETTINGS);
        assertEquals(32, result.textures().size());
        var larger = new CubismExportTexture(1024, 2048, new int[1024 * 2048]);
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(moc(), java.util.Collections.nCopies(17, larger), SETTINGS));
        assertThrows(IllegalArgumentException.class, () -> new CubismExportTexture(8192, 8192, new int[0]));
    }

    @Test
    void validatesUserDataJsonAgainstSettingsAndPreservesLegacyOverloads() {
        var settingsWithUserData = new CubismMocExportSettings(
                512,
                256,
                100,
                false,
                false,
                false,
                false,
                true,
                false,
                Optional.empty(),
                false,
                false,
                false,
                true,
                true);
        assertTrue(settingsWithUserData.includeUserDataJson());
        assertTrue(settingsWithUserData.includeHitAreas());
        assertFalse(SETTINGS.includeUserDataJson());
        assertFalse(SETTINGS.includeHitAreas());

        var tex = List.of(new CubismExportTexture(1, 1, new int[] {0xff123456}));
        var userData = "{\"Version\":3,\"UserData\":[]}";
        var withUserData = new CubismMocExport(
                moc(),
                tex,
                settingsWithUserData,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(userData));
        assertEquals(Optional.of(userData), withUserData.userDataJson());

        // Reject userDataJson when settings.includeUserDataJson() is false.
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        tex,
                        SETTINGS,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(userData)));
        // Reject blank userDataJson.
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        tex,
                        settingsWithUserData,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("   ")));
        // Reject oversized userDataJson.
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        tex,
                        settingsWithUserData,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("x".repeat(CubismMocExport.MAX_USER_DATA_JSON_CHARS + 1))));
    }

    @Test
    void modelExportsExpressionAndPoseJsonWithoutAnimationScene() {
        Parameter param = (Parameter) Proxy.newProxyInstance(
                Parameter.class.getClassLoader(),
                new Class<?>[] {Parameter.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ParameterId("ParamAngleX");
                    case "getValue" -> 12.5f;
                    case "defaultValue" -> 0.0f;
                    default -> throw new AssertionError(method.getName());
                });
        Part partA = (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(),
                new Class<?>[] {Part.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new PartId("PartArmA");
                    case "parentId" -> Optional.of(new PartId("PartArms"));
                    case "childIds" -> List.of();
                    default -> throw new AssertionError(method.getName());
                });
        Part partB = (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(),
                new Class<?>[] {Part.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new PartId("PartArmB");
                    case "parentId" -> Optional.of(new PartId("PartArms"));
                    case "childIds" -> List.of();
                    default -> throw new AssertionError(method.getName());
                });
        Parameters parameters = (Parameters) Proxy.newProxyInstance(
                Parameters.class.getClassLoader(),
                new Class<?>[] {Parameters.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "all" -> List.of(param);
                    default -> throw new AssertionError(method.getName());
                });
        Parts parts = (Parts) Proxy.newProxyInstance(
                Parts.class.getClassLoader(),
                new Class<?>[] {Parts.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "all" -> List.of(partA, partB);
                    default -> throw new AssertionError(method.getName());
                });
        CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    return switch (method.getName()) {
                        case "parameters" -> parameters;
                        case "parts" -> parts;
                        default -> throw new AssertionError(method.getName());
                    };
                });

        // Explicit expression parameters.
        String explicitExp = model.exportExpressionJson(
                0.25, 0.75, List.of(new RuntimeAnimationExportSettings.ExpressionParameter("ParamSmile", 1.0, "Add")));
        var parsedExplicit = Json.parseObject(explicitExp);
        assertEquals("Live2D Expression", parsedExplicit.get("Type"));
        assertEquals(0.25, ((Number) parsedExplicit.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(0.75, ((Number) parsedExplicit.get("FadeOutTime")).doubleValue(), 1e-6);
        var explicitParams = (List<?>) parsedExplicit.get("Parameters");
        assertEquals(1, explicitParams.size());
        var firstExplicit = (Map<?, ?>) explicitParams.get(0);
        assertEquals("ParamSmile", firstExplicit.get("Id"));
        assertEquals(1.0, ((Number) firstExplicit.get("Value")).doubleValue(), 1e-6);
        assertEquals("Add", firstExplicit.get("Blend"));

        // Model-derived expression parameters when explicit list is empty.
        String derivedExp = model.exportExpressionJson(0.5, 0.5, List.of());
        var parsedDerived = Json.parseObject(derivedExp);
        var derivedParams = (List<?>) parsedDerived.get("Parameters");
        assertEquals(1, derivedParams.size());
        var firstDerived = (Map<?, ?>) derivedParams.get(0);
        assertEquals("ParamAngleX", firstDerived.get("Id"));
        assertEquals(12.5, ((Number) firstDerived.get("Value")).doubleValue(), 1e-6);
        assertEquals("Overwrite", firstDerived.get("Blend"));

        // Explicit pose groups.
        String explicitPose = model.exportPoseJson(
                0.3,
                List.of(List.of(
                        new RuntimeAnimationExportSettings.PosePart("PartArmA", List.of("PartSleeveA")),
                        new RuntimeAnimationExportSettings.PosePart("PartArmB", List.of()))));
        var parsedPose = Json.parseObject(explicitPose);
        assertEquals("Live2D Pose", parsedPose.get("Type"));
        assertEquals(0.3, ((Number) parsedPose.get("FadeInTime")).doubleValue(), 1e-6);
        assertEquals(1, ((List<?>) parsedPose.get("Groups")).size());

        // Model-derived pose groups when explicit groups list is empty.
        String derivedPose = model.exportPoseJson(0.4, List.of());
        var parsedDerivedPose = Json.parseObject(derivedPose);
        assertEquals("Live2D Pose", parsedDerivedPose.get("Type"));
        assertEquals(1, ((List<?>) parsedDerivedPose.get("Groups")).size());
    }

    @Test
    void validatesExtendedExportSettingsBuilderAndTrackCursorJson() {
        assertEquals(1, SETTINGS.textureScale());
        assertFalse(SETTINGS.ignorePhysicsFps());
        assertTrue(SETTINGS.includeArtMeshNamesInDisplayInfo());
        assertFalse(SETTINGS.includeTrackCursorJson());
        assertEquals(Optional.empty(), SETTINGS.exportType());

        var extended = SETTINGS.toBuilder()
                .includeArtMeshDisplayInfo(true)
                .includeArtMeshNamesInDisplayInfo(false)
                .includePhysicsJson(true)
                .ignorePhysicsFps(true)
                .includeTrackCursorJson(true)
                .textureScale(4)
                .exportType(Optional.of(CubismMocExportType.NIZIMA))
                .build();
        assertEquals(4, extended.textureScale());
        assertTrue(extended.ignorePhysicsFps());
        assertFalse(extended.includeArtMeshNamesInDisplayInfo());
        assertTrue(extended.includeTrackCursorJson());
        assertEquals(Optional.of(CubismMocExportType.NIZIMA), extended.exportType());
        var baseWithCompanions = SETTINGS.toBuilder()
                .includeArtMeshDisplayInfo(true)
                .includePhysicsJson(true)
                .build();
        assertEquals(
                extended,
                baseWithCompanions
                        .withIncludeArtMeshNamesInDisplayInfo(false)
                        .withIgnorePhysicsFps(true)
                        .withIncludeTrackCursorJson(true)
                        .withTextureScale(4)
                        .withExportType(CubismMocExportType.NIZIMA));

        for (int validScale : new int[] {1, 2, 4, 8, 16, 32, 64}) {
            assertEquals(validScale, SETTINGS.withTextureScale(validScale).textureScale());
        }
        for (int invalidScale : new int[] {-2, 0, 3, 5, 6, 128}) {
            assertThrows(IllegalArgumentException.class, () -> SETTINGS.withTextureScale(invalidScale));
        }

        var tex = List.of(new CubismExportTexture(1, 1, new int[] {0xff123456}));
        var displayInfo = Optional.of("{\"Version\":3,\"Parameters\":[]}");
        var trackCursor = "{\"ParameterSetting\":[{\"Id\":\"ParamAngleX\",\"Setting\":\"X\",\"Weight\":1.0}]}";
        var withTrackCursor = new CubismMocExport(
                moc(),
                tex,
                extended,
                displayInfo,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(trackCursor));
        assertEquals(Optional.of(trackCursor), withTrackCursor.trackCursorJson());
        assertNotEquals(
                withTrackCursor,
                new CubismMocExport(
                        moc(),
                        tex,
                        extended,
                        displayInfo,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()));

        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        tex,
                        SETTINGS,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(trackCursor)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        tex,
                        extended,
                        displayInfo,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("   ")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        tex,
                        extended,
                        displayInfo,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of("x".repeat(CubismMocExport.MAX_TRACK_CURSOR_JSON_CHARS + 1))));
    }

    @Test
    void validatesNizimaSettingsBundleDefensiveCopiesAndUnifiedPixelBudget() {
        // Default values and backward-compatible 20-arg constructor.
        assertEquals("model", SETTINGS.nizimaModelName());
        assertEquals(1, SETTINGS.nizimaPreviewTextureScale());
        var legacy20 = new CubismMocExportSettings(
                512,
                256,
                100,
                false,
                false,
                false,
                false,
                false,
                false,
                Optional.empty(),
                false,
                false,
                false,
                false,
                false,
                1,
                false,
                true,
                false,
                Optional.of(CubismMocExportType.NIZIMA));
        assertEquals("model", legacy20.nizimaModelName());
        assertEquals(1, legacy20.nizimaPreviewTextureScale());

        // Normalization & scale validation.
        assertEquals("model", SETTINGS.withNizimaModelName(null).nizimaModelName());
        assertEquals("model", SETTINGS.withNizimaModelName("   ").nizimaModelName());
        assertEquals("hero_live", SETTINGS.withNizimaModelName("  hero_live  ").nizimaModelName());
        for (int validScale : new int[] {1, 2, 4, 8, 16, 32, 64}) {
            assertEquals(
                    validScale,
                    SETTINGS.withNizimaPreviewTextureScale(validScale).nizimaPreviewTextureScale());
        }
        for (int invalidScale : new int[] {-1, 0, 3, 5, 128}) {
            assertThrows(IllegalArgumentException.class, () -> SETTINGS.withNizimaPreviewTextureScale(invalidScale));
        }
        var nizimaSettings = SETTINGS.toBuilder()
                .exportType(Optional.of(CubismMocExportType.NIZIMA))
                .nizimaModelName("hero")
                .nizimaPreviewTextureScale(2)
                .build();
        assertEquals(
                nizimaSettings,
                SETTINGS.withExportType(CubismMocExportType.NIZIMA)
                        .withNizimaModelName("hero")
                        .withNizimaPreviewTextureScale(2));

        // CubismMocExport.NizimaBundle defensive copy, validation, and value semantics.
        byte[] cmo3 = new byte[] {0x43, 0x4D, 0x4F, 0x33, 1, 2, 3};
        var previewTex = List.of(new CubismExportTexture(2, 2, new int[] {1, 2, 3, 4}));
        var bundle =
                new CubismMocExport.NizimaBundle("hero", previewTex, Optional.of("{\"Version\":3}"), "hero.cmo3", cmo3);
        cmo3[0] = 0;
        assertEquals(0x43, bundle.sourceCmo3Bytes()[0]);
        bundle.sourceCmo3Bytes()[0] = 0;
        assertEquals(0x43, bundle.sourceCmo3Bytes()[0]);
        assertThrows(
                UnsupportedOperationException.class,
                () -> bundle.previewTextures().clear());
        var equalBundle = new CubismMocExport.NizimaBundle(
                "hero",
                List.of(new CubismExportTexture(2, 2, new int[] {1, 2, 3, 4})),
                Optional.of("{\"Version\":3}"),
                "hero.cmo3",
                new byte[] {0x43, 0x4D, 0x4F, 0x33, 1, 2, 3});
        assertEquals(equalBundle, bundle);
        assertEquals(equalBundle.hashCode(), bundle.hashCode());
        assertTrue(bundle.toString().contains("hero.cmo3"));

        for (String badFile : List.of("", "   ", "sub/hero.cmo3", "sub\\hero.cmo3", "hero.txt", ".cmo3", "..")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new CubismMocExport.NizimaBundle(
                            "hero", previewTex, Optional.empty(), badFile, new byte[] {1}),
                    "must reject sourceCmo3FileName: " + badFile);
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport.NizimaBundle("hero", previewTex, Optional.empty(), "hero.cmo3", new byte[0]));

        // Reject nizimaBundle when exportType != NIZIMA.
        var mainTex = List.of(new CubismExportTexture(4, 4, new int[16]));
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        mainTex,
                        SETTINGS.withExportType(CubismMocExportType.SDK),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(bundle)));

        // Accept valid NIZIMA export with nizimaBundle (includeModelJson=true matches previewModelJson).
        var nizimaWithModelJson =
                nizimaSettings.toBuilder().includeModelJson(true).build();
        var nizimaExport = new CubismMocExport(
                moc(),
                mainTex,
                nizimaWithModelJson,
                Optional.empty(),
                Optional.of("{\"Version\":3}"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(bundle));
        assertEquals(Optional.of(bundle), nizimaExport.nizimaBundle());

        // Enforce unified main + preview pixel budget (16 * 1024 * 2048 = 33_554_432 = MAX_TOTAL_PIXELS; +1 overflows).
        var page = new CubismExportTexture(1024, 2048, new int[1024 * 2048]);
        var onePixelBundle = new CubismMocExport.NizimaBundle(
                "hero",
                List.of(new CubismExportTexture(1, 1, new int[] {1})),
                Optional.empty(),
                "hero.cmo3",
                new byte[] {1});
        assertThrows(
                IllegalArgumentException.class,
                () -> new CubismMocExport(
                        moc(),
                        java.util.Collections.nCopies(16, page),
                        nizimaSettings,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(onePixelBundle)));
    }

    @Test
    void encodesReadOnlyPngWithBitExactPixelsAndSafeSpiFallbackWithoutRuntime() throws Exception {
        int[][] sizes = {{1, 1}, {7, 13}, {65, 33}};
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int idx = y * w + x;
                    int alpha =
                            switch (idx % 4) {
                                case 0 -> 0xFF;
                                case 1 -> 0x00;
                                case 2 -> 0x80;
                                default -> (x * 19 + y * 31) & 0xFF;
                            };
                    int r = (x * 37 + y * 13) & 0xFF;
                    int g = (x * 17 + y * 53) & 0xFF;
                    int b = (x * 61 + y * 29) & 0xFF;
                    pixels[idx] = (alpha << 24) | (r << 16) | (g << 8) | b;
                }
            }
            CubismExportTexture texture = new CubismExportTexture(w, h, pixels);
            byte[] encoded = texture.encodePng();
            BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));
            assertNotNull(decoded);
            assertEquals(w, decoded.getWidth());
            assertEquals(h, decoded.getHeight());
            int[] actual = decoded.getRGB(0, 0, w, h, null, 0, w);
            assertArrayEquals(pixels, actual);

            ByteArrayOutputStream streamed = new ByteArrayOutputStream();
            texture.writePng(streamed, false);
            BufferedImage decodedStream = ImageIO.read(new ByteArrayInputStream(streamed.toByteArray()));
            assertArrayEquals(pixels, decodedStream.getRGB(0, 0, w, h, null, 0, w));
        }

        // Verify SPI dispatch receives backing pixels directly and respects allowParallelStrips.
        CubismExportTexture tex =
                new CubismExportTexture(2, 2, new int[] {0xFF112233, 0x00445566, 0x80778899, 0xFFAABBCC});
        AtomicReference<Boolean> observedParallel = new AtomicReference<>();
        byte[] sentinel = {1, 2, 3, 4};
        CubismExportTexture.PngEncoder customProvider = new CubismExportTexture.PngEncoder() {
            @Override
            public byte[] encodeArgbToBytes(int[] argb, int width, int height, boolean allowParallelStrips) {
                observedParallel.set(allowParallelStrips);
                assertEquals(2, width);
                assertEquals(2, height);
                assertEquals(0xFF112233, argb[0]);
                return sentinel;
            }

            @Override
            public void encodeArgbToStream(
                    int[] argb, int width, int height, boolean allowParallelStrips, OutputStream output)
                    throws IOException {
                observedParallel.set(allowParallelStrips);
                output.write(sentinel);
            }
        };
        assertSame(sentinel, tex.encodePng(false, customProvider));
        assertEquals(Boolean.FALSE, observedParallel.get());

        ByteArrayOutputStream customOut = new ByteArrayOutputStream();
        tex.writePng(customOut, true, customProvider);
        assertEquals(Boolean.TRUE, observedParallel.get());
        assertArrayEquals(sentinel, customOut.toByteArray());

        // Non-fatal provider failure falls back to built-in JDK PNG encoder.
        CubismExportTexture.PngEncoder failingProvider = new CubismExportTexture.PngEncoder() {
            @Override
            public byte[] encodeArgbToBytes(int[] argb, int width, int height, boolean allowParallelStrips) {
                throw new IllegalStateException("synthetic provider failure");
            }

            @Override
            public void encodeArgbToStream(
                    int[] argb, int width, int height, boolean allowParallelStrips, OutputStream output) {
                throw new IllegalStateException("synthetic provider failure");
            }
        };
        byte[] fallbackBytes = tex.encodePng(true, failingProvider);
        assertArrayEquals(
                tex.argb(),
                ImageIO.read(new ByteArrayInputStream(fallbackBytes)).getRGB(0, 0, 2, 2, null, 0, 2));
        ByteArrayOutputStream fallbackStream = new ByteArrayOutputStream();
        tex.writePng(fallbackStream, false, failingProvider);
        assertArrayEquals(
                tex.argb(),
                ImageIO.read(new ByteArrayInputStream(fallbackStream.toByteArray()))
                        .getRGB(0, 0, 2, 2, null, 0, 2));

        // InterruptedIOException propagates without falling back.
        CubismExportTexture.PngEncoder interruptedProvider = new CubismExportTexture.PngEncoder() {
            @Override
            public byte[] encodeArgbToBytes(int[] argb, int width, int height, boolean allowParallelStrips)
                    throws IOException {
                throw new InterruptedIOException("cancelled");
            }

            @Override
            public void encodeArgbToStream(
                    int[] argb, int width, int height, boolean allowParallelStrips, OutputStream output)
                    throws IOException {
                throw new InterruptedIOException("cancelled");
            }
        };
        assertThrows(InterruptedIOException.class, () -> tex.encodePng(false, interruptedProvider));
        assertThrows(
                InterruptedIOException.class,
                () -> tex.writePng(new ByteArrayOutputStream(), false, interruptedProvider));

        // Destination stream IOException (e.g. budget overflow) propagates directly without fallback or closing stream.
        AtomicBoolean streamClosed = new AtomicBoolean(false);
        IOException budgetOverflow = new IOException("budget exceeded");
        OutputStream failingDest = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw budgetOverflow;
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw budgetOverflow;
            }

            @Override
            public void close() {
                streamClosed.set(true);
            }
        };
        IOException thrown = assertThrows(IOException.class, () -> tex.writePng(failingDest, true, customProvider));
        assertSame(budgetOverflow, thrown);
        assertFalse(streamClosed.get());
    }

    private static byte[] moc() {
        byte[] bytes = new byte[64];
        bytes[0] = 'M';
        bytes[1] = 'O';
        bytes[2] = 'C';
        bytes[3] = '3';
        return bytes;
    }
}

package dev.turboism.plugin.mcp.domain.session;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain;
import dev.turboism.plugin.mcp.domain.visual.McpVisualInspectSchemas;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpPixelDiagnosticsTest {

    @Test
    void omittingPixelDiagnosticsRemainsBackwardCompatibleAndValidatesSchema() throws Exception {
        final SceneFixture fixture = new SceneFixture();
        fixture.addQuad(
                "mesh_bg",
                "Background",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1,
                -1,
                1,
                1,
                solidArgb(0xFFFF0000));

        final Map<String, Object> args = Map.of(
                "roi", Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width", 16,
                "height", 16);
        assertInputValidates(args);

        final Map<String, Object> res = fixture.callInspect(args);
        assertEquals(false, res.get("isError"), res.toString());
        final Map<?, ?> payload = (Map<?, ?>) res.get("structuredContent");
        assertEquals(true, payload.get("ok"));
        assertFalse(payload.containsKey("pixelDiagnostics"));
        assertOutputValidates(payload);
    }

    @Test
    void computesExactSourceOverAttributionWithClippingMaskBeforeOverlaysAnd1x1Probe() throws Exception {
        final SceneFixture fixture = new SceneFixture();
        // Model space [-1, 1] x [-1, 1] mapped to 16x16 pixels:
        // model x in [-1, 0] -> pixel x in [0, 8), model x in [0, 1] -> pixel x in [8, 16)
        fixture.addQuad(
                "mesh_bg",
                "Background Red",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFFFF0000));
        fixture.addQuad(
                "mesh_mask",
                "Left Green Mask",
                150,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                0.0F,
                1.0F,
                solidArgb(0xFF00FF00));
        fixture.addQuad(
                "mesh_fg",
                "SemiTransparent Blue Clipped",
                200,
                0.5F,
                BlendMode.NORMAL,
                List.of("mesh_mask"),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFF0000FF));

        // Capture pure baseline PNG without overlays for ground-truth pixel comparison.
        final Map<String, Object> pureBaseline = fixture.callInspect(Map.of(
                "roi", Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width", 16,
                "height", 16));
        assertEquals(false, pureBaseline.get("isError"), pureBaseline.toString());
        final BufferedImage baselineImg = decodePng(pureBaseline);

        // Request full 16x16 pixelDiagnostics WITH wireframe + bounds overlays enabled.
        final Map<String, Object> regionArgs = Map.of(
                "roi", Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width", 16,
                "height", 16,
                "overlays", Map.of("wireframe", true, "bounds", true),
                "pixelDiagnostics", Map.of("region", List.of(0, 0, 16, 16), "threshold", 1));
        assertInputValidates(regionArgs);

        final Map<String, Object> regionRes = fixture.callInspect(regionArgs);
        assertEquals(false, regionRes.get("isError"), regionRes.toString());
        final Map<?, ?> payload = (Map<?, ?>) regionRes.get("structuredContent");
        assertOutputValidates(payload);

        final Map<?, ?> diag = (Map<?, ?>) payload.get("pixelDiagnostics");
        assertNotNull(diag);
        assertEquals(List.of(0, 0, 16, 16), diag.get("region"));
        assertEquals(1, diag.get("threshold"));
        assertEquals("source_over", diag.get("attribution"));
        assertFalse(diag.containsKey("rgba"));
        assertFalse(diag.containsKey("withoutMesh"));

        final List<?> layers = (List<?>) diag.get("layers");
        assertEquals(3, layers.size());

        // Reverse draw order: mesh_fg (200), mesh_mask (150), mesh_bg (100)
        final Map<?, ?> fg = (Map<?, ?>) layers.get(0);
        assertEquals("mesh_fg", fg.get("artMeshId"));
        assertEquals(200, fg.get("drawOrder"));
        assertEquals(List.of("mesh_mask"), fg.get("maskIds"));
        assertEquals(false, fg.get("invertedMask"));
        assertEquals(128, fg.get("visiblePixels"));
        assertEquals(List.of(0, 0, 8, 16), fg.get("bounds"));
        final List<?> fgRuns = (List<?>) fg.get("visibleRuns");
        assertEquals(16, fgRuns.size());
        assertEquals(List.of(0, 0, 8), fgRuns.get(0));
        assertEquals(List.of(15, 0, 8), fgRuns.get(15));

        final Map<?, ?> mask = (Map<?, ?>) layers.get(1);
        assertEquals("mesh_mask", mask.get("artMeshId"));
        assertEquals(150, mask.get("drawOrder"));
        assertEquals(128, mask.get("visiblePixels"));
        assertEquals(List.of(0, 0, 8, 16), mask.get("bounds"));

        final Map<?, ?> bg = (Map<?, ?>) layers.get(2);
        assertEquals("mesh_bg", bg.get("artMeshId"));
        assertEquals(100, bg.get("drawOrder"));
        // Left half [0, 8) is 100% occluded by opaque mesh_mask; right half [8, 16) is fully visible.
        assertEquals(128, bg.get("visiblePixels"));
        assertEquals(List.of(8, 0, 16, 16), bg.get("bounds"));
        final List<?> bgRuns = (List<?>) bg.get("visibleRuns");
        assertEquals(16, bgRuns.size());
        assertEquals(List.of(0, 8, 16), bgRuns.get(0));

        // 1x1 probe inside masked overlap at pixel (2, 6) (off the quad's shared diagonal)
        final Map<String, Object> probeArgs = Map.of(
                "roi", Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width", 16,
                "height", 16,
                "overlays", Map.of("wireframe", true, "bounds", true),
                "pixelDiagnostics", Map.of("region", List.of(2, 6, 3, 7)));
        assertInputValidates(probeArgs);
        final Map<String, Object> probeRes = fixture.callInspect(probeArgs);
        assertEquals(false, probeRes.get("isError"), probeRes.toString());
        final Map<?, ?> probePayload = (Map<?, ?>) probeRes.get("structuredContent");
        assertOutputValidates(probePayload);

        final Map<?, ?> probeDiag = (Map<?, ?>) probePayload.get("pixelDiagnostics");
        assertEquals("source_over", probeDiag.get("attribution"));
        assertEquals("mesh_fg", probeDiag.get("frontArtMeshId"));

        // Verify 1x1 rgba matches pre-overlay baseline pixel (not polluted by wireframe/bounds)
        final int basePixel = baselineImg.getRGB(2, 6);
        assertEquals(
                List.of(
                        (basePixel >>> 16) & 0xFF,
                        (basePixel >>> 8) & 0xFF,
                        basePixel & 0xFF,
                        (basePixel >>> 24) & 0xFF),
                probeDiag.get("rgba"));

        final List<?> probeLayers = (List<?>) probeDiag.get("layers");
        assertEquals(3, probeLayers.size());
        final Map<?, ?> pFg = (Map<?, ?>) probeLayers.get(0);
        final Map<?, ?> pMask = (Map<?, ?>) probeLayers.get(1);
        final Map<?, ?> pBg = (Map<?, ?>) probeLayers.get(2);

        final int fgCov = ((Number) pFg.get("coverageAlpha")).intValue();
        assertEquals(128, fgCov);
        assertEquals(128.0, ((Number) pFg.get("contributionAlpha")).doubleValue(), 1e-6);

        final double expectedMaskContrib = 255.0 * (1.0 - fgCov / 255.0);
        assertEquals(255, ((Number) pMask.get("coverageAlpha")).intValue());
        assertEquals(expectedMaskContrib, ((Number) pMask.get("contributionAlpha")).doubleValue(), 1e-6);

        assertEquals(255, ((Number) pBg.get("coverageAlpha")).intValue());
        assertEquals(0.0, ((Number) pBg.get("contributionAlpha")).doubleValue(), 1e-6);
        assertEquals(0, pBg.get("visiblePixels"));
        assertNull(pBg.get("bounds"));

        // High threshold excludes both semi-transparent foreground and attenuated mid-layer
        final Map<String, Object> highThresholdRes = fixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(2, 6, 3, 7), "threshold", 200)));
        final Map<?, ?> highDiag =
                (Map<?, ?>) ((Map<?, ?>) highThresholdRes.get("structuredContent")).get("pixelDiagnostics");
        assertNull(highDiag.get("frontArtMeshId"));
    }

    @Test
    void withoutArtMeshIdPreservesClippingMaskRoleAndMatchesOfflineDiffExactly() throws Exception {
        final SceneFixture baselineFixture = new SceneFixture();
        baselineFixture.addQuad(
                "mesh_bg",
                "Background Red",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFFFF0000));
        baselineFixture.addQuad(
                "mesh_mask",
                "Mask Source Green",
                150,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                0.0F,
                1.0F,
                solidArgb(0xFF00FF00));
        baselineFixture.addQuad(
                "mesh_fg",
                "Clipped Blue",
                200,
                0.5F,
                BlendMode.NORMAL,
                List.of("mesh_mask"),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFF0000FF));

        // Offline reference render: mesh_mask has opacity 0 (so its color is NOT drawn,
        // while it remains in extraMaskMeshes as the clipping mask source for mesh_fg).
        final SceneFixture offlineFixture = new SceneFixture();
        offlineFixture.addQuad(
                "mesh_bg",
                "Background Red",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFFFF0000));
        offlineFixture.addQuad(
                "mesh_mask",
                "Mask Source Green",
                150,
                0.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                0.0F,
                1.0F,
                solidArgb(0xFF00FF00));
        offlineFixture.addQuad(
                "mesh_fg",
                "Clipped Blue",
                200,
                0.5F,
                BlendMode.NORMAL,
                List.of("mesh_mask"),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFF0000FF));

        final Map<String, Object> args = Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 16, 16), "threshold", 1, "withoutArtMeshId", "mesh_mask"));
        assertInputValidates(args);

        final Map<String, Object> res = baselineFixture.callInspect(args);
        assertEquals(false, res.get("isError"), res.toString());
        final Map<?, ?> payload = (Map<?, ?>) res.get("structuredContent");
        assertOutputValidates(payload);

        final BufferedImage baseImg = decodePng(res);
        final BufferedImage offlineImg = decodePng(offlineFixture.callInspect(Map.of(
                "roi", Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width", 16,
                "height", 16)));

        // Compute ground-truth pixel diff between baseImg and offlineImg
        final DiffStats expected = diffImages(baseImg, offlineImg, 0, 0, 16, 16);
        assertEquals(128, expected.changedPixels);
        assertEquals(List.of(0, 0, 8, 16), expected.bounds);

        // Verify offline image still has clipped blue over red on left half (blue > 100, red > 100, green == 0)
        final int offlineLeftPx = offlineImg.getRGB(2, 6);
        assertTrue((offlineLeftPx & 0xFF) > 100, "mesh_fg must still render inside mesh_mask clipping region");
        assertTrue(((offlineLeftPx >>> 16) & 0xFF) > 100, "mesh_bg red must show beneath semi-transparent mesh_fg");
        assertEquals(0, (offlineLeftPx >>> 8) & 0xFF, "mesh_mask green color must be removed");

        final Map<?, ?> withoutMesh = (Map<?, ?>) ((Map<?, ?>) payload.get("pixelDiagnostics")).get("withoutMesh");
        assertNotNull(withoutMesh);
        assertEquals("mesh_mask", withoutMesh.get("artMeshId"));
        assertEquals(expected.changedPixels, withoutMesh.get("changedPixels"));
        assertEquals(expected.bounds, withoutMesh.get("bounds"));
        assertEquals(expected.maxRgbaDelta, withoutMesh.get("maxRgbaDelta"));
    }

    @Test
    void marksUnsupportedCompositingForAdditiveAndMultiplicativeWhilePreserving1x1AndAblation() throws Exception {
        for (BlendMode nonNormal : List.of(BlendMode.ADDITIVE, BlendMode.MULTIPLICATIVE)) {
            final SceneFixture fixture = new SceneFixture();
            fixture.addQuad(
                    "mesh_base",
                    "Base Mid Gray",
                    100,
                    1.0F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFF808080));
            fixture.addQuad(
                    "mesh_fx",
                    "FX Layer",
                    200,
                    0.5F,
                    nonNormal,
                    List.of("mesh_base"),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFF40C020));

            final SceneFixture offlineNoFx = new SceneFixture();
            offlineNoFx.addQuad(
                    "mesh_base",
                    "Base Mid Gray",
                    100,
                    1.0F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFF808080));

            final Map<String, Object> args = Map.of(
                    "roi",
                    Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                    "width",
                    16,
                    "height",
                    16,
                    "pixelDiagnostics",
                    Map.of("region", List.of(3, 10, 4, 11), "withoutArtMeshId", "mesh_fx"));
            assertInputValidates(args);

            final Map<String, Object> res = fixture.callInspect(args);
            assertEquals(false, res.get("isError"), res.toString());
            final Map<?, ?> payload = (Map<?, ?>) res.get("structuredContent");
            assertOutputValidates(payload);

            final Map<?, ?> diag = (Map<?, ?>) payload.get("pixelDiagnostics");
            assertEquals("unsupported_compositing", diag.get("attribution"));
            assertNull(diag.get("frontArtMeshId"));
            assertNotNull(diag.get("rgba"));

            final List<?> layers = (List<?>) diag.get("layers");
            assertEquals(2, layers.size());
            final Map<?, ?> fxLayer = (Map<?, ?>) layers.get(0);
            assertEquals("mesh_fx", fxLayer.get("artMeshId"));
            assertEquals(nonNormal.name(), fxLayer.get("blendMode"));
            assertEquals(List.of("mesh_base"), fxLayer.get("maskIds"));
            assertEquals(false, fxLayer.get("invertedMask"));
            assertFalse(fxLayer.containsKey("visiblePixels"));
            assertFalse(fxLayer.containsKey("contributionAlpha"));
            assertNotNull(fxLayer.get("isolatedRgba"));
            assertEquals(128, fxLayer.get("coverageAlpha"));

            final BufferedImage baseImg = decodePng(res);
            final BufferedImage noFxImg = decodePng(offlineNoFx.callInspect(Map.of(
                    "roi", Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                    "width", 16,
                    "height", 16)));
            final DiffStats expected = diffImages(baseImg, noFxImg, 3, 10, 4, 11);
            assertEquals(1, expected.changedPixels);

            final Map<?, ?> withoutMesh = (Map<?, ?>) diag.get("withoutMesh");
            assertEquals("mesh_fx", withoutMesh.get("artMeshId"));
            assertEquals(expected.changedPixels, withoutMesh.get("changedPixels"));
            assertEquals(expected.bounds, withoutMesh.get("bounds"));
            assertEquals(expected.maxRgbaDelta, withoutMesh.get("maxRgbaDelta"));
        }
    }

    @Test
    void enforcesMissingMeshInvalidRegionAndResourceLimitBudgets() {
        final SceneFixture fixture = new SceneFixture();
        fixture.addQuad(
                "mesh_0",
                "Mesh 0",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFFFF0000));

        // 1. MISSING_MESH when withoutArtMeshId does not exist
        final Map<String, Object> missingMesh = fixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 16, 16), "withoutArtMeshId", "does_not_exist")));
        assertErrorCode(missingMesh, "MISSING_MESH");

        // 2. INVALID_ARGUMENT when region exceeds rendered bounds
        final Map<String, Object> outOfBounds = fixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 17, 16))));
        assertErrorCode(outOfBounds, "INVALID_ARGUMENT");

        // 3. INVALID_ARGUMENT when region has left >= right
        final Map<String, Object> invertedRegion = fixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(8, 0, 8, 16))));
        assertErrorCode(invertedRegion, "INVALID_ARGUMENT");

        // 4. RESOURCE_LIMIT when > 64 passes (65 intersecting layers)
        final SceneFixture manyLayersFixture = new SceneFixture();
        for (int i = 0; i < 65; i++) {
            manyLayersFixture.addQuad(
                    "mesh_" + i,
                    "Mesh " + i,
                    100 + i,
                    0.5F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFFFF0000));
        }
        final Map<String, Object> tooManyLayers = manyLayersFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 16, 16))));
        assertErrorCode(tooManyLayers, "RESOURCE_LIMIT");

        // 5. RESOURCE_LIMIT when 64 intersecting layers + withoutArtMeshId = 65 passes
        final SceneFixture sixtyFourFixture = new SceneFixture();
        for (int i = 0; i < 64; i++) {
            sixtyFourFixture.addQuad(
                    "mesh_" + i,
                    "Mesh " + i,
                    100 + i,
                    0.5F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFFFF0000));
        }
        final Map<String, Object> passesWithAblation = sixtyFourFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 16, 16), "withoutArtMeshId", "mesh_0")));
        assertErrorCode(passesWithAblation, "RESOURCE_LIMIT");

        // 6. RESOURCE_LIMIT when total visibleRuns exceeds 16_384 (checkerboard texture on 256x256 -> 32_768 runs)
        final SceneFixture checkerFixture = new SceneFixture();
        checkerFixture.addQuad(
                "checker",
                "Checkerboard",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                checkerboardTexture(256, 256));
        final Map<String, Object> tooManyRuns = checkerFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                256,
                "height",
                256,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 256, 256))));
        assertErrorCode(tooManyRuns, "RESOURCE_LIMIT");

        // 7. RESOURCE_LIMIT when global visibleRuns across multiple layers exceeds 16_384
        // Each layer has 160x160 checkerboard = 12_800 runs (< 16_384 individually, 25_600 combined)
        final SceneFixture multiLayerRunsFixture = new SceneFixture();
        final TexturePixels checker160 = checkerboardTexture(160, 160);
        multiLayerRunsFixture.addQuad(
                "checker_bottom",
                "Checker Bottom",
                100,
                0.5F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                checker160);
        multiLayerRunsFixture.addQuad(
                "checker_top",
                "Checker Top",
                200,
                0.5F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                1.0F,
                1.0F,
                checker160);
        final Map<String, Object> multiLayerTooManyRuns = multiLayerRunsFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                160,
                "height",
                160,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 160, 160))));
        assertErrorCode(multiLayerTooManyRuns, "RESOURCE_LIMIT");

        // 8. RESOURCE_LIMIT when serialized pixelDiagnostics response exceeds 240 KiB even with few runs
        final SceneFixture largeResponseFixture = new SceneFixture();
        final String longName = "L".repeat(8_000);
        for (int i = 0; i < 32; i++) {
            largeResponseFixture.addQuad(
                    "mesh_big_" + i,
                    longName,
                    100 + i,
                    0.5F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFFFF0000));
        }
        final Map<String, Object> tooLargeResponse = largeResponseFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 16, 16))));
        assertErrorCode(tooLargeResponse, "RESOURCE_LIMIT");

        // 9. RESOURCE_LIMIT when synchronous pass-pixel budget (4_000_000) is exceeded
        // 16 layers * 512 * 512 = 4_194_304 > 4_000_000
        final SceneFixture manyPixelsFixture = new SceneFixture();
        for (int i = 0; i < 16; i++) {
            manyPixelsFixture.addQuad(
                    "mesh_px_" + i,
                    "Mesh " + i,
                    100 + i,
                    0.5F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFFFF0000));
        }
        final Map<String, Object> tooManyPixels = manyPixelsFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                512,
                "height",
                512,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 512, 512))));
        assertErrorCode(tooManyPixels, "RESOURCE_LIMIT");

        // 10. RESOURCE_LIMIT when ablation rasterization pushes total pass pixels over 4_000_000
        // (8 attribution + 8 ablation) * 512 * 512 = 4_194_304 > 4_000_000
        final SceneFixture ablationPixelsFixture = new SceneFixture();
        for (int i = 0; i < 8; i++) {
            ablationPixelsFixture.addQuad(
                    "mesh_ab_" + i,
                    "Mesh " + i,
                    100 + i,
                    0.5F,
                    BlendMode.NORMAL,
                    List.of(),
                    false,
                    -1.0F,
                    -1.0F,
                    1.0F,
                    1.0F,
                    solidArgb(0xFFFF0000));
        }
        final Map<String, Object> tooManyAblationPixels = ablationPixelsFixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                512,
                "height",
                512,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 512, 512), "withoutArtMeshId", "mesh_ab_0")));
        assertErrorCode(tooManyAblationPixels, "RESOURCE_LIMIT");
    }

    @Test
    void scopesNormalBlendCheckToIntersectingLayersOnly() {
        final SceneFixture fixture = new SceneFixture();
        // Left half: NORMAL quad covering model x in [-1.0, 0.0] -> pixel x in [0, 8)
        fixture.addQuad(
                "mesh_left_normal",
                "Left Normal",
                100,
                1.0F,
                BlendMode.NORMAL,
                List.of(),
                false,
                -1.0F,
                -1.0F,
                0.0F,
                1.0F,
                solidArgb(0xFFFF0000));
        // Right side: ADDITIVE quad covering model x in [0.25, 1.0] -> pixel x in [10, 16)
        fixture.addQuad(
                "mesh_right_additive",
                "Right Additive",
                200,
                0.5F,
                BlendMode.ADDITIVE,
                List.of(),
                false,
                0.25F,
                -1.0F,
                1.0F,
                1.0F,
                solidArgb(0xFF00FF00));

        // Inspecting the left region (unaffected by the ADDITIVE layer) must use source_over
        final Map<String, Object> leftRes = fixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(0, 0, 8, 16))));
        assertEquals(false, leftRes.get("isError"), leftRes.toString());
        final Map<?, ?> leftPayload = (Map<?, ?>) leftRes.get("structuredContent");
        assertOutputValidates(leftPayload);
        final Map<?, ?> leftDiag = (Map<?, ?>) leftPayload.get("pixelDiagnostics");
        assertEquals("source_over", leftDiag.get("attribution"));
        final List<?> leftLayers = (List<?>) leftDiag.get("layers");
        assertEquals(1, leftLayers.size());
        final Map<?, ?> leftLayer = (Map<?, ?>) leftLayers.get(0);
        assertEquals("mesh_left_normal", leftLayer.get("artMeshId"));
        assertEquals(128, leftLayer.get("visiblePixels"));
        assertEquals(List.of(0, 0, 8, 16), leftLayer.get("bounds"));

        // Inspecting the right region (containing the ADDITIVE layer) must report unsupported_compositing
        final Map<String, Object> rightRes = fixture.callInspect(Map.of(
                "roi",
                Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                "width",
                16,
                "height",
                16,
                "pixelDiagnostics",
                Map.of("region", List.of(10, 0, 16, 16))));
        assertEquals(false, rightRes.get("isError"), rightRes.toString());
        final Map<?, ?> rightPayload = (Map<?, ?>) rightRes.get("structuredContent");
        assertOutputValidates(rightPayload);
        final Map<?, ?> rightDiag = (Map<?, ?>) rightPayload.get("pixelDiagnostics");
        assertEquals("unsupported_compositing", rightDiag.get("attribution"));
    }

    private static void assertErrorCode(final Map<String, Object> result, final String expectedCode) {
        assertEquals(true, result.get("isError"), result.toString());
        final Map<?, ?> payload = (Map<?, ?>) result.get("structuredContent");
        assertEquals(false, payload.get("ok"));
        final Map<?, ?> err = (Map<?, ?>) payload.get("error");
        assertEquals(expectedCode, err.get("code"), result.toString());
        assertOutputValidates(payload);
    }

    @SuppressWarnings("unchecked")
    private static void assertInputValidates(final Map<String, Object> args) {
        final Map<String, Object> def = McpVisualInspectSchemas.inspectDefinition();
        final Map<String, Object> inputSchema = (Map<String, Object>) def.get("inputSchema");
        assertTrue(McpJsonSchema.validates(args, inputSchema), "Input failed schema validation: " + args);
    }

    @SuppressWarnings("unchecked")
    private static void assertOutputValidates(final Map<?, ?> payload) {
        final Map<String, Object> def = McpVisualInspectSchemas.inspectDefinition();
        final Map<String, Object> outputSchema = (Map<String, Object>) def.get("outputSchema");
        assertTrue(McpJsonSchema.validates(payload, outputSchema), "Output failed schema validation: " + payload);
    }

    private static BufferedImage decodePng(final Map<String, Object> result) throws Exception {
        final List<?> content = (List<?>) result.get("content");
        for (Object item : content) {
            final Map<?, ?> entry = (Map<?, ?>) item;
            if ("image".equals(entry.get("type"))) {
                final byte[] bytes = Base64.getDecoder().decode((String) entry.get("data"));
                return ImageIO.read(new ByteArrayInputStream(bytes));
            }
        }
        throw new AssertionError("No image block in result: " + result);
    }

    private record DiffStats(int changedPixels, List<Integer> bounds, List<Integer> maxRgbaDelta) {}

    private static DiffStats diffImages(
            final BufferedImage a,
            final BufferedImage b,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        int changed = 0;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxDr = 0;
        int maxDg = 0;
        int maxDb = 0;
        int maxDa = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                final int pa = a.getRGB(x, y);
                final int pb = b.getRGB(x, y);
                if (pa != pb) {
                    changed++;
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                    maxDr = Math.max(maxDr, Math.abs(((pa >>> 16) & 0xFF) - ((pb >>> 16) & 0xFF)));
                    maxDg = Math.max(maxDg, Math.abs(((pa >>> 8) & 0xFF) - ((pb >>> 8) & 0xFF)));
                    maxDb = Math.max(maxDb, Math.abs((pa & 0xFF) - (pb & 0xFF)));
                    maxDa = Math.max(maxDa, Math.abs(((pa >>> 24) & 0xFF) - ((pb >>> 24) & 0xFF)));
                }
            }
        }
        final List<Integer> bounds = changed > 0 ? List.of(minX, minY, maxX + 1, maxY + 1) : null;
        return new DiffStats(changed, bounds, List.of(maxDr, maxDg, maxDb, maxDa));
    }

    private static TexturePixels solidArgb(final int argb) {
        final int[] pixels = new int[4 * 4];
        Arrays.fill(pixels, argb);
        return new TexturePixels(4, 4, pixels);
    }

    private static TexturePixels checkerboardTexture(final int w, final int h) {
        final int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = ((x + y) & 1) == 0 ? 0xFFFF0000 : 0x00000000;
            }
        }
        return new TexturePixels(w, h, pixels);
    }

    private static final class SceneFixture {
        private final Map<String, Drawable> drawables = new LinkedHashMap<>();
        private final McpToolCatalog tools;

        SceneFixture() {
            final ModelTextures textures = proxy(ModelTextures.class, (m, a) -> switch (m) {
                case "textureAtlases" -> List.of();
                case "textureInput" -> Optional.empty();
                case "textureInputs" -> {
                    final Map<ArtMeshId, Optional<ArtMeshTextureInput>> result = new LinkedHashMap<>();
                    for (final Object target : (Collection<?>) a[0]) {
                        result.putIfAbsent((ArtMeshId) target, Optional.empty());
                    }
                    yield result;
                }
                default -> throw new AssertionError("Unexpected ModelTextures call: " + m);
            });
            final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
                case "id" -> new ModelId("model");
                case "parameters" -> proxy(Parameters.class, (pm, pa) -> List.of());
                case "textures" -> textures;
                case "parts" -> proxy(Parts.class, (pm, pa) -> List.of());
                case "drawables" ->
                    proxy(Drawables.class, (dm, da) -> switch (dm) {
                        case "all" -> List.copyOf(drawables.values());
                        case "find" -> {
                            final Drawable found = drawables.get(((ArtMeshId) da[0]).value());
                            if (found == null) throw new NoSuchElementException("missing mesh");
                            yield found;
                        }
                        default -> throw new AssertionError(dm);
                    });
                case "deformers" -> proxy(Deformers.class, (dm, da) -> List.of());
                case "aliases" -> proxy(Aliases.class, (am, aa) -> List.of());
                case "artPaths" -> proxy(ArtPaths.class, (am, aa) -> List.of());
                default -> throw new AssertionError("Unexpected CubismModel call: " + m);
            });

            final ModelSnapshot modelSnap =
                    new ModelSnapshot("model", "Model", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot docSnap =
                    new DocumentSnapshot("doc", "Model", "Model.cmo3", Optional.empty(), Optional.of(modelSnap));
            final HistorySnapshot historySnap =
                    new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false);
            final CubismFacade cubism = proxy(CubismFacade.class, (m, a) -> switch (m) {
                case "activeModelDocument" -> Optional.of(docSnap);
                case "activeModel" -> Optional.of(modelSnap);
                case "model" -> proxy(dev.turboism.sdk.cubism.model.CubismModelAccess.class, (mm, ma) -> model);
                case "history" -> proxy(dev.turboism.sdk.cubism.history.CubismHistory.class, (hm, ha) -> historySnap);
                default -> throw new AssertionError("Unexpected CubismFacade call: " + m);
            });
            final McpExecutionBridge execution =
                    new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
            final McpRenderDomain renderDomain = new McpRenderDomain(cubism, execution);
            this.tools = new McpVisualInspectDomain(cubism, execution, renderDomain).tools();
        }

        void addQuad(
                final String id,
                final String name,
                final int drawOrder,
                final float opacity,
                final BlendMode blendMode,
                final List<String> maskIds,
                final boolean invertedMask,
                final float minX,
                final float minY,
                final float maxX,
                final float maxY,
                final TexturePixels pixels) {
            final float[] pos = new float[] {minX, minY, maxX, minY, maxX, maxY, minX, maxY};
            final float[] uvs = new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
            final int[] indices = new int[] {0, 1, 2, 0, 2, 3};
            final List<Point2> pts = List.of(
                    new Point2(minX, minY), new Point2(maxX, minY), new Point2(maxX, maxY), new Point2(minX, maxY));
            final List<Point2> uvPts = List.of(
                    new Point2(0.0F, 0.0F), new Point2(1.0F, 0.0F), new Point2(1.0F, 1.0F), new Point2(0.0F, 1.0F));
            final ArtMeshGeometry geom = new ArtMeshGeometry(pts, uvPts, List.of(0, 1, 2, 0, 2, 3));
            final ArtMeshAuthoringSnapshot authoring = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "guid-" + id, geom, List.of(), List.of(), List.of(), List.of());
            final ArtMeshEvaluationSnapshot.ParameterState emptyParams =
                    new ArtMeshEvaluationSnapshot.ParameterState(0, List.of());
            final ArtMeshEvaluationSnapshot evaluation = new ArtMeshEvaluationSnapshot(
                    new ArtMeshId(id),
                    "guid-" + id,
                    Optional.of(new ArtMeshEvaluationSnapshot.Form(pts, drawOrder, "CANVAS", true)),
                    emptyParams,
                    emptyParams,
                    0L);
            final List<ArtMeshId> maskArtMeshIds =
                    maskIds.stream().map(ArtMeshId::new).toList();
            drawables.put(id, proxy(Drawable.class, (m, a) -> switch (m) {
                case "id" -> new ArtMeshId(id);
                case "name" -> name;
                case "guid" -> "guid-" + id;
                case "parentDeformerId" -> Optional.<DeformerId>empty();
                case "parentPartId" -> Optional.<PartId>empty();
                case "drawOrder" -> drawOrder;
                case "getOpacity" -> opacity;
                case "visible", "visibleInHierarchy" -> true;
                case "blendMode" -> blendMode;
                case "multiplyColor" -> new Color(1, 1, 1, 1);
                case "screenColor" -> new Color(0, 0, 0, 1);
                case "maskIds" -> maskArtMeshIds;
                case "invertedMask" -> invertedMask;
                case "textureIndex" -> 0;
                case "texturePixels" -> Optional.of(pixels);
                case "vertexPositions" -> floatSeq(pos);
                case "vertexUvs" -> floatSeq(uvs);
                case "indices" -> intSeq(indices);
                case "geometry" -> geom;
                case "authoringSnapshot" -> authoring;
                case "evaluationSnapshot" -> evaluation;
                default -> throw new AssertionError("Unexpected Drawable call: " + m);
            }));
        }

        Map<String, Object> callInspect(final Map<String, Object> args) {
            return tools.call(McpVisualInspectDomain.INSPECT, args);
        }

        private static FloatSequence floatSeq(final float[] values) {
            return new FloatSequence() {
                @Override
                public int size() {
                    return values.length;
                }

                @Override
                public float get(final int index) {
                    return values[index];
                }
            };
        }

        private static IntSequence intSeq(final int[] values) {
            return new IntSequence() {
                @Override
                public int size() {
                    return values.length;
                }

                @Override
                public int get(final int index) {
                    return values[index];
                }
            };
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> fn) {
            return (T) Proxy.newProxyInstance(
                    type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
        }
    }
}

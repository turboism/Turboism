package dev.turboism.plugin.mcp.domain.visual;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpVisualInspectDomainTest {

    @Test
    void rendersArtMeshTextureWithMaskAndDeformedMode() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> texResult = fixture.tools.call(
                McpVisualInspectDomain.ART_MESH,
                Map.of("artMeshId", "mesh_upper", "mode", "texture", "maxDimension", 64, "padding", 4));
        assertEquals(false, texResult.get("isError"), texResult.toString());
        final Map<?, ?> payload = (Map<?, ?>) texResult.get("structuredContent");
        assertEquals(true, payload.get("ok"));
        assertEquals("mesh_upper", payload.get("artMeshId"));
        assertEquals("Upper Arm", payload.get("name"));
        assertEquals("TEXTURE_ATLAS_REGION", payload.get("textureSourceKind"));
        assertEquals("atlas-0", payload.get("textureAtlasId"));

        final BufferedImage texImage = decodePng(texResult);
        assertEquals(payload.get("width"), texImage.getWidth());
        assertEquals(payload.get("height"), texImage.getHeight());
        // Center pixel of mesh_upper's red quadrant must be opaque red.
        final int centerArgb = texImage.getRGB(texImage.getWidth() / 2, texImage.getHeight() / 2);
        assertTrue(((centerArgb >>> 24) & 0xFF) > 200, "masked mesh interior must be opaque");
        assertTrue(((centerArgb >>> 16) & 0xFF) > 200, "mesh_upper samples red quadrant");
        assertTrue((centerArgb & 0xFF) < 40, "mesh_upper must not sample blue quadrant");

        final Map<String, Object> deformedResult = fixture.tools.call(
                McpVisualInspectDomain.ART_MESH,
                Map.of("artMeshId", "mesh_upper", "mode", "deformed", "maxDimension", 64, "padding", 4));
        assertEquals(false, deformedResult.get("isError"), deformedResult.toString());
        final Map<?, ?> deformedPayload = (Map<?, ?>) deformedResult.get("structuredContent");
        assertEquals("deformed", deformedPayload.get("mode"));
        assertNotNull(deformedPayload.get("modelToPixelTransform"));
        assertNotNull(decodePng(deformedResult));
    }

    @Test
    void rendersTextureAtlasAndRejectsWhenModelHasNoAtlas() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> result = fixture.tools.call(
                McpVisualInspectDomain.TEXTURE_ATLAS,
                Map.of("atlasId", "atlas-0", "maxDimension", 16, "showMeshBounds", true));
        assertEquals(false, result.get("isError"), result.toString());
        final Map<?, ?> payload = (Map<?, ?>) result.get("structuredContent");
        assertEquals("atlas-0", payload.get("atlasId"));
        assertEquals(3, payload.get("meshCount"));
        final BufferedImage atlasImage = decodePng(result);
        assertEquals(16, atlasImage.getWidth());
        assertEquals(16, atlasImage.getHeight());

        fixture.atlases = List.of();
        final Map<String, Object> empty = fixture.tools.call(McpVisualInspectDomain.TEXTURE_ATLAS, Map.of());
        assertEquals(true, empty.get("isError"));
        assertEquals(
                "NO_TEXTURE_ATLAS",
                ((Map<?, ?>) ((Map<?, ?>) empty.get("structuredContent")).get("error")).get("code"));
    }

    @Test
    void rendersDeformerSubtreeInCurrentKeyframeDrawOrderAndHonorsVisibility() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> result = fixture.tools.call(
                McpVisualInspectDomain.DEFORMER,
                Map.of("deformerId", "arm_root", "maxDimension", 128, "padding", 8, "showBounds", true));
        assertEquals(false, result.get("isError"), result.toString());
        final Map<?, ?> payload = (Map<?, ?>) result.get("structuredContent");
        assertEquals("arm_root", payload.get("deformerId"));
        assertEquals("warp_deformer", payload.get("deformerKind"));
        assertEquals(List.of("hand_rot"), payload.get("childDeformerIds"));
        assertEquals(3, payload.get("matchedMeshCount"));
        assertEquals(2, payload.get("renderedMeshCount"));
        assertEquals(1, payload.get("skippedHiddenCount"));
        assertNotNull(payload.get("modelToPixelTransform"));

        final List<?> meshes = (List<?>) payload.get("meshes");
        assertEquals(2, meshes.size());
        assertEquals("mesh_upper", ((Map<?, ?>) meshes.get(0)).get("id"));
        assertEquals("mesh_hand", ((Map<?, ?>) meshes.get(1)).get("id"));
        assertEquals(1, ((Map<?, ?>) meshes.get(0)).get("overlayIndex"));
        assertEquals(2, ((Map<?, ?>) meshes.get(1)).get("overlayIndex"));

        final BufferedImage composite = decodePng(result);
        // Overlap center (model 0,0) has mesh_hand (drawOrder=200, blue) over mesh_upper (drawOrder=100, red).
        final int overlapArgb = composite.getRGB(composite.getWidth() / 2, composite.getHeight() / 2);
        assertTrue((overlapArgb & 0xFF) > 180, "higher drawOrder blue mesh must win in overlap");
        assertTrue(((overlapArgb >>> 16) & 0xFF) < 60, "lower drawOrder red mesh must be occluded in overlap");

        final Map<String, Object> withHidden = fixture.tools.call(
                McpVisualInspectDomain.DEFORMER,
                Map.of("deformerId", "arm_root", "includeHidden", true, "includeChildDeformers", false));
        assertEquals(false, withHidden.get("isError"), withHidden.toString());
        final Map<?, ?> hiddenPayload = (Map<?, ?>) withHidden.get("structuredContent");
        assertEquals(List.of(), hiddenPayload.get("childDeformerIds"));
        assertEquals(2, hiddenPayload.get("renderedMeshCount"));
    }

    @Test
    void inspectFramesExplicitRoiWithExactReversibleTransformAndPicksPixelRoundTrip() throws Exception {
        final Fixture fixture = new Fixture();
        final Map<String, Object> inspectRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "roi",
                        Map.of("minX", -0.6, "minY", -0.6, "maxX", 0.6, "maxY", 0.6),
                        "paddingModel",
                        0.1,
                        "width",
                        200,
                        "height",
                        160));
        assertEquals(false, inspectRes.get("isError"), inspectRes.toString());
        final Map<?, ?> payload = (Map<?, ?>) inspectRes.get("structuredContent");
        assertEquals(true, payload.get("ok"));
        assertEquals("roi", payload.get("framingMode"));
        assertEquals(200, payload.get("width"));
        assertEquals(160, payload.get("height"));
        assertEquals(2, payload.get("renderedMeshCount"));
        assertEquals(1, payload.get("skippedHiddenCount"));

        final BufferedImage img = decodePng(inspectRes);
        assertEquals(200, img.getWidth());
        assertEquals(160, img.getHeight());

        @SuppressWarnings("unchecked")
        final Map<String, Object> transform = (Map<String, Object>) payload.get("modelToPixelTransform");
        assertNotNull(transform);
        assertNotNull(transform.get("visibleRoi"));
        assertNotNull(transform.get("formula"));
        assertNotNull(transform.get("inverseFormula"));
        final double scale = ((Number) transform.get("scale")).doubleValue();
        final double offsetX = ((Number) transform.get("offsetX")).doubleValue();
        final double offsetY = ((Number) transform.get("offsetY")).doubleValue();
        final double minModelX = ((Number) transform.get("minModelX")).doubleValue();
        final double minModelY = ((Number) transform.get("minModelY")).doubleValue();

        // Exact sub-pixel round-trip check for model (0.0, 0.0) and (0.25, -0.25)
        final double px0 = offsetX + (0.0 - minModelX) * scale;
        final double py0 = offsetY + (0.0 - minModelY) * scale;
        assertEquals(0.0, minModelX + (px0 - offsetX) / scale, 1e-9);
        assertEquals(0.0, minModelY + (py0 - offsetY) / scale, 1e-9);

        final double px1 = offsetX + (0.25 - minModelX) * scale;
        final double py1 = offsetY + (-0.25 - minModelY) * scale;
        assertEquals(0.25, minModelX + (px1 - offsetX) / scale, 1e-9);
        assertEquals(-0.25, minModelY + (py1 - offsetY) / scale, 1e-9);

        // Pass pixel coordinates + modelToPixelTransform straight into turboism.render.pick
        final Map<String, Object> pickRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "pixel",
                        "modelToPixelTransform",
                        transform,
                        "points",
                        List.of(
                                Map.of("x", px0, "y", py0),
                                Map.of("x", offsetX + (0.75 - minModelX) * scale, "y", py0))));
        assertEquals(false, pickRes.get("isError"), pickRes.toString());
        final Map<?, ?> pickPayload = (Map<?, ?>) pickRes.get("structuredContent");
        assertEquals(true, pickPayload.get("ok"));
        assertEquals("pixel", pickPayload.get("coordinateSpace"));

        final List<?> results = (List<?>) pickPayload.get("results");
        assertEquals(2, results.size());

        // Point 0 at model (0,0): hits mesh_hand (drawOrder 200) first, then mesh_upper (drawOrder 100)
        final Map<?, ?> point0 = (Map<?, ?>) results.get(0);
        final List<?> hits0 = (List<?>) point0.get("hits");
        assertEquals(2, hits0.size());
        final Map<?, ?> topHit = (Map<?, ?>) hits0.get(0);
        assertEquals("mesh_hand", topHit.get("artMeshId"));
        assertEquals(200, topHit.get("drawOrder"));
        assertEquals(0.0, ((Number) topHit.get("distancePx")).doubleValue(), 1e-6);
        assertEquals(1.0, ((Number) topHit.get("sampledAlpha")).doubleValue(), 1e-3);
        assertEquals(1.0, ((Number) topHit.get("effectiveAlpha")).doubleValue(), 1e-3);
        final List<?> bary = (List<?>) topHit.get("barycentric");
        assertEquals(3, bary.size());
        final double barySum = ((Number) bary.get(0)).doubleValue()
                + ((Number) bary.get(1)).doubleValue()
                + ((Number) bary.get(2)).doubleValue();
        assertEquals(1.0, barySum, 1e-5);
        final List<?> deformerChain = (List<?>) topHit.get("deformerChain");
        assertEquals(2, deformerChain.size());
        assertEquals("hand_rot", ((Map<?, ?>) deformerChain.get(0)).get("id"));
        assertEquals("rotation_deformer", ((Map<?, ?>) deformerChain.get(0)).get("kind"));
        assertEquals("arm_root", ((Map<?, ?>) deformerChain.get(1)).get("id"));
        assertEquals("warp_deformer", ((Map<?, ?>) deformerChain.get(1)).get("kind"));
        final List<?> partChain = (List<?>) topHit.get("partChain");
        assertEquals(2, partChain.size());
        assertEquals("part_arm", ((Map<?, ?>) partChain.get(0)).get("id"));
        assertEquals("part_body", ((Map<?, ?>) partChain.get(1)).get("id"));

        final Map<?, ?> secondHit = (Map<?, ?>) hits0.get(1);
        assertEquals("mesh_upper", secondHit.get("artMeshId"));
        assertEquals(100, secondHit.get("drawOrder"));

        // Point 1 at model (0.75, 0): only hits mesh_upper
        final List<?> hits1 = (List<?>) ((Map<?, ?>) results.get(1)).get("hits");
        assertEquals(1, hits1.size());
        assertEquals("mesh_upper", ((Map<?, ?>) hits1.get(0)).get("artMeshId"));
    }

    @Test
    void inspectTargetFramingByArtMeshDeformerAndPartWithIsolateDimAndDeformers() throws Exception {
        final Fixture fixture = new Fixture();

        // 1. Target artMeshIds with dimBackground + bounds
        final Map<String, Object> fullRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "roi",
                        Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                        "width",
                        128,
                        "height",
                        128));
        final Map<String, Object> dimRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "roi",
                        Map.of("minX", -1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0),
                        "width",
                        128,
                        "height",
                        128,
                        "artMeshIds",
                        List.of("mesh_hand"),
                        "overlays",
                        Map.of("dimBackground", true, "backgroundDimOpacity", 0.2, "bounds", true)));
        assertEquals(false, dimRes.get("isError"), dimRes.toString());
        final Map<?, ?> dimPayload = (Map<?, ?>) dimRes.get("structuredContent");
        assertEquals("roi", dimPayload.get("framingMode"));
        assertEquals(List.of("mesh_hand"), dimPayload.get("targetArtMeshIds"));
        final BufferedImage fullImg = decodePng(fullRes);
        final BufferedImage dimImg = decodePng(dimRes);
        // Sample background-only pixel at (x=110, y=64 -> model x~0.72, y~0 -> mesh_upper only)
        final int fullAlpha = (fullImg.getRGB(110, 64) >>> 24) & 0xFF;
        final int dimAlpha = (dimImg.getRGB(110, 64) >>> 24) & 0xFF;
        assertTrue(fullAlpha > 200, "full render background should be opaque");
        assertTrue(dimAlpha > 0 && dimAlpha < 100, "dimBackground should dim non-target mesh alpha, got " + dimAlpha);
        // Target pixel at center (64, 64) remains opaque blue
        final int targetArgb = dimImg.getRGB(64, 64);
        assertTrue(((targetArgb >>> 24) & 0xFF) > 200);
        assertTrue((targetArgb & 0xFF) > 180);

        // 2. Target partIds with isolate=true and targetOnly=true
        final Map<String, Object> partRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "partIds",
                        List.of("part_arm"),
                        "maxDimension",
                        128,
                        "overlays",
                        Map.of("isolate", true, "targetOnly", true)));
        assertEquals(false, partRes.get("isError"), partRes.toString());
        final Map<?, ?> partPayload = (Map<?, ?>) partRes.get("structuredContent");
        assertEquals("targets", partPayload.get("framingMode"));
        assertEquals(List.of("part_arm"), partPayload.get("targetPartIds"));
        assertEquals(1, partPayload.get("renderedMeshCount"));
        final List<?> partMeshes = (List<?>) partPayload.get("meshes");
        assertEquals("mesh_hand", ((Map<?, ?>) partMeshes.get(0)).get("id"));

        // 3. Target deformerIds with deformers + wireframe overlays
        final Map<String, Object> defRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "deformerIds",
                        List.of("arm_root"),
                        "maxDimension",
                        160,
                        "overlays",
                        Map.of("deformers", true, "wireframe", true)));
        assertEquals(false, defRes.get("isError"), defRes.toString());
        final Map<?, ?> defPayload = (Map<?, ?>) defRes.get("structuredContent");
        assertEquals("targets", defPayload.get("framingMode"));
        assertEquals(2, defPayload.get("renderedDeformerCount"));
        assertNotNull(decodePng(defRes));

        // 4. Unknown artMeshId -> NOT_FOUND
        final Map<String, Object> missing =
                fixture.tools.call(McpVisualInspectDomain.INSPECT, Map.of("artMeshIds", List.of("no_such_mesh")));
        assertEquals(true, missing.get("isError"));
        assertEquals(
                "NOT_FOUND", ((Map<?, ?>) ((Map<?, ?>) missing.get("structuredContent")).get("error")).get("code"));
    }

    @Test
    void inspectStrainOverlayUsesEvaluatedAndRestPositionsAndReportsInvertedAndStretchedTriangles() throws Exception {
        final Fixture fixture = new Fixture();
        // Replace mesh_upper with a mesh whose evaluated form stretches triangle 0 and inverts triangle 1
        final float[] restPos = {-1, -1, 1, -1, 1, 1, -1, 1};
        // Move vertex 3 across the diagonal (0-2) so triangle (0,2,3) inverts, and stretch vertex 1 outward
        final float[] evalPos = {-1, -1, 2.2F, -1, 1, 1, 1.5F, -0.5F};
        fixture.drawables.put(
                "mesh_upper",
                fixture.drawableWithForms(
                        "mesh_upper",
                        "Upper Arm",
                        "arm_root",
                        "part_body",
                        100,
                        1.0F,
                        true,
                        restPos,
                        evalPos,
                        restPos,
                        new float[] {0.0F, 0.0F, 0.45F, 0.0F, 0.45F, 1.0F, 0.0F, 1.0F},
                        new int[] {0, 1, 2, 0, 2, 3}));

        final Map<String, Object> strainRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "artMeshIds",
                        List.of("mesh_upper"),
                        "maxDimension",
                        160,
                        "overlays",
                        Map.of("strain", true, "wireframe", true, "isolate", true)));
        assertEquals(false, strainRes.get("isError"), strainRes.toString());
        final Map<?, ?> payload = (Map<?, ?>) strainRes.get("structuredContent");
        final Map<?, ?> strainSummary = (Map<?, ?>) payload.get("strainSummary");
        assertNotNull(strainSummary);
        assertEquals(2, strainSummary.get("evaluatedTriangleCount"));
        assertEquals(1, strainSummary.get("invertedTriangleCount"));
        assertTrue(((Number) strainSummary.get("maxStrain")).doubleValue() > 0.2);
        assertTrue(((Number) strainSummary.get("meanStrain")).doubleValue() > 0.1);
        assertNotNull(decodePng(strainRes));
    }

    @Test
    void pickHandlesTransparentPixelsRadiusSearchHiddenMeshesAndModelSpace() {
        final Fixture fixture = new Fixture();

        // 1. Transparent corner of mesh_upper: UV (0.05, 0.05) -> atlas pixel (1, 1) which is alpha=0.
        // Model (-0.95, -0.95) maps to UV ~(0.01125, 0.025) on mesh_upper.
        final Map<String, Object> opaqueOnly = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "includeTransparent",
                        false,
                        "points",
                        List.of(Map.of("x", -0.95, "y", -0.95))));
        assertEquals(false, opaqueOnly.get("isError"), opaqueOnly.toString());
        final List<?> opaqueHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) opaqueOnly.get("structuredContent")).get("results")).get(0))
                .get("hits");
        assertEquals(0, opaqueHits.size(), "transparent pixel should be skipped when includeTransparent=false");

        final Map<String, Object> withTransparent = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "includeTransparent",
                        true,
                        "points",
                        List.of(Map.of("x", -0.95, "y", -0.95))));
        assertEquals(false, withTransparent.get("isError"), withTransparent.toString());
        final List<?> transHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) withTransparent.get("structuredContent")).get("results")).get(0))
                .get("hits");
        assertEquals(1, transHits.size());
        assertEquals("mesh_upper", ((Map<?, ?>) transHits.get(0)).get("artMeshId"));
        assertEquals(0.0, ((Number) ((Map<?, ?>) transHits.get(0)).get("sampledAlpha")).doubleValue(), 1e-6);
        assertEquals(0.0, ((Number) ((Map<?, ?>) transHits.get(0)).get("effectiveAlpha")).doubleValue(), 1e-6);

        // 2. Radius search just outside mesh_upper boundary (model x = 1.08, y = 0.0)
        final Map<String, Object> noRadius = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("coordinateSpace", "model", "points", List.of(Map.of("x", 1.08, "y", 0.0))));
        final List<?> noRadiusHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) noRadius.get("structuredContent")).get("results")).get(0))
                .get("hits");
        assertEquals(0, noRadiusHits.size());

        final Map<String, Object> withRadius = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "radiusModel",
                        0.15,
                        "points",
                        List.of(Map.of("x", 1.08, "y", 0.0))));
        assertEquals(false, withRadius.get("isError"), withRadius.toString());
        final List<?> radiusHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) withRadius.get("structuredContent")).get("results")).get(0))
                .get("hits");
        assertEquals(1, radiusHits.size());
        assertEquals("mesh_upper", ((Map<?, ?>) radiusHits.get(0)).get("artMeshId"));
        assertEquals(0.08, ((Number) ((Map<?, ?>) radiusHits.get(0)).get("distanceModel")).doubleValue(), 1e-4);

        // 3. includeHidden=true exposes mesh_hidden at (-0.25, -0.25)
        final Map<String, Object> hiddenPick = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "includeHidden",
                        true,
                        "points",
                        List.of(Map.of("x", -0.25, "y", -0.25))));
        assertEquals(false, hiddenPick.get("isError"), hiddenPick.toString());
        final List<?> hiddenHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) hiddenPick.get("structuredContent")).get("results")).get(0))
                .get("hits");
        assertEquals(3, hiddenHits.size());
        assertEquals("mesh_hand", ((Map<?, ?>) hiddenHits.get(0)).get("artMeshId"));
        assertEquals("mesh_upper", ((Map<?, ?>) hiddenHits.get(1)).get("artMeshId"));
        assertEquals("mesh_hidden", ((Map<?, ?>) hiddenHits.get(2)).get("artMeshId"));
    }

    @Test
    void inspectAndPickEnforceExpectedStateAndBudgets() {
        final Fixture fixture = new Fixture();
        final Map<String, Object> staleState = Map.of(
                "documentId",
                "doc",
                "modelId",
                "model",
                "historyGeneration",
                999,
                "historyRevision",
                1,
                "poseHash",
                "stale");

        final Map<String, Object> staleInspect =
                fixture.tools.call(McpVisualInspectDomain.INSPECT, Map.of("expectedState", staleState));
        assertEquals(true, staleInspect.get("isError"));
        assertEquals(
                "STALE_STATE",
                ((Map<?, ?>) ((Map<?, ?>) staleInspect.get("structuredContent")).get("error")).get("code"));

        final Map<String, Object> stalePick = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "points",
                        List.of(Map.of("x", 0.0, "y", 0.0)),
                        "expectedState",
                        staleState));
        assertEquals(true, stalePick.get("isError"));
        assertEquals(
                "STALE_STATE", ((Map<?, ?>) ((Map<?, ?>) stalePick.get("structuredContent")).get("error")).get("code"));

        // Invalid width without height
        final Map<String, Object> badDim = fixture.tools.call(McpVisualInspectDomain.INSPECT, Map.of("width", 256));
        assertEquals(true, badDim.get("isError"));

        // Invalid ROI (minX >= maxX)
        final Map<String, Object> badRoi = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of("roi", Map.of("minX", 1.0, "minY", -1.0, "maxX", 1.0, "maxY", 1.0)));
        assertEquals(true, badRoi.get("isError"));

        // Pixel pick without modelToPixelTransform
        final Map<String, Object> missingTransform = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("coordinateSpace", "pixel", "points", List.of(Map.of("x", 10.0, "y", 10.0))));
        assertEquals(true, missingTransform.get("isError"));

        // Budget exceeded: > 64 points rejected by input schema
        final List<Map<String, Object>> tooManyPoints = new ArrayList<>();
        for (int i = 0; i < 65; i++) {
            tooManyPoints.add(Map.of("x", 0.0, "y", 0.0));
        }
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> fixture.tools.call(
                        McpVisualInspectDomain.PICK, Map.of("coordinateSpace", "model", "points", tooManyPoints)));
    }

    private static BufferedImage decodePng(final Map<String, Object> envelope) throws Exception {
        final List<?> content = (List<?>) envelope.get("content");
        assertEquals(2, content.size(), "expected text + image content blocks");
        final Map<?, ?> imageBlock = (Map<?, ?>) content.get(1);
        assertEquals("image", imageBlock.get("type"));
        assertEquals("image/png", imageBlock.get("mimeType"));
        final byte[] png = Base64.getDecoder().decode((String) imageBlock.get("data"));
        final BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertNotNull(image);
        return image;
    }

    @Test
    void inspectAndDeformerDeduplicateSharedAtlasReadsWithIdenticalPngOutput() {
        final Fixture dedup = new Fixture();
        final Fixture fallback = new Fixture();
        fallback.enableTextureInput = false;

        // Add a second visible mesh on a distinct atlas to verify independent atlases still read once each.
        final TexturePixels atlas1Raster = new TexturePixels(32, 32, new int[32 * 32]);
        Arrays.fill(atlas1Raster.argb(), 0xFF20CC40);
        for (Fixture f : List.of(dedup, fallback)) {
            f.atlasByMesh.put("mesh_extra_atlas", "atlas-1");
            f.rasterByMesh.put("mesh_extra_atlas", atlas1Raster);
            f.drawables.put(
                    "mesh_extra_atlas",
                    f.drawable(
                            "mesh_extra_atlas",
                            "Extra Atlas Mesh",
                            "arm_root",
                            "part_body",
                            150,
                            1.0F,
                            true,
                            new float[] {1.5F, -0.5F, 2.5F, -0.5F, 2.5F, 0.5F, 1.5F, 0.5F},
                            new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));
        }

        final Map<String, Object> inspectArgs = Map.of("maxDimension", 128, "padding", 8);
        final Map<String, Object> dedupInspect = dedup.tools.call(McpVisualInspectDomain.INSPECT, inspectArgs);
        final Map<String, Object> fallbackInspect = fallback.tools.call(McpVisualInspectDomain.INSPECT, inspectArgs);
        assertEquals(false, dedupInspect.get("isError"), dedupInspect.toString());
        assertEquals(
                1,
                dedup.textureReadsFor("mesh_upper") + dedup.textureReadsFor("mesh_hand"),
                "inspect must read shared atlas-0 once across all visible meshes bound to it");
        assertEquals(1, dedup.textureReadsFor("mesh_extra_atlas"), "inspect must read distinct atlas-1 once");
        assertEquals(0, dedup.textureReadsFor("mesh_hidden"), "hidden mesh must not read texturePixels");
        assertEquals(
                ((Map<?, ?>) fallbackInspect.get("structuredContent")).get("sha256"),
                ((Map<?, ?>) dedupInspect.get("structuredContent")).get("sha256"),
                "inspect PNG must be byte-identical with deduplication enabled");

        dedup.resetTextureReads();
        fallback.resetTextureReads();

        final Map<String, Object> deformerArgs =
                Map.of("deformerId", "arm_root", "maxDimension", 128, "padding", 8, "showBounds", true);
        final Map<String, Object> dedupDeformer = dedup.tools.call(McpVisualInspectDomain.DEFORMER, deformerArgs);
        final Map<String, Object> fallbackDeformer = fallback.tools.call(McpVisualInspectDomain.DEFORMER, deformerArgs);
        assertEquals(false, dedupDeformer.get("isError"), dedupDeformer.toString());
        assertEquals(
                1,
                dedup.textureReadsFor("mesh_upper") + dedup.textureReadsFor("mesh_hand"),
                "deformer must read shared atlas-0 once across subtree meshes");
        assertEquals(1, dedup.textureReadsFor("mesh_extra_atlas"), "deformer must read distinct atlas-1 once");
        assertEquals(0, dedup.textureReadsFor("mesh_hidden"));
        assertEquals(
                ((Map<?, ?>) fallbackDeformer.get("structuredContent")).get("sha256"),
                ((Map<?, ?>) dedupDeformer.get("structuredContent")).get("sha256"),
                "deformer PNG must be byte-identical with deduplication enabled");
    }

    @Test
    void pickPreCullsNonIntersectingMeshesAndPreservesHitsAndSampledAlpha() {
        final Fixture dedup = new Fixture();
        final Fixture fallback = new Fixture();
        fallback.enableTextureInput = false;

        // Add a far-away visible mesh on a distinct atlas whose AABB never intersects queries near (0,0).
        final TexturePixels farRaster = new TexturePixels(32, 32, new int[32 * 32]);
        Arrays.fill(farRaster.argb(), 0xFF33AA44);
        for (Fixture f : List.of(dedup, fallback)) {
            f.atlasByMesh.put("mesh_far", "atlas-far");
            f.rasterByMesh.put("mesh_far", farRaster);
            f.drawables.put(
                    "mesh_far",
                    f.drawable(
                            "mesh_far",
                            "Far Mesh",
                            "arm_root",
                            "part_body",
                            300,
                            1.0F,
                            true,
                            new float[] {10.0F, 10.0F, 11.0F, 10.0F, 11.0F, 11.0F, 10.0F, 11.0F},
                            new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));
        }

        // Query hits overlap at (0,0) and transparent top-left corner of mesh_upper at (-0.95, -0.95).
        for (boolean includeTransparent : List.of(false, true)) {
            dedup.resetTextureReads();
            fallback.resetTextureReads();
            final Map<String, Object> pickArgs = Map.of(
                    "points",
                    List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", -0.95, "y", -0.95)),
                    "coordinateSpace",
                    "model",
                    "includeTransparent",
                    includeTransparent);
            final Map<String, Object> dedupPick = dedup.tools.call(McpVisualInspectDomain.PICK, pickArgs);
            final Map<String, Object> fallbackPick = fallback.tools.call(McpVisualInspectDomain.PICK, pickArgs);
            assertEquals(false, dedupPick.get("isError"), dedupPick.toString());

            assertEquals(
                    0,
                    dedup.textureReadsFor("mesh_far"),
                    "non-intersecting mesh_far must have 0 texturePixels() reads (includeTransparent="
                            + includeTransparent
                            + ")");
            assertEquals(
                    1,
                    dedup.textureReadsFor("mesh_upper") + dedup.textureReadsFor("mesh_hand"),
                    "intersecting meshes sharing atlas-0 must read once (includeTransparent="
                            + includeTransparent
                            + ")");

            final Map<?, ?> dedupContent = (Map<?, ?>) dedupPick.get("structuredContent");
            final Map<?, ?> fallbackContent = (Map<?, ?>) fallbackPick.get("structuredContent");
            assertEquals(3, dedupContent.get("evaluatedMeshCount"), "pre-culled mesh must still count as evaluated");
            assertEquals(fallbackContent.get("evaluatedMeshCount"), dedupContent.get("evaluatedMeshCount"));
            assertEquals(fallbackContent.get("results"), dedupContent.get("results"));
        }

        // Radius tolerance check: (9.9, 9.9) is outside mesh_far [10..11] with radiusModel=0.05 (0 reads),
        // but inside with radiusModel=0.2 (1 read + hit).
        dedup.resetTextureReads();
        final Map<String, Object> missByRadius = dedup.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", List.of(Map.of("x", 9.9, "y", 9.9)), "coordinateSpace", "model", "radiusModel", 0.05));
        assertEquals(false, missByRadius.get("isError"));
        assertEquals(0, dedup.textureReadsFor("mesh_far"));

        dedup.resetTextureReads();
        final Map<String, Object> hitByRadius = dedup.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", List.of(Map.of("x", 9.9, "y", 9.9)), "coordinateSpace", "model", "radiusModel", 0.2));
        assertEquals(false, hitByRadius.get("isError"));
        assertEquals(1, dedup.textureReadsFor("mesh_far"));
        assertEquals(0, dedup.textureReadsFor("mesh_upper") + dedup.textureReadsFor("mesh_hand"));
        final List<?> results = (List<?>) ((Map<?, ?>) hitByRadius.get("structuredContent")).get("results");
        final List<?> hits = (List<?>) ((Map<?, ?>) results.get(0)).get("hits");
        assertEquals(1, hits.size());
        assertEquals("mesh_far", ((Map<?, ?>) hits.get(0)).get("artMeshId"));
    }

    @Test
    void pickDoesNotEarlyBreakOnSemiTransparentExactHitWhenOverlappingOpaqueTriangleExists() {
        // 32x32 texture: left half (u < 0.5) is semi-transparent (alpha ~ 0.5),
        // right half (u >= 0.5) is fully opaque (alpha = 1.0), top-left corner is fully transparent (alpha = 0).
        final int size = 32;
        final int[] argb = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (x < 4 && y < 4) {
                    argb[y * size + x] = 0x00000000;
                } else if (x < size / 2) {
                    argb[y * size + x] = 0x80FF4040;
                } else {
                    argb[y * size + x] = 0xFF40FF40;
                }
            }
        }
        final TexturePixels pixels = new TexturePixels(size, size, argb);

        // Single mesh with three overlapping triangles covering (0, 0):
        // tri 0 -> fully transparent UV (0.05, 0.05)
        // tri 1 -> semi-transparent UV (0.25, 0.5)
        // tri 2 -> fully opaque UV (0.75, 0.5)
        final float[] positions = new float[] {
            -1.0F, -1.0F, 1.0F, -1.0F, 0.0F, 1.0F,
            -1.0F, -1.0F, 1.0F, -1.0F, 0.0F, 1.0F,
            -1.0F, -1.0F, 1.0F, -1.0F, 0.0F, 1.0F
        };
        final float[] uvs = new float[] {
            0.02F, 0.02F, 0.08F, 0.02F, 0.05F, 0.08F,
            0.20F, 0.45F, 0.30F, 0.45F, 0.25F, 0.55F,
            0.70F, 0.45F, 0.80F, 0.45F, 0.75F, 0.55F
        };
        final int[] indices = new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8};

        final McpRasterPickTypes.PickMesh mesh = new McpRasterPickTypes.PickMesh(
                "mesh_overlap",
                "Overlap",
                null,
                null,
                100,
                0,
                0.8F,
                true,
                positions,
                uvs,
                indices,
                pixels,
                McpMeshRasterizer.computePositionAabb(positions));

        for (boolean includeTransparent : List.of(false, true)) {
            final List<McpRasterPickTypes.PickPointResult> results = McpMeshRasterizer.pickPoints(
                    List.of(mesh),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    List.of(new McpRasterPickTypes.PickQueryPoint(0.0, 0.0)),
                    null,
                    0.0,
                    includeTransparent,
                    5);
            assertEquals(1, results.size());
            final List<McpRasterPickTypes.PickHit> hits = results.get(0).hits();
            assertEquals(1, hits.size(), "includeTransparent=" + includeTransparent);
            final McpRasterPickTypes.PickHit hit = hits.get(0);
            assertEquals(2, hit.triangleIndex(), "must continue scanning past semi-transparent exact hit");
            assertEquals(0.0, hit.distanceModel(), 1.0e-9);
            assertEquals(0.8, hit.effectiveAlpha(), 1.0e-5);
        }
    }

    @Test
    void pickRespectsMaxHitsPerPointAndExactVsRadiusOrdering() {
        // 4 meshes:
        // m_radius_high: drawOrder=400, outside (0,0) by 0.05 -> radius hit
        // m_exact_top:   drawOrder=300, covers (0,0) -> exact hit
        // m_exact_mid:   drawOrder=200, covers (0,0) -> exact hit
        // m_exact_low:   drawOrder=100, covers (0,0) -> exact hit
        final float[] centered = new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F};
        final float[] shiftedFar = new float[] {0.05F, -1.0F, 1.05F, -1.0F, 1.05F, 1.0F, 0.05F, 1.0F};
        final float[] shiftedNear = new float[] {0.02F, -1.0F, 1.02F, -1.0F, 1.02F, 1.0F, 0.02F, 1.0F};
        final float[] uvs = new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        final int[] quad = new int[] {0, 1, 2, 0, 2, 3};

        final List<McpRasterPickTypes.PickMesh> meshes = List.of(
                new McpRasterPickTypes.PickMesh(
                        "m_exact_low", "Low", null, null, 100, 0, 1.0F, true, centered, uvs, quad, null),
                new McpRasterPickTypes.PickMesh(
                        "m_exact_mid", "Mid", null, null, 200, 1, 1.0F, true, centered, uvs, quad, null),
                new McpRasterPickTypes.PickMesh(
                        "m_exact_top", "Top", null, null, 300, 2, 1.0F, true, centered, uvs, quad, null),
                new McpRasterPickTypes.PickMesh(
                        "m_radius_high", "RadHigh", null, null, 400, 3, 1.0F, true, shiftedFar, uvs, quad, null));

        final List<McpRasterPickTypes.PickHit> top2 = McpMeshRasterizer.pickPoints(
                        meshes,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(new McpRasterPickTypes.PickQueryPoint(0.0, 0.0)),
                        null,
                        0.1,
                        false,
                        2)
                .get(0)
                .hits();
        assertEquals(
                List.of("m_exact_top", "m_exact_mid"),
                top2.stream().map(McpRasterPickTypes.PickHit::artMeshId).toList());

        final List<McpRasterPickTypes.PickHit> all4 = McpMeshRasterizer.pickPoints(
                        meshes,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(new McpRasterPickTypes.PickQueryPoint(0.0, 0.0)),
                        null,
                        0.1,
                        false,
                        4)
                .get(0)
                .hits();
        assertEquals(
                List.of("m_exact_top", "m_exact_mid", "m_exact_low", "m_radius_high"),
                all4.stream().map(McpRasterPickTypes.PickHit::artMeshId).toList());

        // Mixed: 1 exact hit (low drawOrder) + 2 radius hits (higher drawOrder, different distances).
        // Must not early-exit on radius hits; exact hit sorts first, followed by closer radius hit.
        final List<McpRasterPickTypes.PickMesh> mixed = List.of(
                new McpRasterPickTypes.PickMesh(
                        "m_exact", "Exact", null, null, 100, 0, 1.0F, true, centered, uvs, quad, null),
                new McpRasterPickTypes.PickMesh(
                        "m_rad_near", "Near", null, null, 200, 1, 1.0F, true, shiftedNear, uvs, quad, null),
                new McpRasterPickTypes.PickMesh(
                        "m_rad_far", "Far", null, null, 300, 2, 1.0F, true, shiftedFar, uvs, quad, null));
        final List<McpRasterPickTypes.PickHit> mixedTop2 = McpMeshRasterizer.pickPoints(
                        mixed,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(new McpRasterPickTypes.PickQueryPoint(0.0, 0.0)),
                        null,
                        0.1,
                        false,
                        2)
                .get(0)
                .hits();
        assertEquals(
                List.of("m_exact", "m_rad_near"),
                mixedTop2.stream().map(McpRasterPickTypes.PickHit::artMeshId).toList());
        assertEquals(0.0, mixedTop2.get(0).distanceModel(), 1.0e-9);
        assertEquals(0.02, mixedTop2.get(1).distanceModel(), 1.0e-5);
    }

    @Test
    void pickHandlesDegenerateNanTrianglesBoundaryToleranceAndEquidistantEdges() {
        // Triangle 0: contains NaN vertex (must be skipped safely)
        // Triangle 1: collinear zero-area triangle anchoring mesh AABB at (0, 0) (must be skipped safely)
        // Triangle 2: large valid triangle [100..1100] x [100..1100] for per-triangle boundary tolerance check
        final float[] positions = new float[] {
            Float.NaN, 0.0F, 1.0F, 0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 5.0F, 5.0F, 10.0F, 10.0F, 100.0F, 100.0F, 1100.0F,
            100.0F, 100.0F, 1100.0F
        };
        final float[] uvs = new float[] {
            0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 1.0F,
            0.0F, 0.0F, 0.5F, 0.5F, 1.0F, 1.0F,
            0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 1.0F
        };
        final int[] indices = new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8};
        final McpRasterPickTypes.PickMesh mesh = new McpRasterPickTypes.PickMesh(
                "mesh_edge", "Edge", null, null, 100, 0, 1.0F, true, positions, uvs, indices, null);

        // Point slightly below y=100 edge of the 1000-wide triangle: w2 = -5e-8 (inside -MIN_AREA_EPSILON = -1e-7),
        // even though distance to edge is 5e-5 > MIN_EXTENT_EPSILON (1e-5). The span-scaled AABB margin must NOT reject
        // it.
        final List<McpRasterPickTypes.PickHit> boundaryHits = McpMeshRasterizer.pickPoints(
                        List.of(mesh),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(new McpRasterPickTypes.PickQueryPoint(600.0, 100.0 - 5.0e-5)),
                        null,
                        0.0,
                        false,
                        5)
                .get(0)
                .hits();
        assertEquals(1, boundaryHits.size(), "boundary point within barycentric tolerance must hit");
        assertEquals(2, boundaryHits.get(0).triangleIndex());
        assertEquals(0.0, boundaryHits.get(0).distanceModel(), 1.0e-9);

        // Equidistant edge tie-breaking: right triangle A(0,0), B(1,0), C(0,1); query at (-0.1, -0.1)
        // is equidistant to vertex A on edge AB (t=0 -> w0=1, w1=0, w2=0) and edge CA (t=1 -> w0=1, w1=0, w2=0).
        // Query at (1.1, -0.1) is equidistant to vertex B on edge AB (t=1) and edge BC (t=0).
        // Edge AB must win with exact barycentric (0, 1, 0) and hit (1, 0).
        final float[] unitTri = new float[] {0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 1.0F};
        final float[] unitUv = new float[] {0.0F, 0.0F, 1.0F, 0.0F, 0.0F, 1.0F};
        final McpRasterPickTypes.PickMesh unitMesh = new McpRasterPickTypes.PickMesh(
                "mesh_unit", "Unit", null, null, 100, 0, 1.0F, true, unitTri, unitUv, new int[] {0, 1, 2}, null);
        final List<McpRasterPickTypes.PickHit> radiusHits = McpMeshRasterizer.pickPoints(
                        List.of(unitMesh),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(new McpRasterPickTypes.PickQueryPoint(1.1, -0.1)),
                        null,
                        0.2,
                        false,
                        5)
                .get(0)
                .hits();
        assertEquals(1, radiusHits.size());
        final McpRasterPickTypes.PickHit hit = radiusHits.get(0);
        assertEquals(Math.hypot(0.1, 0.1), hit.distanceModel(), 1.0e-9);
        assertEquals(1.0, hit.hitModelX(), 1.0e-9);
        assertEquals(0.0, hit.hitModelY(), 1.0e-9);
        assertEquals(0.0, hit.w0(), 1.0e-9);
        assertEquals(1.0, hit.w1(), 1.0e-9);
        assertEquals(0.0, hit.w2(), 1.0e-9);
    }

    @Test
    void pickHandlesHighTriangleCountMultiMeshBatchQueries() {
        // 16 meshes on a 4x4 grid, each subdivided into 32x32 quads (2048 triangles/mesh = 32,768 triangles total),
        // queried with 64 points (MAX_PICK_POINTS) in both exact and radius modes.
        final int gridN = 32;
        final List<McpRasterPickTypes.PickMesh> meshes = new ArrayList<>();
        int stable = 0;
        for (int gy = 0; gy < 4; gy++) {
            for (int gx = 0; gx < 4; gx++) {
                final float[] pos = new float[(gridN + 1) * (gridN + 1) * 2];
                final float[] uv = new float[pos.length];
                for (int y = 0; y <= gridN; y++) {
                    for (int x = 0; x <= gridN; x++) {
                        final int vIdx = (y * (gridN + 1) + x) * 2;
                        pos[vIdx] = gx * 2.0F + (float) x / gridN;
                        pos[vIdx + 1] = gy * 2.0F + (float) y / gridN;
                        uv[vIdx] = (float) x / gridN;
                        uv[vIdx + 1] = (float) y / gridN;
                    }
                }
                final int[] idx = new int[gridN * gridN * 6];
                int p = 0;
                for (int y = 0; y < gridN; y++) {
                    for (int x = 0; x < gridN; x++) {
                        final int v00 = y * (gridN + 1) + x;
                        final int v10 = v00 + 1;
                        final int v01 = v00 + (gridN + 1);
                        final int v11 = v01 + 1;
                        idx[p++] = v00;
                        idx[p++] = v10;
                        idx[p++] = v11;
                        idx[p++] = v00;
                        idx[p++] = v11;
                        idx[p++] = v01;
                    }
                }
                final String id = "grid_" + gx + "_" + gy;
                meshes.add(new McpRasterPickTypes.PickMesh(
                        id,
                        id,
                        null,
                        null,
                        100 + stable,
                        stable,
                        1.0F,
                        true,
                        pos,
                        uv,
                        idx,
                        null,
                        McpMeshRasterizer.computePositionAabb(pos)));
                stable++;
            }
        }

        final List<McpRasterPickTypes.PickQueryPoint> queries = new ArrayList<>(64);
        for (int i = 0; i < 64; i++) {
            final int gx = i % 4;
            final int gy = (i / 4) % 4;
            // Alternate between interior points (exact hits) and slight-margin points (radius hits).
            final double offset = (i / 16) % 2 == 0 ? 0.5 : -0.02;
            queries.add(new McpRasterPickTypes.PickQueryPoint(gx * 2.0 + offset, gy * 2.0 + 0.5));
        }

        final List<McpRasterPickTypes.PickPointResult> exactResults = McpMeshRasterizer.pickPoints(
                meshes, Map.of(), Map.of(), Map.of(), Map.of(), queries, null, 0.0, false, 4);
        assertEquals(64, exactResults.size());
        for (int i = 0; i < 64; i++) {
            final int gx = i % 4;
            final int gy = (i / 4) % 4;
            final boolean expectExact = (i / 16) % 2 == 0;
            final List<McpRasterPickTypes.PickHit> hits = exactResults.get(i).hits();
            if (expectExact) {
                assertEquals(1, hits.size(), "query " + i + " should hit exact mesh");
                assertEquals("grid_" + gx + "_" + gy, hits.get(0).artMeshId());
                assertEquals(0.0, hits.get(0).distanceModel(), 1.0e-9);
            } else {
                assertTrue(hits.isEmpty(), "query " + i + " should miss at radius=0");
            }
        }

        final List<McpRasterPickTypes.PickPointResult> radiusResults = McpMeshRasterizer.pickPoints(
                meshes, Map.of(), Map.of(), Map.of(), Map.of(), queries, null, 0.05, false, 4);
        assertEquals(64, radiusResults.size());
        for (int i = 0; i < 64; i++) {
            final int gx = i % 4;
            final int gy = (i / 4) % 4;
            final boolean expectExact = (i / 16) % 2 == 0;
            final List<McpRasterPickTypes.PickHit> hits = radiusResults.get(i).hits();
            assertEquals(1, hits.size(), "query " + i + " should hit within radius=0.05");
            assertEquals("grid_" + gx + "_" + gy, hits.get(0).artMeshId());
            if (expectExact) {
                assertEquals(0.0, hits.get(0).distanceModel(), 1.0e-9);
            } else {
                assertEquals(0.02, hits.get(0).distanceModel(), 1.0e-5);
            }
        }
    }

    @Test
    void inspectWeightHeatmapSingleGradientReportsMetricsAndRendersBarycentricRamp() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.glueProviderVersion = Optional.of("5.3.05");
        fixture.glues.add(fixture.glue(
                "glue_elbow",
                "Elbow Seam",
                1.0F,
                "mesh_upper",
                "mesh_hand",
                List.of(
                        new GlueVertexBinding(0, 0, 0.15F, 0.85F),
                        new GlueVertexBinding(1, 1, 0.15F, 0.85F),
                        new GlueVertexBinding(2, 2, 0.95F, 0.05F),
                        new GlueVertexBinding(3, 3, 0.95F, 0.05F))));

        final Map<String, Object> res = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "roi",
                        Map.of("minX", -1.1, "minY", -1.1, "maxX", 1.1, "maxY", 1.1),
                        "width",
                        160,
                        "height",
                        160,
                        "overlays",
                        Map.of(
                                "wireframe",
                                true,
                                "dimBackground",
                                true,
                                "weightHeatmap",
                                true,
                                "weights",
                                Map.of("mode", "single_gradient", "glueIds", List.of("glue_elbow")))));
        assertEquals(false, res.get("isError"), res.toString());
        final Map<?, ?> payload = (Map<?, ?>) res.get("structuredContent");
        assertEquals(true, payload.get("ok"));
        final Map<?, ?> overlays = (Map<?, ?>) payload.get("overlays");
        assertEquals(true, overlays.get("weightHeatmap"));
        assertEquals(false, overlays.get("weightPies"));
        assertNotNull(overlays.get("weights"));

        final Map<?, ?> summary = (Map<?, ?>) payload.get("weightSummary");
        assertNotNull(summary);
        assertEquals("single_gradient", summary.get("mode"));
        assertEquals(8, summary.get("positiveVertexCount"));
        assertEquals(0.05, ((Number) summary.get("minWeight")).doubleValue(), 1e-5);
        assertEquals(0.95, ((Number) summary.get("maxWeight")).doubleValue(), 1e-5);
        assertEquals(List.of("glue_elbow"), summary.get("matchedGlueIds"));
        assertEquals(4, summary.get("seamBindingCount"));
        assertEquals("5.3.05", summary.get("providerVersion"));
        final List<?> palette = (List<?>) summary.get("palette");
        assertEquals(1, palette.size());
        assertEquals("glue_elbow", ((Map<?, ?>) palette.get(0)).get("sourceId"));
        assertEquals("glue", ((Map<?, ?>) palette.get(0)).get("kind"));

        final BufferedImage img = decodePng(res);
        assertEquals(160, img.getWidth());
        assertEquals(160, img.getHeight());
    }

    @Test
    void inspectWeightHeatmapMultiPaletteAndVertexPiesAlignWithPaletteAndCombineWithOtherOverlays() throws Exception {
        final Fixture fixture = new Fixture();
        fixture.glueProviderVersion = Optional.of("5.3.05");
        fixture.deformers.put(
                "upper_rot",
                fixture.deformer("upper_rot", "Upper Rot", "arm_root", "part_body", RotationDeformer.class));
        fixture.drawables.put(
                "mesh_upper",
                fixture.drawable(
                        "mesh_upper",
                        "Upper Arm",
                        "upper_rot",
                        "part_body",
                        100,
                        1.0F,
                        true,
                        new float[] {-1.0F, -0.5F, 0.0F, -0.5F, 0.0F, 0.5F, -1.0F, 0.5F},
                        new float[] {0.0F, 0.0F, 0.45F, 0.0F, 0.45F, 1.0F, 0.0F, 1.0F},
                        new int[] {0, 1, 2, 0, 2, 3}));
        fixture.drawables.put(
                "mesh_hand",
                fixture.drawable(
                        "mesh_hand",
                        "Hand",
                        "hand_rot",
                        "part_arm",
                        200,
                        1.0F,
                        true,
                        new float[] {0.0F, -0.5F, 1.0F, -0.5F, 1.0F, 0.5F, 0.0F, 0.5F},
                        new float[] {0.55F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.55F, 1.0F},
                        new int[] {0, 1, 2, 0, 2, 3}));
        fixture.glues.add(fixture.glue(
                "glue_arm_chain",
                "Arm Chain Glue",
                1.0F,
                "mesh_upper",
                "mesh_hand",
                List.of(new GlueVertexBinding(1, 0, 0.5F, 0.5F), new GlueVertexBinding(2, 3, 0.3F, 0.7F))));

        final Map<String, Object> res = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "roi",
                        Map.of("minX", -1.2, "minY", -0.8, "maxX", 1.2, "maxY", 0.8),
                        "width",
                        240,
                        "height",
                        160,
                        "artMeshIds",
                        List.of("mesh_upper", "mesh_hand"),
                        "overlays",
                        Map.of(
                                "wireframe",
                                true,
                                "deformers",
                                true,
                                "dimBackground",
                                true,
                                "weightHeatmap",
                                true,
                                "weightPies",
                                true,
                                "weights",
                                Map.of(
                                        "mode",
                                        "multi_palette",
                                        "pieRadiusPx",
                                        8.0,
                                        "pieStride",
                                        1,
                                        "minWeight",
                                        0.01))));
        assertEquals(false, res.get("isError"), res.toString());
        final Map<?, ?> payload = (Map<?, ?>) res.get("structuredContent");
        final Map<?, ?> summary = (Map<?, ?>) payload.get("weightSummary");
        assertNotNull(summary);
        assertEquals("multi_palette", summary.get("mode"));
        assertEquals(4, summary.get("positiveVertexCount"));
        assertEquals(4, summary.get("multiSourceVertexCount"));
        assertEquals(4, summary.get("renderedPieCount"));
        assertEquals(List.of("glue_arm_chain"), summary.get("matchedGlueIds"));

        final List<?> palette = (List<?>) summary.get("palette");
        assertEquals(2, palette.size());
        final Map<?, ?> p0 = (Map<?, ?>) palette.get(0);
        final Map<?, ?> p1 = (Map<?, ?>) palette.get(1);
        assertEquals("upper_rot", p0.get("sourceId"));
        assertEquals("rotation_deformer", p0.get("kind"));
        assertEquals("hand_rot", p1.get("sourceId"));
        assertEquals("rotation_deformer", p1.get("kind"));

        // Verify pie sector colors at vertex (0.0, -0.5) match palette RGB values exactly.
        final BufferedImage img = decodePng(res);
        final Map<?, ?> transform = (Map<?, ?>) payload.get("modelToPixelTransform");
        final double scale = ((Number) transform.get("scale")).doubleValue();
        final double offsetX = ((Number) transform.get("offsetX")).doubleValue();
        final double offsetY = ((Number) transform.get("offsetY")).doubleValue();
        final double minModelX = ((Number) transform.get("minModelX")).doubleValue();
        final double minModelY = ((Number) transform.get("minModelY")).doubleValue();
        final double vx = offsetX + (0.0 - minModelX) * scale;
        final double vy = offsetY + (-0.5 - minModelY) * scale;
        final List<?> rgb0 = (List<?>) p0.get("rgb");
        final List<?> rgb1 = (List<?>) p1.get("rgb");
        final int rightPx = img.getRGB((int) Math.round(vx + 3.0), (int) Math.round(vy));
        final int leftPx = img.getRGB((int) Math.round(vx - 3.0), (int) Math.round(vy));
        assertTrue(Math.abs(((rightPx >>> 16) & 0xFF) - ((Number) rgb0.get(0)).intValue()) <= 35);
        assertTrue(Math.abs(((leftPx >>> 16) & 0xFF) - ((Number) rgb1.get(0)).intValue()) <= 35);
    }

    @Test
    void inspectWeightOverlayHandlesEmptyGluesGracefullyAndRejectsUnavailableProvider() throws Exception {
        // 1. Valid provider version with zero Glues -> normal base render + zero-coverage weightSummary.
        final Fixture emptyFixture = new Fixture();
        emptyFixture.glueProviderVersion = Optional.of("5.3.05");
        final Map<String, Object> emptyRes = emptyFixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of("width", 96, "height", 96, "overlays", Map.of("weightHeatmap", true, "weightPies", true)));
        assertEquals(false, emptyRes.get("isError"), emptyRes.toString());
        final Map<?, ?> emptyPayload = (Map<?, ?>) emptyRes.get("structuredContent");
        final Map<?, ?> emptySummary = (Map<?, ?>) emptyPayload.get("weightSummary");
        assertNotNull(emptySummary);
        assertEquals(0, emptySummary.get("positiveVertexCount"));
        assertEquals(0, emptySummary.get("renderedPieCount"));
        assertEquals(List.of(), emptySummary.get("matchedGlueIds"));
        assertEquals(List.of(), emptySummary.get("palette"));
        assertNotNull(decodePng(emptyRes));

        // 2. Unversioned/unavailable Glue provider -> UNAVAILABLE when weight overlays enabled,
        //    but normal inspect without weight overlays still succeeds with weightSummary == null.
        final Fixture unavailFixture = new Fixture();
        unavailFixture.glueProviderVersion = Optional.empty();
        final Map<String, Object> failRes = unavailFixture.tools.call(
                McpVisualInspectDomain.INSPECT, Map.of("overlays", Map.of("weightHeatmap", true)));
        assertEquals(true, failRes.get("isError"));
        assertEquals(
                "UNAVAILABLE", ((Map<?, ?>) ((Map<?, ?>) failRes.get("structuredContent")).get("error")).get("code"));

        final Map<String, Object> baselineRes = unavailFixture.tools.call(McpVisualInspectDomain.INSPECT, Map.of());
        assertEquals(false, baselineRes.get("isError"), baselineRes.toString());
        assertNull(((Map<?, ?>) baselineRes.get("structuredContent")).get("weightSummary"));

        // 3. Non-reviewed provider version -> UNAVAILABLE.
        final Fixture unreviewedFixture = new Fixture();
        unreviewedFixture.glueProviderVersion = Optional.of("5.9.99");
        final Map<String, Object> unreviewedRes = unreviewedFixture.tools.call(
                McpVisualInspectDomain.INSPECT, Map.of("overlays", Map.of("weightHeatmap", true)));
        assertEquals(true, unreviewedRes.get("isError"));
        assertEquals(
                "UNAVAILABLE",
                ((Map<?, ?>) ((Map<?, ?>) unreviewedRes.get("structuredContent")).get("error")).get("code"));

        // 4. UnsupportedOperationException thrown by glues.providerVersion() -> UNAVAILABLE (not RENDER_FAILED).
        final Fixture throwingVersionFixture = new Fixture();
        throwingVersionFixture.glueProviderVersion = Optional.of("5.3.05");
        throwingVersionFixture.throwUnsupportedOnProviderVersion = true;
        final Map<String, Object> throwingRes = throwingVersionFixture.tools.call(
                McpVisualInspectDomain.INSPECT, Map.of("overlays", Map.of("weightHeatmap", true)));
        assertEquals(true, throwingRes.get("isError"));
        assertEquals(
                "UNAVAILABLE",
                ((Map<?, ?>) ((Map<?, ?>) throwingRes.get("structuredContent")).get("error")).get("code"));

        // 5. Cancellation during inspect compute propagates CancellationException (not RENDER_FAILED).
        final Fixture cancelFixture = new Fixture();
        cancelFixture.glueProviderVersion = Optional.of("5.3.05");
        final McpRequestRegistry registry = new McpRequestRegistry();
        try (McpRequestRegistry.Scope ignored = registry.enter("session-inspect-cancel", "req-cancel")) {
            registry.cancel("session-inspect-cancel", "req-cancel");
            assertThrows(
                    java.util.concurrent.CancellationException.class,
                    () -> cancelFixture.tools.call(
                            McpVisualInspectDomain.INSPECT,
                            Map.of("width", 64, "height", 64, "overlays", Map.of("weightHeatmap", true))));
        }
    }

    @Test
    void inspectWeightOverlayRejectsInvalidArguments() {
        final Fixture fixture = new Fixture();
        final List<Map<String, Object>> badOverlays = List.of(
                Map.of("weightHeatmap", true, "weights", Map.of("mode", "bogus")),
                Map.of("weightHeatmap", true, "weights", Map.of("opacity", 1.5)),
                Map.of("weightPies", true, "weights", Map.of("pieRadiusPx", 1.0)),
                Map.of("weightPies", true, "weights", Map.of("pieStride", 0)),
                Map.of("weightPies", true, "weights", Map.of("maxPieVertices", 9999)),
                Map.of("weightHeatmap", true, "weights", Map.of("unknownKey", true)));
        for (Map<String, Object> ov : badOverlays) {
            assertThrows(
                    McpToolCatalog.SchemaMismatch.class,
                    () -> fixture.tools.call(McpVisualInspectDomain.INSPECT, Map.of("overlays", ov)),
                    "Expected SchemaMismatch for overlays=" + ov);
        }
        // Handler-level validation for missing deformer ID in weights.deformerIds
        fixture.glueProviderVersion = Optional.of("5.3.05");
        final Map<String, Object> missingDef = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "overlays",
                        Map.of("weightHeatmap", true, "weights", Map.of("deformerIds", List.of("no_such_deformer")))));
        assertEquals(true, missingDef.get("isError"));
    }

    @Test
    void inspectWeightOverlayCoversAll21ReviewedCubismVersions() {
        final Set<String> expected21 = ReviewedVersions.since("5.0.00");
        assertFalse(expected21.isEmpty(), "Expected reviewed Cubism Editor versions from reviewed-releases.json");
        assertEquals(expected21, McpVisualInspectDomain.GLUE_WEIGHT_SUPPORTED_VERSIONS);
        assertEquals(
                expected21,
                Set.copyOf(McpVersionMatrix.capability("cubism.editor-model.glue-weights.write")),
                "mcp-version-matrix.json glue-weights.write must cover all 21 reviewed versions");
        assertEquals(
                expected21,
                Set.copyOf(McpVersionMatrix.capability("cubism.editor-model.objects.read")),
                "mcp-version-matrix.json objects.read must cover all 21 reviewed versions");

        for (String version : expected21) {
            final Fixture fixture = new Fixture();
            fixture.glueProviderVersion = Optional.of(version);
            final Map<String, Object> res = fixture.tools.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of("width", 32, "height", 32, "overlays", Map.of("weightHeatmap", true)));
            assertEquals(false, res.get("isError"), "Version " + version + " should be accepted: " + res);
            final Map<?, ?> summary = (Map<?, ?>) ((Map<?, ?>) res.get("structuredContent")).get("weightSummary");
            assertEquals(version, summary.get("providerVersion"));
        }
    }

    @Test
    void inspectRejectsRemovedTexelDensityOverlay() {
        final Fixture fixture = new Fixture();
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> fixture.tools.call(
                        McpVisualInspectDomain.INSPECT,
                        Map.of("width", 64, "height", 64, "overlays", Map.of("texelDensity", true))));
    }

    @Test
    void pickRectsResolvesModelAndPixelSpaceWithExactTriangleIntersectionAndBackwardCompat() {
        final Fixture fixture = new Fixture();
        // Add a diagonal triangle covering the bottom-right half of [2..4, 2..4]:
        // vertices (2, 2), (4, 2), (4, 4). Its AABB is [2..4, 2..4], so rect [2.05..2.4, 3.6..3.95]
        // overlaps its AABB but does NOT intersect the triangle itself.
        fixture.drawables.put(
                "mesh_diag",
                fixture.drawable(
                        "mesh_diag",
                        "Diagonal",
                        "arm_root",
                        "part_body",
                        150,
                        1.0F,
                        true,
                        new float[] {2.0F, 2.0F, 4.0F, 2.0F, 4.0F, 4.0F},
                        new float[] {0.1F, 0.5F, 0.4F, 0.5F, 0.4F, 0.9F},
                        new int[] {0, 1, 2}));

        // 1. Model-space rect overlapping center hits mesh_hand (drawOrder 200) before mesh_upper (drawOrder 100),
        //    and excludes hidden mesh_hidden by default.
        final Map<String, Object> modelRectRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "rects",
                        List.of(
                                Map.of("minX", -0.25, "minY", -0.25, "maxX", 0.25, "maxY", 0.25),
                                // Overlaps mesh_diag AABB [2..4, 2..4] but outside diagonal triangle:
                                Map.of("minX", 2.05, "minY", 3.6, "maxX", 2.4, "maxY", 3.95))));
        assertEquals(false, modelRectRes.get("isError"), "Unexpected error: " + modelRectRes);
        final Map<?, ?> body = (Map<?, ?>) modelRectRes.get("structuredContent");
        assertEquals(List.of(), body.get("results"));
        final List<?> rectResults = (List<?>) body.get("rectResults");
        assertEquals(2, rectResults.size());

        final Map<?, ?> centerRect = (Map<?, ?>) rectResults.get(0);
        final List<?> centerHits = (List<?>) centerRect.get("hits");
        assertEquals(2, centerHits.size());
        final Map<?, ?> firstHit = (Map<?, ?>) centerHits.get(0);
        final Map<?, ?> secondHit = (Map<?, ?>) centerHits.get(1);
        assertEquals("mesh_hand", firstHit.get("artMeshId"));
        assertEquals("mesh_upper", secondHit.get("artMeshId"));
        assertNotNull(firstHit.get("boundsModel"));
        assertNotNull(firstHit.get("intersectionBoundsModel"));
        assertTrue(((Number) firstHit.get("intersectingTriangleCount")).intValue() >= 1);
        assertFalse(((List<?>) firstHit.get("deformerChain")).isEmpty());
        assertFalse(((List<?>) firstHit.get("partChain")).isEmpty());

        // Exact triangle-vs-rect test must reject the AABB-only overlap:
        final Map<?, ?> diagMissRect = (Map<?, ?>) rectResults.get(1);
        assertEquals(0, ((Number) diagMissRect.get("hitCount")).intValue());

        // 2. maxHitsPerRect=1 caps results to top-most hit (mesh_hand); includeHidden=true includes mesh_hidden.
        final Map<String, Object> cappedRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "rects",
                        List.of(Map.of("minX", -0.25, "minY", -0.25, "maxX", 0.25, "maxY", 0.25)),
                        "maxHitsPerRect",
                        1));
        assertEquals(false, cappedRes.get("isError"));
        final List<?> cappedHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) cappedRes.get("structuredContent")).get("rectResults")).get(0))
                .get("hits");
        assertEquals(1, cappedHits.size());
        assertEquals("mesh_hand", ((Map<?, ?>) cappedHits.get(0)).get("artMeshId"));

        final Map<String, Object> withHiddenRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "rects",
                        List.of(Map.of("minX", -0.8, "minY", -0.8, "maxX", -0.2, "maxY", -0.2)),
                        "includeHidden",
                        true));
        assertEquals(false, withHiddenRes.get("isError"));
        final List<?> hiddenHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) withHiddenRes.get("structuredContent")).get("rectResults")).get(0))
                .get("hits");
        assertTrue(hiddenHits.stream().anyMatch(h -> "mesh_hidden".equals(((Map<?, ?>) h).get("artMeshId"))));

        // 3. Pixel-space rect using modelToPixelTransform from render.inspect
        final Map<String, Object> inspectRes = fixture.tools.call(
                McpVisualInspectDomain.INSPECT,
                Map.of(
                        "width",
                        128,
                        "height",
                        128,
                        "roi",
                        Map.of("minX", -1.5, "minY", -1.5, "maxX", 1.5, "maxY", 1.5)));
        assertEquals(false, inspectRes.get("isError"));
        final Object transform = ((Map<?, ?>) inspectRes.get("structuredContent")).get("modelToPixelTransform");
        final Map<String, Object> pixelRectRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "pixel",
                        "modelToPixelTransform",
                        transform,
                        "rects",
                        List.of(Map.of("minX", 56, "minY", 56, "maxX", 72, "maxY", 72))));
        assertEquals(false, pixelRectRes.get("isError"), "Pixel rect pick failed: " + pixelRectRes);
        final List<?> pixelHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) pixelRectRes.get("structuredContent")).get("rectResults")).get(0))
                .get("hits");
        assertEquals("mesh_hand", ((Map<?, ?>) pixelHits.get(0)).get("artMeshId"));

        // 4. Backward compatibility: points-only call omits rectResults
        final Map<String, Object> pointsOnlyRes =
                fixture.tools.call(McpVisualInspectDomain.PICK, Map.of("points", List.of(Map.of("x", 0.0, "y", 0.0))));
        assertEquals(false, pointsOnlyRes.get("isError"));
        final Map<?, ?> pointsOnlyBody = (Map<?, ?>) pointsOnlyRes.get("structuredContent");
        assertFalse(pointsOnlyBody.containsKey("rectResults"));
        assertEquals(1, ((List<?>) pointsOnlyBody.get("results")).size());
    }

    @Test
    void pickRectsHandlesFullyOccludedAndSemiTransparentMaskedMeshes() {
        final Fixture fixture = new Fixture();

        // Semi-transparent 8x8 mask texture (alpha = 128/255)
        final int[] semiArgb = new int[64];
        Arrays.fill(semiArgb, (128 << 24) | 0x00FFFFFF);
        final TexturePixels semiTexture = new TexturePixels(8, 8, semiArgb);

        // Opaque mask mesh over [5..9, 5..9]
        fixture.drawables.put(
                "mask_opaque_box",
                fixture.drawable(
                        "mask_opaque_box",
                        "Opaque Mask Box",
                        "arm_root",
                        "part_body",
                        10,
                        1.0F,
                        true,
                        new float[] {5.0F, 5.0F, 9.0F, 5.0F, 9.0F, 9.0F, 5.0F, 9.0F},
                        new float[] {0.55F, 0.5F, 0.95F, 0.5F, 0.95F, 0.9F, 0.55F, 0.9F},
                        new int[] {0, 1, 2, 0, 2, 3}));

        // Semi-transparent mask mesh over [10..14, 5..9]
        fixture.atlasByMesh.put("mask_semi_box", "atlas-semi");
        fixture.rasterByMesh.put("mask_semi_box", semiTexture);
        fixture.drawables.put(
                "mask_semi_box",
                fixture.drawable(
                        "mask_semi_box",
                        "Semi Mask Box",
                        "arm_root",
                        "part_body",
                        11,
                        1.0F,
                        true,
                        new float[] {10.0F, 5.0F, 14.0F, 5.0F, 14.0F, 9.0F, 10.0F, 9.0F},
                        new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F},
                        new int[] {0, 1, 2, 0, 2, 3}));

        // ArtMesh fully occluded by inverted opaque mask over [5.5..8.5, 5.5..8.5]
        fixture.maskIdsByMesh.put("mesh_occluded", List.of(new ArtMeshId("mask_opaque_box")));
        fixture.invertedMaskByMesh.put("mesh_occluded", true);
        fixture.drawables.put(
                "mesh_occluded",
                fixture.drawable(
                        "mesh_occluded",
                        "Occluded Mesh",
                        "arm_root",
                        "part_body",
                        300,
                        1.0F,
                        true,
                        new float[] {5.5F, 5.5F, 8.5F, 5.5F, 8.5F, 8.5F, 5.5F, 8.5F},
                        new float[] {0.55F, 0.5F, 0.95F, 0.5F, 0.95F, 0.9F, 0.55F, 0.9F},
                        new int[] {0, 1, 2, 0, 2, 3}));

        // ArtMesh modulated by semi-transparent mask over [10.5..13.5, 5.5..8.5]
        fixture.maskIdsByMesh.put("mesh_semi_masked", List.of(new ArtMeshId("mask_semi_box")));
        fixture.drawables.put(
                "mesh_semi_masked",
                fixture.drawable(
                        "mesh_semi_masked",
                        "Semi Masked Mesh",
                        "arm_root",
                        "part_body",
                        301,
                        0.5F,
                        true,
                        new float[] {10.5F, 5.5F, 13.5F, 5.5F, 13.5F, 8.5F, 10.5F, 8.5F},
                        new float[] {0.55F, 0.5F, 0.95F, 0.5F, 0.95F, 0.9F, 0.55F, 0.9F},
                        new int[] {0, 1, 2, 0, 2, 3}));

        // 1. includeTransparent=false filters out fully occluded mesh_occluded
        final Map<String, Object> filteredRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "includeTransparent",
                        false,
                        "targetIds",
                        List.of("mesh_occluded", "mesh_semi_masked"),
                        "rects",
                        List.of(
                                Map.of("minX", 6.0, "minY", 6.0, "maxX", 8.0, "maxY", 8.0),
                                Map.of("minX", 11.0, "minY", 6.0, "maxX", 13.0, "maxY", 8.0))));
        assertEquals(false, filteredRes.get("isError"), "Unexpected error: " + filteredRes);
        final List<?> filteredRects = (List<?>) ((Map<?, ?>) filteredRes.get("structuredContent")).get("rectResults");
        assertEquals(0, ((Number) ((Map<?, ?>) filteredRects.get(0)).get("hitCount")).intValue());

        final List<?> semiHits = (List<?>) ((Map<?, ?>) filteredRects.get(1)).get("hits");
        assertEquals(1, semiHits.size());
        final Map<?, ?> semiHit = (Map<?, ?>) semiHits.get(0);
        assertEquals("mesh_semi_masked", semiHit.get("artMeshId"));
        assertEquals(0.5 * (128.0 / 255.0), ((Number) semiHit.get("effectiveAlpha")).doubleValue(), 1.0e-6);
        assertEquals(2, ((Number) semiHit.get("intersectingTriangleCount")).intValue());

        // 2. includeTransparent=true includes fully occluded mesh_occluded with effectiveAlpha == 0.0
        final Map<String, Object> transparentRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "coordinateSpace",
                        "model",
                        "includeTransparent",
                        true,
                        "targetIds",
                        List.of("mesh_occluded"),
                        "rects",
                        List.of(Map.of("minX", 6.0, "minY", 6.0, "maxX", 8.0, "maxY", 8.0))));
        assertEquals(false, transparentRes.get("isError"), "Unexpected error: " + transparentRes);
        final List<?> occludedHits = (List<?>) ((Map<?, ?>)
                        ((List<?>) ((Map<?, ?>) transparentRes.get("structuredContent")).get("rectResults")).get(0))
                .get("hits");
        assertEquals(1, occludedHits.size());
        final Map<?, ?> occludedHit = (Map<?, ?>) occludedHits.get(0);
        assertEquals("mesh_occluded", occludedHit.get("artMeshId"));
        assertEquals(0.0, ((Number) occludedHit.get("effectiveAlpha")).doubleValue(), 0.0);
        assertEquals(2, ((Number) occludedHit.get("intersectingTriangleCount")).intValue());
    }

    @Test
    void pickWithDetachedParametersEvaluatesPoseWithoutMutatingLiveModel() {
        final AtomicInteger paramSetCalls = new AtomicInteger();
        final float[] liveParamValue = {0.0F};
        final dev.turboism.sdk.cubism.model.Parameter paramX =
                Fixture.proxy(dev.turboism.sdk.cubism.model.Parameter.class, (m, a) -> switch (m) {
                    case "id" -> new dev.turboism.sdk.cubism.id.ParameterId("ParamX");
                    case "guid" -> "guid-param-x";
                    case "name" -> "ParamX";
                    case "value", "getValue" -> liveParamValue[0];
                    case "defaultValue", "getDefaultValue" -> 0.0F;
                    case "minimum", "getMinimumValue" -> 0.0F;
                    case "maximum", "getMaximumValue" -> 1.0F;
                    case "repeat" -> Optional.of(false);
                    case "keyValues" -> Fixture.floatSeq(new float[] {0.0F, 1.0F});
                    case "bindings", "getParameterBindings" -> List.of();
                    case "setValue" -> {
                        paramSetCalls.incrementAndGet();
                        throw new AssertionError("render.pick with parameters must never mutate live Parameter");
                    }
                    default -> throw new AssertionError("Unexpected Parameter call: " + m);
                });

        final int[] texPixels = new int[16];
        java.util.Arrays.fill(texPixels, 0xFFFF4040);
        final TexturePixels redTex = new TexturePixels(4, 4, texPixels);

        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Axis axisX =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Axis(
                        "guid-param-x",
                        new dev.turboism.sdk.cubism.id.ParameterId("ParamX"),
                        0.0F,
                        0.0F,
                        1.0F,
                        List.of(0.0F, 1.0F));
        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form form0 =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form(
                        "f-0",
                        List.of(
                                new Point2(-1.0F, -1.0F),
                                new Point2(1.0F, -1.0F),
                                new Point2(1.0F, 1.0F),
                                new Point2(-1.0F, 1.0F)),
                        300,
                        Optional.of(1.0F));
        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form form1 =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form(
                        "f-1",
                        List.of(
                                new Point2(9.0F, -1.0F),
                                new Point2(11.0F, -1.0F),
                                new Point2(11.0F, 1.0F),
                                new Point2(9.0F, 1.0F)),
                        300,
                        Optional.of(1.0F));
        final dev.turboism.sdk.cubism.model.ArtMeshGeometry sourceGeom =
                new dev.turboism.sdk.cubism.model.ArtMeshGeometry(
                        List.of(
                                new Point2(-1.0F, -1.0F),
                                new Point2(1.0F, -1.0F),
                                new Point2(1.0F, 1.0F),
                                new Point2(-1.0F, 1.0F)),
                        List.of(
                                new Point2(0.0F, 0.0F),
                                new Point2(1.0F, 0.0F),
                                new Point2(1.0F, 1.0F),
                                new Point2(0.0F, 1.0F)),
                        List.of(0, 1, 2, 0, 2, 3));
        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot authoring =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot(
                        new ArtMeshId("mesh_slide"),
                        "src-slide",
                        sourceGeom,
                        List.of(axisX),
                        List.of(
                                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Cell(
                                        "f-0",
                                        List.of(new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate(
                                                "guid-param-x", 0.0F))),
                                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Cell(
                                        "f-1",
                                        List.of(new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate(
                                                "guid-param-x", 1.0F)))),
                        List.of(form0, form1),
                        List.of());

        final Drawable slideMesh = Fixture.proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId("mesh_slide");
            case "guid" -> "guid-mesh-slide";
            case "name" -> "Sliding Mesh";
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "drawOrder", "getDrawOrder" -> 300;
            case "getOpacity" -> 1.0F;
            case "visible", "visibleInHierarchy", "isVisible" -> true;
            case "blendMode" -> dev.turboism.sdk.cubism.model.BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of();
            case "invertedMask" -> false;
            case "texturePixels" -> Optional.of(redTex);
            case "vertexUvs" -> Fixture.floatSeq(new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F});
            case "indices", "getTriangleIndices" -> Fixture.intSeq(new int[] {0, 1, 2, 0, 2, 3});
            case "vertexPositions", "getVertexPositions" ->
                Fixture.floatSeq(new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F});
            case "authoringSnapshot" -> authoring;
            default -> throw new UnsupportedOperationException(m);
        });

        final CubismModel model = Fixture.proxy(CubismModel.class, (m, a) -> switch (m) {
            case "id" -> new ModelId("model-pose");
            case "parameters" -> Fixture.proxy(Parameters.class, (pm, pa) -> List.of(paramX));
            case "drawables" -> Fixture.proxy(Drawables.class, (dm, da) -> List.of(slideMesh));
            case "deformers" -> Fixture.proxy(Deformers.class, (dm, da) -> List.of());
            case "parts" -> Fixture.proxy(Parts.class, (pm, pa) -> List.of());
            case "aliases" -> Fixture.proxy(dev.turboism.sdk.cubism.model.Aliases.class, (am, aa) -> List.of());
            case "artPaths" -> Fixture.proxy(dev.turboism.sdk.cubism.model.ArtPaths.class, (am, aa) -> List.of());
            case "glues" -> Fixture.proxy(Glues.class, (gm, ga) -> List.of());
            case "textures" -> Fixture.proxy(ModelTextures.class, (tm, ta) -> List.of());
            default -> throw new UnsupportedOperationException(m);
        });
        final ModelSnapshot modelSnap =
                new ModelSnapshot("model-pose", "Model", List.of(), List.of(), List.of(), List.of());
        final DocumentSnapshot docSnap =
                new DocumentSnapshot("doc-pose", "Model", "Model.cmo3", Optional.empty(), Optional.of(modelSnap));
        final HistorySnapshot historySnap = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false, "doc-pose", "mgr-pose");
        final CubismFacade cubism = Fixture.proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "activeDocument", "activeModelDocument" -> Optional.of(docSnap);
            case "activeModel" -> Optional.of(modelSnap);
            case "model" -> Fixture.proxy(dev.turboism.sdk.cubism.model.CubismModelAccess.class, (mm, ma) -> model);
            case "history" ->
                Fixture.proxy(dev.turboism.sdk.cubism.history.CubismHistory.class, (hm, ha) -> historySnap);
            default -> throw new UnsupportedOperationException(m);
        });
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpRenderDomain renderDomain = new McpRenderDomain(cubism, execution);
        final McpToolCatalog tools = new McpVisualInspectDomain(cubism, execution, renderDomain).tools();

        // Baseline (live ParamX=0): x=10 misses
        final Map<String, Object> baselineRes =
                tools.call(McpVisualInspectDomain.PICK, Map.of("points", List.of(Map.of("x", 10.0, "y", 0.0))));
        assertEquals(false, baselineRes.get("isError"));
        final Map<?, ?> baselineBody = (Map<?, ?>) baselineRes.get("structuredContent");
        final Object baselinePoseHash = ((Map<?, ?>) baselineBody.get("state")).get("poseHash");
        assertEquals(
                0, ((Number) ((Map<?, ?>) ((List<?>) baselineBody.get("results")).get(0)).get("hitCount")).intValue());

        // Detached pose (ParamX=1.0): x=10 hits both point and rect without mutating live ParamX
        final Map<String, Object> posedRes = tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "points",
                        List.of(Map.of("x", 10.0, "y", 0.0)),
                        "rects",
                        List.of(Map.of("minX", 9.5, "minY", -0.5, "maxX", 10.5, "maxY", 0.5)),
                        "parameters",
                        Map.of("ParamX", 1.0)));
        assertEquals(false, posedRes.get("isError"), "Detached pose pick failed: " + posedRes);
        final Map<?, ?> posedBody = (Map<?, ?>) posedRes.get("structuredContent");
        final Object posedHash = ((Map<?, ?>) posedBody.get("state")).get("poseHash");
        assertFalse(baselinePoseHash.equals(posedHash), "poseHash must reflect detached parameter overrides");
        final List<?> pointHits = (List<?>) ((Map<?, ?>) ((List<?>) posedBody.get("results")).get(0)).get("hits");
        assertEquals(1, pointHits.size());
        assertEquals("mesh_slide", ((Map<?, ?>) pointHits.get(0)).get("artMeshId"));
        final List<?> rectHits = (List<?>) ((Map<?, ?>) ((List<?>) posedBody.get("rectResults")).get(0)).get("hits");
        assertEquals(1, rectHits.size());
        assertEquals("mesh_slide", ((Map<?, ?>) rectHits.get(0)).get("artMeshId"));
        assertEquals(0, paramSetCalls.get());
        assertEquals(0.0F, liveParamValue[0]);

        // Validation: unknown parameter and out-of-range parameter return errors
        final Map<String, Object> unknownParamRes = tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", List.of(Map.of("x", 0.0, "y", 0.0)), "parameters", Map.of("NoSuchParam", 0.5)));
        assertEquals(true, unknownParamRes.get("isError"));
        final Map<String, Object> outOfRangeRes = tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", List.of(Map.of("x", 0.0, "y", 0.0)), "parameters", Map.of("ParamX", 5.0)));
        assertEquals(true, outOfRangeRes.get("isError"));
    }

    @Test
    void pickPrefiltersMultiAtlasTargetsAndPreservesReferencedMasks() {
        final Fixture fixture = new Fixture();
        final TexturePixels opaqueTex = new TexturePixels(16, 16, new int[16 * 16]);
        Arrays.fill(opaqueTex.argb(), 0xFF44AA88);

        // Separate atlases for target, masks, unrelated mesh, and unrelated mesh's mask.
        fixture.atlasByMesh.put("mesh_target", "atlas-target");
        fixture.atlasByMesh.put("mask_visible", "atlas-mask-vis");
        fixture.atlasByMesh.put("mask_hidden", "atlas-mask-hid");
        fixture.atlasByMesh.put("mask_part", "atlas-mask-part");
        fixture.atlasByMesh.put("mesh_unrelated", "atlas-unrelated");
        fixture.atlasByMesh.put("mask_unrelated", "atlas-mask-unrelated");
        for (String id : List.of(
                "mesh_target", "mask_visible", "mask_hidden", "mask_part", "mesh_unrelated", "mask_unrelated")) {
            fixture.rasterByMesh.put(id, opaqueTex);
        }

        // Part with inherited clipping mask covering x in [-0.4, 0.8], y in [-0.4, 0.8].
        fixture.partMasksByPart.put("part_masked", List.of("mask_part"));
        fixture.parts.put("part_masked", fixture.part("part_masked", "Masked Part", "part_body"));

        final float[] uvs = new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F};
        final int[] quad = new int[] {0, 1, 2, 0, 2, 3};

        // Target covers [-1..1, -1..1] and is masked by mask_visible ([0..1, 0..1]),
        // mask_hidden ([-1..0, -1..0], hidden), and part_masked's mask_part ([-0.4..0.8, -0.4..0.8]).
        fixture.maskIdsByMesh.put("mesh_target", List.of(new ArtMeshId("mask_visible"), new ArtMeshId("mask_hidden")));
        fixture.drawables.put(
                "mesh_target",
                fixture.drawable(
                        "mesh_target",
                        "Target Mesh",
                        "arm_root",
                        "part_masked",
                        400,
                        1.0F,
                        true,
                        new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F},
                        uvs,
                        quad));
        fixture.drawables.put(
                "mask_visible",
                fixture.drawable(
                        "mask_visible",
                        "Visible Mask",
                        null,
                        "part_body",
                        350,
                        1.0F,
                        true,
                        new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F},
                        uvs,
                        quad));
        fixture.drawables.put(
                "mask_hidden",
                fixture.drawable(
                        "mask_hidden",
                        "Hidden Mask",
                        null,
                        "part_body",
                        340,
                        1.0F,
                        false,
                        new float[] {-1.0F, -1.0F, 0.0F, -1.0F, 0.0F, 0.0F, -1.0F, 0.0F},
                        uvs,
                        quad));
        fixture.drawables.put(
                "mask_part",
                fixture.drawable(
                        "mask_part",
                        "Part Mask",
                        null,
                        "part_body",
                        330,
                        1.0F,
                        true,
                        new float[] {-0.4F, -0.4F, 0.8F, -0.4F, 0.8F, 0.8F, -0.4F, 0.8F},
                        uvs,
                        quad));
        // Unrelated overlapping mesh on its own atlas referencing its own mask on another atlas.
        fixture.maskIdsByMesh.put("mesh_unrelated", List.of(new ArtMeshId("mask_unrelated")));
        fixture.drawables.put(
                "mesh_unrelated",
                fixture.drawable(
                        "mesh_unrelated",
                        "Unrelated Mesh",
                        "arm_root",
                        "part_body",
                        500,
                        1.0F,
                        true,
                        new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F},
                        uvs,
                        quad));
        fixture.drawables.put(
                "mask_unrelated",
                fixture.drawable(
                        "mask_unrelated",
                        "Unrelated Mask",
                        null,
                        "part_body",
                        510,
                        1.0F,
                        true,
                        new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F},
                        uvs,
                        quad));

        // Points:
        // (0.5, 0.5)   -> inside mask_visible (and mask_part) => hits mesh_target
        // (-0.5, -0.5) -> inside mask_hidden => hits mesh_target
        // (0.9, -0.9)  -> outside all masks of mesh_target => clipped (0 hits)
        final List<Map<String, Object>> points =
                List.of(Map.of("x", 0.5, "y", 0.5), Map.of("x", -0.5, "y", -0.5), Map.of("x", 0.9, "y", -0.9));

        fixture.resetTextureReads();
        final Map<String, Object> unfiltered =
                fixture.tools.call(McpVisualInspectDomain.PICK, Map.of("points", points, "coordinateSpace", "model"));
        assertEquals(false, unfiltered.get("isError"), unfiltered.toString());
        final Map<?, ?> unfilteredBody = (Map<?, ?>) unfiltered.get("structuredContent");

        fixture.resetTextureReads();
        final Map<String, Object> filtered = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", points, "coordinateSpace", "model", "targetIds", List.of("mesh_target")));
        assertEquals(false, filtered.get("isError"), filtered.toString());
        final Map<?, ?> filteredBody = (Map<?, ?>) filtered.get("structuredContent");

        // Non-target atlases (including unrelated mesh's mask and baseline atlas-0) must have 0 reads.
        assertEquals(0, fixture.textureReadsFor("mesh_unrelated"), "unrelated mesh atlas must not be read");
        assertEquals(0, fixture.textureReadsFor("mask_unrelated"), "unrelated mask atlas must not be read");
        assertEquals(
                0,
                fixture.textureReadsFor("mesh_upper") + fixture.textureReadsFor("mesh_hand"),
                "baseline non-target atlas-0 must not be read");
        assertEquals(1, fixture.textureReadsFor("mesh_target"), "target mesh atlas must be read once");
        assertEquals(1, fixture.textureReadsFor("mask_visible"), "visible referenced mask must be read");
        assertEquals(1, fixture.textureReadsFor("mask_hidden"), "hidden referenced mask must be read");
        assertEquals(1, fixture.textureReadsFor("mask_part"), "part-inherited referenced mask must be read");

        // evaluatedMeshCount must match unfiltered path.
        assertEquals(
                unfilteredBody.get("evaluatedMeshCount"),
                filteredBody.get("evaluatedMeshCount"),
                "evaluatedMeshCount must match unfiltered path");

        // Verify clipping mask hits: (0.5, 0.5) and (-0.5, -0.5) hit mesh_target; (0.9, -0.9) is clipped out.
        final List<?> filteredResults = (List<?>) filteredBody.get("results");
        final List<?> hitsAtVisibleMask = (List<?>) ((Map<?, ?>) filteredResults.get(0)).get("hits");
        final List<?> hitsAtHiddenMask = (List<?>) ((Map<?, ?>) filteredResults.get(1)).get("hits");
        final List<?> hitsOutsideMasks = (List<?>) ((Map<?, ?>) filteredResults.get(2)).get("hits");
        assertEquals(1, hitsAtVisibleMask.size());
        assertEquals("mesh_target", ((Map<?, ?>) hitsAtVisibleMask.get(0)).get("artMeshId"));
        assertEquals(1, hitsAtHiddenMask.size());
        assertEquals("mesh_target", ((Map<?, ?>) hitsAtHiddenMask.get(0)).get("artMeshId"));
        assertEquals(0, hitsOutsideMasks.size(), "point outside all masks must be clipped");

        // Filtered hits must match unfiltered hits filtered to mesh_target.
        final List<?> unfilteredResults = (List<?>) unfilteredBody.get("results");
        for (int i = 0; i < points.size(); i++) {
            final List<?> expectedHits = ((List<?>) ((Map<?, ?>) unfilteredResults.get(i)).get("hits"))
                    .stream()
                            .filter(h -> "mesh_target".equals(((Map<?, ?>) h).get("artMeshId")))
                            .toList();
            final List<?> actualHits = (List<?>) ((Map<?, ?>) filteredResults.get(i)).get("hits");
            assertEquals(expectedHits, actualHits, "point " + i + " hits must match unfiltered");
        }
    }

    @Test
    void pickPrefiltersExpandedDeformerPartAndAliasTargets() {
        final Fixture fixture = new Fixture();
        final TexturePixels otherTex = new TexturePixels(16, 16, new int[16 * 16]);
        Arrays.fill(otherTex.argb(), 0xFF2288CC);
        fixture.atlasByMesh.put("mesh_other", "atlas-other");
        fixture.rasterByMesh.put("mesh_other", otherTex);
        fixture.drawables.put(
                "mesh_other",
                fixture.drawable(
                        "mesh_other",
                        "Other Mesh",
                        null,
                        "part_body",
                        500,
                        1.0F,
                        true,
                        new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F},
                        new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F},
                        new int[] {0, 1, 2, 0, 2, 3}));
        // Empty part (no child drawables) to verify empty target expansion preserves unfiltered semantics.
        fixture.parts.put("part_empty", fixture.part("part_empty", "Empty Part", "part_body"));
        // Alias resolving to mesh_hand.
        fixture.aliases.add(Fixture.proxy(Alias.class, (m, a) -> switch (m) {
            case "id" -> new AliasId("alias_hand");
            case "name" -> "Hand Alias";
            case "referenceObject" -> Optional.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "mesh_hand"));
            default -> throw new UnsupportedOperationException(m);
        }));

        final List<Map<String, Object>> points = List.of(Map.of("x", 0.0, "y", 0.0));
        final Map<String, Object> unfiltered =
                fixture.tools.call(McpVisualInspectDomain.PICK, Map.of("points", points, "coordinateSpace", "model"));
        assertEquals(false, unfiltered.get("isError"));
        final Map<?, ?> unfilteredBody = (Map<?, ?>) unfiltered.get("structuredContent");
        final List<?> expectedHandHits = ((List<?>)
                        ((Map<?, ?>) ((List<?>) unfilteredBody.get("results")).get(0)).get("hits"))
                .stream()
                        .filter(h -> "mesh_hand".equals(((Map<?, ?>) h).get("artMeshId")))
                        .toList();

        // Deformer (hand_rot), Part (part_arm), and Alias (alias_hand) all expand to mesh_hand.
        for (String targetId : List.of("hand_rot", "part_arm", "alias_hand")) {
            fixture.resetTextureReads();
            final Map<String, Object> res = fixture.tools.call(
                    McpVisualInspectDomain.PICK,
                    Map.of("points", points, "coordinateSpace", "model", "targetIds", List.of(targetId)));
            assertEquals(false, res.get("isError"), "targetId=" + targetId + " failed: " + res);
            assertEquals(
                    0,
                    fixture.textureReadsFor("mesh_other"),
                    "unrelated atlas-other must not be read for targetId=" + targetId);
            final Map<?, ?> body = (Map<?, ?>) res.get("structuredContent");
            assertEquals(unfilteredBody.get("evaluatedMeshCount"), body.get("evaluatedMeshCount"));
            final List<?> actualHits = (List<?>) ((Map<?, ?>) ((List<?>) body.get("results")).get(0)).get("hits");
            assertEquals(expectedHandHits, actualHits, "hits must match unfiltered for targetId=" + targetId);
        }

        // Empty Part expansion must preserve unfiltered semantics (returns all overlapping hits).
        final Map<String, Object> emptyPartRes = fixture.tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", points, "coordinateSpace", "model", "targetIds", List.of("part_empty")));
        assertEquals(false, emptyPartRes.get("isError"));
        final Map<?, ?> emptyPartBody = (Map<?, ?>) emptyPartRes.get("structuredContent");
        assertEquals(unfilteredBody.get("results"), emptyPartBody.get("results"));
    }

    @Test
    void pickDetachedPosePrefiltersTargetsWithoutReadingUnrelatedAtlases() {
        final Parameter paramX = Fixture.proxy(Parameter.class, (m, a) -> switch (m) {
            case "id" -> new dev.turboism.sdk.cubism.id.ParameterId("ParamX");
            case "guid" -> "guid-param-x";
            case "name" -> "ParamX";
            case "value", "getValue" -> 0.0F;
            case "defaultValue", "getDefaultValue" -> 0.0F;
            case "minimum", "getMinimumValue" -> 0.0F;
            case "maximum", "getMaximumValue" -> 1.0F;
            case "repeat" -> Optional.of(false);
            case "keyValues" -> Fixture.floatSeq(new float[] {0.0F, 1.0F});
            case "bindings", "getParameterBindings" -> List.of();
            default -> throw new AssertionError("Unexpected Parameter call: " + m);
        });

        final int[] texPixels = new int[16];
        Arrays.fill(texPixels, 0xFFFF4040);
        final TexturePixels opaqueTex = new TexturePixels(4, 4, texPixels);
        final AtomicInteger targetTexReads = new AtomicInteger();
        final AtomicInteger maskTexReads = new AtomicInteger();
        final AtomicInteger unrelatedTexReads = new AtomicInteger();

        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Axis axisX =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Axis(
                        "guid-param-x",
                        new dev.turboism.sdk.cubism.id.ParameterId("ParamX"),
                        0.0F,
                        0.0F,
                        1.0F,
                        List.of(0.0F, 1.0F));
        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form form0 =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form(
                        "f-0",
                        List.of(
                                new Point2(-1.0F, -1.0F),
                                new Point2(1.0F, -1.0F),
                                new Point2(1.0F, 1.0F),
                                new Point2(-1.0F, 1.0F)),
                        300,
                        Optional.of(1.0F));
        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form form1 =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Form(
                        "f-1",
                        List.of(
                                new Point2(9.0F, -1.0F),
                                new Point2(11.0F, -1.0F),
                                new Point2(11.0F, 1.0F),
                                new Point2(9.0F, 1.0F)),
                        300,
                        Optional.of(1.0F));
        final dev.turboism.sdk.cubism.model.ArtMeshGeometry sourceGeom =
                new dev.turboism.sdk.cubism.model.ArtMeshGeometry(
                        List.of(
                                new Point2(-1.0F, -1.0F),
                                new Point2(1.0F, -1.0F),
                                new Point2(1.0F, 1.0F),
                                new Point2(-1.0F, 1.0F)),
                        List.of(
                                new Point2(0.0F, 0.0F),
                                new Point2(1.0F, 0.0F),
                                new Point2(1.0F, 1.0F),
                                new Point2(0.0F, 1.0F)),
                        List.of(0, 1, 2, 0, 2, 3));
        final dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot targetAuthoring =
                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot(
                        new ArtMeshId("mesh_target"),
                        "src-target",
                        sourceGeom,
                        List.of(axisX),
                        List.of(
                                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Cell(
                                        "f-0",
                                        List.of(new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate(
                                                "guid-param-x", 0.0F))),
                                new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Cell(
                                        "f-1",
                                        List.of(new dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot.Coordinate(
                                                "guid-param-x", 1.0F)))),
                        List.of(form0, form1),
                        List.of());

        final Drawable targetMesh = Fixture.proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId("mesh_target");
            case "guid" -> "guid-mesh-target";
            case "name" -> "Target Mesh";
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "drawOrder", "getDrawOrder" -> 300;
            case "getOpacity" -> 1.0F;
            case "visible", "visibleInHierarchy", "isVisible" -> true;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of(new ArtMeshId("mask_hidden"));
            case "invertedMask" -> false;
            case "texturePixels" -> {
                targetTexReads.incrementAndGet();
                yield Optional.of(opaqueTex);
            }
            case "vertexUvs" -> Fixture.floatSeq(new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F});
            case "indices", "getTriangleIndices" -> Fixture.intSeq(new int[] {0, 1, 2, 0, 2, 3});
            case "vertexPositions", "getVertexPositions" ->
                Fixture.floatSeq(new float[] {-1.0F, -1.0F, 1.0F, -1.0F, 1.0F, 1.0F, -1.0F, 1.0F});
            case "authoringSnapshot" -> targetAuthoring;
            default -> throw new UnsupportedOperationException(m);
        });

        // Hidden cross-atlas clipping mask covering x in [9.5..10.5], y in [-0.5..0.5].
        final Drawable hiddenMask = Fixture.proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId("mask_hidden");
            case "guid" -> "guid-mask-hidden";
            case "name" -> "Hidden Mask";
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "drawOrder", "getDrawOrder" -> 250;
            case "getOpacity" -> 1.0F;
            case "visible", "visibleInHierarchy", "isVisible" -> false;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of();
            case "invertedMask" -> false;
            case "texturePixels" -> {
                maskTexReads.incrementAndGet();
                yield Optional.of(opaqueTex);
            }
            case "vertexUvs" -> Fixture.floatSeq(new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F});
            case "indices", "getTriangleIndices" -> Fixture.intSeq(new int[] {0, 1, 2, 0, 2, 3});
            case "vertexPositions", "getVertexPositions" ->
                Fixture.floatSeq(new float[] {9.5F, -0.5F, 10.5F, -0.5F, 10.5F, 0.5F, 9.5F, 0.5F});
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(m);
        });

        // Unrelated visible mesh on a third atlas overlapping x=10.
        final Drawable unrelatedMesh = Fixture.proxy(Drawable.class, (m, a) -> switch (m) {
            case "id" -> new ArtMeshId("mesh_unrelated");
            case "guid" -> "guid-mesh-unrelated";
            case "name" -> "Unrelated Mesh";
            case "parentDeformerId" -> Optional.empty();
            case "parentPartId" -> Optional.empty();
            case "drawOrder", "getDrawOrder" -> 400;
            case "getOpacity" -> 1.0F;
            case "visible", "visibleInHierarchy", "isVisible" -> true;
            case "blendMode" -> BlendMode.NORMAL;
            case "multiplyColor", "screenColor" -> null;
            case "maskIds" -> List.of();
            case "invertedMask" -> false;
            case "texturePixels" -> {
                unrelatedTexReads.incrementAndGet();
                yield Optional.of(opaqueTex);
            }
            case "vertexUvs" -> Fixture.floatSeq(new float[] {0.0F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F, 1.0F});
            case "indices", "getTriangleIndices" -> Fixture.intSeq(new int[] {0, 1, 2, 0, 2, 3});
            case "vertexPositions", "getVertexPositions" ->
                Fixture.floatSeq(new float[] {9.0F, -1.0F, 11.0F, -1.0F, 11.0F, 1.0F, 9.0F, 1.0F});
            case "authoringSnapshot" -> null;
            default -> throw new UnsupportedOperationException(m);
        });

        final ModelTextures textures = Fixture.proxy(ModelTextures.class, (m, a) -> switch (m) {
            case "textureAtlases" -> List.of();
            case "textureInput" -> {
                final ArtMeshId id = (ArtMeshId) a[0];
                final String atlasId = "atlas-" + id.value();
                yield Optional.of(new ArtMeshTextureInput(
                        id,
                        new ModelId("model-pose-filter"),
                        1L,
                        ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                        Optional.empty(),
                        Optional.of(new TextureAtlasId(atlasId))));
            }
            case "textureInputs" -> {
                final Map<ArtMeshId, Optional<ArtMeshTextureInput>> result = new LinkedHashMap<>();
                for (final Object target : (Collection<?>) a[0]) {
                    final ArtMeshId id = (ArtMeshId) target;
                    final String atlasId = "atlas-" + id.value();
                    result.putIfAbsent(
                            id,
                            Optional.of(new ArtMeshTextureInput(
                                    id,
                                    new ModelId("model-pose-filter"),
                                    1L,
                                    ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                    Optional.empty(),
                                    Optional.of(new TextureAtlasId(atlasId)))));
                }
                yield result;
            }
            default -> throw new UnsupportedOperationException(m);
        });

        final CubismModel model = Fixture.proxy(CubismModel.class, (m, a) -> switch (m) {
            case "id" -> new ModelId("model-pose-filter");
            case "parameters" -> Fixture.proxy(Parameters.class, (pm, pa) -> List.of(paramX));
            case "drawables" ->
                Fixture.proxy(Drawables.class, (dm, da) -> List.of(targetMesh, hiddenMask, unrelatedMesh));
            case "deformers" -> Fixture.proxy(Deformers.class, (dm, da) -> List.of());
            case "parts" -> Fixture.proxy(Parts.class, (pm, pa) -> List.of());
            case "aliases" -> Fixture.proxy(Aliases.class, (am, aa) -> List.of());
            case "artPaths" -> Fixture.proxy(ArtPaths.class, (am, aa) -> List.of());
            case "glues" -> Fixture.proxy(Glues.class, (gm, ga) -> List.of());
            case "textures" -> textures;
            default -> throw new UnsupportedOperationException(m);
        });
        final ModelSnapshot modelSnap =
                new ModelSnapshot("model-pose-filter", "Model", List.of(), List.of(), List.of(), List.of());
        final DocumentSnapshot docSnap = new DocumentSnapshot(
                "doc-pose-filter", "Model", "Model.cmo3", Optional.empty(), Optional.of(modelSnap));
        final HistorySnapshot historySnap = new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE, 1, 1, 0, List.of(), false, false, "doc-pose-filter", "mgr");
        final CubismFacade cubism = Fixture.proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "activeDocument", "activeModelDocument" -> Optional.of(docSnap);
            case "activeModel" -> Optional.of(modelSnap);
            case "model" -> Fixture.proxy(CubismModelAccess.class, (mm, ma) -> model);
            case "history" ->
                Fixture.proxy(dev.turboism.sdk.cubism.history.CubismHistory.class, (hm, ha) -> historySnap);
            default -> throw new UnsupportedOperationException(m);
        });
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpRenderDomain renderDomain = new McpRenderDomain(cubism, execution);
        final McpToolCatalog tools = new McpVisualInspectDomain(cubism, execution, renderDomain).tools();

        // Point (10.0, 0.0) is inside mask_hidden; (9.2, 0.0) is outside mask_hidden.
        final List<Map<String, Object>> points = List.of(Map.of("x", 10.0, "y", 0.0), Map.of("x", 9.2, "y", 0.0));
        final List<Map<String, Object>> rects = List.of(Map.of("minX", 9.6, "minY", -0.4, "maxX", 10.4, "maxY", 0.4));

        // Baseline unfiltered detached pose pick.
        final Map<String, Object> unfiltered = tools.call(
                McpVisualInspectDomain.PICK,
                Map.of("points", points, "rects", rects, "parameters", Map.of("ParamX", 1.0)));
        assertEquals(false, unfiltered.get("isError"), unfiltered.toString());
        final Map<?, ?> unfilteredBody = (Map<?, ?>) unfiltered.get("structuredContent");
        assertEquals(1, unrelatedTexReads.get(), "unfiltered detached pick reads unrelated atlas");

        // Filtered detached pose pick with targetIds=["mesh_target"].
        targetTexReads.set(0);
        maskTexReads.set(0);
        unrelatedTexReads.set(0);
        final Map<String, Object> filtered = tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "points",
                        points,
                        "rects",
                        rects,
                        "parameters",
                        Map.of("ParamX", 1.0),
                        "targetIds",
                        List.of("mesh_target")));
        assertEquals(false, filtered.get("isError"), filtered.toString());
        final Map<?, ?> filteredBody = (Map<?, ?>) filtered.get("structuredContent");

        assertEquals(0, unrelatedTexReads.get(), "filtered detached pick must not read unrelated atlas");
        assertEquals(1, targetTexReads.get(), "target atlas must be read once");
        assertEquals(1, maskTexReads.get(), "referenced hidden mask atlas must be read once");
        assertEquals(unfilteredBody.get("state"), filteredBody.get("state"));
        assertEquals(
                unfilteredBody.get("evaluatedMeshCount"),
                filteredBody.get("evaluatedMeshCount"),
                "evaluatedMeshCount must match unfiltered detached pose pick");

        // Hits must match unfiltered detached pose pick filtered to mesh_target.
        final List<?> unfilteredResults = (List<?>) unfilteredBody.get("results");
        final List<?> filteredResults = (List<?>) filteredBody.get("results");
        for (int i = 0; i < points.size(); i++) {
            final List<?> expectedHits = ((List<?>) ((Map<?, ?>) unfilteredResults.get(i)).get("hits"))
                    .stream()
                            .filter(h -> "mesh_target".equals(((Map<?, ?>) h).get("artMeshId")))
                            .toList();
            final List<?> actualHits = (List<?>) ((Map<?, ?>) filteredResults.get(i)).get("hits");
            assertEquals(expectedHits, actualHits, "detached point " + i + " hits must match unfiltered");
        }
        final List<?> expectedRectHits = ((List<?>)
                        ((Map<?, ?>) ((List<?>) unfilteredBody.get("rectResults")).get(0)).get("hits"))
                .stream()
                        .filter(h -> "mesh_target".equals(((Map<?, ?>) h).get("artMeshId")))
                        .toList();
        final List<?> actualRectHits =
                (List<?>) ((Map<?, ?>) ((List<?>) filteredBody.get("rectResults")).get(0)).get("hits");
        assertEquals(expectedRectHits, actualRectHits, "detached rect hits must match unfiltered");

        // Unknown target ID must still fail cleanly in detached pose mode.
        final Map<String, Object> unknownTargetRes = tools.call(
                McpVisualInspectDomain.PICK,
                Map.of(
                        "points",
                        List.of(Map.of("x", 10.0, "y", 0.0)),
                        "parameters",
                        Map.of("ParamX", 1.0),
                        "targetIds",
                        List.of("no_such_mesh")));
        assertEquals(true, unknownTargetRes.get("isError"));
    }

    private static final class Fixture {
        final TexturePixels atlasRaster;
        final Map<String, Drawable> drawables = new LinkedHashMap<>();
        final Map<String, Deformer> deformers = new LinkedHashMap<>();
        final Map<String, Part> parts = new LinkedHashMap<>();
        final Map<String, AtomicInteger> textureReadCounts = new LinkedHashMap<>();
        final Map<String, String> atlasByMesh = new LinkedHashMap<>();
        final Map<String, TexturePixels> rasterByMesh = new LinkedHashMap<>();
        final Map<String, List<ArtMeshId>> maskIdsByMesh = new LinkedHashMap<>();
        final Map<String, Boolean> invertedMaskByMesh = new LinkedHashMap<>();
        final Map<String, List<String>> partMasksByPart = new LinkedHashMap<>();
        final List<Alias> aliases = new ArrayList<>();
        final List<Glue> glues = new ArrayList<>();
        Optional<String> glueProviderVersion = null;
        boolean throwUnsupportedOnProviderVersion = false;
        boolean enableTextureInput = true;
        List<AtlasTexture> atlases;
        final McpToolCatalog tools;

        Fixture() {
            final int size = 32;
            final int[] argb = new int[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    // Top-left corner (x < 4, y < 4) is transparent for alpha-picking tests;
                    // Left half = opaque red, right half = opaque blue.
                    if (x < 4 && y < 4) {
                        argb[y * size + x] = 0x00000000;
                    } else {
                        argb[y * size + x] = x < size / 2 ? 0xFFFF2020 : 0xFF2040FF;
                    }
                }
            }
            this.atlasRaster = new TexturePixels(size, size, argb);
            this.atlases = List.of(proxy(AtlasTexture.class, (m, a) -> switch (m) {
                case "id" -> new TextureAtlasId("atlas-0");
                case "name" -> "texture_00";
                case "width" -> size;
                case "height" -> size;
                case "atlasVersion" -> 1;
                case "modelImageCount" -> 2;
                default -> throw new AssertionError(m);
            }));

            parts.put("part_body", part("part_body", "Body", null));
            parts.put("part_arm", part("part_arm", "Arm", "part_body"));

            deformers.put("arm_root", deformer("arm_root", "Arm Root", null, "part_body", WarpDeformer.class));
            deformers.put(
                    "hand_rot", deformer("hand_rot", "Hand Rotation", "arm_root", "part_arm", RotationDeformer.class));

            // mesh_upper: covers [-1..1, -1..1], red left half of atlas, drawOrder 100
            drawables.put(
                    "mesh_upper",
                    drawable(
                            "mesh_upper",
                            "Upper Arm",
                            "arm_root",
                            "part_body",
                            100,
                            1.0F,
                            true,
                            new float[] {-1, -1, 1, -1, 1, 1, -1, 1},
                            new float[] {0.0F, 0.0F, 0.45F, 0.0F, 0.45F, 1.0F, 0.0F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));
            // mesh_hand: covers [-0.5..0.5, -0.5..0.5] overlapping center, blue right half of atlas, drawOrder 200
            drawables.put(
                    "mesh_hand",
                    drawable(
                            "mesh_hand",
                            "Hand",
                            "hand_rot",
                            "part_arm",
                            200,
                            1.0F,
                            true,
                            new float[] {-0.5F, -0.5F, 0.5F, -0.5F, 0.5F, 0.5F, -0.5F, 0.5F},
                            new float[] {0.55F, 0.0F, 1.0F, 0.0F, 1.0F, 1.0F, 0.55F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));
            // mesh_hidden: under arm_root but hidden
            drawables.put(
                    "mesh_hidden",
                    drawable(
                            "mesh_hidden",
                            "Hidden Sleeve",
                            "arm_root",
                            "part_body",
                            50,
                            1.0F,
                            false,
                            new float[] {-1, -1, 0, -1, 0, 0, -1, 0},
                            new float[] {0.0F, 0.0F, 0.45F, 0.0F, 0.45F, 1.0F, 0.0F, 1.0F},
                            new int[] {0, 1, 2, 0, 2, 3}));

            final ModelTextures textures = proxy(ModelTextures.class, (m, a) -> switch (m) {
                case "textureAtlases" -> atlases;
                case "textureInput" -> {
                    final ArtMeshId id = (ArtMeshId) a[0];
                    if (!enableTextureInput || atlases.isEmpty()) {
                        yield Optional.empty();
                    }
                    final String atlasId = atlasByMesh.getOrDefault(id.value(), "atlas-0");
                    yield Optional.of(new ArtMeshTextureInput(
                            id,
                            new ModelId("model"),
                            1L,
                            ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                            Optional.empty(),
                            Optional.of(new TextureAtlasId(atlasId))));
                }
                case "textureInputs" -> {
                    final Map<ArtMeshId, Optional<ArtMeshTextureInput>> result = new LinkedHashMap<>();
                    for (final Object target : (Collection<?>) a[0]) {
                        final ArtMeshId id = (ArtMeshId) target;
                        final Optional<ArtMeshTextureInput> entry = !enableTextureInput || atlases.isEmpty()
                                ? Optional.empty()
                                : Optional.of(new ArtMeshTextureInput(
                                        id,
                                        new ModelId("model"),
                                        1L,
                                        ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                        Optional.empty(),
                                        Optional.of(
                                                new TextureAtlasId(atlasByMesh.getOrDefault(id.value(), "atlas-0")))));
                        result.putIfAbsent(id, entry);
                    }
                    yield result;
                }
                default -> throw new AssertionError("Unexpected ModelTextures call: " + m);
            });

            final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
                case "id" -> new ModelId("model");
                case "parameters" -> proxy(Parameters.class, (pm, pa) -> List.of());
                case "textures" -> textures;
                case "parts" ->
                    proxy(Parts.class, (pm, pa) -> switch (pm) {
                        case "all" -> List.copyOf(parts.values());
                        case "find" -> {
                            final Part found = parts.get(((PartId) pa[0]).value());
                            if (found == null) throw new NoSuchElementException("missing part");
                            yield found;
                        }
                        default -> throw new AssertionError(pm);
                    });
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
                case "deformers" ->
                    proxy(Deformers.class, (dm, da) -> switch (dm) {
                        case "all" -> List.copyOf(deformers.values());
                        case "find" -> {
                            final Deformer found = deformers.get(((DeformerId) da[0]).value());
                            if (found == null) throw new NoSuchElementException("missing deformer");
                            yield found;
                        }
                        default -> throw new AssertionError(dm);
                    });
                case "aliases" -> proxy(dev.turboism.sdk.cubism.model.Aliases.class, (am, aa) -> List.copyOf(aliases));
                case "artPaths" -> proxy(dev.turboism.sdk.cubism.model.ArtPaths.class, (am, aa) -> List.of());
                case "glues" -> {
                    if (glueProviderVersion == null) {
                        throw new AssertionError("Unexpected CubismModel.glues() call when weight overlays disabled");
                    }
                    yield proxy(Glues.class, (gm, ga) -> switch (gm) {
                        case "providerVersion" -> {
                            if (throwUnsupportedOnProviderVersion) {
                                throw new UnsupportedOperationException("providerVersion unsupported");
                            }
                            yield glueProviderVersion;
                        }
                        case "all" -> List.copyOf(glues);
                        default -> throw new AssertionError("Unexpected Glues call: " + gm);
                    });
                }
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

        Glue glue(
                final String id,
                final String name,
                final float intensity,
                final String drawableAId,
                final String drawableBId,
                final List<GlueVertexBinding> bindings) {
            return proxy(Glue.class, (m, a) -> switch (m) {
                case "id" -> new GlueId(id);
                case "name" -> name;
                case "intensity" -> intensity;
                case "drawableAId" -> new ArtMeshId(drawableAId);
                case "drawableBId" -> new ArtMeshId(drawableBId);
                case "vertexBindings" -> List.copyOf(bindings);
                default -> throw new AssertionError("Unexpected Glue call: " + m);
            });
        }

        private Part part(final String id, final String name, final String parentId) {
            return proxy(Part.class, (m, a) -> switch (m) {
                case "id" -> new PartId(id);
                case "name" -> name;
                case "parentId", "parentPartId" ->
                    parentId == null ? Optional.empty() : Optional.of(new PartId(parentId));
                case "visible", "visibleInHierarchy" -> true;
                case "getOpacity" -> 1.0F;
                case "multiplyColor", "screenColor" -> null;
                case "maskIds" ->
                    partMasksByPart.getOrDefault(id, List.of()).stream()
                            .map(ArtMeshId::new)
                            .toList();
                case "invertClippingMask" -> false;
                default -> throw new AssertionError("Unexpected Part call: " + m);
            });
        }

        private Deformer deformer(
                final String id,
                final String name,
                final String parentId,
                final String parentPartId,
                final Class<? extends Deformer> type) {
            return proxy(type, (m, a) -> switch (m) {
                case "id" -> new DeformerId(id);
                case "name" -> name;
                case "parentDeformerId" -> parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                case "parentPartId" -> parentPartId == null ? Optional.empty() : Optional.of(new PartId(parentPartId));
                case "visible", "visibleInHierarchy" -> true;
                case "evaluationSnapshot" -> {
                    if (type == WarpDeformer.class) {
                        final List<Point2> pts = List.of(
                                new Point2(-1.1F, -1.1F),
                                new Point2(1.1F, -1.1F),
                                new Point2(-1.1F, 1.1F),
                                new Point2(1.1F, 1.1F));
                        yield new WarpEvaluationSnapshot(
                                new DeformerId(id),
                                "guid-" + id,
                                1,
                                1,
                                false,
                                pts,
                                pts,
                                Optional.empty(),
                                false,
                                true,
                                false,
                                false);
                    }
                    final RotationDeformerForm form = new RotationDeformerForm(25.0F, 0.0F, 0.0F, 1.0F, false, false);
                    yield new RotationEvaluationSnapshot(
                            new DeformerId(id),
                            "guid-" + id,
                            0.0F,
                            form,
                            form,
                            Optional.empty(),
                            false,
                            true,
                            false,
                            false);
                }
                default -> throw new AssertionError("Unexpected Deformer call: " + m);
            });
        }

        private Drawable drawable(
                final String id,
                final String name,
                final String parentDeformerId,
                final String parentPartId,
                final int drawOrder,
                final float opacity,
                final boolean visible,
                final float[] positions,
                final float[] uvs,
                final int[] indices) {
            return drawableWithForms(
                    id,
                    name,
                    parentDeformerId,
                    parentPartId,
                    drawOrder,
                    opacity,
                    visible,
                    positions,
                    positions,
                    positions,
                    uvs,
                    indices);
        }

        Drawable drawableWithForms(
                final String id,
                final String name,
                final String parentDeformerId,
                final String parentPartId,
                final int drawOrder,
                final float opacity,
                final boolean visible,
                final float[] vertexPositions,
                final float[] evaluatedPositions,
                final float[] restPositions,
                final float[] uvs,
                final int[] indices) {
            final List<Point2> restPoints = toPoints(restPositions);
            final List<Point2> evalPoints = toPoints(evaluatedPositions);
            final List<Point2> uvPoints = toPoints(uvs);
            final List<Integer> idxList = Arrays.stream(indices).boxed().toList();
            final ArtMeshGeometry restGeometry = new ArtMeshGeometry(restPoints, uvPoints, idxList);
            final ArtMeshAuthoringSnapshot authoringSnapshot = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "guid-" + id, restGeometry, List.of(), List.of(), List.of(), List.of());
            final ArtMeshEvaluationSnapshot.ParameterState emptyParams =
                    new ArtMeshEvaluationSnapshot.ParameterState(0, List.of());
            final ArtMeshEvaluationSnapshot evaluationSnapshot = new ArtMeshEvaluationSnapshot(
                    new ArtMeshId(id),
                    "guid-" + id,
                    Optional.of(new ArtMeshEvaluationSnapshot.Form(evalPoints, drawOrder, "CANVAS", true)),
                    emptyParams,
                    emptyParams,
                    0L);
            return proxy(Drawable.class, (m, a) -> switch (m) {
                case "id" -> new ArtMeshId(id);
                case "name" -> name;
                case "guid" -> "guid-" + id;
                case "parentDeformerId" ->
                    parentDeformerId == null ? Optional.empty() : Optional.of(new DeformerId(parentDeformerId));
                case "parentPartId" -> parentPartId == null ? Optional.empty() : Optional.of(new PartId(parentPartId));
                case "drawOrder" -> drawOrder;
                case "getOpacity" -> opacity;
                case "visible", "visibleInHierarchy" -> visible;
                case "blendMode" -> BlendMode.NORMAL;
                case "multiplyColor" -> new Color(1, 1, 1, 1);
                case "screenColor" -> new Color(0, 0, 0, 1);
                case "maskIds" -> maskIdsByMesh.getOrDefault(id, List.of());
                case "invertedMask" -> invertedMaskByMesh.getOrDefault(id, false);
                case "textureIndex" -> 0;
                case "texturePixels" -> {
                    textureReadCounts
                            .computeIfAbsent(id, k -> new AtomicInteger())
                            .incrementAndGet();
                    yield Optional.of(rasterByMesh.getOrDefault(id, atlasRaster));
                }
                case "vertexPositions" -> floatSeq(vertexPositions);
                case "vertexUvs" -> floatSeq(uvs);
                case "indices" -> intSeq(indices);
                case "geometry" -> restGeometry;
                case "authoringSnapshot" -> authoringSnapshot;
                case "evaluationSnapshot" -> evaluationSnapshot;
                default -> throw new AssertionError("Unexpected Drawable call: " + m);
            });
        }

        int textureReadsFor(final String meshId) {
            final AtomicInteger counter = textureReadCounts.get(meshId);
            return counter == null ? 0 : counter.get();
        }

        void resetTextureReads() {
            textureReadCounts.values().forEach(counter -> counter.set(0));
        }

        private static List<Point2> toPoints(final float[] coords) {
            final List<Point2> list = new ArrayList<>(coords.length / 2);
            for (int i = 0; i + 1 < coords.length; i += 2) {
                list.add(new Point2(coords[i], coords[i + 1]));
            }
            return list;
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

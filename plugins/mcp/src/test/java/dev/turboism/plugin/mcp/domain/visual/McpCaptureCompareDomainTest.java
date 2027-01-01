package dev.turboism.plugin.mcp.domain.visual;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpCaptureCompareDomainTest {

    private static final String SESSION = "compare-session-1";

    private static McpMeshRasterizer.ViewTransform transform(
            final int width,
            final int height,
            final double minX,
            final double minY,
            final double maxX,
            final double maxY) {
        final double scale = width / (maxX - minX);
        return new McpMeshRasterizer.ViewTransform(
                scale,
                0.0,
                0.0,
                minX,
                maxX,
                minY,
                maxY,
                new McpMeshRasterizer.ModelRoi(minX, minY, maxX, maxY),
                width,
                height);
    }

    private static McpCaptureStore.StoredCapture capture(
            final String id,
            final String sourceTool,
            final int width,
            final int height,
            final String pixelCoordinates,
            final String alphaMode,
            final McpMeshRasterizer.ViewTransform transform,
            final boolean overlaysStripped,
            final int[] pixels) {
        return McpCaptureStore.ofCleanArgb(
                id,
                "2026-01-01T00:00:00Z",
                sourceTool,
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "historyGeneration", 1,
                        "historyRevision", 1,
                        "poseHash", "pose-hash-1"),
                width,
                height,
                pixelCoordinates,
                alphaMode,
                transform,
                overlaysStripped,
                pixels);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> response) {
        return (Map<String, Object>) response.get("structuredContent");
    }

    @SuppressWarnings("unchecked")
    private static String errorCode(final Map<String, Object> response) {
        return (String) ((Map<String, Object>) structured(response).get("error")).get("code");
    }

    private static Map<String, Object> callAsSession(
            final String sessionId, final McpToolCatalog catalog, final String tool, final Map<String, Object> args) {
        return McpRequestRegistry.inSession(sessionId, () -> catalog.call(tool, args));
    }

    @Test
    void comparesColorAndAlphaChannelsWithRegionAndVisibleRunsAndDiffImage() throws Exception {
        final McpCaptureStore store = new McpCaptureStore();
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpToolCatalog catalog = new McpCaptureCompareDomain(execution, store).tools();

        final int w = 8;
        final int h = 8;
        final int[] base = new int[w * h];
        Arrays.fill(base, 0xFF404040);
        final int[] cand = base.clone();
        // Pixel (2, 2): color change only (alpha unchanged) -> inside region [1, 1, 5, 5] and visibleRuns
        cand[2 * w + 2] = 0xFFFF4040;
        // Pixel (3, 2): premultiplied alpha-only change (pure black RGB=0 -> premultiplied RGB stays 0) -> inside
        base[2 * w + 3] = 0xFF000000;
        cand[2 * w + 3] = 0x40000000;
        // Pixel (6, 6): both color and alpha change -> outside region and visibleRuns
        cand[6 * w + 6] = 0x8020F020;

        final McpMeshRasterizer.ViewTransform xf = transform(w, h, 0.0, 0.0, 100.0, 100.0);
        store.put(
                SESSION,
                capture(
                        "base-1",
                        McpVisualInspectDomain.INSPECT,
                        w,
                        h,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xf,
                        false,
                        base));
        store.put(
                SESSION,
                capture(
                        "cand-1",
                        McpPoseGridDomain.SCAN,
                        w,
                        h,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xf,
                        true,
                        cand));

        final Map<String, Object> args = new LinkedHashMap<>();
        args.put("baselineCaptureId", "base-1");
        args.put("candidateCaptureId", "cand-1");
        args.put("tolerance", 4);
        args.put("region", List.of(1, 1, 5, 5));
        args.put("visibleRuns", List.of(List.of(2, 2, 4)));
        args.put("includeDiffImage", true);

        final Map<String, Object> response = callAsSession(SESSION, catalog, McpCaptureCompareDomain.COMPARE, args);
        assertEquals(Boolean.FALSE, response.get("isError"), response.toString());
        final Map<String, Object> out = structured(response);
        assertEquals(Boolean.TRUE, out.get("ok"));
        assertEquals(64, out.get("totalPixels"));
        assertEquals(3, out.get("changedPixels"));
        assertEquals(2, out.get("colorChangedPixels"));
        assertEquals(2, out.get("alphaChangedPixels"));
        assertEquals(2, out.get("insideChangedPixels"));
        assertEquals(1, out.get("outsideChangedPixels"));
        assertEquals(List.of(2, 2, 7, 7), out.get("changeBounds"));

        // Verify diff highlight PNG block is attached
        final List<?> content = (List<?>) response.get("content");
        assertEquals(2, content.size());
        final Map<?, ?> imageBlock = (Map<?, ?>) content.get(1);
        assertEquals("image", imageBlock.get("type"));
        assertEquals("image/png", imageBlock.get("mimeType"));
        final BufferedImage diffImg =
                ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode((String) imageBlock.get("data"))));
        assertEquals(w, diffImg.getWidth());
        assertEquals(h, diffImg.getHeight());
        // Verify highlight colors: inside RGB (cyan), inside alpha-only (yellow), outside RGB+alpha (red)
        assertEquals(0xFF00E5FF, diffImg.getRGB(2, 2));
        assertEquals(0xFFFFD600, diffImg.getRGB(3, 2));
        assertEquals(0xFFFF1744, diffImg.getRGB(6, 6));
    }

    @Test
    void returnsDeterministicRegistrationMismatchOnTransformDimensionOrAlphaModeDifferences() {
        final McpCaptureStore store = new McpCaptureStore();
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpToolCatalog catalog = new McpCaptureCompareDomain(execution, store).tools();

        final int[] pixels8 = new int[64];
        final int[] pixels4 = new int[16];
        final McpMeshRasterizer.ViewTransform xfA = transform(8, 8, 0.0, 0.0, 100.0, 100.0);
        final McpMeshRasterizer.ViewTransform xfB = transform(8, 8, 10.0, 0.0, 110.0, 100.0);
        final McpMeshRasterizer.ViewTransform xf4 = transform(4, 4, 0.0, 0.0, 100.0, 100.0);

        store.put(
                SESSION,
                capture(
                        "a",
                        McpVisualInspectDomain.INSPECT,
                        8,
                        8,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xfA,
                        false,
                        pixels8));
        store.put(
                SESSION,
                capture(
                        "b-transform",
                        McpVisualInspectDomain.INSPECT,
                        8,
                        8,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xfB,
                        false,
                        pixels8));
        store.put(
                SESSION,
                capture(
                        "b-dim",
                        McpVisualInspectDomain.INSPECT,
                        4,
                        4,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xf4,
                        false,
                        pixels4));
        store.put(
                SESSION,
                capture(
                        "b-alpha",
                        McpVisualInspectDomain.INSPECT,
                        8,
                        8,
                        "origin-top-left,x-right,y-down",
                        "premultiplied_argb",
                        xfA,
                        false,
                        pixels8));

        for (String candidate : List.of("b-transform", "b-dim", "b-alpha")) {
            final Map<String, Object> response = callAsSession(
                    SESSION,
                    catalog,
                    McpCaptureCompareDomain.COMPARE,
                    Map.of("baselineCaptureId", "a", "candidateCaptureId", candidate));
            assertEquals(Boolean.TRUE, response.get("isError"), "Expected mismatch for " + candidate);
            assertEquals(
                    "REGISTRATION_MISMATCH", errorCode(response), "Expected REGISTRATION_MISMATCH for " + candidate);
        }
    }

    @Test
    void releaseCaptureRemovesRetainedEntryAndSubsequentCompareReturnsUnknownCapture() {
        final McpCaptureStore store = new McpCaptureStore();
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpToolCatalog catalog = new McpCaptureCompareDomain(execution, store).tools();

        final int[] pixels = new int[16];
        final McpMeshRasterizer.ViewTransform xf = transform(4, 4, 0.0, 0.0, 100.0, 100.0);
        store.put(
                SESSION,
                capture(
                        "c1",
                        McpVisualInspectDomain.INSPECT,
                        4,
                        4,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xf,
                        false,
                        pixels));
        store.put(
                SESSION,
                capture(
                        "c2",
                        McpVisualInspectDomain.INSPECT,
                        4,
                        4,
                        "origin-top-left,x-right,y-down",
                        McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                        xf,
                        false,
                        pixels));

        final Map<String, Object> rel =
                callAsSession(SESSION, catalog, McpCaptureCompareDomain.RELEASE_CAPTURE, Map.of("captureId", "c2"));
        assertEquals(Boolean.FALSE, rel.get("isError"));
        assertEquals(1, structured(rel).get("releasedCount"));
        assertEquals(1, structured(rel).get("remainingCount"));

        final Map<String, Object> cmp = callAsSession(
                SESSION,
                catalog,
                McpCaptureCompareDomain.COMPARE,
                Map.of("baselineCaptureId", "c1", "candidateCaptureId", "c2"));
        assertEquals(Boolean.TRUE, cmp.get("isError"));
        assertEquals("CAPTURE_NOT_FOUND", errorCode(cmp));
    }
}

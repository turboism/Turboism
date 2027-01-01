package dev.turboism.plugin.mcp.domain.visual;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dMesh;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dRenderer;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpPoseGridDomainTest {
    @Test
    void interpolationFindsAnInteriorFlashAndPreservesTheCompositeAndBindingKeys() throws Exception {
        var f = new Fixture();
        f.useSyntheticRenderer = true;
        f.flash = true;
        var args = Map.<String, Object>of(
                "parameterId",
                "X",
                "fixedParameters",
                Map.of("Y", 0.75),
                "width",
                16,
                "height",
                12,
                "operationId",
                "blink",
                "output",
                List.of("contact_sheet", "frames", "gif"),
                "region",
                Map.of("mode", "affected_region", "paddingRatio", 0));
        var response = f.call(McpInterpolationSchemas.TOOL, args);
        var meta = output(response);
        assertEquals(true, meta.get("ok"), meta::toString);
        assertEquals(true, meta.get("parametersRestored"));
        assertEquals(McpSoftwarePoseEvaluator.RENDERER_ID, meta.get("renderer"));
        assertNull(meta.get("receipt"));
        assertNull(meta.get("transactionOutcome"));
        assertEquals(Map.of("x", 4, "y", 3, "width", 4, "height", 3), meta.get("crop"));
        assertEquals(9, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertEquals(2L, f.revision);
        assertEquals(
                List.of(-1f, -.75f, -.5f, -.25f, 0f, .25f, .5f, .75f, 1f),
                f.renderedValues.stream().map(p -> p.get(0)).toList());
        assertTrue(f.renderedValues.stream().allMatch(p -> p.get(1) == .75f));
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
        var blocks = (List<?>) response.get("content");
        assertEquals(12, blocks.size());
        var png = ImageIO.read(new ByteArrayInputStream(bytes(blocks.get(4))));
        assertEquals(0xffffffff, png.getRGB(0, 0));
        assertEquals(0xff123456, png.getRGB(1, 1));
        assertEquals("image/gif", ((Map<?, ?>) blocks.get(11)).get("mimeType"));
        try (var source = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes(blocks.get(11))))) {
            var reader = ImageIO.getImageReaders(source).next();
            try {
                reader.setInput(source);
                assertEquals(9, reader.getNumImages(true));
                assertEquals(4, reader.getWidth(0));
            } finally {
                reader.dispose();
            }
        }
        assertEquals(
                "RELEASED", output(f.call(McpInterpolationSchemas.TOOL, args)).get("evidence"));
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
    }

    @Test
    void changedPixelsRetainTheSameLocationsBeforeAndDuringAFlash() throws Exception {
        var f = new Fixture();
        f.useSyntheticRenderer = true;
        f.flash = true;
        var response = f.call(
                McpInterpolationSchemas.TOOL,
                Map.of(
                        "parameterId",
                        "X",
                        "operationId",
                        "changes",
                        "width",
                        16,
                        "height",
                        12,
                        "output",
                        List.of("frames"),
                        "region",
                        Map.of("mode", "changed_pixels", "paddingRatio", 0)));
        var blocks = (List<?>) response.get("content");
        var before = ImageIO.read(new ByteArrayInputStream(bytes(blocks.get(1))));
        var flash = ImageIO.read(new ByteArrayInputStream(bytes(blocks.get(3))));
        assertEquals(0xff123456, before.getRGB(0, 0));
        assertEquals(0xffffffff, flash.getRGB(0, 0));
        assertEquals(0, flash.getRGB(1, 1));
        assertEquals(0, before.getRGB(1, 1));
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
    }

    private static byte[] bytes(Object block) {
        return Base64.getDecoder().decode((String) ((Map<?, ?>) block).get("data"));
    }

    @Test
    void interpolationSeparatesMatrixNeighborsAndRefinesInPlaybackOrder() {
        var f = new Fixture();
        f.useSyntheticRenderer = true;
        var matrix = output(f.call(
                McpInterpolationSchemas.TOOL,
                Map.of(
                        "parameterId",
                        "X",
                        "secondaryParameterId",
                        "Y",
                        "width",
                        8,
                        "height",
                        8,
                        "sampling",
                        Map.of("mode", "matrix", "count", 5))));
        assertEquals(true, matrix.get("ok"), matrix::toString);
        assertEquals(McpSoftwarePoseEvaluator.RENDERER_ID, matrix.get("renderer"));
        assertEquals(25, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertEquals(40, ((List<?>) matrix.get("intervals")).size());
        var path = output(f.call(
                McpInterpolationSchemas.TOOL,
                Map.of(
                        "parameterId",
                        "X",
                        "secondaryParameterId",
                        "Y",
                        "width",
                        8,
                        "height",
                        8,
                        "sampling",
                        Map.of("mode", "path", "count", 3, "refine", 1, "secondaryFrom", 1, "secondaryTo", -1))));
        assertEquals(true, path.get("ok"), path::toString);
        var row = (Map<?, ?>) ((List<?>) path.get("samples")).get(1);
        assertEquals(true, row.get("refined"));
        assertEquals(List.of(-.5f, .5f), row.get("values"));
        assertEquals(29, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
    }

    @Test
    void interpolationRejectsConflictsAndExcessPixelsAndHandlesRenderFailureWithZeroMutations() {
        var f = new Fixture();
        f.useSyntheticRenderer = true;
        for (var invalid : List.of(
                Map.<String, Object>of("parameterId", "X", "fixedParameters", Map.of("X", 0)),
                Map.<String, Object>of("parameterId", "X", "width", 1024, "height", 1024))) {
            assertEquals("INVALID_ARGUMENT", error(f.call(McpInterpolationSchemas.TOOL, invalid)));
        }
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        f.failRender = 2;
        var failed = output(f.call(McpInterpolationSchemas.TOOL, Map.of("parameterId", "X", "width", 8, "height", 8)));
        assertEquals(false, failed.get("ok"));
        assertEquals(true, failed.get("parametersRestored"));
        assertNull(failed.get("transactionOutcome"));
        assertNull(failed.get("receipt"));
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
    }

    @Test
    void ninePosesReturnNineRealPngsFromSoftwareEvaluatorWithZeroMutationsAndNoUndoEntry() throws Exception {
        var f = new Fixture();
        var request = f.request("nine", f.grid());
        request.put("width", 16);
        request.put("height", 16);
        request.put("autoRelease", false);
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var output = output(response);
        assertEquals("COMPLETED", output.get("outcome"), output.toString());
        assertEquals(true, output.get("parametersRestored"));
        assertEquals(McpSoftwarePoseEvaluator.RENDERER_ID, output.get("renderer"));
        assertEquals(List.of(), output.get("diagnostics"));
        assertEquals(0, f.transactions, "Detached pose_grid must never open an authoring transaction");
        assertEquals(0, f.writes, "Detached pose_grid must never call Parameter.setValue");
        assertEquals(2L, f.revision, "Detached pose_grid must never increment history revision");
        assertEquals(9, f.renders);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
        assertNull(output.get("receipt"));
        assertNull(output.get("transactionOutcome"));
        assertNull(output.get("diagnosticId"));
        var frames = (List<?>) output.get("frames");
        var contents = (List<?>) response.get("content");
        assertEquals(9, frames.size());
        assertEquals(10, contents.size());
        var hashes = new HashSet<Object>();
        for (int i = 0; i < frames.size(); i++) {
            var frame = (Map<?, ?>) frames.get(i);
            assertEquals(i, ((Number) frame.get("index")).intValue());
            assertEquals(i + 1, ((Number) frame.get("imageContentIndex")).intValue());
            hashes.add(frame.get("sha256"));
            var image = (Map<?, ?>) contents.get(i + 1);
            assertEquals("image", image.get("type"));
            var png = Base64.getDecoder().decode((String) image.get("data"));
            var raster = ImageIO.read(new ByteArrayInputStream(png));
            assertNotNull(raster);
            assertEquals(16, raster.getWidth());
            assertEquals(16, raster.getHeight());
            assertNotNull(((Map<?, ?>) frame.get("state")).get("poseHash"));
        }
        assertEquals(9, hashes.size(), "Each distinct (X,Y) pose must produce a distinct rasterized PNG");
        assertEquals(response, f.call(McpPoseGridDomain.SCAN, request));
        assertEquals(9, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
    }

    @Test
    void offUiThreadEvaluationNeverMutatesLiveParametersObservedOnUiThread() throws Exception {
        ExecutorService uiExecutor = Executors.newSingleThreadExecutor(r -> new Thread(r, "test-ui-thread"));
        try {
            var uiThreadId =
                    uiExecutor.submit(() -> Thread.currentThread().getId()).get();
            UiScheduler uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(Runnable work) {
                    var future = uiExecutor.submit(work);
                    return () -> future.cancel(false);
                }

                @Override
                public Registration runOnUiThreadLater(Runnable work, Duration delay) {
                    throw new UnsupportedOperationException("delay not supported");
                }
            };
            var f = new Fixture(new McpExecutionBridge(uiScheduler));
            var computeRanOffUi = new AtomicBoolean(true);
            var uiObservedUnchanged = new AtomicBoolean(true);
            var observations = new AtomicInteger();
            f.duringRender = () -> {
                if (Thread.currentThread().getId() == uiThreadId) {
                    computeRanOffUi.set(false);
                }
                try {
                    float[] observed = uiExecutor
                            .submit(() -> new float[] {f.x.getValue(), f.y.getValue()})
                            .get(5, TimeUnit.SECONDS);
                    observations.incrementAndGet();
                    if (observed[0] != 0.2F || observed[1] != 0.4F) {
                        uiObservedUnchanged.set(false);
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            };
            var response = f.call(McpPoseGridDomain.SCAN, f.request("off-ui", f.grid()));
            var out = output(response);
            assertEquals("COMPLETED", out.get("outcome"), out.toString());
            assertTrue(computeRanOffUi.get(), "Pose evaluation and rasterization must run off the UI thread");
            assertTrue(uiObservedUnchanged.get(), "Live parameters on UI thread must never move during pose scan");
            assertEquals(9, observations.get());
            assertEquals(0, f.transactions);
            assertEquals(0, f.writes);
            assertEquals(2L, f.revision);
        } finally {
            uiExecutor.shutdownNow();
        }
    }

    @Test
    void defaultAutoReleaseSupportsConsecutiveScansAndMapSyntaxWithoutBoilerplate() {
        var f = new Fixture();
        for (int i = 0; i < 6; i++) {
            var response = f.call(
                    McpPoseGridDomain.SCAN,
                    Map.of(
                            "width",
                            8,
                            "height",
                            8,
                            "poses",
                            List.of(Map.of("label", "turn-" + i, "values", Map.of("X", 1F, "Y", -1F)))));
            assertEquals("COMPLETED", output(response).get("outcome"), response.toString());
            assertEquals(2, ((List<?>) response.get("content")).size());
        }
        assertEquals(6, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void partialPoseDefinitionsAreRelativeToOriginalBaselineNotPreviousPose() {
        var f = new Fixture();
        var poses = List.of(pose("x-only", Map.of("X", 1F)), pose("y-only", Map.of("Y", -1F)));
        var result = output(f.call(McpPoseGridDomain.SCAN, f.request("partial", poses)));
        assertEquals("COMPLETED", result.get("outcome"));
        assertEquals(List.of(List.of(1F, .4F), List.of(.2F, -1F)), f.renderedValues);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void renderFailureReturnsPartialEvidenceWithoutMutatingParameters() {
        var f = new Fixture();
        f.failRender = 2;
        var response = f.call(McpPoseGridDomain.SCAN, f.request("failed", f.grid()));
        var output = output(response);
        assertEquals("FAILED", output.get("outcome"), output.toString());
        assertEquals(true, output.get("parametersRestored"));
        assertNull(output.get("transactionOutcome"));
        assertNull(output.get("receipt"));
        assertEquals("RENDER_FAILED", output.get("failureCode"));
        assertEquals(1, ((List<?>) output.get("frames")).size());
        assertEquals(2, ((List<?>) response.get("content")).size());
        assertEquals(9, ((List<?>) output.get("poses")).size());
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
        assertFalse(output.toString().contains("private-render-secret"));
    }

    @Test
    void requestCancellationStopsCooperativelyWithZeroMutations() {
        var f = new Fixture();
        var registry = new McpRequestRegistry();
        try (var scope = registry.enter("session", 1)) {
            var request = f.request("request-cancel", f.grid());
            f.duringRender = () -> registry.cancel("session", 1);
            var result = output(f.call(McpPoseGridDomain.SCAN, request));
            assertEquals("CANCELLED", result.get("outcome"));
            assertEquals(true, result.get("parametersRestored"));
            assertEquals(0, f.transactions);
            assertEquals(0, f.writes);
        }
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void cooperativeDeadlineStopsWithoutMutatingParameters() {
        var f = new Fixture();
        f.duringRender = () -> f.clock.set(31_000_000_000L);
        var result = output(f.call(McpPoseGridDomain.SCAN, f.request("deadline", f.grid())));
        assertEquals("TIME_BUDGET_EXCEEDED", result.get("outcome"));
        assertEquals(true, result.get("parametersRestored"));
        assertEquals(1, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void snapshotInconsistencyDuringCaptureRejectsCleanlyWithZeroMutations() {
        var f = new Fixture();
        var request = f.request("inconsistent", f.grid());
        f.bumpRevisionDuringSnapshot = true;
        var result = output(f.call(McpPoseGridDomain.SCAN, request));
        assertEquals("NOT_APPLIED", result.get("outcome"));
        assertEquals(0, f.renders);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
    }

    @Test
    void rejectsStaleDuplicateOutOfRangeAndPixelBudgetBeforeEvaluation() {
        var stale = new Fixture();
        var request = stale.request("stale", stale.grid());
        stale.values[0] = .3F;
        assertEquals(
                "NOT_APPLIED",
                output(stale.call(McpPoseGridDomain.SCAN, request)).get("outcome"));
        assertEquals(0, stale.transactions);
        assertEquals(0, stale.writes);
        assertEquals(0, stale.renders);
        var duplicates = new Fixture();
        duplicates.duplicateIds = true;
        var stateResponse = duplicates.call(McpRenderDomain.STATE, Map.of());
        assertEquals("AMBIGUOUS_PARAMETER_IDS", error(stateResponse));
        assertEquals(0, duplicates.writes);
        var range = new Fixture();
        assertEquals(
                "INVALID_ARGUMENT",
                error(range.call(
                        McpPoseGridDomain.SCAN, range.request("range", List.of(pose("bad", Map.of("X", 2F)))))));
        var pixels = new Fixture();
        var tooBig = pixels.request("pixels", pixels.grid());
        tooBig.put("width", 1024);
        tooBig.put("height", 1024);
        assertEquals("INVALID_ARGUMENT", error(pixels.call(McpPoseGridDomain.SCAN, tooBig)));
        assertEquals(0, pixels.transactions);
        assertEquals(0, range.writes);
        assertEquals(0, pixels.renders);
    }

    @Test
    void sessionDropReleasesRetainedOperationIds() {
        var f = new Fixture();
        var req = f.request("op-1", f.grid());
        req.put("autoRelease", false);
        assertEquals(
                "COMPLETED",
                McpRequestRegistry.inSession(
                        "a", () -> output(f.call(McpPoseGridDomain.SCAN, req)).get("outcome")));
        var conflict = new LinkedHashMap<>(req);
        conflict.put("width", 3);
        assertEquals(
                "OPERATION_ID_CONFLICT",
                McpRequestRegistry.inSession("a", () -> error(f.call(McpPoseGridDomain.SCAN, conflict))));
        f.poses.dropSession("a");
        conflict.remove("expectedState");
        assertEquals(
                "COMPLETED",
                McpRequestRegistry.inSession(
                        "a",
                        () -> output(f.call(McpPoseGridDomain.SCAN, conflict)).get("outcome")));
    }

    @Test
    void totalPngBudgetDiscardsOnlyOverBudgetFrame() {
        var f = new Fixture();
        f.useSyntheticRenderer = true;
        f.noise = true;
        var request = f.request("noise", f.grid());
        request.put("width", 320);
        request.put("height", 320);
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var result = output(response);
        assertEquals("FAILED", result.get("outcome"));
        assertEquals("IMAGE_BUDGET_EXCEEDED", result.get("failureCode"));
        assertEquals(true, result.get("parametersRestored"));
        assertTrue(((List<?>) result.get("frames")).size() < 9);
        int bytes = 0;
        for (Object block : ((List<?>) response.get("content")).subList(1, ((List<?>) response.get("content")).size()))
            bytes += Base64.getDecoder().decode((String) ((Map<?, ?>) block).get("data")).length;
        assertTrue(bytes <= 3 * 1024 * 1024);
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void emptyValuesMapRendersBaselinePoseWithinOutputContract() {
        var f = new Fixture();
        var result = output(f.call(
                McpPoseGridDomain.SCAN,
                Map.of("width", 8, "height", 8, "poses", List.of(Map.of("label", "default", "values", Map.of())))));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("COMPLETED", result.get("outcome"));
        assertEquals(McpSoftwarePoseEvaluator.RENDERER_ID, result.get("renderer"));
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertEquals(1, f.renders);
    }

    private static Map<String, Object> pose(String label, Map<String, Float> values) {
        return Map.of(
                "label",
                label,
                "values",
                values.entrySet().stream()
                        .map(e -> Map.<String, Object>of("parameterId", e.getKey(), "value", e.getValue()))
                        .toList());
    }

    private static int color(float x, float y) {
        return 0xff000000 | ((int) ((x + 1) * 100) << 16) | ((int) ((y + 1) * 100));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> output(Map<String, Object> value) {
        assertInstanceOf(Map.class, value.get("structuredContent"), value.toString());
        return (Map<String, Object>) value.get("structuredContent");
    }

    private static String error(Map<String, Object> response) {
        return (String) ((Map<?, ?>) output(response).get("error")).get("code");
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (o, m, a) -> body.apply(m.getName(), a));
    }

    @Test
    void croppedPoseFramesKeepMappingAndZeroMutations() throws Exception {
        var f = new Fixture();
        var request = f.request("crop-grid", f.grid());
        var crop = Map.of("x", 1, "y", 0, "width", 1, "height", 2);
        request.put("crop", crop);
        request.put("autoRelease", false);
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var r = output(response);
        assertEquals("COMPLETED", r.get("outcome"), r.toString());
        assertEquals(true, r.get("parametersRestored"));
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
        for (var item : (List<?>) r.get("frames")) {
            var frame = (Map<?, ?>) item;
            assertEquals(crop, frame.get("crop"));
            assertEquals(2, frame.get("renderWidth"));
            assertEquals(2, frame.get("renderHeight"));
            assertEquals(1, frame.get("width"));
            assertEquals(2, frame.get("height"));
            final var transform = (Map<?, ?>) frame.get("modelToPixelTransform");
            assertNotNull(transform, "pose_grid frame must include reversible modelToPixelTransform");
            assertEquals(1, transform.get("imageWidth"));
            assertEquals(2, transform.get("imageHeight"));
            assertTrue(((Number) transform.get("scale")).doubleValue() > 0.0);
            final var visibleRoi = (Map<?, ?>) transform.get("visibleRoi");
            assertNotNull(visibleRoi);
            assertEquals(500.0, ((Number) visibleRoi.get("minX")).doubleValue(), 1e-6);
            assertEquals(1000.0, ((Number) visibleRoi.get("maxX")).doubleValue(), 1e-6);
            var image = (Map<?, ?>)
                    ((List<?>) response.get("content")).get(((Number) frame.get("imageContentIndex")).intValue());
            var png = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode((String) image.get("data"))));
            assertEquals(1, png.getWidth());
            assertEquals(2, png.getHeight());
        }
        assertEquals(response, f.call(McpPoseGridDomain.SCAN, request));
        assertEquals(9, f.renders);
        var conflict = new LinkedHashMap<>(request);
        conflict.put("crop", Map.of("x", 0, "y", 0, "width", 1, "height", 2));
        assertEquals("OPERATION_ID_CONFLICT", error(f.call(McpPoseGridDomain.SCAN, conflict)));
        assertEquals(9, f.renders);
    }

    @Test
    void invalidCropAndFullPixelBudgetRejectBeforeEvaluation() {
        var f = new Fixture();
        var request = f.request("bad-crop", f.grid());
        request.put("crop", Map.of("x", 2, "y", 0, "width", 1, "height", 1));
        assertEquals("INVALID_ARGUMENT", error(f.call(McpPoseGridDomain.SCAN, request)));
        assertEquals(0, f.writes);
        assertEquals(0, f.transactions);
        assertEquals(0, f.renders);
        request = f.request("full-budget", f.grid());
        request.put("width", 1024);
        request.put("height", 1024);
        request.put("crop", Map.of("x", 0, "y", 0, "width", 1, "height", 1));
        assertEquals("INVALID_ARGUMENT", error(f.call(McpPoseGridDomain.SCAN, request)));
        assertEquals(0, f.writes);
        assertEquals(0, f.transactions);
        assertEquals(0, f.renders);
    }

    @Test
    void partialCroppedEvidenceSurvivesFailureWithZeroMutations() {
        var f = new Fixture();
        f.failRender = 2;
        var request = f.request("crop-failure", f.grid());
        var crop = Map.of("x", 1, "y", 1, "width", 1, "height", 1);
        request.put("crop", crop);
        var r = output(f.call(McpPoseGridDomain.SCAN, request));
        assertEquals("FAILED", r.get("outcome"));
        assertEquals(true, r.get("parametersRestored"));
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
        var frames = (List<?>) r.get("frames");
        assertEquals(1, frames.size());
        assertEquals(crop, ((Map<?, ?>) frames.get(0)).get("crop"));
        assertNull(r.get("transactionOutcome"));
        assertNull(r.get("receipt"));
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
    }

    @Test
    void headReferenceCompositesSideBySidePngAndAttachesLandmarkMetrics() throws Exception {
        var f = new Fixture();
        var request = f.request("head3d-sbs", List.of(Map.of("label", "turn", "values", Map.of("X", 1.0))));
        request.put("width", 16);
        request.put("height", 16);
        request.put(
                "headReference",
                Map.of(
                        "preset",
                        McpHead3dMesh.PRESET_STANDARD,
                        "mode",
                        McpHead3dRenderer.MODE_SIDE_BY_SIDE,
                        "yawParam",
                        "X",
                        "yawParamRange",
                        1.0,
                        "landmarks",
                        Map.of("centerX", 500.0, "faceHalfWidth", 150.0, "eyeY", 350.0, "chinY", 600.0)));
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var r = output(response);
        assertEquals("COMPLETED", r.get("outcome"), r.toString());
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        var frames = (List<?>) r.get("frames");
        assertEquals(1, frames.size());
        var frame = (Map<?, ?>) frames.get(0);
        assertEquals(32, frame.get("width"));
        assertEquals(16, frame.get("height"));
        var metrics = (Map<?, ?>) frame.get("headReference");
        assertNotNull(metrics);
        assertEquals(McpHead3dRenderer.MODE_SIDE_BY_SIDE, metrics.get("mode"));
        var image = (Map<?, ?>)
                ((List<?>) response.get("content")).get(((Number) frame.get("imageContentIndex")).intValue());
        var png = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode((String) image.get("data"))));
        assertEquals(32, png.getWidth());
        assertEquals(16, png.getHeight());
    }

    @Test
    void poseGridSkipsParameterBindingsAndInterpolationReadsOnlyRequestedAxes() {
        var f = new Fixture();
        var gridRequest = f.request("zero-bindings", f.grid());
        gridRequest.put("width", 16);
        gridRequest.put("height", 16);
        var gridResponse = output(f.call(McpPoseGridDomain.SCAN, gridRequest));
        assertEquals("COMPLETED", gridResponse.get("outcome"), gridResponse.toString());
        assertEquals(Map.of(), f.bindingReadsByParam, "pose_grid must never invoke Parameter.getParameterBindings()");
        assertEquals(1, f.readScopesOpened);
        assertEquals(1, f.readScopesClosed);

        // Single-axis interpolation reads bindings ONLY for the requested primary axis ("X").
        f.bindingReadsByParam.clear();
        var oneAxis = output(f.call(
                McpInterpolationSchemas.TOOL,
                Map.of("parameterId", "X", "operationId", "interp-x", "width", 16, "height", 16)));
        assertEquals(true, oneAxis.get("ok"), oneAxis::toString);
        assertEquals(Map.of("X", 1), f.bindingReadsByParam);
        assertEquals(2, f.readScopesOpened);
        assertEquals(2, f.readScopesClosed);

        // Two-axis matrix interpolation reads bindings ONLY for "X" and "Y".
        f.bindingReadsByParam.clear();
        var twoAxis = output(f.call(
                McpInterpolationSchemas.TOOL,
                Map.of(
                        "parameterId",
                        "X",
                        "secondaryParameterId",
                        "Y",
                        "operationId",
                        "interp-xy",
                        "width",
                        8,
                        "height",
                        8,
                        "sampling",
                        Map.of("mode", "matrix", "count", 3))));
        assertEquals(true, twoAxis.get("ok"), twoAxis::toString);
        assertEquals(Map.of("X", 1, "Y", 1), f.bindingReadsByParam);
        assertEquals(3, f.readScopesOpened);
        assertEquals(3, f.readScopesClosed);
    }

    @Test
    void referenceOnlyHeadReferenceSkipsLive2dPoseRenderingAndReturnsValidPngs() throws Exception {
        var f = new Fixture();
        var request = f.request("head3d-ref-only", f.grid());
        request.put("width", 64);
        request.put("height", 64);
        request.put(
                "headReference",
                Map.of(
                        "preset",
                        McpHead3dMesh.PRESET_STANDARD,
                        "mode",
                        McpHead3dRenderer.MODE_REFERENCE_ONLY,
                        "yawParam",
                        "X",
                        "yawParamRange",
                        1.0,
                        "pitchParam",
                        "Y",
                        "pitchParamRange",
                        1.0,
                        "landmarks",
                        Map.of("centerX", 500.0, "faceHalfWidth", 150.0, "eyeY", 350.0, "chinY", 600.0)));
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var r = output(response);
        assertEquals("COMPLETED", r.get("outcome"), r.toString());
        assertEquals(0, f.renders, "MODE_REFERENCE_ONLY must skip Live2D pose evaluation and rasterization");
        assertEquals(0, f.transactions);
        assertEquals(0, f.writes);
        var frames = (List<?>) r.get("frames");
        assertEquals(9, frames.size());
        var hashes = new HashSet<Object>();
        for (int i = 0; i < frames.size(); i++) {
            var frame = (Map<?, ?>) frames.get(i);
            assertEquals(i, ((Number) frame.get("index")).intValue());
            assertEquals("pose-" + i, frame.get("label"));
            assertEquals(64, frame.get("width"));
            assertEquals(64, frame.get("height"));
            var metrics = (Map<?, ?>) frame.get("headReference");
            assertNotNull(metrics);
            assertEquals(McpHead3dRenderer.MODE_REFERENCE_ONLY, metrics.get("mode"));
            hashes.add(frame.get("sha256"));
            var image = (Map<?, ?>)
                    ((List<?>) response.get("content")).get(((Number) frame.get("imageContentIndex")).intValue());
            var png = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode((String) image.get("data"))));
            assertNotNull(png);
            assertEquals(64, png.getWidth());
            assertEquals(64, png.getHeight());
        }
        assertEquals(9, hashes.size(), "Each distinct pose angle must render a distinct 3D reference PNG");
    }

    @Test
    void parallelPoseGridAndInterpolationWithRefineMatchSerialOutputDeterministically() throws Exception {
        var workerThreads = ConcurrentHashMap.<String>newKeySet();
        ExecutorService serialExec = Executors.newSingleThreadExecutor(r -> new Thread(r, "test-pose-serial"));
        ExecutorService parallelExec = Executors.newFixedThreadPool(4, new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger();

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(
                        () -> {
                            workerThreads.add(Thread.currentThread().getName());
                            r.run();
                        },
                        "test-pose-parallel-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        });
        try {
            var serialFixture = new Fixture(serialExec);
            var parallelFixture = new Fixture(parallelExec);

            Map<String, Object> headRef = Map.of(
                    "preset",
                    McpHead3dMesh.PRESET_STANDARD,
                    "mode",
                    McpHead3dRenderer.MODE_OVERLAY,
                    "yawParam",
                    "X",
                    "yawParamRange",
                    1.0,
                    "pitchParam",
                    "Y",
                    "pitchParamRange",
                    1.0,
                    "landmarks",
                    Map.of("centerX", 500.0, "faceHalfWidth", 150.0, "eyeY", 350.0, "chinY", 600.0));

            var serialReq = serialFixture.request("par-grid", serialFixture.grid());
            serialReq.put("width", 64);
            serialReq.put("height", 64);
            serialReq.put("headReference", headRef);
            var parallelReq = parallelFixture.request("par-grid", parallelFixture.grid());
            parallelReq.put("width", 64);
            parallelReq.put("height", 64);
            parallelReq.put("headReference", headRef);

            var serialRes = serialFixture.call(McpPoseGridDomain.SCAN, serialReq);
            var parallelRes = parallelFixture.call(McpPoseGridDomain.SCAN, parallelReq);
            var serialOut = output(serialRes);
            var parallelOut = output(parallelRes);
            assertEquals("COMPLETED", serialOut.get("outcome"), serialOut.toString());
            assertEquals("COMPLETED", parallelOut.get("outcome"), parallelOut.toString());
            assertFalse(workerThreads.isEmpty(), "Parallel pose_grid must dispatch tasks to injected executor");

            var serialFrames = (List<?>) serialOut.get("frames");
            var parallelFrames = (List<?>) parallelOut.get("frames");
            var serialContent = (List<?>) serialRes.get("content");
            var parallelContent = (List<?>) parallelRes.get("content");
            assertEquals(9, parallelFrames.size());
            assertEquals(10, parallelContent.size());
            for (int i = 0; i < 9; i++) {
                var sf = (Map<?, ?>) serialFrames.get(i);
                var pf = (Map<?, ?>) parallelFrames.get(i);
                assertEquals(i, ((Number) pf.get("index")).intValue());
                assertEquals(sf.get("label"), pf.get("label"));
                assertEquals(sf.get("sha256"), pf.get("sha256"));
                assertEquals(sf.get("byteLength"), pf.get("byteLength"));
                assertEquals(
                        ((Map<?, ?>) serialContent.get(i + 1)).get("data"),
                        ((Map<?, ?>) parallelContent.get(i + 1)).get("data"));
            }

            // Two-phase interpolation with refine=2 so both initial and refined batches execute in parallel.
            Map<String, Object> interpArgs = Map.of(
                    "parameterId",
                    "X",
                    "secondaryParameterId",
                    "Y",
                    "width",
                    32,
                    "height",
                    32,
                    "sampling",
                    Map.of("mode", "path", "count", 4, "refine", 2, "secondaryFrom", 1, "secondaryTo", -1));
            var serialInterp = output(serialFixture.call(McpInterpolationSchemas.TOOL, interpArgs));
            var parallelInterp = output(parallelFixture.call(McpInterpolationSchemas.TOOL, interpArgs));
            assertEquals(true, serialInterp.get("ok"), serialInterp::toString);
            assertEquals(true, parallelInterp.get("ok"), parallelInterp::toString);
            assertEquals(serialInterp.get("samples"), parallelInterp.get("samples"));
            assertEquals(serialInterp.get("intervals"), parallelInterp.get("intervals"));
            assertEquals(6, ((List<?>) parallelInterp.get("samples")).size());
        } finally {
            serialExec.shutdownNow();
            parallelExec.shutdownNow();
        }
    }

    @Test
    void parallelExecutionPreservesTimeoutCancellationAndImageBudgetSemantics() throws Exception {
        // 1. TIME_BUDGET_EXCEEDED via event-driven Future.get timeout
        var blockLatch = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        ExecutorService slowExec = Executors.newFixedThreadPool(2);
        try {
            ExecutorService blockingWrapper = new AbstractExecutorService() {
                @Override
                public void shutdown() {
                    slowExec.shutdown();
                }

                @Override
                public List<Runnable> shutdownNow() {
                    return slowExec.shutdownNow();
                }

                @Override
                public boolean isShutdown() {
                    return slowExec.isShutdown();
                }

                @Override
                public boolean isTerminated() {
                    return slowExec.isTerminated();
                }

                @Override
                public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
                    return slowExec.awaitTermination(timeout, unit);
                }

                @Override
                public void execute(Runnable command) {
                    slowExec.execute(() -> {
                        started.countDown();
                        try {
                            blockLatch.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                        command.run();
                    });
                }
            };
            var timeoutFixture = new Fixture(blockingWrapper);
            var req = timeoutFixture.request("par-timeout", timeoutFixture.grid());
            req.put("width", 16);
            req.put("height", 16);
            req.put("timeBudgetMs", 30);
            var res = output(timeoutFixture.call(McpPoseGridDomain.SCAN, req));
            assertEquals("TIME_BUDGET_EXCEEDED", res.get("outcome"), res.toString());
            assertEquals("TIME_BUDGET_EXCEEDED", res.get("failureCode"));
            assertEquals(0, ((Number) res.get("failedPoseIndex")).intValue());
            assertEquals(true, res.get("parametersRestored"));
            assertTrue(started.await(2, TimeUnit.SECONDS));
        } finally {
            blockLatch.countDown();
            slowExec.shutdownNow();
        }

        // 2. CANCELLED via McpRequestRegistry.cancel() waking blocked Future.get immediately
        var registry = new McpRequestRegistry();
        var cancelPool = Executors.newFixedThreadPool(2);
        var cancelLatch = new CountDownLatch(1);
        try (var scope = registry.enter("par-sess", 42)) {
            AtomicInteger submitted = new AtomicInteger();
            ExecutorService cancellingWrapper = new AbstractExecutorService() {
                @Override
                public void shutdown() {
                    cancelPool.shutdown();
                }

                @Override
                public List<Runnable> shutdownNow() {
                    return cancelPool.shutdownNow();
                }

                @Override
                public boolean isShutdown() {
                    return cancelPool.isShutdown();
                }

                @Override
                public boolean isTerminated() {
                    return cancelPool.isTerminated();
                }

                @Override
                public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
                    return cancelPool.awaitTermination(timeout, unit);
                }

                @Override
                public void execute(Runnable command) {
                    int idx = submitted.getAndIncrement();
                    cancelPool.execute(() -> {
                        if (idx == 0) {
                            registry.cancel("par-sess", 42);
                            return;
                        }
                        try {
                            cancelLatch.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                        command.run();
                    });
                }
            };
            var cancelFixture = new Fixture(cancellingWrapper);
            var req = cancelFixture.request("par-cancel", cancelFixture.grid());
            req.put("width", 16);
            req.put("height", 16);
            var res = output(cancelFixture.call(McpPoseGridDomain.SCAN, req));
            assertEquals("CANCELLED", res.get("outcome"), res.toString());
            assertEquals("CANCELLED", res.get("failureCode"));
            assertEquals(true, res.get("parametersRestored"));
            assertEquals(0, cancelFixture.transactions);
            assertEquals(0, cancelFixture.writes);
        } finally {
            cancelLatch.countDown();
            cancelPool.shutdownNow();
        }

        // 3. IMAGE_BUDGET_EXCEEDED on parallel DEFAULT_POSE_RENDERER path with high-entropy texture
        ExecutorService budgetExec = Executors.newFixedThreadPool(4);
        try {
            var budgetFixture = new Fixture(budgetExec, true);
            var req = budgetFixture.request("par-budget", budgetFixture.grid());
            req.put("width", 512);
            req.put("height", 512);
            var response = budgetFixture.call(McpPoseGridDomain.SCAN, req);
            var res = output(response);
            assertEquals("FAILED", res.get("outcome"), res.toString());
            assertEquals("IMAGE_BUDGET_EXCEEDED", res.get("failureCode"));
            assertEquals(true, res.get("parametersRestored"));
            assertTrue(((List<?>) res.get("frames")).size() < 9);
            assertNotNull(res.get("failedPoseIndex"));
            int totalBytes = 0;
            var contents = (List<?>) response.get("content");
            for (int i = 1; i < contents.size(); i++) {
                totalBytes += Base64.getDecoder().decode((String) ((Map<?, ?>) contents.get(i)).get("data")).length;
            }
            assertTrue(totalBytes <= McpRenderDomain.MAX_PNG_BYTES);
        } finally {
            budgetExec.shutdownNow();
        }
    }

    @Test
    void poseGridReversibleTransformRoundTripsIntoRenderPick() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var f = new Fixture(exec);
            var req = f.request("pick-roundtrip", List.of(pose("neutral", Map.of("X", 0F, "Y", 0F))));
            req.put("width", 128);
            req.put("height", 128);
            var res = f.call(McpPoseGridDomain.SCAN, req);
            var r = output(res);
            assertEquals("COMPLETED", r.get("outcome"), r.toString());
            var frame = (Map<?, ?>) ((List<?>) r.get("frames")).get(0);
            var transform = (Map<?, ?>) frame.get("modelToPixelTransform");
            assertNotNull(transform);

            // Project model center (500, 500) using the returned modelToPixelTransform
            double scale = ((Number) transform.get("scale")).doubleValue();
            double offsetX = ((Number) transform.get("offsetX")).doubleValue();
            double offsetY = ((Number) transform.get("offsetY")).doubleValue();
            double minModelX = ((Number) transform.get("minModelX")).doubleValue();
            double minModelY = ((Number) transform.get("minModelY")).doubleValue();
            double px = offsetX + (500.0 - minModelX) * scale;
            double py = offsetY + (500.0 - minModelY) * scale;

            var pickRes = f.call(
                    McpVisualInspectDomain.PICK,
                    Map.of(
                            "coordinateSpace",
                            "pixel",
                            "modelToPixelTransform",
                            transform,
                            "points",
                            List.of(Map.of("x", px, "y", py))));
            var pickOut = output(pickRes);
            assertEquals(Boolean.TRUE, pickOut.get("ok"), pickOut.toString());
            var results = (List<?>) pickOut.get("results");
            assertEquals(1, results.size());
            var hits = (List<?>) ((Map<?, ?>) results.get(0)).get("hits");
            assertFalse(hits.isEmpty(), "Expected render.pick to hit 'eye' at projected pixel coordinates");
            assertEquals("eye", ((Map<?, ?>) hits.get(0)).get("artMeshId"));
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void poseGridTargetsUnionSharesTransformAndTargetsFollowRecentersPerPose() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var f = new Fixture(exec);
            var poses = List.of(pose("left", Map.of("X", -1F, "Y", 0F)), pose("right", Map.of("X", 1F, "Y", 0F)));

            // targets_union: both frames share identical modelToPixelTransform and visibleRoi
            var unionReq = f.request("targets-union", poses);
            unionReq.put("width", 128);
            unionReq.put("height", 128);
            unionReq.put("artMeshIds", List.of("eye"));
            unionReq.put("paddingModel", 10.0);
            unionReq.put("framingMode", "targets_union");
            var unionOut = output(f.call(McpPoseGridDomain.SCAN, unionReq));
            assertEquals("COMPLETED", unionOut.get("outcome"), unionOut.toString());
            assertEquals("targets_union", unionOut.get("framingMode"));
            var unionFrames = (List<?>) unionOut.get("frames");
            var unionXf0 = (Map<?, ?>) ((Map<?, ?>) unionFrames.get(0)).get("modelToPixelTransform");
            var unionXf1 = (Map<?, ?>) ((Map<?, ?>) unionFrames.get(1)).get("modelToPixelTransform");
            assertEquals(unionXf0, unionXf1, "targets_union must produce identical transforms across poses");
            var unionRoi = (Map<?, ?>) unionXf0.get("visibleRoi");
            // At X=-1 center is 220 (minX=100), at X=+1 center is 780 (maxX=900); with padding 10 -> [90, 910]
            assertTrue(((Number) unionRoi.get("minX")).doubleValue() <= 90.0 + 1e-3);
            assertTrue(((Number) unionRoi.get("maxX")).doubleValue() >= 910.0 - 1e-3);

            // targets_follow: each frame re-centers visibleRoi around its own pose's target bounds
            var followReq = f.request("targets-follow", poses);
            followReq.put("width", 128);
            followReq.put("height", 128);
            followReq.put("artMeshIds", List.of("eye"));
            followReq.put("paddingModel", 10.0);
            followReq.put("framingMode", "targets_follow");
            var followOut = output(f.call(McpPoseGridDomain.SCAN, followReq));
            assertEquals("COMPLETED", followOut.get("outcome"), followOut.toString());
            assertEquals("targets_follow", followOut.get("framingMode"));
            var followFrames = (List<?>) followOut.get("frames");
            var roiLeft = (Map<?, ?>)
                    ((Map<?, ?>) ((Map<?, ?>) followFrames.get(0)).get("modelToPixelTransform")).get("visibleRoi");
            var roiRight = (Map<?, ?>)
                    ((Map<?, ?>) ((Map<?, ?>) followFrames.get(1)).get("modelToPixelTransform")).get("visibleRoi");
            double leftCenter =
                    (((Number) roiLeft.get("minX")).doubleValue() + ((Number) roiLeft.get("maxX")).doubleValue()) * 0.5;
            double rightCenter =
                    (((Number) roiRight.get("minX")).doubleValue() + ((Number) roiRight.get("maxX")).doubleValue())
                            * 0.5;
            assertEquals(220.0, leftCenter, 1.0);
            assertEquals(780.0, rightCenter, 1.0);
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void poseGridAndInspectCompareCleanPreOverlayFramesAndDetectPoseDiffs() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var f = new Fixture(exec);
            final Map<String, Object> roi = Map.of("minX", 0.0, "minY", 0.0, "maxX", 1000.0, "maxY", 1000.0);

            // 1. Inspect with overlays enabled and retainCapture=true
            var inspectRes = f.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of(
                            "roi",
                            roi,
                            "width",
                            128,
                            "height",
                            128,
                            "overlays",
                            Map.of("wireframe", true, "bounds", true),
                            "retainCapture",
                            true));
            var inspectOut = output(inspectRes);
            assertEquals(Boolean.TRUE, inspectOut.get("ok"), inspectOut.toString());
            assertEquals(Boolean.TRUE, inspectOut.get("captureRetained"));
            String inspectId = (String) inspectOut.get("captureId");

            // 2. Clean inspect without overlays -> must have 0 changed pixels against overlaid inspect
            var cleanInspectRes = f.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of("roi", roi, "width", 128, "height", 128, "retainCapture", true));
            String cleanInspectId = (String) output(cleanInspectRes).get("captureId");
            var overlayCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of("baselineCaptureId", inspectId, "candidateCaptureId", cleanInspectId)));
            assertEquals(Boolean.TRUE, overlayCmp.get("ok"), overlayCmp.toString());
            assertEquals(
                    0, overlayCmp.get("changedPixels"), "Overlays must be stripped from retained inspect captures");

            // 3. pose_grid with same ROI, overlays, and retainCapture=true: neutral vs shifted pose
            var gridReq = f.request(
                    "compare-grid",
                    List.of(pose("neutral", Map.of("X", 0F, "Y", 0F)), pose("shifted", Map.of("X", 1F, "Y", 0F))));
            gridReq.put("width", 128);
            gridReq.put("height", 128);
            gridReq.put("roi", roi);
            gridReq.put("overlays", Map.of("wireframe", true));
            gridReq.put("retainCapture", true);
            var gridOut = output(f.call(McpPoseGridDomain.SCAN, gridReq));
            assertEquals("COMPLETED", gridOut.get("outcome"), gridOut.toString());
            var frames = (List<?>) gridOut.get("frames");
            String neutralPoseId = (String) ((Map<?, ?>) frames.get(0)).get("captureId");
            String shiftedPoseId = (String) ((Map<?, ?>) frames.get(1)).get("captureId");
            assertEquals(Boolean.TRUE, ((Map<?, ?>) frames.get(0)).get("captureRetained"));

            // Compare neutral pose_grid frame against shifted pose_grid frame -> must detect pixel diff!
            var poseCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of("baselineCaptureId", neutralPoseId, "candidateCaptureId", shiftedPoseId)));
            assertEquals(Boolean.TRUE, poseCmp.get("ok"), poseCmp.toString());
            assertTrue(((Number) poseCmp.get("changedPixels")).intValue() > 0);
            assertNotNull(poseCmp.get("changeBounds"));

            // Compare inspect capture against pose_grid frame with identical ROI -> valid registration!
            var crossCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of("baselineCaptureId", inspectId, "candidateCaptureId", shiftedPoseId)));
            assertEquals(Boolean.TRUE, crossCmp.get("ok"), crossCmp.toString());
            assertTrue(((Number) crossCmp.get("changedPixels")).intValue() > 0);
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void poseGridFramingRejectsInvalidCombinations() {
        var f = new Fixture();
        // framingMode='roi' without roi
        var missingRoi = f.request("bad-roi", List.of(pose("p0", Map.of("X", 0F))));
        missingRoi.put("framingMode", "roi");
        assertEquals("INVALID_ARGUMENT", error(f.call(McpPoseGridDomain.SCAN, missingRoi)));

        // framingMode='targets_union' without targets
        var missingTargets = f.request("bad-targets", List.of(pose("p0", Map.of("X", 0F))));
        missingTargets.put("framingMode", "targets_union");
        assertEquals("INVALID_ARGUMENT", error(f.call(McpPoseGridDomain.SCAN, missingTargets)));

        // framingMode='full_model' with explicit roi
        var conflicting = f.request("bad-conflict", List.of(pose("p0", Map.of("X", 0F))));
        conflicting.put("framingMode", "full_model");
        conflicting.put("roi", Map.of("minX", 0.0, "minY", 0.0, "maxX", 100.0, "maxY", 100.0));
        assertEquals("INVALID_ARGUMENT", error(f.call(McpPoseGridDomain.SCAN, conflicting)));
    }

    @Test
    void cleanCapturesExcludeIsolateAndDimBackgroundMutations() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var f = new Fixture(exec);
            f.extraDrawables.add(
                    Fixture.createStaticQuadDrawable("bg", 50f, 50f, 350f, 350f, 0xffdd3333, true, List.of()));
            final Map<String, Object> roi = Map.of("minX", 0.0, "minY", 0.0, "maxX", 1000.0, "maxY", 1000.0);

            // 1. Clean inspect vs isolate=true inspect -> display PNGs differ, clean captures must match
            var cleanInspect = output(f.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of("roi", roi, "width", 128, "height", 128, "retainCapture", true)));
            var isolatedInspect = output(f.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of(
                            "roi",
                            roi,
                            "width",
                            128,
                            "height",
                            128,
                            "artMeshIds",
                            List.of("eye"),
                            "overlays",
                            Map.of("isolate", true),
                            "retainCapture",
                            true)));
            var dimmedInspect = output(f.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of(
                            "roi",
                            roi,
                            "width",
                            128,
                            "height",
                            128,
                            "artMeshIds",
                            List.of("eye"),
                            "overlays",
                            Map.of("dimBackground", true),
                            "retainCapture",
                            true)));

            assertNotEquals(
                    cleanInspect.get("sha256"),
                    isolatedInspect.get("sha256"),
                    "isolate display PNG must differ from clean display PNG");
            assertNotEquals(
                    cleanInspect.get("sha256"),
                    dimmedInspect.get("sha256"),
                    "dimBackground display PNG must differ from clean display PNG");

            var isolateInspectCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            cleanInspect.get("captureId"),
                            "candidateCaptureId",
                            isolatedInspect.get("captureId"))));
            assertEquals(Boolean.TRUE, isolateInspectCmp.get("ok"), isolateInspectCmp.toString());
            assertEquals(
                    0,
                    isolateInspectCmp.get("changedPixels"),
                    "Retained clean capture from isolate=true inspect must match clean inspect");

            var dimInspectCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            cleanInspect.get("captureId"),
                            "candidateCaptureId",
                            dimmedInspect.get("captureId"))));
            assertEquals(Boolean.TRUE, dimInspectCmp.get("ok"), dimInspectCmp.toString());
            assertEquals(
                    0,
                    dimInspectCmp.get("changedPixels"),
                    "Retained clean capture from dimBackground=true inspect must match clean inspect");

            // 2. pose_grid clean vs isolate=true / dimBackground=true -> display PNGs differ, clean captures match
            var cleanGridReq = f.request("clean-grid", List.of(pose("neutral", Map.of("X", 0F, "Y", 0F))));
            cleanGridReq.put("width", 128);
            cleanGridReq.put("height", 128);
            cleanGridReq.put("roi", roi);
            cleanGridReq.put("retainCapture", true);
            var cleanGridFrame = (Map<?, ?>) ((List<?>)
                            output(f.call(McpPoseGridDomain.SCAN, cleanGridReq)).get("frames"))
                    .get(0);

            var isolatedGridReq = f.request("iso-grid", List.of(pose("neutral", Map.of("X", 0F, "Y", 0F))));
            isolatedGridReq.put("width", 128);
            isolatedGridReq.put("height", 128);
            isolatedGridReq.put("roi", roi);
            isolatedGridReq.put("artMeshIds", List.of("eye"));
            isolatedGridReq.put("overlays", Map.of("isolate", true));
            isolatedGridReq.put("retainCapture", true);
            var isolatedGridFrame = (Map<?, ?>) ((List<?>) output(f.call(McpPoseGridDomain.SCAN, isolatedGridReq))
                            .get("frames"))
                    .get(0);

            var dimmedGridReq = f.request("dim-grid", List.of(pose("neutral", Map.of("X", 0F, "Y", 0F))));
            dimmedGridReq.put("width", 128);
            dimmedGridReq.put("height", 128);
            dimmedGridReq.put("roi", roi);
            dimmedGridReq.put("artMeshIds", List.of("eye"));
            dimmedGridReq.put("overlays", Map.of("dimBackground", true));
            dimmedGridReq.put("retainCapture", true);
            var dimmedGridFrame = (Map<?, ?>) ((List<?>) output(f.call(McpPoseGridDomain.SCAN, dimmedGridReq))
                            .get("frames"))
                    .get(0);

            assertNotEquals(cleanGridFrame.get("sha256"), isolatedGridFrame.get("sha256"));
            assertNotEquals(cleanGridFrame.get("sha256"), dimmedGridFrame.get("sha256"));

            var isolateGridCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            cleanGridFrame.get("captureId"),
                            "candidateCaptureId",
                            isolatedGridFrame.get("captureId"))));
            assertEquals(0, isolateGridCmp.get("changedPixels"), isolateGridCmp.toString());

            var dimGridCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            cleanGridFrame.get("captureId"),
                            "candidateCaptureId",
                            dimmedGridFrame.get("captureId"))));
            assertEquals(0, dimGridCmp.get("changedPixels"), dimGridCmp.toString());
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void poseGridRendersDeformerOverlaysWhenEnabled() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var f = new Fixture(exec);
            f.extraDeformers.add(Fixture.createRotationDeformer("rot-head", 500f, 500f, 15f));
            final Map<String, Object> roi = Map.of("minX", 0.0, "minY", 0.0, "maxX", 1000.0, "maxY", 1000.0);

            var plainReq = f.request("plain-deformer", List.of(pose("neutral", Map.of("X", 0F, "Y", 0F))));
            plainReq.put("width", 128);
            plainReq.put("height", 128);
            plainReq.put("roi", roi);
            plainReq.put("retainCapture", true);
            var plainFrame = (Map<?, ?>)
                    ((List<?>) output(f.call(McpPoseGridDomain.SCAN, plainReq)).get("frames")).get(0);

            var deformerReq = f.request("overlay-deformer", List.of(pose("neutral", Map.of("X", 0F, "Y", 0F))));
            deformerReq.put("width", 128);
            deformerReq.put("height", 128);
            deformerReq.put("roi", roi);
            deformerReq.put("overlays", Map.of("deformers", true));
            deformerReq.put("retainCapture", true);
            var deformerFrame = (Map<?, ?>) ((List<?>)
                            output(f.call(McpPoseGridDomain.SCAN, deformerReq)).get("frames"))
                    .get(0);

            assertNotEquals(
                    plainFrame.get("sha256"),
                    deformerFrame.get("sha256"),
                    "overlays.deformers=true must render deformer overlay onto pose_grid PNG");

            var cmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            plainFrame.get("captureId"),
                            "candidateCaptureId",
                            deformerFrame.get("captureId"))));
            assertEquals(Boolean.TRUE, cmp.get("ok"), cmp.toString());
            assertEquals(0, cmp.get("changedPixels"), "Deformer overlay must be stripped from retained clean capture");
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void poseGridIncludeHiddenIsConsistentBetweenOverlayAndNonOverlayPaths() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var f = new Fixture(exec);
            // Hidden mesh that is also referenced as a mask source so captureSnapshot retains its geometry/texture
            f.extraDrawables.add(Fixture.createStaticQuadDrawable(
                    "hidden-extra", 50f, 50f, 350f, 350f, 0xff22cc44, false, List.of()));
            f.extraDrawables.add(Fixture.createStaticQuadDrawable(
                    "masked-ref", 700f, 700f, 900f, 900f, 0xffcc22aa, true, List.of(new ArtMeshId("hidden-extra"))));
            final Map<String, Object> roi = Map.of("minX", 0.0, "minY", 0.0, "maxX", 1000.0, "maxY", 1000.0);

            // includeHidden=false: overlay vs non-overlay must match (neither draws hidden-extra)
            var noHiddenPlainReq = f.request("nh-plain", List.of(pose("p0", Map.of("X", 0F, "Y", 0F))));
            noHiddenPlainReq.put("width", 128);
            noHiddenPlainReq.put("height", 128);
            noHiddenPlainReq.put("roi", roi);
            noHiddenPlainReq.put("includeHidden", false);
            noHiddenPlainReq.put("retainCapture", true);
            var noHiddenPlain = (Map<?, ?>) ((List<?>) output(f.call(McpPoseGridDomain.SCAN, noHiddenPlainReq))
                            .get("frames"))
                    .get(0);

            var noHiddenOverlayReq = f.request("nh-overlay", List.of(pose("p0", Map.of("X", 0F, "Y", 0F))));
            noHiddenOverlayReq.put("width", 128);
            noHiddenOverlayReq.put("height", 128);
            noHiddenOverlayReq.put("roi", roi);
            noHiddenOverlayReq.put("includeHidden", false);
            noHiddenOverlayReq.put("overlays", Map.of("wireframe", true));
            noHiddenOverlayReq.put("retainCapture", true);
            var noHiddenOverlay = (Map<?, ?>) ((List<?>) output(f.call(McpPoseGridDomain.SCAN, noHiddenOverlayReq))
                            .get("frames"))
                    .get(0);

            var noHiddenCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            noHiddenPlain.get("captureId"),
                            "candidateCaptureId",
                            noHiddenOverlay.get("captureId"))));
            assertEquals(Boolean.TRUE, noHiddenCmp.get("ok"), noHiddenCmp.toString());
            assertEquals(
                    0,
                    noHiddenCmp.get("changedPixels"),
                    "includeHidden=false must skip hidden meshes identically in overlay and non-overlay paths");

            // includeHidden=true: overlay vs non-overlay must match (both draw hidden-extra)
            var withHiddenPlainReq = f.request("wh-plain", List.of(pose("p0", Map.of("X", 0F, "Y", 0F))));
            withHiddenPlainReq.put("width", 128);
            withHiddenPlainReq.put("height", 128);
            withHiddenPlainReq.put("roi", roi);
            withHiddenPlainReq.put("includeHidden", true);
            withHiddenPlainReq.put("retainCapture", true);
            var withHiddenPlain = (Map<?, ?>) ((List<?>) output(f.call(McpPoseGridDomain.SCAN, withHiddenPlainReq))
                            .get("frames"))
                    .get(0);

            var withHiddenOverlayReq = f.request("wh-overlay", List.of(pose("p0", Map.of("X", 0F, "Y", 0F))));
            withHiddenOverlayReq.put("width", 128);
            withHiddenOverlayReq.put("height", 128);
            withHiddenOverlayReq.put("roi", roi);
            withHiddenOverlayReq.put("includeHidden", true);
            withHiddenOverlayReq.put("overlays", Map.of("wireframe", true));
            withHiddenOverlayReq.put("retainCapture", true);
            var withHiddenOverlay = (Map<?, ?>) ((List<?>) output(f.call(McpPoseGridDomain.SCAN, withHiddenOverlayReq))
                            .get("frames"))
                    .get(0);

            var withHiddenCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            withHiddenPlain.get("captureId"),
                            "candidateCaptureId",
                            withHiddenOverlay.get("captureId"))));
            assertEquals(Boolean.TRUE, withHiddenCmp.get("ok"), withHiddenCmp.toString());
            assertEquals(
                    0,
                    withHiddenCmp.get("changedPixels"),
                    "includeHidden=true must render hidden meshes identically in overlay and non-overlay paths");

            // Confirm includeHidden=true actually differs from includeHidden=false
            var diffCmp = output(f.call(
                    McpCaptureCompareDomain.COMPARE,
                    Map.of(
                            "baselineCaptureId",
                            noHiddenPlain.get("captureId"),
                            "candidateCaptureId",
                            withHiddenPlain.get("captureId"))));
            assertTrue(((Number) diffCmp.get("changedPixels")).intValue() > 0);
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void captureRetainedReportsFalseWhenCaptureExceedsStoreBudget() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            var tinyStore = new McpCaptureStore(1, 16L, 64L);
            var f = new Fixture(exec, false, tinyStore);
            final Map<String, Object> roi = Map.of("minX", 0.0, "minY", 0.0, "maxX", 1000.0, "maxY", 1000.0);

            var inspectOut = output(f.call(
                    McpVisualInspectDomain.INSPECT,
                    Map.of("roi", roi, "width", 64, "height", 64, "retainCapture", true)));
            assertEquals(Boolean.TRUE, inspectOut.get("ok"), inspectOut.toString());
            assertEquals(
                    Boolean.FALSE,
                    inspectOut.get("captureRetained"),
                    "captureRetained must be false when captureStore.put rejects oversized capture");

            var gridReq = f.request("tiny-budget", List.of(pose("p0", Map.of("X", 0F, "Y", 0F))));
            gridReq.put("width", 64);
            gridReq.put("height", 64);
            gridReq.put("roi", roi);
            gridReq.put("retainCapture", true);
            var gridOut = output(f.call(McpPoseGridDomain.SCAN, gridReq));
            assertEquals("COMPLETED", gridOut.get("outcome"), gridOut.toString());
            var frame = (Map<?, ?>) ((List<?>) gridOut.get("frames")).get(0);
            assertEquals(
                    Boolean.FALSE,
                    frame.get("captureRetained"),
                    "pose_grid frame captureRetained must be false when captureStore.put rejects oversized capture");
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    void ninePoseHeadReferenceBenchmarkShowsInMemoryParallelSpeedupOverLegacySerialDoublePng() throws Exception {
        ExecutorService parallelExec = Executors.newFixedThreadPool(Math.min(
                McpPoseGridDomain.MAX_POSES, Math.max(2, Runtime.getRuntime().availableProcessors())));
        try {
            var fixture = new Fixture(parallelExec);
            var snapshot = McpSoftwarePoseEvaluator.captureSnapshot(fixture.facade, fixture.render, null, Set.of());
            var compiled = McpSoftwarePoseEvaluator.compile(snapshot);
            final int size = 256;
            final McpRenderGeometry.Crop crop = new McpRenderGeometry.Crop(0, 0, size, size);
            final Map<String, Object> headRefArgs = Map.of(
                    "preset",
                    McpHead3dMesh.PRESET_STANDARD,
                    "mode",
                    McpHead3dRenderer.MODE_OVERLAY,
                    "yawParam",
                    "X",
                    "yawParamRange",
                    1.0,
                    "pitchParam",
                    "Y",
                    "pitchParamRange",
                    1.0,
                    "landmarks",
                    Map.of("centerX", 500.0, "faceHalfWidth", 150.0, "eyeY", 350.0, "chinY", 600.0));
            final McpHead3dRenderer.Config headCfg =
                    McpHead3dRenderer.parseConfig(headRefArgs, "bench", McpHead3dLibrary.presetsOnly(), 1000.0, 1000.0);
            final List<Map<String, Float>> poseMaps = new ArrayList<>();
            for (float x : List.of(-1F, 0F, 1F)) {
                for (float y : List.of(-1F, 0F, 1F)) {
                    poseMaps.add(Map.of("X", x, "Y", y));
                }
            }

            // Warmup both paths once to avoid JIT skew
            for (Map<String, Float> pose : poseMaps.subList(0, 2)) {
                byte[] p = McpMeshRasterizer.encodePng(
                        McpSoftwarePoseEvaluator.renderPose(compiled, pose, size, size, crop),
                        McpRenderDomain.MAX_PNG_BYTES);
                McpHead3dRenderer.compositePosePng(p, headCfg, size, size, crop, pose);
            }
            var warmReq = fixture.request("bench-warm", fixture.grid());
            warmReq.put("width", size);
            warmReq.put("height", size);
            warmReq.put("headReference", headRefArgs);
            assertEquals(
                    "COMPLETED",
                    output(fixture.call(McpPoseGridDomain.SCAN, warmReq)).get("outcome"));

            // Measure legacy serial + double PNG encode/decode path
            long legacyStart = System.nanoTime();
            List<String> legacyHashes = new ArrayList<>();
            for (Map<String, Float> pose : poseMaps) {
                BufferedImage rendered = McpSoftwarePoseEvaluator.renderPose(compiled, pose, size, size, crop);
                byte[] firstPng = McpMeshRasterizer.encodePng(rendered, McpRenderDomain.MAX_PNG_BYTES);
                byte[] compositedPng = McpHead3dRenderer.compositePosePng(firstPng, headCfg, size, size, crop, pose);
                legacyHashes.add(McpDigests.sha256Hex(compositedPng));
            }
            long legacyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - legacyStart);

            // Measure optimized parallel in-memory single PNG path
            var optReq = fixture.request("bench-opt", fixture.grid());
            optReq.put("width", size);
            optReq.put("height", size);
            optReq.put("headReference", headRefArgs);
            long optStart = System.nanoTime();
            var optRes = output(fixture.call(McpPoseGridDomain.SCAN, optReq));
            long optMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - optStart);

            assertEquals("COMPLETED", optRes.get("outcome"), optRes.toString());
            var optFrames = (List<?>) optRes.get("frames");
            assertEquals(9, optFrames.size());
            for (int i = 0; i < 9; i++) {
                assertEquals(
                        legacyHashes.get(i),
                        ((Map<?, ?>) optFrames.get(i)).get("sha256"),
                        "Frame " + i + " hash must match legacy serial double-PNG output");
            }
            System.out.println("BENCHMARK 9-pose 256x256 headReference(overlay): legacy_serial_double_png=" + legacyMs
                    + "ms, optimized_parallel_in_memory=" + optMs + "ms");
        } finally {
            parallelExec.shutdownNow();
        }
    }

    private static final class Fixture {
        float[] values = {.2F, .4F};
        String document = "document-1";
        int renders, writes, transactions, failRender, readScopesOpened, readScopesClosed;
        final Map<String, Integer> bindingReadsByParam = new LinkedHashMap<>();
        long revision = 2;
        boolean duplicateIds, readFailure, noise, flash, useSyntheticRenderer, bumpRevisionDuringSnapshot;
        Runnable duringRender = () -> {};
        final AtomicLong clock = new AtomicLong();
        final Parameter x = parameter(0), y = parameter(1);
        final Parameters parameters = proxy(Parameters.class, (m, a) -> {
            if (m.equals("all")) return List.of(x, y);
            throw new UnsupportedOperationException(m);
        });
        Drawable quadMesh = createBoundQuadDrawable(false);
        final List<Drawable> extraDrawables = new ArrayList<>();
        final List<Deformer> extraDeformers = new ArrayList<>();
        final Drawables drawables = proxy(Drawables.class, (m, a) -> {
            if (m.equals("all")) {
                if (extraDrawables.isEmpty()) return List.of(quadMesh);
                var all = new ArrayList<Drawable>(1 + extraDrawables.size());
                all.add(quadMesh);
                all.addAll(extraDrawables);
                return List.copyOf(all);
            }
            if (m.equals("find")) {
                final ArtMeshId id = (ArtMeshId) a[0];
                if ("eye".equals(id.value())) return quadMesh;
                for (Drawable extra : extraDrawables) {
                    if (extra.id().value().equals(id.value())) return extra;
                }
                throw new NoSuchElementException("Unknown drawable: " + id.value());
            }
            throw new UnsupportedOperationException(m);
        });
        final Deformers deformers = proxy(Deformers.class, (m, a) -> {
            if (m.equals("all")) return List.copyOf(extraDeformers);
            throw new UnsupportedOperationException(m);
        });
        final Canvas canvas = proxy(Canvas.class, (m, a) -> switch (m) {
            case "widthPixels" -> 1000.0f;
            case "heightPixels" -> 1000.0f;
            default -> throw new UnsupportedOperationException(m);
        });
        final ModelSnapshot snapshot =
                new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
        final List<List<Float>> renderedValues = new ArrayList<>();
        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
            case "id" -> new ModelId("model-1");
            case "parameters" -> parameters;
            case "drawables" -> drawables;
            case "deformers" -> deformers;
            case "canvas" -> canvas;
            case "openReadScope" -> {
                readScopesOpened++;
                yield (CubismModel.ReadScope) () -> readScopesClosed++;
            }
            default -> throw new UnsupportedOperationException(m);
        });
        final AuthoringTransactionService transactionService = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                throw new AssertionError("Detached read-only pose evaluator must never open an authoring transaction");
            }
        };
        final CubismFacade facade = proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "activeModelDocument" ->
                Optional.of(
                        new DocumentSnapshot(document, "Model", "model.cmo3", Optional.empty(), Optional.of(snapshot)));
            case "activeModel" -> Optional.of(snapshot);
            case "model" -> (CubismModelAccess) () -> model;
            case "history" ->
                proxy(CubismHistory.class, (n, b) -> {
                    if (bumpRevisionDuringSnapshot) {
                        revision++;
                    }
                    return history();
                });
            case "authoringTransactions" -> transactionService;
            default -> throw new UnsupportedOperationException(m);
        });
        final McpExecutionBridge execution;
        final McpRenderDomain render;
        final McpCaptureStore captureStore;
        final McpVisualInspectDomain visualInspect;
        final McpCaptureCompareDomain captureCompare;
        final McpPoseGridDomain poses;
        final McpToolCatalog tools;

        Fixture() {
            this(new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater()));
        }

        Fixture(McpExecutionBridge execution) {
            this.quadMesh = createBoundQuadDrawable(false);
            this.execution = execution;
            this.captureStore = new McpCaptureStore();
            this.render = new McpRenderDomain(facade, execution);
            this.visualInspect = new McpVisualInspectDomain(facade, execution, render, captureStore);
            this.captureCompare = new McpCaptureCompareDomain(execution, captureStore);
            this.poses = new McpPoseGridDomain(
                    facade,
                    execution,
                    render,
                    clock::get,
                    McpHead3dLibrary.presetsOnly(),
                    this::renderHook,
                    event -> {},
                    Executors.newSingleThreadExecutor(),
                    captureStore);
            this.tools = McpToolCatalog.combine(
                    render.tools(), visualInspect.tools(), poses.tools(), captureCompare.tools());
        }

        Fixture(ExecutorService poseExecutor) {
            this(poseExecutor, false, new McpCaptureStore());
        }

        Fixture(ExecutorService poseExecutor, boolean noisyTexture) {
            this(poseExecutor, noisyTexture, new McpCaptureStore());
        }

        Fixture(ExecutorService poseExecutor, boolean noisyTexture, McpCaptureStore captureStore) {
            this.quadMesh = createBoundQuadDrawable(noisyTexture);
            this.execution = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
            this.captureStore = captureStore;
            this.render = new McpRenderDomain(facade, execution);
            this.visualInspect = new McpVisualInspectDomain(facade, execution, render, captureStore);
            this.captureCompare = new McpCaptureCompareDomain(execution, captureStore);
            this.poses = new McpPoseGridDomain(
                    facade,
                    execution,
                    render,
                    System::nanoTime,
                    McpHead3dLibrary.presetsOnly(),
                    event -> {},
                    poseExecutor,
                    captureStore);
            this.tools = McpToolCatalog.combine(
                    render.tools(), visualInspect.tools(), poses.tools(), captureCompare.tools());
        }

        private BufferedImage renderHook(
                McpSoftwarePoseEvaluator.ModelPoseSnapshot snap,
                Map<String, Float> desired,
                int width,
                int height,
                McpRenderGeometry.Crop crop) {
            renders++;
            if (renders == failRender) throw new IllegalStateException("private-render-secret");
            float vx = desired.getOrDefault("X", values[0]);
            float vy = desired.getOrDefault("Y", values[1]);
            renderedValues.add(List.of(vx, vy));
            duringRender.run();
            if (!useSyntheticRenderer) {
                return McpSoftwarePoseEvaluator.renderPose(snap, desired, width, height, crop);
            }
            var image = new BufferedImage(crop.width(), crop.height(), BufferedImage.TYPE_INT_ARGB);
            int[] full = new int[width * height];
            Arrays.fill(full, color(vx, vy));
            if (flash) {
                Arrays.fill(full, 0xff123456);
                if (vx == -.5f) {
                    full[3 * width + 4] = 0xffffffff;
                    full[5 * width + 7] = 0xffffffff;
                }
            }
            if (noise) {
                var random = new Random(renders);
                for (int i = 0; i < full.length; i++) full[i] = random.nextInt();
            }
            for (int row = 0; row < crop.height(); row++) {
                for (int col = 0; col < crop.width(); col++) {
                    image.setRGB(col, row, full[(crop.y() + row) * width + (crop.x() + col)]);
                }
            }
            return image;
        }

        private static FloatSequence floats(float... values) {
            return new FloatSequence() {
                @Override
                public int size() {
                    return values.length;
                }

                @Override
                public float get(int index) {
                    return values[index];
                }
            };
        }

        private static IntSequence ints(int... values) {
            return new IntSequence() {
                @Override
                public int size() {
                    return values.length;
                }

                @Override
                public int get(int index) {
                    return values[index];
                }
            };
        }

        private static Drawable createBoundQuadDrawable(boolean noisyTexture) {
            float[] baseVerts = {400f, 400f, 600f, 400f, 600f, 600f, 400f, 600f};
            float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
            int[] indices = {0, 1, 2, 0, 2, 3};
            final TexturePixels texture;
            if (noisyTexture) {
                int texSide = 512;
                int[] texPixels = new int[texSide * texSide];
                Random rng = new Random(12345L);
                for (int i = 0; i < texPixels.length; i++) {
                    texPixels[i] = 0xff000000 | (rng.nextInt() & 0x00ffffff);
                }
                texture = new TexturePixels(texSide, texSide, texPixels);
            } else {
                int[] texPixels = new int[16];
                Arrays.fill(texPixels, 0xff3388dd);
                texture = new TexturePixels(4, 4, texPixels);
            }
            var axisX = new ArtMeshAuthoringSnapshot.Axis(
                    "guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
            var axisY = new ArtMeshAuthoringSnapshot.Axis(
                    "guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
            var forms = new ArrayList<ArtMeshAuthoringSnapshot.Form>();
            var cells = new ArrayList<ArtMeshAuthoringSnapshot.Cell>();
            for (float kx : List.of(-1f, 0f, 1f)) {
                for (float ky : List.of(-1f, 0f, 1f)) {
                    float cx = noisyTexture ? 500f + kx * 5f : 500f + kx * 280f;
                    float cy = noisyTexture ? 500f + ky * 5f : 500f + ky * 280f;
                    float half = noisyTexture ? 500f : 120f;
                    String formGuid = "f-" + kx + "-" + ky;
                    forms.add(new ArtMeshAuthoringSnapshot.Form(
                            formGuid,
                            List.of(
                                    new Point2(cx - half, cy - half),
                                    new Point2(cx + half, cy - half),
                                    new Point2(cx + half, cy + half),
                                    new Point2(cx - half, cy + half)),
                            500,
                            Optional.of(1.0f)));
                    cells.add(new ArtMeshAuthoringSnapshot.Cell(
                            formGuid,
                            List.of(
                                    new ArtMeshAuthoringSnapshot.Coordinate("guid-x", kx),
                                    new ArtMeshAuthoringSnapshot.Coordinate("guid-y", ky))));
                }
            }
            var sourceGeom = new ArtMeshGeometry(
                    List.of(
                            new Point2(400f, 400f),
                            new Point2(600f, 400f),
                            new Point2(600f, 600f),
                            new Point2(400f, 600f)),
                    List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                    List.of(0, 1, 2, 0, 2, 3));
            var authoring = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId("eye"), "src-eye", sourceGeom, List.of(axisX, axisY), cells, forms, List.of());
            return proxy(Drawable.class, (m, a) -> switch (m) {
                case "id" -> new ArtMeshId("eye");
                case "name" -> "eye";
                case "parentDeformerId" -> Optional.empty();
                case "drawOrder", "getDrawOrder" -> 500;
                case "getOpacity" -> 1.0f;
                case "visibleInHierarchy", "visible" -> true;
                case "blendMode" -> BlendMode.NORMAL;
                case "multiplyColor", "screenColor" -> null;
                case "maskIds" -> List.of();
                case "texturePixels" -> Optional.of(texture);
                case "vertexUvs" -> floats(uvs);
                case "indices" -> ints(indices);
                case "vertexPositions" -> floats(baseVerts);
                case "authoringSnapshot" -> authoring;
                default -> throw new UnsupportedOperationException(m);
            });
        }

        private static Drawable createStaticQuadDrawable(
                String id,
                float minX,
                float minY,
                float maxX,
                float maxY,
                int argb,
                boolean visible,
                List<ArtMeshId> maskIds) {
            float[] verts = {minX, minY, maxX, minY, maxX, maxY, minX, maxY};
            float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
            int[] indices = {0, 1, 2, 0, 2, 3};
            int[] texPixels = new int[16];
            Arrays.fill(texPixels, argb);
            TexturePixels texture = new TexturePixels(4, 4, texPixels);
            return proxy(Drawable.class, (m, a) -> switch (m) {
                case "id" -> new ArtMeshId(id);
                case "name" -> id;
                case "parentDeformerId" -> Optional.empty();
                case "parentPartId" -> Optional.empty();
                case "drawOrder", "getDrawOrder" -> 400;
                case "getOpacity" -> 1.0f;
                case "visibleInHierarchy", "visible" -> visible;
                case "blendMode" -> BlendMode.NORMAL;
                case "multiplyColor", "screenColor" -> null;
                case "maskIds" -> maskIds;
                case "invertedMask" -> false;
                case "texturePixels" -> Optional.of(texture);
                case "vertexUvs" -> floats(uvs);
                case "indices" -> ints(indices);
                case "vertexPositions" -> floats(verts);
                case "authoringSnapshot" -> null;
                default -> throw new UnsupportedOperationException(m);
            });
        }

        private static RotationDeformer createRotationDeformer(String id, float originX, float originY, float angle) {
            RotationDeformerForm form = new RotationDeformerForm(angle, originX, originY, 1.0f, false, false);
            return proxy(RotationDeformer.class, (m, a) -> switch (m) {
                case "id" -> new DeformerId(id);
                case "name" -> id;
                case "parentDeformerId" -> Optional.empty();
                case "parentPartId" -> Optional.empty();
                case "visibleInHierarchy", "visible" -> true;
                case "getOpacity" -> 1.0f;
                case "multiplyColor", "screenColor" -> null;
                case "baseAngle" -> angle;
                case "form" -> form;
                case "authoringSnapshot" -> null;
                case "morphSnapshot" -> null;
                default -> throw new UnsupportedOperationException(m);
            });
        }

        private Parameter parameter(int index) {
            return proxy(Parameter.class, (m, a) -> switch (m) {
                case "id" -> new ParameterId(index == 0 || duplicateIds ? "X" : "Y");
                case "guid" -> index == 0 ? "guid-x" : "guid-y";
                case "getValue" -> {
                    if (readFailure) throw new SecurityException("private read failure");
                    yield values[index];
                }
                case "getMinimumValue" -> -1F;
                case "getMaximumValue" -> 1F;
                case "getDefaultValue" -> 0F;
                case "repeat" -> Optional.of(false);
                case "keyValues" -> floats(-1f, 0f, 1f);
                case "getParameterBindings" -> {
                    final String paramName = index == 0 ? "X" : "Y";
                    bindingReadsByParam.merge(paramName, 1, Integer::sum);
                    yield List.of(new ParameterBinding(
                            new ParameterBindingTarget(ParameterBindingTargetType.ART_MESH, "eye"),
                            new ParameterId(paramName),
                            ParameterBindingFamily.KEYFORM_GRID,
                            List.of(
                                    new ParameterBindingPoint(new ParameterBindingPointId("high"), 1f),
                                    new ParameterBindingPoint(new ParameterBindingPointId("low"), -1f),
                                    new ParameterBindingPoint(new ParameterBindingPointId("middle"), 0f))));
                }
                case "setValue" -> {
                    writes++;
                    throw new AssertionError("Detached read-only pose evaluator must never call Parameter.setValue");
                }
                default -> throw new UnsupportedOperationException(m);
            });
        }

        private HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    1,
                    revision,
                    0,
                    List.of(),
                    false,
                    false,
                    "document-binding",
                    "manager-binding");
        }

        List<Map<String, Object>> grid() {
            var result = new ArrayList<Map<String, Object>>();
            for (float x : List.of(-1F, 0F, 1F))
                for (float y : List.of(-1F, 0F, 1F)) result.add(pose("pose-" + result.size(), Map.of("X", x, "Y", y)));
            return result;
        }

        Map<String, Object> request(String id, List<Map<String, Object>> poses) {
            var state = output(call(McpRenderDomain.STATE, Map.of())).get("state");
            return new LinkedHashMap<>(Json.parseObject(Json.stringify(Map.of(
                    "operationId",
                    id,
                    "expectedState",
                    state,
                    "width",
                    2,
                    "height",
                    2,
                    "poses",
                    poses,
                    "timeBudgetMs",
                    30000,
                    "restorePolicy",
                    "always"))));
        }

        Map<String, Object> call(String name, Map<String, Object> args) {
            return tools.call(name, args);
        }
    }
}

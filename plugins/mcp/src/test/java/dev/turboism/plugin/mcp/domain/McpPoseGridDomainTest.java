package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.geometry.McpHead3dLibrary;
import dev.turboism.plugin.mcp.geometry.McpHead3dMesh;
import dev.turboism.plugin.mcp.geometry.McpHead3dRenderer;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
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
            assertNull(frame.get("modelToPixelTransform"));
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
        final Drawable quadMesh = createBoundQuadDrawable();
        final Drawables drawables = proxy(Drawables.class, (m, a) -> {
            if (m.equals("all")) return List.of(quadMesh);
            throw new UnsupportedOperationException(m);
        });
        final Deformers deformers = proxy(Deformers.class, (m, a) -> {
            if (m.equals("all")) return List.of();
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
        final McpPoseGridDomain poses;
        final McpToolCatalog tools;

        Fixture() {
            this(new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater()));
        }

        Fixture(McpExecutionBridge execution) {
            this.execution = execution;
            this.render = new McpRenderDomain(facade, execution);
            this.poses = new McpPoseGridDomain(
                    facade, execution, render, clock::get, McpHead3dLibrary.presetsOnly(), this::renderHook);
            this.tools = McpToolCatalog.combine(render.tools(), poses.tools());
        }

        private BufferedImage renderHook(
                McpSoftwarePoseEvaluator.ModelPoseSnapshot snap,
                Map<String, Float> desired,
                int width,
                int height,
                McpRenderDomain.Crop crop) {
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

        private static Drawable createBoundQuadDrawable() {
            float[] baseVerts = {400f, 400f, 600f, 400f, 600f, 600f, 400f, 600f};
            float[] uvs = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
            int[] indices = {0, 1, 2, 0, 2, 3};
            int[] texPixels = new int[16];
            Arrays.fill(texPixels, 0xff3388dd);
            var texture = new TexturePixels(4, 4, texPixels);
            var axisX = new ArtMeshAuthoringSnapshot.Axis(
                    "guid-x", new ParameterId("X"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
            var axisY = new ArtMeshAuthoringSnapshot.Axis(
                    "guid-y", new ParameterId("Y"), -1f, 0f, 1f, List.of(-1f, 0f, 1f));
            var forms = new ArrayList<ArtMeshAuthoringSnapshot.Form>();
            var cells = new ArrayList<ArtMeshAuthoringSnapshot.Cell>();
            for (float kx : List.of(-1f, 0f, 1f)) {
                for (float ky : List.of(-1f, 0f, 1f)) {
                    float cx = 500f + kx * 280f;
                    float cy = 500f + ky * 280f;
                    String formGuid = "f-" + kx + "-" + ky;
                    forms.add(new ArtMeshAuthoringSnapshot.Form(
                            formGuid,
                            List.of(
                                    new Point2(cx - 120f, cy - 120f),
                                    new Point2(cx + 120f, cy - 120f),
                                    new Point2(cx + 120f, cy + 120f),
                                    new Point2(cx - 120f, cy + 120f)),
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

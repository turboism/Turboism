package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.sdk.json.Json;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class McpPoseGridDomainTest {
    @Test
    void interpolationFindsAnInteriorFlashAndPreservesTheCompositeAndBindingKeys() throws Exception {
        var f = new Fixture();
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
        assertEquals(Map.of("x", 4, "y", 3, "width", 4, "height", 3), meta.get("crop"));
        assertEquals(9, f.renders);
        assertEquals(1, f.transactions);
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
        assertEquals(1, f.transactions);
    }

    @Test
    void changedPixelsRetainTheSameLocationsBeforeAndDuringAFlash() throws Exception {
        var f = new Fixture();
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
    }

    private static byte[] bytes(Object block) {
        return Base64.getDecoder().decode((String) ((Map<?, ?>) block).get("data"));
    }

    @Test
    void interpolationSeparatesMatrixNeighborsAndRefinesInPlaybackOrder() {
        var f = new Fixture();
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
        assertEquals(25, f.renders);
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
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
    }

    @Test
    void interpolationRejectsConflictsAndExcessPixelsBeforeWritesAndRestoresAfterFailure() {
        var f = new Fixture();
        for (var invalid : List.of(
                Map.<String, Object>of("parameterId", "X", "fixedParameters", Map.of("X", 0)),
                Map.<String, Object>of("parameterId", "X", "width", 1024, "height", 1024))) {
            assertEquals("INVALID_ARGUMENT", error(f.call(McpInterpolationSchemas.TOOL, invalid)));
        }
        assertEquals(0, f.transactions);
        f.failRender = 2;
        var failed = output(f.call(McpInterpolationSchemas.TOOL, Map.of("parameterId", "X", "width", 8, "height", 8)));
        assertEquals(false, failed.get("ok"));
        assertEquals(true, failed.get("parametersRestored"));
        assertEquals("ROLLED_BACK", failed.get("transactionOutcome"));
        assertArrayEquals(new float[] {.2f, .4f}, f.values);
    }

    @Test
    void ninePosesReturnNineRealPngsWithExactAttachmentMappingAndRestoreBaseline() throws Exception {
        var f = new Fixture();
        var request = f.request("nine", f.grid());
        request.put("autoRelease", false);
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var output = output(response);
        assertEquals("COMPLETED", output.get("outcome"), output.toString());
        assertEquals(true, output.get("parametersRestored"));
        assertEquals(1, f.transactions);
        assertEquals(9, f.renders);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
        assertNotNull(output.get("receipt"));
        assertEquals(
                "COMMITTED", output.get("transactionOutcome"), "A restored scan can still create one native Undo unit");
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
            var actual = (List<?>) frame.get("parameters");
            float x = 0, y = 0;
            for (Object value : actual) {
                var p = (Map<?, ?>) value;
                if (p.get("id").equals("X")) x = ((Number) p.get("value")).floatValue();
                else y = ((Number) p.get("value")).floatValue();
            }
            assertEquals(color(x, y), raster.getRGB(0, 0));
            assertNotNull(((Map<?, ?>) frame.get("state")).get("poseHash"));
        }
        assertEquals(9, hashes.size());
        assertEquals(response, f.call(McpPoseGridDomain.SCAN, request));
        assertEquals(9, f.renders);
    }

    @Test
    void defaultAutoReleaseSupportsConsecutiveScansAndMapSyntaxWithoutBoilerplate() {
        var f = new Fixture();
        for (int i = 0; i < 6; i++) {
            var response = f.call(
                    McpPoseGridDomain.SCAN,
                    Map.of(
                            "width",
                            2,
                            "height",
                            2,
                            "poses",
                            List.of(Map.of("label", "turn-" + i, "values", Map.of("X", 1F, "Y", -1F)))));
            assertEquals("COMPLETED", output(response).get("outcome"), response.toString());
            assertEquals(2, ((List<?>) response.get("content")).size());
        }
        assertEquals(6, f.renders);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void partialPoseDefinitionsAreRelativeToOriginalBaselineNotPreviousPose() {
        var f = new Fixture();
        var poses = List.of(pose("x-only", Map.of("X", 1F)), pose("y-only", Map.of("Y", -1F)));
        var result = output(f.call(McpPoseGridDomain.SCAN, f.request("partial", poses)));
        assertEquals("COMPLETED", result.get("outcome"));
        assertEquals(List.of(List.of(1F, .4F), List.of(.2F, -1F)), f.renderedValues);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void renderFailureReturnsPartialEvidenceAndRestoresParameters() {
        var f = new Fixture();
        f.failRender = 2;
        var response = f.call(McpPoseGridDomain.SCAN, f.request("failed", f.grid()));
        var output = output(response);
        assertEquals("FAILED", output.get("outcome"), output.toString());
        assertEquals(true, output.get("parametersRestored"));
        assertEquals("ROLLED_BACK", output.get("transactionOutcome"));
        assertEquals("RENDER_FAILED", output.get("failureCode"));
        assertEquals(1, ((List<?>) output.get("frames")).size());
        assertEquals(2, ((List<?>) response.get("content")).size());
        assertEquals(9, ((List<?>) output.get("poses")).size());
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
        assertFalse(output.toString().contains("private-render-secret"));
    }

    @Test
    void requestCancellationCrossesUiQueueButCannotSkipRestoration() {
        var f = new Fixture();
        var registry = new McpRequestRegistry();
        try (var scope = registry.enter("session", 1)) {
            var request = f.request("request-cancel", f.grid());
            f.duringRender = () -> registry.cancel("session", 1);
            var result = output(f.call(McpPoseGridDomain.SCAN, request));
            assertEquals("CANCELLED", result.get("outcome"));
            assertEquals(true, result.get("parametersRestored"));
        }
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void cooperativeDeadlineDoesNotInterruptNativeCallOrParameterRestoration() {
        var f = new Fixture();
        f.duringRender = () -> f.clock.set(31_000_000_000L);
        var result = output(f.call(McpPoseGridDomain.SCAN, f.request("deadline", f.grid())));
        assertEquals("TIME_BUDGET_EXCEEDED", result.get("outcome"));
        assertEquals(true, result.get("parametersRestored"));
        assertEquals(1, f.renders);
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void rendererSideEffectsAreRejectedAndFullBaselineIsChecked() {
        var f = new Fixture();
        f.duringRender = () -> f.values[1] = -.8F;
        var result =
                output(f.call(McpPoseGridDomain.SCAN, f.request("side-effect", List.of(pose("x", Map.of("X", 1F))))));
        assertEquals("FAILED", result.get("outcome"));
        assertEquals(true, result.get("parametersRestored"));
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
        assertEquals(0, ((List<?>) result.get("frames")).size());
    }

    @Test
    void switchedDocumentIsNeverWrittenDuringRestoreAndUnverifiedRecoveryIsExplicit() {
        var f = new Fixture();
        f.duringRender = () -> f.document = "other-document";
        var result = output(f.call(McpPoseGridDomain.SCAN, f.request("switch", f.grid())));
        assertEquals("OUTCOME_UNKNOWN", result.get("outcome"));
        assertEquals(false, result.get("parametersRestored"));
        assertEquals(0, f.wrongDocumentWrites);
        assertEquals(1, f.renders);
    }

    @Test
    void restorationSetterFailureUsesSdkRollbackAndRecoveryFailureRemainsUnknown() {
        for (boolean recover : List.of(true, false)) {
            var f = new Fixture();
            f.failWrite = 3;
            f.recover = recover;
            var result = output(f.call(
                    McpPoseGridDomain.SCAN, f.request("restore", List.of(pose("xy", Map.of("X", 1F, "Y", -1F))))));
            assertEquals(recover ? "FAILED" : "OUTCOME_UNKNOWN", result.get("outcome"), result.toString());
            assertEquals(recover, result.get("parametersRestored"));
            assertEquals("RESTORE_FAILED", result.get("failureCode"));
            if (recover) assertArrayEquals(new float[] {.2F, .4F}, f.values);
        }
    }

    @Test
    void unknownResponseAndConflictingReplayCannotStartAnotherScan() {
        var f = new Fixture();
        var request = f.request("lost", f.grid());
        f.loseResult = true;
        var response = f.call(McpPoseGridDomain.SCAN, request);
        assertEquals("OUTCOME_UNKNOWN", output(response).get("outcome"));
        assertEquals(response, f.call(McpPoseGridDomain.SCAN, request));
        assertEquals(9, f.renders);
        var changed = new HashMap<>(request);
        changed.put("width", 3);
        assertEquals("OPERATION_ID_CONFLICT", error(f.call(McpPoseGridDomain.SCAN, changed)));
    }

    @Test
    void rejectsStaleDuplicateOutOfRangeAndPixelBudgetBeforeAnyMutation() {
        var stale = new Fixture();
        var request = stale.request("stale", stale.grid());
        stale.values[0] = .3F;
        assertEquals(
                "NOT_APPLIED",
                output(stale.call(McpPoseGridDomain.SCAN, request)).get("outcome"));
        assertEquals(0, stale.transactions);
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
    }

    @Test
    void unavailableTransactionNeverWrites() {
        var f = new Fixture();
        var request = f.request("no-backend", f.grid());
        f.unavailable = true;
        var result = output(f.call(McpPoseGridDomain.SCAN, request));
        assertEquals("NOT_APPLIED", result.get("outcome"));
        assertEquals(0, f.writes);
        assertEquals(0, f.renders);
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
    void totalPngBudgetDiscardsOnlyOverBudgetFrameAndStillRestores() {
        var f = new Fixture();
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
        assertArrayEquals(new float[] {.2F, .4F}, f.values);
    }

    @Test
    void unchangedPoseDoesNotCallSettersOrProduceAnUndoEntry() {
        var f = new Fixture();
        var result = output(f.call(
                McpPoseGridDomain.SCAN,
                f.request("same-values", List.of(pose("baseline", Map.of("X", .2F, "Y", .4F))))));
        assertEquals("COMPLETED", result.get("outcome"));
        assertEquals("NO_CHANGE", result.get("transactionOutcome"));
        assertEquals(true, result.get("parametersRestored"));
        assertEquals(0, f.writes);
        assertEquals(1, f.renders);
        assertNull(((Map<?, ?>) result.get("receipt")).get("historyEntryId"));
    }

    @Test
    void emptyValuesMapRendersBaselinePoseWithinOutputContract() {
        var f = new Fixture();
        var result = output(f.call(
                McpPoseGridDomain.SCAN,
                Map.of("width", 2, "height", 2, "poses", List.of(Map.of("label", "default", "values", Map.of())))));
        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("COMPLETED", result.get("outcome"));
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
    void croppedPoseFramesKeepMappingAndRestoreBaseline() throws Exception {
        var f = new Fixture();
        var request = f.request("crop-grid", f.grid());
        var crop = Map.of("x", 1, "y", 0, "width", 1, "height", 2);
        request.put("crop", crop);
        request.put("autoRelease", false);
        var response = f.call(McpPoseGridDomain.SCAN, request);
        var r = output(response);
        assertEquals("COMPLETED", r.get("outcome"), r.toString());
        assertEquals(true, r.get("parametersRestored"));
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
    void invalidCropAndFullNativePixelBudgetRejectBeforeAnyPoseWrites() {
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
    void partialCroppedEvidenceSurvivesFailureAndRestoration() {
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
        assertEquals("ROLLED_BACK", r.get("transactionOutcome"));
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

    private static final class Fixture {
        float[] values = {.2F, .4F};
        String document = "document-1";
        int renders, writes, transactions, wrongDocumentWrites, failRender, failWrite;
        long revision = 2;
        boolean duplicateIds, readFailure, unavailable, loseResult, noise, forbidHost, recover = true;
        boolean flash;
        Runnable duringRender = () -> {};
        final AtomicLong clock = new AtomicLong();
        final Parameter x = parameter(0), y = parameter(1);
        final Parameters parameters = proxy(Parameters.class, (m, a) -> {
            if (m.equals("all")) return List.of(x, y);
            throw new UnsupportedOperationException(m);
        });
        final ModelSnapshot snapshot =
                new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
        final List<List<Float>> renderedValues = new ArrayList<>();
        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
            case "id" -> new ModelId("model-1");
            case "parameters" -> parameters;
            case "renderPixels" -> {
                renders++;
                if (renders == failRender) throw new IllegalStateException("private-render-secret");
                renderedValues.add(List.of(values[0], values[1]));
                int width = (int) a[0], height = (int) a[1];
                int[] pixels = new int[width * height];
                Arrays.fill(pixels, color(values[0], values[1]));
                if (flash) {
                    Arrays.fill(pixels, 0xff123456);
                    if (values[0] == -.5f) {
                        pixels[3 * width + 4] = 0xffffffff;
                        pixels[5 * width + 7] = 0xffffffff;
                    }
                }
                if (noise) {
                    var random = new Random(renders);
                    for (int i = 0; i < pixels.length; i++) pixels[i] = random.nextInt();
                }
                duringRender.run();
                yield new CubismRenderedPixels(width, height, pixels);
            }
            default -> throw new UnsupportedOperationException(m);
        });
        final AuthoringTransactionService transactionService = new AuthoringTransactionService() {
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                if (unavailable) return AuthoringTransactionResult.unavailable("simulated.unavailable");
                var before = history();
                var original = values.clone();
                int oldWrites = writes;
                T value;
                try {
                    value = work.run();
                } catch (Exception failure) {
                    var receipt = new AuthoringTransactionReceipt(
                            "tx-" + transactions, options.label(), before, history(), Optional.empty());
                    if (!recover || !document.equals("document-1"))
                        return AuthoringTransactionResult.recoveryFailed(receipt, "simulated.recovery-failed");
                    values = original;
                    return AuthoringTransactionResult.rolledBack(receipt, "simulated.rollback");
                }
                boolean changed = writes > oldWrites;
                if (changed) revision++;
                var receipt = new AuthoringTransactionReceipt(
                        "tx-" + transactions,
                        options.label(),
                        before,
                        history(),
                        changed ? Optional.of("entry-" + transactions) : Optional.empty());
                if (loseResult) throw new IllegalStateException("lost transaction result");
                return changed
                        ? AuthoringTransactionResult.committed(value, receipt)
                        : AuthoringTransactionResult.noChange(value, receipt);
            }
        };
        final CubismFacade facade = proxy(CubismFacade.class, (m, a) -> {
            if (forbidHost) throw new AssertionError("Retained raster check accessed host: " + m);
            return switch (m) {
                case "activeModelDocument" ->
                    Optional.of(new DocumentSnapshot(
                            document, "Model", "model.cmo3", Optional.empty(), Optional.of(snapshot)));
                case "activeModel" -> Optional.of(snapshot);
                case "model" -> (CubismModelAccess) () -> model;
                case "history" -> proxy(CubismHistory.class, (n, b) -> history());
                case "authoringTransactions" -> transactionService;
                default -> throw new UnsupportedOperationException(m);
            };
        });
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpRenderDomain render = new McpRenderDomain(facade, execution);
        final McpPoseGridDomain poses = new McpPoseGridDomain(facade, execution, render, clock::get);
        final McpToolCatalog tools = McpToolCatalog.combine(render.tools(), poses.tools());

        private Parameter parameter(int index) {
            return proxy(Parameter.class, (m, a) -> switch (m) {
                case "id" -> new ParameterId(index == 0 || duplicateIds ? "X" : "Y");
                case "getValue" -> {
                    if (readFailure) throw new SecurityException("private read failure");
                    yield values[index];
                }
                case "getMinimumValue" -> -1F;
                case "getMaximumValue" -> 1F;
                case "getDefaultValue" -> 0F;
                case "getParameterBindings" ->
                    List.of(new ParameterBinding(
                            new ParameterBindingTarget(ParameterBindingTargetType.ART_MESH, "eye"),
                            new ParameterId(index == 0 ? "X" : "Y"),
                            ParameterBindingFamily.KEYFORM_GRID,
                            List.of(
                                    new ParameterBindingPoint(new ParameterBindingPointId("high"), 1f),
                                    new ParameterBindingPoint(new ParameterBindingPointId("low"), -1f),
                                    new ParameterBindingPoint(new ParameterBindingPointId("middle"), 0f))));
                case "setValue" -> {
                    if (!document.equals("document-1")) {
                        wrongDocumentWrites++;
                        throw new IllegalStateException("Wrong document");
                    }
                    writes++;
                    if (writes == failWrite) throw new IllegalStateException("Injected setter failure");
                    values[index] = ((Number) a[0]).floatValue();
                    yield null;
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

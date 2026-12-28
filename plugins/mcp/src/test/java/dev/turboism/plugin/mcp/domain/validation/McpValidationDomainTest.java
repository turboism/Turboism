package dev.turboism.plugin.mcp.domain.validation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DeformerContainmentReport;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

final class McpValidationDomainTest {

    private static final ModelId MODEL_ID = new ModelId("model-1");

    @Test
    void artMeshTextureCoverageOptInAndDefaultChecksPreserveBackwardCompatibility() {
        final int[] solid = new int[16 * 16];
        Arrays.fill(solid, 0xFFCC8844);
        final TexturePixels pixels = new TexturePixels(16, 16, solid);

        final Fixture f = new Fixture();
        final AtomicInteger pixelReads = new AtomicInteger();
        f.addMesh("mesh-ok", quad(0f, 0f, 1f, 1f), modelImage("mesh-ok", "img-1"), Optional.of(pixels), pixelReads);

        // Default checks for art_mesh preserve backward compatibility (no texture_coverage, no pixel reads)
        final Map<String, Object> defaults = f.call(Map.of("kind", "art_mesh", "objectIds", List.of("mesh-ok")));
        assertEquals(true, defaults.get("ok"), defaults.toString());
        assertEquals(List.of("geometry", "continuity"), defaults.get("checks"));
        assertEquals("PASS", defaults.get("verdict"));
        assertEquals(0, pixelReads.get());
        final Map<?, ?> defaultRow = (Map<?, ?>) ((List<?>) defaults.get("results")).get(0);
        assertFalse(defaultRow.containsKey("textureCoverage"));
        assertTrue(McpJsonSchema.validates(defaults, (Map<String, Object>) f.tools
                .registration(McpValidationDomain.CHECK)
                .publicDefinition()
                .get("outputSchema")));

        final Map<String, Object> explicit = f.call(Map.of(
                "kind", "art_mesh",
                "objectIds", List.of("mesh-ok"),
                "checks", List.of("texture_coverage")));
        assertEquals(true, explicit.get("ok"), explicit.toString());
        assertEquals("PASS", explicit.get("verdict"));
        assertEquals(0, explicit.get("totalFindings"));
        assertEquals(1, pixelReads.get());
        final Map<?, ?> row = (Map<?, ?>) ((List<?>) explicit.get("results")).get(0);
        assertEquals("PASS", row.get("verdict"));
        final Map<?, ?> coverage = (Map<?, ?>) row.get("textureCoverage");
        assertNotNull(coverage);
        assertEquals("ANALYZED", coverage.get("status"));
        assertEquals("MODEL_IMAGE_FULL", coverage.get("coverageScope"));
        assertEquals(0, coverage.get("uncoveredOpaquePixels"));
        assertEquals(0, coverage.get("outOfBoundsTriangles"));
        assertTrue(McpJsonSchema.validates(explicit, (Map<String, Object>) f.tools
                .registration(McpValidationDomain.CHECK)
                .publicDefinition()
                .get("outputSchema")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void vtsAuditEvaluatesInlineAndGrantConfigsAndRespectsCancellation() {
        final String cleanJson = """
                {
                  "Name": "DemoModel",
                  "ModelID": "demo-vts-1",
                  "ParameterSettings": [
                    { "Name": "Pitch", "Input": "FaceAngleY", "InputRangeLower": -15, "InputRangeUpper": 15, "OutputRangeLower": -30, "OutputRangeUpper": 30, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamAngleY" },
                    { "Name": "Yaw", "Input": "FaceAngleX", "InputRangeLower": -30, "InputRangeUpper": 30, "OutputRangeLower": -30, "OutputRangeUpper": 30, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamAngleX" },
                    { "Name": "Roll", "Input": "FaceAngleZ", "InputRangeLower": -30, "InputRangeUpper": 30, "OutputRangeLower": -30, "OutputRangeUpper": 30, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamAngleZ" },
                    { "Name": "MouthOpen", "Input": "MouthOpen", "InputRangeLower": 0, "InputRangeUpper": 1, "OutputRangeLower": 0, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 0, "OutputLive2D": "ParamMouthOpenY" },
                    { "Name": "EyeL", "Input": "EyeOpenLeft", "InputRangeLower": 0, "InputRangeUpper": 1, "OutputRangeLower": 0, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 0, "OutputLive2D": "ParamEyeLOpen" },
                    { "Name": "EyeR", "Input": "EyeOpenRight", "InputRangeLower": 0, "InputRangeUpper": 1, "OutputRangeLower": 0, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 0, "OutputLive2D": "ParamEyeROpen" },
                    { "Name": "GazeX", "Input": "EyeRightX", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamEyeBallX" },
                    { "Name": "GazeY", "Input": "EyeRightY", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamEyeBallY" },
                    { "Name": "BrowL", "Input": "BrowLeftY", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamBrowLY" },
                    { "Name": "BrowR", "Input": "BrowRightY", "InputRangeLower": -1, "InputRangeUpper": 1, "OutputRangeLower": -1, "OutputRangeUpper": 1, "ClampInput": true, "ClampOutput": true, "Smoothing": 5, "OutputLive2D": "ParamBrowRY" }
                  ]
                }
                """;
        final Fixture f = new Fixture();
        final Map<String, Object> inlinePass = (Map<String, Object>) f.tools
                .call(McpValidationDomain.VTS_AUDIT, Map.of("vtubeJsonContent", cleanJson))
                .get("structuredContent");
        assertEquals(true, inlinePass.get("ok"), inlinePass.toString());
        assertEquals(true, inlinePass.get("passed"));
        assertEquals("PASS", inlinePass.get("verdict"));
        assertEquals(60, inlinePass.get("effectiveFps"));
        assertEquals(5, ((List<?>) inlinePass.get("gates")).size());

        // File grant path with UserFileAccessService
        final byte[] grantBytes = cleanJson.getBytes(StandardCharsets.UTF_8);
        final UserFileAccessService userFiles = new UserFileAccessService() {
            @Override
            public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
                final UserFileHandle handle = new UserFileHandle() {
                    private UserFileHandleState st = UserFileHandleState.ACTIVE;

                    @Override
                    public String id() {
                        return "handle-vts";
                    }

                    @Override
                    public String displayName() {
                        return "model.vtube.json";
                    }

                    @Override
                    public UserFileMode mode() {
                        return UserFileMode.READ;
                    }

                    @Override
                    public UserFileLifetime lifetime() {
                        return request.lifetime();
                    }

                    @Override
                    public UserFileHandleState state() {
                        return st;
                    }

                    @Override
                    public void revoke() {
                        st = UserFileHandleState.REVOKED;
                    }

                    @Override
                    public void close() {
                        st = UserFileHandleState.CLOSED;
                    }
                };
                return CompletableFuture.completedFuture(new UserFileRequestResult(
                        UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
            }

            @Override
            public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle h, final int max) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle h, final int max) {
                return CompletableFuture.completedFuture(
                        new UserFileReadResult<>(Optional.of(grantBytes), Optional.empty(), false));
            }

            @Override
            public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle h, final String t) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletionStage<UserFileWriteResult> writeBytesAtomic(final UserFileHandle h, final byte[] b) {
                throw new UnsupportedOperationException();
            }
        };
        final McpExecutionBridge bridge = new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater());
        final McpFileGrantDomain grants = new McpFileGrantDomain(userFiles, bridge);
        final McpToolCatalog grantValidationTools = new McpValidationDomain(
                        userFiles, grants, bridge, () -> new McpStoredAuthoringDomain.Context(f.model, f.binding))
                .tools();
        final McpRequestRegistry registry = new McpRequestRegistry();
        try (McpRequestRegistry.Scope scope = registry.enter("vts-session", "req-grant")) {
            final Map<String, Object> granted = (Map<String, Object>) grants.tools()
                    .call(
                            McpFileGrantDomain.REQUEST,
                            Map.of(
                                    "operationId", "vts-audit-grant",
                                    "mode", "READ",
                                    "purpose", "VTS audit",
                                    "allowedExtensions", List.of("json")))
                    .get("structuredContent");
            final String grantId = (String) granted.get("grantId");
            final Map<String, Object> grantAudit = (Map<String, Object>) grantValidationTools
                    .call(
                            McpValidationDomain.VTS_AUDIT,
                            Map.of("grantId", grantId, "gates", List.of("G-VTS1", "G-VTS3")))
                    .get("structuredContent");
            assertEquals(true, grantAudit.get("ok"), grantAudit.toString());
            assertEquals(true, grantAudit.get("passed"));
            assertEquals(2, ((List<?>) grantAudit.get("gates")).size());
        }

        // Cancellation aborts promptly
        try (McpRequestRegistry.Scope scope = registry.enter("vts-session", "req-cancel")) {
            registry.cancel("vts-session", "req-cancel");
            assertThrows(
                    CancellationException.class,
                    () -> grantValidationTools.call(
                            McpValidationDomain.VTS_AUDIT, Map.of("vtubeJsonContent", cleanJson)));
        }
    }

    @Test
    void batchValidationDeduplicatesSharedAtlasAndModelImageTextureReads() {
        // 64x64 atlas with Part A at [4..20, 4..20] and Part B at [40..56, 40..56]
        final int[] atlasArgb = new int[64 * 64];
        fillRect(atlasArgb, 64, 4, 4, 20, 20, 0xFFFF0000);
        fillRect(atlasArgb, 64, 40, 40, 56, 56, 0xFF00FF00);
        final TexturePixels atlas = new TexturePixels(64, 64, atlasArgb);

        final int[] modelImgArgb = new int[16 * 16];
        Arrays.fill(modelImgArgb, 0xFF0000FF);
        final TexturePixels modelImg = new TexturePixels(16, 16, modelImgArgb);

        final Fixture f = new Fixture();
        final AtomicInteger atlasReads = new AtomicInteger();
        final AtomicInteger imageReads = new AtomicInteger();
        f.addMesh(
                "atlas-a",
                quad(4f / 64f, 4f / 64f, 20f / 64f, 20f / 64f),
                atlasRegion("atlas-a", "atlas-0"),
                Optional.of(atlas),
                atlasReads);
        f.addMesh(
                "atlas-b",
                quad(40f / 64f, 40f / 64f, 56f / 64f, 56f / 64f),
                atlasRegion("atlas-b", "atlas-0"),
                Optional.of(atlas),
                atlasReads);
        f.addMesh("img-a", quad(0f, 0f, 1f, 1f), modelImage("img-a", "img-0"), Optional.of(modelImg), imageReads);
        f.addMesh("img-b", quad(0f, 0f, 1f, 1f), modelImage("img-b", "img-0"), Optional.of(modelImg), imageReads);

        final Map<String, Object> result = f.call(Map.of(
                "kind",
                "art_mesh",
                "objectIds",
                List.of("atlas-a", "atlas-b", "img-a", "img-b"),
                "checks",
                List.of("texture_coverage")));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("PASS", result.get("verdict"));
        assertEquals(1, atlasReads.get(), "shared TEXTURE_ATLAS_REGION must read texturePixels once");
        assertEquals(1, imageReads.get(), "shared MODEL_IMAGE must read texturePixels once");
        final List<?> rows = (List<?>) result.get("results");
        assertEquals(4, rows.size());
        final Map<?, ?> atlasRowA = (Map<?, ?>) ((Map<?, ?>) rows.get(0)).get("textureCoverage");
        final Map<?, ?> atlasRowB = (Map<?, ?>) ((Map<?, ?>) rows.get(1)).get("textureCoverage");
        assertEquals("ATLAS_UV_BOUNDS", atlasRowA.get("coverageScope"));
        assertEquals("ATLAS_UV_BOUNDS", atlasRowB.get("coverageScope"));
        assertEquals(0, atlasRowA.get("uncoveredOpaquePixels"));
        assertEquals(0, atlasRowB.get("uncoveredOpaquePixels"));
    }

    @Test
    void unavailableTextureReturnsSkippedCoverageStatusWithoutBlockingGeometryChecks() {
        final Fixture f = new Fixture();
        f.addMesh("mesh-no-tex", quad(0f, 0f, 1f, 1f), modelImage("mesh-no-tex", "img-missing"), Optional.empty());

        final Map<String, Object> result = f.call(Map.of(
                "kind",
                "art_mesh",
                "objectIds",
                List.of("mesh-no-tex"),
                "checks",
                List.of("geometry", "texture_coverage")));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("PASS", result.get("verdict"));
        final Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("results")).get(0);
        assertNull(row.get("error"));
        assertEquals("PASS", row.get("verdict"));
        final Map<?, ?> coverage = (Map<?, ?>) row.get("textureCoverage");
        assertEquals("TEXTURE_UNAVAILABLE", coverage.get("status"));
    }

    @Test
    void detectsUncoveredOpaqueExcessiveTransparentAndOutOfBoundsFindings() {
        final int[] argb = new int[16 * 16];
        Arrays.fill(argb, 0xFFFF0000);
        final TexturePixels pixels = new TexturePixels(16, 16, argb);

        final Fixture f = new Fixture();
        // Half quad with one OOB vertex
        final ArtMeshGeometry bad = new ArtMeshGeometry(
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f)),
                List.of(new Point2(0f, 0f), new Point2(1.2f, 0f), new Point2(1f, 1f)),
                List.of(0, 1, 2));
        f.addMesh("mesh-bad", bad, modelImage("mesh-bad", "img-1"), Optional.of(pixels));

        final Map<String, Object> result = f.call(
                Map.of("kind", "art_mesh", "objectIds", List.of("mesh-bad"), "checks", List.of("texture_coverage")));

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals("FINDINGS", result.get("verdict"));
        final Map<?, ?> row = (Map<?, ?>) ((List<?>) result.get("results")).get(0);
        final List<?> findings = (List<?>) row.get("findings");
        final List<String> codes = findings.stream()
                .map(item -> String.valueOf(((Map<?, ?>) item).get("code")))
                .toList();
        assertTrue(codes.contains("UV_OUT_OF_BOUNDS"), codes.toString());
        assertTrue(codes.contains("UNCOVERED_OPAQUE_PIXELS"), codes.toString());
        assertTrue(findings.stream().allMatch(item -> "texture_coverage".equals(((Map<?, ?>) item).get("category"))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidArgumentsFailBeforeUiDispatch() {
        try (InstrumentingUiScheduler ui = new InstrumentingUiScheduler()) {
            final ThreadedFixture f = new ThreadedFixture(ui);
            final McpRegisteredTool tool = f.tools.registration(McpValidationDomain.CHECK);
            final List<Map<String, Object>> invalidCases = List.of(
                    Map.of(),
                    Map.of("kind", "unknown_kind", "all", true),
                    Map.of("kind", "art_mesh", "objectIds", List.of()),
                    Map.of(
                            "kind",
                            "art_mesh",
                            "objectIds",
                            IntStream.range(0, 65).mapToObj(i -> "mesh-" + i).toList()),
                    Map.of("kind", "art_mesh", "all", true, "checks", List.of()),
                    Map.of("kind", "art_mesh", "all", true, "checks", List.of("not_a_check")));

            for (Map<String, Object> args : invalidCases) {
                ui.resetMetrics();
                final Map<String, Object> result =
                        (Map<String, Object>) tool.invokePublic(args).get("structuredContent");
                assertEquals(false, result.get("ok"), "expected failure for " + args + ": " + result);
                assertEquals("INVALID_ARGUMENT", result.get("error"), "expected INVALID_ARGUMENT for " + args);
                assertEquals(0, ui.dispatchCount(), "invalid args must not dispatch to UI thread: " + args);
                assertEquals(0, f.offEdtHostCalls.get());
            }

            // Also verify through McpToolCatalog.call for schema-valid arguments missing objectIds/all
            ui.resetMetrics();
            final Map<String, Object> missingTarget = f.callPublic(Map.of("kind", "art_mesh"));
            assertEquals(false, missingTarget.get("ok"));
            assertEquals("INVALID_ARGUMENT", missingTarget.get("error"));
            assertEquals(0, ui.dispatchCount());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void hostSnapshotReadsRunOnUiThreadWhileAnalysisRunsOffUiThreadAcrossAllKinds() {
        final int[] solid = new int[32 * 32];
        Arrays.fill(solid, 0xFFCC8844);
        final TexturePixels pixels = new TexturePixels(32, 32, solid);

        try (InstrumentingUiScheduler ui = new InstrumentingUiScheduler()) {
            final ThreadedFixture f = new ThreadedFixture(ui);
            final AtomicInteger pixelReads = new AtomicInteger();
            final AtomicInteger containmentReads = new AtomicInteger();
            f.addMesh(
                    "mesh-1",
                    quad(0f, 0f, 1f, 1f),
                    modelImage("mesh-1", "img-shared"),
                    Optional.of(pixels),
                    pixelReads);
            f.addMesh(
                    "mesh-2",
                    quad(0f, 0f, 1f, 1f),
                    modelImage("mesh-2", "img-shared"),
                    Optional.of(pixels),
                    pixelReads);
            f.addWarp("warp-1", containmentReads);
            f.addRotation("rot-1");

            final McpRegisteredTool tool = f.tools.registration(McpValidationDomain.CHECK);
            assertEquals(McpExecutionAffinity.UI_THREAD, tool.affinity());
            final Map<String, Object> outputSchema =
                    (Map<String, Object>) tool.publicDefinition().get("outputSchema");

            // 1. ArtMesh with geometry + continuity + texture_coverage (deduplicated texture read)
            ui.resetMetrics();
            f.offEdtHostCalls.set(0);
            final Map<String, Object> meshArgs = Map.of(
                    "kind",
                    "art_mesh",
                    "objectIds",
                    List.of("mesh-1", "mesh-2", "mesh-missing"),
                    "checks",
                    List.of("geometry", "continuity", "texture_coverage"));
            final Map<String, Object> meshPublic = f.callPublic(meshArgs);
            assertEquals(true, meshPublic.get("ok"), meshPublic.toString());
            assertEquals("PASS", meshPublic.get("verdict"));
            assertEquals(1, ui.dispatchCount(), "exactly one UI snapshot dispatch");
            assertEquals(0, f.offEdtHostCalls.get(), "no host reads off UI thread");
            assertEquals(1, pixelReads.get(), "shared texture must be read once on UI thread");
            assertTrue(McpJsonSchema.validates(meshPublic, outputSchema));
            final List<Map<String, Object>> meshRows = (List<Map<String, Object>>) meshPublic.get("results");
            assertEquals(3, meshRows.size());
            assertEquals("PASS", meshRows.get(0).get("verdict"));
            assertEquals("PASS", meshRows.get(1).get("verdict"));
            assertEquals("SKIPPED", meshRows.get(2).get("verdict"));
            assertNotNull(meshRows.get(2).get("error"));

            // Parity with in-process raw invocation on UI thread
            final Map<String, Object> meshRaw = f.callRawOnUi(meshArgs);
            assertEquals(meshRaw, meshPublic);

            // 2. WarpDeformer with warp + continuity + containment + type mismatch skipped row
            ui.resetMetrics();
            f.offEdtHostCalls.set(0);
            final Map<String, Object> warpArgs = Map.of(
                    "kind",
                    "warp_deformer",
                    "objectIds",
                    List.of("warp-1", "rot-1"),
                    "checks",
                    List.of("warp", "continuity", "containment"));
            final Map<String, Object> warpPublic = f.callPublic(warpArgs);
            assertEquals(true, warpPublic.get("ok"), warpPublic.toString());
            assertEquals(1, ui.dispatchCount());
            assertEquals(0, f.offEdtHostCalls.get());
            assertEquals(1, containmentReads.get(), "validateContainment must run on UI thread");
            assertTrue(McpJsonSchema.validates(warpPublic, outputSchema));
            final List<Map<String, Object>> warpRows = (List<Map<String, Object>>) warpPublic.get("results");
            assertEquals("PASS", warpRows.get(0).get("verdict"));
            assertEquals("SKIPPED", warpRows.get(1).get("verdict"));
            assertEquals(f.callRawOnUi(warpArgs), warpPublic);

            // 3. RotationDeformer with all=true
            ui.resetMetrics();
            f.offEdtHostCalls.set(0);
            final Map<String, Object> rotArgs = Map.of("kind", "rotation_deformer", "all", true);
            final Map<String, Object> rotPublic = f.callPublic(rotArgs);
            assertEquals(true, rotPublic.get("ok"), rotPublic.toString());
            assertEquals("PASS", rotPublic.get("verdict"));
            assertEquals(1, rotPublic.get("checkedCount"));
            assertEquals(1, ui.dispatchCount());
            assertEquals(0, f.offEdtHostCalls.get());
            assertTrue(McpJsonSchema.validates(rotPublic, outputSchema));
            assertEquals(f.callRawOnUi(rotArgs), rotPublic);

            // 4. Top-level NoModel maps to NO_ACTIVE_MODEL
            ui.resetMetrics();
            f.noModel = true;
            final Map<String, Object> noModelResult = f.callPublic(Map.of("kind", "art_mesh", "all", true));
            assertEquals(false, noModelResult.get("ok"));
            assertEquals("NO_ACTIVE_MODEL", noModelResult.get("error"));
            assertEquals(1, ui.dispatchCount());
        }
    }

    @Test
    void cancellationDuringComputeAbortsValidationPromptly() {
        try (InstrumentingUiScheduler ui = new InstrumentingUiScheduler()) {
            final McpRequestRegistry registry = new McpRequestRegistry();
            final ThreadedFixture f = new ThreadedFixture(ui);
            final AtomicInteger snapshotCount = new AtomicInteger();
            f.onSnapshot = () -> {
                if (snapshotCount.incrementAndGet() == 2) {
                    registry.cancel("sess-1", "req-cancel");
                }
            };
            f.addMesh("mesh-1", quad(0f, 0f, 1f, 1f), modelImage("mesh-1", "img-1"), Optional.empty());
            f.addMesh("mesh-2", quad(0f, 0f, 1f, 1f), modelImage("mesh-2", "img-1"), Optional.empty());

            final Map<String, Object> args =
                    Map.of("kind", "art_mesh", "objectIds", List.of("mesh-1", "mesh-2"), "checks", List.of("geometry"));
            final McpRegisteredTool tool = f.tools.registration(McpValidationDomain.CHECK);

            // 1. Standalone invokePublic throws CancellationException after snapshot before compute
            try (McpRequestRegistry.Scope ignored = registry.enter("sess-1", "req-cancel")) {
                assertThrows(CancellationException.class, () -> tool.invokePublic(args));
            }
            assertEquals(1, ui.dispatchCount());

            // 2. invokeRaw bypasses McpRegisteredTool's post-snapshot guard, proving computeCheck's own loop checks
            //    McpRequestRegistry.throwIfCancelled()
            snapshotCount.set(0);
            try (McpRequestRegistry.Scope ignored = registry.enter("sess-1", "req-cancel")) {
                assertThrows(CancellationException.class, () -> tool.invokeRaw(args));
            }
        }
    }

    @Test
    void benchmark64FoldedArtMeshesOffloadsAnalysisAndSerializationFromEdt() {
        final int meshCount = 64;
        final int grid = 24;
        final ArtMeshGeometry foldedMesh = foldedGridMesh(grid);
        final int[] texArgb = new int[256 * 256];
        Arrays.fill(texArgb, 0xFFDD7733);
        final TexturePixels texture = new TexturePixels(256, 256, texArgb);

        try (InstrumentingUiScheduler ui = new InstrumentingUiScheduler()) {
            final ThreadedFixture f = new ThreadedFixture(ui);
            final List<String> ids = new ArrayList<>(meshCount);
            for (int i = 0; i < meshCount; i++) {
                final String id = "folded-" + i;
                ids.add(id);
                f.addMesh(id, foldedMesh, modelImage(id, "shared-atlas"), Optional.of(texture));
            }
            final Map<String, Object> args = Map.of(
                    "kind",
                    "art_mesh",
                    "objectIds",
                    ids,
                    "checks",
                    List.of("geometry", "continuity", "texture_coverage"));
            final McpRegisteredTool tool = f.tools.registration(McpValidationDomain.CHECK);

            // Warmup both paths
            tool.invokePublic(args);
            f.execution.ui(() -> tool.invokeRaw(args));
            ui.awaitIdle();

            final int iterations = 3;
            long beforeEdtNanos = 0L;
            long afterEdtNanos = 0L;
            Map<String, Object> lastBefore = null;
            Map<String, Object> lastAfter = null;

            for (int i = 0; i < iterations; i++) {
                ui.resetMetrics();
                lastBefore = f.execution.ui(() -> tool.invokeRaw(args));
                ui.awaitIdle();
                beforeEdtNanos += ui.uiHoldNanos();

                ui.resetMetrics();
                f.offEdtHostCalls.set(0);
                lastAfter = tool.invokePublic(args);
                ui.awaitIdle();
                afterEdtNanos += ui.uiHoldNanos();
                assertEquals(0, f.offEdtHostCalls.get());
                assertEquals(1, ui.dispatchCount());
            }

            assertEquals(lastBefore, lastAfter, "split typedUiSnapshot output must match synchronous output");

            final double beforeEdtMs = (beforeEdtNanos / (double) iterations) / 1_000_000.0;
            final double afterEdtMs = (afterEdtNanos / (double) iterations) / 1_000_000.0;
            final double dropPct =
                    beforeEdtNanos > 0L ? (1.0 - ((double) afterEdtNanos / beforeEdtNanos)) * 100.0 : 0.0;

            System.out.printf(
                    "McpValidationDomain 64x(24x24 folded ArtMesh) EDT hold: before=%.2f ms, after=%.2f ms, drop=%.1f%%%n",
                    beforeEdtMs, afterEdtMs, dropPct);
            assertTrue(
                    dropPct >= 80.0,
                    String.format(
                            "expected >=80%% EDT hold-time reduction, got %.1f%% (before=%.2f ms, after=%.2f ms)",
                            dropPct, beforeEdtMs, afterEdtMs));
        }
    }

    private static ArtMeshGeometry foldedGridMesh(final int grid) {
        final int stride = grid + 1;
        final List<Point2> positions = new ArrayList<>(stride * stride);
        final List<Point2> uvs = new ArrayList<>(stride * stride);
        for (int y = 0; y <= grid; y++) {
            for (int x = 0; x <= grid; x++) {
                final float u = (float) x / grid;
                final float v = (float) y / grid;
                // Fold middle band back over itself to exercise triangle overlap & quality analysis
                final float px = (x >= grid / 3 && x <= (2 * grid) / 3) ? 1.0f - u : u;
                positions.add(new Point2(px, v));
                uvs.add(new Point2(u, v));
            }
        }
        final List<Integer> indices = new ArrayList<>(grid * grid * 6);
        for (int y = 0; y < grid; y++) {
            for (int x = 0; x < grid; x++) {
                final int a = y * stride + x;
                final int b = a + 1;
                final int c = a + stride;
                final int d = c + 1;
                indices.add(a);
                indices.add(b);
                indices.add(d);
                indices.add(a);
                indices.add(d);
                indices.add(c);
            }
        }
        return new ArtMeshGeometry(positions, uvs, indices);
    }

    private static ArtMeshGeometry quad(final float u0, final float v0, final float u1, final float v1) {
        final List<Point2> pts =
                List.of(new Point2(u0, v0), new Point2(u1, v0), new Point2(u1, v1), new Point2(u0, v1));
        return new ArtMeshGeometry(pts, pts, List.of(0, 1, 2, 0, 2, 3));
    }

    private static void fillRect(
            final int[] argb,
            final int width,
            final int x0,
            final int y0,
            final int x1,
            final int y1,
            final int color) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                argb[y * width + x] = color;
            }
        }
    }

    private static Optional<ArtMeshTextureInput> modelImage(final String meshId, final String imageId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(meshId),
                MODEL_ID,
                1L,
                ArtMeshTextureInput.Kind.MODEL_IMAGE,
                Optional.of(new ModelImageId(imageId)),
                Optional.empty()));
    }

    private static Optional<ArtMeshTextureInput> atlasRegion(final String meshId, final String atlasId) {
        return Optional.of(new ArtMeshTextureInput(
                new ArtMeshId(meshId),
                MODEL_ID,
                1L,
                ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                Optional.empty(),
                Optional.of(new TextureAtlasId(atlasId))));
    }

    private static final class Fixture {
        final Map<String, Drawable> drawablesById = new LinkedHashMap<>();
        final Map<String, Optional<ArtMeshTextureInput>> textureInputsById = new LinkedHashMap<>();
        final Map<String, Object> binding = Map.of(
                "documentId",
                "doc",
                "modelId",
                "model-1",
                "historyDocumentBinding",
                "hd",
                "historyManagerBinding",
                "hm",
                "historyGeneration",
                1L,
                "historyRevision",
                1L);

        final ModelTextures textures = proxy(ModelTextures.class, (name, args) -> switch (name) {
            case "textureInput" -> textureInputsById.getOrDefault(((ArtMeshId) args[0]).value(), Optional.empty());
            default -> throw new AssertionError("Unexpected ModelTextures method: " + name);
        });

        final Drawables drawables = proxy(Drawables.class, (name, args) -> switch (name) {
            case "find" -> {
                final String id = ((ArtMeshId) args[0]).value();
                final Drawable found = drawablesById.get(id);
                if (found == null) {
                    throw new NoSuchElementException("Unknown drawable: " + id);
                }
                yield found;
            }
            case "all" -> List.copyOf(drawablesById.values());
            default -> throw new AssertionError("Unexpected Drawables method: " + name);
        });

        final Parameters parameters = proxy(Parameters.class, (name, args) -> List.of());

        final CubismModel model = proxy(CubismModel.class, (name, args) -> switch (name) {
            case "drawables" -> drawables;
            case "textures" -> textures;
            case "parameters" -> parameters;
            default -> throw new AssertionError("Unexpected CubismModel method: " + name);
        });

        final McpToolCatalog tools = new McpValidationDomain(
                        new McpExecutionBridge(FakeDirectUiScheduler.immediateWithAssertionLater()),
                        () -> new McpStoredAuthoringDomain.Context(model, binding))
                .tools();

        void addMesh(
                final String id,
                final ArtMeshGeometry geometry,
                final Optional<ArtMeshTextureInput> textureInput,
                final Optional<TexturePixels> pixels) {
            addMesh(id, geometry, textureInput, pixels, new AtomicInteger());
        }

        void addMesh(
                final String id,
                final ArtMeshGeometry geometry,
                final Optional<ArtMeshTextureInput> textureInput,
                final Optional<TexturePixels> pixels,
                final AtomicInteger pixelReads) {
            final ArtMeshAuthoringSnapshot snap = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "src-" + id, geometry, List.of(), List.of(), List.of(), List.of());
            final Drawable drawable = proxy(Drawable.class, (name, args) -> switch (name) {
                case "id" -> new ArtMeshId(id);
                case "authoringSnapshot" -> snap;
                case "texturePixels" -> {
                    pixelReads.incrementAndGet();
                    yield pixels;
                }
                default -> throw new AssertionError("Unexpected Drawable method: " + name);
            });
            drawablesById.put(id, drawable);
            textureInputsById.put(id, textureInput);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final Map<String, Object> args) {
            return (Map<String, Object>)
                    tools.call(McpValidationDomain.CHECK, args).get("structuredContent");
        }
    }

    private static final class InstrumentingUiScheduler implements UiScheduler, AutoCloseable {
        private final AtomicReference<Thread> uiThread = new AtomicReference<>();
        private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "mcp-validation-test-ui-edt");
            thread.setDaemon(true);
            uiThread.set(thread);
            return thread;
        });
        private final AtomicInteger dispatches = new AtomicInteger();
        private final AtomicLong holdNanos = new AtomicLong();

        boolean isOnUiThread() {
            return Thread.currentThread() == uiThread.get();
        }

        void resetMetrics() {
            awaitIdle();
            dispatches.set(0);
            holdNanos.set(0);
        }

        void awaitIdle() {
            try {
                executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError("UI scheduler did not drain", failure);
            }
        }

        int dispatchCount() {
            return dispatches.get();
        }

        long uiHoldNanos() {
            return holdNanos.get();
        }

        @Override
        public Registration runOnUiThread(final Runnable action) {
            dispatches.incrementAndGet();
            executor.execute(() -> {
                final long start = System.nanoTime();
                try {
                    action.run();
                } finally {
                    holdNanos.addAndGet(System.nanoTime() - start);
                }
            });
            return () -> {};
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable action, final Duration delay) {
            return runOnUiThread(action);
        }

        @Override
        public void close() {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final class ThreadedFixture {
        final InstrumentingUiScheduler ui;
        final McpExecutionBridge execution;
        final AtomicInteger offEdtHostCalls = new AtomicInteger();
        final Map<String, Drawable> drawablesById = new LinkedHashMap<>();
        final Map<String, Deformer> deformersById = new LinkedHashMap<>();
        final Map<String, WarpDeformer> warpsById = new LinkedHashMap<>();
        final Map<String, RotationDeformer> rotationsById = new LinkedHashMap<>();
        final Map<String, Optional<ArtMeshTextureInput>> textureInputsById = new LinkedHashMap<>();
        final Map<String, Object> binding = Map.of(
                "documentId",
                "doc",
                "modelId",
                "model-1",
                "historyDocumentBinding",
                "hd",
                "historyManagerBinding",
                "hm",
                "historyGeneration",
                1L,
                "historyRevision",
                1L);
        volatile boolean noModel;
        volatile Runnable onSnapshot;

        final ModelTextures textures;
        final Drawables drawables;
        final Deformers deformers;
        final WarpDeformers warpDeformers;
        final RotationDeformers rotationDeformers;
        final CubismModel model;
        final McpToolCatalog tools;

        ThreadedFixture(final InstrumentingUiScheduler ui) {
            this.ui = ui;
            this.execution = new McpExecutionBridge(ui);
            this.textures = proxy(ModelTextures.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "textureInput" ->
                        textureInputsById.getOrDefault(((ArtMeshId) args[0]).value(), Optional.empty());
                    default -> throw new AssertionError("Unexpected ModelTextures method: " + name);
                };
            });
            this.drawables = proxy(Drawables.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "find" -> {
                        final String id = ((ArtMeshId) args[0]).value();
                        final Drawable found = drawablesById.get(id);
                        if (found == null) throw new NoSuchElementException("Unknown drawable: " + id);
                        yield found;
                    }
                    case "all" -> List.copyOf(drawablesById.values());
                    default -> throw new AssertionError("Unexpected Drawables method: " + name);
                };
            });
            this.deformers = proxy(Deformers.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "find" -> {
                        final String id = ((DeformerId) args[0]).value();
                        final Deformer found = deformersById.get(id);
                        if (found == null) throw new NoSuchElementException("Unknown deformer: " + id);
                        yield found;
                    }
                    case "all" -> List.copyOf(deformersById.values());
                    default -> throw new AssertionError("Unexpected Deformers method: " + name);
                };
            });
            this.warpDeformers = proxy(WarpDeformers.class, (name, args) -> {
                checkUiThread();
                if ("all".equals(name)) return List.copyOf(warpsById.values());
                throw new AssertionError("Unexpected WarpDeformers method: " + name);
            });
            this.rotationDeformers = proxy(RotationDeformers.class, (name, args) -> {
                checkUiThread();
                if ("all".equals(name)) return List.copyOf(rotationsById.values());
                throw new AssertionError("Unexpected RotationDeformers method: " + name);
            });
            this.model = proxy(CubismModel.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "drawables" -> drawables;
                    case "deformers" -> deformers;
                    case "warpDeformers" -> warpDeformers;
                    case "rotationDeformers" -> rotationDeformers;
                    case "textures" -> textures;
                    default -> throw new AssertionError("Unexpected CubismModel method: " + name);
                };
            });
            this.tools = new McpValidationDomain(execution, () -> {
                        checkUiThread();
                        if (noModel) throw new McpStoredAuthoringDomain.NoModel();
                        return new McpStoredAuthoringDomain.Context(model, binding);
                    })
                    .tools();
        }

        private void checkUiThread() {
            if (!ui.isOnUiThread()) {
                offEdtHostCalls.incrementAndGet();
            }
        }

        void addMesh(
                final String id,
                final ArtMeshGeometry geometry,
                final Optional<ArtMeshTextureInput> textureInput,
                final Optional<TexturePixels> pixels) {
            addMesh(id, geometry, textureInput, pixels, new AtomicInteger());
        }

        void addMesh(
                final String id,
                final ArtMeshGeometry geometry,
                final Optional<ArtMeshTextureInput> textureInput,
                final Optional<TexturePixels> pixels,
                final AtomicInteger pixelReads) {
            final ArtMeshAuthoringSnapshot snap = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "src-" + id, geometry, List.of(), List.of(), List.of(), List.of());
            final Drawable drawable = proxy(Drawable.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "id" -> new ArtMeshId(id);
                    case "authoringSnapshot" -> {
                        final Runnable hook = onSnapshot;
                        if (hook != null) hook.run();
                        yield snap;
                    }
                    case "texturePixels" -> {
                        pixelReads.incrementAndGet();
                        yield pixels;
                    }
                    default -> throw new AssertionError("Unexpected Drawable method: " + name);
                };
            });
            drawablesById.put(id, drawable);
            textureInputsById.put(id, textureInput);
        }

        void addWarp(final String id, final AtomicInteger containmentReads) {
            final DeformerId deformerId = new DeformerId(id);
            final WarpAuthoringSnapshot snap =
                    new WarpAuthoringSnapshot(deformerId, "src-" + id, 1, 1, false, List.of(), List.of(), List.of());
            final DeformerContainmentReport report = new DeformerContainmentReport(deformerId, 1, 4, 0, List.of());
            final WarpDeformer warp = proxy(WarpDeformer.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "id" -> deformerId;
                    case "authoringSnapshot" -> snap;
                    case "validateContainment" -> {
                        containmentReads.incrementAndGet();
                        yield report;
                    }
                    default -> throw new AssertionError("Unexpected WarpDeformer method: " + name);
                };
            });
            deformersById.put(id, warp);
            warpsById.put(id, warp);
        }

        void addRotation(final String id) {
            final DeformerId deformerId = new DeformerId(id);
            final RotationAuthoringSnapshot snap =
                    new RotationAuthoringSnapshot(deformerId, "src-" + id, 0f, List.of(), List.of(), List.of());
            final RotationDeformer rotation = proxy(RotationDeformer.class, (name, args) -> {
                checkUiThread();
                return switch (name) {
                    case "id" -> deformerId;
                    case "authoringSnapshot" -> snap;
                    default -> throw new AssertionError("Unexpected RotationDeformer method: " + name);
                };
            });
            deformersById.put(id, rotation);
            rotationsById.put(id, rotation);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> callPublic(final Map<String, Object> args) {
            return (Map<String, Object>)
                    tools.call(McpValidationDomain.CHECK, args).get("structuredContent");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> callRawOnUi(final Map<String, Object> args) {
            final McpRegisteredTool tool = tools.registration(McpValidationDomain.CHECK);
            return (Map<String, Object>)
                    execution.ui(() -> tool.invokeRaw(args)).get("structuredContent");
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> body) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> body.apply(m.getName(), a));
    }
}

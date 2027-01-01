package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditDomain;
import dev.turboism.plugin.mcp.domain.mesh.drawable.McpAutoMeshAlgorithmDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshEditResult;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshPointPosition;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.AutoMeshPreset;
import dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DrawOrderShift;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class McpModelingApisTest {

    @Test
    @SuppressWarnings("unchecked")
    void autoMeshPassesAllEightNativeAutoMeshOptionsAndDistinctDeformationPreset() {
        final ArtMeshGeometry quad = unitQuad();
        final RecordingDrawable mesh = new RecordingDrawable("ArtMeshHead", "PartHead", quad, 500);
        final Harness harness = new Harness(List.of(mesh), List.of(new FakePart("PartHead", null)), new FakeRegistry());
        final McpToolCatalog catalog = harness.geometryDomain().tools();

        final Map<String, Object> deformationResult = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.AUTO_MESH,
                        Map.of("preset", "deformation", "artMeshIds", List.of("ArtMeshHead")))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, deformationResult.get("ok"));
        assertEquals("deformation", deformationResult.get("preset"));
        final Map<String, Object> deformationOpts = (Map<String, Object>) deformationResult.get("options");
        assertEquals(NativeAutoMeshOptions.deformation().outerDensity(), deformationOpts.get("outerDensity"));
        assertNotEquals(NativeAutoMeshOptions.heavy(), NativeAutoMeshOptions.deformation());

        final Map<String, Object> customArgs = new LinkedHashMap<>();
        customArgs.put("preset", "standard");
        customArgs.put("artMeshIds", List.of("ArtMeshHead"));
        customArgs.put("outerDensity", 33);
        customArgs.put("innerDensity", 22);
        customArgs.put("margin", 11);
        customArgs.put("innerMargin", 9);
        customArgs.put("minMargin", 4);
        customArgs.put("densityScale", 1.25);
        customArgs.put("minBoundsPt", 7);
        customArgs.put("thresholdAlpha", 16);

        final Map<String, Object> customResult = (Map<String, Object>)
                catalog.call(McpArtMeshGeometryDomain.AUTO_MESH, customArgs).get("structuredContent");
        assertEquals(Boolean.TRUE, customResult.get("ok"));
        assertEquals(1, customResult.get("processedCount"));
        assertEquals(1, mesh.nativeOptionsCalls.size());
        final NativeAutoMeshOptions captured = mesh.nativeOptionsCalls.get(0);
        assertEquals(new NativeAutoMeshOptions(33, 22, 11, 9, 4, 1.25f, 7, 16), captured);
    }

    @Test
    @SuppressWarnings("unchecked")
    void autoMeshRunsRegisteredAlgorithmAndReplacesGeometry() {
        final ArtMeshGeometry quad = unitQuad();
        final RecordingDrawable mesh = new RecordingDrawable("ArtMeshHair", "PartHead", quad, 500);
        final FakeRegistry registry = new FakeRegistry();
        final Harness harness = new Harness(List.of(mesh), List.of(new FakePart("PartHead", null)), registry);
        final McpToolCatalog catalog = harness.geometryDomain().tools();

        final Map<String, Object> result = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.AUTO_MESH,
                        Map.of(
                                "artMeshIds",
                                List.of("ArtMeshHair"),
                                "algorithmId",
                                "example.custom",
                                "algorithmParameters",
                                Map.of("density", "12")))
                .get("structuredContent");

        assertEquals(Boolean.TRUE, result.get("ok"));
        assertEquals("example.custom", result.get("algorithmId"));
        assertEquals(1, result.get("processedCount"));
        assertEquals("12", registry.lastComputedParams.get("density"));
        assertNotNull(mesh.replacedGeometry);
        assertEquals(5, mesh.replacedGeometry.positions().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void resizeWithScaleSupportsExplicitAndDefaultCenterAnchor() {
        final ArtMeshGeometry quad = unitQuad();
        final RecordingDrawable mesh = new RecordingDrawable("ArtMeshEye", "PartHead", quad, 500);
        final Harness harness = new Harness(List.of(mesh), List.of(new FakePart("PartHead", null)), new FakeRegistry());
        final McpToolCatalog catalog = harness.geometryDomain().tools();

        final Map<String, Object> explicit = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.RESIZE_WITH_SCALE,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEye",
                                "scaleX",
                                2.0,
                                "scaleY",
                                0.5,
                                "anchor",
                                Map.of("x", 1.0, "y", 2.0)))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, explicit.get("ok"));
        assertEquals(2.0f, mesh.lastScaleX);
        assertEquals(0.5f, mesh.lastScaleY);
        assertEquals(new Point2(1.0f, 2.0f), mesh.lastAnchor);

        final Map<String, Object> defaultAnchor = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.RESIZE_WITH_SCALE,
                        Map.of("artMeshId", "ArtMeshEye", "scaleX", 1.5, "scaleY", 1.5))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, defaultAnchor.get("ok"));
        assertEquals(new Point2(5.0f, 5.0f), mesh.lastAnchor);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shiftDrawOrdersAppliesRelativeAbsolutePartSubtreeAndClamping() {
        final RecordingDrawable a = new RecordingDrawable("ArtMeshA", "PartChild", unitQuad(), 500);
        final RecordingDrawable b = new RecordingDrawable("ArtMeshB", "PartChild", unitQuad(), 990);
        final RecordingDrawable c = new RecordingDrawable("ArtMeshC", "PartOther", unitQuad(), 100);
        final Harness harness = new Harness(
                List.of(a, b, c),
                List.of(
                        new FakePart("PartRoot", null),
                        new FakePart("PartChild", "PartRoot"),
                        new FakePart("PartOther", null)),
                new FakeRegistry());
        final McpToolCatalog catalog = harness.geometryDomain().tools();

        final Map<String, Object> rel = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.SHIFT_DRAW_ORDERS, Map.of("partIds", List.of("PartRoot"), "delta", 25))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, rel.get("ok"));
        assertEquals(2, rel.get("updatedCount"));
        assertEquals(525, a.drawOrder);
        assertEquals(1000, b.drawOrder); // clamped to 1000
        assertEquals(100, c.drawOrder); // untouched

        final Map<String, Object> perItem = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.SHIFT_DRAW_ORDERS,
                        Map.of(
                                "items",
                                List.of(
                                        Map.of("artMeshId", "ArtMeshA", "drawOrder", -50),
                                        Map.of("artMeshId", "ArtMeshC", "delta", 50))))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, perItem.get("ok"));
        assertEquals(2, perItem.get("updatedCount"));
        assertEquals(0, a.drawOrder); // clamped to 0
        assertEquals(150, c.drawOrder);
    }

    @Test
    @SuppressWarnings("unchecked")
    void topologyOpDispatchesFitContourAutoConnectAndResetAndFailsClosed() {
        final RecordingDrawable mesh = new RecordingDrawable("ArtMeshBody", "PartRoot", unitQuad(), 500);
        final Harness harness = new Harness(List.of(mesh), List.of(new FakePart("PartRoot", null)), new FakeRegistry());
        final McpToolCatalog catalog = harness.geometryDomain().tools();

        for (String op : List.of("fit_contour", "auto_connect", "reset")) {
            final Map<String, Object> res = (Map<String, Object>) catalog.call(
                            McpArtMeshGeometryDomain.TOPOLOGY_OP, Map.of("artMeshId", "ArtMeshBody", "operation", op))
                    .get("structuredContent");
            assertEquals(Boolean.TRUE, res.get("ok"));
            assertEquals(Boolean.TRUE, res.get("applied"));
            assertEquals(op, res.get("operation"));
        }
        assertEquals(List.of("fitMeshContour", "autoConnectMesh", "resetMesh"), mesh.topologyOps);

        mesh.rejectTopology = true;
        final Map<String, Object> unsupported = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.TOPOLOGY_OP, Map.of("artMeshId", "ArtMeshBody", "operation", "reset"))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, unsupported.get("ok"));
        assertEquals("UNAVAILABLE", unsupported.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void autoMeshAlgorithmDomainInspectsAndConfiguresAndFailsClosedWhenUnavailable() {
        final FakeRegistry registry = new FakeRegistry();
        final McpExecutionBridge execution = directExecution();
        final McpToolCatalog catalog = new McpAutoMeshAlgorithmDomain(registry, execution).tools();

        final Map<String, Object> inspect =
                (Map<String, Object>) catalog.call(McpAutoMeshAlgorithmDomain.ALGORITHMS_INSPECT, Map.of())
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, inspect.get("ok"));
        assertEquals(Boolean.TRUE, inspect.get("available"));
        assertEquals(1, ((List<?>) inspect.get("algorithms")).size());

        final Map<String, Object> select = (Map<String, Object>) catalog.call(
                        McpAutoMeshAlgorithmDomain.ALGORITHMS_CONFIGURE,
                        Map.of("action", "select", "algorithmId", "example.custom"))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, select.get("ok"));
        assertEquals("example.custom", registry.selectedId);

        final Map<String, Object> preset = (Map<String, Object>) catalog.call(
                        McpAutoMeshAlgorithmDomain.ALGORITHMS_CONFIGURE,
                        Map.of("action", "select_preset", "algorithmId", "example.custom", "presetName", "Fine"))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, preset.get("ok"));
        assertEquals("Fine", registry.selectedPreset);

        final Map<String, Object> setParam = (Map<String, Object>) catalog.call(
                        McpAutoMeshAlgorithmDomain.ALGORITHMS_CONFIGURE,
                        Map.of(
                                "action",
                                "set_parameter",
                                "algorithmId",
                                "example.custom",
                                "parameterId",
                                "density",
                                "value",
                                "42"))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, setParam.get("ok"));
        assertEquals("42", registry.paramValues.get("density"));

        final McpToolCatalog unavailableCatalog =
                new McpAutoMeshAlgorithmDomain(AutoMeshAlgorithmRegistry.unavailable(), execution).tools();
        final Map<String, Object> unavailable = (Map<String, Object>) unavailableCatalog
                .call(
                        McpAutoMeshAlgorithmDomain.ALGORITHMS_CONFIGURE,
                        Map.of("action", "select", "algorithmId", "example.custom"))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, unavailable.get("ok"));
        assertEquals("UNAVAILABLE", unavailable.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void meshEditDomainSupportsStatelessArtMeshEditsAndSessionFallback() {
        final RecordingDrawable mesh = new RecordingDrawable("ArtMeshRibbon", "PartRoot", unitQuad(), 500);
        final Harness harness = new Harness(List.of(mesh), List.of(new FakePart("PartRoot", null)), new FakeRegistry());
        final McpToolCatalog catalog =
                new McpMeshEditDomain(MeshEditService.unavailable(), directExecution(), harness::context).tools();

        final Map<String, Object> snap = (Map<String, Object>)
                catalog.call(McpMeshEditDomain.EDIT_SNAPSHOT, Map.of("artMeshId", "ArtMeshRibbon"))
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, snap.get("ok"));
        assertEquals(4, ((List<?>) snap.get("points")).size());
        final List<Map<String, Object>> snapEdges = (List<Map<String, Object>>) snap.get("edges");
        assertEquals(5, snapEdges.size());
        assertEquals(
                4L,
                snapEdges.stream().filter(e -> "BORDER".equals(e.get("kind"))).count(),
                "perimeter edges must be classified as BORDER");
        assertEquals(
                1L,
                snapEdges.stream().filter(e -> "INNER".equals(e.get("kind"))).count(),
                "interior diagonal edge must be classified as INNER");

        final Map<String, Object> add = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_POINTS_EDGES,
                        Map.of(
                                "artMeshId",
                                "ArtMeshRibbon",
                                "operation",
                                "add_points",
                                "points",
                                List.of(Map.of("x", 5.0, "y", 5.0))))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, add.get("ok"));
        assertEquals(5, add.get("vertexCount"));
        assertEquals(5, mesh.geometry.positions().size());

        final Map<String, Object> move = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_POINTS_EDGES,
                        Map.of(
                                "artMeshId",
                                "ArtMeshRibbon",
                                "operation",
                                "move_points",
                                "points",
                                List.of(Map.of("id", 4, "x", 6.0, "y", 4.0))))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, move.get("ok"));
        assertEquals(new Point2(6.0f, 4.0f), mesh.geometry.positions().get(4));

        final Map<String, Object> delete = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_POINTS_EDGES,
                        Map.of(
                                "artMeshId",
                                "ArtMeshRibbon",
                                "operation",
                                "delete_points",
                                "points",
                                List.of(Map.of("id", 4))))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, delete.get("ok"));
        assertEquals(4, delete.get("vertexCount"));

        // Without artMeshId and with unavailable MeshEditService, snapshot reports available=false and edits fail
        // closed.
        final Map<String, Object> unavailableSnap = (Map<String, Object>)
                catalog.call(McpMeshEditDomain.EDIT_SNAPSHOT, Map.of()).get("structuredContent");
        assertEquals(Boolean.TRUE, unavailableSnap.get("ok"));
        assertEquals(Boolean.FALSE, unavailableSnap.get("available"));
        final Map<String, Object> unavailableEdit = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_POINTS_EDGES,
                        Map.of("operation", "add_points", "points", List.of(Map.of("x", 1.0, "y", 2.0))))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, unavailableEdit.get("ok"));
        assertEquals("UNAVAILABLE", unavailableEdit.get("error"));

        // With available MeshEditService, delegates session snapshot and add_points.
        final FakeMeshEditService service = new FakeMeshEditService();
        final McpToolCatalog sessionCatalog =
                new McpMeshEditDomain(service, directExecution(), harness::context).tools();
        final Map<String, Object> sessionSnap = (Map<String, Object>)
                sessionCatalog.call(McpMeshEditDomain.EDIT_SNAPSHOT, Map.of()).get("structuredContent");
        assertEquals(Boolean.TRUE, sessionSnap.get("ok"));
        assertEquals(Boolean.TRUE, sessionSnap.get("available"));

        final Map<String, Object> sessionAdd = (Map<String, Object>) sessionCatalog
                .call(
                        McpMeshEditDomain.EDIT_POINTS_EDGES,
                        Map.of("operation", "add_points", "points", List.of(Map.of("x", 1.0, "y", 2.0))))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, sessionAdd.get("ok"));
        assertEquals(1, service.addPointCalls);
    }

    @Test
    @SuppressWarnings("unchecked")
    void artMeshExtensionToolsReadWriteSmoothingMeshLockStoredOptionsAndPresets() {
        final RecordingDrawable mesh = new RecordingDrawable("ArtMeshHair", "PartHead", unitQuad(), 500);
        final Harness harness = new Harness(List.of(mesh), List.of(new FakePart("PartHead", null)), new FakeRegistry());
        final McpToolCatalog catalog = harness.geometryDomain().tools();

        // Verify tool metadata (versionSupport, effect, affinity)
        final List<String> expectedVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        for (String readTool :
                List.of(McpArtMeshGeometryDomain.GET_EXTENSIONS, McpArtMeshGeometryDomain.LIST_AUTO_MESH_PRESETS)) {
            final McpRegisteredTool reg = catalog.registration(readTool);
            assertNotNull(reg, "Missing tool registration: " + readTool);
            assertEquals(expectedVersions, reg.versionSupport().supportedVersions());
            assertEquals(McpOperationEffect.READ, reg.effect());
            assertEquals(McpExecutionAffinity.UI_THREAD, reg.affinity());
        }
        for (String writeTool : List.of(
                McpArtMeshGeometryDomain.SET_SMOOTHING,
                McpArtMeshGeometryDomain.SET_MESH_LOCK,
                McpArtMeshGeometryDomain.SET_STORED_AUTO_MESH_OPTIONS,
                McpArtMeshGeometryDomain.APPLY_AUTO_MESH_PRESET)) {
            final McpRegisteredTool reg = catalog.registration(writeTool);
            assertNotNull(reg, "Missing tool registration: " + writeTool);
            assertEquals(expectedVersions, reg.versionSupport().supportedVersions());
            assertEquals(McpOperationEffect.UNDOABLE_WRITE, reg.effect());
            assertEquals(McpExecutionAffinity.UI_THREAD, reg.affinity());
        }

        // Initial read
        final Map<String, Object> initial = (Map<String, Object>)
                catalog.call(McpArtMeshGeometryDomain.GET_EXTENSIONS, Map.of("artMeshId", "ArtMeshHair"))
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, initial.get("ok"));
        assertEquals(Boolean.FALSE, initial.get("meshLocked"));
        assertEquals(Boolean.FALSE, ((Map<String, Object>) initial.get("smoothing")).get("enabled"));

        // Write smoothing
        final Map<String, Object> setSmooth = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.SET_SMOOTHING,
                        Map.of("artMeshId", "ArtMeshHair", "enabled", true, "divisions", 4, "useEdgeRefine", true))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, setSmooth.get("ok"));
        assertEquals(new ArtMeshSmoothingSettings(true, 4, true), mesh.smoothing);

        // Invalid divisions rejected by inputSchema validation
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> catalog.call(
                        McpArtMeshGeometryDomain.SET_SMOOTHING,
                        Map.of(
                                "artMeshId",
                                "ArtMeshHair",
                                "enabled",
                                true,
                                "divisions",
                                ArtMeshSmoothingSettings.MAX_DIVISIONS + 1,
                                "useEdgeRefine",
                                false)));

        // Write mesh lock and verify object lock remains isolated
        mesh.objectLocked = false;
        final Map<String, Object> setLock = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.SET_MESH_LOCK, Map.of("artMeshId", "ArtMeshHair", "meshLocked", true))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, setLock.get("ok"));
        assertEquals(Boolean.TRUE, mesh.meshLocked);
        assertEquals(Boolean.FALSE, mesh.objectLocked, "mesh lock must stay isolated from object lock");

        // Write stored auto-mesh options without triggering autoGenerateMesh
        final Map<String, Object> setOpts = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.SET_STORED_AUTO_MESH_OPTIONS,
                        Map.of(
                                "artMeshId",
                                "ArtMeshHair",
                                "outerDensity",
                                30,
                                "innerDensity",
                                25,
                                "margin",
                                8,
                                "innerMargin",
                                6,
                                "minMargin",
                                3,
                                "densityScale",
                                1.25,
                                "minBoundsPt",
                                12,
                                "thresholdAlpha",
                                16))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, setOpts.get("ok"));
        assertEquals(30, mesh.storedOptions.outerDensity());
        assertEquals(8, mesh.storedOptions.margin());
        assertEquals(0, mesh.nativeOptionsCalls.size(), "must not trigger updateMesh/autoGenerateMesh");

        // List presets (built-in + user)
        final Map<String, Object> presetsResp =
                (Map<String, Object>) catalog.call(McpArtMeshGeometryDomain.LIST_AUTO_MESH_PRESETS, Map.of())
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, presetsResp.get("ok"));
        assertEquals(2, ((List<?>) presetsResp.get("presets")).size());

        // Apply preset by name
        final Map<String, Object> applyPreset = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.APPLY_AUTO_MESH_PRESET,
                        Map.of("artMeshId", "ArtMeshHair", "presetName", "CustomHair"))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, applyPreset.get("ok"));
        assertEquals(22, mesh.storedOptions.outerDensity());
        assertEquals(4, mesh.storedOptions.margin());

        // Missing preset fails cleanly
        final Map<String, Object> missingPreset = (Map<String, Object>) catalog.call(
                        McpArtMeshGeometryDomain.APPLY_AUTO_MESH_PRESET,
                        Map.of("artMeshId", "ArtMeshHair", "presetName", "NoSuchPreset"))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, missingPreset.get("ok"));
    }

    private static ArtMeshGeometry unitQuad() {
        return new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(10, 10), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1)),
                List.of(0, 1, 2, 0, 2, 3));
    }

    private static McpExecutionBridge directExecution() {
        return new McpExecutionBridge(new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable action) {
                action.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable action, final Duration delay) {
                action.run();
                return () -> {};
            }
        });
    }

    private record FakePart(String id, String parentId) {}

    private static final class Harness {
        private final List<RecordingDrawable> drawables;
        private final List<FakePart> parts;
        private final FakeRegistry registry;
        private final CubismModel modelProxy;
        private final CubismFacade facadeProxy;

        Harness(final List<RecordingDrawable> drawables, final List<FakePart> parts, final FakeRegistry registry) {
            this.drawables = drawables;
            this.parts = parts;
            this.registry = registry;
            final Drawables drawablesProxy = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "all" ->
                            drawables.stream().map(RecordingDrawable::proxy).toList();
                        case "find" -> {
                            final ArtMeshId id = (ArtMeshId) a[0];
                            yield drawables.stream()
                                    .filter(d -> d.id.equals(id.value()))
                                    .findFirst()
                                    .map(RecordingDrawable::proxy)
                                    .orElseThrow(() -> new NoSuchElementException(id.value()));
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            final List<Part> partProxies =
                    parts.stream().map(Harness::partProxy).toList();
            final Parts partsProxy = (Parts) Proxy.newProxyInstance(
                    Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (p, m, a) -> switch (m.getName()) {
                        case "all" -> partProxies;
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            this.modelProxy = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "drawables" -> drawablesProxy;
                        case "parts" -> partsProxy;
                        case "autoMeshPresets" -> presetCatalog;
                        case "shiftDrawOrders" -> {
                            @SuppressWarnings("unchecked")
                            final List<DrawOrderShift> shifts = (List<DrawOrderShift>) a[0];
                            DrawOrderShift.requireUnique(shifts);
                            for (DrawOrderShift s : shifts) {
                                final RecordingDrawable target = drawables.stream()
                                        .filter(d -> d.id.equals(s.artMeshId().value()))
                                        .findFirst()
                                        .orElseThrow(() -> new NoSuchElementException(
                                                s.artMeshId().value()));
                                target.drawOrder = s.resolve(target.drawOrder);
                            }
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
            final AuthoringTransactionService tx = (AuthoringTransactionService) Proxy.newProxyInstance(
                    AuthoringTransactionService.class.getClassLoader(),
                    new Class<?>[] {AuthoringTransactionService.class},
                    (p, m, a) -> {
                        if ("execute".equals(m.getName())) {
                            ((AuthoringTransactionWork<?>) a[1]).run();
                            return null;
                        }
                        throw new UnsupportedOperationException(m.getName());
                    });
            this.facadeProxy = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (p, m, a) -> {
                        if ("authoringTransactions".equals(m.getName())) return tx;
                        throw new UnsupportedOperationException(m.getName());
                    });
        }

        final AutoMeshPresetCatalog presetCatalog = new AutoMeshPresetCatalog() {
            private final AutoMeshPreset builtIn =
                    new AutoMeshPreset("Standard", new NativeAutoMeshOptions(50, 50, 14, 14, 5, 1.0f, 10, 0), true);
            private final AutoMeshPreset user =
                    new AutoMeshPreset("CustomHair", new NativeAutoMeshOptions(22, 18, 4, 4, 2, 1.5f, 8, 10), false);

            @Override
            public List<AutoMeshPreset> presets() {
                return List.of(builtIn, user);
            }

            @Override
            public List<AutoMeshPreset> defaultPresets() {
                return List.of(builtIn);
            }

            @Override
            public List<AutoMeshPreset> userPresets() {
                return List.of(user);
            }
        };

        McpStoredAuthoringDomain.Context context() {
            return new McpStoredAuthoringDomain.Context(modelProxy, Map.of());
        }

        McpArtMeshGeometryDomain geometryDomain() {
            return new McpArtMeshGeometryDomain(
                    facadeProxy, SelectionQueryService.unavailable(), registry, directExecution(), this::context);
        }

        private static Part partProxy(final FakePart part) {
            return (Part) Proxy.newProxyInstance(
                    Part.class.getClassLoader(), new Class<?>[] {Part.class}, (p, m, a) -> switch (m.getName()) {
                        case "id" -> new PartId(part.id());
                        case "parentId", "parentPartId" ->
                            Optional.ofNullable(part.parentId()).map(PartId::new);
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }
    }

    private static final class RecordingDrawable {
        final String id;
        final String parentPartId;
        ArtMeshGeometry geometry;
        ArtMeshGeometry replacedGeometry;
        int drawOrder;
        final List<String> presetCalls = new ArrayList<>();
        final List<NativeAutoMeshOptions> nativeOptionsCalls = new ArrayList<>();
        final List<String> topologyOps = new ArrayList<>();
        float lastScaleX;
        float lastScaleY;
        Point2 lastAnchor;
        boolean rejectTopology;
        ArtMeshSmoothingSettings smoothing = ArtMeshSmoothingSettings.disabled();
        boolean meshLocked;
        boolean objectLocked;
        NativeAutoMeshOptions storedOptions = NativeAutoMeshOptions.standard();

        RecordingDrawable(
                final String id, final String parentPartId, final ArtMeshGeometry geometry, final int drawOrder) {
            this.id = id;
            this.parentPartId = parentPartId;
            this.geometry = geometry;
            this.drawOrder = drawOrder;
        }

        Drawable proxy() {
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(),
                    new Class<?>[] {Drawable.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> new ArtMeshId(id);
                        case "parentPartId" -> Optional.ofNullable(parentPartId).map(PartId::new);
                        case "geometry" -> geometry;
                        case "sourceGeometry" -> geometry;
                        case "authoringSnapshot" ->
                            new ArtMeshAuthoringSnapshot(
                                    new ArtMeshId(id), id, geometry, List.of(), List.of(), List.of(), List.of());
                        case "drawOrder" -> drawOrder;
                        case "texturePixels" -> Optional.empty();
                        case "replaceGeometry" -> {
                            replacedGeometry = (ArtMeshGeometry) a[0];
                            geometry = replacedGeometry;
                            yield null;
                        }
                        case "autoGenerateMesh" -> {
                            if (a[0] instanceof NativeAutoMeshOptions opts) {
                                nativeOptionsCalls.add(opts);
                            } else {
                                presetCalls.add((String) a[0]);
                            }
                            yield true;
                        }
                        case "resizeWithScale" -> {
                            lastScaleX = (Float) a[0];
                            lastScaleY = (Float) a[1];
                            lastAnchor = (Point2) a[2];
                            yield null;
                        }
                        case "fitMeshContour", "autoConnectMesh", "resetMesh" -> {
                            if (rejectTopology) {
                                throw new UnsupportedOperationException("unsupported");
                            }
                            topologyOps.add(m.getName());
                            yield true;
                        }
                        case "smoothing" -> smoothing;
                        case "setSmoothing" -> {
                            smoothing = (ArtMeshSmoothingSettings) a[0];
                            yield null;
                        }
                        case "meshLocked" -> meshLocked;
                        case "setMeshLocked" -> {
                            meshLocked = (Boolean) a[0];
                            yield null;
                        }
                        case "locked" -> objectLocked;
                        case "storedAutoMeshOptions" -> storedOptions;
                        case "setStoredAutoMeshOptions" -> {
                            storedOptions = (NativeAutoMeshOptions) a[0];
                            yield null;
                        }
                        case "meshSnapshot" -> {
                            final List<MeshPointRef> pts = new ArrayList<>();
                            for (int i = 0; i < geometry.positions().size(); i++) {
                                final Point2 pt = geometry.positions().get(i);
                                pts.add(new MeshPointRef(i, pt.x(), pt.y()));
                            }
                            // Unit quad (0-1-2, 0-2-3): 4 perimeter BORDER edges + 1 interior INNER diagonal (0-2)
                            final List<MeshEdgeRef> edges = List.of(
                                    new MeshEdgeRef(0, 1, MeshEdgeKind.BORDER),
                                    new MeshEdgeRef(1, 2, MeshEdgeKind.BORDER),
                                    new MeshEdgeRef(2, 3, MeshEdgeKind.BORDER),
                                    new MeshEdgeRef(3, 0, MeshEdgeKind.BORDER),
                                    new MeshEdgeRef(0, 2, MeshEdgeKind.INNER));
                            yield new MeshSnapshot(pts, edges);
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    });
        }
    }

    private static final class FakeRegistry implements AutoMeshAlgorithmRegistry {
        String selectedId = "example.custom";
        String selectedPreset = "Default";
        final Map<String, String> paramValues = new LinkedHashMap<>(Map.of("density", "10"));
        Map<String, String> lastComputedParams = Map.of();

        private final AutoMeshAlgorithm algo = new AutoMeshAlgorithm(
                "example.custom",
                "Example Custom",
                "Test algorithm",
                List.of(new AlgorithmParameterDescriptor.IntParameter("density", "Density", "", 1, 100, 1, 10)),
                List.of(new AlgorithmPreset("Fine", Map.of("density", "25"))),
                (req, cancel) -> {
                    lastComputedParams = req.parameterValues();
                    final var pts = List.of(
                            new Point2(0, 0),
                            new Point2(10, 0),
                            new Point2(10, 10),
                            new Point2(0, 10),
                            new Point2(5, 5));
                    final var uvs = List.of(
                            new Point2(0, 0),
                            new Point2(1, 0),
                            new Point2(1, 1),
                            new Point2(0, 1),
                            new Point2(0.5f, 0.5f));
                    return new AutoMeshResult.Success(
                            new ArtMeshGeometry(pts, uvs, List.of(0, 1, 4, 1, 2, 4, 2, 3, 4, 3, 0, 4)), "ok");
                });

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public Registration register(final AutoMeshAlgorithm algorithm) {
            return () -> {};
        }

        @Override
        public List<AutoMeshAlgorithm> algorithms() {
            return List.of(algo);
        }

        @Override
        public Optional<AutoMeshAlgorithm> find(final String algorithmId) {
            return "example.custom".equals(algorithmId) ? Optional.of(algo) : Optional.empty();
        }

        @Override
        public Optional<String> selectedAlgorithmId() {
            return Optional.ofNullable(selectedId);
        }

        @Override
        public void select(final String algorithmId) {
            selectedId = algorithmId;
        }

        @Override
        public Map<String, String> parameterValues(final String algorithmId) {
            return Map.copyOf(paramValues);
        }

        @Override
        public void setParameterValue(final String algorithmId, final String parameterId, final String value) {
            paramValues.put(parameterId, value);
        }

        @Override
        public void setParameterValues(final String algorithmId, final Map<String, String> values) {
            paramValues.putAll(values);
        }

        @Override
        public List<AlgorithmPreset> presets(final String algorithmId) {
            return algo.presets();
        }

        @Override
        public Optional<String> selectedPresetName(final String algorithmId) {
            return Optional.ofNullable(selectedPreset);
        }

        @Override
        public void selectPreset(final String algorithmId, final String presetName) {
            selectedPreset = presetName;
        }

        @Override
        public void close() {}
    }

    private static final class FakeMeshEditService implements MeshEditService {
        int addPointCalls;

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public MeshSnapshot snapshot() {
            return new MeshSnapshot(
                    List.of(new MeshPointRef(0, 0, 0), new MeshPointRef(1, 10, 0), new MeshPointRef(2, 5, 10)),
                    List.of(new MeshEdgeRef(0, 1, MeshEdgeKind.BORDER)));
        }

        @Override
        public MeshEditResult addPoints(final List<MeshPointPosition> positions) {
            addPointCalls++;
            return MeshEditResult.applied();
        }

        @Override
        public MeshEditResult movePoints(final List<MeshPointRef> points) {
            return MeshEditResult.applied();
        }

        @Override
        public MeshEditResult deletePoints(final List<MeshPointRef> points) {
            return MeshEditResult.applied();
        }

        @Override
        public MeshEditResult addEdges(final List<MeshEdgeRef> edges) {
            return MeshEditResult.applied();
        }

        @Override
        public MeshEditResult deleteEdges(final List<MeshEdgeRef> edges) {
            return MeshEditResult.applied();
        }
    }
}

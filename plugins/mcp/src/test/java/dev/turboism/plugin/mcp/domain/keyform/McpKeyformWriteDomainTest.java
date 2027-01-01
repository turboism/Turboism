package dev.turboism.plugin.mcp.domain.keyform;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dMesh;
import dev.turboism.plugin.mcp.geometry.head3d.McpHead3dProjector;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.history.*;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

final class McpKeyformWriteDomainTest {

    @Test
    void consecutiveAdjustWarpOperationsCoalesceIntoOneSdkBatchAndSupportMirrorX() {
        var f = new Fixture();
        var out = f.manage(List.of(
                Map.of(
                        "action",
                        "adjust_warp",
                        "objectKind",
                        "warp_deformer",
                        "objectId",
                        "warp",
                        "coordinates",
                        Map.of("ParamX", 30),
                        "transform",
                        Map.of("translate", Map.of("dx", 10.0, "dy", 5.0))),
                Map.of(
                        "action",
                        "adjust_warp",
                        "objectKind",
                        "warp_deformer",
                        "objectId",
                        "warp",
                        "coordinates",
                        Map.of("ParamX", -30),
                        "mirrorXFrom",
                        Map.of("coordinates", Map.of("ParamX", 30)))));

        assertEquals(true, out.get("ok"), out.toString());
        assertEquals(2, out.get("appliedCount"));
        assertEquals(1, f.transactions);
        assertEquals(1, f.writes, "consecutive adjust_warp edits on the same object must coalesce into one SDK call");

        var posPts = f.warpForm("w-pos");
        var negPts = f.warpForm("w-neg");
        assertEquals(10.0F, posPts.get(0).x(), 1e-4F);
        assertEquals(5.0F, posPts.get(0).y(), 1e-4F);
        // Default warp spans x in [0, 2] -> axisX = 1.0. Mirroring shifted +10 -> shifted -10, column-reversed!
        assertEquals(-10.0F, negPts.get(0).x(), 1e-4F);
        assertEquals(5.0F, negPts.get(0).y(), 1e-4F);
        // Positive Jacobian preserved: right column x > left column x.
        assertTrue(negPts.get(1).x() > negPts.get(0).x());
    }

    @Test
    void projectHeadVolumeTransformsAllNonDefaultWarpCellsInOneCall() {
        var f = new Fixture();
        var out = f.manage(List.of(Map.of(
                "action",
                "project_head_volume",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "axes",
                List.of(Map.of("parameterId", "ParamX", "component", "YAW", "degreesPerUnit", 1.0)))));
        assertEquals(true, out.get("ok"), out.toString());
        assertEquals(1, f.writes);
        // Default cell must remain untouched while +30 and -30 cells shift symmetrically.
        assertEquals(f.defaultWarpPoints(), f.warpForm("w-def"));
        assertNotEquals(f.defaultWarpPoints(), f.warpForm("w-pos"));
        assertNotEquals(f.defaultWarpPoints(), f.warpForm("w-neg"));
    }

    @Test
    void projectHeadVolumeAnchorBottomPinsBottomEdgeWhileRotatingTopEdge() {
        var f = new Fixture();
        var out = f.manage(List.of(Map.of(
                "action",
                "project_head_volume",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "profile",
                Map.of("anchorBottom", 1.0),
                "axes",
                List.of(Map.of("parameterId", "ParamX", "component", "YAW", "degreesPerUnit", 1.0)))));
        assertEquals(true, out.get("ok"), out.toString());
        var defPts = f.defaultWarpPoints();
        var posPts = f.warpForm("w-pos");
        // Top row (indices 0, 1 at y=0) rotates freely; bottom row (indices 2, 3 at y=2) stays pinned.
        assertNotEquals(defPts.get(0).x(), posPts.get(0).x());
        assertEquals(defPts.get(2).x(), posPts.get(2).x(), 1e-5F);
        assertEquals(defPts.get(2).y(), posPts.get(2).y(), 1e-5F);
        assertEquals(defPts.get(3).x(), posPts.get(3).x(), 1e-5F);
        assertEquals(defPts.get(3).y(), posPts.get(3).y(), 1e-5F);
    }

    @Test
    void adjustMeshSupportsPositionsDrawOrderOpacityAndBatchesToExactSdkSetter() {
        var f = new Fixture();
        var out = f.manage(List.of(Map.of(
                "action",
                "adjust_mesh",
                "objectKind",
                "art_mesh",
                "objectId",
                "mesh",
                "coordinates",
                Map.of("ParamX", 1),
                "transform",
                Map.of("translate", Map.of("dx", 2.0)),
                "drawOrder",
                650,
                "opacity",
                0.4)));
        assertEquals(true, out.get("ok"), out.toString());
        assertEquals("setOrdinaryKeyformValues", f.lastMeshMethod);
        var edited = f.mesh.forms().stream()
                .filter(form -> form.formGuid().equals("m1"))
                .findFirst()
                .orElseThrow();
        assertEquals(650, edited.drawOrder());
        assertEquals(Optional.of(0.4F), edited.opacity());
        assertEquals(2.0F, edited.positions().get(0).x(), 1e-4F);
    }

    @Test
    void adjustArtPathSupportsControlPointsAttributesMirrorAndRejectsDefaultForm() {
        var f = new Fixture();
        var out = f.manage(List.of(
                Map.of(
                        "action",
                        "adjust_art_path",
                        "objectKind",
                        "art_path",
                        "objectId",
                        "artpath",
                        "coordinates",
                        Map.of("ParamX", 1),
                        "controlPoints",
                        List.of(
                                Map.of(
                                        "x",
                                        10.0,
                                        "y",
                                        20.0,
                                        "width",
                                        3.5,
                                        "opacity",
                                        0.7,
                                        "color",
                                        Map.of("r", 0.2, "g", 0.4, "b", 0.6, "a", 0.9),
                                        "corner",
                                        true),
                                Map.of("x", 15.0, "y", 25.0)),
                        "drawOrder",
                        710,
                        "opacity",
                        0.65),
                Map.of(
                        "action",
                        "adjust_art_path",
                        "objectKind",
                        "art_path",
                        "objectId",
                        "artpath",
                        "coordinates",
                        Map.of("ParamX", -1),
                        "mirrorXFrom",
                        Map.of("coordinates", Map.of("ParamX", 1), "axisX", 0.0))));
        assertEquals(true, out.get("ok"), out.toString());
        assertEquals(2, out.get("appliedCount"));
        assertEquals(1, f.writes, "consecutive adjust_art_path edits must coalesce into one SDK batch");

        var posForm = f.artPath.forms().stream()
                .filter(form -> form.formGuid().equals("ap-pos"))
                .findFirst()
                .orElseThrow();
        assertEquals(710, posForm.drawOrder());
        assertEquals(Optional.of(0.65F), posForm.opacity());
        assertEquals(10.0F, posForm.controlPoints().get(0).position().x(), 1e-4F);
        assertEquals(3.5F, posForm.controlPoints().get(0).width(), 1e-4F);
        assertEquals(0.7F, posForm.controlPoints().get(0).opacity(), 1e-4F);
        assertTrue(posForm.controlPoints().get(0).corner());

        var negForm = f.artPath.forms().stream()
                .filter(form -> form.formGuid().equals("ap-neg"))
                .findFirst()
                .orElseThrow();
        assertEquals(-10.0F, negForm.controlPoints().get(0).position().x(), 1e-4F);
        assertEquals(3.5F, negForm.controlPoints().get(0).width(), 1e-4F);

        // Editing the default keyform must be rejected.
        var defaultRejected = f.manage(List.of(Map.of(
                "action",
                "adjust_art_path",
                "objectKind",
                "art_path",
                "objectId",
                "artpath",
                "coordinates",
                Map.of("ParamX", 0),
                "drawOrder",
                400)));
        assertEquals(false, defaultRejected.get("ok"));
    }

    @Test
    void adjustRotationAndFailureRollbackKeepModelConsistent() {
        var f = new Fixture();
        var ok = f.manage(List.of(Map.of(
                "action",
                "adjust_rotation",
                "objectKind",
                "rotation_deformer",
                "objectId",
                "rotation",
                "coordinates",
                Map.of("ParamX", 1),
                "form",
                Map.of("angle", 15.0))));
        assertEquals(true, ok.get("ok"), ok.toString());
        assertEquals(15.0F, f.rotation.forms().get(1).value().angle(), 1e-4F);

        f.failWrite = f.writes + 1;
        var failed = f.manage(List.of(Map.of(
                "action",
                "adjust_rotation",
                "objectKind",
                "rotation_deformer",
                "objectId",
                "rotation",
                "coordinates",
                Map.of("ParamX", 1),
                "form",
                Map.of("angle", 45.0))));
        assertEquals(false, failed.get("ok"));
        assertEquals(15.0F, f.rotation.forms().get(1).value().angle(), 1e-4F);
    }

    @Test
    void coordinateMapFillsOmittedAxesWithParameterDefault() {
        var f = new Fixture();
        // Multi-axis warp: omitting ParamY must default to 0.0 and find cell (30, 0).
        var out = f.manage(List.of(Map.of(
                "action",
                "adjust_warp",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "coordinates",
                Map.of("ParamX", 30),
                "controlPointDeltas",
                List.of(Map.of("index", 0, "dx", 3.0, "dy", -1.0)))));
        assertEquals(true, out.get("ok"), out.toString());
        assertEquals(3.0F, f.warpForm("w-pos").get(0).x(), 1e-4F);
        assertEquals(-1.0F, f.warpForm("w-pos").get(0).y(), 1e-4F);
    }

    @Test
    void projectHead3dProjectsWarpCellsAndStrengthZeroResetsToDefault() {
        var f = new Fixture();
        var headRef = Map.of(
                "preset",
                McpHead3dMesh.PRESET_STANDARD,
                "landmarks",
                Map.of("centerX", 1.0, "faceHalfWidth", 1.0, "eyeY", 0.5, "chinY", 2.0));
        var projected = f.manage(List.of(Map.of(
                "action",
                "project_head_3d",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "layer",
                McpHead3dProjector.LAYER_FACE,
                "axes",
                List.of(Map.of("parameterId", "ParamX", "component", "YAW", "degreesPerUnit", 0.85)),
                "headReference",
                headRef)));
        assertEquals(true, projected.get("ok"), projected.toString());
        assertNotEquals(f.warpForm("w-def"), f.warpForm("w-pos"));
        assertNotEquals(f.warpForm("w-def"), f.warpForm("w-neg"));

        var reset = f.manage(List.of(Map.of(
                "action",
                "project_head_3d",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "layer",
                McpHead3dProjector.LAYER_HEAD_MACRO,
                "strength",
                0.0,
                "axes",
                List.of(Map.of("parameterId", "ParamX", "component", "YAW", "degreesPerUnit", 0.85)))));
        assertEquals(true, reset.get("ok"), reset.toString());
        assertEquals(f.warpForm("w-def"), f.warpForm("w-pos"));
        assertEquals(f.warpForm("w-def"), f.warpForm("w-neg"));
    }

    @Test
    void projectHead3dNestedChildWarpCompensatesAncestorWarpWithoutDoubling() {
        var f = new Fixture();
        f.parentWarpActive = true;
        var headRef = Map.of(
                "preset",
                McpHead3dMesh.PRESET_STANDARD,
                "landmarks",
                Map.of("centerX", 1.0, "faceHalfWidth", 1.0, "eyeY", 0.5, "chinY", 2.0));
        // Parent already shifts the child cage by +0.5 in X at ParamX=+30; child must write only residual delta.
        var nested = f.manage(List.of(Map.of(
                "action",
                "project_head_3d",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "layer",
                McpHead3dProjector.LAYER_FEATURES,
                "axes",
                List.of(Map.of("parameterId", "ParamX", "component", "YAW", "degreesPerUnit", 1.0)),
                "headReference",
                headRef)));
        assertEquals(true, nested.get("ok"), nested.toString());

        var standaloneFixture = new Fixture();
        var standalone = standaloneFixture.manage(List.of(Map.of(
                "action",
                "project_head_3d",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "layer",
                McpHead3dProjector.LAYER_FEATURES,
                "axes",
                List.of(Map.of("parameterId", "ParamX", "component", "YAW", "degreesPerUnit", 1.0)),
                "headReference",
                headRef)));
        assertEquals(true, standalone.get("ok"), standalone.toString());

        // Child stored X + ancestor shift (+0.5) must equal the exact standalone target X.
        for (int i = 0; i < 4; i++) {
            float nestedX = f.warpForm("w-pos").get(i).x();
            float standaloneX = standaloneFixture.warpForm("w-pos").get(i).x();
            assertEquals(standaloneX, nestedX + 0.5F, 1e-3F, "Point " + i + " must not double-transform");
        }
        assertEquals(0.0F, f.paramXValue, 1e-4F, "Probed parameter value must be restored");
    }

    @Test
    void subdivideWarpResamplesGridToTargetResolution() {
        var f = new Fixture();
        var out = f.manage(List.of(Map.of(
                "action",
                "subdivide_warp",
                "objectKind",
                "warp_deformer",
                "objectId",
                "warp",
                "rows",
                4,
                "columns",
                4,
                "quadTransform",
                true)));
        assertEquals(true, out.get("ok"), out.toString());
        assertNotNull(f.replacedGrid);
        assertEquals(4, f.replacedGrid.rows());
        assertEquals(4, f.replacedGrid.columns());
        assertTrue(f.replacedGrid.quadTransform());
        assertEquals(25, f.replacedGrid.controlPoints().size());
        assertEquals(new Point2(1.0F, 1.0F), f.replacedGrid.controlPoints().get(12));
    }

    @Test
    void manageRejectsFlippedMeshAndRollsBackWithStructuredSafetyReport() {
        var f = new Fixture();
        final List<Point2> beforeM1 = f.mesh.forms().get(1).positions();
        final long revBefore = f.revision;
        // Swap vertices 1 and 2 of triangle [(0,0),(1,0),(0,1)] -> inverted winding!
        var flipped = f.manage(List.of(Map.of(
                "action",
                "adjust_mesh",
                "objectKind",
                "art_mesh",
                "objectId",
                "mesh",
                "coordinates",
                Map.of("ParamX", 1.0),
                "positions",
                List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 0.0, "y", 1.0), Map.of("x", 1.0, "y", 0.0)))));

        assertEquals(false, flipped.get("ok"), flipped.toString());
        assertEquals(McpPreCommitGeometryGate.ERROR_CODE, flipped.get("error"));
        assertEquals(revBefore, f.revision, "Rejected write must not advance Undo history");
        assertEquals(beforeM1, f.mesh.forms().get(1).positions(), "Rejected write must roll back mesh state");
        @SuppressWarnings("unchecked")
        final var report = (Map<String, Object>) flipped.get("safetyReport");
        assertNotNull(report);
        assertEquals(false, report.get("safe"));
        assertTrue(((Number) report.get("newFlipCount")).intValue() >= 1);
        assertEquals("enforce", report.get("policy"));
    }

    @Test
    void manageAllowsFlippedMeshUnderWarnOnlyAndReturnsFullSafetyReport() {
        var f = new Fixture();
        @SuppressWarnings("unchecked")
        var result = (Map<String, Object>) f.tools
                .call(
                        McpKeyformWriteDomain.MANAGE,
                        Map.of(
                                "geometrySafety",
                                "warn_only",
                                "operations",
                                List.of(Map.of(
                                        "action",
                                        "adjust_mesh",
                                        "objectKind",
                                        "art_mesh",
                                        "objectId",
                                        "mesh",
                                        "coordinates",
                                        Map.of("ParamX", 1.0),
                                        "positions",
                                        List.of(
                                                Map.of("x", 0.0, "y", 0.0),
                                                Map.of("x", 0.0, "y", 1.0),
                                                Map.of("x", 1.0, "y", 0.0))))))
                .get("structuredContent");

        assertEquals(true, result.get("ok"), result.toString());
        assertEquals(1L, f.revision);
        @SuppressWarnings("unchecked")
        final var report = (Map<String, Object>) result.get("safetyReport");
        assertNotNull(report);
        assertEquals(false, report.get("safe"));
        assertEquals("warn_only", report.get("policy"));
        assertTrue(((Number) report.get("newFlipCount")).intValue() >= 1);
    }

    @Test
    void writePlanBoundaryEnforcesGeometryGateAndAllowsWarnOnly() {
        var f = new Fixture();
        final var badPlan = McpKeyformWritePlan.prepare(
                f.mesh,
                List.of(Map.of(
                        "formGuid",
                        "m1",
                        "coordinates",
                        List.of(Map.of("parameterGuid", "guid-x", "value", 1.0)),
                        "positions",
                        List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 0.0, "y", 1.0), Map.of("x", 1.0, "y", 0.0)))));
        final var gate = new McpPreCommitGeometryGate();
        assertThrows(
                McpPreCommitGeometryGate.GeometrySafetyRejectedException.class,
                () -> McpKeyformWriteDomain.applyWithGeometryGate(
                        f.model, List.of(badPlan), gate, McpPreCommitGeometryGate.Policy.ENFORCE));

        var f2 = new Fixture();
        final var warnReport = McpKeyformWriteDomain.applyWithGeometryGate(
                f2.model, List.of(badPlan), gate, McpPreCommitGeometryGate.Policy.WARN_ONLY);
        assertFalse(warnReport.safe());
        assertTrue(warnReport.newFlipCount() >= 1);
    }

    private static final class Fixture {
        ArtMeshAuthoringSnapshot mesh = mesh();
        WarpAuthoringSnapshot warp = warp();
        RotationAuthoringSnapshot rotation = rotation();
        int writes, transactions, failWrite;
        long revision;
        String lastMeshMethod;
        boolean parentWarpActive;
        float paramXValue;
        WarpGrid replacedGrid;

        final Parameter paramX = proxy(Parameter.class, (m, a) -> switch (m) {
            case "id" -> new ParameterId("ParamX");
            case "name" -> "ParamX";
            case "getMinimumValue" -> -30.0F;
            case "getMaximumValue" -> 30.0F;
            case "getValue" -> paramXValue;
            case "getDefaultValue" -> 0.0F;
            case "setValue" -> {
                paramXValue = (Float) a[0];
                yield null;
            }
            default -> throw new UnsupportedOperationException(m);
        });
        final WarpDeformer parentWarpHandle = proxy(WarpDeformer.class, (m, a) -> switch (m) {
            case "id" -> new DeformerId("parent-warp");
            case "name" -> "parent-warp";
            case "parentDeformerId" -> Optional.empty();
            case "parameterIds" -> List.of(new ParameterId("ParamX"));
            default -> throw new UnsupportedOperationException(m);
        });
        final Drawable drawable = proxy(Drawable.class, (m, a) -> object(m, a, "mesh"));
        final ArtPath artPathHandle = proxy(ArtPath.class, (m, a) -> object(m, a, "art_path"));
        final WarpDeformer warpHandle = proxy(WarpDeformer.class, (m, a) -> object(m, a, "warp"));
        final RotationDeformer rotationHandle = proxy(RotationDeformer.class, (m, a) -> object(m, a, "rotation"));
        ArtPathAuthoringSnapshot artPath = artPath();
        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
            case "id" -> new ModelId("model-1");
            case "drawables" -> proxy(Drawables.class, (n, b) -> "all".equals(n) ? List.of(drawable) : drawable);
            case "artPaths" -> proxy(ArtPaths.class, (n, b) -> artPathHandle);
            case "parameters" -> proxy(Parameters.class, (n, b) -> List.of(paramX));
            case "parts" -> proxy(Parts.class, (n, b) -> List.of());
            case "glues" -> proxy(Glues.class, (n, b) -> List.of());
            case "update" -> null;
            case "deformers" ->
                proxy(Deformers.class, (n, b) -> {
                    if ("all".equals(n)) return List.of(warpHandle, rotationHandle);
                    return switch (((DeformerId) b[0]).value()) {
                        case "warp" -> warpHandle;
                        case "parent-warp" -> parentWarpHandle;
                        default -> rotationHandle;
                    };
                });
            default -> throw new UnsupportedOperationException(m);
        });

        final AuthoringTransactionService transactionService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    AuthoringTransactionOptions options, AuthoringTransactionWork<T> work) {
                transactions++;
                var before = history();
                var original = List.of(mesh, warp, rotation);
                T value;
                try {
                    value = work.run();
                } catch (Exception failure) {
                    mesh = (ArtMeshAuthoringSnapshot) original.get(0);
                    warp = (WarpAuthoringSnapshot) original.get(1);
                    rotation = (RotationAuthoringSnapshot) original.get(2);
                    return AuthoringTransactionResult.rolledBack(
                            new AuthoringTransactionReceipt("tx", options.label(), before, history(), Optional.empty()),
                            failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
                }
                revision++;
                var receipt = new AuthoringTransactionReceipt(
                        "tx", options.label(), before, history(), Optional.of("entry-" + transactions));
                return AuthoringTransactionResult.committed(value, receipt);
            }
        };

        final CubismFacade facade = proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "activeModelDocument" ->
                Optional.of(new DocumentSnapshot(
                        "doc-1", "Model", "model.cmo3", Optional.empty(), Optional.of(modelSnapshot())));
            case "activeModel" -> Optional.of(modelSnapshot());
            case "model" -> (CubismModelAccess) () -> model;
            case "history" -> proxy(CubismHistory.class, (n, b) -> history());
            case "authoringTransactions" -> transactionService;
            default -> throw new UnsupportedOperationException(m);
        });

        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpAuthoringSnapshotStore store = new McpAuthoringSnapshotStore();
        final McpStoredAuthoringDomain reads = new McpStoredAuthoringDomain(facade, execution, store);
        final McpToolCatalog tools = new McpKeyformWriteDomain(facade, execution, store, reads::context).tools();

        @SuppressWarnings("unchecked")
        private Object object(String method, Object[] args, String kind) {
            if (method.equals("id")) {
                return switch (kind) {
                    case "mesh" -> mesh.artMeshId();
                    case "art_path" -> artPath.artPathId();
                    case "warp" -> warp.deformerId();
                    default -> rotation.deformerId();
                };
            }
            if (method.equals("name")) return kind;
            if (method.equals("isVisible")) return true;
            if (method.equals("getOpacity")) return 1.0F;
            if (method.equals("getDrawOrder")) return 500;
            if (method.equals("getVertexPositions") && kind.equals("mesh")) {
                final List<Point2> pts = mesh.forms().get(0).positions();
                final float[] flat = new float[pts.size() * 2];
                for (int i = 0; i < pts.size(); i++) {
                    flat[i * 2] = pts.get(i).x();
                    flat[i * 2 + 1] = pts.get(i).y();
                }
                return floats(flat);
            }
            if (method.equals("getTriangleIndices") && kind.equals("mesh")) {
                return ints(0, 1, 2);
            }
            if (method.equals("authoringSnapshot")) {
                return switch (kind) {
                    case "mesh" -> mesh;
                    case "art_path" -> artPath;
                    case "warp" -> warp;
                    default -> rotation;
                };
            }
            if (method.equals("parentPartId")) return Optional.empty();
            if (method.equals("grid") && kind.equals("warp")) {
                return replacedGrid != null
                        ? replacedGrid
                        : new WarpGrid(warp.rows(), warp.columns(), warp.quadTransform(), defaultWarpPoints());
            }
            if (method.equals("replaceGrid") && kind.equals("warp")) {
                replacedGrid = (WarpGrid) args[0];
                return null;
            }
            if (method.equals("parentDeformerId")) {
                return kind.equals("warp") && parentWarpActive
                        ? Optional.of(new DeformerId("parent-warp"))
                        : Optional.empty();
            }
            if (method.equals("evaluationSnapshot") && kind.equals("warp")) {
                final float ancestorShift = parentWarpActive ? (paramXValue / 30.0F) * 0.5F : 0.0F;
                final List<Point2> local = defaultWarpPoints();
                final List<Point2> canvas = local.stream()
                        .map(p -> new Point2(p.x() + ancestorShift, p.y()))
                        .toList();
                return new WarpEvaluationSnapshot(
                        new DeformerId("warp"),
                        "warp-src",
                        1,
                        1,
                        false,
                        canvas,
                        local,
                        Optional.of("w-def"),
                        true,
                        true,
                        false,
                        false);
            }
            if (method.startsWith("setOrdinaryKeyform")) {
                writes++;
                if (writes == failWrite) throw new IllegalStateException("Injected setter failure");
                if (kind.equals("mesh")) {
                    lastMeshMethod = method;
                    var positions = new HashMap<String, List<Point2>>();
                    var orders = new HashMap<String, Integer>();
                    var opacities = new HashMap<String, Float>();
                    if (method.equals("setOrdinaryKeyformValues")) {
                        for (var edit : (List<ArtMeshKeyformValues>) args[1]) {
                            edit.positions().ifPresent(v -> positions.put(edit.formGuid(), v));
                            edit.drawOrder().ifPresent(v -> orders.put(edit.formGuid(), v));
                            edit.opacity().ifPresent(v -> opacities.put(edit.formGuid(), v));
                        }
                    } else if (method.equals("setOrdinaryKeyformPositions")) {
                        for (var edit : (List<ArtMeshKeyformPositions>) args[1])
                            positions.put(edit.formGuid(), edit.positions());
                    } else if (method.equals("setOrdinaryKeyformDrawOrders")) {
                        for (var edit : (List<ArtMeshKeyformDrawOrder>) args[1])
                            orders.put(edit.formGuid(), edit.drawOrder());
                    } else {
                        for (var edit : (List<ArtMeshKeyformPositions>) args[1])
                            positions.put(edit.formGuid(), edit.positions());
                        for (var edit : (List<ArtMeshKeyformDrawOrder>) args[2])
                            orders.put(edit.formGuid(), edit.drawOrder());
                    }
                    mesh = new ArtMeshAuthoringSnapshot(
                            mesh.artMeshId(),
                            mesh.sourceGuid(),
                            mesh.sourceGeometry(),
                            mesh.axes(),
                            mesh.cells(),
                            mesh.forms().stream()
                                    .map(f -> new ArtMeshAuthoringSnapshot.Form(
                                            f.formGuid(),
                                            positions.getOrDefault(f.formGuid(), f.positions()),
                                            orders.getOrDefault(f.formGuid(), f.drawOrder()),
                                            opacities.containsKey(f.formGuid())
                                                    ? Optional.of(opacities.get(f.formGuid()))
                                                    : f.opacity()))
                                    .toList(),
                            mesh.morphKeys());
                } else if (kind.equals("art_path")) {
                    var pts = new HashMap<String, List<ArtPathPoint>>();
                    var orders = new HashMap<String, Integer>();
                    var opacities = new HashMap<String, Float>();
                    for (var edit : (List<ArtPathKeyformValues>) args[1]) {
                        edit.controlPoints().ifPresent(v -> pts.put(edit.formGuid(), v));
                        edit.drawOrder().ifPresent(v -> orders.put(edit.formGuid(), v));
                        edit.opacity().ifPresent(v -> opacities.put(edit.formGuid(), v));
                    }
                    artPath = new ArtPathAuthoringSnapshot(
                            artPath.artPathId(),
                            artPath.sourceGuid(),
                            artPath.closed(),
                            artPath.brushGuid(),
                            artPath.curveType(),
                            artPath.axes(),
                            artPath.cells(),
                            artPath.forms().stream()
                                    .map(f -> new ArtPathAuthoringSnapshot.Form(
                                            f.formGuid(),
                                            pts.getOrDefault(f.formGuid(), f.controlPoints()),
                                            orders.getOrDefault(f.formGuid(), f.drawOrder()),
                                            opacities.containsKey(f.formGuid())
                                                    ? Optional.of(opacities.get(f.formGuid()))
                                                    : f.opacity()))
                                    .toList(),
                            artPath.morphKeys());
                } else if (kind.equals("warp")) {
                    var edits = new HashMap<String, List<Point2>>();
                    for (var replacement : (List<WarpKeyformPositions>) args[1]) {
                        edits.put(replacement.formGuid(), replacement.controlPoints());
                    }
                    warp = new WarpAuthoringSnapshot(
                            warp.deformerId(),
                            warp.sourceGuid(),
                            warp.rows(),
                            warp.columns(),
                            warp.quadTransform(),
                            warp.axes(),
                            warp.cells(),
                            warp.forms().stream()
                                    .map(f -> edits.containsKey(f.formGuid())
                                            ? new WarpAuthoringSnapshot.Form(f.formGuid(), edits.get(f.formGuid()))
                                            : f)
                                    .toList());
                } else {
                    var edits = new HashMap<String, RotationDeformerForm>();
                    for (var replacement : (List<RotationKeyformForm>) args[1]) {
                        edits.put(replacement.formGuid(), replacement.value());
                    }
                    rotation = new RotationAuthoringSnapshot(
                            rotation.deformerId(),
                            rotation.sourceGuid(),
                            rotation.baseAngle(),
                            rotation.axes(),
                            rotation.cells(),
                            rotation.forms().stream()
                                    .map(f -> edits.containsKey(f.formGuid())
                                            ? new RotationAuthoringSnapshot.Form(f.formGuid(), edits.get(f.formGuid()))
                                            : f)
                                    .toList());
                }
                return null;
            }
            throw new UnsupportedOperationException(method);
        }

        List<Point2> warpForm(String guid) {
            return warp.forms().stream()
                    .filter(f -> f.formGuid().equals(guid))
                    .findFirst()
                    .orElseThrow()
                    .controlPoints();
        }

        List<Point2> defaultWarpPoints() {
            return List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2), new Point2(2, 2));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> manage(List<Map<String, Object>> ops) {
            return (Map<String, Object>) tools.call(McpKeyformWriteDomain.MANAGE, Map.of("operations", ops))
                    .get("structuredContent");
        }

        private ModelSnapshot modelSnapshot() {
            return new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
        }

        private HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1, revision, 0, List.of(), false, false, "doc-1", "mgr-1");
        }
    }

    private static ArtMeshAuthoringSnapshot mesh() {
        var pts = List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1));
        var geom = new ArtMeshGeometry(
                pts, List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)), List.of(0, 1, 2));
        var axis = new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("ParamX"), 0F, 0F, 1F, List.of(0F, 1F));
        var c0 =
                new ArtMeshAuthoringSnapshot.Cell("m0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0F)));
        var c1 =
                new ArtMeshAuthoringSnapshot.Cell("m1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 1F)));
        return new ArtMeshAuthoringSnapshot(
                new ArtMeshId("mesh"),
                "src-mesh",
                geom,
                List.of(axis),
                List.of(c0, c1),
                List.of(
                        new ArtMeshAuthoringSnapshot.Form("m0", pts, 500, Optional.of(1F)),
                        new ArtMeshAuthoringSnapshot.Form("m1", pts, 500, Optional.of(1F))),
                List.of());
    }

    private static WarpAuthoringSnapshot warp() {
        var pts = List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2), new Point2(2, 2));
        var axisX = new WarpAuthoringSnapshot.Axis(
                "guid-x", new ParameterId("ParamX"), -30F, 0F, 30F, List.of(-30F, 0F, 30F));
        var axisY = new WarpAuthoringSnapshot.Axis("guid-y", new ParameterId("ParamY"), -30F, 0F, 30F, List.of(0F));
        var cNeg = new WarpAuthoringSnapshot.Cell(
                "w-neg",
                List.of(
                        new WarpAuthoringSnapshot.Coordinate("guid-x", -30F),
                        new WarpAuthoringSnapshot.Coordinate("guid-y", 0F)));
        var cDef = new WarpAuthoringSnapshot.Cell(
                "w-def",
                List.of(
                        new WarpAuthoringSnapshot.Coordinate("guid-x", 0F),
                        new WarpAuthoringSnapshot.Coordinate("guid-y", 0F)));
        var cPos = new WarpAuthoringSnapshot.Cell(
                "w-pos",
                List.of(
                        new WarpAuthoringSnapshot.Coordinate("guid-x", 30F),
                        new WarpAuthoringSnapshot.Coordinate("guid-y", 0F)));
        return new WarpAuthoringSnapshot(
                new DeformerId("warp"),
                "src-warp",
                1,
                1,
                false,
                List.of(axisX, axisY),
                List.of(cNeg, cDef, cPos),
                List.of(
                        new WarpAuthoringSnapshot.Form("w-neg", pts),
                        new WarpAuthoringSnapshot.Form("w-def", pts),
                        new WarpAuthoringSnapshot.Form("w-pos", pts)));
    }

    private static RotationAuthoringSnapshot rotation() {
        var axis = new RotationAuthoringSnapshot.Axis("guid-x", new ParameterId("ParamX"), 0F, 0F, 1F, List.of(0F, 1F));
        var c0 = new RotationAuthoringSnapshot.Cell(
                "r0", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 0F)));
        var c1 = new RotationAuthoringSnapshot.Cell(
                "r1", List.of(new RotationAuthoringSnapshot.Coordinate("guid-x", 1F)));
        var base = new RotationDeformerForm(0F, 0F, 0F, 1F, false, false);
        return new RotationAuthoringSnapshot(
                new DeformerId("rotation"),
                "src-rot",
                0F,
                List.of(axis),
                List.of(c0, c1),
                List.of(
                        new RotationAuthoringSnapshot.Form("r0", base),
                        new RotationAuthoringSnapshot.Form("r1", base)));
    }

    private static ArtPathAuthoringSnapshot artPath() {
        var pts = List.of(
                new ArtPathPoint(Optional.of("pt-0"), new Point2(0, 0), 1.0F, 1.0F, ArtPathPoint.DEFAULT_COLOR, false),
                new ArtPathPoint(Optional.of("pt-1"), new Point2(2, 0), 1.0F, 1.0F, ArtPathPoint.DEFAULT_COLOR, false));
        var axis = new ArtPathAuthoringSnapshot.Axis(
                "guid-x", new ParameterId("ParamX"), -1F, 0F, 1F, List.of(-1F, 0F, 1F));
        var cNeg = new ArtPathAuthoringSnapshot.Cell(
                "ap-neg", List.of(new ArtPathAuthoringSnapshot.Coordinate("guid-x", -1F)));
        var cDef = new ArtPathAuthoringSnapshot.Cell(
                "ap-def", List.of(new ArtPathAuthoringSnapshot.Coordinate("guid-x", 0F)));
        var cPos = new ArtPathAuthoringSnapshot.Cell(
                "ap-pos", List.of(new ArtPathAuthoringSnapshot.Coordinate("guid-x", 1F)));
        return new ArtPathAuthoringSnapshot(
                new ArtPathId("artpath"),
                "src-artpath",
                false,
                Optional.of("brush-1"),
                Optional.of("CUBIC"),
                List.of(axis),
                List.of(cNeg, cDef, cPos),
                List.of(
                        new ArtPathAuthoringSnapshot.Form("ap-neg", pts, 500, Optional.of(1F)),
                        new ArtPathAuthoringSnapshot.Form("ap-def", pts, 500, Optional.of(1F)),
                        new ArtPathAuthoringSnapshot.Form("ap-pos", pts, 500, Optional.of(1F))),
                List.of());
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

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (p, m, a) -> fn.apply(m.getName(), a));
    }
}

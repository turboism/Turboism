package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain;
import dev.turboism.plugin.mcp.domain.common.McpAuthoringIntentDomain;
import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain;
import dev.turboism.plugin.mcp.domain.session.draft.McpDraftDomain;
import dev.turboism.plugin.mcp.domain.session.draft.McpDraftStore;
import dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain;
import dev.turboism.plugin.mcp.transport.McpCapabilityScope;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.mcp.transport.McpSessionToolPolicy;
import dev.turboism.plugin.mcp.transport.McpToolShape;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformDrawOrder;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformValues;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterDefinitions;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

/** Unit and integration tests for {@link McpAuthoringIntentDomain}. */
final class McpAuthoringIntentDomainTest {

    @Test
    void axisIntentCompilesNewParameterNeutralSeedingMultiAxisCompletionAndMirrorReadOnly() {
        final Fixture f = new Fixture();
        final Map<String, Object> out = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "axis",
                        "expectedState",
                        f.expectedState(),
                        "parameter",
                        Map.of("id", "ParamSmile", "name", "Smile", "min", -1.0, "default", 0.0, "max", 1.0),
                        "mirror",
                        true,
                        "shapes",
                        List.of(
                                Map.of(
                                        "objectKind",
                                        "warp_deformer",
                                        "objectId",
                                        "warp",
                                        "value",
                                        1.0,
                                        "transform",
                                        Map.of("translate", Map.of("dx", 4.0, "dy", 2.0))),
                                Map.of(
                                        "objectKind",
                                        "art_mesh",
                                        "objectId",
                                        "mesh",
                                        "value",
                                        1.0,
                                        "coordinates",
                                        Map.of("ParamX", 1.0),
                                        "transform",
                                        Map.of("translate", Map.of("dx", 1.0, "dy", 0.5))))));

        assertEquals(true, out.get("ok"), out.toString());
        assertEquals("axis", out.get("intent"));
        assertNotNull(out.get("summary"));
        assertNotNull(out.get("capturedState"));
        // Read-only guarantee: no parameter created, no model write, no Undo transaction.
        assertEquals(0, f.transactions);
        assertEquals(0L, f.revision);
        assertFalse(f.hasParameter("ParamSmile"));

        final List<Map<String, Object>> steps = listOfMaps(out.get("steps"));
        assertEquals(2, steps.size(), steps.toString());
        assertEquals(McpDomainConstants.PARAMETERS_WRITE_TOOL, steps.get(0).get("tool"));
        assertEquals(McpDomainConstants.KEYFORM_MANAGE_TOOL, steps.get(1).get("tool"));

        final Map<String, Object> keyformArgs = asMap(steps.get(1).get("arguments"));
        final List<Map<String, Object>> ops = listOfMaps(keyformArgs.get("operations"));
        // Expect per-shape ordering:
        // create_points (warp), adjust_warp (+1), adjust_warp (-1 mirror),
        // create_points (mesh), adjust_mesh (+1), adjust_mesh (-1 mirror).
        assertEquals(6, ops.size(), ops.toString());
        assertEquals("create_points", ops.get(0).get("action"));
        assertEquals("warp", ops.get(0).get("objectId"));
        assertEquals(List.of(0.0, 1.0, -1.0), doubleList(ops.get(0).get("values")));

        // Warp automatically fills ParamX=0.0 and ParamY=0.0 defaults.
        assertEquals("adjust_warp", ops.get(1).get("action"));
        final Map<String, Object> warpPosCoords = asMap(ops.get(1).get("coordinates"));
        assertEquals(1.0, number(warpPosCoords.get("ParamSmile")), 1e-6);
        assertEquals(0.0, number(warpPosCoords.get("ParamX")), 1e-6);
        assertEquals(0.0, number(warpPosCoords.get("ParamY")), 1e-6);

        // Warp mirror targets ParamSmile=-1.0 with mirrorXFrom pointing to ParamSmile=1.0.
        assertEquals("adjust_warp", ops.get(2).get("action"));
        final Map<String, Object> warpMirrorCoords = asMap(ops.get(2).get("coordinates"));
        assertEquals(-1.0, number(warpMirrorCoords.get("ParamSmile")), 1e-6);
        final Map<String, Object> mirrorFrom = asMap(ops.get(2).get("mirrorXFrom"));
        assertEquals(1.0, number(asMap(mirrorFrom.get("coordinates")).get("ParamSmile")), 1e-6);

        assertEquals("create_points", ops.get(3).get("action"));
        assertEquals("mesh", ops.get(3).get("objectId"));
        assertEquals(List.of(0.0, 1.0, -1.0), doubleList(ops.get(3).get("values")));

        // Mesh preserves explicit ParamX=1.0 override alongside ParamSmile=1.0.
        assertEquals("adjust_mesh", ops.get(4).get("action"));
        final Map<String, Object> meshPosCoords = asMap(ops.get(4).get("coordinates"));
        assertEquals(1.0, number(meshPosCoords.get("ParamSmile")), 1e-6);
        assertEquals(1.0, number(meshPosCoords.get("ParamX")), 1e-6);
        assertEquals("adjust_mesh", ops.get(5).get("action"));
    }

    @Test
    void axisIntentReusesExistingParameterRejectsRangeConflictDefaultValueAndMirrorOutOfRange() {
        final Fixture f = new Fixture();

        // 1. Existing parameter ParamX [-30, 0, 30] already bound with 0, -30, 30 on warp:
        //    omits parameter create and skips neutral create_points.
        final Map<String, Object> reused = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "axis",
                        "parameter",
                        Map.of("id", "ParamX", "min", -30.0, "default", 0.0, "max", 30.0),
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                30.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 5.0, "dy", 0.0))))));
        assertEquals(true, reused.get("ok"), reused.toString());
        final List<Map<String, Object>> steps = listOfMaps(reused.get("steps"));
        assertEquals(1, steps.size(), "existing parameter should not emit parameters.write");
        assertEquals(McpDomainConstants.KEYFORM_MANAGE_TOOL, steps.get(0).get("tool"));
        final List<Map<String, Object>> ops =
                listOfMaps(asMap(steps.get(0).get("arguments")).get("operations"));
        assertEquals(1, ops.size(), "existing keyform points should not emit create_points");
        assertEquals("adjust_warp", ops.get(0).get("action"));

        // 2. Conflicting min/max/default rejected.
        final Map<String, Object> conflict = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "axis",
                        "parameter",
                        Map.of("id", "ParamX", "min", -10.0, "default", 0.0, "max", 30.0),
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                10.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 1.0, "dy", 0.0))))));
        assertEquals(false, conflict.get("ok"));
        assertEquals("PARAMETER_RANGE_CONFLICT", conflict.get("code"));

        // 3. value == default rejected.
        final Map<String, Object> atDefault = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "axis",
                        "parameter",
                        Map.of("id", "ParamX"),
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                0.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 1.0, "dy", 0.0))))));
        assertEquals(false, atDefault.get("ok"));
        assertEquals("DEFAULT_VALUE_NOT_ALLOWED", atDefault.get("code"));

        // 4. mirror: true with 2 * default - value outside [min, max] rejected.
        final Map<String, Object> outOfRange = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "axis",
                        "parameter",
                        Map.of("id", "ParamAsym", "min", 0.0, "default", 0.0, "max", 1.0),
                        "mirror",
                        true,
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                1.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 2.0, "dy", 0.0))))));
        assertEquals(false, outOfRange.get("ok"));
        assertEquals("MIRROR_VALUE_OUT_OF_RANGE", outOfRange.get("code"));
    }

    @Test
    void physicsIntentCompilesUpsertWithAutoBoostAndRejectsMissingParameters() {
        final Fixture f = new Fixture();

        final Map<String, Object> compiled = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "physics",
                        "autoBoostOutput",
                        true,
                        "groups",
                        List.of(Map.of(
                                "id",
                                "PhysicsSetting1",
                                "name",
                                "Hair Sway",
                                "inputs",
                                List.of(Map.of("parameterId", "ParamX", "type", "X", "weight", 100.0)),
                                "outputs",
                                List.of(Map.of(
                                        "parameterId",
                                        "ParamY",
                                        "vertexIndex",
                                        1,
                                        "type",
                                        "ANGLE",
                                        "weight",
                                        100.0,
                                        "scale",
                                        10.0)),
                                "vertices",
                                List.of(
                                        Map.of("x", 0.0, "y", 0.0, "mobility", 1.0, "delay", 1.0, "acceleration", 1.0),
                                        Map.of(
                                                "x",
                                                0.0,
                                                "y",
                                                10.0,
                                                "mobility",
                                                0.95,
                                                "delay",
                                                0.9,
                                                "acceleration",
                                                1.2,
                                                "length",
                                                10.0))))));
        assertEquals(true, compiled.get("ok"), compiled.toString());
        assertEquals("physics", compiled.get("intent"));
        final List<Map<String, Object>> steps = listOfMaps(compiled.get("steps"));
        assertEquals(1, steps.size());
        assertEquals(McpDomainConstants.PHYSICS_APPLY_TOOL, steps.get(0).get("tool"));
        final Map<String, Object> args = asMap(steps.get(0).get("arguments"));
        assertEquals("upsert", args.get("mode"));
        assertEquals(true, args.get("autoBoostOutput"));

        // Missing output parameter rejected.
        final Map<String, Object> missingParam = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "physics",
                        "groups",
                        List.of(Map.of(
                                "id",
                                "PhysicsSetting2",
                                "inputs",
                                List.of(Map.of("parameterId", "ParamX", "type", "X", "weight", 100.0)),
                                "outputs",
                                List.of(Map.of(
                                        "parameterId",
                                        "ParamDoesNotExist",
                                        "vertexIndex",
                                        1,
                                        "type",
                                        "ANGLE",
                                        "weight",
                                        100.0,
                                        "scale",
                                        10.0))))));
        assertEquals(false, missingParam.get("ok"));
        assertEquals("UNKNOWN_PARAMETER", missingParam.get("code"));
    }

    @Test
    void compiledStepsExecuteDirectlyInTransactionExecuteAndStageInDraftDomain() {
        final Fixture f = new Fixture();

        // Compile axis intent (read-only).
        final Map<String, Object> compiledAxis = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "axis",
                        "parameter",
                        Map.of("id", "ParamSmile", "min", -1.0, "default", 0.0, "max", 1.0),
                        "mirror",
                        true,
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                1.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 6.0, "dy", 3.0))))));
        assertEquals(true, compiledAxis.get("ok"), compiledAxis.toString());
        assertEquals(0, f.transactions);
        assertEquals(0L, f.revision);

        // Execute compiled steps directly in turboism.transaction.execute.
        final Map<String, Object> txOut = f.call(
                McpTransactionDomain.TRANSACTION_EXECUTE,
                Map.of("label", compiledAxis.get("label"), "steps", compiledAxis.get("steps")));
        assertEquals(true, txOut.get("ok"), txOut.toString());
        assertEquals("COMMITTED", txOut.get("outcome"));
        assertEquals(1, f.transactions);
        assertEquals(1L, f.revision);
        assertTrue(f.hasParameter("ParamSmile"));

        // Compile physics intent and stage its steps directly into turboism.draft.stage.
        final Map<String, Object> compiledPhysics = f.call(
                McpAuthoringIntentDomain.COMPILE,
                Map.of(
                        "intent",
                        "physics",
                        "groups",
                        List.of(Map.of(
                                "id",
                                "PhysicsSetting1",
                                "name",
                                "Hair",
                                "inputs",
                                List.of(Map.of("parameterId", "ParamX", "type", "X", "weight", 100.0)),
                                "outputs",
                                List.of(Map.of(
                                        "parameterId",
                                        "ParamY",
                                        "vertexIndex",
                                        1,
                                        "type",
                                        "ANGLE",
                                        "weight",
                                        100.0,
                                        "scale",
                                        10.0))))));
        assertEquals(true, compiledPhysics.get("ok"), compiledPhysics.toString());

        final Map<String, Object> draftCreated = McpRequestRegistry.inSession(
                "session-1", () -> f.call(McpDraftDomain.DRAFT_CREATE, Map.of("label", "Physics Draft")));
        assertEquals(true, draftCreated.get("ok"), draftCreated.toString());
        final String draftId = (String) draftCreated.get("draftId");

        final Map<String, Object> staged = McpRequestRegistry.inSession(
                "session-1",
                () -> f.call(
                        McpDraftDomain.DRAFT_STAGE, Map.of("draftId", draftId, "steps", compiledPhysics.get("steps"))));
        assertEquals(true, staged.get("ok"), staged.toString());
        assertEquals(1, staged.get("stagedSteps"));
        assertEquals(1, staged.get("totalSteps"));
    }

    @Test
    void applyCommitsAtomicallyInSingleUndoTransactionAndRejectsStaleExpectedState() {
        final Fixture f = new Fixture();
        final Map<String, Object> initialState = f.expectedState();

        final Map<String, Object> applied = f.call(
                McpAuthoringIntentDomain.APPLY,
                Map.of(
                        "intent",
                        "axis",
                        "label",
                        "Author Smile Axis",
                        "expectedState",
                        initialState,
                        "parameter",
                        Map.of("id", "ParamSmile", "min", -1.0, "default", 0.0, "max", 1.0),
                        "mirror",
                        true,
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                1.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 4.0, "dy", 2.0))))));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals("COMMITTED", applied.get("outcome"));
        assertEquals(1, f.transactions);
        assertEquals(1L, f.revision);
        assertTrue(f.hasParameter("ParamSmile"));
        assertNotNull(applied.get("receipt"));
        assertNotNull(applied.get("safetyReport"));
        final Map<String, Object> postState = asMap(applied.get("postState"));
        assertEquals(1L, ((Number) postState.get("historyRevision")).longValue());

        // Reusing stale initialState (historyRevision=0) must reject with REJECTED_STALE.
        final Map<String, Object> stale = f.call(
                McpAuthoringIntentDomain.APPLY,
                Map.of(
                        "intent",
                        "axis",
                        "expectedState",
                        initialState,
                        "parameter",
                        Map.of("id", "ParamStale", "min", -1.0, "default", 0.0, "max", 1.0),
                        "shapes",
                        List.of(Map.of(
                                "objectKind",
                                "warp_deformer",
                                "objectId",
                                "warp",
                                "value",
                                1.0,
                                "transform",
                                Map.of("translate", Map.of("dx", 1.0, "dy", 0.0))))));
        assertEquals(false, stale.get("ok"), stale.toString());
        assertEquals("REJECTED_STALE", stale.get("outcome"));
        assertEquals("STALE_STATE", stale.get("code"));
        assertEquals(1, f.transactions, "stale apply must not start a transaction");
        assertEquals(1L, f.revision);
        assertFalse(f.hasParameter("ParamStale"));
    }

    @Test
    void applyRollsBackOnGeometryDefectWhenEnforcedAndCommitsWithWarningWhenWarnOnly() {
        final Fixture f = new Fixture();

        // Swap vertices 1 and 2 of the triangle (0,0)-(1,0)-(0,1) -> inverted winding detected by geometry gate!
        final Map<String, Object> defectRequest = Map.of(
                "intent",
                "axis",
                "expectedState",
                f.expectedState(),
                "geometrySafety",
                "enforce",
                "parameter",
                Map.of("id", "ParamFlip", "min", 0.0, "default", 0.0, "max", 1.0),
                "shapes",
                List.of(Map.of(
                        "objectKind",
                        "art_mesh",
                        "objectId",
                        "mesh",
                        "value",
                        1.0,
                        "positions",
                        List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 0.0, "y", 1.0), Map.of("x", 1.0, "y", 0.0)))));

        final Map<String, Object> enforced = f.call(McpAuthoringIntentDomain.APPLY, defectRequest);
        assertEquals(false, enforced.get("ok"), enforced.toString());
        assertEquals("ROLLED_BACK", enforced.get("outcome"));
        assertEquals("GEOMETRY_SAFETY_REJECTED", enforced.get("code"));
        assertNotNull(enforced.get("safetyReport"));
        assertEquals(0L, f.revision, "rolled-back transaction must not advance history revision");
        assertFalse(f.hasParameter("ParamFlip"), "rolled-back transaction must undo parameter creation");

        // Same defect under warn_only commits and returns safetyReport.
        final LinkedHashMap<String, Object> warnRequest = new LinkedHashMap<>(defectRequest);
        warnRequest.put("geometrySafety", "warn_only");
        final Map<String, Object> warned = f.call(McpAuthoringIntentDomain.APPLY, warnRequest);
        assertEquals(true, warned.get("ok"), warned.toString());
        assertEquals("COMMITTED", warned.get("outcome"));
        assertNotNull(warned.get("safetyReport"));
        assertEquals(1L, f.revision);
        assertTrue(f.hasParameter("ParamFlip"));
    }

    @Test
    void compileEnforcesStrictCapabilityScopePolicy() {
        final Fixture f = new Fixture();
        final Map<String, Object> request = Map.of(
                "intent",
                "axis",
                "parameter",
                Map.of("id", "ParamX"),
                "shapes",
                List.of(Map.of(
                        "objectKind",
                        "warp_deformer",
                        "objectId",
                        "warp",
                        "value",
                        30.0,
                        "transform",
                        Map.of("translate", Map.of("dx", 2.0, "dy", 0.0)))));

        // Under strictScope=true with READ_ONLY, compiled write steps must be rejected.
        final McpSessionToolPolicy readOnlyStrict =
                new McpSessionToolPolicy(McpToolShape.FLAT, McpCapabilityScope.READ_ONLY, true);
        final Map<String, Object> rejected = McpRequestRegistry.withToolPolicy(
                readOnlyStrict, false, () -> f.call(McpAuthoringIntentDomain.COMPILE, request));
        assertEquals(false, rejected.get("ok"), rejected.toString());
        assertNotEquals(null, rejected.get("code"));

        // Under strictScope=true with AUTHORING, compiling authoring keyform steps succeeds.
        final McpSessionToolPolicy authoringStrict =
                new McpSessionToolPolicy(McpToolShape.FLAT, McpCapabilityScope.AUTHORING, true);
        final Map<String, Object> allowed = McpRequestRegistry.withToolPolicy(
                authoringStrict, false, () -> f.call(McpAuthoringIntentDomain.COMPILE, request));
        assertEquals(true, allowed.get("ok"), allowed.toString());
    }

    private static final class Fixture {
        long revision = 0L;
        int transactions = 0;

        List<ParamRecord> params = new ArrayList<>(List.of(
                new ParamRecord("ParamX", "X", -30F, 0F, 30F, 0F), new ParamRecord("ParamY", "Y", -30F, 0F, 30F, 0F)));
        ArtMeshAuthoringSnapshot mesh = initialMesh();
        WarpAuthoringSnapshot warp = initialWarp();
        PhysicsSettings physicsSettings = proxy(PhysicsSettings.class, (m, a) -> switch (m) {
            case "settingFps" -> 30F;
            case "gravityX" -> 0F;
            case "gravityY" -> -1F;
            case "windX" -> 0F;
            case "windY" -> 0F;
            case "groups" -> List.of();
            case "isAvailable" -> true;
            default -> throw new UnsupportedOperationException("PhysicsSettings." + m);
        });

        final Drawable meshObj = proxy(Drawable.class, (m, a) -> meshProxy(m, a));
        final WarpDeformer warpObj = proxy(WarpDeformer.class, (m, a) -> warpProxy(m, a));

        final Parameters parametersApi = proxy(Parameters.class, this::parametersProxy);
        final ParameterGroups parameterGroupsApi = proxy(ParameterGroups.class, (m, a) -> switch (m) {
            case "all" -> List.of();
            default -> throw new UnsupportedOperationException("ParameterGroups." + m);
        });
        final Drawables drawablesApi = proxy(Drawables.class, (m, a) -> switch (m) {
            case "all" -> List.of(meshObj);
            case "find" -> {
                final ArtMeshId id = (ArtMeshId) a[0];
                if ("mesh".equals(id.value())) yield meshObj;
                throw new IllegalArgumentException("Unknown mesh: " + id.value());
            }
            case "findArtMesh" -> {
                final ArtMeshId id = (ArtMeshId) a[0];
                if ("mesh".equals(id.value())) yield Optional.of(meshObj);
                yield Optional.empty();
            }
            case "artMeshes" -> List.of(meshObj);
            default -> throw new UnsupportedOperationException("Drawables." + m);
        });
        final Deformers deformersApi = proxy(Deformers.class, (m, a) -> switch (m) {
            case "all", "warps" -> List.of(warpObj);
            case "rotations" -> List.of();
            case "find", "findWarp" -> {
                final DeformerId id = (DeformerId) a[0];
                if ("warp".equals(id.value())) yield warpObj;
                throw new IllegalArgumentException("Unknown deformer: " + id.value());
            }
            default -> throw new UnsupportedOperationException("Deformers." + m);
        });
        final Parts partsApi = proxy(Parts.class, (m, a) -> switch (m) {
            case "all" -> List.of();
            default -> throw new UnsupportedOperationException("Parts." + m);
        });
        final Glues gluesApi = proxy(Glues.class, (m, a) -> switch (m) {
            case "all" -> List.of();
            default -> throw new UnsupportedOperationException("Glues." + m);
        });
        final ArtPaths artPathsApi = proxy(ArtPaths.class, (m, a) -> switch (m) {
            case "all" -> List.of();
            default -> throw new UnsupportedOperationException("ArtPaths." + m);
        });

        final CubismModel model = proxy(CubismModel.class, (m, a) -> switch (m) {
            case "id" -> new ModelId("model-1");
            case "parameters" -> parametersApi;
            case "parameterDefinitions" -> parameterDefinitionsProxy();
            case "parameterGroups" -> parameterGroupsApi;
            case "drawables" -> drawablesApi;
            case "deformers" -> deformersApi;
            case "parts" -> partsApi;
            case "glues" -> gluesApi;
            case "artPaths" -> artPathsApi;
            case "parameterBindings" -> parameterBindingsProxy((ParameterId) a[0]);
            case "physicsSettings" -> physicsSettings;
            case "replacePhysicsSettings" -> {
                physicsSettings = (PhysicsSettings) a[0];
                yield null;
            }
            default -> throw new UnsupportedOperationException("CubismModel." + m);
        });

        final PhysicsSimulatorService simulatorService = proxy(PhysicsSimulatorService.class, (m, a) -> switch (m) {
            case "isAvailable" -> true;
            case "adjustOutputScale" ->
                new PhysicsSimulatorService.OutputAdjustmentResult(
                        true,
                        PhysicsSimulatorService.OutputAdjustmentAction.BOOST,
                        List.of(new PhysicsSimulatorService.AdjustedOutputScale(
                                "PhysicsSetting1", "Hair Sway", 0, "ParamY", 10.0F, 12.5F, 95.0F, true)));
            default -> throw new UnsupportedOperationException("PhysicsSimulatorService." + m);
        });

        final AuthoringTransactionService transactionService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                transactions++;
                final List<ParamRecord> savedParams = new ArrayList<>(params);
                final ArtMeshAuthoringSnapshot savedMesh = mesh;
                final WarpAuthoringSnapshot savedWarp = warp;
                final PhysicsSettings savedPhysics = physicsSettings;
                final HistorySnapshot before = history();
                try {
                    final T value = work.run();
                    revision++;
                    final HistorySnapshot after = history();
                    return AuthoringTransactionResult.committed(
                            value,
                            new AuthoringTransactionReceipt(
                                    options.label(), "model-1", before, after, Optional.of("entry-" + revision)));
                } catch (Exception failure) {
                    params = savedParams;
                    mesh = savedMesh;
                    warp = savedWarp;
                    physicsSettings = savedPhysics;
                    revision = before.revision();
                    final HistorySnapshot after = history();
                    return AuthoringTransactionResult.rolledBack(
                            new AuthoringTransactionReceipt(
                                    options.label(), "model-1", before, after, Optional.empty()),
                            failure.getMessage() == null ? "mcp.transaction.rolled_back" : failure.getMessage());
                }
            }
        };

        final CubismFacade facade = proxy(CubismFacade.class, (m, a) -> switch (m) {
            case "activeDocument", "activeModelDocument" ->
                Optional.of(new DocumentSnapshot(
                        "doc-1", "Model", "model.cmo3", Optional.empty(), Optional.of(modelSnapshot())));
            case "activeModel" -> Optional.of(modelSnapshot());
            case "model" -> (CubismModelAccess) () -> model;
            case "history" -> proxy(CubismHistory.class, (n, b) -> history());
            case "authoringTransactions" -> transactionService;
            case "physicsSimulator" -> simulatorService;
            default -> throw new UnsupportedOperationException("CubismFacade." + m);
        });

        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpAuthoringSnapshotStore snapshotStore = new McpAuthoringSnapshotStore();
        final McpStoredAuthoringDomain storedReads = new McpStoredAuthoringDomain(facade, execution, snapshotStore);
        final McpToolCatalog catalog;

        Fixture() {
            final McpParameterDomain paramDomain = new McpParameterDomain(facade, execution);
            final McpKeyformWriteDomain keyformDomain =
                    new McpKeyformWriteDomain(facade, execution, snapshotStore, storedReads::context);
            final McpFileGrantDomain grants = new McpFileGrantDomain(UserFileAccessService.unavailable(), execution);
            final McpPhysicsDomain physicsDomain = new McpPhysicsDomain(
                    facade, UserFileAccessService.unavailable(), grants, execution, storedReads::context);
            final McpToolCatalog base =
                    McpToolCatalog.combine(paramDomain.toolCatalog(), keyformDomain.tools(), physicsDomain.tools());
            final McpDraftStore draftStore = new McpDraftStore();
            this.catalog = McpTransactionDomain.attach(
                    base,
                    transactionService,
                    execution,
                    cat -> cat,
                    source -> McpToolCatalog.combine(
                            new McpDraftDomain(source, transactionService, facade, draftStore, snapshotStore)
                                    .tools(execution),
                            new McpAuthoringIntentDomain(source, transactionService, facade).tools(execution)),
                    facade);
        }

        boolean hasParameter(final String id) {
            return params.stream().anyMatch(p -> p.id.equals(id));
        }

        Map<String, Object> expectedState() {
            return Map.of(
                    "documentId", "doc-1", "modelId", "model-1", "historyGeneration", 1L, "historyRevision", revision);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String tool, final Map<String, Object> args) {
            return (Map<String, Object>) catalog.call(tool, args).get("structuredContent");
        }

        private ParameterDefinitions parameterDefinitionsProxy() {
            return new ParameterDefinitions() {
                @Override
                public List<ParameterDefinition> all() {
                    return params.stream()
                            .map(p -> new ParameterDefinition(
                                    new ParameterId(p.id), p.name, p.min, p.def, p.max, ParameterType.NORMAL, false))
                            .toList();
                }

                @Override
                public ParameterDefinition find(final ParameterId id) {
                    return all().stream()
                            .filter(d -> d.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new java.util.NoSuchElementException(id.value()));
                }
            };
        }

        private Object parametersProxy(final String method, final Object[] args) {
            return switch (method) {
                case "all" -> params.stream().map(this::paramProxy).toList();
                case "find" -> {
                    final ParameterId id = (ParameterId) args[0];
                    yield params.stream()
                            .filter(p -> p.id.equals(id.value()))
                            .findFirst()
                            .map(this::paramProxy)
                            .orElseThrow(() -> new IllegalArgumentException("Unknown parameter: " + id.value()));
                }
                case "create" -> {
                    final ParameterDefinition def = (ParameterDefinition) args[0];
                    final ParamRecord rec = new ParamRecord(
                            def.id().value(),
                            def.name(),
                            def.minimumValue(),
                            def.defaultValue(),
                            def.maximumValue(),
                            def.defaultValue());
                    params.add(rec);
                    yield paramProxy(rec);
                }
                default -> throw new UnsupportedOperationException("Parameters." + method);
            };
        }

        private Parameter paramProxy(final ParamRecord rec) {
            return proxy(Parameter.class, (m, a) -> switch (m) {
                case "id" -> new ParameterId(rec.id);
                case "name" -> rec.name;
                case "minimumValue", "getMinimumValue" -> rec.min;
                case "defaultValue", "getDefaultValue" -> rec.def;
                case "maximumValue", "getMaximumValue" -> rec.max;
                case "value", "getValue" -> rec.value;
                case "type" -> ParameterType.NORMAL;
                case "isRepeat" -> false;
                case "isBlendShape" -> false;
                case "isCombined" -> false;
                case "decimalPlaces" -> OptionalInt.empty();
                case "description" -> Optional.empty();
                case "groupId" -> Optional.empty();
                default -> throw new UnsupportedOperationException("Parameter." + m);
            });
        }

        private ParameterBindingOperations parameterBindingsProxy(final ParameterId paramId) {
            return proxy(ParameterBindingOperations.class, (m, a) -> switch (m) {
                case "bindValues" -> {
                    final ParameterBindingTarget target = (ParameterBindingTarget) a[0];
                    @SuppressWarnings("unchecked")
                    final List<Float> values = (List<Float>) a[1];
                    addAxisValues(target, paramId, values);
                    yield null;
                }
                case "createPoint" -> {
                    final ParameterBindingTarget target = (ParameterBindingTarget) a[0];
                    final ParameterBindingPoint point = (ParameterBindingPoint) a[1];
                    addAxisValues(target, paramId, List.of(point.value()));
                    yield null;
                }
                default -> throw new UnsupportedOperationException("ParameterBindingOperations." + m);
            });
        }

        private void addAxisValues(
                final ParameterBindingTarget target, final ParameterId paramId, final List<Float> values) {
            final ParamRecord rec = params.stream()
                    .filter(p -> p.id.equals(paramId.value()))
                    .findFirst()
                    .orElseThrow();
            final String axisGuid = "guid-" + paramId.value();
            if (target.type() == ParameterBindingTargetType.WARP_DEFORMER) {
                final List<WarpAuthoringSnapshot.Axis> axes = new ArrayList<>(warp.axes());
                final List<WarpAuthoringSnapshot.Cell> cells = new ArrayList<>(warp.cells());
                final List<WarpAuthoringSnapshot.Form> forms = new ArrayList<>(warp.forms());
                final int idx = findWarpAxis(axes, paramId);
                if (idx < 0) {
                    axes.add(new WarpAuthoringSnapshot.Axis(
                            axisGuid, paramId, rec.min, rec.def, rec.max, new ArrayList<>(values)));
                    final List<WarpAuthoringSnapshot.Cell> expandedCells = new ArrayList<>();
                    final List<WarpAuthoringSnapshot.Form> expandedForms = new ArrayList<>();
                    int counter = 0;
                    for (int i = 0; i < cells.size(); i++) {
                        final WarpAuthoringSnapshot.Cell oldCell = cells.get(i);
                        final WarpAuthoringSnapshot.Form oldForm = forms.get(i);
                        for (float v : values) {
                            final String newGuid = oldCell.formGuid() + "-" + paramId.value() + "-" + (counter++);
                            final List<WarpAuthoringSnapshot.Coordinate> coords =
                                    new ArrayList<>(oldCell.coordinates());
                            coords.add(new WarpAuthoringSnapshot.Coordinate(axisGuid, v));
                            expandedCells.add(new WarpAuthoringSnapshot.Cell(newGuid, coords));
                            expandedForms.add(new WarpAuthoringSnapshot.Form(newGuid, oldForm.controlPoints()));
                        }
                    }
                    warp = new WarpAuthoringSnapshot(
                            warp.deformerId(),
                            warp.sourceGuid(),
                            warp.rows(),
                            warp.columns(),
                            warp.quadTransform(),
                            axes,
                            expandedCells,
                            expandedForms);
                }
            } else if (target.type() == ParameterBindingTargetType.ART_MESH) {
                final List<ArtMeshAuthoringSnapshot.Axis> axes = new ArrayList<>(mesh.axes());
                final List<ArtMeshAuthoringSnapshot.Cell> cells = new ArrayList<>(mesh.cells());
                final List<ArtMeshAuthoringSnapshot.Form> forms = new ArrayList<>(mesh.forms());
                final int idx = findMeshAxis(axes, paramId);
                if (idx < 0) {
                    axes.add(new ArtMeshAuthoringSnapshot.Axis(
                            axisGuid, paramId, rec.min, rec.def, rec.max, new ArrayList<>(values)));
                    final List<ArtMeshAuthoringSnapshot.Cell> expandedCells = new ArrayList<>();
                    final List<ArtMeshAuthoringSnapshot.Form> expandedForms = new ArrayList<>();
                    int counter = 0;
                    for (int i = 0; i < cells.size(); i++) {
                        final ArtMeshAuthoringSnapshot.Cell oldCell = cells.get(i);
                        final ArtMeshAuthoringSnapshot.Form oldForm = forms.get(i);
                        for (float v : values) {
                            final String newGuid = oldCell.formGuid() + "-" + paramId.value() + "-" + (counter++);
                            final List<ArtMeshAuthoringSnapshot.Coordinate> coords =
                                    new ArrayList<>(oldCell.coordinates());
                            coords.add(new ArtMeshAuthoringSnapshot.Coordinate(axisGuid, v));
                            expandedCells.add(new ArtMeshAuthoringSnapshot.Cell(newGuid, coords));
                            expandedForms.add(new ArtMeshAuthoringSnapshot.Form(
                                    newGuid, oldForm.positions(), oldForm.drawOrder(), oldForm.opacity()));
                        }
                    }
                    mesh = new ArtMeshAuthoringSnapshot(
                            mesh.artMeshId(),
                            mesh.sourceGuid(),
                            mesh.sourceGeometry(),
                            axes,
                            expandedCells,
                            expandedForms,
                            mesh.morphKeys());
                }
            }
        }

        private static int findWarpAxis(final List<WarpAuthoringSnapshot.Axis> axes, final ParameterId id) {
            for (int i = 0; i < axes.size(); i++) {
                if (axes.get(i).parameterId().equals(id)) return i;
            }
            return -1;
        }

        private static int findMeshAxis(final List<ArtMeshAuthoringSnapshot.Axis> axes, final ParameterId id) {
            for (int i = 0; i < axes.size(); i++) {
                if (axes.get(i).parameterId().equals(id)) return i;
            }
            return -1;
        }

        @SuppressWarnings("unchecked")
        private Object meshProxy(final String method, final Object[] args) {
            return switch (method) {
                case "id" -> mesh.artMeshId();
                case "name" -> "mesh";
                case "isVisible" -> true;
                case "getOpacity" -> 1.0F;
                case "getDrawOrder" -> 500;
                case "parentPartId" -> Optional.empty();
                case "authoringSnapshot" -> mesh;
                case "getParameterBindings" ->
                    mesh.axes().stream()
                            .map(axis -> new ParameterBinding(
                                    new ParameterBindingTarget(ParameterBindingTargetType.ART_MESH, "mesh"),
                                    axis.parameterId(),
                                    ParameterBindingFamily.KEYFORM_GRID,
                                    axis.keys().stream()
                                            .map(v -> new ParameterBindingPoint(
                                                    new ParameterBindingPointId("m-"
                                                            + axis.parameterId().value() + "-" + v),
                                                    v))
                                            .toList()))
                            .toList();
                case "getVertexPositions" -> {
                    final List<Point2> pts = mesh.forms().get(0).positions();
                    final float[] flat = new float[pts.size() * 2];
                    for (int i = 0; i < pts.size(); i++) {
                        flat[i * 2] = pts.get(i).x();
                        flat[i * 2 + 1] = pts.get(i).y();
                    }
                    yield floats(flat);
                }
                case "getTriangleIndices" -> ints(0, 1, 2);
                case "setOrdinaryKeyformPositions",
                        "setOrdinaryKeyformDrawOrders",
                        "setOrdinaryKeyformValues",
                        "setOrdinaryKeyformPositionsAndDrawOrders" -> {
                    final Map<String, List<Point2>> positions = new HashMap<>();
                    final Map<String, Integer> orders = new HashMap<>();
                    final Map<String, Float> opacities = new HashMap<>();
                    if ("setOrdinaryKeyformValues".equals(method)) {
                        for (ArtMeshKeyformValues edit : (List<ArtMeshKeyformValues>) args[1]) {
                            edit.positions().ifPresent(v -> positions.put(edit.formGuid(), v));
                            edit.drawOrder().ifPresent(v -> orders.put(edit.formGuid(), v));
                            edit.opacity().ifPresent(v -> opacities.put(edit.formGuid(), v));
                        }
                    } else if ("setOrdinaryKeyformPositions".equals(method)) {
                        for (ArtMeshKeyformPositions edit : (List<ArtMeshKeyformPositions>) args[1]) {
                            positions.put(edit.formGuid(), edit.positions());
                        }
                    } else if ("setOrdinaryKeyformDrawOrders".equals(method)) {
                        for (ArtMeshKeyformDrawOrder edit : (List<ArtMeshKeyformDrawOrder>) args[1]) {
                            orders.put(edit.formGuid(), edit.drawOrder());
                        }
                    } else {
                        for (ArtMeshKeyformPositions edit : (List<ArtMeshKeyformPositions>) args[1]) {
                            positions.put(edit.formGuid(), edit.positions());
                        }
                        for (ArtMeshKeyformDrawOrder edit : (List<ArtMeshKeyformDrawOrder>) args[2]) {
                            orders.put(edit.formGuid(), edit.drawOrder());
                        }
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
                    yield null;
                }
                default -> throw new UnsupportedOperationException("ArtMesh." + method);
            };
        }

        @SuppressWarnings("unchecked")
        private Object warpProxy(final String method, final Object[] args) {
            return switch (method) {
                case "id" -> warp.deformerId();
                case "name" -> "warp";
                case "isVisible" -> true;
                case "parentPartId", "parentDeformerId" -> Optional.empty();
                case "authoringSnapshot" -> warp;
                case "getParameterBindings" ->
                    warp.axes().stream()
                            .map(axis -> new ParameterBinding(
                                    new ParameterBindingTarget(ParameterBindingTargetType.WARP_DEFORMER, "warp"),
                                    axis.parameterId(),
                                    ParameterBindingFamily.KEYFORM_GRID,
                                    axis.keys().stream()
                                            .map(v -> new ParameterBindingPoint(
                                                    new ParameterBindingPointId("w-"
                                                            + axis.parameterId().value() + "-" + v),
                                                    v))
                                            .toList()))
                            .toList();
                case "setOrdinaryKeyformPositions" -> {
                    final Map<String, List<Point2>> edits = new HashMap<>();
                    for (WarpKeyformPositions replacement : (List<WarpKeyformPositions>) args[1]) {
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
                    yield null;
                }
                default -> throw new UnsupportedOperationException("WarpDeformer." + method);
            };
        }

        private ModelSnapshot modelSnapshot() {
            return new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
        }

        private HistorySnapshot history() {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, revision, 0, List.of(), false, false, "doc-1", "mgr-1");
        }
    }

    private record ParamRecord(String id, String name, float min, float def, float max, float value) {}

    private static ArtMeshAuthoringSnapshot initialMesh() {
        final List<Point2> pts = List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1));
        final ArtMeshGeometry geom = new ArtMeshGeometry(
                pts, List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)), List.of(0, 1, 2));
        final ArtMeshAuthoringSnapshot.Axis axis =
                new ArtMeshAuthoringSnapshot.Axis("guid-x", new ParameterId("ParamX"), -30F, 0F, 30F, List.of(0F, 1F));
        final ArtMeshAuthoringSnapshot.Cell c0 =
                new ArtMeshAuthoringSnapshot.Cell("m0", List.of(new ArtMeshAuthoringSnapshot.Coordinate("guid-x", 0F)));
        final ArtMeshAuthoringSnapshot.Cell c1 =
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

    private static WarpAuthoringSnapshot initialWarp() {
        final List<Point2> pts = List.of(new Point2(0, 0), new Point2(2, 0), new Point2(0, 2), new Point2(2, 2));
        final WarpAuthoringSnapshot.Axis axisX = new WarpAuthoringSnapshot.Axis(
                "guid-x", new ParameterId("ParamX"), -30F, 0F, 30F, List.of(-30F, 0F, 30F));
        final WarpAuthoringSnapshot.Axis axisY =
                new WarpAuthoringSnapshot.Axis("guid-y", new ParameterId("ParamY"), -30F, 0F, 30F, List.of(0F));
        final WarpAuthoringSnapshot.Cell cNeg = new WarpAuthoringSnapshot.Cell(
                "w-neg",
                List.of(
                        new WarpAuthoringSnapshot.Coordinate("guid-x", -30F),
                        new WarpAuthoringSnapshot.Coordinate("guid-y", 0F)));
        final WarpAuthoringSnapshot.Cell cDef = new WarpAuthoringSnapshot.Cell(
                "w-def",
                List.of(
                        new WarpAuthoringSnapshot.Coordinate("guid-x", 0F),
                        new WarpAuthoringSnapshot.Coordinate("guid-y", 0F)));
        final WarpAuthoringSnapshot.Cell cPos = new WarpAuthoringSnapshot.Cell(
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

    private static FloatSequence floats(final float[] values) {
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

    private static IntSequence ints(final int... values) {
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
    private static <T> T proxy(final Class<T> type, final BiFunction<String, Object[], Object> handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (p, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> type.getSimpleName() + "Proxy";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == args[0];
                    default -> method.invoke(p, args);
                };
            }
            return handler.apply(method.getName(), args == null ? new Object[0] : args);
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(final Object value) {
        assertTrue(value instanceof Map<?, ?>, "Expected map but got: " + value);
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(final Object value) {
        assertTrue(value instanceof List<?>, "Expected list but got: " + value);
        return (List<Map<String, Object>>) value;
    }

    private static double number(final Object value) {
        assertTrue(value instanceof Number, "Expected number but got: " + value);
        return ((Number) value).doubleValue();
    }

    private static List<Double> doubleList(final Object value) {
        assertTrue(value instanceof List<?>, "Expected list but got: " + value);
        final List<Double> out = new ArrayList<>();
        for (Object item : (List<?>) value) {
            out.add(number(item));
        }
        return out;
    }
}

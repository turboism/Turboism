package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.AdjustedOutputScale;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.ApplyPresetRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CreatePresetRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorAxis;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorTrackingBinding;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.FadeType;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.InputPresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.NormalizationRange;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PendulumPresetVertex;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaybackAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistItemEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PreviewMode;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseGroupEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseParameterEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPosePresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseUpdateRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupBlendMode;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupItemEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatedOutputMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulationResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorTab;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorWindowState;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.WindowControlRequest;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

final class McpPhysicsDomainTest {

    private static final String SESSION = "session-1";
    private static final Map<String, Object> STATE = Map.of(
            "documentId", "doc",
            "modelId", "m",
            "historyGeneration", 1L,
            "historyRevision", 0L,
            "historyDocumentBinding", "hd",
            "historyManagerBinding", "hm");

    @Test
    void readsUpsertsAndDeletesPhysicsGroups() {
        final Fixture fixture = fixture(stateWithTwoVertices());
        final Map<String, Object> read = call(fixture.tools(), McpPhysicsDomain.READ, Map.of());
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals(1, read.get("groupCount"));
        final Map<String, Object> group = firstGroup(read);
        final Map<String, Object> movingVertex = asMap(element(list(group.get("vertices")), 1));
        assertEquals(10.0, number(movingVertex.get("length")), 1e-6);
        assertEquals(10.0, number(movingVertex.get("radius")), 1e-6);
        final Map<String, Object> output = asMap(element(list(group.get("outputs")), 0));
        assertEquals(12.0, number(output.get("scale")), 1e-6);
        assertEquals(100.0, number(output.get("weight")), 1e-6);
        assertEquals(1, output.get("vertexIndex"));
        assertFalse(read.containsKey("presets"));
        assertFalse(read.containsKey("windowState"));

        final Map<String, Object> upserted = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of(
                        "mode",
                        "upsert",
                        "groups",
                        List.of(groupArgs(
                                "PhysicsSetting2",
                                "Skirt",
                                List.of(Map.of("parameterId", "ParamBodyAngleX", "type", "X", "weight", 80)),
                                List.of(Map.of(
                                        "parameterId", "ParamSkirt", "vertexIndex", 1, "type", "ANGLE", "scale", 15)),
                                List.of(Map.of("x", 0, "y", 0), Map.of("length", 12))))));
        assertEquals(true, upserted.get("ok"), upserted.toString());
        assertEquals(2, upserted.get("groupCount"));
        assertEquals(12.0, number(movingLength(fixture.state(), "PhysicsSetting2")), 1e-6);

        final Map<String, Object> deleted = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of("mode", "delete", "groupIds", List.of("PhysicsSetting1")));
        assertEquals(true, deleted.get("ok"), deleted.toString());
        assertEquals(1, deleted.get("groupCount"));
        assertEquals("PhysicsSetting2", fixture.state().groups.get(0).id());
    }

    @Test
    void parsesLengthRadiusDeltasAndOutputScale() {
        final Fixture fixture = fixture(emptyState());

        final Map<String, Object> applied = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of(
                        "groups",
                        List.of(
                                groupArgs(
                                        "ByLength",
                                        "ByLength",
                                        List.of(),
                                        List.of(Map.of("parameterId", "ParamA", "type", "ANGLE", "scale", 21)),
                                        List.of(Map.of(), Map.of("length", 12), Map.of("radius", 8))),
                                groupArgs(
                                        "ByDelta",
                                        "ByDelta",
                                        List.of(),
                                        List.of(Map.of("parameterId", "ParamB", "type", "X", "scale", 34)),
                                        List.of(Map.of(), Map.of("x", 3, "y", 4))))));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(12.0, number(movingLength(fixture.state(), "ByLength", 0)), 1e-6);
        assertEquals(8.0, number(movingLength(fixture.state(), "ByLength", 1)), 1e-6);
        assertEquals(5.0, number(movingLength(fixture.state(), "ByDelta", 0)), 1e-6);
        assertEquals(
                12.0, number(fixture.state().groups.get(0).vertices().get(1).y()), 1e-6);
        assertEquals(21.0, number(fixture.state().groups.get(0).outputs().get(0).angleScale()), 1e-6);
        assertEquals(
                100.0, number(fixture.state().groups.get(0).outputs().get(0).weight()), 1e-6);
        assertEquals(34.0, number(fixture.state().groups.get(1).outputs().get(0).translationScaleX()), 1e-6);

        final Map<String, Object> explicit = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of(
                        "groups",
                        List.of(groupArgs(
                                "Explicit",
                                "Explicit",
                                List.of(),
                                List.of(Map.of(
                                        "parameterId", "ParamC",
                                        "type", "ANGLE",
                                        "scale", 5,
                                        "angleScale", 9,
                                        "weight", 80)),
                                List.of(Map.of(), Map.of("length", 10))))));
        assertEquals(true, explicit.get("ok"), explicit.toString());
        final PhysicsSettings.GroupSpec explicitGroup = groupById(fixture.state(), "Explicit");
        assertEquals(9.0, number(explicitGroup.outputs().get(0).angleScale()), 1e-6);
        assertEquals(80.0, number(explicitGroup.outputs().get(0).weight()), 1e-6);

        final Map<String, Object> rejected = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of(
                        "groups",
                        List.of(groupArgs(
                                "ZeroLength",
                                "ZeroLength",
                                List.of(),
                                List.of(),
                                List.of(Map.of("x", 0, "y", 0), Map.of("x", 0, "y", 0))))));
        assertEquals(false, rejected.get("ok"), rejected.toString());
        assertEquals("INVALID_ARGUMENT", rejected.get("error"));
        assertTrue(String.valueOf(rejected.get("message")).contains("length"));
    }

    @Test
    void resolvesPresetsAndBoostsOutput() {
        final FakeSimulatorState state = emptyState();
        state.presets = new PresetCatalog(
                true,
                List.of(new PresetEntry(
                        "##CUB3-1000",
                        "Head",
                        "Head",
                        "head-alias",
                        PresetKind.INPUT,
                        true,
                        new NormalizationRange(-10.0F, 0.0F, 10.0F),
                        new NormalizationRange(-30.0F, 0.0F, 30.0F),
                        List.of(new InputPresetEntry("ParamAngleX", "ANGLE", 70.0F, false)),
                        List.of())),
                List.of(new PresetEntry(
                        "##CUB3-1532",
                        "Hair2",
                        "Hair 2-stage",
                        "",
                        PresetKind.PHYSICS_MODEL,
                        true,
                        null,
                        null,
                        List.of(),
                        List.of(
                                new PendulumPresetVertex(0, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F),
                                new PendulumPresetVertex(1, 0.0F, 10.0F, 0.9F, 0.9F, 1.0F, 10.0F),
                                new PendulumPresetVertex(2, 0.0F, 20.0F, 0.9F, 0.9F, 0.8F, 10.0F)))));
        state.adjustment = new OutputAdjustmentResult(
                true,
                OutputAdjustmentAction.BOOST,
                List.of(new AdjustedOutputScale("Hair", "ParamHair", 1, "ANGLE", 1.0F, 34.0F, 98.0F, true)));
        final Fixture fixture = fixture(state);

        final Map<String, Object> hairGroup = map(
                "id", "Hair",
                "name", "Hair",
                "inputPreset", "head",
                "pendulumPreset", "hair2",
                "outputs", List.of(map("parameterId", "ParamHair", "type", "ANGLE", "scale", 1)));
        final Map<String, Object> applied = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of("mode", "upsert", "autoBoostOutput", true, "groups", List.of(hairGroup)),
                true);
        assertEquals(true, applied.get("ok"), applied.toString());
        final PhysicsSettings.GroupSpec hair = fixture.state().groups.get(0);
        assertEquals(1, hair.inputs().size());
        assertEquals("ParamAngleX", hair.inputs().get(0).parameterId().value());
        assertEquals(3, hair.vertices().size());
        assertEquals(10.0, number(hair.vertices().get(2).length()), 1e-6);
        assertEquals(-30.0, number(hair.normalizationAngleMin()), 1e-6);

        final OutputAdjustmentRequest boost = (OutputAdjustmentRequest) state.captured.get("adjustOutputScale");
        assertNotNull(boost, "autoBoostOutput must call adjustOutputScale");
        assertEquals(OutputAdjustmentAction.BOOST, boost.action());
        assertEquals(List.of("Hair"), boost.groupIds());
        assertEquals(true, boost.simulateBeforeAdjust());
        assertEquals(100.0, number(boost.targetPercent()), 1e-6);
        assertEquals(999.999, number(boost.maxScale()), 1e-3);
        assertEquals(1, list(applied.get("outputAdjustments")).size());

        final Map<String, Object> overridden = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of(
                        "groups",
                        List.of(Map.of(
                                "id",
                                "Explicit",
                                "inputPreset",
                                "##CUB3-1000",
                                "inputs",
                                List.of(Map.of("parameterId", "ParamBodyAngleX", "type", "X", "weight", 30)),
                                "vertices",
                                List.of(Map.of(), Map.of("length", 14))))));
        assertEquals(true, overridden.get("ok"), overridden.toString());
        final PhysicsSettings.GroupSpec explicit = fixture.state().groups.get(1);
        assertEquals(1, explicit.inputs().size());
        assertEquals("ParamBodyAngleX", explicit.inputs().get(0).parameterId().value());
        assertEquals(14.0, number(explicit.vertices().get(1).length()), 1e-6);

        final Map<String, Object> unknown = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of("groups", List.of(Map.of("id", "Missing", "pendulumPreset", "no-such-preset"))));
        assertEquals(false, unknown.get("ok"), unknown.toString());
        assertEquals("NOT_FOUND", unknown.get("error"));
    }

    @Test
    void maintainsGroupOrderEnabledStateAndSeparation() {
        final FakeSimulatorState state = emptyState();
        state.groups.add(group("G1", "One", true, List.of(output("ParamA", "ANGLE")), twoVertices()));
        state.groups.add(
                group("G2", "Two", true, List.of(output("ParamB", "ANGLE"), output("ParamC", "X")), twoVertices()));
        final Fixture fixture = fixture(state);

        final Map<String, Object> duplicated = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of("mode", "duplicate", "sourceGroupId", "G2", "newGroupId", "G2copy", "newGroupName", "Two Copy"));
        assertEquals(true, duplicated.get("ok"), duplicated.toString());
        assertEquals(List.of("G1", "G2", "G2copy"), ids(state));
        assertEquals("Two Copy", state.groups.get(2).name());

        final Map<String, Object> reordered = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of("mode", "reorder", "orderedGroupIds", List.of("G2copy", "G1")));
        assertEquals(true, reordered.get("ok"), reordered.toString());
        assertEquals(List.of("G2copy", "G1", "G2"), ids(state));

        final Map<String, Object> disabled = call(
                fixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of("mode", "set_enabled", "groupIds", List.of("G2copy"), "enabled", false));
        assertEquals(true, disabled.get("ok"), disabled.toString());
        assertEquals(false, state.groups.get(0).enabled());

        final Map<String, Object> separated =
                call(fixture.tools(), McpPhysicsDomain.APPLY, Map.of("mode", "separate_groups", "groupId", "G2"));
        assertEquals(true, separated.get("ok"), separated.toString());
        assertEquals(List.of("G2copy", "G1", "G2_1", "G2_2"), ids(state));
        assertEquals(1, state.groups.get(2).outputs().size());
        assertEquals(1, state.groups.get(3).outputs().size());
        assertEquals(
                "ParamB", state.groups.get(2).outputs().get(0).parameterId().value());
        assertEquals("G2_2", state.groups.get(3).id());
    }

    @Test
    void runsMaintenanceModesThroughSimulator() {
        final FakeSimulatorState state = stateWithTwoVertices();
        state.cleanedCount = 4;
        state.resetFps = 120;
        final Fixture fixture = fixture(state);

        final Map<String, Object> cleaned =
                call(fixture.tools(), McpPhysicsDomain.APPLY, Map.of("mode", "clean_invalid"));
        assertEquals(true, cleaned.get("ok"), cleaned.toString());
        assertEquals(1, state.cleanInvalidCalls);
        assertEquals(1, cleaned.get("groupCount"));

        final Map<String, Object> fps = call(fixture.tools(), McpPhysicsDomain.APPLY, Map.of("mode", "reset_fps"));
        assertEquals(true, fps.get("ok"), fps.toString());
        assertEquals(1, state.resetFpsCalls);
        assertEquals(120, fps.get("settingFps"));

        final Map<String, Object> parameters =
                call(fixture.tools(), McpPhysicsDomain.APPLY, Map.of("mode", "reset_parameters"));
        assertEquals(true, parameters.get("ok"), parameters.toString());
        assertEquals(1, state.resetParametersCalls);
    }

    @Test
    void managesPresetsAndPresetXml() throws Exception {
        final FakeSimulatorState state = emptyState();
        final Fixture fixture = fixture(state);
        final Map<String, Object> created = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of(
                        "action",
                        "create",
                        "kind",
                        "input",
                        "name",
                        "Custom Head",
                        "normalization",
                        Map.of("angleMin", -40, "angleMax", 40),
                        "inputs",
                        List.of(Map.of("parameterId", "ParamAngleX", "type", "ANGLE", "weight", 65))));
        assertEquals(true, created.get("ok"), created.toString());
        final CreatePresetRequest createRequest = (CreatePresetRequest) state.captured.get("createPreset");
        assertEquals(PresetKind.INPUT, createRequest.kind());
        assertEquals("Custom Head", createRequest.name());
        assertEquals(40.0, number(createRequest.angleNormalization().max()), 1e-6);
        assertEquals(1, createRequest.inputs().size());

        final Map<String, Object> updated = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of(
                        "action",
                        "update",
                        "kind",
                        "physics_model",
                        "name",
                        "Custom Hair",
                        "vertices",
                        List.of(Map.of("length", 11), Map.of("length", 12))));
        assertEquals(true, updated.get("ok"), updated.toString());
        final CreatePresetRequest updateRequest = (CreatePresetRequest) state.captured.get("updatePreset");
        assertEquals(true, updateRequest.overwrite());
        assertEquals(PresetKind.PHYSICS_MODEL, updateRequest.kind());
        assertEquals(1, updateRequest.vertices().get(0).index());
        assertEquals(11.0, number(updateRequest.vertices().get(0).length()), 1e-6);
        assertEquals(2, updateRequest.vertices().get(1).index());
        assertEquals(12.0, number(updateRequest.vertices().get(1).length()), 1e-6);

        final Map<String, Object> oneStage = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of(
                        "action",
                        "create",
                        "kind",
                        "physics_model",
                        "name",
                        "Short Hair",
                        "vertices",
                        List.of(Map.of("index", 1, "length", 10))));
        assertEquals(true, oneStage.get("ok"), oneStage.toString());
        final CreatePresetRequest oneStageRequest = (CreatePresetRequest) state.captured.get("createPreset");
        assertEquals(1, oneStageRequest.vertices().size());
        assertEquals(10.0, number(oneStageRequest.vertices().get(0).length()), 1e-6);

        final Map<String, Object> renamed = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of("action", "rename", "kind", "pendulum", "name", "Custom Hair", "newName", "Hair B"));
        assertEquals(true, renamed.get("ok"), renamed.toString());
        assertEquals("Hair B", asMap(renamed.get("preset")).get("name"));

        final Map<String, Object> deleted = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of("action", "delete", "kind", "physics_model", "name", "Hair B"));
        assertEquals(true, deleted.get("ok"), deleted.toString());
        assertEquals(true, deleted.get("deleted"));

        final Map<String, Object> listed =
                call(fixture.tools(), McpPhysicsSimulatorTools.PRESETS, Map.of("action", "list"));
        assertEquals(true, listed.get("ok"), listed.toString());
        assertTrue(listed.containsKey("inputPresets"));
        assertTrue(listed.containsKey("pendulumPresets"));

        final Map<String, Object> resetInput =
                call(fixture.tools(), McpPhysicsSimulatorTools.PRESETS, Map.of("action", "reset_input"));
        assertEquals(true, resetInput.get("ok"), resetInput.toString());
        assertEquals(PresetKind.INPUT, state.captured.get("resetPresets"));

        final Map<String, Object> resetPendulum =
                call(fixture.tools(), McpPhysicsSimulatorTools.PRESETS, Map.of("action", "reset_pendulum"));
        assertEquals(true, resetPendulum.get("ok"), resetPendulum.toString());
        assertEquals(PresetKind.PHYSICS_MODEL, state.captured.get("resetPresets"));

        final Map<String, Object> imported = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of("action", "import_xml", "xmlContent", "<presets/>"));
        assertEquals(true, imported.get("ok"), imported.toString());
        assertArrayEquals(
                "<presets/>".getBytes(StandardCharsets.UTF_8), (byte[]) state.captured.get("importPresetsXml"));

        final Map<String, Object> exported =
                call(fixture.tools(), McpPhysicsSimulatorTools.PRESETS, Map.of("action", "export_xml"));
        assertEquals(true, exported.get("ok"), exported.toString());
        assertEquals("<presets/>", exported.get("xmlContent"));

        final String writeGrant = grant(fixture, UserFileMode.WRITE, "xml");
        final Map<String, Object> written = callInSession(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of("action", "export_xml", "grantId", writeGrant));
        assertEquals(true, written.get("ok"), written.toString());
        assertEquals(true, written.get("written"));
        assertEquals("<presets/>", new String(fixture.files().content, StandardCharsets.UTF_8));

        final String readGrant = grant(fixture, UserFileMode.READ, "xml");
        final Map<String, Object> grantedImport = callInSession(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of("action", "import_xml", "grantId", readGrant));
        assertEquals(true, grantedImport.get("ok"), grantedImport.toString());

        final Map<String, Object> applied = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.PRESETS,
                Map.of("action", "apply", "groupId", "Hair", "inputPreset", "Head", "pendulumPreset", "Hair2"));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals("Hair", applied.get("groupId"));
        final ApplyPresetRequest applyRequest = (ApplyPresetRequest) state.captured.get("applyPreset");
        assertEquals("Hair", applyRequest.groupId());
        assertEquals("Head", applyRequest.inputPresetName());
        assertTrue(applyRequest.createIfMissing());
    }

    @Test
    void simulatesAndExchangesPhysicsJson() {
        final FakeSimulatorState state = emptyState();
        state.simulation = new SimulationResult(
                true,
                30,
                240,
                List.of(new SimulatedOutputMetric(
                        "Hair", "ParamHair", 1, "ANGLE", 100.0F, 1.0F, -12.0F, 14.0F, 87.5F)));
        state.adjustment = new OutputAdjustmentResult(
                true,
                OutputAdjustmentAction.BOOST,
                List.of(new AdjustedOutputScale("Hair", "ParamHair", 1, "ANGLE", 1.0F, 34.0F, 98.0F, true)));
        state.jsonExport = new PhysicsSimulatorService.PhysicsJsonExportResult(true, "{\"version\":3}", List.of());
        state.jsonImport = new PhysicsSimulatorService.PhysicsJsonImportResult(
                true, true, List.of(), Map.of("Meta", List.of("gravity clamped")), 120);
        final Fixture fixture = fixture(state);

        final Map<String, Object> simulated = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.SIMULATE,
                Map.of(
                        "action",
                        "simulate",
                        "groupIds",
                        List.of("Hair"),
                        "stepsPerSweep",
                        240,
                        "excitationAmplitude",
                        1.5,
                        "applyToLiveOutputs",
                        false));
        assertEquals(true, simulated.get("ok"), simulated.toString());
        final SimulationRequest simulationRequest = (SimulationRequest) state.captured.get("simulate");
        assertEquals(List.of("Hair"), simulationRequest.groupIds());
        assertEquals(240, simulationRequest.stepsPerSweep());
        assertEquals(1.5, number(simulationRequest.excitationAmplitude()), 1e-6);
        assertFalse(simulationRequest.applyToLiveOutputs());
        assertEquals(240, simulated.get("totalSteps"));
        assertEquals(1, list(simulated.get("outputs")).size());
        assertEquals(
                87.5, number(asMap(element(list(simulated.get("outputs")), 0)).get("maxOutputPercent")), 1e-6);

        for (var entry : Map.of(
                        "boost_output", OutputAdjustmentAction.BOOST,
                        "reduce_output", OutputAdjustmentAction.REDUCE,
                        "fit_output", OutputAdjustmentAction.FIT,
                        "reset_output_scale", OutputAdjustmentAction.RESET_SCALE,
                        "reset_max_output", OutputAdjustmentAction.RESET_MAX_OUTPUT)
                .entrySet()) {
            final Map<String, Object> adjusted = call(
                    fixture.tools(),
                    McpPhysicsSimulatorTools.SIMULATE,
                    Map.of(
                            "action",
                            entry.getKey(),
                            "targetPercent",
                            150,
                            "maxScale",
                            500,
                            "simulateBeforeAdjust",
                            false));
            assertEquals(true, adjusted.get("ok"), adjusted.toString());
            final OutputAdjustmentRequest request = (OutputAdjustmentRequest) state.captured.get("adjustOutputScale");
            assertEquals(entry.getValue(), request.action());
            assertEquals(150.0, number(request.targetPercent()), 1e-6);
            assertEquals(500.0, number(request.maxScale()), 1e-6);
            assertFalse(request.simulateBeforeAdjust());
            assertEquals(1, list(adjusted.get("outputs")).size());
        }

        final Map<String, Object> exported =
                call(fixture.tools(), McpPhysicsSimulatorTools.SIMULATE, Map.of("action", "export_json"));
        assertEquals(true, exported.get("ok"), exported.toString());
        assertEquals("{\"version\":3}", exported.get("jsonContent"));
        assertEquals(true, state.captured.get("exportPhysicsJson"));

        final String writeGrant = grant(fixture, UserFileMode.WRITE, "json");
        final Map<String, Object> writtenJson = callInSession(
                fixture.tools(),
                McpPhysicsSimulatorTools.SIMULATE,
                Map.of("action", "export_json", "grantId", writeGrant, "includeFps", false));
        assertEquals(true, writtenJson.get("ok"), writtenJson.toString());
        assertEquals(false, state.captured.get("exportPhysicsJson"));
        assertEquals("{\"version\":3}", new String(fixture.files().content, StandardCharsets.UTF_8));

        final String readGrant = grant(fixture, UserFileMode.READ, "json");
        final Map<String, Object> importedJson = callInSession(
                fixture.tools(),
                McpPhysicsSimulatorTools.SIMULATE,
                Map.of("action", "import_json", "grantId", readGrant));
        assertEquals(true, importedJson.get("ok"), importedJson.toString());
        assertEquals(true, importedJson.get("imported"));
        assertEquals(120, importedJson.get("settingFps"));
        assertArrayEquals(
                "{\"version\":3}".getBytes(StandardCharsets.UTF_8), (byte[]) state.captured.get("importPhysicsJson"));
    }

    @Test
    void auditsTransientAndReleaseResponseThroughSimulateTool() {
        final FakeSimulatorState state = emptyState();
        state.transientResult = new PhysicsSimulatorService.TransientSimulationResult(
                true,
                60,
                1200,
                true,
                List.of(),
                List.of(new PhysicsSimulatorService.TransientChannelMetric(
                        "sine_1_0hz",
                        "Hair",
                        "ParamHair",
                        1,
                        "ANGLE",
                        1.0F,
                        2.5F,
                        -12.0F,
                        12.0F,
                        0.40F,
                        0.0F,
                        1.2F,
                        0.85F,
                        0.04F,
                        true,
                        true,
                        List.of(0.0F, 5.0F, 12.0F))),
                List.of());
        final Fixture fixture = fixture(state);

        final Map<String, Object> transientResponse = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.SIMULATE,
                Map.of(
                        "action",
                        "audit_transient",
                        "groupIds",
                        List.of("Hair"),
                        "scenarios",
                        List.of("sine_1_0hz"),
                        "maxSaturationTimeRatio",
                        0.04,
                        "maxResidualAfter2sPercent",
                        4.5,
                        "includeTrace",
                        true));
        assertEquals(true, transientResponse.get("ok"), transientResponse.toString());
        assertEquals(true, transientResponse.get("passed"));
        assertEquals(60, transientResponse.get("effectiveFps"));
        assertEquals("transient", transientResponse.get("mode"));
        final PhysicsSimulatorService.TransientSimulationRequest capturedReq =
                (PhysicsSimulatorService.TransientSimulationRequest) state.captured.get("simulateTransient");
        assertFalse(capturedReq.applyToLiveOutputs(), "audit_transient defaults to read-only applyToLiveOutputs=false");
        assertEquals(0.04F, capturedReq.maxSaturationTimeRatio(), 1e-6F);
        assertEquals(4.5F, capturedReq.maxResidualAfter2sPercent(), 1e-6F);
        assertEquals(1, list(transientResponse.get("channels")).size());

        // Release-response action
        state.transientResult = new PhysicsSimulatorService.TransientSimulationResult(
                true,
                60,
                900,
                true,
                List.of(),
                List.of(),
                List.of(new PhysicsSimulatorService.ReleaseResponseMetric(
                        "release_15f",
                        15,
                        "Hair",
                        "ParamAngleX",
                        0.5F,
                        1.8F,
                        4.2F,
                        0.02F,
                        0.01F,
                        0.75F,
                        List.of(0.0F, 1.0F),
                        List.of(0.0F, -1.0F))));
        final Map<String, Object> releaseResponse = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.SIMULATE,
                Map.of("action", "audit_release_response", "scenarios", List.of("release_15f")));
        assertEquals(true, releaseResponse.get("ok"), releaseResponse.toString());
        assertEquals("release_response", releaseResponse.get("mode"));
        assertEquals(1, list(releaseResponse.get("releaseResponses")).size());

        // Budget exceeded when returned traces blow past 240 KiB
        final List<Float> hugeTrace = new ArrayList<>(40000);
        for (int i = 0; i < 40000; i++) {
            hugeTrace.add(0.1234567F);
        }
        state.transientResult = new PhysicsSimulatorService.TransientSimulationResult(
                true,
                60,
                40000,
                true,
                List.of(),
                List.of(new PhysicsSimulatorService.TransientChannelMetric(
                        "sine_1_0hz",
                        "Hair",
                        "ParamHair",
                        1,
                        "ANGLE",
                        1.0F,
                        2.5F,
                        -12.0F,
                        12.0F,
                        0.40F,
                        0.0F,
                        1.2F,
                        0.85F,
                        0.04F,
                        true,
                        true,
                        hugeTrace)),
                List.of());
        final Map<String, Object> overBudget = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.SIMULATE,
                Map.of("action", "audit_transient", "includeTrace", true));
        assertEquals(false, overBudget.get("ok"));
        assertEquals("BUDGET_EXCEEDED", overBudget.get("error"));
    }

    @Test
    void auditTransientUsesStageExecutionAndPropagatesCancellation() throws Exception {
        final FakeSimulatorState state = emptyState();
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> pending = new CompletableFuture<>();
        final java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        state.transientAsyncHandler = req -> {
            started.countDown();
            return pending;
        };
        final Fixture fixture = fixture(state);
        final dev.turboism.plugin.mcp.transport.McpRequestRegistry registry =
                new dev.turboism.plugin.mcp.transport.McpRequestRegistry();
        final java.util.concurrent.atomic.AtomicReference<Map<String, Object>> responseRef =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.atomic.AtomicReference<Throwable> thrown =
                new java.util.concurrent.atomic.AtomicReference<>();
        final Thread worker = new Thread(() -> {
            try (dev.turboism.plugin.mcp.transport.McpRequestRegistry.Scope ignored =
                    registry.enter("session-cancel", "req-transient-1")) {
                responseRef.set(call(
                        fixture.tools(),
                        McpPhysicsSimulatorTools.SIMULATE,
                        Map.of("action", "audit_transient", "scenarios", List.of("sweep_1.0hz"))));
            } catch (Throwable failure) {
                thrown.set(failure);
            }
        });
        worker.start();
        assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS), "simulateTransientAsync started");
        assertFalse(pending.isDone(), "stage future is still pending");
        registry.cancel("session-cancel", "req-transient-1");
        worker.join(5000);
        assertFalse(worker.isAlive(), "worker exited promptly on cancellation");
        assertTrue(pending.isCancelled(), "McpRequestRegistry cancellation cancelled the async stage future");
        assertTrue(
                thrown.get() instanceof java.util.concurrent.CancellationException
                        || (responseRef.get() != null
                                && Boolean.FALSE.equals(responseRef.get().get("ok"))),
                "cancellation resulted in CancellationException or failed MCP response (thrown="
                        + thrown.get()
                        + ", response="
                        + responseRef.get()
                        + ")");
    }

    @Test
    void controlsSimulatorWindowTrackingAndPlaylists() {
        final FakeSimulatorState state = emptyState();
        state.window = new SimulatorWindowState(
                true,
                true,
                SimulatorTab.PLAYLIST,
                "Hair",
                true,
                true,
                false,
                true,
                false,
                true,
                true,
                false,
                120,
                1.25F,
                PreviewMode.POSE_ADJUST,
                true,
                true,
                false,
                FadeType.EASE,
                800,
                5000,
                "p1",
                "item-2");
        state.cursorBindings = List.of(new CursorTrackingBinding("ParamAngleX", CursorAxis.X_REVERSED, 0.5F));
        state.playlists = new PlaylistCatalog(
                true,
                true,
                "p1",
                "g1",
                List.of(new PlaylistEntry(
                        "p1", "Main", List.of(new PlaylistItemEntry("item-1", "Idle", "motion", 2.5F)))),
                List.of(new SceneGroupEntry(
                        "g1", "Group", List.of(new PlaylistItemEntry("item-2", "Wave", "motion", 1.5F)))));
        final Fixture fixture = fixture(state);

        final Map<String, Object> read =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "read_state"));
        assertEquals(true, read.get("ok"), read.toString());
        final Map<String, Object> window = asMap(read.get("windowState"));
        assertEquals(true, window.get("open"));
        assertEquals("playlist", window.get("activeTab"));
        assertEquals("pose_adjust", window.get("previewMode"));
        assertEquals("ease", window.get("fadeType"));
        assertEquals(120, window.get("calculationFps"));

        final Map<String, Object> opened =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "open"));
        assertEquals(true, opened.get("ok"), opened.toString());
        assertEquals(true, asMap(opened.get("windowState")).get("open"));

        final Map<String, Object> closed =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "close"));
        assertEquals(true, closed.get("ok"), closed.toString());
        assertEquals(true, closed.get("closed"));

        final Map<String, Object> configured = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                map(
                        "action", "configure",
                        "physicsEnabled", true,
                        "cursorTrackingEnabled", false,
                        "autoBlinkEnabled", true,
                        "breathEnabled", false,
                        "hitAreaVisible", true,
                        "physicsLogEnabled", false,
                        "angleInterpolationEnabled", true,
                        "autoUpdateMaxOutput", false,
                        "activeTab", "physics",
                        "selectedGroupId", "Hair",
                        "calculationFps", 120,
                        "previewMode", "mode_b",
                        "playbackAction", "toggle_play",
                        "loopEnabled", true,
                        "shuffleEnabled", false,
                        "fadeType", "linear",
                        "fadeDurationMs", 900,
                        "intervalMs", 4000,
                        "selectedPlaylistId", "p1",
                        "selectedSceneItem", "item-1",
                        "triggerRandomPose", true,
                        "resetParametersToDefault", true,
                        "undo", true,
                        "redo", true,
                        "copyOutputRows", true,
                        "pasteOutputRows", true));
        assertEquals(true, configured.get("ok"), configured.toString());
        final WindowControlRequest control = (WindowControlRequest) state.captured.get("configureWindow");
        assertEquals(SimulatorTab.PHYSICS, control.activeTab());
        assertEquals(120, control.calculationFps());
        assertEquals(PreviewMode.MODE_B, control.previewMode());
        assertEquals(PlaybackAction.TOGGLE_PLAY, control.playbackAction());
        assertEquals(FadeType.LINEAR, control.fadeType());
        assertEquals(900, control.fadeDurationMs());
        assertEquals(4000, control.intervalMs());
        assertEquals("Hair", control.selectedGroupId());
        assertEquals(true, control.triggerRandomPose());
        assertEquals(true, control.resetParametersToDefault());
        assertEquals(true, control.copyOutputRows());
        assertEquals(true, control.pasteOutputRows());

        final Map<String, Object> tracking =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "cursor_tracking_read"));
        assertEquals(true, tracking.get("ok"), tracking.toString());
        final Map<String, Object> binding = asMap(element(list(tracking.get("bindings")), 0));
        assertEquals("ParamAngleX", binding.get("parameterId"));
        assertEquals("x_reversed", binding.get("axis"));

        final Map<String, Object> trackingWrite = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                Map.of(
                        "action",
                        "cursor_tracking_write",
                        "bindings",
                        List.of(
                                Map.of("parameterId", "ParamAngleY", "axis", "y", "weight", 0.75),
                                Map.of("parameterId", "ParamAngleX", "axis", "X", "weight", 1.0))));
        assertEquals(true, trackingWrite.get("ok"), trackingWrite.toString());
        @SuppressWarnings("unchecked")
        final List<CursorTrackingBinding> replaced =
                (List<CursorTrackingBinding>) state.captured.get("replaceCursorTrackingSettings");
        assertEquals(2, replaced.size());
        assertEquals(CursorAxis.Y, replaced.get(0).axis());
        assertEquals(0.75, number(replaced.get(0).weight()), 1e-6);
        assertEquals(CursorAxis.X, replaced.get(1).axis());

        final Map<String, Object> playlists =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "playlists_read"));
        assertEquals(true, playlists.get("ok"), playlists.toString());
        final Map<String, Object> catalog = asMap(playlists.get("playlists"));
        assertEquals(true, catalog.get("animationLinked"));
        assertEquals(1, list(catalog.get("playlists")).size());
        assertEquals(1, list(catalog.get("sceneGroups")).size());

        final Map<String, Object> managed = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                Map.of(
                        "action",
                        "playlists_manage",
                        "mutation",
                        "rename_playlist",
                        "targetId",
                        "p1",
                        "newName",
                        "Renamed",
                        "itemIndex",
                        2));
        assertEquals(true, managed.get("ok"), managed.toString());
        final PlaylistMutationRequest mutation = (PlaylistMutationRequest) state.captured.get("managePlaylists");
        assertEquals(PlaylistMutationAction.RENAME_PLAYLIST, mutation.action());
        assertEquals("p1", mutation.targetId());
        assertEquals("Renamed", mutation.newName());
        assertEquals(2, mutation.itemIndex());
    }

    @Test
    void serializesBlendItemsAndHandlesExtendedPlaylistMutationsAndRandomPose() {
        final FakeSimulatorState state = emptyState();
        state.playlists = new PlaylistCatalog(
                true,
                true,
                "p1",
                "sg1",
                List.of(new PlaylistEntry("p1", "Main", List.of(new PlaylistItemEntry("s1", "Idle", "scene", 2.5F)))),
                List.of(new SceneGroupEntry(
                        "sg1",
                        "Blend",
                        List.of(new PlaylistItemEntry("s1", "Idle", "scene", 2.5F)),
                        List.of(new SceneGroupItemEntry("s1", "Idle", SceneGroupBlendMode.ADDITIVE, 0.75F, 2.5F)))));
        state.randomPose = new RandomPoseCatalog(
                true,
                1,
                List.of(
                        new RandomPosePresetEntry(0, List.of(), List.of(), 0),
                        new RandomPosePresetEntry(
                                1,
                                List.of(new RandomPoseParameterEntry("ParamAngleX", true)),
                                List.of(new RandomPoseGroupEntry("GroupHead", true)),
                                16)));
        state.randomizedParameters = List.of("ParamAngleX");
        final Fixture fixture = fixture(state);

        final Map<String, Object> readPlaylists =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "playlists_read"));
        assertEquals(true, readPlaylists.get("ok"), readPlaylists.toString());
        final Map<String, Object> sg =
                asMap(element(list(asMap(readPlaylists.get("playlists")).get("sceneGroups")), 0));
        final Map<String, Object> blendItem = asMap(element(list(sg.get("blendItems")), 0));
        assertEquals("s1", blendItem.get("sceneId"));
        assertEquals("Idle", blendItem.get("sceneName"));
        assertEquals("additive", blendItem.get("blendMode"));
        assertEquals(0.75, number(blendItem.get("weight")), 1e-6);
        assertEquals(2.5, number(blendItem.get("durationSeconds")), 1e-6);

        final Map<String, Object> addGroupItem = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                Map.of(
                        "action", "playlists_manage",
                        "mutation", "add_scene_group_item",
                        "targetId", "sg1",
                        "itemId", "s1",
                        "blendMode", "additive",
                        "weight", 0.6));
        assertEquals(true, addGroupItem.get("ok"), addGroupItem.toString());
        final PlaylistMutationRequest addReq = (PlaylistMutationRequest) state.captured.get("managePlaylists");
        assertEquals(PlaylistMutationAction.ADD_SCENE_GROUP_ITEM, addReq.action());
        assertEquals(SceneGroupBlendMode.ADDITIVE, addReq.blendMode());
        assertEquals(0.6F, addReq.weight(), 1e-6F);

        final Map<String, Object> reorder = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                Map.of(
                        "action", "playlists_manage",
                        "mutation", "reorder_scene_group_item",
                        "targetId", "sg1",
                        "itemIndex", 1,
                        "targetIndex", 0));
        assertEquals(true, reorder.get("ok"), reorder.toString());
        final PlaylistMutationRequest reorderReq = (PlaylistMutationRequest) state.captured.get("managePlaylists");
        assertEquals(PlaylistMutationAction.REORDER_SCENE_GROUP_ITEM, reorderReq.action());
        assertEquals(1, reorderReq.itemIndex());
        assertEquals(0, reorderReq.targetIndex());

        final Map<String, Object> rpRead =
                call(fixture.tools(), McpPhysicsSimulatorTools.WINDOW, Map.of("action", "random_pose_read"));
        assertEquals(true, rpRead.get("ok"), rpRead.toString());
        final Map<String, Object> rpCatalog = asMap(rpRead.get("randomPose"));
        assertEquals(true, rpCatalog.get("available"));
        assertEquals(1, rpCatalog.get("currentIndex"));
        assertEquals(2, list(rpCatalog.get("presets")).size());

        final Map<String, Object> rpWrite = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                Map.of(
                        "action",
                        "random_pose_write",
                        "currentIndex",
                        1,
                        "presetIndex",
                        1,
                        "parameters",
                        List.of(Map.of("parameterId", "ParamAngleX", "enabled", false)),
                        "groups",
                        List.of(Map.of("groupId", "GroupHead", "expanded", true))));
        assertEquals(true, rpWrite.get("ok"), rpWrite.toString());
        final RandomPoseUpdateRequest rpReq = (RandomPoseUpdateRequest) state.captured.get("updateRandomPoseConfig");
        assertEquals(1, rpReq.currentIndex());
        assertEquals(1, rpReq.presetIndex());
        assertEquals(false, rpReq.parameters().get(0).enabled());
        assertEquals(true, rpReq.groups().get(0).expanded());

        final Map<String, Object> rpExec = call(
                fixture.tools(),
                McpPhysicsSimulatorTools.WINDOW,
                Map.of("action", "random_pose_execute", "presetIndex", 1));
        assertEquals(true, rpExec.get("ok"), rpExec.toString());
        assertEquals(1, state.captured.get("executeRandomPose"));
        assertEquals(List.of("ParamAngleX"), list(rpExec.get("randomizedParameters")));
    }

    @Test
    void prependsRootAnchorForMovingOnlyPendulumPresetsAndMapsLegacyInputs() {
        final List<PhysicsSettings.PendulumVertex> chain = McpPhysicsDomain.fromPresetVertices(List.of(
                new PendulumPresetVertex(1, 0.0F, 10.0F, 0.95F, 0.9F, 1.0F, 10.0F),
                new PendulumPresetVertex(2, 0.0F, 20.0F, 0.92F, 0.9F, 1.0F, 10.0F),
                new PendulumPresetVertex(3, 0.0F, 28.0F, 0.9F, 0.9F, 0.85F, 8.0F)));
        assertEquals(4, chain.size());
        assertEquals(0.0, number(chain.get(0).length()), 1e-6);
        assertEquals(10.0, number(chain.get(1).length()), 1e-6);
        assertEquals(10.0, number(chain.get(2).length()), 1e-6);
        assertEquals(8.0, number(chain.get(3).length()), 1e-6);
        assertEquals(28.0, number(chain.get(3).y()), 1e-6);

        final List<PhysicsSettings.InputBinding> mapped = McpPhysicsDomain.fromPresetInputs(
                List.of(new InputPresetEntry("PARAM_BODY_ANGLE_X", "X", 60.0F, false)),
                java.util.Set.of("ParamAngleX", "ParamBodyAngleX"));
        assertEquals("ParamBodyAngleX", mapped.get(0).parameterId().value());

        final FakeSimulatorState legacyState = emptyState();
        legacyState.groups.add(group(
                "LegacyBroken",
                "LegacyBroken",
                true,
                List.of(),
                List.of(
                        new PhysicsSettings.PendulumVertex(0, 0, 0, 0, 1, 0),
                        new PhysicsSettings.PendulumVertex(0, 0, 0.9F, 0.9F, 1, 0))));
        final Fixture legacyFixture = fixture(legacyState);
        final Map<String, Object> upserted = call(
                legacyFixture.tools(),
                McpPhysicsDomain.APPLY,
                Map.of(
                        "mode",
                        "upsert",
                        "groups",
                        List.of(groupArgs(
                                "Fresh", "Fresh", List.of(), List.of(), List.of(Map.of(), Map.of("length", 8))))));
        assertEquals(true, upserted.get("ok"), upserted.toString());
        assertTrue(movingLength(legacyFixture.state(), "LegacyBroken") > 0.0);
    }

    @Test
    void defaultReadDoesNotRequireSimulatorProvider() {
        final Fixture fixture = fixture(stateWithTwoVertices(), false);
        final Map<String, Object> read = call(fixture.tools(), McpPhysicsDomain.READ, Map.of());
        assertEquals(true, read.get("ok"), read.toString());
        assertEquals(1, read.get("groupCount"));
    }

    private static Map<String, Object> call(
            final McpToolCatalog tools, final String name, final Map<String, Object> args) {
        return call(tools, name, args, false);
    }

    private static Map<String, Object> call(
            final McpToolCatalog tools, final String name, final Map<String, Object> args, final boolean inSession) {
        final Map<String, Object> envelope = inSession
                ? McpRequestRegistry.inSession(SESSION, () -> tools.call(name, args))
                : tools.call(name, args);
        return asMap(envelope.get("structuredContent"));
    }

    private static Map<String, Object> callInSession(
            final McpToolCatalog tools, final String name, final Map<String, Object> args) {
        return call(tools, name, args, true);
    }

    private static String grant(final Fixture fixture, final UserFileMode mode, final String extension) {
        final Map<String, Object> granted = callInSession(
                fixture.grants(),
                McpFileGrantDomain.REQUEST,
                Map.of(
                        "operationId",
                        UUID.randomUUID().toString(),
                        "purpose",
                        "Physics payload",
                        "mode",
                        mode.name(),
                        "allowedExtensions",
                        List.of(extension)));
        assertNotNull(granted.get("grantId"), granted.toString());
        return (String) granted.get("grantId");
    }

    private static Fixture fixture(final FakeSimulatorState state) {
        return fixture(state, true);
    }

    private static Fixture fixture(final FakeSimulatorState state, final boolean simulatorProvider) {
        final FakeFiles files = new FakeFiles();
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final McpFileGrantDomain grants = new McpFileGrantDomain(files, execution);
        final PhysicsSimulatorService simulator = simulator(state);
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, arguments) -> {
                    if (!method.getName().equals("physicsSimulator")) {
                        throw new AssertionError(method.getName());
                    }
                    if (!simulatorProvider) {
                        throw new AssertionError("physics simulator must not be touched");
                    }
                    return simulator;
                });
        final CubismModel model = model(state);
        final McpPhysicsDomain domain = new McpPhysicsDomain(
                facade, files, grants, execution, () -> new McpStoredAuthoringDomain.Context(model, STATE));
        return new Fixture(domain.tools(), grants.tools(), files, state);
    }

    private static PhysicsSimulatorService simulator(final FakeSimulatorState state) {
        return (PhysicsSimulatorService) Proxy.newProxyInstance(
                PhysicsSimulatorService.class.getClassLoader(),
                new Class<?>[] {PhysicsSimulatorService.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "listPresets" -> state.presets;
                    case "createPreset" -> {
                        final CreatePresetRequest request = (CreatePresetRequest) arguments[0];
                        state.captured.put("createPreset", request);
                        yield entryOf(request);
                    }
                    case "updatePreset" -> {
                        final CreatePresetRequest request = (CreatePresetRequest) arguments[0];
                        state.captured.put("updatePreset", request);
                        yield entryOf(request);
                    }
                    case "renamePreset" ->
                        new PresetEntry(
                                "renamed",
                                (String) arguments[2],
                                (String) arguments[2],
                                "",
                                (PresetKind) arguments[0],
                                false,
                                null,
                                null,
                                List.of(),
                                List.of());
                    case "deletePreset" -> {
                        state.captured.put("deletePreset", arguments[1]);
                        yield true;
                    }
                    case "importPresetsXml" -> {
                        state.captured.put("importPresetsXml", arguments[0]);
                        yield state.presets;
                    }
                    case "exportPresetsXml" -> state.exportXml;
                    case "resetPresets" -> {
                        state.captured.put("resetPresets", arguments[0]);
                        yield state.presets;
                    }
                    case "applyPreset" -> {
                        state.captured.put("applyPreset", arguments[0]);
                        yield physics(state);
                    }
                    case "simulate" -> {
                        state.captured.put("simulate", arguments[0]);
                        yield state.simulation;
                    }
                    case "simulateTransient" -> {
                        state.captured.put("simulateTransient", arguments[0]);
                        yield state.transientResult;
                    }
                    case "simulateTransientAsync" -> {
                        state.captured.put("simulateTransient", arguments[0]);
                        if (state.transientAsyncHandler != null) {
                            yield state.transientAsyncHandler.apply(
                                    (PhysicsSimulatorService.TransientSimulationRequest) arguments[0]);
                        }
                        yield java.util.concurrent.CompletableFuture.completedFuture(state.transientResult);
                    }
                    case "adjustOutputScale" -> {
                        state.captured.put("adjustOutputScale", arguments[0]);
                        yield state.adjustment;
                    }
                    case "importPhysicsJson" -> {
                        state.captured.put("importPhysicsJson", arguments[0]);
                        yield state.jsonImport;
                    }
                    case "exportPhysicsJson" -> {
                        state.captured.put("exportPhysicsJson", arguments[0]);
                        yield state.jsonExport;
                    }
                    case "resetCalculationFps" -> {
                        state.resetFpsCalls++;
                        yield state.resetFps;
                    }
                    case "cursorTrackingSettings" -> state.cursorBindings;
                    case "replaceCursorTrackingSettings" -> {
                        state.captured.put("replaceCursorTrackingSettings", arguments[0]);
                        yield arguments[0];
                    }
                    case "resetParametersToDefault" -> {
                        state.resetParametersCalls++;
                        yield null;
                    }
                    case "cleanInvalidParameters" -> {
                        state.cleanInvalidCalls++;
                        yield state.cleanedCount;
                    }
                    case "windowState" -> state.window;
                    case "openWindow" -> state.window;
                    case "closeWindow" -> true;
                    case "configureWindow" -> {
                        state.captured.put("configureWindow", arguments[0]);
                        yield state.window;
                    }
                    case "playlists" -> state.playlists;
                    case "managePlaylists" -> {
                        state.captured.put("managePlaylists", arguments[0]);
                        yield state.playlists;
                    }
                    case "randomPoseConfig" -> state.randomPose;
                    case "updateRandomPoseConfig" -> {
                        state.captured.put("updateRandomPoseConfig", arguments[0]);
                        yield state.randomPose;
                    }
                    case "executeRandomPose" -> {
                        state.captured.put("executeRandomPose", arguments[0]);
                        yield state.randomizedParameters;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PresetEntry entryOf(final CreatePresetRequest request) {
        return new PresetEntry(
                "key:" + request.name(),
                request.name(),
                request.name(),
                "",
                request.kind(),
                false,
                request.positionNormalization(),
                request.angleNormalization(),
                request.inputs(),
                request.vertices());
    }

    private static CubismModel model(final FakeSimulatorState state) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "physicsSettings" -> physics(state);
                    case "replacePhysicsSettings" -> {
                        final PhysicsSettings.DocumentSpec spec = (PhysicsSettings.DocumentSpec) arguments[0];
                        state.groups.clear();
                        state.groups.addAll(spec.groups());
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PhysicsSettings physics(final FakeSimulatorState state) {
        return new PhysicsSettings() {
            @Override
            public float gravityX() {
                return 0F;
            }

            @Override
            public float gravityY() {
                return -1F;
            }

            @Override
            public float windX() {
                return 0F;
            }

            @Override
            public float windY() {
                return 0F;
            }

            @Override
            public Integer settingFps() {
                return 60;
            }

            @Override
            public List<PhysicsSettingsSource> sources() {
                return state.groups.stream()
                        .map(group -> (PhysicsSettingsSource) new PhysicsSettingsSource() {
                            @Override
                            public String id() {
                                return group.id();
                            }

                            @Override
                            public String name() {
                                return group.name();
                            }

                            @Override
                            public boolean enabled() {
                                return group.enabled();
                            }

                            @Override
                            public float totalAngle() {
                                return 0F;
                            }

                            @Override
                            public int inputCount() {
                                return group.inputs().size();
                            }

                            @Override
                            public int outputCount() {
                                return group.outputs().size();
                            }

                            @Override
                            public int vertexCount() {
                                return group.vertices().size();
                            }

                            @Override
                            public List<PhysicsSettings.InputBinding> inputs() {
                                return group.inputs();
                            }

                            @Override
                            public List<PhysicsSettings.OutputBinding> outputs() {
                                return group.outputs();
                            }

                            @Override
                            public List<PhysicsSettings.PendulumVertex> vertices() {
                                return group.vertices();
                            }
                        })
                        .toList();
            }
        };
    }

    private static FakeSimulatorState emptyState() {
        return new FakeSimulatorState();
    }

    private static FakeSimulatorState stateWithTwoVertices() {
        final FakeSimulatorState state = new FakeSimulatorState();
        state.groups.add(group(
                "PhysicsSetting1",
                "HairFront",
                true,
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("ParamHairFront"), 1, "Angle", 100, false, 12, 0, 0)),
                List.of(
                        new PhysicsSettings.PendulumVertex(0, 0, 0, 0, 1, 0),
                        new PhysicsSettings.PendulumVertex(0, 10, 0.9F, 0.9F, 1, 10))));
        return state;
    }

    private static PhysicsSettings.GroupSpec group(
            final String id,
            final String name,
            final boolean enabled,
            final List<PhysicsSettings.OutputBinding> outputs,
            final List<PhysicsSettings.PendulumVertex> vertices) {
        return new PhysicsSettings.GroupSpec(id, name, enabled, -10, 0, 10, -10, 0, 10, List.of(), outputs, vertices);
    }

    private static PhysicsSettings.OutputBinding output(final String parameterId, final String type) {
        return new PhysicsSettings.OutputBinding(new ParameterId(parameterId), 1, type, 100, false, 1, 0, 0);
    }

    private static List<PhysicsSettings.PendulumVertex> twoVertices() {
        return List.of(
                new PhysicsSettings.PendulumVertex(0, 0, 0, 0, 1, 0),
                new PhysicsSettings.PendulumVertex(0, 10, 0.9F, 0.9F, 1, 10));
    }

    private static Map<String, Object> groupArgs(
            final String id,
            final String name,
            final List<Map<String, Object>> inputs,
            final List<Map<String, Object>> outputs,
            final List<Map<String, Object>> vertices) {
        return map(
                "id", id,
                "name", name,
                "inputs", inputs,
                "outputs", outputs,
                "vertices", vertices);
    }

    private static PhysicsSettings.GroupSpec groupById(final FakeSimulatorState state, final String id) {
        return state.groups.stream()
                .filter(group -> group.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static List<String> ids(final FakeSimulatorState state) {
        return state.groups.stream().map(PhysicsSettings.GroupSpec::id).toList();
    }

    private static double movingLength(final FakeSimulatorState state, final String groupId) {
        return movingLength(state, groupId, 0);
    }

    private static double movingLength(final FakeSimulatorState state, final String groupId, final int movingIndex) {
        return state.groups.stream()
                .filter(group -> group.id().equals(groupId))
                .findFirst()
                .map(group -> number(group.vertices().get(movingIndex + 1).length()))
                .orElseThrow();
    }

    private static Map<String, Object> firstGroup(final Map<String, Object> payload) {
        return asMap(element(list(payload.get("groups")), 0));
    }

    private static Map<String, Object> map(final Object... pairs) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            result.put((String) pairs[index], pairs[index + 1]);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(final Object raw) {
        return (Map<String, Object>) raw;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(final Object raw) {
        return (List<Object>) raw;
    }

    private static Object element(final List<Object> values, final int index) {
        return values.get(index);
    }

    private static double number(final Object raw) {
        return ((Number) raw).doubleValue();
    }

    private record Fixture(McpToolCatalog tools, McpToolCatalog grants, FakeFiles files, FakeSimulatorState state) {}

    private static final class FakeSimulatorState {
        final List<PhysicsSettings.GroupSpec> groups = new ArrayList<>();
        final Map<String, Object> captured = new LinkedHashMap<>();
        PresetCatalog presets = new PresetCatalog(false, List.of(), List.of());
        SimulationResult simulation = new SimulationResult(true, 30, 240, List.of());
        PhysicsSimulatorService.TransientSimulationResult transientResult =
                new PhysicsSimulatorService.TransientSimulationResult(
                        true, 60, 0, true, List.of(), List.of(), List.of());
        OutputAdjustmentResult adjustment = new OutputAdjustmentResult(false, OutputAdjustmentAction.BOOST, List.of());
        PhysicsSimulatorService.PhysicsJsonExportResult jsonExport =
                new PhysicsSimulatorService.PhysicsJsonExportResult(true, "{}", List.of());
        PhysicsSimulatorService.PhysicsJsonImportResult jsonImport =
                new PhysicsSimulatorService.PhysicsJsonImportResult(true, true, List.of(), Map.of(), 60);
        byte[] exportXml = "<presets/>".getBytes(StandardCharsets.UTF_8);
        SimulatorWindowState window = SimulatorWindowState.closed(true);
        PlaylistCatalog playlists = new PlaylistCatalog(true, false, "", "", List.of(), List.of());
        RandomPoseCatalog randomPose = new RandomPoseCatalog(true, 0, List.of());
        List<String> randomizedParameters = List.of();
        List<CursorTrackingBinding> cursorBindings = List.of();
        int cleanedCount = 1;
        int resetFps = 60;
        int cleanInvalidCalls;
        int resetFpsCalls;
        int resetParametersCalls;
        java.util.function.Function<
                        PhysicsSimulatorService.TransientSimulationRequest,
                        CompletionStage<PhysicsSimulatorService.TransientSimulationResult>>
                transientAsyncHandler;
    }

    private static final class FakeFiles implements UserFileAccessService {
        byte[] content = new byte[0];

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            final UserFileHandle handle = new UserFileHandle() {
                private UserFileHandleState state = UserFileHandleState.ACTIVE;
                private UserFileMode mode = request.mode();

                @Override
                public String id() {
                    return "handle-" + request.id();
                }

                @Override
                public String displayName() {
                    return "physics." + request.allowedExtensions().get(0);
                }

                @Override
                public UserFileMode mode() {
                    return mode;
                }

                @Override
                public UserFileLifetime lifetime() {
                    return request.lifetime();
                }

                @Override
                public UserFileHandleState state() {
                    return state;
                }

                @Override
                public void revoke() {
                    state = UserFileHandleState.REVOKED;
                }

                @Override
                public void close() {
                    state = UserFileHandleState.CLOSED;
                }
            };
            return CompletableFuture.completedFuture(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(content), Optional.empty(), false));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String text) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(final UserFileHandle handle, final byte[] bytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomicBounded(
                final UserFileHandle handle, final byte[] bytes, final int maxBytes) {
            content = bytes.clone();
            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
        }
    }
}

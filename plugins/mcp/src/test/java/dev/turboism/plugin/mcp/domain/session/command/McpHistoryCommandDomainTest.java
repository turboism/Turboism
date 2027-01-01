package dev.turboism.plugin.mcp.domain.session.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryParameterCoordinate;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class McpHistoryCommandDomainTest {

    @Test
    void readsImmutableHistoryAndCommandInventories() {
        final FakeHistory history = new FakeHistory(snapshot(7, 11, 1, 3));
        final FakeCommands commands = new FakeCommands(Set.of(EditorCommand.SAVE, EditorCommand.UNDO));
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(history, commands);

        final McpHistoryCommandDomain.ResourceReadResult historyResult =
                domain.read(McpHistoryCommandDomain.HISTORY_RESOURCE);
        assertEquals("AVAILABLE", historyResult.content().get("availability"));
        assertEquals(7L, historyResult.content().get("generation"));
        assertEquals(11L, historyResult.content().get("revision"));
        assertEquals(3, ((List<?>) historyResult.content().get("entries")).size());
        assertThrows(
                UnsupportedOperationException.class,
                () -> historyResult.content().put("x", "y"));

        final McpHistoryCommandDomain.ResourceReadResult commandResult =
                domain.read(McpHistoryCommandDomain.EDITOR_COMMANDS_RESOURCE);
        assertEquals(
                List.of(EditorCommand.SAVE.id(), EditorCommand.UNDO.id()),
                commandResult.content().get("availableDirectCommands"));
        final List<?> contracts = (List<?>) commandResult.content().get("typedContracts");
        assertFalse(contracts.isEmpty(), "typedContracts must not be empty");
        assertEquals(
                McpParameterizedCommandRegistry.defaultRegistry()
                        .typedContracts()
                        .size(),
                contracts.size());
        final List<?> nonHeadlessUiCommands = (List<?>) commandResult.content().get("nonHeadlessUiCommands");
        assertFalse(nonHeadlessUiCommands.isEmpty(), "nonHeadlessUiCommands must not be empty");
        assertEquals(McpParameterizedCommandRegistry.NON_HEADLESS_UI_COMMANDS.size(), nonHeadlessUiCommands.size());
        assertFalse(Json.stringify(commandResult.content()).contains("EditorFileCommandRequest"));
        assertFalse(Json.stringify(commandResult.content()).contains("\"path\""));
    }

    @Test
    void historyReadToolReturnsTheCurrentImmutableSnapshot() {
        final McpHistoryCommandDomain domain =
                new McpHistoryCommandDomain(new FakeHistory(snapshot(3, 4, 2, 5)), EditorCommandService.unavailable());

        final McpHistoryCommandDomain.ToolCallResult read = domain.call(McpHistoryCommandDomain.HISTORY_READ, Map.of());

        assertFalse(read.isError());
        assertEquals(Boolean.TRUE, read.structuredContent().get("ok"));
        final Map<String, Object> projected = object(read.structuredContent().get("snapshot"));
        assertEquals("AVAILABLE", projected.get("availability"));
        assertEquals(3L, projected.get("generation"));
        assertEquals(4L, projected.get("revision"));
        assertEquals(5, ((List<?>) projected.get("entries")).size());
        final Map<String, Object> firstEntry = object(((List<?>) projected.get("entries")).get(0));
        final Map<String, Object> detail = object(firstEntry.get("detail"));
        assertEquals("LABEL_ONLY", detail.get("detailLevel"));
        assertEquals("history.detail.label-only", detail.get("degradationCode"));
        assertEquals("HOST_UNATTRIBUTED", object(detail.get("origin")).get("kind"));
    }

    @Test
    void historyReadSerializesEverySemanticDtoRecursively() {
        final HistoryEntryDetail child = HistoryEntryDetail.labelOnly("Child");
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Set angle",
                dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism("fixture-plugin", "operation-1"),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face shadow"))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("multiplyColor"),
                        Optional.of("#ffffff"),
                        Optional.of("#66ccff"),
                        new HistoryEditContext(
                                HistoryEditContext.Kind.KEYFORM,
                                Optional.of("form-1"),
                                List.of(new HistoryParameterCoordinate(
                                        new HistoryTarget(
                                                "PARAMETER", Optional.of("ParamAngleX"), Optional.of("Angle X")),
                                        "30"))))),
                Optional.of(new HistoryGroup(Optional.of("group-1"), 2, List.of(child), true)),
                Optional.of("history.detail.fixture-partial"));
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Set angle",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("entry-semantic")),
                Optional.of("transaction-semantic"),
                detail);
        final HistorySnapshot snapshot =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 3, 4, 1, List.of(entry), true, false);
        final McpHistoryCommandDomain.ToolCallResult read = new McpHistoryCommandDomain(
                        new FakeHistory(snapshot), EditorCommandService.unavailable())
                .call(McpHistoryCommandDomain.HISTORY_READ, Map.of());

        final Map<String, Object> projected = object(read.structuredContent().get("snapshot"));
        final Map<String, Object> projectedEntry = object(((List<?>) projected.get("entries")).get(0));
        final Map<String, Object> projectedDetail = object(projectedEntry.get("detail"));
        assertEquals("transaction-semantic", projectedEntry.get("transactionId"));
        assertEquals("Set angle", projectedDetail.get("summary"));
        assertEquals("TURBOISM", object(projectedDetail.get("origin")).get("kind"));
        assertEquals(
                "ArtMesh1",
                object(((List<?>) projectedDetail.get("targets")).get(0)).get("id"));
        assertEquals(
                "SET", object(((List<?>) projectedDetail.get("changes")).get(0)).get("operation"));
        final Map<String, Object> projectedChange = object(((List<?>) projectedDetail.get("changes")).get(0));
        final Map<String, Object> context = object(projectedChange.get("context"));
        assertEquals("KEYFORM", context.get("kind"));
        assertEquals("form-1", context.get("formId"));
        final Map<String, Object> coordinate = object(((List<?>) context.get("coordinates")).get(0));
        assertEquals("30", coordinate.get("value"));
        assertEquals("ParamAngleX", object(coordinate.get("parameter")).get("id"));
        final Map<String, Object> group = object(projectedDetail.get("group"));
        assertEquals(2, group.get("observedChildCount"));
        assertEquals("group-1", group.get("groupId"));
        assertEquals("Child", object(((List<?>) group.get("children")).get(0)).get("summary"));
    }

    @Test
    void historyReadToolSerializesMoveChangeAcceptedByOutputSchema() {
        final HistoryChange move = new HistoryChange(
                HistoryChange.Operation.MOVE,
                Optional.of(0),
                Optional.of("vertexPositions"),
                Optional.of("0,0"),
                Optional.of("1,2"),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Move face",
                dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("fixture-plugin", "mesh.move"),
                List.of(new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"))),
                List.of(move),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Move face",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("move-entry")),
                Optional.of("move-transaction"),
                detail);
        final McpToolCatalog tools = new McpHistoryCommandDomain(
                        new FakeHistory(new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 3, 4, 1, List.of(entry), true, false)),
                        EditorCommandService.unavailable())
                .tools();

        final Map<String, Object> envelope = tools.call(McpHistoryCommandDomain.HISTORY_READ, Map.of());

        assertFalse((Boolean) envelope.get("isError"));
        final Map<String, Object> structured = object(envelope.get("structuredContent"));
        assertEquals(Boolean.TRUE, structured.get("ok"));
        final Map<String, Object> snapshot = object(structured.get("snapshot"));
        final Map<String, Object> projectedEntry = object(((List<?>) snapshot.get("entries")).get(0));
        final Map<String, Object> projectedDetail = object(projectedEntry.get("detail"));
        assertEquals(
                "MOVE",
                object(((List<?>) projectedDetail.get("changes")).get(0)).get("operation"));
    }

    @Test
    void historyReadSerializesTypedRelationEndpointsWithoutStringEncoding() {
        final HistoryTarget child = new HistoryTarget("ART_MESH", Optional.of("ArtMesh1"), Optional.of("Face"));
        final HistoryTarget beforeParent = new HistoryTarget("PART", Optional.of("PartA"), Optional.of("Part A"));
        final HistoryTarget afterParent = new HistoryTarget("PART", Optional.of("PartB"), Optional.of("Part B"));
        final HistoryRelationChange relation = new HistoryRelationChange(
                HistoryRelationChange.Kind.PART_MEMBERSHIP,
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(beforeParent)),
                new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(afterParent)));
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                "Move face to Part B",
                dev.turboism.sdk.cubism.history.HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("fixture-plugin", "relation.move"),
                List.of(child),
                List.of(change),
                Optional.empty(),
                Optional.empty());
        final HistoryEntry entry = new HistoryEntry(
                0,
                "Move face",
                true,
                Optional.empty(),
                Optional.of(new HistoryEntryId("relation-entry")),
                Optional.of("relation-transaction"),
                detail);
        final HistorySnapshot snapshot =
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 3, 4, 1, List.of(entry), true, false);

        final McpHistoryCommandDomain.ToolCallResult read = new McpHistoryCommandDomain(
                        new FakeHistory(snapshot), EditorCommandService.unavailable())
                .call(McpHistoryCommandDomain.HISTORY_READ, Map.of());
        final Map<String, Object> projected = object(read.structuredContent().get("snapshot"));
        final Map<String, Object> projectedEntry = object(((List<?>) projected.get("entries")).get(0));
        final Map<String, Object> projectedDetail = object(projectedEntry.get("detail"));
        final Map<String, Object> projectedChange = object(((List<?>) projectedDetail.get("changes")).get(0));
        final Map<String, Object> projectedRelation = object(projectedChange.get("relation"));

        assertEquals("PART_MEMBERSHIP", projectedRelation.get("kind"));
        assertEquals("TARGET", object(projectedRelation.get("before")).get("state"));
        assertEquals(
                "PartA",
                object(object(projectedRelation.get("before")).get("target")).get("id"));
        assertEquals(
                "PartB",
                object(object(projectedRelation.get("after")).get("target")).get("id"));
        assertEquals(null, projectedChange.get("property"));
        assertEquals(null, projectedChange.get("before"));
        assertEquals(null, projectedChange.get("after"));
        assertFalse(Json.stringify(read.structuredContent()).contains("TARGET#"));
    }

    @Test
    void rejectsStaleHistoryBeforeCallingHostAndTranslatesExplicitUndoRedo() {
        final FakeHistory history = new FakeHistory(snapshot(3, 4, 2, 5));
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(history, EditorCommandService.unavailable());

        final McpHistoryCommandDomain.ToolCallResult stale = domain.call(
                McpHistoryCommandDomain.HISTORY_UNDO,
                Map.of("expectedGeneration", 2L, "expectedRevision", 4L, "steps", 1));
        assertFalse(stale.isError());
        assertEquals(Boolean.FALSE, stale.structuredContent().get("ok"));
        assertEquals("REJECTED_STALE", stale.structuredContent().get("outcome"));
        assertEquals(0, history.moves.size());

        final McpHistoryCommandDomain.ToolCallResult undo = domain.call(
                McpHistoryCommandDomain.HISTORY_UNDO,
                Map.of("expectedGeneration", 3L, "expectedRevision", 4L, "steps", 2));
        assertFalse(undo.isError());
        assertEquals(new Move(3, 4, 0), history.moves.get(0));

        history.current = snapshot(3, 5, 1, 5);
        final McpHistoryCommandDomain.ToolCallResult redo = domain.call(
                McpHistoryCommandDomain.HISTORY_REDO,
                Map.of("expectedGeneration", 3L, "expectedRevision", 5L, "steps", 9));
        assertFalse(redo.isError());
        assertEquals(new Move(3, 5, 5), history.moves.get(1));
    }

    @Test
    void requiresPreconditionsForEveryHistoryOperation() {
        final FakeHistory history = new FakeHistory(snapshot(3, 4, 2, 5));
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(history, EditorCommandService.unavailable());

        final McpHistoryCommandDomain.ToolCallResult result =
                domain.call(McpHistoryCommandDomain.HISTORY_UNDO, Map.of("expectedGeneration", 3L, "steps", 1));

        assertTrue(result.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(result));
        assertEquals(0, history.moves.size());
    }

    @Test
    void rechecksDirectAvailabilityAndExecutesExactTypedRequests() {
        final FakeCommands commands = new FakeCommands(Set.of(EditorCommand.SAVE));
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(CubismHistory.unavailable(), commands);

        final McpHistoryCommandDomain.ToolCallResult unavailable = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "direct", "commandId", EditorCommand.UNDO.id()));
        assertFalse(unavailable.isError());
        assertEquals(Boolean.FALSE, unavailable.structuredContent().get("ok"));
        assertEquals("UNAVAILABLE", unavailable.structuredContent().get("status"));
        assertEquals(0, commands.directExecutions.size());

        final McpHistoryCommandDomain.ToolCallResult direct = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "direct", "commandId", EditorCommand.SAVE.id()));
        assertFalse(direct.isError());
        assertEquals("EXECUTED", direct.structuredContent().get("status"));
        assertEquals(List.of(EditorCommand.SAVE), commands.directExecutions);

        final McpHistoryCommandDomain.ToolCallResult grid = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "grid_settings",
                        "spacingPixels",
                        16,
                        "color",
                        Map.of("red", 0.2, "green", 0.3, "blue", 0.4, "alpha", 1.0)));
        assertFalse(grid.isError());
        assertEquals("EXECUTED", grid.structuredContent().get("status"));
        assertEquals("grid.setting", commands.lastParameterized.commandId());

        final McpHistoryCommandDomain.ToolCallResult rawPath = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "direct", "commandId", EditorCommand.SAVE.id(), "path", "/tmp/forbidden"));
        assertTrue(rawPath.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(rawPath));
    }

    @Test
    void dynamicallyDiscoversAndDispatchesWave1ParameterizedCommandsAndRejectsUnknownKind() {
        final FakeCommands commands = new FakeCommands(Set.of());
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(CubismHistory.unavailable(), commands);

        final McpHistoryCommandDomain.ToolCallResult reflect = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "modeling_reflection", "axis", "HORIZONTAL"));
        assertFalse(reflect.isError());
        assertEquals("EXECUTED", reflect.structuredContent().get("status"));
        assertEquals("modeling.reflection", commands.lastParameterized.commandId());

        final McpHistoryCommandDomain.ToolCallResult newAnim = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, Map.of("kind", "new_animation", "name", "Intro Clip"));
        assertFalse(newAnim.isError());
        assertEquals("EXECUTED", newAnim.structuredContent().get("status"));
        assertEquals("new.animation", commands.lastParameterized.commandId());

        final McpHistoryCommandDomain.ToolCallResult lipSyncDefault = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "lipsync", "modelTrackName", "ModelA", "invert", true, "relative", false));
        assertFalse(lipSyncDefault.isError());
        assertEquals("EXECUTED", lipSyncDefault.structuredContent().get("status"));
        final dev.turboism.sdk.cubism.command.EditorLipSyncRequest defaultLipSyncRequest =
                (dev.turboism.sdk.cubism.command.EditorLipSyncRequest) commands.lastParameterized;
        assertEquals("ModelA", defaultLipSyncRequest.modelTrackName());
        assertTrue(defaultLipSyncRequest.invert());
        assertFalse(defaultLipSyncRequest.relative());
        assertEquals(List.of(), defaultLipSyncRequest.parameterIds());
        assertTrue(defaultLipSyncRequest.fitCurve());

        final Map<String, Object> bakeArgs = new java.util.LinkedHashMap<>();
        bakeArgs.put("kind", "lipsync");
        bakeArgs.put("modelTrackName", "ModelA");
        bakeArgs.put("invert", false);
        bakeArgs.put("relative", true);
        bakeArgs.put("soundTrackName", "Voice.wav");
        bakeArgs.put("bakeAudioKeyframes", true);
        bakeArgs.put("bakeStartFrame", 2);
        bakeArgs.put("bakeEndFrame", 20);
        bakeArgs.put("bakeFrameStep", 3);
        bakeArgs.put("volumeType", "SOUND_SOURCE");
        bakeArgs.put("fitCurve", false);
        final McpHistoryCommandDomain.ToolCallResult lipSyncRawBake =
                domain.call(McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, bakeArgs);
        assertFalse(lipSyncRawBake.isError());
        assertEquals("EXECUTED", lipSyncRawBake.structuredContent().get("status"));
        final dev.turboism.sdk.cubism.command.EditorLipSyncRequest rawBakeRequest =
                (dev.turboism.sdk.cubism.command.EditorLipSyncRequest) commands.lastParameterized;
        assertEquals(java.util.Optional.of("Voice.wav"), rawBakeRequest.soundTrackName());
        assertTrue(rawBakeRequest.bakeAudioKeyframes());
        assertEquals(java.util.OptionalInt.of(2), rawBakeRequest.bakeStartFrame());
        assertEquals(java.util.OptionalInt.of(20), rawBakeRequest.bakeEndFrame());
        assertEquals(3, rawBakeRequest.bakeFrameStep());
        assertEquals(
                java.util.Optional.of(dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE),
                rawBakeRequest.volumeType());
        assertFalse(rawBakeRequest.fitCurve());

        final McpHistoryCommandDomain.ToolCallResult lipSyncWithParams = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "lipsync",
                        "modelTrackName",
                        "ModelA",
                        "invert",
                        false,
                        "relative",
                        true,
                        "parameterIds",
                        List.of("ParamMouthOpenY", "ParamMouthForm")));
        assertFalse(lipSyncWithParams.isError());
        assertEquals("EXECUTED", lipSyncWithParams.structuredContent().get("status"));
        final dev.turboism.sdk.cubism.command.EditorLipSyncRequest paramsLipSyncRequest =
                (dev.turboism.sdk.cubism.command.EditorLipSyncRequest) commands.lastParameterized;
        assertEquals(List.of("ParamMouthOpenY", "ParamMouthForm"), paramsLipSyncRequest.parameterIds());

        final McpHistoryCommandDomain.ToolCallResult lipSyncInvalidParams = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "lipsync",
                        "modelTrackName",
                        "ModelA",
                        "invert",
                        false,
                        "relative",
                        false,
                        "parameterIds",
                        List.of("   ")));
        assertTrue(lipSyncInvalidParams.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(lipSyncInvalidParams));

        final McpHistoryCommandDomain.ToolCallResult lipSyncNonArrayParams = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "lipsync",
                        "modelTrackName",
                        "ModelA",
                        "invert",
                        false,
                        "relative",
                        false,
                        "parameterIds",
                        "ParamMouthOpenY"));
        assertTrue(lipSyncNonArrayParams.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(lipSyncNonArrayParams));

        final McpHistoryCommandDomain.ToolCallResult unknownKind =
                domain.call(McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, Map.of("kind", "nonexistent_command"));
        assertTrue(unknownKind.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(unknownKind));

        final McpHistoryCommandDomain.ToolCallResult exportRejected = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "export_model_as_png", "widthPixels", 1024, "heightPixels", 1024));
        assertTrue(exportRejected.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(exportRejected));

        final McpHistoryCommandDomain.ToolCallResult statsExecuted = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "modeling_statistics", "autoUpdate", true));
        assertFalse(statsExecuted.isError());
        assertEquals("EXECUTED", statsExecuted.structuredContent().get("status"));
        assertEquals("modeling.statistics", commands.lastParameterized.commandId());

        final McpHistoryCommandDomain.ToolCallResult autoBlendDefault = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind", "auto_blend_4_corner",
                        "blendMesh", true,
                        "blendDeformer", false,
                        "blendOpacity", false,
                        "blendDrawOrder", false));
        assertFalse(autoBlendDefault.isError());
        final var defaultReq =
                (dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest) commands.lastParameterized;
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                defaultReq.targetScope());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                defaultReq.baseType());
        assertFalse(defaultReq.ignoreLocked());
        assertFalse(defaultReq.ignoreInvisible());
        assertFalse(defaultReq.blendMultiplyColor());
        assertFalse(defaultReq.blendScreenColor());
        assertTrue(defaultReq.applyTopLeft());
        assertTrue(defaultReq.applyTopRight());
        assertTrue(defaultReq.applyBottomLeft());
        assertTrue(defaultReq.applyBottomRight());

        final Map<String, Object> fullAutoBlendArgs = new java.util.LinkedHashMap<>();
        fullAutoBlendArgs.put("kind", "auto_blend_4_corner");
        fullAutoBlendArgs.put("blendMesh", true);
        fullAutoBlendArgs.put("blendDeformer", true);
        fullAutoBlendArgs.put("blendOpacity", true);
        fullAutoBlendArgs.put("blendDrawOrder", false);
        fullAutoBlendArgs.put("blendMultiplyColor", true);
        fullAutoBlendArgs.put("blendScreenColor", true);
        fullAutoBlendArgs.put("parameter1Id", "ParamAngleX");
        fullAutoBlendArgs.put("parameter2Id", "ParamAngleY");
        fullAutoBlendArgs.put("applyTopLeft", true);
        fullAutoBlendArgs.put("applyTopRight", false);
        fullAutoBlendArgs.put("applyBottomLeft", false);
        fullAutoBlendArgs.put("applyBottomRight", true);
        fullAutoBlendArgs.put("targetScope", "ALL_OBJECT");
        fullAutoBlendArgs.put("baseType", "USE_CENTER_OF_PARAM");
        fullAutoBlendArgs.put("ignoreLocked", true);
        fullAutoBlendArgs.put("ignoreInvisible", true);
        final McpHistoryCommandDomain.ToolCallResult autoBlendFull =
                domain.call(McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, fullAutoBlendArgs);
        assertFalse(autoBlendFull.isError());
        final var fullReq = (dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest) commands.lastParameterized;
        assertEquals("ParamAngleX", fullReq.parameter1Id());
        assertEquals("ParamAngleY", fullReq.parameter2Id());
        assertTrue(fullReq.applyTopLeft());
        assertFalse(fullReq.applyTopRight());
        assertFalse(fullReq.applyBottomLeft());
        assertTrue(fullReq.applyBottomRight());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest.TargetType.ALL_OBJECT,
                fullReq.targetScope());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM,
                fullReq.baseType());
        assertTrue(fullReq.ignoreLocked());
        assertTrue(fullReq.ignoreInvisible());
        assertTrue(fullReq.blendMultiplyColor());
        assertTrue(fullReq.blendScreenColor());

        final McpHistoryCommandDomain.ToolCallResult colorOnlyAutoBlend = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind", "auto_blend_4_corner",
                        "blendMesh", false,
                        "blendDeformer", false,
                        "blendOpacity", false,
                        "blendDrawOrder", false,
                        "blendMultiplyColor", true));
        assertFalse(colorOnlyAutoBlend.isError());
        final var colorOnlyReq =
                (dev.turboism.sdk.cubism.command.EditorAutoBlend4CornerRequest) commands.lastParameterized;
        assertTrue(colorOnlyReq.blendMultiplyColor());
        assertFalse(colorOnlyReq.blendScreenColor());

        final McpHistoryCommandDomain.ToolCallResult badScope = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind", "auto_blend_4_corner",
                        "blendMesh", true,
                        "blendDeformer", false,
                        "blendOpacity", false,
                        "blendDrawOrder", false,
                        "targetScope", "INVALID_SCOPE"));
        assertTrue(badScope.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(badScope));

        final McpHistoryCommandDomain.ToolCallResult badBaseType = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind", "auto_blend_4_corner",
                        "blendMesh", true,
                        "blendDeformer", false,
                        "blendOpacity", false,
                        "blendDrawOrder", false,
                        "baseType", "INVALID_BASE"));
        assertTrue(badBaseType.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(badBaseType));

        // change_all_mesh_draw_order: default AUTO mode and explicit MANUAL mode
        final McpHistoryCommandDomain.ToolCallResult allDrawOrderAuto = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, Map.of("kind", "change_all_mesh_draw_order"));
        assertFalse(allDrawOrderAuto.isError());
        final var allAutoReq =
                (dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest) commands.lastParameterized;
        assertTrue(allAutoReq.isAutoStep());
        assertEquals(Optional.empty(), allAutoReq.stepValue());

        final McpHistoryCommandDomain.ToolCallResult allDrawOrderManual = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "change_all_mesh_draw_order", "stepMode", "MANUAL", "stepValue", 5));
        assertFalse(allDrawOrderManual.isError());
        final var allManualReq =
                (dev.turboism.sdk.cubism.command.EditorChangeAllMeshDrawOrderRequest) commands.lastParameterized;
        assertFalse(allManualReq.isAutoStep());
        assertEquals(Optional.of(5), allManualReq.stepValue());

        final McpHistoryCommandDomain.ToolCallResult badAllDrawOrder = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "change_all_mesh_draw_order", "stepMode", "MANUAL"));
        assertTrue(badAllDrawOrder.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(badAllDrawOrder));

        // change_mesh_draw_order: explicit startValue/stepValue and legacy drawOrder alias
        final McpHistoryCommandDomain.ToolCallResult selectedDrawOrder = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "change_mesh_draw_order", "startValue", 600, "stepValue", 10));
        assertFalse(selectedDrawOrder.isError());
        final var selectedDrawOrderReq =
                (dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest) commands.lastParameterized;
        assertEquals(600, selectedDrawOrderReq.startValue());
        assertEquals(10, selectedDrawOrderReq.stepValue());

        final McpHistoryCommandDomain.ToolCallResult selectedDrawOrderLegacy = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "change_mesh_draw_order", "drawOrder", 550));
        assertFalse(selectedDrawOrderLegacy.isError());
        final var selectedDrawOrderLegacyReq =
                (dev.turboism.sdk.cubism.command.EditorChangeMeshDrawOrderRequest) commands.lastParameterized;
        assertEquals(550, selectedDrawOrderLegacyReq.startValue());
        assertEquals(0, selectedDrawOrderLegacyReq.stepValue());

        // inversion_of_movement: backward-compatible single parameterId
        final McpHistoryCommandDomain.ToolCallResult legacyInversion = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "inversion_of_movement",
                        "parameterId",
                        "ParamAngleX",
                        "invertHorizontal",
                        true,
                        "invertVertical",
                        false));
        assertFalse(legacyInversion.isError());
        final var legacyInversionReq =
                (dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest) commands.lastParameterized;
        assertEquals("ParamAngleX", legacyInversionReq.parameterId());
        assertEquals(List.of("ParamAngleX"), legacyInversionReq.parameterIds());
        assertFalse(legacyInversionReq.skipSetupCulling());
        assertEquals(Optional.empty(), legacyInversionReq.reflectRotDeformerPosition());

        // inversion_of_movement: multi-parameter + skipSetupCulling + reflectRotDeformerPosition
        final McpHistoryCommandDomain.ToolCallResult multiInversion = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "inversion_of_movement",
                        "parameterIds",
                        List.of("ParamAngleX", "ParamBodyAngleX"),
                        "invertHorizontal",
                        true,
                        "invertVertical",
                        true,
                        "skipSetupCulling",
                        true,
                        "reflectRotDeformerPosition",
                        false));
        assertFalse(multiInversion.isError());
        final var multiInversionReq =
                (dev.turboism.sdk.cubism.command.EditorInversionOfMovementRequest) commands.lastParameterized;
        assertEquals("ParamAngleX", multiInversionReq.parameterId());
        assertEquals(List.of("ParamAngleX", "ParamBodyAngleX"), multiInversionReq.parameterIds());
        assertTrue(multiInversionReq.skipSetupCulling());
        assertEquals(Optional.of(false), multiInversionReq.reflectRotDeformerPosition());

        // inversion_of_movement: validation errors
        final McpHistoryCommandDomain.ToolCallResult missingParam = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "inversion_of_movement", "invertHorizontal", true, "invertVertical", false));
        assertTrue(missingParam.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(missingParam));

        final McpHistoryCommandDomain.ToolCallResult bothParams = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "inversion_of_movement",
                        "parameterId",
                        "ParamAngleX",
                        "parameterIds",
                        List.of("ParamBodyAngleX"),
                        "invertHorizontal",
                        true,
                        "invertVertical",
                        false));
        assertTrue(bothParams.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(bothParams));

        final McpHistoryCommandDomain.ToolCallResult emptyParamIds = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "inversion_of_movement",
                        "parameterIds",
                        List.of(),
                        "invertHorizontal",
                        true,
                        "invertVertical",
                        false));
        assertTrue(emptyParamIds.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(emptyParamIds));

        // edit_reverse_all_keys: backward-compatible single parameterId
        final McpHistoryCommandDomain.ToolCallResult legacyReverse = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "edit_reverse_all_keys", "parameterId", "ParamAngleX"));
        assertFalse(legacyReverse.isError());
        final var legacyReverseReq =
                (dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest) commands.lastParameterized;
        assertEquals("ParamAngleX", legacyReverseReq.parameterId());
        assertEquals(List.of("ParamAngleX"), legacyReverseReq.parameterIds());

        // edit_reverse_all_keys: multi-parameter parameterIds
        final McpHistoryCommandDomain.ToolCallResult multiReverse = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "edit_reverse_all_keys",
                        "parameterIds",
                        List.of("ParamAngleX", "ParamAngleY", "ParamAngleX")));
        assertFalse(multiReverse.isError());
        final var multiReverseReq =
                (dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest) commands.lastParameterized;
        assertEquals("ParamAngleX", multiReverseReq.parameterId());
        assertEquals(List.of("ParamAngleX", "ParamAngleY"), multiReverseReq.parameterIds());

        // edit_reverse_all_keys: validation errors
        final McpHistoryCommandDomain.ToolCallResult reverseMissingParam =
                domain.call(McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, Map.of("kind", "edit_reverse_all_keys"));
        assertTrue(reverseMissingParam.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(reverseMissingParam));

        final McpHistoryCommandDomain.ToolCallResult reverseBothParams = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "edit_reverse_all_keys",
                        "parameterId",
                        "ParamAngleX",
                        "parameterIds",
                        List.of("ParamAngleY")));
        assertTrue(reverseBothParams.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(reverseBothParams));

        final McpHistoryCommandDomain.ToolCallResult reverseEmptyParamIds = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "edit_reverse_all_keys", "parameterIds", List.of()));
        assertTrue(reverseEmptyParamIds.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(reverseEmptyParamIds));

        final Set<Class<?>> covered =
                new java.util.HashSet<>(McpParameterizedCommandRegistry.EXCLUDED_FILE_GRANT_REQUESTS);
        covered.addAll(McpParameterizedCommandRegistry.EXCLUDED_UNAVAILABLE_REQUESTS);
        McpParameterizedCommandRegistry.defaultRegistry().contracts().forEach(contract -> {
            assertEquals(
                    dev.turboism.sdk.cubism.command.EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED,
                    contract.command().availability(),
                    "MCP registry must only expose TYPED_CONTRACT_VERIFIED commands: " + contract.kind());
            covered.add(contract.requestType());
        });
        assertEquals(
                Set.of(EditorParameterizedRequest.class.getPermittedSubclasses()),
                covered,
                "every EditorParameterizedRequest subtype must be either MCP-registered or explicitly excluded");
    }

    @Test
    void dispatchesEditMultiKeyAndEditMultiKeyForArtPathWithExpandedContracts() {
        final FakeCommands commands = new FakeCommands(Set.of());
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(CubismHistory.unavailable(), commands);

        final Map<String, Object> multiKeyArgs = new java.util.LinkedHashMap<>();
        multiKeyArgs.put("kind", "edit_multikey");
        multiKeyArgs.put("opacity", -0.2);
        multiKeyArgs.put("opacityMode", "RELATIVE");
        multiKeyArgs.put("drawOrder", 100);
        multiKeyArgs.put("drawOrderMode", "RELATIVE");
        multiKeyArgs.put("multiplyColor", Map.of("red", 0.5, "green", 0.4, "blue", 0.3));
        multiKeyArgs.put("multiplyColorMode", "MULTIPLY");
        multiKeyArgs.put("screenColor", Map.of("red", 0.1, "green", 0.2, "blue", 0.3));
        multiKeyArgs.put("screenColorMode", "SCREEN");
        multiKeyArgs.put(
                "normalParameterKeys",
                List.of(Map.of("parameterId", "ParamAngleX", "keyValues", List.of(-30.0, 30.0))));
        multiKeyArgs.put(
                "blendShapeParameterKeys", List.of(Map.of("parameterId", "ParamBlendA", "keyValues", List.of(1.0))));
        multiKeyArgs.put("unfilteredKeyScope", "CURRENT_KEYFORM");

        final var multiKeyRes = domain.call(McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, multiKeyArgs);
        assertFalse(multiKeyRes.isError());
        final var multiKeyReq = org.junit.jupiter.api.Assertions.assertInstanceOf(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.class, commands.lastParameterized);
        assertEquals(Optional.of(-0.2f), multiKeyReq.opacity());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                multiKeyReq.opacityMode());
        assertEquals(Optional.of(100), multiKeyReq.drawOrder());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                multiKeyReq.drawOrderMode());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.MultiKeyColorBlendMode.MULTIPLY,
                multiKeyReq.multiplyColorMode());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.MultiKeyColorBlendMode.SCREEN,
                multiKeyReq.screenColorMode());
        assertEquals(1, multiKeyReq.normalParameterKeys().size());
        assertEquals(1, multiKeyReq.blendShapeParameterKeys().size());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.UnfilteredKeyScope.CURRENT_KEYFORM,
                multiKeyReq.unfilteredKeyScope());

        final var artPathRes = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "edit_multikey_for_artpath",
                        "normalParameterKeys",
                        List.of(Map.of("parameterId", "ParamAngleX", "keyValues", List.of(30.0))),
                        "blendShapeParameterKeys",
                        List.of(Map.of("parameterId", "ParamBlendA", "keyValues", List.of(1.0))),
                        "addMissingKeys",
                        false,
                        "projectSelectedControlPointsOnly",
                        false));
        assertFalse(artPathRes.isError());
        final var artPathReq = org.junit.jupiter.api.Assertions.assertInstanceOf(
                dev.turboism.sdk.cubism.command.EditorEditMultiKeyForArtPathRequest.class, commands.lastParameterized);
        assertEquals(Optional.empty(), artPathReq.opacity());
        assertEquals(Optional.empty(), artPathReq.drawOrder());
        assertEquals(1, artPathReq.normalParameterKeys().size());
        assertEquals(1, artPathReq.blendShapeParameterKeys().size());
        assertFalse(artPathReq.addMissingKeys());
        assertFalse(artPathReq.projectSelectedControlPointsOnly());

        // Legacy opacity/drawOrder arguments on edit_multikey_for_artpath must be rejected as INVALID_ARGUMENT.
        final var legacyArtPathErr = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "edit_multikey_for_artpath",
                        "opacity",
                        0.5,
                        "normalParameterKeys",
                        List.of(Map.of("parameterId", "ParamAngleX", "keyValues", List.of(30.0)))));
        assertTrue(legacyArtPathErr.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(legacyArtPathErr));
    }

    @Test
    void textureAtlasSchemaAndParsingExposeOptionalAutoInsertTypeAndAutoLayout() {
        final FakeCommands commands = new FakeCommands(Set.of());
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(CubismHistory.unavailable(), commands);

        // Verify contract schema keeps kind/width/height/atlasName required and exposes optional fields.
        final McpParameterizedCommandRegistry.Contract contract =
                McpParameterizedCommandRegistry.defaultRegistry().contracts().stream()
                        .filter(c -> "texture_atlas".equals(c.kind()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                List.of("kind", "width", "height", "atlasName"),
                contract.inputSchema().get("required"));
        final Map<String, Object> properties = object(contract.inputSchema().get("properties"));
        assertTrue(properties.containsKey("autoInsertType"));
        assertTrue(properties.containsKey("autoLayout"));

        // Minimal legacy call preserves defaults (VISIBLE + autoLayout enabled with no overrides).
        final McpHistoryCommandDomain.ToolCallResult legacyResult = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of("kind", "texture_atlas", "width", 2048, "height", 2048, "atlasName", "AtlasDefault"));
        assertFalse(legacyResult.isError());
        final var legacyReq = org.junit.jupiter.api.Assertions.assertInstanceOf(
                dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest.class, commands.lastParameterized);
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest.AutoInsertType.VISIBLE,
                legacyReq.autoInsertType());
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest.AutoLayoutConfig.defaults(),
                legacyReq.autoLayout());

        // Full ALL + autoLayout overrides call deserializes cleanly.
        final McpHistoryCommandDomain.ToolCallResult customResult = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "texture_atlas",
                        "width",
                        4096,
                        "height",
                        2048,
                        "atlasName",
                        "AtlasAll",
                        "autoInsertType",
                        "ALL",
                        "autoLayout",
                        Map.of(
                                "enabled", true,
                                "margin", 4,
                                "allowRotation", false,
                                "useModelImageBounds", true,
                                "scale", 0.75)));
        assertFalse(customResult.isError());
        final var customReq = org.junit.jupiter.api.Assertions.assertInstanceOf(
                dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest.class, commands.lastParameterized);
        assertEquals(
                dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest.AutoInsertType.ALL,
                customReq.autoInsertType());
        assertEquals(4, customReq.autoLayout().margin());
        assertEquals(Boolean.FALSE, customReq.autoLayout().allowRotation());
        assertEquals(Boolean.TRUE, customReq.autoLayout().useModelImageBounds());
        assertEquals(0.75, customReq.autoLayout().scale());

        // Invalid autoInsertType or invalid autoLayout values fail with INVALID_ARGUMENT.
        final McpHistoryCommandDomain.ToolCallResult badInsert = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind", "texture_atlas",
                        "width", 1024,
                        "height", 1024,
                        "atlasName", "Bad",
                        "autoInsertType", "UNKNOWN"));
        assertTrue(badInsert.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(badInsert));

        final McpHistoryCommandDomain.ToolCallResult badScale = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "texture_atlas",
                        "width",
                        1024,
                        "height",
                        1024,
                        "atlasName",
                        "BadScale",
                        "autoLayout",
                        Map.of("scale", 0.0)));
        assertTrue(badScale.isError());
        assertEquals("INVALID_ARGUMENT", errorCode(badScale));
    }

    @Test
    void dispatchesAllFourteenWave2Wave3AndResolvedCommandsAndKeepsNonHeadlessUiFailClosed() {
        final FakeCommands commands = new FakeCommands(Set.of());
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(CubismHistory.unavailable(), commands);

        final List<Map<String, Object>> requests = List.of(
                Map.of("kind", "create_yure", "syncLeftRight", true, "rootDirection", "TOP", "flip", false),
                Map.of("kind", "blend_shape"),
                Map.of("kind", "texture_atlas", "width", 2048, "height", 2048, "atlasName", "Atlas0"),
                Map.of("kind", "display_multi_paste_shape_dialog", "enabled", true),
                Map.of("kind", "open_paste_blend_setting_dialog", "overwriteKeyform", true, "blendWeight", 0.5),
                Map.of(
                        "kind",
                        "open_parameter_bookmark_setting",
                        "windowPositionRecall",
                        true,
                        "defaultLockPin",
                        false,
                        "labelCopyWithTrack",
                        true,
                        "windowOpacity",
                        80,
                        "labelOpacity",
                        90,
                        "labelSizeEffect",
                        100,
                        "hideParameterBookmarkLabel",
                        false),
                Map.of(
                        "kind", "open_parameter_group_setting",
                        "groupId", "ParamGroup1",
                        "name", "Eyes",
                        "description", "Eye parameters"),
                Map.of(
                        "kind",
                        "open_parameter_setting",
                        "parameterId",
                        "ParamAngleX",
                        "name",
                        "Angle X",
                        "minValue",
                        -30.0,
                        "defaultValue",
                        0.0,
                        "maxValue",
                        30.0,
                        "repeat",
                        false),
                Map.of(
                        "kind",
                        "open_parameter_detailed_setting",
                        "parameterId",
                        "ParamAngleX",
                        "name",
                        "Angle X",
                        "minValue",
                        -30.0,
                        "defaultValue",
                        0.0,
                        "maxValue",
                        30.0,
                        "repeat",
                        false,
                        "decimalPlaces",
                        3,
                        "description",
                        "Head yaw"),
                Map.of("kind", "show_morph_target_constraint_edit_dialog", "action", "CLEAR"),
                Map.of("kind", "show_viewer", "reorganizeTrackCursorSettings", true),
                Map.of("kind", "validate_deformer_dialog"),
                Map.of("kind", "validate_parameter_mapping_dialog"),
                Map.of("kind", "convert_id_model"),
                Map.of("kind", "modeling_statistics", "autoUpdate", true));

        for (Map<String, Object> args : requests) {
            final McpHistoryCommandDomain.ToolCallResult result =
                    domain.call(McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, args);
            assertFalse(
                    result.isError(), "Expected success for " + args.get("kind") + ": " + result.structuredContent());
            assertEquals("EXECUTED", result.structuredContent().get("status"));
        }

        final McpHistoryCommandDomain.ResourceReadResult inventory =
                domain.read(McpHistoryCommandDomain.EDITOR_COMMANDS_RESOURCE);
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> nonHeadless =
                (List<Map<String, Object>>) inventory.content().get("nonHeadlessUiCommands");
        assertEquals(18, nonHeadless.size());
        for (Map<String, Object> entry : nonHeadless) {
            assertEquals("EVIDENCE_REQUIRED", entry.get("status"));
            assertTrue(
                    Set.of(
                                    "PREFERENCE_DIALOG",
                                    "PURE_UI_DIALOG",
                                    "INTERACTIVE_CREATION_DIALOG",
                                    "INTERACTIVE_SETTINGS_DIALOG")
                            .contains(entry.get("category")),
                    "Unexpected non-headless UI category: " + entry.get("category"));
            final String commandId = (String) entry.get("commandId");
            final McpHistoryCommandDomain.ToolCallResult rejected = domain.call(
                    McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE, Map.of("kind", commandId.replace('.', '_')));
            assertTrue(rejected.isError(), "Non-headless UI command must stay fail-closed: " + commandId);
            assertEquals("INVALID_ARGUMENT", errorCode(rejected));
        }
    }

    @Test
    void exposesOnlyExactMcpDefinitions() {
        final McpHistoryCommandDomain domain =
                new McpHistoryCommandDomain(CubismHistory.unavailable(), EditorCommandService.unavailable());

        assertEquals(
                List.of(McpHistoryCommandDomain.HISTORY_RESOURCE, McpHistoryCommandDomain.EDITOR_COMMANDS_RESOURCE),
                domain.resourceDefinitions().stream()
                        .map(McpHistoryCommandDomain.ResourceDefinition::uri)
                        .toList());
        assertEquals(
                List.of(
                        McpHistoryCommandDomain.HISTORY_READ,
                        McpHistoryCommandDomain.HISTORY_UNDO,
                        McpHistoryCommandDomain.HISTORY_REDO,
                        McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE),
                domain.toolDefinitions().stream()
                        .map(McpHistoryCommandDomain.ToolDefinition::name)
                        .toList());
        assertFalse(domain.tools().definitions().stream()
                .anyMatch(definition -> "turboism.history.move".equals(definition.get("name"))));
    }

    @Test
    void undoAndRedoOptionalEntryGuardsRejectMismatchesBeforeHostMutation() {
        final List<HistoryEntry> entries = List.of(
                new HistoryEntry(
                        0,
                        "Transaction A",
                        true,
                        Optional.empty(),
                        Optional.of(new dev.turboism.sdk.cubism.history.HistoryEntryId("history-entry-a")),
                        Optional.of("transaction-a")),
                new HistoryEntry(
                        1,
                        "Transaction B",
                        true,
                        Optional.empty(),
                        Optional.of(new dev.turboism.sdk.cubism.history.HistoryEntryId("history-entry-b")),
                        Optional.of("transaction-b")));
        final FakeHistory history = new FakeHistory(
                new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 7, 9, 1, entries, true, true));
        final McpHistoryCommandDomain domain = new McpHistoryCommandDomain(history, EditorCommandService.unavailable());

        final McpHistoryCommandDomain.ToolCallResult undoMismatch = domain.call(
                McpHistoryCommandDomain.HISTORY_UNDO,
                Map.of(
                        "expectedGeneration", 7,
                        "expectedRevision", 9,
                        "steps", 1,
                        "expectedTopEntryId", "history-entry-b"));
        assertEquals("REJECTED_STALE", undoMismatch.structuredContent().get("outcome"));
        assertEquals(0, history.moves.size());

        final McpHistoryCommandDomain.ToolCallResult redoMismatch = domain.call(
                McpHistoryCommandDomain.HISTORY_REDO,
                Map.of(
                        "expectedGeneration", 7,
                        "expectedRevision", 9,
                        "steps", 1,
                        "expectedTransactionId", "transaction-a"));
        assertEquals("REJECTED_STALE", redoMismatch.structuredContent().get("outcome"));
        assertEquals(0, history.moves.size());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    private static String errorCode(final McpHistoryCommandDomain.ToolCallResult result) {
        @SuppressWarnings("unchecked")
        final Map<String, Object> error =
                (Map<String, Object>) result.structuredContent().get("error");
        return (String) error.get("code");
    }

    @Test
    void dispatchesParamControllerDisplaySettingsTypedContract() {
        final FakeCommands commands = new FakeCommands(Set.of());
        final McpHistoryCommandDomain domain =
                new McpHistoryCommandDomain(new FakeHistory(snapshot(1, 1, 0, 0)), commands);

        final McpHistoryCommandDomain.ToolCallResult result = domain.call(
                McpHistoryCommandDomain.EDITOR_COMMANDS_EXECUTE,
                Map.of(
                        "kind",
                        "param_controller_display_settings",
                        "showMarkerName",
                        false,
                        "showMarkerTargetLink",
                        true,
                        "showMoveArea",
                        true,
                        "showWhenPlayScene",
                        false,
                        "showWhenHideTrack",
                        true));

        assertFalse(result.isError());
        assertEquals(Boolean.TRUE, result.structuredContent().get("ok"));
        assertTrue(
                commands.lastParameterized
                        instanceof dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest);
        final var req = (dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest)
                commands.lastParameterized;
        assertFalse(req.showMarkerName());
        assertTrue(req.showMarkerTargetLink());
        assertTrue(req.showMoveArea());
        assertFalse(req.showWhenPlayScene());
        assertTrue(req.showWhenHideTrack());
    }

    @Test
    void generateMeshParameterizedCommandsSupportOptionalSettingsAndPresets() {
        final McpParameterizedCommandRegistry registry = McpParameterizedCommandRegistry.defaultRegistry();

        // 1. 3-arg backward compatibility with innerDensity = 0 leaves 5 optional fields null.
        final var modelingThreeArg =
                (dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest) registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of(
                                "kind",
                                "generate_mesh_in_modeling_mode",
                                "outerDensity",
                                20,
                                "innerDensity",
                                0,
                                "margin",
                                5));
        assertEquals(20, modelingThreeArg.outerDensity());
        assertEquals(0, modelingThreeArg.innerDensity());
        assertEquals(5, modelingThreeArg.margin());
        assertEquals(null, modelingThreeArg.innerMargin());
        assertEquals(null, modelingThreeArg.minMargin());
        assertEquals(null, modelingThreeArg.densityScale());
        assertEquals(null, modelingThreeArg.minBoundsPt());
        assertEquals(null, modelingThreeArg.thresholdAlpha());

        // 2. Full 8-parameter invocation in modeling mode.
        final var modelingFull =
                (dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest) registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of(
                                "kind", "generate_mesh_in_modeling_mode",
                                "outerDensity", 32,
                                "innerDensity", 0,
                                "margin", 8,
                                "innerMargin", 6,
                                "minMargin", 2,
                                "densityScale", 1.5,
                                "minBoundsPt", 10,
                                "thresholdAlpha", 128));
        assertEquals(32, modelingFull.outerDensity());
        assertEquals(0, modelingFull.innerDensity());
        assertEquals(8, modelingFull.margin());
        assertEquals(6, modelingFull.innerMargin());
        assertEquals(2, modelingFull.minMargin());
        assertEquals(1.5f, modelingFull.densityScale());
        assertEquals(10, modelingFull.minBoundsPt());
        assertEquals(128, modelingFull.thresholdAlpha());

        // 3. Preset expansion + explicit field overrides in both modes.
        final var meshEditorPresetOverride =
                (dev.turboism.sdk.cubism.command.EditorGenerateMeshInMeshEditorModeRequest) registry.parse(
                        "generate_mesh_in_mesh_editor_mode",
                        Map.of(
                                "kind",
                                "generate_mesh_in_mesh_editor_mode",
                                "preset",
                                "heavy",
                                "innerDensity",
                                0,
                                "thresholdAlpha",
                                42));
        assertEquals(25, meshEditorPresetOverride.outerDensity());
        assertEquals(0, meshEditorPresetOverride.innerDensity());
        assertEquals(3, meshEditorPresetOverride.margin());
        assertEquals(2, meshEditorPresetOverride.innerMargin());
        assertEquals(2, meshEditorPresetOverride.minMargin());
        assertEquals(1.0f, meshEditorPresetOverride.densityScale());
        assertEquals(5, meshEditorPresetOverride.minBoundsPt());
        assertEquals(42, meshEditorPresetOverride.thresholdAlpha());

        final var modelingPresetOnly =
                (dev.turboism.sdk.cubism.command.EditorGenerateMeshInModelingModeRequest) registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of("kind", "generate_mesh_in_modeling_mode", "preset", "deformation"));
        assertEquals(15, modelingPresetOnly.outerDensity());
        assertEquals(15, modelingPresetOnly.innerDensity());
        assertEquals(2, modelingPresetOnly.margin());
        assertEquals(2, modelingPresetOnly.innerMargin());
        assertEquals(2, modelingPresetOnly.minMargin());
        assertEquals(1.0f, modelingPresetOnly.densityScale());
        assertEquals(4, modelingPresetOnly.minBoundsPt());
        assertEquals(0, modelingPresetOnly.thresholdAlpha());

        // 4. Missing required fields when preset is omitted must fail.
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of("kind", "generate_mesh_in_modeling_mode", "outerDensity", 20, "margin", 5)));
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_mesh_editor_mode", Map.of("kind", "generate_mesh_in_mesh_editor_mode")));

        // 5. Invalid bounds and unknown presets must fail.
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of("kind", "generate_mesh_in_modeling_mode", "preset", "ultra")));
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of(
                                "kind", "generate_mesh_in_modeling_mode",
                                "outerDensity", 20,
                                "innerDensity", -1,
                                "margin", 5)));
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of(
                                "kind", "generate_mesh_in_modeling_mode",
                                "outerDensity", 20,
                                "innerDensity", 10,
                                "margin", 5,
                                "densityScale", 0.0)));
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_modeling_mode",
                        Map.of(
                                "kind", "generate_mesh_in_modeling_mode",
                                "outerDensity", 20,
                                "innerDensity", 10,
                                "margin", 5,
                                "densityScale", Double.NaN)));
        assertThrows(
                McpHistoryCommandDomain.InputException.class,
                () -> registry.parse(
                        "generate_mesh_in_mesh_editor_mode",
                        Map.of(
                                "kind", "generate_mesh_in_mesh_editor_mode",
                                "preset", "light",
                                "thresholdAlpha", 256)));
    }

    private static HistorySnapshot snapshot(
            final long generation, final long revision, final int position, final int size) {
        final List<HistoryEntry> entries = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            entries.add(new HistoryEntry(index, "Action " + index, true));
        }
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                generation,
                revision,
                position,
                entries,
                position > 0,
                position < size);
    }

    private record Move(long generation, long revision, int position) {}

    private static final class FakeHistory implements CubismHistory {
        private HistorySnapshot current;
        private final List<Move> moves = new ArrayList<>();

        private FakeHistory(final HistorySnapshot initial) {
            current = initial;
        }

        @Override
        public HistorySnapshot snapshot() {
            return current;
        }

        @Override
        public HistoryMoveResult moveTo(
                final long expectedGeneration, final long expectedRevision, final int position) {
            moves.add(new Move(expectedGeneration, expectedRevision, position));
            if (expectedGeneration != current.generation() || expectedRevision != current.revision()) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.REJECTED_STALE, current, Optional.of("fake.stale"));
            }
            current = new HistorySnapshot(
                    current.availability(),
                    current.generation(),
                    current.revision() + 1,
                    position,
                    current.entries(),
                    position > 0,
                    position < current.entries().size());
            return new HistoryMoveResult(HistoryMoveResult.Outcome.MOVED, current, Optional.empty());
        }
    }

    private static final class FakeCommands implements EditorCommandService {
        private final Set<EditorCommand> available;
        private final List<EditorCommand> directExecutions = new ArrayList<>();
        private EditorParameterizedRequest lastParameterized;

        private FakeCommands(final Set<EditorCommand> available) {
            this.available = available;
        }

        @Override
        public Set<EditorCommand> available() {
            return available;
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            directExecutions.add(command);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            lastParameterized = request;
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }
}

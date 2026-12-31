package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class McpAnimationDomainTest {

    @Test
    void readsTimelineWritesKeyframesBezierHandlesPlaybackAndBakesWithIdempotency() {
        final var fixture = new Fixture();
        final var read = fixture.call(McpAnimationDomain.READ, Map.of());
        assertEquals(true, read.get("ok"));
        assertEquals("MainAnim", read.get("animationName"));
        assertEquals(1, read.get("sceneCount"));

        final var setKey = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-key-1",
                        "action",
                        "setScalar",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        15,
                        "value",
                        0.75,
                        "curveType",
                        "BEZIER"));
        assertEquals(true, setKey.get("ok"));
        assertEquals(1, setKey.get("affectedCount"));

        final var setHandles = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-handle-1",
                        "action",
                        "setBezierHandles",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        15,
                        "inHandle",
                        Map.of("frame", 12.0, "value", 0.5, "corner", false),
                        "outHandle",
                        Map.of("frame", 18.0, "value", 0.9, "corner", true)));
        assertEquals(true, setHandles.get("ok"));
        assertEquals(new AnimationBezierHandle(12.0f, 0.5, false), fixture.lastInHandle);
        assertEquals(new AnimationBezierHandle(18.0f, 0.9, true), fixture.lastOutHandle);

        // Idempotent replay does not re-invoke host
        final int callsBeforeReplay = fixture.calls.size();
        final var replay = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-handle-1",
                        "action",
                        "setBezierHandles",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        15,
                        "inHandle",
                        Map.of("frame", 12.0, "value", 0.5, "corner", false),
                        "outHandle",
                        Map.of("frame", 18.0, "value", 0.9, "corner", true)));
        assertEquals(setHandles, replay);
        assertEquals(callsBeforeReplay, fixture.calls.size());

        final var conflict = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of("operationId", "op-handle-1", "action", "remove", "attributeGuid", "attr-1", "frame", 15));
        assertEquals("OPERATION_ID_CONFLICT", conflict.get("error"));

        final var seek = fixture.call(
                McpAnimationDomain.PLAYBACK, Map.of("action", "seek", "sceneGuid", "scene-1", "frame", 24));
        assertEquals(true, seek.get("ok"));
        assertEquals(24, seek.get("playheadFrame"));

        final var bake = fixture.call(
                McpAnimationDomain.BAKE,
                Map.of(
                        "operationId",
                        "op-bake-1",
                        "attributeGuid",
                        "attr-1",
                        "fromFrame",
                        0,
                        "toFrame",
                        10,
                        "stepFrames",
                        5,
                        "curveType",
                        "STEP"));
        assertEquals(true, bake.get("ok"));
        assertEquals(3, bake.get("affectedCount"));

        // Unknown scene actions are rejected at the MCP input schema boundary.
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> fixture.call(
                        McpAnimationDomain.SCENE_WRITE,
                        Map.of("operationId", "op-scene-bogus", "action", "bogusAction")));

        // Verify split version admission and aligned playback/bake capability IDs:
        // READ, PLAYBACK, SCENE_WRITE, KEYFRAME_WRITE, and BAKE (via physics mode) admit 5.0.00..5.3.05;
        // BAKE's animation_curve_bake sub-capability remains 5.2.00..5.3.05.
        for (String toolName : List.of(
                McpAnimationDomain.READ,
                McpAnimationDomain.PLAYBACK,
                McpAnimationDomain.SCENE_WRITE,
                McpAnimationDomain.KEYFRAME_WRITE,
                McpAnimationDomain.BAKE)) {
            final var support = fixture.catalog.registration(toolName).versionSupport();
            assertTrue(support.supportedVersions().contains("5.0.00"), toolName + " must admit 5.0.00");
            assertTrue(support.supportedVersions().contains("5.1.03"), toolName + " must admit 5.1.03");
            assertTrue(support.supportedVersions().contains("5.2.00"), toolName + " must admit 5.2.00");
            assertTrue(support.supportedVersions().contains("5.3.05"), toolName + " must admit 5.3.05");
        }
        assertEquals(
                "cubism.editor-model.animation-playback",
                fixture.catalog
                        .registration(McpAnimationDomain.PLAYBACK)
                        .versionSupport()
                        .providerCapabilityId());
        assertEquals(
                "cubism.editor-model.physics.bake",
                fixture.catalog
                        .registration(McpAnimationDomain.BAKE)
                        .versionSupport()
                        .providerCapabilityId());
        final var curveBakeSubCap =
                fixture.catalog.registration(McpAnimationDomain.BAKE).versionSupport().operations().stream()
                        .filter(op -> "animation_curve_bake".equals(op.operation()))
                        .findFirst()
                        .orElseThrow();
        assertTrue(curveBakeSubCap.supportedVersions().contains("5.0.00"));
        assertTrue(curveBakeSubCap.supportedVersions().contains("5.1.03"));
        assertTrue(curveBakeSubCap.supportedVersions().contains("5.2.00"));
        assertTrue(curveBakeSubCap.supportedVersions().contains("5.3.05"));

        // Physics bake mode on turboism.animation.bake
        final var physicsBake = fixture.call(
                McpAnimationDomain.BAKE,
                Map.ofEntries(
                        Map.entry("operationId", "op-bake-physics-1"),
                        Map.entry("mode", "physics"),
                        Map.entry("sceneGuid", "scene-1"),
                        Map.entry("trackGuid", "track-1"),
                        Map.entry("fromFrame", 0),
                        Map.entry("toFrame", 60),
                        Map.entry("physicsGroupIds", List.of("GroupHair")),
                        Map.entry("outputParameterIds", List.of("ParamHairFront")),
                        Map.entry("physicsFps", 60.0),
                        Map.entry("excludeBreathParameter", true),
                        Map.entry("curveMode", "OPTIMAL_CURVE"),
                        Map.entry("duplicateSceneBackup", true)));
        assertEquals(true, physicsBake.get("ok"));
        assertEquals("bakePhysics", physicsBake.get("action"));
        assertEquals("physics", physicsBake.get("mode"));
        assertEquals(12, physicsBake.get("affectedCount"));
        assertEquals("scene-copy-1", physicsBake.get("createdGuid"));
        assertEquals("scene-copy-1", physicsBake.get("backupSceneGuid"));
        assertEquals("Scene1_COPY", physicsBake.get("backupSceneName"));
        assertEquals(List.of("ParamHairFront"), physicsBake.get("bakedParameterIds"));
        assertEquals(Map.of("ParamHairFront", 12), physicsBake.get("keyframesByParameter"));
        assertEquals("OPTIMAL_CURVE", physicsBake.get("curveMode"));
        assertEquals(60.0, physicsBake.get("physicsFps"));
        assertEquals(1, fixture.physicsBakeRequests.size());
        assertFalse(fixture.physicsBakeRequests.get(0).includeBreath());
        assertTrue(fixture.physicsBakeRequests.get(0).duplicateSceneBackup());

        // Idempotent replay of physics bake returns cached result without re-invoking bakePhysics
        final var physicsBakeReplay = fixture.call(
                McpAnimationDomain.BAKE,
                Map.ofEntries(
                        Map.entry("operationId", "op-bake-physics-1"),
                        Map.entry("mode", "physics"),
                        Map.entry("sceneGuid", "scene-1"),
                        Map.entry("trackGuid", "track-1"),
                        Map.entry("fromFrame", 0),
                        Map.entry("toFrame", 60),
                        Map.entry("physicsGroupIds", List.of("GroupHair")),
                        Map.entry("outputParameterIds", List.of("ParamHairFront")),
                        Map.entry("physicsFps", 60.0),
                        Map.entry("excludeBreathParameter", true),
                        Map.entry("curveMode", "OPTIMAL_CURVE"),
                        Map.entry("duplicateSceneBackup", true)));
        assertEquals(physicsBake, physicsBakeReplay);
        assertEquals(1, fixture.physicsBakeRequests.size());
        assertEquals(
                McpExecutionAffinity.DIRECT,
                fixture.catalog.registration(McpAnimationDomain.BAKE).affinity());

        // LipSync & EyeBlink effect-to-parameter bake modes on turboism.animation.bake
        final var lipSyncBake = fixture.call(
                McpAnimationDomain.BAKE,
                Map.of(
                        "operationId",
                        "op-bake-lipsync-1",
                        "mode",
                        "lipSync",
                        "sceneGuid",
                        "scene-1",
                        "trackGuid",
                        "track-1"));
        assertEquals(true, lipSyncBake.get("ok"));
        assertEquals("bakeLipSync", lipSyncBake.get("action"));
        assertEquals("lipSync", lipSyncBake.get("mode"));
        assertEquals(5, lipSyncBake.get("affectedCount"));
        assertEquals(List.of("ParamMouthOpenY"), lipSyncBake.get("bakedParameterIds"));
        assertEquals(Map.of("ParamMouthOpenY", 5), lipSyncBake.get("keyframesByParameter"));
        assertEquals(true, lipSyncBake.get("clearedSourceEffect"));
        assertTrue(fixture.calls.contains("track.bakeLipSyncToParameters:true"));

        final var eyeBlinkBake = fixture.call(
                McpAnimationDomain.BAKE,
                Map.of(
                        "operationId",
                        "op-bake-eyeblink-1",
                        "mode",
                        "eyeBlink",
                        "sceneGuid",
                        "scene-1",
                        "trackGuid",
                        "track-1",
                        "clearSourceEffect",
                        false));
        assertEquals(true, eyeBlinkBake.get("ok"));
        assertEquals("bakeEyeBlink", eyeBlinkBake.get("action"));
        assertEquals("eyeBlink", eyeBlinkBake.get("mode"));
        assertEquals(4, eyeBlinkBake.get("affectedCount"));
        assertEquals(List.of("ParamEyeLOpen"), eyeBlinkBake.get("bakedParameterIds"));
        assertEquals(Map.of("ParamEyeLOpen", 4), eyeBlinkBake.get("keyframesByParameter"));
        assertEquals(false, eyeBlinkBake.get("clearedSourceEffect"));
        assertTrue(fixture.calls.contains("track.bakeEyeBlinkToParameters:false"));

        final var bakeOps = fixture.catalog
                .registration(McpAnimationDomain.BAKE)
                .versionSupport()
                .operations();
        assertTrue(bakeOps.stream()
                .anyMatch(op -> "animation_lip_sync_bake".equals(op.operation())
                        && op.supportedVersions().contains("5.0.00")
                        && op.supportedVersions().contains("5.3.05")));
        assertTrue(bakeOps.stream()
                .anyMatch(op -> "animation_eye_blink_bake".equals(op.operation())
                        && op.supportedVersions().contains("5.0.00")
                        && op.supportedVersions().contains("5.3.05")));

        // Scene lifecycle & properties
        final var created = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of("operationId", "op-scene-create", "action", "create", "name", "Scene2", "durationFrames", 120));
        assertEquals(true, created.get("ok"));
        assertEquals("scene-created", created.get("createdGuid"));

        final var duplicated = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of(
                        "operationId",
                        "op-scene-dup",
                        "action",
                        "duplicate",
                        "sceneGuid",
                        "scene-1",
                        "name",
                        "Scene1Copy"));
        assertEquals(true, duplicated.get("ok"));
        assertEquals("scene-dup", duplicated.get("createdGuid"));

        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-reorder",
                                        "action",
                                        "reorder",
                                        "sceneGuid",
                                        "scene-1",
                                        "targetIndex",
                                        0))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-scene-delete", "action", "delete", "sceneGuid", "scene-dup"))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-timing",
                                        "action",
                                        "setTiming",
                                        "startFrame",
                                        5,
                                        "durationFrames",
                                        90,
                                        "framesPerSecond",
                                        60.0))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-canvas",
                                        "action",
                                        "setCanvas",
                                        "width",
                                        1280,
                                        "height",
                                        720))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-scene-loop", "action", "setLoopMotion", "loopMotion", false))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-ws",
                                        "action",
                                        "setWorkspaceRange",
                                        "startFrame",
                                        10,
                                        "endFrame",
                                        50))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-scene-tag", "action", "setTag", "tag", "idle"))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-marker",
                                        "action",
                                        "setMarker",
                                        "frame",
                                        12,
                                        "label",
                                        "Beat"))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-scene-rm-marker", "action", "removeMarker", "frame", 12))
                        .get("ok"));
        final var addedGroup = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of("operationId", "op-scene-add-grp", "action", "addGroupTrack", "name", "FX"));
        assertEquals(true, addedGroup.get("ok"));
        assertEquals("group-added", addedGroup.get("createdGuid"));
        final var addedTypedTrack = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of("operationId", "op-scene-add-track", "action", "addTrack", "trackKind", "SOUND", "name", "BGM"));
        assertEquals(true, addedTypedTrack.get("ok"));
        assertEquals("track-added-SOUND", addedTypedTrack.get("createdGuid"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-reorder-tr",
                                        "action",
                                        "reorderTrack",
                                        "trackGuid",
                                        "track-1",
                                        "targetIndex",
                                        0))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-rm-tr",
                                        "action",
                                        "removeTrack",
                                        "trackGuid",
                                        "group-added"))
                        .get("ok"));

        // Track properties and child hierarchy
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-tr-props",
                                        "action",
                                        "setTrackProperties",
                                        "trackGuid",
                                        "track-1",
                                        "name",
                                        "ModelRenamed",
                                        "startFrame",
                                        2,
                                        "durationFrames",
                                        40,
                                        "visible",
                                        false,
                                        "editable",
                                        false,
                                        "muted",
                                        true,
                                        "repeat",
                                        true))
                        .get("ok"));
        final var childGrp = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of("operationId", "op-tr-child", "action", "addChildGroup", "trackGuid", "track-1", "name", "Sub"));
        assertEquals(true, childGrp.get("ok"));
        assertEquals("child-group-added", childGrp.get("createdGuid"));
        final var childTyped = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of(
                        "operationId",
                        "op-tr-child-typed",
                        "action",
                        "addChildTrack",
                        "trackGuid",
                        "track-1",
                        "trackKind",
                        "TEXT",
                        "name",
                        "Caption"));
        assertEquals(true, childTyped.get("ok"));
        assertEquals("child-track-added-TEXT", childTyped.get("createdGuid"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-tr-ud-set",
                                        "action",
                                        "setTrackUserDataEvent",
                                        "trackGuid",
                                        "track-1",
                                        "frame",
                                        15,
                                        "value",
                                        "Footstep"))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-tr-ud-rm",
                                        "action",
                                        "removeTrackUserDataEvent",
                                        "trackGuid",
                                        "track-1",
                                        "frame",
                                        15))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.KEYFRAME_WRITE,
                                Map.ofEntries(
                                        Map.entry("operationId", "op-attr-props"),
                                        Map.entry("action", "setAttributeProperties"),
                                        Map.entry("attributeGuid", "attr-1"),
                                        Map.entry("active", false),
                                        Map.entry("editable", false),
                                        Map.entry("freezeMode", true),
                                        Map.entry("shyMode", true),
                                        Map.entry("adaptType", "RELATIVE"),
                                        Map.entry("repeat", true),
                                        Map.entry("repeatMin", -180.0),
                                        Map.entry("repeatMax", 180.0),
                                        Map.entry("readOnly", true)))
                        .get("ok"));
        assertTrue(fixture.calls.contains("attr.setActive:false"));
        assertTrue(fixture.calls.contains("attr.setEditable:false"));
        assertTrue(fixture.calls.contains("attr.setFreezeMode:true"));
        assertTrue(fixture.calls.contains("attr.setShyMode:true"));
        assertTrue(fixture.calls.contains("attr.setAdaptType:RELATIVE"));
        assertTrue(fixture.calls.contains("attr.setRepeat:true"));
        assertTrue(fixture.calls.contains("attr.setRepeatRange:-180.0:180.0"));
        assertTrue(fixture.calls.contains("attr.setReadOnly:true"));

        // Verify turboism.animation.read projects the new attribute properties
        final var attrRead = fixture.call(McpAnimationDomain.READ, Map.of("sceneGuid", "scene-1"));
        assertEquals(true, attrRead.get("ok"));
        @SuppressWarnings("unchecked")
        final var readScenes = (List<Map<String, Object>>) attrRead.get("scenes");
        @SuppressWarnings("unchecked")
        final var readTracks = (List<Map<String, Object>>) readScenes.get(0).get("tracks");
        @SuppressWarnings("unchecked")
        final var readAttrs = (List<Map<String, Object>>) readTracks.get(0).get("attributes");
        final var readAttr0 = readAttrs.get(0);
        assertEquals(true, readAttr0.get("freezeMode"));
        assertEquals(true, readAttr0.get("shyMode"));
        assertEquals("RELATIVE", readAttr0.get("adaptType"));
        assertEquals(true, readAttr0.get("repeat"));
        assertEquals(-180.0, ((Number) readAttr0.get("repeatMin")).doubleValue());
        assertEquals(180.0, ((Number) readAttr0.get("repeatMax")).doubleValue());
        assertEquals(true, readAttr0.get("readOnly"));

        // Verify mismatched repeatMin without repeatMax is rejected
        final var partialRepeat = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-attr-props-partial-repeat",
                        "action",
                        "setAttributeProperties",
                        "attributeGuid",
                        "attr-1",
                        "repeatMin",
                        0.0));
        assertEquals(false, partialRepeat.get("ok"));
        assertTrue(fixture.calls.contains("track.setUserDataEvent:15:Footstep"));
        assertTrue(fixture.calls.contains("track.removeUserDataEvent:15"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-tr-mv-child",
                                        "action",
                                        "moveChildTrack",
                                        "trackGuid",
                                        "track-1",
                                        "childTrackGuid",
                                        "child-group-added",
                                        "targetIndex",
                                        0))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-tr-rm-child",
                                        "action",
                                        "removeChildTrack",
                                        "trackGuid",
                                        "track-1",
                                        "childTrackGuid",
                                        "child-group-added"))
                        .get("ok"));

        // dropSession clears idempotency state
        fixture.domain.dropSession("session-1");
        final var afterDrop = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of("operationId", "op-handle-1", "action", "remove", "attributeGuid", "attr-1", "frame", 15));
        assertEquals(true, afterDrop.get("ok"));
    }

    @Test
    void readsAndWritesEffectsOnMoc3Track() {
        final var fixture = new Fixture(true);

        final var effectsRead = fixture.call(
                McpAnimationDomain.EFFECTS_READ, Map.of("sceneGuid", "scene-1", "trackGuid", "track-moc3-1"));
        assertEquals(true, effectsRead.get("ok"));
        assertEquals(true, ((Map<?, ?>) effectsRead.get("eyeBlinkEffect")).get("active"));
        assertEquals(true, ((Map<?, ?>) effectsRead.get("lipSyncEffect")).get("active"));

        final var eyeBlinkWrite = fixture.call(
                McpAnimationDomain.EFFECTS_WRITE,
                Map.of(
                        "operationId",
                        "op-moc3-eb",
                        "action",
                        "setEyeBlink",
                        "trackGuid",
                        "track-moc3-1",
                        "active",
                        false,
                        "name",
                        "Moc3EyeBlink",
                        "targetParameterIds",
                        List.of("ParamEyeLOpen", "ParamEyeROpen"),
                        "invert",
                        true,
                        "relative",
                        false));
        assertEquals(true, eyeBlinkWrite.get("ok"));
        assertTrue(fixture.calls.contains("moc3.setEyeBlinkEffect:false:Moc3EyeBlink:true"));

        final var lipSyncWrite = fixture.call(
                McpAnimationDomain.EFFECTS_WRITE,
                Map.of(
                        "operationId",
                        "op-moc3-ls",
                        "action",
                        "setLipSync",
                        "trackGuid",
                        "track-moc3-1",
                        "active",
                        true,
                        "name",
                        "Moc3LipSync",
                        "targetParameterIds",
                        List.of("ParamMouthOpenY"),
                        "syncTrackGuid",
                        "audio-1",
                        "invert",
                        false,
                        "relative",
                        true));
        assertEquals(true, lipSyncWrite.get("ok"));
        assertTrue(fixture.calls.contains("moc3.setLipSyncEffect:true:Moc3LipSync:true"));
    }

    @Test
    void readsAndWritesEffectsNativeFadesAndAnimationTemplates() {
        final var fixture = new Fixture();

        // Read effects
        final var effectsRead =
                fixture.call(McpAnimationDomain.EFFECTS_READ, Map.of("sceneGuid", "scene-1", "trackGuid", "track-1"));
        assertEquals(true, effectsRead.get("ok"));
        assertEquals(true, ((Map<?, ?>) effectsRead.get("eyeBlinkEffect")).get("active"));
        assertEquals(true, ((Map<?, ?>) effectsRead.get("lipSyncEffect")).get("active"));

        // Write EyeBlink & LipSync effects
        final var eyeBlinkWrite = fixture.call(
                McpAnimationDomain.EFFECTS_WRITE,
                Map.of(
                        "operationId",
                        "op-effects-eb",
                        "action",
                        "setEyeBlink",
                        "trackGuid",
                        "track-1",
                        "active",
                        true,
                        "name",
                        "EyeBlink",
                        "targetParameterIds",
                        List.of("ParamEyeLOpen", "ParamEyeROpen"),
                        "invert",
                        false,
                        "relative",
                        false));
        assertEquals(true, eyeBlinkWrite.get("ok"));
        assertTrue(fixture.calls.contains("track.setEyeBlinkEffect:true:EyeBlink:false"));

        final var lipSyncWrite = fixture.call(
                McpAnimationDomain.EFFECTS_WRITE,
                Map.of(
                        "operationId",
                        "op-effects-ls",
                        "action",
                        "setLipSync",
                        "trackGuid",
                        "track-1",
                        "active",
                        false,
                        "name",
                        "LipSync",
                        "targetParameterIds",
                        List.of("ParamMouthOpenY"),
                        "syncTrackGuid",
                        "audio-1",
                        "invert",
                        false,
                        "relative",
                        true));
        assertEquals(true, lipSyncWrite.get("ok"));
        assertTrue(fixture.calls.contains("track.setLipSyncEffect:false:LipSync:true"));

        // Native fade write & clear via keyframe.write setFade
        final var fadeWrite = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-fade-1",
                        "action",
                        "setFade",
                        "attributeGuid",
                        "attr-1",
                        "fadeInMillis",
                        250,
                        "fadeOutMillis",
                        500));
        assertEquals(true, fadeWrite.get("ok"));
        assertTrue(fixture.calls.contains("attr.setFadeMillis:250:500"));

        final var clearArgs = new java.util.LinkedHashMap<String, Object>();
        clearArgs.put("operationId", "op-fade-clear");
        clearArgs.put("action", "setFade");
        clearArgs.put("attributeGuid", "attr-1");
        clearArgs.put("fadeInMillis", null);
        clearArgs.put("fadeOutMillis", null);
        final var fadeClear = fixture.call(McpAnimationDomain.KEYFRAME_WRITE, clearArgs);
        assertEquals(true, fadeClear.get("ok"));
        assertTrue(fixture.calls.contains("attr.setFadeMillis:clear:clear"));

        // Capture & apply animation template
        final var templateRead = fixture.call(
                McpAnimationDomain.TEMPLATE_READ,
                Map.of("sceneGuid", "scene-1", "trackGuid", "track-1", "startFrame", 0, "endFrame", 10));
        assertEquals(true, templateRead.get("ok"));
        assertEquals(1, ((List<?>) templateRead.get("rows")).size());

        final var templateApply = fixture.call(
                McpAnimationDomain.TEMPLATE_APPLY,
                Map.of(
                        "operationId",
                        "op-tpl-1",
                        "sceneGuid",
                        "scene-1",
                        "targetTrackGuid",
                        "track-1",
                        "targetStartFrame",
                        15,
                        "replaceExisting",
                        false,
                        "template",
                        Map.of(
                                "startFrame",
                                0,
                                "endFrame",
                                10,
                                "rows",
                                List.of(Map.of(
                                        "attributeId",
                                        "ParamAngleX",
                                        "keyframes",
                                        List.of(Map.of("frame", 0, "value", 1.5)))))));
        assertEquals(true, templateApply.get("ok"));
        assertEquals(1, templateApply.get("matchedAttributes"));
        assertTrue(fixture.calls.contains("scene.applyTemplate:track-1:15:false"));
    }

    @Test
    void readsAndWritesFormAnimationEffectTimeRemappingAndDiagnostics() {
        final var fixture = new Fixture();

        // 1. projectTrack in animation.read includes formEditEffect
        final var timelineRead =
                fixture.call(McpAnimationDomain.READ, Map.of("sceneGuid", "scene-1", "includeFormAnimation", true));
        assertEquals(true, timelineRead.get("ok"));
        final var scenes = (List<?>) timelineRead.get("scenes");
        final var sceneMap = (Map<?, ?>) scenes.get(0);
        final var trackMap = (Map<?, ?>) ((List<?>) sceneMap.get("tracks")).get(0);
        final var trackFormEdit = (Map<?, ?>) trackMap.get("formEditEffect");
        assertEquals(true, trackFormEdit.get("applyEditResult"));
        assertEquals(false, trackFormEdit.get("localFormAnimation"));
        assertEquals(false, trackFormEdit.get("flattenView"));

        // 2. formRead defaults to compact mode (no duplicated top-level points/originalPoints/interpolatedForm)
        final var formRead = fixture.call(
                McpAnimationDomain.FORM_READ, Map.of("sceneGuid", "scene-1", "trackGuid", "track-1", "sampleFrame", 5));
        assertEquals(true, formRead.get("ok"));
        assertEquals(true, ((Map<?, ?>) formRead.get("formEditEffect")).get("applyEditResult"));
        final var formTracks = (List<?>) formRead.get("tracks");
        assertEquals(1, formTracks.size());
        final var ft = (Map<?, ?>) formTracks.get(0);
        assertEquals("obj-form-1", ft.get("objectGuid"));
        assertEquals("parent-deformer-9", ft.get("parentDeformerGuid"));
        assertEquals(true, ft.get("topologyMatched"));
        final var kfs = (List<?>) ft.get("keyframes");
        assertEquals(1, kfs.size());
        final var kf0 = (Map<?, ?>) kfs.get(0);
        assertFalse(kf0.containsKey("points"), "compact mode must omit legacy top-level points");
        assertFalse(kf0.containsKey("originalPoints"), "compact mode must omit legacy top-level originalPoints");
        final var origState = (Map<?, ?>) kf0.get("originalState");
        assertEquals(1, ((List<?>) origState.get("points")).size());
        final var timeRemap = (Map<?, ?>) ft.get("timeRemapping");
        assertEquals("attr-timeremap-1", timeRemap.get("guid"));
        assertFalse(ft.containsKey("interpolatedForm"), "compact mode must omit legacy interpolatedForm");
        final var interpState = (Map<?, ?>) ft.get("interpolatedFormState");
        final var interpPts = (List<?>) interpState.get("points");
        assertEquals(1, interpPts.size());
        assertEquals(2.5, ((Number) ((Map<?, ?>) interpPts.get(0)).get("x")).doubleValue(), 1e-4);

        // 2b. includeLegacyPoints=true restores top-level originalPoints and interpolatedForm reusing projected lists
        final var legacyFormRead = fixture.call(
                McpAnimationDomain.FORM_READ,
                Map.of("sceneGuid", "scene-1", "trackGuid", "track-1", "sampleFrame", 5, "includeLegacyPoints", true));
        assertEquals(true, legacyFormRead.get("ok"));
        final var legacyFt = (Map<?, ?>) ((List<?>) legacyFormRead.get("tracks")).get(0);
        final var legacyKf0 = (Map<?, ?>) ((List<?>) legacyFt.get("keyframes")).get(0);
        assertEquals(1, ((List<?>) legacyKf0.get("originalPoints")).size());
        final var interp = (List<?>) legacyFt.get("interpolatedForm");
        assertEquals(1, interp.size());
        assertEquals(2.5, ((Number) ((Map<?, ?>) interp.get(0)).get("x")).doubleValue(), 1e-4);

        // 3. keyframeWrite can target the time-remapping attribute GUID directly
        final var remapWrite = fixture.call(
                McpAnimationDomain.KEYFRAME_WRITE,
                Map.of(
                        "operationId",
                        "op-remap-kf-1",
                        "action",
                        "setScalar",
                        "attributeGuid",
                        "attr-timeremap-1",
                        "frame",
                        5,
                        "value",
                        0.5));
        assertEquals(true, remapWrite.get("ok"));
        assertTrue(fixture.calls.contains("timeRemap.setKeyframe:5:0.5"));

        // 4. formWrite setFormEditEffect & resetFormKeyframe with operationId idempotency
        final var setEffectArgs = Map.<String, Object>of(
                "operationId",
                "op-form-edit-1",
                "action",
                "setFormEditEffect",
                "trackGuid",
                "track-1",
                "applyEditResult",
                false,
                "localFormAnimation",
                true,
                "flattenView",
                true);
        final var setEffect1 = fixture.call(McpAnimationDomain.FORM_WRITE, setEffectArgs);
        assertEquals(true, setEffect1.get("ok"));
        assertTrue(fixture.calls.contains("track.setFormEditEffect:false:true:true"));
        final int callCountAfterSet = fixture.calls.size();
        final var setEffectReplay = fixture.call(McpAnimationDomain.FORM_WRITE, setEffectArgs);
        assertEquals(true, setEffectReplay.get("ok"));
        assertEquals(callCountAfterSet, fixture.calls.size(), "idempotent replay must not re-invoke host");

        final var resetArgs = Map.<String, Object>of(
                "operationId",
                "op-form-reset-1",
                "action",
                "resetFormKeyframe",
                "trackGuid",
                "track-1",
                "objectGuid",
                "obj-form-1",
                "scope",
                "GLOBAL",
                "frame",
                10);
        final var reset1 = fixture.call(McpAnimationDomain.FORM_WRITE, resetArgs);
        assertEquals(true, reset1.get("ok"));
        assertTrue(fixture.calls.contains("form.resetKeyframe:obj-form-1:GLOBAL:10"));
    }

    @Test
    void formWriteCreateFormKeyframeHonorsCopyPreviousFormSemantics() {
        final var fixture = new Fixture();

        final var createTrue = fixture.call(
                McpAnimationDomain.FORM_WRITE,
                Map.of(
                        "operationId",
                        "op-form-create-true",
                        "action",
                        "createFormKeyframe",
                        "trackGuid",
                        "track-1",
                        "objectGuid",
                        "obj-form-1",
                        "scope",
                        "GLOBAL",
                        "frame",
                        15,
                        "copyPreviousForm",
                        true));
        assertEquals(true, createTrue.get("ok"));
        assertTrue(fixture.calls.contains("form.createKeyframe:obj-form-1:GLOBAL:15:true"));

        final var createFalse = fixture.call(
                McpAnimationDomain.FORM_WRITE,
                Map.of(
                        "operationId",
                        "op-form-create-false",
                        "action",
                        "createFormKeyframe",
                        "trackGuid",
                        "track-1",
                        "objectGuid",
                        "obj-form-1",
                        "scope",
                        "LOCAL",
                        "frame",
                        20,
                        "copyPreviousForm",
                        false));
        assertEquals(true, createFalse.get("ok"));
        assertTrue(fixture.calls.contains("form.createKeyframe:obj-form-1:LOCAL:20:false"));

        final var createDefault = fixture.call(
                McpAnimationDomain.FORM_WRITE,
                Map.of(
                        "operationId",
                        "op-form-create-default",
                        "action",
                        "createFormKeyframe",
                        "trackGuid",
                        "track-1",
                        "objectGuid",
                        "obj-form-1",
                        "scope",
                        "GLOBAL",
                        "frame",
                        25));
        assertEquals(true, createDefault.get("ok"));
        assertTrue(fixture.calls.contains("form.createKeyframe:obj-form-1:GLOBAL:25:true"));

        final int callsBeforeInvalid = fixture.calls.size();
        assertThrows(
                dev.turboism.plugin.mcp.domain.common.McpToolCatalog.SchemaMismatch.class,
                () -> fixture.call(
                        McpAnimationDomain.FORM_WRITE,
                        Map.of(
                                "operationId",
                                "op-form-create-invalid",
                                "action",
                                "createFormKeyframe",
                                "trackGuid",
                                "track-1",
                                "objectGuid",
                                "obj-form-1",
                                "scope",
                                "GLOBAL",
                                "frame",
                                30,
                                "copyPreviousForm",
                                "false")));
        assertEquals(callsBeforeInvalid, fixture.calls.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void formAnimationSchemaAndDomainRoundTripExercisesAllNewChannels() {
        final var fixture = new Fixture();
        final var writeDef = McpAnimationSchemas.formWriteDefinition();
        final var writeInputSchema = (Map<String, Object>) writeDef.get("inputSchema");
        final var writeOutputSchema = (Map<String, Object>) writeDef.get("outputSchema");
        final var readDef = McpAnimationSchemas.formReadDefinition();
        final var readInputSchema = (Map<String, Object>) readDef.get("inputSchema");
        final var readOutputSchema = (Map<String, Object>) readDef.get("outputSchema");

        // 1. Validate FORM_WRITE inputSchema accepts all new Form Animation patch channels
        final var updateArgs = new java.util.LinkedHashMap<String, Object>();
        updateArgs.put("operationId", "op-form-patch-all");
        updateArgs.put("action", "updateFormKeyframe");
        updateArgs.put("sceneGuid", "scene-1");
        updateArgs.put("trackGuid", "track-1");
        updateArgs.put("objectGuid", "obj-form-1");
        updateArgs.put("scope", "GLOBAL");
        updateArgs.put("frame", 10);
        updateArgs.put("points", List.of(Map.of("x", 1.5, "y", 2.5)));
        updateArgs.put("drawOrder", 650);
        updateArgs.put("opacity", 0.75);
        updateArgs.put("multiplyColor", Map.of("red", 0.9, "green", 0.8, "blue", 0.7, "alpha", 1.0));
        updateArgs.put("screenColor", Map.of("red", 0.1, "green", 0.2, "blue", 0.3));
        updateArgs.put(
                "rotation",
                Map.of(
                        "angle",
                        25.0,
                        "originX",
                        10.0,
                        "originY",
                        -5.0,
                        "scale",
                        1.25,
                        "reflectedX",
                        true,
                        "reflectedY",
                        false));
        updateArgs.put(
                "artPathPoints",
                List.of(Map.of(
                        "pointId",
                        "ap-1",
                        "x",
                        1.5,
                        "y",
                        2.5,
                        "width",
                        4.0,
                        "opacity",
                        0.8,
                        "color",
                        Map.of("red", 0.4, "green", 0.5, "blue", 0.6, "alpha", 1.0),
                        "corner",
                        true)));

        assertTrue(
                dev.turboism.plugin.mcp.support.McpJsonSchema.validates(updateArgs, writeInputSchema),
                () -> "FORM_WRITE inputSchema rejected valid multi-channel payload: "
                        + dev.turboism.plugin.mcp.support.McpJsonSchema.explain(updateArgs, writeInputSchema));

        // Out-of-range and unknown properties are still rejected by closed inputSchema
        final var badDrawOrder = new java.util.LinkedHashMap<String, Object>(updateArgs);
        badDrawOrder.put("drawOrder", 1001);
        assertFalse(dev.turboism.plugin.mcp.support.McpJsonSchema.validates(badDrawOrder, writeInputSchema));

        final var badScale = new java.util.LinkedHashMap<String, Object>(updateArgs);
        badScale.put(
                "rotation",
                Map.of(
                        "angle",
                        0.0,
                        "originX",
                        0.0,
                        "originY",
                        0.0,
                        "scale",
                        0.0,
                        "reflectedX",
                        false,
                        "reflectedY",
                        false));
        assertFalse(dev.turboism.plugin.mcp.support.McpJsonSchema.validates(badScale, writeInputSchema));

        final var unknownProp = new java.util.LinkedHashMap<String, Object>(updateArgs);
        unknownProp.put("unexpectedField", true);
        assertFalse(dev.turboism.plugin.mcp.support.McpJsonSchema.validates(unknownProp, writeInputSchema));

        // 2. Domain round-trip: FORM_WRITE parses all channels into AnimationFormPatch
        final var writeResponse = fixture.call(McpAnimationDomain.FORM_WRITE, updateArgs);
        assertEquals(true, writeResponse.get("ok"));
        assertTrue(
                dev.turboism.plugin.mcp.support.McpJsonSchema.validates(writeResponse, writeOutputSchema),
                () -> "FORM_WRITE outputSchema rejected response: "
                        + dev.turboism.plugin.mcp.support.McpJsonSchema.explain(writeResponse, writeOutputSchema));
        final var capturedPatch = fixture.lastFormPatch;
        assertNotNull(capturedPatch, "updateKeyframe(AnimationFormPatch) should have been invoked");
        assertEquals(Optional.of(650), capturedPatch.drawOrder());
        assertEquals(0.75f, capturedPatch.opacity().orElseThrow(), 1e-4f);
        assertEquals(0.9f, capturedPatch.multiplyColor().orElseThrow().red(), 1e-4f);
        assertEquals(1.0f, capturedPatch.screenColor().orElseThrow().alpha(), 1e-4f);
        assertEquals(25.0f, capturedPatch.rotation().orElseThrow().angle(), 1e-4f);
        assertTrue(capturedPatch.rotation().orElseThrow().reflectedX());
        final var capturedArtPts = capturedPatch.artPathPoints().orElseThrow();
        assertEquals(1, capturedArtPts.size());
        assertEquals(Optional.of("ap-1"), capturedArtPts.get(0).pointId());
        assertEquals(4.0f, capturedArtPts.get(0).width(), 1e-4f);
        assertTrue(capturedArtPts.get(0).corner());

        // 3. Domain + schema round-trip: FORM_READ returns targetState, originalState, and interpolatedFormState
        final var readArgs = Map.<String, Object>of("sceneGuid", "scene-1", "trackGuid", "track-1", "sampleFrame", 5);
        assertTrue(dev.turboism.plugin.mcp.support.McpJsonSchema.validates(readArgs, readInputSchema));
        final var readResponse = fixture.call(McpAnimationDomain.FORM_READ, readArgs);
        assertEquals(true, readResponse.get("ok"));
        assertTrue(
                dev.turboism.plugin.mcp.support.McpJsonSchema.validates(readResponse, readOutputSchema),
                () -> "FORM_READ outputSchema rejected response: "
                        + dev.turboism.plugin.mcp.support.McpJsonSchema.explain(readResponse, readOutputSchema));

        final var tracks = (List<Map<String, Object>>) readResponse.get("tracks");
        final var track0 = tracks.get(0);
        final var kf0 = ((List<Map<String, Object>>) track0.get("keyframes")).get(0);
        final var targetState = (Map<String, Object>) kf0.get("targetState");
        assertNotNull(targetState);
        assertEquals(650, targetState.get("drawOrder"));
        assertEquals(0.75, ((Number) targetState.get("opacity")).doubleValue(), 1e-4);
        assertNotNull(targetState.get("multiplyColor"));
        assertNotNull(targetState.get("screenColor"));
        assertNotNull(targetState.get("rotation"));
        final var targetArtPts = (List<Map<String, Object>>) targetState.get("artPathPoints");
        assertEquals("ap-1", targetArtPts.get(0).get("pointId"));
        assertNotNull(kf0.get("originalState"));

        final var interpState = (Map<String, Object>) track0.get("interpolatedFormState");
        assertNotNull(interpState);
        assertEquals(575, interpState.get("drawOrder"));
        assertEquals(0.875, ((Number) interpState.get("opacity")).doubleValue(), 1e-4);
        assertFalse(kf0.containsKey("points"));
        assertFalse(kf0.containsKey("originalPoints"));
        assertFalse(track0.containsKey("interpolatedForm"));

        // 4. Legacy mode round-trip validates against both inputSchema and outputSchema and reuses point list refs
        final var legacyReadArgs = Map.<String, Object>of(
                "sceneGuid", "scene-1", "trackGuid", "track-1", "sampleFrame", 5, "includeLegacyPoints", true);
        assertTrue(dev.turboism.plugin.mcp.support.McpJsonSchema.validates(legacyReadArgs, readInputSchema));
        final var legacyResponse = fixture.call(McpAnimationDomain.FORM_READ, legacyReadArgs);
        assertEquals(true, legacyResponse.get("ok"));
        assertTrue(
                dev.turboism.plugin.mcp.support.McpJsonSchema.validates(legacyResponse, readOutputSchema),
                () -> "FORM_READ outputSchema rejected legacy response: "
                        + dev.turboism.plugin.mcp.support.McpJsonSchema.explain(legacyResponse, readOutputSchema));
        final var legacyTrack0 = ((List<Map<String, Object>>) legacyResponse.get("tracks")).get(0);
        final var legacyKf0 = ((List<Map<String, Object>>) legacyTrack0.get("keyframes")).get(0);
        final var legacyTargetState = (Map<String, Object>) legacyKf0.get("targetState");
        final var legacyOrigState = (Map<String, Object>) legacyKf0.get("originalState");
        final var legacyInterpState = (Map<String, Object>) legacyTrack0.get("interpolatedFormState");
        org.junit.jupiter.api.Assertions.assertSame(legacyTargetState.get("points"), legacyKf0.get("points"));
        org.junit.jupiter.api.Assertions.assertSame(legacyOrigState.get("points"), legacyKf0.get("originalPoints"));
        org.junit.jupiter.api.Assertions.assertSame(
                legacyInterpState.get("points"), legacyTrack0.get("interpolatedForm"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void formReadUsesBatchSnapshotOnceWithoutRedundantInterpolationAndHalvesMultiMeshPayload() throws Exception {
        final int meshCount = 20;
        final int keyframeCount = 20;
        final int vertexCount = 300;
        final List<dev.turboism.sdk.cubism.model.AnimationFormPoint> targetPoints =
                new java.util.ArrayList<>(vertexCount);
        final List<dev.turboism.sdk.cubism.model.AnimationFormPoint> origPoints =
                new java.util.ArrayList<>(vertexCount);
        for (int v = 0; v < vertexCount; v++) {
            targetPoints.add(new dev.turboism.sdk.cubism.model.AnimationFormPoint(v * 0.5 + 1.25, v * -0.25 + 3.75));
            origPoints.add(new dev.turboism.sdk.cubism.model.AnimationFormPoint(v * 0.5, v * -0.25));
        }
        final var targetState = dev.turboism.sdk.cubism.model.AnimationFormState.ofPoints(targetPoints);
        final var origState = dev.turboism.sdk.cubism.model.AnimationFormState.ofPoints(origPoints);
        final List<dev.turboism.sdk.cubism.model.AnimationFormObjectTrack> meshTracks =
                new java.util.ArrayList<>(meshCount);
        for (int m = 0; m < meshCount; m++) {
            final List<dev.turboism.sdk.cubism.model.AnimationFormKeyframe> kfs =
                    new java.util.ArrayList<>(keyframeCount);
            for (int k = 0; k < keyframeCount; k++) {
                kfs.add(new dev.turboism.sdk.cubism.model.AnimationFormKeyframe(
                        k * 5, targetPoints, origPoints, Optional.of(targetState), Optional.of(origState)));
            }
            meshTracks.add(new dev.turboism.sdk.cubism.model.AnimationFormObjectTrack(
                    "mesh-" + m,
                    "ArtMesh_" + m,
                    dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                    kfs,
                    Optional.empty(),
                    Optional.of(true)));
        }

        final var snapshotCalls = new java.util.concurrent.atomic.AtomicInteger();
        final var legacyTracksCalls = new java.util.concurrent.atomic.AtomicInteger();
        final var legacyTimeRemapCalls = new java.util.concurrent.atomic.AtomicInteger();
        final var legacyInterpCalls = new java.util.concurrent.atomic.AtomicInteger();
        final var legacyInterpStateCalls = new java.util.concurrent.atomic.AtomicInteger();

        final dev.turboism.sdk.cubism.model.AnimationFormAnimation batchOnlyForm =
                new dev.turboism.sdk.cubism.model.AnimationFormAnimation() {
                    @Override
                    public List<dev.turboism.sdk.cubism.model.AnimationFormObjectTrack> tracks() {
                        legacyTracksCalls.incrementAndGet();
                        return meshTracks;
                    }

                    @Override
                    public Optional<AnimationAttribute> timeRemappingAttribute(
                            final String objectGuid, final dev.turboism.sdk.cubism.model.AnimationFormScope scope) {
                        legacyTimeRemapCalls.incrementAndGet();
                        return Optional.empty();
                    }

                    @Override
                    public Optional<List<dev.turboism.sdk.cubism.model.AnimationFormPoint>> interpolatedForm(
                            final String objectGuid,
                            final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                            final int frame) {
                        legacyInterpCalls.incrementAndGet();
                        throw new AssertionError("FORM_READ must not call interpolatedForm");
                    }

                    @Override
                    public Optional<dev.turboism.sdk.cubism.model.AnimationFormState> interpolatedFormState(
                            final String objectGuid,
                            final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                            final int frame) {
                        legacyInterpStateCalls.incrementAndGet();
                        return Optional.of(targetState);
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot> readObjectSnapshots(
                            final Optional<dev.turboism.sdk.cubism.model.AnimationFormScope> scope,
                            final Optional<String> objectGuid,
                            final Optional<Integer> sampleFrame) {
                        snapshotCalls.incrementAndGet();
                        return meshTracks.stream()
                                .map(t -> new dev.turboism.sdk.cubism.model.AnimationFormObjectSnapshot(
                                        t,
                                        Optional.empty(),
                                        sampleFrame.isPresent() ? Optional.of(targetState) : Optional.empty()))
                                .toList();
                    }
                };

        final var fixture = new Fixture();
        fixture.overrideFormAnimation = batchOnlyForm;

        final var compactResp = fixture.call(
                McpAnimationDomain.FORM_READ, Map.of("sceneGuid", "scene-1", "trackGuid", "track-1", "sampleFrame", 5));
        assertEquals(true, compactResp.get("ok"));
        assertEquals(1, snapshotCalls.get(), "FORM_READ must issue exactly one readObjectSnapshots batch call");
        assertEquals(0, legacyTracksCalls.get());
        assertEquals(0, legacyTimeRemapCalls.get());
        assertEquals(0, legacyInterpCalls.get());
        assertEquals(0, legacyInterpStateCalls.get());

        final var legacyResp = fixture.call(
                McpAnimationDomain.FORM_READ,
                Map.of("sceneGuid", "scene-1", "trackGuid", "track-1", "sampleFrame", 5, "includeLegacyPoints", true));
        assertEquals(true, legacyResp.get("ok"));
        assertEquals(2, snapshotCalls.get());
        assertEquals(0, legacyInterpCalls.get());

        final int compactBytes = dev.turboism.sdk.json.Json.stringify(compactResp)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
                .length;
        final int legacyBytes = dev.turboism.sdk.json.Json.stringify(legacyResp)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
                .length;
        final double reduction = 1.0 - ((double) compactBytes / (double) legacyBytes);
        assertTrue(
                reduction >= 0.45 && reduction <= 0.55,
                () -> "Expected ~49% JSON payload reduction for 20x300x20 ArtMeshes, got compact="
                        + compactBytes
                        + " legacy="
                        + legacyBytes
                        + " reduction="
                        + String.format("%.2f%%", reduction * 100.0));
    }

    @Test
    void physicsBakeDoesNotBlockUiThreadWhileAsyncStageIsPending() throws Exception {
        final var uiExecutor =
                java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "mcp-test-ui"));
        final var workerExecutor =
                java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "mcp-test-worker"));
        try {
            final var bakeStarted = new java.util.concurrent.CountDownLatch(1);
            final var bakeFuture = new java.util.concurrent.CompletableFuture<PhysicsSettings.PhysicsBakeResult>();
            final var fixture = new Fixture(uiExecutor, req -> {
                bakeStarted.countDown();
                return bakeFuture;
            });

            final var callFuture = workerExecutor.submit(() -> fixture.call(
                    McpAnimationDomain.BAKE,
                    Map.of(
                            "operationId",
                            "op-bake-nonblocking",
                            "mode",
                            "physics",
                            "animationName",
                            "MainAnim",
                            "sceneGuid",
                            "scene-1",
                            "trackGuid",
                            "track-1")));

            assertTrue(bakeStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));

            // Prove the UI thread is completely responsive while bakePhysicsAsync is pending.
            final var uiProbe = uiExecutor.submit(() -> "ui-free");
            assertEquals("ui-free", uiProbe.get(2, java.util.concurrent.TimeUnit.SECONDS));

            bakeFuture.complete(new PhysicsSettings.PhysicsBakeResult(
                    "MainAnim",
                    "scene-1",
                    "track-1",
                    0,
                    60,
                    30.0,
                    PhysicsSettings.CurveMode.EVERY_FRAME,
                    Optional.empty(),
                    7,
                    Map.of(new ParameterId("ParamHairFront"), 7)));

            final var response = callFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(true, response.get("ok"));
            assertEquals(7, response.get("affectedCount"));
        } finally {
            workerExecutor.shutdownNow();
            uiExecutor.shutdownNow();
        }
    }

    @Test
    void physicsBakePropagatesCancellationAndCancelsUpstreamFuture() throws Exception {
        final var uiExecutor =
                java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "mcp-test-ui"));
        final var workerExecutor =
                java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "mcp-test-worker"));
        try {
            final var registry = new McpRequestRegistry();
            final var bakeStarted = new java.util.concurrent.CountDownLatch(1);
            final var bakeFuture = new java.util.concurrent.CompletableFuture<PhysicsSettings.PhysicsBakeResult>();
            final var fixture = new Fixture(uiExecutor, req -> {
                bakeStarted.countDown();
                return bakeFuture;
            });

            final var callFuture = workerExecutor.submit(() -> {
                try (var ignored = registry.enter("session-cancel", "req-cancel-1")) {
                    fixture.catalog.call(
                            McpAnimationDomain.BAKE,
                            new LinkedHashMap<>(Map.of(
                                    "operationId",
                                    "op-bake-cancel",
                                    "mode",
                                    "physics",
                                    "animationName",
                                    "MainAnim",
                                    "sceneGuid",
                                    "scene-1",
                                    "trackGuid",
                                    "track-1")));
                    return null;
                }
            });

            assertTrue(bakeStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(registry.cancel("session-cancel", "req-cancel-1"));

            final var ex = assertThrows(
                    java.util.concurrent.ExecutionException.class,
                    () -> callFuture.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(java.util.concurrent.CancellationException.class, ex.getCause());
            assertTrue(bakeFuture.isCancelled());
        } finally {
            workerExecutor.shutdownNow();
            uiExecutor.shutdownNow();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void readsAndWritesNewSceneAndTrackControlsViaMcp() {
        final var fixture = new Fixture();
        final var read = fixture.call(McpAnimationDomain.READ, Map.of());
        assertEquals(true, read.get("ok"));
        final var scenes = (List<Map<String, Object>>) read.get("scenes");
        final var scene = scenes.get(0);
        assertEquals("LINEAR", scene.get("defaultPartCurveType"));
        assertEquals(false, scene.get("lockMarker"));
        assertEquals(false, scene.get("freezeMode"));
        assertEquals(0, scene.get("freezePos"));
        assertEquals(false, scene.get("fixAspect"));
        assertEquals(true, scene.get("exportMotionFile"));
        assertEquals(false, scene.get("loopMotionEditAssist"));

        final var tracks = (List<Map<String, Object>>) scene.get("tracks");
        final var track = tracks.get(0);
        assertEquals(false, track.get("soloSwitch"));
        assertEquals(true, track.get("soloOrVisible"));
        assertEquals(0, track.get("internalOffset"));
        assertEquals(Map.of("x", 0.0f, "y", 0.0f), track.get("originPoint"));

        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-part-curve",
                                        "action",
                                        "setDefaultPartCurveType",
                                        "curveType",
                                        "BEZIER"))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-lock-marker", "action", "setLockMarker", "lockMarker", true))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-freeze-mode", "action", "setFreezeMode", "freezeMode", true))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-freeze-pos", "action", "setFreezePos", "freezePos", 42))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of("operationId", "op-fix-aspect", "action", "setFixAspect", "fixAspect", true))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-export-motion",
                                        "action",
                                        "setExportMotionFile",
                                        "exportMotionFile",
                                        false))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-loop-assist",
                                        "action",
                                        "setLoopMotionEditAssist",
                                        "loopMotionEditAssist",
                                        true))
                        .get("ok"));
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-track-controls",
                                        "action",
                                        "setTrackProperties",
                                        "trackGuid",
                                        "track-1",
                                        "soloSwitch",
                                        true,
                                        "internalOffset",
                                        -15,
                                        "originPoint",
                                        Map.of("x", 12.5, "y", -4.25)))
                        .get("ok"));

        assertTrue(fixture.calls.contains("scene.setDefaultPartCurveType:BEZIER"));
        assertTrue(fixture.calls.contains("scene.setLockMarker:true"));
        assertTrue(fixture.calls.contains("scene.setFreezeMode:true"));
        assertTrue(fixture.calls.contains("scene.setFreezePos:42"));
        assertTrue(fixture.calls.contains("scene.setFixAspect:true"));
        assertTrue(fixture.calls.contains("scene.setExportMotionFile:false"));
        assertTrue(fixture.calls.contains("scene.setLoopMotionEditAssist:true"));
        assertTrue(fixture.calls.contains("track.setSoloSwitch:true"));
        assertTrue(fixture.calls.contains("track.setInternalOffset:-15"));
        assertTrue(fixture.calls.contains("track.setOriginPoint:12.5,-4.25"));

        // Pre-5.2 host: read returns null for loopMotionEditAssist and write fails closed with UNAVAILABLE
        fixture.loopMotionEditAssistSupported = false;
        final var pre52Read = fixture.call(McpAnimationDomain.READ, Map.of());
        assertEquals(true, pre52Read.get("ok"));
        final var pre52Scene = ((List<Map<String, Object>>) pre52Read.get("scenes")).get(0);
        assertNull(pre52Scene.get("loopMotionEditAssist"));
        final var pre52Write = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of(
                        "operationId",
                        "op-loop-assist-pre52",
                        "action",
                        "setLoopMotionEditAssist",
                        "loopMotionEditAssist",
                        true));
        assertEquals(false, pre52Write.get("ok"));
        assertEquals("UNAVAILABLE", pre52Write.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void projectsNestedSceneTrackSettingsViaMcp() {
        final var fixture = new Fixture();
        final var read = fixture.call(McpAnimationDomain.READ, Map.of());
        assertEquals(true, read.get("ok"));
        final var scenes = (List<Map<String, Object>>) read.get("scenes");
        final var tracks = (List<Map<String, Object>>) scenes.get(0).get("tracks");
        final var settings = (Map<String, Object>) tracks.get(0).get("sceneTrackSettings");
        assertEquals(true, settings.get("workAreaReferenced"));
        assertEquals(true, settings.get("timeRemapped"));
        assertEquals(10, settings.get("resourceSceneStartFrame"));
        assertEquals(109, settings.get("resourceSceneEndFrame"));
        assertEquals(100, settings.get("resourceSceneDuration"));
        assertEquals(0.0, settings.get("timeRemapRangeMin"));
        assertEquals(100.0, settings.get("timeRemapRangeMax"));
        assertEquals(Map.of("width", 1920, "height", 1080), settings.get("resourceSceneSize"));
        assertEquals("sceneFrameNo", settings.get("timeRemapAttributeId"));
        assertTrue(tracks.get(0).containsKey("motionSyncState"));
        assertNull(tracks.get(0).get("motionSyncState"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void writesNestedSceneTrackSettingsAndSceneBindingResetFlagViaMcp() {
        final var fixture = new Fixture();

        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-scene-track-settings",
                                        "action",
                                        "setSceneTrackSettings",
                                        "trackGuid",
                                        "track-1",
                                        "workAreaReferenced",
                                        false,
                                        "timeRemapped",
                                        true))
                        .get("ok"));
        assertTrue(fixture.calls.contains("track.setWorkAreaReferenced:false"));
        assertTrue(fixture.calls.contains("track.setTimeRemapped:true"));

        final var emptySettings = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of(
                        "operationId",
                        "op-scene-track-settings-empty",
                        "action",
                        "setSceneTrackSettings",
                        "trackGuid",
                        "track-1"));
        assertEquals(false, emptySettings.get("ok"));
        assertEquals("INVALID_ARGUMENT", emptySettings.get("error"));

        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-bind-scene-keep",
                                        "action",
                                        "bindTrackAsset",
                                        "trackGuid",
                                        "track-1",
                                        "linkedSceneGuid",
                                        "scene-guid-2",
                                        "resetEffects",
                                        false))
                        .get("ok"));
        assertTrue(fixture.calls.contains("track.bindAsset:scene:scene-guid-2:false"));

        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-bind-scene-reset",
                                        "action",
                                        "bindTrackAsset",
                                        "trackGuid",
                                        "track-1",
                                        "linkedSceneGuid",
                                        "scene-guid-2"))
                        .get("ok"));
        assertTrue(fixture.calls.contains("track.bindAsset:scene:scene-guid-2:true"));

        final var definition = fixture.catalog.definitions().stream()
                .filter(entry -> McpAnimationDomain.SCENE_WRITE.equals(entry.get("name")))
                .findFirst()
                .orElseThrow();
        final var properties =
                (Map<String, Object>) ((Map<String, Object>) definition.get("inputSchema")).get("properties");
        assertTrue(properties.containsKey("workAreaReferenced"));
        assertTrue(properties.containsKey("timeRemapped"));
        assertTrue(properties.containsKey("resetEffects"));
        assertTrue(properties.get("action").toString().contains("setSceneTrackSettings"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void batchWritesKeyframesWithEasingCurveToolsAndReadsIntervalCapabilities() {
        final var fixture = new Fixture();

        final var readWithCaps = fixture.call(McpAnimationDomain.READ, Map.of("includeCapabilities", true));
        assertEquals(true, readWithCaps.get("ok"));
        final var scenes = (List<Map<String, Object>>) readWithCaps.get("scenes");
        final var tracks = (List<Map<String, Object>>) scenes.get(0).get("tracks");
        final var attrs = (List<Map<String, Object>>) tracks.get(0).get("attributes");
        final var caps = (Map<String, Object>) attrs.get(0).get("intervalCapabilities");
        assertNotNull(caps);
        assertEquals(true, caps.get("supportsInterpolation"));
        assertEquals(true, caps.get("supportsEasingPreset"));
        assertEquals(true, caps.get("supportsFrameStep"));
        assertEquals(true, caps.get("supportsHandleTools"));

        final List<Map<String, Object>> ops = List.of(
                Map.of(
                        "action",
                        "setScalar",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        0,
                        "value",
                        0.0,
                        "curveType",
                        "BEZIER"),
                Map.of("action", "setScalar", "attributeGuid", "attr-1", "frame", 30, "value", 10.0),
                Map.of(
                        "action",
                        "applyEasingPreset",
                        "attributeGuid",
                        "attr-1",
                        "startFrame",
                        0,
                        "endFrame",
                        30,
                        "preset",
                        "CUBIC_IN_OUT"),
                Map.of("action", "tidyHandles", "attributeGuid", "attr-1", "startFrame", 0, "endFrame", 30),
                Map.of(
                        "action",
                        "applyFrameStep",
                        "attributeGuid",
                        "attr-1",
                        "startFrame",
                        0,
                        "endFrame",
                        30,
                        "stepFrames",
                        3),
                Map.of("action", "setCurveType", "attributeGuid", "attr-1", "frame", 0, "curveType", "STEP"),
                Map.of(
                        "action",
                        "setBezierHandles",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        0,
                        "outHandle",
                        Map.of("frame", 5.0, "value", 1.0, "corner", false)),
                Map.of("action", "setPoint", "attributeGuid", "attr-1", "frame", 10, "x", 1.5, "y", -2.5),
                Map.of("action", "remove", "attributeGuid", "attr-1", "frame", 10));

        final Map<String, Object> batchReq = Map.of("operationId", "op-batch-1", "operations", ops);
        final var batchRes = fixture.call(McpAnimationDomain.KEYFRAME_BATCH_WRITE, batchReq);
        assertEquals(true, batchRes.get("ok"));
        assertEquals(ops.size(), batchRes.get("appliedOperations"));
        assertEquals(ops.size(), batchRes.get("affectedCount"));
        assertEquals(ops.size(), batchRes.get("affectedAttributes"));
        assertEquals(1, batchRes.get("materializedKeyframes"));
        assertEquals(ops.size(), fixture.lastBatchOperations.size());
        assertInstanceOf(AnimationKeyframeBatchOperation.ApplyEasingPreset.class, fixture.lastBatchOperations.get(2));
        assertInstanceOf(AnimationKeyframeBatchOperation.TidyHandles.class, fixture.lastBatchOperations.get(3));
        assertInstanceOf(AnimationKeyframeBatchOperation.ApplyFrameStep.class, fixture.lastBatchOperations.get(4));

        // Idempotent replay with same operationId + payload returns cached response without re-invoking scene
        final int callCountBeforeReplay = fixture.calls.size();
        final var replayed = fixture.call(McpAnimationDomain.KEYFRAME_BATCH_WRITE, batchReq);
        assertEquals(true, replayed.get("ok"));
        assertEquals(callCountBeforeReplay, fixture.calls.size());

        // Same operationId with different payload returns CONFLICT
        final var conflict = fixture.call(
                McpAnimationDomain.KEYFRAME_BATCH_WRITE,
                Map.of(
                        "operationId",
                        "op-batch-1",
                        "operations",
                        List.of(Map.of("action", "remove", "attributeGuid", "attr-1", "frame", 0))));
        assertEquals(false, conflict.get("ok"));
        assertEquals("OPERATION_ID_CONFLICT", conflict.get("error"));

        // Invalid preset rejected by schema validation before execution
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> fixture.call(
                        McpAnimationDomain.KEYFRAME_BATCH_WRITE,
                        Map.of(
                                "operationId",
                                "op-batch-bad-preset",
                                "operations",
                                List.of(Map.of(
                                        "action",
                                        "applyEasingPreset",
                                        "attributeGuid",
                                        "attr-1",
                                        "startFrame",
                                        0,
                                        "endFrame",
                                        10,
                                        "preset",
                                        "NO_SUCH_PRESET")))));

        // Schema registered
        final var batchDef = fixture.catalog.definitions().stream()
                .filter(entry -> McpAnimationDomain.KEYFRAME_BATCH_WRITE.equals(entry.get("name")))
                .findFirst()
                .orElseThrow();
        final var batchProps =
                (Map<String, Object>) ((Map<String, Object>) batchDef.get("inputSchema")).get("properties");
        assertTrue(batchProps.containsKey("operations"));
        assertTrue(batchProps.containsKey("operationId"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void closeLoopBatchActionSupportsExplicitAndWildcardTargets() {
        final var fixture = new Fixture();

        // Explicit attribute closeLoop using scene default bounds
        final var explicitRes = fixture.call(
                McpAnimationDomain.KEYFRAME_BATCH_WRITE,
                Map.of(
                        "operationId",
                        "op-close-explicit",
                        "operations",
                        List.of(Map.of(
                                "action",
                                "closeLoop",
                                "attributeGuid",
                                "attr-1",
                                "anchor",
                                "AVERAGE",
                                "alignTangents",
                                true))));
        assertEquals(true, explicitRes.get("ok"), explicitRes.toString());
        assertEquals(List.of("attr-1"), explicitRes.get("closedAttributes"));
        assertEquals(List.of(), explicitRes.get("skippedAttributes"));
        assertEquals(1, fixture.lastBatchOperations.size());
        final var op =
                assertInstanceOf(AnimationKeyframeBatchOperation.CloseLoop.class, fixture.lastBatchOperations.get(0));
        assertEquals("attr-1", op.attributeGuid());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationCurveTools.LoopAnchor.AVERAGE, op.anchor());
        assertTrue(op.alignTangents());

        // Wildcard '*' expands across scene tracks and reports closedAttributes / skippedAttributes
        final var wildcardRes = fixture.call(
                McpAnimationDomain.KEYFRAME_BATCH_WRITE,
                Map.of(
                        "operationId",
                        "op-close-wildcard",
                        "operations",
                        List.of(Map.of("action", "closeLoop", "attributeGuid", "*"))));
        assertEquals(true, wildcardRes.get("ok"), wildcardRes.toString());
        final var closed = (List<String>) wildcardRes.get("closedAttributes");
        assertFalse(closed.isEmpty());
        assertTrue(closed.contains("attr-1"));
        assertTrue(wildcardRes.containsKey("skippedAttributes"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void projectsAndWritesAnimationTextStyleViaMcp() {
        final var fixture = new Fixture();

        // 1. Read projects textStyle on the track
        final var read = fixture.call(McpAnimationDomain.READ, Map.of());
        assertEquals(true, read.get("ok"));
        final var scenes = (List<Map<String, Object>>) read.get("scenes");
        final var tracks = (List<Map<String, Object>>) scenes.get(0).get("tracks");
        final var style = (Map<String, Object>) tracks.get(0).get("textStyle");
        assertEquals("SansSerif", style.get("fontName"));
        assertEquals(1, style.get("fontStyle"));
        assertEquals(24.0, ((Number) style.get("fontSize")).doubleValue(), 0.001);
        assertEquals(Map.of("red", 1.0F, "green", 1.0F, "blue", 1.0F, "alpha", 1.0F), style.get("fillColor"));
        assertEquals(Map.of("red", 0.0F, "green", 0.0F, "blue", 0.0F, "alpha", 1.0F), style.get("strokeColor"));
        assertEquals(2.0, ((Number) style.get("strokeWidth")).doubleValue(), 0.001);
        assertEquals(110.0, ((Number) style.get("lineFeed")).doubleValue(), 0.001);
        assertEquals(false, style.get("verticalLine"));
        assertEquals("ALIGN_CENTER", style.get("textAlign"));
        assertEquals(1, style.get("cap"));
        assertEquals(1, style.get("join"));
        assertEquals(-1.0, ((Number) style.get("miterLimit")).doubleValue(), 0.001);

        final Map<String, Object> stylePayload = Map.ofEntries(
                Map.entry("fontName", "Monospaced"),
                Map.entry("fontStyle", 2),
                Map.entry("fontSize", 42.0),
                Map.entry("fillColor", Map.of("red", 0.5, "green", 0.25, "blue", 0.75, "alpha", 1.0)),
                Map.entry("strokeColor", Map.of("red", 0.1, "green", 0.2, "blue", 0.3, "alpha", 0.9)),
                Map.entry("strokeWidth", 3.5),
                Map.entry("lineFeed", 130.0),
                Map.entry("verticalLine", true),
                Map.entry("textAlign", "ALIGN_RIGHT_OR_BOTTOM"),
                Map.entry("cap", 2),
                Map.entry("join", 2),
                Map.entry("miterLimit", 8.0));

        // 2. Dedicated setTextStyle action
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-set-text-style",
                                        "action",
                                        "setTextStyle",
                                        "trackGuid",
                                        "track-1",
                                        "textStyle",
                                        stylePayload))
                        .get("ok"));
        assertTrue(fixture.calls.contains("track.setTextStyle:Monospaced:42.0:ALIGN_RIGHT_OR_BOTTOM"));

        // 3. setTrackProperties with textStyle
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-set-track-props-text-style",
                                        "action",
                                        "setTrackProperties",
                                        "trackGuid",
                                        "track-1",
                                        "textStyle",
                                        stylePayload))
                        .get("ok"));
        assertEquals(
                2,
                fixture.calls.stream()
                        .filter("track.setTextStyle:Monospaced:42.0:ALIGN_RIGHT_OR_BOTTOM"::equals)
                        .count());

        // 4. bindTrackAsset with textContent + textStyle
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-bind-text-styled",
                                        "action",
                                        "bindTrackAsset",
                                        "trackGuid",
                                        "track-1",
                                        "textContent",
                                        "Styled Caption",
                                        "textStyle",
                                        stylePayload))
                        .get("ok"));
        assertTrue(fixture.calls.contains("track.bindAsset:text:Styled Caption:Monospaced"));

        // 5. addTrack and addChildTrack with textContent + textStyle
        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-add-track-styled",
                                        "action",
                                        "addTrack",
                                        "trackKind",
                                        "TEXT",
                                        "name",
                                        "Title",
                                        "textContent",
                                        "Hello",
                                        "textStyle",
                                        stylePayload))
                        .get("ok"));
        assertTrue(fixture.calls.contains("scene.addTrack:TEXT:Title:text:Hello:Monospaced"));

        assertEquals(
                true,
                fixture.call(
                                McpAnimationDomain.SCENE_WRITE,
                                Map.of(
                                        "operationId",
                                        "op-add-child-track-styled",
                                        "action",
                                        "addChildTrack",
                                        "trackGuid",
                                        "track-1",
                                        "trackKind",
                                        "TEXT",
                                        "name",
                                        "Sub",
                                        "textContent",
                                        "World",
                                        "textStyle",
                                        stylePayload))
                        .get("ok"));
        assertTrue(fixture.calls.contains("track.addChildTrack:TEXT:Sub:text:World:Monospaced"));

        // 6. Missing or invalid textStyle is rejected
        final var missingStyle = fixture.call(
                McpAnimationDomain.SCENE_WRITE,
                Map.of("operationId", "op-set-text-style-missing", "action", "setTextStyle", "trackGuid", "track-1"));
        assertEquals(false, missingStyle.get("ok"));
        assertEquals("INVALID_ARGUMENT", missingStyle.get("error"));

        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> fixture.call(
                        McpAnimationDomain.SCENE_WRITE,
                        Map.of(
                                "operationId",
                                "op-set-text-style-bad-align",
                                "action",
                                "setTextStyle",
                                "trackGuid",
                                "track-1",
                                "textStyle",
                                Map.ofEntries(
                                        Map.entry("fontName", "SansSerif"),
                                        Map.entry("fontStyle", 0),
                                        Map.entry("fontSize", 12.0),
                                        Map.entry(
                                                "fillColor",
                                                Map.of("red", 1.0, "green", 1.0, "blue", 1.0, "alpha", 1.0)),
                                        Map.entry(
                                                "strokeColor",
                                                Map.of("red", 0.0, "green", 0.0, "blue", 0.0, "alpha", 1.0)),
                                        Map.entry("strokeWidth", 0.0),
                                        Map.entry("lineFeed", 100.0),
                                        Map.entry("verticalLine", false),
                                        Map.entry("textAlign", "BOGUS_ALIGN"),
                                        Map.entry("cap", 0),
                                        Map.entry("join", 0),
                                        Map.entry("miterLimit", -1.0)))));

        // 7. Schema includes setTextStyle action and textStyle property
        final var definition = fixture.catalog.definitions().stream()
                .filter(entry -> McpAnimationDomain.SCENE_WRITE.equals(entry.get("name")))
                .findFirst()
                .orElseThrow();
        final var properties =
                (Map<String, Object>) ((Map<String, Object>) definition.get("inputSchema")).get("properties");
        assertTrue(properties.containsKey("textStyle"));
        assertTrue(properties.get("action").toString().contains("setTextStyle"));
    }

    @Test
    void bookmarkToolsAdvertiseEveryReviewedVersionAndFailClosedWithoutABoundHost() {
        final var fixture = new Fixture();
        for (String toolName : List.of(McpAnimationDomain.BOOKMARK_READ, McpAnimationDomain.BOOKMARK_WRITE)) {
            final var registration = fixture.catalog.registration(toolName);
            assertEquals(McpExecutionAffinity.UI_THREAD, registration.affinity(), toolName + " affinity");
            assertEquals(
                    dev.turboism.plugin.mcp.support.ReviewedVersions.since("5.0.00").stream()
                            .sorted()
                            .toList(),
                    registration.versionSupport().supportedVersions(),
                    toolName + " versions");
            assertTrue(registration.versionSupport().supportedVersions().contains("5.0.00"), toolName);
            assertTrue(registration.versionSupport().supportedVersions().contains("5.1.03"), toolName);
            assertTrue(registration.versionSupport().supportedVersions().contains("5.2.00"), toolName);
            assertTrue(registration.versionSupport().supportedVersions().contains("5.3.05"), toolName);
        }
        assertEquals(
                "cubism.editor-model.animation-parameter-bookmark.read",
                fixture.catalog
                        .registration(McpAnimationDomain.BOOKMARK_READ)
                        .versionSupport()
                        .providerCapabilityId());
        assertEquals(
                "cubism.editor-model.animation-parameter-bookmark.write",
                fixture.catalog
                        .registration(McpAnimationDomain.BOOKMARK_WRITE)
                        .versionSupport()
                        .providerCapabilityId());
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                fixture.catalog.registration(McpAnimationDomain.BOOKMARK_WRITE).effect());

        final var read = fixture.call(McpAnimationDomain.BOOKMARK_READ, Map.of());
        assertEquals(Boolean.FALSE, read.get("ok"));
        assertEquals("UNAVAILABLE", read.get("error"));

        final var write = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-bookmark-1",
                        "action",
                        "createLabel",
                        "trackGuid",
                        "track-1",
                        "title",
                        "Face",
                        "paramIds",
                        List.of("ParamAngleX")));
        assertEquals(Boolean.FALSE, write.get("ok"));
        assertNotNull(write.get("error"));
    }

    @Test
    void readsAndWritesTrackGuideAndBezierForceFixSmoothHandleAcrossAnimationTools() {
        final var fixture = new Fixture();

        final var read = fixture.call("turboism.animation.read", Map.of("includeKeyframes", true));
        assertEquals(Boolean.TRUE, read.get("ok"));
        @SuppressWarnings("unchecked")
        final var scenes = (List<Map<String, Object>>) read.get("scenes");
        @SuppressWarnings("unchecked")
        final var tracks = (List<Map<String, Object>>) scenes.get(0).get("tracks");
        assertEquals(Boolean.FALSE, tracks.get(0).get("guide"));

        final var setGuide = fixture.call(
                "turboism.animation.scene.write",
                Map.of(
                        "operationId", "op-guide-1",
                        "action", "setTrackProperties",
                        "trackGuid", "track-1",
                        "guide", true));
        assertEquals(Boolean.TRUE, setGuide.get("ok"));
        assertTrue(fixture.calls.contains("track.setGuide:true"));

        final var setSmoothLock = fixture.call(
                "turboism.animation.keyframe.write",
                Map.of(
                        "operationId", "op-smooth-lock-1",
                        "action", "setForceFixSmoothHandle",
                        "attributeGuid", "attr-1",
                        "frame", 0,
                        "forceFixSmoothHandle", true));
        assertEquals(Boolean.TRUE, setSmoothLock.get("ok"));
        assertTrue(fixture.calls.contains("attr.setForceFixSmoothHandle:0:true"));

        final var batchWrite = fixture.call(
                "turboism.animation.keyframe.batch_write",
                Map.of(
                        "operationId",
                        "op-batch-smooth-1",
                        "operations",
                        List.of(Map.of(
                                "action",
                                "setForceFixSmoothHandle",
                                "attributeGuid",
                                "attr-1",
                                "frame",
                                10,
                                "forceFixSmoothHandle",
                                true))));
        assertEquals(Boolean.TRUE, batchWrite.get("ok"));
        assertTrue(fixture.calls.contains("scene.applyKeyframeBatch:1"));

        final var applyTemplate = fixture.call(
                "turboism.animation.template.apply",
                Map.of(
                        "operationId",
                        "op-template-smooth-1",
                        "sceneGuid",
                        "scene-1",
                        "targetTrackGuid",
                        "track-1",
                        "targetStartFrame",
                        5,
                        "replaceExisting",
                        false,
                        "template",
                        Map.of(
                                "startFrame",
                                0,
                                "endFrame",
                                10,
                                "rows",
                                List.of(Map.of(
                                        "attributeId",
                                        "ParamAngleX",
                                        "keyframes",
                                        List.of(Map.of(
                                                "frame",
                                                0,
                                                "value",
                                                1.5,
                                                "curveType",
                                                "SMOOTH",
                                                "forceFixSmoothHandle",
                                                true)))))));
        assertEquals(Boolean.TRUE, applyTemplate.get("ok"));
        assertTrue(fixture.calls.contains("scene.applyTemplate:track-1:5:false"));
    }

    @Test
    void pointCornerReadWriteBatchAndTemplateRoundTrip() {
        final var fixture = new Fixture();

        final var setPointWithCorner = fixture.call(
                "turboism.animation.keyframe.write",
                Map.of(
                        "operationId",
                        "op-pt-corner-1",
                        "action",
                        "setPoint",
                        "attributeGuid",
                        "attr-1",
                        "frame",
                        5,
                        "x",
                        1.5,
                        "y",
                        -2.5,
                        "pointCorner",
                        true));
        assertEquals(Boolean.TRUE, setPointWithCorner.get("ok"));
        assertTrue(fixture.calls.contains("attr.setKeyframePointCorner:5:1.5:-2.5:true"));

        final var setPointCorner = fixture.call(
                "turboism.animation.keyframe.write",
                Map.of(
                        "operationId", "op-pt-corner-2",
                        "action", "setPointCorner",
                        "attributeGuid", "attr-1",
                        "frame", 5,
                        "pointCorner", false));
        assertEquals(Boolean.TRUE, setPointCorner.get("ok"));
        assertTrue(fixture.calls.contains("attr.setPointCorner:5:false"));

        final var batchWrite = fixture.call(
                "turboism.animation.keyframe.batch_write",
                Map.of(
                        "operationId",
                        "op-batch-pt-corner-1",
                        "operations",
                        List.of(
                                Map.of(
                                        "action",
                                        "setPoint",
                                        "attributeGuid",
                                        "attr-1",
                                        "frame",
                                        10,
                                        "x",
                                        3.0,
                                        "y",
                                        4.0,
                                        "pointCorner",
                                        true),
                                Map.of(
                                        "action",
                                        "setPointCorner",
                                        "attributeGuid",
                                        "attr-1",
                                        "frame",
                                        10,
                                        "pointCorner",
                                        false))));
        assertEquals(Boolean.TRUE, batchWrite.get("ok"));
        assertTrue(fixture.calls.contains("scene.applyKeyframeBatch:2"));

        final var applyTemplate = fixture.call(
                "turboism.animation.template.apply",
                Map.of(
                        "operationId",
                        "op-template-pt-corner-1",
                        "sceneGuid",
                        "scene-1",
                        "targetTrackGuid",
                        "track-1",
                        "targetStartFrame",
                        5,
                        "replaceExisting",
                        false,
                        "template",
                        Map.of(
                                "startFrame",
                                0,
                                "endFrame",
                                10,
                                "rows",
                                List.of(Map.of(
                                        "attributeId",
                                        "Pos",
                                        "keyframes",
                                        List.of(Map.of(
                                                "frame",
                                                0,
                                                "pointValue",
                                                Map.of("x", 1.0, "y", 2.0),
                                                "pointCorner",
                                                true)))))));
        assertEquals(Boolean.TRUE, applyTemplate.get("ok"));
        assertTrue(fixture.calls.contains("scene.applyTemplate:track-1:5:false"));
    }

    @Test
    void bookmarkReadAndCopyLabelsValidateInputAndOutputSchemas() {
        final var fixture = new Fixture();
        fixture.bookmarkService = new dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService() {
            private ParameterBookmarkSceneSnapshot snapshot() {
                return new ParameterBookmarkSceneSnapshot(
                        "Scene1",
                        "scene-1",
                        List.of("track-1"),
                        List.of(new ParameterBookmarkTrackSnapshot(
                                "track-1",
                                "Model",
                                List.of(new ParameterBookmarkSnapshot(
                                        0,
                                        "Face",
                                        List.of(new ParameterId("ParamAngleX")),
                                        new ParameterBookmarkPosition(
                                                new Point2(1F, 2F),
                                                new Point2(3F, 4F),
                                                new Point2(0.5F, 0.5F),
                                                10,
                                                20))))));
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene() {
                return snapshot();
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
                return snapshot();
            }

            @Override
            public List<ParameterBookmarkSceneSnapshot> scenes() {
                return List.of(snapshot());
            }

            @Override
            public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
                fixture.calls.add("bookmark.create:" + request.trackGuid() + ":" + request.title());
                return new ParameterBookmarkSnapshot(0, request.title(), request.paramIds(), request.position());
            }

            @Override
            public ParameterBookmarkSceneSnapshot renameLabel(
                    final String sceneName, final String trackGuid, final int labelIndex, final String title) {
                return snapshot();
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelParameters(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final List<ParameterId> paramIds) {
                return snapshot();
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelPosition(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final ParameterBookmarkPosition position) {
                return snapshot();
            }

            @Override
            public ParameterBookmarkSceneSnapshot deleteLabel(
                    final String sceneName, final String trackGuid, final int labelIndex) {
                return snapshot();
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveLabel(
                    final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
                return snapshot();
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveCarrierTrack(
                    final String sceneName, final String trackGuid, final int toIndex) {
                return snapshot();
            }

            @Override
            public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
                fixture.calls.add("bookmark.copy:" + request.sourceTrackGuid() + ":" + request.targetTrackGuids());
                return new ParameterBookmarkCopyResult(
                        1,
                        0,
                        List.of(new ParameterBookmarkCopyTarget(
                                "track-2", List.of("Face"), List.of(), List.of(new ParameterId("ParamMissing")))));
            }
        };

        final var read = fixture.call(McpAnimationDomain.BOOKMARK_READ, Map.of("sceneGuid", "scene-1"));
        assertEquals(Boolean.TRUE, read.get("ok"));
        assertEquals(List.of("track-1"), read.get("carrierTrackGuids"));

        final var create = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-bookmark-create-1",
                        "action",
                        "createLabel",
                        "trackGuid",
                        "track-1",
                        "title",
                        "Face",
                        "paramIds",
                        List.of("ParamAngleX")));
        assertEquals(Boolean.TRUE, create.get("ok"));
        assertTrue(fixture.calls.contains("bookmark.create:track-1:Face"));

        final var copy = fixture.call(
                McpAnimationDomain.BOOKMARK_WRITE,
                Map.of(
                        "operationId",
                        "op-bookmark-copy-1",
                        "action",
                        "copyLabels",
                        "sourceTrackGuid",
                        "track-1",
                        "targetTrackGuids",
                        List.of("track-2"),
                        "conflictPolicy",
                        "SKIP_DUPLICATE_PARAMETERS"));
        assertEquals(Boolean.TRUE, copy.get("ok"));
        assertEquals(1, copy.get("affectedCount"));
        assertEquals(0, copy.get("skippedCount"));
        assertEquals(1, ((List<?>) copy.get("targets")).size());
        assertTrue(fixture.calls.contains("bookmark.copy:track-1:[track-2]"));
    }

    private static final class Fixture {
        final List<String> calls = new ArrayList<>();
        final List<PhysicsSettings.PhysicsBakeRequest> physicsBakeRequests = new ArrayList<>();
        List<AnimationKeyframeBatchOperation> lastBatchOperations = List.of();
        int playhead = 0;
        boolean loopMotionEditAssistSupported = true;
        AnimationBezierHandle lastInHandle;
        AnimationBezierHandle lastOutHandle;
        dev.turboism.sdk.cubism.model.AnimationFormPatch lastFormPatch;
        dev.turboism.sdk.cubism.model.AnimationFormAnimation overrideFormAnimation;
        dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService bookmarkService;
        final McpAnimationDomain domain;
        final McpToolCatalog catalog;
        private boolean includeMoc3Track;

        Fixture() {
            this(false);
        }

        Fixture(final boolean includeMoc3Track) {
            this(null, null);
            this.includeMoc3Track = includeMoc3Track;
        }

        Fixture(
                final java.util.concurrent.Executor uiExecutor,
                final java.util.function.Function<
                                PhysicsSettings.PhysicsBakeRequest,
                                java.util.concurrent.CompletionStage<PhysicsSettings.PhysicsBakeResult>>
                        asyncBakeHandler) {
            final AnimationAttribute attr = new AnimationAttribute() {
                @Override
                public String id() {
                    return "ParamAngleX";
                }

                @Override
                public String name() {
                    return "Angle X";
                }

                @Override
                public String guid() {
                    return "attr-1";
                }

                @Override
                public String effectId() {
                    return "Parameter";
                }

                @Override
                public Optional<ParameterId> parameterId() {
                    return Optional.of(new ParameterId("ParamAngleX"));
                }

                @Override
                public AnimationAttributeKind kind() {
                    return AnimationAttributeKind.FLOAT;
                }

                @Override
                public boolean active() {
                    return true;
                }

                @Override
                public boolean editable() {
                    return true;
                }

                @Override
                public List<AnimationKeyframe> keyframes() {
                    return List.of(new AnimationKeyframe() {
                        @Override
                        public int frame() {
                            return 0;
                        }

                        @Override
                        public OptionalDouble value() {
                            return OptionalDouble.of(0.0);
                        }

                        @Override
                        public Optional<Point2> pointValue() {
                            return Optional.empty();
                        }

                        @Override
                        public Optional<AnimationCurveType> curveType() {
                            return Optional.of(AnimationCurveType.LINEAR);
                        }

                        @Override
                        public Optional<AnimationBezierHandle> inHandle() {
                            return Optional.empty();
                        }

                        @Override
                        public Optional<AnimationBezierHandle> outHandle() {
                            return Optional.empty();
                        }
                    });
                }

                @Override
                public void setKeyframe(final int frame, final double value, final AnimationCurveType curveType) {
                    calls.add("setKeyframe:" + frame + ":" + value + ":" + curveType);
                }

                @Override
                public void removeKeyframe(final int frame) {
                    calls.add("removeKeyframe:" + frame);
                }

                @Override
                public void setBezierHandles(
                        final int frame, final AnimationBezierHandle inHandle, final AnimationBezierHandle outHandle) {
                    calls.add("setBezierHandles:" + frame);
                    lastInHandle = inHandle;
                    lastOutHandle = outHandle;
                }

                @Override
                public int bakeEvaluated(
                        final int fromFrame,
                        final int toFrame,
                        final int stepFrames,
                        final AnimationCurveType curveType) {
                    calls.add("bakeEvaluated:" + fromFrame + ":" + toFrame + ":" + stepFrames);
                    return ((toFrame - fromFrame) / stepFrames) + 1;
                }

                private boolean freezeMode;
                private boolean shyMode;
                private dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType adaptType =
                        dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.UNDEFINED;
                private boolean repeat;
                private double repeatMin = -30.0;
                private double repeatMax = 30.0;
                private boolean readOnly;

                @Override
                public void setActive(final boolean active) {
                    calls.add("attr.setActive:" + active);
                }

                @Override
                public void setEditable(final boolean editable) {
                    calls.add("attr.setEditable:" + editable);
                }

                @Override
                public boolean freezeMode() {
                    return freezeMode;
                }

                @Override
                public void setFreezeMode(final boolean freezeMode) {
                    this.freezeMode = freezeMode;
                    calls.add("attr.setFreezeMode:" + freezeMode);
                }

                @Override
                public boolean shyMode() {
                    return shyMode;
                }

                @Override
                public void setShyMode(final boolean shyMode) {
                    this.shyMode = shyMode;
                    calls.add("attr.setShyMode:" + shyMode);
                }

                @Override
                public dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType adaptType() {
                    return adaptType;
                }

                @Override
                public void setAdaptType(final dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType adaptType) {
                    this.adaptType = adaptType;
                    calls.add("attr.setAdaptType:" + adaptType.name());
                }

                @Override
                public boolean repeat() {
                    return repeat;
                }

                @Override
                public void setRepeat(final boolean repeat) {
                    this.repeat = repeat;
                    calls.add("attr.setRepeat:" + repeat);
                }

                @Override
                public java.util.OptionalDouble repeatMin() {
                    return java.util.OptionalDouble.of(repeatMin);
                }

                @Override
                public java.util.OptionalDouble repeatMax() {
                    return java.util.OptionalDouble.of(repeatMax);
                }

                @Override
                public void setRepeatRange(final float min, final float max) {
                    this.repeatMin = min;
                    this.repeatMax = max;
                    calls.add("attr.setRepeatRange:" + min + ":" + max);
                }

                @Override
                public boolean readOnly() {
                    return readOnly;
                }

                @Override
                public void setReadOnly(final boolean readOnly) {
                    this.readOnly = readOnly;
                    calls.add("attr.setReadOnly:" + readOnly);
                }

                @Override
                public java.util.OptionalInt fadeInMillis() {
                    return java.util.OptionalInt.of(250);
                }

                @Override
                public java.util.OptionalInt fadeOutMillis() {
                    return java.util.OptionalInt.of(500);
                }

                @Override
                public void setFadeMillis(
                        final java.util.OptionalInt fadeInMillis, final java.util.OptionalInt fadeOutMillis) {
                    calls.add("attr.setFadeMillis:"
                            + (fadeInMillis.isPresent() ? fadeInMillis.getAsInt() : "clear")
                            + ":"
                            + (fadeOutMillis.isPresent() ? fadeOutMillis.getAsInt() : "clear"));
                }

                @Override
                public void setFadeInMillis(final java.util.OptionalInt fadeInMillis) {
                    calls.add("attr.setFadeInMillis:" + (fadeInMillis.isPresent() ? fadeInMillis.getAsInt() : "clear"));
                }

                @Override
                public void setFadeOutMillis(final java.util.OptionalInt fadeOutMillis) {
                    calls.add("attr.setFadeOutMillis:"
                            + (fadeOutMillis.isPresent() ? fadeOutMillis.getAsInt() : "clear"));
                }

                @Override
                public void setForceFixSmoothHandle(final int frame, final boolean forceFixSmoothHandle) {
                    calls.add("attr.setForceFixSmoothHandle:" + frame + ":" + forceFixSmoothHandle);
                }

                @Override
                public void setKeyframe(final int frame, final float x, final float y, final boolean corner) {
                    calls.add("attr.setKeyframePointCorner:" + frame + ":" + x + ":" + y + ":" + corner);
                }

                @Override
                public void setPointCorner(final int frame, final boolean corner) {
                    calls.add("attr.setPointCorner:" + frame + ":" + corner);
                }
            };
            final AnimationTrack track = new AnimationTrack() {
                @Override
                public String guid() {
                    return "track-1";
                }

                @Override
                public String name() {
                    return "Model";
                }

                @Override
                public AnimationTrackKind kind() {
                    return AnimationTrackKind.LIVE2D_MODEL;
                }

                @Override
                public int startFrame() {
                    return 0;
                }

                @Override
                public int durationFrames() {
                    return 60;
                }

                @Override
                public List<Integer> keyframeFrames() {
                    return List.of(0);
                }

                @Override
                public boolean visible() {
                    return true;
                }

                @Override
                public boolean editable() {
                    return true;
                }

                @Override
                public boolean muted() {
                    return false;
                }

                @Override
                public boolean repeat() {
                    return false;
                }

                @Override
                public boolean guide() {
                    return false;
                }

                @Override
                public boolean soloSwitch() {
                    return false;
                }

                @Override
                public boolean soloOrVisible() {
                    return true;
                }

                @Override
                public int internalOffset() {
                    return 0;
                }

                @Override
                public Point2 originPoint() {
                    return new Point2(0.0F, 0.0F);
                }

                @Override
                public List<AnimationTrack> children() {
                    return List.of();
                }

                @Override
                public List<AnimationAttribute> attributes() {
                    return List.of(attr);
                }

                @Override
                public Optional<String> linkedModelGuid() {
                    return Optional.empty();
                }

                @Override
                public Optional<String> linkedSceneGuid() {
                    return Optional.empty();
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings> sceneTrackSettings() {
                    return Optional.of(new dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings(
                            true,
                            true,
                            10,
                            109,
                            100,
                            0.0,
                            100.0,
                            new dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings.SceneSize(1920, 1080),
                            Optional.of("sceneFrameNo")));
                }

                @Override
                public void setWorkAreaReferenced(final boolean referenced) {
                    calls.add("track.setWorkAreaReferenced:" + referenced);
                }

                @Override
                public void setTimeRemapped(final boolean enabled) {
                    calls.add("track.setTimeRemapped:" + enabled);
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.model.AnimationTextStyle> textStyle() {
                    return Optional.of(new dev.turboism.sdk.cubism.model.AnimationTextStyle(
                            "SansSerif",
                            dev.turboism.sdk.cubism.model.AnimationTextStyle.FONT_STYLE_BOLD,
                            24.0F,
                            new dev.turboism.sdk.cubism.model.Color(1.0F, 1.0F, 1.0F, 1.0F),
                            new dev.turboism.sdk.cubism.model.Color(0.0F, 0.0F, 0.0F, 1.0F),
                            2.0F,
                            110.0F,
                            false,
                            dev.turboism.sdk.cubism.model.AnimationTextStyle.TextAlignment.ALIGN_CENTER,
                            dev.turboism.sdk.cubism.model.AnimationTextStyle.CAP_ROUND,
                            dev.turboism.sdk.cubism.model.AnimationTextStyle.JOIN_ROUND,
                            dev.turboism.sdk.cubism.model.AnimationTextStyle.DEFAULT_MITER_LIMIT));
                }

                @Override
                public void setTextStyle(final dev.turboism.sdk.cubism.model.AnimationTextStyle style) {
                    calls.add("track.setTextStyle:" + style.fontName() + ":" + style.fontSize() + ":"
                            + style.textAlign().name());
                }

                @Override
                public void bindAsset(final dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding binding) {
                    if (binding
                            instanceof dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.SceneReference scene) {
                        calls.add("track.bindAsset:scene:" + scene.sceneGuid() + ":" + scene.resetEffects());
                    } else if (binding
                            instanceof dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.TextAsset text) {
                        calls.add("track.bindAsset:text:" + text.text()
                                + text.style().map(s -> ":" + s.fontName()).orElse(""));
                    } else {
                        calls.add("track.bindAsset:" + binding.getClass().getSimpleName());
                    }
                }

                @Override
                public void setName(final String name) {
                    calls.add("track.setName:" + name);
                }

                @Override
                public void setStartFrame(final int startFrame) {
                    calls.add("track.setStartFrame:" + startFrame);
                }

                @Override
                public void setDurationFrames(final int durationFrames) {
                    calls.add("track.setDurationFrames:" + durationFrames);
                }

                @Override
                public void setVisible(final boolean visible) {
                    calls.add("track.setVisible:" + visible);
                }

                @Override
                public void setEditable(final boolean editable) {
                    calls.add("track.setEditable:" + editable);
                }

                @Override
                public void setMuted(final boolean muted) {
                    calls.add("track.setMuted:" + muted);
                }

                @Override
                public void setRepeat(final boolean repeat) {
                    calls.add("track.setRepeat:" + repeat);
                }

                @Override
                public void setGuide(final boolean guide) {
                    calls.add("track.setGuide:" + guide);
                }

                @Override
                public void setSoloSwitch(final boolean solo) {
                    calls.add("track.setSoloSwitch:" + solo);
                }

                @Override
                public void setInternalOffset(final int offsetFrames) {
                    calls.add("track.setInternalOffset:" + offsetFrames);
                }

                @Override
                public void setOriginPoint(final Point2 origin) {
                    calls.add("track.setOriginPoint:" + origin.x() + "," + origin.y());
                }

                @Override
                public AnimationTrack addChildGroup(final String name) {
                    calls.add("track.addChildGroup:" + name);
                    return stubGroupTrack("child-group-added", name);
                }

                @Override
                public AnimationTrack addChildTrack(final AnimationTrackKind kind, final String name) {
                    calls.add("track.addChildTrack:" + kind + ":" + name);
                    return stubGroupTrack("child-track-added-" + kind.name(), name);
                }

                @Override
                public AnimationTrack addChildTrack(
                        final AnimationTrackKind kind,
                        final String name,
                        final dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding binding) {
                    if (binding instanceof dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.TextAsset text) {
                        calls.add("track.addChildTrack:" + kind + ":" + name + ":text:" + text.text()
                                + text.style().map(s -> ":" + s.fontName()).orElse(""));
                    } else {
                        calls.add("track.addChildTrack:" + kind + ":" + name + ":"
                                + binding.getClass().getSimpleName());
                    }
                    return stubGroupTrack("child-track-added-" + kind.name(), name);
                }

                @Override
                public void setUserDataEvent(final int frame, final String value) {
                    calls.add("track.setUserDataEvent:" + frame + ":" + value);
                }

                @Override
                public void removeUserDataEvent(final int frame) {
                    calls.add("track.removeUserDataEvent:" + frame);
                }

                @Override
                public void moveChild(final String childTrackGuid, final int targetIndex) {
                    calls.add("track.moveChild:" + childTrackGuid + ":" + targetIndex);
                }

                @Override
                public void removeChild(final String childTrackGuid) {
                    calls.add("track.removeChild:" + childTrackGuid);
                }

                @Override
                public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
                    return Optional.of(new AnimationEyeBlinkEffect(
                            true, "EyeBlink", List.of(new ParameterId("ParamEyeLOpen")), false, false));
                }

                @Override
                public void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
                    calls.add(
                            "track.setEyeBlinkEffect:" + effect.active() + ":" + effect.name() + ":" + effect.invert());
                }

                @Override
                public Optional<AnimationLipSyncEffect> lipSyncEffect() {
                    return Optional.of(new AnimationLipSyncEffect(
                            true,
                            "LipSync",
                            List.of(new ParameterId("ParamMouthOpenY")),
                            Optional.empty(),
                            false,
                            true));
                }

                @Override
                public void setLipSyncEffect(final AnimationLipSyncEffect effect) {
                    calls.add("track.setLipSyncEffect:" + effect.active() + ":" + effect.name() + ":"
                            + effect.relative());
                }

                @Override
                public EffectParameterBakeResult bakeLipSyncToParameters(final boolean clearSourceEffect) {
                    calls.add("track.bakeLipSyncToParameters:" + clearSourceEffect);
                    final ParameterId p = new ParameterId("ParamMouthOpenY");
                    return new EffectParameterBakeResult(List.of(p), Map.of(p, 5), clearSourceEffect);
                }

                @Override
                public EffectParameterBakeResult bakeEyeBlinkToParameters(final boolean clearSourceEffect) {
                    calls.add("track.bakeEyeBlinkToParameters:" + clearSourceEffect);
                    final ParameterId p = new ParameterId("ParamEyeLOpen");
                    return new EffectParameterBakeResult(List.of(p), Map.of(p, 4), clearSourceEffect);
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.model.AnimationFormEditEffect> formEditEffect() {
                    return Optional.of(new dev.turboism.sdk.cubism.model.AnimationFormEditEffect(true, false, false));
                }

                @Override
                public void setFormEditEffect(final dev.turboism.sdk.cubism.model.AnimationFormEditEffect effect) {
                    calls.add("track.setFormEditEffect:"
                            + effect.applyEditResult()
                            + ":"
                            + effect.localFormAnimation()
                            + ":"
                            + effect.flattenView());
                }

                @Override
                public Optional<dev.turboism.sdk.cubism.model.AnimationFormAnimation> formAnimation() {
                    if (overrideFormAnimation != null) {
                        return Optional.of(overrideFormAnimation);
                    }
                    final AnimationAttribute timeRemapAttr = new AnimationAttribute() {
                        @Override
                        public String id() {
                            return "timeRemap";
                        }

                        @Override
                        public String name() {
                            return "Time Remapping";
                        }

                        @Override
                        public String guid() {
                            return "attr-timeremap-1";
                        }

                        @Override
                        public String effectId() {
                            return "form-time-remapping";
                        }

                        @Override
                        public Optional<ParameterId> parameterId() {
                            return Optional.empty();
                        }

                        @Override
                        public dev.turboism.sdk.cubism.model.AnimationAttributeKind kind() {
                            return dev.turboism.sdk.cubism.model.AnimationAttributeKind.FLOAT;
                        }

                        @Override
                        public boolean active() {
                            return true;
                        }

                        @Override
                        public boolean editable() {
                            return true;
                        }

                        @Override
                        public List<AnimationKeyframe> keyframes() {
                            return List.of(AnimationKeyframe.scalar(0, 0.0), AnimationKeyframe.scalar(10, 1.0));
                        }

                        @Override
                        public void setKeyframe(final int frame, final double value) {
                            calls.add("timeRemap.setKeyframe:" + frame + ":" + value);
                        }

                        @Override
                        public void setKeyframe(
                                final int frame, final double value, final AnimationCurveType curveType) {
                            calls.add("timeRemap.setKeyframe:" + frame + ":" + value);
                        }
                    };
                    final var defaultTargetState = new dev.turboism.sdk.cubism.model.AnimationFormState(
                            List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(5.0, 6.0)),
                            Optional.of(650),
                            Optional.of(0.75f),
                            Optional.of(new dev.turboism.sdk.cubism.model.Color(0.9f, 0.8f, 0.7f, 1.0f)),
                            Optional.of(new dev.turboism.sdk.cubism.model.Color(0.1f, 0.2f, 0.3f, 1.0f)),
                            Optional.of(new dev.turboism.sdk.cubism.model.RotationDeformerForm(
                                    25.0f, 10.0f, -5.0f, 1.25f, true, false)),
                            Optional.of(List.of(new dev.turboism.sdk.cubism.model.ArtPathPoint(
                                    Optional.of("ap-1"),
                                    new dev.turboism.sdk.cubism.model.Point2(5.0f, 6.0f),
                                    4.0f,
                                    0.8f,
                                    new dev.turboism.sdk.cubism.model.Color(0.4f, 0.5f, 0.6f, 1.0f),
                                    true))));
                    final var defaultOrigState = dev.turboism.sdk.cubism.model.AnimationFormState.ofPoints(
                            List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(0.0, 0.0)));
                    final var kf = new dev.turboism.sdk.cubism.model.AnimationFormKeyframe(
                            10,
                            defaultTargetState.points(),
                            defaultOrigState.points(),
                            Optional.of(defaultTargetState),
                            Optional.of(defaultOrigState));
                    final var objTrack = new dev.turboism.sdk.cubism.model.AnimationFormObjectTrack(
                            "obj-form-1",
                            "Mesh1",
                            dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                            List.of(kf),
                            Optional.of("parent-deformer-9"),
                            Optional.of(true));
                    return Optional.of(new dev.turboism.sdk.cubism.model.AnimationFormAnimation() {
                        @Override
                        public List<dev.turboism.sdk.cubism.model.AnimationFormObjectTrack> tracks() {
                            return List.of(objTrack);
                        }

                        @Override
                        public dev.turboism.sdk.cubism.model.AnimationFormKeyframe createKeyframe(
                                final String objectGuid,
                                final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                                final int frame,
                                final boolean copyPreviousForm) {
                            calls.add("form.createKeyframe:"
                                    + objectGuid
                                    + ":"
                                    + scope.name()
                                    + ":"
                                    + frame
                                    + ":"
                                    + copyPreviousForm);
                            return new dev.turboism.sdk.cubism.model.AnimationFormKeyframe(
                                    frame,
                                    List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(0.0, 0.0)),
                                    List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(0.0, 0.0)));
                        }

                        @Override
                        public void updateKeyframe(
                                final String objectGuid,
                                final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                                final int frame,
                                final dev.turboism.sdk.cubism.model.AnimationFormPatch patch) {
                            lastFormPatch = patch;
                            calls.add("form.updateKeyframe:" + objectGuid + ":" + scope.name() + ":" + frame);
                        }

                        @Override
                        public void resetKeyframe(
                                final String objectGuid,
                                final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                                final int frame) {
                            calls.add("form.resetKeyframe:" + objectGuid + ":" + scope.name() + ":" + frame);
                        }

                        @Override
                        public Optional<AnimationAttribute> timeRemappingAttribute(
                                final String objectGuid, final dev.turboism.sdk.cubism.model.AnimationFormScope scope) {
                            return "obj-form-1".equals(objectGuid)
                                            && scope == dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL
                                    ? Optional.of(timeRemapAttr)
                                    : Optional.empty();
                        }

                        @Override
                        public Optional<List<dev.turboism.sdk.cubism.model.AnimationFormPoint>> interpolatedForm(
                                final String objectGuid,
                                final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                                final int frame) {
                            return Optional.of(List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(2.5, 3.0)));
                        }

                        @Override
                        public Optional<dev.turboism.sdk.cubism.model.AnimationFormState> interpolatedFormState(
                                final String objectGuid,
                                final dev.turboism.sdk.cubism.model.AnimationFormScope scope,
                                final int frame) {
                            return Optional.of(new dev.turboism.sdk.cubism.model.AnimationFormState(
                                    List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(2.5, 3.0)),
                                    Optional.of(575),
                                    Optional.of(0.875f),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty()));
                        }
                    });
                }
            };
            final AnimationScene scene = new AnimationScene() {
                @Override
                public String name() {
                    return "Scene1";
                }

                @Override
                public String guid() {
                    return "scene-1";
                }

                @Override
                public Optional<String> tag() {
                    return Optional.empty();
                }

                @Override
                public Map<Integer, String> markers() {
                    return Map.of();
                }

                @Override
                public int startFrame() {
                    return 0;
                }

                @Override
                public int durationFrames() {
                    return 60;
                }

                @Override
                public double framesPerSecond() {
                    return 30.0;
                }

                @Override
                public int width() {
                    return 1920;
                }

                @Override
                public int height() {
                    return 1080;
                }

                @Override
                public boolean loopMotion() {
                    return true;
                }

                @Override
                public int workspaceStartFrame() {
                    return 0;
                }

                @Override
                public int workspaceEndFrame() {
                    return 60;
                }

                @Override
                public List<AnimationTrack> tracks() {
                    if (!includeMoc3Track) {
                        return List.of(track);
                    }
                    final AnimationTrack moc3Track = new AnimationTrack() {
                        @Override
                        public String guid() {
                            return "track-moc3-1";
                        }

                        @Override
                        public String name() {
                            return "Moc3Model";
                        }

                        @Override
                        public AnimationTrackKind kind() {
                            return AnimationTrackKind.MOC3;
                        }

                        @Override
                        public int startFrame() {
                            return 0;
                        }

                        @Override
                        public int durationFrames() {
                            return 60;
                        }

                        @Override
                        public List<Integer> keyframeFrames() {
                            return List.of(0);
                        }

                        @Override
                        public boolean visible() {
                            return true;
                        }

                        @Override
                        public boolean editable() {
                            return true;
                        }

                        @Override
                        public boolean muted() {
                            return false;
                        }

                        @Override
                        public boolean repeat() {
                            return false;
                        }

                        @Override
                        public List<AnimationTrack> children() {
                            return List.of();
                        }

                        @Override
                        public List<AnimationAttribute> attributes() {
                            return List.of();
                        }

                        @Override
                        public Optional<String> linkedModelGuid() {
                            return Optional.empty();
                        }

                        @Override
                        public Optional<String> linkedSceneGuid() {
                            return Optional.empty();
                        }

                        @Override
                        public Optional<AnimationEyeBlinkEffect> eyeBlinkEffect() {
                            return Optional.of(new AnimationEyeBlinkEffect(
                                    true, "EyeBlink", List.of(new ParameterId("ParamEyeLOpen")), false, false));
                        }

                        @Override
                        public void setEyeBlinkEffect(final AnimationEyeBlinkEffect effect) {
                            calls.add("moc3.setEyeBlinkEffect:" + effect.active() + ":" + effect.name() + ":"
                                    + effect.invert());
                        }

                        @Override
                        public Optional<AnimationLipSyncEffect> lipSyncEffect() {
                            return Optional.of(new AnimationLipSyncEffect(
                                    true,
                                    "LipSync",
                                    List.of(new ParameterId("ParamMouthOpenY")),
                                    Optional.empty(),
                                    false,
                                    true));
                        }

                        @Override
                        public void setLipSyncEffect(final AnimationLipSyncEffect effect) {
                            calls.add("moc3.setLipSyncEffect:" + effect.active() + ":" + effect.name() + ":"
                                    + effect.relative());
                        }
                    };
                    return List.of(track, moc3Track);
                }

                @Override
                public int playheadFrame() {
                    return playhead;
                }

                @Override
                public void seekTo(final int frame) {
                    playhead = frame;
                }

                @Override
                public boolean current() {
                    return true;
                }

                @Override
                public AnimationCurveType defaultCurveType() {
                    return AnimationCurveType.LINEAR;
                }

                @Override
                public AnimationCurveType defaultPartCurveType() {
                    return AnimationCurveType.LINEAR;
                }

                @Override
                public void setDefaultPartCurveType(final AnimationCurveType curveType) {
                    calls.add("scene.setDefaultPartCurveType:" + curveType);
                }

                @Override
                public boolean lockMarker() {
                    return false;
                }

                @Override
                public void setLockMarker(final boolean locked) {
                    calls.add("scene.setLockMarker:" + locked);
                }

                @Override
                public boolean freezeMode() {
                    return false;
                }

                @Override
                public void setFreezeMode(final boolean freeze) {
                    calls.add("scene.setFreezeMode:" + freeze);
                }

                @Override
                public int freezePos() {
                    return 0;
                }

                @Override
                public void setFreezePos(final int frame) {
                    calls.add("scene.setFreezePos:" + frame);
                }

                @Override
                public boolean fixAspect() {
                    return false;
                }

                @Override
                public void setFixAspect(final boolean fixAspect) {
                    calls.add("scene.setFixAspect:" + fixAspect);
                }

                @Override
                public boolean exportMotionFile() {
                    return true;
                }

                @Override
                public void setExportMotionFile(final boolean export) {
                    calls.add("scene.setExportMotionFile:" + export);
                }

                @Override
                public boolean loopMotionEditAssist() {
                    if (!loopMotionEditAssistSupported) {
                        throw new UnsupportedOperationException("loopMotionEditAssist unavailable");
                    }
                    return false;
                }

                @Override
                public void setLoopMotionEditAssist(final boolean enabled) {
                    if (!loopMotionEditAssistSupported) {
                        throw new UnsupportedOperationException("setLoopMotionEditAssist unavailable");
                    }
                    calls.add("scene.setLoopMotionEditAssist:" + enabled);
                }

                @Override
                public void setStartFrame(final int startFrame) {
                    calls.add("scene.setStartFrame:" + startFrame);
                }

                @Override
                public void setDurationFrames(final int durationFrames) {
                    calls.add("scene.setDurationFrames:" + durationFrames);
                }

                @Override
                public void setFramesPerSecond(final double framesPerSecond) {
                    calls.add("scene.setFramesPerSecond:" + framesPerSecond);
                }

                @Override
                public void setWidth(final int width) {
                    calls.add("scene.setWidth:" + width);
                }

                @Override
                public void setHeight(final int height) {
                    calls.add("scene.setHeight:" + height);
                }

                @Override
                public void setLoopMotion(final boolean loopMotion) {
                    calls.add("scene.setLoopMotion:" + loopMotion);
                }

                @Override
                public void setWorkspaceRange(final int startFrame, final int endFrame) {
                    calls.add("scene.setWorkspaceRange:" + startFrame + ":" + endFrame);
                }

                @Override
                public void setTag(final String tag) {
                    calls.add("scene.setTag:" + tag);
                }

                @Override
                public void setMarker(final int frame, final String label) {
                    calls.add("scene.setMarker:" + frame + ":" + label);
                }

                @Override
                public void removeMarker(final int frame) {
                    calls.add("scene.removeMarker:" + frame);
                }

                @Override
                public AnimationTrack addGroupTrack(final String name) {
                    calls.add("scene.addGroupTrack:" + name);
                    return stubGroupTrack("group-added", name);
                }

                @Override
                public AnimationTrack addTrack(final AnimationTrackKind kind, final String name) {
                    calls.add("scene.addTrack:" + kind + ":" + name);
                    return stubGroupTrack("track-added-" + kind.name(), name);
                }

                @Override
                public AnimationTrack addTrack(
                        final AnimationTrackKind kind,
                        final String name,
                        final dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding binding) {
                    if (binding instanceof dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.TextAsset text) {
                        calls.add("scene.addTrack:" + kind + ":" + name + ":text:" + text.text()
                                + text.style().map(s -> ":" + s.fontName()).orElse(""));
                    } else {
                        calls.add("scene.addTrack:" + kind + ":" + name + ":"
                                + binding.getClass().getSimpleName());
                    }
                    return stubGroupTrack("track-added-" + kind.name(), name);
                }

                @Override
                public void removeTrack(final String trackGuid) {
                    calls.add("scene.removeTrack:" + trackGuid);
                }

                @Override
                public void reorderTrack(final String trackGuid, final int targetIndex) {
                    calls.add("scene.reorderTrack:" + trackGuid + ":" + targetIndex);
                }

                @Override
                public AnimationTemplate captureTemplate(
                        final String trackGuid, final int startFrame, final int endFrame) {
                    calls.add("scene.captureTemplate:" + trackGuid + ":" + startFrame + ":" + endFrame);
                    return new AnimationTemplate(
                            startFrame,
                            endFrame,
                            List.of(new AnimationTemplateRow(
                                    "live2dParam_ParamAngleX",
                                    List.of(AnimationKeyframe.scalar(0, 10.0)),
                                    java.util.OptionalDouble.empty(),
                                    java.util.OptionalDouble.empty(),
                                    java.util.OptionalInt.of(0))));
                }

                @Override
                public AnimationTemplateApplyResult applyTemplate(
                        final AnimationTemplate template,
                        final String targetTrackGuid,
                        final int targetStartFrame,
                        final boolean replaceExisting) {
                    calls.add(
                            "scene.applyTemplate:" + targetTrackGuid + ":" + targetStartFrame + ":" + replaceExisting);
                    return new AnimationTemplateApplyResult(
                            template.rows().size(), template.rows().size(), List.of());
                }

                @Override
                public AnimationKeyframeBatchResult applyKeyframeBatch(
                        final List<AnimationKeyframeBatchOperation> operations) {
                    calls.add("scene.applyKeyframeBatch:" + operations.size());
                    lastBatchOperations = List.copyOf(operations);
                    return new AnimationKeyframeBatchResult(operations.size(), operations.size(), 1);
                }
            };
            final AnimationDocument doc = new AnimationDocument() {
                @Override
                public String animationName() {
                    return "MainAnim";
                }

                @Override
                public int sceneCount() {
                    return 1;
                }

                @Override
                public Optional<String> currentSceneName() {
                    return Optional.of("Scene1");
                }

                @Override
                public List<String> sceneNames() {
                    return List.of("Scene1");
                }

                @Override
                public List<AnimationScene> scenes() {
                    return List.of(scene);
                }

                @Override
                public AnimationScene createScene(final String name) {
                    calls.add("doc.createScene:" + name);
                    return stubScene("scene-created", name);
                }

                @Override
                public AnimationScene duplicateScene(final String sceneGuid, final String newName) {
                    calls.add("doc.duplicateScene:" + sceneGuid + ":" + newName);
                    return stubScene("scene-dup", newName);
                }

                @Override
                public void reorderScene(final String sceneGuid, final int targetIndex) {
                    calls.add("doc.reorderScene:" + sceneGuid + ":" + targetIndex);
                }

                @Override
                public void deleteScene(final String sceneGuid) {
                    calls.add("doc.deleteScene:" + sceneGuid);
                }
            };
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        if ("animationDocuments".equals(method.getName())) {
                            return List.of(doc);
                        }
                        if ("bakePhysics".equals(method.getName()) || "bakePhysicsAsync".equals(method.getName())) {
                            final PhysicsSettings.PhysicsBakeRequest req = (PhysicsSettings.PhysicsBakeRequest) args[0];
                            physicsBakeRequests.add(req);
                            if ("bakePhysicsAsync".equals(method.getName()) && asyncBakeHandler != null) {
                                return asyncBakeHandler.apply(req);
                            }
                            final var result = new PhysicsSettings.PhysicsBakeResult(
                                    req.target().animationName(),
                                    req.target().sceneGuid(),
                                    req.target().trackGuid(),
                                    req.fromFrame().orElse(0),
                                    req.toFrame().orElse(60),
                                    req.framesPerSecond().orElse(30.0),
                                    req.curveMode(),
                                    req.duplicateSceneBackup() ? Optional.of("scene-copy-1") : Optional.empty(),
                                    12,
                                    Map.of(new ParameterId("ParamHairFront"), 12));
                            return "bakePhysicsAsync".equals(method.getName())
                                    ? java.util.concurrent.CompletableFuture.completedFuture(result)
                                    : result;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(),
                    new Class<?>[] {CubismModelAccess.class},
                    (proxy, method, args) -> {
                        if ("active".equals(method.getName())) {
                            return model;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("model".equals(method.getName())) {
                            return modelAccess;
                        }
                        if ("animationParameterBookmarks".equals(method.getName()) && bookmarkService != null) {
                            return bookmarkService;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });
            final var scheduler = uiExecutor != null ? executorUiScheduler(uiExecutor) : directUiScheduler();
            this.domain = new McpAnimationDomain(cubism, new McpExecutionBridge(scheduler));
            this.catalog = domain.tools();
        }

        private static dev.turboism.sdk.ui.UiScheduler executorUiScheduler(
                final java.util.concurrent.Executor executor) {
            return new dev.turboism.sdk.ui.UiScheduler() {
                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                    executor.execute(work);
                    return () -> {};
                }

                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                        final Runnable work, final java.time.Duration delay) {
                    executor.execute(work);
                    return () -> {};
                }
            };
        }

        private static dev.turboism.sdk.ui.UiScheduler directUiScheduler() {
            return new dev.turboism.sdk.ui.UiScheduler() {
                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                    work.run();
                    return () -> {};
                }

                @Override
                public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                        final Runnable work, final java.time.Duration delay) {
                    work.run();
                    return () -> {};
                }
            };
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> call(final String toolName, final Map<String, Object> args) {
            return McpRequestRegistry.inSession("session-1", () -> {
                final var result = catalog.call(toolName, new LinkedHashMap<>(args));
                return (Map<String, Object>) result.get("structuredContent");
            });
        }

        private static AnimationTrack stubGroupTrack(final String guid, final String name) {
            return (AnimationTrack) Proxy.newProxyInstance(
                    AnimationTrack.class.getClassLoader(),
                    new Class<?>[] {AnimationTrack.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> guid;
                        case "name" -> name;
                        default -> null;
                    });
        }

        private static AnimationScene stubScene(final String guid, final String name) {
            return (AnimationScene) Proxy.newProxyInstance(
                    AnimationScene.class.getClassLoader(),
                    new Class<?>[] {AnimationScene.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "guid" -> guid;
                        case "name" -> name;
                        default -> null;
                    });
        }
    }
}

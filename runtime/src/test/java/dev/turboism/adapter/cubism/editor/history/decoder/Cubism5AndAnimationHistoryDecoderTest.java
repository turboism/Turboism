package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies JSON-driven Cubism 5 and Animation native history decoding across all eight domains
 * (Physics, Motion Sync, EffectParameterGroups, Deform Paths, BlendShape, AutoYure, Rotate3D,
 * and Animation), including fail-closed feature gating for older Cubism JARs and untrusted
 * {@code Object.toString()} safety.
 */
final class Cubism5AndAnimationHistoryDecoderTest {

    private final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

    @Test
    void decodesPhysicsSettingsSourceAndSet() {
        final VerifiedMemberResolver resolver = fullResolver();

        final PhysicsSetDouble setTarget = new PhysicsSetDouble();
        final NativeHistoryDecodeResult setResult =
                registry.decode(resolver, new SimpleUndoDouble(setTarget), "Physics edit");
        assertDecodedOperation(
                setResult, CubismOperation.UPDATE_PHYSICS_SETTINGS, "PHYSICS_SETTINGS", "physics-settings");

        final PhysicsSourceDouble sourceTarget = new PhysicsSourceDouble(new HostId("PhysGroup1"), "Hair");
        final NativeHistoryDecodeResult propResult =
                registry.decode(resolver, new PropertyUndoDouble("name", sourceTarget, "Old", "New"), "Rename physics");
        assertDecodedOperation(propResult, CubismOperation.UPDATE_PHYSICS_SETTINGS, "PHYSICS_SETTINGS", "PhysGroup1");
    }

    @Test
    void decodesMotionSyncSettingsSourceAndSet() {
        final VerifiedMemberResolver resolver = fullResolver();

        final MotionSyncSetDouble setTarget = new MotionSyncSetDouble();
        final NativeHistoryDecodeResult setResult =
                registry.decode(resolver, new SimpleUndoDouble(setTarget), "MotionSync edit");
        assertDecodedOperation(setResult, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS, "MOTION_SYNC", "motion-sync");

        final MotionSyncSourceDouble sourceTarget = new MotionSyncSourceDouble(new HostId("MsSetting1"), "Mouth");
        final NativeHistoryDecodeResult propResult = registry.decode(
                resolver, new PropertyUndoDouble("name", sourceTarget, "Old", "New"), "Rename motion sync");
        assertDecodedOperation(propResult, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS, "MOTION_SYNC", "MsSetting1");
    }

    @Test
    void decodesEffectParameterGroups() {
        final VerifiedMemberResolver resolver = fullResolver();

        final EffectParameterGroupsDouble target = new EffectParameterGroupsDouble();
        final NativeHistoryDecodeResult result =
                registry.decode(resolver, new SimpleUndoDouble(target), "Edit effect parameter groups");
        assertDecodedOperation(
                result,
                CubismOperation.REPLACE_EFFECT_PARAMETER_GROUPS,
                "EFFECT_PARAMETER_GROUPS",
                "effect-parameter-groups");
    }

    @Test
    void decodesDeformPathControllerExtensionAndAddRemoveExtension() {
        final VerifiedMemberResolver resolver = fullResolver();

        final ControllableSourceDouble owner = new ControllableSourceDouble(new HostId("Mesh1"), "Hair");
        final ControllerExtensionDouble ext = new ControllerExtensionDouble(owner);
        final NativeHistoryDecodeResult simpleResult =
                registry.decode(resolver, new SimpleUndoDouble(ext), "Deform path edit");
        assertDecodedOperation(simpleResult, CubismOperation.MANAGE_PARAMETERS, "DEFORM_PATH", "Mesh1");

        final AddRemoveExtensionDouble addExt = new AddRemoveExtensionDouble(owner, true, ext);
        final NativeHistoryDecodeResult addResult = registry.decode(resolver, addExt, "Add deform path");
        assertDecodedOperation(addResult, CubismOperation.MANAGE_PARAMETERS, "DEFORM_PATH", "Mesh1");
        assertEquals(
                HistoryAction.DetailLevel.FULL, addResult.detail().orElseThrow().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                addResult.detail().orElseThrow().changes().get(0).operation());

        final GenericExtensionDouble genericExt = new GenericExtensionDouble(new HostGuid("ext-guid-42"));
        final AddRemoveExtensionDouble removeGeneric = new AddRemoveExtensionDouble(owner, false, genericExt);
        final NativeHistoryDecodeResult genericResult = registry.decode(resolver, removeGeneric, "Remove extension");
        assertDecodedOperation(genericResult, CubismOperation.UPDATE_MODEL_SETTINGS, "EXTENSION", "ext-guid-42");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                genericResult.detail().orElseThrow().detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                genericResult.detail().orElseThrow().changes().get(0).operation());
    }

    @Test
    void decodesBlendShapeSetTargetAndUndoEntries() {
        final VerifiedMemberResolver resolver = fullResolver();

        final ControllableSourceDouble owner = new ControllableSourceDouble(new HostId("Mesh1"), "Face");
        final MorphTargetSetDouble setTarget = new MorphTargetSetDouble(owner);
        final NativeHistoryDecodeResult setResult =
                registry.decode(resolver, new SimpleUndoDouble(setTarget), "Edit blend shape set");
        assertDecodedOperation(setResult, CubismOperation.UPDATE_BLEND_SHAPE_BINDING, "BLEND_SHAPE_BINDING", "Mesh1");

        final MorphTargetDouble morphTarget = new MorphTargetDouble(owner);
        final NativeHistoryDecodeResult keyformResult =
                registry.decode(resolver, new SimpleUndoDouble(morphTarget), "Edit blend shape keyform");
        assertDecodedOperation(
                keyformResult, CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM, "BLEND_SHAPE_KEYFORM", "Mesh1");

        final AddMorphTargetUndoDouble addMorph = new AddMorphTargetUndoDouble(owner, true);
        final NativeHistoryDecodeResult addResult = registry.decode(resolver, addMorph, "Add blend shape");
        assertDecodedOperation(addResult, CubismOperation.UPDATE_BLEND_SHAPE_BINDING, "MORPH_TARGET", "Mesh1");
        assertEquals(
                HistoryAction.DetailLevel.FULL, addResult.detail().orElseThrow().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                addResult.detail().orElseThrow().changes().get(0).operation());

        final ChangeMorphTargetParamUndoDouble changeParam =
                new ChangeMorphTargetParamUndoDouble(morphTarget, 0.25f, 0.75f);
        final NativeHistoryDecodeResult changeResult =
                registry.decode(resolver, changeParam, "Change blend shape parameter");
        assertDecodedOperation(changeResult, CubismOperation.UPDATE_BLEND_SHAPE_KEYFORM, "MORPH_TARGET", "Mesh1");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                changeResult.detail().orElseThrow().detailLevel());
        assertEquals(
                Optional.of("0.25"),
                changeResult.detail().orElseThrow().changes().get(0).before());
        assertEquals(
                Optional.of("0.75"),
                changeResult.detail().orElseThrow().changes().get(0).after());
    }

    @Test
    void decodesAutoYureExtensionAndYureUndoable() {
        final VerifiedMemberResolver resolver = fullResolver();

        final ControllableSourceDouble owner = new ControllableSourceDouble(new HostId("MeshHair"), "Hair");
        final AutoYureExtensionDouble ext = new AutoYureExtensionDouble(owner);
        final NativeHistoryDecodeResult simpleResult =
                registry.decode(resolver, new SimpleUndoDouble(ext), "AutoYure edit");
        assertDecodedOperation(simpleResult, CubismOperation.UPDATE_AUTO_YURE_BINDING, "AUTO_YURE", "MeshHair");

        final AddRemoveExtensionDouble addExt = new AddRemoveExtensionDouble(owner, true, ext);
        final NativeHistoryDecodeResult addResult = registry.decode(resolver, addExt, "Add AutoYure");
        assertDecodedOperation(addResult, CubismOperation.UPDATE_AUTO_YURE_BINDING, "AUTO_YURE", "MeshHair");
        assertEquals(
                HistoryAction.DetailLevel.FULL, addResult.detail().orElseThrow().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                addResult.detail().orElseThrow().changes().get(0).operation());

        final AutoYureUndoableDouble yureUndoable = new AutoYureUndoableDouble(
                new HostGuid("ParamHairGuid"),
                new AutoYureStatusConfigDouble(false, false, "TOP", false, List.of("e1")),
                new AutoYureStatusConfigDouble(true, true, "BOTTOM", true, List.of("e1", "e2")),
                List.of(ext));
        final NativeHistoryDecodeResult yureResult = registry.decode(resolver, yureUndoable, "Edit AutoYure");
        assertDecodedOperation(yureResult, CubismOperation.UPDATE_AUTO_YURE_BINDING, "AUTO_YURE", "ParamHairGuid");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                yureResult.detail().orElseThrow().detailLevel());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ENABLED",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_SYNC",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ROOT", "TOP"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_FLIP",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ENTRIES", "1"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_TARGETS", "1"))),
                yureResult.detail().orElseThrow().changes().get(0).before());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ENABLED",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_SYNC",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ROOT", "BOTTOM"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_FLIP",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ENTRIES", "2"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_TARGETS", "1"))),
                yureResult.detail().orElseThrow().changes().get(0).after());
    }

    @Test
    void decodesRotate3DExtensionAndAddRemoveExtension() {
        final VerifiedMemberResolver resolver = fullResolver();

        final ControllableSourceDouble owner = new ControllableSourceDouble(new HostId("DeformerHead"), "Head");
        final Rotate3DExtensionDouble ext = new Rotate3DExtensionDouble(owner);
        final NativeHistoryDecodeResult simpleResult =
                registry.decode(resolver, new SimpleUndoDouble(ext), "Rotate3D edit");
        assertDecodedOperation(simpleResult, CubismOperation.UPDATE_DEFORMER_PROPERTIES, "ROTATE_3D", "DeformerHead");

        final AddRemoveExtensionDouble addExt = new AddRemoveExtensionDouble(owner, true, ext);
        final NativeHistoryDecodeResult addResult = registry.decode(resolver, addExt, "Add Rotate3D");
        assertDecodedOperation(addResult, CubismOperation.UPDATE_DEFORMER_PROPERTIES, "ROTATE_3D", "DeformerHead");
        assertEquals(
                HistoryAction.DetailLevel.FULL, addResult.detail().orElseThrow().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                addResult.detail().orElseThrow().changes().get(0).operation());
    }

    @Test
    void decodesAnimationDocumentSceneTrackAttributeAndFormAnimationUndo() {
        final VerifiedMemberResolver resolver = fullResolver();

        final AnimationDouble anim = new AnimationDouble("MainAnim");
        final NativeHistoryDecodeResult animResult =
                registry.decode(resolver, new SimpleUndoDouble(anim), "Manage scenes");
        assertDecodedOperation(animResult, CubismOperation.MANAGE_ANIMATION_SCENES, "ANIMATION_DOCUMENT", "MainAnim");

        final SceneSourceDouble scene = new SceneSourceDouble(new HostGuid("scene-guid-1"), "Scene1");
        final NativeHistoryDecodeResult sceneSimple =
                registry.decode(resolver, new SimpleUndoDouble(scene), "Scene edit");
        assertDecodedOperation(sceneSimple, CubismOperation.UPDATE_ANIMATION_SCENE, "ANIMATION_SCENE", "scene-guid-1");

        final TrackSourceDouble track = new Live2DModelTrackSourceDouble(
                new HostGuid("track-guid-1"), "ModelTrack", 0, 120, true, false, true, false, List.of("kf1", "kf2"));
        final TrackSourceDouble trackAfter = new Live2DModelTrackSourceDouble(
                new HostGuid("track-guid-1"), "ModelTrack", 10, 150, false, true, true, true, List.of("kf1"));
        final NativeHistoryDecodeResult trackSimple =
                registry.decode(resolver, new SimpleUndoDouble(track, track, trackAfter), "Edit track");
        assertDecodedOperation(trackSimple, CubismOperation.UPDATE_ANIMATION_TRACK, "ANIMATION_TRACK", "track-guid-1");
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_NAME", "ModelTrack"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_START", "0"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_DURATION", "120"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_VISIBLE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_MUTE", HistoryVocabulary.encodeBoolean(false)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_EDITABLE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_REPEAT", HistoryVocabulary.encodeBoolean(false)))),
                trackSimple.detail().orElseThrow().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_NAME", "ModelTrack"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_START", "10"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_DURATION", "150"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_VISIBLE", HistoryVocabulary.encodeBoolean(false)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_MUTE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_EDITABLE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_REPEAT", HistoryVocabulary.encodeBoolean(true)))),
                trackSimple.detail().orElseThrow().changes().get(0).after());

        final Optional<HistoryTarget> projectedTrackDomain = ModelTargetProjection.resolveDomain(resolver, track);
        assertEquals(
                Optional.of(
                        new HistoryTarget("ANIMATION_TRACK", Optional.of("track-guid-1"), Optional.of("ModelTrack"))),
                projectedTrackDomain);
        final Optional<HistoryTarget> projectedTrackResolve = ModelTargetProjection.resolve(resolver, track);
        assertEquals(
                Optional.of(new HistoryTarget("TRACK", Optional.of("track-guid-1"), Optional.of("ModelTrack"))),
                projectedTrackResolve);

        final AddRemoveTrackDouble addTrack = new AddRemoveTrackDouble(true, track);
        final NativeHistoryDecodeResult addTrackResult = registry.decode(resolver, addTrack, "Add track");
        assertDecodedOperation(
                addTrackResult, CubismOperation.UPDATE_ANIMATION_TRACK, "ANIMATION_TRACK", "track-guid-1");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                addTrackResult.detail().orElseThrow().detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD,
                addTrackResult.detail().orElseThrow().changes().get(0).operation());

        final AttrDouble attr = new AttrFloatDouble(
                new HostGuid("attr-guid-1"), new HostId("ParamAngleX"), "Angle X", true, false, new String[] {"k1", "k2"
                });
        final AttrDouble attrAfter = new AttrFloatDouble(
                new HostGuid("attr-guid-1"), new HostId("ParamAngleX"), "Angle X", false, true, new String[] {"k1"});
        final NativeHistoryDecodeResult attrResult =
                registry.decode(resolver, new SimpleUndoDouble(attr, attr, attrAfter), "Edit curve");
        assertDecodedOperation(
                attrResult, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, "ANIMATION_ATTRIBUTE", "ParamAngleX");
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_NAME", "Angle X"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_ACTIVE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_EDITABLE", HistoryVocabulary.encodeBoolean(false)),
                        HistoryVocabulary.encodeValueToken(
                                "DOMAIN_KEY_FRAMES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")))),
                attrResult.detail().orElseThrow().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_NAME", "Angle X"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_ACTIVE", HistoryVocabulary.encodeBoolean(false)),
                        HistoryVocabulary.encodeValueToken("DOMAIN_EDITABLE", HistoryVocabulary.encodeBoolean(true)),
                        HistoryVocabulary.encodeValueToken(
                                "DOMAIN_KEY_FRAMES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")))),
                attrResult.detail().orElseThrow().changes().get(0).after());

        final Optional<HistoryTarget> projectedAttr = ModelTargetProjection.resolve(resolver, attr);
        assertEquals(
                Optional.of(
                        new HistoryTarget("ANIMATION_ATTRIBUTE", Optional.of("ParamAngleX"), Optional.of("Angle X"))),
                projectedAttr);

        // Verify summary length capping preserves valid @hv: syntax without mid-token truncation.
        final String longName = "VeryLongTrackName_" + "x".repeat(300);
        final TrackSourceDouble longTrack = new Live2DModelTrackSourceDouble(
                new HostGuid("track-guid-long"), longName, 0, 60, true, false, true, false, List.of("kf1"));
        final NativeHistoryDecodeResult longTrackResult =
                registry.decode(resolver, new SimpleUndoDouble(longTrack, longTrack, longTrack), "Long track");
        final String encodedLongSummary =
                longTrackResult.detail().orElseThrow().changes().get(0).before().orElseThrow();
        assertTrue(
                encodedLongSummary.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH,
                "Summary must respect MAX_STRING_LENGTH: " + encodedLongSummary.length());
        assertTrue(
                HistoryVocabulary.standard().parseValueToken(encodedLongSummary).isPresent(),
                "Truncated summary must remain a valid @hv: token: " + encodedLongSummary);

        // Verify Map fields encode with ENTRY_COUNT token.
        final ControllableSourceDouble mapOwner = new ControllableSourceDouble(new HostId("MeshMap"), "MapMesh");
        final AutoYureExtensionDouble mapBefore = new AutoYureExtensionDouble(mapOwner, Map.of("p1", "c1"));
        final AutoYureExtensionDouble mapAfter = new AutoYureExtensionDouble(mapOwner, Map.of("p1", "c1", "p2", "c2"));
        final NativeHistoryDecodeResult mapResult =
                registry.decode(resolver, new SimpleUndoDouble(mapBefore, mapBefore, mapAfter), "AutoYure map");
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken(
                                "DOMAIN_CONFIGS", HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "1")))),
                mapResult.detail().orElseThrow().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken(
                                "DOMAIN_CONFIGS", HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "2")))),
                mapResult.detail().orElseThrow().changes().get(0).after());

        final ControllableSourceDouble mesh = new ControllableSourceDouble(new HostId("MeshFace"), "Face");
        final FormAnimationUndoDouble formUndo = new FormAnimationUndoDouble(
                12,
                true,
                List.of(mesh),
                java.util.Map.of(new HostGuid("fa-1"), new Object()),
                java.util.Map.of(new HostGuid("fa-1"), new Object(), new HostGuid("fa-2"), new Object()));
        final NativeHistoryDecodeResult formResult = registry.decode(resolver, formUndo, "Form animation");
        assertDecodedOperation(formResult, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, "FORM_ANIMATION", "MeshFace");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                formResult.detail().orElseThrow().detailLevel());
        assertEquals(
                Optional.empty(),
                formResult.detail().orElseThrow().targets().get(0).displayName());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "12",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "FORM_ANIMATION_SCOPE_LOCAL"),
                        "1",
                        "fa-1")),
                formResult.detail().orElseThrow().changes().get(0).before());
        final var formAfterParsed = dev.turboism.sdk.cubism.history.HistoryVocabulary.standard()
                .parseValueToken(formResult
                        .detail()
                        .orElseThrow()
                        .changes()
                        .get(0)
                        .after()
                        .orElseThrow())
                .orElseThrow();
        assertEquals(
                "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS", formAfterParsed.entry().name());
        assertEquals("12", formAfterParsed.arguments().get(0));
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_LOCAL"),
                formAfterParsed.arguments().get(1));
        assertEquals("2", formAfterParsed.arguments().get(2));

        final FormAnimationUndoAllDouble formAll = new FormAnimationUndoAllDouble(
                java.util.Map.of("g1", List.of("f0")),
                java.util.Map.of("g1", List.of("f0", "f1")),
                java.util.Map.of(),
                java.util.Map.of("l1", List.of("lf0")));
        final NativeHistoryDecodeResult formAllResult = registry.decode(resolver, formAll, "Form animation all frames");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, formAllResult.outcome());
        final HistoryEntryDetail formAllDetail = formAllResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, formAllDetail.detailLevel());
        assertEquals("FORM_ANIMATION", formAllDetail.targets().get(0).type());
        assertEquals(Optional.empty(), formAllDetail.targets().get(0).displayName());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_ALL_FRAMES", "1", "1", "0", "0")),
                formAllDetail.changes().get(0).before());
        assertEquals(
                Optional.of(dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_ALL_FRAMES", "1", "2", "1", "1")),
                formAllDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE,
                NativeHistoryOperations.resolve(formAllDetail).operation());
    }

    @Test
    void failsClosedWhenFeatureSelectorsAreAbsentOnOlderCubismVersions() {
        final VerifiedMemberResolver olderResolver = resolverFor(simpleAndPropertySelectors());
        final ControllableSourceDouble owner = new ControllableSourceDouble(new HostId("Mesh1"), "Hair");

        final NativeHistoryDecodeResult motionSync =
                registry.decode(olderResolver, new SimpleUndoDouble(new MotionSyncSetDouble()), "MotionSync");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, motionSync.outcome());

        final NativeHistoryDecodeResult autoYure =
                registry.decode(olderResolver, new SimpleUndoDouble(new AutoYureExtensionDouble(owner)), "AutoYure");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, autoYure.outcome());

        final NativeHistoryDecodeResult yureUndoable = registry.decode(
                olderResolver,
                new AutoYureUndoableDouble(new HostGuid("ParamHairGuid"), null, null, List.of()),
                "YureUndoable");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, yureUndoable.outcome());

        final NativeHistoryDecodeResult rotate3d =
                registry.decode(olderResolver, new SimpleUndoDouble(new Rotate3DExtensionDouble(owner)), "Rotate3D");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, rotate3d.outcome());
    }

    @Test
    void neverCallsUntrustedToStringOnUnknownHostObjects() {
        final VerifiedMemberResolver resolver = fullResolver();
        final ExplosiveObject explosive = new ExplosiveObject();

        final NativeHistoryDecodeResult simple =
                registry.decode(resolver, new SimpleUndoDouble(explosive), "Unknown simple");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, simple.outcome());

        final NativeHistoryDecodeResult property =
                registry.decode(resolver, new PropertyUndoDouble("name", explosive, explosive, explosive), "Unknown");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, property.outcome());
    }

    private static void assertDecodedOperation(
            final NativeHistoryDecodeResult result,
            final CubismOperation expectedOperation,
            final String expectedTargetType,
            final String expectedSubjectId) {
        assertEquals(
                NativeHistoryDecodeResult.Outcome.DECODED,
                result.outcome(),
                "expected DECODED, got " + result.outcome() + " (" + result.diagnosticId() + ")");
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertFalse(detail.targets().isEmpty(), "expected at least one decoded target");
        assertEquals(expectedTargetType, detail.targets().get(0).type());
        assertEquals(Optional.of(expectedSubjectId), detail.targets().get(0).id());

        final NativeHistoryOperations.Resolution resolved = NativeHistoryOperations.resolve(detail);
        assertEquals(expectedOperation, resolved.operation());
        assertEquals(Optional.of(expectedSubjectId), resolved.subjectId());
    }

    private static VerifiedMemberResolver fullResolver() {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.addAll(simpleAndPropertySelectors());
        selectors.addAll(baseModelTargetSelectors());
        selectors.addAll(cubism5AndAnimationSelectors());
        return resolverFor(selectors);
    }

    private static VerifiedMemberResolver resolverFor(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                Cubism5AndAnimationHistoryDecoderTest.class.getClassLoader());
    }

    private static List<StaticSelector> simpleAndPropertySelectors() {
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.simple.class", internal(SimpleUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.simple.target",
                        SimpleUndoDouble.class,
                        "getTarget",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.simple.undo",
                        SimpleUndoDouble.class,
                        "getUndoValue",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.simple.redo",
                        SimpleUndoDouble.class,
                        "getRedoValue",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.property.class", internal(PropertyUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.property.name",
                        PropertyUndoDouble.class,
                        "getName",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-history.semantic.property.object",
                        PropertyUndoDouble.class,
                        "getObject",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.property.previous",
                        PropertyUndoDouble.class,
                        "getPrevious",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.property.post",
                        PropertyUndoDouble.class,
                        "getPost",
                        "()Ljava/lang/Object;"));
    }

    private static List<StaticSelector> baseModelTargetSelectors() {
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-model.part-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-mesh-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.art-path-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.alias-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.warp-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.rotation-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.glue-source.class", internal(ControllableSourceDouble.class)),
                StaticSelector.classSelector("cubism.editor-model.id.class", internal(HostId.class)),
                method("cubism.editor-model.id.value", HostId.class, "getIdString", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.guid.class", internal(HostGuid.class)),
                method("cubism.editor-model.guid.value", HostGuid.class, "getGuidString", "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ControllableSourceDouble.class,
                        "getId",
                        "()L" + internal(HostId.class) + ";"),
                method(
                        "cubism.editor-model.editable-mesh-extension.owner",
                        BaseExtensionDouble.class,
                        "getOwner",
                        "()Ljava/lang/Object;"));
    }

    private static List<StaticSelector> cubism5AndAnimationSelectors() {
        final String hostIdDesc = "()L" + internal(HostId.class) + ";";
        final String hostGuidDesc = "()L" + internal(HostGuid.class) + ";";
        return List.of(
                // Physics
                StaticSelector.classSelector(
                        "cubism.editor-model.physics-settings-source-set.class", internal(PhysicsSetDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.physics-settings-source.class", internal(PhysicsSourceDouble.class)),
                method(
                        "cubism.editor-model.physics-settings-source.id",
                        PhysicsSourceDouble.class,
                        "getId",
                        hostIdDesc),
                method(
                        "cubism.editor-model.physics-settings-source.name",
                        PhysicsSourceDouble.class,
                        "getName",
                        "()Ljava/lang/String;"),
                // Motion Sync
                StaticSelector.classSelector(
                        "cubism.editor-model.motion-sync-set.class", internal(MotionSyncSetDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-model.motion-sync-source.class", internal(MotionSyncSourceDouble.class)),
                method("cubism.editor-model.motion-sync-source.id", MotionSyncSourceDouble.class, "getId", hostIdDesc),
                method(
                        "cubism.editor-model.motion-sync-source.name",
                        MotionSyncSourceDouble.class,
                        "getName",
                        "()Ljava/lang/String;"),
                // EffectParameterGroups
                StaticSelector.classSelector(
                        "cubism.editor-model.effect-parameter-groups.class",
                        internal(EffectParameterGroupsDouble.class)),
                // Deform Paths & Extension add/remove
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.class", internal(BaseAddOrRemoveDouble.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.owner",
                        BaseAddOrRemoveDouble.class,
                        "getOwner",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.add-remove.index",
                        BaseAddOrRemoveDouble.class,
                        "getIndex",
                        "()I"),
                method("cubism.editor-history.semantic.add-remove.is-add", BaseAddOrRemoveDouble.class, "isAdd", "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-model.controller-extension.class", internal(ControllerExtensionDouble.class)),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.extension.class",
                        internal(AddRemoveExtensionDouble.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.extension.item",
                        AddRemoveExtensionDouble.class,
                        "getItem",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.extension.guid",
                        GenericExtensionDouble.class,
                        "getGuid",
                        hostGuidDesc),
                // BlendShape
                StaticSelector.classSelector(
                        "cubism.editor-model.morph-target-set.class", internal(MorphTargetSetDouble.class)),
                method(
                        "cubism.editor-model.morph-target-set.owner",
                        MorphTargetSetDouble.class,
                        "getOwner",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.morph-target.class", internal(MorphTargetDouble.class)),
                method(
                        "cubism.editor-model.morph-target.owner",
                        MorphTargetDouble.class,
                        "getOwner",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.morph-target-add.class",
                        internal(AddMorphTargetUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.morph-target-add.obj",
                        AddMorphTargetUndoDouble.class,
                        "getObj",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.morph-target-add.is-add",
                        AddMorphTargetUndoDouble.class,
                        "isAdd",
                        "()Z"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.morph-target-param.class",
                        internal(ChangeMorphTargetParamUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.morph-target-param.old-value",
                        ChangeMorphTargetParamUndoDouble.class,
                        "getOldKeyValue",
                        "()Ljava/lang/Float;"),
                method(
                        "cubism.editor-history.semantic.morph-target-param.new-value",
                        ChangeMorphTargetParamUndoDouble.class,
                        "getNewKeyValue",
                        "()Ljava/lang/Float;"),
                method(
                        "cubism.editor-history.semantic.morph-target-param.morph-target",
                        ChangeMorphTargetParamUndoDouble.class,
                        "getMorphTarget",
                        "()Ljava/lang/Object;"),
                // AutoYure
                StaticSelector.classSelector(
                        "cubism.editor-model.auto-yure-config-extension.class",
                        internal(AutoYureExtensionDouble.class)),
                method(
                        "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
                        AutoYureExtensionDouble.class,
                        "getParamToConfigMap",
                        "()Ljava/util/Map;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.auto-yure-status.class",
                        internal(AutoYureUndoableDouble.class)),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.parameter",
                        AutoYureUndoableDouble.class,
                        "getTargetParameter",
                        hostGuidDesc),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.undo-config",
                        AutoYureUndoableDouble.class,
                        "getUndoConfig",
                        "()L" + internal(AutoYureStatusConfigDouble.class) + ";"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.redo-config",
                        AutoYureUndoableDouble.class,
                        "getRedoConfig",
                        "()L" + internal(AutoYureStatusConfigDouble.class) + ";"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status.target-extensions",
                        AutoYureUndoableDouble.class,
                        "getTargetExtensions",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.entries",
                        AutoYureStatusConfigDouble.class,
                        "getEntries",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.enabled",
                        AutoYureStatusConfigDouble.class,
                        "isEnabled",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.sync-left-right",
                        AutoYureStatusConfigDouble.class,
                        "isSyncLeftRight",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.root-direction",
                        AutoYureStatusConfigDouble.class,
                        "getRootDirection",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-history.semantic.auto-yure-status-config.flip",
                        AutoYureStatusConfigDouble.class,
                        "isFlip",
                        "()Z"),
                // Rotate3D
                StaticSelector.classSelector(
                        "cubism.editor-model.rotate-3d-extension.class", internal(Rotate3DExtensionDouble.class)),
                // Animation
                StaticSelector.classSelector("cubism.editor-model.animation.class", internal(AnimationDouble.class)),
                method("cubism.editor-model.animation.name", AnimationDouble.class, "getName", "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.scene-source.class", internal(SceneSourceDouble.class)),
                method("cubism.editor-model.scene-source.guid", SceneSourceDouble.class, "getGuid", hostGuidDesc),
                method(
                        "cubism.editor-model.scene-source.scene-name",
                        SceneSourceDouble.class,
                        "getName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.track-source.class", internal(TrackSourceDouble.class)),
                method("cubism.editor-model.track-source.guid", TrackSourceDouble.class, "getGuid", hostGuidDesc),
                method(
                        "cubism.editor-model.track-source.name",
                        TrackSourceDouble.class,
                        "getName",
                        "()Ljava/lang/String;"),
                method("cubism.editor-model.track-source.start", TrackSourceDouble.class, "getStart", "()I"),
                method("cubism.editor-model.track-source.duration", TrackSourceDouble.class, "getDuration", "()I"),
                method("cubism.editor-model.track-source.visible", TrackSourceDouble.class, "isVisible", "()Z"),
                method("cubism.editor-model.track-source.mute", TrackSourceDouble.class, "isMute", "()Z"),
                method("cubism.editor-model.track-source.editable", TrackSourceDouble.class, "isEditable", "()Z"),
                method("cubism.editor-model.track-source.repeat", TrackSourceDouble.class, "isRepeat", "()Z"),
                method(
                        "cubism.editor-model.track-source.key-frames",
                        TrackSourceDouble.class,
                        "getKeyFrames",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector("cubism.editor-model.attr.class", internal(AttrDouble.class)),
                method("cubism.editor-model.attr.guid", AttrDouble.class, "getGuid", hostGuidDesc),
                method("cubism.editor-model.attr.id", AttrDouble.class, "getId", hostIdDesc),
                method("cubism.editor-model.attr.name", AttrDouble.class, "getName", "()Ljava/lang/String;"),
                method("cubism.editor-model.attr.active", AttrDouble.class, "isActive", "()Z"),
                method("cubism.editor-model.attr.editable", AttrDouble.class, "isEditable", "()Z"),
                method(
                        "cubism.editor-model.attr.key-frames",
                        AttrDouble.class,
                        "getKeyFrames",
                        "()[Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.track.class", internal(AddRemoveTrackDouble.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.track.item",
                        AddRemoveTrackDouble.class,
                        "getChild",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.form-animation.class", internal(FormAnimationUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.form-animation.frame-pos",
                        FormAnimationUndoDouble.class,
                        "getFramePos",
                        "()I"),
                method(
                        "cubism.editor-history.semantic.form-animation.is-local",
                        FormAnimationUndoDouble.class,
                        "isLocalFormAnimation",
                        "()Z"),
                method(
                        "cubism.editor-history.semantic.form-animation.selected-objects",
                        FormAnimationUndoDouble.class,
                        "getSelectedObjects",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-history.semantic.form-animation.prev-frames",
                        FormAnimationUndoDouble.class,
                        "getPrevFrames",
                        "()Ljava/util/Map;"),
                method(
                        "cubism.editor-history.semantic.form-animation.post-frames",
                        FormAnimationUndoDouble.class,
                        "getPostFrames",
                        "()Ljava/util/Map;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.form-animation-all.class",
                        internal(FormAnimationUndoAllDouble.class)),
                field(
                        "cubism.editor-history.semantic.form-animation-all.prev-frames",
                        FormAnimationUndoAllDouble.class,
                        "prevFrames",
                        "Ljava/util/Map;"),
                field(
                        "cubism.editor-history.semantic.form-animation-all.post-frames",
                        FormAnimationUndoAllDouble.class,
                        "postFrames",
                        "Ljava/util/Map;"),
                field(
                        "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                        FormAnimationUndoAllDouble.class,
                        "prevLocalFrames",
                        "Ljava/util/Map;"),
                field(
                        "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                        FormAnimationUndoAllDouble.class,
                        "postLocalFrames",
                        "Ljava/util/Map;"));
    }

    private static StaticSelector field(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.field(alias, internal(owner), name, descriptor, 0);
    }

    public static final class HostId {
        private final String value;

        HostId(final String value) {
            this.value = value;
        }

        public String getIdString() {
            return value;
        }
    }

    public static final class HostGuid {
        private final String value;

        HostGuid(final String value) {
            this.value = value;
        }

        public String getGuidString() {
            return value;
        }
    }

    public static final class ControllableSourceDouble {
        private final HostId id;
        private final String name;

        ControllableSourceDouble(final HostId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public HostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public abstract static class BaseExtensionDouble {
        private final Object owner;

        BaseExtensionDouble(final Object owner) {
            this.owner = owner;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class SimpleUndoDouble {
        private final Object target;
        private final Object undoValue;
        private final Object redoValue;

        SimpleUndoDouble(final Object target) {
            this(target, null, null);
        }

        SimpleUndoDouble(final Object target, final Object undoValue, final Object redoValue) {
            this.target = target;
            this.undoValue = undoValue;
            this.redoValue = redoValue;
        }

        public Object getTarget() {
            return target;
        }

        public Object getUndoValue() {
            return undoValue;
        }

        public Object getRedoValue() {
            return redoValue;
        }
    }

    public static final class PropertyUndoDouble {
        private final String name;
        private final Object object;
        private final Object previous;
        private final Object post;

        PropertyUndoDouble(final String name, final Object object, final Object previous, final Object post) {
            this.name = name;
            this.object = object;
            this.previous = previous;
            this.post = post;
        }

        public String getName() {
            return name;
        }

        public Object getObject() {
            return object;
        }

        public Object getPrevious() {
            return previous;
        }

        public Object getPost() {
            return post;
        }
    }

    public static final class PhysicsSetDouble {}

    public static final class PhysicsSourceDouble {
        private final HostId id;
        private final String name;

        PhysicsSourceDouble(final HostId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public HostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public static final class MotionSyncSetDouble {}

    public static final class MotionSyncSourceDouble {
        private final HostId id;
        private final String name;

        MotionSyncSourceDouble(final HostId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public HostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public static final class EffectParameterGroupsDouble {}

    public static final class ControllerExtensionDouble extends BaseExtensionDouble {
        ControllerExtensionDouble(final Object owner) {
            super(owner);
        }
    }

    public abstract static class BaseAddOrRemoveDouble {
        private final Object owner;
        private final int index;
        private final boolean add;

        BaseAddOrRemoveDouble(final Object owner, final int index, final boolean add) {
            this.owner = owner;
            this.index = index;
            this.add = add;
        }

        public Object getOwner() {
            return owner;
        }

        public int getIndex() {
            return index;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class GenericExtensionDouble {
        private final HostGuid guid;

        GenericExtensionDouble(final HostGuid guid) {
            this.guid = guid;
        }

        public HostGuid getGuid() {
            return guid;
        }
    }

    public static final class AddRemoveExtensionDouble extends BaseAddOrRemoveDouble {
        private final Object item;

        AddRemoveExtensionDouble(final Object source, final boolean add, final Object item) {
            super(source, 0, add);
            this.item = item;
        }

        public Object getItem() {
            return item;
        }
    }

    public static final class MorphTargetSetDouble {
        private final Object owner;

        MorphTargetSetDouble(final Object owner) {
            this.owner = owner;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class MorphTargetDouble {
        private final Object owner;

        MorphTargetDouble(final Object owner) {
            this.owner = owner;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class AddMorphTargetUndoDouble {
        private final Object obj;
        private final boolean add;

        AddMorphTargetUndoDouble(final Object obj, final boolean add) {
            this.obj = obj;
            this.add = add;
        }

        public Object getObj() {
            return obj;
        }

        public boolean isAdd() {
            return add;
        }
    }

    public static final class ChangeMorphTargetParamUndoDouble {
        private final Object morphTarget;
        private final Float oldKeyValue;
        private final Float newKeyValue;

        ChangeMorphTargetParamUndoDouble(final Object morphTarget, final Float oldKeyValue, final Float newKeyValue) {
            this.morphTarget = morphTarget;
            this.oldKeyValue = oldKeyValue;
            this.newKeyValue = newKeyValue;
        }

        public Object getMorphTarget() {
            return morphTarget;
        }

        public Float getOldKeyValue() {
            return oldKeyValue;
        }

        public Float getNewKeyValue() {
            return newKeyValue;
        }
    }

    public static final class AutoYureExtensionDouble extends BaseExtensionDouble {
        private final Map<String, String> paramToConfigMap;

        AutoYureExtensionDouble(final Object owner) {
            this(owner, Map.of());
        }

        AutoYureExtensionDouble(final Object owner, final Map<String, String> paramToConfigMap) {
            super(owner);
            this.paramToConfigMap = paramToConfigMap;
        }

        public Map<String, String> getParamToConfigMap() {
            return paramToConfigMap;
        }
    }

    public static final class AutoYureStatusConfigDouble {
        private final boolean enabled;
        private final boolean syncLeftRight;
        private final String rootDirection;
        private final boolean flip;
        private final List<?> entries;

        AutoYureStatusConfigDouble(
                final boolean enabled,
                final boolean syncLeftRight,
                final String rootDirection,
                final boolean flip,
                final List<?> entries) {
            this.enabled = enabled;
            this.syncLeftRight = syncLeftRight;
            this.rootDirection = rootDirection;
            this.flip = flip;
            this.entries = entries;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public boolean isSyncLeftRight() {
            return syncLeftRight;
        }

        public String getRootDirection() {
            return rootDirection;
        }

        public boolean isFlip() {
            return flip;
        }

        public List<?> getEntries() {
            return entries;
        }
    }

    public static final class AutoYureUndoableDouble {
        private final HostGuid targetParameter;
        private final AutoYureStatusConfigDouble undoConfig;
        private final AutoYureStatusConfigDouble redoConfig;
        private final List<?> targetExtensions;

        AutoYureUndoableDouble(
                final HostGuid targetParameter,
                final AutoYureStatusConfigDouble undoConfig,
                final AutoYureStatusConfigDouble redoConfig,
                final List<?> targetExtensions) {
            this.targetParameter = targetParameter;
            this.undoConfig = undoConfig;
            this.redoConfig = redoConfig;
            this.targetExtensions = targetExtensions;
        }

        public HostGuid getTargetParameter() {
            return targetParameter;
        }

        public AutoYureStatusConfigDouble getUndoConfig() {
            return undoConfig;
        }

        public AutoYureStatusConfigDouble getRedoConfig() {
            return redoConfig;
        }

        public List<?> getTargetExtensions() {
            return targetExtensions;
        }
    }

    public static final class Rotate3DExtensionDouble extends BaseExtensionDouble {
        Rotate3DExtensionDouble(final Object owner) {
            super(owner);
        }
    }

    public static final class AnimationDouble {
        private final String name;

        AnimationDouble(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static final class SceneSourceDouble {
        private final HostGuid guid;
        private final String name;

        SceneSourceDouble(final HostGuid guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public abstract static class TrackSourceDouble {
        private final HostGuid guid;
        private final String name;
        private final int start;
        private final int duration;
        private final boolean visible;
        private final boolean mute;
        private final boolean editable;
        private final boolean repeat;
        private final List<?> keyFrames;

        TrackSourceDouble(
                final HostGuid guid,
                final String name,
                final int start,
                final int duration,
                final boolean visible,
                final boolean mute,
                final boolean editable,
                final boolean repeat,
                final List<?> keyFrames) {
            this.guid = guid;
            this.name = name;
            this.start = start;
            this.duration = duration;
            this.visible = visible;
            this.mute = mute;
            this.editable = editable;
            this.repeat = repeat;
            this.keyFrames = keyFrames;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public int getStart() {
            return start;
        }

        public int getDuration() {
            return duration;
        }

        public boolean isVisible() {
            return visible;
        }

        public boolean isMute() {
            return mute;
        }

        public boolean isEditable() {
            return editable;
        }

        public boolean isRepeat() {
            return repeat;
        }

        public List<?> getKeyFrames() {
            return keyFrames;
        }
    }

    public static final class Live2DModelTrackSourceDouble extends TrackSourceDouble {
        Live2DModelTrackSourceDouble(
                final HostGuid guid,
                final String name,
                final int start,
                final int duration,
                final boolean visible,
                final boolean mute,
                final boolean editable,
                final boolean repeat,
                final List<?> keyFrames) {
            super(guid, name, start, duration, visible, mute, editable, repeat, keyFrames);
        }
    }

    public static final class AddRemoveTrackDouble extends BaseAddOrRemoveDouble {
        private final Object child;

        AddRemoveTrackDouble(final boolean add, final Object child) {
            super(new Object(), 0, add);
            this.child = child;
        }

        public Object getChild() {
            return child;
        }
    }

    public abstract static class AttrDouble {
        private final HostGuid guid;
        private final HostId id;
        private final String name;
        private final boolean active;
        private final boolean editable;
        private final String[] keyFrames;

        AttrDouble(
                final HostGuid guid,
                final HostId id,
                final String name,
                final boolean active,
                final boolean editable,
                final String[] keyFrames) {
            this.guid = guid;
            this.id = id;
            this.name = name;
            this.active = active;
            this.editable = editable;
            this.keyFrames = keyFrames;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public HostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public boolean isActive() {
            return active;
        }

        public boolean isEditable() {
            return editable;
        }

        public String[] getKeyFrames() {
            return keyFrames;
        }
    }

    public static final class AttrFloatDouble extends AttrDouble {
        AttrFloatDouble(
                final HostGuid guid,
                final HostId id,
                final String name,
                final boolean active,
                final boolean editable,
                final String[] keyFrames) {
            super(guid, id, name, active, editable, keyFrames);
        }
    }

    public static final class FormAnimationUndoDouble {
        private final int framePos;
        private final boolean local;
        private final List<?> selectedObjects;
        private final java.util.Map<?, ?> prevFrames;
        private final java.util.Map<?, ?> postFrames;

        FormAnimationUndoDouble(
                final int framePos,
                final boolean local,
                final List<?> selectedObjects,
                final java.util.Map<?, ?> prevFrames,
                final java.util.Map<?, ?> postFrames) {
            this.framePos = framePos;
            this.local = local;
            this.selectedObjects = selectedObjects;
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
        }

        public int getFramePos() {
            return framePos;
        }

        public boolean isLocalFormAnimation() {
            return local;
        }

        public List<?> getSelectedObjects() {
            return selectedObjects;
        }

        public java.util.Map<?, ?> getPrevFrames() {
            return prevFrames;
        }

        public java.util.Map<?, ?> getPostFrames() {
            return postFrames;
        }
    }

    public static final class FormAnimationUndoAllDouble {
        public final java.util.Map<?, ?> prevFrames;
        public final java.util.Map<?, ?> postFrames;
        public final java.util.Map<?, ?> prevLocalFrames;
        public final java.util.Map<?, ?> postLocalFrames;

        FormAnimationUndoAllDouble(
                final java.util.Map<?, ?> prevFrames,
                final java.util.Map<?, ?> postFrames,
                final java.util.Map<?, ?> prevLocalFrames,
                final java.util.Map<?, ?> postLocalFrames) {
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
            this.prevLocalFrames = prevLocalFrames;
            this.postLocalFrames = postLocalFrames;
        }
    }

    public static final class ExplosiveObject {
        @Override
        public String toString() {
            throw new AssertionError("Decoder must never call Object.toString() on untrusted host objects");
        }
    }
}

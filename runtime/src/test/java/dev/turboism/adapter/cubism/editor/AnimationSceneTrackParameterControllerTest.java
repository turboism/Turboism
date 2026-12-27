package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerGroupBlendAttrSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerSceneEffectSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ParameterControllerKind;
import dev.turboism.sdk.cubism.model.ParameterControllerMarker;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Verifies scene-level and track-level Parameter Controller scoping, multi-scene / multi-track /
 * {@code .moc3} isolation, {@code CMvEffect_ParamCtrlGroups} projection (5.3 blend-weight curve
 * read/write vs 5.2 empty blend attribute vs 5.1 clean degradation).
 */
final class AnimationSceneTrackParameterControllerTest {

    @Test
    void multiSceneMultiTrackAndMoc3IsolationWithEffectProjectionOn53() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver("5.3.05", true, true);
        final List<String> commits = new ArrayList<>();
        final PhysicsAuthoringRuntime authoringRuntime = host.authoringRuntime(resolver, commits);
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", host.model, null, authoringRuntime);
        final EditorAnimationTimelineAccess projector = new EditorAnimationTimelineAccess(
                resolver, (id, m) -> {}, "model-1", host.model, null, authoringRuntime);

        // Scene A: modelTrackA1, nested modelTrackA2 inside a GROUP track, moc3Track, and audioTrack
        final FakeModelTrack hostTrackA1 = host.createModelTrack("track-a1");
        final FakeModelTrack hostTrackA2 = host.createModelTrack("track-a2");
        final FakeMoc3Track hostTrackMoc3 = host.createMoc3Track("track-moc3");
        final FakeAudioTrack hostTrackAudio = new FakeAudioTrack("track-audio");
        final FakeGroupTrack hostGroup = new FakeGroupTrack("group-1", List.of(hostTrackA2));
        final FakeScene hostSceneA =
                host.createScene("scene-a", List.of(hostTrackA1, hostGroup, hostTrackMoc3, hostTrackAudio));

        // Seed markers & effects on Scene A tracks
        final FakeSingleMarker markerA1 = hostTrackA1.addSeedMarker("ctrl-a1", "CtrlA1", "ParamAngleX");
        final FakeAttr blendAttrA1 = hostTrackA1.addSeedGroupWithBlendAttr(markerA1, 0.8);
        final FakeSingleMarker markerA2 = hostTrackA2.addSeedMarker("ctrl-a2", "CtrlA2", "ParamAngleY");
        hostTrackA2.addSeedGroupWithBlendAttr(markerA2, 0.4);
        final FakeSingleMarker markerMoc3 = hostTrackMoc3.addSeedMarker("ctrl-moc3", "CtrlMoc3", "ParamBodyAngleX");
        hostTrackMoc3.addSeedGroupWithBlendAttr(markerMoc3, 1.0);
        hostSceneA.refreshCalcOrder();

        // Scene B: isolated scene with its own model track and controller
        final FakeModelTrack hostTrackB1 = host.createModelTrack("track-b1");
        final FakeSingleMarker markerB1 = hostTrackB1.addSeedMarker("ctrl-b1", "CtrlB1", "ParamEyeLOpen");
        hostTrackB1.addSeedGroupWithBlendAttr(markerB1, 0.5);
        final FakeScene hostSceneB = host.createScene("scene-b", List.of(hostTrackB1));
        hostSceneB.refreshCalcOrder();

        final EditorTimelineProjections.ProjectedTrack pTrackA1 = projectedTrack(
                core, projector, hostTrackA1, hostSceneA, host.fileContent, AnimationTrackKind.LIVE2D_MODEL, List.of());
        final EditorTimelineProjections.ProjectedTrack pTrackA2 = projectedTrack(
                core, projector, hostTrackA2, hostSceneA, host.fileContent, AnimationTrackKind.LIVE2D_MODEL, List.of());
        final EditorTimelineProjections.ProjectedTrack pGroup = projectedTrack(
                core, projector, hostGroup, hostSceneA, host.fileContent, AnimationTrackKind.GROUP, List.of(pTrackA2));
        final EditorTimelineProjections.ProjectedTrack pTrackMoc3 = projectedTrack(
                core, projector, hostTrackMoc3, hostSceneA, host.fileContent, AnimationTrackKind.MOC3, List.of());
        final EditorTimelineProjections.ProjectedTrack pTrackAudio = projectedTrack(
                core, projector, hostTrackAudio, hostSceneA, host.fileContent, AnimationTrackKind.SOUND, List.of());
        final EditorTimelineProjections.ProjectedScene sceneA = projectedScene(
                core,
                projector,
                hostSceneA,
                host.fileContent,
                "SceneA",
                "scene-a",
                List.of(pTrackA1, pGroup, pTrackMoc3, pTrackAudio));

        final EditorTimelineProjections.ProjectedTrack pTrackB1 = projectedTrack(
                core, projector, hostTrackB1, hostSceneB, host.fileContent, AnimationTrackKind.LIVE2D_MODEL, List.of());
        final EditorTimelineProjections.ProjectedScene sceneB =
                projectedScene(core, projector, hostSceneB, host.fileContent, "SceneB", "scene-b", List.of(pTrackB1));

        // 1. Scene-level parameterControllerTracks() returns all supporting tracks including nested & MOC3, excluding
        // AUDIO
        assertEquals(
                List.of("track-a1", "track-a2", "track-moc3"),
                sceneA.parameterControllerTracks().stream()
                        .map(AnimationTrack::guid)
                        .toList());
        assertEquals(
                List.of("track-b1"),
                sceneB.parameterControllerTracks().stream()
                        .map(AnimationTrack::guid)
                        .toList());

        // 2. Non-supporting track returns Optional.empty()
        assertTrue(pTrackAudio.parameterControllers().isEmpty());
        assertTrue(pTrackAudio.paramCtrlGroupsEffect().isEmpty());

        // 3. Per-track ParameterControllers isolation (trackA1 vs trackA2 vs trackMoc3 vs trackB1)
        assertEquals(
                List.of("ctrl-a1"),
                pTrackA1.parameterControllers().orElseThrow().controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("ctrl-a2"),
                pTrackA2.parameterControllers().orElseThrow().controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("ctrl-moc3"),
                pTrackMoc3.parameterControllers().orElseThrow().controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());
        assertEquals(
                List.of("ctrl-b1"),
                pTrackB1.parameterControllers().orElseThrow().controllers().stream()
                        .map(ParameterControllerMarker::guid)
                        .toList());

        // 4. Upserting a controller on the .moc3 track writes ONLY to trackMoc3 and leaves others untouched
        pTrackMoc3
                .parameterControllers()
                .orElseThrow()
                .upsertController(new ParameterControllers.ControllerSpec(
                        null,
                        "Moc3Extra",
                        ParameterControllerKind.SINGLE_POINT,
                        true,
                        List.of(new ParameterId("ParamBodyAngleY")),
                        null));
        assertEquals(
                2, pTrackMoc3.parameterControllers().orElseThrow().controllers().size());
        assertEquals(
                1, pTrackA1.parameterControllers().orElseThrow().controllers().size());
        assertEquals(
                1, pTrackA2.parameterControllers().orElseThrow().controllers().size());
        assertEquals(
                1, pTrackB1.parameterControllers().orElseThrow().controllers().size());

        // 5. Scene-level calculationOrder isolation & mutation
        final List<ParameterControllers.CalculationOrderEntry> orderA = sceneA.parameterControllerCalculationOrder();
        final List<ParameterControllers.CalculationOrderEntry> orderB = sceneB.parameterControllerCalculationOrder();
        assertEquals(
                List.of("ctrl-a1", "ctrl-a2", "ctrl-moc3"),
                orderA.stream()
                        .map(ParameterControllers.CalculationOrderEntry::headControllerGuid)
                        .toList());
        assertEquals(
                List.of("ctrl-b1"),
                orderB.stream()
                        .map(ParameterControllers.CalculationOrderEntry::headControllerGuid)
                        .toList());

        sceneA.setParameterControllerCalculationOrder(List.of(
                new ParameterControllers.CalculationOrderUpdate("ctrl-moc3", false),
                new ParameterControllers.CalculationOrderUpdate("ctrl-a1", true)));
        final List<ParameterControllers.CalculationOrderEntry> updatedOrderA =
                sceneA.parameterControllerCalculationOrder();
        assertEquals("ctrl-moc3", updatedOrderA.get(0).headControllerGuid());
        assertFalse(updatedOrderA.get(0).enabled());
        assertEquals("ctrl-a1", updatedOrderA.get(1).headControllerGuid());
        assertTrue(updatedOrderA.get(1).enabled());
        // Scene B remains completely untouched
        assertEquals(1, sceneB.parameterControllerCalculationOrder().size());
        assertTrue(sceneB.parameterControllerCalculationOrder().get(0).enabled());

        // 6. Scene-level previewBake isolation
        final ParameterControllers.PreviewBakeResult bakeA = sceneA.previewBakeParameterControllers();
        assertTrue(bakeA.succeeded());
        assertEquals(3, bakeA.bakedGroupCount());
        assertEquals("scene-a", host.lastBakedSceneGuid);

        final ParameterControllers.PreviewBakeResult bakeB = sceneB.previewBakeParameterControllers();
        assertTrue(bakeB.succeeded());
        assertEquals(1, bakeB.bakedGroupCount());
        assertEquals(List.of("ctrl-b1"), bakeB.bakedHeadControllerGuids());
        assertEquals("scene-b", host.lastBakedSceneGuid);

        // 7. CMvEffect_ParamCtrlGroups projection on 5.3: groups, blendAttribute (read/write), and markerAttributes
        final AnimationParamCtrlGroupsEffect effectA1 =
                pTrackA1.paramCtrlGroupsEffect().orElseThrow();
        assertTrue(effectA1.active());
        assertEquals("ParamCtrlGroups", effectA1.name());
        assertEquals(1, effectA1.groups().size());
        final AnimationParamCtrlGroupsEffect.Group groupA1 = effectA1.groups().get(0);
        assertEquals("ctrl-a1", groupA1.headControllerGuid());
        assertEquals(List.of("ctrl-a1"), groupA1.controllerGuids());
        assertTrue(groupA1.standAlone());
        assertTrue(groupA1.blendAttribute().isPresent());
        // Marker attributes exclude the blend attribute (filtered via PARAM_CTRL_GROUP_BLEND_ATTR_ID)
        assertEquals(1, effectA1.markerAttributes().size());
        assertEquals("marker_ctrl-a1", effectA1.markerAttributes().get(0).id());

        // Write a keyframe on the 5.3 group blendAttribute and verify host mutation
        final AnimationAttribute blendAttr = groupA1.blendAttribute().orElseThrow();
        assertEquals(FakeEffect.PARAM_CTRL_GROUP_BLEND_ATTR_ID + "ctrl-a1", blendAttr.id());
        blendAttr.setKeyframe(15, 0.25);
        assertEquals(0.25, blendAttrA1.values.get(15), 1e-6);
        final AnimationAttribute reloadedBlendAttr = pTrackA1.paramCtrlGroupsEffect()
                .orElseThrow()
                .groups()
                .get(0)
                .blendAttribute()
                .orElseThrow();
        assertTrue(reloadedBlendAttr.keyframes().stream()
                .anyMatch(k -> k.frame() == 15 && Math.abs(k.value().orElseThrow() - 0.25) < 1e-6));
    }

    @Test
    void effectProjectionOn52DegradesBlendAttributeToEmptyWithoutError() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver("5.2.03", true, false);
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", host.model, null, null);
        final EditorAnimationTimelineAccess projector =
                new EditorAnimationTimelineAccess(resolver, (id, m) -> {}, "model-1", host.model, null, null);

        final FakeModelTrack hostTrack = host.createModelTrack("track-52");
        final FakeSingleMarker marker = hostTrack.addSeedMarker("ctrl-52", "Ctrl52", "ParamAngleX");
        hostTrack.addSeedGroupWithBlendAttr(marker, 0.9);
        final FakeScene hostScene = host.createScene("scene-52", List.of(hostTrack));

        final EditorTimelineProjections.ProjectedTrack pTrack = projectedTrack(
                core, projector, hostTrack, hostScene, host.fileContent, AnimationTrackKind.LIVE2D_MODEL, List.of());

        final AnimationParamCtrlGroupsEffect effect =
                pTrack.paramCtrlGroupsEffect().orElseThrow();
        assertEquals(1, effect.groups().size());
        assertEquals("ctrl-52", effect.groups().get(0).headControllerGuid());
        assertTrue(effect.groups().get(0).blendAttribute().isEmpty(), "5.2.03 must return empty blendAttribute");
        assertEquals(1, effect.markerAttributes().size());
    }

    @Test
    void cubism51DegradesReadsCleanlyAndRejectsSceneWrites() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver51 = host.resolver("5.1.03", false, false);
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver51, (id, m) -> {}, "model-1", host.model, null, null);
        final EditorAnimationTimelineAccess projector =
                new EditorAnimationTimelineAccess(resolver51, (id, m) -> {}, "model-1", host.model, null, null);

        final FakeModelTrack hostTrack = host.createModelTrack("track-51");
        final FakeScene hostScene = host.createScene("scene-51", List.of(hostTrack));
        final EditorTimelineProjections.ProjectedTrack pTrack = projectedTrack(
                core, projector, hostTrack, hostScene, host.fileContent, AnimationTrackKind.LIVE2D_MODEL, List.of());
        final EditorTimelineProjections.ProjectedScene scene =
                projectedScene(core, projector, hostScene, host.fileContent, "Scene51", "scene-51", List.of(pTrack));

        assertEquals(List.of(), scene.parameterControllerTracks());
        assertEquals(List.of(), scene.parameterControllerCalculationOrder());
        assertTrue(pTrack.parameterControllers().isEmpty());
        assertTrue(pTrack.paramCtrlGroupsEffect().isEmpty());

        assertThrows(
                UnsupportedOperationException.class, () -> scene.setParameterControllerCalculationOrder(List.of()));
        assertThrows(UnsupportedOperationException.class, scene::previewBakeParameterControllers);
    }

    private static EditorTimelineProjections.ProjectedScene projectedScene(
            final EditorTimelineAccessCore core,
            final EditorAnimationTimelineAccess projector,
            final FakeScene sceneSource,
            final FakeFileContent fileContent,
            final String name,
            final String guid,
            final List<AnimationTrack> tracks) {
        return new EditorTimelineProjections.ProjectedScene(
                core,
                projector,
                sceneSource,
                fileContent,
                name,
                guid,
                Optional.empty(),
                Map.of(),
                0,
                120,
                30.0,
                1920,
                1080,
                false,
                0,
                120,
                tracks);
    }

    private static EditorTimelineProjections.ProjectedTrack projectedTrack(
            final EditorTimelineAccessCore core,
            final EditorAnimationTimelineAccess projector,
            final FakeTrackBase trackSource,
            final FakeScene sceneSource,
            final FakeFileContent fileContent,
            final AnimationTrackKind kind,
            final List<AnimationTrack> children) {
        return new EditorTimelineProjections.ProjectedTrack(
                core,
                projector,
                trackSource,
                sceneSource,
                fileContent,
                trackSource.guid.value,
                trackSource.guid.value,
                kind,
                0,
                120,
                List.of(),
                true,
                true,
                false,
                false,
                children,
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
    }

    // ------------------------------------------------------------------
    // Minimal fake Cubism Editor host for 5.1 / 5.2 / 5.3 testing
    // ------------------------------------------------------------------

    static final class FakeHost {
        final Object model = new Object();
        final FakeFileContent fileContent = new FakeFileContent();
        final FakeBakeUtils bakeUtils = new FakeBakeUtils();
        final FakeEditMode editMode = new FakeEditMode();
        final FakeCompletePack completePack = new FakeCompletePack();
        final List<FakeSceneDocument> sceneDocs = new ArrayList<>();
        String lastBakedSceneGuid;

        FakeHost() {
            bakeUtils.host = this;
            FakeBakeUtils.INSTANCE = bakeUtils;
        }

        FakeModelTrack createModelTrack(final String guid) {
            return new FakeModelTrack(guid);
        }

        FakeMoc3Track createMoc3Track(final String guid) {
            return new FakeMoc3Track(guid);
        }

        FakeScene createScene(final String guid, final List<FakeTrackBase> tracks) {
            final FakeScene scene = new FakeScene(guid, tracks);
            final FakeSceneDocument doc = new FakeSceneDocument(scene, editMode, completePack);
            sceneDocs.add(doc);
            fileContent.sceneDocs.add(doc);
            return scene;
        }

        PhysicsAuthoringRuntime authoringRuntime(final VerifiedMemberResolver resolver, final List<String> commits) {
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter writer = write -> {
                final FakeGroupUndo edit = new FakeGroupUndo();
                final var contribution = write.contribution(() -> true);
                contribution.undoAdmission().admit(edit, contribution.standaloneLabel());
                contribution.mutation().run();
                if (!contribution.applied().getAsBoolean()) {
                    throw new AssertionError("applied returned false for " + write.operationId());
                }
                contribution.afterCommit().run();
            };
            return new PhysicsAuthoringRuntime(
                    writer, resolver, (subject, actionName) -> commits.add(subject + ":" + actionName));
        }

        VerifiedMemberResolver resolver(
                final String cubismVersion, final boolean authorize52, final boolean authorize53BlendAttr) {
            final List<StaticSelector> selectors = new ArrayList<>();
            final Set<String> capabilities = new LinkedHashSet<>();
            final Map<String, List<String>> capabilityAliases = new LinkedHashMap<>();

            // Common timeline + edit selectors
            selectors.add(clazz("cubism.editor-model.animation-file-content.class", FakeFileContent.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeFileContent.class,
                    "getSceneDocs",
                    "()Ljava/util/List;"));
            selectors.add(clazz("cubism.editor-model.scene-document.class", FakeSceneDocument.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.scene-source",
                    FakeSceneDocument.class,
                    "getSceneSource",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDocument.class,
                    "getCurrentEditMode",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDocument.class,
                    "getCompletePack",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.update-modified",
                    FakeSceneDocument.class,
                    "updateModified",
                    "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)V"));
            selectors.add(ctor(
                    "cubism.editor-model.simple-undo.create",
                    FakeSimpleUndo.class,
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"));
            selectors.add(clazz("cubism.editor-model.undo-listener.class", EditorTestFixtures.UndoListener.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add-listener",
                    FakeSimpleUndo.class,
                    "addListener",
                    "(Ljava/lang/Object;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add", FakeGroupUndo.class, "addEdit", "(Ljava/lang/Object;Z)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.group-undo",
                    FakeGroupUndo.class,
                    "getGroupUndo",
                    "()Ljava/lang/Object;"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.undo.undo", FakeGroupUndo.class, "undo", "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.repaint-canvas",
                    FakeCompletePack.class,
                    "repaintCanvas",
                    "(Z)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.guid.value", FakeGuid.class, "getValue", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"));
            selectors.add(ctor("cubism.editor-model.parameter-id.create", FakeId.class, "(Ljava/lang/String;)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.guid", FakeTrackBase.class, "getGuid", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.root-track",
                    FakeScene.class,
                    "getRootTrack",
                    "()Ljava/lang/Object;"));
            selectors.add(clazz("cubism.editor-model.track-group.class", FakeGroupTrack.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-group.children",
                    FakeGroupTrack.class,
                    "getChildren",
                    "()Ljava/util/List;"));

            // Attribute projection & write selectors
            selectors.add(clazz("cubism.editor-model.attr.class", FakeAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-f.class", FakeAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-i.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-pt.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-point.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-vec2.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-bool.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-int.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-color.class", FakeUnsupportedAttr.class));
            selectors.add(clazz("cubism.editor-model.attr-text.class", FakeUnsupportedAttr.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.id", FakeAttr.class, "getId", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.name", FakeAttr.class, "getName", "()Ljava/lang/String;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.guid", FakeAttr.class, "getGuid", "()Ljava/lang/Object;"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.attr.active", FakeAttr.class, "isActive", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.editable", FakeAttr.class, "isEditable", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.track", FakeAttr.class, "getTrack", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.read-only", FakeAttr.class, "isReadOnly", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.key-frames", FakeAttr.class, "getKeyFrames", "()[I"));
            selectors.add(
                    EditorTestFixtures.method("cubism.editor-model.attr.has-key", FakeAttr.class, "hasKey", "(I)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.sequence", FakeAttr.class, "getSequence", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.value-data", FakeAttr.class, "getSequence", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.value", FakeAttr.class, "getValue", "(I)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.set-value-auto", FakeAttr.class, "setValueAuto", "(ID)V"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr.remove-key", FakeAttr.class, "removeKey", "(I)V"));
            selectors.add(EditorTestFixtures.method("cubism.editor-model.attr-f.min", FakeAttr.class, "getMin", "()D"));
            selectors.add(EditorTestFixtures.method("cubism.editor-model.attr-f.max", FakeAttr.class, "getMax", "()D"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.attr-f.default-value", FakeAttr.class, "getDefaultValue", "()D"));
            selectors.add(clazz("cubism.editor-model.sequence.class", FakeSequence.class));
            selectors.add(clazz("cubism.editor-model.mutable-sequence.class", FakeSequence.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.sequence.keyframes",
                    FakeSequence.class,
                    "getKeyframes",
                    "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.sequence.has-key", FakeSequence.class, "hasKey", "(I)Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.sequence.curve-type",
                    FakeSequence.class,
                    "getCurveType",
                    "(I)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.mutable-sequence.curve-type",
                    FakeSequence.class,
                    "getCurveType",
                    "(I)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.mutable-sequence.point",
                    FakeSequence.class,
                    "getPoint",
                    "(I)Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.mutable-sequence.set-curve-type",
                    FakeSequence.class,
                    "setCurveType",
                    "(ILjava/lang/Object;)V"));
            selectors.add(clazz("cubism.editor-model.curve-type.class", FakeCurveType.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.curve-type.name", FakeCurveType.class, "name", "()Ljava/lang/String;"));
            final String curveTypeDesc = EditorTestFixtures.type(FakeCurveType.class);
            selectors.add(field("cubism.editor-model.curve-type.linear", FakeCurveType.class, "LINEAR", curveTypeDesc));
            selectors.add(field("cubism.editor-model.curve-type.bezier", FakeCurveType.class, "BEZIER", curveTypeDesc));
            selectors.add(field("cubism.editor-model.curve-type.smooth", FakeCurveType.class, "SMOOTH", curveTypeDesc));
            selectors.add(field("cubism.editor-model.curve-type.step", FakeCurveType.class, "STEP", curveTypeDesc));
            selectors.add(field(
                    "cubism.editor-model.curve-type.inverse-step", FakeCurveType.class, "INVERSE_STEP", curveTypeDesc));
            selectors.add(clazz("cubism.editor-model.effect.class", FakeEffect.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.active", FakeEffect.class, "isActive", "()Z"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.id", FakeEffect.class, "getId", "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.effect.attrs", FakeEffect.class, "getAttrList", "()Ljava/util/List;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.effects",
                    FakeTrackBase.class,
                    "getEffects",
                    "()Ljava/util/List;"));

            // Physics authoring runtime write envelope selectors (for NativeParameterControllerBridge writes)
            selectors.add(StaticSelector.staticMethod(
                    "cubism.editor-model.app-controller.instance",
                    EditorTestFixtures.internal(FakeAppController.class),
                    "getInstance",
                    "()Ljava/lang/Object;",
                    StaticSelector.ACCESS_PUBLIC));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.app-controller.current-document",
                    FakeAppController.class,
                    "getCurrentDocument",
                    "()Ljava/lang/Object;"));
            selectors.add(clazz("cubism.editor-model.modeling-document.class", FakeModelingDocument.class));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.modeling-document.edit-mode",
                    FakeModelingDocument.class,
                    "getEditMode",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.modeling-document.complete-pack",
                    FakeModelingDocument.class,
                    "getCompletePack",
                    "()Ljava/lang/Object;"));
            selectors.add(EditorTestFixtures.method(
                    "cubism.editor-model.modeling-document.update-modified",
                    FakeModelingDocument.class,
                    "updateModified",
                    "()V"));

            capabilities.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
            capabilityAliases.put(
                    EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID,
                    new ArrayList<>(EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES));

            if (authorize52) {
                selectors.add(clazz(
                        "cubism.editor-model.param-ctrl-track-source-provider.class",
                        FakeParamCtrlTrackProvider.class));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source-provider.all-tracks",
                        FakeParamCtrlTrackProvider.class,
                        "getAllParamCtrlTrackSource",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source-provider.track-by-guid",
                        FakeParamCtrlTrackProvider.class,
                        "getParamCtrlTrackSource",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(clazz("cubism.editor-model.param-ctrl-track-source.class", FakeParamCtrlTrack.class));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source.group-set",
                        FakeParamCtrlTrack.class,
                        "getParamCtrlGroupSet",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source.group-effect",
                        FakeParamCtrlTrack.class,
                        "getParamCtrlGroupsEffect",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-track-source.or-add-group-effect",
                        FakeParamCtrlTrack.class,
                        "getOrAddParamCtrlGroupsEffect",
                        "()Ljava/lang/Object;"));

                selectors.add(clazz("cubism.editor-model.param-ctrl-group-effect.class", FakeEffect.class));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.name",
                        FakeEffect.class,
                        "getName",
                        "()Ljava/lang/String;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.set-name",
                        FakeEffect.class,
                        "setName",
                        "(Ljava/lang/String;)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.group-list",
                        FakeEffect.class,
                        "getParamCtrlGroupList",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs",
                        FakeEffect.class,
                        "addMarkerAttrs",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs",
                        FakeEffect.class,
                        "removeMarkerAttrs",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.move-marker-attr",
                        FakeEffect.class,
                        "moveMarkerAttr",
                        "(Ljava/lang/Object;I)Ljava/lang/Object;"));
                selectors.add(field(
                        "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix",
                        FakeEffect.class,
                        "PARAM_CTRL_GROUP_BLEND_ATTR_ID",
                        "Ljava/lang/String;"));

                selectors.add(clazz("cubism.editor-model.param-ctrl-group-set.class", FakeGroupSet.class));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.markers",
                        FakeGroupSet.class,
                        "getMarkers",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.groups",
                        FakeGroupSet.class,
                        "getGroups",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.add-marker",
                        FakeGroupSet.class,
                        "addMarker",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.remove-marker",
                        FakeGroupSet.class,
                        "removeMarker",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-set.set-dirty", FakeGroupSet.class, "setDirty", "()V"));

                selectors.add(clazz("cubism.editor-model.param-ctrl-marker.class", FakeMarker.class));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.guid",
                        FakeMarker.class,
                        "getGuid",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.name",
                        FakeMarker.class,
                        "getName",
                        "()Ljava/lang/String;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-name",
                        FakeMarker.class,
                        "setName",
                        "(Ljava/lang/String;)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.stand-alone", FakeMarker.class, "isStandAlone", "()Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-stand-alone",
                        FakeMarker.class,
                        "setStandAlone",
                        "(Z)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.control-param-ids",
                        FakeMarker.class,
                        "getControlParamIds",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param",
                        FakeMarker.class,
                        "addOrRemoveControlParam",
                        "(Ljava/lang/Object;Z)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.point-guids",
                        FakeMarker.class,
                        "getPointGuids",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.target-assessor",
                        FakeMarker.class,
                        "getTargetAssessor",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.set-target-assessor",
                        FakeMarker.class,
                        "setTargetAssessor",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-marker.point-color",
                        FakeMarker.class,
                        "getPointColor",
                        "()Ljava/lang/Object;"));
                selectors.add(clazz("cubism.editor-model.param-ctrl-single-marker.class", FakeSingleMarker.class));
                selectors.add(
                        ctor("cubism.editor-model.param-ctrl-single-marker.create", FakeSingleMarker.class, "()V"));
                selectors.add(clazz("cubism.editor-model.param-ctrl-line-marker.class", FakeLineMarker.class));
                selectors.add(ctor("cubism.editor-model.param-ctrl-line-marker.create", FakeLineMarker.class, "()V"));

                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.scene-source.param-ctrl-calc-order-set",
                        FakeScene.class,
                        "getCalcOrderSet",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.list",
                        FakeCalcOrderSet.class,
                        "getList",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.set-list",
                        FakeCalcOrderSet.class,
                        "setList",
                        "(Ljava/lang/Object;)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.refresh",
                        FakeCalcOrderSet.class,
                        "refresh",
                        "(Ljava/lang/Object;)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-order-set.undo",
                        FakeCalcOrderSet.class,
                        "createUndo",
                        "()Ljava/lang/Object;"));
                selectors.add(ctor(
                        "cubism.editor-model.c-array-list.create", FakeCArrayList.class, "(Ljava/util/Collection;)V"));

                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.track-guid",
                        FakeCalcGroupInfo.class,
                        "getTrackGuid",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.enabled",
                        FakeCalcGroupInfo.class,
                        "isEnabled",
                        "()Z"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.set-enabled",
                        FakeCalcGroupInfo.class,
                        "setEnabled",
                        "(Z)V"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
                        FakeCalcGroupInfo.class,
                        "getGroupFromScene",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));

                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group.head-guid",
                        FakeGroup.class,
                        "getHeadGuid",
                        "()Ljava/lang/Object;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group.markers",
                        FakeGroup.class,
                        "getMarkers",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group.guid-list",
                        FakeGroup.class,
                        "getGuidList",
                        "()Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group.stand-alone", FakeGroup.class, "isStandAlone", "()Z"));

                selectors.add(field(
                        "cubism.editor-model.param-ctrl-bake-utils.instance",
                        FakeBakeUtils.class,
                        "INSTANCE",
                        "L" + FakeBakeUtils.class.getName().replace('.', '/') + ";"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
                        FakeBakeUtils.class,
                        "getBakeGroups",
                        "(Ljava/lang/Object;)Ljava/util/List;"));
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-bake-utils.preview-bake",
                        FakeBakeUtils.class,
                        "previewBake",
                        "(Ljava/lang/Object;Ljava/util/List;Z)Z"));

                capabilities.add(EditorParameterControllerReadSelectorContract.CAPABILITY_ID);
                capabilityAliases.put(
                        EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                        new ArrayList<>(EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES));

                capabilities.add(EditorParameterControllerWriteSelectorContract.CAPABILITY_ID);
                capabilityAliases.put(
                        EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                        new ArrayList<>(EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES));

                capabilities.add(EditorParameterControllerSceneEffectSelectorContract.CAPABILITY_ID);
                capabilityAliases.put(
                        EditorParameterControllerSceneEffectSelectorContract.CAPABILITY_ID,
                        new ArrayList<>(EditorParameterControllerSceneEffectSelectorContract.REQUIRED_ALIASES));
            }

            if (authorize53BlendAttr) {
                selectors.add(EditorTestFixtures.method(
                        "cubism.editor-model.param-ctrl-group-effect.find-blend-attr",
                        FakeEffect.class,
                        "findParamCtrlGroupBlendAttr",
                        "(Ljava/lang/Object;)Ljava/lang/Object;"));
                capabilities.add(EditorParameterControllerGroupBlendAttrSelectorContract.CAPABILITY_ID);
                capabilityAliases.put(
                        EditorParameterControllerGroupBlendAttrSelectorContract.CAPABILITY_ID,
                        new ArrayList<>(EditorParameterControllerGroupBlendAttrSelectorContract.REQUIRED_ALIASES));
            }

            final Set<String> registeredAliases = new LinkedHashSet<>();
            for (final StaticSelector selector : selectors) {
                registeredAliases.add(selector.alias());
            }
            for (final List<String> aliasList : capabilityAliases.values()) {
                for (final String alias : aliasList) {
                    if (registeredAliases.add(alias)) {
                        selectors.add(clazz(alias, Object.class));
                    }
                }
            }

            FakeAppController.INSTANCE = new FakeAppController(new FakeModelingDocument(editMode, completePack));
            return TestVerifiedResolvers.create(
                    cubismVersion,
                    EditorParameterControllerReadSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    capabilityAliases,
                    selectors,
                    AnimationSceneTrackParameterControllerTest.class.getClassLoader());
        }

        private static StaticSelector clazz(final String alias, final Class<?> owner) {
            return StaticSelector.classSelector(alias, EditorTestFixtures.internal(owner));
        }

        private static StaticSelector ctor(final String alias, final Class<?> owner, final String descriptor) {
            return StaticSelector.constructor(
                    alias, EditorTestFixtures.internal(owner), descriptor, StaticSelector.ACCESS_PUBLIC);
        }

        private static StaticSelector field(
                final String alias, final Class<?> owner, final String name, final String descriptor) {
            return StaticSelector.field(
                    alias,
                    EditorTestFixtures.internal(owner),
                    name,
                    descriptor,
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC);
        }
    }

    public interface FakeParamCtrlTrackProvider {
        List<Object> getAllParamCtrlTrackSource();

        Object getParamCtrlTrackSource(Object guid);
    }

    public interface FakeParamCtrlTrack {
        Object getParamCtrlGroupSet();

        Object getParamCtrlGroupsEffect();

        Object getOrAddParamCtrlGroupsEffect();
    }

    public static class FakeGuid {
        final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static class FakeId {
        final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static class FakeFileContent {
        final List<FakeSceneDocument> sceneDocs = new ArrayList<>();

        public List<FakeSceneDocument> getSceneDocs() {
            return sceneDocs;
        }
    }

    public static class FakeSceneDocument {
        final FakeScene scene;
        final FakeEditMode editMode;
        final FakeCompletePack completePack;

        FakeSceneDocument(final FakeScene scene, final FakeEditMode editMode, final FakeCompletePack completePack) {
            this.scene = scene;
            this.editMode = editMode;
            this.completePack = completePack;
        }

        public Object getSceneSource() {
            return scene;
        }

        public Object getCurrentEditMode() {
            return editMode;
        }

        public Object getCompletePack() {
            return completePack;
        }

        public void updateModified() {}
    }

    public static class FakeModelingDocument {
        final FakeEditMode editMode;
        final FakeCompletePack completePack;

        FakeModelingDocument(final FakeEditMode editMode, final FakeCompletePack completePack) {
            this.editMode = editMode;
            this.completePack = completePack;
        }

        public Object getEditMode() {
            return editMode;
        }

        public Object getCompletePack() {
            return completePack;
        }

        public void updateModified() {}
    }

    public static class FakeAppController {
        static FakeAppController INSTANCE;
        final FakeModelingDocument currentDoc;

        FakeAppController(final FakeModelingDocument currentDoc) {
            this.currentDoc = currentDoc;
        }

        public static Object getInstance() {
            return INSTANCE;
        }

        public Object getCurrentDocument() {
            return currentDoc;
        }
    }

    public static class FakeEditMode {
        public Object begin(final String label) {
            return new FakeGroupUndo();
        }

        public void end(final boolean cancel, final Object edit) {}
    }

    public static class FakeGroupUndo {
        final List<Object> undos = new ArrayList<>();

        public boolean addEdit(final Object undo, final boolean flag) {
            undos.add(undo);
            return true;
        }

        public Object getGroupUndo() {
            return this;
        }

        public void undo() {}
    }

    public static class FakeSimpleUndo {
        public FakeSimpleUndo(final String label, final Object target, final Object listener) {}

        public void addListener(final Object listener) {}
    }

    public static class FakeCompletePack {
        public void updateProject() {}

        public void repaintCanvas(final boolean immediate) {}
    }

    public static class FakeScene implements FakeParamCtrlTrackProvider {
        final String guid;
        final FakeGroupTrack rootTrack;
        final FakeCalcOrderSet calcOrderSet = new FakeCalcOrderSet();

        FakeScene(final String guid, final List<FakeTrackBase> topLevelTracks) {
            this.guid = guid;
            this.rootTrack = new FakeGroupTrack("root-" + guid, topLevelTracks);
        }

        public Object getRootTrack() {
            return rootTrack;
        }

        public Object getCalcOrderSet() {
            return calcOrderSet;
        }

        void refreshCalcOrder() {
            calcOrderSet.refresh(this);
        }

        @Override
        public List<Object> getAllParamCtrlTrackSource() {
            final List<Object> result = new ArrayList<>();
            collectParamCtrlTracks(rootTrack, result);
            return result;
        }

        @Override
        public Object getParamCtrlTrackSource(final Object guidObj) {
            final String target = guidObj instanceof FakeGuid fg ? fg.value : String.valueOf(guidObj);
            for (final Object t : getAllParamCtrlTrackSource()) {
                if (t instanceof FakeTrackBase tb && target.equals(tb.guid.value)) {
                    return t;
                }
            }
            return null;
        }

        private static void collectParamCtrlTracks(final FakeTrackBase node, final List<Object> out) {
            if (node instanceof FakeParamCtrlTrack) {
                out.add(node);
            }
            if (node instanceof FakeGroupTrack group) {
                for (final FakeTrackBase child : group.children) {
                    collectParamCtrlTracks(child, out);
                }
            }
        }
    }

    public abstract static class FakeTrackBase {
        final FakeGuid guid;
        final List<Object> effects = new ArrayList<>();

        FakeTrackBase(final String guid) {
            this.guid = new FakeGuid(guid);
        }

        public Object getGuid() {
            return guid;
        }

        public List<Object> getEffects() {
            return effects;
        }
    }

    public static class FakeGroupTrack extends FakeTrackBase {
        final List<FakeTrackBase> children;

        FakeGroupTrack(final String guid, final List<FakeTrackBase> children) {
            super(guid);
            this.children = new ArrayList<>(children);
        }

        public List<FakeTrackBase> getChildren() {
            return children;
        }
    }

    public static class FakeAudioTrack extends FakeTrackBase {
        FakeAudioTrack(final String guid) {
            super(guid);
        }
    }

    public abstract static class FakeParamCtrlTrackBase extends FakeTrackBase implements FakeParamCtrlTrack {
        final FakeGroupSet groupSet = new FakeGroupSet();
        final FakeEffect effect = new FakeEffect(groupSet);

        FakeParamCtrlTrackBase(final String guid) {
            super(guid);
            effects.add(effect);
        }

        FakeSingleMarker addSeedMarker(final String markerGuid, final String name, final String paramId) {
            final FakeSingleMarker m = new FakeSingleMarker(markerGuid, name, true);
            m.controlParamIds.add(new FakeId(paramId));
            groupSet.markers.add(m);
            return m;
        }

        FakeAttr addSeedGroupWithBlendAttr(final FakeMarker headMarker, final double initialBlendWeight) {
            final FakeGroup g = new FakeGroup(headMarker);
            groupSet.groups.add(g);
            final FakeAttr markerAttr =
                    new FakeAttr("marker_" + headMarker.guid.value, "Marker " + headMarker.name, 100.0);
            markerAttr.track = this;
            final FakeAttr blendAttr = new FakeAttr(
                    FakeEffect.PARAM_CTRL_GROUP_BLEND_ATTR_ID + headMarker.guid.value,
                    "Blend " + headMarker.name,
                    initialBlendWeight);
            blendAttr.track = this;
            effect.attrs.add(markerAttr);
            effect.attrs.add(blendAttr);
            effect.blendAttrsByHeadGuid.put(headMarker.guid.value, blendAttr);
            return blendAttr;
        }

        @Override
        public Object getParamCtrlGroupSet() {
            return groupSet;
        }

        @Override
        public Object getParamCtrlGroupsEffect() {
            return effect;
        }

        @Override
        public Object getOrAddParamCtrlGroupsEffect() {
            return effect;
        }
    }

    public static final class FakeModelTrack extends FakeParamCtrlTrackBase {
        FakeModelTrack(final String guid) {
            super(guid);
        }
    }

    public static final class FakeMoc3Track extends FakeParamCtrlTrackBase {
        FakeMoc3Track(final String guid) {
            super(guid);
        }
    }

    public static class FakeGroupSet {
        final List<FakeMarker> markers = new ArrayList<>();
        final List<FakeGroup> groups = new ArrayList<>();

        public List<FakeMarker> getMarkers() {
            return markers;
        }

        public List<FakeGroup> getGroups() {
            return groups;
        }

        public Object addMarker(final Object marker) {
            if (marker instanceof FakeMarker fm) {
                markers.add(fm);
            }
            return new FakeSimpleUndo("addMarker", this, null);
        }

        public Object removeMarker(final Object marker) {
            markers.remove(marker);
            return new FakeSimpleUndo("removeMarker", this, null);
        }

        public void setDirty() {}
    }

    public static class FakeGroup {
        final FakeMarker head;
        final List<FakeMarker> markers;

        FakeGroup(final FakeMarker head) {
            this.head = head;
            this.markers = List.of(head);
        }

        public Object getHeadGuid() {
            return head.guid;
        }

        public List<FakeMarker> getMarkers() {
            return markers;
        }

        public List<FakeGuid> getGuidList() {
            return markers.stream().map(m -> m.guid).toList();
        }

        public boolean isStandAlone() {
            return head.standAlone;
        }
    }

    public static class FakeEffect {
        public static final String PARAM_CTRL_GROUP_BLEND_ATTR_ID = "paramCtrlGroupBlend_";
        final FakeGroupSet groupSet;
        final List<FakeAttr> attrs = new ArrayList<>();
        final Map<String, FakeAttr> blendAttrsByHeadGuid = new LinkedHashMap<>();
        boolean active = true;
        String name = "ParamCtrlGroups";

        FakeEffect(final FakeGroupSet groupSet) {
            this.groupSet = groupSet;
        }

        public boolean isActive() {
            return active;
        }

        public Object getId() {
            return new FakeId("Effect_ParamCtrlGroups");
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public List<FakeGroup> getParamCtrlGroupList() {
            return groupSet.groups;
        }

        public List<FakeAttr> getAttrList() {
            return attrs;
        }

        public Object findParamCtrlGroupBlendAttr(final Object groupObj) {
            if (groupObj instanceof FakeGroup g) {
                return blendAttrsByHeadGuid.get(g.head.guid.value);
            }
            return null;
        }

        public Object addMarkerAttrs(final Object marker) {
            return new FakeSimpleUndo("addMarkerAttrs", this, null);
        }

        public Object removeMarkerAttrs(final Object marker) {
            return new FakeSimpleUndo("removeMarkerAttrs", this, null);
        }

        public Object moveMarkerAttr(final Object marker, final int idx) {
            return new FakeSimpleUndo("moveMarkerAttr", this, null);
        }
    }

    public static class FakeMarker {
        final FakeGuid guid;
        String name;
        boolean standAlone;
        final List<FakeId> controlParamIds = new ArrayList<>();
        final List<FakeGuid> pointGuids = new ArrayList<>();
        Object targetAssessor;

        FakeMarker(final String guid, final String name, final boolean standAlone) {
            this.guid = new FakeGuid(guid);
            this.name = name;
            this.standAlone = standAlone;
        }

        public Object getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public void setName(final String name) {
            this.name = name;
        }

        public boolean isStandAlone() {
            return standAlone;
        }

        public Object setStandAlone(final boolean value) {
            this.standAlone = value;
            return new FakeSimpleUndo("setStandAlone", this, null);
        }

        public List<FakeId> getControlParamIds() {
            return controlParamIds;
        }

        public Object addOrRemoveControlParam(final Object idObj, final boolean add) {
            final FakeId id = (FakeId) idObj;
            if (add) {
                controlParamIds.add(id);
            } else {
                controlParamIds.removeIf(existing -> existing.value.equals(id.value));
            }
            return new FakeSimpleUndo("param", this, null);
        }

        public List<FakeGuid> getPointGuids() {
            return pointGuids;
        }

        public Object getTargetAssessor() {
            return targetAssessor;
        }

        public Object setTargetAssessor(final Object assessor) {
            this.targetAssessor = assessor;
            return new FakeSimpleUndo("assessor", this, null);
        }

        public Object getPointColor() {
            return null;
        }
    }

    public static final class FakeSingleMarker extends FakeMarker {
        public FakeSingleMarker() {
            super("ctrl-" + UUID.randomUUID(), "Single", false);
        }

        FakeSingleMarker(final String guid, final String name, final boolean standAlone) {
            super(guid, name, standAlone);
        }
    }

    public static final class FakeLineMarker extends FakeMarker {
        public FakeLineMarker() {
            super("line-" + UUID.randomUUID(), "Line", false);
        }
    }

    public static class FakeCalcOrderSet {
        List<FakeCalcGroupInfo> list = new ArrayList<>();

        public List<FakeCalcGroupInfo> getList() {
            return list;
        }

        @SuppressWarnings("unchecked")
        public void setList(final Object rawList) {
            this.list = new ArrayList<>((Collection<FakeCalcGroupInfo>) rawList);
        }

        public void refresh(final Object sceneObj) {
            if (!(sceneObj instanceof FakeScene scene)) {
                return;
            }
            if (!list.isEmpty()) {
                return;
            }
            for (final Object trackObj : scene.getAllParamCtrlTrackSource()) {
                if (trackObj instanceof FakeParamCtrlTrackBase track) {
                    for (final FakeGroup group : track.groupSet.groups) {
                        list.add(new FakeCalcGroupInfo(track.guid, group.head.guid.value, true));
                    }
                }
            }
        }

        public Object createUndo() {
            return new FakeSimpleUndo("calcOrder", this, null);
        }
    }

    public static class FakeCalcGroupInfo {
        final FakeGuid trackGuid;
        final String headGuid;
        boolean enabled;

        FakeCalcGroupInfo(final FakeGuid trackGuid, final String headGuid, final boolean enabled) {
            this.trackGuid = trackGuid;
            this.headGuid = headGuid;
            this.enabled = enabled;
        }

        public Object getTrackGuid() {
            return trackGuid;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }

        public Object getGroupFromScene(final Object sceneObj) {
            if (!(sceneObj instanceof FakeScene scene)) {
                return null;
            }
            for (final Object trackObj : scene.getAllParamCtrlTrackSource()) {
                if (trackObj instanceof FakeParamCtrlTrackBase track && track.guid.value.equals(trackGuid.value)) {
                    for (final FakeGroup g : track.groupSet.groups) {
                        if (g.head.guid.value.equals(headGuid)) {
                            return g;
                        }
                    }
                }
            }
            return null;
        }
    }

    public static class FakeBakeUtils {
        public static FakeBakeUtils INSTANCE;
        FakeHost host;

        public List<FakeCalcGroupInfo> getBakeGroups(final Object sceneObj) {
            if (sceneObj instanceof FakeScene scene) {
                return scene.calcOrderSet.list;
            }
            return List.of();
        }

        public boolean previewBake(final Object sceneObj, final List<?> groups, final boolean flag) {
            if (sceneObj instanceof FakeScene scene && host != null) {
                host.lastBakedSceneGuid = scene.guid;
            }
            return true;
        }
    }

    public enum FakeCurveType {
        LINEAR,
        STEP,
        INVERSE_STEP,
        BEZIER,
        SMOOTH
    }

    public static final class FakeUnsupportedAttr {}

    public static final class FakeAttr {
        final FakeId id;
        final String name;
        final FakeGuid guid;
        Object track;
        final TreeMap<Integer, Double> values = new TreeMap<>();
        final FakeSequence sequence = new FakeSequence(values);

        FakeAttr(final String id, final String name, final double initialValue) {
            this.id = new FakeId(id);
            this.name = name;
            this.guid = new FakeGuid("attr-" + id);
            this.values.put(0, initialValue);
        }

        public Object getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public Object getGuid() {
            return guid;
        }

        public boolean isActive() {
            return true;
        }

        public boolean isEditable() {
            return true;
        }

        public Object getTrack() {
            return track;
        }

        public boolean isReadOnly() {
            return false;
        }

        public boolean hasKey(final int frame) {
            return values.containsKey(frame);
        }

        public int[] getKeyFrames() {
            return values.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        public Object getSequence() {
            return sequence;
        }

        public Object getValue(final int frame) {
            final Double exact = values.get(frame);
            if (exact != null) {
                return exact;
            }
            final Map.Entry<Integer, Double> floor = values.floorEntry(frame);
            return floor != null ? floor.getValue() : 0.0;
        }

        public void setValueAuto(final int frame, final double value) {
            values.put(frame, value);
        }

        public void removeKey(final int frame) {
            values.remove(frame);
        }

        public double getMin() {
            return 0.0;
        }

        public double getMax() {
            return 1.0;
        }

        public double getDefaultValue() {
            return 1.0;
        }
    }

    public static final class FakeSequence {
        final TreeMap<Integer, Double> values;
        final Map<Integer, FakeCurveType> curveTypes = new LinkedHashMap<>();

        FakeSequence(final TreeMap<Integer, Double> values) {
            this.values = values;
        }

        public List<Integer> getKeyframes() {
            return new ArrayList<>(values.keySet());
        }

        public boolean hasKey(final int frame) {
            return values.containsKey(frame);
        }

        public Object getCurveType(final int frame) {
            return curveTypes.getOrDefault(frame, FakeCurveType.LINEAR);
        }

        public Object getPoint(final int frame) {
            return null;
        }

        public void setCurveType(final int frame, final Object curveType) {
            if (curveType instanceof FakeCurveType ct) {
                curveTypes.put(frame, ct);
            }
        }
    }

    public static final class FakeCArrayList extends ArrayList<Object> {
        public FakeCArrayList(final Collection<?> items) {
            super(items);
        }
    }
}

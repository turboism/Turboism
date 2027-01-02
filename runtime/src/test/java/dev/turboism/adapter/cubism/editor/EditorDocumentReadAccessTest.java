package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorDocumentTestFixtures.*;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.Id;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.RuntimeAuthoringTransactionProvider;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationSceneOperationSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAutoYureReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPhysicsReadSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Read-only Editor document projections: auto-Yure evaluations, physics
 * settings documents, and animation file-content documents.
 */
public class EditorDocumentReadAccessTest {

    public static VerifiedMemberResolver writeResolverForTests(final String version) {
        return writeResolver(version);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void readsPhysicsSettingsDocumentProjection(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();

        final PhysicsSettings settings = model.physicsSettings();
        assertEquals(0.0F, settings.gravityX());
        assertEquals(-1.0F, settings.gravityY());
        assertEquals(0.5F, settings.windX());
        assertEquals(0.0F, settings.windY());
        assertEquals(Integer.valueOf(60), settings.settingFps());
        final dev.turboism.sdk.cubism.model.PhysicsSettingsSource source =
                settings.sources().get(0);
        assertEquals("PhysicsA", source.id());
        assertEquals("Physics A", source.name());
        assertEquals(90.0F, source.totalAngle());
        assertEquals(2, source.inputCount());
        assertEquals(1, source.outputCount());
        assertEquals(8, source.vertexCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void readsAutoYureEvaluationsPerWarpDeformerAndParameter(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();

        final AutoYure autoYure = model.autoYure();
        assertEquals(1, autoYure.bindings().size());
        final var binding = autoYure.bindings().get(0);
        assertEquals(new DeformerId("WarpFace"), binding.deformerId());
        assertEquals(new ParameterId("ParamAngleX"), binding.parameterId());
        assertEquals(10.0F, binding.config().left().scalePercentX());
        assertEquals(20.0F, binding.config().left().scalePercentY());
        assertEquals(1.5F, binding.config().left().expandScale());
        assertEquals(2.0, binding.config().right().decayLevel());
        assertEquals(30.0F, binding.config().right().scalePercentX());
        assertTrue(binding.config().syncLeftRight());
        assertEquals(
                dev.turboism.sdk.cubism.model.YureRootDirection.TOP,
                binding.config().rootDirection());
        assertTrue(binding.config().isFlip());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void readsAnimationFileContentDocuments(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();

        final List<AnimationDocument> documents = model.animationDocuments();
        assertEquals(1, documents.size());
        final AnimationDocument animation = documents.get(0);
        assertEquals("Animation A", animation.animationName());
        assertEquals(2, animation.sceneCount());
        assertEquals(List.of("Scene 1", "Scene 2"), animation.sceneNames());
        assertEquals("Scene 2", animation.currentSceneName().orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void readsAnimationSceneTimelines(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver(version), "session-a").active();

        final AnimationDocument animation = model.animationDocuments().get(0);
        final List<AnimationScene> scenes = animation.scenes();
        assertEquals(2, scenes.size());

        final AnimationScene scene = scenes.get(0);
        assertEquals("Scene 1", scene.name());
        assertEquals("scene-guid-1", scene.guid());
        assertEquals("intro", scene.tag().orElseThrow());
        assertEquals(Map.of(0, "start", 60, "peak"), scene.markers());
        assertEquals(0, scene.startFrame());
        assertEquals(120, scene.durationFrames());
        assertEquals(30.0, scene.framesPerSecond());
        assertEquals(1920, scene.width());
        assertEquals(1080, scene.height());
        assertTrue(scene.loopMotion());
        assertEquals(10, scene.workspaceStartFrame());
        assertEquals(100, scene.workspaceEndFrame());

        assertEquals(4, scene.tracks().size());
        final var modelTrack = scene.tracks().get(0);
        assertEquals(AnimationTrackKind.LIVE2D_MODEL, modelTrack.kind());
        assertEquals("track-model", modelTrack.guid());
        assertEquals("Model A", modelTrack.name());
        assertEquals(0, modelTrack.startFrame());
        assertEquals(120, modelTrack.durationFrames());
        assertEquals(List.of(0, 60, 120), modelTrack.keyframeFrames());
        assertTrue(modelTrack.visible());
        assertTrue(modelTrack.editable());
        assertEquals("model-a-reloaded", modelTrack.linkedModelGuid().orElseThrow());
        assertTrue(modelTrack.linkedSceneGuid().isEmpty());
        assertTrue(modelTrack.children().isEmpty());

        assertEquals(2, modelTrack.attributes().size());
        final var parameter = modelTrack.attributes().get(0);
        assertEquals("live2dParam_ParamAngleX", parameter.id());
        assertEquals("Angle X", parameter.name());
        assertEquals("attr-guid-1", parameter.guid());
        assertEquals("effect-param", parameter.effectId());
        assertEquals(new ParameterId("ParamAngleX"), parameter.parameterId().orElseThrow());
        assertEquals(AnimationAttributeKind.FLOAT, parameter.kind());
        assertTrue(parameter.active());
        assertTrue(parameter.editable());
        assertEquals(3, parameter.keyframes().size());
        final var first = parameter.keyframes().get(0);
        assertEquals(0, first.frame());
        assertEquals(0.0, first.value().orElseThrow());
        assertTrue(first.pointValue().isEmpty());
        assertEquals(AnimationCurveType.LINEAR, first.curveType().orElseThrow());
        assertTrue(first.inHandle().isEmpty());
        assertTrue(first.outHandle().isEmpty());
        final var middle = parameter.keyframes().get(1);
        assertEquals(30, middle.frame());
        assertEquals(0.5, middle.value().orElseThrow());
        assertEquals(AnimationCurveType.BEZIER, middle.curveType().orElseThrow());
        assertEquals(24.5F, middle.inHandle().orElseThrow().frame());
        assertEquals(0.4, middle.inHandle().orElseThrow().value());
        assertEquals(36.0F, middle.outHandle().orElseThrow().frame());
        assertEquals(0.6, middle.outHandle().orElseThrow().value());
        assertTrue(middle.outHandle().orElseThrow().corner());

        final var frameStep = modelTrack.attributes().get(1);
        assertEquals(AnimationAttributeKind.INTEGER, frameStep.kind());
        assertTrue(frameStep.parameterId().isEmpty());
        assertEquals(2, frameStep.keyframes().size());
        assertEquals(2.0, frameStep.keyframes().get(1).value().orElseThrow());
        assertTrue(frameStep.keyframes().get(1).curveType().isEmpty());

        final var group = scene.tracks().get(1);
        assertEquals(AnimationTrackKind.GROUP, group.kind());
        assertEquals(1, group.children().size());
        assertEquals(AnimationTrackKind.IMAGE, group.children().get(0).kind());
        final var point = group.children().get(0).attributes().get(0);
        assertEquals(AnimationAttributeKind.POINT, point.kind());
        assertEquals(120, point.keyframes().get(1).frame());
        assertEquals(10.0F, point.keyframes().get(1).pointValue().orElseThrow().x());
        assertEquals(5.0F, point.keyframes().get(1).pointValue().orElseThrow().y());
        assertTrue(point.keyframes().get(1).value().isEmpty());

        final var sceneTrack = scene.tracks().get(2);
        assertEquals(AnimationTrackKind.SCENE, sceneTrack.kind());
        assertEquals("scene-guid-2", sceneTrack.linkedSceneGuid().orElseThrow());
        assertTrue(sceneTrack.linkedModelGuid().isEmpty());
        assertTrue(sceneTrack.attributes().isEmpty());
        assertEquals(AnimationTrackKind.SOUND, scene.tracks().get(3).kind());

        final AnimationScene second = scenes.get(1);
        assertEquals("scene-guid-2", second.guid());
        assertTrue(second.tag().isEmpty());
        assertTrue(second.markers().isEmpty());
        assertEquals(24.0, second.framesPerSecond());
        assertTrue(!second.loopMotion());
        assertEquals(0, second.workspaceStartFrame());
        assertEquals(60, second.workspaceEndFrame());
        assertEquals(1, second.tracks().size());
        assertEquals(AnimationTrackKind.TEXT, second.tracks().get(0).kind());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void animationScenesFailClosedWithoutTimelineCapability(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(shallowAnimationResolver(version), "session-a").active();

        final AnimationDocument animation = model.animationDocuments().get(0);
        assertEquals("Animation A", animation.animationName());
        assertThrows(UnsupportedOperationException.class, animation::scenes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void animationScenesFailClosedWhenTimelineAliasesAreMissing(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final List<StaticSelector> reduced = selectors().stream()
                .filter(selector -> !"cubism.editor-model.track-source.name".equals(selector.alias()))
                .toList();
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorAnimationReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
        final var model = new EditorBackedCubismModelAccess(
                        TestVerifiedResolvers.create(
                                version,
                                EditorAnimationReadSelectorContract.ADAPTER_SLICE_ID,
                                capabilities,
                                reduced,
                                Host.class.getClassLoader()),
                        "session-a")
                .active();

        final AnimationDocument animation = model.animationDocuments().get(0);
        assertThrows(UnsupportedOperationException.class, animation::scenes);
    }

    /**
     * Fail-closed inside an ambient transaction: timeline writes run through the
     * scene-document {@code edit-mode-base} bracket, a different edit domain that cannot be
     * admitted into the modeling root edit, so the write rejects before any native edit begins.
     */
    @Test
    void timelineWriteInsideTransactionRejectsWithoutDetachedUndo() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a");
        final var model = access.active();
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");
        final AnimationAttribute parameter = scene1Parameter(model);
        final SceneDocument sceneDocument = sceneDocument(fixture, 0);
        final int beganBefore = sceneDocument.editMode.began;

        final var result = service.execute(AuthoringTransactionOptions.of("Rejected timeline write"), () -> {
            final EditorAmbientTransactionRejection rejection = assertThrows(
                    EditorAmbientTransactionRejection.class,
                    () -> parameter.setKeyframe(45, 0.75),
                    "edit-mode-base envelopes must stay fail-closed inside a transaction");
            assertTrue(rejection.getMessage().contains("detached Undo group"));
            return null;
        });

        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
        assertEquals(beganBefore, sceneDocument.editMode.began, "no scene edit-mode bracket may begin");
        assertTrue(fixture.document.undoManager().entries().isEmpty(), "no detached Undo entry may be committed");
    }

    @Test
    void writesScalarKeyframeThroughNativeUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);

        parameter.setKeyframe(45, 0.75);
        parameter.setKeyframe(30, 0.9);

        final SceneDocument sceneDocument = sceneDocument(fixture, 0);
        assertEquals(2, sceneDocument.editMode.began);
        assertEquals(2, sceneDocument.editMode.ended);
        assertFalse(sceneDocument.editMode.lastCancelled);
        assertTrue(sceneDocument.modified);
        assertEquals(2, sceneDocument.completePack.projectUpdates);
        assertEquals(2, sceneDocument.completePack.repaints);

        final AnimationAttribute reloaded = scene1Parameter(model);
        assertEquals(List.of(0, 30, 45, 60), frames(reloaded));
        assertEquals(0.75, reloaded.keyframes().get(2).value().orElseThrow());
        final var overwritten = reloaded.keyframes().get(1);
        assertEquals(0.9, overwritten.value().orElseThrow());
        assertEquals(AnimationCurveType.BEZIER, overwritten.curveType().orElseThrow());
        assertEquals(
                AnimationCurveType.LINEAR,
                reloaded.keyframes().get(2).curveType().orElseThrow());
    }

    @Test
    void writesScalarKeyframeWithExplicitCurveType() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();

        scene1Parameter(model).setKeyframe(15, 0.25, AnimationCurveType.STEP);

        final var written = scene1Parameter(model).keyframes().get(1);
        assertEquals(15, written.frame());
        assertEquals(0.25, written.value().orElseThrow());
        assertEquals(AnimationCurveType.STEP, written.curveType().orElseThrow());
    }

    @Test
    void writesPointKeyframe() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute point = model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(1)
                .children()
                .get(0)
                .attributes()
                .get(0);

        point.setKeyframe(60, 3.5F, -2.0F);

        final var reloaded = model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(1)
                .children()
                .get(0)
                .attributes()
                .get(0);
        assertEquals(List.of(0, 60, 120), frames(reloaded));
        assertEquals(
                3.5F, reloaded.keyframes().get(1).pointValue().orElseThrow().x());
        assertEquals(
                -2.0F, reloaded.keyframes().get(1).pointValue().orElseThrow().y());
    }

    @Test
    void removesKeyframeAndIgnoresMissingFrames() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);

        parameter.removeKeyframe(30);
        parameter.removeKeyframe(999);

        assertEquals(List.of(0, 60), frames(scene1Parameter(model)));
        final SceneDocument sceneDocument = sceneDocument(fixture, 0);
        assertEquals(1, sceneDocument.editMode.began);
        assertFalse(sceneDocument.editMode.lastCancelled);
    }

    @Test
    void offsetsKeyframesPreservingCurvesAndHandles() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();

        final int moved = scene1Parameter(model).offsetKeyframes(10);

        assertEquals(3, moved);
        final AnimationAttribute reloaded = scene1Parameter(model);
        assertEquals(List.of(10, 40, 70), frames(reloaded));
        final var bezierKey = reloaded.keyframes().get(1);
        assertEquals(0.5, bezierKey.value().orElseThrow());
        assertEquals(AnimationCurveType.BEZIER, bezierKey.curveType().orElseThrow());
        assertEquals(34.5F, bezierKey.inHandle().orElseThrow().frame());
        assertEquals(0.4, bezierKey.inHandle().orElseThrow().value());
        assertEquals(46.0F, bezierKey.outHandle().orElseThrow().frame());
        assertTrue(bezierKey.outHandle().orElseThrow().corner());
        assertEquals(
                AnimationCurveType.LINEAR,
                reloaded.keyframes().get(0).curveType().orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({"2.0, 0, 0, 60, 120, 49.0, 72.0, true", "0.5, 20, 10, 25, 40, 22.25, 28.0, false"})
    void scalesKeyframeTimesAroundGivenOrigin(
            final double factor,
            final int origin,
            final int f0,
            final int f1,
            final int f2,
            final float inHandle,
            final float outHandle,
            final boolean checkLinear) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();

        final int scaled = scene1Parameter(model).scaleKeyframeTimes(factor, origin);

        assertEquals(3, scaled);
        final AnimationAttribute reloaded = scene1Parameter(model);
        assertEquals(List.of(f0, f1, f2), frames(reloaded));
        final var bezierKey = reloaded.keyframes().get(1);
        assertEquals(0.5, bezierKey.value().orElseThrow());
        assertEquals(AnimationCurveType.BEZIER, bezierKey.curveType().orElseThrow());
        assertEquals(inHandle, bezierKey.inHandle().orElseThrow().frame());
        assertEquals(0.4, bezierKey.inHandle().orElseThrow().value());
        assertEquals(outHandle, bezierKey.outHandle().orElseThrow().frame());
        assertEquals(0.6, bezierKey.outHandle().orElseThrow().value());
        assertTrue(bezierKey.outHandle().orElseThrow().corner());
        if (checkLinear) {
            assertEquals(
                    AnimationCurveType.LINEAR,
                    reloaded.keyframes().get(0).curveType().orElseThrow());
        }
    }

    @Test
    void scaleKeyframeTimesPreservesHandlePrecisionAtLargeOrigins() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();

        // Identity scaling is a no-op even at origins that are not exactly
        // representable as float; the affine math must not round origin or
        // handle offsets through float before scaling.
        for (final int origin : List.of(16777217, -16777217)) {
            final int scaled = scene1Parameter(model).scaleKeyframeTimes(1.0, origin);

            assertEquals(3, scaled);
            final AnimationAttribute reloaded = scene1Parameter(model);
            assertEquals(List.of(0, 30, 60), frames(reloaded));
            final var bezierKey = reloaded.keyframes().get(1);
            assertEquals(24.5F, bezierKey.inHandle().orElseThrow().frame());
            assertEquals(36.0F, bezierKey.outHandle().orElseThrow().frame());
            assertEquals(0.4, bezierKey.inHandle().orElseThrow().value());
            assertEquals(0.6, bezierKey.outHandle().orElseThrow().value());
            assertTrue(bezierKey.outHandle().orElseThrow().corner());
        }
    }

    @Test
    void scaleKeyframeTimesRollsBackKeysAndHandlesWhenMutationFails() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final Attr host = hostAttribute(fixture, 0);
        host.failWrites = true;

        // The transform removes every source key before re-inserting; the
        // failing insert must roll keys and stored bezier handles back through
        // the cancelled edit.
        assertThrows(
                dev.turboism.mapping.verification.resolver.VerifiedAccessException.class,
                () -> parameter.scaleKeyframeTimes(2.0, 0));

        final SceneDocument sceneDocument = sceneDocument(fixture, 0);
        assertTrue(sceneDocument.editMode.lastCancelled);
        assertFalse(sceneDocument.modified);
        assertEquals(Map.of(0, 0.0, 30, 0.5, 60, 1.0), host.values);
        final var restoredPoint = ((AttrF) host).valueData().point(30);
        assertEquals(24.5F, restoredPoint.prev().posF());
        assertEquals(0.4, restoredPoint.prev().doubleValue());
        assertEquals(36.0F, restoredPoint.next().posF());
        assertEquals(0.6, restoredPoint.next().doubleValue());
        assertTrue(restoredPoint.next().corner());
        assertEquals(
                AnimationCurveType.BEZIER,
                scene1Parameter(model).keyframes().get(1).curveType().orElseThrow());
    }

    @Test
    void quantizesKeyframesCollapsingCollisionsInInsertionOrder() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();

        final int processed = scene1Parameter(model).quantizeKeyframes(45);

        assertEquals(3, processed);
        final AnimationAttribute reloaded = scene1Parameter(model);
        assertEquals(List.of(0, 45), frames(reloaded));
        assertEquals(1.0, reloaded.keyframes().get(1).value().orElseThrow());
    }

    @Test
    void copiesKeyframesAcrossAttributesReplacingTargets() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute source = model.animationDocuments()
                .get(0)
                .scenes()
                .get(1)
                .tracks()
                .get(0)
                .attributes()
                .get(0);
        assertEquals(AnimationAttributeKind.FLOAT, source.kind());

        final int copied = scene1Parameter(model).copyKeyframesFrom(source, true);

        assertEquals(2, copied);
        final AnimationAttribute reloaded = scene1Parameter(model);
        assertEquals(List.of(10, 50), frames(reloaded));
        assertEquals(1.0, reloaded.keyframes().get(0).value().orElseThrow());
        assertEquals(2.0, reloaded.keyframes().get(1).value().orElseThrow());
        assertEquals(
                AnimationCurveType.SMOOTH,
                reloaded.keyframes().get(0).curveType().orElseThrow());
    }

    @Test
    void copyKeyframesRejectsMismatchedKinds() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute point = model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(1)
                .children()
                .get(0)
                .attributes()
                .get(0);

        assertThrows(
                IllegalArgumentException.class, () -> scene1Parameter(model).copyKeyframesFrom(point, false));
    }

    @Test
    void renamesSceneThroughNativeUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);

        scene.rename("Renamed Scene");

        final SceneSource source = sceneDocument(fixture, 0).sceneSource();
        assertEquals("Renamed Scene", source.sceneName());
        final SceneDocument sceneDocument = sceneDocument(fixture, 0);
        assertEquals(1, sceneDocument.editMode.began);
        assertFalse(sceneDocument.editMode.lastCancelled);
        assertTrue(sceneDocument.modified);
        assertThrows(IllegalArgumentException.class, () -> scene.rename("  "));
    }

    @Test
    void rollsBackSceneEditWhenMutationFails() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final Attr host = hostAttribute(fixture, 0);
        host.failWrites = true;

        // The offset removes every source key before re-inserting; the failing
        // insert must roll the removal back through the cancelled edit.
        assertThrows(
                dev.turboism.mapping.verification.resolver.VerifiedAccessException.class,
                () -> parameter.offsetKeyframes(10));

        final SceneDocument sceneDocument = sceneDocument(fixture, 0);
        assertTrue(sceneDocument.editMode.lastCancelled);
        assertFalse(sceneDocument.modified);
        assertEquals(Map.of(0, 0.0, 30, 0.5, 60, 1.0), host.values);
    }

    @Test
    void timelineWritesFailClosedWithoutWriteCapability() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(resolver("5.3.02"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final AnimationAttribute parameter = scene.tracks().get(0).attributes().get(0);

        assertThrows(UnsupportedOperationException.class, () -> parameter.setKeyframe(15, 1.0));
        assertThrows(UnsupportedOperationException.class, () -> parameter.removeKeyframe(30));
        assertThrows(UnsupportedOperationException.class, () -> parameter.offsetKeyframes(5));
        assertThrows(UnsupportedOperationException.class, () -> scene.rename("Nope"));
    }

    @Test
    void timelineWritesFailClosedWhenWriteAliasIsMissing() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final List<StaticSelector> reduced = selectors().stream()
                .filter(selector -> !"cubism.editor-model.attr.set-value-auto".equals(selector.alias()))
                .toList();
        final var model = new EditorBackedCubismModelAccess(
                        TestVerifiedResolvers.create(
                                "5.3.02",
                                EditorAnimationReadSelectorContract.ADAPTER_SLICE_ID,
                                java.util.Set.of(
                                        EditorAnimationReadSelectorContract.CAPABILITY_ID,
                                        EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID,
                                        EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID),
                                reduced,
                                Host.class.getClassLoader()),
                        "session-a")
                .active();
        final AnimationAttribute parameter = model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .get(0);

        assertThrows(UnsupportedOperationException.class, () -> parameter.setKeyframe(15, 1.0));
    }

    @Test
    void playheadReadsAndSeekRepaintsWithoutUndo() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);
        final SceneInstance instance = document.sceneSource().sceneInstances().get(0);

        assertEquals(0, scene.playheadFrame());
        scene.seekTo(42);

        assertEquals(42, instance.currentTime().frame());
        assertEquals(42, scene.playheadFrame());
        assertEquals(1, document.completePack().repaints);
        assertEquals(0, document.currentEditMode().began);
    }

    @Test
    void sceneActivationSwitchesCurrentSceneWithoutUndo() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final List<AnimationScene> scenes = model.animationDocuments().get(0).scenes();
        final AnimationFileContent fileContent =
                Host.instance().currentProject().animation();
        final SceneDocument target = sceneDocument(fixture, 1);

        assertTrue(scenes.get(0).current());
        assertFalse(scenes.get(1).current());

        scenes.get(1).activate();

        assertSame(target, fileContent.currentSceneDoc());
        assertSame(target.sceneSource(), fileContent.animation().currentScene());
        assertFalse(scenes.get(0).current());
        assertTrue(scenes.get(1).current());
        assertEquals(0, target.currentEditMode().began);
        assertEquals(1, target.completePack().repaints);
    }

    @Test
    void defaultCurveTypeReadsAndWritesThroughUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);

        assertEquals(AnimationCurveType.LINEAR, scene.defaultCurveType());
        scene.setDefaultCurveType(AnimationCurveType.STEP);
        assertEquals(AnimationCurveType.STEP, scene.defaultCurveType());
        assertEquals(1, document.currentEditMode().began);
        assertEquals(1, document.currentEditMode().ended);
    }

    @Test
    void applyCurveTypeRetimesOnlyKeyframesInRange() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AttrF attribute = (AttrF) hostAttribute(fixture, 0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        assertEquals(2, parameter.applyCurveType(AnimationCurveType.SMOOTH, 0, 30));

        assertEquals(CurveType.SMOOTH, attribute.valueData().curveType(0));
        assertEquals(CurveType.SMOOTH, attribute.valueData().curveType(30));
        assertEquals(CurveType.STEP, attribute.valueData().curveType(60));
        assertEquals(1, editMode.began);

        assertEquals(0, parameter.applyCurveType(AnimationCurveType.SMOOTH, 500, 900));
        assertEquals(1, editMode.began);
    }

    @Test
    void timelineWritesComposeWithoutSetValueCurveFastPathOnLegacyHostsWhileEvalStaysClosed() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var legacyCapabilities = new java.util.HashSet<String>();
        legacyCapabilities.add(EditorPhysicsReadSelectorContract.CAPABILITY_ID);
        legacyCapabilities.add(EditorPhysicsReadSelectorContract.WRITE_CAPABILITY_ID);
        legacyCapabilities.add(EditorAutoYureReadSelectorContract.CAPABILITY_ID);
        legacyCapabilities.add(EditorAnimationReadSelectorContract.CAPABILITY_ID);
        legacyCapabilities.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
        legacyCapabilities.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
        legacyCapabilities.add(EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID);
        legacyCapabilities.add(EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID);
        legacyCapabilities.add(EditorAnimationSceneOperationSelectorContract.EVAL_CAPABILITY_ID);
        legacyCapabilities.add("cubism.editor-history.read");
        final var legacySelectors = selectors().stream()
                .filter(s ->
                        !EditorAnimationTimelineEditSelectorContract.SET_VALUE_CURVE_FAST_PATH_ALIAS.equals(s.alias()))
                .toList();
        final var resolver = TestVerifiedResolvers.create(
                "5.1.03",
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                legacyCapabilities,
                legacySelectors,
                Host.class.getClassLoader());
        final var model = new EditorBackedCubismModelAccess(resolver, "session-legacy").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AttrF attribute = (AttrF) hostAttribute(fixture, 0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        parameter.setKeyframe(15, 0.25, AnimationCurveType.STEP);

        assertEquals(0.25, ((Number) attribute.values.get(15)).doubleValue(), 1e-6);
        assertEquals(CurveType.STEP, attribute.valueData().curveType(15));
        assertEquals(1, editMode.began);
        assertEquals(1, editMode.ended);
        assertFalse(editMode.lastCancelled);

        assertEquals(3, parameter.applyCurveType(AnimationCurveType.SMOOTH, 0, 30));
        assertEquals(CurveType.SMOOTH, attribute.valueData().curveType(0));
        assertEquals(CurveType.SMOOTH, attribute.valueData().curveType(15));
        assertEquals(CurveType.SMOOTH, attribute.valueData().curveType(30));
        assertEquals(2, editMode.began);
        assertEquals(2, editMode.ended);

        // Universal two-step eval chain (getModelInstance() -> getParameterSet()) works on 5.1.03 too
        parameter.recordKeyframe(45, AnimationCurveType.LINEAR);
        assertEquals(7.5, ((Number) attribute.values.get(45)).doubleValue(), 1e-6);
        assertEquals(3, parameter.bakeEvaluated(0, 10, 5, AnimationCurveType.LINEAR));
        assertEquals(2.5, ((Number) attribute.values.get(5)).doubleValue(), 1e-6);
    }

    @Test
    void readsAndWritesEffectsNativeFadesAndAnimationTemplatesWithUndo() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-effects").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final dev.turboism.sdk.cubism.model.AnimationTrack track =
                scene.tracks().get(0);
        final AnimationAttribute parameter = track.attributes().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        // 1) Timeline EyeBlink & LipSync read and write inside single native undo steps
        final var initialEyeBlink = track.eyeBlinkEffect().orElseThrow();
        assertTrue(initialEyeBlink.active());
        assertEquals("EyeBlink", initialEyeBlink.name());
        assertEquals(List.of(new ParameterId("ParamEyeLOpen")), initialEyeBlink.targetParameterIds());
        assertFalse(initialEyeBlink.invert());
        assertFalse(initialEyeBlink.relative());

        track.setEyeBlinkEffect(new dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect(
                false,
                "CustomBlink",
                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                true,
                true));
        final var updatedEyeBlink = track.eyeBlinkEffect().orElseThrow();
        assertFalse(updatedEyeBlink.active());
        assertEquals("CustomBlink", updatedEyeBlink.name());
        assertEquals(
                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                updatedEyeBlink.targetParameterIds());
        assertTrue(updatedEyeBlink.invert());
        assertTrue(updatedEyeBlink.relative());
        assertEquals(1, editMode.began);
        assertEquals(1, editMode.ended);

        final var initialLipSync = track.lipSyncEffect().orElseThrow();
        assertTrue(initialLipSync.active());
        assertEquals("LipSync", initialLipSync.name());
        assertTrue(initialLipSync.syncTrackGuid().isEmpty());
        assertTrue(initialLipSync.relative());

        final String syncUuid = "11111111-2222-3333-4444-555555555555";
        track.setLipSyncEffect(new dev.turboism.sdk.cubism.model.AnimationLipSyncEffect(
                false,
                "VoiceSync",
                List.of(new ParameterId("ParamMouthOpenY")),
                java.util.Optional.of(syncUuid),
                true,
                false));
        final var updatedLipSync = track.lipSyncEffect().orElseThrow();
        assertFalse(updatedLipSync.active());
        assertEquals("VoiceSync", updatedLipSync.name());
        assertEquals(java.util.Optional.of(syncUuid), updatedLipSync.syncTrackGuid());
        assertTrue(updatedLipSync.invert());
        assertFalse(updatedLipSync.relative());
        assertEquals(2, editMode.began);
        assertEquals(2, editMode.ended);

        // 2) Native attribute fades read/write/clear
        assertTrue(parameter.fadeInMillis().isEmpty());
        assertTrue(parameter.fadeOutMillis().isEmpty());
        parameter.setFadeMillis(java.util.OptionalInt.of(250), java.util.OptionalInt.of(750));
        assertEquals(java.util.OptionalInt.of(250), parameter.fadeInMillis());
        assertEquals(java.util.OptionalInt.of(750), parameter.fadeOutMillis());
        assertEquals(3, editMode.began);
        assertEquals(3, editMode.ended);

        parameter.setFadeMillis(java.util.OptionalInt.empty(), java.util.OptionalInt.empty());
        assertTrue(parameter.fadeInMillis().isEmpty());
        assertTrue(parameter.fadeOutMillis().isEmpty());
        assertEquals(4, editMode.began);
        assertEquals(4, editMode.ended);

        // 3) Animation template capture & apply inside single undo step
        final var template = scene.captureTemplate(track.guid(), 0, 30);
        assertEquals(0, template.startFrame());
        assertEquals(30, template.endFrame());
        assertFalse(template.rows().isEmpty());
        final var applyResult = scene.applyTemplate(template, track.guid(), 90, false);
        assertTrue(applyResult.matchedAttributes() >= 1);
        assertTrue(applyResult.writtenKeyframes() >= 1);
        final AttrF hostAttr = (AttrF) hostAttribute(fixture, 0);
        assertEquals(0.0, ((Number) hostAttr.values.get(90)).doubleValue(), 1e-6);
        assertEquals(0.5, ((Number) hostAttr.values.get(120)).doubleValue(), 1e-6);
        assertEquals(5, editMode.began);
        assertEquals(5, editMode.ended);
    }

    @Test
    void moc3TrackSupportsEyeBlinkAndLipSyncWithSingleUndoWhileRejectingFormEditAndFormAnimation() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-moc3-effects").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        final var moc3Track = scene.addTrack(AnimationTrackKind.MOC3, "ExportedMoc3");
        assertEquals(AnimationTrackKind.MOC3, moc3Track.kind());
        final int undoAfterCreate = editMode.began;

        // Read & write EyeBlink on MOC3 track in a single undo step
        final var initialEyeBlink = moc3Track.eyeBlinkEffect().orElseThrow();
        assertTrue(initialEyeBlink.active());
        assertEquals("EyeBlink", initialEyeBlink.name());
        assertEquals(List.of(new ParameterId("ParamEyeLOpen")), initialEyeBlink.targetParameterIds());

        moc3Track.setEyeBlinkEffect(new dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect(
                false,
                "Moc3Blink",
                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                true,
                true));
        final var updatedEyeBlink = moc3Track.eyeBlinkEffect().orElseThrow();
        assertFalse(updatedEyeBlink.active());
        assertEquals("Moc3Blink", updatedEyeBlink.name());
        assertEquals(
                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                updatedEyeBlink.targetParameterIds());
        assertTrue(updatedEyeBlink.invert());
        assertTrue(updatedEyeBlink.relative());
        assertEquals(undoAfterCreate + 1, editMode.began);
        assertEquals(undoAfterCreate + 1, editMode.ended);

        // Read & write LipSync on MOC3 track in a single undo step
        final var initialLipSync = moc3Track.lipSyncEffect().orElseThrow();
        assertTrue(initialLipSync.active());
        assertEquals("LipSync", initialLipSync.name());
        assertTrue(initialLipSync.relative());

        final String syncUuid = "22222222-3333-4444-5555-666666666666";
        moc3Track.setLipSyncEffect(new dev.turboism.sdk.cubism.model.AnimationLipSyncEffect(
                false,
                "Moc3Voice",
                List.of(new ParameterId("ParamMouthOpenY")),
                java.util.Optional.of(syncUuid),
                true,
                false));
        final var updatedLipSync = moc3Track.lipSyncEffect().orElseThrow();
        assertFalse(updatedLipSync.active());
        assertEquals("Moc3Voice", updatedLipSync.name());
        assertEquals(java.util.Optional.of(syncUuid), updatedLipSync.syncTrackGuid());
        assertTrue(updatedLipSync.invert());
        assertFalse(updatedLipSync.relative());
        assertEquals(undoAfterCreate + 2, editMode.began);
        assertEquals(undoAfterCreate + 2, editMode.ended);

        // Source-model-only FormEdit and FormAnimation remain restricted to LIVE2D_MODEL
        assertTrue(moc3Track.formEditEffect().isEmpty());
        assertTrue(moc3Track.formAnimation().isEmpty());
        assertThrows(
                IllegalStateException.class,
                () -> moc3Track.setFormEditEffect(
                        new dev.turboism.sdk.cubism.model.AnimationFormEditEffect(true, false, false)));
    }

    @Test
    void lipSyncVolumeTypeAndAudioKeyframeBakingWorksOnLive2dModelAndMoc3TracksWithSoundAndSceneTracks() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-lipsync-bake").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        final var live2dTrack = scene.tracks().get(0);
        final var moc3Track = scene.addTrack(AnimationTrackKind.MOC3, "ExportedMoc3");
        final SceneSource hostSceneSource = sceneDocument(fixture, 0).sceneSource();

        // Add a standard SoundTrack and a nested SceneTrack to the scene root track
        final String soundUuid = "33333333-4444-5555-6666-777777777777";
        final SoundTrack hostSoundTrack = new SoundTrack(soundUuid, "VoiceClip", new int[0]);
        hostSoundTrack.start = 0;
        hostSoundTrack.duration = 10;
        hostSoundTrack.soundStartFrame = 0;
        hostSoundTrack.movieSoundLevel = new MovieSoundLevel(t -> 0.8);
        // -6.0206 dB ~= 0.5x amplitude
        for (int f = 0; f <= 10; f++) {
            hostSoundTrack.soundEffect().attrVolume.values.put(f, -6.020599913279624);
        }
        hostSceneSource.rootTrack().childTracks().add(hostSoundTrack);

        final String nestedSceneUuid = "44444444-5555-6666-7777-888888888888";
        final SceneTrack hostSceneTrack = new SceneTrack(nestedSceneUuid, "NestedVoiceScene", "scene-nested");
        hostSceneTrack.start = 0;
        hostSceneTrack.duration = 6;
        hostSceneTrack.soundStartFrame = 0;
        hostSceneTrack.mute = true;
        hostSceneTrack.movieSoundLevel = new MovieSoundLevel(t -> 0.6);
        hostSceneSource.rootTrack().childTracks().add(hostSceneTrack);

        // 1) VolumeType read/write on LIVE2D_MODEL track (default TRACK_OUTPUT -> SOUND_SOURCE -> TRACK_OUTPUT)
        assertEquals(
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                live2dTrack.lipSyncEffect().orElseThrow().volumeType());
        live2dTrack.setLipSyncEffect(new dev.turboism.sdk.cubism.model.AnimationLipSyncEffect(
                true,
                "VoiceSync",
                List.of(new ParameterId("ParamMouthOpenY")),
                java.util.Optional.of(soundUuid),
                false,
                true,
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE));
        assertEquals(
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE,
                live2dTrack.lipSyncEffect().orElseThrow().volumeType());

        // 2) Bake onto LIVE2D_MODEL track from standard SoundTrack with TRACK_OUTPUT (-6 dB => 0.8 * 0.5 = 0.4)
        //    Default fitCurve = true fits constant [0..10] down to 2 Bezier endpoints (0 and 10).
        final LipSyncEffect live2dHostLipSync = ((MotionExportableTrack)
                        hostSceneSource.rootTrack().childTracks().get(0))
                .lipSync();
        // Pre-populate stale keyframe at frame 3 inside [0, 10] to verify clearing
        live2dHostLipSync.soundLevelAttr.valueData.setDoubleValueAuto(3, 0.99);
        final int undoBeforeLive2dBake = editMode.began;
        final int bakedLive2dCount = live2dTrack.bakeLipSyncKeyframes(
                soundUuid,
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                java.util.OptionalInt.of(0),
                java.util.OptionalInt.of(10),
                2);
        assertEquals(2, bakedLive2dCount); // fitted constant curve -> Bezier endpoints 0 and 10
        assertEquals(1, live2dHostLipSync.soundLevelAttr.valueData.optimizeCurveCount);
        assertEquals(CurveType.BEZIER, live2dHostLipSync.soundLevelAttr.valueData.curveType(0));
        assertEquals(undoBeforeLive2dBake + 1, editMode.began);
        assertEquals(undoBeforeLive2dBake + 1, editMode.ended);
        assertFalse(live2dHostLipSync.soundLevelAttr.valueData.doubleValues.containsKey(3));
        assertEquals(0.4, live2dHostLipSync.soundLevelAttr.valueData.getDoubleValue(0), 1e-4);
        assertEquals(0.4, live2dHostLipSync.soundLevelAttr.valueData.getDoubleValue(10), 1e-4);
        assertEquals(
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                live2dTrack.lipSyncEffect().orElseThrow().volumeType());
        assertEquals(
                java.util.Optional.of(soundUuid),
                live2dTrack.lipSyncEffect().orElseThrow().syncTrackGuid());

        // 2b) Raw mode (fitCurve = false) preserves all 6 raw sampled frames without invoking optimizeCurve.
        final int rawBakedCount = live2dTrack.bakeLipSyncKeyframes(
                soundUuid,
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                java.util.OptionalInt.of(0),
                java.util.OptionalInt.of(10),
                2,
                false);
        assertEquals(6, rawBakedCount); // raw frames 0, 2, 4, 6, 8, 10
        assertEquals(1, live2dHostLipSync.soundLevelAttr.valueData.optimizeCurveCount);
        for (int f = 0; f <= 10; f += 2) {
            assertEquals(0.4, live2dHostLipSync.soundLevelAttr.valueData.getDoubleValue(f), 1e-4);
        }

        // 2c) Partial-range fitted bake [2, 10] preserves out-of-range keyframes (0 and 20) AND exterior boundary
        // Bezier handles.
        live2dHostLipSync.soundLevelAttr.valueData.clear();
        live2dHostLipSync.soundLevelAttr.valueData.setDoubleValueAuto(0, 0.15);
        live2dHostLipSync.soundLevelAttr.valueData.setDoubleValueAuto(2, 0.2);
        live2dHostLipSync.soundLevelAttr.valueData.setDoubleValueAuto(4, 0.9);
        live2dHostLipSync.soundLevelAttr.valueData.setDoubleValueAuto(10, 0.3);
        live2dHostLipSync.soundLevelAttr.valueData.setDoubleValueAuto(20, 0.77);
        live2dHostLipSync.soundLevelAttr.valueData.setCurveType(10, CurveType.BEZIER);
        live2dHostLipSync.soundLevelAttr.valueData.point(2).prev().setPos(0.5F);
        live2dHostLipSync.soundLevelAttr.valueData.point(2).prev().setValue(0.11);
        live2dHostLipSync.soundLevelAttr.valueData.point(2).prev().setCorner(true);
        live2dHostLipSync.soundLevelAttr.valueData.point(10).next().setPos(13.5F);
        live2dHostLipSync.soundLevelAttr.valueData.point(10).next().setValue(0.88);
        live2dHostLipSync.soundLevelAttr.valueData.point(10).next().setCorner(true);
        final int partialFittedCount = live2dTrack.bakeLipSyncKeyframes(
                soundUuid,
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                java.util.OptionalInt.of(2),
                java.util.OptionalInt.of(10),
                2,
                true);
        assertEquals(2, partialFittedCount);
        assertEquals(0.15, live2dHostLipSync.soundLevelAttr.valueData.getDoubleValue(0), 1e-6);
        assertEquals(0.77, live2dHostLipSync.soundLevelAttr.valueData.getDoubleValue(20), 1e-6);
        assertFalse(live2dHostLipSync.soundLevelAttr.valueData.doubleValues.containsKey(4));
        assertEquals(CurveType.BEZIER, live2dHostLipSync.soundLevelAttr.valueData.curveType(2));
        assertEquals(CurveType.BEZIER, live2dHostLipSync.soundLevelAttr.valueData.curveType(10));
        assertEquals(
                0.5F, live2dHostLipSync.soundLevelAttr.valueData.point(2).prev().posF(), 1e-5F);
        assertEquals(
                0.11, live2dHostLipSync.soundLevelAttr.valueData.point(2).prev().doubleValue(), 1e-6);
        assertTrue(live2dHostLipSync.soundLevelAttr.valueData.point(2).prev().corner());
        assertEquals(
                13.5F,
                live2dHostLipSync.soundLevelAttr.valueData.point(10).next().posF(),
                1e-5F);
        assertEquals(
                0.88,
                live2dHostLipSync.soundLevelAttr.valueData.point(10).next().doubleValue(),
                1e-6);
        assertTrue(live2dHostLipSync.soundLevelAttr.valueData.point(10).next().corner());

        // 3) Bake onto MOC3 track from muted nested SceneTrack:
        //    - TRACK_OUTPUT produces 0.0 (muted)
        //    - SOUND_SOURCE produces raw 0.6 (ignores mute)
        final MotionExportableTrack moc3HostTrack =
                (MotionExportableTrack) hostSceneSource.rootTrack().childTracks().stream()
                        .filter(t -> moc3Track.guid().equals(t.guid().value()))
                        .findFirst()
                        .orElseThrow();
        final int bakedMoc3Muted = moc3Track.bakeLipSyncKeyframes(
                nestedSceneUuid,
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT,
                java.util.OptionalInt.empty(),
                java.util.OptionalInt.empty(),
                2);
        assertEquals(2, bakedMoc3Muted); // fitted constant 0.0 across [0..6] -> endpoints 0 and 6
        assertEquals(0.0, moc3HostTrack.lipSync().soundLevelAttr.valueData.getDoubleValue(0), 1e-6);

        final int bakedMoc3Raw = moc3Track.bakeLipSyncKeyframes(
                nestedSceneUuid,
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE,
                java.util.OptionalInt.empty(),
                java.util.OptionalInt.empty(),
                2,
                false);
        assertEquals(4, bakedMoc3Raw); // raw mode -> frames 0, 2, 4, 6
        assertEquals(0.6, moc3HostTrack.lipSync().soundLevelAttr.valueData.getDoubleValue(0), 1e-5);
        assertEquals(0.6, moc3HostTrack.lipSync().soundLevelAttr.valueData.getDoubleValue(6), 1e-5);
        assertEquals(
                dev.turboism.sdk.cubism.model.AnimationLipSyncEffect.VolumeType.SOUND_SOURCE,
                moc3Track.lipSyncEffect().orElseThrow().volumeType());

        // 4) Fail-fast when getSoundLevel returns null (no undo step opened)
        hostSoundTrack.movieSoundLevel = null;
        final int undoBeforeFail = editMode.began;
        assertThrows(IllegalStateException.class, () -> live2dTrack.bakeLipSyncKeyframes(soundUuid));
        assertEquals(undoBeforeFail, editMode.began);
    }

    @Test
    void bakesLipSyncAndEyeBlinkEffectsToParametersWithSingleUndoAndOptionalClear() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final SceneSource hostSceneSource = sceneDocument(fixture, 0).sceneSource();
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        // Add target ParamMouthOpenY and ParamEyeLOpen parameter attrs to ModelTrack's ParamEffect
        final ModelTrack hostModelTrack =
                (ModelTrack) hostSceneSource.rootTrack().childTracks().get(0);
        final AttrF mouthAttr = new AttrF(
                "live2dParam_ParamMouthOpenY",
                "Mouth Open Y",
                "attr-guid-mouth",
                new int[0],
                new java.util.TreeMap<>(),
                new MutableSequence(Map.of(), Map.of()));
        final AttrF eyeAttr = new AttrF(
                "live2dParam_ParamEyeLOpen",
                "Eye L Open",
                "attr-guid-eye",
                new int[0],
                new java.util.TreeMap<>(),
                new MutableSequence(Map.of(), Map.of()));
        hostModelTrack.effectManager.effects.set(
                0,
                new ParamEffect(
                        "effect-param",
                        "Live2D Parameters",
                        hostModelTrack.keyParam().attrList()[0],
                        mouthAttr,
                        eyeAttr));
        hostModelTrack.lipSync().exposeSoundLevelInAttrList = true;
        hostModelTrack.lipSync().soundLevelAttr.setValueAndCurveType(0, 0.2, CurveType.LINEAR);
        hostModelTrack.lipSync().soundLevelAttr.setValueAndCurveType(10, 0.8, CurveType.LINEAR);
        hostModelTrack.lipSync().soundLevelAttr.setValueAndCurveType(20, 0.1, CurveType.LINEAR);
        hostModelTrack.eyeBlink().blinkAttr = new AttrF(
                "EYE_BLINK",
                "EyeBlink",
                "attr-guid-eyeblink-src",
                new int[0],
                new java.util.TreeMap<>(),
                new MutableSequence(Map.of(), Map.of()));
        hostModelTrack.eyeBlink().blinkAttr.setValueAndCurveType(0, 1.0, CurveType.LINEAR);
        hostModelTrack.eyeBlink().blinkAttr.setValueAndCurveType(15, 0.0, CurveType.LINEAR);

        // Add a MOC3 track with target parameter attrs and source effect curves
        final Moc3Track hostMoc3Track = new Moc3Track("track-moc3-bake", "Moc3 Bake");
        final AttrF moc3MouthAttr = new AttrF(
                "live2dParam_ParamMouthOpenY",
                "Mouth Open Y",
                "attr-guid-moc3-mouth",
                new int[0],
                new java.util.TreeMap<>(),
                new MutableSequence(Map.of(), Map.of()));
        final AttrF moc3EyeAttr = new AttrF(
                "live2dParam_ParamEyeLOpen",
                "Eye L Open",
                "attr-guid-moc3-eye",
                new int[0],
                new java.util.TreeMap<>(),
                new MutableSequence(Map.of(), Map.of()));
        hostMoc3Track.effectManager.effects.add(
                0, new ParamEffect("effect-moc3-param", "Live2D Parameters", moc3MouthAttr, moc3EyeAttr));
        hostMoc3Track.lipSync().exposeSoundLevelInAttrList = true;
        hostMoc3Track.lipSync().soundLevelAttr.setValueAndCurveType(0, 0.5, CurveType.LINEAR);
        hostMoc3Track.lipSync().soundLevelAttr.setValueAndCurveType(12, 0.9, CurveType.LINEAR);
        hostMoc3Track.eyeBlink().blinkAttr = new AttrF(
                "EYE_BLINK",
                "EyeBlink",
                "attr-guid-moc3-eyeblink-src",
                new int[0],
                new java.util.TreeMap<>(),
                new MutableSequence(Map.of(), Map.of()));
        hostMoc3Track.eyeBlink().blinkAttr.setValueAndCurveType(5, 0.0, CurveType.LINEAR);
        hostSceneSource.rootTrack().childTracks().add(hostMoc3Track);

        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-bake").active();
        final var scene = model.animationDocuments().get(0).scenes().get(0);
        final var live2dTrack = scene.tracks().get(0);
        final var groupTrack = scene.tracks().get(1);
        final var moc3Track = scene.tracks().stream()
                .filter(t -> "track-moc3-bake".equals(t.guid()))
                .findFirst()
                .orElseThrow();

        // 1) LIVE2D_MODEL LipSync default bake (clearSourceEffect = true) + single Undo + full Undo restoration
        final int undoBeforeLip = editMode.began;
        final var lipResult = live2dTrack.bakeLipSyncToParameters();
        assertEquals(List.of(new ParameterId("ParamMouthOpenY")), lipResult.bakedParameterIds());
        assertEquals(Map.of(new ParameterId("ParamMouthOpenY"), 3), lipResult.keyframeCountsByParameter());
        assertEquals(3, lipResult.totalKeyframesWritten());
        assertTrue(lipResult.clearedSourceEffect());
        assertEquals(undoBeforeLip + 1, editMode.began);
        assertEquals(undoBeforeLip + 1, editMode.ended);
        assertEquals(3, mouthAttr.keyFrames().length);
        assertEquals(0, hostModelTrack.lipSync().soundLevelAttr.keyFrames().length);
        // Undo restores both target parameter curve and cleared LipSync source attr in one step
        editMode.undoLastCommitted();
        assertEquals(0, mouthAttr.keyFrames().length);
        assertEquals(3, hostModelTrack.lipSync().soundLevelAttr.keyFrames().length);

        // 2) LIVE2D_MODEL EyeBlink bake with clearSourceEffect = false keeps source effect intact
        final int undoBeforeBlink = editMode.began;
        final var blinkResult = live2dTrack.bakeEyeBlinkToParameters(false);
        assertEquals(List.of(new ParameterId("ParamEyeLOpen")), blinkResult.bakedParameterIds());
        assertEquals(Map.of(new ParameterId("ParamEyeLOpen"), 2), blinkResult.keyframeCountsByParameter());
        assertFalse(blinkResult.clearedSourceEffect());
        assertEquals(undoBeforeBlink + 1, editMode.began);
        assertEquals(2, eyeAttr.keyFrames().length);
        assertEquals(2, hostModelTrack.eyeBlink().blinkAttr.keyFrames().length);
        editMode.undoLastCommitted();
        assertEquals(0, eyeAttr.keyFrames().length);
        assertEquals(2, hostModelTrack.eyeBlink().blinkAttr.keyFrames().length);

        // 3) MOC3 track supports both LipSync and EyeBlink parameter baking
        final var moc3Lip = moc3Track.bakeLipSyncToParameters(true);
        assertEquals(2, moc3Lip.totalKeyframesWritten());
        assertTrue(moc3Lip.clearedSourceEffect());
        assertEquals(2, moc3MouthAttr.keyFrames().length);
        assertEquals(0, hostMoc3Track.lipSync().soundLevelAttr.keyFrames().length);
        final var moc3Blink = moc3Track.bakeEyeBlinkToParameters();
        assertEquals(1, moc3Blink.totalKeyframesWritten());
        assertTrue(moc3Blink.clearedSourceEffect());
        assertEquals(1, moc3EyeAttr.keyFrames().length);
        assertEquals(0, hostMoc3Track.eyeBlink().blinkAttr.keyFrames().length);

        // 4) Empty target parameters return early without clearing source effect or opening Undo
        final int undoBeforeEmpty = editMode.began;
        final List<Id> originalLipSyncParams = List.copyOf(hostModelTrack.lipSync().paramAttrIds);
        hostModelTrack.lipSync().paramAttrIds.clear();
        try {
            final var emptyResult = live2dTrack.bakeLipSyncToParameters(true);
            assertTrue(emptyResult.bakedParameterIds().isEmpty());
            assertTrue(emptyResult.keyframeCountsByParameter().isEmpty());
            assertFalse(emptyResult.clearedSourceEffect());
            assertEquals(undoBeforeEmpty, editMode.began);
            assertEquals(3, hostModelTrack.lipSync().soundLevelAttr.keyFrames().length);
        } finally {
            hostModelTrack.lipSync().paramAttrIds.addAll(originalLipSyncParams);
        }

        // 5) Error paths fail fast without opening an Undo step
        final int undoBeforeErrors = editMode.began;
        assertThrows(IllegalStateException.class, groupTrack::bakeLipSyncToParameters);
        assertThrows(IllegalStateException.class, groupTrack::bakeEyeBlinkToParameters);
        hostMoc3Track.effectManager.effects.removeIf(e -> e instanceof LipSyncEffect || e instanceof EyeBlinkEffect);
        assertThrows(IllegalStateException.class, moc3Track::bakeLipSyncToParameters);
        assertThrows(IllegalStateException.class, moc3Track::bakeEyeBlinkToParameters);
        assertEquals(undoBeforeErrors, editMode.began);

        // 6) Missing bake selectors fail closed with UnsupportedOperationException
        final var missingSelectorsModel = new EditorBackedCubismModelAccess(resolver("5.3.05"), "session-ro").active();
        final var roTrack = missingSelectorsModel
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0);
        assertThrows(UnsupportedOperationException.class, roTrack::bakeLipSyncToParameters);
        assertThrows(UnsupportedOperationException.class, roTrack::bakeEyeBlinkToParameters);
    }

    @Test
    void applyCurveTypeRejectsNonFloatAttributesAndBadRanges() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AnimationAttribute integer = model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .get(1);

        assertThrows(IllegalArgumentException.class, () -> parameter.applyCurveType(AnimationCurveType.SMOOTH, 30, 0));
        assertThrows(IllegalArgumentException.class, () -> integer.applyCurveType(AnimationCurveType.SMOOTH));
    }

    @Test
    void recordKeyframeWritesCurrentEvaluatedValue() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AttrF attribute = (AttrF) hostAttribute(fixture, 0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).currentEditMode();

        parameter.recordKeyframe(45, AnimationCurveType.BEZIER);

        assertEquals(7.5, ((Number) attribute.values.get(45)).doubleValue(), 1e-6);
        assertEquals(CurveType.BEZIER, attribute.valueData().curveType(45));
        assertEquals(1, editMode.began);
        assertFalse(editMode.lastCancelled);
    }

    @Test
    void recordKeyframeFailsWithoutLiveModelInstance() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        // Scene 2's parameter attribute rides a text track — no model instance.
        final AnimationAttribute parameter = model.animationDocuments()
                .get(0)
                .scenes()
                .get(1)
                .tracks()
                .get(0)
                .attributes()
                .get(0);

        assertThrows(IllegalStateException.class, () -> parameter.recordKeyframe(10, AnimationCurveType.LINEAR));
    }

    @Test
    void bakeEvaluatedStepsThroughRangeAndRestoresPlayhead() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AttrF attribute = (AttrF) hostAttribute(fixture, 0);
        final SceneDocument document = sceneDocument(fixture, 0);
        final SceneInstance instance = document.sceneSource().sceneInstances().get(0);
        final ModelTrackInstance modelInstance =
                (ModelTrackInstance) instance.allTracks().get(0);

        assertEquals(3, parameter.bakeEvaluated(0, 10, 5, AnimationCurveType.STEP));

        assertEquals(3, modelInstance.evaluations);
        assertEquals(0.0, ((Number) attribute.values.get(0)).doubleValue(), 1e-6);
        assertEquals(2.5, ((Number) attribute.values.get(5)).doubleValue(), 1e-6);
        assertEquals(5.0, ((Number) attribute.values.get(10)).doubleValue(), 1e-6);
        assertEquals(CurveType.STEP, attribute.valueData().curveType(5));
        assertEquals(0, instance.currentTime().frame());
        assertEquals(1, document.currentEditMode().began);
        assertFalse(document.currentEditMode().lastCancelled);
    }

    @Test
    void bakeEvaluatedRejectsInvalidRanges() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);

        assertThrows(
                IllegalArgumentException.class, () -> parameter.bakeEvaluated(10, 0, 1, AnimationCurveType.LINEAR));
        assertThrows(
                IllegalArgumentException.class, () -> parameter.bakeEvaluated(0, 10, 0, AnimationCurveType.LINEAR));
    }

    @Test
    void setBezierHandlesWritesInAndOutHandlesAndForcesUpdate() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AttrF attribute = (AttrF) hostAttribute(fixture, 0);
        final SceneDocument document = sceneDocument(fixture, 0);

        final var newIn = new AnimationBezierHandle(20.5f, 0.35, true);
        final var newOut = new AnimationBezierHandle(40.25f, 0.85, false);
        parameter.setBezierHandles(30, newIn, newOut);

        assertEquals(1, document.currentEditMode().began);
        assertEquals(1, document.currentEditMode().ended);
        assertFalse(document.currentEditMode().lastCancelled);
        assertEquals(1, attribute.valueData().forceUpdates);
        final AnimationKeyframe updated = scene1Parameter(model).keyframes().get(1);
        assertEquals(newIn, updated.inHandle().orElseThrow());
        assertEquals(newOut, updated.outHandle().orElseThrow());

        final var updatedOut = new AnimationBezierHandle(42.0f, 0.95, true);
        parameter.setOutHandle(30, updatedOut);
        assertEquals(
                updatedOut,
                scene1Parameter(model).keyframes().get(1).outHandle().orElseThrow());

        assertThrows(IllegalArgumentException.class, () -> parameter.setBezierHandles(30, null, null));
        assertThrows(IllegalArgumentException.class, () -> parameter.setInHandle(999, newIn));
    }

    @Test
    void bakeEvaluatedSamplesAllFramesBeforeOpeningWriteEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationAttribute parameter = scene1Parameter(model);
        final AttrF attribute = (AttrF) hostAttribute(fixture, 0);
        final SceneDocument document = sceneDocument(fixture, 0);
        final SceneInstance instance = document.sceneSource().sceneInstances().get(0);
        instance.currentTime().frame(12);

        final int baked = parameter.bakeEvaluated(0, 10, 5, AnimationCurveType.LINEAR);
        assertEquals(3, baked);
        assertEquals(12, instance.currentTime().frame(), "playhead must be restored to original frame");
        assertEquals(1, document.currentEditMode().began, "all baked frames must be written in one undo step");
        assertEquals(0.0, ((Number) attribute.values.get(0)).doubleValue(), 1e-6);
        assertEquals(2.5, ((Number) attribute.values.get(5)).doubleValue(), 1e-6);
        assertEquals(5.0, ((Number) attribute.values.get(10)).doubleValue(), 1e-6);
    }

    @Test
    void timelineWriteInsideAmbientTransactionFailsClosed() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a");
        final var model = access.active();
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");
        final AnimationAttribute parameter = scene1Parameter(model);
        final var result = service.execute(AuthoringTransactionOptions.of("Ambient check"), () -> {
            assertThrows(EditorAmbientTransactionRejection.class, () -> parameter.setKeyframe(45, 0.75));
            return null;
        });
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
    }

    @ParameterizedTest
    @ValueSource(strings = {"playback", "sceneEdit", "eval"})
    void sceneCapabilitiesFailClosedWithoutCapability(final String capability) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final String capabilityId;
        if ("playback".equals(capability)) {
            capabilityId = EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID;
        } else if ("sceneEdit".equals(capability)) {
            capabilityId = EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID;
        } else {
            capabilityId = EditorAnimationSceneOperationSelectorContract.EVAL_CAPABILITY_ID;
        }
        final var model =
                new EditorBackedCubismModelAccess(writeResolverWithout("5.3.02", capabilityId), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        if ("playback".equals(capability)) {
            assertThrows(UnsupportedOperationException.class, scene::playheadFrame);
            assertThrows(UnsupportedOperationException.class, () -> scene.seekTo(10));
        } else if ("sceneEdit".equals(capability)) {
            assertThrows(UnsupportedOperationException.class, scene::current);
            assertThrows(UnsupportedOperationException.class, scene::activate);
            assertThrows(UnsupportedOperationException.class, scene::defaultCurveType);
            assertThrows(UnsupportedOperationException.class, () -> scene.setDefaultCurveType(AnimationCurveType.STEP));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> model.animationDocuments().get(0).createScene("S3"));
            assertThrows(UnsupportedOperationException.class, () -> scene.setDurationFrames(200));
        } else {
            final AnimationAttribute parameter = scene1Parameter(model);
            assertThrows(
                    UnsupportedOperationException.class, () -> parameter.recordKeyframe(10, AnimationCurveType.LINEAR));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> parameter.bakeEvaluated(0, 10, 5, AnimationCurveType.LINEAR));
        }
    }

    @Test
    void createsDuplicatesReordersAndDeletesScenesInSingleUndoSteps() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationDocument anim = model.animationDocuments().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).editMode;

        final AnimationScene created = anim.createScene("Scene 3");
        assertEquals("Scene 3", created.name());
        assertEquals(3, model.animationDocuments().get(0).sceneCount());
        assertEquals(
                List.of("Scene 1", "Scene 2", "Scene 3"),
                model.animationDocuments().get(0).sceneNames());
        assertEquals(1, editMode.began);
        assertEquals(1, editMode.ended);

        final AnimationScene duplicated = anim.duplicateScene("scene-guid-1", "Scene 1 Copy");
        assertEquals("Scene 1 Copy", duplicated.name());
        assertFalse(duplicated.guid().equals("scene-guid-1"));
        assertEquals(4, model.animationDocuments().get(0).sceneCount());
        assertEquals(2, editMode.began);
        assertEquals(2, editMode.ended);

        final SceneEditMode editMode2 = sceneDocument(fixture, 1).editMode;
        anim.reorderScene("scene-guid-2", 0);
        assertEquals("Scene 2", model.animationDocuments().get(0).sceneNames().get(0));
        assertEquals(1, editMode2.began);
        assertEquals(1, editMode2.ended);

        anim.deleteScene(duplicated.guid());
        assertEquals(3, model.animationDocuments().get(0).sceneCount());
        assertFalse(model.animationDocuments().get(0).sceneNames().contains("Scene 1 Copy"));
        assertEquals(2, editMode2.began);
        assertEquals(2, editMode2.ended);

        // Cannot delete the last remaining scene
        anim.deleteScene(created.guid());
        anim.deleteScene("scene-guid-2");
        assertEquals(1, model.animationDocuments().get(0).sceneCount());
        assertThrows(IllegalStateException.class, () -> anim.deleteScene("scene-guid-1"));
    }

    @Test
    void mutatesScenePropertiesAndTrackListInSingleUndoSteps() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).editMode;

        scene.setStartFrame(5);
        scene.setDurationFrames(240);
        scene.setFramesPerSecond(60.0);
        scene.setWidth(1280);
        scene.setHeight(720);
        scene.setLoopMotion(false);
        scene.setWorkspaceRange(10, 200);
        scene.setTag("battle");
        scene.setMarker(15, "Hit");

        final AnimationScene refreshed =
                model.animationDocuments().get(0).scenes().get(0);
        assertEquals(5, refreshed.startFrame());
        assertEquals(240, refreshed.durationFrames());
        assertEquals(60.0, refreshed.framesPerSecond(), 1e-6);
        assertEquals(1280, refreshed.width());
        assertEquals(720, refreshed.height());
        assertFalse(refreshed.loopMotion());
        assertEquals(10, refreshed.workspaceStartFrame());
        assertEquals(200, refreshed.workspaceEndFrame());
        assertEquals("battle", refreshed.tag().orElseThrow());
        assertEquals("Hit", refreshed.markers().get(15));
        assertEquals(9, editMode.began);
        assertEquals(9, editMode.ended);

        scene.setTag(null);
        assertTrue(model.animationDocuments().get(0).scenes().get(0).tag().isEmpty());
        scene.removeMarker(15);
        assertFalse(model.animationDocuments().get(0).scenes().get(0).markers().containsKey(15));

        final var added = scene.addGroupTrack("FX");
        assertEquals("FX", added.name());
        assertEquals(
                5, model.animationDocuments().get(0).scenes().get(0).tracks().size());
        scene.reorderTrack(added.guid(), 0);
        assertEquals(
                added.guid(),
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(0)
                        .guid());
        scene.removeTrack(added.guid());
        assertEquals(
                4, model.animationDocuments().get(0).scenes().get(0).tracks().size());
    }

    @Test
    void sceneDimensionsReadAndWriteUseSceneDocumentAsSourceOfTruthWithUndoRedo() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final SceneDocument sceneDoc = sceneDocument(fixture, 0);
        final SceneSource sceneSource = sceneDoc.sceneSource();

        // Simulate native inspector resizing CSceneDocument / CImageCanvas to 1600x900
        // while legacy CMvMovieInfo remains stale at 1920x1080.
        sceneSource.movieInfo().setWidth(1920);
        sceneSource.movieInfo().setHeight(1080);
        sceneDoc.setWidth(1600);
        sceneDoc.setHeight(900);

        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene initial =
                model.animationDocuments().get(0).scenes().get(0);
        assertEquals(1600, initial.width());
        assertEquals(900, initial.height());

        // Single-axis semantics: fixAspect does not implicitly couple setWidth/setHeight.
        initial.setFixAspect(true);
        sceneDoc.modified = false;
        final int projectUpdatesBefore = sceneDoc.completePack.projectUpdates;
        final int repaintsBefore = sceneDoc.completePack.repaints;

        initial.setWidth(2560);
        assertEquals(2560, sceneDoc.getWidth());
        assertEquals(900, sceneDoc.getHeight());
        assertEquals(1920, sceneSource.movieInfo().width());
        assertTrue(sceneDoc.modified);
        assertEquals(projectUpdatesBefore + 1, sceneDoc.completePack.projectUpdates);
        assertEquals(repaintsBefore + 1, sceneDoc.completePack.repaints);

        initial.setHeight(1440);
        assertEquals(2560, sceneDoc.getWidth());
        assertEquals(1440, sceneDoc.getHeight());
        assertEquals(1080, sceneSource.movieInfo().height());

        final AnimationScene updated =
                model.animationDocuments().get(0).scenes().get(0);
        assertEquals(2560, updated.width());
        assertEquals(1440, updated.height());

        // Event-driven Undo restores canvas height back to 900 and triggers completePack refresh.
        final int projectUpdatesBeforeUndo = sceneDoc.completePack.projectUpdates;
        final int repaintsBeforeUndo = sceneDoc.completePack.repaints;
        sceneDoc.editMode.lastCommitted.undo();
        assertEquals(2560, sceneDoc.getWidth());
        assertEquals(900, sceneDoc.getHeight());
        assertEquals(900, model.animationDocuments().get(0).scenes().get(0).height());
        assertEquals(projectUpdatesBeforeUndo + 1, sceneDoc.completePack.projectUpdates);
        assertEquals(repaintsBeforeUndo + 1, sceneDoc.completePack.repaints);

        // Event-driven Redo restores canvas height back to 1440 and triggers completePack refresh.
        sceneDoc.editMode.lastCommitted.redo();
        assertEquals(2560, sceneDoc.getWidth());
        assertEquals(1440, sceneDoc.getHeight());
        assertEquals(1440, model.animationDocuments().get(0).scenes().get(0).height());
        assertEquals(projectUpdatesBeforeUndo + 2, sceneDoc.completePack.projectUpdates);
        assertEquals(repaintsBeforeUndo + 2, sceneDoc.completePack.repaints);
    }

    @Test
    void sceneDimensionsFallBackToMovieInfoWhenSceneDocumentIsUnavailable() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;

        // Add an offline/unopened scene that exists in Animation.scenes() but has no open CSceneDocument.
        final SceneSource detachedScene = new SceneSource(
                "Detached Scene",
                "scene-guid-detached",
                null,
                new java.util.LinkedHashMap<>(),
                new MovieInfo(0, 60, 30.0, 640, 360, false, 0, 60),
                new GroupTrack("track-root-detached", "Root"));
        Host.instance().currentProject().animation().animation().rawScenes().add(detachedScene);

        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene detached = model.animationDocuments().get(0).scenes().stream()
                .filter(s -> "scene-guid-detached".equals(s.guid()))
                .findFirst()
                .orElseThrow();
        assertEquals(640, detached.width());
        assertEquals(360, detached.height());

        // Writing width/height falls back to CMvMovieInfo inside the active file's undo envelope.
        detached.setWidth(1280);
        detached.setHeight(720);
        assertEquals(1280, detachedScene.movieInfo().width());
        assertEquals(720, detachedScene.movieInfo().height());

        final AnimationScene refreshed = model.animationDocuments().get(0).scenes().stream()
                .filter(s -> "scene-guid-detached".equals(s.guid()))
                .findFirst()
                .orElseThrow();
        assertEquals(1280, refreshed.width());
        assertEquals(720, refreshed.height());

        // Undo restores the CMvMovieInfo fallback height cleanly.
        final SceneDocument activeDoc = sceneDocument(fixture, 0);
        activeDoc.editMode.lastCommitted.undo();
        assertEquals(360, detachedScene.movieInfo().height());
    }

    @Test
    void mutatesTrackPropertiesAndChildHierarchyInSingleUndoSteps() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).editMode;

        final var modelTrack = scene.tracks().get(0);
        modelTrack.setName("Model Renamed");
        modelTrack.setStartFrame(10);
        modelTrack.setDurationFrames(80);
        modelTrack.setVisible(false);
        modelTrack.setEditable(false);
        modelTrack.setMuted(true);
        modelTrack.setRepeat(true);

        final var refreshedTrack =
                model.animationDocuments().get(0).scenes().get(0).tracks().get(0);
        assertEquals("Model Renamed", refreshedTrack.name());
        assertEquals(10, refreshedTrack.startFrame());
        assertEquals(80, refreshedTrack.durationFrames());
        assertFalse(refreshedTrack.visible());
        assertFalse(refreshedTrack.editable());
        assertTrue(refreshedTrack.muted());
        assertTrue(refreshedTrack.repeat());
        assertEquals(7, editMode.began);
        assertEquals(7, editMode.ended);

        final var subGroup = scene.tracks().get(1);
        final var child = subGroup.addChildGroup("Inner");
        assertEquals("Inner", child.name());
        assertEquals(
                2,
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(1)
                        .children()
                        .size());
        subGroup.moveChild(child.guid(), 0);
        assertEquals(
                child.guid(),
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(1)
                        .children()
                        .get(0)
                        .guid());
        subGroup.removeChild(child.guid());
        assertEquals(
                1,
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(1)
                        .children()
                        .size());
    }

    @Test
    void createsAllNonGroupTracksMutatesUserDataAndAttributeFlagsInSingleUndoSteps() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneEditMode editMode = sceneDocument(fixture, 0).editMode;

        final List<AnimationTrackKind> nonGroupKinds = List.of(
                AnimationTrackKind.LIVE2D_MODEL,
                AnimationTrackKind.SOUND,
                AnimationTrackKind.SCENE,
                AnimationTrackKind.IMAGE,
                AnimationTrackKind.GUIDE_IMAGE,
                AnimationTrackKind.TEXT,
                AnimationTrackKind.MOC3);
        int expectedTracks = scene.tracks().size();
        for (AnimationTrackKind kind : nonGroupKinds) {
            final var created = scene.addTrack(kind, "Root-" + kind.name());
            expectedTracks++;
            assertEquals(kind, created.kind());
            assertEquals("Root-" + kind.name(), created.name());
            assertEquals(
                    expectedTracks,
                    model.animationDocuments().get(0).scenes().get(0).tracks().size());
        }
        assertEquals(nonGroupKinds.size(), editMode.began);
        assertEquals(nonGroupKinds.size(), editMode.ended);

        // Child track creation inside an existing group track
        final var subGroup = scene.tracks().get(1);
        final var childSound = subGroup.addChildTrack(AnimationTrackKind.SOUND, "ChildAudio");
        assertEquals(AnimationTrackKind.SOUND, childSound.kind());
        assertEquals("ChildAudio", childSound.name());
        assertEquals(
                2,
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(1)
                        .children()
                        .size());

        // Track user-data event set/remove with undo rollback
        final var modelTrack = scene.tracks().get(0);
        final int undoBeforeUserData = editMode.began;
        modelTrack.setUserDataEvent(15, "Footstep");
        assertEquals(
                "Footstep",
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(0)
                        .userDataEvents()
                        .get(15));
        assertEquals(undoBeforeUserData + 1, editMode.began);
        assertEquals(undoBeforeUserData + 1, editMode.ended);

        modelTrack.removeUserDataEvent(15);
        assertFalse(model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .userDataEvents()
                .containsKey(15));
        assertEquals(undoBeforeUserData + 2, editMode.began);
        assertEquals(undoBeforeUserData + 2, editMode.ended);

        // Attribute active & editable toggles (including unlocking a locked attribute)
        final AnimationAttribute attr = scene1Parameter(model);
        assertTrue(attr.active());
        assertTrue(attr.editable());
        attr.setActive(false);
        assertFalse(scene1Parameter(model).active());
        attr.setEditable(false);
        assertFalse(scene1Parameter(model).editable());
        // Unlocking must succeed even while attribute is non-editable
        scene1Parameter(model).setEditable(true);
        assertTrue(scene1Parameter(model).editable());
        attr.setActive(true);
        assertTrue(scene1Parameter(model).active());

        // Fail closed when WRITE_CAPABILITY_ID is absent
        final var readOnlyModel = new EditorBackedCubismModelAccess(
                        writeResolverWithout("5.2.00", EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID),
                        "session-a")
                .active();
        final AnimationScene readOnlyScene =
                readOnlyModel.animationDocuments().get(0).scenes().get(0);
        assertThrows(
                UnsupportedOperationException.class, () -> readOnlyScene.addTrack(AnimationTrackKind.SOUND, "Blocked"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyScene.tracks().get(0).setUserDataEvent(10, "Blocked"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyScene.tracks().get(0).attributes().get(0).setActive(false));
        assertThrows(
                UnsupportedOperationException.class,
                () -> readOnlyScene.tracks().get(0).attributes().get(0).setEditable(false));
    }

    @Test
    void attributePropertiesAndEditableVerificationSucceedUnderExternalFreeze() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();

        // Simulate default scene (CSceneSource.isFreezeMode() == false) or frozen parameter group
        // where ICMvAttr.isEditable() always returns false regardless of ICMvAttr.isFreezeMode().
        hostAttribute(fixture, 0).externalFreeze = true;
        final AnimationAttribute floatAttr = scene1Parameter(model);
        assertFalse(floatAttr.editable());
        assertFalse(floatAttr.freezeMode());

        // setEditable(false) and setEditable(true) must verify ICMvAttr.isFreezeMode(), not isEditable()
        floatAttr.setEditable(false);
        assertTrue(floatAttr.freezeMode());
        assertFalse(scene1Parameter(model).editable());
        floatAttr.setEditable(true);
        assertFalse(floatAttr.freezeMode());
        assertFalse(scene1Parameter(model).editable());

        // Direct freezeMode / shyMode / adaptType read & write
        floatAttr.setFreezeMode(true);
        assertTrue(floatAttr.freezeMode());
        floatAttr.setFreezeMode(false);
        assertFalse(floatAttr.freezeMode());

        assertFalse(floatAttr.shyMode());
        floatAttr.setShyMode(true);
        assertTrue(floatAttr.shyMode());
        floatAttr.setShyMode(false);
        assertFalse(floatAttr.shyMode());

        assertEquals(dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.UNDEFINED, floatAttr.adaptType());
        floatAttr.setAdaptType(dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.ABSOLUTE);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.ABSOLUTE, floatAttr.adaptType());
        floatAttr.setAdaptType(dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.RELATIVE);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationAttribute.AdaptType.RELATIVE, floatAttr.adaptType());
        assertThrows(NullPointerException.class, () -> floatAttr.setAdaptType(null));

        // CMvAttrF repeat, repeatMin, repeatMax, setRepeatRange, readOnly
        assertFalse(floatAttr.repeat());
        floatAttr.setRepeat(true);
        assertTrue(floatAttr.repeat());
        assertEquals(-30.0, floatAttr.repeatMin().orElseThrow());
        assertEquals(30.0, floatAttr.repeatMax().orElseThrow());
        floatAttr.setRepeatRange(-180.0f, 180.0f);
        assertEquals(-180.0, floatAttr.repeatMin().orElseThrow());
        assertEquals(180.0, floatAttr.repeatMax().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> floatAttr.setRepeatRange(Float.NaN, 1.0f));
        assertThrows(IllegalArgumentException.class, () -> floatAttr.setRepeatRange(0.0f, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> floatAttr.setRepeatRange(10.0f, 5.0f));

        assertFalse(floatAttr.readOnly());
        floatAttr.setReadOnly(true);
        assertTrue(floatAttr.readOnly());
        floatAttr.setReadOnly(false);
        assertFalse(floatAttr.readOnly());

        // Non-FLOAT attribute (INTEGER) returns defaults on read and rejects writes
        final AnimationAttribute intAttr =
                model.animationDocuments().get(0).scenes().get(0).tracks().get(0).attributes().stream()
                        .filter(a -> a.kind() == dev.turboism.sdk.cubism.model.AnimationAttributeKind.INTEGER)
                        .findFirst()
                        .orElseThrow();
        assertFalse(intAttr.repeat());
        assertTrue(intAttr.repeatMin().isEmpty());
        assertTrue(intAttr.repeatMax().isEmpty());
        assertFalse(intAttr.readOnly());
        assertThrows(IllegalArgumentException.class, () -> intAttr.setRepeat(true));
        assertThrows(IllegalArgumentException.class, () -> intAttr.setRepeatRange(0.0f, 1.0f));
        assertThrows(IllegalArgumentException.class, () -> intAttr.setReadOnly(true));
    }

    @Test
    void newSceneAndTrackMutationsRejectAmbientAuthoringTransactions() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a");
        final var model = access.active();
        final var service = ((RuntimeAuthoringTransactionProvider) access).authoringTransactions("plugin.test");
        final AnimationDocument anim = model.animationDocuments().get(0);
        final AnimationScene scene = anim.scenes().get(0);
        final var track = scene.tracks().get(0);
        final var result = service.execute(AuthoringTransactionOptions.of("Ambient scene/track check"), () -> {
            assertThrows(EditorAmbientTransactionRejection.class, () -> anim.createScene("Blocked"));
            assertThrows(EditorAmbientTransactionRejection.class, () -> scene.setDurationFrames(150));
            assertThrows(EditorAmbientTransactionRejection.class, () -> track.setName("Blocked"));
            return null;
        });
        assertEquals(AuthoringTransactionOutcome.NO_CHANGE, result.outcome());
    }

    @Test
    void formAnimationReadCreateUpdateAndRemoveInsideSingleUndoEnvelope() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final var modelTrack = scene.tracks().get(0);
        final var formAnim = modelTrack.formAnimation().orElseThrow();

        assertTrue(formAnim.tracks().isEmpty());

        final String objectGuid = "00000000-0000-0000-0000-000000000001";
        final var created =
                formAnim.createKeyframe(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL, 10, false);
        assertEquals(10, created.frame());
        assertEquals(2, created.points().size());

        final var readBack = formAnim.track(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL)
                .orElseThrow();
        assertEquals(objectGuid, readBack.objectGuid());
        assertEquals(1, readBack.keyframes().size());

        formAnim.updateKeyframePoints(
                objectGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL,
                10,
                List.of(
                        new dev.turboism.sdk.cubism.model.AnimationFormPoint(3.5, -4.25),
                        new dev.turboism.sdk.cubism.model.AnimationFormPoint(7.0, 8.0)));
        final var updated = formAnim.track(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL)
                .orElseThrow()
                .keyframes()
                .get(0);
        assertEquals(3.5, updated.points().get(0).x(), 1e-4);
        assertEquals(-4.25, updated.points().get(0).y(), 1e-4);
        assertEquals(7.0, updated.points().get(1).x(), 1e-4);
        assertEquals(8.0, updated.points().get(1).y(), 1e-4);

        formAnim.removeKeyframe(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL, 10);
        assertTrue(formAnim.track(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL)
                .orElseThrow()
                .keyframes()
                .isEmpty());
    }

    @Test
    void formAnimationCreateKeyframeHonorsCopyPreviousFormAndAlwaysMarksFormUpdated() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var rootTrack =
                (GroupTrack) sceneDocument(fixture, 0).sceneSource().rootTrack();
        final var formAnimSet = ((ModelTrack) rootTrack.childTracks().get(0)).formAnimationSet();
        final String artMeshGuid = "00000000-0000-0000-0000-000000000021";
        formAnimSet.formFactories.put(
                artMeshGuid,
                () -> new DrawableFormObject(
                        new java.util.ArrayList<>(List.of(new PointRef(0.0f, 0.0f), new PointRef(10.0f, 10.0f))),
                        500,
                        1.0f,
                        new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                        new FloatColor(0.0f, 0.0f, 0.0f, 1.0f)));

        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final var formAnim = scene.tracks().get(0).formAnimation().orElseThrow();
        final var editMode = sceneDocument(fixture, 0).editMode;

        for (final var scope : List.of(
                dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL)) {
            final boolean isLocal = scope == dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL;

            // Create initial keyframe at frame 0 and deform it away from the default base form
            formAnim.createKeyframe(artMeshGuid, scope, 0, true);
            formAnim.updateKeyframe(
                    artMeshGuid,
                    scope,
                    0,
                    dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                            .points(List.of(
                                    new dev.turboism.sdk.cubism.model.AnimationFormPoint(4.0, 6.0),
                                    new dev.turboism.sdk.cubism.model.AnimationFormPoint(24.0, 36.0)))
                            .drawOrder(750)
                            .opacity(0.35f)
                            .build());

            // 1. copyPreviousForm=true copies the modified previous form and marks updated without resetting
            final int undoBeforeCopy = editMode.began;
            final int resetsBeforeCopy = formAnimSet.resetKeyFrameCalls;
            final var copiedKf = formAnim.createKeyframe(artMeshGuid, scope, 10, true);
            assertEquals(undoBeforeCopy + 1, editMode.began);
            assertEquals(undoBeforeCopy + 1, editMode.ended);
            assertEquals(resetsBeforeCopy, formAnimSet.resetKeyFrameCalls);
            assertEquals(
                    Boolean.TRUE,
                    formAnimSet.createKeyFrameIsUpdatedArgs.get(formAnimSet.createKeyFrameIsUpdatedArgs.size() - 1));
            assertEquals(4.0, copiedKf.points().get(0).x(), 1e-4);
            assertEquals(6.0, copiedKf.points().get(0).y(), 1e-4);
            assertEquals(24.0, copiedKf.points().get(1).x(), 1e-4);
            assertEquals(36.0, copiedKf.points().get(1).y(), 1e-4);
            assertEquals(
                    java.util.Optional.of(750),
                    copiedKf.targetState().orElseThrow().drawOrder());
            assertEquals(0.35f, copiedKf.targetState().orElseThrow().opacity().orElseThrow(), 1e-4f);

            final var copiedTrack = formAnimSet.formMap(isLocal).values().stream()
                    .filter(candidate -> candidate.guid.value().equals(artMeshGuid))
                    .findFirst()
                    .orElseThrow();
            final var copiedHostFrame = copiedTrack.keyframes.stream()
                    .filter(kf -> kf.pos == 10)
                    .findFirst()
                    .orElseThrow();
            assertTrue(copiedHostFrame.targetForm.updated);
            assertTrue(copiedHostFrame.targetForm.setUpdatedCalls >= 1);

            // 2. copyPreviousForm=false STILL passes isUpdated=true, resets to default base form, and marks updated
            final int undoBeforeDefault = editMode.began;
            final int resetsBeforeDefault = formAnimSet.resetKeyFrameCalls;
            final var defaultKf = formAnim.createKeyframe(artMeshGuid, scope, 20, false);
            assertEquals(undoBeforeDefault + 1, editMode.began);
            assertEquals(undoBeforeDefault + 1, editMode.ended);
            assertEquals(resetsBeforeDefault + 1, formAnimSet.resetKeyFrameCalls);
            assertEquals(
                    Boolean.TRUE,
                    formAnimSet.createKeyFrameIsUpdatedArgs.get(formAnimSet.createKeyFrameIsUpdatedArgs.size() - 1));
            assertEquals(0.0, defaultKf.points().get(0).x(), 1e-4);
            assertEquals(0.0, defaultKf.points().get(0).y(), 1e-4);
            assertEquals(10.0, defaultKf.points().get(1).x(), 1e-4);
            assertEquals(10.0, defaultKf.points().get(1).y(), 1e-4);
            assertEquals(
                    java.util.Optional.of(500),
                    defaultKf.targetState().orElseThrow().drawOrder());
            assertEquals(1.0f, defaultKf.targetState().orElseThrow().opacity().orElseThrow(), 1e-4f);

            final var defaultHostFrame = copiedTrack.keyframes.stream()
                    .filter(kf -> kf.pos == 20)
                    .findFirst()
                    .orElseThrow();
            assertTrue(defaultHostFrame.targetForm.updated);
            assertTrue(defaultHostFrame.targetForm.setUpdatedCalls >= 2);

            // Single Undo reverts the copyPreviousForm=false creation cleanly
            editMode.lastCommitted.undo();
            assertFalse(formAnim.track(artMeshGuid, scope).orElseThrow().keyframes().stream()
                    .anyMatch(kf -> kf.frame() == 20));
        }

        // Host createKeyFrame never received isUpdated=false in any invocation
        assertTrue(formAnimSet.createKeyFrameIsUpdatedArgs.stream().allMatch(Boolean.TRUE::equals));
    }

    @Test
    void formEditEffectAndExtendedFormAnimationCapabilitiesWorkWithSingleUndoAndInvalidation() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final var modelTrack = scene.tracks().get(0);

        // 1. FormEditEffect read/write in a single Undo step
        final var initialEffect = modelTrack.formEditEffect().orElseThrow();
        assertTrue(initialEffect.applyEditResult());
        assertFalse(initialEffect.localFormAnimation());
        assertFalse(initialEffect.flattenView());

        final var editMode = sceneDocument(fixture, 0).editMode;
        final int undoBefore = editMode.began;
        modelTrack.setFormEditEffect(new dev.turboism.sdk.cubism.model.AnimationFormEditEffect(false, true, true));
        assertEquals(undoBefore + 1, editMode.began);
        assertEquals(undoBefore + 1, editMode.ended);
        final var updatedEffect = modelTrack.formEditEffect().orElseThrow();
        assertFalse(updatedEffect.applyEditResult());
        assertTrue(updatedEffect.localFormAnimation());
        assertTrue(updatedEffect.flattenView());

        // 2. FormAnimation diagnostics, originalPoints, interpolatedForm, resetKeyframe, and timeRemappingAttribute
        final var formAnim = modelTrack.formAnimation().orElseThrow();
        final String objectGuid = "00000000-0000-0000-0000-000000000002";
        formAnim.createKeyframe(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 0, false);
        formAnim.createKeyframe(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10, false);
        formAnim.updateKeyframePoints(
                objectGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                10,
                List.of(
                        new dev.turboism.sdk.cubism.model.AnimationFormPoint(10.0, 20.0),
                        new dev.turboism.sdk.cubism.model.AnimationFormPoint(30.0, 40.0)));

        final var objectTrack = formAnim.track(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow();
        assertEquals(java.util.Optional.of("parent-deformer-1"), objectTrack.parentDeformerGuid());
        assertEquals(java.util.Optional.of(true), objectTrack.topologyMatched());
        assertEquals(
                java.util.Optional.of(true),
                formAnim.isSameTopology(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL));
        assertEquals(2, objectTrack.keyframes().get(1).originalPoints().size());
        assertEquals(0.0, objectTrack.keyframes().get(1).originalPoints().get(0).x(), 1e-4);

        final var midPoints = formAnim.interpolatedForm(
                        objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 5)
                .orElseThrow();
        assertEquals(2, midPoints.size());
        assertEquals(5.0, midPoints.get(0).x(), 1e-4);
        assertEquals(10.0, midPoints.get(0).y(), 1e-4);

        // 3. resetKeyframe restores target points back to original points in a single Undo step
        final int undoBeforeReset = editMode.began;
        formAnim.resetKeyframe(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10);
        assertEquals(undoBeforeReset + 1, editMode.began);
        assertEquals(undoBeforeReset + 1, editMode.ended);
        final var resetKf = formAnim.track(objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1);
        assertEquals(0.0, resetKf.points().get(0).x(), 1e-4);
        assertEquals(1.0, resetKf.points().get(1).x(), 1e-4);

        // 4. timeRemappingAttribute projects CMvAttrF as standard AnimationAttribute and writes cleanly
        final var timeRemap = formAnim.timeRemappingAttribute(
                        objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow();
        assertEquals("attr-timeremap-" + objectGuid, timeRemap.guid());
        assertEquals(2, timeRemap.keyframes().size());
        final int undoBeforeRemap = editMode.began;
        timeRemap.setKeyframe(5, 0.75);
        assertEquals(undoBeforeRemap + 1, editMode.began);
        assertEquals(undoBeforeRemap + 1, editMode.ended);
        final var refreshedRemap = formAnim.timeRemappingAttribute(
                        objectGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow();
        assertTrue(refreshedRemap.keyframes().stream()
                .anyMatch(kf -> kf.frame() == 5
                        && kf.value().isPresent()
                        && Math.abs(kf.value().getAsDouble() - 0.75) < 1e-4));
    }

    @Test
    void formAnimationStateAndPatchSupportAllFourObjectTypesWithSingleUndoAndPreValidation() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var rootTrack =
                (GroupTrack) sceneDocument(fixture, 0).sceneSource().rootTrack();
        final var formAnimSet = ((ModelTrack) rootTrack.childTracks().get(0)).formAnimationSet();

        final String artMeshGuid = "00000000-0000-0000-0000-000000000101";
        final String warpGuid = "00000000-0000-0000-0000-000000000102";
        final String rotGuid = "00000000-0000-0000-0000-000000000103";
        final String artPathGuid = "00000000-0000-0000-0000-000000000104";

        formAnimSet.formFactories.put(
                artMeshGuid,
                () -> new DrawableFormObject(
                        new ArrayList<>(List.of(new PointRef(0.0f, 0.0f), new PointRef(10.0f, 20.0f))),
                        500,
                        1.0f,
                        new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                        new FloatColor(0.0f, 0.0f, 0.0f, 1.0f)));
        formAnimSet.formFactories.put(
                warpGuid,
                () -> new DeformerFormObject(
                        new ArrayList<>(List.of(new PointRef(-5.0f, -5.0f), new PointRef(5.0f, 5.0f))),
                        1.0f,
                        new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                        new FloatColor(0.0f, 0.0f, 0.0f, 1.0f)));
        formAnimSet.formFactories.put(
                rotGuid,
                () -> new RotationDeformerFormObject(
                        new ArrayList<>(List.of(new PointRef(0.0f, 0.0f))),
                        1.0f,
                        new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                        new FloatColor(0.0f, 0.0f, 0.0f, 1.0f),
                        0.0f,
                        0.0f,
                        0.0f,
                        1.0f,
                        false,
                        false));
        formAnimSet.formFactories.put(
                artPathGuid,
                () -> new ArtPathFormObject(
                        new ArrayList<>(List.of(new PointRef(0.0f, 0.0f), new PointRef(20.0f, 0.0f))),
                        500,
                        1.0f,
                        new FloatColor(1.0f, 1.0f, 1.0f, 1.0f),
                        new FloatColor(0.0f, 0.0f, 0.0f, 1.0f),
                        new ArrayList<>(List.of(
                                new ArtPathPointFixture(
                                        "ap-1", 0.0f, 0.0f, 2.0f, 1.0f, new FloatColor(0.0f, 0.0f, 0.0f, 1.0f), false),
                                new ArtPathPointFixture(
                                        "ap-2",
                                        20.0f,
                                        0.0f,
                                        4.0f,
                                        1.0f,
                                        new FloatColor(0.2f, 0.2f, 0.2f, 1.0f),
                                        false)))));

        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final var formAnim = scene.tracks().get(0).formAnimation().orElseThrow();
        final var editMode = sceneDocument(fixture, 0).editMode;

        // 1. ArtMesh (DrawableFormObject): points + drawOrder + opacity + multiplyColor + screenColor
        final var createdMeshKf0 =
                formAnim.createKeyframe(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 0, false);
        assertEquals(2, createdMeshKf0.originalPoints().size());
        assertEquals(
                java.util.Optional.of(500),
                createdMeshKf0.originalState().orElseThrow().drawOrder());
        assertEquals(
                1.0f, createdMeshKf0.originalState().orElseThrow().opacity().orElseThrow(), 1e-4f);
        formAnim.createKeyframe(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10, false);
        final int undoBeforeMesh = editMode.began;
        final int prepareBeforeMesh = formAnimSet.prepareUndoCalls;
        formAnim.updateKeyframe(
                artMeshGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                10,
                dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                        .points(List.of(
                                new dev.turboism.sdk.cubism.model.AnimationFormPoint(2.0, 4.0),
                                new dev.turboism.sdk.cubism.model.AnimationFormPoint(20.0, 40.0)))
                        .drawOrder(700)
                        .opacity(0.4f)
                        .multiplyColor(new dev.turboism.sdk.cubism.model.Color(0.6f, 0.8f, 0.4f, 1.0f))
                        .screenColor(new dev.turboism.sdk.cubism.model.Color(0.2f, 0.4f, 0.6f, 1.0f))
                        .build());
        assertEquals(undoBeforeMesh + 1, editMode.began);
        assertEquals(undoBeforeMesh + 1, editMode.ended);
        assertEquals(prepareBeforeMesh + 1, formAnimSet.prepareUndoCalls);

        // Verify real Undo/Redo restores all mutated ArtMesh channels atomically
        editMode.lastCommitted.undo();
        final var meshAfterUndo = formAnim.track(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1)
                .targetState()
                .orElseThrow();
        assertEquals(0.0, meshAfterUndo.points().get(0).x(), 1e-4);
        assertEquals(java.util.Optional.of(500), meshAfterUndo.drawOrder());
        assertEquals(1.0f, meshAfterUndo.opacity().orElseThrow(), 1e-4f);
        assertEquals(1.0f, meshAfterUndo.multiplyColor().orElseThrow().red(), 1e-4f);
        assertEquals(0.0f, meshAfterUndo.screenColor().orElseThrow().red(), 1e-4f);

        editMode.lastCommitted.redo();
        final var meshKf = formAnim.track(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1);
        final var meshState = meshKf.targetState().orElseThrow();
        assertEquals(2.0, meshState.points().get(0).x(), 1e-4);
        assertEquals(java.util.Optional.of(700), meshState.drawOrder());
        assertEquals(0.4f, meshState.opacity().orElseThrow(), 1e-4f);
        assertEquals(0.6f, meshState.multiplyColor().orElseThrow().red(), 1e-4f);
        assertEquals(0.2f, meshState.screenColor().orElseThrow().red(), 1e-4f);
        assertTrue(meshState.rotation().isEmpty());
        assertTrue(meshState.artPathPoints().isEmpty());
        assertEquals(
                java.util.Optional.of(500), meshKf.originalState().orElseThrow().drawOrder());

        // Sparse update preserves omitted drawOrder and colors
        formAnim.updateKeyframe(
                artMeshGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                10,
                dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                        .opacity(0.2f)
                        .build());
        final var meshAfterSparse = formAnim.track(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1)
                .targetState()
                .orElseThrow();
        assertEquals(java.util.Optional.of(700), meshAfterSparse.drawOrder());
        assertEquals(0.2f, meshAfterSparse.opacity().orElseThrow(), 1e-4f);

        // Interpolated state at midpoint frame 5
        final var meshMid = formAnim.interpolatedFormState(
                        artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 5)
                .orElseThrow();
        assertEquals(java.util.Optional.of(600), meshMid.drawOrder());
        assertEquals(0.6f, meshMid.opacity().orElseThrow(), 1e-4f);

        // Reset restores non-vertex channels too
        formAnim.resetKeyframe(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10);
        final var meshReset = formAnim.track(artMeshGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1)
                .targetState()
                .orElseThrow();
        assertEquals(java.util.Optional.of(500), meshReset.drawOrder());
        assertEquals(1.0f, meshReset.opacity().orElseThrow(), 1e-4f);

        // 2. WarpDeformer (DeformerFormObject): points + opacity + multiplyColor + screenColor
        formAnim.createKeyframe(warpGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL, 0, false);
        formAnim.createKeyframe(warpGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL, 10, false);
        formAnim.updateKeyframe(
                warpGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL,
                10,
                dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                        .opacity(0.5f)
                        .multiplyColor(new dev.turboism.sdk.cubism.model.Color(0.5f, 0.5f, 0.5f, 1.0f))
                        .screenColor(new dev.turboism.sdk.cubism.model.Color(0.1f, 0.2f, 0.3f, 1.0f))
                        .build());
        final var warpState = formAnim.track(warpGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL)
                .orElseThrow()
                .keyframes()
                .get(1)
                .targetState()
                .orElseThrow();
        assertTrue(warpState.drawOrder().isEmpty());
        assertEquals(0.5f, warpState.opacity().orElseThrow(), 1e-4f);
        assertEquals(0.5f, warpState.multiplyColor().orElseThrow().red(), 1e-4f);
        assertEquals(0.3f, warpState.screenColor().orElseThrow().blue(), 1e-4f);

        // 3. RotationDeformer (RotationDeformerFormObject): rotation + deformer opacity/colors
        formAnim.createKeyframe(rotGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 0, false);
        formAnim.createKeyframe(rotGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10, false);
        final int undoBeforeRot = editMode.began;
        formAnim.updateKeyframe(
                rotGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                10,
                dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                        .opacity(0.6f)
                        .rotation(new dev.turboism.sdk.cubism.model.RotationDeformerForm(
                                30.0f, 12.0f, -8.0f, 1.5f, true, false))
                        .build());
        assertEquals(undoBeforeRot + 1, editMode.began);
        assertEquals(undoBeforeRot + 1, editMode.ended);

        editMode.lastCommitted.undo();
        final var rotAfterUndo = formAnim.track(rotGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1)
                .targetState()
                .orElseThrow();
        assertEquals(1.0f, rotAfterUndo.opacity().orElseThrow(), 1e-4f);
        assertEquals(0.0f, rotAfterUndo.rotation().orElseThrow().angle(), 1e-4f);
        assertEquals(1.0f, rotAfterUndo.rotation().orElseThrow().scale(), 1e-4f);
        assertFalse(rotAfterUndo.rotation().orElseThrow().reflectedX());

        editMode.lastCommitted.redo();
        final var rotMid = formAnim.interpolatedFormState(
                        rotGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 5)
                .orElseThrow();
        assertEquals(0.8f, rotMid.opacity().orElseThrow(), 1e-4f);
        final var rotPose = rotMid.rotation().orElseThrow();
        assertEquals(15.0f, rotPose.angle(), 1e-4f);
        assertEquals(6.0f, rotPose.originX(), 1e-4f);
        assertEquals(-4.0f, rotPose.originY(), 1e-4f);
        assertEquals(1.25f, rotPose.scale(), 1e-4f);

        // 4. ArtPath (ArtPathFormObject): artPathPoints + drawable channels
        formAnim.createKeyframe(artPathGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 0, false);
        formAnim.createKeyframe(artPathGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10, false);
        final int undoBeforePath = editMode.began;
        formAnim.updateKeyframe(
                artPathGuid,
                dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                10,
                dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                        .drawOrder(620)
                        .artPathPoints(List.of(
                                new dev.turboism.sdk.cubism.model.ArtPathPoint(
                                        java.util.Optional.of("ap-1"),
                                        new dev.turboism.sdk.cubism.model.Point2(4.0f, 6.0f),
                                        6.0f,
                                        0.6f,
                                        new dev.turboism.sdk.cubism.model.Color(0.8f, 0.4f, 0.2f, 1.0f),
                                        true),
                                new dev.turboism.sdk.cubism.model.ArtPathPoint(
                                        java.util.Optional.of("ap-2"),
                                        new dev.turboism.sdk.cubism.model.Point2(40.0f, 10.0f),
                                        8.0f,
                                        0.8f,
                                        new dev.turboism.sdk.cubism.model.Color(0.6f, 0.6f, 0.6f, 1.0f),
                                        false)))
                        .build());
        assertEquals(undoBeforePath + 1, editMode.began);
        assertEquals(undoBeforePath + 1, editMode.ended);

        editMode.lastCommitted.undo();
        final var pathAfterUndo = formAnim.track(artPathGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL)
                .orElseThrow()
                .keyframes()
                .get(1)
                .targetState()
                .orElseThrow();
        assertEquals(java.util.Optional.of(500), pathAfterUndo.drawOrder());
        final var undoPts = pathAfterUndo.artPathPoints().orElseThrow();
        assertEquals(java.util.Optional.of("ap-1"), undoPts.get(0).pointId());
        assertEquals(0.0f, undoPts.get(0).position().x(), 1e-4f);
        assertEquals(2.0f, undoPts.get(0).width(), 1e-4f);
        assertFalse(undoPts.get(0).corner());

        editMode.lastCommitted.redo();
        final var pathMid = formAnim.interpolatedFormState(
                        artPathGuid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 5)
                .orElseThrow();
        assertEquals(java.util.Optional.of(560), pathMid.drawOrder());
        final var midPts = pathMid.artPathPoints().orElseThrow();
        assertEquals(2, midPts.size());
        assertEquals(java.util.Optional.of("ap-1"), midPts.get(0).pointId());
        assertEquals(java.util.Optional.of("ap-2"), midPts.get(1).pointId());
        assertEquals(2.0f, midPts.get(0).position().x(), 1e-4f);
        assertEquals(3.0f, midPts.get(0).position().y(), 1e-4f);
        assertEquals(4.0f, midPts.get(0).width(), 1e-4f);
        assertEquals(0.8f, midPts.get(0).opacity(), 1e-4f);

        // 5. Pre-transaction compatibility validation rejects incompatible channels before opening Undo
        final int undoBeforeRejections = editMode.began;
        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.updateKeyframe(
                        rotGuid,
                        dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                        10,
                        dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                                .drawOrder(500)
                                .build()));
        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.updateKeyframe(
                        artMeshGuid,
                        dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                        10,
                        dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                                .rotation(new dev.turboism.sdk.cubism.model.RotationDeformerForm(
                                        10.0f, 0.0f, 0.0f, 1.0f, false, false))
                                .build()));
        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.updateKeyframe(
                        warpGuid,
                        dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL,
                        10,
                        dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                                .artPathPoints(List.of(dev.turboism.sdk.cubism.model.ArtPathPoint.of(1.0f, 2.0f)))
                                .build()));
        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.updateKeyframe(
                        artPathGuid,
                        dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                        10,
                        dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                                .artPathPoints(List.of(dev.turboism.sdk.cubism.model.ArtPathPoint.of(1.0f, 2.0f)))
                                .build()));
        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.updateKeyframe(
                        artPathGuid,
                        dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                        10,
                        dev.turboism.sdk.cubism.model.AnimationFormPatch.builder()
                                .points(List.of(
                                        new dev.turboism.sdk.cubism.model.AnimationFormPoint(99.0, 99.0),
                                        new dev.turboism.sdk.cubism.model.AnimationFormPoint(40.0, 10.0)))
                                .artPathPoints(List.of(
                                        dev.turboism.sdk.cubism.model.ArtPathPoint.of(4.0f, 6.0f),
                                        dev.turboism.sdk.cubism.model.ArtPathPoint.of(40.0f, 10.0f)))
                                .build()));
        assertThrows(
                IllegalArgumentException.class,
                () -> formAnim.updateKeyframe(
                        artMeshGuid,
                        dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                        10,
                        dev.turboism.sdk.cubism.model.AnimationFormPatch.ofPoints(
                                List.of(new dev.turboism.sdk.cubism.model.AnimationFormPoint(1.0, 2.0)))));
        assertEquals(undoBeforeRejections, editMode.began);
    }

    @Test
    void formAnimationReadObjectSnapshotsUsesSingleEdtDispatchAndSingleInterpolationPerTrack() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var rootTrack =
                (GroupTrack) sceneDocument(fixture, 0).sceneSource().rootTrack();
        final var formAnimSet = ((ModelTrack) rootTrack.childTracks().get(0)).formAnimationSet();

        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.02"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final var formAnim = scene.tracks().get(0).formAnimation().orElseThrow();

        final int globalCount = 5;
        final int localCount = 3;
        for (int i = 0; i < globalCount; i++) {
            final String guid = String.format("00000000-0000-0000-0000-0000000010%02d", i);
            formAnim.createKeyframe(guid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 0, false);
            formAnim.createKeyframe(guid, dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL, 10, false);
            formAnim.updateKeyframePoints(
                    guid,
                    dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL,
                    10,
                    List.of(
                            new dev.turboism.sdk.cubism.model.AnimationFormPoint(10.0 + i, 20.0 + i),
                            new dev.turboism.sdk.cubism.model.AnimationFormPoint(30.0 + i, 40.0 + i)));
        }
        for (int i = 0; i < localCount; i++) {
            final String guid = String.format("00000000-0000-0000-0000-0000000020%02d", i);
            formAnim.createKeyframe(guid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL, 0, false);
            formAnim.createKeyframe(guid, dev.turboism.sdk.cubism.model.AnimationFormScope.LOCAL, 10, false);
        }

        // Reset counters before batch snapshot read from a non-EDT thread
        formAnimSet.formMapCalls = 0;
        formAnimSet.formMapOnEdtCalls = 0;
        formAnimSet.globalFormMap.values().forEach(kf -> kf.interpolatedFormCalls = 0);
        formAnimSet.localFormMap.values().forEach(kf -> kf.interpolatedFormCalls = 0);

        final var snapshots = formAnim.readObjectSnapshots(
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.of(5));
        assertEquals(globalCount + localCount, snapshots.size());
        // Single pass per scope (1 GLOBAL + 1 LOCAL), zero O(N^2) findKeyForms rescans, all on EDT
        assertEquals(2, formAnimSet.formMapCalls);
        assertEquals(2, formAnimSet.formMapOnEdtCalls);
        for (FormKeyForms keyForms : formAnimSet.globalFormMap.values()) {
            assertEquals(1, keyForms.interpolatedFormCalls);
        }
        for (FormKeyForms keyForms : formAnimSet.localFormMap.values()) {
            assertEquals(1, keyForms.interpolatedFormCalls);
        }
        for (var snapshot : snapshots) {
            assertTrue(snapshot.timeRemappingAttribute().isPresent());
            assertTrue(snapshot.interpolatedFormState().isPresent());
            assertEquals(
                    2, snapshot.interpolatedFormState().orElseThrow().points().size());
        }

        // Scope + objectGuid filter touches only the requested scope map once and interpolates only the matched track
        formAnimSet.formMapCalls = 0;
        formAnimSet.formMapOnEdtCalls = 0;
        formAnimSet.globalFormMap.values().forEach(kf -> kf.interpolatedFormCalls = 0);
        formAnimSet.localFormMap.values().forEach(kf -> kf.interpolatedFormCalls = 0);

        final String targetGuid = "00000000-0000-0000-0000-000000001002";
        final var filtered = formAnim.readObjectSnapshots(
                java.util.Optional.of(dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL),
                java.util.Optional.of(targetGuid),
                java.util.Optional.of(5));
        assertEquals(1, filtered.size());
        assertEquals(targetGuid, filtered.get(0).track().objectGuid());
        assertEquals(1, formAnimSet.formMapCalls);
        assertEquals(1, formAnimSet.formMapOnEdtCalls);
        assertEquals(
                1,
                formAnimSet.globalFormMap.values().stream()
                        .mapToInt(kf -> kf.interpolatedFormCalls)
                        .sum());
        assertEquals(
                0,
                formAnimSet.localFormMap.values().stream()
                        .mapToInt(kf -> kf.interpolatedFormCalls)
                        .sum());
        // Midpoint at frame 5 between (0, 0) and (12, 22) is (6, 11)
        assertEquals(
                6.0,
                filtered.get(0)
                        .interpolatedFormState()
                        .orElseThrow()
                        .points()
                        .get(0)
                        .x(),
                1e-4);
        assertEquals(
                11.0,
                filtered.get(0)
                        .interpolatedFormState()
                        .orElseThrow()
                        .points()
                        .get(0)
                        .y(),
                1e-4);

        // Without sampleFrame, zero interpolations occur
        formAnimSet.formMapCalls = 0;
        formAnimSet.globalFormMap.values().forEach(kf -> kf.interpolatedFormCalls = 0);
        final var noSample = formAnim.readObjectSnapshots(
                java.util.Optional.of(dev.turboism.sdk.cubism.model.AnimationFormScope.GLOBAL),
                java.util.Optional.empty(),
                java.util.Optional.empty());
        assertEquals(globalCount, noSample.size());
        assertEquals(1, formAnimSet.formMapCalls);
        assertEquals(
                0,
                formAnimSet.globalFormMap.values().stream()
                        .mapToInt(kf -> kf.interpolatedFormCalls)
                        .sum());
        assertTrue(noSample.stream().allMatch(s -> s.interpolatedFormState().isEmpty()));
    }

    @Test
    void clampUnitIfNearBoundaryBehavior() {
        final float eps =
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.UNIT_CLAMP_EPSILON;
        assertEquals(
                0.0f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(0.0f));
        assertEquals(
                0.5f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(0.5f));
        assertEquals(
                1.0f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(1.0f));
        assertEquals(
                0.0f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(
                        -eps * 0.5f));
        assertEquals(
                -eps,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(-eps));
        assertEquals(
                -1e-4f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(-1e-4f));
        assertEquals(
                1.0f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(
                        1.0f + eps * 0.5f));
        assertEquals(
                1.0f + eps,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(
                        1.0f + eps));
        assertEquals(
                1.001f,
                dev.turboism.adapter.cubism.editor.timeline.ProjectedFormAnimationTestBridge.clampUnitIfNear(1.001f));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.05"})
    void readsAndWritesNestedSceneTrackSettingsWithUndo(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver(version), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);
        final SceneTrack hostSceneTrack = (SceneTrack)
                ((GroupTrack) document.sceneSource().rootTrack()).childTracks().get(2);
        hostSceneTrack.resourceSceneStartFrame = 10;
        hostSceneTrack.resourceSceneEndFrame = 109;
        hostSceneTrack.resourceSceneDuration = 100;
        hostSceneTrack.timeRemapRangeMin = 0.0;
        hostSceneTrack.timeRemapRangeMax = 100.0;
        hostSceneTrack.resourceSceneSize = new CSize(800, 600);

        final var sceneTrack = scene.tracks().get(2);
        assertEquals(AnimationTrackKind.SCENE, sceneTrack.kind());
        final var settings = sceneTrack.sceneTrackSettings().orElseThrow();
        assertFalse(settings.workAreaReferenced());
        assertFalse(settings.timeRemapped());
        assertEquals(10, settings.resourceSceneStartFrame());
        assertEquals(109, settings.resourceSceneEndFrame());
        assertEquals(100, settings.resourceSceneDuration());
        assertEquals(0.0, settings.timeRemapRangeMin());
        assertEquals(100.0, settings.timeRemapRangeMax());
        assertEquals(
                new dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings.SceneSize(800, 600),
                settings.resourceSceneSize());
        assertTrue(settings.timeRemapAttributeId().isEmpty());

        // non-scene tracks expose no nested scene settings and reject scene writes
        final var modelTrack = scene.tracks().get(0);
        assertTrue(modelTrack.sceneTrackSettings().isEmpty());
        assertThrows(IllegalStateException.class, () -> modelTrack.setWorkAreaReferenced(true));
        assertThrows(IllegalStateException.class, () -> modelTrack.setTimeRemapped(true));

        final int undoBeforeWorkArea = document.editMode.began;
        sceneTrack.setWorkAreaReferenced(true);
        assertEquals(undoBeforeWorkArea + 1, document.editMode.began);
        assertTrue(sceneTrack.sceneTrackSettings().orElseThrow().workAreaReferenced());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(sceneTrack.sceneTrackSettings().orElseThrow().workAreaReferenced());
        document.currentEditMode().lastCommitted.redo();
        assertTrue(sceneTrack.sceneTrackSettings().orElseThrow().workAreaReferenced());

        final int undoBeforeRemap = document.editMode.began;
        sceneTrack.setTimeRemapped(true);
        assertEquals(undoBeforeRemap + 1, document.editMode.began);
        final var remappedSettings = sceneTrack.sceneTrackSettings().orElseThrow();
        assertTrue(remappedSettings.timeRemapped());
        assertEquals("sceneFrameNo", remappedSettings.timeRemapAttributeId().orElseThrow());

        // The remapping curve projects as a standard FLOAT attribute on a fresh track read
        final var refreshedTrack =
                model.animationDocuments().get(0).scenes().get(0).tracks().get(2);
        final AnimationAttribute remapAttribute = refreshedTrack.attributes().stream()
                .filter(attribute -> "sceneFrameNo".equals(attribute.id()))
                .findFirst()
                .orElseThrow();
        assertEquals(AnimationAttributeKind.FLOAT, remapAttribute.kind());
        final int undoBeforeRemapKeyframe = document.editMode.began;
        remapAttribute.setKeyframe(12, 42.0);
        assertEquals(undoBeforeRemapKeyframe + 1, document.editMode.began);
        assertTrue(model.animationDocuments().get(0).scenes().get(0).tracks().get(2).attributes().stream()
                .filter(attribute -> "sceneFrameNo".equals(attribute.id()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .anyMatch(keyframe -> keyframe.frame() == 12
                        && keyframe.value().isPresent()
                        && Math.abs(keyframe.value().getAsDouble() - 42.0) < 1e-4));

        sceneTrack.setTimeRemapped(false);
        assertFalse(sceneTrack.sceneTrackSettings().orElseThrow().timeRemapped());
        assertTrue(sceneTrack
                .sceneTrackSettings()
                .orElseThrow()
                .timeRemapAttributeId()
                .isEmpty());
        assertEquals(
                0,
                model.animationDocuments()
                        .get(0)
                        .scenes()
                        .get(0)
                        .tracks()
                        .get(2)
                        .attributes()
                        .size());
        document.currentEditMode().lastCommitted.undo();
        assertTrue(sceneTrack.sceneTrackSettings().orElseThrow().timeRemapped());
    }

    @Test
    void sceneReferenceBindingKeepsOrResetsEffectsPerResetEffectsFlag() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);
        final SceneTrack hostSceneTrack = (SceneTrack)
                ((GroupTrack) document.sceneSource().rootTrack()).childTracks().get(2);
        final var sceneTrack = scene.tracks().get(2);

        sceneTrack.setTimeRemapped(true);
        assertTrue(hostSceneTrack.isTimeRemapped());

        // resetEffects=false replaces the reference and keeps the time remapping curves
        sceneTrack.bindAsset(dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofScene("scene-guid-2", false));
        assertEquals("scene-guid-2", sceneTrack.linkedSceneGuid().orElseThrow());
        assertFalse(hostSceneTrack.lastResetEffects);
        assertTrue(hostSceneTrack.isTimeRemapped());

        // The single-argument factory keeps the historical behavior of resetting effects
        assertTrue(dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofScene("scene-guid-2")
                .resetEffects());
        sceneTrack.bindAsset(dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofScene("scene-guid-2"));
        assertTrue(hostSceneTrack.lastResetEffects);
        assertFalse(hostSceneTrack.isTimeRemapped());

        // Dangling and self-referencing targets are rejected before the host write
        assertThrows(
                IllegalArgumentException.class,
                () -> sceneTrack.bindAsset(
                        dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofScene("scene-guid-missing")));
        assertThrows(
                IllegalArgumentException.class,
                () -> sceneTrack.bindAsset(
                        dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofScene("scene-guid-1")));
        assertEquals("scene-guid-2", sceneTrack.linkedSceneGuid().orElseThrow());
    }

    @Test
    void trackAssetBindingBindsTextSceneAndGrantedFile(
            @org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir) throws Exception {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.2.00"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);

        final var textTrack = scene.addTrack(
                AnimationTrackKind.TEXT,
                "Caption",
                dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofText("Hello Cubism"));
        assertEquals("Hello Cubism", textTrack.textContent().orElseThrow());
        textTrack.bindAsset(dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofText("Updated Caption"));
        final var refreshedText = model.animationDocuments().get(0).scenes().get(0).tracks().stream()
                .filter(t -> t.guid().equals(textTrack.guid()))
                .findFirst()
                .orElseThrow();
        assertEquals("Updated Caption", refreshedText.textContent().orElseThrow());

        final var sceneTrack = scene.addTrack(
                AnimationTrackKind.SCENE,
                "Nested",
                dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofScene("scene-guid-2"));
        assertEquals("scene-guid-2", sceneTrack.linkedSceneGuid().orElseThrow());

        final java.nio.file.Path wavFile = tempDir.resolve("voice.wav");
        java.nio.file.Files.writeString(wavFile, "RIFF");
        final var scope = new dev.turboism.sdk.plugin.DisposableScope();
        final var scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1, 32, ignored -> {}, java.time.Clock.systemUTC()),
                ignored -> {});
        try {
            final var fileService = new dev.turboism.userfile.RuntimeUserFileAccessService(
                    "test.plugin",
                    java.util.Set.of(
                            dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                            dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ),
                    dev.turboism.userfile.UserFileGrantSource.fixedSelection(wavFile),
                    new dev.turboism.task.RuntimePluginTaskScheduler("test.plugin", scheduler, scope),
                    scope);
            final var readHandle = fileService
                    .request(new dev.turboism.sdk.ui.UserFileRequest(
                            "voice",
                            "Voice",
                            List.of("wav"),
                            dev.turboism.sdk.ui.UserFileMode.READ,
                            dev.turboism.sdk.ui.UserFileLifetime.UNTIL_DISABLE))
                    .toCompletableFuture()
                    .get(2, java.util.concurrent.TimeUnit.SECONDS)
                    .handle()
                    .orElseThrow();
            final var fileBinding = dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(readHandle);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> scene.addTrack(AnimationTrackKind.SOUND, "Voice", fileBinding));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.withCallerPlugin(
                            "other.plugin", () -> scene.addTrack(AnimationTrackKind.SOUND, "Voice", fileBinding)));
            final var soundTrack = dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test.plugin", () -> scene.addTrack(AnimationTrackKind.SOUND, "Voice", fileBinding));
            assertEquals(AnimationTrackKind.SOUND, soundTrack.kind());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.runWithCallerPlugin(
                            "test.plugin",
                            () -> soundTrack.bindAsset(
                                    dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofText("bad"))));
            readHandle.revoke();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.runWithCallerPlugin(
                            "test.plugin", () -> soundTrack.bindAsset(fileBinding)));
        } finally {
            scope.close();
        }
    }

    @Test
    void initializesNonModelTracksNativelyAndPreservesEffectsOnSubsequentBind(
            @org.junit.jupiter.api.io.TempDir final java.nio.file.Path tempDir) throws Exception {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final GroupTrack root =
                (GroupTrack) sceneDocument(fixture, 0).sceneSource().rootTrack();

        // 1. Unbound creation of IMAGE, SOUND, TEXT, GUIDE_IMAGE establishes default effects & positive duration.
        final var unboundImage = scene.addTrack(AnimationTrackKind.IMAGE, "Unbound Image");
        final var unboundSound = scene.addTrack(AnimationTrackKind.SOUND, "Unbound Sound");
        final var unboundText = scene.addTrack(AnimationTrackKind.TEXT, "Unbound Text");
        final var unboundGuide = scene.addTrack(AnimationTrackKind.GUIDE_IMAGE, "Unbound Guide");

        final ImageTrack hostUnboundImage = (ImageTrack) findChildByGuid(root, unboundImage.guid());
        final SoundTrack hostUnboundSound = (SoundTrack) findChildByGuid(root, unboundSound.guid());
        final TextTrack hostUnboundText = (TextTrack) findChildByGuid(root, unboundText.guid());
        final GuideImageTrack hostUnboundGuide = (GuideImageTrack) findChildByGuid(root, unboundGuide.guid());

        assertNotNull(hostUnboundImage.sceneSource);
        assertNotNull(hostUnboundImage.visualEffect());
        assertTrue(hostUnboundImage.duration() > 0);

        assertNotNull(hostUnboundSound.sceneSource);
        assertNotNull(hostUnboundSound.soundEffect());
        assertTrue(hostUnboundSound.duration() > 0);

        assertNotNull(hostUnboundText.sceneSource);
        assertNotNull(hostUnboundText.textLayer());
        assertNotNull(hostUnboundText.visualEffect());
        assertTrue(hostUnboundText.setLayoutCalled);
        assertTrue(hostUnboundText.duration() > 0);
        hostUnboundText.simulateCreateTrackInstance();

        assertNotNull(hostUnboundGuide.sceneSource);
        assertNotNull(hostUnboundGuide.visualEffect());
        assertNotNull(hostUnboundGuide.guideImageEffect());
        assertNotNull(hostUnboundGuide.resource);
        assertTrue(hostUnboundGuide.duration() > 0);
        hostUnboundGuide.simulateReinit();

        // 2. Bound creation calls native setImage / setMovie / setGuideImages / setLayout,
        // and subsequent bindAsset preserves existing effects (uses replaceResource / setText).
        final java.nio.file.Path img1 = tempDir.resolve("a.png");
        final java.nio.file.Path img2 = tempDir.resolve("b.png");
        final java.nio.file.Path wav1 = tempDir.resolve("a.wav");
        final java.nio.file.Path wav2 = tempDir.resolve("b.wav");
        java.nio.file.Files.writeString(img1, "PNG1");
        java.nio.file.Files.writeString(img2, "PNG2");
        java.nio.file.Files.writeString(wav1, "RIFF1");
        java.nio.file.Files.writeString(wav2, "RIFF2");

        final var scope = new dev.turboism.sdk.plugin.DisposableScope();
        final var scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1, 32, ignored -> {}, java.time.Clock.systemUTC()),
                ignored -> {});
        try {
            final var img1Handle = requestReadGrant(scope, scheduler, img1, "png");
            final var img2Handle = requestReadGrant(scope, scheduler, img2, "png");
            final var wav1Handle = requestReadGrant(scope, scheduler, wav1, "wav");
            final var wav2Handle = requestReadGrant(scope, scheduler, wav2, "wav");

            final var boundImage = dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test.plugin",
                    () -> scene.addTrack(
                            AnimationTrackKind.IMAGE,
                            "Bound Image",
                            dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(img1Handle)));
            final ImageTrack hostBoundImage = (ImageTrack) findChildByGuid(root, boundImage.guid());
            assertTrue(hostBoundImage.setImageCalled);
            assertFalse(hostBoundImage.replaceResourceCalled);
            final VisualDefaultEffect initialImageEffect = hostBoundImage.visualEffect();
            assertNotNull(initialImageEffect);

            dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.runWithCallerPlugin(
                    "test.plugin",
                    () -> boundImage.bindAsset(
                            dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(img2Handle)));
            assertTrue(hostBoundImage.replaceResourceCalled);
            assertEquals(initialImageEffect, hostBoundImage.visualEffect());
            assertEquals(img2.toFile(), hostBoundImage.resource.file);

            final var boundSound = dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test.plugin",
                    () -> scene.addTrack(
                            AnimationTrackKind.SOUND,
                            "Bound Sound",
                            dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(wav1Handle)));
            final SoundTrack hostBoundSound = (SoundTrack) findChildByGuid(root, boundSound.guid());
            assertTrue(hostBoundSound.setMovieCalled);
            assertFalse(hostBoundSound.replaceResourceCalled);
            final SoundDefaultEffect initialSoundEffect = hostBoundSound.soundEffect();
            assertNotNull(initialSoundEffect);
            assertEquals(75, hostBoundSound.duration());

            hostBoundSound.resourceDurationFrames = 140;
            dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.runWithCallerPlugin(
                    "test.plugin",
                    () -> boundSound.bindAsset(
                            dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(wav2Handle)));
            assertTrue(hostBoundSound.replaceResourceCalled);
            assertEquals(initialSoundEffect, hostBoundSound.soundEffect());
            assertEquals(140, hostBoundSound.duration());

            final var boundGuide = dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.withCallerPlugin(
                    "test.plugin",
                    () -> scene.addTrack(
                            AnimationTrackKind.GUIDE_IMAGE,
                            "Bound Guide",
                            dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(img1Handle)));
            final GuideImageTrack hostBoundGuide = (GuideImageTrack) findChildByGuid(root, boundGuide.guid());
            assertTrue(hostBoundGuide.setGuideImagesCalled);
            assertNotNull(hostBoundGuide.visualEffect());
            assertNotNull(hostBoundGuide.guideImageEffect());
            hostBoundGuide.simulateReinit();
            final VisualDefaultEffect initialGuideVisual = hostBoundGuide.visualEffect();

            dev.turboism.adapter.cubism.permission.EditorTrackAssetGrantBridge.runWithCallerPlugin(
                    "test.plugin",
                    () -> boundGuide.bindAsset(
                            dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofFile(img2Handle)));
            assertTrue(hostBoundGuide.replaceResourceCalled);
            assertEquals(initialGuideVisual, hostBoundGuide.visualEffect());
            assertEquals(img2.toFile(), hostBoundGuide.resource.file);
        } finally {
            scope.close();
        }
    }

    @Test
    void readsAndWritesAllElevenTextStylePropertiesInSingleUndoStepWithFontSizeOrdering() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final GroupTrack root =
                (GroupTrack) sceneDocument(fixture, 0).sceneSource().rootTrack();

        final var initialStyle = new dev.turboism.sdk.cubism.model.AnimationTextStyle(
                "SansSerif",
                dev.turboism.sdk.cubism.model.AnimationTextStyle.FONT_STYLE_BOLD,
                32.0F,
                new dev.turboism.sdk.cubism.model.Color(1.0F, 0.5F, 0.0F, 1.0F),
                new dev.turboism.sdk.cubism.model.Color(0.0F, 0.25F, 0.75F, 0.5F),
                3.0F,
                125.0F,
                true,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.TextAlignment.ALIGN_CENTER,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.CAP_ROUND,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.JOIN_ROUND,
                10.0F);

        final var textTrack = scene.addTrack(
                AnimationTrackKind.TEXT,
                "Styled Caption",
                dev.turboism.sdk.cubism.model.AnimationTrackAssetBinding.ofText("Hello", initialStyle));
        final TextTrack hostTextTrack = (TextTrack) findChildByGuid(root, textTrack.guid());
        hostTextTrack.simulateCreateTrackInstance();

        // Verify setFontSize was called BEFORE setFont so derived font has the new size.
        final int fontSizeIdx = hostTextTrack.textLayer().callOrder.indexOf("setFontSize");
        final int fontIdx = hostTextTrack.textLayer().callOrder.indexOf("setFont");
        assertTrue(fontSizeIdx >= 0 && fontIdx > fontSizeIdx);
        assertEquals(32.0F, hostTextTrack.textLayer().font().getSize2D(), 0.001F);

        final var readInitial = textTrack.textStyle().orElseThrow();
        assertEquals("SansSerif", readInitial.fontName());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTextStyle.FONT_STYLE_BOLD, readInitial.fontStyle());
        assertEquals(32.0F, readInitial.fontSize(), 0.001F);
        assertEquals(1.0F, readInitial.fillColor().red(), 1.0F / 255.0F);
        assertEquals(0.5F, readInitial.fillColor().green(), 1.0F / 255.0F);
        assertEquals(0.0F, readInitial.fillColor().blue(), 1.0F / 255.0F);
        assertEquals(1.0F, readInitial.fillColor().alpha(), 1.0F / 255.0F);
        assertEquals(0.0F, readInitial.strokeColor().red(), 1.0F / 255.0F);
        assertEquals(0.25F, readInitial.strokeColor().green(), 1.0F / 255.0F);
        assertEquals(0.75F, readInitial.strokeColor().blue(), 1.0F / 255.0F);
        assertEquals(0.5F, readInitial.strokeColor().alpha(), 1.0F / 255.0F);
        assertEquals(3.0F, readInitial.strokeWidth(), 0.001F);
        assertEquals(125.0F, readInitial.lineFeed(), 0.001F);
        assertTrue(readInitial.verticalLine());
        assertEquals(
                dev.turboism.sdk.cubism.model.AnimationTextStyle.TextAlignment.ALIGN_CENTER, readInitial.textAlign());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTextStyle.CAP_ROUND, readInitial.cap());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTextStyle.JOIN_ROUND, readInitial.join());
        assertEquals(10.0F, readInitial.miterLimit(), 0.001F);

        // Update all 11 properties in a single Undo step via setTextStyle.
        final SceneDocument sceneDoc = sceneDocument(fixture, 0);
        final int undoEntriesBefore = sceneDoc.editMode.began;
        final var updatedStyle = new dev.turboism.sdk.cubism.model.AnimationTextStyle(
                "Monospaced",
                dev.turboism.sdk.cubism.model.AnimationTextStyle.FONT_STYLE_ITALIC,
                48.0F,
                new dev.turboism.sdk.cubism.model.Color(0.2F, 0.4F, 0.6F, 0.8F),
                new dev.turboism.sdk.cubism.model.Color(0.9F, 0.8F, 0.7F, 1.0F),
                5.5F,
                140.0F,
                false,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.TextAlignment.ALIGN_RIGHT_OR_BOTTOM,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.CAP_SQUARE,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.JOIN_BEVEL,
                dev.turboism.sdk.cubism.model.AnimationTextStyle.DEFAULT_MITER_LIMIT);
        hostTextTrack.textLayer().callOrder.clear();
        textTrack.setTextStyle(updatedStyle);

        assertEquals(undoEntriesBefore + 1, sceneDoc.editMode.began);
        assertEquals(List.of("setFontSize", "setFont"), hostTextTrack.textLayer().callOrder);
        assertTrue(hostTextTrack.textLayer().dirty);
        assertTrue(hostTextTrack.dirty);

        final var readUpdated = textTrack.textStyle().orElseThrow();
        assertEquals("Monospaced", readUpdated.fontName());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTextStyle.FONT_STYLE_ITALIC, readUpdated.fontStyle());
        assertEquals(48.0F, readUpdated.fontSize(), 0.001F);
        assertEquals(5.5F, readUpdated.strokeWidth(), 0.001F);
        assertEquals(140.0F, readUpdated.lineFeed(), 0.001F);
        assertFalse(readUpdated.verticalLine());
        assertEquals(
                dev.turboism.sdk.cubism.model.AnimationTextStyle.TextAlignment.ALIGN_RIGHT_OR_BOTTOM,
                readUpdated.textAlign());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTextStyle.CAP_SQUARE, readUpdated.cap());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTextStyle.JOIN_BEVEL, readUpdated.join());
        assertEquals(-1.0F, readUpdated.miterLimit(), 0.001F);

        // Single Undo rolls back all 11 style properties.
        sceneDoc.currentEditMode().lastCommitted.undo();
        final var afterUndo = textTrack.textStyle().orElseThrow();
        assertEquals("SansSerif", afterUndo.fontName());
        assertEquals(32.0F, afterUndo.fontSize(), 0.001F);
        assertTrue(afterUndo.verticalLine());

        // Non-TEXT tracks return Optional.empty() and reject setTextStyle.
        final var modelTrack = scene.tracks().get(0);
        assertTrue(modelTrack.textStyle().isEmpty());
        assertThrows(IllegalStateException.class, () -> modelTrack.setTextStyle(updatedStyle));
    }

    @Test
    void readsAndWritesTrackGuideAndBezierForceFixSmoothHandleWithUndoAndPreservation() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneDocument sceneDoc = sceneDocument(fixture, 0);

        // 1. Track guide read / write / Undo
        final var modelTrack = scene.tracks().get(0);
        assertFalse(modelTrack.guide());
        final int undoBeforeGuide = sceneDoc.editMode.began;
        modelTrack.setGuide(true);
        assertEquals(undoBeforeGuide + 1, sceneDoc.editMode.began);
        assertTrue(model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .guide());

        sceneDoc.currentEditMode().lastCommitted.undo();
        assertFalse(model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .guide());

        // 2. Keyframe forceFixSmoothHandle read / write / Undo
        final AnimationAttribute floatAttr = modelTrack.attributes().stream()
                .filter(a -> a.kind() == AnimationAttributeKind.FLOAT)
                .findFirst()
                .orElseThrow();
        final int targetFrame = 30;
        assertEquals(
                java.util.Optional.of(false),
                floatAttr.keyframes().stream()
                        .filter(k -> k.frame() == targetFrame)
                        .findFirst()
                        .orElseThrow()
                        .forceFixSmoothHandle());

        final int undoBeforeLock = sceneDoc.editMode.began;
        floatAttr.setForceFixSmoothHandle(targetFrame, true);
        assertEquals(undoBeforeLock + 1, sceneDoc.editMode.began);
        final AnimationAttribute refreshedAfterLock =
                model.animationDocuments().get(0).scenes().get(0).tracks().get(0).attributes().stream()
                        .filter(a -> a.guid().equals(floatAttr.guid()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                java.util.Optional.of(true),
                refreshedAfterLock.keyframes().stream()
                        .filter(k -> k.frame() == targetFrame)
                        .findFirst()
                        .orElseThrow()
                        .forceFixSmoothHandle());

        sceneDoc.currentEditMode().lastCommitted.undo();
        final AnimationAttribute refreshedAfterUndo =
                model.animationDocuments().get(0).scenes().get(0).tracks().get(0).attributes().stream()
                        .filter(a -> a.guid().equals(floatAttr.guid()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                java.util.Optional.of(false),
                refreshedAfterUndo.keyframes().stream()
                        .filter(k -> k.frame() == targetFrame)
                        .findFirst()
                        .orElseThrow()
                        .forceFixSmoothHandle());

        // 3. Error cases: missing frame, non-FLOAT attribute, read-only attribute
        assertThrows(IllegalArgumentException.class, () -> floatAttr.setForceFixSmoothHandle(9999, true));

        final AnimationAttribute nonFloatAttr = modelTrack.attributes().stream()
                .filter(a -> a.kind() != AnimationAttributeKind.FLOAT)
                .findFirst()
                .orElseThrow();
        assertTrue(nonFloatAttr.keyframes().get(0).forceFixSmoothHandle().isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> nonFloatAttr.setForceFixSmoothHandle(
                        nonFloatAttr.keyframes().get(0).frame(), true));

        floatAttr.setEditable(false);
        try {
            assertThrows(IllegalStateException.class, () -> floatAttr.setForceFixSmoothHandle(targetFrame, true));
        } finally {
            floatAttr.setEditable(true);
        }

        // 4. Preservation of forceFixSmoothHandle=true on a handle-less keyframe across transforms & template
        // Create a fresh keyframe at frame 10 with no handles, then set forceFixSmoothHandle=true
        floatAttr.setKeyframe(10, 0.25, AnimationCurveType.SMOOTH);
        floatAttr.setForceFixSmoothHandle(10, true);
        final AnimationKeyframe key10 = model
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .stream()
                .filter(a -> a.guid().equals(floatAttr.guid()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .filter(k -> k.frame() == 10)
                .findFirst()
                .orElseThrow();
        assertEquals(java.util.Optional.of(true), key10.forceFixSmoothHandle());

        // offsetKeyframes: 10 -> 15
        floatAttr.offsetKeyframes(5);
        final AnimationKeyframe key15 = model
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .stream()
                .filter(a -> a.guid().equals(floatAttr.guid()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .filter(k -> k.frame() == 15)
                .findFirst()
                .orElseThrow();
        assertEquals(java.util.Optional.of(true), key15.forceFixSmoothHandle());

        // scaleKeyframeTimes: 15 -> 20 (origin=10, factor=2.0)
        floatAttr.scaleKeyframeTimes(2.0, 10);
        final AnimationKeyframe key20 = model
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .stream()
                .filter(a -> a.guid().equals(floatAttr.guid()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .filter(k -> k.frame() == 20)
                .findFirst()
                .orElseThrow();
        assertEquals(java.util.Optional.of(true), key20.forceFixSmoothHandle());

        // quantizeKeyframes: 20 -> 24 (step=8)
        floatAttr.quantizeKeyframes(8);
        final AnimationKeyframe key24 = model
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .stream()
                .filter(a -> a.guid().equals(floatAttr.guid()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .filter(k -> k.frame() == 24)
                .findFirst()
                .orElseThrow();
        assertEquals(java.util.Optional.of(true), key24.forceFixSmoothHandle());

        // captureTemplate / applyTemplate
        final var template = scene.captureTemplate(modelTrack.guid(), 24, 24);
        assertEquals(
                java.util.Optional.of(true),
                template.rows().stream()
                        .filter(r -> r.attributeId().equals(floatAttr.id()))
                        .findFirst()
                        .orElseThrow()
                        .keyframes()
                        .get(0)
                        .forceFixSmoothHandle());
        scene.applyTemplate(template, modelTrack.guid(), 40, false);
        final AnimationKeyframe key40 = model
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .stream()
                .filter(a -> a.guid().equals(floatAttr.guid()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .filter(k -> k.frame() == 40)
                .findFirst()
                .orElseThrow();
        assertEquals(java.util.Optional.of(true), key40.forceFixSmoothHandle());
    }

    @Test
    void pointKeyframeCornerReadWriteUndoTransformCopyAndTemplatePreservation() {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var model = new EditorBackedCubismModelAccess(writeResolver("5.3.05"), "session-a").active();
        final AnimationScene scene = model.animationDocuments().get(0).scenes().get(0);
        final SceneDocument sceneDoc = sceneDocument(fixture, 0);
        final var modelTrack = scene.tracks().get(0);
        final var spriteTrack = scene.tracks().get(1).children().get(0);

        final AnimationAttribute pointAttr = spriteTrack.attributes().stream()
                .filter(a -> a.kind() == AnimationAttributeKind.POINT)
                .findFirst()
                .orElseThrow();
        final AnimationAttribute floatAttr = modelTrack.attributes().stream()
                .filter(a -> a.kind() == AnimationAttributeKind.FLOAT)
                .findFirst()
                .orElseThrow();
        final AnimationAttribute intAttr = modelTrack.attributes().stream()
                .filter(a -> a.kind() == AnimationAttributeKind.INTEGER)
                .findFirst()
                .orElseThrow();

        // 1. Read: POINT keyframes expose pointCorner(), scalar keyframes return Optional.empty()
        assertTrue(floatAttr.keyframes().get(0).pointCorner().isEmpty());
        assertTrue(intAttr.keyframes().get(0).pointCorner().isEmpty());
        final int initialFrame = pointAttr.keyframes().get(0).frame();
        assertEquals(java.util.Optional.of(false), pointAttr.keyframes().get(0).pointCorner());

        // 2. 4-arg setKeyframe(frame, x, y, true) writes point + corner + setDirty in 1 Undo step; Undo rolls back both
        final AttrPt rawPt = (AttrPt)
                ((GroupTrack) sceneDoc.sceneSource.rootTrack().childTracks().get(1))
                        .childTracks()
                        .get(0)
                        .effectManager
                        .effects
                        .get(0)
                        .attrList[0];
        final int dirtyBefore4Arg = rawPt.valueData.dirtyCalls;
        final int undoBefore4Arg = sceneDoc.editMode.began;
        pointAttr.setKeyframe(12, 3.5F, -4.25F, true);
        assertEquals(undoBefore4Arg + 1, sceneDoc.editMode.began);
        assertTrue(rawPt.valueData.dirtyCalls > dirtyBefore4Arg);

        final java.util.function.IntFunction<AnimationKeyframe> refreshedPointKey = frame -> model
                .animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(1)
                .children()
                .get(0)
                .attributes()
                .stream()
                .filter(a -> a.guid().equals(pointAttr.guid()))
                .findFirst()
                .orElseThrow()
                .keyframes()
                .stream()
                .filter(k -> k.frame() == frame)
                .findFirst()
                .orElseThrow();

        final AnimationKeyframe kf12 = refreshedPointKey.apply(12);
        assertEquals(java.util.Optional.of(true), kf12.pointCorner());
        assertEquals(3.5F, kf12.pointValue().orElseThrow().x());
        assertEquals(-4.25F, kf12.pointValue().orElseThrow().y());

        // 3-arg setKeyframe on existing frame preserves corner=true
        pointAttr.setKeyframe(12, 7.0F, 8.0F);
        final AnimationKeyframe kf12Updated = refreshedPointKey.apply(12);
        assertEquals(java.util.Optional.of(true), kf12Updated.pointCorner());
        assertEquals(7.0F, kf12Updated.pointValue().orElseThrow().x());

        // Undo 3-arg setKeyframe
        sceneDoc.currentEditMode().lastCommitted.undo();

        // 3. setPointCorner toggles corner + setDirty + Undo rolls back
        final int dirtyBeforeToggle = rawPt.valueData.dirtyCalls;
        final int undoBeforeToggle = sceneDoc.editMode.began;
        pointAttr.setPointCorner(initialFrame, true);
        assertEquals(undoBeforeToggle + 1, sceneDoc.editMode.began);
        assertTrue(rawPt.valueData.dirtyCalls > dirtyBeforeToggle);
        assertEquals(
                java.util.Optional.of(true),
                refreshedPointKey.apply(initialFrame).pointCorner());
        sceneDoc.currentEditMode().lastCommitted.undo();
        assertEquals(
                java.util.Optional.of(false),
                refreshedPointKey.apply(initialFrame).pointCorner());

        // 4. Error cases: missing frame, non-POINT attribute, read-only attribute
        assertThrows(IllegalArgumentException.class, () -> pointAttr.setPointCorner(9999, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> floatAttr.setPointCorner(floatAttr.keyframes().get(0).frame(), true));
        assertThrows(
                IllegalArgumentException.class,
                () -> intAttr.setPointCorner(intAttr.keyframes().get(0).frame(), true));
        pointAttr.setEditable(false);
        try {
            assertThrows(IllegalStateException.class, () -> pointAttr.setPointCorner(initialFrame, true));
        } finally {
            pointAttr.setEditable(true);
        }

        // 5. Transform & template preservation: setKeyframe(10, 1, 2, true), offset -> 15, scale -> 20, quantize -> 24,
        // template -> 40
        pointAttr.setKeyframe(10, 1.0F, 2.0F, true);
        pointAttr.offsetKeyframes(5);
        assertEquals(java.util.Optional.of(true), refreshedPointKey.apply(15).pointCorner());

        pointAttr.scaleKeyframeTimes(2.0, 10);
        assertEquals(java.util.Optional.of(true), refreshedPointKey.apply(20).pointCorner());

        pointAttr.quantizeKeyframes(8);
        assertEquals(java.util.Optional.of(true), refreshedPointKey.apply(24).pointCorner());

        final var template = scene.captureTemplate(spriteTrack.guid(), 24, 24);
        assertEquals(
                java.util.Optional.of(true),
                template.rows().stream()
                        .filter(r -> r.attributeId().equals(pointAttr.id()))
                        .findFirst()
                        .orElseThrow()
                        .keyframes()
                        .get(0)
                        .pointCorner());

        scene.applyTemplate(template, spriteTrack.guid(), 40, false);
        assertEquals(java.util.Optional.of(true), refreshedPointKey.apply(40).pointCorner());
    }

    private static TrackSource findChildByGuid(final GroupTrack root, final String guid) {
        return root.childTracks().stream()
                .filter(t -> t.guid().value().equals(guid))
                .findFirst()
                .orElseThrow();
    }

    private static dev.turboism.sdk.ui.UserFileHandle requestReadGrant(
            final dev.turboism.sdk.plugin.DisposableScope scope,
            final dev.turboism.core.runtime.RuntimeScheduler scheduler,
            final java.nio.file.Path file,
            final String extension)
            throws Exception {
        final var fileService = new dev.turboism.userfile.RuntimeUserFileAccessService(
                "test.plugin",
                java.util.Set.of(
                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST,
                        dev.turboism.sdk.permission.PermissionIds.TURBOISM_FILE_READ),
                dev.turboism.userfile.UserFileGrantSource.fixedSelection(file),
                new dev.turboism.task.RuntimePluginTaskScheduler("test.plugin", scheduler, scope),
                scope);
        return fileService
                .request(new dev.turboism.sdk.ui.UserFileRequest(
                        extension,
                        extension,
                        List.of(extension),
                        dev.turboism.sdk.ui.UserFileMode.READ,
                        dev.turboism.sdk.ui.UserFileLifetime.UNTIL_DISABLE))
                .toCompletableFuture()
                .get(2, java.util.concurrent.TimeUnit.SECONDS)
                .handle()
                .orElseThrow();
    }

    private static AnimationAttribute scene1Parameter(final dev.turboism.sdk.cubism.model.CubismModel model) {
        // FLOAT attribute "Angle X" on Scene 1's model track.
        return model.animationDocuments()
                .get(0)
                .scenes()
                .get(0)
                .tracks()
                .get(0)
                .attributes()
                .get(0);
    }

    private static SceneDocument sceneDocument(final Fixture fixture, final int index) {
        return Host.instance().currentProject().animation().sceneDocs().get(index);
    }

    private static Attr hostAttribute(final Fixture fixture, final int sceneIndex) {
        final GroupTrack root =
                (GroupTrack) sceneDocument(fixture, sceneIndex).sceneSource().rootTrack();
        final ModelTrack modelTrack = (ModelTrack) root.childTracks().get(0);
        return modelTrack.effectManager().effectList()[0].attrList()[0];
    }

    private static List<Integer> frames(final AnimationAttribute attribute) {
        final List<Integer> frames = new ArrayList<>();
        for (var keyframe : attribute.keyframes()) {
            frames.add(keyframe.frame());
        }
        return frames;
    }

    private static VerifiedMemberResolver writeResolver(final String version) {
        return writeResolverWithout(version, null);
    }

    private static VerifiedMemberResolver writeResolverWithout(final String version, final String excludedCapability) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorPhysicsReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorPhysicsReadSelectorContract.WRITE_CAPABILITY_ID);
        capabilities.add(EditorAutoYureReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.EVAL_CAPABILITY_ID);
        capabilities.add("cubism.editor-history.read");
        capabilities.remove(excludedCapability);
        return TestVerifiedResolvers.create(
                version,
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors(),
                Host.class.getClassLoader());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.05"})
    void readsAndWritesTrackSoloInternalOffsetAndOriginPointWithUndo(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(writeResolver(version), "session-a");
        final var scene = access.active().animationDocuments().get(0).scenes().get(0);
        final var track = scene.tracks().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);

        assertFalse(track.soloSwitch());
        assertTrue(track.soloOrVisible());
        assertEquals(0, track.internalOffset());
        assertEquals(new dev.turboism.sdk.cubism.model.Point2(0.0F, 0.0F), track.originPoint());

        track.setVisible(false);
        assertFalse(track.soloOrVisible());
        track.setSoloSwitch(true);
        assertTrue(track.soloSwitch());
        assertTrue(track.soloOrVisible());

        document.currentEditMode().lastCommitted.undo();
        assertFalse(track.soloSwitch());
        assertFalse(track.soloOrVisible());
        document.currentEditMode().lastCommitted.redo();
        assertTrue(track.soloSwitch());

        track.setInternalOffset(-12);
        assertEquals(-12, track.internalOffset());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(0, track.internalOffset());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(-12, track.internalOffset());

        final var newOrigin = new dev.turboism.sdk.cubism.model.Point2(12.5F, -4.25F);
        track.setOriginPoint(newOrigin);
        assertEquals(newOrigin, track.originPoint());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(new dev.turboism.sdk.cubism.model.Point2(0.0F, 0.0F), track.originPoint());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(newOrigin, track.originPoint());

        assertThrows(NullPointerException.class, () -> track.setOriginPoint(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> track.setOriginPoint(new dev.turboism.sdk.cubism.model.Point2(Float.NaN, 0.0F)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.05"})
    void readsAndWritesSceneControlsWithUndoAndGatesLoopMotionEditAssist(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(writeResolver(version), "session-a");
        final var scene = access.active().animationDocuments().get(0).scenes().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);

        assertEquals(dev.turboism.sdk.cubism.model.AnimationCurveType.LINEAR, scene.defaultPartCurveType());
        assertFalse(scene.lockMarker());
        assertFalse(scene.freezeMode());
        assertEquals(0, scene.freezePos());
        assertFalse(scene.fixAspect());
        assertTrue(scene.exportMotionFile());
        assertFalse(scene.loopMotionEditAssist());

        scene.setDefaultPartCurveType(dev.turboism.sdk.cubism.model.AnimationCurveType.BEZIER);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationCurveType.BEZIER, scene.defaultPartCurveType());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationCurveType.LINEAR, scene.defaultPartCurveType());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationCurveType.BEZIER, scene.defaultPartCurveType());

        scene.setLockMarker(true);
        assertTrue(scene.lockMarker());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(scene.lockMarker());

        scene.setFreezeMode(true);
        assertTrue(scene.freezeMode());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(scene.freezeMode());
        document.currentEditMode().lastCommitted.redo();
        assertTrue(scene.freezeMode());

        scene.setFreezePos(45);
        assertEquals(45, scene.freezePos());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(0, scene.freezePos());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(45, scene.freezePos());

        scene.setFixAspect(true);
        assertTrue(scene.fixAspect());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(scene.fixAspect());

        scene.setExportMotionFile(false);
        assertFalse(scene.exportMotionFile());
        document.currentEditMode().lastCommitted.undo();
        assertTrue(scene.exportMotionFile());

        scene.setLoopMotionEditAssist(true);
        assertTrue(scene.loopMotionEditAssist());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(scene.loopMotionEditAssist());
        document.currentEditMode().lastCommitted.redo();
        assertTrue(scene.loopMotionEditAssist());

        assertThrows(NullPointerException.class, () -> scene.setDefaultPartCurveType(null));

        // Pre-5.2 host without loop-motion-edit-assist selectors fails closed
        final List<StaticSelector> pre52Selectors = selectors().stream()
                .filter(s -> !s.alias().contains("loop-motion-edit-assist"))
                .toList();
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorAnimationReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID);
        final VerifiedMemberResolver pre52Resolver = TestVerifiedResolvers.create(
                "5.1.03",
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                pre52Selectors,
                Host.class.getClassLoader());
        final var pre52Access = new EditorBackedCubismModelAccess(pre52Resolver, "session-b");
        final var pre52Scene =
                pre52Access.active().animationDocuments().get(0).scenes().get(0);
        assertThrows(UnsupportedOperationException.class, pre52Scene::loopMotionEditAssist);
        assertThrows(UnsupportedOperationException.class, () -> pre52Scene.setLoopMotionEditAssist(true));
        // 5.0+ controls still work on pre-5.2
        assertEquals(dev.turboism.sdk.cubism.model.AnimationCurveType.BEZIER, pre52Scene.defaultPartCurveType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.3.00", "5.3.05"})
    void readsAndWritesAnimationMetadataWithUndoAndGatesDurationLock(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(writeResolver(version), "session-meta");
        final var animDoc = access.active().animationDocuments().get(0);
        final var scene = animDoc.scenes().get(0);
        final SceneDocument document = sceneDocument(fixture, 0);

        // Initial defaults
        assertEquals(500, scene.fadeInMillis());
        assertEquals(500, scene.fadeOutMillis());
        assertTrue(scene.bezierRestricted());
        assertEquals(0.2F, scene.background().red(), 1.0F / 255.0F + 1e-4F);
        assertEquals(0.4F, scene.background().green(), 1.0F / 255.0F + 1e-4F);
        assertEquals(0.6F, scene.background().blue(), 1.0F / 255.0F + 1e-4F);
        assertEquals(1.0F, scene.background().alpha(), 1.0F / 255.0F + 1e-4F);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationFrameIndexType.ZERO_INDEX, scene.frameIndexType());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_SDK, scene.targetVersion());
        assertFalse(scene.durationLock());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_SDK, animDoc.targetVersion());
        assertFalse(animDoc.smoothCurveLegacyMode());

        // 1. fadeInMillis / fadeOutMillis
        scene.setFadeInMillis(1200);
        assertEquals(1200, scene.fadeInMillis());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(500, scene.fadeInMillis());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(1200, scene.fadeInMillis());

        scene.setFadeOutMillis(0);
        assertEquals(0, scene.fadeOutMillis());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(500, scene.fadeOutMillis());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(0, scene.fadeOutMillis());

        // 2. bezierRestricted
        scene.setBezierRestricted(false);
        assertFalse(scene.bezierRestricted());
        document.currentEditMode().lastCommitted.undo();
        assertTrue(scene.bezierRestricted());
        document.currentEditMode().lastCommitted.redo();
        assertFalse(scene.bezierRestricted());

        // 3. background (including 8-bit channel quantization tolerance)
        final var newBg = new dev.turboism.sdk.cubism.model.Color(0.33F, 0.66F, 0.99F, 0.5F);
        scene.setBackground(newBg);
        assertEquals(0.33F, scene.background().red(), 1.0F / 255.0F + 1e-4F);
        assertEquals(0.66F, scene.background().green(), 1.0F / 255.0F + 1e-4F);
        assertEquals(0.99F, scene.background().blue(), 1.0F / 255.0F + 1e-4F);
        assertEquals(0.5F, scene.background().alpha(), 1.0F / 255.0F + 1e-4F);
        document.currentEditMode().lastCommitted.undo();
        assertEquals(0.2F, scene.background().red(), 1.0F / 255.0F + 1e-4F);
        document.currentEditMode().lastCommitted.redo();
        assertEquals(0.33F, scene.background().red(), 1.0F / 255.0F + 1e-4F);

        // 4. frameIndexType
        scene.setFrameIndexType(dev.turboism.sdk.cubism.model.AnimationFrameIndexType.ONE_INDEX);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationFrameIndexType.ONE_INDEX, scene.frameIndexType());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationFrameIndexType.ZERO_INDEX, scene.frameIndexType());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationFrameIndexType.ONE_INDEX, scene.frameIndexType());

        // 5. scene.targetVersion
        scene.setTargetVersion(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_MOVIE);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_MOVIE, scene.targetVersion());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_SDK, scene.targetVersion());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_MOVIE, scene.targetVersion());

        // 6. durationLock (5.3.00+)
        scene.setDurationLock(true);
        assertTrue(scene.durationLock());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(scene.durationLock());
        document.currentEditMode().lastCommitted.redo();
        assertTrue(scene.durationLock());

        // 7. AnimationDocument targetVersion & smoothCurveLegacyMode
        animDoc.setTargetVersion(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_UNITY_SDK);
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_UNITY_SDK, animDoc.targetVersion());
        document.currentEditMode().lastCommitted.undo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_SDK, animDoc.targetVersion());
        document.currentEditMode().lastCommitted.redo();
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_UNITY_SDK, animDoc.targetVersion());

        animDoc.setSmoothCurveLegacyMode(true);
        assertTrue(animDoc.smoothCurveLegacyMode());
        document.currentEditMode().lastCommitted.undo();
        assertFalse(animDoc.smoothCurveLegacyMode());
        document.currentEditMode().lastCommitted.redo();
        assertTrue(animDoc.smoothCurveLegacyMode());

        // Validation guards
        assertThrows(IllegalArgumentException.class, () -> scene.setFadeInMillis(-1));
        assertThrows(IllegalArgumentException.class, () -> scene.setFadeOutMillis(-10));
        assertThrows(NullPointerException.class, () -> scene.setBackground(null));
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.setBackground(new dev.turboism.sdk.cubism.model.Color(-0.1F, 0.0F, 0.0F, 1.0F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.setBackground(new dev.turboism.sdk.cubism.model.Color(0.0F, 1.1F, 0.0F, 1.0F)));
        assertThrows(
                IllegalArgumentException.class,
                () -> scene.setBackground(new dev.turboism.sdk.cubism.model.Color(Float.NaN, 0.0F, 0.0F, 1.0F)));
        assertThrows(NullPointerException.class, () -> scene.setFrameIndexType(null));
        assertThrows(NullPointerException.class, () -> scene.setTargetVersion(null));
        assertThrows(NullPointerException.class, () -> animDoc.setTargetVersion(null));

        // Pre-5.3 host without duration-lock selectors fails closed for durationLock while keeping 5.0+ metadata
        // working
        final List<StaticSelector> pre53Selectors = selectors().stream()
                .filter(s -> !s.alias().contains("duration-lock"))
                .toList();
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        capabilities.add(EditorAnimationReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
        capabilities.add(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.PLAYBACK_CAPABILITY_ID);
        capabilities.add(EditorAnimationSceneOperationSelectorContract.SCENE_EDIT_CAPABILITY_ID);
        final VerifiedMemberResolver pre53Resolver = TestVerifiedResolvers.create(
                "5.2.03",
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                pre53Selectors,
                Host.class.getClassLoader());
        final var pre53Access = new EditorBackedCubismModelAccess(pre53Resolver, "session-pre53");
        final var pre53Doc = pre53Access.active().animationDocuments().get(0);
        final var pre53Scene = pre53Doc.scenes().get(0);
        assertThrows(UnsupportedOperationException.class, pre53Scene::durationLock);
        assertThrows(UnsupportedOperationException.class, () -> pre53Scene.setDurationLock(true));
        // 5.0+ metadata still works on pre-5.3
        assertEquals(1200, pre53Scene.fadeInMillis());
        assertEquals(0, pre53Scene.fadeOutMillis());
        assertFalse(pre53Scene.bezierRestricted());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationFrameIndexType.ONE_INDEX, pre53Scene.frameIndexType());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_MOVIE, pre53Scene.targetVersion());
        assertEquals(dev.turboism.sdk.cubism.model.AnimationTargetVersion.FOR_UNITY_SDK, pre53Doc.targetVersion());
        assertTrue(pre53Doc.smoothCurveLegacyMode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.2.03", "5.3.02"})
    void documentReadsFailClosedWithoutExactCapabilityEvidence(final String version) {
        final Fixture fixture = new Fixture();
        Host.document = fixture.document;
        final var access = new EditorBackedCubismModelAccess(resolver(version, false), "session-a");
        final var model = access.active();
        assertThrows(UnsupportedOperationException.class, model::physicsSettings);
        assertThrows(UnsupportedOperationException.class, model::autoYure);
        assertThrows(UnsupportedOperationException.class, model::animationDocuments);
    }

    private static VerifiedMemberResolver resolver(final String version) {
        return resolver(version, true);
    }

    private static VerifiedMemberResolver resolver(final String version, final boolean includeDocumentReads) {
        final java.util.HashSet<String> capabilities = new java.util.HashSet<>();
        if (includeDocumentReads) {
            capabilities.add(EditorPhysicsReadSelectorContract.CAPABILITY_ID);
            capabilities.add(EditorAutoYureReadSelectorContract.CAPABILITY_ID);
            capabilities.add(EditorAnimationReadSelectorContract.CAPABILITY_ID);
            capabilities.add(EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID);
        } else {
            capabilities.add(dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract.CAPABILITY_ID);
        }
        return TestVerifiedResolvers.create(
                version,
                EditorPhysicsReadSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors(),
                Host.class.getClassLoader());
    }

    private static VerifiedMemberResolver shallowAnimationResolver(final String version) {
        return TestVerifiedResolvers.create(
                version,
                EditorAnimationReadSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(EditorAnimationReadSelectorContract.CAPABILITY_ID),
                selectors(),
                Host.class.getClassLoader());
    }

    private static List<StaticSelector> selectors() {
        final List<StaticSelector> values = new ArrayList<>();
        values.add(StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)));
        values.add(StaticSelector.staticMethod(
                "cubism.editor-model.app-controller.instance",
                internal(Host.class),
                "instance",
                "()L" + internal(Host.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.app-controller.current-document",
                Host.class,
                "currentDocument",
                "()L" + internal(Document.class) + ";"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)));
        values.add(method(
                "cubism.editor-model.modeling-document.model-source",
                Document.class,
                "modelSource",
                "()L" + internal(ModelSource.class) + ";"));
        values.add(method("cubism.editor-model.file-content.file", Document.class, "file", "()Ljava/io/File;"));
        values.add(method(
                "cubism.editor-model.app-controller.current-project",
                Host.class,
                "currentProject",
                "()L" + internal(Project.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.project.class", internal(Project.class)));
        values.add(method("cubism.editor-model.project.children", Project.class, "children", "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.model-source.class", internal(ModelSource.class)));
        values.add(method(
                "cubism.editor-model.model-source.guid", ModelSource.class, "guid", "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.model-source.current-instance",
                ModelSource.class,
                "currentInstance",
                "()L" + internal(Model.class) + ";"));
        values.add(method(
                "cubism.editor-model.model-source.all-deformers",
                ModelSource.class,
                "allDeformers",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.model-source.physics-settings-source-set",
                ModelSource.class,
                "physicsSettingsSourceSet",
                "()L" + internal(PhysicsSettingsSourceSet.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.model.class", internal(Model.class)));
        values.add(method(
                "cubism.editor-model.model.parameter-set",
                Model.class,
                "parameterSet",
                "()L" + internal(ParameterSet.class) + ";"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.parameter-set.class", internal(ParameterSet.class)));
        values.add(method(
                "cubism.editor-model.parameter-set.parameters",
                ParameterSet.class,
                "parameters",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ObjectSource.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-controllable-source.extensions",
                ObjectSource.class,
                "extensions",
                "()Ljava/util/List;"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.parameter.class", internal(ParameterHolder.class)));
        values.add(method(
                "cubism.editor-model.parameter.source",
                ParameterHolder.class,
                "source",
                "()L" + internal(ParameterSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter.id", ParameterHolder.class, "id", "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.parameter-source.guid",
                ParameterSource.class,
                "guid",
                "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.id.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSource.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.auto-yure-config-extension.class", internal(AutoYureConfigExtension.class)));
        values.add(method(
                "cubism.editor-model.auto-yure-config-extension.param-to-config-map",
                AutoYureConfigExtension.class,
                "paramToConfigMap",
                "()Ljava/util/Map;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.auto-yure-config.class", internal(AutoYureConfig.class)));
        values.add(method(
                "cubism.editor-model.auto-yure-config.left",
                AutoYureConfig.class,
                "left",
                "()L" + internal(YureDeformConfig.class) + ";"));
        values.add(method(
                "cubism.editor-model.auto-yure-config.right",
                AutoYureConfig.class,
                "right",
                "()L" + internal(YureDeformConfig.class) + ";"));
        values.add(method(
                "cubism.editor-model.auto-yure-config.sync-left-right", AutoYureConfig.class, "syncLeftRight", "()Z"));
        values.add(method(
                "cubism.editor-model.auto-yure-config.root-direction",
                AutoYureConfig.class,
                "rootDirection",
                "()L" + internal(YureRootDirection.class) + ";"));
        values.add(method("cubism.editor-model.auto-yure-config.flip", AutoYureConfig.class, "isFlip", "()Z"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.auto-yure-config-root-direction.class", internal(YureRootDirection.class)));
        values.add(StaticSelector.field(
                "cubism.editor-model.auto-yure-config-root-direction.top",
                internal(YureRootDirection.class),
                "TOP",
                "L" + internal(YureRootDirection.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.auto-yure-config-root-direction.right",
                internal(YureRootDirection.class),
                "RIGHT",
                "L" + internal(YureRootDirection.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.auto-yure-config-root-direction.bottom",
                internal(YureRootDirection.class),
                "BOTTOM",
                "L" + internal(YureRootDirection.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.auto-yure-config-root-direction.left",
                internal(YureRootDirection.class),
                "LEFT",
                "L" + internal(YureRootDirection.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.yure-deform-config.class", internal(YureDeformConfig.class)));
        values.add(method(
                "cubism.editor-model.yure-deform-config.scale-percent-x",
                YureDeformConfig.class,
                "scalePercentX",
                "()F"));
        values.add(method(
                "cubism.editor-model.yure-deform-config.scale-percent-y",
                YureDeformConfig.class,
                "scalePercentY",
                "()F"));
        values.add(method(
                "cubism.editor-model.yure-deform-config.expand-scale", YureDeformConfig.class, "expandScale", "()F"));
        values.add(method(
                "cubism.editor-model.yure-deform-config.decay-level", YureDeformConfig.class, "decayLevel", "()D"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.physics-settings-source-set.class", internal(PhysicsSettingsSourceSet.class)));
        values.add(method(
                "cubism.editor-model.physics-settings-source-set.gravity",
                PhysicsSettingsSourceSet.class,
                "gravity",
                "()L" + internal(GVector2.class) + ";"));
        values.add(method(
                "cubism.editor-model.physics-settings-source-set.wind",
                PhysicsSettingsSourceSet.class,
                "wind",
                "()L" + internal(GVector2.class) + ";"));
        values.add(method(
                "cubism.editor-model.physics-settings-source-set.setting-fps",
                PhysicsSettingsSourceSet.class,
                "settingFps",
                "()Ljava/lang/Integer;"));
        values.add(method(
                "cubism.editor-model.physics-settings-source-set.sources",
                PhysicsSettingsSourceSet.class,
                "sources",
                "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.physics-settings-source.class", internal(PhysicsSettingsSourceDoc.class)));
        values.add(method(
                "cubism.editor-model.physics-settings-source.id",
                PhysicsSettingsSourceDoc.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.physics-settings-source.name",
                PhysicsSettingsSourceDoc.class,
                "name",
                "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.physics-settings-source.total-angle",
                PhysicsSettingsSourceDoc.class,
                "totalAngle",
                "()F"));
        values.add(method(
                "cubism.editor-model.physics-settings-source.inputs",
                PhysicsSettingsSourceDoc.class,
                "inputs",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.physics-settings-source.outputs",
                PhysicsSettingsSourceDoc.class,
                "outputs",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.physics-settings-source.vertices",
                PhysicsSettingsSourceDoc.class,
                "vertices",
                "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.vector2.class", internal(GVector2.class)));
        values.add(method("cubism.editor-model.vector2.x", GVector2.class, "x", "()F"));
        values.add(method("cubism.editor-model.vector2.y", GVector2.class, "y", "()F"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.animation-file-content.class", internal(AnimationFileContent.class)));
        values.add(method(
                "cubism.editor-model.animation-file-content.animation",
                AnimationFileContent.class,
                "animation",
                "()L" + internal(Animation.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.animation.class", internal(Animation.class)));
        values.add(method("cubism.editor-model.animation.name", Animation.class, "name", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.animation.scenes", Animation.class, "scenes", "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.animation.current-scene",
                Animation.class,
                "currentScene",
                "()L" + internal(SceneSource.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.scene-source.class", internal(SceneSource.class)));
        values.add(method(
                "cubism.editor-model.scene-source.scene-name", SceneSource.class, "sceneName", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.scene-source.guid", SceneSource.class, "guid", "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.scene-source.tag", SceneSource.class, "tag", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.scene-source.marker", SceneSource.class, "marker", "()Ljava/util/HashMap;"));
        values.add(method(
                "cubism.editor-model.scene-source.movie-info",
                SceneSource.class,
                "movieInfo",
                "()L" + internal(MovieInfo.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-source.root-track",
                SceneSource.class,
                "rootTrack",
                "()L" + internal(GroupTrack.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.movie-info.class", internal(MovieInfo.class)));
        values.add(method("cubism.editor-model.movie-info.start-frame", MovieInfo.class, "startFrame", "()I"));
        values.add(method("cubism.editor-model.movie-info.duration", MovieInfo.class, "duration", "()I"));
        values.add(method("cubism.editor-model.movie-info.fps", MovieInfo.class, "fps", "()D"));
        values.add(method("cubism.editor-model.movie-info.width", MovieInfo.class, "width", "()I"));
        values.add(method("cubism.editor-model.movie-info.height", MovieInfo.class, "height", "()I"));
        values.add(method("cubism.editor-model.scene-document.width", SceneDocument.class, "getWidth", "()I"));
        values.add(method("cubism.editor-model.scene-document.height", SceneDocument.class, "getHeight", "()I"));
        values.add(method("cubism.editor-model.movie-info.loop-motion", MovieInfo.class, "isLoopMotion", "()Z"));
        values.add(method("cubism.editor-model.movie-info.workspace-start", MovieInfo.class, "workspaceStart", "()I"));
        values.add(method("cubism.editor-model.movie-info.workspace-end", MovieInfo.class, "workspaceEnd", "()I"));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-source.class", internal(TrackSource.class)));
        values.add(method("cubism.editor-model.track-source.name", TrackSource.class, "name", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.track-source.guid", TrackSource.class, "guid", "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.track-source.start", TrackSource.class, "start", "()I"));
        values.add(method("cubism.editor-model.track-source.duration", TrackSource.class, "duration", "()I"));
        values.add(method("cubism.editor-model.track-source.editable", TrackSource.class, "editable", "()Z"));
        values.add(method("cubism.editor-model.track-source.visible", TrackSource.class, "visible", "()Z"));
        values.add(method("cubism.editor-model.track-source.mute", TrackSource.class, "mute", "()Z"));
        values.add(method("cubism.editor-model.track-source.repeat", TrackSource.class, "repeat", "()Z"));
        values.add(method("cubism.editor-model.track-source.guide", TrackSource.class, "guide", "()Z"));
        values.add(method("cubism.editor-model.track-source.key-frames", TrackSource.class, "keyFrames", "()[I"));
        values.add(method(
                "cubism.editor-model.track-source.effect-manager",
                TrackSource.class,
                "effectManager",
                "()L" + internal(EffectManager.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-group.class", internal(GroupTrack.class)));
        values.add(method(
                "cubism.editor-model.track-group.children", GroupTrack.class, "childTracks", "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-model.class", internal(ModelTrack.class)));
        values.add(method(
                "cubism.editor-model.track-model.model",
                ModelTrack.class,
                "model",
                "()L" + internal(ModelSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-model.resource-ref",
                ModelTrack.class,
                "resourceRef",
                "()L" + internal(ResourceFile.class) + ";"));
        values.add(method(
                "cubism.editor-model.resource-file.src-file", ResourceFile.class, "srcFile", "()Ljava/io/File;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-scene.class", internal(SceneTrack.class)));
        values.add(method(
                "cubism.editor-model.track-scene.resource-scene-guid",
                SceneTrack.class,
                "resourceGuid",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-scene.work-area-referenced",
                SceneTrack.class,
                "isWorkAreaReferenced",
                "()Z"));
        values.add(method(
                "cubism.editor-model.track-scene.set-work-area-referenced",
                SceneTrack.class,
                "setWorkAreaReferenced",
                "(Z)V"));
        values.add(method("cubism.editor-model.track-scene.time-remapped", SceneTrack.class, "isTimeRemapped", "()Z"));
        values.add(method(
                "cubism.editor-model.track-scene.resource-scene-start-frame",
                SceneTrack.class,
                "getResourceSceneStartFrame",
                "()I"));
        values.add(method(
                "cubism.editor-model.track-scene.resource-scene-end-frame",
                SceneTrack.class,
                "getResourceSceneEndFrame",
                "()I"));
        values.add(method(
                "cubism.editor-model.track-scene.resource-scene-duration",
                SceneTrack.class,
                "getResourceSceneDuration",
                "()I"));
        values.add(method(
                "cubism.editor-model.track-scene.time-remap-range-min",
                SceneTrack.class,
                "getTimeRemapRangeMin",
                "()D"));
        values.add(method(
                "cubism.editor-model.track-scene.time-remap-range-max",
                SceneTrack.class,
                "getTimeRemapRangeMax",
                "()D"));
        values.add(method(
                "cubism.editor-model.track-scene.resource-scene-size",
                SceneTrack.class,
                "getResourceSceneSize",
                "()L" + internal(CSize.class) + ";"));
        values.add(method("cubism.editor-model.csize.width", CSize.class, "getWidth", "()I"));
        values.add(method("cubism.editor-model.csize.height", CSize.class, "getHeight", "()I"));
        values.add(method(
                "cubism.editor-model.track-scene.scene-track-effect",
                SceneTrack.class,
                "sceneTrackEffect",
                "()L" + internal(SceneTrackEffect.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-scene-track.class", internal(SceneTrackEffect.class)));
        values.add(method(
                "cubism.editor-model.effect-scene-track.attr-frame-no",
                SceneTrackEffect.class,
                "attrFrameNo",
                "()L" + internal(AttrF.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-image.class", internal(ImageTrack.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.track-guide-image.class", internal(GuideImageTrack.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-text.class", internal(TextTrack.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-moc3.class", internal(Moc3Track.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.track-sound.class", internal(SoundTrack.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-manager.class", internal(EffectManager.class)));
        values.add(method(
                "cubism.editor-model.effect-manager.effects",
                EffectManager.class,
                "effectList",
                "()[L" + internal(Effect.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.effect.class", internal(Effect.class)));
        values.add(method("cubism.editor-model.effect.id", Effect.class, "id", "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.effect.attrs", Effect.class, "attrList", "()[L" + internal(Attr.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-parameter.class", internal(ParamEffect.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.attr.class", internal(Attr.class)));
        values.add(method("cubism.editor-model.attr.id", Attr.class, "id", "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.attr.name", Attr.class, "name", "()Ljava/lang/String;"));
        values.add(method("cubism.editor-model.attr.guid", Attr.class, "guid", "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.attr.active", Attr.class, "active", "()Z"));
        values.add(method("cubism.editor-model.attr.editable", Attr.class, "editable", "()Z"));
        values.add(method("cubism.editor-model.attr.key-frames", Attr.class, "keyFrames", "()[I"));
        values.add(method("cubism.editor-model.attr.value", Attr.class, "value", "(I)Ljava/lang/Object;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.attr-f.class", internal(AttrF.class)));
        values.add(method(
                "cubism.editor-model.attr-f.value-data",
                AttrF.class,
                "valueData",
                "()L" + internal(MutableSequence.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.attr-i.class", internal(AttrI.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.attr-pt.class", internal(AttrPt.class)));
        values.add(method(
                "cubism.editor-model.attr-pt.value-data",
                AttrPt.class,
                "valueData",
                "()L" + internal(XyTnsSequence.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.xy-tns-sequence.class", internal(XyTnsSequence.class)));
        values.add(method(
                "cubism.editor-model.xy-tns-sequence.points", XyTnsSequence.class, "points", "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector("cubism.editor-model.pt-tns.class", internal(PtTns.class)));
        values.add(method("cubism.editor-model.pt-tns.pos", PtTns.class, "frame", "()I"));
        values.add(method("cubism.editor-model.pt-tns.corner", PtTns.class, "isCorner", "()Z"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.mutable-sequence.class", internal(MutableSequence.class)));
        values.add(StaticSelector.field(
                "cubism.editor-model.mutable-sequence.companion",
                internal(MutableSequence.class),
                "Companion",
                "L" + internal(MutableSequenceCompanion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.mutable-sequence.optimize-curve",
                MutableSequenceCompanion.class,
                "optimizeCurve",
                "(L" + internal(MutableSequence.class) + ";Ljava/lang/Object;)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.mutable-sequence.create",
                internal(MutableSequence.class),
                "(Ljava/lang/Object;D)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method("cubism.editor-model.mutable-sequence.clear", MutableSequence.class, "clear", "()V"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.points",
                MutableSequence.class,
                "points",
                "()[L" + internal(BezierPt.class) + ";"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.curve-type",
                MutableSequence.class,
                "curveType",
                "(I)L" + internal(CurveType.class) + ";"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.point",
                MutableSequence.class,
                "point",
                "(I)L" + internal(BezierPt.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-model.bezier-point.class", internal(BezierPt.class)));
        values.add(method("cubism.editor-model.bezier-point.pos", BezierPt.class, "pos", "()I"));
        values.add(method("cubism.editor-model.bezier-point.value", BezierPt.class, "doubleValue", "()D"));
        values.add(method(
                "cubism.editor-model.bezier-point.prev", BezierPt.class, "prev", "()L" + internal(CtrlPt.class) + ";"));
        values.add(method(
                "cubism.editor-model.bezier-point.next", BezierPt.class, "next", "()L" + internal(CtrlPt.class) + ";"));
        values.add(method(
                "cubism.editor-model.bezier-point.force-fix-smooth-handle",
                BezierPt.class,
                "forceFixSmoothHandle",
                "()Z"));
        values.add(StaticSelector.classSelector("cubism.editor-model.bezier-ctrl-point.class", internal(CtrlPt.class)));
        values.add(method("cubism.editor-model.bezier-ctrl-point.pos", CtrlPt.class, "posF", "()F"));
        values.add(method("cubism.editor-model.bezier-ctrl-point.value", CtrlPt.class, "doubleValue", "()D"));
        values.add(method("cubism.editor-model.bezier-ctrl-point.corner", CtrlPt.class, "corner", "()Z"));
        values.add(StaticSelector.classSelector("cubism.editor-model.curve-type.class", internal(CurveType.class)));
        values.add(StaticSelector.field(
                "cubism.editor-model.curve-type.linear",
                internal(CurveType.class),
                "LINEAR",
                "L" + internal(CurveType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.curve-type.bezier",
                internal(CurveType.class),
                "BEZIER",
                "L" + internal(CurveType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.curve-type.smooth",
                internal(CurveType.class),
                "SMOOTH",
                "L" + internal(CurveType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.curve-type.step",
                internal(CurveType.class),
                "STEP",
                "L" + internal(CurveType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.curve-type.inverse-step",
                internal(CurveType.class),
                "INVERSE_STEP",
                "L" + internal(CurveType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.track-model.form-animation-set",
                ModelTrack.class,
                "formAnimationSet",
                "()L" + internal(FormAnimationSet.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-model.form-edit",
                ModelTrack.class,
                "formEdit",
                "()L" + internal(FormEditEffect.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-form-edit.class", internal(FormEditEffect.class)));
        values.add(method(
                "cubism.editor-model.effect-form-edit.apply-edit-result",
                FormEditEffect.class,
                "isApplyEditResult",
                "()Z"));
        values.add(method(
                "cubism.editor-model.effect-form-edit.local-form-animation",
                FormEditEffect.class,
                "isLocalFormAnimation",
                "()Z"));
        values.add(method(
                "cubism.editor-model.effect-form-edit.flatten-view", FormEditEffect.class, "isFlattenView", "()Z"));
        values.add(method(
                "cubism.editor-model.form-animation-set.form-map",
                FormAnimationSet.class,
                "formMap",
                "(Z)Ljava/util/Map;"));
        values.add(method(
                "cubism.editor-model.form-animation-set.is-same-topology",
                FormAnimationSet.class,
                "isSameTopology",
                "(L" + internal(Id.class) + ";Z)Z"));
        values.add(method(
                "cubism.editor-model.form-key-forms.guid",
                FormKeyForms.class,
                "guid",
                "()L" + internal(Id.class) + ";"));
        values.add(
                method("cubism.editor-model.form-key-forms.name", FormKeyForms.class, "name", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.form-key-forms.keyframes", FormKeyForms.class, "keyframes", "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.form-key-forms.time-remapping",
                FormKeyForms.class,
                "timeRemapping",
                "()L" + internal(AttrF.class) + ";"));
        values.add(method(
                "cubism.editor-model.form-key-forms.parent-deformer-guid",
                FormKeyForms.class,
                "parentDeformerGuid",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.form-key-forms.interpolated-form",
                FormKeyForms.class,
                "interpolatedForm",
                "(IL" + internal(FormObject.class) + ";)L" + internal(FormObject.class) + ";"));
        values.add(method("cubism.editor-model.form-frame.pos", FormFrame.class, "pos", "()I"));
        values.add(method(
                "cubism.editor-model.form-frame.target-form",
                FormFrame.class,
                "targetForm",
                "()L" + internal(FormObject.class) + ";"));
        values.add(method(
                "cubism.editor-model.form-frame.original-form",
                FormFrame.class,
                "originalForm",
                "()L" + internal(FormObject.class) + ";"));
        values.add(method(
                "cubism.editor-model.form.all-point-ref", FormObject.class, "allPointRef", "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.point-ref.pos", PointRef.class, "pos", "()L" + internal(GVector2.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.drawable-form.class", internal(DrawableFormObject.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.deformer-form.class", internal(DeformerFormObject.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-form.class", internal(RotationDeformerFormObject.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-form.class", internal(ArtPathFormObject.class)));
        values.add(
                method("cubism.editor-model.drawable-form.draw-order", DrawableFormObject.class, "drawOrder", "()I"));
        values.add(method("cubism.editor-model.drawable-form.opacity", DrawableFormObject.class, "opacity", "()F"));
        values.add(method(
                "cubism.editor-model.drawable-form.multiply-color",
                DrawableFormObject.class,
                "multiplyColor",
                "()L" + internal(FloatColor.class) + ";"));
        values.add(method(
                "cubism.editor-model.drawable-form.screen-color",
                DrawableFormObject.class,
                "screenColor",
                "()L" + internal(FloatColor.class) + ";"));
        values.add(method("cubism.editor-model.deformer-form.opacity", DeformerFormObject.class, "opacity", "()F"));
        values.add(method(
                "cubism.editor-model.deformer-form.multiply-color",
                DeformerFormObject.class,
                "multiplyColor",
                "()L" + internal(FloatColor.class) + ";"));
        values.add(method(
                "cubism.editor-model.deformer-form.screen-color",
                DeformerFormObject.class,
                "screenColor",
                "()L" + internal(FloatColor.class) + ";"));
        values.add(method("cubism.editor-model.rotation-form.angle", RotationDeformerFormObject.class, "angle", "()F"));
        values.add(method(
                "cubism.editor-model.rotation-form.origin-x", RotationDeformerFormObject.class, "originX", "()F"));
        values.add(method(
                "cubism.editor-model.rotation-form.origin-y", RotationDeformerFormObject.class, "originY", "()F"));
        values.add(method("cubism.editor-model.rotation-form.scale", RotationDeformerFormObject.class, "scale", "()F"));
        values.add(method(
                "cubism.editor-model.rotation-form.reflect-x", RotationDeformerFormObject.class, "reflectX", "()Z"));
        values.add(method(
                "cubism.editor-model.rotation-form.reflect-y", RotationDeformerFormObject.class, "reflectY", "()Z"));
        values.add(method(
                "cubism.editor-model.art-path-form.positions",
                ArtPathFormObject.class,
                "positions",
                "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-point.class", internal(ArtPathPointFixture.class)));
        values.add(method(
                "cubism.editor-model.art-path-point.id",
                ArtPathPointFixture.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.art-path-point.curve-position",
                ArtPathPointFixture.class,
                "curvePosition",
                "()L" + internal(SplineCurvePointFixture.class) + ";"));
        values.add(method("cubism.editor-model.art-path-point.width", ArtPathPointFixture.class, "width", "()F"));
        values.add(method("cubism.editor-model.art-path-point.opacity", ArtPathPointFixture.class, "opacity", "()F"));
        values.add(method(
                "cubism.editor-model.art-path-point.color",
                ArtPathPointFixture.class,
                "color",
                "()L" + internal(FloatColor.class) + ";"));
        values.add(method("cubism.editor-model.art-path-point.corner", ArtPathPointFixture.class, "corner", "()Z"));
        values.add(method(
                "cubism.editor-model.spline-curve-point.point",
                SplineCurvePointFixture.class,
                "point",
                "()L" + internal(GVector2.class) + ";"));
        values.add(method("cubism.editor-model.vector.x", GVector2.class, "x", "()F"));
        values.add(method("cubism.editor-model.vector.y", GVector2.class, "y", "()F"));
        values.add(method("cubism.editor-model.float-color.red", FloatColor.class, "red", "()F"));
        values.add(method("cubism.editor-model.float-color.green", FloatColor.class, "green", "()F"));
        values.add(method("cubism.editor-model.float-color.blue", FloatColor.class, "blue", "()F"));
        values.add(method("cubism.editor-model.float-color.alpha", FloatColor.class, "alpha", "()F"));
        values.add(method(
                "cubism.editor-model.track-text.text-layer",
                TextTrack.class,
                "textLayer",
                "()L" + internal(TextLayer.class) + ";"));
        values.add(method("cubism.editor-model.text-layer.text", TextLayer.class, "text", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.animation-file-content.scene-docs",
                AnimationFileContent.class,
                "sceneDocs",
                "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-document.class", internal(SceneDocument.class)));
        values.add(method(
                "cubism.editor-model.scene-document.scene-source",
                SceneDocument.class,
                "sceneSource",
                "()L" + internal(SceneSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-document.current-edit-mode",
                SceneDocument.class,
                "currentEditMode",
                "()L" + internal(SceneEditMode.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-document.complete-pack",
                SceneDocument.class,
                "completePack",
                "()L" + internal(CompletePack.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-document.update-modified", SceneDocument.class, "updateModified", "()V"));
        values.add(method(
                "cubism.editor-model.edit-mode-base.begin",
                EditModeBase.class,
                "begin",
                "(Ljava/lang/String;)L" + internal(GroupUndo.class) + ";"));
        values.add(
                method("cubism.editor-model.edit-mode-base.end", EditModeBase.class, "end", "(ZLjava/lang/Object;)Z"));
        values.add(method(
                "cubism.editor-history.document.undo-manager",
                Document.class,
                "undoManager",
                "()L" + internal(UndoManager.class) + ";"));
        values.add(StaticSelector.classSelector("cubism.editor-history.manager.class", internal(UndoManager.class)));
        values.add(method("cubism.editor-history.manager.entries", UndoManager.class, "entries", "()Ljava/util/List;"));
        values.add(method("cubism.editor-history.manager.position", UndoManager.class, "position", "()I"));
        values.add(method("cubism.editor-history.manager.can-undo", UndoManager.class, "canUndo", "()Z"));
        values.add(method("cubism.editor-history.manager.can-redo", UndoManager.class, "canRedo", "()Z"));
        values.addAll(EditorSelectorCatalog.historyEntrySelectors(HistoryEntry.class));
        values.add(method(
                "cubism.editor-model.attr.set-value-auto", Attr.class, "setValueAuto", "(ILjava/lang/Object;)V"));
        values.add(method("cubism.editor-model.attr.remove-value-auto", Attr.class, "removeValueAuto", "(I)V"));
        values.add(method(
                "cubism.editor-model.attr.track", Attr.class, "track", "()L" + internal(TrackSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.attr-f.set-value-curve",
                AttrF.class,
                "setValueAndCurveType",
                "(IDL" + internal(CurveType.class) + ";)V"));
        values.add(method("cubism.editor-model.attr-f.read-only", AttrF.class, "isReadOnly", "()Z"));
        values.add(method("cubism.editor-model.attr-i.set-value-auto", AttrI.class, "setValueAuto", "(ID)V"));
        values.add(method("cubism.editor-model.attr-pt.set-value-auto", AttrPt.class, "setValueAuto", "(IFF)V"));
        values.add(method("cubism.editor-model.xy-tns-sequence.set-dirty", XyTnsSequence.class, "setDirty", "()V"));
        values.add(method("cubism.editor-model.pt-tns.set-corner", PtTns.class, "setCorner", "(Z)V"));
        values.add(method("cubism.editor-model.bezier-ctrl-point.set-pos", CtrlPt.class, "setPos", "(F)V"));
        values.add(method("cubism.editor-model.bezier-ctrl-point.set-value", CtrlPt.class, "setValue", "(D)V"));
        values.add(method("cubism.editor-model.bezier-ctrl-point.set-corner", CtrlPt.class, "setCorner", "(Z)V"));
        values.add(method(
                "cubism.editor-model.bezier-point.set-force-fix-smooth-handle",
                BezierPt.class,
                "setForceFixSmoothHandle",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.force-update", MutableSequence.class, "forceUpdate", "()V"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.double-value", MutableSequence.class, "getDoubleValue", "(I)D"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.set-double-value-auto",
                MutableSequence.class,
                "setDoubleValueAuto",
                "(ID)V"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.remove-double-value-auto",
                MutableSequence.class,
                "removeDoubleValueAuto",
                "(I)Z"));
        values.add(method(
                "cubism.editor-model.scene-source.set-scene-name",
                SceneSource.class,
                "setSceneName",
                "(Ljava/lang/String;)V"));
        values.add(
                method("cubism.editor-model.complete-pack.update-project", CompletePack.class, "updateProject", "()V"));
        values.add(method("cubism.editor-model.complete-pack.repaint-canvas", CompletePack.class, "repaint", "(Z)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.simple-undo.create",
                internal(SimpleUndo.class),
                "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.scene-handler.create",
                internal(SceneHandler.class),
                "(L" + internal(SceneSource.class) + ";)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.scene-handler.basic-undo",
                SceneHandler.class,
                "a",
                "(Ljava/lang/String;)L" + internal(Undo.class) + ";"));
        values.add(
                method("cubism.editor-model.undo.add", GroupUndo.class, "add", "(L" + internal(Undo.class) + ";Z)Z"));
        values.add(method("cubism.editor-model.undo.group-undo", GroupUndo.class, "undo", "()V"));
        values.add(method(
                "cubism.editor-model.undo.add-listener",
                Undo.class,
                "addListener",
                "(L" + internal(Listener.class) + ";)Z"));
        values.add(StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(Listener.class)));
        values.add(method(
                "cubism.editor-model.scene-source.scene-instances",
                SceneSource.class,
                "sceneInstances",
                "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-instance.class", internal(SceneInstance.class)));
        values.add(method(
                "cubism.editor-model.scene-instance.current-time",
                SceneInstance.class,
                "currentTime",
                "()L" + internal(SceneTime.class) + ";"));
        values.add(method("cubism.editor-model.scene-time.frame", SceneTime.class, "frame", "()I"));
        values.add(method("cubism.editor-model.scene-time.set-frame", SceneTime.class, "frame", "(I)V"));
        values.add(method(
                "cubism.editor-model.animation.set-current-scene",
                Animation.class,
                "setCurrentScene",
                "(L" + internal(SceneSource.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.animation-file-content.current-scene-doc",
                AnimationFileContent.class,
                "currentSceneDoc",
                "()L" + internal(SceneDocument.class) + ";"));
        values.add(method(
                "cubism.editor-model.animation-file-content.set-current-scene-doc",
                AnimationFileContent.class,
                "setCurrentSceneDoc",
                "(L" + internal(SceneDocument.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.scene-document.animation",
                SceneDocument.class,
                "animation",
                "()L" + internal(Animation.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-document.view-contexts",
                SceneDocument.class,
                "viewContexts",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.scene-source.default-curve-type",
                SceneSource.class,
                "defaultCurveType",
                "()L" + internal(CurveType.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-source.set-default-curve-type",
                SceneSource.class,
                "setDefaultCurveType",
                "(L" + internal(CurveType.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.mutable-sequence.set-curve-type",
                MutableSequence.class,
                "setCurveType",
                "(IL" + internal(CurveType.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.scene-instance.root-track",
                SceneInstance.class,
                "rootTrack",
                "()L" + internal(GroupTrackInstance.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-instance.all-tracks",
                SceneInstance.class,
                "allTracks",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.track-instance.update",
                TrackInstance.class,
                "update",
                "(Ljava/lang/Object;L" + internal(SceneTime.class) + ";L" + internal(EvalFlags.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-instance.source",
                TrackInstance.class,
                "source",
                "()L" + internal(TrackSource.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.track-model-instance.class", internal(ModelTrackInstance.class)));
        values.add(method(
                "cubism.editor-model.track-model-instance.model-instance",
                ModelTrackInstance.class,
                "modelInstance",
                "()L" + internal(Model.class) + ";"));
        values.add(method("cubism.editor-model.effect.active", Effect.class, "active", "()Z"));
        values.add(method("cubism.editor-model.effect.set-active", Effect.class, "setActive", "(Z)V"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.track-motion-exportable.class", internal(MotionExportableTrack.class)));
        values.add(method(
                "cubism.editor-model.track-model.eye-blink",
                MotionExportableTrack.class,
                "eyeBlink",
                "()L" + internal(EyeBlinkEffect.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-model.lip-sync",
                MotionExportableTrack.class,
                "lipSync",
                "()L" + internal(LipSyncEffect.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-motion-exportable.key-param",
                MotionExportableTrack.class,
                "keyParam",
                "()L" + internal(ParamEffect.class) + ";"));
        values.add(method("cubism.editor-model.attr.clear-value", Attr.class, "clearValue", "()V"));
        values.add(new StaticSelector(
                "cubism.editor-model.timeline-effect-bake.singleton",
                "cubism.editor-model.timeline-effect-bake.singleton",
                StaticSelector.Kind.FIELD,
                internal(TimelineEffectBaker.class),
                "INSTANCE",
                "L" + internal(TimelineEffectBaker.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0));
        values.add(method(
                "cubism.editor-model.timeline-effect-bake.bake-lip-sync",
                TimelineEffectBaker.class,
                "bakeLipSync",
                "(L" + internal(MotionExportableTrack.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.timeline-effect-bake.bake-eye-blink",
                TimelineEffectBaker.class,
                "bakeEyeBlink",
                "(L" + internal(MotionExportableTrack.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.attr-id.create",
                internal(Id.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.carray-list.create",
                internal(CArrayList.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-guid.from-uuid",
                internal(TrackGuid.class),
                "(Ljava/util/UUID;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-eye-blink.class", internal(EyeBlinkEffect.class)));
        values.add(method(
                "cubism.editor-model.effect-eye-blink.name", EyeBlinkEffect.class, "name", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.effect-eye-blink.set-name",
                EyeBlinkEffect.class,
                "setName",
                "(Ljava/lang/String;)V"));
        values.add(method(
                "cubism.editor-model.effect-eye-blink.param-attr-ids",
                EyeBlinkEffect.class,
                "paramAttrIds",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.effect-eye-blink.set-param-attr-ids",
                EyeBlinkEffect.class,
                "setParamAttrIds",
                "(Ljava/util/List;)V"));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-eye-blink.invert",
                "cubism.editor-model.effect-eye-blink.invert",
                StaticSelector.Kind.FIELD,
                internal(EyeBlinkEffect.class),
                "invert",
                "Z",
                StaticSelector.ACCESS_PUBLIC,
                24));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-eye-blink.relative",
                "cubism.editor-model.effect-eye-blink.relative",
                StaticSelector.Kind.FIELD,
                internal(EyeBlinkEffect.class),
                "relative",
                "Z",
                StaticSelector.ACCESS_PUBLIC,
                24));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-lip-sync.class", internal(LipSyncEffect.class)));
        values.add(method(
                "cubism.editor-model.effect-lip-sync.name", LipSyncEffect.class, "name", "()Ljava/lang/String;"));
        values.add(method(
                "cubism.editor-model.effect-lip-sync.set-name",
                LipSyncEffect.class,
                "setName",
                "(Ljava/lang/String;)V"));
        values.add(method(
                "cubism.editor-model.effect-lip-sync.param-attr-ids",
                LipSyncEffect.class,
                "paramAttrIds",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.effect-lip-sync.set-param-attr-ids",
                LipSyncEffect.class,
                "setParamAttrIds",
                "(Ljava/util/List;)V"));
        values.add(method("cubism.editor-model.effect-lip-sync.invert", LipSyncEffect.class, "isInvert", "()Z"));
        values.add(method("cubism.editor-model.effect-lip-sync.set-invert", LipSyncEffect.class, "setInvert", "(Z)V"));
        values.add(method("cubism.editor-model.effect-lip-sync.relative", LipSyncEffect.class, "isRelative", "()Z"));
        values.add(
                method("cubism.editor-model.effect-lip-sync.set-relative", LipSyncEffect.class, "setRelative", "(Z)V"));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-lip-sync.sync-track-guid",
                "cubism.editor-model.effect-lip-sync.sync-track-guid",
                StaticSelector.Kind.FIELD,
                internal(LipSyncEffect.class),
                "syncTrackGuid",
                "L" + internal(Id.class) + ";",
                StaticSelector.ACCESS_PUBLIC,
                24));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-lip-sync.attr-sound-level",
                "cubism.editor-model.effect-lip-sync.attr-sound-level",
                StaticSelector.Kind.METHOD,
                internal(LipSyncEffect.class),
                "attrSoundLevel",
                "()Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-lip-sync.volume-type-track-output",
                "cubism.editor-model.effect-lip-sync.volume-type-track-output",
                StaticSelector.Kind.METHOD,
                internal(LipSyncEffect.class),
                "volumeTypeTrackOutput",
                "()I",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-lip-sync.volume-type-sound-source",
                "cubism.editor-model.effect-lip-sync.volume-type-sound-source",
                StaticSelector.Kind.METHOD,
                internal(LipSyncEffect.class),
                "volumeTypeSoundSource",
                "()I",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC,
                0));
        values.add(method(
                "cubism.editor-model.effect.get-attr",
                Effect.class,
                "getAttr",
                "(Ljava/lang/String;)L" + internal(Attr.class) + ";"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.sound-track.class", internal(SoundTrackLike.class)));
        values.add(method(
                "cubism.editor-model.sound-track.get-start-frame", SoundTrackLike.class, "getSoundStartFrame", "()I"));
        values.add(method("cubism.editor-model.sound-track.is-muted", SoundTrackLike.class, "isSoundMuted", "()Z"));
        values.add(method(
                "cubism.editor-model.track-sound.get-sound-level",
                SoundTrack.class,
                "getSoundLevel",
                "(L" + internal(Progress.class) + ";)L" + internal(MovieSoundLevel.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-scene.get-sound-level",
                SceneTrack.class,
                "getSoundLevel",
                "(L" + internal(Progress.class) + ";)L" + internal(MovieSoundLevel.class) + ";"));
        values.add(method(
                "cubism.editor-model.movie-sound-level.get-level01", MovieSoundLevel.class, "getLevel01", "(D)F"));
        values.add(method("cubism.editor-model.track-source.end", TrackSource.class, "end", "()I"));
        values.add(StaticSelector.classSelector("cubism.editor-model.progress.class", internal(Progress.class)));
        values.add(new StaticSelector(
                "cubism.editor-model.effect-sound-default.attr-volume",
                "cubism.editor-model.effect-sound-default.attr-volume",
                StaticSelector.Kind.FIELD,
                internal(SoundDefaultEffect.class),
                "attrVolume",
                "L" + internal(AttrF.class) + ";",
                StaticSelector.ACCESS_PUBLIC,
                8));
        values.add(StaticSelector.field(
                "cubism.editor-model.attr.option-key-fade-in-msec",
                internal(Attr.class),
                "OPTION_KEY_FADE_IN_MSEC",
                "Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.attr.option-key-fade-out-msec",
                internal(Attr.class),
                "OPTION_KEY_FADE_OUT_MSEC",
                "Ljava/lang/String;",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.attr.get-option-param",
                Attr.class,
                "getOptionParam",
                "(Ljava/lang/String;)Ljava/lang/Object;"));
        values.add(method(
                "cubism.editor-model.attr.set-option-param",
                Attr.class,
                "setOptionParam",
                "(Ljava/lang/String;Ljava/lang/Object;)V"));
        values.add(StaticSelector.field(
                "cubism.editor-model.attr.option-param",
                internal(Attr.class),
                "optionParam",
                "Ljava/util/Map;",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.selected-attr-row-info.class", internal(SelectedAttrRowInfo.class)));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.selected-attr-row-info.create",
                internal(SelectedAttrRowInfo.class),
                "(L" + internal(Id.class)
                        + ";Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;I)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.attr-id",
                SelectedAttrRowInfo.class,
                "attrId",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.keyframes",
                SelectedAttrRowInfo.class,
                "keyframes",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.values",
                SelectedAttrRowInfo.class,
                "values",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.points",
                SelectedAttrRowInfo.class,
                "points",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.types",
                SelectedAttrRowInfo.class,
                "types",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.bezier-handles",
                SelectedAttrRowInfo.class,
                "bezierHandles",
                "()Ljava/util/List;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.range-min",
                SelectedAttrRowInfo.class,
                "rangeMin",
                "()Ljava/lang/Object;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.range-max",
                SelectedAttrRowInfo.class,
                "rangeMax",
                "()Ljava/lang/Object;"));
        values.add(method(
                "cubism.editor-model.selected-attr-row-info.order-number",
                SelectedAttrRowInfo.class,
                "orderNumber",
                "()I"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.animation-template-data.class", internal(AnimationTemplateData.class)));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.animation-template-data.create",
                internal(AnimationTemplateData.class),
                "(Ljava/util/List;II)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.animation-template-data.rows",
                internal(AnimationTemplateData.class),
                "rows",
                "Ljava/util/List;",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.animation-template-data.start",
                internal(AnimationTemplateData.class),
                "start",
                "I",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.animation-template-data.end",
                internal(AnimationTemplateData.class),
                "end",
                "I",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.eval-flags.create",
                internal(EvalFlags.class),
                "(Z)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method("cubism.editor-model.parameter.value", ParameterHolder.class, "value", "()F"));
        values.add(method(
                "cubism.editor-model.track-source.user-data", TrackSource.class, "userData", "()Ljava/util/HashMap;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-parts-visible.class", internal(PartsVisibleEffect.class)));
        values.add(method(
                "cubism.editor-model.track-source.set-name", TrackSource.class, "setName", "(Ljava/lang/String;)V"));
        values.add(method("cubism.editor-model.track-source.set-start", TrackSource.class, "setStart", "(I)V"));
        values.add(method("cubism.editor-model.track-source.set-duration", TrackSource.class, "setDuration", "(I)V"));
        values.add(method("cubism.editor-model.track-source.set-visible", TrackSource.class, "setVisible", "(Z)V"));
        values.add(method("cubism.editor-model.track-source.set-guide", TrackSource.class, "setGuide", "(Z)V"));
        values.add(method("cubism.editor-model.track-source.set-editable", TrackSource.class, "setEditable", "(Z)V"));
        values.add(method("cubism.editor-model.track-source.set-mute", TrackSource.class, "setMute", "(Z)V"));
        values.add(method("cubism.editor-model.track-source.set-repeat", TrackSource.class, "setRepeat", "(Z)V"));
        values.add(method(
                "cubism.editor-model.track-source.parent",
                TrackSource.class,
                "parent",
                "()L" + internal(TrackSource.class) + ";"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-guid.create",
                internal(TrackGuid.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-group.create",
                internal(GroupTrack.class),
                "(L" + internal(SceneSource.class) + ";Ljava/lang/String;L" + internal(Id.class) + ";)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-model.create",
                internal(ModelTrack.class),
                "(L" + internal(SceneSource.class) + ";Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-moc3.create",
                internal(Moc3Track.class),
                "(L" + internal(SceneSource.class) + ";Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-scene.create",
                internal(SceneTrack.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-image.create",
                internal(ImageTrack.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-guide-image.create",
                internal(GuideImageTrack.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-text.create",
                internal(TextTrack.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.track-sound.create",
                internal(SoundTrack.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-source.set-guid",
                TrackSource.class,
                "setGuid",
                "(L" + internal(Id.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-source.set-user-data",
                TrackSource.class,
                "setUserData",
                "(Ljava/util/HashMap;)V"));
        values.add(new StaticSelector(
                "id.timeline-track-shift-utils.instance",
                "cubism.editor-model.timeline-track-shift-utils.instance",
                StaticSelector.Kind.FIELD,
                internal(TrackShiftUtils.class),
                "INSTANCE",
                "L" + internal(TrackShiftUtils.class) + ";",
                StaticSelector.ACCESS_STATIC,
                0));
        values.add(method(
                "cubism.editor-model.timeline-track-shift-utils.shift-track",
                TrackShiftUtils.class,
                "shiftTrack",
                "(L" + internal(TrackSource.class) + ";IZ)V"));
        values.add(method(
                "cubism.editor-model.track-source.handler",
                TrackSource.class,
                "getHandler",
                "()L" + internal(TrackHandler.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-handler.create-sequence-undo",
                TrackHandler.class,
                "createSequenceUndo",
                "(Ljava/lang/String;)L" + internal(Undo.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-handler.create-basic-data-undo",
                TrackHandler.class,
                "createBasicDataUndo",
                "(Ljava/lang/String;)L" + internal(Undo.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-group.link-valid-children",
                GroupTrack.class,
                "getLinkValidChildTracks",
                "()Ljava/util/List;"));
        values.add(method("cubism.editor-model.attr.set-active", Attr.class, "setActive", "(Z)V"));
        values.add(method("cubism.editor-model.attr.freeze-mode", Attr.class, "isFreezeMode", "()Z"));
        values.add(method("cubism.editor-model.attr.set-freeze-mode", Attr.class, "setFreezeMode", "(Z)V"));
        values.add(method("cubism.editor-model.attr.shy-mode", Attr.class, "isShyMode", "()Z"));
        values.add(method("cubism.editor-model.attr.set-shy-mode", Attr.class, "setShyMode", "(Z)V"));
        values.add(method(
                "cubism.editor-model.attr.adapt-type",
                Attr.class,
                "getAdaptType",
                "()L" + internal(AdaptType.class) + ";"));
        values.add(method(
                "cubism.editor-model.attr.set-adapt-type",
                Attr.class,
                "setAdaptType",
                "(L" + internal(AdaptType.class) + ";)V"));
        values.add(
                StaticSelector.classSelector("cubism.editor-model.attr-adapt-type.class", internal(AdaptType.class)));
        values.add(new StaticSelector(
                "id.attr-adapt-type.undefined",
                "cubism.editor-model.attr-adapt-type.undefined",
                StaticSelector.Kind.FIELD,
                internal(AdaptType.class),
                "Undefined",
                "L" + internal(AdaptType.class) + ";",
                StaticSelector.ACCESS_STATIC,
                0));
        values.add(new StaticSelector(
                "id.attr-adapt-type.absolute",
                "cubism.editor-model.attr-adapt-type.absolute",
                StaticSelector.Kind.FIELD,
                internal(AdaptType.class),
                "Absolute",
                "L" + internal(AdaptType.class) + ";",
                StaticSelector.ACCESS_STATIC,
                0));
        values.add(new StaticSelector(
                "id.attr-adapt-type.relative",
                "cubism.editor-model.attr-adapt-type.relative",
                StaticSelector.Kind.FIELD,
                internal(AdaptType.class),
                "Relative",
                "L" + internal(AdaptType.class) + ";",
                StaticSelector.ACCESS_STATIC,
                0));
        values.add(method("cubism.editor-model.attr-f.set-read-only", AttrF.class, "setReadOnly", "(Z)V"));
        values.add(method("cubism.editor-model.attr-f.repeat", AttrF.class, "isRepeat", "()Z"));
        values.add(method("cubism.editor-model.attr-f.set-repeat", AttrF.class, "setRepeat", "(Z)V"));
        values.add(method("cubism.editor-model.attr-f.repeat-min", AttrF.class, "getRepeatMin", "()D"));
        values.add(method("cubism.editor-model.attr-f.set-repeat-min", AttrF.class, "setRepeatMin", "(D)V"));
        values.add(method("cubism.editor-model.attr-f.repeat-max", AttrF.class, "getRepeatMax", "()D"));
        values.add(method("cubism.editor-model.attr-f.set-repeat-max", AttrF.class, "setRepeatMax", "(D)V"));
        values.add(method(
                "cubism.editor-model.track-group.add-child",
                GroupTrack.class,
                "addChild",
                "(L" + internal(TrackSource.class) + ";IZ)V"));
        values.add(method(
                "cubism.editor-model.track-group.remove-child",
                GroupTrack.class,
                "removeChild",
                "(L" + internal(TrackSource.class) + ";Z)Z"));
        values.add(method(
                "cubism.editor-model.form-animation-set.create-keyframe",
                FormAnimationSet.class,
                "createKeyFrame",
                "(L" + internal(ParamControllableGuid.class) + ";IZZZZ)L" + internal(FormObject.class) + ";"));
        values.add(method(
                "cubism.editor-model.form-animation-set.remove-keyframe",
                FormAnimationSet.class,
                "removeKeyFrame",
                "(L" + internal(ParamControllableGuid.class) + ";IZ)V"));
        values.add(method(
                "cubism.editor-model.form-animation-set.reset-keyframe",
                FormAnimationSet.class,
                "resetKeyFrame",
                "(L" + internal(ParamControllableGuid.class) + ";IZ)V"));
        values.add(method(
                "cubism.editor-model.effect-form-edit.set-apply-edit-result",
                FormEditEffect.class,
                "setApplyEditResult",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.effect-form-edit.set-local-form-animation",
                FormEditEffect.class,
                "setLocalFormAnimation",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.effect-form-edit.set-flatten-view",
                FormEditEffect.class,
                "setFlattenView",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.form-animation-set.update-track-instance",
                FormAnimationSet.class,
                "updateTrackInstance",
                "(IZ)V"));
        values.add(method(
                "cubism.editor-model.form-animation-set.prepare-undo",
                FormAnimationSet.class,
                "prepareUndo",
                "()L" + internal(Undo.class) + ";"));
        values.add(method("cubism.editor-model.form.set-updated", FormObject.class, "setUpdated", "()V"));
        values.add(method(
                "cubism.editor-model.drawable-form.set-draw-order", DrawableFormObject.class, "setDrawOrder", "(I)V"));
        values.add(method(
                "cubism.editor-model.drawable-form.set-opacity", DrawableFormObject.class, "setOpacity", "(F)V"));
        values.add(method(
                "cubism.editor-model.deformer-form.set-opacity", DeformerFormObject.class, "setOpacity", "(F)V"));
        values.add(method(
                "cubism.editor-model.rotation-form.set-angle", RotationDeformerFormObject.class, "setAngle", "(F)V"));
        values.add(method(
                "cubism.editor-model.rotation-form.set-origin-x",
                RotationDeformerFormObject.class,
                "setOriginX",
                "(F)V"));
        values.add(method(
                "cubism.editor-model.rotation-form.set-origin-y",
                RotationDeformerFormObject.class,
                "setOriginY",
                "(F)V"));
        values.add(method(
                "cubism.editor-model.rotation-form.set-scale", RotationDeformerFormObject.class, "setScale", "(F)V"));
        values.add(method(
                "cubism.editor-model.rotation-form.set-reflect-x",
                RotationDeformerFormObject.class,
                "setReflectX",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.rotation-form.set-reflect-y",
                RotationDeformerFormObject.class,
                "setReflectY",
                "(Z)V"));
        values.add(
                method("cubism.editor-model.art-path-point.set-width", ArtPathPointFixture.class, "setWidth", "(F)V"));
        values.add(method(
                "cubism.editor-model.art-path-point.set-opacity", ArtPathPointFixture.class, "setOpacity", "(F)V"));
        values.add(method(
                "cubism.editor-model.art-path-point.set-corner", ArtPathPointFixture.class, "setCorner", "(Z)V"));
        values.add(method(
                "cubism.editor-model.spline-curve-point.set-point",
                SplineCurvePointFixture.class,
                "setPoint",
                "(L" + internal(GVector2.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.vector.create", internal(GVector2.class), "(FF)V", StaticSelector.ACCESS_PUBLIC));
        values.add(method("cubism.editor-model.float-color.set-red", FloatColor.class, "setRed", "(F)V"));
        values.add(method("cubism.editor-model.float-color.set-green", FloatColor.class, "setGreen", "(F)V"));
        values.add(method("cubism.editor-model.float-color.set-blue", FloatColor.class, "setBlue", "(F)V"));
        values.add(method("cubism.editor-model.float-color.set-alpha", FloatColor.class, "setAlpha", "(F)V"));
        values.add(method(
                "cubism.editor-model.point-ref.move-to-local",
                PointRef.class,
                "moveToLocal",
                "(L" + internal(GVector2.class) + ";F)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.vector2.create", internal(GVector2.class), "(FF)V", StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.param-controllable-guid.create",
                internal(ParamControllableGuid.class),
                "(Ljava/util/UUID;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.resource-linked-sound.create",
                internal(ResourceLinkedSound.class),
                "(Ljava/io/File;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-sound.replace-resource",
                SoundTrack.class,
                "replaceResource",
                "(L" + internal(ResourceLinkedSound.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.resource-linked-image.create",
                internal(ResourceLinkedImage.class),
                "(Ljava/io/File;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-image.replace-resource",
                ImageTrack.class,
                "replaceResource",
                "(L" + internal(ResourceLinkedImage.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.resource-linked-guide-images.create",
                internal(ResourceLinkedGuideImages.class),
                "(Ljava/io/File;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-guide-image.replace-resource",
                GuideImageTrack.class,
                "replaceResource",
                "(L" + internal(ResourceLinkedGuideImages.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.resource-linked-model.create",
                internal(ResourceLinkedModel.class),
                "(Ljava/io/File;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-model.set-model",
                ModelTrack.class,
                "setModel",
                "(L" + internal(ResourceLinkedModel.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.resource-linked-moc3.create",
                internal(ResourceLinkedMoc3.class),
                "(Ljava/io/File;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-moc3.set-moc3",
                Moc3Track.class,
                "setMoc3",
                "(L" + internal(ResourceLinkedMoc3.class) + ";)V"));
        values.add(StaticSelector.staticMethod(
                "cubism.editor-model.text-layer.create-sample",
                internal(TextLayer.class),
                "createSample",
                "(Ljava/lang/String;)L" + internal(TextLayer.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(
                method("cubism.editor-model.text-layer.set-text", TextLayer.class, "setText", "(Ljava/lang/String;)V"));
        values.add(method(
                "cubism.editor-model.track-text.set-text-layer",
                TextTrack.class,
                "setTextLayer",
                "(L" + internal(TextLayer.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.scene-guid.from-string",
                internal(Id.class),
                "(Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.track-scene.replace-scene",
                SceneTrack.class,
                "replaceScene",
                "(L" + internal(Id.class) + ";Z)V"));
        values.add(method(
                "cubism.editor-model.track-scene.add-time-remap-effect",
                SceneTrack.class,
                "addTimeRemapEffect",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.track-scene.remove-time-remap-effect",
                SceneTrack.class,
                "removeTimeRemapEffect",
                "()V"));
        values.add(method(
                "cubism.editor-model.scene-source.set-tag", SceneSource.class, "setTag", "(Ljava/lang/String;)V"));
        values.add(method(
                "cubism.editor-model.scene-source.set-marker",
                SceneSource.class,
                "setMarker",
                "(Ljava/util/HashMap;)V"));
        values.add(method("cubism.editor-model.movie-info.set-start-frame", MovieInfo.class, "setStartFrame", "(I)V"));
        values.add(method("cubism.editor-model.movie-info.set-duration", MovieInfo.class, "setDuration", "(I)V"));
        values.add(method("cubism.editor-model.movie-info.set-fps", MovieInfo.class, "setFps", "(D)V"));
        values.add(method("cubism.editor-model.movie-info.set-width", MovieInfo.class, "setWidth", "(I)V"));
        values.add(method("cubism.editor-model.movie-info.set-height", MovieInfo.class, "setHeight", "(I)V"));
        values.add(method("cubism.editor-model.scene-document.set-width", SceneDocument.class, "setWidth", "(I)V"));
        values.add(method("cubism.editor-model.scene-document.set-height", SceneDocument.class, "setHeight", "(I)V"));
        values.add(method("cubism.editor-model.movie-info.set-loop-motion", MovieInfo.class, "setLoopMotion", "(Z)V"));
        values.add(method(
                "cubism.editor-model.movie-info.set-workspace-start", MovieInfo.class, "setWorkspaceStart", "(I)V"));
        values.add(
                method("cubism.editor-model.movie-info.set-workspace-end", MovieInfo.class, "setWorkspaceEnd", "(I)V"));
        values.add(method(
                "cubism.editor-model.animation-file-content.add-scene",
                AnimationFileContent.class,
                "addScene",
                "(L" + internal(SceneSource.class) + ";Z)L" + internal(SceneDocument.class) + ";"));
        values.add(method(
                "cubism.editor-model.animation-file-content.delete-scene",
                AnimationFileContent.class,
                "deleteScene",
                "(L" + internal(SceneDocument.class) + ";)V"));
        values.add(
                method("cubism.editor-model.animation.raw-scenes", Animation.class, "rawScenes", "()Ljava/util/List;"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.scene-source.create",
                internal(SceneSource.class),
                "(L" + internal(Animation.class) + ";Ljava/lang/String;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method(
                "cubism.editor-model.scene-source.deep-copy",
                SceneSource.class,
                "deepCopy",
                "(Ljava/lang/Object;)L" + internal(SceneSource.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-source.set-guid",
                SceneSource.class,
                "setGuid",
                "(L" + internal(Id.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.scene-guid.create",
                internal(SceneGuid.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.lambda-undo.create",
                internal(LambdaUndo.class),
                "(Ljava/lang/String;Ljava/lang/Object;L"
                        + internal(UndoAction.class)
                        + ";L"
                        + internal(UndoAction.class)
                        + ";Ljava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method("cubism.editor-model.track-source.solo-switch", TrackSource.class, "soloSwitch", "()Z"));
        values.add(
                method("cubism.editor-model.track-source.set-solo-switch", TrackSource.class, "setSoloSwitch", "(Z)V"));
        values.add(method(
                "cubism.editor-model.track-source.solo-or-visible", TrackSource.class, "isSoloOrVisible", "()Z"));
        values.add(
                method("cubism.editor-model.track-source.internal-offset", TrackSource.class, "internalOffset", "()I"));
        values.add(method(
                "cubism.editor-model.track-source.set-internal-offset",
                TrackSource.class,
                "setInternalOffset",
                "(I)V"));
        values.add(StaticSelector.method(
                "cubism.editor-model.track-source.origin-point",
                internal(TrackSource.class),
                "getOriginPoint",
                "()L" + internal(GVector2.class) + ";",
                StaticSelector.ACCESS_PROTECTED));
        values.add(StaticSelector.method(
                "cubism.editor-model.track-source.set-origin-point",
                internal(TrackSource.class),
                "setOriginPoint",
                "(L" + internal(GVector2.class) + ";)V",
                StaticSelector.ACCESS_PROTECTED));
        values.add(method(
                "cubism.editor-model.scene-source.default-part-curve-type",
                SceneSource.class,
                "defaultPartCurveType",
                "()L" + internal(CurveType.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-source.set-default-part-curve-type",
                SceneSource.class,
                "setDefaultPartCurveType",
                "(L" + internal(CurveType.class) + ";)V"));
        values.add(method("cubism.editor-model.scene-source.lock-marker", SceneSource.class, "isLockMarker", "()Z"));
        values.add(
                method("cubism.editor-model.scene-source.set-lock-marker", SceneSource.class, "setLockMarker", "(Z)V"));
        values.add(method("cubism.editor-model.scene-source.freeze-mode", SceneSource.class, "isFreezeMode", "()Z"));
        values.add(
                method("cubism.editor-model.scene-source.set-freeze-mode", SceneSource.class, "setFreezeMode", "(Z)V"));
        values.add(method("cubism.editor-model.scene-source.freeze-pos", SceneSource.class, "freezePos", "()I"));
        values.add(
                method("cubism.editor-model.scene-source.set-freeze-pos", SceneSource.class, "setFreezePos", "(I)V"));
        values.add(method("cubism.editor-model.scene-source.fix-aspect", SceneSource.class, "isFixAspect", "()Z"));
        values.add(
                method("cubism.editor-model.scene-source.set-fix-aspect", SceneSource.class, "setFixAspect", "(Z)V"));
        values.add(method(
                "cubism.editor-model.scene-source.export-motion-file", SceneSource.class, "isExportMotionFile", "()Z"));
        values.add(method(
                "cubism.editor-model.scene-source.set-export-motion-file",
                SceneSource.class,
                "setExportMotionFile",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.scene-source.loop-motion-edit-assist",
                SceneSource.class,
                "isLoopMotionEditAssist",
                "()Z"));
        values.add(method(
                "cubism.editor-model.scene-source.set-loop-motion-edit-assist",
                SceneSource.class,
                "setLoopMotionEditAssist",
                "(Z)V"));
        values.add(method("cubism.editor-model.movie-info.fade-in-msec", MovieInfo.class, "fadeInMsec", "()I"));
        values.add(method("cubism.editor-model.movie-info.set-fade-in-msec", MovieInfo.class, "setFadeInMsec", "(I)V"));
        values.add(method("cubism.editor-model.movie-info.fade-out-msec", MovieInfo.class, "fadeOutMsec", "()I"));
        values.add(
                method("cubism.editor-model.movie-info.set-fade-out-msec", MovieInfo.class, "setFadeOutMsec", "(I)V"));
        values.add(method(
                "cubism.editor-model.movie-info.bezier-restricted", MovieInfo.class, "isBezierRestricted", "()Z"));
        values.add(method(
                "cubism.editor-model.movie-info.set-bezier-restricted",
                MovieInfo.class,
                "setBezierRestricted",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.movie-info.background",
                MovieInfo.class,
                "backgroundColor",
                "()L" + internal(HostColor.class) + ";"));
        values.add(method(
                "cubism.editor-model.movie-info.set-background",
                MovieInfo.class,
                "setBackgroundColor",
                "(L" + internal(HostColor.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.movie-info.frame-index-type",
                MovieInfo.class,
                "frameIndexType",
                "()L" + internal(HostFrameIndexType.class) + ";"));
        values.add(method(
                "cubism.editor-model.movie-info.set-frame-index-type",
                MovieInfo.class,
                "setFrameIndexType",
                "(L" + internal(HostFrameIndexType.class) + ";)V"));
        values.add(method("cubism.editor-model.movie-info.duration-lock", MovieInfo.class, "isDurationLock", "()Z"));
        values.add(
                method("cubism.editor-model.movie-info.set-duration-lock", MovieInfo.class, "setDurationLock", "(Z)V"));
        values.add(method(
                "cubism.editor-model.scene-source.target-version",
                SceneSource.class,
                "targetVersion",
                "()L" + internal(HostAnimTargetVersion.class) + ";"));
        values.add(method(
                "cubism.editor-model.scene-source.set-target-version",
                SceneSource.class,
                "setTargetVersion",
                "(L" + internal(HostAnimTargetVersion.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.animation.target-version",
                Animation.class,
                "targetVersion",
                "()L" + internal(HostAnimTargetVersion.class) + ";"));
        values.add(method(
                "cubism.editor-model.animation.set-target-version",
                Animation.class,
                "setTargetVersion",
                "(L" + internal(HostAnimTargetVersion.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.animation.smooth-curve-legacy-mode",
                Animation.class,
                "isSmoothCurveLegacyMode",
                "()Z"));
        values.add(method(
                "cubism.editor-model.animation.set-smooth-curve-legacy-mode",
                Animation.class,
                "setSmoothCurveLegacyMode",
                "(Z)V"));
        values.add(StaticSelector.classSelector("cubism.editor-model.color.class", internal(HostColor.class)));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.color.create",
                internal(HostColor.class),
                "(FFFF)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method("cubism.editor-model.color.red", HostColor.class, "getRed", "()F"));
        values.add(method("cubism.editor-model.color.green", HostColor.class, "getGreen", "()F"));
        values.add(method("cubism.editor-model.color.blue", HostColor.class, "getBlue", "()F"));
        values.add(method("cubism.editor-model.color.alpha", HostColor.class, "getAlpha", "()F"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.anim-target-version.class", internal(HostAnimTargetVersion.class)));
        values.add(StaticSelector.field(
                "cubism.editor-model.anim-target-version.unselected",
                internal(HostAnimTargetVersion.class),
                "UNSELECTED",
                "L" + internal(HostAnimTargetVersion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.anim-target-version.for-movie",
                internal(HostAnimTargetVersion.class),
                "FOR_MOVIE",
                "L" + internal(HostAnimTargetVersion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.anim-target-version.for-unity-sdk",
                internal(HostAnimTargetVersion.class),
                "FOR_UNITY_SDK",
                "L" + internal(HostAnimTargetVersion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.anim-target-version.for-sdk",
                internal(HostAnimTargetVersion.class),
                "FOR_SDK",
                "L" + internal(HostAnimTargetVersion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.anim-target-version.for-ae-plugin",
                internal(HostAnimTargetVersion.class),
                "FOR_AE_PLUGIN",
                "L" + internal(HostAnimTargetVersion.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.frame-index-type.class", internal(HostFrameIndexType.class)));
        values.add(StaticSelector.field(
                "cubism.editor-model.frame-index-type.zero-index",
                internal(HostFrameIndexType.class),
                "ZERO_INDEX",
                "L" + internal(HostFrameIndexType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(StaticSelector.field(
                "cubism.editor-model.frame-index-type.one-index",
                internal(HostFrameIndexType.class),
                "ONE_INDEX",
                "L" + internal(HostFrameIndexType.class) + ";",
                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
        values.add(method(
                "cubism.editor-model.movie-info.center",
                MovieInfo.class,
                "center",
                "()L" + internal(GVector2.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-source.visual-effect",
                TrackSource.class,
                "visualEffect",
                "()L" + internal(VisualDefaultEffect.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-source.sound-effect",
                TrackSource.class,
                "soundEffect",
                "()L" + internal(SoundDefaultEffect.class) + ";"));
        values.add(method(
                "cubism.editor-model.track-guide-image.guide-image-effect",
                GuideImageTrack.class,
                "guideImageEffect",
                "()L" + internal(GuideImageDefaultEffect.class) + ";"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-visual-default.class", internal(VisualDefaultEffect.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-sound-default.class", internal(SoundDefaultEffect.class)));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.effect-guide-image-default.class", internal(GuideImageDefaultEffect.class)));
        values.add(StaticSelector.classSelector("cubism.editor-model.ld-color.class", internal(LDColor.class)));
        values.add(method("cubism.editor-model.ld-color.red01", LDColor.class, "red01", "()F"));
        values.add(method("cubism.editor-model.ld-color.green01", LDColor.class, "green01", "()F"));
        values.add(method("cubism.editor-model.ld-color.blue01", LDColor.class, "blue01", "()F"));
        values.add(method("cubism.editor-model.ld-color.alpha01", LDColor.class, "alpha01", "()F"));
        values.add(method("cubism.editor-model.text-layer.font", TextLayer.class, "font", "()Ljava/awt/Font;"));
        values.add(method("cubism.editor-model.text-layer.font-size", TextLayer.class, "fontSize", "()F"));
        values.add(method(
                "cubism.editor-model.text-layer.fill-color",
                TextLayer.class,
                "fillColor",
                "()L" + internal(LDColor.class) + ";"));
        values.add(method(
                "cubism.editor-model.text-layer.draw-color",
                TextLayer.class,
                "drawColor",
                "()L" + internal(LDColor.class) + ";"));
        values.add(method("cubism.editor-model.text-layer.stroke-width", TextLayer.class, "strokeWidth", "()F"));
        values.add(method("cubism.editor-model.text-layer.line-feed", TextLayer.class, "lineFeed", "()F"));
        values.add(method("cubism.editor-model.text-layer.vertical-line", TextLayer.class, "verticalLine", "()Z"));
        values.add(method("cubism.editor-model.text-layer.text-align", TextLayer.class, "textAlign", "()I"));
        values.add(method("cubism.editor-model.text-layer.cap", TextLayer.class, "cap", "()I"));
        values.add(method("cubism.editor-model.text-layer.join", TextLayer.class, "join", "()I"));
        values.add(method("cubism.editor-model.text-layer.miter-limit", TextLayer.class, "miterLimit", "()F"));
        values.add(method(
                "cubism.editor-model.track-source.setup",
                TrackSource.class,
                "setup",
                "(L" + internal(SceneSource.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-source.setup-visual-handler",
                TrackSource.class,
                "setupVisualHandler",
                "(L" + internal(GVector2.class) + ";L" + internal(GVector2.class) + ";L" + internal(GVector2.class)
                        + ";)V"));
        values.add(method(
                "cubism.editor-model.track-source.setup-sound-handler", TrackSource.class, "setupSoundHandler", "()V"));
        values.add(method("cubism.editor-model.track-source.set-dirty", TrackSource.class, "setDirty", "()V"));
        values.add(method(
                "cubism.editor-model.track-image.set-image",
                ImageTrack.class,
                "setImage",
                "(L" + internal(ResourceLinkedImage.class) + ";L" + internal(MovieInfo.class) + ";L"
                        + internal(GVector2.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-sound.set-movie",
                SoundTrack.class,
                "setMovie",
                "(L" + internal(ResourceLinkedSound.class) + ";L" + internal(MovieInfo.class) + ";L"
                        + internal(GVector2.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-sound.resource-duration",
                SoundTrack.class,
                "resourceDuration",
                "(L" + internal(MovieInfo.class) + ";)I"));
        values.add(method(
                "cubism.editor-model.track-guide-image.set-guide-images",
                GuideImageTrack.class,
                "setGuideImages",
                "(L" + internal(ResourceLinkedGuideImages.class) + ";L" + internal(MovieInfo.class) + ";L"
                        + internal(GVector2.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-guide-image.set-guide-image-effect",
                GuideImageTrack.class,
                "setGuideImageEffect",
                "(L" + internal(GuideImageDefaultEffect.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.track-text.set-layout",
                TextTrack.class,
                "setLayout",
                "(L" + internal(MovieInfo.class) + ";L" + internal(GVector2.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.effect-manager.add-effect",
                EffectManager.class,
                "addEffect",
                "(L" + internal(Effect.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.effect-guide-image-default.create",
                internal(GuideImageDefaultEffect.class),
                "(L" + internal(GuideImageTrack.class) + ";)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.resource-linked-guide-images.create-empty",
                internal(ResourceLinkedGuideImages.class),
                "()V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.ld-color.create-rgba",
                internal(LDColor.class),
                "(IIII)V",
                StaticSelector.ACCESS_PUBLIC));
        values.add(method("cubism.editor-model.text-layer.set-font", TextLayer.class, "setFont", "(Ljava/awt/Font;)V"));
        values.add(method("cubism.editor-model.text-layer.set-font-size", TextLayer.class, "setFontSize", "(F)V"));
        values.add(method(
                "cubism.editor-model.text-layer.set-fill-color",
                TextLayer.class,
                "setFillColor",
                "(L" + internal(LDColor.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.text-layer.set-draw-color",
                TextLayer.class,
                "setDrawColor",
                "(L" + internal(LDColor.class) + ";)V"));
        values.add(
                method("cubism.editor-model.text-layer.set-stroke-width", TextLayer.class, "setStrokeWidth", "(F)V"));
        values.add(method("cubism.editor-model.text-layer.set-line-feed", TextLayer.class, "setLineFeed", "(F)V"));
        values.add(
                method("cubism.editor-model.text-layer.set-vertical-line", TextLayer.class, "setVerticalLine", "(Z)V"));
        values.add(method("cubism.editor-model.text-layer.set-text-align", TextLayer.class, "setTextAlign", "(I)V"));
        values.add(method("cubism.editor-model.text-layer.set-cap", TextLayer.class, "setCap", "(I)V"));
        values.add(method("cubism.editor-model.text-layer.set-join", TextLayer.class, "setJoin", "(I)V"));
        values.add(method("cubism.editor-model.text-layer.set-miter-limit", TextLayer.class, "setMiterLimit", "(F)V"));
        values.add(method("cubism.editor-model.text-layer.set-dirty", TextLayer.class, "setDirty", "()V"));
        values.add(method(
                "cubism.editor-model.effect-parameter.parameter-group-list",
                ParamEffect.class,
                "parameterGroupList",
                "()Ljava/util/List;"));
        values.add(StaticSelector.classSelector(
                "cubism.editor-model.mv-parameter-group.class", internal(ParameterGroup.class)));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.id",
                ParameterGroup.class,
                "id",
                "()L" + internal(Id.class) + ";"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.guid",
                ParameterGroup.class,
                "guid",
                "()L" + internal(Id.class) + ";"));
        values.add(method("cubism.editor-model.mv-parameter-group.shy-mode", ParameterGroup.class, "isShyMode", "()Z"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.set-shy-mode", ParameterGroup.class, "setShyMode", "(Z)V"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.freeze-mode", ParameterGroup.class, "isFreezeMode", "()Z"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.set-freeze-mode",
                ParameterGroup.class,
                "setFreezeMode",
                "(Z)V"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.expanded",
                ParameterGroup.class,
                "expanded",
                "()Ljava/lang/Boolean;"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.set-expanded",
                ParameterGroup.class,
                "setExpanded",
                "(Ljava/lang/Boolean;)V"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.attr-frame-step",
                ParameterGroup.class,
                "attrFrameStep",
                "()L" + internal(AttrI.class) + ";"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr",
                ParameterGroup.class,
                "getOrCreateFrameStepAttr",
                "()L" + internal(AttrI.class) + ";"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.set-frame-step-attr",
                ParameterGroup.class,
                "setFrameStepAttr",
                "(L" + internal(AttrI.class) + ";)V"));
        values.add(method(
                "cubism.editor-model.mv-parameter-group.delete-frame-step-attr",
                ParameterGroup.class,
                "deleteFrameStepAttr",
                "()V"));
        values.add(method(
                "cubism.editor-model.effect-visual-default.attr-frame-step",
                VisualDefaultEffect.class,
                "attrFrameStep",
                "()L" + internal(AttrI.class) + ";"));
        values.add(method(
                "cubism.editor-model.effect-visual-default.set-attr-frame-step",
                VisualDefaultEffect.class,
                "setAttrFrameStep",
                "(L" + internal(AttrI.class) + ";)V"));
        values.add(StaticSelector.constructor(
                "cubism.editor-model.undo-add-or-remove-step-frame.create",
                internal(UndoAddOrRemoveStepFrame.class),
                "(L" + internal(ParameterGroup.class) + ";L" + internal(AttrI.class) + ";Z)V",
                StaticSelector.ACCESS_PUBLIC));
        return List.copyOf(values);
    }
}

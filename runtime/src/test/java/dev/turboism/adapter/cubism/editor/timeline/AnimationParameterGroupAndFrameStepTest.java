package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineReadSelectorContract;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationParameterGroup;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link AnimationParameterGroup} projection, property mutations, native non-destructive
 * parameter-group and visual-default {@code attrFrameStep} ({@code CMvAttrI}) lifecycle with
 * {@code UndoAddOrRemove_StepFrame}, float Bezier curve preservation, and 4-phase event-driven
 * {@link AnimationParameterGroupLifecycleEvent} delivery including veto and host undo/redo callbacks.
 */
final class AnimationParameterGroupAndFrameStepTest {

    @Test
    void parameterGroupsProjectPropertiesAndUndoRedoCleanly() {
        final FakeHost host = new FakeHost();
        final AnimationParameterGroupLifecycleEvents events = new AnimationParameterGroupLifecycleEvents();
        final ProjectedTrack track = createModelTrack(host, events);

        final List<AnimationParameterGroup> groups = track.parameterGroups();
        assertEquals(2, groups.size());

        final AnimationParameterGroup g0 = groups.get(0);
        assertEquals("ParamGroupHead", g0.id());
        assertEquals(Optional.of("guid-group-head"), g0.guid());
        assertFalse(g0.shyMode());
        assertFalse(g0.freezeMode());
        assertEquals(Optional.empty(), g0.expanded());
        assertFalse(g0.isExpanded());

        final AnimationParameterGroup g1 = groups.get(1);
        assertEquals("ParamGroupBody", g1.id());
        assertEquals(Optional.empty(), g1.guid());
        assertTrue(g1.shyMode());
        assertTrue(g1.freezeMode());
        assertEquals(Optional.of(Boolean.TRUE), g1.expanded());
        assertTrue(g1.isExpanded());

        // Mutate shyMode, freezeMode, expanded and verify undo/redo
        g0.setShyMode(true);
        assertTrue(g0.shyMode());
        host.undoLast();
        assertFalse(g0.shyMode());
        host.redoLast();
        assertTrue(g0.shyMode());

        g0.setFreezeMode(true);
        assertTrue(g0.freezeMode());
        host.undoLast();
        assertFalse(g0.freezeMode());
        host.redoLast();
        assertTrue(g0.freezeMode());

        g0.setExpanded(true);
        assertEquals(Optional.of(Boolean.TRUE), g0.expanded());
        assertTrue(g0.isExpanded());
        g0.setExpanded((Boolean) null);
        assertEquals(Optional.empty(), g0.expanded());
        host.undoLast();
        assertEquals(Optional.of(Boolean.TRUE), g0.expanded());
        host.redoLast();
        assertEquals(Optional.empty(), g0.expanded());
    }

    @Test
    void parameterGroupFrameStepUsesUndoAddOrRemoveStepFrameAndPreservesFloatBezierCurves() {
        final FakeHost host = new FakeHost();
        final AnimationParameterGroupLifecycleEvents events = new AnimationParameterGroupLifecycleEvents();
        final ProjectedTrack track = createModelTrack(host, events);

        // Seed a float Bezier curve on the same track and snapshot its state
        final FakeAttrF floatCurve = host.floatParamAttr;
        assertEquals(2, floatCurve.keyframes.size());
        assertEquals("BEZIER", floatCurve.curveTypes.get(0));
        assertEquals(12.5f, floatCurve.outHandlePos, 1e-6f);

        final AnimationParameterGroup group = track.parameterGroups().get(0);
        assertEquals(Optional.empty(), group.frameStepAttribute());

        // Create native frame-step attribute
        final AnimationAttribute created = group.getOrCreateFrameStepAttribute();
        assertEquals(AnimationAttributeKind.INTEGER, created.kind());
        assertNotNull(host.groupHead.attrFrameStep);
        assertEquals(1, host.stepFrameUndos.size());
        assertTrue(host.stepFrameUndos.get(0).isAdd);
        assertSame(host.groupHead, host.stepFrameUndos.get(0).group);
        assertSame(host.groupHead.attrFrameStep, host.stepFrameUndos.get(0).attr);

        // Idempotent second call does not create another undo entry
        final int undoCountBefore = host.undoStack.size();
        final AnimationAttribute again = group.getOrCreateFrameStepAttribute();
        assertEquals(created.id(), again.id());
        assertEquals(undoCountBefore, host.undoStack.size());

        // Write integer step keyframes (e.g., 2s at frame 0, 3s at frame 12)
        created.setKeyframe(0, 2);
        created.setKeyframe(12, 3);
        assertEquals(2, host.groupHead.attrFrameStep.intValues.get(0));
        assertEquals(3, host.groupHead.attrFrameStep.intValues.get(12));

        // Undo create -> attrFrameStep removed; Redo -> attrFrameStep restored with its keyframes
        // (First undo the two integer keyframe writes, then undo creation)
        host.undoLast();
        host.undoLast();
        host.undoLast();
        assertNull(host.groupHead.attrFrameStep);
        assertEquals(Optional.empty(), group.frameStepAttribute());
        host.redoLast();
        assertNotNull(host.groupHead.attrFrameStep);
        assertTrue(group.frameStepAttribute().isPresent());

        // Replace frame-step attribute with another host CMvAttrI and verify Undo/Redo
        final FakeAttrI originalAttr = host.groupHead.attrFrameStep;
        final AnimationAttribute replacementProjection =
                track.parameterGroups().get(1).getOrCreateFrameStepAttribute();
        final FakeAttrI replacementAttr = host.groupBody.attrFrameStep;
        group.setFrameStepAttribute(replacementProjection);
        assertSame(replacementAttr, host.groupHead.attrFrameStep);
        host.undoLast();
        assertSame(originalAttr, host.groupHead.attrFrameStep);
        host.redoLast();
        assertSame(replacementAttr, host.groupHead.attrFrameStep);

        // Delete frame-step attribute -> returns true, Undo restores, Redo deletes, second delete returns false
        assertTrue(group.deleteFrameStepAttribute());
        assertNull(host.groupHead.attrFrameStep);
        assertFalse(group.deleteFrameStepAttribute());
        host.undoLast();
        assertSame(replacementAttr, host.groupHead.attrFrameStep);
        host.redoLast();
        assertNull(host.groupHead.attrFrameStep);

        // Verify float Bezier curve was completely untouched throughout all operations
        assertEquals(2, floatCurve.keyframes.size());
        assertEquals(0.0, floatCurve.keyframes.get(0), 1e-6);
        assertEquals(1.0, floatCurve.keyframes.get(30), 1e-6);
        assertEquals("BEZIER", floatCurve.curveTypes.get(0));
        assertEquals(12.5f, floatCurve.outHandlePos, 1e-6f);
    }

    @Test
    void visualDefaultFrameStepReadWriteReplaceAndFailClosedValidation() {
        final FakeHost host = new FakeHost();
        final AnimationParameterGroupLifecycleEvents events = new AnimationParameterGroupLifecycleEvents();
        final ProjectedTrack track = createModelTrack(host, events);

        final Optional<AnimationAttribute> initial = track.visualFrameStepAttribute();
        assertTrue(initial.isPresent());
        assertEquals(AnimationAttributeKind.INTEGER, initial.get().kind());

        // Write integer keyframe to visual-default frame step
        initial.get().setKeyframe(6, 4);
        assertEquals(4, host.visualEffect.attrFrameStep.intValues.get(6));

        // Clear visual frame-step attribute and verify undo/redo
        final FakeAttrI oldVisualAttr = host.visualEffect.attrFrameStep;
        track.setVisualFrameStepAttribute(null);
        assertNull(host.visualEffect.attrFrameStep);
        assertEquals(Optional.empty(), track.visualFrameStepAttribute());
        host.undoLast();
        assertSame(oldVisualAttr, host.visualEffect.attrFrameStep);
        host.redoLast();
        assertNull(host.visualEffect.attrFrameStep);

        // Replace with a host-backed INTEGER attribute
        final AnimationAttribute groupAttr = track.parameterGroups().get(0).getOrCreateFrameStepAttribute();
        track.setVisualFrameStepAttribute(groupAttr);
        assertSame(host.groupHead.attrFrameStep, host.visualEffect.attrFrameStep);

        // Negative: non-host-backed or non-INTEGER attribute fails before opening ACEditMode
        final int undoBefore = host.undoStack.size();
        assertThrows(
                IllegalArgumentException.class,
                () -> track.setVisualFrameStepAttribute(new FakeNonHostIntegerAttribute()));
        assertEquals(undoBefore, host.undoStack.size());

        // Negative: track without CMvEffect_VisualDefault returns empty on read and throws
        // UnsupportedOperationException on write
        final ProjectedTrack soundTrack = createSoundTrack(host, events);
        assertEquals(Optional.empty(), soundTrack.visualFrameStepAttribute());
        assertEquals(List.of(), soundTrack.parameterGroups());
        assertThrows(UnsupportedOperationException.class, () -> soundTrack.setVisualFrameStepAttribute(null));
    }

    @Test
    void lifecycleEventsDeliverFourPhasesSupportVetoAndEmitUndoRedoCallback() throws Exception {
        final FakeHost host = new FakeHost();
        final AnimationParameterGroupLifecycleEvents events = new AnimationParameterGroupLifecycleEvents();
        final List<String> observed = new CopyOnWriteArrayList<>();
        final AtomicReference<String> vetoReason = new AtomicReference<>();
        final CountDownLatch createSettled = new CountDownLatch(1);
        final CountDownLatch undoRedoSettled = new CountDownLatch(1);

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        try {
            final PluginEventOwnerKey owner = broker.pluginOwner("test.param-group");
            broker.subscribe(owner, AnimationParameterGroupLifecycleEvent.BeforeVeto.class, e -> {
                observed.add("BeforeVeto:" + e.operation());
                final String reason = vetoReason.get();
                if (reason != null) {
                    e.cancel(reason);
                }
            });
            broker.subscribe(
                    owner,
                    AnimationParameterGroupLifecycleEvent.Before.class,
                    e -> observed.add("Before:" + e.operation()));
            broker.subscribe(
                    owner, AnimationParameterGroupLifecycleEvent.On.class, e -> observed.add("On:" + e.operation()));
            broker.subscribe(owner, AnimationParameterGroupLifecycleEvent.After.class, e -> {
                observed.add("After:" + e.operation() + ":" + e.succeeded());
                if (e.operation() == AnimationParameterGroupLifecycleEvent.Operation.CREATE_FRAME_STEP_ATTRIBUTE) {
                    createSettled.countDown();
                }
                if (e.operation() == AnimationParameterGroupLifecycleEvent.Operation.UNDO_REDO_STATE_CHANGED) {
                    undoRedoSettled.countDown();
                }
            });
            events.attachEventBroker(broker);

            final ProjectedTrack track = createModelTrack(host, events);
            final AnimationParameterGroup group = track.parameterGroups().get(0);

            // 1. Vetoed operation does not mutate host or open ACEditMode
            vetoReason.set("policy-blocked");
            final AnimationParameterGroupVetoedException vetoed =
                    assertThrows(AnimationParameterGroupVetoedException.class, () -> group.setShyMode(true));
            assertEquals(AnimationParameterGroupLifecycleEvent.Operation.SET_SHY_MODE, vetoed.operation());
            assertEquals("policy-blocked", vetoed.vetoReason());
            assertFalse(group.shyMode());
            assertTrue(host.undoStack.isEmpty());

            // 2. Admitted create emits BeforeVeto -> Before -> On -> After(true)
            vetoReason.set(null);
            observed.clear();
            group.getOrCreateFrameStepAttribute();
            assertTrue(createSettled.await(5, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:CREATE_FRAME_STEP_ATTRIBUTE",
                            "Before:CREATE_FRAME_STEP_ATTRIBUTE",
                            "On:CREATE_FRAME_STEP_ATTRIBUTE",
                            "After:CREATE_FRAME_STEP_ATTRIBUTE:true"),
                    observed);

            // 3. Host undo triggers UNDO_REDO_STATE_CHANGED via UNDO_LISTENER_CLASS (no timer/polling)
            observed.clear();
            host.undoLast();
            assertTrue(undoRedoSettled.await(5, TimeUnit.SECONDS));
            assertTrue(observed.contains("On:UNDO_REDO_STATE_CHANGED"));
            assertTrue(observed.contains("After:UNDO_REDO_STATE_CHANGED:true"));
        } finally {
            events.detachEventBroker();
        }
    }

    @Test
    void permissionCheckedFacadeDefersSemanticLifecycleAcrossAllSevenWritePathsAndNoOpShortCircuits() {
        final FakeHost host = new FakeHost();
        final AnimationParameterGroupLifecycleEvents domainEvents = new AnimationParameterGroupLifecycleEvents();
        final ProjectedTrack rawTrack = createModelTrack(host, domainEvents);
        final AnimationParameterGroup rawGroupHead = rawTrack.parameterGroups().get(0);
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(rawTrack));
        assertTrue(DeferredSemanticLifecycleScope.isVetoGuarded(rawGroupHead));

        final List<String> semanticEvents = new CopyOnWriteArrayList<>();
        final List<String> domainObserved = new CopyOnWriteArrayList<>();
        final AtomicReference<String> vetoReason = new AtomicReference<>();

        final EditorObjectLifecycleCoordinator lifecycle = new EditorObjectLifecycleCoordinator();
        lifecycle
                .semantic()
                .register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                        Stubs.pluginDescriptor("semantic.param-group"),
                        List.of(new SemanticOperationHooks() {
                            @Override
                            public void beforeCubismOperation(final CubismOperationEvent event) {
                                assertEquals(CubismOperationOrigin.TURBOISM_API, event.origin());
                                semanticEvents.add("before:" + event.operation() + ":"
                                        + event.subjectId().orElse(""));
                            }

                            @Override
                            public void onCubismOperationConfirmed(final CubismOperationEvent event) {
                                assertEquals(CubismOperationOrigin.TURBOISM_API, event.origin());
                                semanticEvents.add("on:" + event.operation() + ":"
                                        + event.subjectId().orElse(""));
                            }

                            @Override
                            public void afterCubismOperation(final CubismOperationEvent event) {
                                assertEquals(CubismOperationOrigin.TURBOISM_API, event.origin());
                                semanticEvents.add("after:" + event.operation() + ":"
                                        + event.subjectId().orElse(""));
                            }
                        }),
                        Stubs.noopLogger()));

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        try {
            final PluginEventOwnerKey owner = broker.pluginOwner("test.param-group.facade");
            broker.subscribe(owner, AnimationParameterGroupLifecycleEvent.BeforeVeto.class, e -> {
                domainObserved.add("BeforeVeto:" + e.operation());
                final String reason = vetoReason.get();
                if (reason != null) {
                    e.cancel(reason);
                }
            });
            broker.subscribe(
                    owner,
                    AnimationParameterGroupLifecycleEvent.Before.class,
                    e -> domainObserved.add("Before:" + e.operation()));
            broker.subscribe(
                    owner,
                    AnimationParameterGroupLifecycleEvent.On.class,
                    e -> domainObserved.add("On:" + e.operation()));
            broker.subscribe(
                    owner,
                    AnimationParameterGroupLifecycleEvent.After.class,
                    e -> domainObserved.add("After:" + e.operation() + ":" + e.succeeded()));
            domainEvents.attachEventBroker(broker);

            final CubismFacadeImpl facade = createFacadeForTrack(rawTrack, lifecycle);
            final AnimationTrack track = facade.model()
                    .active()
                    .animationDocuments()
                    .get(0)
                    .scenes()
                    .get(0)
                    .tracks()
                    .get(0);
            final AnimationParameterGroup groupHead = track.parameterGroups().get(0);
            final AnimationParameterGroup groupBody = track.parameterGroups().get(1);
            final AnimationAttribute visualAttr =
                    track.visualFrameStepAttribute().orElseThrow();

            // 1. No-op short-circuit #3: deleteFrameStepAttribute when existing == null -> zero semantic/domain events
            assertFalse(groupHead.deleteFrameStepAttribute());
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), semanticEvents);
            assertEquals(List.of(), domainObserved);

            // 2. Vetoed across all 7 write entry points -> zero semantic events and host/undo untouched
            vetoReason.set("policy-denied");
            assertThrows(AnimationParameterGroupVetoedException.class, () -> groupHead.setShyMode(true));
            assertThrows(AnimationParameterGroupVetoedException.class, () -> groupHead.setFreezeMode(true));
            assertThrows(AnimationParameterGroupVetoedException.class, () -> groupHead.setExpanded(Boolean.TRUE));
            assertThrows(AnimationParameterGroupVetoedException.class, groupHead::getOrCreateFrameStepAttribute);
            assertThrows(
                    AnimationParameterGroupVetoedException.class, () -> groupHead.setFrameStepAttribute(visualAttr));
            assertThrows(AnimationParameterGroupVetoedException.class, () -> track.setVisualFrameStepAttribute(null));
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), semanticEvents);
            assertTrue(host.undoStack.isEmpty());

            // Admit creating a frame step on groupBody so we can also test vetoed deleteFrameStepAttribute
            vetoReason.set(null);
            final AnimationAttribute bodyAttr = groupBody.getOrCreateFrameStepAttribute();
            lifecycle.semantic().awaitIdle();
            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupBody",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupBody",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupBody"),
                    semanticEvents);
            semanticEvents.clear();
            domainObserved.clear();

            // Vetoed deleteFrameStepAttribute when existing != null -> zero semantic events
            vetoReason.set("policy-denied-delete");
            assertThrows(AnimationParameterGroupVetoedException.class, groupBody::deleteFrameStepAttribute);
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), semanticEvents);
            assertNotNull(host.groupBody.attrFrameStep);

            // 3. No-op short-circuit #1 & #2 on real ProjectedParameterGroup -> zero semantic & domain events
            vetoReason.set(null);
            domainObserved.clear();
            groupBody.getOrCreateFrameStepAttribute();
            groupBody.setFrameStepAttribute(bodyAttr);
            lifecycle.semantic().awaitIdle();
            assertEquals(List.of(), semanticEvents);
            assertEquals(List.of(), domainObserved);

            // 4. Admitted across all 7 write entry points -> full Before/On/After in order
            groupHead.setShyMode(true);
            lifecycle.semantic().awaitIdle();
            groupHead.setFreezeMode(true);
            lifecycle.semantic().awaitIdle();
            groupHead.setExpanded(Boolean.TRUE);
            lifecycle.semantic().awaitIdle();
            groupHead.getOrCreateFrameStepAttribute();
            lifecycle.semantic().awaitIdle();
            groupHead.setFrameStepAttribute(bodyAttr);
            lifecycle.semantic().awaitIdle();
            assertTrue(groupHead.deleteFrameStepAttribute());
            lifecycle.semantic().awaitIdle();
            track.setVisualFrameStepAttribute(null);
            lifecycle.semantic().awaitIdle();

            assertEquals(
                    List.of(
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "before:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "on:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "after:UPDATE_ANIMATION_TRACK:ParamGroupHead",
                            "before:UPDATE_ANIMATION_TRACK:track-model-1",
                            "on:UPDATE_ANIMATION_TRACK:track-model-1",
                            "after:UPDATE_ANIMATION_TRACK:track-model-1"),
                    semanticEvents);
        } finally {
            domainEvents.detachEventBroker();
            lifecycle.close();
        }
    }

    private static CubismFacadeImpl createFacadeForTrack(
            final AnimationTrack track, final EditorObjectLifecycleCoordinator lifecycle) {
        final AnimationScene scene = (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> "scene-model-1";
                    case "tracks" -> List.of(track);
                    default -> null;
                });
        final AnimationDocument doc = (AnimationDocument) Proxy.newProxyInstance(
                AnimationDocument.class.getClassLoader(),
                new Class<?>[] {AnimationDocument.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "animationName" -> "AnimModel";
                    case "scenes" -> List.of(scene);
                    default -> null;
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ModelId("ModelAnim");
                    case "animationDocuments" -> List.of(doc);
                    default -> null;
                });
        final CubismPermissionGate gate = new CubismPermissionGate(
                "plugin.param-group.test",
                List.of(
                        Stubs.permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                        Stubs.permission(CubismFacadeImpl.MODEL_WRITE_PERMISSION)),
                ignored -> {},
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        return CubismFacadeImpl.builder(RecordingHostSnapshotSource.empty(), gate)
                .modelAccess((CubismModelAccess) () -> model)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> true)
                .build();
    }

    // ------------------------------------------------------------------
    // Test fixture & FakeHost
    // ------------------------------------------------------------------

    private static ProjectedTrack createModelTrack(
            final FakeHost host, final AnimationParameterGroupLifecycleEvents events) {
        final VerifiedMemberResolver resolver = buildResolver();
        final EditorAnimationTimelineAccess access = new EditorAnimationTimelineAccess(
                resolver, (id, m) -> {}, "doc-1", new Object(), null, null, null, events, null);
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver, (id, m) -> {}, "doc-1", new Object(), null);
        return new ProjectedTrack(
                core,
                access,
                host.modelTrack,
                host.sceneSource,
                host.fileContent,
                "track-model-1",
                "ModelTrack",
                AnimationTrackKind.LIVE2D_MODEL,
                0,
                120,
                List.of(),
                true,
                true,
                false,
                false,
                false,
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
    }

    private static ProjectedTrack createSoundTrack(
            final FakeHost host, final AnimationParameterGroupLifecycleEvents events) {
        final VerifiedMemberResolver resolver = buildResolver();
        final EditorAnimationTimelineAccess access = new EditorAnimationTimelineAccess(
                resolver, (id, m) -> {}, "doc-1", new Object(), null, null, null, events, null);
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(resolver, (id, m) -> {}, "doc-1", new Object(), null);
        return new ProjectedTrack(
                core,
                access,
                host.soundTrack,
                host.sceneSource,
                host.fileContent,
                "track-sound-1",
                "SoundTrack",
                AnimationTrackKind.SOUND,
                0,
                120,
                List.of(),
                true,
                true,
                false,
                false,
                false,
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
    }

    private static VerifiedMemberResolver buildResolver() {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(classSelector("cubism.editor-model.animation-file-content.class", FakeFileContent.class));
        selectors.add(classSelector("cubism.editor-model.scene-document.class", FakeSceneDocument.class));
        selectors.add(classSelector("cubism.editor-model.effect-manager.class", FakeEffectManager.class));
        selectors.add(classSelector("cubism.editor-model.effect.class", FakeEffect.class));
        selectors.add(classSelector("cubism.editor-model.effect-parameter.class", FakeParameterEffect.class));
        selectors.add(classSelector("cubism.editor-model.effect-visual-default.class", FakeVisualDefaultEffect.class));
        selectors.add(classSelector("cubism.editor-model.mv-parameter-group.class", FakeParameterGroup.class));
        selectors.add(classSelector("cubism.editor-model.attr.class", FakeAttr.class));
        selectors.add(classSelector("cubism.editor-model.attr-i.class", FakeAttrI.class));
        selectors.add(classSelector("cubism.editor-model.attr-f.class", FakeAttrF.class));
        selectors.add(classSelector("cubism.editor-model.attr-pt.class", FakeAttrPt.class));
        selectors.add(classSelector("cubism.editor-model.undo-listener.class", FakeUndoListener.class));
        selectors.add(classSelector("cubism.editor-model.track-source.class", FakeTrackSource.class));

        // Document / scene / edit mode / undo envelope
        selectors.add(methodSelector(
                "cubism.editor-model.animation-file-content.scene-docs",
                FakeFileContent.class,
                "getSceneDocs",
                "()Ljava/util/List;"));
        selectors.add(methodSelector(
                "cubism.editor-model.scene-document.scene-source",
                FakeSceneDocument.class,
                "getSceneSource",
                "()" + desc(FakeSceneSource.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.scene-document.current-edit-mode",
                FakeSceneDocument.class,
                "getCurrentEditMode",
                "()" + desc(FakeEditMode.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.scene-document.complete-pack",
                FakeSceneDocument.class,
                "getCompletePack",
                "()" + desc(FakeCompletePack.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.scene-document.update-modified",
                FakeSceneDocument.class,
                "updateModified",
                "()V"));
        selectors.add(methodSelector(
                "cubism.editor-model.edit-mode-base.begin",
                FakeEditMode.class,
                "beginEdit",
                "(Ljava/lang/String;)" + desc(FakeGroupUndo.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "endEdit", "(ZLjava/lang/Object;)V"));
        selectors.add(constructorSelector(
                "cubism.editor-model.simple-undo.create",
                FakeSimpleUndo.class,
                "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"));
        selectors.add(constructorSelector(
                "cubism.editor-model.undo-add-or-remove-step-frame.create",
                FakeUndoAddOrRemoveStepFrame.class,
                "(" + desc(FakeParameterGroup.class) + desc(FakeAttrI.class) + "Z)V"));
        selectors.add(methodSelector(
                "cubism.editor-model.undo.add",
                FakeGroupUndo.class,
                "addEdit",
                "(" + desc(FakeUndoable.class) + "Z)Z"));
        selectors.add(methodSelector(
                "cubism.editor-model.undo.add-listener",
                FakeUndoable.class,
                "addListener",
                "(" + desc(FakeUndoListener.class) + ")Z"));
        selectors.add(methodSelector("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
        selectors.add(methodSelector(
                "cubism.editor-model.complete-pack.update-project", FakeCompletePack.class, "updateProject", "()V"));
        selectors.add(methodSelector(
                "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaintCanvas", "(Z)V"));

        // Track / effect / id / guid / attr
        selectors.add(methodSelector(
                "cubism.editor-model.track-source.effect-manager",
                FakeTrackSource.class,
                "getEffectManager",
                "()" + desc(FakeEffectManager.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.track-source.visual-effect",
                FakeTrackSource.class,
                "getVisualEffect",
                "()" + desc(FakeVisualDefaultEffect.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.effect-manager.effects",
                FakeEffectManager.class,
                "getEffects",
                "()[Ljava/lang/Object;"));
        selectors.add(
                methodSelector("cubism.editor-model.effect.id", FakeEffect.class, "getId", "()" + desc(FakeId.class)));
        selectors.add(methodSelector("cubism.editor-model.id.value", FakeId.class, "getValue", "()Ljava/lang/String;"));
        selectors.add(
                methodSelector("cubism.editor-model.guid.value", FakeGuid.class, "getValue", "()Ljava/lang/String;"));

        // Parameter group selectors
        selectors.add(methodSelector(
                "cubism.editor-model.effect-parameter.parameter-group-list",
                FakeParameterEffect.class,
                "getParameterGroupList",
                "()Ljava/util/List;"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.id",
                FakeParameterGroup.class,
                "getId",
                "()" + desc(FakeId.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.guid",
                FakeParameterGroup.class,
                "getGuid",
                "()" + desc(FakeGuid.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.shy-mode", FakeParameterGroup.class, "isShyMode", "()Z"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.set-shy-mode", FakeParameterGroup.class, "setShyMode", "(Z)V"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.freeze-mode", FakeParameterGroup.class, "isFreezeMode", "()Z"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.set-freeze-mode",
                FakeParameterGroup.class,
                "setFreezeMode",
                "(Z)V"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.expanded",
                FakeParameterGroup.class,
                "isExpanded",
                "()Ljava/lang/Boolean;"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.set-expanded",
                FakeParameterGroup.class,
                "setExpanded",
                "(Ljava/lang/Boolean;)V"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.attr-frame-step",
                FakeParameterGroup.class,
                "getAttrFrameStep",
                "()" + desc(FakeAttrI.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr",
                FakeParameterGroup.class,
                "getOrCreateFrameStepAttr",
                "(" + desc(FakeTrackSource.class) + ")" + desc(FakeAttrI.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.set-frame-step-attr",
                FakeParameterGroup.class,
                "setFrameStepAttr",
                "(" + desc(FakeAttrI.class) + ")V"));
        selectors.add(methodSelector(
                "cubism.editor-model.mv-parameter-group.delete-frame-step-attr",
                FakeParameterGroup.class,
                "deleteFrameStepAttr",
                "()V"));

        // Visual-default frame-step selectors
        selectors.add(methodSelector(
                "cubism.editor-model.effect-visual-default.attr-frame-step",
                FakeVisualDefaultEffect.class,
                "getAttrFrameStep",
                "()" + desc(FakeAttrI.class)));
        selectors.add(methodSelector(
                "cubism.editor-model.effect-visual-default.set-attr-frame-step",
                FakeVisualDefaultEffect.class,
                "setAttrFrameStep",
                "(" + desc(FakeAttrI.class) + ")V"));

        // Attribute projection & integer keyframe write selectors
        selectors.add(
                methodSelector("cubism.editor-model.attr.id", FakeAttr.class, "getId", "()" + desc(FakeId.class)));
        selectors.add(
                methodSelector("cubism.editor-model.attr.name", FakeAttr.class, "getName", "()Ljava/lang/String;"));
        selectors.add(methodSelector(
                "cubism.editor-model.attr.guid", FakeAttr.class, "getGuid", "()" + desc(FakeGuid.class)));
        selectors.add(methodSelector("cubism.editor-model.attr.active", FakeAttr.class, "isActive", "()Z"));
        selectors.add(methodSelector("cubism.editor-model.attr.editable", FakeAttr.class, "isEditable", "()Z"));
        selectors.add(
                methodSelector("cubism.editor-model.attr.track", FakeAttr.class, "getTrack", "()Ljava/lang/Object;"));
        selectors.add(methodSelector("cubism.editor-model.attr.key-frames", FakeAttr.class, "getKeyFrames", "()[I"));
        selectors.add(
                methodSelector("cubism.editor-model.attr.value", FakeAttr.class, "getValue", "(I)Ljava/lang/Object;"));
        selectors.add(methodSelector(
                "cubism.editor-model.attr.value-at", FakeAttr.class, "getValue", "(I)Ljava/lang/Object;"));
        selectors.add(
                methodSelector("cubism.editor-model.attr.set-value-auto", FakeAttrI.class, "setValueAuto", "(ID)V"));
        selectors.add(
                methodSelector("cubism.editor-model.attr-i.set-value-auto", FakeAttrI.class, "setValueAuto", "(ID)V"));

        for (final String alias : EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES) {
            if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                selectors.add(classSelector(alias, Object.class));
            }
        }

        return TestVerifiedResolvers.create(
                "5.3.05",
                EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorAnimationTimelineReadSelectorContract.CAPABILITY_ID,
                        EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID),
                selectors,
                AnimationParameterGroupAndFrameStepTest.class.getClassLoader());
    }

    private static StaticSelector classSelector(final String alias, final Class<?> owner) {
        return StaticSelector.classSelector(alias, EditorTestFixtures.internal(owner));
    }

    private static StaticSelector methodSelector(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return EditorTestFixtures.method(alias, owner, name, descriptor);
    }

    private static StaticSelector constructorSelector(
            final String alias, final Class<?> owner, final String descriptor) {
        return StaticSelector.constructor(
                alias, EditorTestFixtures.internal(owner), descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String desc(final Class<?> type) {
        return "L" + type.getName().replace('.', '/') + ";";
    }

    // ------------------------------------------------------------------
    // Fake host model matching verified Cubism Editor bytecode semantics
    // ------------------------------------------------------------------

    static final class FakeHost {
        final FakeSceneSource sceneSource = new FakeSceneSource();
        final FakeCompletePack completePack = new FakeCompletePack();
        final List<FakeGroupUndo> undoStack = new ArrayList<>();
        final List<FakeGroupUndo> redoStack = new ArrayList<>();
        final List<FakeUndoAddOrRemoveStepFrame> stepFrameUndos = new ArrayList<>();
        final FakeEditMode editMode = new FakeEditMode(undoStack, redoStack);
        final FakeSceneDocument sceneDocument = new FakeSceneDocument(sceneSource, editMode, completePack);
        final FakeFileContent fileContent = new FakeFileContent(List.of(sceneDocument));

        final FakeAttrF floatParamAttr = new FakeAttrF("live2dParam_ParamAngleX", "Angle X", "guid-param-x");
        final FakeParameterGroup groupHead =
                new FakeParameterGroup(this, "ParamGroupHead", "guid-group-head", false, false, null);
        final FakeParameterGroup groupBody =
                new FakeParameterGroup(this, "ParamGroupBody", null, true, true, Boolean.TRUE);
        final FakeParameterEffect parameterEffect = new FakeParameterEffect(List.of(groupHead, groupBody));
        final FakeVisualDefaultEffect visualEffect =
                new FakeVisualDefaultEffect(new FakeAttrI("visual_frameStep", "Frame Step", "guid-visual-fs"));
        final FakeTrackSource modelTrack =
                new FakeTrackSource(new FakeEffectManager(new Object[] {parameterEffect, visualEffect}), visualEffect);
        final FakeTrackSource soundTrack = new FakeTrackSource(new FakeEffectManager(new Object[0]), null);

        FakeHost() {
            floatParamAttr.track = modelTrack;
            visualEffect.attrFrameStep.track = modelTrack;
        }

        void undoLast() {
            final FakeGroupUndo last = undoStack.remove(undoStack.size() - 1);
            last.undo();
            redoStack.add(last);
        }

        void redoLast() {
            final FakeGroupUndo last = redoStack.remove(redoStack.size() - 1);
            last.redo();
            undoStack.add(last);
        }
    }

    public interface FakeUndoListener {
        void onUndoRedo(boolean isUndo);
    }

    public abstract static class FakeUndoable {
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public boolean addListener(final FakeUndoListener listener) {
            listeners.add(listener);
            return true;
        }

        void fire(final boolean isUndo) {
            for (final FakeUndoListener l : listeners) {
                l.onUndoRedo(isUndo);
            }
        }

        abstract void undo();

        abstract void redo();
    }

    public static final class FakeGroupUndo extends FakeUndoable {
        final String label;
        final List<FakeUndoable> children = new ArrayList<>();

        FakeGroupUndo(final String label) {
            this.label = label;
        }

        public boolean addEdit(final FakeUndoable child, final boolean merge) {
            children.add(child);
            return true;
        }

        @Override
        public void undo() {
            for (int i = children.size() - 1; i >= 0; i--) {
                children.get(i).undo();
            }
            fire(true);
        }

        @Override
        public void redo() {
            for (final FakeUndoable child : children) {
                child.redo();
            }
            fire(false);
        }
    }

    interface SnapshotCopyable {
        Object snapshot();

        void restore(Object snapshot);
    }

    public static final class FakeSimpleUndo extends FakeUndoable {
        private final SnapshotCopyable target;
        private Object beforeSnapshot;
        private Object afterSnapshot;

        public FakeSimpleUndo(final String label, final Object target, final Object ignored) {
            this.target = (SnapshotCopyable) target;
            this.beforeSnapshot = this.target.snapshot();
        }

        @Override
        void undo() {
            this.afterSnapshot = target.snapshot();
            target.restore(beforeSnapshot);
            fire(true);
        }

        @Override
        void redo() {
            target.restore(afterSnapshot);
            fire(false);
        }
    }

    public static final class FakeUndoAddOrRemoveStepFrame extends FakeUndoable {
        final FakeParameterGroup group;
        final FakeAttrI attr;
        final boolean isAdd;

        public FakeUndoAddOrRemoveStepFrame(final FakeParameterGroup group, final FakeAttrI attr, final boolean isAdd) {
            this.group = group;
            this.attr = attr;
            this.isAdd = isAdd;
            group.host.stepFrameUndos.add(this);
        }

        @Override
        void undo() {
            if (isAdd) {
                group.deleteFrameStepAttr();
            } else {
                group.setFrameStepAttr(attr);
            }
            fire(true);
        }

        @Override
        void redo() {
            if (isAdd) {
                group.setFrameStepAttr(attr);
            } else {
                group.deleteFrameStepAttr();
            }
            fire(false);
        }
    }

    public static final class FakeEditMode {
        private final List<FakeGroupUndo> undoStack;
        private final List<FakeGroupUndo> redoStack;
        private FakeGroupUndo active;

        FakeEditMode(final List<FakeGroupUndo> undoStack, final List<FakeGroupUndo> redoStack) {
            this.undoStack = undoStack;
            this.redoStack = redoStack;
        }

        public FakeGroupUndo beginEdit(final String label) {
            active = new FakeGroupUndo(label);
            return active;
        }

        public void endEdit(final boolean cancel, final Object reserved) {
            if (!cancel && active != null) {
                undoStack.add(active);
                redoStack.clear();
            }
            active = null;
        }
    }

    public static final class FakeCompletePack {
        public void updateProject() {}

        public void repaintCanvas(final boolean immediate) {}
    }

    public static final class FakeSceneSource {}

    public static final class FakeSceneDocument {
        private final FakeSceneSource sceneSource;
        private final FakeEditMode editMode;
        private final FakeCompletePack completePack;

        FakeSceneDocument(
                final FakeSceneSource sceneSource, final FakeEditMode editMode, final FakeCompletePack completePack) {
            this.sceneSource = sceneSource;
            this.editMode = editMode;
            this.completePack = completePack;
        }

        public FakeSceneSource getSceneSource() {
            return sceneSource;
        }

        public FakeEditMode getCurrentEditMode() {
            return editMode;
        }

        public FakeCompletePack getCompletePack() {
            return completePack;
        }

        public void updateModified() {}
    }

    public static final class FakeFileContent {
        private final List<FakeSceneDocument> docs;

        FakeFileContent(final List<FakeSceneDocument> docs) {
            this.docs = docs;
        }

        public List<FakeSceneDocument> getSceneDocs() {
            return docs;
        }
    }

    public static final class FakeId {
        private final String value;

        FakeId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class FakeGuid {
        private final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class FakeEffectManager {
        private final Object[] effects;

        FakeEffectManager(final Object[] effects) {
            this.effects = effects;
        }

        public Object[] getEffects() {
            return effects;
        }
    }

    public static class FakeEffect {
        private final FakeId id;

        FakeEffect(final String id) {
            this.id = new FakeId(id);
        }

        public FakeId getId() {
            return id;
        }
    }

    public static final class FakeParameterEffect extends FakeEffect {
        private final List<FakeParameterGroup> groups;

        FakeParameterEffect(final List<FakeParameterGroup> groups) {
            super("Live2DParameter");
            this.groups = groups;
        }

        public List<FakeParameterGroup> getParameterGroupList() {
            return groups;
        }
    }

    public static final class FakeVisualDefaultEffect extends FakeEffect implements SnapshotCopyable {
        FakeAttrI attrFrameStep;

        FakeVisualDefaultEffect(final FakeAttrI attrFrameStep) {
            super("VisualDefault");
            this.attrFrameStep = attrFrameStep;
        }

        public FakeAttrI getAttrFrameStep() {
            return attrFrameStep;
        }

        public void setAttrFrameStep(final FakeAttrI attr) {
            this.attrFrameStep = attr;
        }

        @Override
        public Object snapshot() {
            return attrFrameStep;
        }

        @Override
        public void restore(final Object snapshot) {
            this.attrFrameStep = (FakeAttrI) snapshot;
        }
    }

    public static final class FakeParameterGroup implements SnapshotCopyable {
        final FakeHost host;
        private final FakeId id;
        private final FakeGuid guid;
        private boolean shyMode;
        private boolean freezeMode;
        private Boolean expanded;
        FakeAttrI attrFrameStep;
        private int createdCounter;

        FakeParameterGroup(
                final FakeHost host,
                final String id,
                final String guid,
                final boolean shyMode,
                final boolean freezeMode,
                final Boolean expanded) {
            this.host = host;
            this.id = new FakeId(id);
            this.guid = guid == null ? null : new FakeGuid(guid);
            this.shyMode = shyMode;
            this.freezeMode = freezeMode;
            this.expanded = expanded;
        }

        public FakeId getId() {
            return id;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public boolean isShyMode() {
            return shyMode;
        }

        public void setShyMode(final boolean shyMode) {
            this.shyMode = shyMode;
        }

        public boolean isFreezeMode() {
            return freezeMode;
        }

        public void setFreezeMode(final boolean freezeMode) {
            this.freezeMode = freezeMode;
        }

        public Boolean isExpanded() {
            return expanded;
        }

        public void setExpanded(final Boolean expanded) {
            this.expanded = expanded;
        }

        public FakeAttrI getAttrFrameStep() {
            return attrFrameStep;
        }

        // Mirrors real Cubism bytecode: constructs a new CMvAttrI when null WITHOUT mutating attrFrameStep
        public FakeAttrI getOrCreateFrameStepAttr(final FakeTrackSource trackSource) {
            if (attrFrameStep != null) {
                return attrFrameStep;
            }
            createdCounter++;
            final FakeAttrI created = new FakeAttrI(
                    "frameStep_" + id.value + "_" + createdCounter,
                    "Frame Step",
                    "guid-fs-" + id.value + "-" + createdCounter);
            created.track = trackSource;
            return created;
        }

        public void setFrameStepAttr(final FakeAttrI attr) {
            this.attrFrameStep = attr;
        }

        public void deleteFrameStepAttr() {
            this.attrFrameStep = null;
        }

        @Override
        public Object snapshot() {
            return new Object[] {shyMode, freezeMode, expanded};
        }

        @Override
        public void restore(final Object snapshot) {
            final Object[] s = (Object[]) snapshot;
            this.shyMode = (Boolean) s[0];
            this.freezeMode = (Boolean) s[1];
            this.expanded = (Boolean) s[2];
        }
    }

    public static final class FakeTrackSource {
        private final FakeEffectManager effectManager;
        private final FakeVisualDefaultEffect visualEffect;

        FakeTrackSource(final FakeEffectManager effectManager, final FakeVisualDefaultEffect visualEffect) {
            this.effectManager = effectManager;
            this.visualEffect = visualEffect;
        }

        public FakeEffectManager getEffectManager() {
            return effectManager;
        }

        public FakeVisualDefaultEffect getVisualEffect() {
            return visualEffect;
        }
    }

    public abstract static class FakeAttr implements SnapshotCopyable {
        private final FakeId id;
        private final String name;
        private final FakeGuid guid;
        Object track;

        FakeAttr(final String id, final String name, final String guid) {
            this.id = new FakeId(id);
            this.name = name;
            this.guid = new FakeGuid(guid);
        }

        public Object getTrack() {
            return track;
        }

        public FakeId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public boolean isActive() {
            return true;
        }

        public boolean isEditable() {
            return true;
        }

        public abstract int[] getKeyFrames();

        public abstract Object getValue(int frame);
    }

    public static final class FakeAttrI extends FakeAttr {
        final TreeMap<Integer, Integer> intValues = new TreeMap<>();

        FakeAttrI(final String id, final String name, final String guid) {
            super(id, name, guid);
        }

        public void setValueAuto(final int frame, final double value) {
            intValues.put(frame, (int) Math.round(value));
        }

        @Override
        public int[] getKeyFrames() {
            return intValues.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        @Override
        public Object getValue(final int frame) {
            return intValues.getOrDefault(frame, 1);
        }

        @Override
        public Object snapshot() {
            return new TreeMap<>(intValues);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void restore(final Object snapshot) {
            intValues.clear();
            intValues.putAll((TreeMap<Integer, Integer>) snapshot);
        }
    }

    public static final class FakeAttrF extends FakeAttr {
        final TreeMap<Integer, Double> keyframes = new TreeMap<>();
        final TreeMap<Integer, String> curveTypes = new TreeMap<>();
        float outHandlePos = 12.5f;

        FakeAttrF(final String id, final String name, final String guid) {
            super(id, name, guid);
            keyframes.put(0, 0.0);
            keyframes.put(30, 1.0);
            curveTypes.put(0, "BEZIER");
            curveTypes.put(30, "BEZIER");
        }

        @Override
        public int[] getKeyFrames() {
            return keyframes.keySet().stream().mapToInt(Integer::intValue).toArray();
        }

        @Override
        public Object getValue(final int frame) {
            return keyframes.getOrDefault(frame, 0.0);
        }

        @Override
        public Object snapshot() {
            return new TreeMap<>(keyframes);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void restore(final Object snapshot) {
            keyframes.clear();
            keyframes.putAll((TreeMap<Integer, Double>) snapshot);
        }
    }

    public static final class FakeAttrPt extends FakeAttr {
        FakeAttrPt(final String id, final String name, final String guid) {
            super(id, name, guid);
        }

        @Override
        public int[] getKeyFrames() {
            return new int[0];
        }

        @Override
        public Object getValue(final int frame) {
            return null;
        }

        @Override
        public Object snapshot() {
            return null;
        }

        @Override
        public void restore(final Object snapshot) {}
    }

    private static final class FakeNonHostIntegerAttribute implements AnimationAttribute {
        @Override
        public String id() {
            return "fake-int";
        }

        @Override
        public String name() {
            return "Fake";
        }

        @Override
        public String guid() {
            return "fake-guid";
        }

        @Override
        public String effectId() {
            return "FakeEffect";
        }

        @Override
        public Optional<dev.turboism.sdk.cubism.id.ParameterId> parameterId() {
            return Optional.empty();
        }

        @Override
        public Optional<dev.turboism.sdk.cubism.model.PartId> partId() {
            return Optional.empty();
        }

        @Override
        public AnimationAttributeKind kind() {
            return AnimationAttributeKind.INTEGER;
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
        public List<dev.turboism.sdk.cubism.model.AnimationKeyframe> keyframes() {
            return List.of();
        }
    }
}

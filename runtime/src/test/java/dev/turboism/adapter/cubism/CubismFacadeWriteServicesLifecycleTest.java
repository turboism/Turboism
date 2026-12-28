package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.lifecycle.DeformerLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.DrawableLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome;
import dev.turboism.sdk.cubism.mirror.WarpMirrorRequest;
import dev.turboism.sdk.cubism.mirror.WarpMirrorResult;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import dev.turboism.ui.host.EdtDispatch;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link CubismFacadeImpl} wraps write operations across all five write services
 * ({@code shapeCopyPaste}, {@code animationParameterBookmarks}, {@code skinning},
 * {@code deformPaths}, and {@code warpMirror}) with {@link CubismOperationLifecycleEvent},
 * preserving confirmed vs. unconfirmed outcomes.
 */
final class CubismFacadeWriteServicesLifecycleTest {

    @Test
    void allFiveWriteServicesEmitSemanticLifecycleEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.facade.write.services");
            owner.activate();

            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));

            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, e -> {
                semanticEvents.add(e);
                if (e instanceof CubismOperationLifecycleEvent.After) {
                    afterLatch.get().countDown();
                }
            });

            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator(
                    new DrawableLifecycleCoordinator(), new DeformerLifecycleCoordinator(), semanticCoordinator);

            final ShapeCopyPasteService shapeStub = stubInterface(ShapeCopyPasteService.class, (method, args) -> {
                if (method.getName().equals("blendPaste")) {
                    return new ShapeCopyPasteService.ShapeCopyPasteResult(
                            ShapeCopyPasteService.Status.EXECUTED, List.of("MeshB"), 0.5f, true, "Paste", "ok");
                }
                if (method.getName().equals("mappedPaste")) {
                    return new ShapeCopyPasteService.ShapeCopyPasteResult(
                            ShapeCopyPasteService.Status.INVALID_STATE, List.of(), 0.5f, true, "Paste", "vetoed");
                }
                if (method.getName().equals("updatePasteBlendSettings")) {
                    return new ShapeCopyPasteService.PasteBlendSettingsSnapshot(true, 0.5f, true, "5.3.05");
                }
                return null;
            });

            final SkinningService skinningStub = stubInterface(SkinningService.class, (method, args) -> {
                if (method.getName().equals("apply")) {
                    return List.of("RD1");
                }
                return null;
            });

            final DeformPathService deformPathStub = stubInterface(DeformPathService.class, (method, args) -> {
                if (method.getName().equals("create")) {
                    return new DeformPathService.CreatedCurve("Mesh1", "Path1", List.of());
                }
                if (method.getName().equals("remove")) {
                    return new DeformPathService.RemoveResult("Mesh1", 0, false);
                }
                return null;
            });

            final WarpMirrorService warpMirrorStub = stubInterface(WarpMirrorService.class, (method, args) -> {
                if (method.getName().equals("apply")) {
                    final WarpMirrorRequest req = (WarpMirrorRequest) args[0];
                    final WarpMirrorOutcome outcome = req.target().value().equals("WarpApplied")
                            ? WarpMirrorOutcome.APPLIED
                            : WarpMirrorOutcome.NO_CHANGE;
                    return new WarpMirrorResult(outcome, outcome == WarpMirrorOutcome.APPLIED ? 4 : 0, 0, List.of());
                }
                return null;
            });

            final AnimationParameterBookmarkService bookmarkStub =
                    stubInterface(AnimationParameterBookmarkService.class, (method, args) -> {
                        if (method.getName().equals("createLabel")) {
                            final var req = (AnimationParameterBookmarkService.ParameterBookmarkCreateRequest) args[0];
                            return new AnimationParameterBookmarkService.ParameterBookmarkSnapshot(
                                    0, req.title(), req.paramIds(), req.position());
                        }
                        return null;
                    });

            final CubismEditorBridgePort bridgePort = stubInterface(CubismEditorBridgePort.class, (method, args) -> {
                if (method.getName().equals("animationParameterBookmarks")) {
                    return bookmarkStub;
                }
                return null;
            });

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_CUBISM_EDIT)),
                    event -> {},
                    FIXED_CLOCK);

            final CubismFacadeImpl facade = CubismFacadeImpl.builder(sampleSource(), gate)
                    .editorObjectLifecycle(objectLifecycle)
                    .shapeCopyPaste(shapeStub)
                    .skinningService(skinningStub)
                    .deformPathService(deformPathStub)
                    .warpMirror(warpMirrorStub)
                    .editorBridgeServices(bridgePort)
                    .build();

            // 1. shapeCopyPaste().blendPaste -> EXECUTED => confirmed=true
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.shapeCopyPaste()
                    .blendPaste(new ShapeCopyPasteService.ShapeBlendPasteRequest("s1", List.of("MeshB"), 0.5f, true));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.BLEND_PASTE_SHAPE, true);

            // 2. shapeCopyPaste().mappedPaste -> INVALID_STATE => confirmed=false (no On)
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.shapeCopyPaste()
                    .mappedPaste(new ShapeCopyPasteService.ShapeMappedPasteRequest(
                            "s1",
                            List.of(new ShapeCopyPasteService.ShapeMappedPastePair("MeshA", "MeshB")),
                            0.5f,
                            true));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.MAPPED_PASTE_SHAPE, false);

            // 3. skinning().apply -> non-empty => confirmed=true
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.skinning().apply(new SkinningService.ApplyRequest("Mesh1", List.of("RD1")));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.CREATE_SKINNING, true);

            // 4. deformPaths().create -> non-null => confirmed=true
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.deformPaths()
                    .create(new DeformPathService.CreateRequest("Mesh1", List.of(), false, 1f, 1f, 2, "Path1"));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.CREATE_DEFORM_PATH, true);

            // 5. deformPaths().remove -> 0 removed, extensionRemoved=false => confirmed=false
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.deformPaths().remove("Mesh1", Optional.empty());
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.DELETE_DEFORM_PATH, false);

            // 6. warpMirror().apply -> APPLIED => confirmed=true; NO_CHANGE => confirmed=false
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.warpMirror()
                    .apply(new WarpMirrorRequest(
                            new DeformerId("WarpApplied"), WarpMirrorDirection.LEFT_TO_RIGHT, true));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.MIRROR_WARP_DEFORMER, true);

            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.warpMirror()
                    .apply(new WarpMirrorRequest(
                            new DeformerId("WarpNoChange"), WarpMirrorDirection.LEFT_TO_RIGHT, true));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.MIRROR_WARP_DEFORMER, false);

            // 7. animationParameterBookmarks().createLabel -> confirmed=true
            semanticEvents.clear();
            afterLatch.set(new CountDownLatch(1));
            facade.animationParameterBookmarks()
                    .createLabel(new AnimationParameterBookmarkService.ParameterBookmarkCreateRequest(
                            "Scene1",
                            "track-1",
                            "Head",
                            List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                            new AnimationParameterBookmarkService.ParameterBookmarkPosition(
                                    new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                                    new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                                    new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                                    0,
                                    0)));
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK, true);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void vetoedVetoGuardedWritesEmitZeroSemanticLifecycleEvents() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.facade.veto.zero.semantic");
            owner.activate();

            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, semanticEvents::add);

            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator(
                    new DrawableLifecycleCoordinator(), new DeformerLifecycleCoordinator(), semanticCoordinator);

            final ShapeCopyPasteService vetoedShape = vetoGuardedStub(ShapeCopyPasteService.class, (method, args) -> {
                if (method.getName().equals("blendPaste")) {
                    // Vetoed before entering DeferredSemanticLifecycleScope: returns INVALID_STATE directly.
                    return new ShapeCopyPasteService.ShapeCopyPasteResult(
                            ShapeCopyPasteService.Status.INVALID_STATE, List.of(), 0.5f, true, "Paste", "vetoed");
                }
                if (method.getName().equals("updatePasteBlendSettings")) {
                    throw new dev.turboism.core.event.LifecycleOperationVetoedException(
                            "UPDATE_BLEND_SETTINGS", "blocked");
                }
                return null;
            });

            final AnimationParameterBookmarkService vetoedBookmark =
                    vetoGuardedStub(AnimationParameterBookmarkService.class, (method, args) -> {
                        if (method.getName().equals("createLabel")) {
                            throw new dev.turboism.core.event.LifecycleOperationVetoedException(
                                    "CREATE_LABEL", "blocked");
                        }
                        return null;
                    });

            final CubismEditorBridgePort bridgePort = stubInterface(CubismEditorBridgePort.class, (method, args) -> {
                if (method.getName().equals("animationParameterBookmarks")) {
                    return vetoedBookmark;
                }
                return null;
            });

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_CUBISM_EDIT)),
                    event -> {},
                    FIXED_CLOCK);

            final CubismFacadeImpl facade = CubismFacadeImpl.builder(sampleSource(), gate)
                    .editorObjectLifecycle(objectLifecycle)
                    .shapeCopyPaste(vetoedShape)
                    .editorBridgeServices(bridgePort)
                    .build();

            final var blendResult = facade.shapeCopyPaste()
                    .blendPaste(new ShapeCopyPasteService.ShapeBlendPasteRequest("s1", List.of("MeshB"), 0.5f, true));
            assertFalse(blendResult.executed());

            assertThrows(
                    dev.turboism.core.event.LifecycleOperationVetoedException.class,
                    () -> facade.shapeCopyPaste().updatePasteBlendSettings(true, 0.5f));

            assertThrows(
                    dev.turboism.core.event.LifecycleOperationVetoedException.class,
                    () -> facade.animationParameterBookmarks()
                            .createLabel(new AnimationParameterBookmarkService.ParameterBookmarkCreateRequest(
                                    "Scene1",
                                    "track-1",
                                    "Head",
                                    List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                                    new AnimationParameterBookmarkService.ParameterBookmarkPosition(
                                            new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                                            new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                                            new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                                            0,
                                            0))));

            assertTrue(
                    semanticEvents.isEmpty(),
                    "Vetoed operations must emit zero CubismOperationLifecycleEvent phases, got: " + semanticEvents);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void postAdmissionHostExceptionEmitsPairedBeforeAndAfterFalseWithoutOn() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.facade.post.admission.failure");
            owner.activate();

            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, e -> {
                semanticEvents.add(e);
                if (e instanceof CubismOperationLifecycleEvent.After) {
                    afterLatch.countDown();
                }
            });

            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator(
                    new DrawableLifecycleCoordinator(), new DeformerLifecycleCoordinator(), semanticCoordinator);

            final ShapeCopyPasteService failingShape = vetoGuardedStub(ShapeCopyPasteService.class, (method, args) -> {
                if (method.getName().equals("updatePasteBlendSettings")) {
                    return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                            () -> {
                                throw new IllegalStateException("simulated host failure");
                            },
                            java.util.Objects::nonNull);
                }
                return null;
            });

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_CUBISM_EDIT)),
                    event -> {},
                    FIXED_CLOCK);

            final CubismFacadeImpl facade = CubismFacadeImpl.builder(sampleSource(), gate)
                    .editorObjectLifecycle(objectLifecycle)
                    .shapeCopyPaste(failingShape)
                    .build();

            final IllegalStateException thrown = assertThrows(
                    IllegalStateException.class, () -> facade.shapeCopyPaste().updatePasteBlendSettings(true, 0.25f));
            assertEquals("simulated host failure", thrown.getMessage());

            assertTrue(afterLatch.await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS, false);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void allThirteenVetoGuardedWriteMethodsEmitSemanticLifecycleAcrossRealEdtDispatch() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread(), "Test must call facade from a non-EDT worker thread");
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.facade.cross.edt.all13");
            owner.activate();

            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, e -> {
                semanticEvents.add(e);
                if (e instanceof CubismOperationLifecycleEvent.After) {
                    afterLatch.get().countDown();
                }
            });

            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator(
                    new DrawableLifecycleCoordinator(), new DeformerLifecycleCoordinator(), semanticCoordinator);

            final AtomicBoolean ranOnEdt = new AtomicBoolean(false);
            final AnimationParameterBookmarkService.ParameterBookmarkPosition pos =
                    new AnimationParameterBookmarkService.ParameterBookmarkPosition(
                            new Point2(0f, 0f), new Point2(0f, 0f), new Point2(0f, 0f), 0, 0);
            final AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot sceneSnapshot =
                    new AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot(
                            "Scene1", "scene-1", List.of(), List.of());

            final ShapeCopyPasteService shapeVetoGuarded = vetoGuardedStub(
                    ShapeCopyPasteService.class,
                    (method, args) -> EdtDispatch.call("shape-" + method.getName(), () -> {
                        ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                        return switch (method.getName()) {
                            case "blendPaste", "mappedPaste", "constraintPaste" ->
                                DeferredSemanticLifecycleScope.enterIfPresent(
                                        () -> new ShapeCopyPasteService.ShapeCopyPasteResult(
                                                ShapeCopyPasteService.Status.EXECUTED,
                                                List.of("MeshB"),
                                                0.5f,
                                                true,
                                                "Paste",
                                                "ok"),
                                        r -> r != null && r.executed());
                            case "updatePasteBlendSettings" ->
                                DeferredSemanticLifecycleScope.enterIfPresent(
                                        () -> new ShapeCopyPasteService.PasteBlendSettingsSnapshot(
                                                true, 0.5f, true, "5.3.05"),
                                        java.util.Objects::nonNull);
                            default -> null;
                        };
                    }));

            final WarpMirrorService warpVetoGuarded = vetoGuardedStub(
                    WarpMirrorService.class,
                    (method, args) -> EditorHostThread.dispatch("warp-" + method.getName(), () -> {
                        ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                        if ("apply".equals(method.getName())) {
                            final WarpMirrorRequest req = (WarpMirrorRequest) args[0];
                            return DeferredSemanticLifecycleScope.enterIfPresent(
                                    () -> req.target().value().equals("WarpApplied")
                                            ? WarpMirrorResult.applied(4, 0)
                                            : WarpMirrorResult.noChange(),
                                    r -> r != null && r.outcome() == WarpMirrorOutcome.APPLIED);
                        }
                        return null;
                    }));

            final AnimationParameterBookmarkService bookmarkVetoGuarded = vetoGuardedStub(
                    AnimationParameterBookmarkService.class,
                    (method, args) -> EditorHostThread.dispatch("bookmark-" + method.getName(), () -> {
                        ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                        return switch (method.getName()) {
                            case "createLabel" -> {
                                final var req =
                                        (AnimationParameterBookmarkService.ParameterBookmarkCreateRequest) args[0];
                                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                yield new AnimationParameterBookmarkService.ParameterBookmarkSnapshot(
                                        0, req.title(), req.paramIds(), req.position());
                            }
                            case "renameLabel",
                                    "updateLabelParameters",
                                    "updateLabelPosition",
                                    "deleteLabel",
                                    "moveLabel",
                                    "moveCarrierTrack" -> {
                                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                yield sceneSnapshot;
                            }
                            case "copyLabels" -> {
                                DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {});
                                yield new AnimationParameterBookmarkService.ParameterBookmarkCopyResult(
                                        1, 0, List.of());
                            }
                            default -> null;
                        };
                    }));

            final CubismEditorBridgePort bridgePort = stubInterface(CubismEditorBridgePort.class, (method, args) -> {
                if ("animationParameterBookmarks".equals(method.getName())) {
                    return bookmarkVetoGuarded;
                }
                return null;
            });

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_CUBISM_EDIT)),
                    event -> {},
                    FIXED_CLOCK);

            final CubismFacadeImpl facade = CubismFacadeImpl.builder(sampleSource(), gate)
                    .editorObjectLifecycle(objectLifecycle)
                    .shapeCopyPaste(shapeVetoGuarded)
                    .warpMirror(warpVetoGuarded)
                    .editorBridgeServices(bridgePort)
                    .build();

            final List<java.util.Map.Entry<CubismOperation, Runnable>> thirteenWrites = List.of(
                    // 4 shapeCopyPaste methods
                    java.util.Map.entry(
                            CubismOperation.BLEND_PASTE_SHAPE,
                            () -> facade.shapeCopyPaste()
                                    .blendPaste(new ShapeCopyPasteService.ShapeBlendPasteRequest(
                                            "s1", List.of("MeshB"), 0.5f, true))),
                    java.util.Map.entry(
                            CubismOperation.MAPPED_PASTE_SHAPE,
                            () -> facade.shapeCopyPaste()
                                    .mappedPaste(new ShapeCopyPasteService.ShapeMappedPasteRequest(
                                            "s1",
                                            List.of(new ShapeCopyPasteService.ShapeMappedPastePair("MeshA", "MeshB")),
                                            0.5f,
                                            true))),
                    java.util.Map.entry(
                            CubismOperation.CONSTRAINT_PASTE_SHAPE,
                            () -> facade.shapeCopyPaste()
                                    .constraintPaste(new ShapeCopyPasteService.ShapeConstraintPasteRequest(
                                            "MeshA", List.of("MeshB"), true))),
                    java.util.Map.entry(
                            CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS,
                            () -> facade.shapeCopyPaste().updatePasteBlendSettings(true, 0.5f)),
                    // 1 warpMirror method
                    java.util.Map.entry(
                            CubismOperation.MIRROR_WARP_DEFORMER,
                            () -> facade.warpMirror()
                                    .apply(new WarpMirrorRequest(
                                            new DeformerId("WarpApplied"), WarpMirrorDirection.LEFT_TO_RIGHT, true))),
                    // 8 animationParameterBookmarks methods
                    java.util.Map.entry(
                            CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
                            () -> facade.animationParameterBookmarks()
                                    .createLabel(new AnimationParameterBookmarkService.ParameterBookmarkCreateRequest(
                                            "Scene1",
                                            "track-1",
                                            "Head",
                                            List.of(new ParameterId("ParamAngleX")),
                                            pos))),
                    java.util.Map.entry(
                            CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK,
                            () -> facade.animationParameterBookmarks().renameLabel("Scene1", "track-1", 0, "Face")),
                    java.util.Map.entry(
                            CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS,
                            () -> facade.animationParameterBookmarks()
                                    .updateLabelParameters(
                                            "Scene1", "track-1", 0, List.of(new ParameterId("ParamAngleY")))),
                    java.util.Map.entry(
                            CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION,
                            () -> facade.animationParameterBookmarks()
                                    .updateLabelPosition("Scene1", "track-1", 0, pos)),
                    java.util.Map.entry(
                            CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK,
                            () -> facade.animationParameterBookmarks().deleteLabel("Scene1", "track-1", 0)),
                    java.util.Map.entry(
                            CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK,
                            () -> facade.animationParameterBookmarks().moveLabel("Scene1", "track-1", 0, 1)),
                    java.util.Map.entry(
                            CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                            () -> facade.animationParameterBookmarks().moveCarrierTrack("Scene1", "track-1", 1)),
                    java.util.Map.entry(
                            CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                            () -> facade.animationParameterBookmarks()
                                    .copyLabels(new AnimationParameterBookmarkService.ParameterBookmarkCopyRequest(
                                            "Scene1",
                                            "track-1",
                                            List.of("track-2"),
                                            List.of(0),
                                            AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy
                                                    .SKIP_DUPLICATE_PARAMETERS))));

            assertEquals(13, thirteenWrites.size());
            for (final var entry : thirteenWrites) {
                semanticEvents.clear();
                ranOnEdt.set(false);
                afterLatch.set(new CountDownLatch(1));
                entry.getValue().run();
                assertTrue(ranOnEdt.get(), "Write for " + entry.getKey() + " must execute on the EDT");
                assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS), "Missing semantic After for " + entry.getKey());
                assertSemanticConfirmed(semanticEvents, entry.getKey(), true);
            }

            // Unconfirmed cross-EDT result emits Before + After(confirmed=false) without On.
            semanticEvents.clear();
            ranOnEdt.set(false);
            afterLatch.set(new CountDownLatch(1));
            facade.warpMirror()
                    .apply(new WarpMirrorRequest(
                            new DeformerId("WarpNoChange"), WarpMirrorDirection.LEFT_TO_RIGHT, true));
            assertTrue(ranOnEdt.get());
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.MIRROR_WARP_DEFORMER, false);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void crossEdtVetoEmitsZeroSemanticEventsAndCrossEdtHostFailureEmitsUnconfirmedAfter() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.facade.cross.edt.veto.failure");
            owner.activate();

            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> afterLatch = new AtomicReference<>(new CountDownLatch(1));
            broker.subscribe(owner.key(), CubismOperationLifecycleEvent.class, e -> {
                semanticEvents.add(e);
                if (e instanceof CubismOperationLifecycleEvent.After) {
                    afterLatch.get().countDown();
                }
            });

            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            final EditorObjectLifecycleCoordinator objectLifecycle = new EditorObjectLifecycleCoordinator(
                    new DrawableLifecycleCoordinator(), new DeformerLifecycleCoordinator(), semanticCoordinator);

            final ShapeCopyPasteService shapeStub = vetoGuardedStub(ShapeCopyPasteService.class, (method, args) -> {
                if ("blendPaste".equals(method.getName())) {
                    return EdtDispatch.call(
                            "vetoed-blend",
                            () -> new ShapeCopyPasteService.ShapeCopyPasteResult(
                                    ShapeCopyPasteService.Status.INVALID_STATE,
                                    List.of(),
                                    0.5f,
                                    true,
                                    "Paste",
                                    "veto"));
                }
                if ("updatePasteBlendSettings".equals(method.getName())) {
                    return EdtDispatch.call(
                            "failing-settings",
                            () -> DeferredSemanticLifecycleScope.enterIfPresent(
                                    () -> {
                                        throw new IllegalStateException("cross-edt host failure");
                                    },
                                    java.util.Objects::nonNull));
                }
                return null;
            });

            final AnimationParameterBookmarkService bookmarkStub = vetoGuardedStub(
                    AnimationParameterBookmarkService.class,
                    (method, args) -> EditorHostThread.dispatch("vetoed-bookmark", () -> {
                        throw new LifecycleOperationVetoedException("RENAME_LABEL", "blocked on edt");
                    }));

            final CubismEditorBridgePort bridgePort = stubInterface(CubismEditorBridgePort.class, (method, args) -> {
                if ("animationParameterBookmarks".equals(method.getName())) {
                    return bookmarkStub;
                }
                return null;
            });

            final CubismPermissionGate gate = new CubismPermissionGate(
                    "test.plugin",
                    List.of(
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_CUBISM_EDIT)),
                    event -> {},
                    FIXED_CLOCK);

            final CubismFacadeImpl facade = CubismFacadeImpl.builder(sampleSource(), gate)
                    .editorObjectLifecycle(objectLifecycle)
                    .shapeCopyPaste(shapeStub)
                    .editorBridgeServices(bridgePort)
                    .build();

            // 1. Vetoed on EDT before enterIfPresent -> zero semantic events.
            final var vetoed = facade.shapeCopyPaste()
                    .blendPaste(new ShapeCopyPasteService.ShapeBlendPasteRequest("s1", List.of("MeshB"), 0.5f, true));
            assertFalse(vetoed.executed());
            assertThrows(
                    LifecycleOperationVetoedException.class,
                    () -> facade.animationParameterBookmarks().renameLabel("Scene1", "track-1", 0, "Blocked"));
            assertTrue(
                    semanticEvents.isEmpty(),
                    "Cross-EDT vetoed writes must emit zero semantic events, got: " + semanticEvents);

            // 2. Host failure after admission on EDT -> Before + After(confirmed=false) without On.
            final IllegalStateException thrown = assertThrows(
                    IllegalStateException.class, () -> facade.shapeCopyPaste().updatePasteBlendSettings(true, 0.5f));
            assertEquals("cross-edt host failure", thrown.getMessage());
            assertTrue(afterLatch.get().await(3, TimeUnit.SECONDS));
            assertSemanticConfirmed(semanticEvents, CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS, false);
        } finally {
            scheduler.shutdown();
        }
    }

    private static void assertSemanticConfirmed(
            final List<CubismOperationLifecycleEvent> events,
            final CubismOperation expectedOp,
            final boolean expectedConfirmed) {
        final List<CubismOperationLifecycleEvent> matching = events.stream()
                .filter(e -> e.operation().operation() == expectedOp)
                .toList();
        assertTrue(
                matching.stream().anyMatch(CubismOperationLifecycleEvent.Before.class::isInstance),
                "Missing Before for " + expectedOp);
        assertEquals(
                expectedConfirmed,
                matching.stream().anyMatch(CubismOperationLifecycleEvent.On.class::isInstance),
                "Unexpected On presence for " + expectedOp);
        final CubismOperationLifecycleEvent.After after = matching.stream()
                .filter(CubismOperationLifecycleEvent.After.class::isInstance)
                .map(CubismOperationLifecycleEvent.After.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing After for " + expectedOp));
        assertEquals(expectedConfirmed, after.confirmed(), "Unexpected confirmed flag for " + expectedOp);
        assertEquals(CubismOperationOrigin.TURBOISM_API, after.operation().origin());
    }

    @FunctionalInterface
    private interface StubHandler {
        Object invoke(java.lang.reflect.Method method, Object[] args) throws Throwable;
    }

    @SuppressWarnings("unchecked")
    private static <T> T stubInterface(final Class<T> iface, final StubHandler handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> handler.invoke(method, args));
    }

    private static <T> T vetoGuardedStub(final Class<T> iface, final StubHandler handler) {
        return iface.cast(Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[] {iface, dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded.class},
                (proxy, method, args) -> handler.invoke(method, args)));
    }
}

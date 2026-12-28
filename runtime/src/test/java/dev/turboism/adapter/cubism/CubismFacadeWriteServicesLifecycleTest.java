package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.lifecycle.DeformerLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.DrawableLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.deformpath.DeformPathService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome;
import dev.turboism.sdk.cubism.mirror.WarpMirrorRequest;
import dev.turboism.sdk.cubism.mirror.WarpMirrorResult;
import dev.turboism.sdk.cubism.mirror.WarpMirrorService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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

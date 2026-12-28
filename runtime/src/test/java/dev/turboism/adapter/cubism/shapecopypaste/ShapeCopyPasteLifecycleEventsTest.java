package dev.turboism.adapter.cubism.shapecopypaste;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.adapter.cubism.editor.transaction.AuthoringTransactionLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.*;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.testkit.RuntimeTestKit;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ShapeCopyPasteLifecycleEvent} and {@link AuthoringTransactionLifecycleEvent}
 * integration in {@link VerifiedShapeCopyPasteService}, including fail-closed {@code BeforeVeto}
 * cancellation, transaction wrapping, and permission enforcement.
 */
final class ShapeCopyPasteLifecycleEventsTest {

    private static final VerifiedShapeCopyPasteService.UiRunner DIRECT_RUNNER =
            new VerifiedShapeCopyPasteService.UiRunner() {
                @Override
                public <T> T run(final String label, final java.util.function.Supplier<T> work) {
                    return work.get();
                }
            };

    @Test
    void blendPasteEmitsBeforeVetoBeforeTransactionOnAndAfterInOrder() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.shapecopypaste.order");
            owner.activate();

            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch settled = new CountDownLatch(2);
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.BeforeVeto.class, e -> {
                phases.add("BeforeVeto:" + e.operation());
            });
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.Before.class, e -> {
                phases.add("Before:" + e.operation());
            });
            broker.subscribe(owner.key(), AuthoringTransactionLifecycleEvent.Before.class, e -> {
                phases.add("TxBefore:" + e.label());
            });
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.On.class, e -> {
                phases.add("On:" + e.operation());
                settled.countDown();
            });
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.After.class, e -> {
                phases.add("After:" + e.operation() + ":" + e.succeeded());
                settled.countDown();
            });

            final RecordingBridge bridge = new RecordingBridge("5.3.05");
            bridge.addObject("MeshA", ShapeObjectKind.ART_MESH, 8, "shape-A");
            bridge.addObject("MeshB", ShapeObjectKind.ART_MESH, 8, "shape-B");

            final ShapeCopyPasteLifecycleEvents shapeEvents = new ShapeCopyPasteLifecycleEvents();
            shapeEvents.attachEventBroker(broker);
            final AuthoringTransactionLifecycleEvents txEvents = new AuthoringTransactionLifecycleEvents();
            txEvents.attachEventBroker(broker);

            final VerifiedShapeCopyPasteService service =
                    new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER, shapeEvents, txPort(txEvents));

            final ShapeCopySnapshot snapshot = service.copyShapes(List.of("MeshA"));
            final ShapeCopyPasteResult result =
                    service.blendPaste(new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("MeshB"), 0.5f, true));

            assertTrue(result.executed());
            assertEquals(1, bridge.mutationCalls.get());
            assertTrue(settled.await(3, TimeUnit.SECONDS));
            assertEquals(
                    List.of(
                            "BeforeVeto:BLEND_PASTE",
                            "Before:BLEND_PASTE",
                            "TxBefore:" + VerifiedShapeCopyPasteService.UNDO_LABEL_BLEND_PASTE,
                            "On:BLEND_PASTE",
                            "After:BLEND_PASTE:true"),
                    phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoCancelsPasteWithZeroHostMutationsAndNoDownstreamLifecycleEvents() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.shapecopypaste.veto");
            owner.activate();

            final List<String> downstream = new CopyOnWriteArrayList<>();
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.BeforeVeto.class, e -> {
                e.cancel("blocked by policy");
            });
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.Before.class, e -> downstream.add("Before"));
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.On.class, e -> downstream.add("On"));
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.After.class, e -> downstream.add("After"));
            broker.subscribe(
                    owner.key(), AuthoringTransactionLifecycleEvent.Before.class, e -> downstream.add("TxBefore"));

            final RecordingBridge bridge = new RecordingBridge("5.3.05");
            bridge.addObject("MeshA", ShapeObjectKind.ART_MESH, 8, "shape-A");
            bridge.addObject("MeshB", ShapeObjectKind.ART_MESH, 8, "shape-B");
            bridge.addObject("WarpA", ShapeObjectKind.WARP_DEFORMER, 4, "warp-A");
            bridge.addObject("WarpB", ShapeObjectKind.WARP_DEFORMER, 4, "warp-B");

            final ShapeCopyPasteLifecycleEvents shapeEvents = new ShapeCopyPasteLifecycleEvents();
            shapeEvents.attachEventBroker(broker);
            final AuthoringTransactionLifecycleEvents txEvents = new AuthoringTransactionLifecycleEvents();
            txEvents.attachEventBroker(broker);

            final VerifiedShapeCopyPasteService service =
                    new VerifiedShapeCopyPasteService(bridge, DIRECT_RUNNER, shapeEvents, txPort(txEvents));

            final ShapeCopySnapshot snapshot = service.copyShapes(List.of("MeshA"));

            final ShapeCopyPasteResult blend =
                    service.blendPaste(new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("MeshB"), 0.5f, true));
            assertFalse(blend.executed());
            assertEquals(Status.INVALID_STATE, blend.status());
            assertTrue(blend.message().contains("blocked by policy"));

            final ShapeCopyPasteResult mapped = service.mappedPaste(new ShapeMappedPasteRequest(
                    snapshot.sessionId(), List.of(new ShapeMappedPastePair("MeshA", "MeshB")), 0.5f, true));
            assertFalse(mapped.executed());
            assertEquals(Status.INVALID_STATE, mapped.status());
            assertTrue(mapped.message().contains("blocked by policy"));

            final ShapeCopyPasteResult constraint =
                    service.constraintPaste(new ShapeConstraintPasteRequest("WarpA", List.of("WarpB"), true));
            assertFalse(constraint.executed());
            assertEquals(Status.INVALID_STATE, constraint.status());
            assertTrue(constraint.message().contains("blocked by policy"));

            final LifecycleOperationVetoedException settingsVeto = assertThrows(
                    LifecycleOperationVetoedException.class, () -> service.updatePasteBlendSettings(true, 0.25f));
            assertEquals("blocked by policy", settingsVeto.vetoReason());
            assertTrue(settingsVeto.getMessage().contains("blocked by policy"));

            assertEquals(0, bridge.mutationCalls.get(), "Vetoed operations must perform zero host mutations");
            assertTrue(bridge.undoStack.isEmpty(), "Vetoed operations must not pollute undo stack");
            assertTrue(downstream.isEmpty(), "Vetoed operations must not emit Before/On/After or Tx events");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoSubscriptionRequiresInterceptPermission() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker =
                    new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {}, Duration.ofMillis(75));
            final var observeOnly = broker.admit("test.observe.only");
            observeOnly.activate();
            final Set<String> observePerms =
                    Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE);
            final PermissionChecker observeChecker = checkerFor(observePerms);
            final PluginEventBus observeBus = new PluginEventBus(broker, observeOnly.key(), observeChecker);

            assertThrows(
                    CubismPermissionException.class,
                    () -> observeBus.subscribe(ShapeCopyPasteLifecycleEvent.BeforeVeto.class, e -> {}));

            final var interceptor = broker.admit("test.interceptor");
            interceptor.activate();
            final Set<String> interceptPerms = Set.of(
                    PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_CUBISM_SHAPE_COPY_PASTE_INTERCEPT);
            final PermissionChecker interceptChecker = checkerFor(interceptPerms);
            final PluginEventBus interceptBus = new PluginEventBus(broker, interceptor.key(), interceptChecker);

            assertDoesNotThrow(() -> interceptBus.subscribe(ShapeCopyPasteLifecycleEvent.BeforeVeto.class, e -> {}));
        } finally {
            scheduler.shutdown();
        }
    }

    private static VerifiedShapeCopyPasteService.TransactionLifecyclePort txPort(
            final AuthoringTransactionLifecycleEvents events) {
        return new VerifiedShapeCopyPasteService.TransactionLifecyclePort() {
            @Override
            public Optional<String> veto(
                    final AuthoringTransactionLifecycleEvent.Kind kind, final String pluginId, final String label) {
                return events.veto(kind, pluginId, label);
            }

            @Override
            public void before(
                    final AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label,
                    final String transactionId) {
                events.before(kind, pluginId, label, transactionId);
            }

            @Override
            public void on(
                    final AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label,
                    final String transactionId,
                    final dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome outcome) {
                events.on(kind, pluginId, label, transactionId, outcome);
            }

            @Override
            public void after(
                    final AuthoringTransactionLifecycleEvent.Kind kind,
                    final String pluginId,
                    final String label,
                    final String transactionId,
                    final dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome outcome,
                    final boolean succeeded) {
                events.after(kind, pluginId, label, transactionId, outcome, succeeded);
            }
        };
    }

    private static PermissionChecker checkerFor(final Set<String> granted) {
        return (permissionId, operation) -> {
            if (!granted.contains(permissionId)) {
                throw new CubismPermissionException("Missing " + permissionId + " for " + operation);
            }
        };
    }

    private static class RecordingBridge implements ShapeCopyPasteHostBridge {
        private final String version;
        private final Map<String, ResolvedObject> objects = new LinkedHashMap<>();
        private final Map<String, String> shapes = new LinkedHashMap<>();
        private final List<Runnable> undoStack = new ArrayList<>();
        private final AtomicInteger mutationCalls = new AtomicInteger();

        RecordingBridge(final String version) {
            this.version = version;
        }

        void addObject(final String id, final ShapeObjectKind kind, final int vertices, final String shape) {
            objects.put(id, new ResolvedObject(id, kind, id, vertices, 0));
            shapes.put(id, shape);
        }

        @Override
        public String cubismVersion() {
            return version;
        }

        @Override
        public boolean supportsMappedPaste() {
            return true;
        }

        @Override
        public boolean supportsConstraintPaste() {
            return true;
        }

        @Override
        public boolean isCanvasEditing() {
            return false;
        }

        @Override
        public Optional<ResolvedObject> findObject(final String objectId) {
            return Optional.ofNullable(objects.get(objectId));
        }

        @Override
        public CapturedShape captureShape(final ResolvedObject source) {
            return new CapturedShape(source, shapes.get(source.objectId()));
        }

        @Override
        public void applyBlendPaste(
                final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
                final float weight,
                final boolean overwrite,
                final String undoLabel) {
            mutationCalls.incrementAndGet();
            undoStack.add(() -> {});
        }

        @Override
        public void applyMappedPaste(
                final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
                final float weight,
                final boolean overwrite,
                final String undoLabel) {
            mutationCalls.incrementAndGet();
            undoStack.add(() -> {});
        }

        @Override
        public void applyConstraintPaste(
                final ResolvedObject source,
                final List<ResolvedObject> targets,
                final boolean overwriteExisting,
                final String undoLabel) {
            mutationCalls.incrementAndGet();
            undoStack.add(() -> {});
        }

        @Override
        public PasteBlendSettingsSnapshot readPasteBlendSettings() {
            return new PasteBlendSettingsSnapshot(false, 1.0f, true, version);
        }

        @Override
        public PasteBlendSettingsSnapshot writePasteBlendSettings(final boolean overwrite, final float weight) {
            mutationCalls.incrementAndGet();
            return new PasteBlendSettingsSnapshot(overwrite, weight, true, version);
        }
    }

    @Test
    void defaultEdtRunnerPropagatesDeferredSemanticScopeForAdmittedAndVetoedWrites() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.shapecopypaste.cross.edt");
            owner.activate();

            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            broker.subscribe(owner.key(), ShapeCopyPasteLifecycleEvent.BeforeVeto.class, event -> {
                if (vetoNext.get()) {
                    event.cancel("blocked on edt");
                }
            });

            final AtomicBoolean ranOnEdt = new AtomicBoolean(false);
            final RecordingBridge bridge = new RecordingBridge("5.3.05") {
                @Override
                public void applyBlendPaste(
                        final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
                        final float weight,
                        final boolean overwrite,
                        final String undoLabel) {
                    ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                    super.applyBlendPaste(pairs, weight, overwrite, undoLabel);
                }

                @Override
                public PasteBlendSettingsSnapshot writePasteBlendSettings(final boolean overwrite, final float weight) {
                    ranOnEdt.set(SwingUtilities.isEventDispatchThread());
                    return super.writePasteBlendSettings(overwrite, weight);
                }
            };
            bridge.addObject("MeshA", ShapeObjectKind.ART_MESH, 8, "shape-A");
            bridge.addObject("MeshB", ShapeObjectKind.ART_MESH, 8, "shape-B");

            final ShapeCopyPasteLifecycleEvents shapeEvents = new ShapeCopyPasteLifecycleEvents();
            shapeEvents.attachEventBroker(broker);
            final AuthoringTransactionLifecycleEvents txEvents = new AuthoringTransactionLifecycleEvents();
            txEvents.attachEventBroker(broker);

            // Uses default EdtDispatch.call UiRunner (real cross-EDT dispatch).
            final VerifiedShapeCopyPasteService service =
                    new VerifiedShapeCopyPasteService(bridge, shapeEvents, txPort(txEvents));

            final ShapeCopySnapshot snapshot = service.copyShapes(List.of("MeshA"));

            // 1. Admitted blendPaste across EDT claims deferred scope with confirmed=true.
            final AtomicInteger semanticClaims = new AtomicInteger();
            final AtomicBoolean confirmed = new AtomicBoolean(false);
            final ShapeCopyPasteResult admitted = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        semanticClaims.incrementAndGet();
                        confirmed.set(outcome.getAsBoolean());
                    },
                    () -> service.blendPaste(
                            new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("MeshB"), 0.5f, true)));
            assertTrue(admitted.executed());
            assertTrue(ranOnEdt.get(), "default UiRunner must execute on the EDT");
            assertEquals(1, semanticClaims.get());
            assertTrue(confirmed.get());

            // 2. Admitted updatePasteBlendSettings across EDT claims deferred scope with confirmed=true.
            semanticClaims.set(0);
            confirmed.set(false);
            ranOnEdt.set(false);
            final PasteBlendSettingsSnapshot settings = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        semanticClaims.incrementAndGet();
                        confirmed.set(outcome.getAsBoolean());
                    },
                    () -> service.updatePasteBlendSettings(true, 0.75f));
            assertTrue(settings.overwriteKeyform());
            assertTrue(ranOnEdt.get());
            assertEquals(1, semanticClaims.get());
            assertTrue(confirmed.get());

            // 3. Vetoed blendPaste across EDT never claims deferred scope.
            vetoNext.set(true);
            semanticClaims.set(0);
            final ShapeCopyPasteResult vetoed = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        semanticClaims.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    () -> service.blendPaste(
                            new ShapeBlendPasteRequest(snapshot.sessionId(), List.of("MeshB"), 0.5f, true)));
            assertFalse(vetoed.executed());
            assertEquals(0, semanticClaims.get(), "Vetoed write across EDT must not claim deferred semantic scope");
        } finally {
            scheduler.shutdown();
        }
    }
}

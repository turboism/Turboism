package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies Tier 1 lifecycle write boundaries: thread-local re-entrancy guards, direct model-object
 * write lifecycle phases and {@code BeforeVeto} short-circuiting, and direct mesh-edit operations.
 */
final class Tier1LifecycleWriteBoundariesTest {

    @Test
    void activeScopeReentrancyGuardsTrackDepthAndCleanUpOnException() {
        final ModelObjectLifecycleEvents modelEvents = new ModelObjectLifecycleEvents();
        final PsdTextureReplaceLifecycleEvents psdEvents = new PsdTextureReplaceLifecycleEvents();
        final MeshEditLifecycleEvents meshEvents = new MeshEditLifecycleEvents();

        assertFalse(modelEvents.isActiveOnCurrentThread());
        assertFalse(psdEvents.isActiveOnCurrentThread());
        assertFalse(meshEvents.isActiveOnCurrentThread());

        // Nested Supplier + Runnable scopes keep depth balanced.
        final String modelValue = modelEvents.runWithinActiveScope(() -> {
            assertTrue(modelEvents.isActiveOnCurrentThread());
            modelEvents.runWithinActiveScope(() -> assertTrue(modelEvents.isActiveOnCurrentThread()));
            assertTrue(modelEvents.isActiveOnCurrentThread(), "outer scope must remain active after inner exits");
            return "ok";
        });
        assertEquals("ok", modelValue);
        assertFalse(modelEvents.isActiveOnCurrentThread());

        final String psdValue = psdEvents.runWithinActiveScope(() -> {
            assertTrue(psdEvents.isActiveOnCurrentThread());
            psdEvents.runWithinActiveScope(() -> assertTrue(psdEvents.isActiveOnCurrentThread()));
            assertTrue(psdEvents.isActiveOnCurrentThread());
            return "psd-ok";
        });
        assertEquals("psd-ok", psdValue);
        assertFalse(psdEvents.isActiveOnCurrentThread());

        final String meshValue = meshEvents.runWithinActiveScope(() -> {
            assertTrue(meshEvents.isActiveOnCurrentThread());
            meshEvents.runWithinActiveScope(() -> assertTrue(meshEvents.isActiveOnCurrentThread()));
            assertTrue(meshEvents.isActiveOnCurrentThread());
            return "mesh-ok";
        });
        assertEquals("mesh-ok", meshValue);
        assertFalse(meshEvents.isActiveOnCurrentThread());

        // Exception inside active scope still decrements and cleans up ThreadLocal.
        assertThrows(
                IllegalStateException.class,
                () -> modelEvents.runWithinActiveScope(() -> {
                    assertTrue(modelEvents.isActiveOnCurrentThread());
                    throw new IllegalStateException("boom");
                }));
        assertFalse(modelEvents.isActiveOnCurrentThread());

        assertThrows(
                IllegalStateException.class,
                () -> psdEvents.runWithinActiveScope(() -> {
                    assertTrue(psdEvents.isActiveOnCurrentThread());
                    throw new IllegalStateException("boom");
                }));
        assertFalse(psdEvents.isActiveOnCurrentThread());

        assertThrows(
                IllegalStateException.class,
                () -> meshEvents.runWithinActiveScope(() -> {
                    assertTrue(meshEvents.isActiveOnCurrentThread());
                    throw new IllegalStateException("boom");
                }));
        assertFalse(meshEvents.isActiveOnCurrentThread());
    }

    @Test
    void directModelObjectWriteBoundariesPublishFourPhasesHonorVetoAndSuppressDoublePublish() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.direct-model-object.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(7);

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (shouldVeto.get()) {
                    e.cancel("blocked-" + e.operation());
                }
            });
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final ModelObjectLifecycleEvents events = new ModelObjectLifecycleEvents();
            events.attachEventBroker(broker);

            final AtomicInteger hostMutations = new AtomicInteger();
            final ModelObjectReference partParent = new ModelObjectReference(ModelObjectKind.PART, "PartRoot");
            final ModelObjectReference meshRef = new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh1");
            final ModelObjectReference warpRef = new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "Warp1");

            // 1. Veto aborts every direct write boundary before host mutation with zero Before/On/After.
            final ModelObjectOperationException createVeto = assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runCreate(
                            events,
                            ModelObjectKind.ART_MESH,
                            Optional.of(partParent),
                            Optional.of("Face"),
                            () -> {
                                hostMutations.incrementAndGet();
                                return "ArtMesh1";
                            },
                            id -> new ModelObjectReference(ModelObjectKind.ART_MESH, id),
                            id -> "Face"));
            assertEquals(ModelObjectOperationException.Code.CONFLICT, createVeto.code());
            assertEquals(0, hostMutations.get());
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof ModelObjectLifecycleEvent.BeforeVeto);

            recorded.clear();
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runRename(
                            events, ModelObjectKind.ART_MESH, meshRef, "Renamed", hostMutations::incrementAndGet));
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runReparent(
                            events,
                            ModelObjectKind.ART_MESH,
                            meshRef,
                            Optional.of(partParent),
                            hostMutations::incrementAndGet));
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runDelete(
                            events, ModelObjectKind.ART_MESH, meshRef, hostMutations::incrementAndGet));
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runDeleteAndReflect(
                            events, ModelObjectKind.WARP_DEFORMER, warpRef, () -> {
                                hostMutations.incrementAndGet();
                                return "reflected";
                            }));
            assertEquals(0, hostMutations.get());
            assertEquals(4, recorded.size());
            assertTrue(recorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));

            // 2. Allowed path publishes BeforeVeto -> Before -> On -> After for all operations.
            recorded.clear();
            shouldVeto.set(false);
            assertEquals(
                    "ArtMesh1",
                    EditorModelObjectLifecycleSupport.runCreate(
                            events,
                            ModelObjectKind.ART_MESH,
                            Optional.of(partParent),
                            Optional.of("Face"),
                            () -> {
                                assertTrue(events.isActiveOnCurrentThread());
                                hostMutations.incrementAndGet();
                                return "ArtMesh1";
                            },
                            id -> new ModelObjectReference(ModelObjectKind.ART_MESH, id),
                            id -> "Face"));
            assertEquals(
                    List.of("PartA", "PartB"),
                    EditorModelObjectLifecycleSupport.runCreateMany(
                            events,
                            ModelObjectKind.PART,
                            List.of(Optional.of(partParent), Optional.of(partParent)),
                            List.of(Optional.of("A"), Optional.of("B")),
                            () -> {
                                hostMutations.incrementAndGet();
                                return List.of("PartA", "PartB");
                            },
                            id -> new ModelObjectReference(ModelObjectKind.PART, id),
                            id -> id));
            EditorModelObjectLifecycleSupport.runRename(
                    events, ModelObjectKind.ART_MESH, meshRef, "Face2", hostMutations::incrementAndGet);
            EditorModelObjectLifecycleSupport.runReparent(
                    events, ModelObjectKind.ART_MESH, meshRef, Optional.of(partParent), hostMutations::incrementAndGet);
            EditorModelObjectLifecycleSupport.runDelete(
                    events, ModelObjectKind.ART_MESH, meshRef, hostMutations::incrementAndGet);
            assertEquals(
                    "reflected",
                    EditorModelObjectLifecycleSupport.runDeleteAndReflect(
                            events, ModelObjectKind.WARP_DEFORMER, warpRef, () -> {
                                hostMutations.incrementAndGet();
                                return "reflected";
                            }));

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(6, hostMutations.get());
            assertEquals(
                    7,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    7,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    7,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                            .count());
            final List<ModelObjectLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(7, afters.size());
            assertTrue(afters.stream().allMatch(ModelObjectLifecycleEvent.After::succeeded));
            assertTrue(afters.stream()
                    .anyMatch(e -> e.operation() == ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN
                            && e.deletePolicy().equals(Optional.of(ModelObjectDeletePolicy.REFLECT_TO_CHILDREN))));

            // 3. Outer active scope (e.g., RuntimeModelObjectService) suppresses inner double-publication.
            recorded.clear();
            events.runWithinActiveScope(() -> EditorModelObjectLifecycleSupport.runRename(
                    events, ModelObjectKind.ART_MESH, meshRef, "NoDoublePublish", hostMutations::incrementAndGet));
            assertEquals(7, hostMutations.get());
            assertTrue(recorded.isEmpty(), "inner write inside active scope must not double-publish");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void directMeshEditBoundariesPublishAllNewOperationsAndHonorBeforeVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.direct-mesh-edit.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<MeshEditLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);

            final List<MeshEditLifecycleEvent.Operation> newOperations = List.of(
                    MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                    MeshEditLifecycleEvent.Operation.FIT_CONTOUR,
                    MeshEditLifecycleEvent.Operation.AUTO_CONNECT,
                    MeshEditLifecycleEvent.Operation.RESET_MESH,
                    MeshEditLifecycleEvent.Operation.GENERATE_MESH);
            final CountDownLatch afterLatch = new CountDownLatch(newOperations.size());

            bus.subscribe(MeshEditLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (shouldVeto.get()) {
                    e.cancel("mesh-blocked-" + e.operation());
                }
            });
            bus.subscribe(MeshEditLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(MeshEditLifecycleEvent.On.class, recorded::add);
            bus.subscribe(MeshEditLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final MeshEditLifecycleEvents events = new MeshEditLifecycleEvents();
            events.attachEventBroker(broker);
            final AtomicInteger hostCalls = new AtomicInteger();

            // 1. Vetoed path throws IllegalStateException before host call, emits only BeforeVeto.
            for (final MeshEditLifecycleEvent.Operation op : newOperations) {
                assertThrows(
                        IllegalStateException.class,
                        () -> EditorModelObjectLifecycleSupport.runMeshEdit(
                                events,
                                op,
                                1,
                                () -> {
                                    hostCalls.incrementAndGet();
                                    return true;
                                },
                                Boolean::booleanValue));
            }
            assertEquals(0, hostCalls.get());
            assertEquals(newOperations.size(), recorded.size());
            assertTrue(recorded.stream().allMatch(MeshEditLifecycleEvent.BeforeVeto.class::isInstance));

            // 2. Allowed path publishes all 4 phases for each new operation.
            recorded.clear();
            shouldVeto.set(false);
            for (final MeshEditLifecycleEvent.Operation op : newOperations) {
                assertTrue(EditorModelObjectLifecycleSupport.runMeshEdit(
                        events,
                        op,
                        1,
                        () -> {
                            assertTrue(events.isActiveOnCurrentThread());
                            hostCalls.incrementAndGet();
                            return true;
                        },
                        Boolean::booleanValue));
            }
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(newOperations.size(), hostCalls.get());
            assertEquals(
                    newOperations.size(),
                    recorded.stream()
                            .filter(MeshEditLifecycleEvent.On.class::isInstance)
                            .count());
            final List<MeshEditLifecycleEvent.After> afters = recorded.stream()
                    .filter(MeshEditLifecycleEvent.After.class::isInstance)
                    .map(MeshEditLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(
                    newOperations,
                    afters.stream().map(MeshEditLifecycleEvent.After::operation).toList());
            assertTrue(afters.stream().allMatch(MeshEditLifecycleEvent.After::succeeded));

            // 3. Outer active scope suppresses duplicate inner emission.
            recorded.clear();
            events.runWithinActiveScope(() -> EditorModelObjectLifecycleSupport.runMeshEdit(
                    events,
                    MeshEditLifecycleEvent.Operation.RESIZE_WITH_SCALE,
                    1,
                    () -> {
                        hostCalls.incrementAndGet();
                        return true;
                    },
                    Boolean::booleanValue));
            assertEquals(newOperations.size() + 1, hostCalls.get());
            assertTrue(recorded.isEmpty());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void runCreateAndRunCreateManyReportAfterFailedWhenPostActionExtractorThrows() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.extractor-failure.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(3);

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final ModelObjectLifecycleEvents events = new ModelObjectLifecycleEvents();
            events.attachEventBroker(broker);
            final ModelObjectReference parent = new ModelObjectReference(ModelObjectKind.PART, "PartRoot");

            // 1. runCreate extractor throws -> caller receives exception, no On emitted, After.succeeded == false.
            final IllegalStateException singleFailure = assertThrows(
                    IllegalStateException.class,
                    () -> EditorModelObjectLifecycleSupport.runCreate(
                            events,
                            ModelObjectKind.PART,
                            Optional.of(parent),
                            Optional.of("PartX"),
                            () -> "created-part",
                            ignored -> {
                                throw new IllegalStateException("extractor-boom");
                            },
                            ignored -> "PartX"));
            assertEquals("extractor-boom", singleFailure.getMessage());

            // 2. runCreateMany extractor throws -> caller receives exception, no On emitted, all After.succeeded ==
            // false.
            final IllegalStateException batchFailure = assertThrows(
                    IllegalStateException.class,
                    () -> EditorModelObjectLifecycleSupport.runCreateMany(
                            events,
                            ModelObjectKind.PART,
                            List.of(Optional.of(parent), Optional.of(parent)),
                            List.of(Optional.of("PartA"), Optional.of("PartB")),
                            () -> List.of("a", "b"),
                            id -> new ModelObjectReference(ModelObjectKind.PART, id),
                            id -> {
                                if ("b".equals(id)) {
                                    throw new IllegalStateException("batch-name-boom");
                                }
                                return id;
                            }));
            assertEquals("batch-name-boom", batchFailure.getMessage());

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                            .count(),
                    "On must not be emitted when post-action extraction throws");
            final List<ModelObjectLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(3, afters.size());
            assertTrue(afters.stream().noneMatch(ModelObjectLifecycleEvent.After::succeeded));
            assertEquals(Optional.of("extractor-boom"), afters.get(0).resultSummary());
            assertEquals(Optional.of("batch-name-boom"), afters.get(1).resultSummary());
            assertEquals(Optional.of("batch-name-boom"), afters.get(2).resultSummary());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void heterogeneousAutoCreateBatchClassifiesRotationSlotsAndEmitsAllCreatedDeformers() throws Exception {
        assertEquals(
                ModelObjectKind.ROTATION_DEFORMER,
                EditorModelObjectLifecycleSupport.autoDeformerSlotKind(
                        dev.turboism.sdk.cubism.model.AutoDeformerSlot.UPPER_BODY_Z));
        assertEquals(
                ModelObjectKind.ROTATION_DEFORMER,
                EditorModelObjectLifecycleSupport.autoDeformerSlotKind(
                        dev.turboism.sdk.cubism.model.AutoDeformerSlot.FACE_ROT));
        assertEquals(
                ModelObjectKind.ROTATION_DEFORMER,
                EditorModelObjectLifecycleSupport.autoDeformerSlotKind(
                        dev.turboism.sdk.cubism.model.AutoDeformerSlot.RIGHT_ARM_ROT));
        assertEquals(
                ModelObjectKind.WARP_DEFORMER,
                EditorModelObjectLifecycleSupport.autoDeformerSlotKind(
                        dev.turboism.sdk.cubism.model.AutoDeformerSlot.FACE));
        assertEquals(
                ModelObjectKind.WARP_DEFORMER,
                EditorModelObjectLifecycleSupport.autoDeformerSlotKind(
                        dev.turboism.sdk.cubism.model.AutoDeformerSlot.UPPER_BODY_Y));

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.auto-create-batch.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(3);

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final ModelObjectLifecycleEvents events = new ModelObjectLifecycleEvents();
            events.attachEventBroker(broker);

            final List<EditorModelObjectLifecycleSupport.CreateRequest> requests = List.of(
                    new EditorModelObjectLifecycleSupport.CreateRequest(
                            ModelObjectKind.WARP_DEFORMER, Optional.empty(), Optional.of("FACE")),
                    new EditorModelObjectLifecycleSupport.CreateRequest(
                            ModelObjectKind.ROTATION_DEFORMER, Optional.empty(), Optional.of("UPPER_BODY_Z")),
                    new EditorModelObjectLifecycleSupport.CreateRequest(
                            ModelObjectKind.ROTATION_DEFORMER, Optional.empty(), Optional.of("FACE_ROT")));

            final String batchResult = EditorModelObjectLifecycleSupport.runCreateHeterogeneousBatch(
                    events,
                    requests,
                    () -> "batch-ok",
                    ignored -> List.of(
                            new EditorModelObjectLifecycleSupport.CreatedObject(
                                    ModelObjectKind.WARP_DEFORMER,
                                    new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_Face"),
                                    Optional.of("D_Face")),
                            new EditorModelObjectLifecycleSupport.CreatedObject(
                                    ModelObjectKind.ROTATION_DEFORMER,
                                    new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "R_UpperBodyZ"),
                                    Optional.of("R_UpperBodyZ")),
                            new EditorModelObjectLifecycleSupport.CreatedObject(
                                    ModelObjectKind.ROTATION_DEFORMER,
                                    new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "R_FaceRot"),
                                    Optional.of("R_FaceRot"))));

            assertEquals("batch-ok", batchResult);
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));

            final List<ModelObjectLifecycleEvent.On> ons = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                    .map(ModelObjectLifecycleEvent.On.class::cast)
                    .toList();
            assertEquals(3, ons.size(), "all created deformers in the batch must be emitted");
            assertEquals(ModelObjectKind.WARP_DEFORMER, ons.get(0).kind());
            assertEquals(
                    Optional.of(new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_Face")),
                    ons.get(0).target());
            assertEquals(ModelObjectKind.ROTATION_DEFORMER, ons.get(1).kind());
            assertEquals(
                    Optional.of(new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "R_UpperBodyZ")),
                    ons.get(1).target());
            assertEquals(ModelObjectKind.ROTATION_DEFORMER, ons.get(2).kind());
            assertEquals(
                    Optional.of(new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "R_FaceRot")),
                    ons.get(2).target());

            final List<ModelObjectLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(3, afters.size());
            assertTrue(afters.stream().allMatch(ModelObjectLifecycleEvent.After::succeeded));
            for (int i = 0; i < 3; i++) {
                assertEquals(ons.get(i).kind(), afters.get(i).kind(), "After.kind must match On.kind and target.kind");
                assertEquals(ons.get(i).target(), afters.get(i).target());
            }
        } finally {
            scheduler.shutdown();
        }
    }
}

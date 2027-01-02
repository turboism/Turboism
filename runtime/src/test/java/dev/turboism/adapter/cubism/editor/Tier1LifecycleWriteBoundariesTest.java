package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.rename.EditorModelObjectBatchRenameLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test
    void setIdAndArtMeshBatchBoundariesPublishFourPhasesAndHonorVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.set-id-and-artmesh-batch.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoSecond = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(5);

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (vetoSecond.get()
                        && (e.operation() == ModelObjectLifecycleEvent.Operation.SET_ID
                                || e.target()
                                        .map(ModelObjectReference::id)
                                        .filter("ArtMesh2"::equals)
                                        .isPresent())) {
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
            final ModelObjectReference mesh1 = new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh1");
            final ModelObjectReference mesh2 = new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMesh2");
            final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> artMeshBatch = List.of(
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ART_MESH, mesh1, Optional.empty()),
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ART_MESH, mesh2, Optional.empty()));

            // 1. Veto aborts SET_ID and both batch ArtMesh operations with zero host mutations and zero
            // Before/On/After.
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runSetId(
                            events, ModelObjectKind.ART_MESH, mesh1, "ArtMeshRenamed", hostMutations::incrementAndGet));
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runReplaceClipMasks(
                            events, artMeshBatch, hostMutations::incrementAndGet));
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runShiftDrawOrders(
                            events, artMeshBatch, hostMutations::incrementAndGet));
            assertEquals(0, hostMutations.get());
            assertTrue(recorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));
            assertEquals(5, recorded.size(), "SET_ID(1) + REPLACE_CLIP_MASKS(2) + SHIFT_DRAW_ORDERS(2)");

            // 2. Allowed path publishes BeforeVeto -> Before -> On -> After for every target.
            recorded.clear();
            vetoSecond.set(false);
            EditorModelObjectLifecycleSupport.runSetId(
                    events, ModelObjectKind.ART_MESH, mesh1, "ArtMeshRenamed", () -> {
                        assertTrue(events.isActiveOnCurrentThread());
                        hostMutations.incrementAndGet();
                    });
            EditorModelObjectLifecycleSupport.runReplaceClipMasks(events, artMeshBatch, hostMutations::incrementAndGet);
            EditorModelObjectLifecycleSupport.runShiftDrawOrders(events, artMeshBatch, hostMutations::incrementAndGet);

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(3, hostMutations.get());
            assertEquals(
                    5,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    5,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    5,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                            .count());
            final List<ModelObjectLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(5, afters.size());
            assertTrue(afters.stream().allMatch(ModelObjectLifecycleEvent.After::succeeded));
            assertTrue(afters.stream()
                    .anyMatch(e -> e.operation() == ModelObjectLifecycleEvent.Operation.SET_ID
                            && e.resultSummary().equals(Optional.of("ArtMeshRenamed"))));
            assertEquals(
                    2,
                    afters.stream()
                            .filter(e -> e.operation() == ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS)
                            .count());
            assertEquals(
                    2,
                    afters.stream()
                            .filter(e -> e.operation() == ModelObjectLifecycleEvent.Operation.SHIFT_DRAW_ORDERS)
                            .count());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void batchRenameAndHeterogeneousRenameBoundariesHonorAtomicVetoAndPartNameRewrite() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.batch-rename.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<ModelObjectLifecycleEvent> modelRecorded = new CopyOnWriteArrayList<>();
            final List<ParameterStructureLifecycleEvent> paramRecorded = new CopyOnWriteArrayList<>();
            final List<PartNameEvent> partNameRecorded = new CopyOnWriteArrayList<>();
            final AtomicReference<String> vetoMode = new AtomicReference<>("PART_NAME");
            final CountDownLatch modelAfterLatch = new CountDownLatch(5);
            final CountDownLatch paramAfterLatch = new CountDownLatch(1);
            final CountDownLatch partAfterLatch = new CountDownLatch(1);

            bus.subscribe(PartNameEvent.Before.class, e -> {
                partNameRecorded.add(e);
                if ("PART_NAME".equals(vetoMode.get())) {
                    e.cancel("part-name-blocked");
                } else if ("ALLOW_REWRITE".equals(vetoMode.get())) {
                    e.setName("Part_Rewritten");
                }
            });
            bus.subscribe(PartNameEvent.On.class, partNameRecorded::add);
            bus.subscribe(PartNameEvent.After.class, e -> {
                partNameRecorded.add(e);
                partAfterLatch.countDown();
            });
            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                modelRecorded.add(e);
                if ("MODEL_OBJECT".equals(vetoMode.get())
                        && e.target()
                                .map(ModelObjectReference::id)
                                .filter("MeshA"::equals)
                                .isPresent()) {
                    e.cancel("mesh-blocked");
                } else if ("DEFORMER_BATCH".equals(vetoMode.get())
                        && e.target()
                                .map(ModelObjectReference::id)
                                .filter("RotA"::equals)
                                .isPresent()) {
                    e.cancel("deformer-blocked");
                }
            });
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, modelRecorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, modelRecorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                modelRecorded.add(e);
                modelAfterLatch.countDown();
            });
            bus.subscribe(ParameterStructureLifecycleEvent.BeforeVeto.class, e -> {
                paramRecorded.add(e);
                if ("PARAMETER".equals(vetoMode.get())) {
                    e.cancel("param-blocked");
                }
            });
            bus.subscribe(ParameterStructureLifecycleEvent.Before.class, paramRecorded::add);
            bus.subscribe(ParameterStructureLifecycleEvent.On.class, paramRecorded::add);
            bus.subscribe(ParameterStructureLifecycleEvent.After.class, e -> {
                paramRecorded.add(e);
                paramAfterLatch.countDown();
            });

            final ModelObjectLifecycleEvents modelEvents = new ModelObjectLifecycleEvents();
            modelEvents.attachEventBroker(broker);
            final ParameterStructureLifecycleEvents paramEvents = new ParameterStructureLifecycleEvents();
            paramEvents.attachEventBroker(broker);

            final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> deformerBatch = List.of(
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.WARP_DEFORMER,
                            new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpA"),
                            Optional.of("WarpA_R")),
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ROTATION_DEFORMER,
                            new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "RotA"),
                            Optional.of("RotA_R")));

            final List<EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem> mixedBatch = List.of(
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.PART, "PartA", new Object(), "PartA", "PartA_R"),
                            ModelObjectKind.PART),
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.DEFORMER, "WarpA", new Object(), "WarpA", "WarpA_R"),
                            ModelObjectKind.WARP_DEFORMER),
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.ART_MESH, "MeshA", new Object(), "MeshA", "MeshA_R"),
                            ModelObjectKind.ART_MESH),
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.PARAMETER, "ParamAngleX", new Object(), "Angle X", "Angle X_R"),
                            null));

            final AtomicInteger hostMutations = new AtomicInteger();

            // 1. Veto via PartNameEvent.Before aborts the entire heterogeneous batch before any mutation.
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> ModelObjectLifecyclePortAdapter.runHeterogeneousRenameBatch(
                            modelEvents, paramEvents, broker, "model-1", mixedBatch, ignored -> {
                                hostMutations.incrementAndGet();
                            }));
            assertEquals(0, hostMutations.get());
            assertTrue(modelRecorded.isEmpty());
            assertTrue(paramRecorded.isEmpty());

            // 2. Veto via ModelObjectLifecycleEvent.BeforeVeto on a later item aborts the entire batch.
            vetoMode.set("MODEL_OBJECT");
            partNameRecorded.clear();
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> ModelObjectLifecyclePortAdapter.runHeterogeneousRenameBatch(
                            modelEvents, paramEvents, broker, "model-1", mixedBatch, ignored -> {
                                hostMutations.incrementAndGet();
                            }));
            assertEquals(0, hostMutations.get());
            assertTrue(modelRecorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));
            assertTrue(paramRecorded.isEmpty());

            // 3. Veto via ParameterStructureLifecycleEvent.BeforeVeto(RENAME_PARAMETER) aborts the entire batch.
            vetoMode.set("PARAMETER");
            modelRecorded.clear();
            partNameRecorded.clear();
            assertThrows(
                    dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException.class,
                    () -> ModelObjectLifecyclePortAdapter.runHeterogeneousRenameBatch(
                            modelEvents, paramEvents, broker, "model-1", mixedBatch, ignored -> {
                                hostMutations.incrementAndGet();
                            }));
            assertEquals(0, hostMutations.get());
            assertTrue(modelRecorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));
            assertEquals(1, paramRecorded.size());
            assertTrue(paramRecorded.get(0) instanceof ParameterStructureLifecycleEvent.BeforeVeto veto
                    && veto.operation() == ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER);

            // 4. Veto on second deformer in runRenameBatch aborts the entire batch.
            vetoMode.set("DEFORMER_BATCH");
            modelRecorded.clear();
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runRenameBatch(
                            modelEvents, deformerBatch, hostMutations::incrementAndGet));
            assertEquals(0, hostMutations.get());
            assertEquals(2, modelRecorded.size());
            assertTrue(modelRecorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));

            // 5. Allowed path with PartNameEvent.Before rewrite propagates the rewritten name and emits all phases.
            vetoMode.set("ALLOW_REWRITE");
            modelRecorded.clear();
            paramRecorded.clear();
            partNameRecorded.clear();
            final AtomicReference<List<String>> capturedEffectiveNames = new AtomicReference<>();

            EditorModelObjectLifecycleSupport.runRenameBatch(modelEvents, deformerBatch, () -> {
                assertTrue(modelEvents.isActiveOnCurrentThread());
                hostMutations.incrementAndGet();
            });
            ModelObjectLifecyclePortAdapter.runHeterogeneousRenameBatch(
                    modelEvents, paramEvents, broker, "model-1", mixedBatch, effectiveTargets -> {
                        assertTrue(modelEvents.isActiveOnCurrentThread());
                        capturedEffectiveNames.set(effectiveTargets.stream()
                                .map(EditorObjectBatchRenameAccess.ObjectRenameTarget::replacementName)
                                .toList());
                        hostMutations.incrementAndGet();
                    });

            assertTrue(modelAfterLatch.await(5, TimeUnit.SECONDS));
            assertTrue(paramAfterLatch.await(5, TimeUnit.SECONDS));
            assertTrue(partAfterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(2, hostMutations.get());
            assertEquals(List.of("Part_Rewritten", "WarpA_R", "MeshA_R", "Angle X_R"), capturedEffectiveNames.get());
            assertTrue(partNameRecorded.stream()
                    .anyMatch(
                            e -> e instanceof PartNameEvent.After after && "Part_Rewritten".equals(after.finalName())));
            assertTrue(modelRecorded.stream()
                    .anyMatch(e -> e instanceof ModelObjectLifecycleEvent.After after
                            && after.kind() == ModelObjectKind.PART
                            && after.resultSummary().equals(Optional.of("Part_Rewritten"))));
            assertTrue(paramRecorded.stream()
                    .anyMatch(e -> e instanceof ParameterStructureLifecycleEvent.After after
                            && after.operation() == ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER
                            && after.parameterIds()
                                    .equals(List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")))
                            && after.succeeded()));
            assertFalse(modelEvents.isActiveOnCurrentThread());
        } finally {
            scheduler.shutdown();
        }
    }
}

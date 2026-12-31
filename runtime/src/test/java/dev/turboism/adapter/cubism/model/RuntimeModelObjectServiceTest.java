package dev.turboism.adapter.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.DeformerDeleteAndReflectResult;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeleteImpactCategory;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeletePreviewRequest;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeleteStatus;
import dev.turboism.sdk.cubism.service.query.ModelObjectStateToken;
import dev.turboism.sdk.cubism.service.query.ModelReferenceDirection;
import dev.turboism.sdk.cubism.service.query.ModelReferenceNodeKind;
import dev.turboism.sdk.cubism.service.query.ModelReferencePage;
import dev.turboism.sdk.cubism.service.query.ModelReferenceQuery;
import dev.turboism.sdk.cubism.service.query.ModelReferenceRole;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

final class RuntimeModelObjectServiceTest {

    @Test
    void mapsTypedAutomationToTheNaturalHierarchyApi() {
        final MutableModel model = new MutableModel();
        final MutablePart root = model.addPart("PartRoot", "Root", null);
        final MutableDrawable face = model.addDrawable("ArtMeshFace", "Face", root);
        final MutableWarp warp = model.addWarp("WarpFace", "Face Warp", root, grid(1, 1));
        final MutableRotation rotation = model.addRotation(
                "RotationHead", "Head Rotation", root, new RotationDeformerForm(0F, 0F, 0F, 1F, false, false));
        final RuntimeModelObjectService service = service(model, () -> true);

        assertEquals(4, service.list().size());
        assertEquals(
                List.of(
                        ModelObjectKind.PART,
                        ModelObjectKind.ART_MESH,
                        ModelObjectKind.WARP_DEFORMER,
                        ModelObjectKind.ROTATION_DEFORMER),
                service.list().stream().map(value -> value.reference().kind()).toList());

        service.rename(
                new ModelObjectReference(ModelObjectKind.ART_MESH, face.id().value()), "Face Renamed");
        assertEquals("Face Renamed", face.name());

        final var reparentedFace = service.reparent(
                new ModelObjectReference(ModelObjectKind.ART_MESH, face.id().value()),
                new ModelObjectReference(
                        ModelObjectKind.WARP_DEFORMER, warp.id().value()),
                -1);
        assertEquals(
                Optional.of(new ModelObjectReference(
                        ModelObjectKind.WARP_DEFORMER, warp.id().value())),
                reparentedFace.parent());
        final var reparentedWarp = service.reparent(
                new ModelObjectReference(
                        ModelObjectKind.WARP_DEFORMER, warp.id().value()),
                new ModelObjectReference(
                        ModelObjectKind.ROTATION_DEFORMER, rotation.id().value()),
                0);
        assertEquals(
                Optional.of(new ModelObjectReference(
                        ModelObjectKind.ROTATION_DEFORMER, rotation.id().value())),
                reparentedWarp.parent());

        final var createdPart = service.create(new ModelObjectCreateRequest.Part(
                "Accessory",
                Optional.of(
                        new ModelObjectReference(ModelObjectKind.PART, root.id().value()))));
        assertEquals(ModelObjectKind.PART, createdPart.reference().kind());
        assertEquals(
                Optional.of(root.id()),
                model.parts.find(new PartId(createdPart.reference().id())).parentId());

        final MutablePart accessoryGroup = model.addPart("PartAccessoryGroup", "Accessory Group", root);
        final var reparentedPart = service.reparent(
                createdPart.reference(),
                new ModelObjectReference(
                        ModelObjectKind.PART, accessoryGroup.id().value()),
                1);
        assertEquals(
                Optional.of(new ModelObjectReference(
                        ModelObjectKind.PART, accessoryGroup.id().value())),
                reparentedPart.parent());
        final ModelObjectOperationException invalidPartParent = assertThrows(
                ModelObjectOperationException.class,
                () -> service.reparent(
                        createdPart.reference(),
                        new ModelObjectReference(
                                ModelObjectKind.WARP_DEFORMER, warp.id().value()),
                        -1));
        assertEquals(ModelObjectOperationException.Code.INVALID_REQUEST, invalidPartParent.code());

        final ArtMeshGeometry geometry = triangle();
        final var createdMesh = service.create(
                new ModelObjectCreateRequest.ArtMesh("Accessory Mesh", Optional.of(createdPart.reference()), geometry));
        assertEquals(
                geometry,
                model.drawables
                        .find(new ArtMeshId(createdMesh.reference().id()))
                        .geometry());

        final WarpGrid requestedGrid = grid(2, 3);
        final var createdWarp = service.create(new ModelObjectCreateRequest.WarpDeformer(
                "Accessory Warp", Optional.of(createdPart.reference()), requestedGrid));
        assertEquals(
                requestedGrid,
                model.warps.find(new DeformerId(createdWarp.reference().id())).grid());

        final RotationDeformerForm requestedForm = new RotationDeformerForm(15F, 2F, 3F, 1.25F, true, false);
        final var createdRotation = service.create(new ModelObjectCreateRequest.RotationDeformer(
                "Accessory Rotation", Optional.of(createdPart.reference()), requestedForm));
        assertEquals(
                requestedForm,
                model.rotations
                        .find(new DeformerId(createdRotation.reference().id()))
                        .form());

        assertThrows(
                ModelObjectOperationException.class,
                () -> service.delete(createdPart.reference(), ModelObjectDeletePolicy.REJECT_REFERENCED));
        service.delete(createdMesh.reference(), ModelObjectDeletePolicy.REJECT_REFERENCED);
        assertFalse(model.contains(createdMesh.reference()));
        service.delete(createdPart.reference(), ModelObjectDeletePolicy.CASCADE);
        assertFalse(model.contains(createdPart.reference()));

        assertEquals(warp, model.deformers.find(warp.id()));
        assertEquals(rotation, model.deformers.find(rotation.id()));
    }

    @Test
    void deleteWithReflectToChildrenDelegatesToDeformerAndRejectsNonDeformers() {
        final MutableModel model = new MutableModel();
        final MutablePart root = model.addPart("PartRoot", "Root", null);
        final MutableDrawable face = model.addDrawable("ArtMeshFace", "Face", root);
        final MutableWarp warp = model.addWarp("WarpFace", "Face Warp", root, grid(1, 1));
        final MutableRotation rotation = model.addRotation(
                "RotationHead", "Head Rotation", root, new RotationDeformerForm(0F, 0F, 0F, 1F, false, false));
        final RuntimeModelObjectService service = service(model, () -> true);

        final ModelObjectReference warpRef = new ModelObjectReference(
                ModelObjectKind.WARP_DEFORMER, warp.id().value());
        final ModelObjectReference rotationRef = new ModelObjectReference(
                ModelObjectKind.ROTATION_DEFORMER, rotation.id().value());
        final ModelObjectReference partRef =
                new ModelObjectReference(ModelObjectKind.PART, root.id().value());
        final ModelObjectReference meshRef =
                new ModelObjectReference(ModelObjectKind.ART_MESH, face.id().value());

        final ModelObjectOperationException partFailure = assertThrows(
                ModelObjectOperationException.class,
                () -> service.delete(partRef, ModelObjectDeletePolicy.REFLECT_TO_CHILDREN));
        assertEquals(ModelObjectOperationException.Code.INVALID_REQUEST, partFailure.code());

        final ModelObjectOperationException meshFailure = assertThrows(
                ModelObjectOperationException.class,
                () -> service.delete(meshRef, ModelObjectDeletePolicy.REFLECT_TO_CHILDREN));
        assertEquals(ModelObjectOperationException.Code.INVALID_REQUEST, meshFailure.code());

        service.delete(warpRef, ModelObjectDeletePolicy.REFLECT_TO_CHILDREN);
        assertTrue(warp.reflectedOnDelete);
        assertFalse(model.contains(warpRef));

        service.delete(rotationRef, ModelObjectDeletePolicy.REFLECT_TO_CHILDREN);
        assertTrue(rotation.reflectedOnDelete);
        assertFalse(model.contains(rotationRef));
    }

    @Test
    void rejectsUnavailableCreateProviderBeforeReadingTheActiveModelOrParent() {
        final AtomicBoolean activeRead = new AtomicBoolean();
        final RuntimeModelObjectService service = new RuntimeModelObjectService(
                new UnavailableCreateAccess(activeRead), PermissionChecker.allowAll(), () -> true);

        final ModelObjectOperationException failure = assertThrows(
                ModelObjectOperationException.class,
                () -> service.create(new ModelObjectCreateRequest.Part(
                        "Blocked Part", Optional.of(new ModelObjectReference(ModelObjectKind.PART, "Missing")))));

        assertEquals(ModelObjectOperationException.Code.UNAVAILABLE, failure.code());
        assertFalse(activeRead.get(), "capability rejection must precede active-model and parent reads");
    }

    @Test
    void reportsCommittedCreationWhenDescriptorReadbackFails() {
        final MutableModel model = new MutableModel();
        model.failCreatedDescriptorReads = true;
        final RuntimeModelObjectService service = service(model, () -> true);

        final ModelObjectOperationException failure = assertThrows(
                ModelObjectOperationException.class,
                () -> service.create(new ModelObjectCreateRequest.Part("Committed Part", Optional.empty())));

        assertEquals(ModelObjectOperationException.Code.COMMITTED, failure.code());
        assertEquals(
                Optional.of(new ModelObjectReference(ModelObjectKind.PART, "Part1")), failure.committedReference());
        assertTrue(model.contains(new ModelObjectReference(ModelObjectKind.PART, "Part1")));
    }

    @Test
    void rejectsCallsAfterTheOwningPluginBecomesStale() {
        final MutableModel model = new MutableModel();
        final AtomicBoolean active = new AtomicBoolean(true);
        final RuntimeModelObjectService service = service(model, active::get);

        active.set(false);
        final ModelObjectOperationException failure = assertThrows(ModelObjectOperationException.class, service::list);
        assertEquals(ModelObjectOperationException.Code.STALE, failure.code());
    }

    @Test
    void previewDeleteAndQueryRelationsBindStateTokenAndStayReadOnly() {
        final MutableModel model = new MutableModel();
        final MutablePart root = model.addPart("PartRoot", "Root", null);
        final MutableDrawable face = model.addDrawable("ArtMeshFace", "Face", root);
        final ModelObjectStateToken expectedToken = new ModelObjectStateToken("doc-9", "model-9", 3L, 14L);
        final RuntimeModelObjectService service = new RuntimeModelObjectService(
                () -> model,
                PermissionChecker.allowAll(),
                () -> true,
                new ModelObjectLifecycleEvents(),
                () -> Optional.of(expectedToken));

        final ModelObjectDeletePreview blockedRoot = service.previewDelete(ModelObjectDeletePreviewRequest.of(
                new ModelObjectReference(ModelObjectKind.PART, root.id().value()),
                ModelObjectDeletePolicy.REJECT_REFERENCED));
        assertEquals(ModelObjectDeleteStatus.BLOCKED, blockedRoot.status());
        assertEquals(Optional.of(expectedToken), blockedRoot.stateToken());
        assertTrue(model.contains(
                new ModelObjectReference(ModelObjectKind.PART, root.id().value())));

        final ModelObjectDeletePreview cascadeRoot = service.previewDelete(ModelObjectDeletePreviewRequest.of(
                new ModelObjectReference(ModelObjectKind.PART, root.id().value()), ModelObjectDeletePolicy.CASCADE));
        assertEquals(ModelObjectDeleteStatus.NEEDS_CONFIRMATION, cascadeRoot.status());
        assertEquals(2, cascadeRoot.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED));
        assertTrue(model.contains(
                new ModelObjectReference(ModelObjectKind.ART_MESH, face.id().value())));

        final ModelObjectDeletePreview readyFace = service.previewDelete(ModelObjectDeletePreviewRequest.of(
                new ModelObjectReference(ModelObjectKind.ART_MESH, face.id().value()),
                ModelObjectDeletePolicy.REJECT_REFERENCED));
        assertEquals(ModelObjectDeleteStatus.READY, readyFace.status());

        final ModelReferencePage relations = service.queryRelations(new ModelReferenceQuery(
                ModelReferenceNodeKind.PART,
                root.id().value(),
                ModelReferenceDirection.INCOMING,
                java.util.Set.of(ModelReferenceRole.HIERARCHY_PARENT),
                Optional.empty(),
                50));
        assertEquals(1, relations.totalCount());
        assertEquals(face.id().value(), relations.edges().get(0).source().id());
    }

    @Test
    void previewDeleteAndQueryRelationsEnforcePermissionsStaleScopeAndNotFound() {
        final MutableModel model = new MutableModel();
        model.addPart("PartRoot", "Root", null);
        final AtomicBoolean active = new AtomicBoolean(true);
        final RuntimeModelObjectService service = service(model, active::get);

        final ModelObjectOperationException missingPreview = assertThrows(
                ModelObjectOperationException.class,
                () -> service.previewDelete(ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "MissingMesh"),
                        ModelObjectDeletePolicy.REJECT_REFERENCED)));
        assertEquals(ModelObjectOperationException.Code.NOT_FOUND, missingPreview.code());

        final ModelObjectOperationException missingRelations = assertThrows(
                ModelObjectOperationException.class,
                () -> service.queryRelations(ModelReferenceQuery.of(
                        ModelReferenceNodeKind.PART, "MissingPart", ModelReferenceDirection.BOTH)));
        assertEquals(ModelObjectOperationException.Code.NOT_FOUND, missingRelations.code());

        final RuntimeModelObjectService denied = new RuntimeModelObjectService(
                () -> model,
                (permissionId, action) -> {
                    throw new SecurityException("denied: " + permissionId);
                },
                () -> true);
        assertThrows(
                SecurityException.class,
                () -> denied.previewDelete(ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.PART, "PartRoot"),
                        ModelObjectDeletePolicy.REJECT_REFERENCED)));

        active.set(false);
        final ModelObjectOperationException staleRelations = assertThrows(
                ModelObjectOperationException.class,
                () -> service.queryRelations(
                        ModelReferenceQuery.of(ModelReferenceNodeKind.PART, "PartRoot", ModelReferenceDirection.BOTH)));
        assertEquals(ModelObjectOperationException.Code.STALE, staleRelations.code());
    }

    @Test
    void managesGlueLifecycleAndRejectsGlueReparenting() {
        final MutableModel model = new MutableModel();
        final MutablePart root = model.addPart("PartRoot", "Root", null);
        final MutableDrawable meshA = model.addDrawable("MeshA", "Mesh A", root);
        final MutableDrawable meshB = model.addDrawable("MeshB", "Mesh B", root);
        final RuntimeModelObjectService service = service(model, () -> true);

        final var created = service.create(new ModelObjectCreateRequest.Glue("Seam Glue", meshA.id(), meshB.id()));
        final ModelObjectReference ref = created.reference();
        assertEquals(ModelObjectKind.GLUE, ref.kind());
        assertEquals("Seam Glue", created.name());
        assertTrue(service.list().stream().anyMatch(d -> d.reference().equals(ref)));

        final var renamed = service.rename(ref, "Renamed Seam Glue");
        assertEquals("Renamed Seam Glue", renamed.name());

        final ModelObjectOperationException reparentFailure = assertThrows(
                ModelObjectOperationException.class,
                () -> service.reparent(
                        ref,
                        new ModelObjectReference(ModelObjectKind.PART, root.id().value()),
                        0));
        assertTrue(reparentFailure.getMessage().contains("Glue"));

        service.delete(ref, ModelObjectDeletePolicy.REJECT_REFERENCED);
        assertFalse(model.contains(ref));
    }

    @Test
    void managesArtPathLifecycleAndRejectsArtPathAsParent() {
        final MutableModel model = new MutableModel();
        final MutablePart root = model.addPart("PartRoot", "Root", null);
        final MutablePart child = model.addPart("PartChild", "Child", root);
        final MutableWarp warp = model.addWarp("Warp1", "Warp", root, grid(1, 1));
        final RuntimeModelObjectService service = service(model, () -> true);

        final var existing = model.addArtPath("ArtPath1", "Hair Line", root);
        final ModelObjectReference ref =
                new ModelObjectReference(ModelObjectKind.ART_PATH, existing.id().value());
        assertTrue(service.list().stream().anyMatch(d -> d.reference().equals(ref)));

        final var renamed = service.rename(ref, "Renamed Hair Line");
        assertEquals("Renamed Hair Line", renamed.name());

        final var reparentedPart = service.reparent(
                ref, new ModelObjectReference(ModelObjectKind.PART, child.id().value()), 0);
        assertEquals(
                Optional.of(new ModelObjectReference(
                        ModelObjectKind.PART, child.id().value())),
                reparentedPart.parent());

        final var reparentedDeformer = service.reparent(
                ref,
                new ModelObjectReference(
                        ModelObjectKind.WARP_DEFORMER, warp.id().value()),
                0);
        assertEquals(
                Optional.of(new ModelObjectReference(
                        ModelObjectKind.WARP_DEFORMER, warp.id().value())),
                reparentedDeformer.parent());

        final ModelObjectOperationException invalidParent = assertThrows(
                ModelObjectOperationException.class,
                () -> service.reparent(
                        new ModelObjectReference(
                                ModelObjectKind.PART, child.id().value()),
                        ref,
                        0));
        assertTrue(invalidParent.getMessage().contains("ArtPath"));

        service.delete(ref, ModelObjectDeletePolicy.REJECT_REFERENCED);
        assertFalse(model.contains(ref));
    }

    @Test
    void isAvailableFollowsTheModelAccessDelegate() {
        final RuntimeModelObjectService available = service(new MutableModel(), () -> true);
        assertTrue(available.isAvailable(), "a service over live model access reports available");

        final RuntimeModelObjectService unavailable = new RuntimeModelObjectService(
                dev.turboism.sdk.cubism.model.CubismModelAccess.unavailable(),
                PermissionChecker.allowAll(),
                () -> true);
        assertFalse(unavailable.isAvailable(), "a service over the unavailable sentinel reports unavailable");
    }

    @Test
    void emitsModelObjectLifecycleEventsAndHonorsBeforeVetoShortCircuit() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.model-object.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoNext = new AtomicBoolean(false);
            final CountDownLatch afterLatch = new CountDownLatch(5);
            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, event -> {
                recorded.add(event);
                if (vetoNext.get()) {
                    event.cancel("vetoed-by-test");
                }
            });
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, event -> {
                recorded.add(event);
                afterLatch.countDown();
            });

            final MutableModel model = new MutableModel();
            final MutablePart root = model.addPart("PartRoot", "Root", null);
            final MutablePart otherRoot = model.addPart("PartOther", "Other", null);
            final MutableWarp warp = model.addWarp("Warp1", "Warp 1", root, grid(1, 1));
            final ModelObjectLifecycleEvents lifecycleEvents = new ModelObjectLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RuntimeModelObjectService service = new RuntimeModelObjectService(
                    () -> model, PermissionChecker.allowAll(), () -> true, lifecycleEvents);

            // 1. Vetoed create must short-circuit with no Before/On/After and no model mutation.
            vetoNext.set(true);
            final int sizeBeforeVeto = model.parts.all().size();
            final ModelObjectOperationException vetoed = assertThrows(
                    ModelObjectOperationException.class,
                    () -> service.create(new ModelObjectCreateRequest.Part(
                            "Blocked",
                            Optional.of(new ModelObjectReference(
                                    ModelObjectKind.PART, root.id().value())))));
            assertEquals(ModelObjectOperationException.Code.CONFLICT, vetoed.code());
            assertTrue(vetoed.getMessage().contains("vetoed-by-test"));
            assertEquals(sizeBeforeVeto, model.parts.all().size());
            assertEquals(1, recorded.size());
            assertTrue(recorded.get(0) instanceof ModelObjectLifecycleEvent.BeforeVeto);
            recorded.clear();

            // 2. Admitted create, rename, reparent, delete, and deleteAndReflectToChildren emit full lifecycles.
            vetoNext.set(false);
            final var created = service.create(new ModelObjectCreateRequest.Part(
                    "Created",
                    Optional.of(new ModelObjectReference(
                            ModelObjectKind.PART, root.id().value()))));
            service.rename(created.reference(), "Renamed");
            service.reparent(
                    created.reference(),
                    new ModelObjectReference(
                            ModelObjectKind.PART, otherRoot.id().value()),
                    -1);
            service.delete(created.reference(), ModelObjectDeletePolicy.REJECT_REFERENCED);
            service.delete(
                    new ModelObjectReference(
                            ModelObjectKind.WARP_DEFORMER, warp.id().value()),
                    ModelObjectDeletePolicy.REFLECT_TO_CHILDREN);

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "Expected 5 After lifecycle events");
            final List<ModelObjectLifecycleEvent.Operation> afterOps = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .peek(after -> assertTrue(after.succeeded()))
                    .map(ModelObjectLifecycleEvent::operation)
                    .toList();
            assertEquals(
                    List.of(
                            ModelObjectLifecycleEvent.Operation.CREATE,
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            ModelObjectLifecycleEvent.Operation.REPARENT,
                            ModelObjectLifecycleEvent.Operation.DELETE,
                            ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN),
                    afterOps);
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
            // RENAME must keep parent Optional.empty() across Before, On, and After.
            recorded.stream()
                    .filter(event -> event.operation() == ModelObjectLifecycleEvent.Operation.RENAME)
                    .forEach(event -> assertEquals(
                            Optional.empty(),
                            event.parent(),
                            "RENAME lifecycle events must keep parent empty: " + event));

            // 2b. Vetoed rename, reparent, and delete short-circuit with zero mutation and zero Before/On/After.
            recorded.clear();
            vetoNext.set(true);
            final MutablePart protectedPart = model.addPart("PartProtected", "Protected", root);
            final ModelObjectReference protectedRef = new ModelObjectReference(
                    ModelObjectKind.PART, protectedPart.id().value());
            final ModelObjectOperationException renameVeto = assertThrows(
                    ModelObjectOperationException.class, () -> service.rename(protectedRef, "BlockedRename"));
            assertEquals(ModelObjectOperationException.Code.CONFLICT, renameVeto.code());
            assertEquals("Protected", protectedPart.name());
            final ModelObjectOperationException reparentVeto = assertThrows(
                    ModelObjectOperationException.class,
                    () -> service.reparent(
                            protectedRef,
                            new ModelObjectReference(
                                    ModelObjectKind.PART, otherRoot.id().value()),
                            0));
            assertEquals(ModelObjectOperationException.Code.CONFLICT, reparentVeto.code());
            assertEquals(Optional.of(root.id()), protectedPart.parentId());
            final ModelObjectOperationException deleteVeto = assertThrows(
                    ModelObjectOperationException.class,
                    () -> service.delete(protectedRef, ModelObjectDeletePolicy.REJECT_REFERENCED));
            assertEquals(ModelObjectOperationException.Code.CONFLICT, deleteVeto.code());
            assertTrue(model.contains(protectedRef));
            assertEquals(3, recorded.size());
            assertTrue(recorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));
            vetoNext.set(false);

            // 3. Post-Before failure emits Before -> After(succeeded=false) with no On.
            recorded.clear();
            final CountDownLatch failureAfterLatch = new CountDownLatch(1);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, event -> failureAfterLatch.countDown());
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> service.rename(new ModelObjectReference(ModelObjectKind.PART, "PartMissing"), "NoSuch"));
            assertTrue(failureAfterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    0,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                            .count());
            final ModelObjectLifecycleEvent.After failedAfter = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertFalse(failedAfter.succeeded());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void listScansWarpAndRotationDeformersOnceEachAndPreservesAmbiguityValidation() {
        final MutableModel model = new MutableModel();
        final MutablePart root = model.addPart("PartRoot", "Root", null);
        final MutableRotation rotation = model.addRotation(
                "RotationHead", "Head Rotation", root, new RotationDeformerForm(0F, 0F, 0F, 1F, false, false));
        final MutableWarp warp = model.addWarp("WarpFace", "Face Warp", root, grid(1, 1));
        warp.setParent(rotation, 0);
        final MutableDrawable face = model.addDrawable("ArtMeshFace", "Face", root);
        face.setParent(warp, 0);
        final RuntimeModelObjectService service = service(model, () -> true);

        final var listed = service.list();
        assertEquals(1, model.warps.allCalls, "list() must scan warpDeformers().all() exactly once");
        assertEquals(1, model.rotations.allCalls, "list() must scan rotationDeformers().all() exactly once");
        assertEquals(
                List.of(
                        new ModelObjectReference(ModelObjectKind.PART, "PartRoot"),
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshFace"),
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpFace"),
                        new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "RotationHead")),
                listed.stream().map(value -> value.reference()).toList());
        assertEquals(
                Optional.of(new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpFace")),
                listed.get(1).parent());
        assertEquals(
                Optional.of(new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "RotationHead")),
                listed.get(2).parent());

        model.addRotation("WarpFace", "Duplicate Id", root, new RotationDeformerForm(0F, 0F, 0F, 1F, false, false));
        final ModelObjectOperationException ambiguous =
                assertThrows(ModelObjectOperationException.class, service::list);
        assertTrue(ambiguous.getCause() instanceof IllegalStateException);
        assertTrue(ambiguous.getMessage().contains("WarpFace"));
    }

    private static RuntimeModelObjectService service(
            final MutableModel model, final java.util.function.BooleanSupplier active) {
        return new RuntimeModelObjectService(() -> model, PermissionChecker.allowAll(), active);
    }

    private static ArtMeshGeometry triangle() {
        return new ArtMeshGeometry(
                List.of(new Point2(0F, 0F), new Point2(1F, 0F), new Point2(0F, 1F)),
                List.of(new Point2(0F, 0F), new Point2(1F, 0F), new Point2(0F, 1F)),
                List.of(0, 1, 2));
    }

    private static WarpGrid grid(final int rows, final int columns) {
        final ArrayList<Point2> points = new ArrayList<>((rows + 1) * (columns + 1));
        for (int row = 0; row <= rows; row++) {
            for (int column = 0; column <= columns; column++) {
                points.add(new Point2(column, row));
            }
        }
        return new WarpGrid(rows, columns, false, points);
    }

    private static final class UnavailableCreateAccess implements CubismModelAccess, RuntimeModelObjectCreateProvider {
        private final AtomicBoolean activeRead;

        private UnavailableCreateAccess(final AtomicBoolean activeRead) {
            this.activeRead = activeRead;
        }

        @Override
        public CubismModel active() {
            activeRead.set(true);
            throw new AssertionError("active model must not be read");
        }

        @Override
        public void requireCreateSupported(final ModelObjectCreateRequest request) {
            throw new ModelObjectProviderUnavailableException("Model-object creation provider is unavailable");
        }

        @Override
        public ModelObjectReference createModelObject(final CubismModel model, final ModelObjectCreateRequest request) {
            throw new AssertionError("create must not be invoked");
        }
    }

    private static final class MutableModel implements CubismModel {
        private final MutableParts parts = new MutableParts();
        private final MutableDrawables drawables = new MutableDrawables();
        private final MutableDeformers deformers = new MutableDeformers();
        private final MutableWarpDeformers warps = new MutableWarpDeformers();
        private final MutableRotationDeformers rotations = new MutableRotationDeformers();
        private final MutableGlues glues = new MutableGlues();
        private final MutableArtPaths artPaths = new MutableArtPaths();
        private int sequence;
        private boolean failCreatedDescriptorReads;

        MutablePart addPart(final String id, final String name, final MutablePart parent) {
            final MutablePart value = new MutablePart(id, name, parent);
            parts.values.add(value);
            return value;
        }

        MutableDrawable addDrawable(final String id, final String name, final MutablePart parent) {
            final MutableDrawable value = new MutableDrawable(id, name, parent, triangle());
            drawables.values.add(value);
            return value;
        }

        MutableWarp addWarp(final String id, final String name, final MutablePart parent, final WarpGrid grid) {
            final MutableWarp value = new MutableWarp(id, name, parent, grid, this);
            deformers.values.add(value);
            warps.values.add(value);
            return value;
        }

        MutableRotation addRotation(
                final String id, final String name, final MutablePart parent, final RotationDeformerForm form) {
            final MutableRotation value = new MutableRotation(id, name, parent, form, this);
            deformers.values.add(value);
            rotations.values.add(value);
            return value;
        }

        boolean contains(final ModelObjectReference reference) {
            return switch (reference.kind()) {
                case PART ->
                    parts.values.stream().anyMatch(value -> value.id().value().equals(reference.id()));
                case ART_MESH ->
                    drawables.values.stream()
                            .anyMatch(value -> value.id().value().equals(reference.id()));
                case WARP_DEFORMER ->
                    warps.values.stream().anyMatch(value -> value.id().value().equals(reference.id()));
                case ROTATION_DEFORMER ->
                    rotations.values.stream()
                            .anyMatch(value -> value.id().value().equals(reference.id()));
                case GLUE ->
                    glues.values.stream().anyMatch(value -> value.id().value().equals(reference.id()));
                case ART_PATH ->
                    artPaths.values.stream()
                            .anyMatch(value -> value.id().value().equals(reference.id()));
                case ALIAS -> false;
            };
        }

        String next(final String prefix) {
            return prefix + (++sequence);
        }

        @Override
        public ModelId id() {
            return new ModelId("Model");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return List.of();
                }

                @Override
                public Parameter find(final dev.turboism.sdk.cubism.id.ParameterId id) {
                    throw new NoSuchElementException(id.value());
                }
            };
        }

        @Override
        public Parts parts() {
            return parts;
        }

        @Override
        public Drawables drawables() {
            return drawables;
        }

        @Override
        public Deformers deformers() {
            return deformers;
        }

        @Override
        public WarpDeformers warpDeformers() {
            return warps;
        }

        @Override
        public RotationDeformers rotationDeformers() {
            return rotations;
        }

        MutableGlue addGlue(final String id, final String name, final ArtMeshId a, final ArtMeshId b) {
            final MutableGlue glue = new MutableGlue(id, name, a, b);
            glues.values.add(glue);
            return glue;
        }

        @Override
        public Glues glues() {
            return glues;
        }

        MutableArtPath addArtPath(final String id, final String name, final MutablePart parent) {
            final MutableArtPath artPath = new MutableArtPath(id, name, parent);
            artPaths.values.add(artPath);
            return artPath;
        }

        @Override
        public dev.turboism.sdk.cubism.model.ArtPaths artPaths() {
            return artPaths;
        }

        private final class MutableArtPaths implements dev.turboism.sdk.cubism.model.ArtPaths {
            final List<MutableArtPath> values = new ArrayList<>();

            @Override
            public List<dev.turboism.sdk.cubism.model.ArtPath> all() {
                return List.copyOf(values);
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtPath find(final dev.turboism.sdk.cubism.id.ArtPathId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.ArtPath artPath) {
                values.remove(artPath);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.id.ArtPathId id) {
                values.removeIf(value -> value.id().equals(id));
            }
        }

        private static final class MutableArtPath implements dev.turboism.sdk.cubism.model.ArtPath {
            private final dev.turboism.sdk.cubism.id.ArtPathId id;
            private String name;
            private PartId parentPartId;
            private DeformerId parentDeformerId;

            private MutableArtPath(final String id, final String name, final MutablePart parent) {
                this.id = new dev.turboism.sdk.cubism.id.ArtPathId(id);
                this.name = name;
                this.parentPartId = parent == null ? null : parent.id();
            }

            @Override
            public dev.turboism.sdk.cubism.id.ArtPathId id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public Optional<PartId> parentPartId() {
                return Optional.ofNullable(parentPartId);
            }

            @Override
            public Optional<DeformerId> parentDeformerId() {
                return Optional.ofNullable(parentDeformerId);
            }

            @Override
            public void setName(final String name) {
                this.name = name;
            }

            @Override
            public void setParent(final Part parent, final int index) {
                this.parentPartId = parent.id();
            }

            @Override
            public void setParent(final Deformer parent, final int index) {
                this.parentDeformerId = parent.id();
            }
        }

        private final class MutableGlues implements Glues {
            final List<MutableGlue> values = new ArrayList<>();

            @Override
            public List<dev.turboism.sdk.cubism.model.Glue> all() {
                return List.copyOf(values);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue find(final dev.turboism.sdk.cubism.model.GlueId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Glue create(
                    final String name, final ArtMeshId drawableA, final ArtMeshId drawableB) {
                return addGlue("Glue" + (++sequence), name, drawableA, drawableB);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Glue glue) {
                values.remove(glue);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.GlueId id) {
                values.removeIf(value -> value.id().equals(id));
            }
        }

        private static final class MutableGlue implements dev.turboism.sdk.cubism.model.Glue {
            private final dev.turboism.sdk.cubism.model.GlueId id;
            private String name;
            private final ArtMeshId drawableA;
            private final ArtMeshId drawableB;

            private MutableGlue(
                    final String id, final String name, final ArtMeshId drawableA, final ArtMeshId drawableB) {
                this.id = new dev.turboism.sdk.cubism.model.GlueId(id);
                this.name = name;
                this.drawableA = drawableA;
                this.drawableB = drawableB;
            }

            @Override
            public dev.turboism.sdk.cubism.model.GlueId id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public void setName(final String name) {
                this.name = name;
            }

            @Override
            public int drawableA() {
                return 0;
            }

            @Override
            public int drawableB() {
                return 1;
            }

            @Override
            public IntSequence parameters() {
                return new IntSequence() {
                    @Override
                    public int size() {
                        return 0;
                    }

                    @Override
                    public int get(final int index) {
                        throw new IndexOutOfBoundsException(index);
                    }
                };
            }

            @Override
            public ArtMeshId drawableAId() {
                return drawableA;
            }

            @Override
            public ArtMeshId drawableBId() {
                return drawableB;
            }
        }

        @Override
        public void update() {}

        private final class MutableParts implements Parts {
            final List<MutablePart> values = new ArrayList<>();

            @Override
            public List<Part> all() {
                return List.copyOf(values);
            }

            @Override
            public Part find(final PartId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }

            @Override
            public Part create(final String name, final Part parent, final int index) {
                final MutablePart created = addPart(next("Part"), name, (MutablePart) parent);
                created.failDescriptorReads = failCreatedDescriptorReads;
                return created;
            }

            @Override
            public void remove(final Part part) {
                values.remove(part);
            }
        }

        private final class MutableDrawables implements Drawables {
            final List<MutableDrawable> values = new ArrayList<>();

            @Override
            public List<Drawable> all() {
                return List.copyOf(values);
            }

            @Override
            public Drawable find(final ArtMeshId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }

            @Override
            public Drawable create(
                    final String name, final Part parent, final int index, final ArtMeshGeometry geometry) {
                final MutableDrawable value =
                        new MutableDrawable(next("ArtMesh"), name, (MutablePart) parent, geometry);
                values.add(value);
                return value;
            }

            @Override
            public void remove(final Drawable drawable) {
                values.remove(drawable);
            }
        }

        private final class MutableDeformers implements Deformers {
            final List<Deformer> values = new ArrayList<>();

            @Override
            public List<Deformer> all() {
                return List.copyOf(values);
            }

            @Override
            public Deformer find(final DeformerId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }

            @Override
            public WarpDeformer createWarp(
                    final String name, final Part parent, final int index, final int rows, final int columns) {
                return addWarp(next("Warp"), name, (MutablePart) parent, grid(rows, columns));
            }

            @Override
            public RotationDeformer createRotation(final String name, final Part parent, final int index) {
                return addRotation(
                        next("Rotation"),
                        name,
                        (MutablePart) parent,
                        new RotationDeformerForm(0F, 0F, 0F, 1F, false, false));
            }

            @Override
            public void remove(final Deformer deformer) {
                values.remove(deformer);
                warps.values.remove(deformer);
                rotations.values.remove(deformer);
            }
        }

        private final class MutableWarpDeformers implements WarpDeformers {
            final List<MutableWarp> values = new ArrayList<>();
            int allCalls;

            @Override
            public List<WarpDeformer> all() {
                allCalls++;
                return List.copyOf(values);
            }

            @Override
            public WarpDeformer find(final DeformerId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }
        }

        private final class MutableRotationDeformers implements RotationDeformers {
            final List<MutableRotation> values = new ArrayList<>();
            int allCalls;

            @Override
            public List<RotationDeformer> all() {
                allCalls++;
                return List.copyOf(values);
            }

            @Override
            public RotationDeformer find(final DeformerId id) {
                return values.stream()
                        .filter(value -> value.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new NoSuchElementException(id.value()));
            }
        }
    }

    private static final class MutablePart implements Part {
        private final PartId id;
        private String name;
        private MutablePart parent;
        private boolean failDescriptorReads;

        MutablePart(final String id, final String name, final MutablePart parent) {
            this.id = new PartId(id);
            this.name = name;
            this.parent = parent;
        }

        @Override
        public PartId id() {
            return id;
        }

        @Override
        public String name() {
            if (failDescriptorReads) throw new IllegalStateException("descriptor readback failed");
            return name;
        }

        @Override
        public void setName(final String value) {
            name = value;
        }

        @Override
        public void setParent(final Part value, final int index) {
            parent = (MutablePart) value;
        }

        @Override
        public Optional<PartId> parentId() {
            return Optional.ofNullable(parent).map(MutablePart::id);
        }

        @Override
        public List<PartId> childIds() {
            return List.of();
        }

        @Override
        public float getOpacity() {
            return 1F;
        }

        @Override
        public int parentIndex() {
            return parent == null ? -1 : 0;
        }

        @Override
        public void setOpacity(final float opacity) {}
    }

    private static final class MutableDrawable implements Drawable {
        private final ArtMeshId id;
        private String name;
        private MutablePart parentPart;
        private Deformer parentDeformer;
        private ArtMeshGeometry geometry;

        MutableDrawable(final String id, final String name, final MutablePart parent, final ArtMeshGeometry geometry) {
            this.id = new ArtMeshId(id);
            this.name = name;
            this.parentPart = parent;
            this.geometry = geometry;
        }

        @Override
        public ArtMeshId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String value) {
            name = value;
        }

        @Override
        public void setParent(final Part parent, final int index) {
            parentPart = (MutablePart) parent;
            parentDeformer = null;
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            parentDeformer = parent;
        }

        @Override
        public Optional<PartId> parentPartId() {
            return Optional.ofNullable(parentPart).map(MutablePart::id);
        }

        @Override
        public Optional<DeformerId> parentDeformerId() {
            return Optional.ofNullable(parentDeformer).map(Deformer::id);
        }

        @Override
        public List<ArtMeshId> maskIds() {
            return List.of();
        }

        @Override
        public ArtMeshGeometry geometry() {
            return geometry;
        }

        @Override
        public void replaceGeometry(final ArtMeshGeometry value) {
            geometry = value;
        }

        @Override
        public byte constantFlag() {
            return 0;
        }

        @Override
        public byte dynamicFlag() {
            return 0;
        }

        @Override
        public BlendMode blendMode() {
            return BlendMode.NORMAL;
        }

        @Override
        public int textureIndex() {
            return 0;
        }

        @Override
        public int drawOrder() {
            return 0;
        }

        @Override
        public int renderOrder() {
            return 0;
        }

        @Override
        public float getOpacity() {
            return 1F;
        }

        @Override
        public IntSequence masks() {
            return emptyInts();
        }

        @Override
        public FloatSequence vertexPositions() {
            return emptyFloats();
        }

        @Override
        public FloatSequence vertexUvs() {
            return emptyFloats();
        }

        @Override
        public IntSequence indices() {
            return emptyInts();
        }

        @Override
        public Color multiplyColor() {
            return new Color(1F, 1F, 1F, 1F);
        }

        @Override
        public Color screenColor() {
            return new Color(0F, 0F, 0F, 1F);
        }

        @Override
        public int parentPartIndex() {
            return parentPart == null ? -1 : 0;
        }

        @Override
        public int parentDeformerIndex() {
            return parentDeformer == null ? -1 : 0;
        }

        @Override
        public IntSequence parameters() {
            return emptyInts();
        }
    }

    private abstract static class MutableDeformer implements Deformer {
        private final DeformerId id;
        private String name;
        private MutablePart parentPart;
        private Deformer parentDeformer;
        private final MutableModel owner;
        boolean reflectedOnDelete;

        MutableDeformer(final String id, final String name, final MutablePart parent, final MutableModel owner) {
            this.id = new DeformerId(id);
            this.name = name;
            this.parentPart = parent;
            this.owner = owner;
        }

        @Override
        public DeformerDeleteAndReflectResult deleteAndReflectToChildren() {
            reflectedOnDelete = true;
            owner.deformers.remove(this);
            return new DeformerDeleteAndReflectResult(id, List.of(), List.of());
        }

        @Override
        public DeformerId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String value) {
            name = value;
        }

        @Override
        public void setParent(final Part parent, final int index) {
            parentPart = (MutablePart) parent;
            parentDeformer = null;
        }

        @Override
        public void setParent(final Deformer parent, final int index) {
            parentDeformer = parent;
        }

        @Override
        public Optional<PartId> parentPartId() {
            return Optional.ofNullable(parentPart).map(MutablePart::id);
        }

        @Override
        public Optional<DeformerId> parentDeformerId() {
            return Optional.ofNullable(parentDeformer).map(Deformer::id);
        }

        @Override
        public int parentDeformerIndex() {
            return parentDeformer == null ? -1 : 0;
        }

        @Override
        public IntSequence parameters() {
            return emptyInts();
        }
    }

    private static final class MutableWarp extends MutableDeformer implements WarpDeformer {
        private WarpGrid grid;

        MutableWarp(
                final String id,
                final String name,
                final MutablePart parent,
                final WarpGrid grid,
                final MutableModel owner) {
            super(id, name, parent, owner);
            this.grid = grid;
        }

        @Override
        public WarpGrid grid() {
            return grid;
        }

        @Override
        public void replaceGrid(final WarpGrid value) {
            grid = value;
        }
    }

    private static final class MutableRotation extends MutableDeformer implements RotationDeformer {
        private RotationDeformerForm form;

        MutableRotation(
                final String id,
                final String name,
                final MutablePart parent,
                final RotationDeformerForm form,
                final MutableModel owner) {
            super(id, name, parent, owner);
            this.form = form;
        }

        @Override
        public float baseAngle() {
            return 0F;
        }

        @Override
        public void setBaseAngle(final float angle) {}

        @Override
        public RotationDeformerForm form() {
            return form;
        }

        @Override
        public void replaceForm(final RotationDeformerForm value) {
            form = value;
        }
    }

    private static IntSequence emptyInts() {
        return Stubs.emptyInts();
    }

    private static FloatSequence emptyFloats() {
        return Stubs.emptyFloats();
    }
}

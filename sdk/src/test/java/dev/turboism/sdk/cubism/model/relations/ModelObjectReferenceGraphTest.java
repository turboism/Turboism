package dev.turboism.sdk.cubism.model.relations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class ModelObjectReferenceGraphTest {

    @Test
    void buildsBidirectionalGraphAcrossAllNodeKindsRolesAndPagination() {
        final CubismModel model = richModel(false);
        final ModelObjectReferenceGraph graph = ModelObjectReferenceGraph.fromModel(model);

        assertTrue(graph.unavailableExtractors().isEmpty());
        assertTrue(graph.findNode(ModelReferenceNodeKind.PART, "PartRoot").isPresent());
        assertTrue(
                graph.findNode(ModelReferenceNodeKind.ART_MESH, "ArtMeshBase").isPresent());
        assertTrue(
                graph.findNode(ModelReferenceNodeKind.PHYSICS_GROUP, "PhysHair").isPresent());

        // Incoming edges on ArtMeshBase: clipped by ArtMeshEye, clipped by PartOverlay, glued by GlueJaw,
        // targeted by AliasBase.
        final ModelReferencePage incomingBase = graph.queryRelations(new ModelReferenceQuery(
                ModelReferenceNodeKind.ART_MESH,
                "ArtMeshBase",
                ModelReferenceDirection.INCOMING,
                Set.of(),
                Optional.empty(),
                50));
        assertEquals(4, incomingBase.totalCount());
        assertEquals(2, incomingBase.countsByRole().get(ModelReferenceRole.CLIP_MASK));
        assertEquals(1, incomingBase.countsByRole().get(ModelReferenceRole.GLUE_TARGET));
        assertEquals(1, incomingBase.countsByRole().get(ModelReferenceRole.ALIAS_TARGET));
        assertTrue(incomingBase.nextCursor().isEmpty());

        // Outgoing edges on ArtMeshBase: parentPart (PartRoot), parentDeformer (WarpFace), parameter (ParamAngleX).
        final ModelReferencePage outgoingBase = graph.queryRelations(new ModelReferenceQuery(
                ModelReferenceNodeKind.ART_MESH,
                "ArtMeshBase",
                ModelReferenceDirection.OUTGOING,
                Set.of(),
                Optional.empty(),
                50));
        assertEquals(3, outgoingBase.totalCount());
        assertEquals(2, outgoingBase.countsByRole().get(ModelReferenceRole.HIERARCHY_PARENT));
        assertEquals(1, outgoingBase.countsByRole().get(ModelReferenceRole.PARAMETER_BINDING));

        // Role filter on BOTH direction for ParamHairSwing: bound by ArtMeshEye + physics output from PhysHair.
        final ModelReferencePage paramPhysics = graph.queryRelations(new ModelReferenceQuery(
                ModelReferenceNodeKind.PARAMETER,
                "ParamHairSwing",
                ModelReferenceDirection.BOTH,
                Set.of(ModelReferenceRole.PHYSICS_OUTPUT),
                Optional.empty(),
                50));
        assertEquals(1, paramPhysics.totalCount());
        assertEquals(
                ModelReferenceNodeKind.PHYSICS_GROUP,
                paramPhysics.edges().get(0).source().kind());
        assertEquals("PhysHair", paramPhysics.edges().get(0).source().id());

        // Pagination with limit=2 across all 7 bidirectional edges on ArtMeshBase.
        final List<ModelReferenceEdge> collected = new ArrayList<>();
        Optional<String> cursor = Optional.empty();
        int pages = 0;
        do {
            final ModelReferencePage page = graph.queryRelations(new ModelReferenceQuery(
                    ModelReferenceNodeKind.ART_MESH, "ArtMeshBase", ModelReferenceDirection.BOTH, Set.of(), cursor, 2));
            assertEquals(7, page.totalCount());
            assertTrue(page.edges().size() <= 2);
            collected.addAll(page.edges());
            cursor = page.nextCursor();
            pages++;
        } while (cursor.isPresent());
        assertEquals(4, pages);
        assertEquals(7, collected.size());
        assertEquals(7, Set.copyOf(collected).size());
    }

    @Test
    void classifiesDeletePreviewsAcrossPoliciesCategoriesAndPagination() {
        final CubismModel model = richModel(false);
        final ModelObjectReferenceGraph graph = ModelObjectReferenceGraph.fromModel(model);
        final ModelObjectStateToken token = new ModelObjectStateToken("doc-1", "model-1", 2L, 7L);

        // 1. Unreferenced leaf ArtMesh -> READY.
        final ModelObjectDeletePreview leafPreview = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshLeaf"),
                        ModelObjectDeletePolicy.REJECT_REFERENCED),
                Optional.of(token));
        assertEquals(ModelObjectDeleteStatus.READY, leafPreview.status());
        assertEquals(Optional.of(token), leafPreview.stateToken());
        assertTrue(leafPreview.blockReasons().isEmpty());
        assertEquals(1, leafPreview.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED));
        assertEquals(0, leafPreview.countsByCategory().get(ModelObjectDeleteImpactCategory.CLIP_MASK));

        // 2. ArtMeshBase under REJECT_REFERENCED -> BLOCKED with clip_mask, glue, parameter_binding, physics impacts.
        final ModelObjectDeletePreview blockedBase = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshBase"),
                        ModelObjectDeletePolicy.REJECT_REFERENCED),
                Optional.of(token));
        assertEquals(ModelObjectDeleteStatus.BLOCKED, blockedBase.status());
        assertFalse(blockedBase.blockReasons().isEmpty());
        assertEquals(1, blockedBase.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED));
        assertEquals(2, blockedBase.countsByCategory().get(ModelObjectDeleteImpactCategory.CLIP_MASK));
        assertEquals(1, blockedBase.countsByCategory().get(ModelObjectDeleteImpactCategory.GLUE));
        assertEquals(1, blockedBase.countsByCategory().get(ModelObjectDeleteImpactCategory.PARAMETER_BINDING));
        assertEquals(1, blockedBase.countsByCategory().get(ModelObjectDeleteImpactCategory.PHYSICS));

        // 3. ArtMeshBase under CASCADE -> NEEDS_CONFIRMATION (still flags non-trivial impacts).
        final ModelObjectDeletePreview cascadeBase = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshBase"),
                        ModelObjectDeletePolicy.CASCADE),
                Optional.of(token));
        assertEquals(ModelObjectDeleteStatus.NEEDS_CONFIRMATION, cascadeBase.status());
        assertTrue(cascadeBase.blockReasons().isEmpty());
        assertEquals(2, cascadeBase.countsByCategory().get(ModelObjectDeleteImpactCategory.CLIP_MASK));

        // 4. PartRoot under REJECT_REFERENCED -> BLOCKED; under CASCADE -> NEEDS_CONFIRMATION with transitive removals;
        //    under REFLECT_TO_CHILDREN -> BLOCKED (non-deformer).
        final ModelObjectDeletePreview partReject = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.PART, "PartRoot"),
                        ModelObjectDeletePolicy.REJECT_REFERENCED),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.BLOCKED, partReject.status());

        final ModelObjectDeletePreview partCascade = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.PART, "PartRoot"), ModelObjectDeletePolicy.CASCADE),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.NEEDS_CONFIRMATION, partCascade.status());
        assertTrue(partCascade.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED) >= 5);

        final ModelObjectDeletePreview partReflect = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.PART, "PartRoot"),
                        ModelObjectDeletePolicy.REFLECT_TO_CHILDREN),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.BLOCKED, partReflect.status());
        assertFalse(partReflect.blockReasons().isEmpty());

        // 5. WarpFace under REFLECT_TO_CHILDREN keeps child ArtMeshBase out of REMOVED count,
        //    requiring confirmation because child geometry will be baked; childless RotHead is READY.
        final ModelObjectDeletePreview warpReflect = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpFace"),
                        ModelObjectDeletePolicy.REFLECT_TO_CHILDREN),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.NEEDS_CONFIRMATION, warpReflect.status());
        assertEquals(1, warpReflect.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED));

        final ModelObjectDeletePreview rotReflect = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "RotHead"),
                        ModelObjectDeletePolicy.REFLECT_TO_CHILDREN),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.READY, rotReflect.status());
        assertEquals(1, rotReflect.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED));

        final ModelObjectDeletePreview warpCascade = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "WarpFace"),
                        ModelObjectDeletePolicy.CASCADE),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.NEEDS_CONFIRMATION, warpCascade.status());
        assertEquals(2, warpCascade.countsByCategory().get(ModelObjectDeleteImpactCategory.REMOVED));

        // 6. Category filter + cursor pagination on previewDelete.
        final ModelObjectDeletePreview filteredClip = graph.previewDelete(
                new ModelObjectDeletePreviewRequest(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshBase"),
                        ModelObjectDeletePolicy.CASCADE,
                        Set.of(ModelObjectDeleteImpactCategory.CLIP_MASK),
                        Optional.empty(),
                        1),
                Optional.empty());
        assertEquals(1, filteredClip.items().size());
        assertEquals(
                ModelObjectDeleteImpactCategory.CLIP_MASK,
                filteredClip.items().get(0).category());
        assertTrue(filteredClip.nextCursor().isPresent());

        final ModelObjectDeletePreview secondPage = graph.previewDelete(
                new ModelObjectDeletePreviewRequest(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshBase"),
                        ModelObjectDeletePolicy.CASCADE,
                        Set.of(ModelObjectDeleteImpactCategory.CLIP_MASK),
                        filteredClip.nextCursor(),
                        1),
                Optional.empty());
        assertEquals(1, secondPage.items().size());
        assertTrue(secondPage.nextCursor().isEmpty());
        assertFalse(filteredClip.items().get(0).equals(secondPage.items().get(0)));
    }

    @Test
    void degradesGracefullyWhenOptionalHostExtractorsAreUnavailable() {
        final CubismModel model = richModel(true);
        final ModelObjectReferenceGraph graph = ModelObjectReferenceGraph.fromModel(model);

        assertTrue(graph.unavailableExtractors().contains("physics_settings"));
        assertTrue(graph.unavailableExtractors().contains("aliases"));

        final ModelObjectDeletePreview preview = graph.previewDelete(
                ModelObjectDeletePreviewRequest.of(
                        new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshLeaf"),
                        ModelObjectDeletePolicy.REJECT_REFERENCED),
                Optional.empty());
        assertEquals(ModelObjectDeleteStatus.READY, preview.status());
        assertTrue(preview.unavailableExtractors().contains("physics_settings"));

        assertThrows(
                NoSuchElementException.class,
                () -> graph.queryRelations(ModelReferenceQuery.of(
                        ModelReferenceNodeKind.ART_MESH, "DoesNotExist", ModelReferenceDirection.BOTH)));
        assertThrows(
                NoSuchElementException.class,
                () -> graph.previewDelete(
                        ModelObjectDeletePreviewRequest.of(
                                new ModelObjectReference(ModelObjectKind.ART_MESH, "DoesNotExist"),
                                ModelObjectDeletePolicy.REJECT_REFERENCED),
                        Optional.empty()));
    }

    private static CubismModel richModel(final boolean failOptionalExtractors) {
        final Part root = proxyPart("PartRoot", "Root", Optional.empty(), List.of());
        final Part overlay = proxyPart("PartOverlay", "Overlay", Optional.of("PartRoot"), List.of("ArtMeshBase"));

        final WarpDeformer warpFace =
                proxyWarp("WarpFace", "Face Warp", Optional.of("PartRoot"), Optional.empty(), List.of());
        final RotationDeformer rotHead =
                proxyRotation("RotHead", "Head Rotation", Optional.of("PartRoot"), Optional.empty(), List.of());

        final Drawable baseMesh = proxyDrawable(
                "ArtMeshBase",
                "Base Mesh",
                Optional.of("PartRoot"),
                Optional.of("WarpFace"),
                List.of(),
                List.of(new ParameterId("ParamAngleX")));
        final Drawable eyeMesh = proxyDrawable(
                "ArtMeshEye",
                "Eye Mesh",
                Optional.of("PartOverlay"),
                Optional.empty(),
                List.of("ArtMeshBase"),
                List.of(new ParameterId("ParamHairSwing")));
        final Drawable leafMesh =
                proxyDrawable("ArtMeshLeaf", "Leaf Mesh", Optional.empty(), Optional.empty(), List.of(), List.of());

        final Glue glueJaw = proxyGlue("GlueJaw", "Jaw Glue", "ArtMeshBase", "ArtMeshEye", List.of());
        final ArtPath hairPath = proxyArtPath("ArtPathHair", "Hair Path", Optional.of("PartRoot"), Optional.empty());
        final Alias aliasBase = proxyAlias(
                "AliasBase",
                "Base Alias",
                Optional.of("PartOverlay"),
                new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshBase"),
                List.of());

        final Parameter paramAngleX = proxyParameter("ParamAngleX", "Angle X");
        final Parameter paramHairSwing = proxyParameter("ParamHairSwing", "Hair Swing");

        final PhysicsSettings physics = proxyPhysics(List.of(proxyPhysicsSource(
                "PhysHair",
                "Hair Physics",
                List.of(new PhysicsSettings.InputBinding(new ParameterId("ParamAngleX"), "X", 100F, false, 1F, 1F, 1F)),
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("ParamHairSwing"), 1, "Angle", 100F, false, 1F, 1F, 1F)))));

        final Parts parts = collectionProxy(Parts.class, List.of(root, overlay));
        final WarpDeformers warps = collectionProxy(WarpDeformers.class, List.of(warpFace));
        final RotationDeformers rotations = collectionProxy(RotationDeformers.class, List.of(rotHead));
        final Drawables drawables = collectionProxy(Drawables.class, List.of(baseMesh, eyeMesh, leafMesh));
        final Glues glues = collectionProxy(Glues.class, List.of(glueJaw));
        final ArtPaths artPaths = collectionProxy(ArtPaths.class, List.of(hairPath));
        final Aliases aliases = collectionProxy(Aliases.class, List.of(aliasBase));
        final Parameters parameters = collectionProxy(Parameters.class, List.of(paramAngleX, paramHairSwing));

        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "openReadScope" -> (CubismModel.ReadScope) () -> {};
                    case "parts" -> parts;
                    case "warpDeformers" -> warps;
                    case "rotationDeformers" -> rotations;
                    case "drawables" -> drawables;
                    case "glues" -> glues;
                    case "artPaths" -> artPaths;
                    case "aliases" -> {
                        if (failOptionalExtractors) {
                            throw new UnsupportedOperationException("aliases unavailable");
                        }
                        yield aliases;
                    }
                    case "parameters" -> parameters;
                    case "physicsSettings" -> {
                        if (failOptionalExtractors) {
                            throw new UnsupportedOperationException("physics unavailable");
                        }
                        yield physics;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static <T> T collectionProxy(final Class<T> iface, final List<?> items) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> switch (method.getName()) {
                    case "all" -> items;
                    case "count" -> items.size();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Part proxyPart(
            final String id, final String name, final Optional<String> parentId, final List<String> maskIds) {
        return (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(),
                new Class<?>[] {Part.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new PartId(id);
                    case "name" -> name;
                    case "parentId" -> parentId.map(PartId::new);
                    case "maskIds" -> maskIds.stream().map(ArtMeshId::new).toList();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static WarpDeformer proxyWarp(
            final String id,
            final String name,
            final Optional<String> parentPartId,
            final Optional<String> parentDeformerId,
            final List<ParameterId> parameterIds) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(),
                new Class<?>[] {WarpDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "parentPartId" -> parentPartId.map(PartId::new);
                    case "parentDeformerId" -> parentDeformerId.map(DeformerId::new);
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static RotationDeformer proxyRotation(
            final String id,
            final String name,
            final Optional<String> parentPartId,
            final Optional<String> parentDeformerId,
            final List<ParameterId> parameterIds) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "parentPartId" -> parentPartId.map(PartId::new);
                    case "parentDeformerId" -> parentDeformerId.map(DeformerId::new);
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Drawable proxyDrawable(
            final String id,
            final String name,
            final Optional<String> parentPartId,
            final Optional<String> parentDeformerId,
            final List<String> maskIds,
            final List<ParameterId> parameterIds) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtMeshId(id);
                    case "name" -> name;
                    case "parentPartId" -> parentPartId.map(PartId::new);
                    case "parentDeformerId" -> parentDeformerId.map(DeformerId::new);
                    case "maskIds" -> maskIds.stream().map(ArtMeshId::new).toList();
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Glue proxyGlue(
            final String id,
            final String name,
            final String drawableAId,
            final String drawableBId,
            final List<ParameterId> parameterIds) {
        return (Glue) Proxy.newProxyInstance(
                Glue.class.getClassLoader(),
                new Class<?>[] {Glue.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new GlueId(id);
                    case "name" -> name;
                    case "drawableAId" -> new ArtMeshId(drawableAId);
                    case "drawableBId" -> new ArtMeshId(drawableBId);
                    case "parameterIds" -> parameterIds;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static ArtPath proxyArtPath(
            final String id,
            final String name,
            final Optional<String> parentPartId,
            final Optional<String> parentDeformerId) {
        return (ArtPath) Proxy.newProxyInstance(
                ArtPath.class.getClassLoader(),
                new Class<?>[] {ArtPath.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtPathId(id);
                    case "name" -> name;
                    case "parentPartId" -> parentPartId.map(PartId::new);
                    case "parentDeformerId" -> parentDeformerId.map(DeformerId::new);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Alias proxyAlias(
            final String id,
            final String name,
            final Optional<String> parentPartId,
            final ModelObjectReference targetRef,
            final List<String> maskIds) {
        return (Alias) Proxy.newProxyInstance(
                Alias.class.getClassLoader(),
                new Class<?>[] {Alias.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new AliasId(id);
                    case "name" -> name;
                    case "parentPartId" -> parentPartId.map(PartId::new);
                    case "referenceObject" -> Optional.of(targetRef);
                    case "maskIds" -> maskIds.stream().map(ArtMeshId::new).toList();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Parameter proxyParameter(final String id, final String name) {
        return (Parameter) Proxy.newProxyInstance(
                Parameter.class.getClassLoader(),
                new Class<?>[] {Parameter.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ParameterId(id);
                    case "name" -> Optional.of(name);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PhysicsSettings proxyPhysics(final List<PhysicsSettingsSource> sources) {
        return (PhysicsSettings) Proxy.newProxyInstance(
                PhysicsSettings.class.getClassLoader(),
                new Class<?>[] {PhysicsSettings.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "sources" -> sources;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PhysicsSettingsSource proxyPhysicsSource(
            final String id,
            final String name,
            final List<PhysicsSettings.InputBinding> inputs,
            final List<PhysicsSettings.OutputBinding> outputs) {
        return (PhysicsSettingsSource) Proxy.newProxyInstance(
                PhysicsSettingsSource.class.getClassLoader(),
                new Class<?>[] {PhysicsSettingsSource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> id;
                    case "name" -> name;
                    case "inputs" -> inputs;
                    case "outputs" -> outputs;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}

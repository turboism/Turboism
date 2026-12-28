package dev.turboism.adapter.cubism.service.query;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.SnapshotWithVersion;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime implementation of the model-tree query service, building a navigable hierarchy from the
 * flat Cubism runtime snapshot.
 *
 * <p>Every entry point is gated on the model-read permission before any snapshot is touched, so an
 * unauthorized plugin learns nothing about the tree. The built hierarchy is cached against the
 * snapshot version and rebuilt only when the host's snapshot moves on; the cache field is
 * {@code volatile}, so a concurrent rebuild is wasteful but not incorrect.
 *
 * <p>Art meshes are included in the tree only when the caller also holds the mesh-read permission
 * — a caller without it sees the same tree with the mesh leaves absent rather than an error. A
 * snapshot the runtime cannot make sense of surfaces as a {@code CubismServiceException} with
 * {@code INVALID_SNAPSHOT} rather than an unchecked failure escaping to the plugin.
 */
public final class ModelHierarchyQueryServiceImpl implements ModelHierarchyQueryService {

    /** Model tree read capability. */
    public static final String MODEL_TREE_READ_CAPABILITY = "cubism.model-tree.read";
    /** Current hierarchy operation. */
    public static final String CURRENT_HIERARCHY_OPERATION = "modelHierarchyQuery.currentHierarchy";
    /** Children of operation. */
    public static final String CHILDREN_OF_OPERATION = "modelHierarchyQuery.childrenOf";
    /** Find node operation. */
    public static final String FIND_NODE_OPERATION = "modelHierarchyQuery.findNode";

    private final CubismFacadeImpl facade;
    private final CubismPermissionGate permissionGate;
    private volatile HierarchyCache cachedHierarchy = new HierarchyCache(Long.MIN_VALUE, Optional.empty());

    /**
     * Creates a new {@code ModelHierarchyQueryServiceImpl} instance.
     *
     * @param facade the facade
     * @param permissionGate the permission gate
     */
    public ModelHierarchyQueryServiceImpl(final CubismFacadeImpl facade, final CubismPermissionGate permissionGate) {
        this.facade = Objects.requireNonNull(facade, "facade");
        this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
    }

    @Override
    public Optional<ModelHierarchy> currentHierarchy() throws CubismServiceException {
        requireModelRead(CURRENT_HIERARCHY_OPERATION);
        return hierarchy();
    }

    @Override
    public List<HierarchyNode> childrenOf(final ModelObjectId id) throws CubismServiceException {
        Objects.requireNonNull(id, "id");
        requireModelRead(CHILDREN_OF_OPERATION);
        return hierarchy().map(modelHierarchy -> modelHierarchy.childrenOf(id)).orElseGet(List::of);
    }

    @Override
    public Optional<HierarchyNode> findNode(final ModelObjectId id) throws CubismServiceException {
        Objects.requireNonNull(id, "id");
        requireModelRead(FIND_NODE_OPERATION);
        return hierarchy().flatMap(modelHierarchy -> modelHierarchy.findNode(id));
    }

    @Override
    public boolean isAvailable() {
        return facade.isModelAccessAvailable();
    }

    private void requireModelRead(final String operationId) {
        permissionGate.require(CubismFacadeImpl.MODEL_READ_PERMISSION, operationId, MODEL_TREE_READ_CAPABILITY);
    }

    private Optional<ModelHierarchy> hierarchy() throws CubismServiceException {
        final SnapshotWithVersion versioned = runtimeWithServiceError();
        final HierarchyCache currentCache = cachedHierarchy;
        if (currentCache.version() == versioned.version()) {
            return currentCache.hierarchy();
        }
        final HierarchyCache nextCache = new HierarchyCache(versioned.version(), buildHierarchy(versioned.snapshot()));
        cachedHierarchy = nextCache;
        return nextCache.hierarchy();
    }

    private SnapshotWithVersion runtimeWithServiceError() throws CubismServiceException {
        try {
            return facade.runtimeWithVersion();
        } catch (IllegalArgumentException | IllegalStateException error) {
            throw new CubismServiceException(
                    ServiceError.INVALID_SNAPSHOT, "Cubism runtime snapshot is invalid.", error);
        }
    }

    private Optional<ModelHierarchy> buildHierarchy(final CubismRuntimeSnapshot snapshot)
            throws CubismServiceException {
        if (snapshot.model().isEmpty()) {
            return Optional.empty();
        }
        final ModelSnapshot model = snapshot.model().orElseThrow();
        final boolean canReadMesh = canReadMesh();
        final ModelObjectId rootId = new ModelObjectId(model.modelId());
        final HierarchyIndex hierarchyIndex = indexHierarchy(model, rootId.value(), canReadMesh);
        final Map<String, List<ModelObjectId>> childrenByParentId = hierarchyIndex.childrenByParentId();
        final Map<String, String> parentByChildId = hierarchyIndex.parentByChildId();
        final List<HierarchyNode> nodes = new ArrayList<>();
        nodes.add(new HierarchyNode(
                rootId,
                model.name(),
                HierarchyNode.Kind.MODEL,
                Optional.empty(),
                childIds(childrenByParentId, rootId.value())));
        for (ParameterSnapshot parameter : model.parameters()) {
            final ModelObjectId id = new ModelObjectId(parameter.id());
            nodes.add(new HierarchyNode(
                    id, parameter.name(), HierarchyNode.Kind.PARAMETER, Optional.of(rootId), List.of()));
        }
        for (DeformerSnapshot deformer : model.deformers()) {
            final ModelObjectId id = new ModelObjectId(deformer.id());
            final Optional<ModelObjectId> parentId =
                    Optional.of(new ModelObjectId(deformer.parentId().orElse(rootId.value())));
            nodes.add(new HierarchyNode(
                    id,
                    deformer.name(),
                    HierarchyNode.Kind.DEFORMER,
                    parentId,
                    childIds(childrenByParentId, deformer.id())));
        }
        if (canReadMesh) {
            for (ArtMeshSnapshot artMesh : model.artMeshes()) {
                final ModelObjectId id = new ModelObjectId(artMesh.id());
                final Optional<ModelObjectId> parentId =
                        Optional.of(new ModelObjectId(parentByChildId.getOrDefault(artMesh.id(), rootId.value())));
                nodes.add(new HierarchyNode(id, artMesh.name(), HierarchyNode.Kind.ART_MESH, parentId, List.of()));
            }
        }
        assertUniqueIds(nodes);
        return Optional.of(new ModelHierarchy(nodes.get(0), nodes));
    }

    private boolean canReadMesh() {
        return permissionGate.hasPermission(CubismFacadeImpl.MESH_READ_PERMISSION);
    }

    private HierarchyIndex indexHierarchy(final ModelSnapshot model, final String rootId, final boolean canReadMesh) {
        final Map<String, List<ModelObjectId>> childrenByParentId = new LinkedHashMap<>();
        final Map<String, String> parentByChildId = new HashMap<>();
        for (ParameterSnapshot parameter : model.parameters()) {
            childrenByParentId
                    .computeIfAbsent(rootId, ignored -> new ArrayList<>())
                    .add(new ModelObjectId(parameter.id()));
            parentByChildId.putIfAbsent(parameter.id(), rootId);
        }
        for (DeformerSnapshot deformer : model.deformers()) {
            final String parentId = deformer.parentId().orElse(rootId);
            childrenByParentId
                    .computeIfAbsent(parentId, ignored -> new ArrayList<>())
                    .add(new ModelObjectId(deformer.id()));
            parentByChildId.putIfAbsent(deformer.id(), parentId);
            for (String childId : deformer.childIds()) {
                childrenByParentId
                        .computeIfAbsent(deformer.id(), ignored -> new ArrayList<>())
                        .add(new ModelObjectId(childId));
                parentByChildId.putIfAbsent(childId, deformer.id());
            }
        }
        if (canReadMesh) {
            for (ArtMeshSnapshot artMesh : model.artMeshes()) {
                if (!parentByChildId.containsKey(artMesh.id())) {
                    childrenByParentId
                            .computeIfAbsent(rootId, ignored -> new ArrayList<>())
                            .add(new ModelObjectId(artMesh.id()));
                    parentByChildId.putIfAbsent(artMesh.id(), rootId);
                }
            }
        }
        return new HierarchyIndex(childrenByParentId, parentByChildId);
    }

    private List<ModelObjectId> childIds(
            final Map<String, List<ModelObjectId>> childrenByParentId, final String parentId) {
        return List.copyOf(childrenByParentId.getOrDefault(parentId, List.of()));
    }

    private void assertUniqueIds(final List<HierarchyNode> nodes) throws CubismServiceException {
        final Map<ModelObjectId, HierarchyNode> nodesById = new LinkedHashMap<>();
        for (HierarchyNode node : nodes) {
            if (nodesById.put(node.id(), node) != null) {
                throw new CubismServiceException(
                        ServiceError.INVALID_SNAPSHOT,
                        "Duplicate hierarchy node id " + node.id().value());
            }
        }
    }

    private record HierarchyIndex(
            Map<String, List<ModelObjectId>> childrenByParentId, Map<String, String> parentByChildId) {
        private HierarchyIndex {
            childrenByParentId = Objects.requireNonNull(childrenByParentId, "childrenByParentId");
            parentByChildId = Objects.requireNonNull(parentByChildId, "parentByChildId");
        }
    }

    private record HierarchyCache(long version, Optional<ModelHierarchy> hierarchy) {
        private HierarchyCache {
            hierarchy = Objects.requireNonNull(hierarchy, "hierarchy");
        }
    }
}

package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Immutable, on-demand bidirectional reference graph and deletion impact analyzer for a
 * {@link CubismModel}.
 *
 * <p>Instances are built synchronously inside a single {@link CubismModel#openReadScope()} pass
 * without background polling or model mutations.
 */
@CubismEditor(from = "5.0.00")
public final class ModelObjectReferenceGraph {

    private static final Comparator<ModelReferenceEdge> EDGE_ORDER = Comparator.comparing(
                    (ModelReferenceEdge e) -> e.role().ordinal())
            .thenComparing(e -> e.source().kind().ordinal())
            .thenComparing(e -> e.source().id())
            .thenComparing(e -> e.target().kind().ordinal())
            .thenComparing(e -> e.target().id())
            .thenComparing(ModelReferenceEdge::detail);

    private static final Comparator<ModelObjectDeleteImpactItem> IMPACT_ORDER = Comparator.comparing(
                    (ModelObjectDeleteImpactItem item) -> item.category().ordinal())
            .thenComparing(item -> item.node().kind().ordinal())
            .thenComparing(item -> item.node().id())
            .thenComparing(item -> item.role().ordinal())
            .thenComparing(ModelObjectDeleteImpactItem::reason);

    private final Map<NodeKey, ModelReferenceNode> nodes;
    private final Map<NodeKey, List<ModelReferenceEdge>> outgoing;
    private final Map<NodeKey, List<ModelReferenceEdge>> incoming;
    private final List<String> unavailableExtractors;

    private ModelObjectReferenceGraph(
            final Map<NodeKey, ModelReferenceNode> nodes,
            final Map<NodeKey, List<ModelReferenceEdge>> outgoing,
            final Map<NodeKey, List<ModelReferenceEdge>> incoming,
            final List<String> unavailableExtractors) {
        this.nodes = nodes;
        this.outgoing = outgoing;
        this.incoming = incoming;
        this.unavailableExtractors = unavailableExtractors;
    }

    /**
     * Builds an immutable bidirectional reference graph snapshot from {@code model} in a single
     * read-only pass.
     *
     * @param model the active Cubism model to inspect
     * @return an immutable reference graph snapshot
     */
    public static ModelObjectReferenceGraph fromModel(final CubismModel model) {
        Objects.requireNonNull(model, "model");
        final Builder builder = new Builder();
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            builder.extractAll(model);
        }
        return builder.build();
    }

    /**
     * Returns the sorted list of optional host extractors that were unavailable while building
     * this graph (for example on older Cubism Editor versions or Core-only models).
     *
     * @return immutable list of unavailable extractor names
     */
    public List<String> unavailableExtractors() {
        return unavailableExtractors;
    }

    /**
     * Looks up a node in this graph by kind and identifier.
     *
     * @param kind the node kind
     * @param id the node identifier
     * @return the matching node, or empty if absent
     */
    public Optional<ModelReferenceNode> findNode(final ModelReferenceNodeKind kind, final String id) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(nodes.get(new NodeKey(kind, id.strip())));
    }

    /**
     * Queries incoming, outgoing, or bidirectional edges incident to a subject node with optional
     * role filtering and bounded cursor pagination.
     *
     * @param query the read-only relation query
     * @return a paginated result containing matching edges and role summary counts
     * @throws NoSuchElementException when the queried subject node is not present in the model
     */
    public ModelReferencePage queryRelations(final ModelReferenceQuery query) {
        Objects.requireNonNull(query, "query");
        final NodeKey subjectKey = new NodeKey(query.kind(), query.id());
        final ModelReferenceNode subject = nodes.get(subjectKey);
        if (subject == null) {
            throw new NoSuchElementException("Model reference node not found: " + query.kind() + "/" + query.id());
        }
        final List<ModelReferenceEdge> combined = collectIncidentEdges(subjectKey, query.direction());
        final EnumMap<ModelReferenceRole, Integer> countsByRole = new EnumMap<>(ModelReferenceRole.class);
        final List<ModelReferenceEdge> filtered = new ArrayList<>();
        for (ModelReferenceEdge edge : combined) {
            if (!query.roles().isEmpty() && !query.roles().contains(edge.role())) {
                continue;
            }
            countsByRole.merge(edge.role(), 1, Integer::sum);
            filtered.add(edge);
        }
        final int offset = ModelReferenceQuery.parseCursorOffset(query.cursor());
        final int total = filtered.size();
        final int start = Math.min(offset, total);
        final int end = Math.min(start + query.limit(), total);
        final List<ModelReferenceEdge> pageEdges = filtered.subList(start, end);
        final Optional<String> nextCursor =
                end < total ? Optional.of(ModelReferenceQuery.encodeCursorOffset(end)) : Optional.empty();
        return new ModelReferencePage(
                subject,
                query.direction(),
                query.roles(),
                total,
                countsByRole,
                pageEdges,
                nextCursor,
                unavailableExtractors);
    }

    /**
     * Computes a structured, read-only deletion impact preview for {@code request}.
     *
     * @param request the deletion preview request
     * @param stateToken optional compare-and-swap state token captured with this preview
     * @return the structured, paginated deletion impact preview
     * @throws NoSuchElementException when the target object is not present in the model
     */
    public ModelObjectDeletePreview previewDelete(
            final ModelObjectDeletePreviewRequest request, final Optional<ModelObjectStateToken> stateToken) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(stateToken, "stateToken");
        final ModelObjectReference targetRef = request.target();
        final NodeKey targetKey =
                new NodeKey(ModelReferenceNodeKind.fromModelObjectKind(targetRef.kind()), targetRef.id());
        final ModelReferenceNode targetNode = nodes.get(targetKey);
        if (targetNode == null) {
            throw new NoSuchElementException("Model object not found: " + targetRef.kind() + "/" + targetRef.id());
        }

        final ModelObjectDeletePolicy policy = request.policy();
        final List<String> blockReasons = new ArrayList<>();
        final boolean isDeformer = targetRef.kind() == ModelObjectKind.WARP_DEFORMER
                || targetRef.kind() == ModelObjectKind.ROTATION_DEFORMER;

        if (policy == ModelObjectDeletePolicy.REFLECT_TO_CHILDREN && !isDeformer) {
            blockReasons.add("REFLECT_TO_CHILDREN delete policy is only supported for deformers: " + targetRef.kind());
        }

        final Set<NodeKey> directChildren = findDirectChildren(targetKey);
        final Set<NodeKey> cascadeDescendants =
                policy == ModelObjectDeletePolicy.REFLECT_TO_CHILDREN ? Set.of() : findCascadeDescendants(targetKey);
        final Set<NodeKey> removedSet = new LinkedHashSet<>();
        removedSet.add(targetKey);
        if (policy != ModelObjectDeletePolicy.REFLECT_TO_CHILDREN) {
            removedSet.addAll(cascadeDescendants);
        }

        final List<ModelObjectDeleteImpactItem> allImpacts = new ArrayList<>();
        allImpacts.add(new ModelObjectDeleteImpactItem(
                ModelObjectDeleteImpactCategory.REMOVED,
                targetNode,
                ModelReferenceRole.HIERARCHY_PARENT,
                "Target object to be deleted"));

        for (NodeKey descendantKey : cascadeDescendants) {
            final ModelReferenceNode descendantNode = nodes.get(descendantKey);
            if (descendantNode != null) {
                final String reason = policy == ModelObjectDeletePolicy.REJECT_REFERENCED
                        ? "Child or descendant object blocks REJECT_REFERENCED deletion"
                        : "Descendant object will be cascade-removed";
                allImpacts.add(new ModelObjectDeleteImpactItem(
                        ModelObjectDeleteImpactCategory.REMOVED,
                        descendantNode,
                        ModelReferenceRole.HIERARCHY_PARENT,
                        reason));
            }
        }

        final Set<ModelReferenceNode> brokenClipConsumers = collectClipMaskImpacts(removedSet, allImpacts);
        final Set<ModelReferenceNode> brokenGlues = collectGlueImpacts(targetKey, removedSet, allImpacts);
        final Set<NodeKey> affectedParameters = collectParameterBindingImpacts(removedSet, allImpacts);
        final Set<ModelReferenceNode> affectedPhysics = collectPhysicsImpacts(affectedParameters, allImpacts);
        final Set<ModelReferenceNode> incomingAliases = collectIncomingAliasConsumers(removedSet);

        if (policy == ModelObjectDeletePolicy.REJECT_REFERENCED) {
            if (!directChildren.isEmpty()) {
                blockReasons.add("Object has " + directChildren.size()
                        + " direct child object(s) under REJECT_REFERENCED policy");
            }
            if (!brokenClipConsumers.isEmpty()) {
                blockReasons.add("Object is referenced as a clipping mask by " + brokenClipConsumers.size()
                        + " object(s) under REJECT_REFERENCED policy");
            }
            if (!brokenGlues.isEmpty()) {
                blockReasons.add("Object participates in " + brokenGlues.size()
                        + " Glue relation(s) under REJECT_REFERENCED policy");
            }
            if (!incomingAliases.isEmpty()) {
                blockReasons.add("Object is referenced by " + incomingAliases.size()
                        + " Alias object(s) under REJECT_REFERENCED policy");
            }
        }

        final List<ModelObjectDeleteImpactItem> deduplicated = deduplicateAndSort(allImpacts);
        final EnumMap<ModelObjectDeleteImpactCategory, Integer> countsByCategory =
                new EnumMap<>(ModelObjectDeleteImpactCategory.class);
        for (ModelObjectDeleteImpactCategory category : ModelObjectDeleteImpactCategory.values()) {
            countsByCategory.put(category, 0);
        }
        final List<ModelObjectDeleteImpactItem> filtered = new ArrayList<>();
        for (ModelObjectDeleteImpactItem item : deduplicated) {
            countsByCategory.merge(item.category(), 1, Integer::sum);
            if (request.categories().isEmpty() || request.categories().contains(item.category())) {
                filtered.add(item);
            }
        }

        final ModelObjectDeleteStatus status = classifyStatus(
                policy,
                blockReasons,
                directChildren,
                cascadeDescendants,
                brokenClipConsumers,
                brokenGlues,
                affectedParameters,
                affectedPhysics,
                incomingAliases);

        final int offset = ModelReferenceQuery.parseCursorOffset(request.cursor());
        final int totalFiltered = filtered.size();
        final int start = Math.min(offset, totalFiltered);
        final int end = Math.min(start + request.limit(), totalFiltered);
        final List<ModelObjectDeleteImpactItem> pageItems = filtered.subList(start, end);
        final Optional<String> nextCursor =
                end < totalFiltered ? Optional.of(ModelReferenceQuery.encodeCursorOffset(end)) : Optional.empty();

        return new ModelObjectDeletePreview(
                targetRef,
                targetNode.name(),
                policy,
                status,
                blockReasons,
                countsByCategory,
                totalFiltered,
                pageItems,
                nextCursor,
                stateToken,
                unavailableExtractors);
    }

    private List<ModelReferenceEdge> collectIncidentEdges(
            final NodeKey subjectKey, final ModelReferenceDirection direction) {
        final LinkedHashSet<ModelReferenceEdge> edges = new LinkedHashSet<>();
        if (direction == ModelReferenceDirection.INCOMING || direction == ModelReferenceDirection.BOTH) {
            edges.addAll(incoming.getOrDefault(subjectKey, List.of()));
        }
        if (direction == ModelReferenceDirection.OUTGOING || direction == ModelReferenceDirection.BOTH) {
            edges.addAll(outgoing.getOrDefault(subjectKey, List.of()));
        }
        final List<ModelReferenceEdge> sorted = new ArrayList<>(edges);
        sorted.sort(EDGE_ORDER);
        return sorted;
    }

    private Set<NodeKey> findDirectChildren(final NodeKey parentKey) {
        final LinkedHashSet<NodeKey> children = new LinkedHashSet<>();
        for (ModelReferenceEdge edge : incoming.getOrDefault(parentKey, List.of())) {
            if (edge.role() == ModelReferenceRole.HIERARCHY_PARENT) {
                children.add(NodeKey.of(edge.source()));
            }
        }
        return children;
    }

    private Set<NodeKey> findCascadeDescendants(final NodeKey rootKey) {
        final LinkedHashSet<NodeKey> visited = new LinkedHashSet<>();
        final ArrayDeque<NodeKey> queue = new ArrayDeque<>();
        queue.add(rootKey);
        while (!queue.isEmpty()) {
            final NodeKey current = queue.removeFirst();
            for (ModelReferenceEdge edge : incoming.getOrDefault(current, List.of())) {
                if (edge.role() != ModelReferenceRole.HIERARCHY_PARENT) {
                    continue;
                }
                final NodeKey childKey = NodeKey.of(edge.source());
                if (!childKey.equals(rootKey) && visited.add(childKey)) {
                    queue.addLast(childKey);
                }
            }
        }
        return visited;
    }

    private Set<ModelReferenceNode> collectClipMaskImpacts(
            final Set<NodeKey> removedSet, final List<ModelObjectDeleteImpactItem> sink) {
        final LinkedHashSet<ModelReferenceNode> consumers = new LinkedHashSet<>();
        for (NodeKey removedKey : removedSet) {
            for (ModelReferenceEdge edge : incoming.getOrDefault(removedKey, List.of())) {
                if (edge.role() != ModelReferenceRole.CLIP_MASK) {
                    continue;
                }
                final NodeKey consumerKey = NodeKey.of(edge.source());
                if (removedSet.contains(consumerKey)) {
                    continue;
                }
                consumers.add(edge.source());
                sink.add(new ModelObjectDeleteImpactItem(
                        ModelObjectDeleteImpactCategory.CLIP_MASK,
                        edge.source(),
                        ModelReferenceRole.CLIP_MASK,
                        "Uses removed ArtMesh '" + edge.target().id() + "' as a clipping mask"));
            }
        }
        return consumers;
    }

    private Set<ModelReferenceNode> collectGlueImpacts(
            final NodeKey targetKey, final Set<NodeKey> removedSet, final List<ModelObjectDeleteImpactItem> sink) {
        final LinkedHashSet<ModelReferenceNode> affected = new LinkedHashSet<>();
        for (NodeKey removedKey : removedSet) {
            for (ModelReferenceEdge edge : incoming.getOrDefault(removedKey, List.of())) {
                if (edge.role() != ModelReferenceRole.GLUE_TARGET) {
                    continue;
                }
                final NodeKey glueKey = NodeKey.of(edge.source());
                if (removedSet.contains(glueKey)) {
                    continue;
                }
                affected.add(edge.source());
                sink.add(new ModelObjectDeleteImpactItem(
                        ModelObjectDeleteImpactCategory.GLUE,
                        edge.source(),
                        ModelReferenceRole.GLUE_TARGET,
                        "Glue seam references removed ArtMesh '" + edge.target().id() + "' (" + edge.detail() + ")"));
            }
        }
        if (targetKey.kind() == ModelReferenceNodeKind.GLUE) {
            for (ModelReferenceEdge edge : outgoing.getOrDefault(targetKey, List.of())) {
                if (edge.role() != ModelReferenceRole.GLUE_TARGET) {
                    continue;
                }
                affected.add(edge.target());
                sink.add(new ModelObjectDeleteImpactItem(
                        ModelObjectDeleteImpactCategory.GLUE,
                        edge.target(),
                        ModelReferenceRole.GLUE_TARGET,
                        "ArtMesh loses Glue seam '" + targetKey.id() + "' (" + edge.detail() + ")"));
            }
        }
        return affected;
    }

    private Set<NodeKey> collectParameterBindingImpacts(
            final Set<NodeKey> removedSet, final List<ModelObjectDeleteImpactItem> sink) {
        final LinkedHashSet<NodeKey> affectedParams = new LinkedHashSet<>();
        for (NodeKey removedKey : removedSet) {
            for (ModelReferenceEdge edge : outgoing.getOrDefault(removedKey, List.of())) {
                if (edge.role() != ModelReferenceRole.PARAMETER_BINDING) {
                    continue;
                }
                affectedParams.add(NodeKey.of(edge.target()));
                sink.add(new ModelObjectDeleteImpactItem(
                        ModelObjectDeleteImpactCategory.PARAMETER_BINDING,
                        edge.target(),
                        ModelReferenceRole.PARAMETER_BINDING,
                        "Parameter is bound to removed " + edge.source().kind() + " '"
                                + edge.source().id() + "'"));
            }
        }
        return affectedParams;
    }

    private Set<ModelReferenceNode> collectPhysicsImpacts(
            final Set<NodeKey> affectedParameters, final List<ModelObjectDeleteImpactItem> sink) {
        final LinkedHashSet<ModelReferenceNode> affectedPhysics = new LinkedHashSet<>();
        for (NodeKey paramKey : affectedParameters) {
            for (ModelReferenceEdge edge : incoming.getOrDefault(paramKey, List.of())) {
                if (edge.role() != ModelReferenceRole.PHYSICS_INPUT
                        && edge.role() != ModelReferenceRole.PHYSICS_OUTPUT) {
                    continue;
                }
                affectedPhysics.add(edge.source());
                final String directionLabel = edge.role() == ModelReferenceRole.PHYSICS_INPUT ? "input" : "output";
                sink.add(new ModelObjectDeleteImpactItem(
                        ModelObjectDeleteImpactCategory.PHYSICS,
                        edge.source(),
                        edge.role(),
                        "Physics group uses affected parameter '" + paramKey.id() + "' as " + directionLabel));
            }
        }
        return affectedPhysics;
    }

    private Set<ModelReferenceNode> collectIncomingAliasConsumers(final Set<NodeKey> removedSet) {
        final LinkedHashSet<ModelReferenceNode> aliases = new LinkedHashSet<>();
        for (NodeKey removedKey : removedSet) {
            for (ModelReferenceEdge edge : incoming.getOrDefault(removedKey, List.of())) {
                if (edge.role() == ModelReferenceRole.ALIAS_TARGET && !removedSet.contains(NodeKey.of(edge.source()))) {
                    aliases.add(edge.source());
                }
            }
        }
        return aliases;
    }

    private static ModelObjectDeleteStatus classifyStatus(
            final ModelObjectDeletePolicy policy,
            final List<String> blockReasons,
            final Set<NodeKey> directChildren,
            final Set<NodeKey> cascadeDescendants,
            final Set<ModelReferenceNode> brokenClipConsumers,
            final Set<ModelReferenceNode> brokenGlues,
            final Set<NodeKey> affectedParameters,
            final Set<ModelReferenceNode> affectedPhysics,
            final Set<ModelReferenceNode> incomingAliases) {
        if (!blockReasons.isEmpty()) {
            return ModelObjectDeleteStatus.BLOCKED;
        }
        final boolean hasNonTrivialImpact = !cascadeDescendants.isEmpty()
                || !brokenClipConsumers.isEmpty()
                || !brokenGlues.isEmpty()
                || !affectedParameters.isEmpty()
                || !affectedPhysics.isEmpty()
                || !incomingAliases.isEmpty()
                || (policy == ModelObjectDeletePolicy.REFLECT_TO_CHILDREN && !directChildren.isEmpty());
        return hasNonTrivialImpact ? ModelObjectDeleteStatus.NEEDS_CONFIRMATION : ModelObjectDeleteStatus.READY;
    }

    private static List<ModelObjectDeleteImpactItem> deduplicateAndSort(final List<ModelObjectDeleteImpactItem> items) {
        final List<ModelObjectDeleteImpactItem> unique = new ArrayList<>(new LinkedHashSet<>(items));
        unique.sort(IMPACT_ORDER);
        return unique;
    }

    private record NodeKey(ModelReferenceNodeKind kind, String id) {
        static NodeKey of(final ModelReferenceNode node) {
            return new NodeKey(node.kind(), node.id());
        }
    }

    private static final class Builder {
        private final Map<NodeKey, ModelReferenceNode> nodes = new LinkedHashMap<>();
        private final Map<NodeKey, LinkedHashSet<ModelReferenceEdge>> outgoing = new LinkedHashMap<>();
        private final Map<NodeKey, LinkedHashSet<ModelReferenceEdge>> incoming = new LinkedHashMap<>();
        private final TreeSet<String> unavailable = new TreeSet<>();
        private final Map<DeformerId, ModelReferenceNodeKind> deformerKinds = new LinkedHashMap<>();

        void extractAll(final CubismModel model) {
            final List<Part> parts = safeList(model::parts, Parts::all, "parts");
            final List<WarpDeformer> warps = safeList(model::warpDeformers, WarpDeformers::all, "warp_deformers");
            final List<RotationDeformer> rotations =
                    safeList(model::rotationDeformers, RotationDeformers::all, "rotation_deformers");
            final List<Drawable> drawables = safeList(model::drawables, Drawables::all, "drawables");
            final List<Glue> glues = safeList(model::glues, Glues::all, "glues");
            final List<ArtPath> artPaths = safeList(model::artPaths, ArtPaths::all, "art_paths");
            final List<Alias> aliases = safeList(model::aliases, Aliases::all, "aliases");
            final List<Parameter> parameters = safeList(model::parameters, Parameters::all, "parameters");

            // Pass 1: register all known nodes so edges resolve canonical display names.
            for (Part part : parts) {
                registerNode(
                        ModelReferenceNodeKind.PART,
                        part.id().value(),
                        safeName(part::name, part.id().value()));
            }
            for (WarpDeformer warp : warps) {
                deformerKinds.put(warp.id(), ModelReferenceNodeKind.WARP_DEFORMER);
                registerNode(
                        ModelReferenceNodeKind.WARP_DEFORMER,
                        warp.id().value(),
                        safeName(warp::name, warp.id().value()));
            }
            for (RotationDeformer rotation : rotations) {
                deformerKinds.put(rotation.id(), ModelReferenceNodeKind.ROTATION_DEFORMER);
                registerNode(
                        ModelReferenceNodeKind.ROTATION_DEFORMER,
                        rotation.id().value(),
                        safeName(rotation::name, rotation.id().value()));
            }
            for (Drawable drawable : drawables) {
                registerNode(
                        ModelReferenceNodeKind.ART_MESH,
                        drawable.id().value(),
                        safeName(drawable::name, drawable.id().value()));
            }
            for (Glue glue : glues) {
                registerNode(
                        ModelReferenceNodeKind.GLUE,
                        glue.id().value(),
                        safeName(glue::name, glue.id().value()));
            }
            for (ArtPath artPath : artPaths) {
                registerNode(
                        ModelReferenceNodeKind.ART_PATH,
                        artPath.id().value(),
                        safeName(artPath::name, artPath.id().value()));
            }
            for (Alias alias : aliases) {
                registerNode(
                        ModelReferenceNodeKind.ALIAS,
                        alias.id().value(),
                        safeName(alias::name, alias.id().value()));
            }
            for (Parameter parameter : parameters) {
                final String id = parameter.id().value();
                final String name = safeOptionalName(parameter::name, id);
                registerNode(ModelReferenceNodeKind.PARAMETER, id, name);
            }

            // Pass 2: extract directed edges.
            extractPartEdges(parts);
            extractDeformerEdges(warps, ModelReferenceNodeKind.WARP_DEFORMER);
            extractDeformerEdges(rotations, ModelReferenceNodeKind.ROTATION_DEFORMER);
            extractDrawableEdges(drawables);
            extractGlueEdges(glues);
            extractArtPathEdges(artPaths);
            extractAliasEdges(aliases);
            extractPhysicsEdges(model);
        }

        private void extractPartEdges(final List<Part> parts) {
            for (Part part : parts) {
                final ModelReferenceNode partNode =
                        node(ModelReferenceNodeKind.PART, part.id().value());
                safeOptional(part::parentId, "part_hierarchy")
                        .ifPresent(parentId -> addEdge(
                                partNode,
                                node(ModelReferenceNodeKind.PART, parentId.value()),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_part"));
                for (ArtMeshId maskId : safeIds(part::maskIds, "part_clip_masks")) {
                    addEdge(
                            partNode,
                            node(ModelReferenceNodeKind.ART_MESH, maskId.value()),
                            ModelReferenceRole.CLIP_MASK,
                            "part_clip_mask");
                }
            }
        }

        private void extractDeformerEdges(final List<? extends Deformer> deformers, final ModelReferenceNodeKind kind) {
            for (Deformer deformer : deformers) {
                final ModelReferenceNode deformerNode = node(kind, deformer.id().value());
                safeOptional(deformer::parentPartId, "deformer_parent_part")
                        .ifPresent(parentPartId -> addEdge(
                                deformerNode,
                                node(ModelReferenceNodeKind.PART, parentPartId.value()),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_part"));
                safeOptional(deformer::parentDeformerId, "deformer_parent_deformer")
                        .ifPresent(parentDeformerId -> addEdge(
                                deformerNode,
                                deformerNode(parentDeformerId),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_deformer"));
                for (ParameterId parameterId : safeIds(deformer::parameterIds, "deformer_parameter_bindings")) {
                    addEdge(
                            deformerNode,
                            node(ModelReferenceNodeKind.PARAMETER, parameterId.value()),
                            ModelReferenceRole.PARAMETER_BINDING,
                            "parameter_binding");
                }
            }
        }

        private void extractDrawableEdges(final List<Drawable> drawables) {
            for (Drawable drawable : drawables) {
                final ModelReferenceNode meshNode =
                        node(ModelReferenceNodeKind.ART_MESH, drawable.id().value());
                safeOptional(drawable::parentPartId, "drawable_parent_part")
                        .ifPresent(parentPartId -> addEdge(
                                meshNode,
                                node(ModelReferenceNodeKind.PART, parentPartId.value()),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_part"));
                safeOptional(drawable::parentDeformerId, "drawable_parent_deformer")
                        .ifPresent(parentDeformerId -> addEdge(
                                meshNode,
                                deformerNode(parentDeformerId),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_deformer"));
                for (ArtMeshId maskId : safeIds(drawable::maskIds, "drawable_clip_masks")) {
                    addEdge(
                            meshNode,
                            node(ModelReferenceNodeKind.ART_MESH, maskId.value()),
                            ModelReferenceRole.CLIP_MASK,
                            "clip_mask");
                }
                for (ParameterId parameterId : safeIds(drawable::parameterIds, "drawable_parameter_bindings")) {
                    addEdge(
                            meshNode,
                            node(ModelReferenceNodeKind.PARAMETER, parameterId.value()),
                            ModelReferenceRole.PARAMETER_BINDING,
                            "parameter_binding");
                }
            }
        }

        private void extractGlueEdges(final List<Glue> glues) {
            for (Glue glue : glues) {
                final ModelReferenceNode glueNode =
                        node(ModelReferenceNodeKind.GLUE, glue.id().value());
                safeArtMeshId(glue::drawableAId, "glue_targets")
                        .ifPresent(aId -> addEdge(
                                glueNode,
                                node(ModelReferenceNodeKind.ART_MESH, aId.value()),
                                ModelReferenceRole.GLUE_TARGET,
                                "drawable_a"));
                safeArtMeshId(glue::drawableBId, "glue_targets")
                        .ifPresent(bId -> addEdge(
                                glueNode,
                                node(ModelReferenceNodeKind.ART_MESH, bId.value()),
                                ModelReferenceRole.GLUE_TARGET,
                                "drawable_b"));
                for (ParameterId parameterId : safeIds(glue::parameterIds, "glue_parameter_bindings")) {
                    addEdge(
                            glueNode,
                            node(ModelReferenceNodeKind.PARAMETER, parameterId.value()),
                            ModelReferenceRole.PARAMETER_BINDING,
                            "parameter_binding");
                }
            }
        }

        private void extractArtPathEdges(final List<ArtPath> artPaths) {
            for (ArtPath artPath : artPaths) {
                final ModelReferenceNode pathNode =
                        node(ModelReferenceNodeKind.ART_PATH, artPath.id().value());
                safeOptional(artPath::parentPartId, "art_path_parent_part")
                        .ifPresent(parentPartId -> addEdge(
                                pathNode,
                                node(ModelReferenceNodeKind.PART, parentPartId.value()),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_part"));
                safeOptional(artPath::parentDeformerId, "art_path_parent_deformer")
                        .ifPresent(parentDeformerId -> addEdge(
                                pathNode,
                                deformerNode(parentDeformerId),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_deformer"));
            }
        }

        private void extractAliasEdges(final List<Alias> aliases) {
            for (Alias alias : aliases) {
                final ModelReferenceNode aliasNode =
                        node(ModelReferenceNodeKind.ALIAS, alias.id().value());
                safeOptional(alias::parentPartId, "alias_parent_part")
                        .ifPresent(parentPartId -> addEdge(
                                aliasNode,
                                node(ModelReferenceNodeKind.PART, parentPartId.value()),
                                ModelReferenceRole.HIERARCHY_PARENT,
                                "parent_part"));
                safeOptional(alias::referenceObject, "alias_targets")
                        .ifPresent(targetRef -> addEdge(
                                aliasNode,
                                node(ModelReferenceNodeKind.fromModelObjectKind(targetRef.kind()), targetRef.id()),
                                ModelReferenceRole.ALIAS_TARGET,
                                "alias_target"));
                for (ArtMeshId maskId : safeIds(alias::maskIds, "alias_clip_masks")) {
                    addEdge(
                            aliasNode,
                            node(ModelReferenceNodeKind.ART_MESH, maskId.value()),
                            ModelReferenceRole.CLIP_MASK,
                            "alias_clip_mask");
                }
            }
        }

        private void extractPhysicsEdges(final CubismModel model) {
            final PhysicsSettings settings;
            try {
                settings = model.physicsSettings();
            } catch (UnsupportedOperationException unsupported) {
                unavailable.add("physics_settings");
                return;
            }
            if (settings == null) {
                return;
            }
            for (PhysicsSettingsSource source : settings.sources()) {
                final String id = source.id();
                final String name = source.name() == null || source.name().isBlank() ? id : source.name();
                final ModelReferenceNode physicsNode = registerNode(ModelReferenceNodeKind.PHYSICS_GROUP, id, name);
                for (PhysicsSettings.InputBinding input : safeIds(source::inputs, "physics_inputs")) {
                    addEdge(
                            physicsNode,
                            node(
                                    ModelReferenceNodeKind.PARAMETER,
                                    input.parameterId().value()),
                            ModelReferenceRole.PHYSICS_INPUT,
                            input.type());
                }
                for (PhysicsSettings.OutputBinding output : safeIds(source::outputs, "physics_outputs")) {
                    addEdge(
                            physicsNode,
                            node(
                                    ModelReferenceNodeKind.PARAMETER,
                                    output.parameterId().value()),
                            ModelReferenceRole.PHYSICS_OUTPUT,
                            output.type());
                }
            }
        }

        private ModelReferenceNode registerNode(final ModelReferenceNodeKind kind, final String id, final String name) {
            final NodeKey key = new NodeKey(kind, id.strip());
            final ModelReferenceNode node = new ModelReferenceNode(kind, id, name);
            nodes.put(key, node);
            return node;
        }

        private ModelReferenceNode node(final ModelReferenceNodeKind kind, final String id) {
            final NodeKey key = new NodeKey(kind, id.strip());
            return nodes.computeIfAbsent(key, ignored -> new ModelReferenceNode(kind, id, id));
        }

        private ModelReferenceNode deformerNode(final DeformerId deformerId) {
            final ModelReferenceNodeKind kind =
                    deformerKinds.getOrDefault(deformerId, ModelReferenceNodeKind.WARP_DEFORMER);
            return node(kind, deformerId.value());
        }

        private void addEdge(
                final ModelReferenceNode source,
                final ModelReferenceNode target,
                final ModelReferenceRole role,
                final String detail) {
            final ModelReferenceEdge edge = new ModelReferenceEdge(source, target, role, detail);
            outgoing.computeIfAbsent(NodeKey.of(source), ignored -> new LinkedHashSet<>())
                    .add(edge);
            incoming.computeIfAbsent(NodeKey.of(target), ignored -> new LinkedHashSet<>())
                    .add(edge);
        }

        private <C, E> List<E> safeList(
                final java.util.function.Supplier<C> containerSupplier,
                final java.util.function.Function<C, List<E>> listExtractor,
                final String extractorName) {
            try {
                final C container = containerSupplier.get();
                if (container == null) {
                    unavailable.add(extractorName);
                    return List.of();
                }
                final List<E> items = listExtractor.apply(container);
                return items == null ? List.of() : items;
            } catch (UnsupportedOperationException unsupported) {
                unavailable.add(extractorName);
                return List.of();
            }
        }

        private <T> Optional<T> safeOptional(
                final java.util.function.Supplier<Optional<T>> supplier, final String extractorName) {
            try {
                final Optional<T> value = supplier.get();
                return value == null ? Optional.empty() : value;
            } catch (UnsupportedOperationException unsupported) {
                unavailable.add(extractorName);
                return Optional.empty();
            }
        }

        private Optional<ArtMeshId> safeArtMeshId(
                final java.util.function.Supplier<ArtMeshId> supplier, final String extractorName) {
            try {
                return Optional.ofNullable(supplier.get());
            } catch (UnsupportedOperationException unsupported) {
                unavailable.add(extractorName);
                return Optional.empty();
            }
        }

        private <T> List<T> safeIds(final java.util.function.Supplier<List<T>> supplier, final String extractorName) {
            try {
                final List<T> list = supplier.get();
                return list == null ? List.of() : list;
            } catch (UnsupportedOperationException unsupported) {
                unavailable.add(extractorName);
                return List.of();
            }
        }

        private static String safeName(final java.util.function.Supplier<String> supplier, final String fallback) {
            try {
                final String name = supplier.get();
                return name == null || name.isBlank() ? fallback : name;
            } catch (UnsupportedOperationException unsupported) {
                return fallback;
            }
        }

        private static String safeOptionalName(
                final java.util.function.Supplier<Optional<String>> supplier, final String fallback) {
            try {
                final Optional<String> name = supplier.get();
                return name == null ? fallback : name.filter(s -> !s.isBlank()).orElse(fallback);
            } catch (UnsupportedOperationException unsupported) {
                return fallback;
            }
        }

        ModelObjectReferenceGraph build() {
            final Map<NodeKey, List<ModelReferenceEdge>> immutableOutgoing = new LinkedHashMap<>();
            outgoing.forEach((key, value) -> {
                final List<ModelReferenceEdge> sorted = new ArrayList<>(value);
                sorted.sort(EDGE_ORDER);
                immutableOutgoing.put(key, List.copyOf(sorted));
            });
            final Map<NodeKey, List<ModelReferenceEdge>> immutableIncoming = new LinkedHashMap<>();
            incoming.forEach((key, value) -> {
                final List<ModelReferenceEdge> sorted = new ArrayList<>(value);
                sorted.sort(EDGE_ORDER);
                immutableIncoming.put(key, List.copyOf(sorted));
            });
            return new ModelObjectReferenceGraph(
                    Map.copyOf(nodes),
                    Map.copyOf(immutableOutgoing),
                    Map.copyOf(immutableIncoming),
                    List.copyOf(unavailable));
        }
    }
}

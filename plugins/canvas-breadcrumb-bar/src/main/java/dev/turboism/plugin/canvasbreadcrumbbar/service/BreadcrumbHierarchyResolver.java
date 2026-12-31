package dev.turboism.plugin.canvasbreadcrumbbar.service;

import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbChain;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNode;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNodeKind;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure bottom-up deformer hierarchy resolver that derives a {@link BreadcrumbChain} from a
 * {@link CubismModel} and {@link SelectionSummary}, caching an immutable hierarchy index for the
 * active model until invalidated or replaced.
 */
public final class BreadcrumbHierarchyResolver {

    private static final Comparator<BreadcrumbNode> CHILD_ORDER = Comparator.comparingInt(
                    (BreadcrumbNode node) -> node.kind().sortGroup())
            .thenComparing(BreadcrumbNode::displayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(BreadcrumbNode::id);

    private ModelHierarchyIndex cachedIndex;

    /** Creates a new resolver instance. */
    public BreadcrumbHierarchyResolver() {}

    /**
     * Invalidates any cached model hierarchy index so the next resolution rescans the active model.
     */
    public synchronized void invalidate() {
        cachedIndex = null;
    }

    /**
     * Checks whether this resolver currently holds a cached hierarchy index for the given model.
     *
     * @param model candidate Cubism model
     * @return {@code true} if the cached index matches the model instance and its current ID
     */
    public synchronized boolean isCachedFor(final CubismModel model) {
        if (model == null || cachedIndex == null) {
            return false;
        }
        return cachedIndex.matches(model, safeModelId(model));
    }

    /**
     * Resolves the active selection's root-to-selected deformer chain and direct children.
     *
     * @param model active Cubism model
     * @param selection current selection summary
     * @return resolved breadcrumb chain, or empty when no deformer or ArtMesh is selected
     */
    public Optional<BreadcrumbChain> resolve(final CubismModel model, final SelectionSummary selection) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(selection, "selection");

        if (hasNoSelectableIds(selection)) {
            return Optional.empty();
        }

        final ModelHierarchyIndex index = getOrBuildIndex(model);
        final PrimaryTarget primary = resolvePrimaryTarget(selection, index);
        if (primary == null) {
            return Optional.empty();
        }

        final List<BreadcrumbNode> reversedChain = new ArrayList<>();
        final Set<String> visitedDeformerIds = new HashSet<>();
        DeformerId nextParentId;

        if (primary.drawable()) {
            reversedChain.add(primary.node());
            nextParentId = index.drawableParentOf(primary.node().id());
        } else {
            reversedChain.add(primary.node());
            visitedDeformerIds.add(primary.node().id());
            nextParentId = index.deformerParentOf(primary.node().id());
        }

        while (nextParentId != null) {
            final String parentId = nextParentId.value();
            if (!visitedDeformerIds.add(parentId)) {
                break;
            }
            final BreadcrumbNode parent = index.deformerNode(parentId);
            if (parent == null) {
                break;
            }
            reversedChain.add(parent);
            nextParentId = index.deformerParentOf(parentId);
        }

        Collections.reverse(reversedChain);

        final Map<String, List<BreadcrumbNode>> directChildren = new LinkedHashMap<>();
        for (final BreadcrumbNode node : reversedChain) {
            if (node.kind() != BreadcrumbNodeKind.ART_MESH) {
                final List<BreadcrumbNode> children = index.directChildrenOf(node.id());
                if (!children.isEmpty()) {
                    directChildren.put(node.id(), children);
                }
            }
        }

        final int extraSelectionCount = computeExtraSelectionCount(selection);
        return Optional.of(new BreadcrumbChain(reversedChain, extraSelectionCount, directChildren));
    }

    private synchronized ModelHierarchyIndex getOrBuildIndex(final CubismModel model) {
        final ModelId modelId = safeModelId(model);
        if (cachedIndex != null && cachedIndex.matches(model, modelId)) {
            return cachedIndex;
        }
        // Clear any stale index before scanning so an exception leaves the cache uninitialized.
        cachedIndex = null;
        final ModelHierarchyIndex built = buildIndex(model, modelId);
        cachedIndex = built;
        return built;
    }

    private static boolean hasNoSelectableIds(final SelectionSummary selection) {
        return selection.selectedModelObjectIds().isEmpty()
                && selection.selectedDeformerIds().isEmpty()
                && selection.selectedArtMeshIds().isEmpty();
    }

    private static ModelHierarchyIndex buildIndex(final CubismModel model, final ModelId modelId) {
        final Map<String, Deformer> deformersById = new LinkedHashMap<>();
        for (final Deformer deformer : model.deformers().all()) {
            if (deformer != null && deformer.id() != null) {
                deformersById.put(deformer.id().value(), deformer);
            }
        }

        final Map<String, Drawable> drawablesById = new LinkedHashMap<>();
        for (final Drawable drawable : model.drawables().all()) {
            if (drawable != null && drawable.id() != null) {
                drawablesById.put(drawable.id().value(), drawable);
            }
        }

        final Map<String, BreadcrumbNode> deformerNodes = new LinkedHashMap<>(deformersById.size());
        final Map<String, DeformerId> deformerParents = new LinkedHashMap<>(deformersById.size());
        final Map<String, List<BreadcrumbNode>> mutableChildrenByParent = new LinkedHashMap<>();

        for (final Deformer deformer : deformersById.values()) {
            final BreadcrumbNode node = toDeformerNode(deformer);
            deformerNodes.put(node.id(), node);
            final Optional<DeformerId> parentId = safeParentDeformerId(deformer);
            if (parentId.isPresent()) {
                final DeformerId parent = parentId.get();
                deformerParents.put(node.id(), parent);
                mutableChildrenByParent
                        .computeIfAbsent(parent.value(), ignored -> new ArrayList<>())
                        .add(node);
            }
        }

        final Map<String, BreadcrumbNode> drawableNodes = new LinkedHashMap<>(drawablesById.size());
        final Map<String, DeformerId> drawableParents = new LinkedHashMap<>(drawablesById.size());

        for (final Drawable drawable : drawablesById.values()) {
            final BreadcrumbNode node = toDrawableNode(drawable);
            drawableNodes.put(node.id(), node);
            final Optional<DeformerId> parentId = safeParentDeformerId(drawable);
            if (parentId.isPresent()) {
                final DeformerId parent = parentId.get();
                drawableParents.put(node.id(), parent);
                mutableChildrenByParent
                        .computeIfAbsent(parent.value(), ignored -> new ArrayList<>())
                        .add(node);
            }
        }

        final Map<String, List<BreadcrumbNode>> immutableChildrenByParent =
                new LinkedHashMap<>(mutableChildrenByParent.size());
        for (final Map.Entry<String, List<BreadcrumbNode>> entry : mutableChildrenByParent.entrySet()) {
            final List<BreadcrumbNode> children = entry.getValue();
            children.sort(CHILD_ORDER);
            immutableChildrenByParent.put(entry.getKey(), List.copyOf(children));
        }

        return new ModelHierarchyIndex(
                model,
                modelId,
                Map.copyOf(deformerNodes),
                Map.copyOf(drawableNodes),
                Map.copyOf(deformerParents),
                Map.copyOf(drawableParents),
                Map.copyOf(immutableChildrenByParent));
    }

    private static PrimaryTarget resolvePrimaryTarget(
            final SelectionSummary selection, final ModelHierarchyIndex index) {
        for (final ModelObjectId id : selection.selectedModelObjectIds()) {
            final String raw = id.value();
            final BreadcrumbNode deformer = index.deformerNode(raw);
            if (deformer != null) {
                return new PrimaryTarget(deformer, false);
            }
            final BreadcrumbNode drawable = index.drawableNode(raw);
            if (drawable != null) {
                return new PrimaryTarget(drawable, true);
            }
        }
        for (final DeformerId id : selection.selectedDeformerIds()) {
            final BreadcrumbNode deformer = index.deformerNode(id.value());
            if (deformer != null) {
                return new PrimaryTarget(deformer, false);
            }
        }
        for (final ArtMeshId id : selection.selectedArtMeshIds()) {
            final BreadcrumbNode drawable = index.drawableNode(id.value());
            if (drawable != null) {
                return new PrimaryTarget(drawable, true);
            }
        }
        return null;
    }

    /**
     * Computes the number of additional selected model objects beyond the primary selected object.
     *
     * @param selection current selection summary
     * @return count of extra selected objects (zero when zero or one object is selected)
     */
    public static int computeExtraSelectionCount(final SelectionSummary selection) {
        final Set<String> uniqueIds = new LinkedHashSet<>();
        for (final ModelObjectId id : selection.selectedModelObjectIds()) {
            uniqueIds.add(id.value());
        }
        if (uniqueIds.isEmpty()) {
            for (final DeformerId id : selection.selectedDeformerIds()) {
                uniqueIds.add(id.value());
            }
            for (final ArtMeshId id : selection.selectedArtMeshIds()) {
                uniqueIds.add(id.value());
            }
        }
        return Math.max(0, uniqueIds.size() - 1);
    }

    private static ModelId safeModelId(final CubismModel model) {
        try {
            return model.id();
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static BreadcrumbNode toDeformerNode(final Deformer deformer) {
        final String id = deformer.id().value();
        final String displayName = safeDeformerName(deformer, id);
        final BreadcrumbNodeKind kind = deformer instanceof RotationDeformer
                ? BreadcrumbNodeKind.ROTATION_DEFORMER
                : BreadcrumbNodeKind.WARP_DEFORMER;
        return new BreadcrumbNode(id, displayName, kind);
    }

    private static BreadcrumbNode toDrawableNode(final Drawable drawable) {
        final String id = drawable.id().value();
        final String displayName = safeDrawableName(drawable, id);
        return new BreadcrumbNode(id, displayName, BreadcrumbNodeKind.ART_MESH);
    }

    private static String safeDeformerName(final Deformer deformer, final String fallbackId) {
        try {
            final String name = deformer.name();
            return name == null || name.isBlank() ? fallbackId : name;
        } catch (UnsupportedOperationException ignored) {
            return fallbackId;
        }
    }

    private static String safeDrawableName(final Drawable drawable, final String fallbackId) {
        try {
            final String name = drawable.name();
            return name == null || name.isBlank() ? fallbackId : name;
        } catch (UnsupportedOperationException ignored) {
            return fallbackId;
        }
    }

    private static Optional<DeformerId> safeParentDeformerId(final Deformer deformer) {
        try {
            final Optional<DeformerId> parent = deformer.parentDeformerId();
            return parent == null ? Optional.empty() : parent;
        } catch (UnsupportedOperationException ignored) {
            return Optional.empty();
        }
    }

    private static Optional<DeformerId> safeParentDeformerId(final Drawable drawable) {
        try {
            final Optional<DeformerId> parent = drawable.parentDeformerId();
            return parent == null ? Optional.empty() : parent;
        } catch (UnsupportedOperationException ignored) {
            return Optional.empty();
        }
    }

    private record PrimaryTarget(BreadcrumbNode node, boolean drawable) {}

    private static final class ModelHierarchyIndex {
        private final CubismModel model;
        private final ModelId modelId;
        private final Map<String, BreadcrumbNode> deformerNodesById;
        private final Map<String, BreadcrumbNode> drawableNodesById;
        private final Map<String, DeformerId> deformerParentById;
        private final Map<String, DeformerId> drawableParentById;
        private final Map<String, List<BreadcrumbNode>> directChildrenByParentId;

        private ModelHierarchyIndex(
                final CubismModel model,
                final ModelId modelId,
                final Map<String, BreadcrumbNode> deformerNodesById,
                final Map<String, BreadcrumbNode> drawableNodesById,
                final Map<String, DeformerId> deformerParentById,
                final Map<String, DeformerId> drawableParentById,
                final Map<String, List<BreadcrumbNode>> directChildrenByParentId) {
            this.model = model;
            this.modelId = modelId;
            this.deformerNodesById = deformerNodesById;
            this.drawableNodesById = drawableNodesById;
            this.deformerParentById = deformerParentById;
            this.drawableParentById = drawableParentById;
            this.directChildrenByParentId = directChildrenByParentId;
        }

        private boolean matches(final CubismModel candidateModel, final ModelId candidateModelId) {
            return model == candidateModel && Objects.equals(modelId, candidateModelId);
        }

        private BreadcrumbNode deformerNode(final String id) {
            return deformerNodesById.get(id);
        }

        private BreadcrumbNode drawableNode(final String id) {
            return drawableNodesById.get(id);
        }

        private DeformerId deformerParentOf(final String id) {
            return deformerParentById.get(id);
        }

        private DeformerId drawableParentOf(final String id) {
            return drawableParentById.get(id);
        }

        private List<BreadcrumbNode> directChildrenOf(final String parentId) {
            return directChildrenByParentId.getOrDefault(parentId, List.of());
        }
    }
}

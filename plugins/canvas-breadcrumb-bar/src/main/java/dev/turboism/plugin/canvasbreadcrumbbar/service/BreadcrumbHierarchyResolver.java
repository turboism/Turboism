package dev.turboism.plugin.canvasbreadcrumbbar.service;

import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbChain;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNode;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNodeKind;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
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
 * {@link CubismModel} and {@link SelectionSummary}.
 */
public final class BreadcrumbHierarchyResolver {

    private static final Comparator<BreadcrumbNode> CHILD_ORDER = Comparator.comparingInt(
                    (BreadcrumbNode node) -> node.kind().sortGroup())
            .thenComparing(BreadcrumbNode::displayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(BreadcrumbNode::id);

    /** Creates a new resolver instance. */
    public BreadcrumbHierarchyResolver() {}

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

        final PrimaryTarget primary = resolvePrimaryTarget(selection, deformersById, drawablesById);
        if (primary == null) {
            return Optional.empty();
        }

        final List<BreadcrumbNode> reversedChain = new ArrayList<>();
        final Set<String> visitedDeformerIds = new HashSet<>();
        Optional<DeformerId> nextParentId;

        if (primary.drawable() != null) {
            reversedChain.add(toDrawableNode(primary.drawable()));
            nextParentId = safeParentDeformerId(primary.drawable());
        } else {
            final Deformer selectedDeformer = primary.deformer();
            reversedChain.add(toDeformerNode(selectedDeformer));
            visitedDeformerIds.add(selectedDeformer.id().value());
            nextParentId = safeParentDeformerId(selectedDeformer);
        }

        while (nextParentId.isPresent()) {
            final String parentId = nextParentId.get().value();
            if (!visitedDeformerIds.add(parentId)) {
                break;
            }
            final Deformer parent = deformersById.get(parentId);
            if (parent == null) {
                break;
            }
            reversedChain.add(toDeformerNode(parent));
            nextParentId = safeParentDeformerId(parent);
        }

        Collections.reverse(reversedChain);

        final Set<String> chainDeformerIds = new HashSet<>();
        for (final BreadcrumbNode node : reversedChain) {
            if (node.kind() != BreadcrumbNodeKind.ART_MESH) {
                chainDeformerIds.add(node.id());
            }
        }

        final Map<String, List<BreadcrumbNode>> directChildren =
                buildDirectChildrenMap(chainDeformerIds, deformersById, drawablesById);

        final int extraSelectionCount = computeExtraSelectionCount(selection);
        return Optional.of(new BreadcrumbChain(reversedChain, extraSelectionCount, directChildren));
    }

    private static PrimaryTarget resolvePrimaryTarget(
            final SelectionSummary selection,
            final Map<String, Deformer> deformersById,
            final Map<String, Drawable> drawablesById) {
        for (final ModelObjectId id : selection.selectedModelObjectIds()) {
            final String raw = id.value();
            final Deformer deformer = deformersById.get(raw);
            if (deformer != null) {
                return new PrimaryTarget(deformer, null);
            }
            final Drawable drawable = drawablesById.get(raw);
            if (drawable != null) {
                return new PrimaryTarget(null, drawable);
            }
        }
        for (final DeformerId id : selection.selectedDeformerIds()) {
            final Deformer deformer = deformersById.get(id.value());
            if (deformer != null) {
                return new PrimaryTarget(deformer, null);
            }
        }
        for (final ArtMeshId id : selection.selectedArtMeshIds()) {
            final Drawable drawable = drawablesById.get(id.value());
            if (drawable != null) {
                return new PrimaryTarget(null, drawable);
            }
        }
        return null;
    }

    private static int computeExtraSelectionCount(final SelectionSummary selection) {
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

    private static Map<String, List<BreadcrumbNode>> buildDirectChildrenMap(
            final Set<String> targetParentIds,
            final Map<String, Deformer> deformersById,
            final Map<String, Drawable> drawablesById) {
        if (targetParentIds.isEmpty()) {
            return Map.of();
        }
        final Map<String, List<BreadcrumbNode>> childrenByParent = new LinkedHashMap<>();
        for (final Deformer deformer : deformersById.values()) {
            final Optional<DeformerId> parentId = safeParentDeformerId(deformer);
            if (parentId.isPresent() && targetParentIds.contains(parentId.get().value())) {
                childrenByParent
                        .computeIfAbsent(parentId.get().value(), ignored -> new ArrayList<>())
                        .add(toDeformerNode(deformer));
            }
        }
        for (final Drawable drawable : drawablesById.values()) {
            final Optional<DeformerId> parentId = safeParentDeformerId(drawable);
            if (parentId.isPresent() && targetParentIds.contains(parentId.get().value())) {
                childrenByParent
                        .computeIfAbsent(parentId.get().value(), ignored -> new ArrayList<>())
                        .add(toDrawableNode(drawable));
            }
        }
        for (final List<BreadcrumbNode> children : childrenByParent.values()) {
            children.sort(CHILD_ORDER);
        }
        return childrenByParent;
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

    private record PrimaryTarget(Deformer deformer, Drawable drawable) {}
}

package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Reads the stored selection copies instead of consulting the editor's current selection. */
final class NativeSelectionProjection {

    private static final String PRE_SELECTION = "cubism.editor-history.semantic.entry.pre-selection";
    private static final String POST_SELECTION = "cubism.editor-history.semantic.entry.post-selection";
    private static final String SNAPSHOT_CLASS = "cubism.editor-history.semantic.selection-snapshot.class";
    private static final String SNAPSHOT_COPY = "cubism.editor-history.semantic.selection-snapshot.copy";
    private static final String ART_MESH_SELECTION_CLASS = "cubism.editor-history.semantic.art-mesh-selection.class";
    private static final String SELECTION_SOURCE = "cubism.editor-model.parameter-selection.source";
    private static final String SELECTION_POINT_SELECTOR = "cubism.editor-model.parameter-selection.point-selector";
    private static final String POINT_SELECTOR_POINTS = "cubism.editor-model.point-selector.selected-points";
    private static final String MESH_POINT_CLASS = "cubism.editor-model.modeling-mesh-point.class";
    private static final String MESH_POINT_INDEX = "cubism.editor-model.modeling-mesh-point.index";

    private static final String OBJECT_SELECTION = "selection";
    private static final String VERTEX_SELECTION = "vertexSelection";
    private static final int MAX_TARGETS = 64;
    private static final int MAX_POINTS = 16_384;

    private NativeSelectionProjection() {}

    /** Projects the ArtMeshes whose stored object or vertex selection changed. */
    static Optional<HistoryEntryDetail> decode(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        if (entry == null
                || entry.getClass().getClassLoader() != resolver.hostClassLoader()
                || !NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.SELECTION_PROJECTION_REQUIRED_ALIASES)) {
            return Optional.empty();
        }
        try {
            return project(
                    label,
                    selected(resolver.invoke(PRE_SELECTION, entry), resolver),
                    selected(resolver.invoke(POST_SELECTION, entry), resolver));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Optional<HistoryEntryDetail> project(
            final String label,
            final Map<HistoryTarget, Set<Integer>> before,
            final Map<HistoryTarget, Set<Integer>> after) {
        if (before == null || after == null) return Optional.empty();
        final Set<HistoryTarget> union = new LinkedHashSet<>(after.keySet());
        union.addAll(before.keySet());
        if (union.size() > MAX_TARGETS) return Optional.empty();
        final List<HistoryTarget> targets = new ArrayList<>();
        final List<HistoryChange> changes = new ArrayList<>();
        for (final HistoryTarget target : union) {
            final Set<Integer> oldPoints = before.getOrDefault(target, Set.of());
            final Set<Integer> newPoints = after.getOrDefault(target, Set.of());
            final boolean verticesChanged = !oldPoints.equals(newPoints);
            final boolean meshChanged = before.containsKey(target) != after.containsKey(target);
            if (!verticesChanged && !meshChanged) continue;
            final int targetIndex = targets.size();
            targets.add(target);
            changes.add(new HistoryChange(
                    HistoryChange.Operation.SET,
                    Optional.of(targetIndex),
                    Optional.of(verticesChanged ? VERTEX_SELECTION : OBJECT_SELECTION),
                    Optional.of(
                            verticesChanged
                                    ? Integer.toString(oldPoints.size())
                                    : Boolean.toString(before.containsKey(target))),
                    Optional.of(
                            verticesChanged
                                    ? Integer.toString(newPoints.size())
                                    : Boolean.toString(after.containsKey(target))),
                    new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
        }
        return targets.isEmpty()
                ? Optional.empty()
                : Optional.of(new HistoryEntryDetail(
                        label,
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.hostUnattributed(),
                        targets,
                        changes,
                        Optional.empty(),
                        Optional.empty()));
    }

    private static Map<HistoryTarget, Set<Integer>> selected(final Object raw, final VerifiedMemberResolver resolver) {
        if (!(raw instanceof List<?> snapshots) || snapshots.size() > MAX_TARGETS) return null;
        final Map<HistoryTarget, Set<Integer>> result = new LinkedHashMap<>();
        int remainingPoints = MAX_POINTS;
        for (final Object saved : snapshots) {
            if (!resolver.isExactInstance(SNAPSHOT_CLASS, saved)) continue;
            if (!(resolver.readField(SNAPSHOT_COPY, saved) instanceof List<?> entries)
                    || entries.size() > MAX_TARGETS) {
                return null;
            }
            for (final Object selected : entries) {
                if (!resolver.isInstance(ART_MESH_SELECTION_CLASS, selected)) continue;
                if (result.size() >= MAX_TARGETS) return null;
                final var target = ModelTargetProjection.resolve(resolver, resolver.invoke(SELECTION_SOURCE, selected))
                        .filter(mesh -> mesh.id().isPresent());
                if (target.isEmpty()) return null;
                final Set<Integer> indexes = indexes(selected, remainingPoints, resolver);
                if (indexes == null) return null;
                remainingPoints -= indexes.size();
                result.put(target.orElseThrow(), indexes);
            }
        }
        return result;
    }

    private static Set<Integer> indexes(
            final Object selection, final int limit, final VerifiedMemberResolver resolver) {
        final Object pointSelector = resolver.invoke(SELECTION_POINT_SELECTOR, selection);
        if (pointSelector == null) return null;
        if (!(resolver.invoke(POINT_SELECTOR_POINTS, pointSelector) instanceof List<?> selected)
                || selected.size() > limit) {
            return null;
        }
        final Set<Integer> result = new HashSet<>();
        for (final Object point : selected) {
            if (!resolver.isInstance(MESH_POINT_CLASS, point)) return null;
            final Object index = resolver.invoke(MESH_POINT_INDEX, point);
            if (!(index instanceof Integer value)) return null;
            result.add(value);
        }
        return result;
    }
}

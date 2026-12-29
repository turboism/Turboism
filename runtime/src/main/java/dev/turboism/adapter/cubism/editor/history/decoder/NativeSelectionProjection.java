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
    private static final String MESH_SELECTION_CLASS = "cubism.editor-history.semantic.art-mesh-selection.class";
    private static final String MESH_SELECTION_SOURCE = "cubism.editor-history.semantic.art-mesh-selection.source";
    private static final String MESH_SELECTION_POINT_SELECTOR =
            "cubism.editor-history.semantic.art-mesh-selection.point-selector";
    private static final String SELECTED_POINTS = "cubism.editor-model.point-selector.selected-points";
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
            return HistoryDecoderCallSites.withHandles(
                    resolver,
                    handles -> project(
                            label,
                            selected(handles.entryPreSelection().invoke(entry), resolver, handles),
                            selected(handles.entryPostSelection().invoke(entry), resolver, handles)));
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

    private static Map<HistoryTarget, Set<Integer>> selected(
            final Object raw, final VerifiedMemberResolver resolver, final HistoryDecoderCallSites handles) {
        if (!(raw instanceof List<?> snapshots) || snapshots.size() > MAX_TARGETS) return null;
        final Map<HistoryTarget, Set<Integer>> result = new LinkedHashMap<>();
        int remainingPoints = MAX_POINTS;
        for (final Object saved : snapshots) {
            if (!handles.isExactClass(SNAPSHOT_CLASS, saved)) continue;
            if (!(handles.selectionSnapshotCopyField().read(saved) instanceof List<?> entries)
                    || entries.size() > MAX_TARGETS) {
                return null;
            }
            for (final Object selected : entries) {
                if (!handles.artMeshSelectionClass().isInstance(selected)) continue;
                if (result.size() >= MAX_TARGETS) return null;
                final var target = ModelTargetProjection.resolve(
                                resolver, handles.artMeshSelectionSource().invoke(selected))
                        .filter(mesh -> mesh.id().isPresent());
                if (target.isEmpty()) return null;
                final Set<Integer> indexes = indexes(handles, selected, remainingPoints);
                if (indexes == null) return null;
                remainingPoints -= indexes.size();
                result.put(target.orElseThrow(), indexes);
            }
        }
        return result;
    }

    private static Set<Integer> indexes(
            final HistoryDecoderCallSites handles, final Object selection, final int limit) {
        final Object selector = handles.artMeshSelectionPointSelector().invoke(selection);
        if (selector == null) return null;
        if (!(handles.pointSelectorSelectedPoints().invoke(selector) instanceof List<?> selected)
                || selected.size() > limit) {
            return null;
        }
        final Set<Integer> result = new HashSet<>();
        for (final Object point : selected) {
            if (!handles.modelingMeshPointClass().isInstance(point)) return null;
            result.add((Integer) handles.modelingMeshPointIndex().invoke(point));
        }
        return result;
    }
}

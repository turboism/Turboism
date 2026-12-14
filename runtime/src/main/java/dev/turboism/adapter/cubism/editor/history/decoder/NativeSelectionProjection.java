package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String SNAPSHOT = hostSymbol("snapshotClass");

    private static final String UNDO = "com.live2d.undo.ACUndoable";
    private static final String MESH_SELECTION = "com.live2d.cubism.doc.model.drawable.artMesh.ArtMeshSelection";
    private static final String MESH_POINT = "com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRef";
    private static final String POINT_SELECTOR = "com.live2d.doc.selection.PointSelector";
    private static final String PRE_SELECTION = "getPreSelectionState";
    private static final String POST_SELECTION = "getPostSelectionState";
    private static final String SNAPSHOT_COPY_FIELD = hostSymbol("snapshotCopyField");
    private static final String SOURCE = "getSource";
    private static final String GET_POINT_SELECTOR = "getPointSelector";
    private static final String GET_POINTS = "getSelectedPoints";
    private static final String POINT_INDEX = hostSymbol("pointIndex");
    private static final String OBJECT_SELECTION = "selection";
    private static final String VERTEX_SELECTION = "vertexSelection";
    private static final int MAX_TARGETS = 64;
    private static final int MAX_POINTS = 16_384;
    private static final ClassValue<Access> ACCESS = new ClassValue<>() {
        @Override
        protected Access computeValue(final Class<?> entryType) {
            return Access.forLoader(entryType.getClassLoader());
        }
    };

    private NativeSelectionProjection() {}

    /** Projects the ArtMeshes whose stored object or vertex selection changed. */
    static Optional<HistoryEntryDetail> decode(
            final VerifiedMemberResolver resolver, final Object entry, final String label) {
        if (entry.getClass().getClassLoader() != resolver.hostClassLoader()) return Optional.empty();
        try {
            final Access access = ACCESS.get(entry.getClass());
            if (access == null) return Optional.empty();
            return project(
                    label,
                    access.selected(access.pre().invoke(entry), resolver),
                    access.selected(access.post().invoke(entry), resolver));
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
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

    private record Access(
            Class<?> snapshot,
            Field selectionCopy,
            Class<?> meshSelection,
            Class<?> meshPoint,
            Method pre,
            Method post,
            Method source,
            Method pointSelector,
            Method points,
            Method index) {

        static Access forLoader(final ClassLoader loader) {
            if (loader == null) return null;
            try {
                final Class<?> snapshot = hostType(loader, SNAPSHOT);
                final Class<?> undo = hostType(loader, UNDO);
                final Class<?> selection = hostType(loader, MESH_SELECTION);
                final Class<?> point = hostType(loader, MESH_POINT);
                final Class<?> pointSelectorType = hostType(loader, POINT_SELECTOR);
                final Field copy = snapshot.getDeclaredField(SNAPSHOT_COPY_FIELD);
                if (!List.class.isAssignableFrom(copy.getType())) return null;
                final Method pre = undo.getMethod(PRE_SELECTION);
                final Method post = undo.getMethod(POST_SELECTION);
                final Method source = selection.getMethod(SOURCE);
                final Method pointSelector = selection.getMethod(GET_POINT_SELECTOR);
                final Method points = pointSelectorType.getMethod(GET_POINTS);
                final Method index = point.getMethod(POINT_INDEX);
                if (pre.getReturnType() == void.class
                        || post.getReturnType() == void.class
                        || source.getReturnType() == void.class
                        || pointSelector.getReturnType() == void.class
                        || !List.class.isAssignableFrom(points.getReturnType())
                        || (index.getReturnType() != int.class && index.getReturnType() != Integer.class)) {
                    return null;
                }
                return new Access(
                        snapshot,
                        ReflectAccess.open(copy),
                        selection,
                        point,
                        pre,
                        post,
                        source,
                        pointSelector,
                        points,
                        index);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
                return null;
            }
        }

        private static Class<?> hostType(final ClassLoader loader, final String name) throws ClassNotFoundException {
            final Class<?> type = loader.loadClass(name);
            if (type.getClassLoader() != loader) {
                throw new ClassNotFoundException(name);
            }
            return type;
        }

        Map<HistoryTarget, Set<Integer>> selected(final Object raw, final VerifiedMemberResolver resolver)
                throws ReflectiveOperationException {
            if (!(raw instanceof List<?> snapshots) || snapshots.size() > MAX_TARGETS) return null;
            final Map<HistoryTarget, Set<Integer>> result = new LinkedHashMap<>();
            int remainingPoints = MAX_POINTS;
            for (final Object saved : snapshots) {
                if (saved == null || saved.getClass() != snapshot) continue;
                if (!(selectionCopy.get(saved) instanceof List<?> entries) || entries.size() > MAX_TARGETS) return null;
                for (final Object selected : entries) {
                    if (!meshSelection.isInstance(selected)) continue;
                    if (result.size() >= MAX_TARGETS) return null;
                    final var target = ModelTargetProjection.resolve(resolver, source.invoke(selected))
                            .filter(mesh -> mesh.id().isPresent());
                    if (target.isEmpty()) return null;
                    final Set<Integer> indexes = indexes(selected, remainingPoints);
                    if (indexes == null) return null;
                    remainingPoints -= indexes.size();
                    result.put(target.orElseThrow(), indexes);
                }
            }
            return result;
        }

        private Set<Integer> indexes(final Object selection, final int limit) throws ReflectiveOperationException {
            if (!(points.invoke(pointSelector.invoke(selection)) instanceof List<?> selected)
                    || selected.size() > limit) return null;
            final Set<Integer> result = new HashSet<>();
            for (final Object point : selected) {
                if (!meshPoint.isInstance(point)) return null;
                result.add((Integer) index.invoke(point));
            }
            return result;
        }
    }
}

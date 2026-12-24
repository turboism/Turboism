package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDomainCatalog;
import dev.turboism.adapter.cubism.editor.history.decoder.SemanticHistoryOperationCatalog;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Structural mapping from an exactly decoded native history entry to a semantic operation.
 *
 * <p>The mapping reads only the typed facts the decoder established. It never reads a native edit
 * name: names are localizable labels, so a name-based mapping would silently misclassify on a
 * localized host and would attribute identities the entry does not prove.</p>
 *
 * <p>Which facts select an operation is decided by what the entry proves, not by how the host
 * happens to describe it:</p>
 * <ul>
 *   <li>a decoded direct-hierarchy relation proves a parent change, and the moved object is its
 *       subject whatever its admitted type is;</li>
 *   <li>single-target and uniform grouped property changes map structurally by target type and
 *       admitted property channel (splitting opacity, draw order, colour, visibility, lock, name,
 *       parameter value, geometry, deformer grid/form, and document selection);</li>
 *   <li>proven whole-object {@code MOVE} changes map to drawable or deformer moves;</li>
 *   <li>mixed or unmapped entries stay the conservative generic editor command.</li>
 * </ul>
 */
public final class NativeHistoryOperations {

    private NativeHistoryOperations() {}

    /**
     * Resolves the semantic operation and subject one decoded native entry proves.
     *
     * @param detail the decoded entry detail, or {@code null} when the entry could not be decoded
     * @return the proven operation and subject, or the conservative fallback when the entry does
     *     not establish an exact fact
     */
    public static Resolution resolve(final HistoryEntryDetail detail) {
        if (detail == null) return Resolution.fallback();
        final Optional<Resolution> leaf = resolveLeaf(detail);
        if (leaf.isPresent()) {
            return leaf.orElseThrow();
        }
        if (detail.group().isPresent()) {
            final Optional<Resolution> grouped =
                    resolveAcrossGroup(detail.group().orElseThrow());
            if (grouped.isPresent()) {
                return grouped.orElseThrow();
            }
        }
        return Resolution.fallback();
    }

    /**
     * Maps a single non-group leaf detail to the semantic operation it proves.
     */
    private static Optional<Resolution> resolveLeaf(final HistoryEntryDetail detail) {
        final Optional<HistoryRelationChange> relation = relationOf(detail);
        if (relation.isPresent()) {
            final HistoryRelationChange value = relation.orElseThrow();
            return Optional.of(new Resolution(
                    value.after().state() == HistoryRelationChange.State.TARGET
                            ? CubismOperation.SET_HIERARCHY_PARENT
                            : CubismOperation.DETACH_HIERARCHY_PARENT,
                    subjectOf(detail)));
        }
        if (isMoveOnly(detail)) {
            return moveOperation(detail).map(operation -> new Resolution(operation, subjectOf(detail)));
        }
        if (detail.targets().size() != 1 || detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final String targetType = detail.targets().get(0).type();
        CubismOperation resolved = null;
        for (final HistoryChange change : detail.changes()) {
            final Optional<CubismOperation> next = propertyOperation(targetType, change);
            if (next.isEmpty()) {
                return Optional.empty();
            }
            resolved = combineOperations(resolved, next.orElseThrow());
            if (resolved == null) {
                return Optional.empty();
            }
        }
        if (resolved == null) {
            return Optional.empty();
        }
        return Optional.of(new Resolution(resolved, subjectOf(detail)));
    }

    /**
     * Maps a group whose every leaf proves a uniform operation.
     *
     * <p>The host commits one operator action as a group: a colour, opacity, or canvas drag edit
     * arrives as {@code GroupUndo[GroupUndo[SimpleUndo x keyform]]}, so the facts live on the
     * children while the group carries none of its own. A group is only accepted when it is
     * provably complete (not truncated) and every leaf resolves to the same operation (or
     * compatible rotation-deformer form channels). When all leaves share one non-empty subject,
     * that subject is preserved; when leaves span multiple distinct targets of the same operation,
     * the operation is preserved with an empty subject.</p>
     */
    private static Optional<Resolution> resolveAcrossGroup(final HistoryGroup group) {
        final List<HistoryEntryDetail> leaves = new ArrayList<>();
        if (!flatten(group, leaves, 0) || leaves.isEmpty()) {
            return Optional.empty();
        }
        CubismOperation combined = null;
        Optional<String> sharedSubject = null;
        boolean sameSubject = true;
        for (final HistoryEntryDetail leaf : leaves) {
            final Optional<Resolution> resolution = resolveLeaf(leaf);
            if (resolution.isEmpty()) {
                return Optional.empty();
            }
            final Resolution value = resolution.orElseThrow();
            combined = combineOperations(combined, value.operation());
            if (combined == null) {
                return Optional.empty();
            }
            if (sharedSubject == null) {
                sharedSubject = value.subjectId();
            } else if (!sharedSubject.equals(value.subjectId())) {
                sameSubject = false;
            }
        }
        if (combined == null) {
            return Optional.empty();
        }
        if (combined == CubismOperation.CHANGE_SELECTION) {
            return Optional.of(new Resolution(combined, sameSubject ? sharedSubject : Optional.empty()));
        }
        if (!sameSubject || sharedSubject == null || sharedSubject.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Resolution(combined, sharedSubject));
    }

    /**
     * Combines two proven operations within one leaf or uniform group.
     *
     * <p>Identical operations stay unchanged. Combining a rotation deformer's {@code angle} with
     * any other rotation-deformer form field ({@code origin}, {@code scale}, {@code reflectX},
     * {@code reflectY}) promotes to {@link CubismOperation#REPLACE_ROTATION_DEFORMER_FORM}. Any
     * other mismatch returns {@code null} so the entry stays generic.</p>
     */
    private static CubismOperation combineOperations(final CubismOperation current, final CubismOperation next) {
        if (current == null || current == next) {
            return next;
        }
        if ((current == CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE
                        && next == CubismOperation.REPLACE_ROTATION_DEFORMER_FORM)
                || (current == CubismOperation.REPLACE_ROTATION_DEFORMER_FORM
                        && next == CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE)) {
            return CubismOperation.REPLACE_ROTATION_DEFORMER_FORM;
        }
        return null;
    }

    /**
     * Maps a proven move to the operation of its target's family.
     */
    private static Optional<CubismOperation> moveOperation(final HistoryEntryDetail detail) {
        final String targetType = detail.targets().get(0).type();
        return switch (targetType) {
            case "ART_MESH", "ART_PATH" -> Optional.of(CubismOperation.MOVE_DRAWABLE);
            case "WARP_DEFORMER", "ROTATION_DEFORMER" -> Optional.of(CubismOperation.MOVE_DEFORMER);
            default -> Optional.empty();
        };
    }

    /**
     * Maps one admitted property change on a single target type to its semantic operation.
     */
    private static Optional<CubismOperation> propertyOperation(final String targetType, final HistoryChange change) {
        if (change.operation() != HistoryChange.Operation.SET
                || change.relation().isPresent()
                || change.property().isEmpty()) {
            return Optional.empty();
        }
        final String property = change.property().orElseThrow();
        if (SemanticHistoryOperationCatalog.descriptor(targetType, property).isEmpty()) {
            return Optional.empty();
        }
        if (SemanticHistoryOperationCatalog.isColorChannel(targetType, property)) {
            return "ART_MESH".equals(targetType) ? Optional.of(CubismOperation.SET_DRAWABLE_COLOR) : Optional.empty();
        }
        if (SemanticHistoryOperationCatalog.isOpacityChannel(targetType, property)) {
            return switch (targetType) {
                case "ART_MESH" -> Optional.of(CubismOperation.SET_DRAWABLE_OPACITY);
                case "ART_PATH" -> Optional.of(CubismOperation.SET_ART_PATH_OPACITY);
                case "WARP_DEFORMER", "ROTATION_DEFORMER" -> Optional.of(CubismOperation.SET_DEFORMER_OPACITY);
                case "PART" -> Optional.of(CubismOperation.SET_PART_OPACITY);
                default -> Optional.empty();
            };
        }
        if (SemanticHistoryOperationCatalog.isDrawOrderChannel(targetType, property)) {
            return "ART_PATH".equals(targetType)
                    ? Optional.of(CubismOperation.SET_ART_PATH_DRAW_ORDER)
                    : Optional.of(CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER);
        }
        return switch (targetType) {
            case "ART_MESH" ->
                switch (property) {
                    case "visible" -> Optional.of(CubismOperation.SET_DRAWABLE_VISIBLE);
                    case "locked" -> Optional.of(CubismOperation.SET_DRAWABLE_LOCKED);
                    case "culling", "invertClippingMask" -> Optional.of(CubismOperation.UPDATE_DRAWABLE_PROPERTIES);
                    case "vertexPositions" -> Optional.of(CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS);
                    case "meshTopology" -> Optional.of(CubismOperation.REPLACE_DRAWABLE_GEOMETRY);
                    case "keyforms" -> Optional.of(CubismOperation.BIND_PARAMETER);
                    default -> Optional.empty();
                };
            case "ART_PATH" ->
                switch (property) {
                    case "name" -> Optional.of(CubismOperation.SET_ART_PATH_NAME);
                    case "id" -> Optional.of(CubismOperation.SET_ART_PATH_ID);
                    case "visible" -> Optional.of(CubismOperation.SET_ART_PATH_VISIBLE);
                    case "locked" -> Optional.of(CubismOperation.SET_ART_PATH_LOCKED);
                    case "brushGuid" -> Optional.of(CubismOperation.SET_ART_PATH_BRUSH_GUID);
                    case "curveType" -> Optional.of(CubismOperation.SET_ART_PATH_CURVE_TYPE);
                    case "controlPointPositions" -> Optional.of(CubismOperation.SET_ART_PATH_CONTROL_POINTS);
                    case "keyforms" -> Optional.of(CubismOperation.BIND_PARAMETER);
                    default -> Optional.empty();
                };
            case "WARP_DEFORMER" ->
                switch (property) {
                    case "visible" -> Optional.of(CubismOperation.SET_DEFORMER_VISIBLE);
                    case "locked" -> Optional.of(CubismOperation.SET_DEFORMER_LOCKED);
                    case "controlPointPositions", "col", "row" ->
                        Optional.of(CubismOperation.REPLACE_WARP_DEFORMER_GRID);
                    case "keyforms" -> Optional.of(CubismOperation.BIND_PARAMETER);
                    default -> Optional.empty();
                };
            case "ROTATION_DEFORMER" ->
                switch (property) {
                    case "visible" -> Optional.of(CubismOperation.SET_DEFORMER_VISIBLE);
                    case "locked" -> Optional.of(CubismOperation.SET_DEFORMER_LOCKED);
                    case "angle" -> Optional.of(CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE);
                    case "origin", "scale", "reflectX", "reflectY" ->
                        Optional.of(CubismOperation.REPLACE_ROTATION_DEFORMER_FORM);
                    case "keyforms" -> Optional.of(CubismOperation.BIND_PARAMETER);
                    default -> Optional.empty();
                };
            case "PART" ->
                switch (property) {
                    case "name" -> Optional.of(CubismOperation.SET_PART_NAME);
                    case "keyforms" -> Optional.of(CubismOperation.BIND_PARAMETER);
                    default -> Optional.empty();
                };
            case "GLUE" ->
                switch (property) {
                    case "intensity", "drawableA", "drawableB" -> Optional.of(CubismOperation.UPDATE_GLUE_PROPERTIES);
                    case "keyforms" -> Optional.of(CubismOperation.BIND_PARAMETER);
                    default -> Optional.empty();
                };
            case "PARAMETER" ->
                "value".equals(property) ? Optional.of(CubismOperation.SET_PARAMETER_VALUE) : Optional.empty();
            case "PARAMETER_GROUP" ->
                "labelColor".equals(property)
                        ? Optional.of(CubismOperation.SET_PARAMETER_GROUP_LABEL_COLOR)
                        : Optional.empty();
            case "DOCUMENT" ->
                "selection".equals(property) ? Optional.of(CubismOperation.CHANGE_SELECTION) : Optional.empty();
            default -> NativeHistoryDomainCatalog.instance().operationFor(targetType, property);
        };
    }

    /**
     * Collects a group's leaves, refusing any shape that is not fully projected.
     *
     * <p>A truncated group has children this projection never saw, so "every leaf proves the same
     * fact" cannot be established from what is here.</p>
     */
    private static boolean flatten(final HistoryGroup group, final List<HistoryEntryDetail> leaves, final int depth) {
        if (group.truncated() || group.children().isEmpty() || depth > MAX_GROUP_DEPTH) {
            return false;
        }
        if (leaves.size() + group.children().size() > MAX_GROUP_LEAVES) return false;
        for (final HistoryEntryDetail child : group.children()) {
            if (child.group().isPresent()) {
                if (!flatten(child.group().orElseThrow(), leaves, depth + 1)) return false;
            } else {
                leaves.add(child);
            }
        }
        return true;
    }

    /**
     * Bounds on the group walk.
     *
     * <p>The decoder already bounds the projected tree, so these are a second guard against a
     * detail that was built some other way.</p>
     */
    private static final int MAX_GROUP_DEPTH = 8;

    private static final int MAX_GROUP_LEAVES = 128;

    private static Optional<HistoryRelationChange> relationOf(final HistoryEntryDetail detail) {
        if (detail.changes().size() != 1) return Optional.empty();
        final HistoryChange change = detail.changes().get(0);
        if (change.operation() != HistoryChange.Operation.SET) return Optional.empty();
        return change.relation();
    }

    /**
     * Calculates whether every change is a proven translation of the same target.
     *
     * <p>A MOVE is only emitted when the decoder proved a uniform delta, so this predicate reads
     * the decoder's proof rather than re-deriving it.</p>
     */
    private static boolean isMoveOnly(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1 || detail.changes().isEmpty()) return false;
        return detail.changes().stream()
                .allMatch(change -> change.operation() == HistoryChange.Operation.MOVE
                        && change.relation().isEmpty());
    }

    /**
     * Reads the subject of a fact about exactly one object.
     *
     * <p>Any admitted target type may be a subject: a Part drag moves a Part, and restricting the
     * subject to deformers would leave those events pointing at nothing.</p>
     */
    private static Optional<String> subjectOf(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1) return Optional.empty();
        final HistoryTarget target = detail.targets().get(0);
        return target.id();
    }

    /** The proven operation together with the object it applies to. */
    public record Resolution(CubismOperation operation, Optional<String> subjectId) {

        public Resolution {
            operation = Objects.requireNonNull(operation, "operation");
            subjectId = Objects.requireNonNull(subjectId, "subjectId");
        }

        /** The conservative identity used when an entry proves no exact fact. */
        static Resolution fallback() {
            return new Resolution(CubismOperation.EXECUTE_EDITOR_COMMAND, Optional.empty());
        }
    }
}

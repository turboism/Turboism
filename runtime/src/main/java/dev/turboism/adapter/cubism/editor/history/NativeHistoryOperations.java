package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.SemanticHistoryOperationCatalog;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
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
 *   <li>an entry whose every change belongs to one admitted catalog channel proves the exact
 *       semantic operation for that target family and channel — keeping colour, opacity, draw
 *       order, visibility, lock, name, geometry, parameter value, and selection separate;</li>
 *   <li>multi-fact, multi-subject, truncated, or unmapped entries stay the conservative generic
 *       editor command.</li>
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
        final Optional<Resolution> direct = resolveLeaf(detail);
        if (direct.isPresent()) {
            return direct.orElseThrow();
        }
        if (detail.group().isPresent()) {
            final Optional<Resolution> grouped = resolveGroup(detail.group().orElseThrow());
            if (grouped.isPresent()) {
                return grouped.orElseThrow();
            }
        }
        return Resolution.fallback();
    }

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
            return Optional.of(new Resolution(moveOperation(detail), subjectOf(detail)));
        }
        if (isAppearanceOnly(detail)) {
            final CubismOperation operation = appearanceOperation(detail);
            if (operation != CubismOperation.EXECUTE_EDITOR_COMMAND) {
                return Optional.of(new Resolution(operation, subjectOf(detail)));
            }
            return Optional.empty();
        }
        return resolveCatalogedPropertyChanges(detail);
    }

    /**
     * Maps a group whose every leaf proves one uniform semantic fact on the same subject.
     *
     * <p>The host commits one operator action as a group (for example
     * {@code GroupUndo[GroupUndo[SimpleUndo x keyform]]}), so the facts live on the children while
     * the group carries none of its own. A group is only accepted when it is provably complete and
     * uniform: an unprojected or truncated child, a mixed-channel leaf, or two leaves naming
     * different objects all describe more than one fact and stay generic.</p>
     */
    private static Optional<Resolution> resolveGroup(final HistoryGroup group) {
        final List<HistoryEntryDetail> leaves = new ArrayList<>();
        if (!flatten(group, leaves, 0) || leaves.isEmpty()) {
            return Optional.empty();
        }
        final Optional<Resolution> first = resolveLeaf(leaves.get(0));
        if (first.isEmpty()) {
            return Optional.empty();
        }
        final Resolution baseline = first.orElseThrow();
        final boolean documentScoped = baseline.operation() == CubismOperation.CHANGE_SELECTION;
        if (!documentScoped && baseline.subjectId().isEmpty()) {
            return Optional.empty();
        }
        for (int i = 1; i < leaves.size(); i++) {
            final Optional<Resolution> next = resolveLeaf(leaves.get(i));
            if (next.isEmpty()) {
                return Optional.empty();
            }
            final Resolution candidate = next.orElseThrow();
            if (candidate.operation() != baseline.operation()
                    || !candidate.subjectId().equals(baseline.subjectId())) {
                return Optional.empty();
            }
        }
        final CubismOperation operation =
                leaves.size() > 1 ? groupedBatchOperation(baseline.operation()) : baseline.operation();
        return Optional.of(new Resolution(operation, baseline.subjectId()));
    }

    private static CubismOperation groupedBatchOperation(final CubismOperation leafOperation) {
        return switch (leafOperation) {
            case SET_DRAWABLE_KEYFORM_POSITIONS -> CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS_BATCH;
            case REPLACE_WARP_DEFORMER_GRID -> CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH;
            case REPLACE_ROTATION_DEFORMER_FORM -> CubismOperation.SET_ROTATION_KEYFORM_FORMS_BATCH;
            default -> leafOperation;
        };
    }

    /**
     * Maps a proven move to the operation of its target's family.
     */
    private static CubismOperation moveOperation(final HistoryEntryDetail detail) {
        return "ART_MESH".equals(detail.targets().get(0).type())
                ? CubismOperation.MOVE_DRAWABLE
                : CubismOperation.MOVE_DEFORMER;
    }

    /**
     * Maps an admitted appearance change to the exact operation of its target family and channel.
     *
     * <p>{@code ART_MESH} opacity maps to {@link CubismOperation#SET_DRAWABLE_OPACITY},
     * {@code drawOrder} maps to {@link CubismOperation#SET_DRAWABLE_KEYFORM_DRAW_ORDER}, and only
     * {@code multiplyColor}/{@code screenColor} map to {@link CubismOperation#SET_DRAWABLE_COLOR}.
     * Mixed appearance channels (for example opacity together with colour) stay generic.</p>
     */
    private static CubismOperation appearanceOperation(final HistoryEntryDetail detail) {
        final String targetType = detail.targets().get(0).type();
        final boolean allColor = detail.changes().stream()
                .allMatch(change -> change.property()
                        .filter(property -> SemanticHistoryOperationCatalog.isColorChannel(targetType, property))
                        .isPresent());
        final boolean allOpacity = detail.changes().stream()
                .allMatch(change -> change.property()
                        .filter(property -> SemanticHistoryOperationCatalog.isOpacityChannel(targetType, property))
                        .isPresent());
        final boolean allDrawOrder = detail.changes().stream()
                .allMatch(change -> change.property()
                        .filter(property -> SemanticHistoryOperationCatalog.isDrawOrderChannel(targetType, property))
                        .isPresent());
        if ("ART_MESH".equals(targetType)) {
            if (allColor) return CubismOperation.SET_DRAWABLE_COLOR;
            if (allOpacity) return CubismOperation.SET_DRAWABLE_OPACITY;
            if (allDrawOrder) return CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER;
            return CubismOperation.EXECUTE_EDITOR_COMMAND;
        }
        if ("WARP_DEFORMER".equals(targetType) || "ROTATION_DEFORMER".equals(targetType)) {
            return allOpacity ? CubismOperation.SET_DEFORMER_OPACITY : CubismOperation.EXECUTE_EDITOR_COMMAND;
        }
        if ("PART".equals(targetType)) {
            return allOpacity ? CubismOperation.SET_PART_OPACITY : CubismOperation.EXECUTE_EDITOR_COMMAND;
        }
        return CubismOperation.EXECUTE_EDITOR_COMMAND;
    }

    /**
     * Resolves non-appearance cataloged property channels (object-scoped, form-scoped geometry/form,
     * parameter value, and document selection) when every change in the entry proves the same
     * operation on the same target.
     */
    private static Optional<Resolution> resolveCatalogedPropertyChanges(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1 || detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final String targetType = detail.targets().get(0).type();
        CubismOperation resolved = null;
        for (final HistoryChange change : detail.changes()) {
            if (change.operation() != HistoryChange.Operation.SET
                    || change.relation().isPresent()
                    || change.property().isEmpty()) {
                return Optional.empty();
            }
            final String property = change.property().orElseThrow();
            if (SemanticHistoryOperationCatalog.descriptor(targetType, property).isEmpty()) {
                return Optional.empty();
            }
            final CubismOperation candidate = propertyOperation(targetType, property, change.context());
            if (candidate == null) {
                return Optional.empty();
            }
            if (resolved == null) {
                resolved = candidate;
            } else if (resolved != candidate) {
                return Optional.empty();
            }
        }
        if (resolved == null) {
            return Optional.empty();
        }
        final Optional<String> subject =
                resolved == CubismOperation.CHANGE_SELECTION ? Optional.empty() : subjectOf(detail);
        return Optional.of(new Resolution(resolved, subject));
    }

    private static CubismOperation propertyOperation(
            final String targetType, final String property, final HistoryEditContext context) {
        return switch (targetType) {
            case "ART_MESH" ->
                switch (property) {
                    case "visible" -> CubismOperation.SET_DRAWABLE_VISIBLE;
                    case "locked" -> CubismOperation.SET_DRAWABLE_LOCKED;
                    case "vertexPositions" -> CubismOperation.SET_DRAWABLE_KEYFORM_POSITIONS;
                    case "meshTopology" -> CubismOperation.REPLACE_DRAWABLE_GEOMETRY;
                    default -> null;
                };
            case "WARP_DEFORMER" ->
                switch (property) {
                    case "visible" -> CubismOperation.SET_DEFORMER_VISIBLE;
                    case "locked" -> CubismOperation.SET_DEFORMER_LOCKED;
                    case "col", "row" -> CubismOperation.REPLACE_WARP_DEFORMER_GRID;
                    case "controlPointPositions" ->
                        context != null && context.kind() == HistoryEditContext.Kind.KEYFORM
                                ? CubismOperation.SET_WARP_KEYFORM_POSITIONS_BATCH
                                : CubismOperation.REPLACE_WARP_DEFORMER_GRID;
                    default -> null;
                };
            case "ROTATION_DEFORMER" ->
                switch (property) {
                    case "visible" -> CubismOperation.SET_DEFORMER_VISIBLE;
                    case "locked" -> CubismOperation.SET_DEFORMER_LOCKED;
                    case "angle", "origin", "scale", "reflectX", "reflectY" ->
                        CubismOperation.REPLACE_ROTATION_DEFORMER_FORM;
                    default -> null;
                };
            case "PART" ->
                switch (property) {
                    case "name" -> CubismOperation.SET_PART_NAME;
                    default -> null;
                };
            case "PARAMETER" -> "value".equals(property) ? CubismOperation.SET_PARAMETER_VALUE : null;
            case "DOCUMENT" -> "selection".equals(property) ? CubismOperation.CHANGE_SELECTION : null;
            default -> null;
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
     * Calculates whether every change is an admitted appearance channel of the same target.
     *
     * <p>An empty change list proves nothing, and a mixed list describes more than one fact.</p>
     */
    private static boolean isAppearanceOnly(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1 || detail.changes().isEmpty()) return false;
        final String targetType = detail.targets().get(0).type();
        return detail.changes().stream().allMatch(change -> isAppearanceChange(targetType, change));
    }

    private static boolean isAppearanceChange(final String targetType, final HistoryChange change) {
        if (change.operation() != HistoryChange.Operation.SET
                || change.relation().isPresent()) {
            return false;
        }
        final Optional<String> property = change.property();
        return property.isPresent()
                && SemanticHistoryOperationCatalog.isAppearanceChannel(targetType, property.orElseThrow());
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

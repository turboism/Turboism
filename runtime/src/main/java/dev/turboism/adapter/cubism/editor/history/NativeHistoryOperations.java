package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryOperationCatalog;
import dev.turboism.adapter.cubism.editor.history.decoder.SemanticHistoryOperationCatalog;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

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
        if (detail.targets().isEmpty() || detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final Optional<Resolution> keyformGridLeaf = resolveKeyformGridLeaf(detail);
        if (keyformGridLeaf.isPresent()) {
            return keyformGridLeaf;
        }
        final List<HistoryTarget> targets = detail.targets();
        final String singleTargetType = targets.size() == 1 ? targets.get(0).type() : null;
        CubismOperation resolved = null;
        boolean promotedTextureRebind = false;
        for (final HistoryChange change : detail.changes()) {
            final String targetType;
            if (targets.size() == 1) {
                targetType = singleTargetType;
            } else {
                final Optional<Integer> idx = change.targetIndex();
                if (idx.isEmpty() || idx.orElseThrow() < 0 || idx.orElseThrow() >= targets.size()) {
                    return Optional.empty();
                }
                targetType = targets.get(idx.orElseThrow()).type();
            }
            final Optional<CubismOperation> next = changeOperation(targetType, change);
            if (next.isEmpty()) {
                return Optional.empty();
            }
            final CubismOperation nextOp = next.orElseThrow();
            final CubismOperation combined = combineOperations(resolved, nextOp, singleTargetType);
            if (combined == null) {
                return Optional.empty();
            }
            if (resolved != null && resolved != nextOp && combined == CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT) {
                promotedTextureRebind = true;
            }
            resolved = combined;
        }
        if (resolved == null || resolved == CubismOperation.EXECUTE_EDITOR_COMMAND) {
            return Optional.empty();
        }
        if (promotedTextureRebind
                && (targets.size() != 1
                        || !MODEL_IMAGE_INPUT_TARGET.equals(targets.get(0).type())
                        || detail.changes().size() != 2)) {
            return Optional.empty();
        }
        return Optional.of(new Resolution(resolved, targets.size() == 1 ? subjectOf(detail) : Optional.empty()));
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
        String sharedTargetType = null;
        boolean sameSubject = true;
        boolean sameTargetType = true;
        boolean mergedHierarchyParentWithProperties = false;
        final List<CubismOperation> leafOperations = new ArrayList<>(leaves.size());
        for (final HistoryEntryDetail leaf : leaves) {
            final Optional<Resolution> resolution = resolveLeaf(leaf);
            if (resolution.isEmpty()) {
                return Optional.empty();
            }
            final Resolution value = resolution.orElseThrow();
            final String leafTargetType = singleTargetType(leaf);
            if (sharedSubject == null) {
                sharedSubject = value.subjectId();
                sharedTargetType = leafTargetType;
            } else {
                if (!sharedSubject.equals(value.subjectId())) {
                    sameSubject = false;
                }
                if (sharedTargetType == null || !sharedTargetType.equals(leafTargetType)) {
                    sameTargetType = false;
                }
            }
            leafOperations.add(value.operation());
            final String confirmedSingleTargetType =
                    sameSubject && sameTargetType && sharedSubject.isPresent() ? sharedTargetType : null;
            final CubismOperation previous = combined;
            combined = combineOperations(previous, value.operation(), confirmedSingleTargetType);
            if (combined == null) {
                return Optional.empty();
            }
            if (previous != null
                    && previous != value.operation()
                    && (isHierarchyParentOperation(previous) || isHierarchyParentOperation(value.operation()))) {
                mergedHierarchyParentWithProperties = true;
            }
        }
        if (combined == null) {
            return Optional.empty();
        }
        if (mergedHierarchyParentWithProperties
                && (!sameSubject || !sameTargetType || sharedSubject == null || sharedSubject.isEmpty())) {
            return Optional.empty();
        }
        if (combined == CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT && !isSingleTextureInputRebind(leaves)) {
            return Optional.empty();
        }
        final Optional<String> resolvedSubject =
                sameSubject && sharedSubject != null ? sharedSubject : Optional.empty();
        if (combined == CubismOperation.UPDATE_BLEND_SHAPE_BINDING && resolvedSubject.isPresent()) {
            final Optional<CubismOperation> preservedMorphCreation =
                    preserveSingleSubjectMorphCreation(leaves, leafOperations);
            if (preservedMorphCreation.isPresent()) {
                return Optional.of(new Resolution(preservedMorphCreation.orElseThrow(), resolvedSubject));
            }
        }
        return Optional.of(new Resolution(combined, resolvedSubject));
    }

    /**
     * Combines two proven operations within one leaf or uniform group, allowing
     * {@link CubismOperation#SET_HIERARCHY_PARENT} or {@link CubismOperation#DETACH_HIERARCHY_PARENT}
     * to fold into the matching ordinary property update operation only when
     * {@code confirmedSingleTargetType} proves all combined edits target the same single object
     * type (and, for groups, the same single subject).
     */
    private static CubismOperation combineOperations(
            final CubismOperation current, final CubismOperation next, final String confirmedSingleTargetType) {
        final CubismOperation direct = combineOperations(current, next);
        if (direct != null) {
            return direct;
        }
        if (confirmedSingleTargetType == null) {
            return null;
        }
        final CubismOperation propertyUpdate = propertyUpdateOperationForTargetType(confirmedSingleTargetType);
        if (propertyUpdate != null
                && (matchesPair(current, next, CubismOperation.SET_HIERARCHY_PARENT, propertyUpdate)
                        || matchesPair(current, next, CubismOperation.DETACH_HIERARCHY_PARENT, propertyUpdate))) {
            return propertyUpdate;
        }
        return null;
    }

    private static boolean isHierarchyParentOperation(final CubismOperation operation) {
        return operation == CubismOperation.SET_HIERARCHY_PARENT
                || operation == CubismOperation.DETACH_HIERARCHY_PARENT;
    }

    private static String singleTargetType(final HistoryEntryDetail detail) {
        return detail.targets().size() == 1 ? detail.targets().get(0).type() : null;
    }

    private static CubismOperation propertyUpdateOperationForTargetType(final String targetType) {
        return switch (targetType) {
            case "ART_MESH", "ART_PATH" -> CubismOperation.UPDATE_DRAWABLE_PROPERTIES;
            case "ALIAS" -> CubismOperation.UPDATE_ALIAS_PROPERTIES;
            case "PART" -> CubismOperation.UPDATE_PART_PROPERTIES;
            case "GLUE" -> CubismOperation.UPDATE_GLUE_PROPERTIES;
            case "WARP_DEFORMER", "ROTATION_DEFORMER" -> CubismOperation.UPDATE_DEFORMER_PROPERTIES;
            default -> null;
        };
    }

    /**
     * Combines two proven operations within one leaf or uniform group.
     *
     * <p>Identical operations stay unchanged. Combining a rotation deformer's {@code angle} with
     * any other rotation-deformer form field ({@code origin}, {@code scale}, {@code reflectX},
     * {@code reflectY}) promotes to {@link CubismOperation#REPLACE_ROTATION_DEFORMER_FORM}.
     * Combining texture-input removal ({@link CubismOperation#UPDATE_MODEL_TEXTURES}) with
     * texture-input binding ({@link CubismOperation#BIND_MODEL_IMAGE}) promotes to
     * {@link CubismOperation#REBIND_ARTMESH_TEXTURE_INPUT}. Any other mismatch returns
     * {@code null} so the entry stays generic.</p>
     */
    private static CubismOperation combineOperations(final CubismOperation current, final CubismOperation next) {
        if (current == null || current == next) {
            return next;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE,
                CubismOperation.REPLACE_ROTATION_DEFORMER_FORM)) {
            return CubismOperation.REPLACE_ROTATION_DEFORMER_FORM;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.SET_ROTATION_DEFORMER_BASE_ANGLE,
                CubismOperation.UPDATE_DEFORMER_PROPERTIES)) {
            return CubismOperation.UPDATE_DEFORMER_PROPERTIES;
        }
        if (matchesPair(
                current, next, CubismOperation.UPDATE_PART_COMPOSITING, CubismOperation.UPDATE_PART_PROPERTIES)) {
            return CubismOperation.UPDATE_PART_PROPERTIES;
        }
        if (matchesPair(
                current, next, CubismOperation.REPLACE_CLIP_MASKS, CubismOperation.UPDATE_DRAWABLE_PROPERTIES)) {
            return CubismOperation.UPDATE_DRAWABLE_PROPERTIES;
        }
        if (matchesPair(
                current, next, CubismOperation.REPLACE_DRAWABLE_GEOMETRY, CubismOperation.UPDATE_DRAWABLE_PROPERTIES)) {
            return CubismOperation.REPLACE_DRAWABLE_GEOMETRY;
        }
        if (matchesPair(current, next, CubismOperation.REPLACE_CLIP_MASKS, CubismOperation.UPDATE_ALIAS_PROPERTIES)) {
            return CubismOperation.UPDATE_ALIAS_PROPERTIES;
        }
        if (matchesPair(
                current, next, CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, CubismOperation.UPDATE_ANIMATION_TRACK)) {
            return CubismOperation.UPDATE_ANIMATION_ATTRIBUTE;
        }
        if (PARAMETER_DEFINITION_FAMILY.contains(current) && PARAMETER_DEFINITION_FAMILY.contains(next)) {
            return CubismOperation.UPDATE_PARAMETER_DEFINITION;
        }
        if (PARAMETER_GROUP_FAMILY.contains(current) && PARAMETER_GROUP_FAMILY.contains(next)) {
            return CubismOperation.MANAGE_PARAMETER_GROUPS;
        }
        if (DEFORM_PATH_FAMILY.contains(current) && DEFORM_PATH_FAMILY.contains(next)) {
            return CubismOperation.UPDATE_DEFORM_PATH;
        }
        if ((DEFORM_PATH_FAMILY.contains(current) && next == CubismOperation.UPDATE_DEFORMER_PROPERTIES)
                || (current == CubismOperation.UPDATE_DEFORMER_PROPERTIES && DEFORM_PATH_FAMILY.contains(next))) {
            return CubismOperation.UPDATE_DEFORMER_PROPERTIES;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                CubismOperation.UPDATE_ANIMATION_SCENE)) {
            return CubismOperation.UPDATE_ANIMATION_SCENE;
        }
        if (PARAMETER_BOOKMARK_FAMILY.contains(current) && next == CubismOperation.UPDATE_ANIMATION_TRACK) {
            return current;
        }
        if (current == CubismOperation.UPDATE_ANIMATION_TRACK && PARAMETER_BOOKMARK_FAMILY.contains(next)) {
            return next;
        }
        if (matchesPair(
                        current,
                        next,
                        CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                        CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK)
                || matchesPair(
                        current,
                        next,
                        CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                        CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS)) {
            return CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK)) {
            return CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK)) {
            return CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS)) {
            return CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM)) {
            return CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM;
        }
        if (matchesPair(
                current,
                next,
                CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM)) {
            return CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM;
        }
        if (matchesPair(
                current, next, CubismOperation.CREATE_WARP_MORPH_KEYFORM, CubismOperation.SET_DEFORMER_OPACITY)) {
            return CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM;
        }
        if (matchesPair(
                current, next, CubismOperation.CREATE_ROTATION_MORPH_KEYFORM, CubismOperation.SET_DEFORMER_OPACITY)) {
            return CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM;
        }
        if (MORPH_KEYFORM_FAMILY.contains(current) && MORPH_KEYFORM_FAMILY.contains(next)) {
            return CubismOperation.UPDATE_BLEND_SHAPE_BINDING;
        }
        if ((current == CubismOperation.UPDATE_MODEL_TEXTURES && next == CubismOperation.BIND_MODEL_IMAGE)
                || (current == CubismOperation.BIND_MODEL_IMAGE && next == CubismOperation.UPDATE_MODEL_TEXTURES)) {
            return CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT;
        }
        return null;
    }

    private static final Set<CubismOperation> PARAMETER_DEFINITION_FAMILY = EnumSet.of(
            CubismOperation.UPDATE_PARAMETER_DEFINITION,
            CubismOperation.SET_PARAMETER_DESCRIPTION,
            CubismOperation.SET_PARAMETER_DECIMAL_PLACES,
            CubismOperation.COMBINE_PARAMETER,
            CubismOperation.UNCOMBINE_PARAMETER);

    private static final Set<CubismOperation> PARAMETER_GROUP_FAMILY = EnumSet.of(
            CubismOperation.MANAGE_PARAMETER_GROUPS,
            CubismOperation.SET_PARAMETER_GROUP_DESCRIPTION,
            CubismOperation.RENAME_PARAMETER_GROUP);

    private static final Set<CubismOperation> DEFORM_PATH_FAMILY = EnumSet.of(
            CubismOperation.CREATE_DEFORM_PATH, CubismOperation.UPDATE_DEFORM_PATH, CubismOperation.DELETE_DEFORM_PATH);

    private static final Set<CubismOperation> MORPH_KEYFORM_CREATION_OPERATIONS = EnumSet.of(
            CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
            CubismOperation.CREATE_WARP_MORPH_KEYFORM,
            CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
            CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
            CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM);

    private static final Set<CubismOperation> MORPH_KEYFORM_FAMILY = EnumSet.of(
            CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
            CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
            CubismOperation.CREATE_WARP_MORPH_KEYFORM,
            CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM,
            CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
            CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM,
            CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_POSITIONS,
            CubismOperation.SET_DRAWABLE_MORPH_KEYFORM_DRAW_ORDER);

    /**
     * Preserves a single-subject morph-keyform creation operation when a {@code GroupUndo} pairs
     * the form-list {@code ADD} leaf with companion {@code BLEND_SHAPE_BINDING} {@code ADD} or
     * {@code MORPH_TARGET} {@code ADD}/{@code SET baseParameterMap} leaves.
     */
    private static Optional<CubismOperation> preserveSingleSubjectMorphCreation(
            final List<HistoryEntryDetail> leaves, final List<CubismOperation> leafOperations) {
        CubismOperation creation = null;
        for (int index = 0; index < leaves.size(); index++) {
            final CubismOperation op = leafOperations.get(index);
            if (MORPH_KEYFORM_CREATION_OPERATIONS.contains(op)) {
                if (creation == null || creation == op) {
                    creation = op;
                } else if (matchesPair(
                        creation,
                        op,
                        CubismOperation.CREATE_WARP_MORPH_KEYFORM,
                        CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM)) {
                    creation = CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM;
                } else if (matchesPair(
                        creation,
                        op,
                        CubismOperation.CREATE_ROTATION_MORPH_KEYFORM,
                        CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM)) {
                    creation = CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM;
                } else {
                    return Optional.empty();
                }
            } else if (!isBlendShapeBindingCompanionLeaf(leaves.get(index))) {
                return Optional.empty();
            }
        }
        return Optional.ofNullable(creation);
    }

    private static boolean isBlendShapeBindingCompanionLeaf(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1 || detail.changes().isEmpty()) {
            return false;
        }
        final String targetType = detail.targets().get(0).type();
        if ("BLEND_SHAPE_BINDING".equals(targetType)) {
            return detail.changes().stream().allMatch(c -> c.operation() == HistoryChange.Operation.ADD);
        }
        if ("MORPH_TARGET".equals(targetType)) {
            return detail.changes().stream()
                    .allMatch(c -> c.operation() == HistoryChange.Operation.ADD
                            || (c.operation() == HistoryChange.Operation.SET
                                    && c.property()
                                            .filter("baseParameterMap"::equals)
                                            .isPresent()));
        }
        return false;
    }

    private static final Set<CubismOperation> PARAMETER_BOOKMARK_FAMILY = EnumSet.of(
            CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
            CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK,
            CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS,
            CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION,
            CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK,
            CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK,
            CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
            CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS);

    private static boolean matchesPair(
            final CubismOperation left,
            final CubismOperation right,
            final CubismOperation first,
            final CubismOperation second) {
        return (left == first && right == second) || (left == second && right == first);
    }

    /**
     * Verifies that a group promoted to {@link CubismOperation#REBIND_ARTMESH_TEXTURE_INPUT}
     * consists of exactly one {@code MODEL_IMAGE_INPUT} removal and one {@code MODEL_IMAGE_INPUT}
     * addition, or one direct {@code textureInputBinding} write. The guard prevents multi-input or
     * cross-target groups from being misclassified as a single texture-input rebind.
     */
    private static boolean isSingleTextureInputRebind(final List<HistoryEntryDetail> leaves) {
        if (leaves.size() == 1) {
            return isSingleTextureInputBinding(leaves.get(0));
        }
        if (leaves.size() != 2) {
            return false;
        }
        for (final HistoryEntryDetail leaf : leaves) {
            if (leaf.targets().size() != 1
                    || !MODEL_IMAGE_INPUT_TARGET.equals(leaf.targets().get(0).type())
                    || leaf.changes().size() != 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * Recognizes a single direct {@code textureInputBinding} write, which proves a rebind without
     * the paired texture-input removal and binding changes.
     */
    private static boolean isSingleTextureInputBinding(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1
                || !MODEL_IMAGE_INPUT_TARGET.equals(detail.targets().get(0).type())
                || detail.changes().size() != 1) {
            return false;
        }
        final HistoryChange change = detail.changes().get(0);
        return change.operation() == HistoryChange.Operation.SET
                && change.property()
                        .filter(TEXTURE_INPUT_BINDING_PROPERTY::equals)
                        .isPresent();
    }

    /**
     * Maps a proven move to the operation of its target's family.
     */
    private static Optional<CubismOperation> moveOperation(final HistoryEntryDetail detail) {
        final String targetType = detail.targets().get(0).type();
        return NativeHistoryOperationCatalog.instance().operationForMove(targetType);
    }

    /**
     * Maps one admitted property or target-level ADD/REMOVE change to its declared semantic operation.
     */
    private static Optional<CubismOperation> changeOperation(final String targetType, final HistoryChange change) {
        if (change.relation().isPresent()) {
            return Optional.empty();
        }
        final HistoryChange.Operation changeOp = change.operation();
        final HistoryEditContext.Kind contextKind = change.context().kind();
        if (changeOp == HistoryChange.Operation.ADD || changeOp == HistoryChange.Operation.REMOVE) {
            if (changeOp == HistoryChange.Operation.ADD
                    && contextKind == HistoryEditContext.Kind.MORPH_KEYFORM
                    && isOpacityMorphKeyformChange(change)) {
                if ("WARP_DEFORMER".equals(targetType)) {
                    return Optional.of(CubismOperation.CREATE_WARP_OPACITY_MORPH_KEYFORM);
                }
                if ("ROTATION_DEFORMER".equals(targetType)) {
                    return Optional.of(CubismOperation.CREATE_ROTATION_OPACITY_MORPH_KEYFORM);
                }
            }
            if (change.property().isPresent()) {
                final Optional<CubismOperation> propertyOp = NativeHistoryOperationCatalog.instance()
                        .operationForProperty(
                                targetType, changeOp, change.property().orElseThrow(), contextKind);
                if (propertyOp.isPresent()) {
                    return propertyOp;
                }
            }
            return NativeHistoryOperationCatalog.instance().operationForTarget(targetType, changeOp, contextKind);
        }
        if (changeOp != HistoryChange.Operation.SET || change.property().isEmpty()) {
            return Optional.empty();
        }
        final String property = change.property().orElseThrow();
        if (SemanticHistoryOperationCatalog.descriptor(targetType, property).isEmpty()) {
            return Optional.empty();
        }
        final Optional<CubismOperation> mapped = NativeHistoryOperationCatalog.instance()
                .operationForProperty(targetType, changeOp, property, contextKind);
        if ("keyforms".equals(property) && mapped.equals(Optional.of(CubismOperation.BIND_PARAMETER))) {
            return Optional.of(classifyKeyformsOperation(change));
        }
        if ("keyformBindings".equals(property) && mapped.equals(Optional.of(CubismOperation.BIND_PARAMETER))) {
            return Optional.of(classifyKeyformBindingsOperation(change));
        }
        if ("combined".equals(property)
                && "PARAMETER".equals(targetType)
                && mapped.equals(Optional.of(CubismOperation.UPDATE_PARAMETER_DEFINITION))) {
            return Optional.of(classifyCombinedOperation(change));
        }
        if ("targetDeformer".equals(property) && mapped.equals(Optional.of(CubismOperation.SET_HIERARCHY_PARENT))) {
            return Optional.of(classifyTargetDeformerOperation(change));
        }
        return mapped;
    }

    /**
     * Refines a {@code targetDeformer} transition: clearing a non-blank parent deformer to empty
     * or blank resolves to {@link CubismOperation#DETACH_HIERARCHY_PARENT}, while attaching from
     * root, reparenting, or lacking a prior value remains
     * {@link CubismOperation#SET_HIERARCHY_PARENT}.
     */
    private static CubismOperation classifyTargetDeformerOperation(final HistoryChange change) {
        final boolean hadParent = hasNonBlankValue(change.before());
        final boolean hasParent = hasNonBlankValue(change.after());
        if (hadParent && !hasParent) {
            return CubismOperation.DETACH_HIERARCHY_PARENT;
        }
        return CubismOperation.SET_HIERARCHY_PARENT;
    }

    private static boolean hasNonBlankValue(final Optional<String> value) {
        return value.filter(s -> !s.isBlank()).isPresent();
    }

    private static boolean isOpacityMorphKeyformChange(final HistoryChange change) {
        if (change.property().filter("opacity"::equals).isPresent()) {
            return true;
        }
        if (change.after().isEmpty()) {
            return false;
        }
        return HistoryVocabulary.standard()
                .parseValueToken(change.after().orElseThrow())
                .filter(token -> "OPACITY_VALUE".equals(token.entry().name()))
                .isPresent();
    }

    /**
     * Refines a {@code PARAMETER.combined} boolean transition decoded by
     * {@code ParameterSnapshotUndoDecoder} into {@link CubismOperation#COMBINE_PARAMETER} or
     * {@link CubismOperation#UNCOMBINE_PARAMETER}, falling back conservatively to
     * {@link CubismOperation#UPDATE_PARAMETER_DEFINITION} when either value is missing or invalid.
     */
    private static CubismOperation classifyCombinedOperation(final HistoryChange change) {
        final Boolean before = parseStrictBoolean(change.before());
        final Boolean after = parseStrictBoolean(change.after());
        if (before == null || after == null) {
            return CubismOperation.UPDATE_PARAMETER_DEFINITION;
        }
        if (!before && after) {
            return CubismOperation.COMBINE_PARAMETER;
        }
        if (before && !after) {
            return CubismOperation.UNCOMBINE_PARAMETER;
        }
        return CubismOperation.UPDATE_PARAMETER_DEFINITION;
    }

    private static Boolean parseStrictBoolean(final Optional<String> raw) {
        if (raw.isEmpty()) {
            return null;
        }
        final String value = raw.orElseThrow();
        if ("true".equals(value)) {
            return Boolean.TRUE;
        }
        if ("false".equals(value)) {
            return Boolean.FALSE;
        }
        return null;
    }

    /**
     * Resolves a single-target leaf emitted by {@code KeyFormGridUndoDecoder} carrying both
     * {@code keyforms} and {@code keyformBindings} count transitions.
     */
    private static Optional<Resolution> resolveKeyformGridLeaf(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1 || detail.changes().size() != 2) {
            return Optional.empty();
        }
        final String targetType = detail.targets().get(0).type();
        HistoryChange keyformsChange = null;
        HistoryChange bindingsChange = null;
        for (final HistoryChange change : detail.changes()) {
            if (change.relation().isPresent()
                    || change.operation() != HistoryChange.Operation.SET
                    || change.property().isEmpty()) {
                return Optional.empty();
            }
            final String property = change.property().orElseThrow();
            if (SemanticHistoryOperationCatalog.descriptor(targetType, property).isEmpty()) {
                return Optional.empty();
            }
            final Optional<CubismOperation> mapped = NativeHistoryOperationCatalog.instance()
                    .operationForProperty(
                            targetType,
                            change.operation(),
                            property,
                            change.context().kind());
            if (!mapped.equals(Optional.of(CubismOperation.BIND_PARAMETER))) {
                return Optional.empty();
            }
            if ("keyforms".equals(property)) {
                keyformsChange = change;
            } else if ("keyformBindings".equals(property)) {
                bindingsChange = change;
            } else {
                return Optional.empty();
            }
        }
        if (keyformsChange == null || bindingsChange == null) {
            return Optional.empty();
        }
        return Optional.of(
                new Resolution(classifyKeyformGridOperation(keyformsChange, bindingsChange), subjectOf(detail)));
    }

    /**
     * Classifies a combined {@code keyforms} + {@code keyformBindings} transition.
     *
     * <p>Unbound objects always retain 1 initial keyform, so binding-count transitions take
     * precedence: an increase maps to {@link CubismOperation#BIND_PARAMETER} and a decrease maps
     * to {@link CubismOperation#UNBIND_PARAMETER}. When the binding count is unchanged, the
     * {@code keyforms} count delta distinguishes binding-point creation, deletion, and move.</p>
     */
    private static CubismOperation classifyKeyformGridOperation(
            final HistoryChange keyformsChange, final HistoryChange bindingsChange) {
        final Integer beforeBindings = parseNonNegativeInt(bindingsChange.before());
        final Integer afterBindings = parseNonNegativeInt(bindingsChange.after());
        if (beforeBindings != null && afterBindings != null) {
            if (afterBindings > beforeBindings) {
                return CubismOperation.BIND_PARAMETER;
            }
            if (afterBindings < beforeBindings) {
                return CubismOperation.UNBIND_PARAMETER;
            }
            final Integer beforeKeyforms = parseNonNegativeInt(keyformsChange.before());
            final Integer afterKeyforms = parseNonNegativeInt(keyformsChange.after());
            if (beforeKeyforms == null || afterKeyforms == null) {
                return CubismOperation.BIND_PARAMETER;
            }
            if (afterKeyforms > beforeKeyforms) {
                return CubismOperation.CREATE_PARAMETER_BINDING_POINT;
            }
            if (afterKeyforms < beforeKeyforms) {
                return CubismOperation.DELETE_PARAMETER_BINDING_POINT;
            }
            return CubismOperation.MOVE_PARAMETER_BINDING_POINT;
        }
        return classifyKeyformsOperation(keyformsChange);
    }

    /**
     * Refines a standalone {@code keyformBindings} count transition into
     * {@link CubismOperation#BIND_PARAMETER}, {@link CubismOperation#UNBIND_PARAMETER}, or
     * {@link CubismOperation#MOVE_PARAMETER_BINDING_POINT}, falling back conservatively to
     * {@link CubismOperation#BIND_PARAMETER} when either snapshot is missing or non-integer.
     */
    private static CubismOperation classifyKeyformBindingsOperation(final HistoryChange change) {
        final Integer before = parseNonNegativeInt(change.before());
        final Integer after = parseNonNegativeInt(change.after());
        if (before == null || after == null) {
            return CubismOperation.BIND_PARAMETER;
        }
        if (after > before) {
            return CubismOperation.BIND_PARAMETER;
        }
        if (after < before) {
            return CubismOperation.UNBIND_PARAMETER;
        }
        if (before > 0) {
            return CubismOperation.MOVE_PARAMETER_BINDING_POINT;
        }
        return CubismOperation.BIND_PARAMETER;
    }

    /**
     * Refines a {@code keyforms} count transition decoded by {@code KeyFormGridUndoDecoder} into
     * its specific parameter-binding operation, falling back conservatively to
     * {@link CubismOperation#BIND_PARAMETER} when either count snapshot is missing or non-integer.
     */
    private static CubismOperation classifyKeyformsOperation(final HistoryChange change) {
        final Integer before = parseNonNegativeInt(change.before());
        final Integer after = parseNonNegativeInt(change.after());
        if (before == null || after == null) {
            return CubismOperation.BIND_PARAMETER;
        }
        if (before == 0 && after > 0) {
            return CubismOperation.BIND_PARAMETER;
        }
        if (before > 0 && after == 0) {
            return CubismOperation.UNBIND_PARAMETER;
        }
        if (before > 0 && after > before) {
            return CubismOperation.CREATE_PARAMETER_BINDING_POINT;
        }
        if (after > 0 && after < before) {
            return CubismOperation.DELETE_PARAMETER_BINDING_POINT;
        }
        if (before > 0 && after.equals(before)) {
            return CubismOperation.MOVE_PARAMETER_BINDING_POINT;
        }
        return CubismOperation.BIND_PARAMETER;
    }

    private static Integer parseNonNegativeInt(final Optional<String> raw) {
        if (raw.isEmpty()) {
            return null;
        }
        try {
            final int parsed = Integer.parseInt(raw.orElseThrow());
            return parsed >= 0 ? parsed : null;
        } catch (final NumberFormatException ignored) {
            return null;
        }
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
    private static final String MODEL_IMAGE_INPUT_TARGET = "MODEL_IMAGE_INPUT";

    private static final String TEXTURE_INPUT_BINDING_PROPERTY = "textureInputBinding";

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

    /**
     * The proven operation together with the object it applies to.
     *
     * @param operation the operation
     * @param subjectId the subject id
     */
    public record Resolution(CubismOperation operation, Optional<String> subjectId) {

        /**
         * Creates a new {@code Resolution} instance.
         *
         * @param operation the operation
         * @param subjectId the subject id
         */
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

package dev.turboism.plugin.rotationchainikfk.chain;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of the active rotation chain discovered from the editor selection, including
 * Virtual Bone Deformer yield state, parent-first FK nodes, 1-bone/2-bone IK chain subset, and
 * structured SDK validation diagnostics.
 *
 * @param mode discovery disposition (empty, yielded to virtual bone, or active native chain)
 * @param yieldedBoneDeformerId virtual bone deformer ID when {@code mode == YIELDED_TO_VIRTUAL_BONE}
 * @param virtualBoneAncestorId nearest virtual bone ancestor when a native chain is nested beneath one
 * @param selectedDeformerId primary selected native rotation deformer ID
 * @param fkNodes ordered parent-to-child FK chain node snapshots (arbitrary length)
 * @param ikChainIds ordered 1-bone or 2-bone IK chain deformer IDs derived from selection
 * @param effectorDeformerId optional child deformer defining the IK end-effector position
 * @param fallbackEffectorLocalOffset fallback local offset when no child deformer defines the effector
 * @param fkValidation SDK validation result for the full FK chain
 * @param ikValidation SDK validation result for the 1-bone/2-bone IK chain
 * @param extraIssues additional pre-write safety diagnostics (such as {@code DEFAULT_KEYFORM_LOCKED})
 */
public record DiscoveredChainState(
        Mode mode,
        Optional<DeformerId> yieldedBoneDeformerId,
        Optional<DeformerId> virtualBoneAncestorId,
        Optional<DeformerId> selectedDeformerId,
        List<ChainNodeSnapshot> fkNodes,
        List<DeformerId> ikChainIds,
        Optional<DeformerId> effectorDeformerId,
        Optional<Point2> fallbackEffectorLocalOffset,
        ChainValidationResult fkValidation,
        ChainValidationResult ikValidation,
        List<ValidationIssue> extraIssues) {

    /** High-level discovery disposition for the current selection. */
    public enum Mode {
        /** No native RotationDeformer chain is currently selected. */
        NONE,
        /** Selection targets a {@code turboism_bone_deformer_*} deformer; canvas control yielded. */
        YIELDED_TO_VIRTUAL_BONE,
        /** Active native RotationDeformer chain discovered (may still carry validation issues). */
        ACTIVE_CHAIN
    }

    /**
     * Immutable snapshot of one RotationDeformer node in parent-first order.
     *
     * @param deformerId deformer ID
     * @param name human-readable deformer name
     * @param baseAngleDeg deformer base angle in degrees
     * @param localAngleDeg current local form angle in degrees
     * @param parentAngleDeg current orientation relative to direct parent frame in degrees
     * @param worldAngleDeg current world/canvas orientation angle in degrees
     * @param scale current local form scale
     * @param worldPivot evaluated canvas/world pivot coordinate
     * @param locked {@code true} when this node or an ancestor is locked
     * @param defaultKeyformLocked {@code true} when default keyform locking is active
     */
    public record ChainNodeSnapshot(
            DeformerId deformerId,
            String name,
            float baseAngleDeg,
            float localAngleDeg,
            float parentAngleDeg,
            float worldAngleDeg,
            float scale,
            Point2 worldPivot,
            boolean locked,
            boolean defaultKeyformLocked) {

        /**
         * Creates a validated {@code ChainNodeSnapshot}.
         *
         * @param deformerId deformer ID
         * @param name human-readable deformer name
         * @param baseAngleDeg deformer base angle in degrees
         * @param localAngleDeg current local form angle in degrees
         * @param parentAngleDeg current orientation relative to direct parent frame in degrees
         * @param worldAngleDeg current world/canvas orientation angle in degrees
         * @param scale current local form scale
         * @param worldPivot evaluated canvas/world pivot coordinate
         * @param locked whether locked in hierarchy
         * @param defaultKeyformLocked whether default keyform is locked
         */
        public ChainNodeSnapshot {
            Objects.requireNonNull(deformerId, "deformerId");
            name = Objects.requireNonNull(name, "name");
            Objects.requireNonNull(worldPivot, "worldPivot");
        }

        /**
         * Returns this node's current angle expressed in the requested coordinate space.
         *
         * @param space target coordinate space
         * @return angle in degrees
         */
        public float angleIn(final RotationChainPoseService.CoordinateSpace space) {
            Objects.requireNonNull(space, "space");
            return switch (space) {
                case WORLD -> worldAngleDeg;
                case PARENT -> parentAngleDeg;
                case LOCAL -> localAngleDeg;
            };
        }
    }

    /**
     * Creates a validated {@code DiscoveredChainState}.
     *
     * @param mode discovery disposition
     * @param yieldedBoneDeformerId yielded virtual bone ID
     * @param virtualBoneAncestorId virtual bone ancestor ID
     * @param selectedDeformerId selected deformer ID
     * @param fkNodes parent-first FK nodes
     * @param ikChainIds 1-bone or 2-bone IK chain IDs
     * @param effectorDeformerId optional effector child deformer
     * @param fallbackEffectorLocalOffset optional fallback local offset
     * @param fkValidation FK validation result
     * @param ikValidation IK validation result
     * @param extraIssues extra diagnostics
     */
    public DiscoveredChainState {
        Objects.requireNonNull(mode, "mode");
        yieldedBoneDeformerId = Objects.requireNonNull(yieldedBoneDeformerId, "yieldedBoneDeformerId");
        virtualBoneAncestorId = Objects.requireNonNull(virtualBoneAncestorId, "virtualBoneAncestorId");
        selectedDeformerId = Objects.requireNonNull(selectedDeformerId, "selectedDeformerId");
        fkNodes = List.copyOf(Objects.requireNonNull(fkNodes, "fkNodes"));
        ikChainIds = List.copyOf(Objects.requireNonNull(ikChainIds, "ikChainIds"));
        effectorDeformerId = Objects.requireNonNull(effectorDeformerId, "effectorDeformerId");
        fallbackEffectorLocalOffset =
                Objects.requireNonNull(fallbackEffectorLocalOffset, "fallbackEffectorLocalOffset");
        fkValidation = Objects.requireNonNull(fkValidation, "fkValidation");
        ikValidation = Objects.requireNonNull(ikValidation, "ikValidation");
        extraIssues = List.copyOf(Objects.requireNonNull(extraIssues, "extraIssues"));
    }

    /**
     * Returns an empty discovery state when nothing is selected or no model is active.
     *
     * @return empty discovery state
     */
    public static DiscoveredChainState none() {
        final ChainValidationResult emptyValidation = new ChainValidationResult(false, List.of(), List.of());
        return new DiscoveredChainState(
                Mode.NONE,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                emptyValidation,
                emptyValidation,
                List.of());
    }

    /**
     * Returns a yielded discovery state when selection targets a {@code turboism_bone_deformer_*}.
     *
     * @param boneDeformerId selected virtual bone backing deformer ID
     * @return yielded discovery state
     */
    public static DiscoveredChainState yieldedToVirtualBone(final DeformerId boneDeformerId) {
        Objects.requireNonNull(boneDeformerId, "boneDeformerId");
        final ChainValidationResult emptyValidation = new ChainValidationResult(false, List.of(), List.of());
        return new DiscoveredChainState(
                Mode.YIELDED_TO_VIRTUAL_BONE,
                Optional.of(boneDeformerId),
                Optional.empty(),
                Optional.of(boneDeformerId),
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                emptyValidation,
                emptyValidation,
                List.of());
    }

    /**
     * Returns whether canvas IK dragging is permitted for this discovered state.
     *
     * @return {@code true} when active, valid, and not yielded
     */
    public boolean canDragIk() {
        return mode == Mode.ACTIVE_CHAIN
                && !ikChainIds.isEmpty()
                && ikChainIds.size() <= 2
                && ikValidation.valid()
                && !hasBlockingDefaultKeyformLock();
    }

    /**
     * Returns whether FK posing is permitted for this discovered state.
     *
     * @return {@code true} when active, valid, and not yielded
     */
    public boolean canPoseFk() {
        return mode == Mode.ACTIVE_CHAIN && !fkNodes.isEmpty() && fkValidation.valid();
    }

    /**
     * Returns all combined validation issues across FK, IK, and pre-write checks.
     *
     * @return immutable deduplicated list of validation issues
     */
    public List<ValidationIssue> allIssues() {
        final List<ValidationIssue> merged = new java.util.ArrayList<>(fkValidation.issues());
        for (final ValidationIssue issue : ikValidation.issues()) {
            if (!merged.contains(issue)) {
                merged.add(issue);
            }
        }
        for (final ValidationIssue issue : extraIssues) {
            if (!merged.contains(issue)) {
                merged.add(issue);
            }
        }
        return List.copyOf(merged);
    }

    private boolean hasBlockingDefaultKeyformLock() {
        return extraIssues.stream()
                .anyMatch(i -> i.code() == RotationChainPoseService.IssueCode.DEFAULT_KEYFORM_LOCKED);
    }
}

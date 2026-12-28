package dev.turboism.plugin.rotationchainikfk.compat;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Deformer;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Compatibility policy governing coexistence between the native Rotation Chain IK/FK plugin and
 * the Virtual Bone Deformer plugin ({@code virtual-bone-deformer}).
 *
 * <p>Deformers whose Cubism ID starts with {@value #BONE_DEFORMER_ID_PREFIX} are owned by
 * {@code virtual-bone-deformer}. When any selected deformer carries this prefix, this plugin
 * suppresses its canvas IK overlay and yields pointer events so both plugins never double-handle
 * canvas interactions. Conversely, native {@code RotationDeformer} chains nested beneath a
 * {@code turboism_bone_deformer_*} ancestor remain fully active and solve in world space via SDK
 * {@code transformLocalToCanvas} / {@code transformCanvasToLocal}.</p>
 */
public final class VirtualBoneCompatPolicy {

    /**
     * Standard Cubism deformer ID prefix owned by {@code virtual-bone-deformer}
     * (aligned with {@code BoneDeformerIdentity.DEFORMER_ID_PREFIX}).
     */
    public static final String BONE_DEFORMER_ID_PREFIX = "turboism_bone_deformer_";

    private static final int MAX_ANCESTOR_WALK = 256;

    private VirtualBoneCompatPolicy() {}

    /**
     * Returns whether {@code deformerId} carries the Virtual Bone Deformer prefix followed by a
     * non-blank identifier suffix.
     *
     * @param deformerId candidate Cubism deformer ID string (may be {@code null})
     * @return {@code true} when {@code deformerId} identifies a virtual bone backing deformer
     */
    public static boolean isBoneDeformerId(final String deformerId) {
        if (deformerId == null || !deformerId.startsWith(BONE_DEFORMER_ID_PREFIX)) {
            return false;
        }
        return deformerId.length() > BONE_DEFORMER_ID_PREFIX.length()
                && !deformerId.substring(BONE_DEFORMER_ID_PREFIX.length()).isBlank();
    }

    /**
     * Returns whether {@code deformerId} carries the Virtual Bone Deformer prefix.
     *
     * @param deformerId candidate SDK deformer ID (may be {@code null})
     * @return {@code true} when {@code deformerId} identifies a virtual bone backing deformer
     */
    public static boolean isBoneDeformerId(final DeformerId deformerId) {
        return deformerId != null && isBoneDeformerId(deformerId.value());
    }

    /**
     * Returns whether {@code deformer} carries the Virtual Bone Deformer prefix.
     *
     * @param deformer candidate Cubism deformer (may be {@code null})
     * @return {@code true} when {@code deformer} is owned by {@code virtual-bone-deformer}
     */
    public static boolean isBoneDeformer(final Deformer deformer) {
        return deformer != null && isBoneDeformerId(deformer.id());
    }

    /**
     * Evaluates whether the current deformer selection must yield canvas IK overlay control to
     * {@code virtual-bone-deformer}.
     *
     * @param selectedDeformerIds currently selected deformer IDs
     * @return the first selected virtual bone deformer ID causing a yield, or empty if native
     *     IK/FK should remain active
     */
    public static Optional<DeformerId> findYieldingBoneDeformer(final List<DeformerId> selectedDeformerIds) {
        Objects.requireNonNull(selectedDeformerIds, "selectedDeformerIds");
        for (final DeformerId id : selectedDeformerIds) {
            if (isBoneDeformerId(id)) {
                return Optional.of(id);
            }
        }
        return Optional.empty();
    }

    /**
     * Finds the nearest ancestor deformer carrying the {@value #BONE_DEFORMER_ID_PREFIX} prefix,
     * if {@code deformer} is nested beneath a virtual bone deformer.
     *
     * @param deformer starting native deformer
     * @param deformersById indexed deformers in the active model
     * @return nearest virtual bone ancestor deformer ID, or empty when none exists
     */
    public static Optional<DeformerId> findNearestVirtualBoneAncestor(
            final Deformer deformer, final Map<DeformerId, Deformer> deformersById) {
        Objects.requireNonNull(deformer, "deformer");
        Objects.requireNonNull(deformersById, "deformersById");
        final Set<DeformerId> visited = new HashSet<>();
        visited.add(deformer.id());
        Optional<DeformerId> parentId = safeParentDeformerId(deformer);
        int steps = 0;
        while (parentId.isPresent() && steps < MAX_ANCESTOR_WALK) {
            final DeformerId currentId = parentId.get();
            if (!visited.add(currentId)) {
                return Optional.empty();
            }
            if (isBoneDeformerId(currentId)) {
                return Optional.of(currentId);
            }
            final Deformer parent = deformersById.get(currentId);
            if (parent == null) {
                return Optional.empty();
            }
            parentId = safeParentDeformerId(parent);
            steps++;
        }
        return Optional.empty();
    }

    private static Optional<DeformerId> safeParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId();
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}

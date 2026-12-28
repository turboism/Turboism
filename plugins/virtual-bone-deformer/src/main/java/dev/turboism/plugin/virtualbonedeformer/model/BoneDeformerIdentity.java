package dev.turboism.plugin.virtualbonedeformer.model;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Deformer;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared deterministic naming and recognition contract for Cubism backing deformers that represent
 * Virtual Bone Deformers inside a {@code .cmo3} project.
 *
 * <p>Backing deformers use the standard prefix {@value #DEFORMER_ID_PREFIX} (for example,
 * {@code turboism_bone_deformer_spine_root}). Because this is a pure Cubism deformer ID convention
 * using standard ASCII identifier characters, projects remain 100% valid standard {@code .cmo3}
 * files when opened in vanilla Cubism Editor without the plugin enabled, while bone hierarchy,
 * skinning weights, constraints, and 4-DOF physics stay in external sidecar storage.</p>
 */
public final class BoneDeformerIdentity {

    /** Standard deformer ID prefix used to identify Virtual Bone Deformers in a Cubism project. */
    public static final String DEFORMER_ID_PREFIX = "turboism_bone_deformer_";

    private BoneDeformerIdentity() {}

    /**
     * Returns whether {@code deformerId} follows the Virtual Bone Deformer prefix convention
     * ({@value #DEFORMER_ID_PREFIX} followed by a non-blank identifier suffix).
     *
     * @param deformerId candidate Cubism deformer ID string (may be {@code null})
     * @return {@code true} when {@code deformerId} identifies a bone deformer
     */
    public static boolean isBoneDeformerId(final String deformerId) {
        if (deformerId == null || !deformerId.startsWith(DEFORMER_ID_PREFIX)) {
            return false;
        }
        return deformerId.length() > DEFORMER_ID_PREFIX.length()
                && !deformerId.substring(DEFORMER_ID_PREFIX.length()).isBlank();
    }

    /**
     * Returns whether a native Cubism {@link Deformer} is recognized as a Virtual Bone Deformer by
     * its deformer ID prefix.
     *
     * @param deformer candidate native Cubism deformer (may be {@code null})
     * @return {@code true} when {@code deformer} carries a bone deformer ID prefix
     */
    public static boolean isBoneDeformer(final Deformer deformer) {
        if (deformer == null || deformer.id() == null) {
            return false;
        }
        return isBoneDeformerId(deformer.id().value());
    }

    /**
     * Extracts the identifier suffix following {@value #DEFORMER_ID_PREFIX} when {@code deformerId}
     * matches the bone deformer convention.
     *
     * @param deformerId candidate deformer ID
     * @return non-blank suffix when recognized, or empty for non-matching regular deformers
     */
    public static Optional<String> extractSuffix(final String deformerId) {
        if (!isBoneDeformerId(deformerId)) {
            return Optional.empty();
        }
        return Optional.of(deformerId.substring(DEFORMER_ID_PREFIX.length()));
    }

    /**
     * Generates a deterministic, valid Cubism deformer ID prefixed with {@value #DEFORMER_ID_PREFIX}.
     *
     * <p>If {@code rawSuffix} already begins with {@value #DEFORMER_ID_PREFIX}, the existing prefix
     * is stripped before sanitization so the prefix is never duplicated.</p>
     *
     * @param rawSuffix raw rig, bone, or logical identifier suffix
     * @return deterministic prefixed deformer ID matching {@code turboism_bone_deformer_<id>}
     * @throws IllegalArgumentException when {@code rawSuffix} is null, blank, or contains no valid
     *     identifier characters
     */
    public static String createDeformerId(final String rawSuffix) {
        if (rawSuffix == null || rawSuffix.isBlank()) {
            throw new IllegalArgumentException("rawSuffix must not be null or blank");
        }
        final String trimmed = rawSuffix.trim();
        final String stripped =
                trimmed.startsWith(DEFORMER_ID_PREFIX) ? trimmed.substring(DEFORMER_ID_PREFIX.length()) : trimmed;
        final String sanitized = sanitizeIdentifierPart(stripped);
        if (sanitized.isEmpty()) {
            throw new IllegalArgumentException("rawSuffix must contain at least one identifier character");
        }
        return DEFORMER_ID_PREFIX + sanitized;
    }

    /**
     * Generates a deterministic backing deformer ID for a virtual bone rig.
     *
     * @param rigId virtual bone rig ID
     * @return prefixed deformer ID
     */
    public static String forRig(final String rigId) {
        return createDeformerId(Objects.requireNonNull(rigId, "rigId"));
    }

    /**
     * Generates a deterministic backing deformer ID for an individual virtual bone.
     *
     * @param boneId virtual bone ID
     * @return prefixed deformer ID
     */
    public static String forBone(final String boneId) {
        return createDeformerId(Objects.requireNonNull(boneId, "boneId"));
    }

    /**
     * Generates a deterministic backing deformer ID scoped to both a rig and a bone.
     *
     * @param rigId owning virtual bone rig ID
     * @param boneId virtual bone ID within the rig
     * @return prefixed deformer ID
     */
    public static String forRigBone(final String rigId, final String boneId) {
        final String r = sanitizeIdentifierPart(stripPrefix(Objects.requireNonNull(rigId, "rigId")));
        final String b = sanitizeIdentifierPart(stripPrefix(Objects.requireNonNull(boneId, "boneId")));
        if (r.isEmpty() || b.isEmpty()) {
            throw new IllegalArgumentException("rigId and boneId must contain valid identifier characters");
        }
        return DEFORMER_ID_PREFIX + r + "_" + b;
    }

    /**
     * Wraps a generated or normalized bone deformer ID as an SDK {@link DeformerId}.
     *
     * @param rawOrPrefixedId raw suffix or already-prefixed bone deformer ID
     * @return SDK {@link DeformerId} carrying the {@value #DEFORMER_ID_PREFIX} prefix
     */
    public static DeformerId toDeformerId(final String rawOrPrefixedId) {
        return new DeformerId(createDeformerId(rawOrPrefixedId));
    }

    private static String stripPrefix(final String value) {
        final String trimmed = value.trim();
        return trimmed.startsWith(DEFORMER_ID_PREFIX) ? trimmed.substring(DEFORMER_ID_PREFIX.length()) : trimmed;
    }

    private static String sanitizeIdentifierPart(final String raw) {
        final String replaced = raw.replaceAll("[^A-Za-z0-9_]", "_").replaceAll("_+", "_");
        int start = 0;
        int end = replaced.length();
        while (start < end && replaced.charAt(start) == '_') {
            start++;
        }
        while (end > start && replaced.charAt(end - 1) == '_') {
            end--;
        }
        return replaced.substring(start, end);
    }
}

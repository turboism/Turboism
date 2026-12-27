package dev.turboism.adapter.cubism.optimization.clipmask;

import dev.turboism.adapter.cubism.optimization.RenderPassBindings;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed selectors and descriptors for the zero-quality-loss clipping-mask
 * deduplication optimization across admitted Cubism versions.
 *
 * <p>The render system that carries the mask pass, its top-level render descriptor and the mask
 * lease pool share one lifetime, but their obfuscated internal names change with the host
 * generation, so the reviewed {@code target-classes/clip-mask-dedup} table selects them and this
 * class only names the selection.</p>
 *
 * <p>Inside the mask pass {@code a(AGRenderer, a, CRect)}, multiple clipped renderers in the same
 * frame often reference identical ordered mask sets. On a dedupe hit, the expensive FBO acquire,
 * bind, full-canvas clear and mask mesh draws are skipped; the cached mask texture and uniforms
 * are applied to the material directly.</p>
 *
 * <p>The same transform wraps the remaining mask clears in
 * {@link ClipMaskScissorBridge}, which narrows each clear to the union of the mask mesh screen
 * bounds and the pooled texture's previous dirty rectangle.</p>
 */
public final class ClipMaskDeduplicationTarget {

    /** Target class table resource base name. */
    public static final String TARGET_TABLE_NAME = "clip-mask-dedup";

    /** Table value id naming the render system that carries the mask pass. */
    private static final String RENDER_SYSTEM_OWNER = "renderSystemOwner";

    /** Table value id naming the top-level scene render descriptor. */
    private static final String RENDER_METHOD_DESCRIPTOR = "renderMethodDescriptor";

    /** Table value id naming the pool that leases the mask render targets. */
    private static final String MASK_LEASE_POOL_OWNER = "maskLeasePoolOwner";

    /** Mask pass method name in the render system. */
    public static final String MASK_PASS_METHOD =
            RenderPassBindings.maskPassDefault().member();

    /** Mask pass method descriptor. */
    public static final String MASK_PASS_DESCRIPTOR =
            RenderPassBindings.maskPassDefault().descriptor();

    /** End clipping companion method name in the render system. */
    public static final String END_CLIPPING_METHOD =
            RenderPassBindings.endClippingDefault().member();

    /** End clipping companion method descriptor. */
    public static final String END_CLIPPING_DESCRIPTOR =
            RenderPassBindings.endClippingDefault().descriptor();

    /** Top-level render method name in the render system (frame boundary). */
    public static final String RENDER_METHOD =
            RenderPassBindings.renderDefault().member();

    private ClipMaskDeduplicationTarget() {}

    /**
     * @param version exact reviewed Cubism version
     * @return the render system owner carrying the mask pass on that version
     * @throws IllegalStateException when the reviewed table does not declare the version
     */
    public static String renderSystemOwner(final String version) {
        return TargetClassTable.value(
                TARGET_TABLE_NAME, Objects.requireNonNull(version, "version"), RENDER_SYSTEM_OWNER);
    }

    /**
     * @param version exact reviewed Cubism version
     * @return top-level scene render descriptor for that version
     * @throws IllegalStateException when the reviewed table does not declare the version
     */
    public static String renderMethodDescriptor(final String version) {
        return TargetClassTable.value(
                TARGET_TABLE_NAME, Objects.requireNonNull(version, "version"), RENDER_METHOD_DESCRIPTOR);
    }

    /**
     * @param version exact reviewed Cubism version
     * @return the pool that leases and releases the mask render targets on that version
     * @throws IllegalStateException when the reviewed table does not declare the version
     */
    public static String maskLeasePoolOwner(final String version) {
        return TargetClassTable.value(
                TARGET_TABLE_NAME, Objects.requireNonNull(version, "version"), MASK_LEASE_POOL_OWNER);
    }

    /**
     * @param digest admitted host artifact
     * @return the render system owner for that artifact's version, or empty
     */
    public static Optional<String> renderSystemOwnerOf(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest).map(ClipMaskDeduplicationTarget::renderSystemOwner);
    }

    /**
     * Resolves the render system owner from a reviewed generation alone.
     *
     * <p>A compatibility-bound host carries no reviewed digest, so the admitted generation is the
     * only input available. An unreviewed string answers empty and never selects a class.</p>
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the render system owner for that reviewed version, or empty when it is unreviewed
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<String> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(
                cubismVersion,
                digest -> ReviewedHostArtifacts.cubismVersionOf(digest)
                        .map(ClipMaskDeduplicationTarget::renderSystemOwner));
    }

    /** @return the host classes the deduplication rewrites or reads, keyed by reviewed version */
    public static Map<String, List<String>> targetClasses() {
        return TargetClassTable.load(TARGET_TABLE_NAME);
    }
}

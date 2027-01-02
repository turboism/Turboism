package dev.turboism.adapter.cubism.optimization.deferred;

import dev.turboism.adapter.cubism.optimization.GlFrameLifecycleOwners;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed deferred GL error-check targets for the production
 * {@code launcher.mesaGlThread} option.
 *
 * <p>The obfuscated shader error-check helper {@code shader/A.a(GL,String,Z)}
 * (named {@code shader/y.a} on Cubism 5.2.03) calls {@code GL.glGetError} once
 * per invocation on every supported artifact — reviewed against the official
 * JARs at bytecode offset 16 on 5.3.00–5.3.04. The deferred path replaces that
 * per-call query with a frame-scoped
 * checkpoint and performs one real {@code glGetError} at the frame boundary
 * reported by {@code SGFramework/g.render3d(Lcom/live2d/graphics3d/a;)V}.
 * Both method bodies are shape-verified against the artifact's reference
 * bytes (plus the exact reviewed output of the upstream uniform-location
 * lifecycle transform when that hook is installed); any drift fails closed.
 *
 * @param digest the digest
 * @param version the version
 * @param errorOwner the error owner
 * @param frameOwner the frame owner
 */
public record DeferredGlErrorCheckTarget(
        HostArtifactDigest digest, String version, String errorOwner, String frameOwner) {

    /** Obfuscated shader helper owning the per-draw error-check site (5.3.x). */
    public static final String ERROR_OWNER = OptimizationRenderHostNames.errorOwnerDefault();
    /** Same helper on Cubism 5.0.x and 5.1.x. */
    public static final String ERROR_OWNER_5051 =
            TargetClassTable.baselineValue("optimization-render-host-names", "errorOwner");
    /** Same helper on Cubism 5.2.x, where the class kept its earlier name. */
    public static final String ERROR_OWNER_5203 = OptimizationRenderHostNames.errorOwnerValues().stream()
            .filter(owner -> !owner.equals(ERROR_OWNER) && !owner.equals(ERROR_OWNER_5051))
            .findFirst()
            .orElseThrow();
    /** Render-scope owner whose {@code render3d} exit is the frame boundary. */
    public static final String FRAME_OWNER = OptimizationCommonHostNames.FRAME_OWNER;
    /** Obfuscated error-check method name, identical on all supported artifacts. */
    public static final String ERROR_METHOD = OptimizationRenderHostNames.ERROR_METHOD;
    /** {@code a(GL, String, boolean) int} — returns the checked error code. */
    public static final String ERROR_DESCRIPTOR = "(Lcom/jogamp/opengl/GL;Ljava/lang/String;Z)I";
    /** Frame-boundary method name on the render-scope owner. */
    public static final String FRAME_METHOD = "render3d";
    /** {@code render3d(graphics3d/a) void}. */
    public static final String FRAME_DESCRIPTOR = OptimizationRenderHostNames.FRAME_DESCRIPTOR;

    /**
     * Creates a new {@code DeferredGlErrorCheckTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     * @param errorOwner the error owner
     * @param frameOwner the frame owner
     */
    public DeferredGlErrorCheckTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(errorOwner, "errorOwner");
        Objects.requireNonNull(frameOwner, "frameOwner");
    }

    /**
     * The reviewed target pair for a host artifact digest, or empty when
     * unsupported. Admission follows the uniform-location lifecycle seam: the
     * deferred checkpoint composes with that hook's rewrites, so every reviewed
     * generation whose lifecycle owners are pinned (
     * {@link GlFrameLifecycleOwners#supportedEditorVersion}) is
     * admitted and no other reviewed generation is. The per-artifact
     * {@code ReviewedMethodShape} gates still verify both bodies — plus the
     * probe-derived composed shape when the upstream transform is installed —
     * against the artifact's own reference bytes before any rewrite.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<DeferredGlErrorCheckTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .filter(GlFrameLifecycleOwners::supportedEditorVersion)
                .map(version -> new DeferredGlErrorCheckTarget(
                        digest,
                        version,
                        GlFrameLifecycleOwners.errorOwnerForVersion(version),
                        GlFrameLifecycleOwners.frameOwnerForVersion(version)));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<DeferredGlErrorCheckTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, DeferredGlErrorCheckTarget::of);
    }

    /**
     * Returns every reviewed target in version order.
     *
     * @return the contracts this family resolves, oldest reviewed release first
     */
    public static List<DeferredGlErrorCheckTarget> all() {
        return ReviewedHostArtifacts.allReviewed(DeferredGlErrorCheckTarget::of);
    }
}

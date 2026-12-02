package dev.turboism.adapter.cubism.optimization.uploadelision;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed upload-elision target for the test-only skipped-frame experiment.
 *
 * <p>The persistent-VBO wrappers {@code mesh/a/b} (float attributes) and
 * {@code mesh/a/c} (integer/index data) share the identical private upload
 * method {@code b(GL2ES2,int)}: bind, then either {@code glBufferData} on the
 * reallocate path or {@code glBufferSubData} on the dirty path, followed by
 * dirty-flag clearing. The payload-size helper the elision calls is not fixed across
 * generations: 5.3.x exposes it on one shader helper, 5.2.x binds the same call on another,
 * and 5.0.x/5.1.x on a third. The reviewed
 * {@code target-classes/skipped-frame-upload-elision} table selects that helper per
 * generation, so this record never restates a version range.</p>
 */
public record SkippedFrameUploadElisionTarget(HostArtifactDigest digest, String version) {

    /** Target class table resource base name. */
    public static final String TARGET_TABLE_NAME = "skipped-frame-upload-elision";

    /** Table value id naming the shader helper that owns the payload-size method. */
    private static final String SIZE_OWNER = "sizeOwner";

    /** Persistent float-attribute VBO wrapper. */
    public static final String FLOAT_OWNER = "com/live2d/graphics3d/mesh/a/b";
    /** Persistent integer/index VBO wrapper. */
    public static final String INDEX_OWNER = "com/live2d/graphics3d/mesh/a/c";
    /** Shared wrapper base owning the name holder, dirty flags and accessors. */
    public static final String BASE_OWNER = "com/live2d/graphics3d/mesh/a/a";
    /** Private upload method inside both wrappers: {@code b(GL2ES2,int)}. */
    public static final String METHOD = "b";
    /** {@code b(GL2ES2,int) void}. */
    public static final String DESCRIPTOR = "(Lcom/jogamp/opengl/GL2ES2;I)V";

    /** Both wrapper owners rewritten by this experiment. */
    public static final List<String> OWNERS = List.of(FLOAT_OWNER, INDEX_OWNER);

    public SkippedFrameUploadElisionTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
    }

    /** Returns the generation's shader helper class owning {@code a(Buffer)J}. */
    public String sizeOwner() {
        return TargetClassTable.value(TARGET_TABLE_NAME, version, SIZE_OWNER);
    }

    /** The reviewed target for a host artifact digest, or empty when unsupported. */
    public static Optional<SkippedFrameUploadElisionTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .map(version -> new SkippedFrameUploadElisionTarget(digest, version));
    }

    /**
     * The reviewed target for a declared reviewed version, independent of the whole-artifact
     * digest. Callers must still verify the pinned classes in {@link #targetClasses()} against the
     * actual artifact.
     *
     * @param version reviewed Cubism version
     * @return the matching target, or empty when the version is not reviewed
     */
    public static Optional<SkippedFrameUploadElisionTarget> forReviewedVersion(final String version) {
        return ReviewedHostContract.reviewedArtifact(version).flatMap(SkippedFrameUploadElisionTarget::of);
    }

    /** Every reviewed target, oldest supported version first. */
    public static List<SkippedFrameUploadElisionTarget> all() {
        return ReviewedHostArtifacts.all().stream()
                .flatMap(artifact -> of(artifact).stream())
                .toList();
    }

    /** @return the host classes this elision rewrites or reads, keyed by reviewed version */
    public static Map<String, List<String>> targetClasses() {
        return TargetClassTable.load(TARGET_TABLE_NAME);
    }
}

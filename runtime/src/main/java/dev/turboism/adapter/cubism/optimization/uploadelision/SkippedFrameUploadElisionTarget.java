package dev.turboism.adapter.cubism.optimization.uploadelision;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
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
 *
 * @param digest the digest
 * @param version the version
 */
public record SkippedFrameUploadElisionTarget(HostArtifactDigest digest, String version) {

    /** Target class table resource base name. */
    public static final String TARGET_TABLE_NAME = "skipped-frame-upload-elision";

    /** Table value id naming the shader helper that owns the payload-size method. */
    private static final String SIZE_OWNER = "sizeOwner";

    /** Persistent float-attribute VBO wrapper. */
    public static final String FLOAT_OWNER = OptimizationRenderHostNames.FLOAT_OWNER;
    /** Persistent integer/index VBO wrapper. */
    public static final String INDEX_OWNER = OptimizationRenderHostNames.INDEX_OWNER;
    /** Shared wrapper base owning the name holder, dirty flags and accessors. */
    public static final String BASE_OWNER = OptimizationRenderHostNames.BASE_OWNER2;
    /** Private upload method inside both wrappers: {@code b(GL2ES2,int)}. */
    public static final String METHOD = OptimizationRenderHostNames.SKIPPED_FRAME_UPLOAD_ELISION_METHOD;
    /** {@code b(GL2ES2,int) void}. */
    public static final String DESCRIPTOR = "(Lcom/jogamp/opengl/GL2ES2;I)V";

    /** Both wrapper owners rewritten by this experiment. */
    public static final List<String> OWNERS = List.of(FLOAT_OWNER, INDEX_OWNER);

    /** Table value id naming the base-class buffer-name holder method. */
    private static final String BUFFER_NAME_METHOD_ID = "bufferNameMethod";

    /** Table value id naming the base-class dirty-flag method. */
    private static final String DIRTY_METHOD_ID = "dirtyMethod";

    /** Table value id naming the wrapper payload-buffer accessor. */
    private static final String PAYLOAD_BUFFER_METHOD_ID = "payloadBufferMethod";

    /** Table value id naming the helper payload-size method. */
    private static final String PAYLOAD_SIZE_METHOD_ID = "payloadSizeMethod";

    /** Base-class method returning the GL buffer-name holder. */
    public static final String BUFFER_NAME_METHOD =
            TargetClassTable.baselineValue(TARGET_TABLE_NAME, BUFFER_NAME_METHOD_ID);

    /** Base-class method reporting whether the wrapper carries unsent vertex data. */
    public static final String DIRTY_METHOD = TargetClassTable.baselineValue(TARGET_TABLE_NAME, DIRTY_METHOD_ID);

    /** Wrapper method returning the payload buffer the upload reads. */
    public static final String PAYLOAD_BUFFER_METHOD =
            TargetClassTable.baselineValue(TARGET_TABLE_NAME, PAYLOAD_BUFFER_METHOD_ID);

    /** Helper method returning the payload size in bytes for one buffer. */
    public static final String PAYLOAD_SIZE_METHOD =
            TargetClassTable.baselineValue(TARGET_TABLE_NAME, PAYLOAD_SIZE_METHOD_ID);

    /**
     * Creates a new {@code SkippedFrameUploadElisionTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     */
    public SkippedFrameUploadElisionTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
    }

    /**
     * Returns the generation's shader helper class owning {@code a(Buffer)J}.
     *
     * @return the size owner
     */
    public String sizeOwner() {
        return TargetClassTable.value(TARGET_TABLE_NAME, version, SIZE_OWNER);
    }

    /**
     * The reviewed target for a host artifact digest, or empty when unsupported.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<SkippedFrameUploadElisionTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .map(version -> new SkippedFrameUploadElisionTarget(digest, version));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<SkippedFrameUploadElisionTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, SkippedFrameUploadElisionTarget::of);
    }

    /**
     * Returns every reviewed target in version order.
     *
     * @return the contracts this family resolves, oldest reviewed release first
     */
    public static List<SkippedFrameUploadElisionTarget> all() {
        return ReviewedHostArtifacts.allReviewed(SkippedFrameUploadElisionTarget::of);
    }

    /** @return the host classes this elision rewrites or reads, keyed by reviewed version */
    public static Map<String, List<String>> targetClasses() {
        return TargetClassTable.load(TARGET_TABLE_NAME);
    }
}

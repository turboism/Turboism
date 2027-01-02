package dev.turboism.adapter.cubism.optimization.glerror;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed {@code glGetError} elision target for the test-only elision experiment.
 *
 * <p>The obfuscated shader error-check marker {@code <helper>.a(GL,String,Z)}
 * unconditionally calls {@code GL.glGetError} once per invocation (bytecode offset 16
 * on the supported 5.3.x artifacts; reviewed against the official JARs). The marker
 * method's own bytecode shape is verified at install time against the artifact's
 * reference bytes, so a version whose method drifts fails closed at the shape gate.
 * Exactly one shader helper class per generation carries the marker, so the reviewed
 * {@code target-classes/gl-error-elision} table selects the owner and this record only
 * carries the selection.</p>
 *
 * @param digest the digest
 * @param version the version
 * @param owner the owner
 * @param method the method
 * @param descriptor the descriptor
 */
public record GlGetErrorElisionTarget(
        HostArtifactDigest digest, String version, String owner, String method, String descriptor) {

    /** Target class table resource base name. */
    public static final String TARGET_TABLE_NAME = "gl-error-elision";

    /** Table value id naming the shader helper that owns the marker. */
    private static final String ERROR_OWNER = "errorOwner";

    /** Obfuscated marker method name, identical on the supported artifacts. */
    public static final String METHOD = OptimizationRenderHostNames.GL_GET_ERROR_ELISION_METHOD;

    /** {@code a(GL, String, boolean) int} — returns the checked error code. */
    public static final String DESCRIPTOR = "(Lcom/jogamp/opengl/GL;Ljava/lang/String;Z)I";

    /**
     * Creates a new {@code GlGetErrorElisionTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     */
    public GlGetErrorElisionTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(descriptor, "descriptor");
    }

    /**
     * The reviewed target for a host artifact digest, or empty when unsupported.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<GlGetErrorElisionTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .map(version -> new GlGetErrorElisionTarget(
                        digest,
                        version,
                        TargetClassTable.value(TARGET_TABLE_NAME, version, ERROR_OWNER),
                        METHOD,
                        DESCRIPTOR));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<GlGetErrorElisionTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, GlGetErrorElisionTarget::of);
    }

    /**
     * Returns every reviewed target in version order.
     *
     * @return the contracts this family resolves, oldest reviewed release first
     */
    public static List<GlGetErrorElisionTarget> all() {
        return ReviewedHostArtifacts.allReviewed(GlGetErrorElisionTarget::of);
    }

    /** @return the host classes this elision rewrites, keyed by reviewed version */
    public static Map<String, List<String>> targetClasses() {
        return TargetClassTable.load(TARGET_TABLE_NAME);
    }
}

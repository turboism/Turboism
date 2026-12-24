package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import java.util.Objects;

/**
 * Outcome of one auto-mesh run.
 *
 * <p>The three cases are deliberately distinct, because the native popup treats them differently:
 * {@link Success} replaces the target geometry, {@link Rejected} keeps the popup open and shows
 * {@link Rejected#reason()} to the user, and {@link Cancelled} is a no-op. Representing a refusal
 * as an exception would turn an expected user-facing message into a stack trace.</p>
 */
@CubismEditor
public sealed interface AutoMeshResult
        permits AutoMeshResult.Success, AutoMeshResult.Rejected, AutoMeshResult.Cancelled {

    /**
     * Geometry the runtime applies as one Editor operation.
     *
     * <p>{@code positions()} and {@code uvs()} use the ArtMesh source base position space and UV
     * space supplied by the request. The runtime writes both directly into the target and derives
     * every stored keyform from that layout. The geometry must carry at least one vertex and one
     * triangle; triangle shape, vertex coverage and every other property of the result belong to
     * the algorithm, and the runtime writes them as returned. The write passes the returned points
     * and unique triangle edges to the Editor, which derives the final triangulation; an
     * unreferenced interior point therefore joins the surface instead of staying disconnected.</p>
     *
     * @param geometry the geometry
     * @param diagnosticSummary the diagnostic summary
     */
    record Success(ArtMeshGeometry geometry, String diagnosticSummary) implements AutoMeshResult {

        /** Longest accepted diagnostic summary. */
        public static final int MAX_DIAGNOSTIC_SUMMARY_LENGTH = 512;

        /**
         * Creates a new {@code Success} instance.
         *
         * @param geometry the geometry
         * @param diagnosticSummary the diagnostic summary
         */
        public Success {
            geometry = Objects.requireNonNull(geometry, "geometry");
            diagnosticSummary = diagnosticSummary == null ? "" : diagnosticSummary;
            if (diagnosticSummary.length() > MAX_DIAGNOSTIC_SUMMARY_LENGTH) {
                throw new IllegalArgumentException(
                        "diagnosticSummary must contain at most " + MAX_DIAGNOSTIC_SUMMARY_LENGTH + " characters");
            }
        }
    }

    /**
     * Refusal the runtime shows to the user as a message.
     *
     * <p>{@code reasonCode} is a stable machine token the runtime may translate or match on;
     * {@code reason} is the user-facing text.</p>
     *
     * @param reasonCode the reason code
     * @param reason the reason
     */
    record Rejected(String reasonCode, String reason) implements AutoMeshResult {

        /** Longest accepted reason text. */
        public static final int MAX_REASON_LENGTH = 512;

        /**
         * Creates a new {@code Rejected} instance.
         *
         * @param reasonCode the reason code
         * @param reason the reason
         */
        public Rejected {
            reasonCode = AutoMeshContracts.requireId(reasonCode, "reasonCode");
            reason = AutoMeshContracts.requireText(reason, "reason", MAX_REASON_LENGTH);
        }
    }

    /** Cancellation notice: the run produced no geometry and the runtime writes nothing. */
    enum Cancelled implements AutoMeshResult {
        /** Instance option. */
        INSTANCE
    }
}

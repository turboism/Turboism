package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.CubismEditor;

/**
 * Raised by an {@link AutoMeshCompute} that cannot produce a result for the request it received.
 *
 * <p>It signals a fault — a planner that hit an internal error, not a refused request. A request
 * the algorithm declines on its own terms belongs in {@link AutoMeshResult.Rejected}, because
 * that outcome reaches the user as a message while a fault is reported as a rejected run with its
 * failure detail.</p>
 */
@CubismEditor
public final class AutoMeshComputeException extends Exception {
    /**
     * Creates a new {@code AutoMeshComputeException} instance.
     *
     * @param message the detail message
     */
    public AutoMeshComputeException(final String message) {
        super(message);
    }

    /**
     * Creates a new {@code AutoMeshComputeException} instance.
     *
     * @param message the detail message
     * @param cause the underlying cause
     */
    public AutoMeshComputeException(final String message, final Throwable cause) {
        super(message, cause);
    }
}

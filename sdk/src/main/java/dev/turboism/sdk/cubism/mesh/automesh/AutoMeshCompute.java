package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.CancellationToken;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Computes one ArtMesh placement for a registered algorithm.
 *
 * <p>The runtime calls this off the Editor UI thread and applies the returned geometry inside one
 * host transaction. The implementation must stop when the cancellation token reports a request.
 * The request carries everything the algorithm may read; reaching the Editor through any other
 * SDK service from this call violates the contract because the target model may change before the
 * result is applied.</p>
 *
 * <p>The returned positions and uvs are applied directly in the target ArtMesh base position space
 * and UV space supplied by the request. The runtime rejects only a geometry with no vertices or no
 * triangles; the shape and coverage of the returned mesh are the algorithm's own responsibility.</p>
 */
@FunctionalInterface
@CubismEditor
public interface AutoMeshCompute {

    /**
     * Computes a placement for {@code request}.
     *
     * @param request the target snapshot, texture input and resolved parameter values
     * @param cancellation cooperative cancellation signal for this run
     * @return the computed geometry, a refusal, or a cancellation notice
     * @throws AutoMeshComputeException when the algorithm fails; the runtime reports it as a
     *     rejected run and writes nothing
     */
    AutoMeshResult compute(AutoMeshRequest request, CancellationToken cancellation) throws AutoMeshComputeException;

    /**
     * Computes placements for every selected target of one confirmation.
     *
     * <p>The default implementation calls {@link #compute(AutoMeshRequest, CancellationToken)} for
     * each request in selection order. An algorithm that coordinates neighbouring meshes overrides
     * this method and receives the complete selection snapshot. A short result list or a refused
     * entry leaves every target unchanged because the runtime commits one Editor operation.</p>
     *
     * @param requests the target snapshots in selection order; never empty
     * @param cancellation cooperative cancellation signal for the whole run
     * @return one result per request, in the same order
     * @throws AutoMeshComputeException when the algorithm fails; the runtime reports it as a
     *     rejected run and writes nothing
     */
    default List<AutoMeshResult> computeBatch(
            final List<AutoMeshRequest> requests, final CancellationToken cancellation)
            throws AutoMeshComputeException {
        Objects.requireNonNull(requests, "requests");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<AutoMeshResult> results = new ArrayList<>(requests.size());
        for (final AutoMeshRequest request : requests) {
            if (cancellation.isCancellationRequested()) {
                return cancelledResults(requests.size());
            }
            results.add(compute(request, cancellation));
        }
        return Collections.unmodifiableList(results);
    }

    private static List<AutoMeshResult> cancelledResults(final int count) {
        final List<AutoMeshResult> results = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            results.add(AutoMeshResult.Cancelled.INSTANCE);
        }
        return List.copyOf(results);
    }
}

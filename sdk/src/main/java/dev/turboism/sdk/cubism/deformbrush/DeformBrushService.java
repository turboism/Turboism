package dev.turboism.sdk.cubism.deformbrush;

import dev.turboism.sdk.CubismEditor;
import java.util.Map;
import java.util.Objects;

/**
 * First-class Cubism Editor native deformation brush settings service ({@code 5.0.00+}).
 *
 * <p>Covers all four native deformation brush models exposed under Cubism's
 * {@code AppSetting$ToolSetting}:</p>
 * <ul>
 *   <li>{@link DeformBrushKind#DEFORM} ({@code DeformBrushSetting}, Cubism {@code 5.0.00+})</li>
 *   <li>{@link DeformBrushKind#RESHAPE_WARP_DEFORMER} ({@code ReshapeWarpDeformerBrushSetting}, Cubism {@code 5.0.00+})</li>
 *   <li>{@link DeformBrushKind#EXPANSION} ({@code ExpansionBrushSetting}, Cubism {@code 5.3.00+})</li>
 *   <li>{@link DeformBrushKind#MESH_EDITOR_DEFORM} ({@code MeshEditorDeformBrushSetting}, Cubism {@code 5.3.04+})</li>
 * </ul>
 *
 * <p>On Cubism {@code 5.3.00} and later, brush tip shape ({@link DeformBrushShape}) and rotation
 * angle ({@code -180.0..180.0}) are also readable and writable. Calls run synchronously on the
 * Cubism Editor EDT and fail closed when the host slice is unavailable or when a requested brush
 * kind or {@code 5.3.00+} field is unsupported on the active Cubism version.</p>
 */
@CubismEditor(from = "5.0.00")
public interface DeformBrushService {

    /**
     * Returns whether the native deformation brush slice is verified and bound on the active host.
     *
     * @return {@code true} when available, {@code false} otherwise
     */
    boolean isAvailable();

    /**
     * Returns the immutable capability flags describing which native deformation brushes and
     * {@code 5.3.00+} shape/rotation controls are available on the active host.
     *
     * @return immutable capabilities snapshot
     */
    DeformBrushCapabilities capabilities();

    /**
     * Reads the current settings snapshot of one native deformation brush.
     *
     * @param kind which native deformation brush to read
     * @return immutable settings snapshot
     * @throws IllegalStateException when the service is unavailable
     * @throws UnsupportedOperationException when {@code kind} is not supported on the active Cubism version
     */
    DeformBrushSettingsSnapshot read(DeformBrushKind kind);

    /**
     * Reads current settings snapshots for every native deformation brush kind supported by the
     * active Cubism version.
     *
     * @return immutable map from supported brush kind to snapshot (empty when unavailable)
     */
    Map<DeformBrushKind, DeformBrushSettingsSnapshot> readAll();

    /**
     * Atomically applies one or more setting updates to the target native deformation brush on the
     * Cubism Editor EDT and returns the refreshed snapshot.
     *
     * @param kind which native deformation brush to update
     * @param update partial update specifying one or more settings
     * @return refreshed immutable settings snapshot
     * @throws IllegalStateException when the service is unavailable
     * @throws UnsupportedOperationException when {@code kind} or a {@code 5.3.00+} field is not supported
     * @throws IllegalArgumentException when {@code update} has out-of-range values
     */
    DeformBrushSettingsSnapshot update(DeformBrushKind kind, DeformBrushSettingsUpdate update);

    /**
     * Updates the brush tip shape ({@code BrushShapeType}) of a native deformation brush
     * (Cubism {@code 5.3.00+}).
     *
     * @param kind which native deformation brush to update
     * @param shape target brush tip shape
     * @return refreshed immutable settings snapshot
     * @throws IllegalStateException when the service is unavailable
     * @throws UnsupportedOperationException when the active host is older than Cubism {@code 5.3.00}
     *     or does not support {@code kind}
     */
    @CubismEditor(from = "5.3.00")
    default DeformBrushSettingsSnapshot setShape(final DeformBrushKind kind, final DeformBrushShape shape) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(shape, "shape");
        return update(kind, DeformBrushSettingsUpdate.builder().shape(shape).build());
    }

    /**
     * Updates the brush rotation angle in degrees ({@code -180.0..180.0}) of a native deformation
     * brush (Cubism {@code 5.3.00+}).
     *
     * @param kind which native deformation brush to update
     * @param rotationDegrees rotation angle in degrees ({@code -180.0..180.0})
     * @return refreshed immutable settings snapshot
     * @throws IllegalStateException when the service is unavailable
     * @throws UnsupportedOperationException when the active host is older than Cubism {@code 5.3.00}
     *     or does not support {@code kind}
     * @throws IllegalArgumentException when {@code rotationDegrees} is non-finite or out of range
     */
    @CubismEditor(from = "5.3.00")
    default DeformBrushSettingsSnapshot setRotationDegrees(final DeformBrushKind kind, final float rotationDegrees) {
        Objects.requireNonNull(kind, "kind");
        return update(
                kind,
                DeformBrushSettingsUpdate.builder()
                        .rotationDegrees(rotationDegrees)
                        .build());
    }

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static DeformBrushService unavailable() {
        return UnavailableDeformBrushService.INSTANCE;
    }
}

enum UnavailableDeformBrushService implements DeformBrushService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Native deform brush service is unavailable (no verified Cubism host is bound): " + operation);
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public DeformBrushCapabilities capabilities() {
        return DeformBrushCapabilities.unavailable();
    }

    @Override
    public DeformBrushSettingsSnapshot read(final DeformBrushKind kind) {
        Objects.requireNonNull(kind, "kind");
        throw unavailableError("read(" + kind + ")");
    }

    @Override
    public Map<DeformBrushKind, DeformBrushSettingsSnapshot> readAll() {
        return Map.of();
    }

    @Override
    public DeformBrushSettingsSnapshot update(final DeformBrushKind kind, final DeformBrushSettingsUpdate update) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(update, "update");
        throw unavailableError("update(" + kind + ")");
    }
}

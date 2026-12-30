package dev.turboism.sdk.cubism.deformbrush;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of one native Cubism deformation brush setting model.
 *
 * @param kind which native deformation brush setting this snapshot represents
 * @param size brush size ({@code brushSize}, native range {@code 0.1..10000.0})
 * @param hardness brush hardness ({@code brushHardness}, native range {@code 0.0..1.0})
 * @param level brush strength/level ({@code brushLevel}, native range {@code 0.01..1.0})
 * @param pressureAdjustsSize whether stylus pressure adjusts brush size ({@code isChangeBrushSizeByPressure})
 * @param shape brush tip shape ({@code 5.3.00+}), or empty on Cubism {@code 5.0.00–5.2.03}
 * @param rotationDegrees brush rotation angle in degrees ({@code -180.0..180.0}, {@code 5.3.00+}),
 *     or empty on Cubism {@code 5.0.00–5.2.03}
 * @param shapeAndRotationSupported whether the active host supports shape and rotation settings
 */
@CubismEditor(from = "5.0.00")
public record DeformBrushSettingsSnapshot(
        DeformBrushKind kind,
        float size,
        float hardness,
        float level,
        boolean pressureAdjustsSize,
        Optional<DeformBrushShape> shape,
        Optional<Float> rotationDegrees,
        boolean shapeAndRotationSupported) {

    /**
     * Validates non-null invariants and normalizes optional fields.
     *
     * @param kind brush kind
     * @param size brush size
     * @param hardness brush hardness
     * @param level brush strength/level
     * @param pressureAdjustsSize pressure-to-size flag
     * @param shape optional brush shape
     * @param rotationDegrees optional brush rotation angle in degrees
     * @param shapeAndRotationSupported whether shape and rotation are supported on this host
     */
    public DeformBrushSettingsSnapshot {
        kind = Objects.requireNonNull(kind, "kind");
        shape = shape == null ? Optional.empty() : shape;
        rotationDegrees = rotationDegrees == null ? Optional.empty() : rotationDegrees;
    }
}

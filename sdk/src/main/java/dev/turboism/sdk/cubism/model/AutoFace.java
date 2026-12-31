package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Stateless authoring handle for Cubism's Auto Generation of Facial Motion ({@code autoface}) on
 * Cubism 5.0.00+.
 *
 * <p>Cubism does not store persistent Editor document state for auto-face evaluations; callers
 * inspect local ONNX asset readiness through {@link #modelStatus()} and invoke deformer or motion
 * generation with explicit facial part assignments inside a single native Editor Undo step.</p>
 */
@CubismEditor(from = "5.0.00")
public interface AutoFace {

    /**
     * Checks local ONNX model file existence ({@code data/AI/face_deformer_xy.onnx} and
     * {@code data/AI/face_deformer_4corner.onnx}) without triggering network downloads or
     * initializing {@code OrtEnvironment}.
     *
     * @return local inference asset readiness status
     */
    AutoFaceModelStatus modelStatus();

    /**
     * Generates facial deformers for the specified part assignments inside a single native Editor
     * Undo step without opening any modal window.
     *
     * @param request explicit facial part-to-PartId assignments
     * @throws UnsupportedOperationException when Auto Facial Motion authoring is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default void generateDeformers(final AutoFaceDeformerRequest request) {
        throw new UnsupportedOperationException("Cubism Auto Facial Motion deformer generation is unavailable.");
    }

    /**
     * Generates XY (and optional 4-corner) facial motion keyforms for the specified facial
     * deformers inside a single native Editor Undo step after verifying local ONNX model files.
     *
     * @param request explicit deformer assignments and XY parameters
     * @throws IllegalStateException when required local ONNX model files are absent
     * @throws UnsupportedOperationException when Auto Facial Motion authoring is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default void generateMotion(final AutoFaceMotionRequest request) {
        throw new UnsupportedOperationException("Cubism Auto Facial Motion generation is unavailable.");
    }

    /**
     * Reads the current 7-region XY motion strength slider snapshot and whether an active
     * post-generation slider session is bound to the current model.
     *
     * @return current 7-region XY motion slider state
     * @throws UnsupportedOperationException when Auto Facial Motion slider access is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default AutoFaceMotionSliderState motionSliders() {
        throw new UnsupportedOperationException("Cubism Auto Facial Motion sliders are unavailable.");
    }

    /**
     * Adjusts one or more of the 7 facial motion region XY strength sliders for the active
     * post-generation session inside native Editor Undo ({@code AutoFaceDeformerSliderUndo})
     * without re-running ONNX inference.
     *
     * @param request region X/Y intensity adjustments ({@code 0..25})
     * @return updated 7-region XY motion slider state
     * @throws IllegalStateException when no active {@link #generateMotion} session exists for the
     *     current model or the session has been invalidated
     * @throws UnsupportedOperationException when Auto Facial Motion slider adjustment is
     *     unavailable
     */
    @CubismEditor(from = "5.0.00")
    default AutoFaceMotionSliderState adjustMotionSliders(final AutoFaceMotionSliderAdjustmentRequest request) {
        throw new UnsupportedOperationException("Cubism Auto Facial Motion slider adjustment is unavailable.");
    }
}

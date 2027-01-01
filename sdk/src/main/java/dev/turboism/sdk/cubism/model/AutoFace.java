package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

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
    default MotionSliderState motionSliders() {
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
    default MotionSliderState adjustMotionSliders(final MotionSliderAdjustmentRequest request) {
        throw new UnsupportedOperationException("Cubism Auto Facial Motion slider adjustment is unavailable.");
    }

    /**
     * Seven facial motion intensity regions exposed by Cubism's Auto Generation of Facial Motion
     * ({@code autoface}) XY slider controls on Cubism 5.0.00+.
     */
    @CubismEditor(from = "5.0.00")
    enum MotionRegion {
        /** Face base region (drives face and ear deformers). */
        FACE,
        /** Eye region (drives left and right eye deformers). */
        EYE,
        /** Eyebrow region (drives left and right brow deformers). */
        BROW,
        /** Ear region (drives left and right ear deformers). */
        EAR,
        /** Mouth region (drives mouth deformer). */
        MOUTH,
        /** Negative-direction nose region (drives nose deformer). */
        NOSE_MINUS,
        /** Positive-direction nose region (drives nose deformer). */
        NOSE_PLUS
    }

    /**
     * Inclusive integer value range for Cubism's Auto Facial Motion strength sliders (typically
     * {@code 0..25}).
     *
     * @param min inclusive minimum slider value
     * @param max inclusive maximum slider value
     */
    @CubismEditor(from = "5.0.00")
    record MotionSliderRange(int min, int max) {

        /**
         * Validates that {@code min} does not exceed {@code max}.
         *
         * @param min inclusive minimum slider value
         * @param max inclusive maximum slider value
         */
        public MotionSliderRange {
            if (min > max) {
                throw new IllegalArgumentException("min (" + min + ") must not exceed max (" + max + ")");
            }
        }
    }

    /**
     * Snapshot of Cubism's 7-region XY Auto Facial Motion strength sliders and whether a live
     * post-generation adjustment session is active for the current model.
     *
     * @param sessionActive {@code true} when a live {@code generateMotion} session is active and
     *     accepting slider adjustments without re-running ONNX inference
     * @param range inclusive integer range accepted by the native sliders
     * @param xIntensities current X-axis strength values keyed by facial motion region
     * @param yIntensities current Y-axis strength values keyed by facial motion region
     */
    @CubismEditor(from = "5.0.00")
    record MotionSliderState(
            boolean sessionActive,
            MotionSliderRange range,
            Map<MotionRegion, Integer> xIntensities,
            Map<MotionRegion, Integer> yIntensities) {

        /**
         * Validates non-null components and defensively copies intensity maps.
         *
         * @param sessionActive whether an active slider session is bound to the current model
         * @param range inclusive slider range
         * @param xIntensities X-axis intensities per region
         * @param yIntensities Y-axis intensities per region
         */
        public MotionSliderState {
            Objects.requireNonNull(range, "range");
            xIntensities = copyIntensities(xIntensities, "xIntensities");
            yIntensities = copyIntensities(yIntensities, "yIntensities");
        }

        private static Map<MotionRegion, Integer> copyIntensities(
                final Map<MotionRegion, Integer> source, final String name) {
            Objects.requireNonNull(source, name);
            final EnumMap<MotionRegion, Integer> copy = new EnumMap<>(MotionRegion.class);
            for (final Map.Entry<MotionRegion, Integer> entry : source.entrySet()) {
                copy.put(
                        Objects.requireNonNull(entry.getKey(), name + ".region"),
                        Objects.requireNonNull(entry.getValue(), name + ".value"));
            }
            return Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Request to adjust one or more of Cubism's 7-region XY Auto Facial Motion strength sliders
     * inside native Editor Undo ({@code AutoFaceDeformerSliderUndo}) without re-running ONNX
     * inference.
     *
     * @param xIntensities optional X-axis region strength updates ({@code 0..25})
     * @param yIntensities optional Y-axis region strength updates ({@code 0..25})
     */
    @CubismEditor(from = "5.0.00")
    record MotionSliderAdjustmentRequest(
            Map<MotionRegion, Integer> xIntensities, Map<MotionRegion, Integer> yIntensities) {

        /** Minimum allowed integer strength value on Cubism's native motion sliders. */
        public static final int MIN_INTENSITY = 0;

        /** Maximum allowed integer strength value on Cubism's native motion sliders. */
        public static final int MAX_INTENSITY = 25;

        /**
         * Validates that at least one region intensity is specified and that all values fall within
         * {@code [0, 25]}.
         *
         * @param xIntensities X-axis region strength updates (may be empty or {@code null})
         * @param yIntensities Y-axis region strength updates (may be empty or {@code null})
         */
        public MotionSliderAdjustmentRequest {
            xIntensities = copyAndValidate(xIntensities, "xIntensities");
            yIntensities = copyAndValidate(yIntensities, "yIntensities");
            if (xIntensities.isEmpty() && yIntensities.isEmpty()) {
                throw new IllegalArgumentException("At least one xIntensities or yIntensities entry must be provided");
            }
        }

        private static Map<MotionRegion, Integer> copyAndValidate(
                final Map<MotionRegion, Integer> source, final String name) {
            if (source == null || source.isEmpty()) {
                return Map.of();
            }
            final EnumMap<MotionRegion, Integer> copy = new EnumMap<>(MotionRegion.class);
            for (final Map.Entry<MotionRegion, Integer> entry : source.entrySet()) {
                final MotionRegion region = Objects.requireNonNull(entry.getKey(), name + ".region");
                final Integer value = Objects.requireNonNull(entry.getValue(), name + "." + region.name());
                if (value < MIN_INTENSITY || value > MAX_INTENSITY) {
                    throw new IllegalArgumentException(name + "." + region.name() + " must be between " + MIN_INTENSITY
                            + " and " + MAX_INTENSITY + ", got " + value);
                }
                copy.put(region, value);
            }
            return Collections.unmodifiableMap(copy);
        }
    }
}

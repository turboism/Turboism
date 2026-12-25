package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable headless line-info picking parameters ({@code LineInfoPickParam}) for sampling line
 * width and line center coordinates from an ArtMesh texture.
 *
 * @param colorDiffThreshold non-negative finite color difference threshold
 * @param maxLineWidth positive finite maximum line width to search
 * @param lineStep positive finite sampling step along the scan line
 * @param alphaThreshold finite alpha threshold in {@code [0, 1]}
 * @param searchRange non-negative finite search range around the sampling segment
 * @param ignoreInvisiblePoint whether to ignore invisible texture points during sampling
 */
@CubismEditor(from = "5.0.00")
public record ArtPathLineInfoPickParam(
        float colorDiffThreshold,
        float maxLineWidth,
        float lineStep,
        float alphaThreshold,
        float searchRange,
        boolean ignoreInvisiblePoint) {

    /**
     * Validates all line-info picking parameter bounds.
     *
     * @param colorDiffThreshold non-negative finite color difference threshold
     * @param maxLineWidth positive finite maximum line width
     * @param lineStep positive finite sampling step
     * @param alphaThreshold finite alpha threshold in {@code [0, 1]}
     * @param searchRange non-negative finite search range
     * @param ignoreInvisiblePoint whether invisible points are ignored
     */
    public ArtPathLineInfoPickParam {
        ModelContracts.requireFinite(colorDiffThreshold, "colorDiffThreshold");
        if (colorDiffThreshold < 0.0f) {
            throw new IllegalArgumentException("colorDiffThreshold must be non-negative: " + colorDiffThreshold);
        }
        ModelContracts.requireFinite(maxLineWidth, "maxLineWidth");
        if (maxLineWidth <= 0.0f) {
            throw new IllegalArgumentException("maxLineWidth must be positive: " + maxLineWidth);
        }
        ModelContracts.requireFinite(lineStep, "lineStep");
        if (lineStep <= 0.0f) {
            throw new IllegalArgumentException("lineStep must be positive: " + lineStep);
        }
        ModelContracts.requireFinite(alphaThreshold, "alphaThreshold");
        if (alphaThreshold < 0.0f || alphaThreshold > 1.0f) {
            throw new IllegalArgumentException("alphaThreshold must be in [0, 1]: " + alphaThreshold);
        }
        ModelContracts.requireFinite(searchRange, "searchRange");
        if (searchRange < 0.0f) {
            throw new IllegalArgumentException("searchRange must be non-negative: " + searchRange);
        }
    }

    /**
     * Returns the Cubism Editor native default {@code LineInfoPickParam} values.
     *
     * @return default picking parameters ({@code colorDiffThreshold=0.5}, {@code maxLineWidth=50.0},
     *     {@code lineStep=0.1}, {@code alphaThreshold=0.05}, {@code searchRange=100.0},
     *     {@code ignoreInvisiblePoint=true})
     */
    public static ArtPathLineInfoPickParam defaults() {
        return new ArtPathLineInfoPickParam(0.5f, 50.0f, 0.1f, 0.05f, 100.0f, true);
    }
}

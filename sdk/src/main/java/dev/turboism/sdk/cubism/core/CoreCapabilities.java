package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;

/**
 * Version-normalized Cubism Core public capabilities.
 *
 * @param parameterRepeat whether Cubism Core exposes parameter repeat flags (Cubism 5.3.00+)
 * @param drawableTypedFlags whether Cubism Core exposes typed drawable flags
 * @param mocInspection whether Cubism Core exposes MOC byte-level inspection
 * @param extendedBlendModes whether Cubism Core exposes 5.3 bit-packed extended color/alpha blend modes (Cubism 5.3.00+)
 * @param offscreenRendering whether Cubism Core exposes offscreen rendering projections (Cubism 5.3.00+)
 * @param partialUpdate whether Cubism Core exposes partial model updates (Cubism 5.2.00+)
 */
@CubismEditor
public record CoreCapabilities(
        boolean parameterRepeat,
        boolean drawableTypedFlags,
        boolean mocInspection,
        boolean extendedBlendModes,
        boolean offscreenRendering,
        boolean partialUpdate) {

    /**
     * Compatibility constructor for callers constructing the original three capability flags.
     *
     * @param parameterRepeat whether Cubism Core exposes parameter repeat flags
     * @param drawableTypedFlags whether Cubism Core exposes typed drawable flags
     * @param mocInspection whether Cubism Core exposes MOC byte-level inspection
     */
    public CoreCapabilities(
            final boolean parameterRepeat, final boolean drawableTypedFlags, final boolean mocInspection) {
        this(parameterRepeat, drawableTypedFlags, mocInspection, false, false, false);
    }

    /**
     * Returns whether the host Cubism Core supports parameter repeat.
     *
     * @return {@code true} when Cubism Core supports parameter repeat (Cubism 5.3.00+)
     */
    @CubismEditor(from = "5.3.00")
    @Override
    public boolean parameterRepeat() {
        return parameterRepeat;
    }

    /**
     * Returns whether the host Cubism Core supports extended color and alpha blend modes.
     *
     * @return {@code true} when Cubism Core exposes bit-packed 5.3 blend modes (Cubism 5.3.00+)
     */
    @CubismEditor(from = "5.3.00")
    @Override
    public boolean extendedBlendModes() {
        return extendedBlendModes;
    }

    /**
     * Returns whether the host Cubism Core supports offscreen rendering nodes.
     *
     * @return {@code true} when Cubism Core exposes offscreen rendering projections (Cubism 5.3.00+)
     */
    @CubismEditor(from = "5.3.00")
    @Override
    public boolean offscreenRendering() {
        return offscreenRendering;
    }

    /**
     * Returns whether the host Cubism Core supports partial model updates.
     *
     * @return {@code true} when Cubism Core exposes partial update factors (Cubism 5.2.00+)
     */
    @CubismEditor(from = "5.2.00")
    @Override
    public boolean partialUpdate() {
        return partialUpdate;
    }
}

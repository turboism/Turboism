package dev.turboism.plugin.frameanimation.domain;

/**
 * Alignment anchor point for frame mesh placement on canvas.
 */
public enum AnchorPoint {
    /** Center. */
    CENTER(0.5f, 0.5f),
    /** Bottom center. */
    BOTTOM_CENTER(0.5f, 0.0f),
    /** Top center. */
    TOP_CENTER(0.5f, 1.0f),
    /** Top left. */
    TOP_LEFT(0.0f, 1.0f),
    /** Bottom left. */
    BOTTOM_LEFT(0.0f, 0.0f);

    private final float u;
    private final float v;

    AnchorPoint(final float u, final float v) {
        this.u = u;
        this.v = v;
    }

    /**
     * Horizontal anchor coordinate in [0, 1].
     *
     * @return the anchor u
     */
    public float anchorU() {
        return u;
    }

    /**
     * Vertical anchor coordinate in [0, 1].
     *
     * @return the anchor v
     */
    public float anchorV() {
        return v;
    }
}

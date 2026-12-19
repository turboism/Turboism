package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;

/** Native modeling-guide orientation. */
@CubismEditor(from = "5.0.00")
public enum GuideOrientation {
    /** A horizontal native guide whose position is its document Y coordinate. */
    HORIZONTAL(0.0f),
    /** A vertical native guide whose position is its document X coordinate. */
    VERTICAL(90.0f);

    private final float baseAngleDegrees;

    GuideOrientation(final float baseAngleDegrees) {
        this.baseAngleDegrees = baseAngleDegrees;
    }

    /**
     * Returns the unrotated guide direction in degrees.
     *
     * @return zero for horizontal guides and ninety for vertical guides
     */
    public float baseAngleDegrees() {
        return baseAngleDegrees;
    }
}

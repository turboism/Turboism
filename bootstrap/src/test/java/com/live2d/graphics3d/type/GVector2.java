package com.live2d.graphics3d.type;

/**
 * Minimal vector fixture the bounding-box augmentation resolves through its reviewed offset
 * selectors.
 */
public final class GVector2 {

    /** Scales this offset; the reviewed descriptor returns a reference. */
    public final GVector2 times(final float factor) {
        return this;
    }

    /** Adds another offset; the reviewed descriptor takes and returns a reference. */
    public final GVector2 plus(final GVector2 other) {
        return this;
    }
}

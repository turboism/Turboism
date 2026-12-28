package dev.turboism.plugin.frameanimation.domain;

/** Canvas dimensions stay independent of texture resolution. */
public sealed interface FrameSource permits FrameItem, PreparedFrame {
    /**
     * Returns the mesh name for this frame.
     *
     * @return the name
     */
    String name();

    /**
     * Returns the original frame width in pixels.
     *
     * @return the width
     */
    int width();

    /**
     * Returns the original frame height in pixels.
     *
     * @return the height
     */
    int height();
}

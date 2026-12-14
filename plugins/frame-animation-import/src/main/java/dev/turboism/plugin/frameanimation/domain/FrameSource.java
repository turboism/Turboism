package dev.turboism.plugin.frameanimation.domain;

/** Canvas dimensions stay independent of texture resolution. */
public sealed interface FrameSource permits FrameItem, PreparedFrame {
    /** Returns the mesh name for this frame. */
    String name();

    /** Returns the original frame width in pixels. */
    int width();

    /** Returns the original frame height in pixels. */
    int height();
}

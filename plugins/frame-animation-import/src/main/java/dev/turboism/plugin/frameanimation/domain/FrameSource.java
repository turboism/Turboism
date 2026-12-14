package dev.turboism.plugin.frameanimation.domain;

/** Canvas dimensions stay independent of texture resolution. */
public sealed interface FrameSource permits FrameItem, AtlasFrame {
    String name();

    int width();

    int height();
}

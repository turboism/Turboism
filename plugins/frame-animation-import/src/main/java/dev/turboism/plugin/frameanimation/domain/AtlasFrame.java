package dev.turboism.plugin.frameanimation.domain;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;

/** Frames on one page share a single registration grant. */
public record AtlasFrame(
        String name, int width, int height, AuthorizedImageContent page, int x, int y, int tileWidth, int tileHeight)
        implements FrameSource {}

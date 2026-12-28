package dev.turboism.plugin.frameanimation.domain;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;

/**
 * Keeps the original canvas size separate from the texture budget.
 *
 * @param name the name
 * @param width the width
 * @param height the height
 * @param image the image
 */
public record PreparedFrame(String name, int width, int height, AuthorizedImageContent image) implements FrameSource {}

package dev.turboism.plugin.modelingguide;

import dev.turboism.sdk.ui.resource.UiRasterImage;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import javax.imageio.ImageIO;

/** Loads plugin-owned raster icons into the toolkit-neutral SDK image contract. */
final class PluginIconImages {

    private static final String RESOURCE_ROOT = "/";

    private PluginIconImages() {}

    /**
     * Loads one ARGB raster resource from the owning plugin's class loader.
     *
     * @param owner class whose resource lookup resolves the icon path
     * @param resourcePath absolute plugin resource path
     * @return the immutable raster image
     * @throws IllegalStateException when the resource is missing or not a readable image
     */
    static UiRasterImage load(final Class<?> owner, final String resourcePath) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(resourcePath, "resourcePath");
        final String absolutePath =
                resourcePath.startsWith(RESOURCE_ROOT) ? resourcePath : RESOURCE_ROOT + resourcePath;
        try (InputStream stream = owner.getResourceAsStream(absolutePath)) {
            if (stream == null) {
                throw new IllegalStateException("Plugin icon resource is missing: " + resourcePath);
            }
            final BufferedImage image = ImageIO.read(stream);
            if (image == null) {
                throw new IllegalStateException("Plugin icon resource is not a readable image: " + resourcePath);
            }
            final int width = image.getWidth();
            final int height = image.getHeight();
            return new UiRasterImage(width, height, image.getRGB(0, 0, width, height, null, 0, width));
        } catch (IOException failure) {
            throw new IllegalStateException("Plugin icon resource is unreadable: " + resourcePath, failure);
        }
    }
}

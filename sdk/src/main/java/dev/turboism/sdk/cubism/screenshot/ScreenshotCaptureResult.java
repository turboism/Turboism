package dev.turboism.sdk.cubism.screenshot;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import java.util.Objects;

/**
 * Result of one bounded preview capture; the id always matches the request.
 *
 * @param id the ID
 * @param image the image
 */
@CubismEditor
public record ScreenshotCaptureResult(RecentFileId id, ScreenshotImage image) {
    /**
     * Creates a new {@code ScreenshotCaptureResult} instance.
     *
     * @param id the ID
     * @param image the image
     */
    public ScreenshotCaptureResult {
        id = Objects.requireNonNull(id, "id");
        image = Objects.requireNonNull(image, "image");
    }
}

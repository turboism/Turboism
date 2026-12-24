package dev.turboism.sdk.cubism.recentpreview;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.ui.PanelView;
import java.util.Objects;

/**
 * Renderer-produced content for the recent-file hover popup of one project file.
 *
 * @param id the ID
 * @param view the view
 */
@CubismEditor
public record RecentPreviewContent(RecentFileId id, PanelView view) {
    /**
     * Creates a new {@code RecentPreviewContent} instance.
     *
     * @param id the ID
     * @param view the view
     */
    public RecentPreviewContent {
        id = Objects.requireNonNull(id, "id");
        view = Objects.requireNonNull(view, "view");
    }
}

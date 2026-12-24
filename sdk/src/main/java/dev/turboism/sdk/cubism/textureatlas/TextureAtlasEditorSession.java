package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Framework capability for inspecting and controlling the active native texture-atlas editor
 * session.
 */
@CubismEditor(from = "5.0.00")
public interface TextureAtlasEditorSession {

    /**
     * Summary of the whole active texture atlas (all pages).
     *
     * @return an optional summary
     */
    Optional<TextureAtlasSummary> summary();

    /**
     * Summary of the texture currently selected in the editor list, if any.
     *
     * @return an optional selected texture
     */
    Optional<TextureAtlasSummary> selectedTexture();

    /**
     * Reports whether the Texture Atlas editor window is currently open and showing.
     *
     * @return {@code true} if is window open, otherwise {@code false}
     */
    default boolean isWindowOpen() {
        return isAvailable();
    }

    /**
     * Opens the native Texture Atlas editor window for the active model document.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean openEditor() {
        return false;
    }

    /**
     * Returns every texture page in the open editor window with its placed model images.
     *
     * @return the pages
     */
    default List<TextureAtlasEditorPage> pages() {
        return List.of();
    }

    /**
     * Returns the zero-based index of the currently selected texture page, or -1 if unavailable.
     *
     * @return the selected page index
     */
    default int selectedPageIndex() {
        return -1;
    }

    /**
     * Switches the active texture tab in the open Texture Atlas editor window.
     *
     * @param pageIndex the page index
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean selectPage(final int pageIndex) {
        return false;
    }

    /**
     * Adds a new texture atlas page in the open Texture Atlas editor window.
     *
     * @param name optional page name (when {@code null} or blank, a default name is generated)
     * @param widthPixels page width in pixels (positive)
     * @param heightPixels page height in pixels (positive)
     * @return zero-based index of the added page, or {@code -1} if unavailable or failed
     */
    default int addPage(final String name, final int widthPixels, final int heightPixels) {
        return -1;
    }

    /**
     * Deletes a texture atlas page from the open Texture Atlas editor window.
     *
     * @param pageIndex zero-based index of the page to delete
     * @return {@code true} if the page was deleted
     */
    default boolean deletePage(final int pageIndex) {
        return false;
    }

    /**
     * Resizes an existing texture atlas page in the open Texture Atlas editor window.
     *
     * @param pageIndex zero-based index of the page to resize
     * @param widthPixels new page width in pixels (positive)
     * @param heightPixels new page height in pixels (positive)
     * @return {@code true} if the page was resized
     */
    default boolean resizePage(final int pageIndex, final int widthPixels, final int heightPixels) {
        return false;
    }

    /**
     * Runs automatic layout on the currently selected texture page using the active algorithm.
     *
     * @param options the options
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean runAutoLayout(final TextureAtlasAutoLayoutOptions options) {
        Objects.requireNonNull(options, "options");
        return false;
    }

    /**
     * Applies placement, rotation, scale, and optional page-move updates to model images inside the
     * open Texture Atlas editor window.
     *
     * @param transforms requested item transforms
     * @return count of model images updated
     */
    default int transformItems(final List<TextureAtlasItemTransform> transforms) {
        Objects.requireNonNull(transforms, "transforms");
        return 0;
    }

    /**
     * Confirms and closes the open Texture Atlas editor window, committing pending changes.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean confirmEditor() {
        return false;
    }

    /**
     * Cancels and closes the open Texture Atlas editor window, discarding pending changes.
     *
     * @return {@code true} if cancel editor, otherwise {@code false}
     */
    default boolean cancelEditor() {
        return false;
    }

    /**
     * Reports whether a live runtime backend backs this session.
     *
     * @return {@code false} when the backend backing this instance is
     *         unavailable, including the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static TextureAtlasEditorSession unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: every read reports empty. */
    enum Unavailable implements TextureAtlasEditorSession {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Optional<TextureAtlasSummary> summary() {
            return Optional.empty();
        }

        @Override
        public Optional<TextureAtlasSummary> selectedTexture() {
            return Optional.empty();
        }
    }
}

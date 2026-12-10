package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Framework capability for inspecting and controlling the active native texture-atlas editor
 * session.
 */
@CubismEditor(from = "5.2.00")
public interface TextureAtlasEditorSession {

    /** Summary of the whole active texture atlas (all pages). */
    Optional<TextureAtlasSummary> summary();

    /** Summary of the texture currently selected in the editor list, if any. */
    Optional<TextureAtlasSummary> selectedTexture();

    /** Reports whether the Texture Atlas editor window is currently open and showing. */
    default boolean isWindowOpen() {
        return isAvailable();
    }

    /** Opens the native Texture Atlas editor window for the active model document. */
    default boolean openEditor() {
        return false;
    }

    /** Returns every texture page in the open editor window with its placed model images. */
    default List<TextureAtlasEditorPage> pages() {
        return List.of();
    }

    /** Returns the zero-based index of the currently selected texture page, or -1 if unavailable. */
    default int selectedPageIndex() {
        return -1;
    }

    /** Switches the active texture tab in the open Texture Atlas editor window. */
    default boolean selectPage(final int pageIndex) {
        return false;
    }

    /** Runs automatic layout on the currently selected texture page using the active algorithm. */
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

    /** Confirms and closes the open Texture Atlas editor window, committing pending changes. */
    default boolean confirmEditor() {
        return false;
    }

    /** Cancels and closes the open Texture Atlas editor window, discarding pending changes. */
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

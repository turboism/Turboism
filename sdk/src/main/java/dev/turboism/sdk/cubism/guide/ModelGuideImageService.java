package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Runtime surface for managing non-exported Model Guide Images on the active modeling canvas.
 *
 * <p>Available on Cubism Editor 5.2.00 through 5.3.05. On earlier versions (5.0.00 through 5.1.03)
 * or when unbound, this service reports {@link #isAvailable()} as {@code false} and fails closed
 * without modifying the open model.</p>
 *
 * <p>All mutations execute on the Swing EDT inside native Editor Undo transactions.</p>
 */
@CubismEditor({"5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05"})
public interface ModelGuideImageService {

    /**
     * Lists all Model Guide Images on the active modeling document.
     *
     * @return immutable snapshot in host order, or empty when no modeling document is active or
     *     the service is unavailable
     */
    List<ModelGuideImage> list();

    /**
     * Imports an image onto the active modeling document as a Model Guide Image inside one native
     * Editor Undo transaction.
     *
     * @param request image name, encoded bytes, and initial display properties
     * @return immutable snapshot of the imported guide image
     */
    ModelGuideImage importImage(ModelGuideImageImportRequest request);

    /**
     * Sets visibility for one Model Guide Image inside one native Editor Undo transaction.
     *
     * @param id target guide image identity
     * @param visible desired visibility state
     * @return updated immutable guide image snapshot
     */
    ModelGuideImage setVisible(GuideImageId id, boolean visible);

    /**
     * Updates visibility, opacity, and/or 2D transform for one Model Guide Image inside one native
     * Editor Undo transaction.
     *
     * @param id target guide image identity
     * @param update partial property update
     * @return updated immutable guide image snapshot
     */
    ModelGuideImage update(GuideImageId id, ModelGuideImageUpdate update);

    /**
     * Removes one Model Guide Image from the active modeling document inside one native Editor
     * Undo transaction.
     *
     * @param id target guide image identity
     * @return {@code true} when the guide image existed and was removed
     */
    boolean remove(GuideImageId id);

    /**
     * Subscribes to event-driven Model Guide Image snapshot updates.
     *
     * <p>Callbacks run on the host UI thread. Listeners must return quickly and must not perform
     * blocking I/O.</p>
     *
     * @param listener receives each changed immutable guide image list
     * @return a registration whose closure removes the listener
     */
    Registration observe(Consumer<List<ModelGuideImage>> listener);

    /**
     * Reports whether a live runtime surface backs this instance on a supported Cubism version.
     *
     * @return {@code false} for the {@link #unavailable()} sentinel, unbound sessions, or Cubism
     *     versions earlier than 5.2.00
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the shared fail-closed sentinel.
     *
     * @return the unavailable sentinel service
     */
    static ModelGuideImageService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: every host mutation fails closed. */
    enum Unavailable implements ModelGuideImageService {
        /** Shared unavailable sentinel instance. */
        INSTANCE;

        private static final String MESSAGE = "modelGuideImageService is not available";

        @Override
        public List<ModelGuideImage> list() {
            return List.of();
        }

        @Override
        public ModelGuideImage importImage(final ModelGuideImageImportRequest request) {
            Objects.requireNonNull(request, "request");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ModelGuideImage setVisible(final GuideImageId id, final boolean visible) {
            Objects.requireNonNull(id, "id");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ModelGuideImage update(final GuideImageId id, final ModelGuideImageUpdate update) {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(update, "update");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public boolean remove(final GuideImageId id) {
            Objects.requireNonNull(id, "id");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public Registration observe(final Consumer<List<ModelGuideImage>> listener) {
            Objects.requireNonNull(listener, "listener");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public boolean isAvailable() {
            return false;
        }
    }
}

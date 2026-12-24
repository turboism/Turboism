package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Programmatic surface for reading, configuring, and observing Cubism Editor Onion Skin settings
 * and timeline Onion Skin markers.
 *
 * <p>Implementations execute host reads and writes on the Swing EDT and deliver {@link #observe}
 * notifications strictly via host event callbacks without timers or polling loops.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OnionSkinService {

    /**
     * Returns an immutable snapshot of Onion Skin settings across all views and active scene markers.
     *
     * @return current snapshot, or defaults when unavailable
     */
    OnionSkinSnapshot snapshot();

    /**
     * Returns the current Onion Skin settings for one editor view.
     *
     * @param view target editor view
     * @return current view settings
     */
    default OnionSkinViewSettings settings(final OnionSkinView view) {
        Objects.requireNonNull(view, "view");
        return snapshot().settingsFor(view);
    }

    /**
     * Applies a partial settings patch to one editor view and returns the updated view settings.
     *
     * @param view target editor view
     * @param patch partial settings update
     * @return updated immutable view settings
     */
    OnionSkinViewSettings updateSettings(OnionSkinView view, OnionSkinSettingsPatch patch);

    /**
     * Enables or disables Onion Skin preview for one editor view.
     *
     * @param view target editor view
     * @param enabled desired enabled state
     * @return the resulting enabled state
     */
    boolean setEnabled(OnionSkinView view, boolean enabled);

    /**
     * Returns the active animation scene's Onion Skin markers and lock state.
     *
     * @return current marker state, or {@link OnionSkinMarkerState#unavailable()} when no scene is active
     */
    OnionSkinMarkerState markers();

    /**
     * Adds an Onion Skin marker at the specified non-negative frame on the active animation scene.
     *
     * @param frame zero-based frame number ({@code >= 0})
     * @return updated marker state
     */
    OnionSkinMarkerState addMarker(int frame);

    /**
     * Removes an Onion Skin marker at the specified frame on the active animation scene.
     *
     * @param frame zero-based frame number ({@code >= 0})
     * @return updated marker state
     */
    OnionSkinMarkerState removeMarker(int frame);

    /**
     * Sets whether Onion Skin markers are locked on the active animation scene.
     *
     * @param locked desired lock state
     * @return updated marker state
     */
    OnionSkinMarkerState setMarkersLocked(boolean locked);

    /**
     * Navigates the active animation timeline to the next or previous Onion Skin marker.
     *
     * @param direction navigation direction
     * @return the frame navigated to, or empty if no marker exists in that direction
     */
    Optional<Integer> navigateMarker(OnionSkinMarkerDirection direction);

    /**
     * Subscribes to event-driven Onion Skin snapshot updates.
     *
     * <p>Callbacks run on the host UI thread. Listeners must return quickly and must not perform
     * blocking I/O.</p>
     *
     * @param listener receives each changed immutable snapshot
     * @return a registration whose closure removes the listener
     */
    Registration observe(Consumer<OnionSkinSnapshot> listener);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} for the {@link #unavailable()} sentinel or an unbound host bridge
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the shared fail-closed sentinel.
     *
     * @return the unavailable sentinel service
     */
    static OnionSkinService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: every host mutation fails closed. */
    enum Unavailable implements OnionSkinService {
        /** Shared unavailable sentinel instance. */
        INSTANCE;

        private static final String MESSAGE = "onionSkin service is not available";

        @Override
        public OnionSkinSnapshot snapshot() {
            return OnionSkinSnapshot.defaults();
        }

        @Override
        public OnionSkinViewSettings updateSettings(final OnionSkinView view, final OnionSkinSettingsPatch patch) {
            Objects.requireNonNull(view, "view");
            Objects.requireNonNull(patch, "patch");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public boolean setEnabled(final OnionSkinView view, final boolean enabled) {
            Objects.requireNonNull(view, "view");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public OnionSkinMarkerState markers() {
            return OnionSkinMarkerState.unavailable();
        }

        @Override
        public OnionSkinMarkerState addMarker(final int frame) {
            if (frame < 0) {
                throw new IllegalArgumentException("frame must be >= 0: " + frame);
            }
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public OnionSkinMarkerState removeMarker(final int frame) {
            if (frame < 0) {
                throw new IllegalArgumentException("frame must be >= 0: " + frame);
            }
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public OnionSkinMarkerState setMarkersLocked(final boolean locked) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public Optional<Integer> navigateMarker(final OnionSkinMarkerDirection direction) {
            Objects.requireNonNull(direction, "direction");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public Registration observe(final Consumer<OnionSkinSnapshot> listener) {
            Objects.requireNonNull(listener, "listener");
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public boolean isAvailable() {
            return false;
        }
    }
}

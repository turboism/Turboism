package dev.turboism.adapter.cubism.onionskin;

import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerDirection;
import dev.turboism.sdk.cubism.onionskin.OnionSkinMarkerState;
import dev.turboism.sdk.cubism.onionskin.OnionSkinService;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSettingsPatch;
import dev.turboism.sdk.cubism.onionskin.OnionSkinSnapshot;
import dev.turboism.sdk.cubism.onionskin.OnionSkinView;
import dev.turboism.sdk.cubism.onionskin.OnionSkinViewSettings;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Plugin-facing runtime facade over {@link NativeOnionSkinBridge}.
 *
 * <p>All host reads and writes run on the Swing EDT via {@link EdtDispatch}. Observer
 * registrations receive immutable snapshots through strictly event-driven callbacks.</p>
 */
public final class RuntimeOnionSkinService implements OnionSkinService {

    private final NativeOnionSkinBridge bridge;
    private final RuntimeOnionSkinState state;

    /**
     * Creates a runtime Onion Skin service bound to the given bridge and event-driven state.
     *
     * @param bridge verified native Onion Skin bridge
     * @param state event-driven state holder
     */
    public RuntimeOnionSkinService(final NativeOnionSkinBridge bridge, final RuntimeOnionSkinState state) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.state = Objects.requireNonNull(state, "state");
    }

    @Override
    public OnionSkinSnapshot snapshot() {
        if (!isAvailable()) {
            return OnionSkinSnapshot.defaults();
        }
        return EdtDispatch.call("onionSkin snapshot", bridge::readSnapshot);
    }

    @Override
    public OnionSkinViewSettings updateSettings(final OnionSkinView view, final OnionSkinSettingsPatch patch) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(patch, "patch");
        requireAvailable();
        return EdtDispatch.call("onionSkin updateSettings", () -> bridge.updateSettings(view, patch));
    }

    @Override
    public boolean setEnabled(final OnionSkinView view, final boolean enabled) {
        Objects.requireNonNull(view, "view");
        requireAvailable();
        return EdtDispatch.call("onionSkin setEnabled", () -> bridge.setEnabled(view, enabled));
    }

    @Override
    public OnionSkinMarkerState markers() {
        if (!isAvailable()) {
            return OnionSkinMarkerState.unavailable();
        }
        return EdtDispatch.call("onionSkin markers", bridge::readMarkers);
    }

    @Override
    public OnionSkinMarkerState addMarker(final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame must be >= 0: " + frame);
        }
        requireAvailable();
        return EdtDispatch.call("onionSkin addMarker", () -> bridge.addMarker(frame));
    }

    @Override
    public OnionSkinMarkerState removeMarker(final int frame) {
        if (frame < 0) {
            throw new IllegalArgumentException("frame must be >= 0: " + frame);
        }
        requireAvailable();
        return EdtDispatch.call("onionSkin removeMarker", () -> bridge.removeMarker(frame));
    }

    @Override
    public OnionSkinMarkerState setMarkersLocked(final boolean locked) {
        requireAvailable();
        return EdtDispatch.call("onionSkin setMarkersLocked", () -> bridge.setMarkersLocked(locked));
    }

    @Override
    public Optional<Integer> navigateMarker(final OnionSkinMarkerDirection direction) {
        Objects.requireNonNull(direction, "direction");
        requireAvailable();
        return EdtDispatch.call("onionSkin navigateMarker", () -> bridge.navigateMarker(direction));
    }

    @Override
    public Registration observe(final Consumer<OnionSkinSnapshot> listener) {
        Objects.requireNonNull(listener, "listener");
        requireAvailable();
        EdtDispatch.call("onionSkin attachCallbacks", () -> {
            bridge.ensureCallbacksAttached();
            return null;
        });
        return state.observe(listener);
    }

    @Override
    public boolean isAvailable() {
        return bridge.isAvailable();
    }

    /** Detaches host change callbacks and resets cached Onion Skin session state. */
    public void resetSession() {
        EdtDispatch.call("onionSkin resetSession", () -> {
            bridge.resetSession();
            return null;
        });
    }

    private void requireAvailable() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("onionSkin service is not available");
        }
    }
}

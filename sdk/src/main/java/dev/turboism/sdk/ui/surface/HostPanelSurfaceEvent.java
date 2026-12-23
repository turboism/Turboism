package dev.turboism.sdk.ui.surface;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/** Lifecycle event emitted when a supported native host panel surface opens or closes. */
@CubismEditor
public record HostPanelSurfaceEvent(Kind kind, HostPanelSurface surface) {

    public HostPanelSurfaceEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(surface, "surface");
    }

    /** Lifecycle transition of a native host panel surface. */
    public enum Kind {
        /** The host constructed the panel surface. */
        OPENED,
        /** The host closed or detached the panel surface. */
        CLOSED
    }
}

package dev.turboism.ui.overlay;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;

/**
 * Host realization contract for {@link dev.turboism.ui.host.EditorUiFamily#OVERLAY_STATUS}.
 */
public interface CanvasOverlayHostOperations {

    /**
     * Installs the initial set of active canvas overlay entries on the host.
     *
     * @param entries active overlay entries
     * @return registration detaching the overlay host bridge on close
     */
    Registration install(List<CanvasOverlayEntry> entries);

    /**
     * Incrementally reconciles the active canvas overlay entries in place.
     *
     * @param entries updated overlay entries
     * @param existing active host registration
     * @return active registration, or {@code null} when {@code entries} is empty and closed
     */
    Registration reconcile(List<CanvasOverlayEntry> entries, Registration existing);
}

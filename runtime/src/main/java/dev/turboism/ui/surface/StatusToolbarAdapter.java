package dev.turboism.ui.surface;

import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasHintNotification;
import dev.turboism.sdk.ui.StatusNotification;
import java.util.Objects;

/**
 * Adapter seam for command-style host UI status notifications.
 */
public interface StatusToolbarAdapter {

    /**
     * Returns an adapter without a live host; every call returns {@code ADAPTER_UNAVAILABLE}.
     *
     * @return the safe mode
     */
    static StatusToolbarAdapter safeMode() {
        return new StatusToolbarAdapter() {
            @Override
            public AdapterResult<Registration> notifyStatus(final StatusNotification notification) {
                Objects.requireNonNull(notification, "notification");
                return AdapterResult.unavailable(SafeModeDiagnostic.adapterUnavailable(Capability.STATUS_NOTIFY.id()));
            }

            @Override
            public AdapterResult<Registration> notifyCanvasHint(final CanvasHintNotification notification) {
                Objects.requireNonNull(notification, "notification");
                return AdapterResult.unavailable(SafeModeDiagnostic.adapterUnavailable(Capability.CANVAS_HINT.id()));
            }
        };
    }

    /**
     * Posts a status-bar notification through the host.
     *
     * @param notification the notification to display
     * @return an available result carrying the registration that owns the posted
     *         notification, or an unavailable result when the capability cannot be served
     */
    AdapterResult<Registration> notifyStatus(StatusNotification notification);

    /**
     * Posts a canvas hint notification through the host.
     *
     * <p>The default reports {@link Capability#CANVAS_HINT} as unavailable; only hosts that
     * actually expose the hint surface override it.</p>
     *
     * @param notification the hint to display, non-null
     * @return an available result carrying the owning registration, or an unavailable result
     * @throws NullPointerException if {@code notification} is null
     */
    default AdapterResult<Registration> notifyCanvasHint(final CanvasHintNotification notification) {
        Objects.requireNonNull(notification, "notification");
        return AdapterResult.unavailable(SafeModeDiagnostic.capabilityUnavailable(Capability.CANVAS_HINT.id()));
    }

    /** The host capabilities this adapter can be gated by. */
    enum Capability {
        /** Status notify. */
        STATUS_NOTIFY("ui.status.notify"),
        /** Canvas hint. */
        CANVAS_HINT("ui.canvas.hint");

        private final String id;

        Capability(final String id) {
            this.id = id;
        }

        /** @return the capability ID this constant is gated by, as declared in plugin manifests. */
        public String id() {
            return id;
        }
    }

    /** The raw host call surface this adapter guards. */
    interface HostOperations {
        /**
         * @return the host application version string reported in diagnostics
         */
        String hostVersion();

        /**
         * @param capability the capability being probed
         * @return {@code true} when the bound contract admitted this host's capability
         */
        boolean supports(Capability capability);

        /**
         * @param notification the notification to display
         * @return the registration owning the posted notification
         */
        Registration notifyStatus(StatusNotification notification);

        /**
         * @param notification the hint to display
         * @return the registration owning the posted hint
         * @throws UnsupportedOperationException by default, for hosts without the hint surface
         */
        default Registration notifyCanvasHint(final CanvasHintNotification notification) {
            throw new UnsupportedOperationException("canvas hints are not available");
        }
    }
}

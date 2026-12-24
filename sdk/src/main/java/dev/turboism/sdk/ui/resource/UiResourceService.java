package dev.turboism.sdk.ui.resource;

import java.util.Objects;
import java.util.Optional;

/**
 * Bounded native display-resource service. No paths, image bytes or native objects are exposed.
 *
 * <p>Availability is a snapshot, not a reservation: the renderer must revalidate its own current
 * binding and retain text fallback. Implementations must not perform blocking host IO in this
 * query; validation and decoded-image ownership belong to the Runtime provider.</p>
 */
public interface UiResourceService {
    /**
     * Creates a host-independent reference, including when the provider is unavailable.
     *
     * @param icon the icon
     * @return the cubism icon
     */
    default UiIconRef cubismIcon(final CubismIcon icon) {
        return new UiIconRef(icon);
    }

    /**
     * Returns current cached availability without exporting the resource.
     *
     * @param reference the reference
     * @return the availability
     */
    UiIconAvailability availability(UiIconRef reference);

    /**
     * Returns a detached ARGB raster copy of the resolved Cubism icon when available.
     *
     * <p>The returned image carries no host handle or toolkit reference and may be empty when the
     * icon is unavailable or not yet cached.</p>
     *
     * @param reference the reference
     * @return an optional icon image
     */
    default Optional<UiRasterImage> iconImage(final UiIconRef reference) {
        Objects.requireNonNull(reference, "reference");
        return Optional.empty();
    }

    /**
     * Fail-closed compatibility default for runtimes without an installed resource provider.
     *
     * @return the unavailable
     */
    static UiResourceService unavailable() {
        return UnavailableUiResourceService.INSTANCE;
    }
}

final class UnavailableUiResourceService implements UiResourceService {
    static final UiResourceService INSTANCE = new UnavailableUiResourceService();

    private UnavailableUiResourceService() {}

    @Override
    public UiIconAvailability availability(final UiIconRef reference) {
        Objects.requireNonNull(reference, "reference");
        return UiIconAvailability.SERVICE_UNAVAILABLE;
    }
}

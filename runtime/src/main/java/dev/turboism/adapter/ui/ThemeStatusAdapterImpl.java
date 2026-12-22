package dev.turboism.adapter.ui;

import dev.turboism.adapter.AdapterCallGuard;
import dev.turboism.adapter.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link ThemeStatusAdapter}: either a live host binding or a permanent safe mode.
 *
 * <p>A read is served only when the bound contract admitted
 * {@link ThemeStatusAdapter#CAPABILITY_ID} and the host reports theme-status reads as supported.
 * Host failures are converted to diagnostics rather than propagated, so callers never see a host
 * exception.</p>
 */
public final class ThemeStatusAdapterImpl implements ThemeStatusAdapter {

    private final Optional<HostOperations> host;

    private ThemeStatusAdapterImpl(final Optional<HostOperations> host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * @param host live theme-status host operations
     * @return an adapter bound to the given host, still subject to per-call capability gating
     * @throws NullPointerException if {@code host} is null
     */
    public static ThemeStatusAdapter connected(final HostOperations host) {
        return new ThemeStatusAdapterImpl(Optional.of(Objects.requireNonNull(host, "host")));
    }

    /**
     * @return an adapter with no host behind it; {@code themeStatus()} always reports
     *     {@link SafeModeDiagnostic.Code#ADAPTER_UNAVAILABLE}
     */
    public static ThemeStatusAdapter safeMode() {
        return new ThemeStatusAdapterImpl(Optional.empty());
    }

    @Override
    public AdapterResult<Optional<ThemeStatusSnapshot>> themeStatus() {
        return AdapterCallGuard.call(
                host,
                CAPABILITY_ID,
                HostOperations::supportsThemeStatusRead,
                HostOperations::themeStatus,
                "Host theme-status adapter call failed safely.");
    }
}

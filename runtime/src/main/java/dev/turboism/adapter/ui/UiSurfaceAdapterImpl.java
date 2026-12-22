package dev.turboism.adapter.ui;

import dev.turboism.adapter.AdapterCallGuard;
import dev.turboism.adapter.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link UiSurfaceAdapter}: either a live host binding or a permanent safe mode.
 *
 * <p>Dialog and file-chooser calls are gated per capability on the bound contract, and every
 * host failure is converted into a diagnostic -- an {@link AdapterHostException} into its own
 * diagnostic, any other {@link RuntimeException} into a validation failure -- so no host exception
 * reaches the caller.</p>
 */
public final class UiSurfaceAdapterImpl implements UiSurfaceAdapter {

    private final Optional<HostOperations> host;

    private UiSurfaceAdapterImpl(final Optional<HostOperations> host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * @param host live UI host operations
     * @return an adapter bound to the given host, still subject to per-call capability gating
     * @throws NullPointerException if {@code host} is null
     */
    public static UiSurfaceAdapter connected(final HostOperations host) {
        return new UiSurfaceAdapterImpl(Optional.of(Objects.requireNonNull(host, "host")));
    }

    /**
     * @return an adapter with no host behind it; every operation reports
     *     {@link SafeModeDiagnostic.Code#ADAPTER_UNAVAILABLE} for its capability
     */
    public static UiSurfaceAdapter safeMode() {
        return new UiSurfaceAdapterImpl(Optional.empty());
    }

    private static final String FAILURE_MESSAGE = "Host UI adapter call failed safely.";

    @Override
    public AdapterResult<Registration> openDialog(final DialogRequest request) {
        Objects.requireNonNull(request, "request");
        return AdapterCallGuard.call(
                host,
                Capability.DIALOG_CONTRIBUTE.id(),
                operations -> operations.supports(Capability.DIALOG_CONTRIBUTE),
                operations -> operations.openDialog(request),
                FAILURE_MESSAGE);
    }

    @Override
    public AdapterResult<Boolean> confirmDialog(final DialogRequest request) {
        Objects.requireNonNull(request, "request");
        return AdapterCallGuard.call(
                host,
                Capability.DIALOG_CONTRIBUTE.id(),
                operations -> operations.supports(Capability.DIALOG_CONTRIBUTE),
                operations -> operations.confirmDialog(request),
                FAILURE_MESSAGE);
    }

    @Override
    public AdapterResult<Optional<String>> requestFile(final FileChooserRequest request) {
        Objects.requireNonNull(request, "request");
        return AdapterCallGuard.call(
                host,
                Capability.FILE_CHOOSER_REQUEST.id(),
                operations -> operations.supports(Capability.FILE_CHOOSER_REQUEST),
                operations -> operations.requestFile(request),
                FAILURE_MESSAGE);
    }
}

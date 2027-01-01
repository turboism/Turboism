package dev.turboism.adapter.ui;

import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasHintNotification;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link StatusToolbarAdapter} that either wraps live host operations or serves a
 * permanently-degraded safe mode.
 *
 * <p>Every call is gated on the bound contract's capability. Host failures never escape -- an
 * {@link AdapterHostException} becomes its own diagnostic and any other {@link RuntimeException}
 * becomes a validation-failure diagnostic with runtime-authored text.</p>
 */
public final class StatusToolbarAdapterImpl implements StatusToolbarAdapter {

    private final Optional<HostOperations> host;

    private StatusToolbarAdapterImpl(final Optional<HostOperations> host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * @param host live host operations to delegate to; per-call capability gating still applies,
     *     so a connected adapter can still return diagnostics
     * @return an adapter bound to the given host
     * @throws NullPointerException if {@code host} is null
     */
    public static StatusToolbarAdapter connected(final HostOperations host) {
        return new StatusToolbarAdapterImpl(Optional.of(Objects.requireNonNull(host, "host")));
    }

    /**
     * Verified-CX composition seam for the reviewed exact-version (5.2.03,
     * 5.3.02 or 5.3.03) status slice: wraps the
     * package-private native operations over a resolver-backed access. Per-call
     * capability gating still applies through {@link #notifyStatus}.
     *
     * @param hostVersion the host version
     * @param access the access
     * @return the connected verified cx
     */
    public static StatusToolbarAdapter connectedVerifiedCx(
            final String hostVersion, final CxStatusBarHostAccess access) {
        return connected(new CxStatusBarHostOperations(hostVersion, access));
    }

    /**
     * Connects a status adapter to a proved mapping, retaining the real host identity.
     *
     * @param resolver the complete status-bar resolver admitted by the runtime
     * @return an adapter bound to that resolver's declared host and mapping generation
     */
    public static StatusToolbarAdapter connectedVerifiedCx(
            final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        if (!resolver.authorizes(
                dev.turboism.mapping.verification.StatusBarVerificationManifest.ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.StatusBarVerificationManifest.CAPABILITY_IDS,
                dev.turboism.mapping.verification.StatusBarVerificationManifest.REQUIRED_ALIASES)) {
            throw new IllegalArgumentException("complete status-bar contract is required");
        }
        return connected(
                new CxStatusBarHostOperations(resolver.cubismVersion(), new VerifiedCxStatusBarHostAccess(resolver)));
    }

    /**
     * @return an adapter with no host behind it; every call returns an
     *     {@link SafeModeDiagnostic.Code#ADAPTER_UNAVAILABLE} diagnostic
     */
    public static StatusToolbarAdapter safeMode() {
        return new StatusToolbarAdapterImpl(Optional.empty());
    }

    private static final String FAILURE_MESSAGE = "Host status/toolbar adapter call failed safely.";

    @Override
    public AdapterResult<Registration> notifyStatus(final StatusNotification notification) {
        Objects.requireNonNull(notification, "notification");
        return AdapterCallGuard.call(
                host,
                Capability.STATUS_NOTIFY.id(),
                operations -> operations.supports(Capability.STATUS_NOTIFY),
                operations -> operations.notifyStatus(notification),
                FAILURE_MESSAGE);
    }

    @Override
    public AdapterResult<Registration> notifyCanvasHint(final CanvasHintNotification notification) {
        Objects.requireNonNull(notification, "notification");
        return AdapterCallGuard.call(
                host,
                Capability.CANVAS_HINT.id(),
                operations -> operations.supports(Capability.CANVAS_HINT),
                operations -> operations.notifyCanvasHint(notification),
                FAILURE_MESSAGE);
    }
}

package dev.turboism.adapter.cubism.workspace;

import dev.turboism.adapter.ui.AdapterCallGuard;
import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.sdk.cubism.RenderStatusSnapshot;
import java.util.Objects;
import java.util.Optional;

/**
 * Adapter seam for read-only render status.
 * Used by render-status and overlay consumers.
 */
public interface RenderStatusAdapter {

    /** Capability id. */
    String CAPABILITY_ID = "cubism.render.status.read";
    /** Adapter slice id. */
    String ADAPTER_SLICE_ID = "adapter.render-status.readonly";

    /**
     * @return an available result carrying the observed render status (empty when the host
     *         has none to report), or an unavailable result whose diagnostic explains the
     *         failed read; never null
     */
    AdapterResult<Optional<RenderStatusSnapshot>> renderStatus();

    /**
     * The raw host call surface this adapter guards.
     *
     * <p>Implementations talk to the real Editor; callers must go through
     * {@link RenderStatusAdapter} so the capability check is applied and host failures become
     * diagnostics instead of exceptions.</p>
     */
    interface HostOperations {
        /**
         * @return {@code true} when the bound contract admitted this host's render-status read surface
         */
        boolean supportsRenderStatusRead();

        /**
         * @return the render status observed on the host; empty when none is reported
         * @throws AdapterHostException when the host call fails with a known diagnostic
         */
        Optional<RenderStatusSnapshot> renderStatus();
    }

    /**
     * Guarded implementation of {@link RenderStatusAdapter}.
     *
     * <p>Every read checks the reviewed host version and the render-status capability before
     * issuing the data read — the gate itself already calls
     * {@code hostVersion()} and the capability probe, so admission gates the
     * data read, not all host access. {@link AdapterHostException} and unexpected runtime
     * failures become unavailable results.</p>
     */
    final class Impl implements RenderStatusAdapter {
        private final Optional<HostOperations> host;

        private Impl(final Optional<HostOperations> host) {
            this.host = Objects.requireNonNull(host, "host");
        }

        /**
         * An adapter that reads through the given host operations.
         *
         * <p>Calls are still guarded: the bound contract's capability is probed before any read,
         * so a connected adapter can still answer unavailable.
         *
         * @param host the live host operations, non-null
         * @return an adapter bound to that host
         * @throws NullPointerException if {@code host} is null
         */
        public static RenderStatusAdapter connected(final HostOperations host) {
            return new Impl(Optional.of(Objects.requireNonNull(host, "host")));
        }

        /**
         * An adapter for when no host is attached.
         *
         * <p>Every read returns an unavailable result carrying a safe-mode diagnostic; nothing is
         * ever called on the render-status host.
         *
         * @return a host-free adapter that never fails
         */
        public static RenderStatusAdapter safeMode() {
            return new Impl(Optional.empty());
        }

        @Override
        public AdapterResult<Optional<RenderStatusSnapshot>> renderStatus() {
            return AdapterCallGuard.call(
                    host,
                    CAPABILITY_ID,
                    HostOperations::supportsRenderStatusRead,
                    HostOperations::renderStatus,
                    "Host render-status adapter call failed safely.");
        }
    }
}

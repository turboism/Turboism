package dev.turboism.adapter.cubism.workspace;

import dev.turboism.adapter.ui.AdapterCallGuard;
import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Adapter seam for read-only clip-mask snapshots.
 * Used by clip-mask inspection consumers.
 */
public interface ClipMaskReadAdapter {

    /** Capability id. */
    String CAPABILITY_ID = "cubism.clipmask.read";
    /** Adapter slice id. */
    String ADAPTER_SLICE_ID = "adapter.clipmask.readonly";

    /**
     * Reads the current clip-mask snapshot list from the host.
     *
     * @return an available result carrying the observed snapshots, or an unavailable
     *         result whose diagnostic says why the host could not be read; never null
     */
    AdapterResult<List<ClipMaskSnapshot>> clipMasks();

    /**
     * The raw host call surface this adapter guards.
     *
     * <p>Implementations talk to the real Editor; callers must go through
     * {@link ClipMaskReadAdapter} so the capability check is applied and host failures
     * become diagnostics instead of exceptions.</p>
     */
    interface HostOperations {
        /**
         * @return the host application version string reported in diagnostics
         */
        String hostVersion();

        /**
         * @return {@code true} when the bound contract admitted this host's clip-mask read surface
         */
        boolean supportsClipMaskRead();

        /**
         * @return the clip-mask snapshots observed on the host; may be empty, never null
         * @throws AdapterHostException when the host call fails with a known diagnostic
         */
        List<ClipMaskSnapshot> clipMasks();
    }

    /**
     * Guarded implementation of {@link ClipMaskReadAdapter}.
     *
     * <p>Every read checks the reviewed host version and the clip-mask capability before
     * issuing the clip-mask data read — the gate itself already calls
     * {@link HostOperations#hostVersion()} and
     * {@link HostOperations#supportsClipMaskRead()}, so admission gates the data read, not
     * all host access. Observed lists are copied defensively, and
     * {@link AdapterHostException} and unexpected runtime failures become unavailable
     * results.</p>
     */
    final class Impl implements ClipMaskReadAdapter {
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
        public static ClipMaskReadAdapter connected(final HostOperations host) {
            return new Impl(Optional.of(Objects.requireNonNull(host, "host")));
        }

        /**
         * An adapter for when no host is attached.
         *
         * <p>Every read returns an unavailable result carrying a safe-mode diagnostic; nothing is
         * ever called on the clip-mask host.
         *
         * @return a host-free adapter that never fails
         */
        public static ClipMaskReadAdapter safeMode() {
            return new Impl(Optional.empty());
        }

        @Override
        public AdapterResult<List<ClipMaskSnapshot>> clipMasks() {
            return AdapterCallGuard.call(
                    host,
                    CAPABILITY_ID,
                    HostOperations::supportsClipMaskRead,
                    operations -> List.copyOf(operations.clipMasks()),
                    "Host clip-mask adapter call failed safely.");
        }
    }
}

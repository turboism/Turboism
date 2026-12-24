package dev.turboism.internal.core;

import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Internal UI boundary for installing framework updates. No filesystem or network work on the UI thread. */
public interface CoreFrameworkUpdates extends AutoCloseable {
    /**
     * User-visible update lifecycle. {@code STAGED} means verified bytes are ready;
     * {@code APPLY_PENDING} means application is scheduled after the current Cubism process exits.
     * {@code UNAVAILABLE} means this installation cannot use framework self-update.
     */
    enum Phase {
        /** Unavailable option. */
        UNAVAILABLE,
        /** Idle option. */
        IDLE,
        /** Downloading option. */
        DOWNLOADING,
        /** Staged option. */
        STAGED,
        /** Apply pending option. */
        APPLY_PENDING,
        /** Cancelled option. */
        CANCELLED,
        /** Failed option. */
        FAILED
    }

    /**
     * Immutable progress for the framework update window.
     *
     * @param phase current update phase
     * @param version target version, or an empty string before a target is known
     * @param verifiedBytes bytes verified against the authenticated target, never greater than the total
     * @param totalBytes authenticated target size, zero before the plan is available
     * @param downloadedBytes network bytes received for this update, never greater than the download total
     * @param downloadTotalBytes total network bytes planned for download, zero before the plan is available
     * @param detail diagnostic or status text, empty when none is available
     */
    record Snapshot(
            Phase phase,
            String version,
            long verifiedBytes,
            long totalBytes,
            long downloadedBytes,
            long downloadTotalBytes,
            String detail) {
        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param phase the phase
         * @param version the version
         * @param verifiedBytes the verified bytes
         * @param totalBytes the total bytes
         * @param detail the detail
         */
        public Snapshot(
                final Phase phase,
                final String version,
                final long verifiedBytes,
                final long totalBytes,
                final String detail) {
            this(phase, version, verifiedBytes, totalBytes, verifiedBytes, totalBytes, detail);
        }

        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param phase the phase
         * @param version the version
         * @param verifiedBytes the verified bytes
         * @param totalBytes the total bytes
         * @param downloadedBytes the downloaded bytes
         * @param downloadTotalBytes the download total bytes
         * @param detail the detail
         */
        public Snapshot {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(detail, "detail");
            if (verifiedBytes < 0 || totalBytes < 0 || verifiedBytes > totalBytes) {
                throw new IllegalArgumentException("Invalid verified progress");
            }
            if (downloadedBytes < 0 || downloadTotalBytes < 0 || downloadedBytes > downloadTotalBytes) {
                throw new IllegalArgumentException("Invalid download progress");
            }
        }
    }

    /**
     * Reads the current status without performing network or filesystem work.
     *
     * @return the latest immutable progress snapshot
     */
    Snapshot snapshot();

    /**
     * Starts or joins background verification and download of the discovered update.
     *
     * @return completion with the resulting phase; downloading does not schedule installation
     */
    CompletionStage<Snapshot> download();

    /**
     * Downloads one offered version instead of the channel's latest release.
     *
     * <p>Implementations that cannot target a specific version keep the latest behavior.</p>
     *
     * @param version offered version text, or an empty string for the latest release
     * @return completion with the resulting phase; downloading does not schedule installation
     */
    default CompletionStage<Snapshot> download(final String version) {
        Objects.requireNonNull(version, "version");
        return download();
    }

    /**
     * Discards an uncommitted download or staged update so another target can be prepared.
     *
     * <p>A scheduled next-launch installation is never cancelled. Implementations without
     * staging keep this as a no-op.</p>
     */
    default void reset() {}

    /** Requests cancellation of an active download without closing Cubism or changing installed files. */
    void cancel();
    /**
     * Schedules application after a user-controlled exit. Must never close Cubism or discard unsaved work.
     *
     * @return the install on exit
     */
    CompletionStage<Snapshot> installOnExit();

    /**
     * Registers for progress and immediately delivers the current snapshot on the calling thread.
     * Later callbacks run on the publishing thread; UI listeners must dispatch to the UI thread.
     *
     * @param listener non-null progress consumer
     * @return registration whose closure unregisters the consumer
     */
    Registration subscribe(Consumer<Snapshot> listener);

    @Override
    default void close() {}

    /**
     * Returns the inert service for installations without a usable self-update capability.
     *
     * @return the shared service that always reports {@link Phase#UNAVAILABLE}
     */
    static CoreFrameworkUpdates unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Returns an inert service that explains why framework self-update is unavailable.
     *
     * @param detail diagnostic reason shown in the update window, or blank for the shared sentinel
     * @return an inert service reporting {@link Phase#UNAVAILABLE} with {@code detail}
     */
    static CoreFrameworkUpdates unavailable(final String detail) {
        final String normalized = detail == null ? "" : detail.strip();
        return normalized.isEmpty() ? Unavailable.INSTANCE : new Unavailable(normalized);
    }

    /** Inert implementation that reports unavailable and never downloads, stages or schedules an update. */
    final class Unavailable implements CoreFrameworkUpdates {
        private static final Unavailable INSTANCE = new Unavailable("");
        private final Snapshot state;

        private Unavailable(final String detail) {
            this.state = new Snapshot(Phase.UNAVAILABLE, "", 0, 0, detail);
        }

        @Override
        public Snapshot snapshot() {
            return state;
        }

        @Override
        public CompletionStage<Snapshot> download() {
            return CompletableFuture.completedFuture(state);
        }

        @Override
        public void cancel() {}

        @Override
        public CompletionStage<Snapshot> installOnExit() {
            return CompletableFuture.completedFuture(state);
        }

        @Override
        public Registration subscribe(final Consumer<Snapshot> listener) {
            Objects.requireNonNull(listener, "listener").accept(state);
            return () -> {};
        }
    }
}

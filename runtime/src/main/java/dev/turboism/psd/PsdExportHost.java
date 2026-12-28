package dev.turboism.psd;

import dev.turboism.sdk.cubism.id.RawImageId;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * Runtime-only export port implemented by a current-model texture projection, never exposed by
 * the permission-checked SDK wrapper. Paths and admission callbacks are trusted runtime inputs.
 */
public interface PsdExportHost {
    /**
     * Runs current-model export with policy revalidation. Identity binding and admission run on
     * the host thread; the native PSD serialization runs on the calling thread, matching
     * Cubism's own background export task so large exports do not freeze the editor UI.
     * Callers must keep the document quiescent for the whole call.
     *
     * @param source the source
     * @param destination the destination
     * @param admission the admission
     * @return the export psd to
     */
    Observation exportPsdTo(RawImageId source, Path destination, Runnable admission);

    /**
     * Factual native observation, not authorization to issue an SDK file handle.
     * sourceName is the observed raw-image display name, not a path or identity; runtime validates
     * it as a safe PSD basename before publishing the temporary file. Empty means unavailable.
     *
     * @param nativeStatus the native status
     * @param integrityStatus the integrity status
     * @param readable whether readable is enabled
     * @param structureMatches whether structure matches is enabled
     * @param failure the failure
     * @param sourceName the source name
     */
    record Observation(
            String nativeStatus,
            String integrityStatus,
            boolean readable,
            boolean structureMatches,
            Optional<Failure> failure,
            String sourceName) {
        /**
         * Creates a new {@code Observation} instance.
         *
         * @param nativeStatus the native status
         * @param integrityStatus the integrity status
         * @param readable whether readable is enabled
         * @param structureMatches whether structure matches is enabled
         * @param failure the failure
         * @param sourceName the source name
         */
        public Observation {
            Objects.requireNonNull(nativeStatus, "nativeStatus");
            Objects.requireNonNull(integrityStatus, "integrityStatus");
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(sourceName, "sourceName");
        }

        /**
         * Creates a new {@code Observation} instance.
         *
         * @param nativeStatus the native status
         * @param integrityStatus the integrity status
         * @param readable whether readable is enabled
         * @param structureMatches whether structure matches is enabled
         * @param failure the failure
         */
        public Observation(
                final String nativeStatus,
                final String integrityStatus,
                final boolean readable,
                final boolean structureMatches,
                final Optional<Failure> failure) {
            this(nativeStatus, integrityStatus, readable, structureMatches, failure, "");
        }

        /**
         * Creates a new {@code Observation} instance.
         *
         * @param nativeStatus the native status
         * @param integrityStatus the integrity status
         * @param readable whether readable is enabled
         * @param structureMatches whether structure matches is enabled
         */
        public Observation(
                final String nativeStatus,
                final String integrityStatus,
                final boolean readable,
                final boolean structureMatches) {
            this(nativeStatus, integrityStatus, readable, structureMatches, Optional.empty());
        }

        /**
         * Unsupported runtime projections must not invoke native operations.
         *
         * @return the unavailable
         */
        public static Observation unavailable() {
            return new Observation("UNAVAILABLE", "UNAVAILABLE", false, false);
        }
    }

    /**
     * Fixed adapter tokens only; runtime sanitizes them again before SDK publication.
     *
     * @param phase the phase
     * @param category the category
     * @param saveReturned whether save returned is enabled
     */
    record Failure(String phase, String category, boolean saveReturned) {
        /**
         * Creates a new {@code Failure} instance.
         *
         * @param phase the phase
         * @param category the category
         * @param saveReturned whether save returned is enabled
         */
        public Failure {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(category, "category");
        }
    }
}

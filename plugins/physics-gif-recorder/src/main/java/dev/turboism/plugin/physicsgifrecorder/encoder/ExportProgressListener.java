package dev.turboism.plugin.physicsgifrecorder.encoder;

/**
 * Synchronous, event-driven callback invoked by animation encoders as frames or optimization steps
 * complete.
 */
@FunctionalInterface
public interface ExportProgressListener {

    /**
     * Reports progress for the active export phase.
     *
     * @param phase active export phase
     * @param completed 1-based number of completed units in the current phase
     * @param total total number of units in the current phase
     */
    void onProgress(Phase phase, int completed, int total);

    /** Export phase reported to {@link ExportProgressListener}. */
    enum Phase {
        /** Encoding or writing individual frames. */
        ENCODING,
        /** Running iterative external optimizer steps. */
        OPTIMIZING
    }
}

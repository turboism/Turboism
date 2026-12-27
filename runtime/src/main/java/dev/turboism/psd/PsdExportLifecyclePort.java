package dev.turboism.psd;

import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Runtime-private port decoupling {@link RuntimePsdExportService} from the adapter-layer export
 * lifecycle coordinator so {@code dev.turboism.psd} stays free of {@code dev.turboism.adapter}
 * package cycles.
 */
public interface PsdExportLifecyclePort {

    /**
     * Returns whether an outer export lifecycle scope is already active on the calling thread.
     *
     * @return {@code true} when an outer export entry point already owns lifecycle publication
     */
    boolean isActiveOnCurrentThread();

    /**
     * Resolves the active document and model identity for export lifecycle descriptors.
     *
     * @return active export identity, or {@link Identity#EMPTY} when unavailable
     */
    Identity activeIdentity();

    /**
     * Runs the synchronous {@link ExportLifecycleEvent.BeforeVeto} check and, when permitted,
     * publishes {@link ExportLifecycleEvent.Before}.
     *
     * @param descriptor immutable, sanitized export descriptor
     * @return invocation handle tracking veto and settlement state
     */
    Invocation begin(ExportLifecycleEvent.Descriptor descriptor);

    /**
     * Runs {@code action} within an active export lifecycle scope on the calling thread.
     *
     * @param <T> action result type
     * @param action action to execute
     * @return result returned by {@code action}
     */
    <T> T runWithinActiveScope(Supplier<T> action);

    /**
     * Settles a permitted export invocation with optional failure summary and sanitized target name.
     *
     * @param invocation invocation handle returned by {@link #begin}
     * @param succeeded whether the export succeeded
     * @param failureSummary bounded failure summary when {@code succeeded} is {@code false}
     * @param resolvedTargetName sanitized base file name discovered during execution
     */
    void complete(
            Invocation invocation,
            boolean succeeded,
            Optional<String> failureSummary,
            Optional<String> resolvedTargetName);

    /**
     * Extracts a privacy-safe base file name from a candidate path.
     *
     * @param path candidate target path
     * @return sanitized base file name, or empty when absent or blank
     */
    Optional<String> sanitizeTargetName(Path path);

    /**
     * Extracts a privacy-safe base file name from a raw name or path string.
     *
     * @param rawName candidate raw target name
     * @return sanitized base file name, or empty when absent or blank
     */
    Optional<String> sanitizeTargetName(String rawName);

    /** Handle for one in-flight PSD export lifecycle invocation. */
    interface Invocation {
        /**
         * Returns whether {@link ExportLifecycleEvent.BeforeVeto} cancelled this export.
         *
         * @return {@code true} when vetoed
         */
        boolean isCancelled();
    }

    /**
     * Active document and model identity for PSD export lifecycle descriptors.
     *
     * @param documentId active document identifier, when available
     * @param modelId active model identifier, when available
     */
    record Identity(Optional<String> documentId, Optional<String> modelId) {
        /** Empty identity used when no active document or model is available. */
        public static final Identity EMPTY = new Identity(Optional.empty(), Optional.empty());

        /**
         * Normalizes nullable optional fields to non-null {@link Optional} instances.
         *
         * @param documentId active document identifier, when available
         * @param modelId active model identifier, when available
         */
        public Identity {
            documentId = Objects.requireNonNullElse(documentId, Optional.empty());
            modelId = Objects.requireNonNullElse(modelId, Optional.empty());
        }
    }
}

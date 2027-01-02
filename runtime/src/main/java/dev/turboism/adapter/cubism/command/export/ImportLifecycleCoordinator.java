package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Unified runtime lifecycle coordinator for {@link ImportLifecycleEvent}.
 *
 * <p>All document-mutating import entry points (programmatic SDK import file commands and
 * {@code PartPackageService.importParts}) route through this coordinator so every import honors
 * the same four-phase contract: synchronous {@code BeforeVeto} short-circuiting, synchronous
 * {@code Before}, and asynchronous {@code On}/{@code After} settlement.</p>
 */
public final class ImportLifecycleCoordinator implements AutoCloseable {

    private static final FourPhaseLifecycleSupport.ActiveScope ACTIVE_SCOPE =
            new FourPhaseLifecycleSupport.ActiveScope();

    private final FourPhaseLifecycleSupport<ImportLifecycleEvent.Descriptor, ImportLifecycleEvent.BeforeVeto>
            lifecycle = new FourPhaseLifecycleSupport<>(
                    ACTIVE_SCOPE,
                    false,
                    ImportLifecycleEvent.BeforeVeto.class,
                    ImportLifecycleCoordinator::openBeforeVetoCallback,
                    ImportLifecycleEvent.Before::new,
                    ImportLifecycleEvent.On::new,
                    ImportLifecycleEvent.After::new);

    /** Creates a coordinator detached from any event broker until {@link #attachEventBroker} is called. */
    public ImportLifecycleCoordinator() {}

    /**
     * Creates a coordinator bound directly to {@code broker}.
     *
     * @param broker runtime event broker
     */
    public ImportLifecycleCoordinator(final RuntimeEventBroker broker) {
        lifecycle.attachEventBroker(broker);
    }

    /**
     * Attaches the session event broker used to publish import lifecycle events.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        lifecycle.attachEventBroker(broker);
    }

    /** Releases the session event broker. */
    @Override
    public void close() {
        lifecycle.close();
    }

    /**
     * Runs the synchronous {@link ImportLifecycleEvent.BeforeVeto} check and, if permitted,
     * publishes {@link ImportLifecycleEvent.Before} synchronously on the calling thread.
     *
     * <p>When any authorized subscriber cancels {@code BeforeVeto}, this method returns a
     * cancelled {@link Invocation} and publishes no {@code Before}, {@code On}, or {@code After}
     * phase.</p>
     *
     * @param descriptor immutable, sanitized import descriptor
     * @return invocation handle tracking veto and settlement state
     */
    public Invocation begin(final ImportLifecycleEvent.Descriptor descriptor) {
        return new Invocation(lifecycle.begin(descriptor));
    }

    /**
     * Settles one permitted import invocation, publishing {@link ImportLifecycleEvent.On} (when
     * {@code succeeded} is {@code true}) followed by {@link ImportLifecycleEvent.After}.
     *
     * <p>A cancelled or already-settled invocation is a strict no-op.</p>
     *
     * @param invocation the invocation returned by {@link #begin}
     * @param succeeded whether the import completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     */
    public void complete(final Invocation invocation, final boolean succeeded, final Optional<String> failureSummary) {
        complete(invocation, succeeded, failureSummary, Optional.empty());
    }

    /**
     * Settles one permitted import invocation, optionally filling in a sanitized source file name
     * discovered during execution.
     *
     * @param invocation the invocation returned by {@link #begin}
     * @param succeeded whether the import completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     * @param resolvedSourceName optional sanitized base file name discovered during execution
     */
    public void complete(
            final Invocation invocation,
            final boolean succeeded,
            final Optional<String> failureSummary,
            final Optional<String> resolvedSourceName) {
        lifecycle.complete(
                invocation == null ? null : invocation.state,
                succeeded,
                failureSummary,
                base -> resolveSettledDescriptor(base, resolvedSourceName));
    }

    /**
     * Returns whether an import lifecycle scope is currently active on the calling thread.
     *
     * @return {@code true} when an outer import entry point already owns lifecycle publication
     */
    public boolean isActiveOnCurrentThread() {
        return lifecycle.isActiveOnCurrentThread();
    }

    /**
     * Runs {@code action} while marking the current thread as already owning an import lifecycle
     * scope so nested entry points (such as {@code RuntimeEditorCommandService} invoked from
     * {@code RuntimePartPackageService}) do not double-publish.
     *
     * @param <T> result type
     * @param action action to run
     * @return result of {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        return lifecycle.runWithinActiveScope(action);
    }

    /**
     * Extracts a privacy-safe base file name from a {@link Path}, stripping all directory segments.
     *
     * @param path candidate source path
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeSourceName(final Path path) {
        return FourPhaseLifecycleSupport.sanitizeFileName(path);
    }

    /**
     * Extracts a privacy-safe base file name from a {@link File}, stripping all directory segments.
     *
     * @param file candidate source file
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeSourceName(final File file) {
        return FourPhaseLifecycleSupport.sanitizeFileName(file);
    }

    /**
     * Extracts a privacy-safe base file name from a raw name or path string.
     *
     * @param rawName raw file name or path string
     * @return sanitized base file name, or empty when null or blank
     */
    public static Optional<String> sanitizeSourceName(final String rawName) {
        return FourPhaseLifecycleSupport.sanitizeFileName(rawName);
    }

    /**
     * Normalizes optional text to empty when null or blank.
     *
     * @param value optional text value
     * @return trimmed non-blank optional text, or empty
     */
    public static Optional<String> normalizeOptionalText(final Optional<String> value) {
        return FourPhaseLifecycleSupport.normalizeOptionalText(value);
    }

    /**
     * Normalizes a nullable string to a trimmed non-blank {@link Optional}.
     *
     * @param value nullable string value
     * @return trimmed non-blank optional text, or empty
     */
    public static Optional<String> optionalText(final String value) {
        return FourPhaseLifecycleSupport.optionalText(value);
    }

    /**
     * Records a non-fatal diagnostic warning when active document/model identity resolution fails
     * and lifecycle publication falls back to an empty identity.
     *
     * @param component diagnostics component name
     * @param failure runtime exception thrown by the identity supplier
     */
    public static void warnIdentityResolutionFailure(final String component, final RuntimeException failure) {
        final String detail = failure == null ? null : failure.getMessage();
        final String reason = failure == null
                ? "unknown"
                : (detail == null || detail.isBlank())
                        ? failure.getClass().getName()
                        : failure.getClass().getName() + ": " + detail;
        RuntimeDiagnostics.warn(
                component,
                "Failed to resolve active document/model identity for lifecycle event metadata ("
                        + reason
                        + "); falling back to empty identity.");
    }

    private static ImportLifecycleEvent.Descriptor resolveSettledDescriptor(
            final ImportLifecycleEvent.Descriptor base, final Optional<String> resolvedSourceName) {
        final Optional<String> effectiveSource = base.sourceName().isPresent()
                ? base.sourceName()
                : resolvedSourceName.flatMap(FourPhaseLifecycleSupport::sanitizeFileName);
        return effectiveSource.equals(base.sourceName())
                ? base
                : new ImportLifecycleEvent.Descriptor(
                        base.kind(),
                        base.origin(),
                        base.documentId(),
                        base.modelId(),
                        effectiveSource,
                        base.commandId(),
                        base.destructiveReplace());
    }

    private static RuntimeEventBroker.CancellableCallback openBeforeVetoCallback(
            final ImportLifecycleEvent.Descriptor descriptor) {
        final ImportLifecycleEvent.BeforeVeto.Callback callback =
                ImportLifecycleEvent.BeforeVeto.openCallback(descriptor);
        return FourPhaseLifecycleSupport.cancellableCallback(callback::event, callback::close);
    }

    /** Correlation handle for one import lifecycle invocation. */
    public static final class Invocation {
        private final FourPhaseLifecycleSupport.InvocationState<ImportLifecycleEvent.Descriptor> state;

        private Invocation(final FourPhaseLifecycleSupport.InvocationState<ImportLifecycleEvent.Descriptor> state) {
            this.state = Objects.requireNonNull(state, "state");
        }

        /**
         * Returns the descriptor published for this invocation.
         *
         * @return immutable import descriptor
         */
        public ImportLifecycleEvent.Descriptor descriptor() {
            return state.descriptor();
        }

        /**
         * Returns whether {@code BeforeVeto} cancelled this invocation.
         *
         * @return {@code true} when cancelled by a {@code BeforeVeto} subscriber
         */
        public boolean isCancelled() {
            return state.isCancelled();
        }

        /**
         * Returns whether {@link ImportLifecycleEvent.Before} has been published for this invocation.
         *
         * @return {@code true} when {@code Before} was published
         */
        public boolean isBeforePublished() {
            return state.isBeforePublished();
        }

        /**
         * Returns the first cancellation reason recorded during {@code BeforeVeto}, if any.
         *
         * @return optional cancellation reason
         */
        public Optional<String> cancellationReason() {
            return state.cancellationReason();
        }
    }
}

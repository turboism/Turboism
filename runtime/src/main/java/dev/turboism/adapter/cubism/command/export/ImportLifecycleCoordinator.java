package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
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

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private volatile RuntimeEventBroker eventBroker;

    /** Creates a coordinator detached from any event broker until {@link #attachEventBroker} is called. */
    public ImportLifecycleCoordinator() {}

    /**
     * Creates a coordinator bound directly to {@code broker}.
     *
     * @param broker runtime event broker
     */
    public ImportLifecycleCoordinator(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
    }

    /**
     * Attaches the session event broker used to publish import lifecycle events.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
    }

    /** Releases the session event broker. */
    @Override
    public void close() {
        eventBroker = null;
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
        final ImportLifecycleEvent.Descriptor checked = Objects.requireNonNull(descriptor, "descriptor");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return new Invocation(checked, Optional.empty(), false);
        }
        final Optional<String> veto = publishBeforeVeto(broker, checked);
        if (veto.isPresent()) {
            return new Invocation(checked, veto, false);
        }
        publishBeforeSafely(broker, checked);
        return new Invocation(checked, Optional.empty(), true);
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
        if (invocation == null
                || invocation.isCancelled()
                || !invocation.isBeforePublished()
                || !invocation.tryMarkSettled()) {
            return;
        }
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        final ImportLifecycleEvent.Descriptor base = invocation.descriptor();
        final Optional<String> effectiveSource = base.sourceName().isPresent()
                ? base.sourceName()
                : resolvedSourceName.flatMap(ImportLifecycleCoordinator::sanitizeSourceName);
        final ImportLifecycleEvent.Descriptor settledDescriptor = effectiveSource.equals(base.sourceName())
                ? base
                : new ImportLifecycleEvent.Descriptor(
                        base.kind(),
                        base.origin(),
                        base.documentId(),
                        base.modelId(),
                        effectiveSource,
                        base.commandId(),
                        base.destructiveReplace());
        final Optional<String> normalizedFailure = succeeded ? Optional.empty() : normalizeOptionalText(failureSummary);
        try {
            if (succeeded) {
                broker.publishRuntime(new ImportLifecycleEvent.On(settledDescriptor));
            }
            broker.publishRuntime(new ImportLifecycleEvent.After(settledDescriptor, succeeded, normalizedFailure));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Event publication failures must never alter the host import outcome.
        }
    }

    /**
     * Returns whether an import lifecycle scope is currently active on the calling thread.
     *
     * @return {@code true} when an outer import entry point already owns lifecycle publication
     */
    public boolean isActiveOnCurrentThread() {
        final Integer depth = ACTIVE_DEPTH.get();
        final boolean active = depth != null && depth > 0;
        if (!active) {
            ACTIVE_DEPTH.remove();
        }
        return active;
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
        Objects.requireNonNull(action, "action");
        final int next = ACTIVE_DEPTH.get() + 1;
        ACTIVE_DEPTH.set(next);
        try {
            return action.get();
        } finally {
            final int remaining = ACTIVE_DEPTH.get() - 1;
            if (remaining <= 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(remaining);
            }
        }
    }

    /**
     * Extracts a privacy-safe base file name from a {@link Path}, stripping all directory segments.
     *
     * @param path candidate source path
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeSourceName(final Path path) {
        if (path == null) {
            return Optional.empty();
        }
        final Path fileName = path.getFileName();
        return fileName == null ? Optional.empty() : sanitizeSourceName(fileName.toString());
    }

    /**
     * Extracts a privacy-safe base file name from a {@link File}, stripping all directory segments.
     *
     * @param file candidate source file
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeSourceName(final File file) {
        if (file == null) {
            return Optional.empty();
        }
        return sanitizeSourceName(file.getName());
    }

    /**
     * Extracts a privacy-safe base file name from a raw name or path string.
     *
     * @param rawName raw file name or path string
     * @return sanitized base file name, or empty when null or blank
     */
    public static Optional<String> sanitizeSourceName(final String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return Optional.empty();
        }
        final int slash = Math.max(rawName.lastIndexOf('/'), rawName.lastIndexOf('\\'));
        final String base = (slash >= 0 ? rawName.substring(slash + 1) : rawName).trim();
        return base.isEmpty() ? Optional.empty() : Optional.of(base);
    }

    /**
     * Normalizes optional text to empty when null or blank.
     *
     * @param value optional text value
     * @return trimmed non-blank optional text, or empty
     */
    public static Optional<String> normalizeOptionalText(final Optional<String> value) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        final String text = value.get().trim();
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    /**
     * Normalizes a nullable string to a trimmed non-blank {@link Optional}.
     *
     * @param value nullable string value
     * @return trimmed non-blank optional text, or empty
     */
    public static Optional<String> optionalText(final String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.trim());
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

    private static Optional<String> publishBeforeVeto(
            final RuntimeEventBroker broker, final ImportLifecycleEvent.Descriptor descriptor) {
        return broker.publishRuntimeCancellableScoped(ImportLifecycleEvent.BeforeVeto.class, () -> {
            final ImportLifecycleEvent.BeforeVeto.Callback callback =
                    ImportLifecycleEvent.BeforeVeto.openCallback(descriptor);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ImportLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    private static void publishBeforeSafely(
            final RuntimeEventBroker broker, final ImportLifecycleEvent.Descriptor descriptor) {
        try {
            broker.publishRuntimeSync(new ImportLifecycleEvent.Before(descriptor));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Observational Before failures must not abort a permitted import.
        }
    }

    /** Correlation handle for one import lifecycle invocation. */
    public static final class Invocation {
        private final ImportLifecycleEvent.Descriptor descriptor;
        private final Optional<String> cancellationReason;
        private final AtomicBoolean beforePublished;
        private final AtomicBoolean settled = new AtomicBoolean();

        private Invocation(
                final ImportLifecycleEvent.Descriptor descriptor,
                final Optional<String> cancellationReason,
                final boolean beforePublished) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.cancellationReason = Objects.requireNonNull(cancellationReason, "cancellationReason");
            this.beforePublished = new AtomicBoolean(beforePublished);
        }

        /**
         * Returns the descriptor published for this invocation.
         *
         * @return immutable import descriptor
         */
        public ImportLifecycleEvent.Descriptor descriptor() {
            return descriptor;
        }

        /**
         * Returns whether {@code BeforeVeto} cancelled this invocation.
         *
         * @return {@code true} when cancelled by a {@code BeforeVeto} subscriber
         */
        public boolean isCancelled() {
            return cancellationReason.isPresent();
        }

        /**
         * Returns whether {@link ImportLifecycleEvent.Before} has been published for this invocation.
         *
         * @return {@code true} when {@code Before} was published
         */
        public boolean isBeforePublished() {
            return beforePublished.get();
        }

        /**
         * Returns the first cancellation reason recorded during {@code BeforeVeto}, if any.
         *
         * @return optional cancellation reason
         */
        public Optional<String> cancellationReason() {
            return cancellationReason;
        }

        private boolean tryMarkSettled() {
            return settled.compareAndSet(false, true);
        }
    }
}

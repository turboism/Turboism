package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.plugin.Registration;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Unified runtime lifecycle coordinator for {@link ExportLifecycleEvent}.
 *
 * <p>All export entry points (native embedded-model dialog confirmation gate, protected-export
 * orchestrator, and programmatic SDK export commands) route through this coordinator so every
 * export honors the same four-phase contract: synchronous {@code BeforeVeto} short-circuiting,
 * synchronous {@code Before}, and asynchronous {@code On}/{@code After} settlement.</p>
 */
public final class ExportLifecycleCoordinator implements AutoCloseable {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private volatile RuntimeEventBroker eventBroker;
    private final AtomicReference<InternalRuntimeExportArchiveHook> internalArchiveHook = new AtomicReference<>();

    /**
     * Internal runtime-only hook allowing the document archive service to resolve standalone
     * {@code .tmoc3} export paths and write Form A runtime packages without exposing paths on
     * public SDK export events.
     */
    public interface InternalRuntimeExportArchiveHook {
        /**
         * Resolves the effective export path according to the active standalone format setting.
         *
         * @param requestedPath requested export path
         * @return effective output path
         */
        Path resolveTargetSavePath(Path requestedPath);

        /**
         * Exports a runtime model payload using the active archive settings.
         *
         * @param documentId active document identifier
         * @param requestedMoc3Path requested {@code .moc3} output path
         * @param moc3Payload raw {@code .moc3} bytes
         * @return actual output path written
         * @throws dev.turboism.core.event.DocumentArchiveExportVetoedException when
         *     export is vetoed by a {@code BeforeVeto} subscriber
         * @throws IOException when writing the export output fails
         */
        Path exportRuntimeModel(String documentId, Path requestedMoc3Path, byte[] moc3Payload) throws IOException;
    }

    /**
     * Binds the internal runtime-only document archive hook for runtime model exports.
     *
     * @param hook internal archive export hook
     * @return registration handle that detaches this hook when closed
     */
    public Registration bindInternalArchiveHook(final InternalRuntimeExportArchiveHook hook) {
        final InternalRuntimeExportArchiveHook target = Objects.requireNonNull(hook, "hook");
        internalArchiveHook.set(target);
        final AtomicBoolean closed = new AtomicBoolean(false);
        return () -> {
            if (closed.compareAndSet(false, true)) {
                internalArchiveHook.compareAndSet(target, null);
            }
        };
    }

    /**
     * Reports whether an internal runtime-only document archive hook is currently bound.
     *
     * @return {@code true} when an internal archive hook is bound
     */
    public boolean hasInternalArchiveHook() {
        return internalArchiveHook.get() != null;
    }

    /**
     * Resolves the effective runtime export path via the bound archive hook, or returns
     * {@code requestedPath} unchanged when no hook is bound.
     *
     * @param requestedPath requested export path
     * @return effective export path
     */
    public Path resolveRuntimeExportPath(final Path requestedPath) {
        Objects.requireNonNull(requestedPath, "requestedPath");
        final InternalRuntimeExportArchiveHook hook = internalArchiveHook.get();
        return hook == null ? requestedPath : hook.resolveTargetSavePath(requestedPath);
    }

    /**
     * Writes a runtime model payload through the bound archive hook (emitting {@code .tmoc3} when
     * standalone format is enabled), or writes the raw {@code .moc3} bytes directly when unbound.
     *
     * @param documentId active document identifier
     * @param requestedMoc3Path requested {@code .moc3} output path
     * @param moc3Payload raw {@code .moc3} bytes
     * @return actual output path written
     * @throws IOException when writing fails
     */
    public Path exportRuntimeModel(final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
            throws IOException {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(requestedMoc3Path, "requestedMoc3Path");
        Objects.requireNonNull(moc3Payload, "moc3Payload");
        final InternalRuntimeExportArchiveHook hook = internalArchiveHook.get();
        if (hook != null) {
            return hook.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
        }
        final Path normalized = requestedMoc3Path.toAbsolutePath().normalize();
        final Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(normalized, moc3Payload);
        return normalized;
    }

    /** Creates a coordinator detached from any event broker until {@link #attachEventBroker} is called. */
    public ExportLifecycleCoordinator() {}

    /**
     * Creates a coordinator bound directly to {@code broker}.
     *
     * @param broker runtime event broker
     */
    public ExportLifecycleCoordinator(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
    }

    /**
     * Attaches the session event broker used to publish export lifecycle events.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
    }

    /** Releases the session event broker and any bound internal archive export hook. */
    @Override
    public void close() {
        internalArchiveHook.set(null);
        eventBroker = null;
    }

    /**
     * Runs the synchronous {@link ExportLifecycleEvent.BeforeVeto} check and, if permitted,
     * publishes {@link ExportLifecycleEvent.Before} synchronously on the calling thread.
     *
     * <p>When any authorized subscriber cancels {@code BeforeVeto}, this method returns a
     * cancelled {@link Invocation} and publishes no {@code Before}, {@code On}, or {@code After}
     * phase.</p>
     *
     * @param descriptor immutable, sanitized export descriptor
     * @return invocation handle tracking veto and settlement state
     */
    public Invocation begin(final ExportLifecycleEvent.Descriptor descriptor) {
        final ExportLifecycleEvent.Descriptor checked = Objects.requireNonNull(descriptor, "descriptor");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return new Invocation(checked, Optional.empty(), true);
        }
        final Optional<String> veto = publishBeforeVeto(broker, checked);
        if (veto.isPresent()) {
            return new Invocation(checked, veto, false);
        }
        publishBeforeSafely(broker, checked);
        return new Invocation(checked, Optional.empty(), true);
    }

    /**
     * Runs only the synchronous {@link ExportLifecycleEvent.BeforeVeto} check without immediately
     * publishing {@link ExportLifecycleEvent.Before}.
     *
     * <p>Callers must later invoke {@link #activateBefore(Invocation)} once downstream domain
     * {@code BeforeVeto} checks have admitted the export. If {@link #activateBefore(Invocation)} is
     * never called (for example because a downstream domain veto cancelled the export),
     * {@link #complete(Invocation, boolean, Optional)} is a strict no-op and zero {@code Before},
     * {@code On}, or {@code After} phases are emitted.</p>
     *
     * @param descriptor immutable, sanitized export descriptor
     * @return invocation handle tracking veto, activation, and settlement state
     */
    public Invocation beginDeferred(final ExportLifecycleEvent.Descriptor descriptor) {
        final ExportLifecycleEvent.Descriptor checked = Objects.requireNonNull(descriptor, "descriptor");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return new Invocation(checked, Optional.empty(), false);
        }
        final Optional<String> veto = publishBeforeVeto(broker, checked);
        if (veto.isPresent()) {
            return new Invocation(checked, veto, false);
        }
        return new Invocation(checked, Optional.empty(), false);
    }

    /**
     * Idempotently publishes {@link ExportLifecycleEvent.Before} for a deferred {@link Invocation}
     * returned by {@link #beginDeferred(ExportLifecycleEvent.Descriptor)}.
     *
     * <p>Calling this method on a {@code null}, cancelled, already-activated, or already-settled
     * invocation is a strict no-op.</p>
     *
     * @param invocation the deferred invocation handle to activate
     * @return {@code true} if this call transitioned the invocation to the activated state
     */
    public boolean activateBefore(final Invocation invocation) {
        if (invocation == null
                || invocation.isCancelled()
                || invocation.isSettled()
                || !invocation.tryMarkBeforePublished()) {
            return false;
        }
        final RuntimeEventBroker broker = eventBroker;
        if (broker != null) {
            publishBeforeSafely(broker, invocation.descriptor());
        }
        return true;
    }

    /**
     * Settles one permitted export invocation, publishing {@link ExportLifecycleEvent.On} (when
     * {@code succeeded} is {@code true}) followed by {@link ExportLifecycleEvent.After}.
     *
     * <p>A cancelled or already-settled invocation is a strict no-op.</p>
     *
     * @param invocation the invocation returned by {@link #begin}
     * @param succeeded whether the export completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     */
    public void complete(final Invocation invocation, final boolean succeeded, final Optional<String> failureSummary) {
        complete(invocation, succeeded, failureSummary, Optional.empty());
    }

    /**
     * Settles one permitted export invocation, optionally filling in a sanitized target file name
     * discovered after confirmation (for example from a protected-export chooser pick).
     *
     * @param invocation the invocation returned by {@link #begin}
     * @param succeeded whether the export completed successfully
     * @param failureSummary optional bounded failure summary when {@code succeeded} is {@code false}
     * @param resolvedTargetName optional sanitized base file name discovered during execution
     */
    public void complete(
            final Invocation invocation,
            final boolean succeeded,
            final Optional<String> failureSummary,
            final Optional<String> resolvedTargetName) {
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
        final ExportLifecycleEvent.Descriptor base = invocation.descriptor();
        final Optional<String> effectiveTarget = base.targetName().isPresent()
                ? base.targetName()
                : resolvedTargetName.flatMap(ExportLifecycleCoordinator::sanitizeTargetName);
        final ExportLifecycleEvent.Descriptor settledDescriptor = effectiveTarget.equals(base.targetName())
                ? base
                : new ExportLifecycleEvent.Descriptor(
                        base.kind(),
                        base.origin(),
                        base.documentId(),
                        base.modelId(),
                        effectiveTarget,
                        base.commandId());
        final Optional<String> normalizedFailure = succeeded ? Optional.empty() : normalizeOptionalText(failureSummary);
        try {
            if (succeeded) {
                broker.publishRuntime(new ExportLifecycleEvent.On(settledDescriptor));
            }
            broker.publishRuntime(new ExportLifecycleEvent.After(settledDescriptor, succeeded, normalizedFailure));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Event publication failures must never alter the host export outcome.
        }
    }

    /**
     * Returns whether an export lifecycle scope is currently active on the calling thread.
     *
     * @return {@code true} when an outer export entry point already owns lifecycle publication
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
     * Runs {@code action} while marking the current thread as already owning an export lifecycle
     * scope so nested executors (such as {@code VerifiedExportCommandExecutor}) do not
     * double-publish.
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
     * @param path candidate target path
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeTargetName(final Path path) {
        if (path == null) {
            return Optional.empty();
        }
        final Path fileName = path.getFileName();
        return fileName == null ? Optional.empty() : sanitizeTargetName(fileName.toString());
    }

    /**
     * Extracts a privacy-safe base file name from a {@link File}, stripping all directory segments.
     *
     * @param file candidate target file
     * @return sanitized base file name, or empty when absent or blank
     */
    public static Optional<String> sanitizeTargetName(final File file) {
        if (file == null) {
            return Optional.empty();
        }
        return sanitizeTargetName(file.getName());
    }

    /**
     * Extracts a privacy-safe base file name from a raw name or path string.
     *
     * @param rawName raw file name or path string
     * @return sanitized base file name, or empty when null or blank
     */
    public static Optional<String> sanitizeTargetName(final String rawName) {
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

    private static Optional<String> publishBeforeVeto(
            final RuntimeEventBroker broker, final ExportLifecycleEvent.Descriptor descriptor) {
        return broker.publishRuntimeCancellableScoped(ExportLifecycleEvent.BeforeVeto.class, () -> {
            final ExportLifecycleEvent.BeforeVeto.Callback callback =
                    ExportLifecycleEvent.BeforeVeto.openCallback(descriptor);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ExportLifecycleEvent.BeforeVeto event() {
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
            final RuntimeEventBroker broker, final ExportLifecycleEvent.Descriptor descriptor) {
        try {
            broker.publishRuntimeSync(new ExportLifecycleEvent.Before(descriptor));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Observational Before failures must not abort a permitted export.
        }
    }

    /** Correlation handle for one export lifecycle invocation. */
    public static final class Invocation {
        private final ExportLifecycleEvent.Descriptor descriptor;
        private final Optional<String> cancellationReason;
        private final AtomicBoolean beforePublished;
        private final AtomicBoolean settled = new AtomicBoolean();

        private Invocation(
                final ExportLifecycleEvent.Descriptor descriptor,
                final Optional<String> cancellationReason,
                final boolean beforePublished) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.cancellationReason = Objects.requireNonNull(cancellationReason, "cancellationReason");
            this.beforePublished = new AtomicBoolean(beforePublished);
        }

        /**
         * Returns the descriptor published for this invocation.
         *
         * @return immutable export descriptor
         */
        public ExportLifecycleEvent.Descriptor descriptor() {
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
         * Returns whether {@link ExportLifecycleEvent.Before} has been activated for this invocation.
         *
         * @return {@code true} when {@code Before} was published eagerly or via {@link #activateBefore}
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

        private boolean isSettled() {
            return settled.get();
        }

        private boolean tryMarkBeforePublished() {
            return beforePublished.compareAndSet(false, true);
        }

        private boolean tryMarkSettled() {
            return settled.compareAndSet(false, true);
        }
    }
}

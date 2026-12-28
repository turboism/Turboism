package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates event-driven document bind/close waits, authoring invariant verification,
 * copy retirement, and idempotent session teardown.
 */
public final class ProtectedExportRestoreCoordinator {

    /** File cleanup callbacks delegated to staging utilities in the parent package. */
    public interface PathCleanup {
        /**
         * Deletes a single file if it exists.
         *
         * @param path file path to delete
         * @throws IOException if deletion fails
         */
        void deleteIfExists(Path path) throws IOException;

        /**
         * Recursively deletes a directory tree if it exists.
         *
         * @param root directory root to delete
         * @throws IOException if deletion fails
         */
        void deleteRecursively(Path root) throws IOException;
    }

    private final ProtectedExportHostPort host;
    private final OrchestrationDocumentSubscription lifecycleSubscription;
    private final long bindTimeoutMillis;
    private final ProtectedExportBehaviorCoordinator.EdtCaller edtCaller;
    private final PathCleanup pathCleanup;

    /**
     * Creates a restore and teardown coordinator.
     *
     * @param host host document operations port
     * @param lifecycleSubscription document lifecycle subscription for event-driven waits
     * @param bindTimeoutMillis maximum wait duration for document bind/close transitions
     * @param edtCaller EDT marshalling callback
     * @param pathCleanup file and directory cleanup callbacks
     */
    public ProtectedExportRestoreCoordinator(
            final ProtectedExportHostPort host,
            final OrchestrationDocumentSubscription lifecycleSubscription,
            final long bindTimeoutMillis,
            final ProtectedExportBehaviorCoordinator.EdtCaller edtCaller,
            final PathCleanup pathCleanup) {
        this.host = Objects.requireNonNull(host, "host");
        this.lifecycleSubscription = Objects.requireNonNull(lifecycleSubscription, "lifecycleSubscription");
        this.bindTimeoutMillis = bindTimeoutMillis;
        this.edtCaller = Objects.requireNonNull(edtCaller, "edtCaller");
        this.pathCleanup = Objects.requireNonNull(pathCleanup, "pathCleanup");
    }

    /**
     * Reactivates the original document through the native open path and verifies the rebound
     * document is the exact same instance.
     *
     * @param session active export session
     * @param cleanupContext {@code true} during teardown where aborts and interrupts are tolerated
     * @throws Exception if EDT marshalling or document binding fails
     */
    public void restoreOriginalDocument(
            final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final boolean cleanupContext) throws Exception {
        edtCaller.call(() -> {
            host.openFile(session.sourceFile);
            return null;
        });
        if (awaitBound(session, session.sourceFile, cleanupContext) != session.document) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.RESTORE_FAILED_KEY);
        }
    }

    /**
     * Waits event-driven until the active document is a modeling document backed by {@code file}.
     *
     * @param session active export session
     * @param file expected backing file of the active document
     * @param cleanupContext {@code true} during teardown where aborts and interrupts are tolerated
     * @return bound modeling document handle, or {@code null} on timeout or abort
     * @throws Exception if EDT marshalling or waiting fails
     */
    public Object awaitBound(
            final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final File file, final boolean cleanupContext)
            throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(bindTimeoutMillis);
        try (AutoCloseable subscription = lifecycleSubscription.subscribe(session::signalLifecycleWait)) {
            for (; ; ) {
                if (!cleanupContext && session.aborted.get()) {
                    return null;
                }
                final long observed = session.lifecycleSignalSequence();
                final Object document = readBoundDocument(file);
                if (document != null) {
                    return document;
                }
                if (!cleanupContext && session.aborted.get()) {
                    return null;
                }
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return null;
                }
                if (!session.awaitLifecycleSignal(observed, remainingNanos, cleanupContext)) {
                    return readBoundDocument(file);
                }
            }
        }
    }

    private Object readBoundDocument(final File file) throws Exception {
        return edtCaller.call(() -> {
            final Object current = host.currentDocument();
            return current != null && host.isModelingDocument(current) && file.equals(host.documentFile(current))
                    ? current
                    : null;
        });
    }

    /**
     * Closes the disposable copy document and deletes its backing file.
     *
     * @param session active export session
     * @param cleanupContext {@code true} during teardown where aborts and interrupts are tolerated
     * @throws Exception if closing the copy or deleting its file fails
     */
    public void closeCopy(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final boolean cleanupContext)
            throws Exception {
        Object copy = session.copyDocument;
        if (copy == null && session.copyFile != null) {
            copy = edtCaller.call(() -> {
                for (Object document : host.projectDocuments()) {
                    if (session.copyFile.equals(host.documentFile(document))) {
                        return document;
                    }
                }
                return null;
            });
            if (copy != null) {
                session.copyDocument = copy;
            }
        }
        if (copy == null) {
            return;
        }
        final Object target = copy;
        try (AutoCloseable subscription = lifecycleSubscription.subscribe(session::signalLifecycleWait)) {
            edtCaller.call(() -> {
                if (!host.projectContains(target)) {
                    return null;
                }
                host.markDocumentSaved(target);
                final Object content = host.documentFileContent(target);
                if (content != null) {
                    host.closeFileContent(content);
                }
                return null;
            });
            final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(bindTimeoutMillis);
            for (; ; ) {
                final long observed = session.lifecycleSignalSequence();
                final boolean detached = edtCaller.call(() -> !host.projectContains(target));
                if (detached) {
                    break;
                }
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    break;
                }
                if (!session.awaitLifecycleSignal(observed, remainingNanos, cleanupContext)) {
                    break;
                }
            }
        }
        if (edtCaller.call(() -> host.projectContains(target))) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.RESTORE_FAILED_KEY);
        }
        if (session.copyFile != null && session.copyFile.isFile() && !host.releaseFileHandleFor(session.copyFile)) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.RESTORE_FAILED_KEY);
        }
        if (session.copyFile != null) {
            pathCleanup.deleteIfExists(session.copyFile.toPath());
            if (session.copyFile.isFile()) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.RESTORE_FAILED_KEY);
            }
        }
    }

    /**
     * Runs idempotent terminal teardown while holding the session teardown lock.
     *
     * @param session active export session
     * @return immutable list of cleanup error descriptions, empty when clean
     */
    public List<String> restoreSession(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        session.teardownLock.lock();
        try {
            return restoreSessionLocked(session);
        } finally {
            session.teardownLock.unlock();
        }
    }

    /**
     * Bounded teardown fallback for {@code close()} when the worker did not terminate in time.
     *
     * @param session active export session
     * @param timeoutMillis maximum milliseconds to wait for the teardown lock
     * @return immutable list of cleanup error descriptions, empty when clean
     */
    public List<String> restoreSessionBounded(
            final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final long timeoutMillis) {
        boolean acquired = false;
        try {
            acquired = session.teardownLock.tryLock(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        if (!acquired) {
            return List.of("teardown-busy: worker still holds session teardown");
        }
        try {
            return restoreSessionLocked(session);
        } finally {
            session.teardownLock.unlock();
        }
    }

    /**
     * Executes fallback teardown and delivers the report if the worker never did.
     *
     * @param session active export session
     */
    public void runTeardownFallback(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        if (session.reportDelivered.get()) {
            return;
        }
        if (session.pendingReport == null) {
            session.report(OrchestrationPhase.CANCELLED, false, ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY);
        }
        session.cleanupErrors = restoreSessionBounded(session, 10_000L);
        session.deliverReport();
    }

    private List<String> restoreSessionLocked(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        final List<String> errors = new ArrayList<>();
        if (session.copyFile != null) {
            try {
                restoreOriginalDocument(session, true);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                errors.add("restore-original: " + SourceFileMetadata.describe(failure));
            }
        }
        try {
            closeCopy(session, true);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            errors.add("close-copy: " + SourceFileMetadata.describe(failure));
        }
        try {
            pathCleanup.deleteRecursively(session.stagingDir);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            errors.add("staging: " + SourceFileMetadata.describe(failure));
        }
        session.originalRestored = verifyRestored(session, errors);
        if (session.copyFile != null && session.copyFile.isFile()) {
            errors.add("copy-file remains: " + session.copyFile);
        }
        if (session.stagingDir != null && Files.isDirectory(session.stagingDir)) {
            errors.add("staging remains: " + session.stagingDir);
        }
        return List.copyOf(errors);
    }

    private boolean verifyRestored(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final List<String> errors) {
        try {
            return Boolean.TRUE.equals(edtCaller.call(() -> {
                if (host.currentDocument() != session.document || !host.projectContains(session.document)) {
                    return false;
                }
                if (session.sourceMetadata == null) {
                    return true;
                }
                try {
                    return verifyInvariants(session);
                } catch (IOException failure) {
                    return false;
                }
            }));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            errors.add("verify-restored: " + SourceFileMetadata.describe(failure));
            return false;
        }
    }

    /**
     * Compares snapshotted dirty flag, undo position, selection, and source file metadata on the EDT.
     *
     * @param session active export session
     * @return {@code true} when all snapshotted invariants still match
     * @throws IOException if reading source file metadata fails
     */
    public boolean verifyInvariants(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) throws IOException {
        final Object content = host.documentFileContent(session.document);
        final boolean modified = content != null && host.fileContentModified(content);
        final Object undo = host.documentUndoManager(session.document);
        final String undoSignature = undoPositionSignature(undo);
        final String selectionSignature = selectionSignature(session.document);
        if (session.originalModified != modified
                || !Objects.equals(session.originalUndoSignature, undoSignature)
                || !Objects.equals(session.originalSelectionSignature, selectionSignature)) {
            return false;
        }
        return SourceFileMetadata.read(session.sourceFile.toPath()).equals(session.sourceMetadata);
    }

    /**
     * Captures the authoring document's dirty flag, undo position, and selection signature on the EDT.
     *
     * @param session active export session
     */
    public void snapshotInvariants(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        final Object content = host.documentFileContent(session.document);
        session.originalModified = content != null && host.fileContentModified(content);
        session.originalUndoSignature = undoPositionSignature(host.documentUndoManager(session.document));
        session.originalSelectionSignature = selectionSignature(session.document);
    }

    private String undoPositionSignature(final Object undoManager) {
        if (undoManager == null) {
            return "none";
        }
        return host.undoPosition(undoManager) + ":"
                + host.undoEditCount(undoManager) + ":"
                + host.undoCanUndo(undoManager);
    }

    private String selectionSignature(final Object document) {
        final Object selector = host.documentSelector(document);
        if (selector == null) {
            return "none";
        }
        final StringBuilder signature =
                new StringBuilder().append(host.selectedCount(selector)).append(':');
        for (Object item : host.selectedDeformers(selector)) {
            signature.append(System.identityHashCode(item)).append(',');
        }
        return signature.toString();
    }
}

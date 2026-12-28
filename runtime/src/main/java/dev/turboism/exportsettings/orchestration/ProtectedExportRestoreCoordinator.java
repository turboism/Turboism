package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.ProtectedExportHostOperations;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.DocumentLifecycleSubscription;
import dev.turboism.exportsettings.ProtectedExportStaging;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates event-driven document bind/close waits, authoring invariant verification,
 * copy retirement, and idempotent session teardown.
 */
public final class ProtectedExportRestoreCoordinator {
    private final ProtectedExportHostOperations host;
    private final DocumentLifecycleSubscription lifecycleSubscription;
    private final long bindTimeoutMillis;
    private final ProtectedExportBehaviorCoordinator.EdtCaller edtCaller;

    /**
     * Creates a restore and teardown coordinator.
     *
     * @param host host document operations facade
     * @param lifecycleSubscription document lifecycle subscription for event-driven waits
     * @param bindTimeoutMillis maximum wait duration for document bind/close transitions
     * @param edtCaller EDT marshalling callback
     */
    public ProtectedExportRestoreCoordinator(
            final ProtectedExportHostOperations host,
            final DocumentLifecycleSubscription lifecycleSubscription,
            final long bindTimeoutMillis,
            final ProtectedExportBehaviorCoordinator.EdtCaller edtCaller) {
        this.host = Objects.requireNonNull(host, "host");
        this.lifecycleSubscription = Objects.requireNonNull(lifecycleSubscription, "lifecycleSubscription");
        this.bindTimeoutMillis = bindTimeoutMillis;
        this.edtCaller = Objects.requireNonNull(edtCaller, "edtCaller");
    }

    /**
     * Reactivates the original document through the native open path and verifies the rebound
     * document is the exact same instance.
     */
    public void restoreOriginalDocument(final ProtectedExportSession<?, ?, ?> session, final boolean cleanupContext)
            throws Exception {
        edtCaller.call(() -> {
            host.openFile(session.sourceFile);
            return null;
        });
        if (awaitBound(session, session.sourceFile, cleanupContext) != session.document) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.RESTORE_FAILED_KEY);
        }
    }

    /**
     * Waits event-driven until the active document is a modeling document backed by {@code file}.
     */
    public Object awaitBound(
            final ProtectedExportSession<?, ?, ?> session, final File file, final boolean cleanupContext)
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

    /** Closes the disposable copy document and deletes its backing file. */
    public void closeCopy(final ProtectedExportSession<?, ?, ?> session, final boolean cleanupContext)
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
            throw new OrchestrationRejection(ProtectedExportOrchestrator.RESTORE_FAILED_KEY);
        }
        if (session.copyFile != null && session.copyFile.isFile() && !host.releaseFileHandleFor(session.copyFile)) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.RESTORE_FAILED_KEY);
        }
        if (session.copyFile != null) {
            ProtectedExportStaging.deleteIfExists(session.copyFile.toPath());
            if (session.copyFile.isFile()) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.RESTORE_FAILED_KEY);
            }
        }
    }

    /** Runs idempotent terminal teardown while holding the session teardown lock. */
    public List<String> restoreSession(final ProtectedExportSession<?, ?, ?> session) {
        session.teardownLock.lock();
        try {
            return restoreSessionLocked(session);
        } finally {
            session.teardownLock.unlock();
        }
    }

    /** Bounded teardown fallback for {@code close()} when the worker did not terminate in time. */
    public List<String> restoreSessionBounded(final ProtectedExportSession<?, ?, ?> session, final long timeoutMillis) {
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

    /** Executes fallback teardown and delivers the report if the worker never did. */
    public void runTeardownFallback(final ProtectedExportSession<?, ?, ?> session) {
        if (session.reportDelivered.get()) {
            return;
        }
        if (session.pendingReport == null) {
            session.report(
                    ProtectedExportOrchestrator.Phase.CANCELLED,
                    false,
                    ProtectedExportOrchestrator.EXPORT_CANCELLED_KEY);
        }
        session.cleanupErrors = restoreSessionBounded(session, 10_000L);
        session.deliverReport();
    }

    private List<String> restoreSessionLocked(final ProtectedExportSession<?, ?, ?> session) {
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
            ProtectedExportStaging.deleteRecursively(session.stagingDir);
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

    private boolean verifyRestored(final ProtectedExportSession<?, ?, ?> session, final List<String> errors) {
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

    /** Compares snapshotted dirty flag, undo position, selection, and source file metadata on the EDT. */
    public boolean verifyInvariants(final ProtectedExportSession<?, ?, ?> session) throws IOException {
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

    /** Captures the authoring document's dirty flag, undo position, and selection signature on the EDT. */
    public void snapshotInvariants(final ProtectedExportSession<?, ?, ?> session) {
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

package dev.turboism.exportsettings.orchestration;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Shared revocation, host-generation, live-document, and EDT marshalling guards
 * for protected-export orchestration coordinators.
 */
public final class ProtectedExportSessionGuards implements ProtectedExportBehaviorCoordinator.SessionGuards {

    private final ProtectedExportHostPort host;
    private final OrchestrationEdtDispatcher edt;
    private final AtomicBoolean closed;
    private final Supplier<ProtectedExportSession<?, ?, ?, ?, ?, ?>> armedSupplier;
    private final LongSupplier hostGeneration;
    private final BooleanSupplier optionBindingLive;

    /**
     * Creates a shared guard helper for protected-export sessions.
     *
     * @param host host model operations port
     * @param edt EDT marshalling dispatcher
     * @param closed orchestrator closed flag
     * @param armedSupplier supplier returning the currently armed session
     * @param hostGeneration current host generation supplier
     * @param optionBindingLive supplier reporting whether the option binding is still live
     */
    public ProtectedExportSessionGuards(
            final ProtectedExportHostPort host,
            final OrchestrationEdtDispatcher edt,
            final AtomicBoolean closed,
            final Supplier<ProtectedExportSession<?, ?, ?, ?, ?, ?>> armedSupplier,
            final LongSupplier hostGeneration,
            final BooleanSupplier optionBindingLive) {
        this.host = Objects.requireNonNull(host, "host");
        this.edt = Objects.requireNonNull(edt, "edt");
        this.closed = Objects.requireNonNull(closed, "closed");
        this.armedSupplier = Objects.requireNonNull(armedSupplier, "armedSupplier");
        this.hostGeneration = Objects.requireNonNull(hostGeneration, "hostGeneration");
        this.optionBindingLive = Objects.requireNonNull(optionBindingLive, "optionBindingLive");
    }

    @Override
    public void requireGeneration(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final long expected) {
        if (hostGeneration.getAsLong() != expected
                || !optionBindingLive.getAsBoolean()
                || closed.get()
                || session.aborted.get()) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.NOT_ADMITTED_KEY);
        }
    }

    /**
     * Rejects the session if it was cancelled, aborted, or lost admission.
     *
     * @param session active export session
     */
    public void requireExportLive(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        if (session.aborted.get() || session.chooserCancelled.get()) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY);
        }
        requireSessionAdmitted(session);
    }

    /**
     * Rejects the session if orchestrator admission has been revoked.
     *
     * @param session active export session
     */
    public void requireSessionAdmitted(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        if (closed.get()
                || armedSupplier.get() != session
                || hostGeneration.getAsLong() != session.hostGeneration
                || !optionBindingLive.getAsBoolean()
                || session.aborted.get()
                || session.chooserCancelled.get()) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.REVOKED_KEY);
        }
    }

    /**
     * Verifies session admission and open document membership on the EDT.
     *
     * @param session active export session
     * @param copyExpectedOpen whether the disposable copy document is expected to remain open
     * @throws Exception if EDT marshalling fails
     */
    public void requireSessionAdmittedOnEdt(
            final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final boolean copyExpectedOpen) throws Exception {
        onEdt(() -> {
            requireSessionAdmitted(session);
            if (!host.projectContains(session.document)
                    || (copyExpectedOpen
                            && session.copyDocument != null
                            && !host.projectContains(session.copyDocument))) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.REVOKED_KEY);
            }
            return null;
        });
    }

    /**
     * Verifies that the original authoring document is still active and open in the project.
     *
     * @param session active export session
     */
    public void requireLiveDocument(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) {
        if (host.currentDocument() != session.document || !host.projectContains(session.document)) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.NOT_ADMITTED_KEY);
        }
    }

    @Override
    public void requireLiveCopy(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final String failureKey) {
        if (host.currentDocument() != session.copyDocument
                || !host.projectContains(session.copyDocument)
                || !host.projectContains(session.document)) {
            throw new OrchestrationRejection(failureKey);
        }
    }

    @Override
    public Object requireCopyModelSource(
            final ProtectedExportSession<?, ?, ?, ?, ?, ?> session, final String failureKey) {
        final Object liveSource = host.documentModelSource(session.copyDocument);
        if (liveSource == null
                || liveSource != session.copyModelSource
                || host.modelSourceCurrentInstance(liveSource) != session.copyModelInstance) {
            throw new OrchestrationRejection(failureKey);
        }
        return liveSource;
    }

    /**
     * Executes {@code action} on the EDT and unwraps {@link OrchestrationRejection} failures.
     *
     * @param <T> return value type
     * @param action callable to run on the EDT
     * @return result returned by {@code action}
     * @throws Exception if {@code action} or EDT marshalling fails
     */
    public <T> T onEdt(final Callable<T> action) throws Exception {
        try {
            return edt.call(action);
        } catch (java.lang.reflect.InvocationTargetException | java.util.concurrent.ExecutionException wrapped) {
            final Throwable cause = wrapped.getCause();
            if (cause instanceof OrchestrationRejection rejection) {
                throw rejection;
            }
            if (cause instanceof Exception exception) {
                throw exception;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw wrapped;
        }
    }
}

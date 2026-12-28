package dev.turboism.exportsettings.orchestration;

import dev.turboism.exportsettings.ProtectedExportHostOperations;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Shared revocation, host-generation, live-document, and EDT marshalling guards
 * for {@link ProtectedExportOrchestrator} and its phase coordinators.
 */
public final class ProtectedExportSessionGuards implements ProtectedExportBehaviorCoordinator.SessionGuards {

    private final ProtectedExportHostOperations host;
    private final ProtectedExportOrchestrator.EdtDispatcher edt;
    private final AtomicBoolean closed;
    private final Supplier<ProtectedExportSession<?, ?, ?>> armedSupplier;
    private final LongSupplier hostGeneration;
    private final BooleanSupplier optionBindingLive;

    public ProtectedExportSessionGuards(
            final ProtectedExportHostOperations host,
            final ProtectedExportOrchestrator.EdtDispatcher edt,
            final AtomicBoolean closed,
            final Supplier<ProtectedExportSession<?, ?, ?>> armedSupplier,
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
    public void requireGeneration(final ProtectedExportSession<?, ?, ?> session, final long expected) {
        if (hostGeneration.getAsLong() != expected
                || !optionBindingLive.getAsBoolean()
                || closed.get()
                || session.aborted.get()) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.NOT_ADMITTED_KEY);
        }
    }

    public void requireExportLive(final ProtectedExportSession<?, ?, ?> session) {
        if (session.aborted.get() || session.chooserCancelled.get()) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_CANCELLED_KEY);
        }
        requireSessionAdmitted(session);
    }

    public void requireSessionAdmitted(final ProtectedExportSession<?, ?, ?> session) {
        if (closed.get()
                || armedSupplier.get() != session
                || hostGeneration.getAsLong() != session.hostGeneration
                || !optionBindingLive.getAsBoolean()
                || session.aborted.get()
                || session.chooserCancelled.get()) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.REVOKED_KEY);
        }
    }

    public void requireSessionAdmittedOnEdt(
            final ProtectedExportSession<?, ?, ?> session, final boolean copyExpectedOpen) throws Exception {
        onEdt(() -> {
            requireSessionAdmitted(session);
            if (!host.projectContains(session.document)
                    || (copyExpectedOpen
                            && session.copyDocument != null
                            && !host.projectContains(session.copyDocument))) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.REVOKED_KEY);
            }
            return null;
        });
    }

    public void requireLiveDocument(final ProtectedExportSession<?, ?, ?> session) {
        if (host.currentDocument() != session.document || !host.projectContains(session.document)) {
            throw new OrchestrationRejection(ProtectedExportOrchestrator.NOT_ADMITTED_KEY);
        }
    }

    @Override
    public void requireLiveCopy(final ProtectedExportSession<?, ?, ?> session, final String failureKey) {
        if (host.currentDocument() != session.copyDocument
                || !host.projectContains(session.copyDocument)
                || !host.projectContains(session.document)) {
            throw new OrchestrationRejection(failureKey);
        }
    }

    @Override
    public Object requireCopyModelSource(final ProtectedExportSession<?, ?, ?> session, final String failureKey) {
        final Object liveSource = host.documentModelSource(session.copyDocument);
        if (liveSource == null
                || liveSource != session.copyModelSource
                || host.modelSourceCurrentInstance(liveSource) != session.copyModelInstance) {
            throw new OrchestrationRejection(failureKey);
        }
        return liveSource;
    }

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

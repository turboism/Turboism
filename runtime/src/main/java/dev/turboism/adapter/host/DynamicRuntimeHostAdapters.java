package dev.turboism.adapter.host;

import dev.turboism.adapter.RuntimeHostAdapters;
import dev.turboism.adapter.cubism.backup.AutoBackupAdapter;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.core.runtime.UncheckedThrowableException;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import java.io.File;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;

/** Stable adapter bundle whose calls are leased to one current host-session bundle. */
final class DynamicRuntimeHostAdapters {

    private final Object callGate = new Object();
    private final ThreadLocal<Integer> adapterCallDepth = ThreadLocal.withInitial(() -> 0);
    private final Set<TrackedRegistration> registrations = ConcurrentHashMap.newKeySet();
    private final Set<RecentPreviewRegistration> recentPreviewRegistrations = ConcurrentHashMap.newKeySet();
    private final Set<String> emittedRecentPreviewDiagnostics = ConcurrentHashMap.newKeySet();
    private final Consumer<String> recentPreviewDiagnosticSink;
    private final RuntimeHostAdapters safeMode = RuntimeHostAdapters.safeMode();
    private final RuntimeHostAdapters view = createView();

    private RuntimeHostAdapters current = safeMode;
    private boolean acceptingCalls;
    private int inFlight;
    private Runnable onOutermostAdapterCallComplete = () -> {};

    DynamicRuntimeHostAdapters() {
        this(ignored -> {});
    }

    DynamicRuntimeHostAdapters(final Consumer<String> recentPreviewDiagnosticSink) {
        this.recentPreviewDiagnosticSink =
                Objects.requireNonNull(recentPreviewDiagnosticSink, "recentPreviewDiagnosticSink");
    }

    RuntimeHostAdapters view() {
        return view;
    }

    void onOutermostAdapterCallComplete(final Runnable callback) {
        synchronized (callGate) {
            onOutermostAdapterCallComplete = Objects.requireNonNull(callback, "callback");
        }
    }

    void connect(final RuntimeHostAdapters adapters) {
        final RuntimeHostAdapters connected = Objects.requireNonNull(adapters, "adapters");
        for (RecentPreviewRegistration registration : Set.copyOf(recentPreviewRegistrations)) {
            try {
                registration.connect(connected);
            } catch (RuntimeException failure) {
                final String diagnostic =
                        "adapter-diag:preview-rebind:" + failure.getClass().getSimpleName();
                if (emittedRecentPreviewDiagnostics.add(diagnostic)) {
                    recentPreviewDiagnosticSink.accept(diagnostic);
                }
            }
        }
        synchronized (callGate) {
            current = connected;
            acceptingCalls = true;
        }
    }

    /**
     * Atomically stops issuing leases to the old delegate, waits for every issued lease to finish,
     * then closes all registrations returned by those calls. No external callback runs while the
     * call gate is held.
     */
    void deactivate() throws Exception {
        final Set<TrackedRegistration> detached;
        final Set<RecentPreviewRegistration> previewDetached;
        boolean interrupted = false;
        synchronized (callGate) {
            current = safeMode;
            acceptingCalls = false;
            while (inFlight != 0) {
                try {
                    callGate.wait();
                } catch (InterruptedException exception) {
                    interrupted = true;
                }
            }
            detached = Set.copyOf(registrations);
            previewDetached = Set.copyOf(recentPreviewRegistrations);
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }

        Throwable first = null;
        for (TrackedRegistration registration : detached) {
            try {
                registration.closeFromSession();
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                first = accumulate(first, throwable);
            }
        }
        for (RecentPreviewRegistration registration : previewDetached) {
            try {
                registration.deactivate();
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                first = accumulate(first, throwable);
            }
        }
        rethrow(first);
    }

    private RuntimeHostAdapters createView() {
        return new RuntimeHostAdapters(
                () -> call(adapters -> adapters.themeStatus().themeStatus()),
                () -> call(adapters -> adapters.renderStatus().renderStatus()),
                new ProjectWorkspaceAdapter() {
                    @Override
                    public AdapterResult<java.util.Optional<dev.turboism.sdk.cubism.ProjectSnapshot>> activeProject() {
                        return call(adapters -> adapters.projectWorkspace().activeProject());
                    }

                    @Override
                    public AdapterResult<java.util.Optional<dev.turboism.sdk.cubism.DocumentSnapshot>>
                            activeDocument() {
                        return call(adapters -> adapters.projectWorkspace().activeDocument());
                    }

                    @Override
                    public boolean controlModelTab(
                            String expectedId,
                            String targetId,
                            dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
                        return call(
                                adapters -> adapters.projectWorkspace().controlModelTab(expectedId, targetId, action));
                    }

                    @Override
                    public java.util.List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
                        return call(adapters -> adapters.projectWorkspace().activeCanvasHints());
                    }

                    @Override
                    public AdapterResult<java.util.Optional<dev.turboism.sdk.cubism.WorkspaceSnapshot>> workspace() {
                        return call(adapters -> adapters.projectWorkspace().workspace());
                    }

                    @Override
                    public AdapterResult<dev.turboism.sdk.hostread.ProjectWorkspaceSnapshot>
                            projectWorkspaceSnapshot() {
                        return call(adapters -> adapters.projectWorkspace().projectWorkspaceSnapshot());
                    }
                },
                () -> call(adapters -> adapters.clipMaskRead().clipMasks()),
                new StatusToolbarAdapter() {
                    @Override
                    public AdapterResult<Registration> notifyStatus(
                            final dev.turboism.sdk.ui.StatusNotification notification) {
                        return call(adapters -> track(adapters.statusToolbar().notifyStatus(notification)));
                    }

                    @Override
                    public AdapterResult<Registration> notifyCanvasHint(
                            final dev.turboism.sdk.ui.CanvasHintNotification notification) {
                        return call(adapters -> track(adapters.statusToolbar().notifyCanvasHint(notification)));
                    }
                },
                new UiSurfaceAdapter() {
                    @Override
                    public AdapterResult<Registration> openDialog(final dev.turboism.sdk.ui.DialogRequest request) {
                        return call(adapters -> track(adapters.uiSurface().openDialog(request)));
                    }

                    @Override
                    public AdapterResult<Boolean> confirmDialog(final dev.turboism.sdk.ui.DialogRequest request) {
                        return call(adapters -> adapters.uiSurface().confirmDialog(request));
                    }

                    @Override
                    public AdapterResult<java.util.Optional<String>> requestFile(
                            final dev.turboism.sdk.ui.FileChooserRequest request) {
                        return call(adapters -> adapters.uiSurface().requestFile(request));
                    }

                    @Override
                    public AdapterResult<Registration> contributeRecentProjectBoard(
                            final String pluginId, final dev.turboism.sdk.ui.EmbeddedPanelContribution contribution) {
                        return call(adapters ->
                                track(adapters.uiSurface().contributeRecentProjectBoard(pluginId, contribution)));
                    }

                    @Override
                    public AdapterResult<Boolean> createNewAnimationProject() {
                        return call(adapters -> adapters.uiSurface().createNewAnimationProject());
                    }

                    @Override
                    public AdapterResult<java.util.List<dev.turboism.sdk.ui.PaletteTabInfo>> listPaletteTabs() {
                        return call(adapters -> adapters.uiSurface().listPaletteTabs());
                    }

                    @Override
                    public AdapterResult<Registration> openPaletteFlyout(
                            final String pluginId, final dev.turboism.sdk.ui.PaletteFlyoutRequest request) {
                        return call(adapters -> track(adapters.uiSurface().openPaletteFlyout(pluginId, request)));
                    }

                    @Override
                    public AdapterResult<dev.turboism.sdk.ui.ProgressDialogHandle> openProgressDialog(
                            final dev.turboism.sdk.ui.ProgressDialogRequest request) {
                        return call(adapters -> adapters.uiSurface().openProgressDialog(request));
                    }

                    @Override
                    public AdapterResult<Registration> openCardWindow(
                            final dev.turboism.sdk.ui.CardWindowRequest request) {
                        return call(adapters -> track(adapters.uiSurface().openCardWindow(request)));
                    }
                },
                dev.turboism.adapter.cubism.workspace.RecentFileAdapter.connected(
                        new dev.turboism.adapter.cubism.workspace.RecentFileAdapter.HostOperations() {
                            @Override
                            public java.util.List<dev.turboism.sdk.cubism.recentfile.RecentFileSummary> list() {
                                return call(adapters -> adapters.recentFiles().list());
                            }

                            @Override
                            public java.util.Optional<dev.turboism.sdk.cubism.recentfile.RecentFileId> current() {
                                return call(adapters -> adapters.recentFiles().current());
                            }

                            @Override
                            public boolean open(final dev.turboism.sdk.cubism.recentfile.RecentFileId id) {
                                return call(adapters -> adapters.recentFiles().open(id));
                            }

                            @Override
                            public boolean available() {
                                return call(adapters -> adapters.recentFiles().available());
                            }
                        }),
                new dev.turboism.adapter.cubism.workspace.ScreenshotCaptureAdapter() {
                    @Override
                    public CompletionStage<dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult> capture(
                            final dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest request) {
                        return callAsync(adapters -> adapters.screenshots().capture(request));
                    }

                    @Override
                    public boolean available() {
                        return call(adapters -> adapters.screenshots().available());
                    }
                },
                dev.turboism.adapter.cubism.workspace.RecentPreviewContributionAdapter.connected(
                        new dev.turboism.adapter.cubism.workspace.RecentPreviewContributionAdapter.HostOperations() {
                            @Override
                            public dev.turboism.sdk.plugin.Registration contribute(
                                    final dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer renderer) {
                                return call(adapters -> trackRecentPreview(renderer, adapters));
                            }

                            @Override
                            public void refresh() {
                                call(adapters -> {
                                    adapters.recentPreviews().refresh();
                                    return null;
                                });
                            }

                            @Override
                            public boolean available() {
                                return call(
                                        adapters -> adapters.recentPreviews().available());
                            }
                        }),
                new AutoBackupAdapter() {
                    @Override
                    public AutoBackupAdapter.Snapshot settings() {
                        return call(adapters -> adapters.autoBackup().settings());
                    }

                    @Override
                    public AutoBackupAdapter.Snapshot applySettings(final AutoBackupAdapter.Snapshot target) {
                        return call(adapters -> adapters.autoBackup().applySettings(target));
                    }

                    @Override
                    public java.util.List<AutoBackupAdapter.Document> documents() {
                        return call(adapters -> adapters.autoBackup().documents());
                    }

                    @Override
                    public void triggerBackupNow() {
                        call(adapters -> {
                            adapters.autoBackup().triggerBackupNow();
                            return null;
                        });
                    }

                    @Override
                    public File saveDocumentFor(
                            final File matchFile, final List<String> documentUids, final long timestampMillis) {
                        return call(adapters ->
                                adapters.autoBackup().saveDocumentFor(matchFile, documentUids, timestampMillis));
                    }

                    @Override
                    public boolean available() {
                        return call(adapters -> adapters.autoBackup().available());
                    }
                },
                dev.turboism.ui.resource.RuntimeUiResourceService.forwardingView(
                        reference -> call(adapters -> adapters.uiResources().availability(reference)),
                        (reference, disabled) -> call(
                                adapters -> dev.turboism.ui.resource.RuntimeUiResourceService.resolveForPresentation(
                                        adapters.uiResources(), reference, disabled))));
    }

    private void enterAdapterCall() {
        adapterCallDepth.set(adapterCallDepth.get() + 1);
    }

    private boolean exitAdapterCall() {
        final int remainingDepth = adapterCallDepth.get() - 1;
        final boolean outermost = remainingDepth == 0;
        if (outermost) {
            adapterCallDepth.remove();
        } else {
            adapterCallDepth.set(remainingDepth);
        }
        return outermost;
    }

    private <T> T call(final Function<RuntimeHostAdapters, T> operation) {
        final CallLease lease = acquireLease();
        enterAdapterCall();
        T result = null;
        Throwable primary = null;
        try {
            result = operation.apply(lease.adapters());
        } catch (Throwable throwable) {
            FatalErrors.rethrowIfFatal(throwable);
            primary = throwable;
        }

        releaseLease(lease);
        final boolean outermost = exitAdapterCall();

        final Throwable deferredCleanupFailure = runOutermostCallback(outermost, lease);

        if (primary != null) {
            if (deferredCleanupFailure != null && deferredCleanupFailure != primary) {
                primary.addSuppressed(deferredCleanupFailure);
            }
            return rethrowCallFailure(primary);
        }
        if (deferredCleanupFailure != null) {
            return rethrowCallFailure(deferredCleanupFailure);
        }
        return result;
    }

    /**
     * Async sibling of {@link #call}: the issued lease stays counted until the returned
     * stage reaches a terminal state, so a session deactivate/close cannot complete
     * while the host operation (for example an EDT screenshot capture) is still in
     * flight. The outermost-call completion callback runs once per counted lease, when
     * the stage settles.
     */
    private <T> CompletionStage<T> callAsync(final Function<RuntimeHostAdapters, CompletionStage<T>> operation) {
        final CallLease lease = acquireLease();
        enterAdapterCall();
        CompletionStage<T> stage;
        Throwable primary = null;
        try {
            stage = operation.apply(lease.adapters());
        } catch (Throwable throwable) {
            FatalErrors.rethrowIfFatal(throwable);
            primary = throwable;
            stage = null;
        }

        final boolean outermost = exitAdapterCall();

        if (primary != null) {
            releaseLease(lease);
            final Throwable deferredCleanupFailure = runOutermostCallback(outermost, lease);
            if (deferredCleanupFailure != null && deferredCleanupFailure != primary) {
                primary.addSuppressed(deferredCleanupFailure);
            }
            return rethrowCallFailure(primary);
        }
        return stage.whenComplete((ignored, failure) -> {
            releaseLease(lease);
            final Throwable deferredCleanupFailure = runOutermostCallback(outermost, lease);
            if (deferredCleanupFailure != null) {
                throw new CompletionException(deferredCleanupFailure);
            }
        });
    }

    private Throwable runOutermostCallback(final boolean outermost, final CallLease lease) {
        if (!outermost || !lease.counted()) {
            return null;
        }
        final Runnable callback;
        synchronized (callGate) {
            callback = onOutermostAdapterCallComplete;
        }
        try {
            callback.run();
            return null;
        } catch (Throwable throwable) {
            FatalErrors.rethrowIfFatal(throwable);
            return throwable;
        }
    }

    private static <T> T rethrowCallFailure(final Throwable throwable) {
        DynamicRuntimeHostAdapters.<RuntimeException>sneakyThrow(throwable);
        throw new AssertionError("unreachable");
    }

    // Type-erased rethrow propagates the original exception from the proxied host adapter.
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneakyThrow(final Throwable throwable) throws T {
        throw (T) throwable;
    }

    private CallLease acquireLease() {
        synchronized (callGate) {
            if (!acceptingCalls) {
                return new CallLease(safeMode, false);
            }
            inFlight++;
            return new CallLease(current, true);
        }
    }

    private void releaseLease(final CallLease lease) {
        if (!lease.counted()) {
            return;
        }
        synchronized (callGate) {
            inFlight--;
            if (inFlight == 0) {
                callGate.notifyAll();
            }
        }
    }

    boolean isInAdapterCallOnCurrentThread() {
        return adapterCallDepth.get() > 0;
    }

    boolean acceptingCallsForTest() {
        synchronized (callGate) {
            return acceptingCalls;
        }
    }

    private AdapterResult<Registration> track(final AdapterResult<Registration> result) {
        if (!result.isAvailable()) {
            return result;
        }
        return AdapterResult.available(track(result.value().orElseThrow()));
    }

    private Registration track(final Registration registration) {
        final TrackedRegistration tracked =
                new TrackedRegistration(Objects.requireNonNull(registration, "registration"));
        registrations.add(tracked);
        return tracked;
    }

    private Registration trackRecentPreview(
            final dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer renderer,
            final RuntimeHostAdapters adapters) {
        final RecentPreviewRegistration tracked =
                new RecentPreviewRegistration(Objects.requireNonNull(renderer, "renderer"));
        recentPreviewRegistrations.add(tracked);
        try {
            tracked.connect(adapters);
            return tracked;
        } catch (Throwable throwable) {
            FatalErrors.rethrowIfFatal(throwable);
            recentPreviewRegistrations.remove(tracked);
            rethrowUnchecked(throwable);
            throw new AssertionError("unreachable");
        }
    }

    int trackedRegistrationCountForTest() {
        return registrations.size();
    }

    int trackedRecentPreviewRegistrationCountForTest() {
        return recentPreviewRegistrations.size();
    }

    private final class RecentPreviewRegistration implements Registration {
        private final dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer renderer;
        private Registration delegate;
        private boolean closed;

        private RecentPreviewRegistration(final dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer renderer) {
            this.renderer = renderer;
        }

        private synchronized void connect(final RuntimeHostAdapters adapters) {
            if (closed || delegate != null) {
                return;
            }
            delegate = Objects.requireNonNull(
                    adapters.recentPreviews().contribute(renderer), "recent preview registration");
        }

        private synchronized void deactivate() {
            closeDelegate();
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closeDelegate();
            closed = true;
            recentPreviewRegistrations.remove(this);
        }

        private void closeDelegate() {
            final Registration active = delegate;
            if (active == null) {
                return;
            }
            active.close();
            delegate = null;
        }
    }

    private final class TrackedRegistration implements Registration {
        private final Registration delegate;
        private CloseState state = CloseState.OPEN;
        private CompletableFuture<Void> inFlightClose;
        private Thread closeOwner;

        private TrackedRegistration(final Registration delegate) {
            this.delegate = delegate;
        }

        @Override
        public void close() {
            closeAttempt();
        }

        private void closeFromSession() {
            closeAttempt();
        }

        private void closeAttempt() {
            final CloseAttempt attempt = beginClose();
            if (attempt.owner()) {
                executeClose(attempt.completion());
                return;
            }
            await(attempt.completion());
        }

        private synchronized CloseAttempt beginClose() {
            if (state == CloseState.CLOSED) {
                return new CloseAttempt(false, CompletableFuture.completedFuture(null));
            }
            if (state == CloseState.CLOSING) {
                if (closeOwner == Thread.currentThread()) {
                    return new CloseAttempt(false, CompletableFuture.completedFuture(null));
                }
                return new CloseAttempt(false, inFlightClose);
            }
            state = CloseState.CLOSING;
            closeOwner = Thread.currentThread();
            inFlightClose = new CompletableFuture<>();
            return new CloseAttempt(true, inFlightClose);
        }

        private void executeClose(final CompletableFuture<Void> completion) {
            try {
                delegate.close();
                synchronized (this) {
                    state = CloseState.CLOSED;
                    closeOwner = null;
                    inFlightClose = null;
                }
                registrations.remove(this);
                completion.complete(null);
            } catch (Throwable throwable) {
                FatalErrors.rethrowIfFatal(throwable);
                synchronized (this) {
                    state = CloseState.OPEN;
                    closeOwner = null;
                    inFlightClose = null;
                }
                completion.completeExceptionally(throwable);
                rethrowUnchecked(throwable);
            }
        }
    }

    /** Bounded wait for a concurrent close owner; the EDT must never block indefinitely. */
    private static final long CLOSE_JOIN_TIMEOUT_MILLIS = 5_000L;

    private static void await(final CompletableFuture<Void> completion) {
        try {
            completion.get(CLOSE_JOIN_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            throw new IllegalStateException(
                    "registration close did not finish within " + CLOSE_JOIN_TIMEOUT_MILLIS + "ms", timeout);
        } catch (ExecutionException exception) {
            rethrowUnchecked(exception.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while awaiting registration close", interrupted);
        }
    }

    private static Throwable accumulate(final Throwable first, final Throwable next) {
        if (first == null) {
            return next;
        }
        if (first != next) {
            first.addSuppressed(next);
        }
        return first;
    }

    private static void rethrow(final Throwable throwable) throws Exception {
        if (throwable == null) {
            return;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (throwable instanceof Exception exception) {
            throw exception;
        }
        throw new UncheckedThrowableException(throwable);
    }

    private static void rethrowUnchecked(final Throwable throwable) {
        if (throwable == null) {
            return;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new CompletionException(throwable);
    }

    private enum CloseState {
        OPEN,
        CLOSING,
        CLOSED
    }

    private record CallLease(RuntimeHostAdapters adapters, boolean counted) {}

    private record CloseAttempt(boolean owner, CompletableFuture<Void> completion) {}
}

package dev.turboism.script.gateway;

import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.mesh.MeshCanvasSession;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import javax.swing.SwingUtilities;

/**
 * Package-private collaborator tracking session-owned {@link AutoCloseable} registrations,
 * deterministic enable/session teardown, and UI-thread close routing for
 * {@link PythonSdkGatewaySession}.
 */
final class GatewaySessionRegistrations {

    static final String CLOSE_MEMBER_NAME = "close";
    static final String UNREGISTER_MEMBER_NAME = "unregister";
    private static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    private static final String UI_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.ui.";
    private static final String MENU_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.menu.";

    private final SessionRegistrationTracker trackedRegistrations = new SessionRegistrationTracker();
    private final PythonSdkGatewaySession.CallbackSender callbackSender;
    private final Duration uiTimeout;

    GatewaySessionRegistrations(
            final PythonSdkGatewaySession.CallbackSender callbackSender, final Duration uiTimeout) {
        this.callbackSender = Objects.requireNonNull(callbackSender, "callbackSender");
        this.uiTimeout = Objects.requireNonNull(uiTimeout, "uiTimeout");
    }

    SessionRegistrationTracker tracker() {
        return trackedRegistrations;
    }

    void beginEnablePhase() {
        trackedRegistrations.beginEnablePhase();
    }

    void closeEnablePhaseRegistrations() {
        closeTrackedRegistrations(trackedRegistrations.drainEnablePhase());
    }

    void closeAllRegistrations() {
        closeTrackedRegistrations(trackedRegistrations.drainAll());
    }

    int liveRegistrationCount() {
        return trackedRegistrations.size();
    }

    void closeTrackedRegistrations(final List<SessionRegistrationTracker.TrackedEntry> drained) {
        if (drained.isEmpty()) {
            return;
        }
        final LinkedHashSet<Integer> callbacksToRelease = new LinkedHashSet<>();
        for (SessionRegistrationTracker.TrackedEntry entry : drained) {
            closeTrackedHandleDeterministically(entry.closeable());
            callbacksToRelease.addAll(entry.callbackIds());
        }
        notifyReleaseCallbacks(callbacksToRelease);
    }

    void notifyReleaseCallbacks(final Collection<Integer> callbackIds) {
        if (callbackIds == null || callbackIds.isEmpty()) {
            return;
        }
        try {
            callbackSender.sendReleaseCallbacks(List.copyOf(callbackIds));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort one-way notification; worker teardown or phase cleanup remains safe.
        }
    }

    void closeTrackedHandleDeterministically(final AutoCloseable handle) {
        if (handle == null) {
            return;
        }
        if (requiresUiThreadForClose(handle) && !SwingUtilities.isEventDispatchThread()) {
            EdtDispatch.runEventually(
                    "python sdk gateway handle close", uiTimeout, () -> closeTrackedHandleQuietly(handle));
            return;
        }
        closeTrackedHandleQuietly(handle);
    }

    private static void closeTrackedHandleQuietly(final AutoCloseable handle) {
        try {
            handle.close();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Best-effort deterministic cleanup: one failed handle never blocks the rest.
        }
    }

    static boolean isSessionOwnedCloseable(final Object value) {
        if (!(value instanceof AutoCloseable)) {
            return false;
        }
        // Explicitly exclude shared host/plugin containers and registries so plugin disable or
        // session teardown can never close shared infrastructure.
        if (value instanceof DisposableScope
                || value instanceof MeshToolRegistry
                || value instanceof ModelingToolRegistry
                || value instanceof AutoMeshAlgorithmRegistry
                || value instanceof TemporaryDeformToolRegistry) {
            return false;
        }
        return value instanceof Registration
                || value instanceof OwPreviewService.CameraScaleSubscription
                || value instanceof FileChooserHistoryService.Registration
                || value instanceof OwnedModel
                || value instanceof OwnedMoc
                || value instanceof PreviewFrameSource
                || value instanceof MeshCanvasSession
                || value instanceof HostViewPanelHandle
                || value instanceof CubismModel.ReadScope
                || value instanceof UserFileHandle
                || value instanceof TurboismProgressDialog;
    }

    static boolean isExplicitCloseMember(final Object receiver, final String member) {
        if (CLOSE_MEMBER_NAME.equals(member)) {
            return true;
        }
        return UNREGISTER_MEMBER_NAME.equals(member) && receiver instanceof FileChooserHistoryService.Registration;
    }

    void untrackIfExplicitClose(final Object receiver, final String member) {
        if (receiver instanceof AutoCloseable closeable && isExplicitCloseMember(receiver, member)) {
            untrackAndReleaseCallbacks(closeable);
        }
    }

    void untrackAndReleaseCallbacks(final AutoCloseable closeable) {
        final SessionRegistrationTracker.TrackedEntry removed = trackedRegistrations.untrackEntry(closeable);
        if (removed != null) {
            notifyReleaseCallbacks(removed.callbackIds());
        }
    }

    static boolean requiresUiThreadForClose(final Object receiver) {
        if (receiver == null) {
            return false;
        }
        // Pure native or thread-safe non-UI handles: close directly on the cleanup thread to avoid
        // unnecessary EDT dispatch or blocking.
        if (receiver instanceof OwnedModel
                || receiver instanceof OwnedMoc
                || receiver instanceof CubismModel.ReadScope
                || receiver instanceof PreviewFrameSource
                || receiver instanceof FileChooserHistoryService.Registration
                || receiver instanceof UserFileHandle) {
            return false;
        }
        if (receiver instanceof HostViewPanelHandle
                || receiver instanceof MeshCanvasSession
                || receiver instanceof OwPreviewService.CameraScaleSubscription
                || receiver instanceof TurboismProgressDialog
                || receiver instanceof dev.turboism.sdk.cubism.CubismFacade
                || receiver instanceof dev.turboism.sdk.menu.MenuRegistry) {
            return true;
        }
        final String sdkType = GatewayPermissionPolicy.primarySdkTypeName(receiver.getClass());
        return sdkType.startsWith(CUBISM_SDK_PACKAGE_PREFIX)
                || sdkType.startsWith(UI_SDK_PACKAGE_PREFIX)
                || sdkType.startsWith(MENU_SDK_PACKAGE_PREFIX);
    }
}

package dev.turboism.script.gateway;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.core.OwnedMoc;
import dev.turboism.sdk.cubism.core.OwnedModel;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.cubism.mesh.MeshBrush;
import dev.turboism.sdk.cubism.mesh.MeshCanvasSession;
import dev.turboism.sdk.cubism.mesh.MeshToolRegistry;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.modeling.ModelingBrush;
import dev.turboism.sdk.cubism.modeling.ModelingToolRegistry;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformToolRegistry;
import dev.turboism.sdk.hostread.AsyncHostReadHandle;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.ui.host.EdtDispatch;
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
    static final String DISMISS_MEMBER_NAME = "dismiss";
    private static final String CUBISM_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.cubism.";
    private static final String UI_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.ui.";
    private static final String MENU_SDK_PACKAGE_PREFIX = "dev.turboism.sdk.menu.";

    private final SessionRegistrationTracker trackedRegistrations = new SessionRegistrationTracker();
    private final PythonSdkGatewaySession.CallbackSender callbackSender;
    private final Duration uiTimeout;

    GatewaySessionRegistrations(final PythonSdkGatewaySession.CallbackSender callbackSender, final Duration uiTimeout) {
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

    static boolean isExplicitlyExcludedCloseableType(final Class<?> type) {
        if (type == null || !AutoCloseable.class.isAssignableFrom(type)) {
            return false;
        }
        // Explicitly exclude shared host/plugin containers, registries, and runtime-owned tool
        // activation brushes so plugin disable or session teardown can never close shared or
        // runtime-owned infrastructure.
        return DisposableScope.class.isAssignableFrom(type)
                || MeshToolRegistry.class.isAssignableFrom(type)
                || ModelingToolRegistry.class.isAssignableFrom(type)
                || AutoMeshAlgorithmRegistry.class.isAssignableFrom(type)
                || TemporaryDeformToolRegistry.class.isAssignableFrom(type)
                || MeshBrush.class.isAssignableFrom(type)
                || ModelingBrush.class.isAssignableFrom(type);
    }

    static boolean isSessionOwnedCloseableType(final Class<?> type) {
        if (type == null || !AutoCloseable.class.isAssignableFrom(type)) {
            return false;
        }
        if (isExplicitlyExcludedCloseableType(type)) {
            return false;
        }
        return Registration.class.isAssignableFrom(type)
                || OwPreviewService.CameraScaleSubscription.class.isAssignableFrom(type)
                || FileChooserHistoryService.Registration.class.isAssignableFrom(type)
                || OwnedModel.class.isAssignableFrom(type)
                || OwnedMoc.class.isAssignableFrom(type)
                || PreviewFrameSource.class.isAssignableFrom(type)
                || MeshCanvasSession.class.isAssignableFrom(type)
                || HostViewPanelHandle.class.isAssignableFrom(type)
                || CubismModel.ReadScope.class.isAssignableFrom(type)
                || UserFileHandle.class.isAssignableFrom(type)
                || TurboismProgressDialog.class.isAssignableFrom(type)
                || TaskHandle.class.isAssignableFrom(type)
                || AsyncHostReadHandle.class.isAssignableFrom(type)
                || ScriptRunHandle.class.isAssignableFrom(type)
                || BoundedLineReader.class.isAssignableFrom(type);
    }

    static boolean isSessionOwnedCloseable(final Object value) {
        return value instanceof AutoCloseable && isSessionOwnedCloseableType(value.getClass());
    }

    static boolean isExplicitCloseMember(final Object receiver, final String member) {
        if (CLOSE_MEMBER_NAME.equals(member)) {
            return true;
        }
        if (UNREGISTER_MEMBER_NAME.equals(member)) {
            return receiver instanceof FileChooserHistoryService.Registration;
        }
        return DISMISS_MEMBER_NAME.equals(member)
                && (receiver instanceof ProgressDialogHandle || receiver instanceof CanvasHintHandle);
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
                || receiver instanceof UserFileHandle
                || receiver instanceof TaskHandle
                || receiver instanceof AsyncHostReadHandle
                || receiver instanceof ScriptRunHandle
                || receiver instanceof BoundedLineReader) {
            return false;
        }
        if (receiver instanceof HostViewPanelHandle
                || receiver instanceof MeshCanvasSession
                || receiver instanceof OwPreviewService.CameraScaleSubscription
                || receiver instanceof TurboismProgressDialog
                || receiver instanceof ProgressDialogHandle
                || receiver instanceof CanvasHintHandle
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

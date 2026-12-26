package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Decoupled runtime bridge for {@link OwProjectService} backed by {@link OwViewerSessionKernel},
 * {@link OwPreviewDiagnosticsHostProfile}, and {@link OwProjectPersistenceSupport}.
 */
public final class NativeOwProjectBridge implements OwProjectService {

    private static final String SERVICE_NAME = "owProject";
    private static final String OP_CAPABILITIES = "owProject.capabilities";
    private static final String OP_READ_STATE = "owProject.readState";
    private static final String OP_SAVE_PROJECT = "owProject.saveProject";
    private static final String OP_SAVE_PROJECT_AS = "owProject.saveProjectAs";
    private static final String OP_SET_DIRTY = "owProject.setDirty";

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwPreviewDiagnosticsHostProfile profile;

    NativeOwProjectBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwPreviewDiagnosticsHostProfile profile) {
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    /**
     * Creates a live runtime bridge for a reviewed Cubism version and host class loader.
     *
     * @param cubismVersion reviewed Cubism version string
     * @param hostLoader Cubism host class loader
     * @return optional bridge when both session and preview/diagnostics profiles are reviewed
     */
    public static Optional<OwProjectService> createForHost(final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwPreviewDiagnosticsHostProfile> projectProfile =
                OwPreviewDiagnosticsHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || projectProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwProjectBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), projectProfile.get()));
    }

    /**
     * Creates a live delegating {@link OwProjectService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating project service
     */
    public static OwProjectService createLiveService() {
        return new LiveDelegatingProjectService();
    }

    private static final class LiveDelegatingProjectService implements OwProjectService {

        private OwProjectService resolve() {
            return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                    .orElseGet(OwProjectService::unavailable);
        }

        @Override
        public ProjectCapabilities capabilities() {
            return resolve().capabilities();
        }

        @Override
        public ProjectStateSnapshot readState() {
            return resolve().readState();
        }

        @Override
        public ProjectStateSnapshot saveProject() {
            return resolve().saveProject();
        }

        @Override
        public ProjectStateSnapshot saveProjectAs(final Path targetFile) {
            return resolve().saveProjectAs(targetFile);
        }

        @Override
        public ProjectStateSnapshot saveProjectAs(final UserFileHandle targetFile) {
            return resolve().saveProjectAs(targetFile);
        }

        @Override
        public ProjectStateSnapshot setDirty(final boolean dirty) {
            return resolve().setDirty(dirty);
        }
    }

    @Override
    public ProjectCapabilities capabilities() {
        return OwViewerSessionKernel.onHostThread(OP_CAPABILITIES, () -> {
            OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            return new ProjectCapabilities(true, true, true, true, "");
        });
    }

    @Override
    public ProjectStateSnapshot readState() {
        return OwViewerSessionKernel.onHostThread(OP_READ_STATE, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            return OwProjectPersistenceSupport.readProjectState(session.project(), profile);
        });
    }

    @Override
    public ProjectStateSnapshot saveProject() {
        return OwViewerSessionKernel.onHostThread(OP_SAVE_PROJECT, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            OwProjectPersistenceSupport.saveProjectToCurrentPath(
                    session.project(),
                    profile.projectModelPathGetter(),
                    profile.projectSaveExeMethod(),
                    profile.projectDirtySetter());
            return OwProjectPersistenceSupport.readProjectState(session.project(), profile);
        });
    }

    @Override
    public ProjectStateSnapshot saveProjectAs(final Path targetFile) {
        Objects.requireNonNull(targetFile, "targetFile");
        return OwViewerSessionKernel.onHostThread(OP_SAVE_PROJECT_AS, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            OwProjectPersistenceSupport.saveProjectAs(
                    session.project(),
                    profile.projectModelPathSetter(),
                    profile.projectSaveExeMethod(),
                    profile.projectDirtySetter(),
                    targetFile);
            return OwProjectPersistenceSupport.readProjectState(session.project(), profile);
        });
    }

    @Override
    public ProjectStateSnapshot saveProjectAs(final UserFileHandle targetFile) {
        Objects.requireNonNull(targetFile, "targetFile");
        throw new UnsupportedOperationException(
                "UserFileHandle resolution is enforced by CubismFacadeImpl; pass through CubismFacade#owProject().");
    }

    @Override
    public ProjectStateSnapshot setDirty(final boolean dirty) {
        return OwViewerSessionKernel.onHostThread(OP_SET_DIRTY, () -> {
            final NativeOwWindowController.LiveOwSession session =
                    OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
            OwProjectPersistenceSupport.setDirty(session.project(), profile.projectDirtySetter(), dirty);
            return OwProjectPersistenceSupport.readProjectState(session.project(), profile);
        });
    }
}

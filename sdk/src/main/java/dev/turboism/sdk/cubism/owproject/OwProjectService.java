package dev.turboism.sdk.cubism.owproject;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;

/**
 * Exposes decoupled Cubism Original Workflow ({@code OWViewer}) project state inspection and
 * headless persistence across reviewed Cubism Editor versions ({@code 5.0.00} through
 * {@code 5.3.05}).
 *
 * <p>Saves directly through {@code OWData_Project#saveModel3Json_exe(File)} so headless workflows
 * never trigger modal Swing file chooser dialogs. All operations fail closed with
 * {@link IllegalStateException} when {@code OWViewer} is closed or no {@code .model3.json} project
 * is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwProjectService {

    /**
     * Queries host capability support for OWViewer project state and headless persistence on the
     * active Cubism Editor version.
     *
     * @return immutable capability snapshot
     */
    ProjectCapabilities capabilities();

    /**
     * Reads the live {@code OWData_Project} state snapshot, including path, file name, and dirty flag.
     *
     * @return immutable project state snapshot
     */
    ProjectStateSnapshot readState();

    /**
     * Saves the active Original Workflow project ({@code .model3.json}) to its current backing path
     * without displaying modal dialogs.
     *
     * @return refreshed project state snapshot
     */
    ProjectStateSnapshot saveProject();

    /**
     * Saves the active Original Workflow project ({@code .model3.json}) to an explicit destination
     * path without displaying modal dialogs.
     *
     * @param targetFile destination {@code .model3.json} path
     * @return refreshed project state snapshot
     */
    ProjectStateSnapshot saveProjectAs(Path targetFile);

    /**
     * Saves the active Original Workflow project ({@code .model3.json}) to an explicit destination
     * using a capability-scoped {@link UserFileHandle} without displaying modal dialogs.
     *
     * @param targetFile write-mode user file handle for the destination {@code .model3.json} file
     * @return refreshed project state snapshot
     */
    ProjectStateSnapshot saveProjectAs(UserFileHandle targetFile);

    /**
     * Explicitly updates the dirty flag on the active {@code OWData_Project}.
     *
     * @param dirty target dirty state
     * @return refreshed project state snapshot
     */
    ProjectStateSnapshot setDirty(boolean dirty);

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwProjectService unavailable() {
        return UnavailableOwProjectService.INSTANCE;
    }

    /**
     * Capability flags for OWViewer project state and persistence on the active host version.
     *
     * @param projectStateSupported whether reading project path, name, and dirty state is supported
     * @param saveProjectSupported whether headless {@link #saveProject()} is supported
     * @param saveProjectAsSupported whether headless {@link #saveProjectAs(UserFileHandle)} is supported
     * @param dirtyControlSupported whether {@link #setDirty(boolean)} is supported
     * @param unavailableReason human-readable degradation reason, or empty string
     */
    record ProjectCapabilities(
            boolean projectStateSupported,
            boolean saveProjectSupported,
            boolean saveProjectAsSupported,
            boolean dirtyControlSupported,
            String unavailableReason) {

        /**
         * Normalizes optional reason string.
         *
         * @param projectStateSupported project state support
         * @param saveProjectSupported save support
         * @param saveProjectAsSupported save-as support
         * @param dirtyControlSupported dirty control support
         * @param unavailableReason degradation reason
         */
        public ProjectCapabilities {
            unavailableReason = unavailableReason == null ? "" : unavailableReason;
        }
    }

    /**
     * Immutable snapshot of the active {@code OWData_Project} state.
     *
     * @param projectLoaded whether an {@code OWData_Project} is loaded
     * @param projectPath backing {@code .model3.json} file path, or empty string
     * @param model3JsonName {@code .model3.json} display file name from {@code getModel3JsonName()}, or empty string
     * @param dirty whether the project has unsaved changes from {@code isDirty()}
     */
    record ProjectStateSnapshot(boolean projectLoaded, String projectPath, String model3JsonName, boolean dirty) {

        /**
         * Normalizes optional string fields.
         *
         * @param projectLoaded project loaded flag
         * @param projectPath project file path
         * @param model3JsonName model3.json file name
         * @param dirty dirty state flag
         */
        public ProjectStateSnapshot {
            projectPath = projectPath == null ? "" : projectPath;
            model3JsonName = model3JsonName == null ? "" : model3JsonName;
        }
    }
}

enum UnavailableOwProjectService implements OwProjectService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow Project service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public ProjectCapabilities capabilities() {
        throw unavailableError("capabilities");
    }

    @Override
    public ProjectStateSnapshot readState() {
        throw unavailableError("readState");
    }

    @Override
    public ProjectStateSnapshot saveProject() {
        throw unavailableError("saveProject");
    }

    @Override
    public ProjectStateSnapshot saveProjectAs(final Path targetFile) {
        throw unavailableError("saveProjectAs");
    }

    @Override
    public ProjectStateSnapshot saveProjectAs(final UserFileHandle targetFile) {
        throw unavailableError("saveProjectAs");
    }

    @Override
    public ProjectStateSnapshot setDirty(final boolean dirty) {
        throw unavailableError("setDirty");
    }
}

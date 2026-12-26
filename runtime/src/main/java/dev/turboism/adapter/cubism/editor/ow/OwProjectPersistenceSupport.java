package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectStateSnapshot;
import java.io.File;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Shared internal persistence collaborator for {@code OWData_Project} reused by
 * {@link NativeOwProjectBridge} and {@link NativeExpressionPoseBridge}.
 *
 * <p>Persists projects via {@code saveModel3Json_exe(File)} to bypass Swing modal file chooser
 * dialogs in {@code saveAsModel3Json()}.</p>
 */
final class OwProjectPersistenceSupport {

    private static final String ERR_NO_PROJECT_PATH =
            "Active OWViewer project has no backing .model3.json path; use saveProjectAs.";
    private static final String ERR_SAVE_FAILED = "Cubism rejected OW project save to ";

    private OwProjectPersistenceSupport() {}

    static ProjectStateSnapshot readProjectState(final Object project, final OwPreviewDiagnosticsHostProfile profile) {
        Objects.requireNonNull(profile, "profile");
        if (project == null) {
            return new ProjectStateSnapshot(false, "", "", false);
        }
        final String path = OwViewerSessionKernel.asString(
                OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.projectModelPathGetter()));
        final String name = resolveModel3JsonName(project, path, profile.projectModelNameGetter());
        final boolean dirty = OwViewerSessionKernel.asBoolean(
                OwViewerSessionKernel.invokeZeroArgOrNull(project, profile.projectDirtyGetter()));
        return new ProjectStateSnapshot(true, path, name, dirty);
    }

    static String resolveModel3JsonName(final Object project, final String path, final String modelNameGetter) {
        if (project != null && modelNameGetter != null && !modelNameGetter.isBlank()) {
            final String fromHost =
                    OwViewerSessionKernel.asString(OwViewerSessionKernel.invokeZeroArgOrNull(project, modelNameGetter));
            if (!fromHost.isBlank()) {
                return fromHost;
            }
        }
        if (path == null || path.isBlank()) {
            return "";
        }
        final Path fileName = Path.of(path).getFileName();
        return fileName == null ? "" : fileName.toString();
    }

    static void saveProjectToCurrentPath(
            final Object project, final String pathGetter, final String saveExeMethod, final String dirtySetter) {
        Objects.requireNonNull(project, "project");
        final String modelPath =
                OwViewerSessionKernel.asString(OwViewerSessionKernel.invokeZeroArgOrNull(project, pathGetter));
        if (modelPath.isBlank()) {
            throw new IllegalStateException(ERR_NO_PROJECT_PATH);
        }
        saveProjectToFile(project, saveExeMethod, dirtySetter, new File(modelPath));
    }

    static void saveProjectAs(
            final Object project,
            final String pathSetter,
            final String saveExeMethod,
            final String dirtySetter,
            final Path targetFile) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(targetFile, "targetFile");
        final File file = targetFile.toFile();
        saveProjectToFile(project, saveExeMethod, dirtySetter, file);
        OwViewerSessionKernel.invokeOptional(
                project, pathSetter, new Class<?>[] {String.class}, new Object[] {file.getPath()});
    }

    static void saveProjectToFile(
            final Object project, final String saveExeMethod, final String dirtySetter, final File destination) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(saveExeMethod, "saveExeMethod");
        Objects.requireNonNull(destination, "destination");
        final Object saved = OwViewerSessionKernel.invokeRequired(
                project, saveExeMethod, new Class<?>[] {File.class}, new Object[] {destination});
        if (saved instanceof Boolean ok && !ok) {
            throw new IllegalStateException(ERR_SAVE_FAILED + destination);
        }
        if (dirtySetter != null && !dirtySetter.isBlank()) {
            OwViewerSessionKernel.invokeOptional(
                    project, dirtySetter, new Class<?>[] {boolean.class}, new Object[] {Boolean.FALSE});
        }
    }

    static void setDirty(final Object project, final String dirtySetter, final boolean dirty) {
        Objects.requireNonNull(project, "project");
        OwViewerSessionKernel.invokeRequired(
                project, dirtySetter, new Class<?>[] {boolean.class}, new Object[] {Boolean.valueOf(dirty)});
    }
}

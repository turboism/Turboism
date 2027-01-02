package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectStateSnapshot;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

/**
 * Shared internal persistence collaborator for {@code OWData_Project} and Original Workflow asset
 * files reused by {@link NativeOwProjectBridge} and {@link NativeExpressionPoseBridge}.
 *
 * <p>Persists projects via {@code saveModel3Json_exe(File)} to bypass Swing modal file chooser
 * dialogs in {@code saveAsModel3Json()}.</p>
 *
 * <p>Reviewed Cubism {@code 5.2.00} through {@code 5.3.05} report an exporter write failure from
 * {@code OWExpressionMotionEditableEntry#saveTo(File)} and {@code OWPoseEditableEntry#saveTo(File)}
 * only as a log line, and show a blocking modal dialog when the target sits on a different drive
 * than the project {@code .model3.json}. {@link #preflightV2SaveTarget} and
 * {@link #requireV2AssetSaved} therefore validate the destination before the host call and prove
 * afterwards that the file was actually written.</p>
 */
final class OwProjectPersistenceSupport {

    private static final String ERR_NO_PROJECT_PATH =
            "Active OWViewer project has no backing .model3.json path; use saveProjectAs.";
    private static final String ERR_SAVE_FAILED = "Cubism rejected OW project save to ";
    private static final String ERR_RELATIVE_TARGET = " requires an absolute target path, but received ";
    private static final String ERR_MISSING_TARGET_DIRECTORY = " target directory does not exist: ";
    private static final String ERR_UNWRITABLE_TARGET = " target is not writable: ";
    private static final String ERR_UNRESOLVED_PROJECT_DIRECTORY =
            " cannot resolve the directory of the active .model3.json path ";
    private static final String ERR_DIFFERENT_ROOT =
            " cannot save to a location on a different root than the active .model3.json; Cubism shows a"
                    + " modal error dialog and writes nothing for ";
    private static final String ERR_NOT_WRITTEN = " reported success but wrote no file at ";
    private static final String ERR_UNCHANGED =
            " reported success but left the existing file unchanged and older than the pre-save tolerance at ";

    /**
     * Modification-time tolerance applied when a re-save keeps the same size. FAT and exFAT store
     * modification times in two-second ticks and some network shares are coarser, so a successful
     * rewrite can report the same timestamp the file already had.
     */
    private static final Duration SAVE_MTIME_TOLERANCE = Duration.ofSeconds(2);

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

    /**
     * Validates a v2 expression or pose save-as destination before the host call, so an unsupported
     * target fails fast instead of showing a blocking modal dialog on the Swing event dispatch
     * thread and silently writing nothing.
     *
     * @param project live {@code OWData_Project} instance
     * @param modelPathGetter externalized {@code .model3.json} path getter name
     * @param target requested destination path
     * @param operation diagnostic operation description
     * @return the normalized absolute destination to hand to the host
     */
    static Path preflightV2SaveTarget(
            final Object project, final String modelPathGetter, final Path target, final String operation) {
        return preflightV2SaveTarget(project, modelPathGetter, target, operation, Path::getRoot);
    }

    /**
     * Validates a v2 save-as destination with an explicit root resolver.
     *
     * @param project live {@code OWData_Project} instance
     * @param modelPathGetter externalized {@code .model3.json} path getter name
     * @param target requested destination path
     * @param operation diagnostic operation description
     * @param rootOf resolver returning the mount or drive root of an absolute path
     * @return the normalized absolute destination to hand to the host
     */
    static Path preflightV2SaveTarget(
            final Object project,
            final String modelPathGetter,
            final Path target,
            final String operation,
            final Function<Path, Path> rootOf) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(rootOf, "rootOf");
        if (!target.isAbsolute()) {
            throw new IllegalArgumentException(operation + ERR_RELATIVE_TARGET + target
                    + "; the host resolves relative paths against the Cubism process directory and rejects them");
        }
        final Path absolute = target.normalize();
        final Path directory = absolute.getParent();
        if (directory == null || !Files.isDirectory(directory)) {
            throw new IllegalArgumentException(operation + ERR_MISSING_TARGET_DIRECTORY + directory);
        }
        if (!Files.isWritable(directory) || (Files.exists(absolute) && !Files.isWritable(absolute))) {
            throw new IllegalArgumentException(operation + ERR_UNWRITABLE_TARGET + absolute);
        }
        final String modelPath =
                OwViewerSessionKernel.asString(OwViewerSessionKernel.invokeZeroArgOrNull(project, modelPathGetter));
        if (modelPath.isBlank()) {
            throw new IllegalStateException(operation + " requires a loaded .model3.json project.");
        }
        final Path projectDirectory =
                Path.of(modelPath).toAbsolutePath().normalize().getParent();
        if (projectDirectory == null) {
            throw new IllegalStateException(operation + ERR_UNRESOLVED_PROJECT_DIRECTORY + modelPath);
        }
        final Path targetRoot = rootOf.apply(absolute);
        if (targetRoot == null || !targetRoot.equals(rootOf.apply(projectDirectory))) {
            throw new IllegalArgumentException(operation + ERR_DIFFERENT_ROOT + absolute + " and " + modelPath);
        }
        return absolute;
    }

    /**
     * Captures the on-disk state of a save destination, and the wall-clock instant that anchors the
     * post-save tolerance, immediately before the host save.
     *
     * @param target absolute destination path, or {@code null} when the asset has no backing file
     * @return immutable pre-save fingerprint, or {@code null} when the asset has no backing file
     */
    static AssetSaveStamp captureSaveTarget(final Path target) {
        if (target == null) {
            return null;
        }
        final Instant callStartedAt = Instant.now();
        try {
            if (!Files.isRegularFile(target)) {
                return new AssetSaveStamp(false, -1L, null, callStartedAt);
            }
            return new AssetSaveStamp(true, Files.size(target), Files.getLastModifiedTime(target), callStartedAt);
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to inspect OW asset save target " + target, failure);
        }
    }

    /**
     * Verifies that a v2 host save actually wrote its destination, because the reviewed host
     * implementations only log an exporter write failure and return normally.
     *
     * <p>The save is accepted when the file exists and either its size changed, its modification
     * time changed, or its modification time is not older than the pre-save instant minus
     * {@link #SAVE_MTIME_TOLERANCE}. The tolerance keeps an identical-content rewrite on a
     * coarse-granularity filesystem from being reported as a failure.</p>
     *
     * @param target absolute destination path, or {@code null} when there is nothing to verify
     * @param before pre-save fingerprint of {@code target}
     * @param operation diagnostic operation description
     */
    static void requireV2AssetSaved(final Path target, final AssetSaveStamp before, final String operation) {
        Objects.requireNonNull(operation, "operation");
        if (target == null || before == null) {
            return;
        }
        final long size;
        final FileTime lastModified;
        try {
            if (!Files.isRegularFile(target)) {
                throw new IllegalStateException(operation + ERR_NOT_WRITTEN + target);
            }
            size = Files.size(target);
            lastModified = Files.getLastModifiedTime(target);
        } catch (IOException failure) {
            throw new IllegalStateException(operation + " could not verify the saved file " + target, failure);
        }
        if (!before.exists() || before.size() != size || !lastModified.equals(before.lastModified())) {
            return;
        }
        final FileTime settledFloor = FileTime.from(before.callStartedAt().minus(SAVE_MTIME_TOLERANCE));
        if (lastModified.compareTo(settledFloor) >= 0) {
            return;
        }
        throw new IllegalStateException(operation + ERR_UNCHANGED + target);
    }

    /**
     * Pre-save fingerprint of an asset destination used to prove the host actually wrote the file.
     *
     * @param exists whether a regular file was present before the save
     * @param size file size in bytes before the save, or {@code -1} when absent
     * @param lastModified last modification time before the save, or {@code null} when absent
     * @param callStartedAt wall-clock instant captured immediately before the host save
     */
    record AssetSaveStamp(boolean exists, long size, FileTime lastModified, Instant callStartedAt) {

        /**
         * Validates the pre-save wall-clock anchor used by the modification-time tolerance.
         *
         * @param exists whether a regular file was present before the save
         * @param size file size in bytes before the save
         * @param lastModified last modification time before the save
         * @param callStartedAt wall-clock instant captured immediately before the host save
         */
        AssetSaveStamp {
            Objects.requireNonNull(callStartedAt, "callStartedAt");
        }
    }
}

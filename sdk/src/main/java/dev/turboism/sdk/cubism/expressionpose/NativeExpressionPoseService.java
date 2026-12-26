package dev.turboism.sdk.cubism.expressionpose;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Exposes native Cubism Original Workflow (OW) expression and pose editing, persistence, and
 * event-driven live preview controls across reviewed Cubism Editor versions ({@code 5.0.00}
 * through {@code 5.3.05}).
 *
 * <p>Operations that inspect or mutate live OW project assets fail closed with
 * {@link IllegalStateException} when {@code OWViewer} is closed or no OW project is loaded,
 * instead of silently falling back to heuristic static exports.</p>
 */
@CubismEditor
public interface NativeExpressionPoseService {

    /**
     * Reads the current state of the live Cubism Original Workflow viewer window and loaded
     * project without throwing when the window is closed.
     *
     * @return the current viewer window state snapshot
     */
    ViewerWindowState windowState();

    /**
     * Opens or brings to front the Cubism Original Workflow viewer window ({@code OWViewer})
     * using event-driven AWT lifecycle synchronization.
     *
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState openWindow() {
        throw new UnsupportedOperationException("openWindow is not supported by this provider.");
    }

    /**
     * Closes the Cubism Original Workflow viewer window ({@code OWViewer}) if open, waiting
     * event-driven for window closure.
     *
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState closeWindow() {
        throw new UnsupportedOperationException("closeWindow is not supported by this provider.");
    }

    /**
     * Opens a Cubism {@code .model3.json} project in the Original Workflow viewer, launching
     * {@code OWViewer} if it is not yet open.
     *
     * @param model3JsonFile path to the {@code .model3.json} file to open
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState openProject(final Path model3JsonFile) {
        throw new UnsupportedOperationException("openProject is not supported by this provider.");
    }

    /**
     * Opens a Cubism {@code .model3.json} project in the Original Workflow viewer using a
     * capability-scoped {@link UserFileHandle}.
     *
     * @param model3JsonFile read-mode user file handle for the {@code .model3.json} file
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState openProject(final UserFileHandle model3JsonFile) {
        throw new UnsupportedOperationException("UserFileHandle-based openProject is not supported by this provider.");
    }

    /**
     * Saves the active Original Workflow project ({@code .model3.json}) to its current backing path.
     *
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState saveProject() {
        throw new UnsupportedOperationException("saveProject is not supported by this provider.");
    }

    /**
     * Saves the active Original Workflow project ({@code .model3.json}) to an explicit destination file.
     *
     * @param targetFile destination {@code .model3.json} file path
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState saveProjectAs(final Path targetFile) {
        throw new UnsupportedOperationException("saveProjectAs is not supported by this provider.");
    }

    /**
     * Saves the active Original Workflow project ({@code .model3.json}) to an explicit destination file
     * using a capability-scoped {@link UserFileHandle}.
     *
     * @param targetFile write-mode user file handle for the destination {@code .model3.json} file
     * @return the updated viewer window state snapshot
     */
    default ViewerWindowState saveProjectAs(final UserFileHandle targetFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle-based saveProjectAs is not supported by this provider.");
    }

    /**
     * Creates a new native expression entry in the active Original Workflow project.
     *
     * @param expressionName display name for the new expression
     * @param fileName optional target {@code .exp3.json} file name (defaults from {@code expressionName} when blank)
     * @return immutable snapshot of the newly created expression
     */
    default ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
        throw new UnsupportedOperationException("createExpression is not supported by this provider.");
    }

    /**
     * Imports an existing {@code .exp3.json} file into the active Original Workflow project.
     *
     * @param expressionName display name for the imported expression
     * @param sourceFile path to the source {@code .exp3.json} file
     * @return immutable snapshot of the imported expression
     */
    default ExpressionSnapshot importExpression(final String expressionName, final Path sourceFile) {
        throw new UnsupportedOperationException("importExpression is not supported by this provider.");
    }

    /**
     * Imports an existing {@code .exp3.json} file into the active Original Workflow project using a
     * capability-scoped {@link UserFileHandle}.
     *
     * @param expressionName display name for the imported expression
     * @param sourceFile read-mode user file handle for the source {@code .exp3.json} file
     * @return immutable snapshot of the imported expression
     */
    default ExpressionSnapshot importExpression(final String expressionName, final UserFileHandle sourceFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle-based importExpression is not supported by this provider.");
    }

    /**
     * Deletes an expression entry from the active Original Workflow project.
     *
     * @param expressionName display name of the expression to delete
     * @return updated viewer window state snapshot
     */
    default ViewerWindowState deleteExpression(final String expressionName) {
        throw new UnsupportedOperationException("deleteExpression is not supported by this provider.");
    }

    /**
     * Creates a new native pose configuration in the active Original Workflow project.
     *
     * @param fileName optional target {@code .pose3.json} file name (defaults when blank)
     * @return immutable snapshot of the newly created pose configuration
     */
    default PoseSnapshot createPose(final String fileName) {
        throw new UnsupportedOperationException("createPose is not supported by this provider.");
    }

    /**
     * Imports an existing {@code .pose3.json} file into the active Original Workflow project.
     *
     * @param sourceFile path to the source {@code .pose3.json} file
     * @return immutable snapshot of the imported pose configuration
     */
    default PoseSnapshot importPose(final Path sourceFile) {
        throw new UnsupportedOperationException("importPose is not supported by this provider.");
    }

    /**
     * Imports an existing {@code .pose3.json} file into the active Original Workflow project using a
     * capability-scoped {@link UserFileHandle}.
     *
     * @param sourceFile read-mode user file handle for the source {@code .pose3.json} file
     * @return immutable snapshot of the imported pose configuration
     */
    default PoseSnapshot importPose(final UserFileHandle sourceFile) {
        throw new UnsupportedOperationException("UserFileHandle-based importPose is not supported by this provider.");
    }

    /**
     * Deletes the native pose configuration from the active Original Workflow project.
     *
     * @return updated viewer window state snapshot
     */
    default ViewerWindowState deletePose() {
        throw new UnsupportedOperationException("deletePose is not supported by this provider.");
    }

    /**
     * Lists all expressions loaded in the active Original Workflow project.
     *
     * @return immutable list of expression snapshots
     */
    List<ExpressionSnapshot> listExpressions();

    /**
     * Reads a single expression by name from the active Original Workflow project.
     *
     * @param expressionName the expression name
     * @return immutable expression snapshot
     */
    ExpressionSnapshot expression(String expressionName);

    /**
     * Updates parameter enablement, blend modes, target values, and fade durations on a native
     * expression in the active Original Workflow project.
     *
     * @param request the expression update request
     * @return updated expression snapshot
     */
    ExpressionSnapshot updateExpression(ExpressionUpdateRequest request);

    /**
     * Persists a native expression to its current backing {@code .exp3.json} file.
     *
     * @param expressionName the expression name
     * @return refreshed expression snapshot after save
     */
    ExpressionSnapshot saveExpression(String expressionName);

    /**
     * Persists a native expression to an explicit target {@code .exp3.json} file.
     *
     * @param expressionName the expression name
     * @param targetFile destination file path
     * @return refreshed expression snapshot after save
     */
    ExpressionSnapshot saveExpressionTo(String expressionName, Path targetFile);

    /**
     * Persists a native expression to an explicit target {@code .exp3.json} file using a
     * capability-scoped {@link UserFileHandle}.
     *
     * @param expressionName the expression name
     * @param targetFile destination write-mode user file handle
     * @return refreshed expression snapshot after save
     */
    default ExpressionSnapshot saveExpressionTo(final String expressionName, final UserFileHandle targetFile) {
        throw new UnsupportedOperationException(
                "UserFileHandle-based saveExpressionTo is not supported by this provider.");
    }

    /**
     * Reads the native pose configuration loaded in the active Original Workflow project.
     *
     * @return immutable pose snapshot
     */
    PoseSnapshot pose();

    /**
     * Updates pose enablement, fade-in duration, and explicit part group/link rows on the active
     * Original Workflow pose model and synchronizes the live preview state.
     *
     * @param request the pose update request
     * @return updated pose snapshot
     */
    PoseSnapshot updatePose(PoseUpdateRequest request);

    /**
     * Persists the native pose configuration to its current backing {@code .pose3.json} file.
     *
     * @return refreshed pose snapshot after save
     */
    PoseSnapshot savePose();

    /**
     * Persists the native pose configuration to an explicit target {@code .pose3.json} file.
     *
     * @param targetFile destination file path
     * @return refreshed pose snapshot after save
     */
    PoseSnapshot savePoseTo(Path targetFile);

    /**
     * Persists the native pose configuration to an explicit target {@code .pose3.json} file using
     * a capability-scoped {@link UserFileHandle}.
     *
     * @param targetFile destination write-mode user file handle
     * @return refreshed pose snapshot after save
     */
    default PoseSnapshot savePoseTo(final UserFileHandle targetFile) {
        throw new UnsupportedOperationException("UserFileHandle-based savePoseTo is not supported by this provider.");
    }

    /**
     * Switches the active expression displayed on the live {@code OWPreviewWidget} canvas.
     *
     * @param expressionName the expression name to preview
     * @return updated viewer window state snapshot
     */
    ViewerWindowState previewExpression(String expressionName);

    /**
     * Synchronizes the current native pose configuration into the live Original Workflow SDK
     * preview state.
     *
     * @return updated viewer window state snapshot
     */
    ViewerWindowState syncPosePreview();

    /**
     * Returns a fail-closed sentinel when no native expression/pose provider is installed.
     *
     * @return unavailable service instance
     */
    static NativeExpressionPoseService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Blending mode applied by an expression parameter entry. */
    enum BlendMode {
        /** Additive delta blend ({@code "Add"}). */
        ADD("Add"),
        /** Multiplicative scale blend ({@code "Multiply"}). */
        MULTIPLY("Multiply"),
        /** Direct overwrite blend ({@code "Overwrite"}). */
        OVERWRITE("Overwrite");

        private final String exp3Name;

        BlendMode(final String exp3Name) {
            this.exp3Name = exp3Name;
        }

        /**
         * Returns the canonical Cubism {@code .exp3.json} blend mode string.
         *
         * @return {@code "Add"}, {@code "Multiply"}, or {@code "Overwrite"}
         */
        public String exp3Name() {
            return exp3Name;
        }

        /**
         * Parses a Cubism {@code .exp3.json} or native host blend mode name.
         *
         * @param value raw blend mode name
         * @return matching blend mode
         */
        public static BlendMode fromExp3Name(final String value) {
            Objects.requireNonNull(value, "value");
            final String normalized = value.trim().toUpperCase(Locale.ROOT);
            return switch (normalized) {
                case "ADD", "TYPE_ADD" -> ADD;
                case "MULTIPLY", "MULT", "TYPE_MULT" -> MULTIPLY;
                case "OVERWRITE", "TYPE_OVERWRITE" -> OVERWRITE;
                default -> throw new IllegalArgumentException("Unsupported expression blend mode: " + value);
            };
        }
    }

    /**
     * Immutable snapshot of one parameter entry inside a native expression.
     *
     * @param parameterId Cubism parameter identifier
     * @param enabled whether this parameter is active/included in the expression
     * @param blendMode blending mode applied when active
     * @param value target parameter value
     */
    record ExpressionParameterSnapshot(String parameterId, boolean enabled, BlendMode blendMode, float value) {

        /**
         * Validates non-blank parameter identifier, non-null blend mode, and finite target value.
         *
         * @param parameterId Cubism parameter identifier
         * @param enabled whether this parameter is active/included in the expression
         * @param blendMode blending mode applied when active
         * @param value target parameter value
         */
        public ExpressionParameterSnapshot {
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(blendMode, "blendMode");
            if (parameterId.isBlank() || !Float.isFinite(value)) {
                throw new IllegalArgumentException("Invalid expression parameter snapshot.");
            }
        }
    }

    /**
     * Immutable snapshot of a native Original Workflow expression entry.
     *
     * @param name expression display name
     * @param filePath backing {@code .exp3.json} path, or empty string when unsaved
     * @param fadeInMs optional fade-in duration in milliseconds
     * @param fadeOutMs optional fade-out duration in milliseconds
     * @param dirty whether the expression has unsaved native edits
     * @param parameters immutable list of parameter entries
     */
    record ExpressionSnapshot(
            String name,
            String filePath,
            Integer fadeInMs,
            Integer fadeOutMs,
            boolean dirty,
            List<ExpressionParameterSnapshot> parameters) {

        /**
         * Normalizes optional path and copies parameter entries defensively.
         *
         * @param name expression display name
         * @param filePath backing {@code .exp3.json} path, or empty string when unsaved
         * @param fadeInMs optional fade-in duration in milliseconds
         * @param fadeOutMs optional fade-out duration in milliseconds
         * @param dirty whether the expression has unsaved native edits
         * @param parameters immutable list of parameter entries
         */
        public ExpressionSnapshot {
            Objects.requireNonNull(name, "name");
            if (name.isBlank()) {
                throw new IllegalArgumentException("Expression name must not be blank.");
            }
            if (fadeInMs != null && fadeInMs < 0) {
                throw new IllegalArgumentException("fadeInMs must be non-negative.");
            }
            if (fadeOutMs != null && fadeOutMs < 0) {
                throw new IllegalArgumentException("fadeOutMs must be non-negative.");
            }
            filePath = filePath == null ? "" : filePath;
            parameters = parameters == null ? List.of() : List.copyOf(parameters);
        }
    }

    /**
     * Partial update for one parameter inside a native expression.
     *
     * @param parameterId Cubism parameter identifier
     * @param enabled optional enablement toggle ({@code null} leaves unchanged)
     * @param blendMode optional blend mode update ({@code null} leaves unchanged)
     * @param value optional target value update ({@code null} leaves unchanged)
     */
    record ExpressionParameterUpdate(String parameterId, Boolean enabled, BlendMode blendMode, Float value) {

        /**
         * Validates non-blank parameter identifier and finite value when provided.
         *
         * @param parameterId Cubism parameter identifier
         * @param enabled optional enablement toggle ({@code null} leaves unchanged)
         * @param blendMode optional blend mode update ({@code null} leaves unchanged)
         * @param value optional target value update ({@code null} leaves unchanged)
         */
        public ExpressionParameterUpdate {
            Objects.requireNonNull(parameterId, "parameterId");
            if (parameterId.isBlank()) {
                throw new IllegalArgumentException("parameterId must not be blank.");
            }
            if (value != null && !Float.isFinite(value)) {
                throw new IllegalArgumentException("Expression parameter value must be finite.");
            }
        }
    }

    /**
     * Request to mutate fade durations and parameter entries on a native expression.
     *
     * @param expressionName target expression name
     * @param fadeInMs optional fade-in duration in milliseconds ({@code null} leaves unchanged)
     * @param clearFadeInMs when {@code true}, clears the explicit fade-in override to {@code null}
     * @param fadeOutMs optional fade-out duration in milliseconds ({@code null} leaves unchanged)
     * @param clearFadeOutMs when {@code true}, clears the explicit fade-out override to {@code null}
     * @param parameters list of per-parameter updates
     */
    record ExpressionUpdateRequest(
            String expressionName,
            Integer fadeInMs,
            boolean clearFadeInMs,
            Integer fadeOutMs,
            boolean clearFadeOutMs,
            List<ExpressionParameterUpdate> parameters) {

        /**
         * Validates target expression name, non-negative fade durations, and defensive list copy.
         *
         * @param expressionName target expression name
         * @param fadeInMs optional fade-in duration in milliseconds ({@code null} leaves unchanged)
         * @param clearFadeInMs when {@code true}, clears the explicit fade-in override to {@code null}
         * @param fadeOutMs optional fade-out duration in milliseconds ({@code null} leaves unchanged)
         * @param clearFadeOutMs when {@code true}, clears the explicit fade-out override to {@code null}
         * @param parameters list of per-parameter updates
         */
        public ExpressionUpdateRequest {
            Objects.requireNonNull(expressionName, "expressionName");
            if (expressionName.isBlank()) {
                throw new IllegalArgumentException("expressionName must not be blank.");
            }
            if (fadeInMs != null && fadeInMs < 0) {
                throw new IllegalArgumentException("fadeInMs must be non-negative.");
            }
            if (fadeOutMs != null && fadeOutMs < 0) {
                throw new IllegalArgumentException("fadeOutMs must be non-negative.");
            }
            parameters = parameters == null ? List.of() : List.copyOf(parameters);
        }
    }

    /**
     * Immutable snapshot of one part row in Cubism's native pose table.
     *
     * @param partId Cubism part identifier
     * @param groupIndex mutually exclusive pose group index, or {@code null} when unassigned
     * @param linkPartId optional linked/parent part identifier, or empty string when unlinked
     */
    record PosePartRowSnapshot(String partId, Integer groupIndex, String linkPartId) {

        /**
         * Validates non-blank part identifier, non-negative group index, and normalized link id.
         *
         * @param partId Cubism part identifier
         * @param groupIndex mutually exclusive pose group index, or {@code null} when unassigned
         * @param linkPartId optional linked/parent part identifier, or empty string when unlinked
         */
        public PosePartRowSnapshot {
            Objects.requireNonNull(partId, "partId");
            if (partId.isBlank()) {
                throw new IllegalArgumentException("partId must not be blank.");
            }
            if (groupIndex != null && groupIndex < 0) {
                throw new IllegalArgumentException("groupIndex must be non-negative.");
            }
            linkPartId = linkPartId == null ? "" : linkPartId.trim();
        }
    }

    /**
     * Immutable snapshot of one mutually exclusive pose group derived from native pose rows.
     *
     * @param groupIndex pose group index
     * @param parts immutable list of parts belonging to this group
     */
    record PoseGroupSnapshot(int groupIndex, List<PosePartRowSnapshot> parts) {

        /**
         * Validates non-negative group index and copies parts defensively.
         *
         * @param groupIndex pose group index
         * @param parts immutable list of parts belonging to this group
         */
        public PoseGroupSnapshot {
            if (groupIndex < 0) {
                throw new IllegalArgumentException("groupIndex must be non-negative.");
            }
            parts = parts == null ? List.of() : List.copyOf(parts);
        }
    }

    /**
     * Immutable snapshot of the native Original Workflow pose configuration.
     *
     * @param available whether native pose data is present in the active OW project
     * @param enabled whether pose evaluation is currently enabled
     * @param filePath backing {@code .pose3.json} path, or empty string when unsaved
     * @param fadeInMs optional fade-in duration in milliseconds
     * @param dirty whether the pose configuration has unsaved native edits
     * @param rows immutable list of all part rows
     * @param groups immutable list of mutually exclusive pose groups
     */
    record PoseSnapshot(
            boolean available,
            boolean enabled,
            String filePath,
            Integer fadeInMs,
            boolean dirty,
            List<PosePartRowSnapshot> rows,
            List<PoseGroupSnapshot> groups) {

        /**
         * Normalizes optional metadata and copies row and group collections defensively.
         *
         * @param available whether native pose data is present in the active OW project
         * @param enabled whether pose evaluation is currently enabled
         * @param filePath backing {@code .pose3.json} path, or empty string when unsaved
         * @param fadeInMs optional fade-in duration in milliseconds
         * @param dirty whether the pose configuration has unsaved native edits
         * @param rows immutable list of all part rows
         * @param groups immutable list of mutually exclusive pose groups
         */
        public PoseSnapshot {
            if (fadeInMs != null && fadeInMs < 0) {
                throw new IllegalArgumentException("fadeInMs must be non-negative.");
            }
            filePath = filePath == null ? "" : filePath;
            rows = rows == null ? List.of() : List.copyOf(rows);
            groups = groups == null ? List.of() : List.copyOf(groups);
        }
    }

    /**
     * Update for a single part row in the native pose table.
     *
     * @param partId Cubism part identifier
     * @param groupIndex target mutually exclusive group index, or {@code null} to remove from group
     * @param linkPartId target linked part identifier, or {@code null}/blank to unlink
     */
    record PoseRowUpdate(String partId, Integer groupIndex, String linkPartId) {

        /**
         * Validates non-blank part identifier and non-negative group index when present.
         *
         * @param partId Cubism part identifier
         * @param groupIndex target mutually exclusive group index, or {@code null} to remove from group
         * @param linkPartId target linked part identifier, or {@code null}/blank to unlink
         */
        public PoseRowUpdate {
            Objects.requireNonNull(partId, "partId");
            if (partId.isBlank()) {
                throw new IllegalArgumentException("partId must not be blank.");
            }
            if (groupIndex != null && groupIndex < 0) {
                throw new IllegalArgumentException("groupIndex must be non-negative.");
            }
            linkPartId = linkPartId == null ? "" : linkPartId.trim();
        }
    }

    /**
     * Request to mutate native pose settings and part group/link rows.
     *
     * @param enabled optional pose enablement flag ({@code null} leaves unchanged)
     * @param fadeInMs optional fade-in duration in milliseconds ({@code null} leaves unchanged)
     * @param rows list of part row updates to apply
     */
    record PoseUpdateRequest(Boolean enabled, Integer fadeInMs, List<PoseRowUpdate> rows) {

        /**
         * Validates non-negative fade-in duration and copies row updates defensively.
         *
         * @param enabled optional pose enablement flag ({@code null} leaves unchanged)
         * @param fadeInMs optional fade-in duration in milliseconds ({@code null} leaves unchanged)
         * @param rows list of part row updates to apply
         */
        public PoseUpdateRequest {
            if (fadeInMs != null && fadeInMs < 0) {
                throw new IllegalArgumentException("fadeInMs must be non-negative.");
            }
            rows = rows == null ? List.of() : List.copyOf(rows);
        }
    }

    /**
     * Immutable snapshot of the live Original Workflow viewer window and preview state.
     *
     * @param available whether the native expression/pose service is installed
     * @param open whether an {@code OWViewer} window is currently open
     * @param active whether the {@code OWViewer} window is currently the active desktop window
     * @param projectLoaded whether an {@code OWData_Project} is loaded in the viewer
     * @param projectPath loaded {@code .model3.json} path, or empty string when absent
     * @param activeExpressionName name of the expression last selected for preview, or empty string
     * @param expressionCount number of loaded expressions
     * @param poseLoaded whether native pose data is loaded in the active project
     * @param model3JsonName loaded {@code .model3.json} display name from {@code getModel3JsonName()}, or empty string
     * @param dirty whether the loaded {@code OWData_Project} has unsaved changes from {@code isDirty()}
     */
    record ViewerWindowState(
            boolean available,
            boolean open,
            boolean active,
            boolean projectLoaded,
            String projectPath,
            String activeExpressionName,
            int expressionCount,
            boolean poseLoaded,
            String model3JsonName,
            boolean dirty) {

        /**
         * Normalizes optional strings and validates non-negative expression count.
         *
         * @param available whether the native expression/pose service is installed
         * @param open whether an {@code OWViewer} window is currently open
         * @param active whether the {@code OWViewer} window is currently the active desktop window
         * @param projectLoaded whether an {@code OWData_Project} is loaded in the viewer
         * @param projectPath loaded {@code .model3.json} path, or empty string when absent
         * @param activeExpressionName name of the expression last selected for preview, or empty string
         * @param expressionCount number of loaded expressions
         * @param poseLoaded whether native pose data is loaded in the active project
         * @param model3JsonName loaded {@code .model3.json} display name, or empty string
         * @param dirty whether the loaded project has unsaved changes
         */
        public ViewerWindowState {
            if (expressionCount < 0) {
                throw new IllegalArgumentException("expressionCount must be non-negative.");
            }
            projectPath = projectPath == null ? "" : projectPath;
            activeExpressionName = activeExpressionName == null ? "" : activeExpressionName;
            model3JsonName = model3JsonName == null ? "" : model3JsonName;
        }

        /**
         * Backward-compatible constructor defaulting {@code model3JsonName} to empty string and
         * {@code dirty} to {@code false}.
         *
         * @param available whether the native expression/pose service is installed
         * @param open whether an {@code OWViewer} window is currently open
         * @param active whether the {@code OWViewer} window is currently the active desktop window
         * @param projectLoaded whether an {@code OWData_Project} is loaded in the viewer
         * @param projectPath loaded {@code .model3.json} path, or empty string when absent
         * @param activeExpressionName name of the expression last selected for preview, or empty string
         * @param expressionCount number of loaded expressions
         * @param poseLoaded whether native pose data is loaded in the active project
         */
        public ViewerWindowState(
                final boolean available,
                final boolean open,
                final boolean active,
                final boolean projectLoaded,
                final String projectPath,
                final String activeExpressionName,
                final int expressionCount,
                final boolean poseLoaded) {
            this(
                    available,
                    open,
                    active,
                    projectLoaded,
                    projectPath,
                    activeExpressionName,
                    expressionCount,
                    poseLoaded,
                    "",
                    false);
        }

        /**
         * Returns a closed-window state snapshot.
         *
         * @param available whether the service provider itself is installed
         * @return closed window state
         */
        public static ViewerWindowState closed(final boolean available) {
            return new ViewerWindowState(available, false, false, false, "", "", 0, false, "", false);
        }
    }

    /** Fail-closed sentinel used when no runtime provider is installed. */
    enum Unavailable implements NativeExpressionPoseService {
        /** Singleton unavailable instance. */
        INSTANCE;

        private static final String MESSAGE = "Native Expression & Pose service is unavailable.";

        @Override
        public ViewerWindowState windowState() {
            return ViewerWindowState.closed(false);
        }

        @Override
        public ViewerWindowState openWindow() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState closeWindow() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState openProject(final Path model3JsonFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState openProject(final UserFileHandle model3JsonFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState saveProject() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState saveProjectAs(final Path targetFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState saveProjectAs(final UserFileHandle targetFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot createExpression(final String expressionName, final String fileName) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot importExpression(final String expressionName, final Path sourceFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot importExpression(final String expressionName, final UserFileHandle sourceFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState deleteExpression(final String expressionName) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot createPose(final String fileName) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot importPose(final Path sourceFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot importPose(final UserFileHandle sourceFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState deletePose() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public List<ExpressionSnapshot> listExpressions() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot expression(final String expressionName) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot updateExpression(final ExpressionUpdateRequest request) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot saveExpression(final String expressionName) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot saveExpressionTo(final String expressionName, final Path targetFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ExpressionSnapshot saveExpressionTo(final String expressionName, final UserFileHandle targetFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot pose() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot updatePose(final PoseUpdateRequest request) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot savePose() {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot savePoseTo(final Path targetFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public PoseSnapshot savePoseTo(final UserFileHandle targetFile) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState previewExpression(final String expressionName) {
            throw new UnsupportedOperationException(MESSAGE);
        }

        @Override
        public ViewerWindowState syncPosePreview() {
            throw new UnsupportedOperationException(MESSAGE);
        }
    }
}

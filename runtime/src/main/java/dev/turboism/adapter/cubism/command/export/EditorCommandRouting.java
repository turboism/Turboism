package dev.turboism.adapter.cubism.command.export;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorMotionImportOptions;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.modeling.EditorCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure static routing tables mapping editor commands to required permissions, semantic
 * {@link CubismOperation} kinds, veto-guard flags, and typed export/import lifecycle kinds.
 */
public final class EditorCommandRouting {

    private static final String READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_READ;
    private static final String WRITE_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;

    private EditorCommandRouting() {}

    /**
     * Maps a no-argument {@link EditorCommand} to its semantic {@link CubismOperation}.
     *
     * @param command the editor command
     * @return semantic operation
     */
    public static CubismOperation semanticOperationOf(final EditorCommand command) {
        return switch (command) {
            case RELOAD_MODEL -> CubismOperation.RELOAD_DOCUMENT;
            case SAVE -> CubismOperation.SAVE_DOCUMENT;
            case NEW_MODEL -> CubismOperation.OPEN_DOCUMENT;
            case UNDO -> CubismOperation.UNDO;
            case REDO -> CubismOperation.REDO;
            default -> CubismOperation.EXECUTE_EDITOR_COMMAND;
        };
    }

    /**
     * Maps a file-backed command request to its semantic {@link CubismOperation}, or {@code null}
     * when no semantic operation applies.
     *
     * @param request the file command request
     * @param resolvedFile optional resolved file path
     * @return semantic operation, or {@code null}
     */
    public static CubismOperation semanticOperationOf(final EditorFileCommandRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case SAVE_AS -> CubismOperation.SAVE_DOCUMENT_AS;
            case OPEN -> isPsdTarget(request, resolvedFile) ? CubismOperation.IMPORT_PROJECT : null;
            case IMPORT_SCENE_FROM_ANIMATION,
                    IMPORT_MOTION,
                    MODELING_TEMPLATE,
                    REIMPORT_PSD,
                    IMPORT_MODEL_PART_PACKAGE -> CubismOperation.IMPORT_PROJECT;
            case EXPORT_EMBEDDED_MODEL,
                    EXPORT_AS_TEMPLATE,
                    EXPORT_MOTION,
                    EXPORT_PHYSICS_SETTINGS,
                    EXPORT_VIDEO,
                    EXPORT_ANIMATED_GIF,
                    EXPORT_PNG_SEQUENCE,
                    EXPORT_COLLECTED_ANIMATION,
                    EXPORT_MODEL_PART_PACKAGE,
                    CSV_EXPORT_MODEL_IDS -> CubismOperation.EXPORT_PROJECT;
            case CSV_IMPORT_MODEL_IDS -> CubismOperation.IMPORT_MODEL_IDS;
            case CSV_IMPORT_MODEL_IDS_PARAMETER -> CubismOperation.IMPORT_PARAMETER_VALUES;
            case CSV_EXPORT_MODEL_IDS_PARAMETER -> CubismOperation.EXPORT_PARAMETER_VALUES;
            case REPLACE_MODEL, REPLACE_MODEL_RESOURCE -> CubismOperation.MANAGE_ANIMATION_RESOURCES;
        };
    }

    /**
     * Maps a parameterized command to its semantic {@link CubismOperation}.
     *
     * @param command the parameterized command
     * @return semantic operation
     */
    public static CubismOperation semanticOperationOf(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXPORT_MODEL_AS_PNG,
                    EXPORT_MODEL_AS_PSD,
                    EXPORT_SCENE_AS_PNG,
                    EXPORT_SCENE_AS_ANIMATED_GIF,
                    EXPORT_SCENE_AS_VIDEO -> CubismOperation.EXPORT_PROJECT;
            case CREATE_YURE -> CubismOperation.UPDATE_AUTO_YURE_BINDING;
            case BLEND_SHAPE, SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG -> CubismOperation.UPDATE_BLEND_SHAPE_BINDING;
            case TEXTURE_ATLAS -> CubismOperation.UPDATE_MODEL_TEXTURES;
            case OPEN_PARAMETER_SETTING -> CubismOperation.UPDATE_PARAMETER_DEFINITION;
            case OPEN_PARAMETER_GROUP_SETTING -> CubismOperation.MANAGE_PARAMETER_GROUPS;
            case ADD_PARAMETER_FOR_ROTATION_DEFORMER -> CubismOperation.MANAGE_PARAMETERS;
            case AUTO_CREATE_DEFORMERS -> CubismOperation.MANAGE_DEFORMERS;
            case GENERATE_MESH_IN_MODELING_MODE, GENERATE_MESH_IN_MESH_EDITOR_MODE ->
                CubismOperation.AUTO_GENERATE_DRAWABLE_MESH;
            case CHANGE_MESH_DRAW_ORDER -> CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDER;
            case CHANGE_ALL_MESH_DRAW_ORDER -> CubismOperation.SET_DRAWABLE_KEYFORM_DRAW_ORDERS_BATCH;
            case EDIT_EXTENSION_INTERPOLATION -> CubismOperation.SET_PARAMETER_INTERPOLATION;
            case INVERSION_OF_MOVEMENT, EDIT_REVERSE_ALL_KEYS -> CubismOperation.INVERT_PARAMETER_BINDINGS;
            case OPEN_PASTE_BLEND_SETTING_DIALOG -> CubismOperation.UPDATE_SHAPE_PASTE_BLEND_SETTINGS;
            case CREATE_SCENE_FROM_SOUNDS, NEW_ANIMATION -> CubismOperation.MANAGE_ANIMATION_SCENES;
            case FADE_SETTING, REFLECT_FADE -> CubismOperation.UPDATE_ANIMATION_SCENE;
            case LIPSYNC -> CubismOperation.UPDATE_ANIMATION_TRACK;
            case MODEL_SETTING, RESIZE_MODEL_DOCUMENT -> CubismOperation.UPDATE_MODEL_SETTINGS;
            default -> CubismOperation.EXECUTE_EDITOR_COMMAND;
        };
    }

    /**
     * Reports whether a no-argument command uses deferred semantic lifecycle publication.
     *
     * <p>Every no-argument command requiring {@link PermissionIds#TURBOISM_CUBISM_MODEL_WRITE} is
     * veto-guarded either by an existing coordinator/native bridge ({@code COPY}, {@code CUT},
     * {@code PASTE}, {@code UNDO}, {@code REDO}, {@code SAVE}, {@code NEW_MODEL}) or by
     * pre-dispatch routing via {@link #noArgVetoRoute(EditorCommand)}.</p>
     *
     * @param command the editor command
     * @return {@code true} when veto-guarded
     */
    public static boolean isVetoGuardedCommand(final EditorCommand command) {
        Objects.requireNonNull(command, "command");
        return permissions(command).contains(WRITE_PERMISSION);
    }

    /**
     * Declarative pre-dispatch {@code BeforeVeto} routing target for a no-argument write
     * {@link EditorCommand}.
     */
    public sealed interface NoArgVetoRoute
            permits NoArgVetoRoute.Clipboard,
                    NoArgVetoRoute.NativeHistory,
                    NoArgVetoRoute.NativeProjectFile,
                    NoArgVetoRoute.ModelObject,
                    NoArgVetoRoute.ShapeCopyPaste,
                    NoArgVetoRoute.TempSnapshot,
                    NoArgVetoRoute.Workspace,
                    NoArgVetoRoute.TextureAtlas,
                    NoArgVetoRoute.ModelingCommand,
                    NoArgVetoRoute.ProjectFile,
                    NoArgVetoRoute.GenericEditorCommand {

        /** Coordinated exclusively by {@code EditorClipboardLifecycleCoordinator.observeCommand}. */
        record Clipboard() implements NoArgVetoRoute {}

        /** Coordinated by native undo/redo bridge with staged deferred semantic activation. */
        record NativeHistory() implements NoArgVetoRoute {}

        /** Coordinated by native project-file bridge with staged deferred semantic activation. */
        record NativeProjectFile() implements NoArgVetoRoute {}

        /**
         * Routed to {@code ModelObjectLifecycleEvents}.
         *
         * @param operation model-object operation
         * @param kind model-object kind
         * @param deletePolicy optional delete policy
         */
        record ModelObject(
                ModelObjectLifecycleEvent.Operation operation,
                ModelObjectKind kind,
                Optional<ModelObjectDeletePolicy> deletePolicy)
                implements NoArgVetoRoute {}

        /**
         * Routed to {@code ShapeCopyPasteLifecycleEvents}.
         *
         * @param operation shape copy/paste operation
         */
        record ShapeCopyPaste(ShapeCopyPasteLifecycleEvent.Operation operation) implements NoArgVetoRoute {}

        /**
         * Routed to {@code ModelingTempSnapshotLifecycleEvents}.
         *
         * @param operation temporary snapshot operation
         * @param slotIndex zero-based slot index ({@code 0..3})
         */
        record TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation operation, int slotIndex)
                implements NoArgVetoRoute {}

        /**
         * Routed to {@code WorkspaceCoordinator}.
         *
         * @param operation workspace lifecycle operation
         */
        record Workspace(WorkspaceLifecycleEvent.Operation operation) implements NoArgVetoRoute {}

        /**
         * Routed to {@code TextureAtlasLifecycleEvents}.
         *
         * @param operation texture-atlas operation
         */
        record TextureAtlas(TextureAtlasLifecycleEvent.Operation operation) implements NoArgVetoRoute {}

        /**
         * Routed to {@code ModelingCommandLifecycleEvents}.
         *
         * @param operation modeling-command operation
         */
        record ModelingCommand(ModelingCommandLifecycleEvent.Operation operation) implements NoArgVetoRoute {}

        /** Routed to {@code ProjectFileLifecycleCoordinator} (e.g. {@code RELOAD_MODEL}). */
        record ProjectFile() implements NoArgVetoRoute {}

        /**
         * Routed to {@code EditorCommandLifecycleEvents}.
         *
         * @param category command category
         */
        record GenericEditorCommand(EditorCommandLifecycleEvent.Category category) implements NoArgVetoRoute {}
    }

    private static final NoArgVetoRoute.Clipboard CLIPBOARD_ROUTE = new NoArgVetoRoute.Clipboard();
    private static final NoArgVetoRoute.NativeHistory NATIVE_HISTORY_ROUTE = new NoArgVetoRoute.NativeHistory();
    private static final NoArgVetoRoute.NativeProjectFile NATIVE_PROJECT_FILE_ROUTE =
            new NoArgVetoRoute.NativeProjectFile();
    private static final NoArgVetoRoute.ProjectFile PROJECT_FILE_ROUTE = new NoArgVetoRoute.ProjectFile();

    /**
     * Resolves the declarative {@code BeforeVeto} routing target for a no-argument
     * {@link EditorCommand}, or {@link Optional#empty()} when the command does not require
     * {@link PermissionIds#TURBOISM_CUBISM_MODEL_WRITE}.
     *
     * @param command the editor command
     * @return the declarative veto route, or empty for non-write commands
     */
    public static Optional<NoArgVetoRoute> noArgVetoRoute(final EditorCommand command) {
        Objects.requireNonNull(command, "command");
        if (!isVetoGuardedCommand(command)) {
            return Optional.empty();
        }
        return Optional.of(
                switch (command) {
                    case COPY, CUT, PASTE -> CLIPBOARD_ROUTE;
                    case UNDO, REDO -> NATIVE_HISTORY_ROUTE;
                    case SAVE, NEW_MODEL -> NATIVE_PROJECT_FILE_ROUTE;
                    case DELETE ->
                        new NoArgVetoRoute.ModelObject(
                                ModelObjectLifecycleEvent.Operation.DELETE,
                                ModelObjectKind.ART_MESH,
                                Optional.of(ModelObjectDeletePolicy.CASCADE));
                    case DELETE_DEFORMER_AND_CHILDREN ->
                        new NoArgVetoRoute.ModelObject(
                                ModelObjectLifecycleEvent.Operation.DELETE,
                                ModelObjectKind.WARP_DEFORMER,
                                Optional.of(ModelObjectDeletePolicy.CASCADE));
                    case DELETE_DEFORMER_AND_SET_PARAM ->
                        new NoArgVetoRoute.ModelObject(
                                ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN,
                                ModelObjectKind.WARP_DEFORMER,
                                Optional.of(ModelObjectDeletePolicy.REFLECT_TO_CHILDREN));
                    case CREATE_ARTMESH_FOR_HIT_TEST ->
                        new NoArgVetoRoute.ModelObject(
                                ModelObjectLifecycleEvent.Operation.CREATE, ModelObjectKind.ART_MESH, Optional.empty());
                    case CREATE_ART_PATH_COLLECT, CREATE_ART_PATH_INDIVISUALLY ->
                        new NoArgVetoRoute.ModelObject(
                                ModelObjectLifecycleEvent.Operation.CREATE, ModelObjectKind.ART_PATH, Optional.empty());
                    case CREATE_ALIAS ->
                        new NoArgVetoRoute.ModelObject(
                                ModelObjectLifecycleEvent.Operation.CREATE, ModelObjectKind.ALIAS, Optional.empty());
                    case COPY_SHAPE, PASTE_SHAPE, PASTE_AS_COPIED_SHAPE ->
                        new NoArgVetoRoute.ShapeCopyPaste(ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE);
                    case SAVE_TEMP_SNAP_SHOT_0 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 0);
                    case SAVE_TEMP_SNAP_SHOT_1 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 1);
                    case SAVE_TEMP_SNAP_SHOT_2 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 2);
                    case SAVE_TEMP_SNAP_SHOT_3 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SAVE, 3);
                    case SHOW_TEMP_SNAP_SHOT_0 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SHOW, 0);
                    case SHOW_TEMP_SNAP_SHOT_1 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SHOW, 1);
                    case SHOW_TEMP_SNAP_SHOT_2 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SHOW, 2);
                    case SHOW_TEMP_SNAP_SHOT_3 ->
                        new NoArgVetoRoute.TempSnapshot(ModelingTempSnapshotLifecycleEvent.Operation.SHOW, 3);
                    case RESET_CURRENT_WORKSPACE_LAYOUT ->
                        new NoArgVetoRoute.Workspace(WorkspaceLifecycleEvent.Operation.RESET_DEFAULT);
                    case STORE_CURRENT_WORKSPACE_LAYOUT_AS_DEFAULT ->
                        new NoArgVetoRoute.Workspace(WorkspaceLifecycleEvent.Operation.UPDATE_DEFAULT);
                    case GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS ->
                        new NoArgVetoRoute.TextureAtlas(
                                TextureAtlasLifecycleEvent.Operation.GENERATE_RAW_IMAGES_FROM_ATLAS);
                    case CHANGE_ARTMESH_INPUT ->
                        new NoArgVetoRoute.TextureAtlas(TextureAtlasLifecycleEvent.Operation.SET_TEXTURE_INPUT_MODE);
                    case PREVIEW_REDUCTION_RATIO_1,
                            PREVIEW_REDUCTION_RATIO_2,
                            PREVIEW_REDUCTION_RATIO_4,
                            PREVIEW_REDUCTION_RATIO_8 ->
                        new NoArgVetoRoute.TextureAtlas(
                                TextureAtlasLifecycleEvent.Operation.SET_PREVIEW_REDUCTION_RATIO);
                    case MODELING_REFLECTION_H, MODELING_REFLECTION_V ->
                        new NoArgVetoRoute.ModelingCommand(ModelingCommandLifecycleEvent.Operation.MODELING_REFLECTION);
                    case MODELING_MERGE_POINTS ->
                        new NoArgVetoRoute.ModelingCommand(
                                ModelingCommandLifecycleEvent.Operation.MODELING_MERGE_POINTS);
                    case RELOAD_MODEL -> PROJECT_FILE_ROUTE;
                    default -> new NoArgVetoRoute.GenericEditorCommand(genericCategoryOf(command));
                });
    }

    private static EditorCommandLifecycleEvent.Category genericCategoryOf(final EditorCommand command) {
        return switch (command) {
            case ALL_OBJECT_SHOW,
                    ALL_OBJECT_UNLOCK,
                    HIDE_OBJECT_SELECTION,
                    NOT_SELECTED_OBJECT_HIDE,
                    NOT_SELECTED_OBJECT_LOCK,
                    SELECTED_OBJECT_UNLOCK,
                    SELECTED_OBJECT_VISIBLE,
                    LOAD_VISIBLE_MAP,
                    CHANGE_VISIBLE_GUIDE_IMAGE,
                    PART_PALETTE_CMD_CHANGE_VISIBLE_GUIDE_IMAGE ->
                EditorCommandLifecycleEvent.Category.VISIBILITY_AND_LOCK;
            case SELECT_ALL,
                    SELECT_CHILD_ELEMENTS_OF_DEFORMER,
                    SELECT_CLIPPED_OBJECT,
                    SELECT_CLIPPING_OBJECT,
                    SELECT_OBJECT_BY_CURRENT_KEY_VALUE,
                    SELECT_PARENT_DEFORMER,
                    DESELECT_INVISIBLE_AND_LOCK_OBJECTS,
                    ESC -> EditorCommandLifecycleEvent.Category.SELECTION;
            case START_OR_END_MESH_EDITOR,
                    MESH_EDIT_CONNECT_AUTO,
                    MESH_EDIT_RESET,
                    MODELING_REFLECTION_AXIS_FOR_MESH_EDIT,
                    STROKE_MESH_EDIT_ADD_SEGMENT_NUM,
                    STROKE_MESH_EDIT_ADD_WIDTH,
                    STROKE_MESH_EDIT_ON_END_EDIT,
                    STROKE_MESH_EDIT_REDUCE_SEGMENT_NUM,
                    STROKE_MESH_EDIT_REDUCE_WIDTH,
                    STROKE_MESH_EDIT_TOGGLE_TYPE,
                    TOOL_MODE_MESH_EDIT_ARROW,
                    TOOL_MODE_MESH_EDIT_DEFORM_BRUSH,
                    TOOL_MODE_MESH_EDIT_ERASER,
                    TOOL_MODE_MESH_EDIT_LASSO,
                    TOOL_MODE_MESH_EDIT_POINT_ADD,
                    TOOL_MODE_MESH_EDIT_POINT_REMOVE,
                    TOOL_MODE_MESH_EDIT_STROKE_MESH,
                    TOOL_MODE_MESH_EDIT_SUBDIVIDE_MESH,
                    FIT_ART_MESH_CONTOUR,
                    ADD_NEAR_CTRL_POINT_FOR_SELECTED_ART_MESH_COUNTER,
                    SWITCH_HIGHTLIGHT_CONFLICT_POLYGON,
                    SWITCH_LOOP_EDITING_SUPPORT -> EditorCommandLifecycleEvent.Category.MESH_EDIT;
            case ADJUST_BOUNDING_BOX_ANGLE,
                    CREATE_FREE_DEFORM_HANDLER_AS_FREE_MODE,
                    CREATE_FREE_DEFORM_HANDLER_AS_PERSPECTIVE_MODE,
                    CREATE_FREE_DEFORM_HANDLER_AS_ROTATE_MODE,
                    CREATE_FREE_DEFORM_HANDLER_AS_SCALE_MODE,
                    CREATE_FREE_DEFORM_HANDLER_AS_WARP_MODE,
                    CREATE_PATH_HANDLER,
                    CREATE_WARP_HANDLER,
                    DELETE_DEFORMER_ORIGINAL_SHAPE,
                    DELETE_TEMPORARY_HANDLER,
                    EXPAND_WARPDEFORMER,
                    HALF_COLUMN_WARP_HANDLER,
                    HALF_ROW_WARP_HANDLER,
                    HIGHLIGHT_VERTICES_OUTSIDE_OF_PARENT_DEFORMER,
                    HIGH_LIGHT_DEFORMER_CHILD,
                    RESHAPE_WARP_DEFORMER,
                    RESTORE_ORIGINAL_SHAPE,
                    TOGGLE_DISPLAY_BOUNDINGBOX,
                    TWICE_COLUMN_WARP_HANDLER,
                    TWICE_ROW_WARP_HANDLER,
                    UPDATE_DEFORMER_ORIGINAL_SHAPE,
                    DEFORM_PATH_SKINNING,
                    TOOL_MODE_DEFORM_BRUSH_EXPANSION_BRUSH,
                    BRUSH_COMMON_SHAPE_NEXT,
                    BRUSH_COMMON_SHAPE_PREV -> EditorCommandLifecycleEvent.Category.DEFORMER_AND_HANDLER;
            case BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION,
                    BIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL,
                    CALIBRATE_ART_PATH_CTRL_POINT,
                    CREATE_CONTROLLER_EXTENSION_BY_ART_PATH,
                    ESTIMATE_LINE_WIDTH,
                    INSERT_INTER_ART_PATH_POINTS_TO_ALL,
                    INSERT_INTER_ART_PATH_POINTS_TO_SELECTED_POINTS,
                    PICK_ART_MESH_ALPHA_FOR_ART_PATH,
                    PICK_ART_MESH_COLOR_FOR_ART_PATH,
                    PICK_ART_MESH_LINE_INFO,
                    UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION,
                    UNBIND_ART_PATH_POINT_TO_ARTMESH_EXTENSION_TO_ALL -> EditorCommandLifecycleEvent.Category.ART_PATH;
            case GLUE_BIND, GLUE_CHANGE_ENABLE, GLUE_SKINNING, GLUE_UNBIND -> EditorCommandLifecycleEvent.Category.GLUE;
            case CHANGE_DEFAULT_KEYFORM_LOCKED,
                    COPY_PARAMETER_BOOKMARK_LABEL,
                    COPY_PARAM_SET,
                    HIDE_PARAMETER_BOOKMARK_LABEL,
                    PARAM_CONTROLLER_CONVERT_TO_LINE_PARAM_CTRL,
                    PARAM_CONTROLLER_LINE_PARAM_CTRL_REVERSE_DIRECTION,
                    PARAM_CONTROLLER_PREVIEW_BAKE,
                    PARAM_CONTROLLER_SPLIT_LINE_PARAM_CTRL,
                    PASTE_PARAM_SET,
                    SET_CURRENT_PARAMETER_AS_DEFAULT,
                    SET_DEFAULT_PARAMETERS,
                    SET_SAME_PARAMETERS_TO_ALL_SELECTED,
                    SYNC_PARAMETERS_ACROSS_TABS,
                    CHANGE_SYNC_PARAMETER_TO_SAME_MODEL,
                    TOOL_MODE_PARAM_CTRL_TARGET_EDIT,
                    PLAY_OR_STOP_RANDOM_POSE,
                    EDIT_LEVEL_1,
                    EDIT_LEVEL_2,
                    EDIT_LEVEL_3 -> EditorCommandLifecycleEvent.Category.PARAMETER_AND_KEYFORM;
            case ADD_SCENE,
                    CREATE_FORMANIMATION_KEY,
                    ENABLE_PLAYBACK_CACHE,
                    MOVE_TRACK_INDICATOR,
                    PLAY_STOP,
                    PREVIEW_MOTIONPATH_ANIMATION,
                    PREVIEW_ONIONSKIN_ANIMATOR,
                    PREVIEW_ONIONSKIN_FORM_ANIMATION,
                    PREVIEW_ONIONSKIN_MODELER,
                    REMOVE_LABELS_ON_SELECTED_TRACKS,
                    REVERSE_ENABLE_DRAW_INDICATOR_FRAME_RANGE,
                    REVERSE_TIMELINE_DISPLAY_FRAMESTEP,
                    REVERSE_TIMELINE_ENABLE_SCROLL_TO_PARAM_CTRL,
                    REVERSE_TIMELINE_FOCUS_ROW_ON_CLICK,
                    REVERSE_TIMELINE_FRAMESTEP_IGNORE_ADDORREMOVE,
                    REVERSE_TIMELINE_OPERATION_OUTSIDE_DURATION,
                    SET_END_TRACK,
                    SET_END_WORKSPACE,
                    SET_START_TRACK,
                    SET_START_WORKSPACE -> EditorCommandLifecycleEvent.Category.TIMELINE_AND_ANIMATION;
            case SOLO,
                    SOLO_ENABLE_APPLY_COLOR,
                    SOLO_ENABLE_APPLY_OPACITY,
                    CHANGE_SNAP_TO_GUIDE,
                    SETTING_GUIDES_MODELING_ADD_CENTER,
                    SETTING_GUIDES_MODELING_ADD_SELECTED_VERTICES ->
                EditorCommandLifecycleEvent.Category.SOLO_AND_GUIDE;
            case ADD_TAB_TABBOX,
                    DEFORMER_PALETTE_RESTRICT_DRAG_AND_DROP,
                    DRAW_ORDER_RULER_EDITABLE,
                    HIDE_OR_RESTORE_PALETTE,
                    HIDE_PALETTE,
                    PALETTE_MOVE_HERE,
                    PALETTE_SET_MOVE_TARGET,
                    PARAMETER_PALETTE_RESTRICT_DRAG_AND_DROP,
                    PART_PALETTE_RESTRICT_DRAG_AND_DROP,
                    RESET_MAINCANVAS,
                    SWITCH_EDIT_MODE -> EditorCommandLifecycleEvent.Category.PALETTE_AND_WORKSPACE;
            default -> EditorCommandLifecycleEvent.Category.GENERAL;
        };
    }

    /**
     * Reports whether a file command uses deferred semantic lifecycle publication.
     *
     * @param command the file command
     * @return {@code true} when veto-guarded
     */
    public static boolean isVetoGuardedFileCommand(final EditorFileCommand command) {
        return switch (command) {
            case SAVE_AS,
                    REIMPORT_PSD,
                    REPLACE_MODEL,
                    REPLACE_MODEL_RESOURCE,
                    MODELING_TEMPLATE,
                    EXPORT_EMBEDDED_MODEL -> true;
            default -> false;
        };
    }

    /**
     * Reports whether a parameterized command uses deferred semantic lifecycle publication.
     *
     * @param command the parameterized command
     * @return {@code true} when veto-guarded
     */
    public static boolean isVetoGuardedParameterizedCommand(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXTERNAL_APP_SETTING,
                    OPEN_PARAMETER_GROUP_SETTING,
                    OPEN_PARAMETER_SETTING,
                    OPEN_PASTE_BLEND_SETTING_DIALOG,
                    OPEN_PARAMETER_BOOKMARK_SETTING,
                    DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                    SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                    RESIZE_ARTMESH_WITH_SCALE,
                    GENERATE_MESH_IN_MODELING_MODE,
                    GENERATE_MESH_IN_MESH_EDITOR_MODE,
                    CHANGE_MESH_DRAW_ORDER,
                    CHANGE_ALL_MESH_DRAW_ORDER,
                    AUTO_CREATE_DEFORMERS,
                    ADD_PARAMETER_FOR_ROTATION_DEFORMER,
                    AUTO_BLEND_4_CORNER,
                    EDIT_EXTENSION_INTERPOLATION,
                    INVERSION_OF_MOVEMENT,
                    EDIT_REVERSE_ALL_KEYS,
                    EDIT_MULTIKEY,
                    EDIT_MULTIKEY_FOR_ARTPATH,
                    MODEL_SETTING,
                    RESIZE_MODEL_DOCUMENT,
                    MODELING_REFLECTION,
                    CONVERT_ID_MODEL,
                    SHOW_VIEWER,
                    TEXTURE_ATLAS -> true;
            default -> false;
        };
    }

    /**
     * Maps a file command to its {@link ExportLifecycleEvent.Kind}, or {@code null} if not an export.
     *
     * @param command the file command
     * @return export kind, or {@code null}
     */
    public static ExportLifecycleEvent.Kind exportKindOf(final EditorFileCommand command) {
        return switch (command) {
            case EXPORT_EMBEDDED_MODEL -> ExportLifecycleEvent.Kind.EMBEDDED_MODEL;
            case EXPORT_AS_TEMPLATE -> ExportLifecycleEvent.Kind.TEMPLATE;
            case EXPORT_MOTION -> ExportLifecycleEvent.Kind.MOTION;
            case EXPORT_PHYSICS_SETTINGS -> ExportLifecycleEvent.Kind.PHYSICS_SETTINGS;
            case EXPORT_VIDEO -> ExportLifecycleEvent.Kind.VIDEO;
            case EXPORT_ANIMATED_GIF -> ExportLifecycleEvent.Kind.ANIMATED_GIF;
            case EXPORT_PNG_SEQUENCE -> ExportLifecycleEvent.Kind.PNG_SEQUENCE;
            case EXPORT_COLLECTED_ANIMATION -> ExportLifecycleEvent.Kind.COLLECTED_ANIMATION;
            case CSV_EXPORT_MODEL_IDS -> ExportLifecycleEvent.Kind.CSV_MODEL_IDS;
            case CSV_EXPORT_MODEL_IDS_PARAMETER -> ExportLifecycleEvent.Kind.CSV_PARAMETER_VALUES;
            case EXPORT_MODEL_PART_PACKAGE -> ExportLifecycleEvent.Kind.MODEL_PART_PACKAGE;
            default -> null;
        };
    }

    /**
     * Maps a parameterized command to its {@link ExportLifecycleEvent.Kind}, or {@code null} if not an export.
     *
     * @param command the parameterized command
     * @return export kind, or {@code null}
     */
    public static ExportLifecycleEvent.Kind exportKindOf(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXPORT_MODEL_AS_PNG -> ExportLifecycleEvent.Kind.MODEL_PNG;
            case EXPORT_MODEL_AS_PSD -> ExportLifecycleEvent.Kind.MODEL_PSD;
            case EXPORT_SCENE_AS_PNG -> ExportLifecycleEvent.Kind.SCENE_PNG;
            case EXPORT_SCENE_AS_ANIMATED_GIF -> ExportLifecycleEvent.Kind.ANIMATED_GIF;
            case EXPORT_SCENE_AS_VIDEO -> ExportLifecycleEvent.Kind.VIDEO;
            default -> null;
        };
    }

    /**
     * Maps a document-mutating import file command to its {@link ImportLifecycleEvent.Kind}, or
     * {@code null} when the command is not covered by {@link ImportLifecycleEvent}.
     *
     * @param command the file command
     * @return import kind, or {@code null}
     */
    public static ImportLifecycleEvent.Kind importKindOf(final EditorFileCommand command) {
        return switch (command) {
            case CSV_IMPORT_MODEL_IDS -> ImportLifecycleEvent.Kind.CSV_MODEL_IDS;
            case CSV_IMPORT_MODEL_IDS_PARAMETER -> ImportLifecycleEvent.Kind.CSV_PARAMETER_VALUES;
            case IMPORT_MODEL_PART_PACKAGE -> ImportLifecycleEvent.Kind.MODEL_PART_PACKAGE;
            case IMPORT_SCENE_FROM_ANIMATION -> ImportLifecycleEvent.Kind.ANIMATION_SCENE;
            case IMPORT_MOTION -> ImportLifecycleEvent.Kind.MOTION;
            default -> null;
        };
    }

    /**
     * Reports whether an import request is configured in a destructive overwrite/replace mode.
     *
     * @param request the file command request
     * @return {@code true} when destructive replace/overwrite mode is active
     */
    public static boolean isDestructiveReplace(final EditorFileCommandRequest request) {
        return switch (request.command()) {
            case CSV_IMPORT_MODEL_IDS_PARAMETER ->
                request.options().orElse(null) instanceof EditorCsvParameterImportOptions csvOptions
                        ? csvOptions.replaceExisting()
                        : EditorCsvParameterImportOptions.defaults().replaceExisting();
            case IMPORT_MOTION ->
                request.options().orElse(null) instanceof EditorMotionImportOptions motionOptions
                        ? motionOptions.overwriteExistingKeyframes()
                        : EditorMotionImportOptions.defaults().overwriteExistingKeyframes();
            default -> false;
        };
    }

    /**
     * Returns the permission IDs required to execute a file command.
     *
     * @param command the file command
     * @return immutable permission set
     */
    public static Set<String> filePermissions(final EditorFileCommand command) {
        return switch (command) {
            case OPEN,
                    CSV_IMPORT_MODEL_IDS,
                    CSV_IMPORT_MODEL_IDS_PARAMETER,
                    IMPORT_SCENE_FROM_ANIMATION,
                    MODELING_TEMPLATE,
                    REPLACE_MODEL,
                    REPLACE_MODEL_RESOURCE,
                    REIMPORT_PSD,
                    IMPORT_MOTION,
                    IMPORT_MODEL_PART_PACKAGE ->
                Set.of(WRITE_PERMISSION, READ_PERMISSION, PermissionIds.TURBOISM_FILE_READ);
            case EXPORT_VIDEO ->
                Set.of(PermissionIds.TURBOISM_PROCESS, WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
            case SAVE_AS,
                    CSV_EXPORT_MODEL_IDS,
                    CSV_EXPORT_MODEL_IDS_PARAMETER,
                    EXPORT_AS_TEMPLATE,
                    EXPORT_EMBEDDED_MODEL,
                    EXPORT_MOTION,
                    EXPORT_PHYSICS_SETTINGS,
                    EXPORT_ANIMATED_GIF,
                    EXPORT_PNG_SEQUENCE,
                    EXPORT_COLLECTED_ANIMATION,
                    EXPORT_MODEL_PART_PACKAGE -> Set.of(WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
        };
    }

    /**
     * Returns the permission IDs required to execute a parameterized command.
     *
     * @param command the parameterized command
     * @return immutable permission set
     */
    public static Set<String> parameterizedPermissions(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXTERNAL_APP_SETTING -> Set.of(PermissionIds.TURBOISM_NETWORK, PermissionIds.TURBOISM_PROCESS);
            case GRID_SETTING,
                    MODELING_STATISTICS,
                    PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG,
                    VALIDATE_DEFORMER_DIALOG,
                    VALIDATE_PARAMETER_MAPPING_DIALOG -> Set.of(READ_PERMISSION);
            case EXPORT_MODEL_AS_PNG,
                    EXPORT_MODEL_AS_PSD,
                    EXPORT_SCENE_AS_PNG,
                    EXPORT_SCENE_AS_ANIMATED_GIF,
                    EXPORT_SCENE_AS_VIDEO -> Set.of(READ_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
            case CREATE_SCENE_FROM_SOUNDS -> Set.of(WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_READ);
            default -> Set.of(WRITE_PERMISSION);
        };
    }

    /**
     * Returns the permission IDs required to execute a no-argument editor command.
     *
     * @param command the editor command
     * @return immutable permission set
     */
    public static Set<String> permissions(final EditorCommand command) {
        return switch (command) {
            case SAVE -> Set.of(WRITE_PERMISSION, PermissionIds.TURBOISM_FILE_WRITE);
            case OPEN_COMMUNITY_PAGE,
                    OPEN_DOWNLOAD_PAGE,
                    OPEN_FAQ_PAGE,
                    OPEN_HOME_PAGE,
                    OPEN_LIVE2D_HELP_PAGE,
                    OPEN_MANUAL_PAGE,
                    OPEN_PRODUCT_PAGE,
                    OPEN_SAMPLE_MODEL_PAGE,
                    OPEN_STORE_PAGE,
                    SHOW_TUTORIAL_VIDEO -> Set.of(READ_PERMISSION, PermissionIds.TURBOISM_NETWORK);
            case OPEN_BACKUP_DIR, OPEN_LOG_FILE -> Set.of(READ_PERMISSION, PermissionIds.TURBOISM_PROCESS);
            case FOCUS_ON_SELECTED_OBJECTS,
                    MOVE_START,
                    MOVE_START_WORKSPACE,
                    MOVE_TAB_NEXT,
                    MOVE_TAB_PREV,
                    NEXT_FRAME,
                    PREV_FRAME,
                    NEXT_KEYFRAME,
                    PREV_KEYFRAME,
                    NEXT_TRACK_KEYFRAME,
                    PREV_TRACK_KEYFRAME,
                    NEXT_TIMELINE_MARKER,
                    PREV_TIMELINE_MARKER,
                    NEXT_ONIONSKIN_MARKER,
                    PREV_ONIONSKIN_MARKER,
                    SET_ALL_VIEWS_TO_SAME_DISPLAY_POSITION,
                    SHOW_FULL_SCENE,
                    SHOW_FULL_WORKSPACE,
                    SHOW_DEFAULT_ZOOM,
                    SHOW_DEFORMER_PALETTE,
                    SHOW_INSPECTOR_PALETTE,
                    SHOW_LOG_PALETTE,
                    SHOW_PARAMETER_PALETTE,
                    SHOW_PARTS_PALETTE,
                    SHOW_PROJECT_PALETTE,
                    SHOW_SCENE_PALETTE,
                    SHOW_TEMPLATE_PALETTE,
                    SHOW_TIMELINE_PALETTE,
                    SHOW_TOOL_PALETTE,
                    SHOW_HOME_DIALOG,
                    OPEN_ABOUT,
                    SHOW_ARTMESH_POINT,
                    SHOW_CHILD_UNDER_WARP_DEFORMER_CTRL_MODE,
                    SHOW_GUI_GRID,
                    SHOW_GUI_GUIDE,
                    SHOW_GUI_GUIDE_FOR_MODELING,
                    SHOW_MODEL_BY_RAW_IMAGE,
                    SHOW_MODEL_BY_TEXTURE_ATLAS,
                    SHOW_PARAMETER_BOOKMARK_FORM_SELECTED_ATTRIBUTE,
                    SHOW_PARAM_CONTROLLER_TARGET_TRACKING,
                    SHOW_PARAM_CTRL_MARKER,
                    SHOW_POPUP_HOVERING_OBJECT,
                    SHOW_USER_OPERATION,
                    SHOW_VERTEX_INDEX -> Set.of(READ_PERMISSION);
            default -> Set.of(WRITE_PERMISSION);
        };
    }

    private static boolean isPsdTarget(final EditorFileCommandRequest request, final Path resolvedFile) {
        if (resolvedFile != null && resolvedFile.getFileName() != null) {
            return resolvedFile
                    .getFileName()
                    .toString()
                    .toLowerCase(Locale.ROOT)
                    .endsWith(".psd");
        }
        final String displayName = request.file().displayName();
        return displayName != null && displayName.toLowerCase(Locale.ROOT).endsWith(".psd");
    }
}

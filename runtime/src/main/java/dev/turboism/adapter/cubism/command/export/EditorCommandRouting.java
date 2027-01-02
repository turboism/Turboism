package dev.turboism.adapter.cubism.command.export;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorMotionImportOptions;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.permission.PermissionIds;
import java.nio.file.Path;
import java.util.Locale;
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
     * @param command the editor command
     * @return {@code true} when veto-guarded
     */
    public static boolean isVetoGuardedCommand(final EditorCommand command) {
        return switch (command) {
            case COPY, CUT, PASTE, UNDO, REDO, SAVE, NEW_MODEL -> true;
            default -> false;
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
                    TEXTURE_ATLAS,
                    CREATE_SCENE_FROM_SOUNDS -> true;
            default -> false;
        };
    }

    /**
     * Reports whether a file command executes I/O, parsing, and encoding off the Swing EDT,
     * bracketing only host access via {@code EdtDispatch}.
     *
     * @param command the file command
     * @return {@code true} when the command must bypass the outer EDT wrapper
     */
    public static boolean isOffEdtFileCommand(final EditorFileCommand command) {
        return switch (command) {
            case OPEN,
                    REIMPORT_PSD,
                    IMPORT_MOTION,
                    EXPORT_MOTION,
                    IMPORT_SCENE_FROM_ANIMATION,
                    EXPORT_MODEL_PART_PACKAGE,
                    IMPORT_MODEL_PART_PACKAGE,
                    EXPORT_PNG_SEQUENCE,
                    EXPORT_VIDEO,
                    EXPORT_EMBEDDED_MODEL,
                    EXPORT_AS_TEMPLATE,
                    MODELING_TEMPLATE -> true;
            default -> false;
        };
    }

    /**
     * Reports whether a parameterized command executes path admission and encoding off the Swing
     * EDT, bracketing only host rendering via {@code EdtDispatch}.
     *
     * @param command the parameterized command
     * @return {@code true} when the command must bypass the outer EDT wrapper
     */
    public static boolean isOffEdtParameterizedCommand(final EditorParameterizedCommand command) {
        return switch (command) {
            case EXPORT_MODEL_AS_PNG, EXPORT_MODEL_AS_PSD -> true;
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

package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.modeling.EditorCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Routes no-argument write {@link EditorCommand} invocations through their declarative pre-dispatch
 * {@code BeforeVeto} domain hook before invoking the underlying Swing menu item.
 *
 * <p>Commands already guarded natively ({@code UNDO}, {@code REDO}, {@code SAVE}, {@code NEW_MODEL})
 * or by {@code EditorClipboardLifecycleCoordinator} ({@code COPY}, {@code CUT}, {@code PASTE}), as
 * well as read-only commands, pass directly through to {@code action} without duplicate vetoing.</p>
 */
public final class NoArgEditorCommandLifecycleDispatcher {

    private NoArgEditorCommandLifecycleDispatcher() {}

    /**
     * Executes {@code action} wrapped in the pre-dispatch {@code BeforeVeto} lifecycle hook
     * configured for {@code command}, when {@code hooks} is bound.
     *
     * @param command the no-argument editor command
     * @param routeName declarative pre-veto route enum name (null when read-only)
     * @param genericCategory category used when {@code routeName} is {@code "EDITOR_COMMAND"}
     * @param hooks optional session-owned lifecycle hooks bundle
     * @param action underlying menu command execution
     * @return the command result, or {@link EditorCommandResult.Status#REJECTED} when vetoed
     */
    public static EditorCommandResult execute(
            final EditorCommand command,
            final String routeName,
            final EditorCommandLifecycleEvent.Category genericCategory,
            final EditorCommandLifecycleHooks hooks,
            final Supplier<EditorCommandResult> action) {
        if (hooks == null || routeName == null) {
            return action.get();
        }
        final Optional<String> detail = Optional.of(command.id());
        return switch (routeName) {
            case "CLIPBOARD", "NATIVE_HISTORY", "NATIVE_PROJECT_FILE" -> action.get();
            case "MODEL_OBJECT" -> dispatchModelObject(command, hooks.modelObject(), detail, action);
            case "SHAPE_COPY_PASTE" -> dispatchShapeCopyPaste(command, hooks.shapeCopyPaste(), detail, action);
            case "MODELING_TEMP_SNAPSHOT" ->
                dispatchTempSnapshot(command, hooks.modelingTempSnapshot(), detail, action);
            case "WORKSPACE" -> dispatchWorkspace(command, hooks.workspace(), action);
            case "TEXTURE_ATLAS" -> dispatchTextureAtlas(command, hooks.textureAtlas(), action);
            case "MODELING_COMMAND" -> dispatchModelingCommand(command, hooks.modelingCommand(), detail, action);
            case "PROJECT_FILE" -> dispatchProjectFile(command, hooks.projectFile(), action);
            case "EDITOR_COMMAND" -> dispatchGeneric(command, genericCategory, hooks.editorCommand(), detail, action);
            default -> throw new IllegalArgumentException("Unknown pre-veto route: " + routeName);
        };
    }

    private static EditorCommandResult dispatchModelObject(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.ModelObjectLifecycle hook,
            final Optional<String> detail,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        final ModelObjectLifecycleEvent.Operation operation =
                switch (command) {
                    case DELETE, DELETE_DEFORMER_AND_CHILDREN -> ModelObjectLifecycleEvent.Operation.DELETE;
                    case DELETE_DEFORMER_AND_SET_PARAM ->
                        ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN;
                    case CREATE_ARTMESH_FOR_HIT_TEST,
                            CREATE_ART_PATH_COLLECT,
                            CREATE_ART_PATH_INDIVISUALLY,
                            CREATE_ALIAS -> ModelObjectLifecycleEvent.Operation.CREATE;
                    default -> throw new IllegalStateException("Unexpected model-object command: " + command);
                };
        final ModelObjectKind kind =
                switch (command) {
                    case DELETE, CREATE_ARTMESH_FOR_HIT_TEST -> ModelObjectKind.ART_MESH;
                    case DELETE_DEFORMER_AND_CHILDREN, DELETE_DEFORMER_AND_SET_PARAM -> ModelObjectKind.WARP_DEFORMER;
                    case CREATE_ART_PATH_COLLECT, CREATE_ART_PATH_INDIVISUALLY -> ModelObjectKind.ART_PATH;
                    case CREATE_ALIAS -> ModelObjectKind.ALIAS;
                    default -> ModelObjectKind.ART_MESH;
                };
        return hook.execute(operation, kind, detail, command.id(), action);
    }

    private static EditorCommandResult dispatchShapeCopyPaste(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.ShapeCopyPasteLifecycle hook,
            final Optional<String> detail,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        final ShapeCopyPasteLifecycleEvent.Operation operation = command == EditorCommand.COPY_SHAPE
                ? ShapeCopyPasteLifecycleEvent.Operation.COPY_SHAPE
                : ShapeCopyPasteLifecycleEvent.Operation.PASTE_SHAPE;
        return hook.execute(operation, detail, command.id(), action);
    }

    private static EditorCommandResult dispatchTempSnapshot(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.ModelingTempSnapshotLifecycle hook,
            final Optional<String> detail,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        final ModelingTempSnapshotLifecycleEvent.Operation operation =
                switch (command) {
                    case SAVE_TEMP_SNAP_SHOT_0, SAVE_TEMP_SNAP_SHOT_1, SAVE_TEMP_SNAP_SHOT_2, SAVE_TEMP_SNAP_SHOT_3 ->
                        ModelingTempSnapshotLifecycleEvent.Operation.SAVE;
                    case SHOW_TEMP_SNAP_SHOT_0, SHOW_TEMP_SNAP_SHOT_1, SHOW_TEMP_SNAP_SHOT_2, SHOW_TEMP_SNAP_SHOT_3 ->
                        ModelingTempSnapshotLifecycleEvent.Operation.SHOW;
                    default -> throw new IllegalStateException("Unexpected temp-snapshot command: " + command);
                };
        final int slot =
                switch (command) {
                    case SAVE_TEMP_SNAP_SHOT_0, SHOW_TEMP_SNAP_SHOT_0 -> 0;
                    case SAVE_TEMP_SNAP_SHOT_1, SHOW_TEMP_SNAP_SHOT_1 -> 1;
                    case SAVE_TEMP_SNAP_SHOT_2, SHOW_TEMP_SNAP_SHOT_2 -> 2;
                    case SAVE_TEMP_SNAP_SHOT_3, SHOW_TEMP_SNAP_SHOT_3 -> 3;
                    default -> -1;
                };
        return hook.execute(operation, slot, detail, command.id(), action);
    }

    private static EditorCommandResult dispatchWorkspace(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.WorkspaceLifecycle hook,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        final WorkspaceLifecycleEvent.Operation operation = command == EditorCommand.RESET_CURRENT_WORKSPACE_LAYOUT
                ? WorkspaceLifecycleEvent.Operation.RESET_DEFAULT
                : WorkspaceLifecycleEvent.Operation.UPDATE_DEFAULT;
        return hook.execute(operation, command.id(), action);
    }

    private static EditorCommandResult dispatchTextureAtlas(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.TextureAtlasLifecycle hook,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        final TextureAtlasLifecycleEvent.Operation operation =
                command == EditorCommand.GENERATE_RAW_IMAGE_FROM_TEXTURE_ATLAS
                        ? TextureAtlasLifecycleEvent.Operation.GENERATE_RAW_IMAGES_FROM_ATLAS
                        : TextureAtlasLifecycleEvent.Operation.SET_PREVIEW_REDUCTION_RATIO;
        return hook.execute(operation, Optional.empty(), command.id(), action);
    }

    private static EditorCommandResult dispatchModelingCommand(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.ModelingCommandLifecycle hook,
            final Optional<String> detail,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        final ModelingCommandLifecycleEvent.Operation operation = command == EditorCommand.MODELING_MERGE_POINTS
                ? ModelingCommandLifecycleEvent.Operation.MODELING_MERGE_POINTS
                : ModelingCommandLifecycleEvent.Operation.MODELING_REFLECTION;
        return hook.execute(operation, detail, command.id(), action);
    }

    private static EditorCommandResult dispatchProjectFile(
            final EditorCommand command,
            final EditorCommandLifecycleHooks.ProjectFileLifecycle hook,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        return hook.executeReloadModel(command.id(), action);
    }

    private static EditorCommandResult dispatchGeneric(
            final EditorCommand command,
            final EditorCommandLifecycleEvent.Category category,
            final EditorCommandLifecycleHooks.EditorCommandLifecycle hook,
            final Optional<String> detail,
            final Supplier<EditorCommandResult> action) {
        if (hook == null) {
            return action.get();
        }
        return hook.execute(command, category, detail, action);
    }
}

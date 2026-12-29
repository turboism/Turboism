package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.texture.EditorRawImagePsdReimportAccess;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPsdImportOptions;
import dev.turboism.sdk.cubism.command.EditorPsdReimportOptions;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.command.PsdBlendModePolicy;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Typed host operations coordinator for parameterized and file Editor commands.
 *
 * <p>Parameterized command execution is delegated to modular, domain-scoped
 * {@link VerifiedParameterizedCommandExecutor} implementations backed by independent
 * verification slices. Unverified commands fail closed with
 * {@link EditorCommandResult.Status#UNAVAILABLE}.</p>
 */
final class VerifiedTypedEditorCommandOperations {

    /** Exact selector aliases pinned in the reviewed verification records. */
    static final class Aliases {
        static final String EXTERNAL_MANAGER = "cubism.editor-command.external-app.manager";
        static final String EXTERNAL_INSTANCE = "cubism.editor-command.external-app.instance";
        static final String EXTERNAL_COMPANION = "cubism.editor-command.external-app.companion";
        static final String EXTERNAL_GET_PORT = "cubism.editor-command.external-app.get-port";
        static final String EXTERNAL_SET_PORT = "cubism.editor-command.external-app.set-port";
        static final String EXTERNAL_GET_REMOTE = "cubism.editor-command.external-app.get-remote";
        static final String EXTERNAL_SET_REMOTE = "cubism.editor-command.external-app.set-remote";
        static final String EXTERNAL_CONNECTED = "cubism.editor-command.external-app.connected";
        static final String EXTERNAL_START = "cubism.editor-command.external-app.start";
        static final String EXTERNAL_STOP = "cubism.editor-command.external-app.stop";

        static final String CONFIG_INSTANCE = "cubism.editor-command.config.instance";
        static final String CONFIG_READ = "cubism.editor-command.config.read";
        static final String CONFIG_WRITE = "cubism.editor-command.config.write";

        static final String GRID_DEVELOPER_SETTING = "cubism.editor-command.grid.developer-setting";
        static final String GRID_GET_COLOR = "cubism.editor-command.grid.get-color";
        static final String GRID_SET_COLOR = "cubism.editor-command.grid.set-color";
        static final String GRID_COLOR_CREATE = "cubism.editor-command.grid.color-create";
        static final String GRID_GET_JCOLOR = "cubism.editor-command.grid.get-jcolor";
        static final String GRID_ENTITY = "cubism.editor-command.grid.entity";
        static final String GRID_GET_SPACING = "cubism.editor-command.grid.get-spacing";
        static final String GRID_GET_BOLD = "cubism.editor-command.grid.get-bold";
        static final String GRID_SET_SPACING = "cubism.editor-command.grid.set-spacing";
        static final String GRID_ALL_VIEW_CONTEXTS = "cubism.editor-command.grid.all-view-contexts";
        static final String GRID_MODELING_DRAW = "cubism.editor-command.grid.modeling-draw";
        static final String GRID_ENTITY_FROM_DRAW = "cubism.editor-command.grid.entity-from-draw";
        static final String GRID_SET_RESET = "cubism.editor-command.grid.set-reset";
        static final String GRID_UPDATE_MANAGER = "cubism.editor-command.grid.update-manager";
        static final String GRID_REPAINT_DEFAULT = "cubism.editor-command.grid.repaint-default";
        static final String PARAM_CTRL_DISPLAY_APP_SETTING_INSTANCE =
                "cubism.editor-command.param-ctrl-display.app-setting-instance";
        static final String PARAM_CTRL_DISPLAY_GET_TOOL = "cubism.editor-command.param-ctrl-display.get-tool";
        static final String PARAM_CTRL_DISPLAY_GET_SETTING = "cubism.editor-command.param-ctrl-display.get-setting";
        static final String PARAM_CTRL_DISPLAY_IS_SHOW_MARKER_NAME =
                "cubism.editor-command.param-ctrl-display.is-show-marker-name";
        static final String PARAM_CTRL_DISPLAY_SET_SHOW_MARKER_NAME =
                "cubism.editor-command.param-ctrl-display.set-show-marker-name";
        static final String PARAM_CTRL_DISPLAY_IS_SHOW_MARKER_TARGET_LINK =
                "cubism.editor-command.param-ctrl-display.is-show-marker-target-link";
        static final String PARAM_CTRL_DISPLAY_SET_SHOW_MARKER_TARGET_LINK =
                "cubism.editor-command.param-ctrl-display.set-show-marker-target-link";
        static final String PARAM_CTRL_DISPLAY_IS_SHOW_MOVE_AREA =
                "cubism.editor-command.param-ctrl-display.is-show-move-area";
        static final String PARAM_CTRL_DISPLAY_SET_SHOW_MOVE_AREA =
                "cubism.editor-command.param-ctrl-display.set-show-move-area";
        static final String PARAM_CTRL_DISPLAY_IS_SHOW_WHEN_PLAY_SCENE =
                "cubism.editor-command.param-ctrl-display.is-show-when-play-scene";
        static final String PARAM_CTRL_DISPLAY_SET_SHOW_WHEN_PLAY_SCENE =
                "cubism.editor-command.param-ctrl-display.set-show-when-play-scene";
        static final String PARAM_CTRL_DISPLAY_IS_SHOW_WHEN_HIDE_TRACK =
                "cubism.editor-command.param-ctrl-display.is-show-when-hide-track";
        static final String PARAM_CTRL_DISPLAY_SET_SHOW_WHEN_HIDE_TRACK =
                "cubism.editor-command.param-ctrl-display.set-show-when-hide-track";

        static final String CANVAS_CURRENT_VIEW_CONTEXT = "cubism.editor-command.canvas.current-view-context";
        static final String CANVAS_MODELING_VIEW = "cubism.editor-command.canvas.modeling-view";
        static final String CANVAS_MODELING_DOC = "cubism.editor-command.canvas.modeling-doc";
        static final String CANVAS_SCENE_VIEW = "cubism.editor-command.canvas.scene-view";
        static final String CANVAS_SCENE_DOC = "cubism.editor-command.canvas.scene-doc";
        static final String CANVAS_EDIT_MODE = "cubism.editor-command.canvas.edit-mode";
        static final String CANVAS_EDIT_MODE_MAIN = "cubism.editor-command.canvas.edit-mode-main";
        static final String CANVAS_MODEL_SOURCE = "cubism.editor-command.canvas.model-source";
        static final String CANVAS_CANVAS = "cubism.editor-command.canvas.canvas";
        static final String CANVAS_PIXEL_WIDTH = "cubism.editor-command.canvas.pixel-width";
        static final String CANVAS_PIXEL_HEIGHT = "cubism.editor-command.canvas.pixel-height";
        static final String CANVAS_SET_PIXEL_WIDTH = "cubism.editor-command.canvas.set-pixel-width";
        static final String CANVAS_SET_PIXEL_HEIGHT = "cubism.editor-command.canvas.set-pixel-height";
        static final String CANVAS_BEGIN_EDIT = "cubism.editor-command.canvas.begin-edit";
        static final String CANVAS_GROUP_ADD = "cubism.editor-command.canvas.group-add";
        static final String CANVAS_GROUP_UNDO = "cubism.editor-command.canvas.group-undo";
        static final String CANVAS_SIMPLE_UNDO = "cubism.editor-command.canvas.simple-undo";
        static final String CANVAS_COMPANION = "cubism.editor-command.canvas.companion";
        static final String CANVAS_NOTIFY_SIZE = "cubism.editor-command.canvas.notify-size";
        static final String CANVAS_MODEL = "cubism.editor-command.canvas.model";
        static final String CANVAS_HANDLER = "cubism.editor-command.canvas.handler";
        static final String CANVAS_SCALE_WITH_ANCHOR = "cubism.editor-command.canvas.scale-with-anchor";
        static final String CANVAS_VECTOR2 = "cubism.editor-command.canvas.vector2";
        static final String CANVAS_VECTOR2_ZERO = "cubism.editor-command.canvas.vector2-zero";
        static final String CANVAS_END_EDIT_DEFAULT = "cubism.editor-command.canvas.end-edit-default";
        static final String CANVAS_MARK_DIRTY = "cubism.editor-command.canvas.mark-dirty";
        static final String CANVAS_DOC_SIZE = "cubism.editor-command.canvas.doc-size";
        static final String CANVAS_SIZE_WIDTH = "cubism.editor-command.canvas.size-width";
        static final String CANVAS_COMPLETE_PACK = "cubism.editor-command.canvas.complete-pack";
        static final String CANVAS_SIZE_HEIGHT = "cubism.editor-command.canvas.size-height";
        static final String CANVAS_IS_EDITING = "cubism.editor-command.canvas.is-editing";
        static final String CANVAS_UNDO_MANAGER = "cubism.editor-command.canvas.undo-manager";
        static final String CANVAS_UNDO_POS = "cubism.editor-command.canvas.undo-pos";
        static final String CANVAS_UNDO = "cubism.editor-command.canvas.undo";

        static final String RESIZE_GUARD = "cubism.editor-command.resize.guard";
        static final String RESIZE_GUARD_CURRENT = "cubism.editor-command.resize.guard-current";
        static final String RESIZE_GUARD_ACTIVE = "cubism.editor-command.resize.guard-active";
        static final String RESIZE_SCALE_MODEL = "cubism.editor-command.resize.scale-model";

        static final String MODELING_EDIT_MODE = "cubism.editor-command.modeling.edit-mode";
        static final String MODELING_SELECTOR = "cubism.editor-command.modeling.selector";
        static final String MODELING_SELECTED_OBJECTS = "cubism.editor-command.modeling.selected-objects";
        static final String MODELING_UPDATE_MANAGER = "cubism.editor-command.modeling.update-manager";
        static final String MODELING_UPDATE_INSPECTOR = "cubism.editor-command.modeling.update-inspector";
        static final String MODELING_REFLECT = "cubism.editor-command.modeling.reflect";
        static final String MODELING_REFLECT_AXIS_HORIZONTAL = "cubism.editor-command.modeling.reflect-axis.horizontal";
        static final String MODELING_REFLECT_AXIS_VERTICAL = "cubism.editor-command.modeling.reflect-axis.vertical";
        static final String MODELING_REFLECT_AXIS_BOTH = "cubism.editor-command.modeling.reflect-axis.both";
        static final String MODELING_EDIT_MODE_IS_EDITING = "cubism.editor-command.modeling.edit-mode.is-editing";
        static final String MODELING_EDIT_MODE_BEGIN_EDIT = "cubism.editor-command.modeling.edit-mode.begin-edit";
        static final String MODELING_EDIT_MODE_END_EDIT = "cubism.editor-command.modeling.edit-mode.end-edit";
        static final String MODELING_ART_MESH_KEYFORMS = "cubism.editor-command.modeling.art-mesh.keyforms";
        static final String MODELING_DRAWABLE_FORM_GET_DRAW_ORDER =
                "cubism.editor-command.modeling.drawable-form.get-draw-order";
        static final String MODELING_DRAWABLE_FORM_SET_DRAW_ORDER =
                "cubism.editor-command.modeling.drawable-form.set-draw-order";
        static final String MODELING_DRAWABLE_FORM_GET_OPACITY =
                "cubism.editor-command.modeling.drawable-form.get-opacity";
        static final String MODELING_DRAWABLE_FORM_SET_OPACITY =
                "cubism.editor-command.modeling.drawable-form.set-opacity";
        static final String MODELING_CONTROLLABLE_KEYFORM_GRID =
                "cubism.editor-command.modeling.controllable.keyform-grid";
        static final String MODELING_CONTROLLABLE_KEYFORMS = "cubism.editor-command.modeling.controllable.keyforms";
        static final String MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER =
                "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter";
        static final String MODELING_KEYFORM_GRID_CONTAINS_PARAMETER =
                "cubism.editor-command.modeling.keyform-grid.contains-parameter";
        static final String MODELING_MESH_GENERATOR_SETTING = "cubism.editor-command.modeling.mesh-generator.setting";
        static final String MODELING_MESH_GENERATOR_SET_OUTER_DENSITY =
                "cubism.editor-command.modeling.mesh-generator.set-outer-density";
        static final String MODELING_MESH_GENERATOR_SET_INNER_DENSITY =
                "cubism.editor-command.modeling.mesh-generator.set-inner-density";
        static final String MODELING_MESH_GENERATOR_SET_MARGIN =
                "cubism.editor-command.modeling.mesh-generator.set-margin";
        static final String MODELING_MESH_GENERATOR_UPDATE_MESH =
                "cubism.editor-command.modeling.mesh-generator.update-mesh";
        static final String MODELING_AUTO_BLEND_INSTANCE = "cubism.editor-command.modeling.auto-blend.instance";
        static final String MODELING_AUTO_BLEND_SETUP_EDIT_DATA =
                "cubism.editor-command.modeling.auto-blend.setup-edit-data";
        static final String MODELING_AUTO_BLEND_APPLY_4_CORNER =
                "cubism.editor-command.modeling.auto-blend.apply-4-corner";
        static final String MODELING_EXTENDED_INTERP_INSTANCE =
                "cubism.editor-command.modeling.extended-interp.instance";
        static final String MODELING_EXTENDED_INTERP_APPLY = "cubism.editor-command.modeling.extended-interp.apply";
        static final String MODELING_EXTENDED_INTERP_TYPE_LINEAR =
                "cubism.editor-command.modeling.extended-interp.type.linear";
        static final String MODELING_EXTENDED_INTERP_TYPE_ELLIPSE =
                "cubism.editor-command.modeling.extended-interp.type.ellipse";
        static final String MODELING_EXTENDED_INTERP_TYPE_SNS_CURVE =
                "cubism.editor-command.modeling.extended-interp.type.sns-curve";
        static final String MODELING_PARAM_UTILS_INSTANCE = "cubism.editor-command.modeling.param-utils.instance";
        static final String MODELING_PARAM_UTILS_ADD_FOR_ROTATION_DEFORMER =
                "cubism.editor-command.modeling.param-utils.add-for-rotation-deformer";
        static final String MODELING_PARAMETER_GUID = "cubism.editor-command.modeling.parameter.guid";
        static final String MODELING_PARAMETER_ID = "cubism.editor-command.modeling.parameter.id";
        static final String MODELING_PARAMETER_IS_REPEAT = "cubism.editor-command.modeling.parameter.is-repeat";
        static final String MODELING_ART_MESH_FORM_ALL_POINT_REF =
                "cubism.editor-command.modeling.art-mesh-form.all-point-ref";
        static final String MODELING_MODEL_SOURCE_ALL_PARAMETERS =
                "cubism.editor-command.modeling.model-source.all-parameters";
        static final String MODELING_ID_STRING = "cubism.editor-command.modeling.id.string";
        static final String MODELING_AUTO_BLEND_SETTING_CTOR = "cubism.editor-command.modeling.auto-blend.setting.ctor";
        static final String MODELING_AUTO_BLEND_SETTING_PARAM_GROUP =
                "cubism.editor-command.modeling.auto-blend.setting.param-group";
        static final String MODELING_AUTO_BLEND_PARAM_GROUP_PARAM1 =
                "cubism.editor-command.modeling.auto-blend.param-group.param1";
        static final String MODELING_AUTO_BLEND_PARAM_GROUP_PARAM2 =
                "cubism.editor-command.modeling.auto-blend.param-group.param2";
        static final String MODELING_AUTO_BLEND_PARAM_SELECTION_SET =
                "cubism.editor-command.modeling.auto-blend.param-selection.set";
        static final String MODELING_AUTO_BLEND_SETTING_OPTION_GROUP =
                "cubism.editor-command.modeling.auto-blend.setting.option-group";
        static final String MODELING_AUTO_BLEND_OPTION_GROUP_SET_TARGET_TYPE =
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type";
        static final String MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_LOCKED =
                "cubism.editor-command.modeling.auto-blend.option-group.set-ignore-locked";
        static final String MODELING_AUTO_BLEND_OPTION_GROUP_SET_IGNORE_INVISIBLE =
                "cubism.editor-command.modeling.auto-blend.option-group.set-ignore-invisible";
        static final String MODELING_AUTO_BLEND_TARGET_TYPE_ALL_OBJECT =
                "cubism.editor-command.modeling.auto-blend.target-type.all-object";
        static final String MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DRAWABLE =
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable";
        static final String MODELING_AUTO_BLEND_TARGET_TYPE_ALL_DEFORMER =
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer";
        static final String MODELING_AUTO_BLEND_TARGET_TYPE_SELECTED_OBJECT =
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object";
        static final String MODELING_AUTO_BLEND_SETTING_BASE_GROUP =
                "cubism.editor-command.modeling.auto-blend.setting.base-group";
        static final String MODELING_AUTO_BLEND_BASE_GROUP_SET_BASE_SELECTION =
                "cubism.editor-command.modeling.auto-blend.base-group.set-base-selection";
        static final String MODELING_AUTO_BLEND_BASE_TYPE_USE_DEFAULT_VALUE =
                "cubism.editor-command.modeling.auto-blend.base-type.use-default-value";
        static final String MODELING_AUTO_BLEND_BASE_TYPE_USE_CENTER =
                "cubism.editor-command.modeling.auto-blend.base-type.use-center";
        static final String MODELING_AUTO_BLEND_EDIT_DATA_TARGET_OBJECTS =
                "cubism.editor-command.modeling.auto-blend.edit-data.target-objects";
        static final String MODELING_CONTROLLABLE_GET_HANDLER =
                "cubism.editor-command.modeling.controllable.get-handler";
        static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT =
                "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit";
        static final String MODELING_DEFORMER_SOURCE_CLASS = "cubism.editor-command.modeling.deformer-source.class";
        static final String MODELING_WARP_DEFORMER_SOURCE_CLASS =
                "cubism.editor-command.modeling.warp-deformer-source.class";
        static final String MODELING_PART_SOURCE_CLASS = "cubism.editor-command.modeling.part-source.class";
        static final String MODELING_PART_SOURCE_USE_OFFSCREEN =
                "cubism.editor-command.modeling.part-source.use-offscreen";
        static final String MODELING_DRAWABLE_FORM_CLASS = "cubism.editor-command.modeling.drawable-form.class";
        static final String MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR =
                "cubism.editor-command.modeling.drawable-form.get-multiply-color";
        static final String MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR =
                "cubism.editor-command.modeling.drawable-form.get-screen-color";
        static final String MODELING_DEFORMER_FORM_CLASS = "cubism.editor-command.modeling.deformer-form.class";
        static final String MODELING_DEFORMER_FORM_GET_OPACITY =
                "cubism.editor-command.modeling.deformer-form.get-opacity";
        static final String MODELING_DEFORMER_FORM_SET_OPACITY =
                "cubism.editor-command.modeling.deformer-form.set-opacity";
        static final String MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR =
                "cubism.editor-command.modeling.deformer-form.get-multiply-color";
        static final String MODELING_DEFORMER_FORM_GET_SCREEN_COLOR =
                "cubism.editor-command.modeling.deformer-form.get-screen-color";
        static final String MODELING_PART_FORM_CLASS = "cubism.editor-command.modeling.part-form.class";
        static final String MODELING_PART_FORM_GET_OPACITY = "cubism.editor-command.modeling.part-form.get-opacity";
        static final String MODELING_PART_FORM_SET_OPACITY = "cubism.editor-command.modeling.part-form.set-opacity";
        static final String MODELING_PART_FORM_GET_DRAW_ORDER =
                "cubism.editor-command.modeling.part-form.get-draw-order";
        static final String MODELING_PART_FORM_SET_DRAW_ORDER =
                "cubism.editor-command.modeling.part-form.set-draw-order";
        static final String MODELING_PART_FORM_GET_MULTIPLY_COLOR =
                "cubism.editor-command.modeling.part-form.get-multiply-color";
        static final String MODELING_PART_FORM_GET_SCREEN_COLOR =
                "cubism.editor-command.modeling.part-form.get-screen-color";
        static final String MODELING_FLOAT_COLOR_GET_R = "cubism.editor-command.modeling.float-color.get-r";
        static final String MODELING_FLOAT_COLOR_GET_G = "cubism.editor-command.modeling.float-color.get-g";
        static final String MODELING_FLOAT_COLOR_GET_B = "cubism.editor-command.modeling.float-color.get-b";
        static final String MODELING_FLOAT_COLOR_SET_R = "cubism.editor-command.modeling.float-color.set-r";
        static final String MODELING_FLOAT_COLOR_SET_G = "cubism.editor-command.modeling.float-color.set-g";
        static final String MODELING_FLOAT_COLOR_SET_B = "cubism.editor-command.modeling.float-color.set-b";
        static final String MODELING_FLOAT_COLOR_SET_A = "cubism.editor-command.modeling.float-color.set-a";
        static final String MODELING_FLOAT_COLOR_CLAMP = "cubism.editor-command.modeling.float-color.clamp";
        static final String MODELING_PARAMETER_IS_NORMAL = "cubism.editor-command.modeling.parameter.is-normal";
        static final String MODELING_PARAMETER_IS_MORPH_TARGET =
                "cubism.editor-command.modeling.parameter.is-morph-target";
        static final String MODELING_CONTROLLABLE_MORPH_TARGET_SET =
                "cubism.editor-command.modeling.controllable.morph-target-set";
        static final String MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER =
                "cubism.editor-command.modeling.morph-target-set.list-for-parameter";
        static final String MODELING_MORPH_TARGET_KEY_VALUE = "cubism.editor-command.modeling.morph-target.key-value";
        static final String MODELING_MORPH_TARGET_KEYFORM_GUID =
                "cubism.editor-command.modeling.morph-target.keyform-guid";
        static final String MODELING_KEYFORM_GRID_FIND_KEYFORM =
                "cubism.editor-command.modeling.keyform-grid.find-keyform";
        static final String MODELING_KEYFORM_GRID_ADD_KEY = "cubism.editor-command.modeling.keyform-grid.add-key";
        static final String MODELING_MORPH_TARGET_UTILS_INSTANCE =
                "cubism.editor-command.modeling.morph-target-utils.instance";
        static final String MODELING_MORPH_TARGET_UTILS_ADD_KEY =
                "cubism.editor-command.modeling.morph-target-utils.add-key";
        static final String MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST =
                "cubism.editor-command.modeling.morph-target-utils.active-list";
        static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT =
                "cubism.editor-command.modeling.controllable-handler.create-undo-grid-edit";
        static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT =
                "cubism.editor-command.modeling.controllable-handler.create-undo-morph-edit";
        static final String MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER =
                "cubism.editor-command.modeling.controllable-handler.change-target-deformer";
        static final String MODELING_DEFORMER_GUID_COMPANION = "cubism.editor-command.modeling.deformer-guid.companion";
        static final String MODELING_DEFORMER_GUID_ROOT = "cubism.editor-command.modeling.deformer-guid.root";
        static final String MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID =
                "cubism.editor-command.modeling.drawable-source.target-deformer-guid";
        static final String MODELING_ART_MESH_SOURCE_INDICES = "cubism.editor-command.modeling.art-mesh-source.indices";
        static final String MODELING_MODEL_GET_ART_MESH = "cubism.editor-command.modeling.model.get-art-mesh";
        static final String MODELING_MODEL_GET_ART_PATH = "cubism.editor-command.modeling.model.get-art-path";
        static final String MODELING_MODEL_PARAMETER_SET = "cubism.editor-command.modeling.model.parameter-set";
        static final String MODELING_PARAMETER_SET_DEEP_COPY = "cubism.editor-command.modeling.parameter-set.deep-copy";
        static final String MODELING_PARAMETER_SET_SET_DEFAULT_VALUES =
                "cubism.editor-command.modeling.parameter-set.set-default-values";
        static final String MODELING_PARAMETER_SET_SET_VALUE = "cubism.editor-command.modeling.parameter-set.set-value";
        static final String MODELING_PARAMETER_SET_SET_VALUES_BY_ID =
                "cubism.editor-command.modeling.parameter-set.set-values-by-id";
        static final String MODELING_ART_MESH_ALL_POINT_REF_EX =
                "cubism.editor-command.modeling.art-mesh.all-point-ref-ex";
        static final String MODELING_MESH_POINT_REF_EX_POS = "cubism.editor-command.modeling.mesh-point-ref-ex.pos";
        static final String MODELING_ART_PATH_ALL_POINT_REF_EX =
                "cubism.editor-command.modeling.art-path.all-point-ref-ex";
        static final String MODELING_ART_PATH_POINT_REF_EX_POS =
                "cubism.editor-command.modeling.art-path-point-ref-ex.pos";
        static final String MODELING_ART_PATH_SOURCE_SELECTION =
                "cubism.editor-command.modeling.art-path-source.selection";
        static final String MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR =
                "cubism.editor-command.modeling.controllable-selection.point-selector";
        static final String MODELING_POINT_SELECTOR_SELECTED_POINTS =
                "cubism.editor-command.modeling.point-selector.selected-points";
        static final String MODELING_ART_PATH_FORM_ALL_POINT_REF =
                "cubism.editor-command.modeling.art-path-form.all-point-ref";
        static final String MODELING_ART_PATH_POINT_REF_SOURCE_POINT =
                "cubism.editor-command.modeling.art-path-point-ref.source-point";
        static final String MODELING_ART_PATH_POINT_CURVE_POSITION =
                "cubism.editor-command.modeling.art-path-point.curve-position";
        static final String MODELING_SPLINE_CURVE_POINT_SET_POINT =
                "cubism.editor-command.modeling.spline-curve-point.set-point";
        static final String MODELING_GVECTOR2_GET_X = "cubism.editor-command.modeling.gvector2.get-x";
        static final String MODELING_GVECTOR2_GET_Y = "cubism.editor-command.modeling.gvector2.get-y";
        static final String MODELING_MESH_PROJECTOR_CTOR = "cubism.editor-command.modeling.mesh-projector.ctor";
        static final String MODELING_MESH_PROJECTOR_TRANSFORM_POINTS =
                "cubism.editor-command.modeling.mesh-projector.transform-points";
        static final String MODELING_VIEW_UPDATER_INSTANCE = "cubism.editor-command.modeling.view-updater.instance";
        static final String MODELING_VIEW_UPDATER_UPDATE_MODEL =
                "cubism.editor-command.modeling.view-updater.update-model";
        static final String MODELING_MODEL_UPDATE_CONTEXT_CTOR =
                "cubism.editor-command.modeling.model-update-context.ctor";
        static final String MODELING_AUTO_BLEND_SETTING_TARGET_KEY_GROUP =
                "cubism.editor-command.modeling.auto-blend.setting.target-key-group";
        static final String MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_LEFT =
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left";
        static final String MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_TOP_RIGHT =
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right";
        static final String MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_LEFT =
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left";
        static final String MODELING_AUTO_BLEND_TARGET_KEY_GROUP_SET_BOTTOM_RIGHT =
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right";
        static final String MODELING_REFLECTION_INSTANCE = "cubism.editor-command.modeling.reflection.instance";
        static final String MODELING_REFLECTION_REFLECT_DATA_CTOR =
                "cubism.editor-command.modeling.reflection.reflect-data.ctor";
        static final String MODELING_REFLECTION_SETTING_CTOR = "cubism.editor-command.modeling.reflection.setting.ctor";
        static final String MODELING_REFLECTION_SETTING_MAIN_SETTING =
                "cubism.editor-command.modeling.reflection.setting.main-setting";
        static final String MODELING_REFLECTION_SETTING_OPTION_SETTING =
                "cubism.editor-command.modeling.reflection.setting.option-setting";
        static final String MODELING_REFLECTION_OPTION_SETTING_SET_SKIP_SETUP_CULLING =
                "cubism.editor-command.modeling.reflection.option-setting.set-skip-setup-culling";
        static final String MODELING_REFLECTION_OPTION_SETTING_SET_REFLECT_ROT_DEFORMER_POSITION =
                "cubism.editor-command.modeling.reflection.option-setting.set-reflect-rot-deformer-position";
        static final String MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_H =
                "cubism.editor-command.modeling.reflection.main-setting.set-reflect-h";
        static final String MODELING_REFLECTION_MAIN_SETTING_SET_REFLECT_V =
                "cubism.editor-command.modeling.reflection.main-setting.set-reflect-v";
        static final String MODELING_REFLECTION_MAIN_SETTING_PARAMS =
                "cubism.editor-command.modeling.reflection.main-setting.params";
        static final String MODELING_REFLECTION_PARAM_SELECTOR_SELECTED =
                "cubism.editor-command.modeling.reflection.param-selector.selected";
        static final String MODELING_REFLECTION_APPLY = "cubism.editor-command.modeling.reflection.apply";
        static final String MODELING_CONTROLLABLE_GUID = "cubism.editor-command.modeling.controllable.guid";
        static final String MODELING_WARP_DEFORMER_CTOR = "cubism.editor-command.modeling.warp-deformer.ctor";
        static final String MODELING_CONTROLLABLE_SET_LOCAL_NAME =
                "cubism.editor-command.modeling.controllable.set-local-name";
        static final String MODELING_CONTROLLABLE_GET_LOCAL_NAME =
                "cubism.editor-command.modeling.controllable.get-local-name";
        static final String MODELING_CONTROLLABLE_IS_VISIBLE = "cubism.editor-command.modeling.controllable.is-visible";
        static final String MODELING_CONTROLLABLE_SET_TARGET_DEFORMER_GUID =
                "cubism.editor-command.modeling.controllable.set-target-deformer-guid";
        static final String MODELING_CONTROLLABLE_GET_TARGET_DEFORMER_GUID =
                "cubism.editor-command.modeling.controllable.get-target-deformer-guid";
        static final String MODELING_MODEL_SOURCE_ADD_CONTROLLABLE =
                "cubism.editor-command.modeling.model-source.add-controllable";
        static final String MODELING_MODEL_SOURCE_ALL_DEFORMERS =
                "cubism.editor-command.modeling.model-source.all-deformers";
        static final String MODELING_MODEL_SOURCE_UPDATE_INSTANCES =
                "cubism.editor-command.modeling.model-source.update-instances";
        static final String MODELING_ROTATION_DEFORMER_SOURCE_CLASS =
                "cubism.editor-command.modeling.rotation-deformer-source.class";
        static final String MODELING_DEFORMER_SOURCE_GUID = "cubism.editor-command.modeling.deformer-source.guid";
        static final String MODELING_MODEL_GET_ROTATION_DEFORMER =
                "cubism.editor-command.modeling.model.get-rotation-deformer";
        static final String MODELING_DRAWABLE_SOURCE_CLASS = "cubism.editor-command.modeling.drawable-source.class";
        static final String MODELING_ART_PATH_SOURCE_CLASS = "cubism.editor-command.modeling.art-path-source.class";
        static final String MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS =
                "cubism.editor-command.modeling.parameter-controllable-source.class";
        static final String MODELING_ART_MESH_SOURCE_CLASS = "cubism.editor-command.modeling.art-mesh-source.class";
        static final String MODELING_CONTROLLABLE_ID = "cubism.editor-command.modeling.controllable.id";
        static final String MODELING_CONTROLLABLE_KEYFORM = "cubism.editor-command.modeling.controllable.keyform";
        static final String MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID =
                "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid";
        static final String MODELING_KEYFORM_ON_GRID_ACCESS_KEY =
                "cubism.editor-command.modeling.keyform-on-grid.access-key";
        static final String MODELING_KEYFORM_ON_GRID_FORM_GUID =
                "cubism.editor-command.modeling.keyform-on-grid.form-guid";
        static final String MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS =
                "cubism.editor-command.modeling.keyform-grid-access-key.keys";
        static final String MODELING_KEY_ON_PARAMETER_GUID = "cubism.editor-command.modeling.key-on-parameter.guid";
        static final String MODELING_KEY_ON_PARAMETER_VALUE = "cubism.editor-command.modeling.key-on-parameter.value";
        static final String MODELING_PARAMETER_MIN_VALUE = "cubism.editor-command.modeling.parameter.min-value";
        static final String MODELING_PARAMETER_MAX_VALUE = "cubism.editor-command.modeling.parameter.max-value";
        static final String MODELING_PARAMETER_DEFAULT_VALUE = "cubism.editor-command.modeling.parameter.default-value";
        static final String MODELING_ART_MESH_CLASS = "cubism.editor-command.modeling.art-mesh.class";
        static final String MODELING_ART_MESH_FORM_GET_POSITIONS =
                "cubism.editor-command.modeling.art-mesh-form.get-positions";
        static final String MODELING_ART_MESH_FORM_SET_POSITIONS =
                "cubism.editor-command.modeling.art-mesh-form.set-positions";
        static final String MODELING_MODEL_SOURCE_ALL_ART_MESHES =
                "cubism.editor-command.modeling.model-source.all-art-meshes";
        static final String MODELING_CONTROLLABLE_GET_EXTENSIONS =
                "cubism.editor-command.modeling.controllable.get-extensions";
        static final String MODELING_CONTROLLABLE_ADD_EXTENSION =
                "cubism.editor-command.modeling.controllable.add-extension";
        static final String MODELING_MESH_GENERATOR_CLASS = "cubism.editor-command.modeling.mesh-generator.class";
        static final String MODELING_MESH_GENERATOR_CTOR = "cubism.editor-command.modeling.mesh-generator.ctor";
        static final String MODELING_UI_EVENT_UPDATED_DIRECTLY =
                "cubism.editor-command.modeling.ui-event.updated-directly";
        static final String MODELING_EDIT_MODE_MESH_EDITOR_CLASS =
                "cubism.editor-command.modeling.edit-mode.mesh-editor.class";
        static final String MODELING_EDIT_MODE_MESH_EDITOR_EDIT_DATA_LIST =
                "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-list";
        static final String MODELING_EDIT_MODE_MESH_EDITOR_EDIT_DATA_ART_MESH =
                "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-art-mesh";
        static final String MODELING_EDIT_MODE_MESH_EDITOR_UNDO_MANAGER =
                "cubism.editor-command.modeling.edit-mode.mesh-editor.undo-manager";
        static final String MODELING_EDIT_MODE_BASE_BEGIN_EDIT =
                "cubism.editor-command.modeling.edit-mode.base.begin-edit";
        static final String MODELING_EDIT_MODE_BASE_END_EDIT = "cubism.editor-command.modeling.edit-mode.base.end-edit";

        static final String ANIMATION_COMPANION = "cubism.editor-command.animation.companion";
        static final String ANIMATION_CREATE = "cubism.editor-command.animation.create";
        static final String ANIMATION_SETUP = "cubism.editor-command.animation.setup";
        static final String ANIMATION_VERIFY = "cubism.editor-command.animation.verify";
        static final String ANIMATION_OPENER_INSTANCE = "cubism.editor-command.animation.opener-instance";
        static final String ANIMATION_OPEN_CONTENT = "cubism.editor-command.animation.open-content";
        static final String ANIMATION_SCENE_DOC_EDIT_MODE = "cubism.editor-command.animation.scene-doc.edit-mode";
        static final String ANIMATION_SCENE_DOC_SCENE_SOURCE = "cubism.editor-command.animation.scene-doc.scene-source";
        static final String ANIMATION_SCENE_DOC_MOVIE_INFO = "cubism.editor-command.animation.scene-doc.movie-info";
        static final String ANIMATION_SCENE_SOURCE_MOVIE_INFO =
                "cubism.editor-command.animation.scene-source.movie-info";
        static final String ANIMATION_SCENE_SOURCE_ALL_TRACKS =
                "cubism.editor-command.animation.scene-source.all-tracks";
        static final String ANIMATION_SCENE_EDIT_MODE_IS_EDITING =
                "cubism.editor-command.animation.scene-edit-mode.is-editing";
        static final String ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT =
                "cubism.editor-command.animation.scene-edit-mode.begin-edit";
        static final String ANIMATION_SCENE_EDIT_MODE_END_EDIT =
                "cubism.editor-command.animation.scene-edit-mode.end-edit";
        static final String ANIMATION_MOVIE_INFO_GET_FADE_IN = "cubism.editor-command.animation.movie-info.get-fade-in";
        static final String ANIMATION_MOVIE_INFO_SET_FADE_IN = "cubism.editor-command.animation.movie-info.set-fade-in";
        static final String ANIMATION_MOVIE_INFO_GET_FADE_OUT =
                "cubism.editor-command.animation.movie-info.get-fade-out";
        static final String ANIMATION_MOVIE_INFO_SET_FADE_OUT =
                "cubism.editor-command.animation.movie-info.set-fade-out";
        static final String ANIMATION_MODEL_TRACK_GET_LIPSYNC =
                "cubism.editor-command.animation.model-track.get-lipsync";
        static final String ANIMATION_MODEL_TRACK_SET_LIPSYNC =
                "cubism.editor-command.animation.model-track.set-lipsync";
        static final String ANIMATION_LIPSYNC_SET_INVERT = "cubism.editor-command.animation.lipsync.set-invert";
        static final String ANIMATION_LIPSYNC_SET_RELATIVE = "cubism.editor-command.animation.lipsync.set-relative";
        static final String ANIMATION_SCENE_DOC_MARK_DIRTY = "cubism.editor-command.animation.scene-doc.mark-dirty";
        static final String ANIMATION_TRACK_GET_NAME = "cubism.editor-command.animation.track.get-name";
        static final String ANIMATION_MODEL_TRACK_CLASS = "cubism.editor-command.animation.model-track.class";
        static final String ANIMATION_MODEL_TRACK_GET_KEY_PARAM =
                "cubism.editor-command.animation.model-track.get-key-param";
        static final String ANIMATION_EFFECT_GET_ATTR_LIST = "cubism.editor-command.animation.effect.get-attr-list";
        static final String ANIMATION_ATTR_GET_ID = "cubism.editor-command.animation.attr.get-id";
        static final String ANIMATION_ATTR_IS_EDITABLE = "cubism.editor-command.animation.attr.is-editable";
        static final String ANIMATION_ATTR_GET_OPTION_PARAM = "cubism.editor-command.animation.attr.get-option-param";
        static final String ANIMATION_ATTR_SET_OPTION_PARAM = "cubism.editor-command.animation.attr.set-option-param";
        static final String ANIMATION_ATTR_OPTION_KEY_FADE_IN_MSEC =
                "cubism.editor-command.animation.attr.option-key-fade-in-msec";
        static final String ANIMATION_ATTR_OPTION_KEY_FADE_OUT_MSEC =
                "cubism.editor-command.animation.attr.option-key-fade-out-msec";
        static final String ANIMATION_ID_VALUE = "cubism.editor-command.animation.id.value";
        static final String ANIMATION_CARRAY_LIST_CREATE = "cubism.editor-command.animation.carray-list.create";
        static final String ANIMATION_LIPSYNC_IS_INVERT = "cubism.editor-command.animation.lipsync.is-invert";
        static final String ANIMATION_LIPSYNC_IS_RELATIVE = "cubism.editor-command.animation.lipsync.is-relative";
        static final String ANIMATION_LIPSYNC_GET_EFFECT_PARAMETER_ATTR_IDS =
                "cubism.editor-command.animation.lipsync.get-effect-parameter-attr-ids";
        static final String ANIMATION_LIPSYNC_SET_EFFECT_PARAMETER_ATTR_IDS =
                "cubism.editor-command.animation.lipsync.set-effect-parameter-attr-ids";
        static final String ANIMATION_GROUP_UNDO_ADD_EDIT = "cubism.editor-command.animation.group-undo.add-edit";
        static final String ANIMATION_UNDO_FACTORY_INSTANCE = "cubism.editor-command.animation.undo-factory.instance";
        static final String ANIMATION_UNDO_FACTORY_CREATE = "cubism.editor-command.animation.undo-factory.create";
        static final String ANIMATION_SOUND_TRACK_CLASS = "cubism.editor-command.animation.sound-track.class";
        static final String ANIMATION_TRACK_GET_GUID = "cubism.editor-command.animation.track.get-guid";
        static final String ANIMATION_LIPSYNC_SYNC_TRACK_GUID =
                "cubism.editor-command.animation.lipsync.sync-track-guid";
        static final String ANIMATION_LIPSYNC_COMPANION = "cubism.editor-command.animation.lipsync.companion";
        static final String ANIMATION_LIPSYNC_ATTR_EFFECT_LEVEL =
                "cubism.editor-command.animation.lipsync.attr-effect-level";
        static final String ANIMATION_LIPSYNC_ATTR_BASE = "cubism.editor-command.animation.lipsync.attr-base";
        static final String ANIMATION_LIPSYNC_ATTR_SCALE = "cubism.editor-command.animation.lipsync.attr-scale";
        static final String ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL =
                "cubism.editor-command.animation.lipsync.attr-sound-level";
        static final String ANIMATION_EFFECT_GET_ATTR = "cubism.editor-command.animation.effect.get-attr";
        static final String ANIMATION_ATTR_GET_VALUE = "cubism.editor-command.animation.attr.get-value";
        static final String ANIMATION_ATTR_SET_VALUE_AUTO = "cubism.editor-command.animation.attr.set-value-auto";

        static final String EXPORT_VIEW_MODEL = "cubism.editor-command.export.view-model";
        static final String EXPORT_PARAMETER_SET = "cubism.editor-command.export.parameter-set";
        static final String EXPORT_COLOR_CTOR = "cubism.editor-command.export.color-ctor";
        static final String EXPORT_RENDER_IMAGE = "cubism.editor-command.export.render-image";
        static final String EXPORT_WRITE_IMAGE = "cubism.editor-command.export.write-image";
        static final String EXPORT_RENDER_PSD = "cubism.editor-command.export.render-psd";
        static final String EXPORT_WRITE_PSD = "cubism.editor-command.export.write-psd";

        static final String FILE_SCENE_DOCUMENT = "cubism.editor-command.file.scene-document";
        static final String FILE_SCENE_CONTENT = "cubism.editor-command.file.scene-content";
        static final String FILE_SAVE_SCENE = "cubism.editor-command.file.save-scene";
        static final String FILE_SAVE_MODEL = "cubism.editor-command.file.save-model";
        static final String FILE_OPEN_MODEL = "cubism.editor-command.file.open-model";
        static final String FILE_APP_INSTANCE = "cubism.editor-command.file.app-controller.instance";

        static final String EXTENDED_BLEND_SHAPE = "cubism.editor-command.extended.blend-shape";
        static final String EXTENDED_CONVERT_ID_MODEL = "cubism.editor-command.extended.convert-id-model";
        static final String EXTENDED_CONVERT_ID_MODEL_INSTANCE =
                "cubism.editor-command.extended.convert-id-model.instance";
        static final String EXTENDED_MAIN_FRAME_VIEW_CTRL = "cubism.editor-command.extended.main-frame.view-ctrl";
        static final String EXTENDED_VALIDATE_DEFORMER_DIALOG =
                "cubism.editor-command.extended.validate-deformer-dialog";
        static final String EXTENDED_VALIDATE_PARAMETER_MAPPING_DIALOG =
                "cubism.editor-command.extended.validate-parameter-mapping-dialog";
        static final String EXTENDED_TEXTURE_ATLAS_GET_NAME = "cubism.editor-command.extended.texture-atlas.get-name";
        static final String EXTENDED_TEXTURE_ATLAS_SET_NAME = "cubism.editor-command.extended.texture-atlas.set-name";
        static final String EXTENDED_TEXTURE_ATLAS_GET_WIDTH = "cubism.editor-command.extended.texture-atlas.get-width";
        static final String EXTENDED_TEXTURE_ATLAS_SET_WIDTH = "cubism.editor-command.extended.texture-atlas.set-width";
        static final String EXTENDED_TEXTURE_ATLAS_GET_HEIGHT =
                "cubism.editor-command.extended.texture-atlas.get-height";
        static final String EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER =
                "cubism.editor-command.extended.model-source.get-texture-manager";
        static final String EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES =
                "cubism.editor-command.extended.texture-manager.get-texture-atlases";
        static final String EXTENDED_TEXTURE_ATLAS_CLASS = "cubism.editor-command.extended.texture-atlas.class";
        static final String EXTENDED_WARP_DEFORMER_CLASS = "cubism.editor-command.extended.warp-deformer.class";
        static final String EXTENDED_YURE_DEFORM_CONFIG_CTOR = "cubism.editor-command.extended.yure-deform-config.ctor";
        static final String EXTENDED_YURE_ROOT_DIRECTION_VALUE_OF =
                "cubism.editor-command.extended.yure-root-direction.value-of";
        static final String EXTENDED_AUTO_YURE_CONFIG_CTOR = "cubism.editor-command.extended.auto-yure-config.ctor";
        static final String EXTENDED_AUTO_YURE_CONFIG_IS_SYNC_LEFT_RIGHT =
                "cubism.editor-command.extended.auto-yure-config.is-sync-left-right";
        static final String EXTENDED_AUTO_YURE_CONFIG_GET_ROOT_DIRECTION =
                "cubism.editor-command.extended.auto-yure-config.get-root-direction";
        static final String EXTENDED_AUTO_YURE_CONFIG_IS_FLIP =
                "cubism.editor-command.extended.auto-yure-config.is-flip";
        static final String EXTENDED_AUTO_YURE_EXTENSION_CLASS =
                "cubism.editor-command.extended.auto-yure-extension.class";
        static final String EXTENDED_AUTO_YURE_EXTENSION_CTOR =
                "cubism.editor-command.extended.auto-yure-extension.ctor";
        static final String EXTENDED_AUTO_YURE_EXTENSION_ADD_CONFIG =
                "cubism.editor-command.extended.auto-yure-extension.add-config";
        static final String EXTENDED_AUTO_YURE_EXTENSION_GET_CONFIG =
                "cubism.editor-command.extended.auto-yure-extension.get-config";
        static final String EXTENDED_CONTROLLABLE_GET_EXTENSIONS =
                "cubism.editor-command.extended.controllable.get-extensions";
        static final String EXTENDED_CONTROLLABLE_ADD_EXTENSION =
                "cubism.editor-command.extended.controllable.add-extension";
        static final String EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES =
                "cubism.editor-command.extended.model-source.update-instances";
        static final String EXTENDED_TEXTURE_ATLAS_SET_HEIGHT =
                "cubism.editor-command.extended.texture-atlas.set-height";
        static final String EXTENDED_PARAMETER_GET_NAME = "cubism.editor-command.extended.parameter.get-name";
        static final String EXTENDED_PARAMETER_SET_NAME = "cubism.editor-command.extended.parameter.set-name";
        static final String EXTENDED_PARAMETER_GET_MIN = "cubism.editor-command.extended.parameter.get-min";
        static final String EXTENDED_PARAMETER_SET_MIN = "cubism.editor-command.extended.parameter.set-min";
        static final String EXTENDED_PARAMETER_GET_DEFAULT = "cubism.editor-command.extended.parameter.get-default";
        static final String EXTENDED_PARAMETER_SET_DEFAULT = "cubism.editor-command.extended.parameter.set-default";
        static final String EXTENDED_PARAMETER_GET_MAX = "cubism.editor-command.extended.parameter.get-max";
        static final String EXTENDED_PARAMETER_SET_MAX = "cubism.editor-command.extended.parameter.set-max";
        static final String EXTENDED_PARAMETER_IS_REPEAT = "cubism.editor-command.extended.parameter.is-repeat";
        static final String EXTENDED_PARAMETER_SET_REPEAT = "cubism.editor-command.extended.parameter.set-repeat";
        static final String EXTENDED_PARAMETER_GET_DECIMAL_PLACES =
                "cubism.editor-command.extended.parameter.get-decimal-places";
        static final String EXTENDED_PARAMETER_SET_DECIMAL_PLACES =
                "cubism.editor-command.extended.parameter.set-decimal-places";
        static final String EXTENDED_PARAMETER_GET_DESCRIPTION =
                "cubism.editor-command.extended.parameter.get-description";
        static final String EXTENDED_PARAMETER_SET_DESCRIPTION =
                "cubism.editor-command.extended.parameter.set-description";
        static final String EXTENDED_PARAMETER_GET_ID = "cubism.editor-command.extended.parameter.get-id";
        static final String EXTENDED_PARAMETER_GET_GUID = "cubism.editor-command.extended.parameter.get-guid";
        static final String EXTENDED_ID_GET_ID_STRING = "cubism.editor-command.extended.id.get-id-string";
        static final String EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET =
                "cubism.editor-command.extended.model-source.get-parameter-group-set";
        static final String EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS =
                "cubism.editor-command.extended.parameter-group-set.get-groups";
        static final String EXTENDED_PARAMETER_GROUP_GET_ID = "cubism.editor-command.extended.parameter-group.get-id";
        static final String EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS =
                "cubism.editor-command.extended.parameter-controllable-source.class";
        static final String EXTENDED_PARAMETER_CONTROLLABLE_GET_MORPH_TARGET_SET =
                "cubism.editor-command.extended.parameter-controllable-source.get-morph-target-set";
        static final String EXTENDED_MORPH_TARGET_SET_GET_CONSTRAINT_SET =
                "cubism.editor-command.extended.morph-target-set.get-constraint-set";
        static final String EXTENDED_MORPH_CONSTRAINT_TRY_ADD =
                "cubism.editor-command.extended.morph-constraint-set.try-add";
        static final String EXTENDED_MORPH_CONSTRAINT_FIND = "cubism.editor-command.extended.morph-constraint-set.find";
        static final String EXTENDED_MORPH_CONSTRAINT_REMOVE =
                "cubism.editor-command.extended.morph-constraint-set.remove";
        static final String EXTENDED_PARAMETER_GROUP_GET_NAME =
                "cubism.editor-command.extended.parameter-group.get-name";
        static final String EXTENDED_PARAMETER_GROUP_SET_NAME =
                "cubism.editor-command.extended.parameter-group.set-name";
        static final String EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION =
                "cubism.editor-command.extended.parameter-group.get-description";
        static final String EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION =
                "cubism.editor-command.extended.parameter-group.set-description";
        static final String EXTENDED_MORPH_CONSTRAINT_CLEAR =
                "cubism.editor-command.extended.morph-constraint-set.clear";
        static final String EXTENDED_MODEL_SOURCE_GET_VIEWER_SETTING =
                "cubism.editor-command.extended.model-source.get-viewer-setting";
        static final String EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS =
                "cubism.editor-command.extended.model-source.get-all-parameters";
        static final String EXTENDED_VIEWER_SETTING_REORGANIZE =
                "cubism.editor-command.extended.viewer-setting.reorganize";
        static final String EXTENDED_VIEWER_SETTING_GET_TRACK_CURSOR_SETTINGS =
                "cubism.editor-command.extended.viewer-setting.get-track-cursor-settings";
        static final String EXTENDED_TRACK_CURSOR_SETTING_GET_GUID =
                "cubism.editor-command.extended.track-cursor-setting.get-guid";
        static final String EXTENDED_TRACK_CURSOR_SETTING_GET_VALUE =
                "cubism.editor-command.extended.track-cursor-setting.get-value";
        static final String EXTENDED_TRACK_CURSOR_SETTING_GET_WEIGHT =
                "cubism.editor-command.extended.track-cursor-setting.get-weight";
        static final String EXTENDED_APP_SETTING_INSTANCE = "cubism.editor-command.extended.app-setting.instance";
        static final String EXTENDED_APP_SETTING_ANIMATION = "cubism.editor-command.extended.app-setting.animation";
        static final String EXTENDED_ANIMATION_PARAMETER_BOOKMARK =
                "cubism.editor-command.extended.animation-setting.parameter-bookmark";
        static final String EXTENDED_BOOKMARK_GET_WINDOW_POSITION_RECALL =
                "cubism.editor-command.extended.bookmark.get-window-position-recall";
        static final String EXTENDED_BOOKMARK_SET_WINDOW_POSITION_RECALL =
                "cubism.editor-command.extended.bookmark.set-window-position-recall";
        static final String EXTENDED_BOOKMARK_GET_DEFAULT_LOCK_PIN =
                "cubism.editor-command.extended.bookmark.get-default-lock-pin";
        static final String EXTENDED_BOOKMARK_SET_DEFAULT_LOCK_PIN =
                "cubism.editor-command.extended.bookmark.set-default-lock-pin";
        static final String EXTENDED_BOOKMARK_GET_LABEL_COPY_WITH_TRACK =
                "cubism.editor-command.extended.bookmark.get-label-copy-with-track";
        static final String EXTENDED_BOOKMARK_SET_LABEL_COPY_WITH_TRACK =
                "cubism.editor-command.extended.bookmark.set-label-copy-with-track";
        static final String EXTENDED_BOOKMARK_GET_WINDOW_OPACITY =
                "cubism.editor-command.extended.bookmark.get-window-opacity";
        static final String EXTENDED_BOOKMARK_SET_WINDOW_OPACITY =
                "cubism.editor-command.extended.bookmark.set-window-opacity";
        static final String EXTENDED_BOOKMARK_GET_LABEL_OPACITY =
                "cubism.editor-command.extended.bookmark.get-label-opacity";
        static final String EXTENDED_BOOKMARK_SET_LABEL_OPACITY =
                "cubism.editor-command.extended.bookmark.set-label-opacity";
        static final String EXTENDED_BOOKMARK_GET_LABEL_SIZE_EFFECT =
                "cubism.editor-command.extended.bookmark.get-label-size-effect";
        static final String EXTENDED_BOOKMARK_SET_LABEL_SIZE_EFFECT =
                "cubism.editor-command.extended.bookmark.set-label-size-effect";
        static final String EXTENDED_BOOKMARK_GET_HIDE_LABEL = "cubism.editor-command.extended.bookmark.get-hide-label";
        static final String EXTENDED_BOOKMARK_SET_HIDE_LABEL = "cubism.editor-command.extended.bookmark.set-hide-label";
        static final String EXTENDED_MODELING_STATISTICS_SET_AUTO_UPDATE =
                "cubism.editor-command.extended.modeling-statistics.set-auto-update";
        static final String EXTENDED_AUTO_YURE_CONFIG = "cubism.editor-command.extended.auto-yure-config";
        static final String EXTENDED_MULTI_PASTE_INSTANCE = "cubism.editor-command.extended.multi-paste-shape.instance";
        static final String EXTENDED_MULTI_PASTE_GET_ENABLED =
                "cubism.editor-command.extended.multi-paste-shape.get-enabled";
        static final String EXTENDED_MULTI_PASTE_SET_ENABLED =
                "cubism.editor-command.extended.multi-paste-shape.set-enabled";
        static final String EXTENDED_PASTE_BLEND_V50_SETTING_CLASS =
                "cubism.editor-command.extended.paste-blend.v50.setting-class";
        static final String EXTENDED_PASTE_BLEND_V50_SETTING_CTOR =
                "cubism.editor-command.extended.paste-blend.v50.setting-ctor";
        static final String EXTENDED_PASTE_BLEND_V50_SETTING_LOAD =
                "cubism.editor-command.extended.paste-blend.v50.setting-load";
        static final String EXTENDED_PASTE_BLEND_V50_SETTING_SAVE =
                "cubism.editor-command.extended.paste-blend.v50.setting-save";
        static final String EXTENDED_PASTE_BLEND_V50_GET_BLEND_SETTING =
                "cubism.editor-command.extended.paste-blend.v50.get-blend-setting";
        static final String EXTENDED_PASTE_BLEND_V50_GET_WEIGHT100 =
                "cubism.editor-command.extended.paste-blend.v50.get-weight100";
        static final String EXTENDED_PASTE_BLEND_V50_SET_WEIGHT100 =
                "cubism.editor-command.extended.paste-blend.v50.set-weight100";
        static final String EXTENDED_PASTE_BLEND_V52_MANAGER_INSTANCE =
                "cubism.editor-command.extended.paste-blend.v52.manager-instance";
        static final String EXTENDED_PASTE_BLEND_V52_MANAGER_GET_DATA =
                "cubism.editor-command.extended.paste-blend.v52.manager-get-data";
        static final String EXTENDED_PASTE_BLEND_V52_DATA_GET_WEIGHT =
                "cubism.editor-command.extended.paste-blend.v52.data-get-weight";
        static final String EXTENDED_PASTE_BLEND_V52_DATA_SET_WEIGHT =
                "cubism.editor-command.extended.paste-blend.v52.data-set-weight";
        static final String EXTENDED_PASTE_BLEND_V52_DATA_GET_OVERWRITE =
                "cubism.editor-command.extended.paste-blend.v52.data-get-overwrite";
        static final String EXTENDED_PASTE_BLEND_V52_DATA_SET_OVERWRITE =
                "cubism.editor-command.extended.paste-blend.v52.data-set-overwrite";
        static final String EXTENDED_PASTE_BLEND_V52_STATE_FIELD =
                "cubism.editor-command.extended.paste-blend.v52.state-field";
        static final String EXTENDED_PASTE_BLEND_V52_STATE_GET_WEIGHT =
                "cubism.editor-command.extended.paste-blend.v52.state-get-weight";
        static final String EXTENDED_PASTE_BLEND_V52_STATE_SET_WEIGHT =
                "cubism.editor-command.extended.paste-blend.v52.state-set-weight";
        static final String EXTENDED_PASTE_BLEND_V52_STATE_GET_FLAG =
                "cubism.editor-command.extended.paste-blend.v52.state-get-flag";
        static final String EXTENDED_PASTE_BLEND_V52_STATE_SET_FLAG =
                "cubism.editor-command.extended.paste-blend.v52.state-set-flag";
        static final String EXTENDED_CONTROLLABLE_GET_ID = "cubism.editor-command.extended.controllable.get-id";
        static final String EXTENDED_ID_CONVERTER_ENGINE_INSTANCE =
                "cubism.editor-command.extended.id-converter.engine.instance";
        static final String EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_21 =
                "cubism.editor-command.extended.id-converter.engine.convert-to-21";
        static final String EXTENDED_ID_CONVERTER_ENGINE_CONVERT_TO_30 =
                "cubism.editor-command.extended.id-converter.engine.convert-to-30";
        static final String EXTENDED_MODEL_SOURCE_GET_ALL_PARTS =
                "cubism.editor-command.extended.model-source.get-all-parts";
        static final String EXTENDED_MODEL_SOURCE_GET_ALL_DEFORMERS =
                "cubism.editor-command.extended.model-source.get-all-deformers";
        static final String EXTENDED_MODEL_SOURCE_GET_ALL_ART_MESHES =
                "cubism.editor-command.extended.model-source.get-all-art-meshes";
        static final String EXTENDED_MODEL_SOURCE_GET_ALL_ART_PATHS =
                "cubism.editor-command.extended.model-source.get-all-art-paths";
        static final String EXTENDED_MODEL_SOURCE_GET_HANDLER =
                "cubism.editor-command.extended.model-source.get-handler";
        static final String EXTENDED_MODEL_HANDLER_CREATE_UNIQUE_ID =
                "cubism.editor-command.extended.model-handler.create-unique-id";
        static final String EXTENDED_ID_MAP_CTOR = "cubism.editor-command.extended.id-map.ctor";
        static final String EXTENDED_ID_MAP_REGISTER = "cubism.editor-command.extended.id-map.register";
        static final String EXTENDED_PARAMETER_SET_ID = "cubism.editor-command.extended.parameter.set-id";
        static final String EXTENDED_PARAMETER_ID_CTOR = "cubism.editor-command.extended.parameter-id.ctor";
        static final String EXTENDED_PART_GET_ID = "cubism.editor-command.extended.part.get-id";
        static final String EXTENDED_PART_SET_ID = "cubism.editor-command.extended.part.set-id";
        static final String EXTENDED_PART_ID_CTOR = "cubism.editor-command.extended.part-id.ctor";
        static final String EXTENDED_DEFORMER_GET_ID = "cubism.editor-command.extended.deformer.get-id";
        static final String EXTENDED_DEFORMER_SET_ID = "cubism.editor-command.extended.deformer.set-id";
        static final String EXTENDED_DEFORMER_ID_CTOR = "cubism.editor-command.extended.deformer-id.ctor";
        static final String EXTENDED_DRAWABLE_GET_ID = "cubism.editor-command.extended.drawable.get-id";
        static final String EXTENDED_DRAWABLE_SET_ID = "cubism.editor-command.extended.drawable.set-id";
        static final String EXTENDED_DRAWABLE_ID_CTOR = "cubism.editor-command.extended.drawable-id.ctor";
        static final String EXTENDED_PARAMETER_GROUP_SET_ID = "cubism.editor-command.extended.parameter-group.set-id";
        static final String EXTENDED_PARAMETER_GROUP_ID_CTOR = "cubism.editor-command.extended.parameter-group-id.ctor";
        static final String EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK =
                "cubism.editor-command.extended.view-context.get-complete-pack";
        static final String EXTENDED_COMPLETE_PACK_GET_UPDATE_MANAGER =
                "cubism.editor-command.extended.complete-pack.get-update-manager";
        static final String EXTENDED_UPDATE_MANAGER_UPDATE_PART =
                "cubism.editor-command.extended.update-manager.update-part";
        static final String EXTENDED_UPDATE_MANAGER_UPDATE_DEFORMER =
                "cubism.editor-command.extended.update-manager.update-deformer";
        static final String EXTENDED_UPDATE_MANAGER_UPDATE_PARAMETER =
                "cubism.editor-command.extended.update-manager.update-parameter";
        static final String EXTENDED_APP_CTRL_SHOW_VIEWER = "cubism.editor-command.extended.app-ctrl.show-viewer";
        static final String EXTENDED_VIEW_CONTEXT_FORM_ANIMATION_VIEW =
                "cubism.editor-command.extended.view-context.form-animation-view";
        static final String EXTENDED_CONTROLLABLE_GET_GUID = "cubism.editor-command.extended.controllable.get-guid";
        static final String EXTENDED_MODEL_GET_OBJECT = "cubism.editor-command.extended.model.get-object";
        static final String EXTENDED_CONTROLLABLE_INSTANCE_GET_CURRENT_KEYFORM =
                "cubism.editor-command.extended.controllable-instance.get-current-keyform";
        static final String EXTENDED_CONTROLLABLE_INSTANCE_GET_CALCULATED_FORM =
                "cubism.editor-command.extended.controllable-instance.get-calculated-form";
        static final String EXTENDED_FORM_INTERPOLATE = "cubism.editor-command.extended.form.interpolate";
        static final String EXTENDED_FORM_GET_ALL_POINT_REF = "cubism.editor-command.extended.form.get-all-point-ref";
        static final String EXTENDED_POINT_REF_GET_POS = "cubism.editor-command.extended.point-ref.get-pos";
        static final String EXTENDED_POINT_REF_MOVE_TO_ON_LOCAL =
                "cubism.editor-command.extended.point-ref.move-to-on-local";
        static final String EXTENDED_VECTOR2_GET_X = "cubism.editor-command.extended.vector2.get-x";
        static final String EXTENDED_VECTOR2_GET_Y = "cubism.editor-command.extended.vector2.get-y";
        static final String EXTENDED_VECTOR2_CTOR = "cubism.editor-command.extended.vector2.ctor";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_CLASS =
                "cubism.editor-command.extended.rotation-deformer-form.class";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_X =
                "cubism.editor-command.extended.rotation-deformer-form.get-origin-x";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_X =
                "cubism.editor-command.extended.rotation-deformer-form.set-origin-x";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_GET_ORIGIN_Y =
                "cubism.editor-command.extended.rotation-deformer-form.get-origin-y";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_SET_ORIGIN_Y =
                "cubism.editor-command.extended.rotation-deformer-form.set-origin-y";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_GET_ANGLE =
                "cubism.editor-command.extended.rotation-deformer-form.get-angle";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_SET_ANGLE =
                "cubism.editor-command.extended.rotation-deformer-form.set-angle";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_GET_SCALE =
                "cubism.editor-command.extended.rotation-deformer-form.get-scale";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_SET_SCALE =
                "cubism.editor-command.extended.rotation-deformer-form.set-scale";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_X =
                "cubism.editor-command.extended.rotation-deformer-form.is-reflect-x";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_X =
                "cubism.editor-command.extended.rotation-deformer-form.set-reflect-x";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_IS_REFLECT_Y =
                "cubism.editor-command.extended.rotation-deformer-form.is-reflect-y";
        static final String EXTENDED_ROTATION_DEFORMER_FORM_SET_REFLECT_Y =
                "cubism.editor-command.extended.rotation-deformer-form.set-reflect-y";
        static final String EXTENDED_DRAWABLE_FORM_CLASS = "cubism.editor-command.extended.drawable-form.class";
        static final String EXTENDED_DRAWABLE_FORM_GET_DRAW_ORDER =
                "cubism.editor-command.extended.drawable-form.get-draw-order";
        static final String EXTENDED_DRAWABLE_FORM_SET_DRAW_ORDER =
                "cubism.editor-command.extended.drawable-form.set-draw-order";
        static final String EXTENDED_DRAWABLE_FORM_GET_OPACITY =
                "cubism.editor-command.extended.drawable-form.get-opacity";
        static final String EXTENDED_DRAWABLE_FORM_SET_OPACITY =
                "cubism.editor-command.extended.drawable-form.set-opacity";
        static final String EXTENDED_DRAWABLE_FORM_GET_MULTIPLY_COLOR =
                "cubism.editor-command.extended.drawable-form.get-multiply-color";
        static final String EXTENDED_DRAWABLE_FORM_SET_MULTIPLY_COLOR =
                "cubism.editor-command.extended.drawable-form.set-multiply-color";
        static final String EXTENDED_DRAWABLE_FORM_GET_SCREEN_COLOR =
                "cubism.editor-command.extended.drawable-form.get-screen-color";
        static final String EXTENDED_DRAWABLE_FORM_SET_SCREEN_COLOR =
                "cubism.editor-command.extended.drawable-form.set-screen-color";
        static final String EXTENDED_DEFORMER_FORM_CLASS = "cubism.editor-command.extended.deformer-form.class";
        static final String EXTENDED_DEFORMER_FORM_GET_OPACITY =
                "cubism.editor-command.extended.deformer-form.get-opacity";
        static final String EXTENDED_DEFORMER_FORM_SET_OPACITY =
                "cubism.editor-command.extended.deformer-form.set-opacity";
        static final String EXTENDED_DEFORMER_FORM_GET_MULTIPLY_COLOR =
                "cubism.editor-command.extended.deformer-form.get-multiply-color";
        static final String EXTENDED_DEFORMER_FORM_SET_MULTIPLY_COLOR =
                "cubism.editor-command.extended.deformer-form.set-multiply-color";
        static final String EXTENDED_DEFORMER_FORM_GET_SCREEN_COLOR =
                "cubism.editor-command.extended.deformer-form.get-screen-color";
        static final String EXTENDED_DEFORMER_FORM_SET_SCREEN_COLOR =
                "cubism.editor-command.extended.deformer-form.set-screen-color";
        static final String EXTENDED_GLUE_FORM_CLASS = "cubism.editor-command.extended.glue-form.class";
        static final String EXTENDED_GLUE_FORM_GET_INTENSITY = "cubism.editor-command.extended.glue-form.get-intensity";
        static final String EXTENDED_GLUE_FORM_SET_INTENSITY = "cubism.editor-command.extended.glue-form.set-intensity";
        static final String EXTENDED_FLOAT_COLOR_GET_R = "cubism.editor-command.extended.float-color.get-r";
        static final String EXTENDED_FLOAT_COLOR_GET_G = "cubism.editor-command.extended.float-color.get-g";
        static final String EXTENDED_FLOAT_COLOR_GET_B = "cubism.editor-command.extended.float-color.get-b";
        static final String EXTENDED_FLOAT_COLOR_GET_A = "cubism.editor-command.extended.float-color.get-a";
        static final String EXTENDED_FLOAT_COLOR_SET_RGBA = "cubism.editor-command.extended.float-color.set-rgba";
        static final String EXTENDED_COMPLETE_PACK_GET_CLIPBOARD =
                "cubism.editor-command.extended.complete-pack.get-clipboard";
        static final String EXTENDED_CLIPBOARD_TRANSFERABLE_CLASS =
                "cubism.editor-command.extended.clipboard-transferable.class";
        static final String EXTENDED_CLIPBOARD_TRANSFERABLE_GET_FLAVOR =
                "cubism.editor-command.extended.clipboard-transferable.get-flavor";
        static final String EXTENDED_CLIPBOARD_TRANSFERABLE_GET_DATA =
                "cubism.editor-command.extended.clipboard-transferable.get-data";
        static final String EXTENDED_CLIPBOARD_BLEND_SHAPE_CLASS =
                "cubism.editor-command.extended.clipboard-blend-shape.class";
        static final String EXTENDED_CLIPBOARD_BLEND_SHAPE_GET_COPY_DATA_LIST =
                "cubism.editor-command.extended.clipboard-blend-shape.get-copy-data-list";
        static final String EXTENDED_SHAPE_COPY_DATA_CLASS = "cubism.editor-command.extended.shape-copy-data.class";
        static final String EXTENDED_SHAPE_COPY_DATA_GET_GUID =
                "cubism.editor-command.extended.shape-copy-data.get-guid";
        static final String EXTENDED_SHAPE_COPY_DATA_IS_COMPATIBLE =
                "cubism.editor-command.extended.shape-copy-data.is-compatible";
        static final String EXTENDED_SHAPE_COPY_DATA_V50_SET_DST_CACHE =
                "cubism.editor-command.extended.shape-copy-data.v50.set-dst-cache";
        static final String EXTENDED_SHAPE_COPY_DATA_V50_SET_DST_BACKUP =
                "cubism.editor-command.extended.shape-copy-data.v50.set-dst-backup";
        static final String EXTENDED_COPY_PASTE_UTIL_INSTANCE =
                "cubism.editor-command.extended.copy-paste.util-instance";
        static final String EXTENDED_COPY_PASTE_V50_BLEND_SHAPE_ENTRY =
                "cubism.editor-command.extended.copy-paste.v50.blend-shape-entry";
        static final String EXTENDED_COPY_PASTE_V50_BLEND_PASTE =
                "cubism.editor-command.extended.copy-paste.v50.blend-paste";
        static final String EXTENDED_COPY_PASTE_V52_BLEND_SHAPE_ENTRY =
                "cubism.editor-command.extended.copy-paste.v52.blend-shape-entry";
        static final String EXTENDED_COPY_PASTE_V52_APPLY_MAP =
                "cubism.editor-command.extended.copy-paste.v52.apply-map";
        static final String EXTENDED_COPY_PASTE_V52_CACHE_ENTRY_CTOR =
                "cubism.editor-command.extended.copy-paste.v52.cache-entry-ctor";
        static final String EXTENDED_CONTROLLABLE_INSTANCE_GET_INTERPOLATED_FORM =
                "cubism.editor-command.extended.controllable-instance.get-interpolated-form";
        static final String EXTENDED_COPYABLE_COPY_DEFAULT = "cubism.editor-command.extended.copyable.copy-default";
        static final String EXTENDED_FORM_PROPERTY_ENUM = "cubism.editor-command.extended.form.property-enum";
        static final String EXTENDED_FORM_APPLY_BLENDING = "cubism.editor-command.extended.form.apply-blending";

        private Aliases() {}
    }

    private static final String APP_INSTANCE = "cubism.ui-top-menu.app-controller.instance";
    private static final String MODEL_DOC_EDIT_MODE = "cubism.editor-model.modeling-document.edit-mode";
    private static final String MODEL_EDIT_MODE_BEGIN = "cubism.editor-model.edit-mode.begin";
    private static final String MODEL_EDIT_MODE_END = "cubism.editor-model.edit-mode.end";
    private static final String MODEL_EDIT_MODE_CURRENT_UNDO = "cubism.editor-model.edit-mode.current-undo";
    private static final String MODEL_UNDO_GROUP_UNDO = "cubism.editor-model.undo.group-undo";
    private static final String MODEL_DOC_MARK_DIRTY = "cubism.editor-model.modeling-document.mark-dirty";
    private static final String MODEL_SOURCE_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String MODEL_APP_COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String MODEL_COMPLETE_PACK_UPDATE_PARAMETER =
            "cubism.editor-model.complete-pack.update-parameter";
    private static final String MODEL_COMPLETE_PACK_UPDATE_PART_PALETTE =
            "cubism.editor-model.complete-pack.update-part-palette";
    private static final String MODEL_COMPLETE_PACK_UPDATE_DEFORMER_PALETTE =
            "cubism.editor-model.complete-pack.update-deformer-palette";
    private static final String MODEL_COMPLETE_PACK_REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";
    private static final String HISTORY_DOC_UNDO_MANAGER = "cubism.editor-history.document.undo-manager";
    private static final String HISTORY_MANAGER_POSITION = "cubism.editor-history.manager.position";

    /**
     * Kotlin {@code $default} bitmask for {@code IEditMode$b.a(IEditMode, boolean isCancel,
     * Function1 callback, int mask, Object marker)}: bit 0 ({@code 1}) defaults {@code isCancel} to
     * {@code false}, while bit 1 ({@code 2}) omits only the trailing {@code callback} parameter so
     * the caller's {@code isCancel} value is preserved.
     */
    private static final int CANVAS_END_EDIT_DEFAULT_OMIT_CALLBACK_MASK = 2;

    private static final String PSD_REIMPORT_UNDO_LABEL = "Import PSD";
    static final String EXTERNAL_APP_REMOTE_CONFIG_KEY = "CExternalAppSettingDialog.RemoteConnect";
    static final String CANVAS_EDIT_LABEL = "Change Canvas Size";

    private static final java.util.Set<String> SUPPORTED_OPEN_SUFFIXES = java.util.Set.of(".cmo3", ".psd", ".can3");

    private final VerifiedMemberResolver resolver;
    private final VerifiedMemberResolver editorModelResolver;
    private final String appInstanceAlias;
    private final VerifiedCommandSupport support;
    private final VerifiedValidationAndToolsCommandExecutor validationAndToolsExecutor;
    private final VerifiedModelingMeshCommandExecutor modelingMeshExecutor;
    private final Map<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> parameterizedExecutors;
    private final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter;
    private final java.util.function.Consumer<File> templateApplier;
    private final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter;
    private volatile PsdTextureReplaceLifecycleEvents psdTextureReplaceLifecycleEvents =
            new PsdTextureReplaceLifecycleEvents();
    private volatile java.util.function.Supplier<String> psdModelIdentitySupplier;
    private final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
            animationResourceLifecycleEventsSupplier;

    VerifiedTypedEditorCommandOperations(final VerifiedMemberResolver resolver) {
        this(resolver, resolver);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver, final VerifiedMemberResolver editorModelResolver) {
        this(resolver, editorModelResolver, APP_INSTANCE);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias) {
        this(resolver, editorModelResolver, appInstanceAlias, null);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver) {
        this(resolver, editorModelResolver, appInstanceAlias, externalAppResolver, null);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter) {
        this(resolver, editorModelResolver, appInstanceAlias, externalAppResolver, authoringWriter, null);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                externalAppResolver,
                null,
                null,
                null,
                authoringWriter,
                templateApplier);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                null,
                authoringWriter,
                templateApplier);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                GraphicsEnvironment::isHeadless,
                null,
                null);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                externalAppResolver,
                null,
                null,
                null,
                null,
                authoringWriter,
                templateApplier,
                templateExporter,
                null,
                GraphicsEnvironment::isHeadless,
                null,
                null);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker,
            final java.util.function.Function<
                            Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                null,
                activeModelSupplier,
                headlessChecker,
                autoDeformerCreator,
                autoYureApplier);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker,
            final java.util.function.Function<
                            Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier) {
        this(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                externalAppResolver,
                modelingCommandResolver,
                animationCommandResolver,
                exportCommandResolver,
                extendedCommandResolver,
                authoringWriter,
                templateApplier,
                templateExporter,
                activeModelSupplier,
                headlessChecker,
                autoDeformerCreator,
                autoYureApplier,
                null);
    }

    VerifiedTypedEditorCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final VerifiedMemberResolver externalAppResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver animationCommandResolver,
            final VerifiedMemberResolver exportCommandResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter authoringWriter,
            final java.util.function.Consumer<File> templateApplier,
            final java.util.function.Consumer<NativeModelTemplateBridge.ExportTarget> templateExporter,
            final Supplier<CubismModel> activeModelSupplier,
            final BooleanSupplier headlessChecker,
            final java.util.function.Function<
                            Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.AutoDeformerSlot>,
                            dev.turboism.sdk.cubism.model.AutoCreateDeformersResult>
                    autoDeformerCreator,
            final java.util.function.Consumer<dev.turboism.sdk.cubism.model.AutoYure.BindingSpec> autoYureApplier,
            final Supplier<dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents>
                    animationResourceLifecycleEventsSupplier) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.editorModelResolver = editorModelResolver;
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
        this.support = new VerifiedCommandSupport(resolver, appInstanceAlias);
        this.authoringWriter = authoringWriter;
        this.animationResourceLifecycleEventsSupplier = animationResourceLifecycleEventsSupplier;
        this.templateApplier = templateApplier == null
                ? file -> {
                    throw new UnsupportedOperationException("Native Model Template service is unavailable");
                }
                : templateApplier;
        this.templateExporter = templateExporter == null
                ? target -> {
                    throw new UnsupportedOperationException("Native Model Template service is unavailable");
                }
                : templateExporter;
        this.validationAndToolsExecutor = new VerifiedValidationAndToolsCommandExecutor(
                support,
                extendedCommandResolver,
                activeModelSupplier,
                headlessChecker == null ? GraphicsEnvironment::isHeadless : headlessChecker);
        this.modelingMeshExecutor = new VerifiedModelingMeshCommandExecutor(support, modelingCommandResolver);
        this.parameterizedExecutors = registerExecutors(List.of(
                new VerifiedExternalAppCommandExecutor(support, externalAppResolver),
                new VerifiedGridSettingsCommandExecutor(support),
                new VerifiedParamControllerDisplaySettingsCommandExecutor(support),
                new VerifiedModelingCommandExecutor(support, editorModelResolver, modelingCommandResolver),
                modelingMeshExecutor,
                new VerifiedModelingKeyformCommandExecutor(support, modelingCommandResolver, autoDeformerCreator),
                new VerifiedAnimationCommandExecutor(support, animationCommandResolver),
                new VerifiedAnimationEffectCommandExecutor(support, animationCommandResolver),
                new VerifiedExportCommandExecutor(support, exportCommandResolver),
                new VerifiedWave2ModelingCommandExecutor(
                        support, extendedCommandResolver, modelingCommandResolver, autoYureApplier),
                new VerifiedParameterSettingsCommandExecutor(support, extendedCommandResolver, modelingCommandResolver),
                validationAndToolsExecutor));
    }

    /**
     * Binds the session-owned {@link PsdTextureReplaceLifecycleEvents} publisher for PSD re-import.
     *
     * @param events the session PSD texture replace lifecycle publisher
     */
    void bindPsdTextureReplaceLifecycleEvents(final PsdTextureReplaceLifecycleEvents events) {
        bindPsdTextureReplaceLifecycleEvents(events, null);
    }

    /**
     * Binds the session-owned {@link PsdTextureReplaceLifecycleEvents} publisher and optional
     * canonical model-identity supplier for PSD re-import.
     *
     * @param events the session PSD texture replace lifecycle publisher
     * @param modelIdentitySupplier optional supplier returning the canonical {@code EditorModelGeneration} identity
     */
    void bindPsdTextureReplaceLifecycleEvents(
            final PsdTextureReplaceLifecycleEvents events,
            final java.util.function.Supplier<String> modelIdentitySupplier) {
        this.psdTextureReplaceLifecycleEvents = Objects.requireNonNull(events, "events");
        this.psdModelIdentitySupplier = modelIdentitySupplier;
    }

    /**
     * Binds the session-owned {@link VerifiedEditorCommandAdapter.MeshEditCommandLifecycle}
     * interceptor for parameterized mesh commands.
     *
     * @param lifecycle the session mesh-edit command lifecycle interceptor
     */
    void bindMeshEditCommandLifecycle(final VerifiedEditorCommandAdapter.MeshEditCommandLifecycle lifecycle) {
        this.modelingMeshExecutor.bindMeshEditCommandLifecycle(Objects.requireNonNull(lifecycle, "lifecycle"));
    }

    private static Map<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> registerExecutors(
            final List<VerifiedParameterizedCommandExecutor> executors) {
        final EnumMap<EditorParameterizedCommand, VerifiedParameterizedCommandExecutor> map =
                new EnumMap<>(EditorParameterizedCommand.class);
        for (VerifiedParameterizedCommandExecutor executor : executors) {
            for (EditorParameterizedCommand command : executor.supportedCommands()) {
                if (map.put(command, executor) != null) {
                    throw new IllegalStateException("Duplicate parameterized command executor registered: " + command);
                }
            }
        }
        return Map.copyOf(map);
    }

    EditorCommandResult execute(final EditorParameterizedRequest request) {
        return execute(request, null);
    }

    EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        Objects.requireNonNull(request, "request");
        final VerifiedParameterizedCommandExecutor executor = parameterizedExecutors.get(request.command());
        if (executor == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        return executor.execute(request, resolvedFile);
    }

    EditorModelingStatisticsResult executeModelingStatistics(final EditorModelingStatisticsRequest request) {
        Objects.requireNonNull(request, "request");
        return validationAndToolsExecutor.executeModelingStatistics(request);
    }

    EditorDeformerValidationResult executeDeformerValidation(final EditorValidateDeformerDialogRequest request) {
        Objects.requireNonNull(request, "request");
        return validationAndToolsExecutor.executeDeformerValidation(request);
    }

    EditorParameterMappingValidationResult executeParameterMappingValidation(
            final EditorValidateParameterMappingDialogRequest request) {
        Objects.requireNonNull(request, "request");
        return validationAndToolsExecutor.executeParameterMappingValidation(request);
    }

    EditorCommandResult execute(final ResolvedEditorFileCommand command) {
        Objects.requireNonNull(command, "command");
        if (!command.command().supports(resolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId());
        }
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver,
                editorModelResolver,
                appInstanceAlias,
                authoringWriter,
                templateApplier,
                templateExporter,
                VerifiedEditorFileCommandOperations.MotionImportIo.FILE_SYSTEM,
                animationResourceLifecycleEventsSupplier);
        return switch (command.command()) {
            case SAVE_AS -> saveAs(command);
            case OPEN -> openModel(command);
            case REIMPORT_PSD -> reimportPsd(command);
            case CSV_IMPORT_MODEL_IDS -> fileOps.csvImportModelIds(command);
            case CSV_IMPORT_MODEL_IDS_PARAMETER -> fileOps.csvImportModelIdsParameter(command);
            case CSV_EXPORT_MODEL_IDS -> fileOps.csvExportModelIds(command);
            case CSV_EXPORT_MODEL_IDS_PARAMETER -> fileOps.csvExportModelIdsParameter(command);
            case IMPORT_SCENE_FROM_ANIMATION -> fileOps.importSceneFromAnimation(command);
            case EXPORT_AS_TEMPLATE -> fileOps.exportAsTemplate(command);
            case EXPORT_EMBEDDED_MODEL -> fileOps.exportEmbeddedModel(command);
            case EXPORT_MOTION -> fileOps.exportMotion(command);
            case IMPORT_MOTION -> fileOps.importMotion(command);
            case EXPORT_PHYSICS_SETTINGS -> fileOps.exportPhysicsSettings(command);
            case MODELING_TEMPLATE -> fileOps.modelingTemplate(command);
            case REPLACE_MODEL -> fileOps.replaceModel(command);
            case REPLACE_MODEL_RESOURCE -> fileOps.replaceModelResource(command);
            case EXPORT_VIDEO -> fileOps.exportSceneAsVideo(command);
            case EXPORT_ANIMATED_GIF -> fileOps.exportSceneAsAnimatedGif(command);
            case EXPORT_PNG_SEQUENCE -> fileOps.exportSceneAsPngSequence(command);
            case EXPORT_COLLECTED_ANIMATION -> fileOps.exportCollectedAnimation(command);
            case EXPORT_MODEL_PART_PACKAGE -> fileOps.exportModelPartPackage(command);
            case IMPORT_MODEL_PART_PACKAGE -> fileOps.importModelPartPackage(command);
        };
    }

    VerifiedEditorFileCommandOperations.VideoRenderStaging renderVideoFramesOnEdt(
            final ResolvedEditorFileCommand command) {
        Objects.requireNonNull(command, "command");
        if (!command.command().supports(resolver.cubismVersion())) {
            return VerifiedEditorFileCommandOperations.VideoRenderStaging.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId()));
        }
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier);
        return fileOps.renderVideoFramesOnEdt(command);
    }

    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command,
            final VerifiedEditorFileCommandOperations.VideoRenderStaging staging) {
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier);
        return fileOps.encodeRenderedVideoOffEdt(command, staging);
    }

    CollectedAnimationExporter.CollectedAnimationStaging prepareCollectedAnimationOnEdt(
            final ResolvedEditorFileCommand command) {
        Objects.requireNonNull(command, "command");
        if (!command.command().supports(resolver.cubismVersion())) {
            return CollectedAnimationExporter.CollectedAnimationStaging.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId()));
        }
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier);
        return fileOps.prepareCollectedAnimationOnEdt(command);
    }

    EditorCommandResult exportCollectedAnimationOffEdt(
            final ResolvedEditorFileCommand command,
            final CollectedAnimationExporter.CollectedAnimationStaging staging) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(staging, "staging");
        if (!command.command().supports(resolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, command.commandId());
        }
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier);
        return fileOps.exportCollectedAnimationOffEdt(command, staging);
    }

    EditorCommandResult executeCreateSceneFromSounds(
            final java.util.List<File> soundFiles, final java.util.Optional<String> targetModelName) {
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier);
        return fileOps.createSceneFromSounds(soundFiles, targetModelName);
    }

    dev.turboism.sdk.cubism.model.PartPackageSummary inspectModelPartPackage(final Path sourceFile) {
        final VerifiedEditorFileCommandOperations fileOps = new VerifiedEditorFileCommandOperations(
                resolver, editorModelResolver, appInstanceAlias, authoringWriter, templateApplier);
        return fileOps.inspectModelPartPackage(sourceFile);
    }

    private EditorCommandResult openModel(final ResolvedEditorFileCommand command) {
        if (!resolver.hasAlias(Aliases.FILE_OPEN_MODEL)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        final String lowerFileName = command.file().getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        final boolean supportedExtension = SUPPORTED_OPEN_SUFFIXES.stream().anyMatch(lowerFileName::endsWith);
        if (!supportedExtension) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        final Optional<EditorFileCommandOptions> rawOptions = command.options();
        final EditorPsdImportOptions psdImportOptions;
        if (rawOptions.isPresent()) {
            if (!(rawOptions.get() instanceof EditorPsdImportOptions options)) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
            }
            if (!lowerFileName.endsWith(".psd")) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
            }
            psdImportOptions = options;
        } else {
            psdImportOptions = null;
        }
        final PsdBlendModePolicy blendModePolicy = psdImportOptions == null
                ? PsdBlendModePolicy.FOLLOW_TARGET_VERSION
                : psdImportOptions.blendModePolicy();
        final OptionalInt previewReductionRatio =
                psdImportOptions == null ? OptionalInt.empty() : psdImportOptions.previewReductionRatio();
        if (lowerFileName.endsWith(".psd")
                && !PsdModelImporter.supportsBlendModePolicy(resolver.admittedCubismVersion(), blendModePolicy)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        support.requireResolvable(appInstanceAlias, Aliases.FILE_OPEN_MODEL);
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId());
        }
        if (!EditorFileUsePointGuard.admit(command).allowed()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        final File targetFile = command.file().toFile();
        if (lowerFileName.endsWith(".psd")) {
            try {
                if (PsdModelImporter.importIntoNewModel(
                        app, targetFile, resolver.admittedCubismVersion(), blendModePolicy, previewReductionRatio)) {
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
                }
            } catch (Exception failure) {
                throw new IllegalStateException("Non-interactive PSD import failed", failure);
            }
            if (blendModePolicy != PsdBlendModePolicy.FOLLOW_TARGET_VERSION || previewReductionRatio.isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
            }
        }
        resolver.invoke(Aliases.FILE_OPEN_MODEL, app, targetFile, false);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
    }

    private EditorCommandResult reimportPsd(final ResolvedEditorFileCommand command) {
        if (!(command.options().orElse(null) instanceof EditorPsdReimportOptions options)) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        final Path fileName = command.file().getFileName();
        final String lowerFileName = fileName == null ? "" : fileName.toString().toLowerCase(Locale.ROOT);
        if (!lowerFileName.endsWith(".psd")) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        if (!EditorFileUsePointGuard.admit(command).allowed()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        if (!resolver.hasAlias(appInstanceAlias)
                || !resolver.hasAlias(Aliases.CANVAS_CURRENT_VIEW_CONTEXT)
                || !resolver.hasAlias(Aliases.CANVAS_MODELING_VIEW)
                || !resolver.hasAlias(Aliases.CANVAS_MODELING_DOC)
                || !resolver.hasAlias(Aliases.CANVAS_MODEL_SOURCE)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }

        // Short EDT pre-check to resolve the active modeling document and model source.
        final ReimportContext context = EdtDispatch.call("Cubism PSD re-import context pre-check", () -> {
            support.requireResolvable(
                    appInstanceAlias,
                    Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    Aliases.CANVAS_MODELING_VIEW,
                    Aliases.CANVAS_MODELING_DOC,
                    Aliases.CANVAS_MODEL_SOURCE);
            final Object app = support.appInstance();
            if (app == null) {
                return ReimportContext.failed(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId()));
            }
            final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
            final Object document = support.modelingDocument(viewContext);
            if (document == null) {
                return ReimportContext.failed(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId()));
            }
            final Object modelSource = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, document);
            if (modelSource == null) {
                return ReimportContext.failed(
                        new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId()));
            }
            return ReimportContext.ready(app, document, modelSource, resolveCanonicalPsdModelIdentity());
        });
        if (context.failure() != null) {
            return context.failure();
        }
        return switch (options.mode()) {
            case REPLACE_RAW_IMAGES ->
                reimportPsdReplace(
                        command,
                        options,
                        context.app(),
                        context.document(),
                        context.modelSource(),
                        context.modelIdentity());
            case ADD_AS_NEW_LAYERED_IMAGE ->
                reimportPsdAddLayeredImage(
                        command, options.blendModePolicy(), context.app(), context.document(), context.modelSource());
        };
    }

    private String resolveCanonicalPsdModelIdentity() {
        final java.util.function.Supplier<String> supplier = this.psdModelIdentitySupplier;
        if (supplier == null) {
            return null;
        }
        try {
            return supplier.get();
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    private EditorCommandResult reimportPsdReplace(
            final ResolvedEditorFileCommand command,
            final EditorPsdReimportOptions options,
            final Object app,
            final Object document,
            final Object modelSource,
            final String modelIdentity) {
        if (editorModelResolver == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        final EditorCommandResult result = EditorRawImagePsdReimportAccess.replaceRawImages(
                editorModelResolver,
                app,
                document,
                modelSource,
                options.targetRawImageIds(),
                command.file(),
                command.commandId(),
                modelIdentity,
                psdTextureReplaceLifecycleEvents);
        if (result.executed()) {
            EdtDispatch.call("Cubism PSD re-import palette refresh", () -> {
                PsdModelImporter.refreshEditorPalettes(app);
                return null;
            });
        }
        return result;
    }

    private EditorCommandResult reimportPsdAddLayeredImage(
            final ResolvedEditorFileCommand command,
            final PsdBlendModePolicy blendModePolicy,
            final Object app,
            final Object document,
            final Object modelSource) {
        final boolean useEditorModelTx = editorModelResolver != null
                && (editorModelResolver.hasAlias(MODEL_DOC_EDIT_MODE)
                        || editorModelResolver.hasAlias(Aliases.CANVAS_EDIT_MODE))
                && editorModelResolver.hasAlias(Aliases.CANVAS_IS_EDITING)
                && editorModelResolver.hasAlias(MODEL_EDIT_MODE_BEGIN)
                && editorModelResolver.hasAlias(MODEL_EDIT_MODE_END)
                && editorModelResolver.hasAlias(MODEL_EDIT_MODE_CURRENT_UNDO)
                && editorModelResolver.hasAlias(MODEL_UNDO_GROUP_UNDO)
                && editorModelResolver.hasAlias(MODEL_DOC_MARK_DIRTY);
        final boolean useCanvasTx = resolver.hasAlias(Aliases.CANVAS_EDIT_MODE)
                && resolver.hasAlias(Aliases.CANVAS_IS_EDITING)
                && resolver.hasAlias(Aliases.CANVAS_BEGIN_EDIT)
                && resolver.hasAlias(Aliases.CANVAS_END_EDIT_DEFAULT)
                && resolver.hasAlias(Aliases.CANVAS_GROUP_UNDO)
                && resolver.hasAlias(Aliases.CANVAS_MARK_DIRTY);
        if (!useEditorModelTx && !useCanvasTx) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        final VerifiedMemberResolver txResolver = useEditorModelTx ? editorModelResolver : resolver;
        if (!PsdModelImporter.supportsBlendModePolicy(txResolver.admittedCubismVersion(), blendModePolicy)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }
        final String editModeAlias = useEditorModelTx
                ? (editorModelResolver.hasAlias(MODEL_DOC_EDIT_MODE) ? MODEL_DOC_EDIT_MODE : Aliases.CANVAS_EDIT_MODE)
                : Aliases.CANVAS_EDIT_MODE;

        // Phase 1: short EDT pre-check verifying the document is still active and idle before parsing.
        final EditorCommandResult preCheckFailure = EdtDispatch.call(
                "Cubism PSD re-import edit-state pre-check",
                () -> verifyAddLayeredImageStateOnEdt(
                        txResolver, editModeAlias, app, document, modelSource, command.commandId()));
        if (preCheckFailure != null) {
            return preCheckFailure;
        }

        // Phase 2: off-EDT CPsdDocument parsing and CLayeredImage construction on the worker thread.
        final PsdModelImporter.ParsedPsd parsed;
        try {
            parsed = PsdModelImporter.parseLayeredImage(app, command.file().toFile());
        } catch (Exception failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
        }
        if (parsed == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
        }

        // Phase 3: short EDT re-verification, GroupUndo transaction, native import, dirty mark, and palette refresh.
        return EdtDispatch.call("Cubism PSD re-import add layered image", () -> {
            final EditorCommandResult postParseFailure = verifyAddLayeredImageStateOnEdt(
                    txResolver, editModeAlias, app, document, modelSource, command.commandId());
            if (postParseFailure != null) {
                return postParseFailure;
            }
            final Object editMode = txResolver.invoke(editModeAlias, document);
            final UndoPositionReader undoPosReader = resolveUndoPositionReader(useEditorModelTx);
            final Integer undoPosBefore = undoPosReader == null ? null : undoPosReader.read(document, editMode);
            final Object groupUndo = useEditorModelTx
                    ? editorModelResolver.invoke(MODEL_EDIT_MODE_BEGIN, editMode, PSD_REIMPORT_UNDO_LABEL)
                    : resolver.invoke(Aliases.CANVAS_BEGIN_EDIT, editMode, PSD_REIMPORT_UNDO_LABEL);
            if (groupUndo == null) {
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
            }
            boolean completed = false;
            Throwable operationFailure = null;
            try {
                PsdModelImporter.applyParsedLayeredImage(
                        app, modelSource, groupUndo, parsed, txResolver.admittedCubismVersion(), blendModePolicy);
                completed = true;
            } catch (Exception | Error failure) {
                // @containment-exempt: fatal Error prioritized and rethrown after rollback via
                // FatalErrors.mergeForCleanup
                operationFailure = failure;
            }
            if (!completed) {
                rollbackAddLayeredImageEdit(
                        useEditorModelTx,
                        txResolver,
                        undoPosReader,
                        app,
                        document,
                        modelSource,
                        editMode,
                        groupUndo,
                        undoPosBefore,
                        operationFailure);
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
            }
            try {
                closeAddLayeredImageEdit(useEditorModelTx, editMode, false);
            } catch (RuntimeException | Error endFailure) {
                // @containment-exempt: fatal Error prioritized and rethrown after rollback via
                // FatalErrors.mergeForCleanup
                rollbackAddLayeredImageEdit(
                        useEditorModelTx,
                        txResolver,
                        undoPosReader,
                        app,
                        document,
                        modelSource,
                        editMode,
                        groupUndo,
                        undoPosBefore,
                        endFailure);
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
            }
            if (useEditorModelTx) {
                editorModelResolver.invoke(MODEL_DOC_MARK_DIRTY, document);
            } else {
                resolver.invoke(Aliases.CANVAS_MARK_DIRTY, document);
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
        });
    }

    private UndoPositionReader resolveUndoPositionReader(final boolean useEditorModelTx) {
        if (editorModelResolver != null
                && editorModelResolver.hasAlias(HISTORY_DOC_UNDO_MANAGER)
                && editorModelResolver.hasAlias(HISTORY_MANAGER_POSITION)) {
            return (document, editMode) -> {
                final Object undoManager = editorModelResolver.invoke(HISTORY_DOC_UNDO_MANAGER, document);
                return (Integer) editorModelResolver.invoke(HISTORY_MANAGER_POSITION, undoManager);
            };
        }
        if (resolver.hasAlias(Aliases.CANVAS_UNDO_MANAGER) && resolver.hasAlias(Aliases.CANVAS_UNDO_POS)) {
            return (document, editMode) -> {
                final Object undoManager = resolver.invoke(Aliases.CANVAS_UNDO_MANAGER, editMode);
                return (Integer) resolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager);
            };
        }
        if (useEditorModelTx
                && editorModelResolver != null
                && editorModelResolver.hasAlias(Aliases.CANVAS_UNDO_MANAGER)
                && editorModelResolver.hasAlias(Aliases.CANVAS_UNDO_POS)) {
            return (document, editMode) -> {
                final Object undoManager = editorModelResolver.invoke(Aliases.CANVAS_UNDO_MANAGER, editMode);
                return (Integer) editorModelResolver.invoke(Aliases.CANVAS_UNDO_POS, undoManager);
            };
        }
        return null;
    }

    @FunctionalInterface
    private interface UndoPositionReader {
        int read(Object document, Object editMode);
    }

    private void closeAddLayeredImageEdit(final boolean useEditorModelTx, final Object editMode, final boolean cancel) {
        if (useEditorModelTx) {
            editorModelResolver.invoke(MODEL_EDIT_MODE_END, editMode, Boolean.valueOf(cancel), null);
        } else {
            resolver.invokeStatic(
                    Aliases.CANVAS_END_EDIT_DEFAULT,
                    editMode,
                    Boolean.valueOf(cancel),
                    null,
                    CANVAS_END_EDIT_DEFAULT_OMIT_CALLBACK_MASK,
                    null);
        }
    }

    private boolean confirmAddLayeredImageBracketOwnership(
            final boolean useEditorModelTx,
            final VerifiedMemberResolver txResolver,
            final Object editMode,
            final Object expectedGroupUndo) {
        final Object editing = txResolver.invoke(Aliases.CANVAS_IS_EDITING, editMode);
        if (!Boolean.TRUE.equals(editing)) {
            return false;
        }
        if (useEditorModelTx) {
            final Object currentUndo = editorModelResolver.invoke(MODEL_EDIT_MODE_CURRENT_UNDO, editMode);
            return currentUndo == expectedGroupUndo;
        }
        if (resolver.hasAlias(MODEL_EDIT_MODE_CURRENT_UNDO)) {
            final Object currentUndo = resolver.invoke(MODEL_EDIT_MODE_CURRENT_UNDO, editMode);
            return currentUndo == expectedGroupUndo;
        }
        return true;
    }

    private void resyncAndRefreshAfterRollback(final Object app, final Object modelSource) {
        if (editorModelResolver != null) {
            if (editorModelResolver.hasAlias(MODEL_SOURCE_UPDATE_INSTANCES)) {
                editorModelResolver.invoke(MODEL_SOURCE_UPDATE_INSTANCES, modelSource);
            }
            if (editorModelResolver.hasAlias(MODEL_APP_COMPLETE_PACK)) {
                final Object completePack = editorModelResolver.invoke(MODEL_APP_COMPLETE_PACK, app);
                if (completePack != null) {
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_UPDATE_PARAMETER)) {
                        editorModelResolver.invoke(MODEL_COMPLETE_PACK_UPDATE_PARAMETER, completePack, Boolean.TRUE);
                    }
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_UPDATE_PART_PALETTE)) {
                        editorModelResolver.invoke(MODEL_COMPLETE_PACK_UPDATE_PART_PALETTE, completePack, Boolean.TRUE);
                    }
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_UPDATE_DEFORMER_PALETTE)) {
                        editorModelResolver.invoke(
                                MODEL_COMPLETE_PACK_UPDATE_DEFORMER_PALETTE, completePack, Boolean.TRUE);
                    }
                    if (editorModelResolver.hasAlias(MODEL_COMPLETE_PACK_REPAINT_CANVAS)) {
                        editorModelResolver.invoke(MODEL_COMPLETE_PACK_REPAINT_CANVAS, completePack, Boolean.TRUE);
                    }
                }
            }
        } else if (resolver.hasAlias(Aliases.GRID_UPDATE_MANAGER) && resolver.hasAlias(Aliases.GRID_REPAINT_DEFAULT)) {
            final Object updateManager = resolver.invoke(Aliases.GRID_UPDATE_MANAGER, app);
            if (updateManager != null) {
                resolver.invokeStatic(Aliases.GRID_REPAINT_DEFAULT, updateManager, null, 1, null);
            }
        }
        PsdModelImporter.refreshEditorPalettes(app);
    }

    private void rollbackAddLayeredImageEdit(
            final boolean useEditorModelTx,
            final VerifiedMemberResolver txResolver,
            final UndoPositionReader undoPosReader,
            final Object app,
            final Object document,
            final Object modelSource,
            final Object editMode,
            final Object groupUndo,
            final Integer undoPosBefore,
            final Throwable operationFailure) {
        Throwable cleanupFailure = null;
        boolean bracketOwned = false;
        try {
            bracketOwned = confirmAddLayeredImageBracketOwnership(useEditorModelTx, txResolver, editMode, groupUndo);
        } catch (RuntimeException | Error ownershipFailure) {
            // @containment-exempt: ownership check failure merged with fatal prioritized via
            // FatalErrors.mergeForCleanup
            cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, ownershipFailure);
        }

        boolean editingClosed = false;
        boolean undoPosRestored = true;
        if (bracketOwned) {
            try {
                if (useEditorModelTx) {
                    editorModelResolver.invoke(MODEL_UNDO_GROUP_UNDO, groupUndo);
                } else {
                    resolver.invoke(Aliases.CANVAS_GROUP_UNDO, groupUndo);
                }
            } catch (RuntimeException | Error undoFailure) {
                // @containment-exempt: best-effort undo failure merged with fatal prioritized via
                // FatalErrors.mergeForCleanup
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, undoFailure);
            }
            try {
                closeAddLayeredImageEdit(useEditorModelTx, editMode, true);
            } catch (RuntimeException | Error endFailure) {
                // @containment-exempt: best-effort endEdit failure merged with fatal prioritized via
                // FatalErrors.mergeForCleanup
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, endFailure);
            }
            try {
                final Object editingAfter = txResolver.invoke(Aliases.CANVAS_IS_EDITING, editMode);
                editingClosed = Boolean.FALSE.equals(editingAfter);
                if (undoPosReader != null && undoPosBefore != null) {
                    undoPosRestored = undoPosReader.read(document, editMode) == undoPosBefore;
                }
            } catch (RuntimeException | Error readbackFailure) {
                // @containment-exempt: readback failure merged with fatal prioritized via FatalErrors.mergeForCleanup
                cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, readbackFailure);
            }
            if (editingClosed) {
                try {
                    resyncAndRefreshAfterRollback(app, modelSource);
                } catch (RuntimeException | Error refreshFailure) {
                    // @containment-exempt: post-rollback resync/refresh failure merged with fatal prioritized via
                    // FatalErrors.mergeForCleanup
                    cleanupFailure = FatalErrors.mergeForCleanup(cleanupFailure, refreshFailure);
                }
            }
        }
        final Throwable prioritized = FatalErrors.mergeForCleanup(cleanupFailure, operationFailure);
        if (FatalErrors.isFatal(prioritized) || prioritized instanceof Error) {
            throw FatalErrors.propagate(prioritized);
        }
        if (!bracketOwned || cleanupFailure != null || !editingClosed || !undoPosRestored) {
            throw new RollbackFailed(
                    "PSD re-import rollback unverified: bracketOwned=" + bracketOwned
                            + " cleanupFailure=" + cleanupFailure
                            + " editingClosed=" + editingClosed
                            + " undoPosRestored=" + undoPosRestored,
                    prioritized);
        }
    }

    private EditorCommandResult verifyAddLayeredImageStateOnEdt(
            final VerifiedMemberResolver txResolver,
            final String editModeAlias,
            final Object expectedApp,
            final Object expectedDocument,
            final Object expectedModelSource,
            final String commandId) {
        final Object currentApp = support.appInstance();
        if (currentApp != expectedApp) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object currentViewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, currentApp);
        final Object currentDocument = support.modelingDocument(currentViewContext);
        if (currentDocument != expectedDocument) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object currentModelSource = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, currentDocument);
        if (currentModelSource != expectedModelSource) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object editMode = txResolver.invoke(editModeAlias, expectedDocument);
        if (editMode == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        if (resolver.hasAlias(Aliases.CANVAS_EDIT_MODE_MAIN)
                && !resolver.isInstance(Aliases.CANVAS_EDIT_MODE_MAIN, editMode)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object editingValue = txResolver.invoke(Aliases.CANVAS_IS_EDITING, editMode);
        if (!(editingValue instanceof Boolean editing)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (editing) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        return null;
    }

    private record ReimportContext(
            EditorCommandResult failure, Object app, Object document, Object modelSource, String modelIdentity) {
        private static ReimportContext failed(final EditorCommandResult failure) {
            return new ReimportContext(failure, null, null, null, null);
        }

        private static ReimportContext ready(
                final Object app, final Object document, final Object modelSource, final String modelIdentity) {
            return new ReimportContext(null, app, document, modelSource, modelIdentity);
        }
    }

    private EditorCommandResult saveAs(final ResolvedEditorFileCommand command) {
        support.sceneContext().requireSceneContentSelectors();
        support.requireResolvable(Aliases.FILE_SAVE_SCENE, Aliases.FILE_SAVE_MODEL);
        final EditorFileUsePointGuard.Result admission = EditorFileUsePointGuard.admit(command);
        if (!admission.allowed()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
        }
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, support.appInstance());
        final File target = command.file().toFile();
        final Object sceneDoc = support.sceneContext().sceneDocument(viewContext);
        if (sceneDoc != null) {
            final Object content = support.sceneContext().animationContent(sceneDoc);
            if (content == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId());
            }
            final boolean saved = (Boolean) resolver.invoke(Aliases.FILE_SAVE_SCENE, content, target, false);
            return saved
                    ? new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId())
                    : new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
        }
        final Object document = support.modelingDocument(viewContext);
        if (document == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId());
        }
        final boolean saved;
        if (dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                        .SUPPORTED_CUBISM_VERSIONS
                        .contains(resolver.cubismVersion())
                && editorModelResolver != null
                && dev
                        .turboism
                        .mapping
                        .verification
                        .selector
                        .EditorParameterInterpolationSelectorContract
                        .SUPPORTED_CUBISM_VERSIONS
                        .stream()
                        .anyMatch(editorModelResolver::isExactCubismVersion)
                && editorModelResolver.authorizesFeature(
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .ADAPTER_SLICE_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract
                                .REQUIRED_ALIASES)) {
            support.requireResolvable(Aliases.CANVAS_MODEL_SOURCE);
            final Object source = resolver.invoke(Aliases.CANVAS_MODEL_SOURCE, document);
            saved = NativeInterpolationSaveCache.save(editorModelResolver, source, () ->
                    (Boolean) resolver.invoke(Aliases.FILE_SAVE_MODEL, document, target, false));
        } else {
            saved = (Boolean) resolver.invoke(Aliases.FILE_SAVE_MODEL, document, target, false);
        }
        return saved
                ? new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId())
                : new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
    }

    /** Internal marker for a sanitized INVALID_STATE outcome. */
    static final class InvalidState extends RuntimeException {
        InvalidState() {
            super("host state does not admit the typed editor command");
        }
    }

    /**
     * Internal marker for an operation failure whose rollback could not be verified. The command
     * fails closed: the sanitized result is FAILED and no partial-state safety is claimed.
     */
    static final class RollbackFailed extends RuntimeException {
        RollbackFailed(final String message, final Throwable cause) {
            super(message, cause);
        }
    }
}

package dev.turboism.mapping.verification;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Loads and caches the reviewed {@code editor-swing-history} {@link VerifiedMemberResolver} for the
 * active Cubism Editor version from the embedded verification record resource.
 *
 * <p>All obfuscated Swing {@code UndoManager}, {@code UndoableEdit}, compound edit, native bridge
 * wrapper, and Tier-2 sub-editor decoder symbols live exclusively in
 * {@code compatibility/cubism/verification-src/editor-swing-history.json} and are materialized per
 * release into {@code cubism-<version>-editor-swing-history.json}. Fails closed with
 * {@link Optional#empty()} whenever the admitted Cubism version is unreviewed, the record is
 * missing, or schema validation fails.</p>
 */
public final class EditorSwingHistorySliceLoader {

    /** Verified editor-swing-history constant {@code ADAPTER_SLICE_ID}. */
    public static final String ADAPTER_SLICE_ID = "adapter.cubism.editor-swing-history";
    /** Verified editor-swing-history constant {@code CAPABILITY_SWING_INGRESS}. */
    public static final String CAPABILITY_SWING_INGRESS = "cubism.editor-history.swing-ingress";
    /** Verified editor-swing-history constant {@code CAPABILITY_SWING_SEMANTIC_READ}. */
    public static final String CAPABILITY_SWING_SEMANTIC_READ = "cubism.editor-history.swing-semantic-read";

    /** Verified editor-swing-history constant {@code MANAGER_CLASS_ALIAS}. */
    public static final String MANAGER_CLASS_ALIAS = "cubism.editor-swing-history.manager.class";
    /** Verified editor-swing-history constant {@code MANAGER_ADD_EDIT_ALIAS}. */
    public static final String MANAGER_ADD_EDIT_ALIAS = "cubism.editor-swing-history.manager.add-edit";
    /** Verified editor-swing-history constant {@code MANAGER_UNDO_ALIAS}. */
    public static final String MANAGER_UNDO_ALIAS = "cubism.editor-swing-history.manager.undo";
    /** Verified editor-swing-history constant {@code MANAGER_REDO_ALIAS}. */
    public static final String MANAGER_REDO_ALIAS = "cubism.editor-swing-history.manager.redo";
    /** Verified editor-swing-history constant {@code MANAGER_UNDO_OR_REDO_ALIAS}. */
    public static final String MANAGER_UNDO_OR_REDO_ALIAS = "cubism.editor-swing-history.manager.undo-or-redo";
    /** Verified editor-swing-history constant {@code MANAGER_DISCARD_ALL_EDITS_ALIAS}. */
    public static final String MANAGER_DISCARD_ALL_EDITS_ALIAS =
            "cubism.editor-swing-history.manager.discard-all-edits";
    /** Verified editor-swing-history constant {@code MANAGER_EDITS_ALIAS}. */
    public static final String MANAGER_EDITS_ALIAS = "cubism.editor-swing-history.manager.edits";
    /** Verified editor-swing-history constant {@code MANAGER_CAN_UNDO_ALIAS}. */
    public static final String MANAGER_CAN_UNDO_ALIAS = "cubism.editor-swing-history.manager.can-undo";
    /** Verified editor-swing-history constant {@code MANAGER_CAN_REDO_ALIAS}. */
    public static final String MANAGER_CAN_REDO_ALIAS = "cubism.editor-swing-history.manager.can-redo";
    /** Verified editor-swing-history constant {@code MANAGER_RECORDING_ENABLED_ALIAS}. */
    public static final String MANAGER_RECORDING_ENABLED_ALIAS =
            "cubism.editor-swing-history.manager.recording-enabled";
    /** Verified editor-swing-history constant {@code MANAGER_GROUP_ACTIVE_ALIAS}. */
    public static final String MANAGER_GROUP_ACTIVE_ALIAS = "cubism.editor-swing-history.manager.group-active";
    /** Verified editor-swing-history constant {@code MANAGER_END_GROUP_ALIAS}. */
    public static final String MANAGER_END_GROUP_ALIAS = "cubism.editor-swing-history.manager.end-group";

    /** Verified editor-swing-history constant {@code MANAGER_INTERFACE_CLASS_ALIAS}. */
    public static final String MANAGER_INTERFACE_CLASS_ALIAS = "cubism.editor-swing-history.manager-interface.class";
    /** Verified editor-swing-history constant {@code MANAGER_INTERFACE_EDITS_ALIAS}. */
    public static final String MANAGER_INTERFACE_EDITS_ALIAS = "cubism.editor-swing-history.manager-interface.edits";
    /** Verified editor-swing-history constant {@code MANAGER_INTERFACE_CAN_UNDO_ALIAS}. */
    public static final String MANAGER_INTERFACE_CAN_UNDO_ALIAS =
            "cubism.editor-swing-history.manager-interface.can-undo";
    /** Verified editor-swing-history constant {@code MANAGER_INTERFACE_CAN_REDO_ALIAS}. */
    public static final String MANAGER_INTERFACE_CAN_REDO_ALIAS =
            "cubism.editor-swing-history.manager-interface.can-redo";

    /** Verified editor-swing-history constant {@code ALT_MANAGER_CLASS_ALIAS}. */
    public static final String ALT_MANAGER_CLASS_ALIAS = "cubism.editor-swing-history.alt-manager.class";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_ADD_EDIT_ALIAS}. */
    public static final String ALT_MANAGER_ADD_EDIT_ALIAS = "cubism.editor-swing-history.alt-manager.add-edit";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_UNDO_ALIAS}. */
    public static final String ALT_MANAGER_UNDO_ALIAS = "cubism.editor-swing-history.alt-manager.undo";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_REDO_ALIAS}. */
    public static final String ALT_MANAGER_REDO_ALIAS = "cubism.editor-swing-history.alt-manager.redo";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_DISCARD_ALL_EDITS_ALIAS}. */
    public static final String ALT_MANAGER_DISCARD_ALL_EDITS_ALIAS =
            "cubism.editor-swing-history.alt-manager.discard-all-edits";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_EDITS_ALIAS}. */
    public static final String ALT_MANAGER_EDITS_ALIAS = "cubism.editor-swing-history.alt-manager.edits";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_CAN_UNDO_ALIAS}. */
    public static final String ALT_MANAGER_CAN_UNDO_ALIAS = "cubism.editor-swing-history.alt-manager.can-undo";
    /** Verified editor-swing-history constant {@code ALT_MANAGER_CAN_REDO_ALIAS}. */
    public static final String ALT_MANAGER_CAN_REDO_ALIAS = "cubism.editor-swing-history.alt-manager.can-redo";

    /** Verified editor-swing-history constant {@code TABLE_CLASS_ALIAS}. */
    public static final String TABLE_CLASS_ALIAS = "cubism.editor-swing-history.table.class";
    /** Verified editor-swing-history constant {@code TABLE_UNDO_MANAGER_ALIAS}. */
    public static final String TABLE_UNDO_MANAGER_ALIAS = "cubism.editor-swing-history.table.undo-manager";
    /** Verified editor-swing-history constant {@code TABLE_PROCESS_KEY_EVENT_ALIAS}. */
    public static final String TABLE_PROCESS_KEY_EVENT_ALIAS = "cubism.editor-swing-history.table.process-key-event";
    /** Verified editor-swing-history constant {@code TABLE_CELL_EDITOR_CLASS_ALIAS}. */
    public static final String TABLE_CELL_EDITOR_CLASS_ALIAS = "cubism.editor-swing-history.table-cell-editor.class";
    /** Verified editor-swing-history constant {@code TABLE_CELL_EDITOR_STOP_CELL_EDITING_ALIAS}. */
    public static final String TABLE_CELL_EDITOR_STOP_CELL_EDITING_ALIAS =
            "cubism.editor-swing-history.table-cell-editor.stop-cell-editing";
    /** Verified editor-swing-history constant {@code TABLE_CHECKBOX_EDITOR_CLASS_ALIAS}. */
    public static final String TABLE_CHECKBOX_EDITOR_CLASS_ALIAS =
            "cubism.editor-swing-history.table-checkbox-editor.class";
    /** Verified editor-swing-history constant {@code TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS}. */
    public static final String TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS =
            "cubism.editor-swing-history.table-checkbox-editor.commit-edit";
    /** Verified editor-swing-history constant {@code TABLE_PARAM_DIALOG_BATCH_CHECK_CLASS_ALIAS}. */
    public static final String TABLE_PARAM_DIALOG_BATCH_CHECK_CLASS_ALIAS =
            "cubism.editor-swing-history.table-param-dialog-batch-check.class";
    /** Verified editor-swing-history constant {@code TABLE_PARAM_DIALOG_BATCH_CHECK_INVOKE_ALIAS}. */
    public static final String TABLE_PARAM_DIALOG_BATCH_CHECK_INVOKE_ALIAS =
            "cubism.editor-swing-history.table-param-dialog-batch-check.invoke";
    /** Verified editor-swing-history constant {@code TABLE_PARAM_DIALOG_BATCH_UNCHECK_CLASS_ALIAS}. */
    public static final String TABLE_PARAM_DIALOG_BATCH_UNCHECK_CLASS_ALIAS =
            "cubism.editor-swing-history.table-param-dialog-batch-uncheck.class";
    /** Verified editor-swing-history constant {@code TABLE_PARAM_DIALOG_BATCH_UNCHECK_INVOKE_ALIAS}. */
    public static final String TABLE_PARAM_DIALOG_BATCH_UNCHECK_INVOKE_ALIAS =
            "cubism.editor-swing-history.table-param-dialog-batch-uncheck.invoke";

    /** Verified editor-swing-history constant {@code BASE_EDIT_CLASS_ALIAS}. */
    public static final String BASE_EDIT_CLASS_ALIAS = "cubism.editor-swing-history.base-edit.class";
    /** Verified editor-swing-history constant {@code COMPOUND_EDIT_CLASS_ALIAS}. */
    public static final String COMPOUND_EDIT_CLASS_ALIAS = "cubism.editor-swing-history.compound-edit.class";
    /** Verified editor-swing-history constant {@code COMPOUND_EDIT_EDITS_FIELD_ALIAS}. */
    public static final String COMPOUND_EDIT_EDITS_FIELD_ALIAS = "cubism.editor-swing-history.compound-edit.children";
    /** Verified editor-swing-history constant {@code COMPOUND_EDIT_COUNT_METHOD_ALIAS}. */
    public static final String COMPOUND_EDIT_COUNT_METHOD_ALIAS = "cubism.editor-swing-history.compound-edit.count";

    /** Verified editor-swing-history constant {@code NATIVE_BRIDGE_CLASS_ALIAS}. */
    public static final String NATIVE_BRIDGE_CLASS_ALIAS = "cubism.editor-swing-history.bridge-wrapper.class";
    /** Verified editor-swing-history constant {@code NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS}. */
    public static final String NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS =
            "cubism.editor-swing-history.bridge-wrapper.wrapped-edit";

    /** Verified editor-swing-history constant {@code DOMAIN_ALIAS_PREFIX}. */
    public static final String DOMAIN_ALIAS_PREFIX = "cubism.editor-swing-history.domain.";
    /** Verified editor-swing-history constant {@code SUMMARY_ALIAS_PREFIX}. */
    public static final String SUMMARY_ALIAS_PREFIX = "cubism.editor-swing-history.summary.";

    // Tier-2 Physics sub-editor aliases (version-rotated across Cubism releases)
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_EDIT_CLASS_ALIAS}. */
    public static final String PHYSICS_SETTING_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.physics.setting-edit.class";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_EDIT_GUID_ALIAS}. */
    public static final String PHYSICS_SETTING_EDIT_GUID_ALIAS =
            "cubism.editor-swing-history.physics.setting-edit.guid";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_EDIT_SOURCE_SET_ALIAS}. */
    public static final String PHYSICS_SETTING_EDIT_SOURCE_SET_ALIAS =
            "cubism.editor-swing-history.physics.setting-edit.source-set";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_EDIT_BEFORE_ALIAS}. */
    public static final String PHYSICS_SETTING_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.physics.setting-edit.before";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_EDIT_AFTER_ALIAS}. */
    public static final String PHYSICS_SETTING_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.physics.setting-edit.after";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NAME_ALIAS}. */
    public static final String PHYSICS_SETTING_NAME_ALIAS = "cubism.editor-swing-history.physics.setting.name";

    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_EDIT_CLASS_ALIAS}. */
    public static final String PHYSICS_PRESET_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.physics.preset-edit.class";
    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_EDIT_TARGET_ALIAS}. */
    public static final String PHYSICS_PRESET_EDIT_TARGET_ALIAS =
            "cubism.editor-swing-history.physics.preset-edit.target";
    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_EDIT_BEFORE_ALIAS}. */
    public static final String PHYSICS_PRESET_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.physics.preset-edit.before";
    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_EDIT_AFTER_ALIAS}. */
    public static final String PHYSICS_PRESET_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.physics.preset-edit.after";
    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_MODEL_GROUP_ALIAS}. */
    public static final String PHYSICS_PRESET_MODEL_GROUP_ALIAS =
            "cubism.editor-swing-history.physics.preset.model-group";
    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_INPUT_GROUP_ALIAS}. */
    public static final String PHYSICS_PRESET_INPUT_GROUP_ALIAS =
            "cubism.editor-swing-history.physics.preset.input-group";
    /** Verified editor-swing-history constant {@code PHYSICS_PRESET_OUTPUT_GROUP_ALIAS}. */
    public static final String PHYSICS_PRESET_OUTPUT_GROUP_ALIAS =
            "cubism.editor-swing-history.physics.preset.output-group";

    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.physics.settings-set-edit.class";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SET_EDIT_TARGET_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_EDIT_TARGET_ALIAS =
            "cubism.editor-swing-history.physics.settings-set-edit.target";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SET_EDIT_BEFORE_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.physics.settings-set-edit.before";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SET_EDIT_AFTER_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.physics.settings-set-edit.after";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SET_FPS_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_FPS_ALIAS = "cubism.editor-swing-history.physics.settings-set.fps";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SET_SOURCES_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SET_SOURCES_ALIAS =
            "cubism.editor-swing-history.physics.settings-set.sources";

    // Tier-2 Template transform sub-editor aliases (version-rotated across Cubism releases)
    /** Verified editor-swing-history constant {@code TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS}. */
    public static final String TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.template.transform-edit.class";
    /** Verified editor-swing-history constant {@code TEMPLATE_TRANSFORM_EDIT_TARGET_ALIAS}. */
    public static final String TEMPLATE_TRANSFORM_EDIT_TARGET_ALIAS =
            "cubism.editor-swing-history.template.transform-edit.target";
    /** Verified editor-swing-history constant {@code TEMPLATE_TRANSFORM_EDIT_BEFORE_ALIAS}. */
    public static final String TEMPLATE_TRANSFORM_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.template.transform-edit.before";
    /** Verified editor-swing-history constant {@code TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS}. */
    public static final String TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.template.transform-edit.after";
    /** Verified editor-swing-history constant {@code TEMPLATE_AFFINE_M00_ALIAS}. */
    public static final String TEMPLATE_AFFINE_M00_ALIAS = "cubism.editor-swing-history.template.affine.m00";
    /** Verified editor-swing-history constant {@code TEMPLATE_AFFINE_M01_ALIAS}. */
    public static final String TEMPLATE_AFFINE_M01_ALIAS = "cubism.editor-swing-history.template.affine.m01";
    /** Verified editor-swing-history constant {@code TEMPLATE_AFFINE_M02_ALIAS}. */
    public static final String TEMPLATE_AFFINE_M02_ALIAS = "cubism.editor-swing-history.template.affine.m02";
    /** Verified editor-swing-history constant {@code TEMPLATE_AFFINE_M10_ALIAS}. */
    public static final String TEMPLATE_AFFINE_M10_ALIAS = "cubism.editor-swing-history.template.affine.m10";
    /** Verified editor-swing-history constant {@code TEMPLATE_AFFINE_M11_ALIAS}. */
    public static final String TEMPLATE_AFFINE_M11_ALIAS = "cubism.editor-swing-history.template.affine.m11";
    /** Verified editor-swing-history constant {@code TEMPLATE_AFFINE_M12_ALIAS}. */
    public static final String TEMPLATE_AFFINE_M12_ALIAS = "cubism.editor-swing-history.template.affine.m12";

    // Tier-2 Scene Blending sub-editor aliases
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_EDIT_CLASS_ALIAS}. */
    public static final String SCENE_BLENDING_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.scene-blending.settings-edit.class";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_EDIT_TARGET_ALIAS}. */
    public static final String SCENE_BLENDING_EDIT_TARGET_ALIAS =
            "cubism.editor-swing-history.scene-blending.settings-edit.target";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_EDIT_BEFORE_ALIAS}. */
    public static final String SCENE_BLENDING_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.scene-blending.settings-edit.before";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_EDIT_AFTER_ALIAS}. */
    public static final String SCENE_BLENDING_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.scene-blending.settings-edit.after";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_GUID_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_GUID_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.guid";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.playlists";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.scene-groups";

    // Tier-2 Texture Atlas editor aliases
    /** Verified editor-swing-history constant {@code ATLAS_ADD_ITEM_EDIT_CLASS_ALIAS}. */
    public static final String ATLAS_ADD_ITEM_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.atlas.add-item-edit.class";
    /** Verified editor-swing-history constant {@code ATLAS_ADD_ITEM_EDIT_INDEX_ALIAS}. */
    public static final String ATLAS_ADD_ITEM_EDIT_INDEX_ALIAS =
            "cubism.editor-swing-history.atlas.add-item-edit.index";
    /** Verified editor-swing-history constant {@code ATLAS_REMOVE_ITEM_EDIT_CLASS_ALIAS}. */
    public static final String ATLAS_REMOVE_ITEM_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.atlas.remove-item-edit.class";
    /** Verified editor-swing-history constant {@code ATLAS_REMOVE_ITEM_EDIT_INDEX_ALIAS}. */
    public static final String ATLAS_REMOVE_ITEM_EDIT_INDEX_ALIAS =
            "cubism.editor-swing-history.atlas.remove-item-edit.index";
    /** Verified editor-swing-history constant {@code ATLAS_LAYER_ORDER_EDIT_CLASS_ALIAS}. */
    public static final String ATLAS_LAYER_ORDER_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.atlas.layer-order-edit.class";
    /** Verified editor-swing-history constant {@code ATLAS_LAYER_ORDER_EDIT_BEFORE_INDEX_ALIAS}. */
    public static final String ATLAS_LAYER_ORDER_EDIT_BEFORE_INDEX_ALIAS =
            "cubism.editor-swing-history.atlas.layer-order-edit.before-index";
    /** Verified editor-swing-history constant {@code ATLAS_LAYER_ORDER_EDIT_AFTER_INDEX_ALIAS}. */
    public static final String ATLAS_LAYER_ORDER_EDIT_AFTER_INDEX_ALIAS =
            "cubism.editor-swing-history.atlas.layer-order-edit.after-index";
    /** Verified editor-swing-history constant {@code ATLAS_RESIZE_EDIT_CLASS_ALIAS}. */
    public static final String ATLAS_RESIZE_EDIT_CLASS_ALIAS = "cubism.editor-swing-history.atlas.resize-edit.class";
    /** Verified editor-swing-history constant {@code ATLAS_RESIZE_EDIT_BEFORE_WIDTH_ALIAS}. */
    public static final String ATLAS_RESIZE_EDIT_BEFORE_WIDTH_ALIAS =
            "cubism.editor-swing-history.atlas.resize-edit.before-width";
    /** Verified editor-swing-history constant {@code ATLAS_RESIZE_EDIT_BEFORE_HEIGHT_ALIAS}. */
    public static final String ATLAS_RESIZE_EDIT_BEFORE_HEIGHT_ALIAS =
            "cubism.editor-swing-history.atlas.resize-edit.before-height";
    /** Verified editor-swing-history constant {@code ATLAS_RESIZE_EDIT_AFTER_WIDTH_ALIAS}. */
    public static final String ATLAS_RESIZE_EDIT_AFTER_WIDTH_ALIAS =
            "cubism.editor-swing-history.atlas.resize-edit.after-width";
    /** Verified editor-swing-history constant {@code ATLAS_RESIZE_EDIT_AFTER_HEIGHT_ALIAS}. */
    public static final String ATLAS_RESIZE_EDIT_AFTER_HEIGHT_ALIAS =
            "cubism.editor-swing-history.atlas.resize-edit.after-height";
    /** Verified editor-swing-history constant {@code ATLAS_TAB_EDIT_CLASS_ALIAS}. */
    public static final String ATLAS_TAB_EDIT_CLASS_ALIAS = "cubism.editor-swing-history.atlas.tab-edit.class";
    /** Verified editor-swing-history constant {@code ATLAS_TAB_EDIT_BEFORE_INDEX_ALIAS}. */
    public static final String ATLAS_TAB_EDIT_BEFORE_INDEX_ALIAS =
            "cubism.editor-swing-history.atlas.tab-edit.before-index";
    /** Verified editor-swing-history constant {@code ATLAS_TAB_EDIT_AFTER_INDEX_ALIAS}. */
    public static final String ATLAS_TAB_EDIT_AFTER_INDEX_ALIAS =
            "cubism.editor-swing-history.atlas.tab-edit.after-index";

    // Tier-2 Movie timeline track edit aliases
    /** Verified editor-swing-history constant {@code MOVIE_ATTR_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_ATTR_EDIT_CLASS_ALIAS = "cubism.editor-swing-history.movie-track.attr-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_ATTR_EDIT_TARGET_ALIAS}. */
    public static final String MOVIE_ATTR_EDIT_TARGET_ALIAS =
            "cubism.editor-swing-history.movie-track.attr-edit.target";
    /** Verified editor-swing-history constant {@code MOVIE_ATTR_EDIT_BEFORE_ALIAS}. */
    public static final String MOVIE_ATTR_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.movie-track.attr-edit.before";
    /** Verified editor-swing-history constant {@code MOVIE_ATTR_EDIT_AFTER_ALIAS}. */
    public static final String MOVIE_ATTR_EDIT_AFTER_ALIAS = "cubism.editor-swing-history.movie-track.attr-edit.after";
    /** Verified editor-swing-history constant {@code MOVIE_ATTR_ID_ALIAS}. */
    public static final String MOVIE_ATTR_ID_ALIAS = "cubism.editor-swing-history.movie-track.attr.id";
    /** Verified editor-swing-history constant {@code MOVIE_ATTR_NAME_ALIAS}. */
    public static final String MOVIE_ATTR_NAME_ALIAS = "cubism.editor-swing-history.movie-track.attr.name";

    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_TRACK_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_TRACK_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.track";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.before-start";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.after-start";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.before-duration";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.after-duration";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.before-offset";
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.after-offset";

    /** Verified editor-swing-history constant {@code MOVIE_DURATION_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_DURATION_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.movie-track.duration-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_DURATION_EDIT_TRACK_ALIAS}. */
    public static final String MOVIE_DURATION_EDIT_TRACK_ALIAS =
            "cubism.editor-swing-history.movie-track.duration-edit.track";
    /** Verified editor-swing-history constant {@code MOVIE_DURATION_EDIT_BEFORE_ALIAS}. */
    public static final String MOVIE_DURATION_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.movie-track.duration-edit.before";
    /** Verified editor-swing-history constant {@code MOVIE_DURATION_EDIT_AFTER_ALIAS}. */
    public static final String MOVIE_DURATION_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.movie-track.duration-edit.after";

    /** Verified editor-swing-history constant {@code MOVIE_MARKER_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_MARKER_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.movie-track.marker-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_MARKER_EDIT_TRACK_ALIAS}. */
    public static final String MOVIE_MARKER_EDIT_TRACK_ALIAS =
            "cubism.editor-swing-history.movie-track.marker-edit.track";
    /** Verified editor-swing-history constant {@code MOVIE_MARKER_EDIT_BEFORE_ALIAS}. */
    public static final String MOVIE_MARKER_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.movie-track.marker-edit.before";
    /** Verified editor-swing-history constant {@code MOVIE_MARKER_EDIT_AFTER_ALIAS}. */
    public static final String MOVIE_MARKER_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.movie-track.marker-edit.after";

    /** Verified editor-swing-history constant {@code MOVIE_MEMBERSHIP_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_MEMBERSHIP_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.movie-track.membership-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_MEMBERSHIP_EDIT_TRACK_ALIAS}. */
    public static final String MOVIE_MEMBERSHIP_EDIT_TRACK_ALIAS =
            "cubism.editor-swing-history.movie-track.membership-edit.track";
    /** Verified editor-swing-history constant {@code MOVIE_MEMBERSHIP_EDIT_ADDED_ALIAS}. */
    public static final String MOVIE_MEMBERSHIP_EDIT_ADDED_ALIAS =
            "cubism.editor-swing-history.movie-track.membership-edit.added";
    /** Verified editor-swing-history constant {@code MOVIE_MEMBERSHIP_EDIT_INDEX_ALIAS}. */
    public static final String MOVIE_MEMBERSHIP_EDIT_INDEX_ALIAS =
            "cubism.editor-swing-history.movie-track.membership-edit.index";

    /** Verified editor-swing-history constant {@code MOVIE_RENAME_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_RENAME_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.movie-track.rename-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_RENAME_EDIT_TRACK_ALIAS}. */
    public static final String MOVIE_RENAME_EDIT_TRACK_ALIAS =
            "cubism.editor-swing-history.movie-track.rename-edit.track";
    /** Verified editor-swing-history constant {@code MOVIE_RENAME_EDIT_BEFORE_ALIAS}. */
    public static final String MOVIE_RENAME_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.movie-track.rename-edit.before";
    /** Verified editor-swing-history constant {@code MOVIE_RENAME_EDIT_AFTER_ALIAS}. */
    public static final String MOVIE_RENAME_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.movie-track.rename-edit.after";

    /** Verified editor-swing-history constant {@code MOVIE_START_EDIT_CLASS_ALIAS}. */
    public static final String MOVIE_START_EDIT_CLASS_ALIAS =
            "cubism.editor-swing-history.movie-track.start-edit.class";
    /** Verified editor-swing-history constant {@code MOVIE_START_EDIT_TRACK_ALIAS}. */
    public static final String MOVIE_START_EDIT_TRACK_ALIAS =
            "cubism.editor-swing-history.movie-track.start-edit.track";
    /** Verified editor-swing-history constant {@code MOVIE_START_EDIT_BEFORE_ALIAS}. */
    public static final String MOVIE_START_EDIT_BEFORE_ALIAS =
            "cubism.editor-swing-history.movie-track.start-edit.before";
    /** Verified editor-swing-history constant {@code MOVIE_START_EDIT_AFTER_ALIAS}. */
    public static final String MOVIE_START_EDIT_AFTER_ALIAS =
            "cubism.editor-swing-history.movie-track.start-edit.after";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_ID_ALIAS}. */
    public static final String MOVIE_TRACK_ID_ALIAS = "cubism.editor-swing-history.movie-track.track.id";
    /** Verified editor-swing-history constant {@code MOVIE_TRACK_NAME_ALIAS}. */
    public static final String MOVIE_TRACK_NAME_ALIAS = "cubism.editor-swing-history.movie-track.track.name";

    /** Verified editor-swing-history constant {@code REQUIRED_HOOK_ALIASES}. */
    public static final Set<String> REQUIRED_HOOK_ALIASES = Set.of(
            MANAGER_ADD_EDIT_ALIAS,
            MANAGER_UNDO_ALIAS,
            MANAGER_REDO_ALIAS,
            MANAGER_UNDO_OR_REDO_ALIAS,
            MANAGER_DISCARD_ALL_EDITS_ALIAS,
            MANAGER_RECORDING_ENABLED_ALIAS,
            MANAGER_GROUP_ACTIVE_ALIAS,
            MANAGER_END_GROUP_ALIAS);

    /** Verified editor-swing-history constant {@code ALT_MANAGER_HOOK_ALIASES}. */
    public static final Set<String> ALT_MANAGER_HOOK_ALIASES = Set.of(
            ALT_MANAGER_ADD_EDIT_ALIAS,
            ALT_MANAGER_UNDO_ALIAS,
            ALT_MANAGER_REDO_ALIAS,
            ALT_MANAGER_DISCARD_ALL_EDITS_ALIAS);

    /** Verified editor-swing-history constant {@code TABLE_HOOK_ALIASES}. */
    public static final Set<String> TABLE_HOOK_ALIASES = Set.of(
            TABLE_CLASS_ALIAS,
            TABLE_UNDO_MANAGER_ALIAS,
            TABLE_PROCESS_KEY_EVENT_ALIAS,
            TABLE_CELL_EDITOR_CLASS_ALIAS,
            TABLE_CELL_EDITOR_STOP_CELL_EDITING_ALIAS,
            TABLE_CHECKBOX_EDITOR_CLASS_ALIAS,
            TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS);

    /** Verified editor-swing-history constant {@code TABLE_PARAM_DIALOG_BATCH_HOOK_ALIASES}. */
    public static final Set<String> TABLE_PARAM_DIALOG_BATCH_HOOK_ALIASES = Set.of(
            TABLE_PARAM_DIALOG_BATCH_CHECK_CLASS_ALIAS,
            TABLE_PARAM_DIALOG_BATCH_CHECK_INVOKE_ALIAS,
            TABLE_PARAM_DIALOG_BATCH_UNCHECK_CLASS_ALIAS,
            TABLE_PARAM_DIALOG_BATCH_UNCHECK_INVOKE_ALIAS);

    /** Verified editor-swing-history constant {@code MANAGER_INTERFACE_READ_ALIASES}. */
    public static final Set<String> MANAGER_INTERFACE_READ_ALIASES = Set.of(
            MANAGER_INTERFACE_CLASS_ALIAS,
            MANAGER_INTERFACE_EDITS_ALIAS,
            MANAGER_INTERFACE_CAN_UNDO_ALIAS,
            MANAGER_INTERFACE_CAN_REDO_ALIAS);

    /** Verified editor-swing-history constant {@code REQUIRED_INGRESS_ALIASES}. */
    public static final Set<String> REQUIRED_INGRESS_ALIASES = Set.of(
            MANAGER_CLASS_ALIAS,
            MANAGER_ADD_EDIT_ALIAS,
            MANAGER_UNDO_ALIAS,
            MANAGER_REDO_ALIAS,
            MANAGER_UNDO_OR_REDO_ALIAS,
            MANAGER_DISCARD_ALL_EDITS_ALIAS,
            MANAGER_EDITS_ALIAS,
            MANAGER_CAN_UNDO_ALIAS,
            MANAGER_CAN_REDO_ALIAS,
            MANAGER_RECORDING_ENABLED_ALIAS,
            MANAGER_GROUP_ACTIVE_ALIAS,
            MANAGER_END_GROUP_ALIAS,
            MANAGER_INTERFACE_CLASS_ALIAS,
            MANAGER_INTERFACE_EDITS_ALIAS,
            MANAGER_INTERFACE_CAN_UNDO_ALIAS,
            MANAGER_INTERFACE_CAN_REDO_ALIAS,
            ALT_MANAGER_CLASS_ALIAS,
            ALT_MANAGER_ADD_EDIT_ALIAS,
            ALT_MANAGER_UNDO_ALIAS,
            ALT_MANAGER_REDO_ALIAS,
            ALT_MANAGER_DISCARD_ALL_EDITS_ALIAS,
            ALT_MANAGER_EDITS_ALIAS,
            ALT_MANAGER_CAN_UNDO_ALIAS,
            ALT_MANAGER_CAN_REDO_ALIAS,
            TABLE_CLASS_ALIAS,
            TABLE_UNDO_MANAGER_ALIAS,
            TABLE_PROCESS_KEY_EVENT_ALIAS,
            TABLE_CELL_EDITOR_CLASS_ALIAS,
            TABLE_CELL_EDITOR_STOP_CELL_EDITING_ALIAS,
            TABLE_CHECKBOX_EDITOR_CLASS_ALIAS,
            TABLE_CHECKBOX_EDITOR_COMMIT_EDIT_ALIAS,
            BASE_EDIT_CLASS_ALIAS,
            COMPOUND_EDIT_CLASS_ALIAS,
            COMPOUND_EDIT_EDITS_FIELD_ALIAS,
            COMPOUND_EDIT_COUNT_METHOD_ALIAS,
            NATIVE_BRIDGE_CLASS_ALIAS,
            NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS);

    /** Verified editor-swing-history constant {@code CAPABILITY_IDS}. */
    public static final Set<String> CAPABILITY_IDS = Set.of(CAPABILITY_SWING_INGRESS, CAPABILITY_SWING_SEMANTIC_READ);

    private static final String RESOURCE_PREFIX = "META-INF/turboism/verification/cubism-";
    private static final String RESOURCE_SUFFIX = "-editor-swing-history.json";

    private static final Map<VerifiedMemberResolver, Optional<VerifiedMemberResolver>> CACHE = new WeakHashMap<>();

    private EditorSwingHistorySliceLoader() {}

    /**
     * Resolves the verified {@code editor-swing-history} slice resolver for {@code editorResolver}.
     *
     * @param editorResolver the admitted {@code editor-model} resolver
     * @return verified {@code editor-swing-history} resolver, or empty when unavailable
     */
    public static Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        synchronized (CACHE) {
            final Optional<VerifiedMemberResolver> cached = CACHE.get(editorResolver);
            if (cached != null) {
                return cached;
            }
        }
        final Optional<VerifiedMemberResolver> loaded =
                loadUncached(editorResolver.admittedCubismVersion(), editorResolver.hostClassLoader());
        synchronized (CACHE) {
            CACHE.put(editorResolver, loaded);
        }
        return loaded;
    }

    /**
     * Loads an {@code editor-swing-history} {@link VerifiedMemberResolver} for an explicit reviewed
     * Cubism version and host {@link ClassLoader}.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @param hostClassLoader host class loader to bind resolved members against
     * @return verified resolver, or empty when the version is unreviewed or its record is absent
     */
    public static Optional<VerifiedMemberResolver> loadForVersion(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        return loadUncached(cubismVersion, hostClassLoader);
    }

    private static Optional<VerifiedMemberResolver> loadUncached(
            final String cubismVersion, final ClassLoader hostClassLoader) {
        if (cubismVersion == null
                || cubismVersion.isBlank()
                || !DeformerLifecycleVerificationManifest.reviewedCubismVersions()
                        .contains(cubismVersion)) {
            return Optional.empty();
        }
        final String fileName = "cubism-" + cubismVersion + RESOURCE_SUFFIX;
        final String resourcePath = RESOURCE_PREFIX + cubismVersion + RESOURCE_SUFFIX;
        final byte[] bytes = readVerificationRecordBytes(resourcePath, fileName);
        if (bytes == null) {
            return Optional.empty();
        }
        final StaticVerificationRecord record;
        try {
            record = new StaticVerificationRecordLoader()
                    .load(bytes, resourcePath)
                    .record();
        } catch (IOException | IllegalArgumentException ignored) {
            return Optional.empty();
        }
        final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
        final List<StaticSelectorResult> results =
                new ArrayList<>(record.selectors().size());
        for (final StaticSelector selector : record.selectors()) {
            selectors.put(selector.alias(), selector);
            results.add(new StaticSelectorResult(selector, StaticVerificationStatus.VERIFIED_STATIC, "verified"));
        }
        if (!selectors.keySet().containsAll(REQUIRED_INGRESS_ALIASES)) {
            return Optional.empty();
        }
        final StaticVerificationReport report =
                new StaticVerificationReport(record.artifact(), record.artifact(), true, results);
        final VerifiedAccessPlan plan = VerifiedAccessPlan.from(record, report);
        if (!plan.authorizesFeatureSet(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_INGRESS_ALIASES)) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedMemberResolver(plan, hostClassLoader));
    }

    private static byte[] readVerificationRecordBytes(final String resourcePath, final String fileName) {
        final ClassLoader loader = EditorSwingHistorySliceLoader.class.getClassLoader();
        try (InputStream stream = loader != null
                ? loader.getResourceAsStream(resourcePath)
                : ClassLoader.getSystemResourceAsStream(resourcePath)) {
            if (stream != null) {
                return stream.readAllBytes();
            }
        } catch (IOException ignored) {
            return null;
        }
        final String testDir = System.getProperty("turboism.test.verificationDir");
        if (testDir != null && !testDir.isBlank()) {
            final java.nio.file.Path path = java.nio.file.Path.of(testDir, fileName);
            if (java.nio.file.Files.isRegularFile(path)) {
                try {
                    return java.nio.file.Files.readAllBytes(path);
                } catch (IOException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}

package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedSliceLoaderSupport;
import java.util.Optional;
import java.util.Set;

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
    /** Verified editor-swing-history constant {@code SUMMARY_ID_VALUE_ALIAS}. */
    public static final String SUMMARY_ID_VALUE_ALIAS = "cubism.editor-swing-history.summary.id.value";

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
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_ENABLE_ALIAS}. */
    public static final String PHYSICS_SETTING_ENABLE_ALIAS = "cubism.editor-swing-history.physics.setting.enable";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_INPUTS_ALIAS}. */
    public static final String PHYSICS_SETTING_INPUTS_ALIAS = "cubism.editor-swing-history.physics.setting.inputs";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_OUTPUTS_ALIAS}. */
    public static final String PHYSICS_SETTING_OUTPUTS_ALIAS = "cubism.editor-swing-history.physics.setting.outputs";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_VERTICES_ALIAS}. */
    public static final String PHYSICS_SETTING_VERTICES_ALIAS = "cubism.editor-swing-history.physics.setting.vertices";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_TOTAL_ANGLE_ALIAS}. */
    public static final String PHYSICS_SETTING_TOTAL_ANGLE_ALIAS =
            "cubism.editor-swing-history.physics.setting.total-angle";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NORMALIZED_POSITION_MIN_ALIAS}. */
    public static final String PHYSICS_SETTING_NORMALIZED_POSITION_MIN_ALIAS =
            "cubism.editor-swing-history.physics.setting.normalized-position-min";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NORMALIZED_POSITION_DEFAULT_ALIAS}. */
    public static final String PHYSICS_SETTING_NORMALIZED_POSITION_DEFAULT_ALIAS =
            "cubism.editor-swing-history.physics.setting.normalized-position-default";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NORMALIZED_POSITION_MAX_ALIAS}. */
    public static final String PHYSICS_SETTING_NORMALIZED_POSITION_MAX_ALIAS =
            "cubism.editor-swing-history.physics.setting.normalized-position-max";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NORMALIZED_ANGLE_MIN_ALIAS}. */
    public static final String PHYSICS_SETTING_NORMALIZED_ANGLE_MIN_ALIAS =
            "cubism.editor-swing-history.physics.setting.normalized-angle-min";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NORMALIZED_ANGLE_DEFAULT_ALIAS}. */
    public static final String PHYSICS_SETTING_NORMALIZED_ANGLE_DEFAULT_ALIAS =
            "cubism.editor-swing-history.physics.setting.normalized-angle-default";
    /** Verified editor-swing-history constant {@code PHYSICS_SETTING_NORMALIZED_ANGLE_MAX_ALIAS}. */
    public static final String PHYSICS_SETTING_NORMALIZED_ANGLE_MAX_ALIAS =
            "cubism.editor-swing-history.physics.setting.normalized-angle-max";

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
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_GUID_UUID_STRING_ALIAS}. */
    public static final String SCENE_BLENDING_GUID_UUID_STRING_ALIAS =
            "cubism.editor-swing-history.scene-blending.guid.uuid-string";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.playlists";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.scene-groups";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_SELECTED_PLAYLIST_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_SELECTED_PLAYLIST_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.selected-playlist";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SOURCE_SELECTED_SCENE_GROUP_ALIAS}. */
    public static final String SCENE_BLENDING_SOURCE_SELECTED_SCENE_GROUP_ALIAS =
            "cubism.editor-swing-history.scene-blending.source.selected-scene-group";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS}. */
    public static final String SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS =
            "cubism.editor-swing-history.scene-blending.playlist-data.guid";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS}. */
    public static final String SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS =
            "cubism.editor-swing-history.scene-blending.playlist-data.name";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS}. */
    public static final String SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS =
            "cubism.editor-swing-history.scene-blending.playlist-data.list";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_PLAYLIST_ITEM_DATA_GUID_ALIAS}. */
    public static final String SCENE_BLENDING_PLAYLIST_ITEM_DATA_GUID_ALIAS =
            "cubism.editor-swing-history.scene-blending.playlist-item-data.guid";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_DATA_GUID_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_DATA_GUID_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-data.guid";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_DATA_NAME_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_DATA_NAME_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-data.name";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_DATA_LIST_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_DATA_LIST_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-data.list";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_SCENE_GUID_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_SCENE_GUID_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.scene-guid";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_TYPE_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_TYPE_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.type";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_WEIGHT_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_ITEM_DATA_WEIGHT_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.weight";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_OVERWRITE_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-item-type.overwrite";
    /** Verified editor-swing-history constant {@code SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS}. */
    public static final String SCENE_BLENDING_SCENE_GROUP_ITEM_TYPE_ADDITIVE_ALIAS =
            "cubism.editor-swing-history.scene-blending.scene-group-item-type.additive";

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
    /** Verified editor-swing-history constant {@code MOVIE_BOUNDS_EDIT_UNDO_ALIAS}. */
    public static final String MOVIE_BOUNDS_EDIT_UNDO_ALIAS =
            "cubism.editor-swing-history.movie-track.bounds-edit.undo";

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
    /** Verified editor-swing-history constant {@code MOVIE_DURATION_EDIT_UNDO_ALIAS}. */
    public static final String MOVIE_DURATION_EDIT_UNDO_ALIAS =
            "cubism.editor-swing-history.movie-track.duration-edit.undo";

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
    /** Verified editor-swing-history constant {@code MOVIE_START_EDIT_UNDO_ALIAS}. */
    public static final String MOVIE_START_EDIT_UNDO_ALIAS = "cubism.editor-swing-history.movie-track.start-edit.undo";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_ID_ALIAS}. */
    public static final String MOVIE_TRACK_ID_ALIAS = "cubism.editor-swing-history.movie-track.track.id";
    /** Verified editor-swing-history constant {@code MOVIE_TRACK_NAME_ALIAS}. */
    public static final String MOVIE_TRACK_NAME_ALIAS = "cubism.editor-swing-history.movie-track.track.name";
    /** Verified editor-swing-history constant {@code MOVIE_EFFECT_ID_ALIAS}. */
    public static final String MOVIE_EFFECT_ID_ALIAS = "cubism.editor-swing-history.movie-editor.effect.id";
    /** Verified editor-swing-history constant {@code MOVIE_EFFECT_NAME_ALIAS}. */
    public static final String MOVIE_EFFECT_NAME_ALIAS = "cubism.editor-swing-history.movie-editor.effect.name";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_SCENE_MOVIE_INFO_ALIAS}. */
    public static final String MOVIE_EDITOR_SCENE_MOVIE_INFO_ALIAS =
            "cubism.editor-swing-history.movie-editor.scene.movie-info";
    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_SCENE_BOUNDS_EDIT_UNDO_ALIAS}. */
    public static final String MOVIE_EDITOR_SCENE_BOUNDS_EDIT_UNDO_ALIAS =
            "cubism.editor-swing-history.movie-editor.scene-bounds-edit.undo";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_MOVIE_INFO_DURATION_ALIAS}. */
    public static final String MOVIE_EDITOR_MOVIE_INFO_DURATION_ALIAS =
            "cubism.editor-swing-history.movie-editor.movie-info.duration";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_START_ALIAS}. */
    public static final String MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_START_ALIAS =
            "cubism.editor-swing-history.movie-editor.movie-info.workspace-start";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_END_ALIAS}. */
    public static final String MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_END_ALIAS =
            "cubism.editor-swing-history.movie-editor.movie-info.workspace-end";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_TRACK_VISUAL_HANDLER_ALIAS}. */
    public static final String MOVIE_EDITOR_TRACK_VISUAL_HANDLER_ALIAS =
            "cubism.editor-swing-history.movie-editor.track.visual-handler";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_VISUAL_HANDLER_SNAPSHOT_ALIAS}. */
    public static final String MOVIE_EDITOR_VISUAL_HANDLER_SNAPSHOT_ALIAS =
            "cubism.editor-swing-history.movie-editor.visual-handler.snapshot";

    /** Verified editor-swing-history constant {@code MOVIE_EDITOR_TEXT_TRACK_TEXT_LAYER_ALIAS}. */
    public static final String MOVIE_EDITOR_TEXT_TRACK_TEXT_LAYER_ALIAS =
            "cubism.editor-swing-history.movie-editor.text-track.text-layer";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_START_METHOD_ALIAS}. */
    public static final String MOVIE_TRACK_START_METHOD_ALIAS = "cubism.editor-swing-history.movie-track.track.start";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_DURATION_METHOD_ALIAS}. */
    public static final String MOVIE_TRACK_DURATION_METHOD_ALIAS =
            "cubism.editor-swing-history.movie-track.track.duration";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_INTERNAL_OFFSET_METHOD_ALIAS}. */
    public static final String MOVIE_TRACK_INTERNAL_OFFSET_METHOD_ALIAS =
            "cubism.editor-swing-history.movie-track.track.internal-offset";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_VISIBLE_METHOD_ALIAS}. */
    public static final String MOVIE_TRACK_VISIBLE_METHOD_ALIAS =
            "cubism.editor-swing-history.movie-track.track.visible";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_EDITABLE_METHOD_ALIAS}. */
    public static final String MOVIE_TRACK_EDITABLE_METHOD_ALIAS =
            "cubism.editor-swing-history.movie-track.track.editable";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_STATE_SNAPSHOT_VISIBLE_ALIAS}. */
    public static final String MOVIE_TRACK_STATE_SNAPSHOT_VISIBLE_ALIAS =
            "cubism.editor-swing-history.movie-track.state-snapshot.visible";

    /** Verified editor-swing-history constant {@code MOVIE_TRACK_STATE_SNAPSHOT_EDITABLE_ALIAS}. */
    public static final String MOVIE_TRACK_STATE_SNAPSHOT_EDITABLE_ALIAS =
            "cubism.editor-swing-history.movie-track.state-snapshot.editable";

    /** Verified editor-swing-history constant {@code PHYSICS_SETTINGS_SOURCE_SET_GET_BY_GUID_ALIAS}. */
    public static final String PHYSICS_SETTINGS_SOURCE_SET_GET_BY_GUID_ALIAS =
            "cubism.editor-swing-history.physics.settings-source-set.get-by-guid";

    /** Verified editor-swing-history constant {@code SWING_UI_CELL_EDIT_TABLE_ALIAS}. */
    public static final String SWING_UI_CELL_EDIT_TABLE_ALIAS = "cubism.editor-swing-history.swing-ui.cell-edit.table";

    /** Verified editor-swing-history constant {@code DESIGN_LAYER_LAYER_REF_METHOD_ALIAS}. */
    public static final String DESIGN_LAYER_LAYER_REF_METHOD_ALIAS =
            "cubism.editor-swing-history.design-layer.layer.layer-ref";

    /** Verified editor-swing-history constant {@code LEGACY_UI_APP_REGISTRY_ALIAS}. */
    public static final String LEGACY_UI_APP_REGISTRY_ALIAS = "cubism.editor-swing-history.legacy-ui.app.registry";

    /** Verified editor-swing-history constant {@code LEGACY_UI_REGISTRY_LOOKUP_ALIAS}. */
    public static final String LEGACY_UI_REGISTRY_LOOKUP_ALIAS =
            "cubism.editor-swing-history.legacy-ui.registry.lookup";

    /** Verified editor-swing-history constant {@code LEGACY_UI_COLOR_PARAM_GET_COLOR_ALIAS}. */
    public static final String LEGACY_UI_COLOR_PARAM_GET_COLOR_ALIAS =
            "cubism.editor-swing-history.legacy-ui.color-param.get-color";

    /** Verified editor-swing-history constant {@code LEGACY_UI_POINT_SHAPE_FILL_GET_PAINT_ALIAS}. */
    public static final String LEGACY_UI_POINT_SHAPE_FILL_GET_PAINT_ALIAS =
            "cubism.editor-swing-history.legacy-ui.point-shape-fill.get-paint";

    /** Verified editor-swing-history constant {@code LEGACY_UI_POINT_SHAPE_FILL_GET_STROKE_COLOR_ALIAS}. */
    public static final String LEGACY_UI_POINT_SHAPE_FILL_GET_STROKE_COLOR_ALIAS =
            "cubism.editor-swing-history.legacy-ui.point-shape-fill.get-stroke-color";

    /** Verified editor-swing-history constant {@code LEGACY_UI_TEXTURE_EDITOR_CONTROLLER_ALIAS}. */
    public static final String LEGACY_UI_TEXTURE_EDITOR_CONTROLLER_ALIAS =
            "cubism.editor-swing-history.legacy-ui.texture-editor.controller";

    /** Verified editor-swing-history constant {@code LEGACY_UI_TEXTURE_CONTROLLER_MANAGER_ALIAS}. */
    public static final String LEGACY_UI_TEXTURE_CONTROLLER_MANAGER_ALIAS =
            "cubism.editor-swing-history.legacy-ui.texture-controller.manager";

    /** Verified editor-swing-history constant {@code LEGACY_UI_TEXTURE_MANAGER_PAGES_ALIAS}. */
    public static final String LEGACY_UI_TEXTURE_MANAGER_PAGES_ALIAS =
            "cubism.editor-swing-history.legacy-ui.texture-manager.pages";

    /** Verified editor-swing-history constant {@code LEGACY_UI_TEXTURE_PAGE_IMAGE_ALIAS}. */
    public static final String LEGACY_UI_TEXTURE_PAGE_IMAGE_ALIAS =
            "cubism.editor-swing-history.legacy-ui.texture-page.image";

    /** Verified editor-swing-history constant {@code LEGACY_UI_LD_IMAGE_BUFFERED_IMAGE_ALIAS}. */
    public static final String LEGACY_UI_LD_IMAGE_BUFFERED_IMAGE_ALIAS =
            "cubism.editor-swing-history.legacy-ui.ld-image.buffered-image";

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

    /** Verified editor-swing-history constant {@code LAZY_PRIMITIVE_AFTER_UNDO_HOOK_ALIASES}. */
    public static final Set<String> LAZY_PRIMITIVE_AFTER_UNDO_HOOK_ALIASES = Set.of(
            MOVIE_START_EDIT_UNDO_ALIAS,
            MOVIE_DURATION_EDIT_UNDO_ALIAS,
            MOVIE_BOUNDS_EDIT_UNDO_ALIAS,
            MOVIE_EDITOR_SCENE_BOUNDS_EDIT_UNDO_ALIAS);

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

    private static final VerifiedSliceLoaderSupport LOADER = new VerifiedSliceLoaderSupport(
            "-editor-swing-history.json",
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_INGRESS_ALIASES,
            DeformerLifecycleVerificationManifest::reviewedCubismVersions);

    private EditorSwingHistorySliceLoader() {}

    /**
     * Resolves the verified {@code editor-swing-history} slice resolver for {@code editorResolver}.
     *
     * @param editorResolver the admitted {@code editor-model} resolver
     * @return verified {@code editor-swing-history} resolver, or empty when unavailable
     */
    public static Optional<VerifiedMemberResolver> resolveFor(final VerifiedMemberResolver editorResolver) {
        return LOADER.resolveFor(editorResolver);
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
        return LOADER.loadForVersion(cubismVersion, hostClassLoader);
    }
}

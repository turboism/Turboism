package dev.turboism.adapter.cubism.command.export;

import java.util.List;
import java.util.function.Predicate;

/**
 * Verified host selector alias constants and availability checks for the decomposed modal-free
 * part-package import orchestrator.
 */
public final class VerifiedPartPackageImportOperations {

    private VerifiedPartPackageImportOperations() {}

    /** Verified host alias {@code cubism.editor-command.file.part-package.art-mesh-source}. */
    public static final String PART_PACKAGE_ART_MESH_SOURCE = "cubism.editor-command.file.part-package.art-mesh-source";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-source}. */
    public static final String PART_PACKAGE_DEFORMER_SOURCE = "cubism.editor-command.file.part-package.deformer-source";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-source}. */
    public static final String PART_PACKAGE_ART_PATH_SOURCE = "cubism.editor-command.file.part-package.art-path-source";
    /** Verified host alias {@code cubism.editor-command.file.part-package.drawable-source}. */
    public static final String PART_PACKAGE_DRAWABLE_SOURCE = "cubism.editor-command.file.part-package.drawable-source";
    /** Verified host alias {@code cubism.editor-command.file.part-package.drawable-guid}. */
    public static final String PART_PACKAGE_DRAWABLE_GUID = "cubism.editor-command.file.part-package.drawable-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.glue-source}. */
    public static final String PART_PACKAGE_GLUE_SOURCE = "cubism.editor-command.file.part-package.glue-source";
    /** Verified host alias {@code cubism.editor-command.file.part-package.controller-extension}. */
    public static final String PART_PACKAGE_CONTROLLER_EXTENSION =
            "cubism.editor-command.file.part-package.controller-extension";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-binding-extension}. */
    public static final String PART_PACKAGE_ART_PATH_BINDING_EXTENSION =
            "cubism.editor-command.file.part-package.art-path-binding-extension";
    /** Verified host alias {@code cubism.editor-command.file.part-package.edit-mode-current-model}. */
    public static final String PART_PACKAGE_EDIT_MODE_CURRENT_MODEL =
            "cubism.editor-command.file.part-package.edit-mode-current-model";
    /** Verified host alias {@code cubism.editor-command.file.part-package.edit-mode-doc}. */
    public static final String PART_PACKAGE_EDIT_MODE_DOC = "cubism.editor-command.file.part-package.edit-mode-doc";
    /** Verified host alias {@code cubism.editor-command.file.part-package.edit-mode-begin-edit}. */
    public static final String PART_PACKAGE_EDIT_MODE_BEGIN_EDIT =
            "cubism.editor-command.file.part-package.edit-mode-begin-edit";
    /** Verified host alias {@code cubism.editor-command.file.part-package.edit-mode-end-edit}. */
    public static final String PART_PACKAGE_EDIT_MODE_END_EDIT =
            "cubism.editor-command.file.part-package.edit-mode-end-edit";
    /** Verified host alias {@code cubism.editor-command.file.part-package.doc-file-instance-guid}. */
    public static final String PART_PACKAGE_DOC_FILE_INSTANCE_GUID =
            "cubism.editor-command.file.part-package.doc-file-instance-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.group-undo-plus-assign}. */
    public static final String PART_PACKAGE_GROUP_UNDO_PLUS_ASSIGN =
            "cubism.editor-command.file.part-package.group-undo-plus-assign";
    /** Verified host alias {@code cubism.editor-command.file.part-package.group-undo-undo}. */
    public static final String PART_PACKAGE_GROUP_UNDO_UNDO = "cubism.editor-command.file.part-package.group-undo-undo";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-reinit}. */
    public static final String PART_PACKAGE_MODEL_REINIT = "cubism.editor-command.file.part-package.model-reinit";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-parameter-set}. */
    public static final String PART_PACKAGE_MODEL_PARAMETER_SET =
            "cubism.editor-command.file.part-package.model-parameter-set";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-all-art-meshes}. */
    public static final String PART_PACKAGE_MODEL_ALL_ART_MESHES =
            "cubism.editor-command.file.part-package.model-all-art-meshes";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-all-art-paths}. */
    public static final String PART_PACKAGE_MODEL_ALL_ART_PATHS =
            "cubism.editor-command.file.part-package.model-all-art-paths";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-all-objects}. */
    public static final String PART_PACKAGE_MODEL_ALL_OBJECTS =
            "cubism.editor-command.file.part-package.model-all-objects";
    /** Verified host alias {@code cubism.editor-command.file.part-package.controllable-get-guid}. */
    public static final String PART_PACKAGE_CONTROLLABLE_GET_GUID =
            "cubism.editor-command.file.part-package.controllable-get-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-source-setup}. */
    public static final String PART_PACKAGE_MODEL_SOURCE_SETUP =
            "cubism.editor-command.file.part-package.model-source-setup";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-source-update-instances}. */
    public static final String PART_PACKAGE_MODEL_SOURCE_UPDATE_INSTANCES =
            "cubism.editor-command.file.part-package.model-source-update-instances";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-source-all-art-paths}. */
    public static final String PART_PACKAGE_MODEL_SOURCE_ALL_ART_PATHS =
            "cubism.editor-command.file.part-package.model-source-all-art-paths";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-source-brush-setting}. */
    public static final String PART_PACKAGE_MODEL_SOURCE_BRUSH_SETTING =
            "cubism.editor-command.file.part-package.model-source-brush-setting";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-source-texture-manager}. */
    public static final String PART_PACKAGE_MODEL_SOURCE_TEXTURE_MANAGER =
            "cubism.editor-command.file.part-package.model-source-texture-manager";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-handler-apply-deformers}. */
    public static final String PART_PACKAGE_MODEL_HANDLER_APPLY_DEFORMERS =
            "cubism.editor-command.file.part-package.model-handler-apply-deformers";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-handler-apply-param}. */
    public static final String PART_PACKAGE_MODEL_HANDLER_APPLY_PARAM =
            "cubism.editor-command.file.part-package.model-handler-apply-param";
    /** Verified host alias {@code cubism.editor-command.file.part-package.data-file-instance-guid}. */
    public static final String PART_PACKAGE_DATA_FILE_INSTANCE_GUID =
            "cubism.editor-command.file.part-package.data-file-instance-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.data-is-consumed}. */
    public static final String PART_PACKAGE_DATA_IS_CONSUMED =
            "cubism.editor-command.file.part-package.data-is-consumed";
    /** Verified host alias {@code cubism.editor-command.file.part-package.data-set-consumed}. */
    public static final String PART_PACKAGE_DATA_SET_CONSUMED =
            "cubism.editor-command.file.part-package.data-set-consumed";
    /** Verified host alias {@code cubism.editor-command.file.part-package.data-changed-image-guid-map}. */
    public static final String PART_PACKAGE_DATA_CHANGED_IMAGE_GUID_MAP =
            "cubism.editor-command.file.part-package.data-changed-image-guid-map";
    /** Verified host alias {@code cubism.editor-command.file.part-package.data-remap-image-guid}. */
    public static final String PART_PACKAGE_DATA_REMAP_IMAGE_GUID =
            "cubism.editor-command.file.part-package.data-remap-image-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-import-brushes}. */
    public static final String PART_PACKAGE_COMPANION_IMPORT_BRUSHES =
            "cubism.editor-command.file.part-package.companion-import-brushes";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-collect-parent-deformers}. */
    public static final String PART_PACKAGE_COMPANION_COLLECT_PARENT_DEFORMERS =
            "cubism.editor-command.file.part-package.companion-collect-parent-deformers";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-collect-parent-parts}. */
    public static final String PART_PACKAGE_COMPANION_COLLECT_PARENT_PARTS =
            "cubism.editor-command.file.part-package.companion-collect-parent-parts";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-import-param-groups}. */
    public static final String PART_PACKAGE_COMPANION_IMPORT_PARAM_GROUPS =
            "cubism.editor-command.file.part-package.companion-import-param-groups";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-import-params}. */
    public static final String PART_PACKAGE_COMPANION_IMPORT_PARAMS =
            "cubism.editor-command.file.part-package.companion-import-params";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-insert-object}. */
    public static final String PART_PACKAGE_COMPANION_INSERT_OBJECT =
            "cubism.editor-command.file.part-package.companion-insert-object";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-insert-target-deformers}. */
    public static final String PART_PACKAGE_COMPANION_INSERT_TARGET_DEFORMERS =
            "cubism.editor-command.file.part-package.companion-insert-target-deformers";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-wrap-root-deformer}. */
    public static final String PART_PACKAGE_COMPANION_WRAP_ROOT_DEFORMER =
            "cubism.editor-command.file.part-package.companion-wrap-root-deformer";
    /** Verified host alias {@code cubism.editor-command.file.part-package.companion-resolve-drawable-guid}. */
    public static final String PART_PACKAGE_COMPANION_RESOLVE_DRAWABLE_GUID =
            "cubism.editor-command.file.part-package.companion-resolve-drawable-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.remapper-create}. */
    public static final String PART_PACKAGE_REMAPPER_CREATE = "cubism.editor-command.file.part-package.remapper-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.remapper-guid-map}. */
    public static final String PART_PACKAGE_REMAPPER_GUID_MAP =
            "cubism.editor-command.file.part-package.remapper-guid-map";
    /** Verified host alias {@code cubism.editor-command.file.part-package.remapper-record-id}. */
    public static final String PART_PACKAGE_REMAPPER_RECORD_ID =
            "cubism.editor-command.file.part-package.remapper-record-id";
    /** Verified host alias {@code cubism.editor-command.file.part-package.remapper-record-guid}. */
    public static final String PART_PACKAGE_REMAPPER_RECORD_GUID =
            "cubism.editor-command.file.part-package.remapper-record-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.remapper-apply-id}. */
    public static final String PART_PACKAGE_REMAPPER_APPLY_ID =
            "cubism.editor-command.file.part-package.remapper-apply-id";
    /** Verified host alias {@code cubism.editor-command.file.part-package.remapper-regenerate-guid}. */
    public static final String PART_PACKAGE_REMAPPER_REGENERATE_GUID =
            "cubism.editor-command.file.part-package.remapper-regenerate-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.clipboard-ctx-begin}. */
    public static final String PART_PACKAGE_CLIPBOARD_CTX_BEGIN =
            "cubism.editor-command.file.part-package.clipboard-ctx-begin";
    /** Verified host alias {@code cubism.editor-command.file.part-package.clipboard-ctx-end}. */
    public static final String PART_PACKAGE_CLIPBOARD_CTX_END =
            "cubism.editor-command.file.part-package.clipboard-ctx-end";
    /** Verified host alias {@code cubism.editor-command.file.part-package.id-table-add}. */
    public static final String PART_PACKAGE_ID_TABLE_ADD = "cubism.editor-command.file.part-package.id-table-add";
    /** Verified host alias {@code cubism.editor-command.file.part-package.id-table-contains}. */
    public static final String PART_PACKAGE_ID_TABLE_CONTAINS =
            "cubism.editor-command.file.part-package.id-table-contains";
    /** Verified host alias {@code cubism.editor-command.file.part-package.id-table-create-unique}. */
    public static final String PART_PACKAGE_ID_TABLE_CREATE_UNIQUE =
            "cubism.editor-command.file.part-package.id-table-create-unique";
    /** Verified host alias {@code cubism.editor-command.file.part-package.param-get-guid}. */
    public static final String PART_PACKAGE_PARAM_GET_GUID = "cubism.editor-command.file.part-package.param-get-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-id-create}. */
    public static final String PART_PACKAGE_DEFORMER_ID_CREATE =
            "cubism.editor-command.file.part-package.deformer-id-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-guid-create}. */
    public static final String PART_PACKAGE_DEFORMER_GUID_CREATE =
            "cubism.editor-command.file.part-package.deformer-guid-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-guid-companion}. */
    public static final String PART_PACKAGE_DEFORMER_GUID_COMPANION =
            "cubism.editor-command.file.part-package.deformer-guid-companion";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-guid-none}. */
    public static final String PART_PACKAGE_DEFORMER_GUID_NONE =
            "cubism.editor-command.file.part-package.deformer-guid-none";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-set-id}. */
    public static final String PART_PACKAGE_DEFORMER_SET_ID = "cubism.editor-command.file.part-package.deformer-set-id";
    /** Verified host alias {@code cubism.editor-command.file.part-package.deformer-set-guid}. */
    public static final String PART_PACKAGE_DEFORMER_SET_GUID =
            "cubism.editor-command.file.part-package.deformer-set-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-get-parent}. */
    public static final String PART_PACKAGE_OBJECT_GET_PARENT =
            "cubism.editor-command.file.part-package.object-get-parent";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-set-parent}. */
    public static final String PART_PACKAGE_OBJECT_SET_PARENT =
            "cubism.editor-command.file.part-package.object-set-parent";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-set-target-deformer-guid}. */
    public static final String PART_PACKAGE_OBJECT_SET_TARGET_DEFORMER_GUID =
            "cubism.editor-command.file.part-package.object-set-target-deformer-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-setup}. */
    public static final String PART_PACKAGE_OBJECT_SETUP = "cubism.editor-command.file.part-package.object-setup";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-get-local-name}. */
    public static final String PART_PACKAGE_OBJECT_GET_LOCAL_NAME =
            "cubism.editor-command.file.part-package.object-get-local-name";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-set-local-name}. */
    public static final String PART_PACKAGE_OBJECT_SET_LOCAL_NAME =
            "cubism.editor-command.file.part-package.object-set-local-name";
    /** Verified host alias {@code cubism.editor-command.file.part-package.object-get-extensions}. */
    public static final String PART_PACKAGE_OBJECT_GET_EXTENSIONS =
            "cubism.editor-command.file.part-package.object-get-extensions";
    /** Verified host alias {@code cubism.editor-command.file.part-package.part-index-of}. */
    public static final String PART_PACKAGE_PART_INDEX_OF = "cubism.editor-command.file.part-package.part-index-of";
    /** Verified host alias {@code cubism.editor-command.file.part-package.part-remove-all-children}. */
    public static final String PART_PACKAGE_PART_REMOVE_ALL_CHILDREN =
            "cubism.editor-command.file.part-package.part-remove-all-children";
    /** Verified host alias {@code cubism.editor-command.file.part-package.drawable-clip-guids}. */
    public static final String PART_PACKAGE_DRAWABLE_CLIP_GUIDS =
            "cubism.editor-command.file.part-package.drawable-clip-guids";
    /** Verified host alias {@code cubism.editor-command.file.part-package.glue-get-target-a}. */
    public static final String PART_PACKAGE_GLUE_GET_TARGET_A =
            "cubism.editor-command.file.part-package.glue-get-target-a";
    /** Verified host alias {@code cubism.editor-command.file.part-package.glue-get-target-b}. */
    public static final String PART_PACKAGE_GLUE_GET_TARGET_B =
            "cubism.editor-command.file.part-package.glue-get-target-b";
    /** Verified host alias {@code cubism.editor-command.file.part-package.glue-set-target-a}. */
    public static final String PART_PACKAGE_GLUE_SET_TARGET_A =
            "cubism.editor-command.file.part-package.glue-set-target-a";
    /** Verified host alias {@code cubism.editor-command.file.part-package.glue-set-target-b}. */
    public static final String PART_PACKAGE_GLUE_SET_TARGET_B =
            "cubism.editor-command.file.part-package.glue-set-target-b";
    /** Verified host alias {@code cubism.editor-command.file.part-package.controller-sub-guids}. */
    public static final String PART_PACKAGE_CONTROLLER_SUB_GUIDS =
            "cubism.editor-command.file.part-package.controller-sub-guids";
    /** Verified host alias {@code cubism.editor-command.file.part-package.controller-set-need-bind}. */
    public static final String PART_PACKAGE_CONTROLLER_SET_NEED_BIND =
            "cubism.editor-command.file.part-package.controller-set-need-bind";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-mesh-texture-input-ext}. */
    public static final String PART_PACKAGE_ART_MESH_TEXTURE_INPUT_EXT =
            "cubism.editor-command.file.part-package.art-mesh-texture-input-ext";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-input-ext-model-image}. */
    public static final String PART_PACKAGE_TEXTURE_INPUT_EXT_MODEL_IMAGE =
            "cubism.editor-command.file.part-package.texture-input-ext-model-image";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-input-model-image-guid}. */
    public static final String PART_PACKAGE_TEXTURE_INPUT_MODEL_IMAGE_GUID =
            "cubism.editor-command.file.part-package.texture-input-model-image-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-manager-get-model-image}. */
    public static final String PART_PACKAGE_TEXTURE_MANAGER_GET_MODEL_IMAGE =
            "cubism.editor-command.file.part-package.texture-manager-get-model-image";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-manager-get-handler}. */
    public static final String PART_PACKAGE_TEXTURE_MANAGER_GET_HANDLER =
            "cubism.editor-command.file.part-package.texture-manager-get-handler";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-manager-switch-to-model-image}. */
    public static final String PART_PACKAGE_TEXTURE_MANAGER_SWITCH_TO_MODEL_IMAGE =
            "cubism.editor-command.file.part-package.texture-manager-switch-to-model-image";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-image-layer-input-data}. */
    public static final String PART_PACKAGE_MODEL_IMAGE_LAYER_INPUT_DATA =
            "cubism.editor-command.file.part-package.model-image-layer-input-data";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-image-get-group}. */
    public static final String PART_PACKAGE_MODEL_IMAGE_GET_GROUP =
            "cubism.editor-command.file.part-package.model-image-get-group";
    /** Verified host alias {@code cubism.editor-command.file.part-package.model-image-get-guid}. */
    public static final String PART_PACKAGE_MODEL_IMAGE_GET_GUID =
            "cubism.editor-command.file.part-package.model-image-get-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.layer-input-data-get-layer}. */
    public static final String PART_PACKAGE_LAYER_INPUT_DATA_GET_LAYER =
            "cubism.editor-command.file.part-package.layer-input-data-get-layer";
    /** Verified host alias {@code cubism.editor-command.file.part-package.layer-entry-get-guid}. */
    public static final String PART_PACKAGE_LAYER_ENTRY_GET_GUID =
            "cubism.editor-command.file.part-package.layer-entry-get-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-binder-instance}. */
    public static final String PART_PACKAGE_TEXTURE_BINDER_INSTANCE =
            "cubism.editor-command.file.part-package.texture-binder-instance";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-binder-apply}. */
    public static final String PART_PACKAGE_TEXTURE_BINDER_APPLY =
            "cubism.editor-command.file.part-package.texture-binder-apply";
    /** Verified host alias {@code cubism.editor-command.file.part-package.image-group-registrar-create}. */
    public static final String PART_PACKAGE_IMAGE_GROUP_REGISTRAR_CREATE =
            "cubism.editor-command.file.part-package.image-group-registrar-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.image-group-registrar-apply}. */
    public static final String PART_PACKAGE_IMAGE_GROUP_REGISTRAR_APPLY =
            "cubism.editor-command.file.part-package.image-group-registrar-apply";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-entry-filter-create}. */
    public static final String PART_PACKAGE_ATLAS_ENTRY_FILTER_CREATE =
            "cubism.editor-command.file.part-package.atlas-entry-filter-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-entry-filter-test}. */
    public static final String PART_PACKAGE_ATLAS_ENTRY_FILTER_TEST =
            "cubism.editor-command.file.part-package.atlas-entry-filter-test";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-guid-create}. */
    public static final String PART_PACKAGE_ATLAS_GUID_CREATE =
            "cubism.editor-command.file.part-package.atlas-guid-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-set-guid}. */
    public static final String PART_PACKAGE_ATLAS_SET_GUID = "cubism.editor-command.file.part-package.atlas-set-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-get-model-images}. */
    public static final String PART_PACKAGE_ATLAS_GET_MODEL_IMAGES =
            "cubism.editor-command.file.part-package.atlas-get-model-images";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-setup}. */
    public static final String PART_PACKAGE_ATLAS_SETUP = "cubism.editor-command.file.part-package.atlas-setup";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-entry-get-guid}. */
    public static final String PART_PACKAGE_ATLAS_ENTRY_GET_GUID =
            "cubism.editor-command.file.part-package.atlas-entry-get-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.atlas-entry-set-guid}. */
    public static final String PART_PACKAGE_ATLAS_ENTRY_SET_GUID =
            "cubism.editor-command.file.part-package.atlas-entry-set-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-handler-add-atlas}. */
    public static final String PART_PACKAGE_TEXTURE_HANDLER_ADD_ATLAS =
            "cubism.editor-command.file.part-package.texture-handler-add-atlas";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-handler-rebuild-atlases}. */
    public static final String PART_PACKAGE_TEXTURE_HANDLER_REBUILD_ATLASES =
            "cubism.editor-command.file.part-package.texture-handler-rebuild-atlases";
    /** Verified host alias {@code cubism.editor-command.file.part-package.texture-handler-update-textures}. */
    public static final String PART_PACKAGE_TEXTURE_HANDLER_UPDATE_TEXTURES =
            "cubism.editor-command.file.part-package.texture-handler-update-textures";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-keyforms}. */
    public static final String PART_PACKAGE_ART_PATH_KEYFORMS =
            "cubism.editor-command.file.part-package.art-path-keyforms";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-default-keyform}. */
    public static final String PART_PACKAGE_ART_PATH_DEFAULT_KEYFORM =
            "cubism.editor-command.file.part-package.art-path-default-keyform";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-form-positions}. */
    public static final String PART_PACKAGE_ART_PATH_FORM_POSITIONS =
            "cubism.editor-command.file.part-package.art-path-form-positions";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-point-get-id}. */
    public static final String PART_PACKAGE_ART_PATH_POINT_GET_ID =
            "cubism.editor-command.file.part-package.art-path-point-get-id";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-point-set-id}. */
    public static final String PART_PACKAGE_ART_PATH_POINT_SET_ID =
            "cubism.editor-command.file.part-package.art-path-point-set-id";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-point-get-owner}. */
    public static final String PART_PACKAGE_ART_PATH_POINT_GET_OWNER =
            "cubism.editor-command.file.part-package.art-path-point-get-owner";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-point-set-owner}. */
    public static final String PART_PACKAGE_ART_PATH_POINT_SET_OWNER =
            "cubism.editor-command.file.part-package.art-path-point-set-owner";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-point-guid-create}. */
    public static final String PART_PACKAGE_ART_PATH_POINT_GUID_CREATE =
            "cubism.editor-command.file.part-package.art-path-point-guid-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.brush-setting-replace-guid}. */
    public static final String PART_PACKAGE_BRUSH_SETTING_REPLACE_GUID =
            "cubism.editor-command.file.part-package.brush-setting-replace-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-binding-map}. */
    public static final String PART_PACKAGE_ART_PATH_BINDING_MAP =
            "cubism.editor-command.file.part-package.art-path-binding-map";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-binding-remapper-create}. */
    public static final String PART_PACKAGE_ART_PATH_BINDING_REMAPPER_CREATE =
            "cubism.editor-command.file.part-package.art-path-binding-remapper-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.art-path-binding-remapper-apply}. */
    public static final String PART_PACKAGE_ART_PATH_BINDING_REMAPPER_APPLY =
            "cubism.editor-command.file.part-package.art-path-binding-remapper-apply";
    /** Verified host alias {@code cubism.editor-command.file.part-package.morph-target-refresh-create}. */
    public static final String PART_PACKAGE_MORPH_TARGET_REFRESH_CREATE =
            "cubism.editor-command.file.part-package.morph-target-refresh-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.morph-target-refresh-run}. */
    public static final String PART_PACKAGE_MORPH_TARGET_REFRESH_RUN =
            "cubism.editor-command.file.part-package.morph-target-refresh-run";
    /** Verified host alias {@code cubism.editor-command.file.part-package.morph-target-validate-create}. */
    public static final String PART_PACKAGE_MORPH_TARGET_VALIDATE_CREATE =
            "cubism.editor-command.file.part-package.morph-target-validate-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.morph-target-validate-run}. */
    public static final String PART_PACKAGE_MORPH_TARGET_VALIDATE_RUN =
            "cubism.editor-command.file.part-package.morph-target-validate-run";
    /** Verified host alias {@code cubism.editor-command.file.part-package.carraylist-create}. */
    public static final String PART_PACKAGE_CARRAYLIST_CREATE =
            "cubism.editor-command.file.part-package.carraylist-create";
    /** Verified host alias {@code cubism.editor-command.file.part-package.alias-source} (5.3.00+). */
    public static final String PART_PACKAGE_ALIAS_SOURCE = "cubism.editor-command.file.part-package.alias-source";
    /** Verified host alias {@code cubism.editor-command.file.part-package.alias-get-ref-guid} (5.3.00+). */
    public static final String PART_PACKAGE_ALIAS_GET_REF_GUID =
            "cubism.editor-command.file.part-package.alias-get-ref-guid";
    /** Verified host alias {@code cubism.editor-command.file.part-package.alias-set-ref-guid} (5.3.00+). */
    public static final String PART_PACKAGE_ALIAS_SET_REF_GUID =
            "cubism.editor-command.file.part-package.alias-set-ref-guid";

    private static final List<String> REQUIRED_DECOMPOSED_IMPORT_ALIASES = List.of(
            PART_PACKAGE_ART_MESH_SOURCE,
            PART_PACKAGE_DEFORMER_SOURCE,
            PART_PACKAGE_ART_PATH_SOURCE,
            PART_PACKAGE_DRAWABLE_SOURCE,
            PART_PACKAGE_DRAWABLE_GUID,
            PART_PACKAGE_GLUE_SOURCE,
            PART_PACKAGE_CONTROLLER_EXTENSION,
            PART_PACKAGE_ART_PATH_BINDING_EXTENSION,
            PART_PACKAGE_EDIT_MODE_CURRENT_MODEL,
            PART_PACKAGE_EDIT_MODE_DOC,
            PART_PACKAGE_EDIT_MODE_BEGIN_EDIT,
            PART_PACKAGE_EDIT_MODE_END_EDIT,
            PART_PACKAGE_DOC_FILE_INSTANCE_GUID,
            PART_PACKAGE_GROUP_UNDO_PLUS_ASSIGN,
            PART_PACKAGE_GROUP_UNDO_UNDO,
            PART_PACKAGE_MODEL_REINIT,
            PART_PACKAGE_MODEL_PARAMETER_SET,
            PART_PACKAGE_MODEL_ALL_ART_MESHES,
            PART_PACKAGE_MODEL_ALL_ART_PATHS,
            PART_PACKAGE_MODEL_ALL_OBJECTS,
            PART_PACKAGE_CONTROLLABLE_GET_GUID,
            PART_PACKAGE_MODEL_SOURCE_SETUP,
            PART_PACKAGE_MODEL_SOURCE_UPDATE_INSTANCES,
            PART_PACKAGE_MODEL_SOURCE_ALL_ART_PATHS,
            PART_PACKAGE_MODEL_SOURCE_BRUSH_SETTING,
            PART_PACKAGE_MODEL_SOURCE_TEXTURE_MANAGER,
            PART_PACKAGE_MODEL_HANDLER_APPLY_DEFORMERS,
            PART_PACKAGE_MODEL_HANDLER_APPLY_PARAM,
            PART_PACKAGE_DATA_FILE_INSTANCE_GUID,
            PART_PACKAGE_DATA_IS_CONSUMED,
            PART_PACKAGE_DATA_SET_CONSUMED,
            PART_PACKAGE_DATA_CHANGED_IMAGE_GUID_MAP,
            PART_PACKAGE_DATA_REMAP_IMAGE_GUID,
            PART_PACKAGE_COMPANION_IMPORT_BRUSHES,
            PART_PACKAGE_COMPANION_COLLECT_PARENT_DEFORMERS,
            PART_PACKAGE_COMPANION_COLLECT_PARENT_PARTS,
            PART_PACKAGE_COMPANION_IMPORT_PARAM_GROUPS,
            PART_PACKAGE_COMPANION_IMPORT_PARAMS,
            PART_PACKAGE_COMPANION_INSERT_OBJECT,
            PART_PACKAGE_COMPANION_INSERT_TARGET_DEFORMERS,
            PART_PACKAGE_COMPANION_WRAP_ROOT_DEFORMER,
            PART_PACKAGE_COMPANION_RESOLVE_DRAWABLE_GUID,
            PART_PACKAGE_REMAPPER_CREATE,
            PART_PACKAGE_REMAPPER_GUID_MAP,
            PART_PACKAGE_REMAPPER_RECORD_ID,
            PART_PACKAGE_REMAPPER_RECORD_GUID,
            PART_PACKAGE_REMAPPER_APPLY_ID,
            PART_PACKAGE_REMAPPER_REGENERATE_GUID,
            PART_PACKAGE_CLIPBOARD_CTX_BEGIN,
            PART_PACKAGE_CLIPBOARD_CTX_END,
            PART_PACKAGE_ID_TABLE_ADD,
            PART_PACKAGE_ID_TABLE_CONTAINS,
            PART_PACKAGE_ID_TABLE_CREATE_UNIQUE,
            PART_PACKAGE_PARAM_GET_GUID,
            PART_PACKAGE_DEFORMER_ID_CREATE,
            PART_PACKAGE_DEFORMER_GUID_CREATE,
            PART_PACKAGE_DEFORMER_GUID_COMPANION,
            PART_PACKAGE_DEFORMER_GUID_NONE,
            PART_PACKAGE_DEFORMER_SET_ID,
            PART_PACKAGE_DEFORMER_SET_GUID,
            PART_PACKAGE_OBJECT_GET_PARENT,
            PART_PACKAGE_OBJECT_SET_PARENT,
            PART_PACKAGE_OBJECT_SET_TARGET_DEFORMER_GUID,
            PART_PACKAGE_OBJECT_SETUP,
            PART_PACKAGE_OBJECT_GET_LOCAL_NAME,
            PART_PACKAGE_OBJECT_SET_LOCAL_NAME,
            PART_PACKAGE_OBJECT_GET_EXTENSIONS,
            PART_PACKAGE_PART_INDEX_OF,
            PART_PACKAGE_PART_REMOVE_ALL_CHILDREN,
            PART_PACKAGE_DRAWABLE_CLIP_GUIDS,
            PART_PACKAGE_GLUE_GET_TARGET_A,
            PART_PACKAGE_GLUE_GET_TARGET_B,
            PART_PACKAGE_GLUE_SET_TARGET_A,
            PART_PACKAGE_GLUE_SET_TARGET_B,
            PART_PACKAGE_CONTROLLER_SUB_GUIDS,
            PART_PACKAGE_CONTROLLER_SET_NEED_BIND,
            PART_PACKAGE_ART_MESH_TEXTURE_INPUT_EXT,
            PART_PACKAGE_TEXTURE_INPUT_EXT_MODEL_IMAGE,
            PART_PACKAGE_TEXTURE_INPUT_MODEL_IMAGE_GUID,
            PART_PACKAGE_TEXTURE_MANAGER_GET_MODEL_IMAGE,
            PART_PACKAGE_TEXTURE_MANAGER_GET_HANDLER,
            PART_PACKAGE_TEXTURE_MANAGER_SWITCH_TO_MODEL_IMAGE,
            PART_PACKAGE_MODEL_IMAGE_LAYER_INPUT_DATA,
            PART_PACKAGE_MODEL_IMAGE_GET_GROUP,
            PART_PACKAGE_MODEL_IMAGE_GET_GUID,
            PART_PACKAGE_LAYER_INPUT_DATA_GET_LAYER,
            PART_PACKAGE_LAYER_ENTRY_GET_GUID,
            PART_PACKAGE_TEXTURE_BINDER_INSTANCE,
            PART_PACKAGE_TEXTURE_BINDER_APPLY,
            PART_PACKAGE_IMAGE_GROUP_REGISTRAR_CREATE,
            PART_PACKAGE_IMAGE_GROUP_REGISTRAR_APPLY,
            PART_PACKAGE_ATLAS_ENTRY_FILTER_CREATE,
            PART_PACKAGE_ATLAS_ENTRY_FILTER_TEST,
            PART_PACKAGE_ATLAS_GUID_CREATE,
            PART_PACKAGE_ATLAS_SET_GUID,
            PART_PACKAGE_ATLAS_GET_MODEL_IMAGES,
            PART_PACKAGE_ATLAS_SETUP,
            PART_PACKAGE_ATLAS_ENTRY_GET_GUID,
            PART_PACKAGE_ATLAS_ENTRY_SET_GUID,
            PART_PACKAGE_TEXTURE_HANDLER_ADD_ATLAS,
            PART_PACKAGE_TEXTURE_HANDLER_REBUILD_ATLASES,
            PART_PACKAGE_TEXTURE_HANDLER_UPDATE_TEXTURES,
            PART_PACKAGE_ART_PATH_KEYFORMS,
            PART_PACKAGE_ART_PATH_DEFAULT_KEYFORM,
            PART_PACKAGE_ART_PATH_FORM_POSITIONS,
            PART_PACKAGE_ART_PATH_POINT_GET_ID,
            PART_PACKAGE_ART_PATH_POINT_SET_ID,
            PART_PACKAGE_ART_PATH_POINT_GET_OWNER,
            PART_PACKAGE_ART_PATH_POINT_SET_OWNER,
            PART_PACKAGE_ART_PATH_POINT_GUID_CREATE,
            PART_PACKAGE_BRUSH_SETTING_REPLACE_GUID,
            PART_PACKAGE_ART_PATH_BINDING_MAP,
            PART_PACKAGE_ART_PATH_BINDING_REMAPPER_CREATE,
            PART_PACKAGE_ART_PATH_BINDING_REMAPPER_APPLY,
            PART_PACKAGE_MORPH_TARGET_REFRESH_CREATE,
            PART_PACKAGE_MORPH_TARGET_REFRESH_RUN,
            PART_PACKAGE_MORPH_TARGET_VALIDATE_CREATE,
            PART_PACKAGE_MORPH_TARGET_VALIDATE_RUN,
            PART_PACKAGE_CARRAYLIST_CREATE);

    /**
     * Checks whether all required decomposed part-package import selectors are available.
     *
     * @param hasSelector predicate testing whether an individual verified alias is available
     * @return {@code true} if every required decomposed import selector is present
     */
    public static boolean hasDecomposedImportSelectors(final Predicate<String> hasSelector) {
        for (String alias : REQUIRED_DECOMPOSED_IMPORT_ALIASES) {
            if (!hasSelector.test(alias)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks whether the optional {@code 5.3.00+} {@code CAliasSource} remapping selectors are available.
     *
     * @param hasSelector predicate testing whether an individual verified alias is available
     * @return {@code true} if all {@code CAliasSource} remapping selectors are present
     */
    public static boolean hasAliasSelectors(final Predicate<String> hasSelector) {
        return hasSelector.test(PART_PACKAGE_ALIAS_SOURCE)
                && hasSelector.test(PART_PACKAGE_ALIAS_GET_REF_GUID)
                && hasSelector.test(PART_PACKAGE_ALIAS_SET_REF_GUID);
    }
}

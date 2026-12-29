package dev.turboism.adapter.cubism.command.multikey;

/**
 * Verified Cubism selector alias constants used by {@code EDIT_MULTIKEY} and
 * {@code EDIT_MULTIKEY_FOR_ARTPATH} execution and tests.
 */
public final class MultiKeyCommandAliases {

    private MultiKeyCommandAliases() {}

    /** Alias for {@code GroupUndo.add}. */
    public static final String CANVAS_GROUP_ADD = "cubism.editor-command.canvas.group-add";

    /** Alias for {@code CModelingEditMode.beginEdit}. */
    public static final String MODELING_EDIT_MODE_BEGIN_EDIT = "cubism.editor-command.modeling.edit-mode.begin-edit";

    /** Alias for {@code CModelingEditMode.endEdit}. */
    public static final String MODELING_EDIT_MODE_END_EDIT = "cubism.editor-command.modeling.edit-mode.end-edit";

    /** Alias for {@code CModelSource.getAllParameters}. */
    public static final String MODELING_MODEL_SOURCE_ALL_PARAMETERS =
            "cubism.editor-command.modeling.model-source.all-parameters";

    /** Alias for {@code CParameterSource.getId}. */
    public static final String MODELING_PARAMETER_ID = "cubism.editor-command.modeling.parameter.id";

    /** Alias for {@code CParameterSource.getGuid}. */
    public static final String MODELING_PARAMETER_GUID = "cubism.editor-command.modeling.parameter.guid";

    /** Alias for {@code CParameterSource.isNormal}. */
    public static final String MODELING_PARAMETER_IS_NORMAL = "cubism.editor-command.modeling.parameter.is-normal";

    /** Alias for {@code CParameterSource.isMorphTarget}. */
    public static final String MODELING_PARAMETER_IS_MORPH_TARGET =
            "cubism.editor-command.modeling.parameter.is-morph-target";

    /** Alias for {@code Id.getIdString}. */
    public static final String MODELING_ID_STRING = "cubism.editor-command.modeling.id.string";

    /** Alias for {@code CArtMeshSource} class. */
    public static final String MODELING_ART_MESH_SOURCE_CLASS = "cubism.editor-command.modeling.art-mesh-source.class";

    /** Alias for {@code CArtPathSource} class. */
    public static final String MODELING_ART_PATH_SOURCE_CLASS = "cubism.editor-command.modeling.art-path-source.class";

    /** Alias for {@code CWarpDeformerSource} class. */
    public static final String MODELING_WARP_DEFORMER_SOURCE_CLASS =
            "cubism.editor-command.modeling.warp-deformer-source.class";

    /** Alias for {@code CRotationDeformerSource} class. */
    public static final String MODELING_ROTATION_DEFORMER_SOURCE_CLASS =
            "cubism.editor-command.modeling.rotation-deformer-source.class";

    /** Alias for {@code CPartSource} class. */
    public static final String MODELING_PART_SOURCE_CLASS = "cubism.editor-command.modeling.part-source.class";

    /** Alias for {@code CPartSource.getUseOffscreen}. */
    public static final String MODELING_PART_SOURCE_USE_OFFSCREEN =
            "cubism.editor-command.modeling.part-source.use-offscreen";

    /** Alias for {@code ACParameterControllableSource.getGuid}. */
    public static final String MODELING_CONTROLLABLE_GUID = "cubism.editor-command.modeling.controllable.guid";

    /** Alias for {@code ACParameterControllableSource.getHandler}. */
    public static final String MODELING_CONTROLLABLE_GET_HANDLER =
            "cubism.editor-command.modeling.controllable.get-handler";

    /** Alias for {@code ACParameterControllableSource.getKeyforms}. */
    public static final String MODELING_CONTROLLABLE_KEYFORMS = "cubism.editor-command.modeling.controllable.keyforms";

    /** Alias for {@code ACParameterControllableSource.getKeyform}. */
    public static final String MODELING_CONTROLLABLE_KEYFORM = "cubism.editor-command.modeling.controllable.keyform";

    /** Alias for {@code ACParameterControllableSource.getKeyformGrid}. */
    public static final String MODELING_CONTROLLABLE_KEYFORM_GRID =
            "cubism.editor-command.modeling.controllable.keyform-grid";

    /** Alias for {@code ACParameterControllableSource.getKeyformMorphTargetSet}. */
    public static final String MODELING_CONTROLLABLE_MORPH_TARGET_SET =
            "cubism.editor-command.modeling.controllable.morph-target-set";

    /** Alias for {@code KeyformGridSource.getKeyformsOnGrid}. */
    public static final String MODELING_KEYFORM_GRID_KEYFORMS_ON_GRID =
            "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid";

    /** Alias for {@code KeyformGridSource.findKeyform}. */
    public static final String MODELING_KEYFORM_GRID_FIND_KEYFORM =
            "cubism.editor-command.modeling.keyform-grid.find-keyform";

    /** Alias for {@code KeyformGridSource.addKey}. */
    public static final String MODELING_KEYFORM_GRID_ADD_KEY = "cubism.editor-command.modeling.keyform-grid.add-key";

    /** Alias for {@code KeyformOnGrid.getAccessKey}. */
    public static final String MODELING_KEYFORM_ON_GRID_ACCESS_KEY =
            "cubism.editor-command.modeling.keyform-on-grid.access-key";

    /** Alias for {@code KeyformOnGrid.getFormGuid}. */
    public static final String MODELING_KEYFORM_ON_GRID_FORM_GUID =
            "cubism.editor-command.modeling.keyform-on-grid.form-guid";

    /** Alias for {@code KeyformGridAccessKey.getKeys}. */
    public static final String MODELING_KEYFORM_GRID_ACCESS_KEY_KEYS =
            "cubism.editor-command.modeling.keyform-grid-access-key.keys";

    /** Alias for {@code KeyOnParameter.getParameterGuid}. */
    public static final String MODELING_KEY_ON_PARAMETER_GUID = "cubism.editor-command.modeling.key-on-parameter.guid";

    /** Alias for {@code KeyOnParameter.getValue}. */
    public static final String MODELING_KEY_ON_PARAMETER_VALUE =
            "cubism.editor-command.modeling.key-on-parameter.value";

    /** Alias for {@code KeyFormMorphTargetSet.getMorphTargetList}. */
    public static final String MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER =
            "cubism.editor-command.modeling.morph-target-set.list-for-parameter";

    /** Alias for {@code KeyFormMorphTarget.getKeyValue}. */
    public static final String MODELING_MORPH_TARGET_KEY_VALUE =
            "cubism.editor-command.modeling.morph-target.key-value";

    /** Alias for {@code KeyFormMorphTarget.getKeyformGuid}. */
    public static final String MODELING_MORPH_TARGET_KEYFORM_GUID =
            "cubism.editor-command.modeling.morph-target.keyform-guid";

    /** Alias for {@code MorphTargetUtils} singleton instance field. */
    public static final String MODELING_MORPH_TARGET_UTILS_INSTANCE =
            "cubism.editor-command.modeling.morph-target-utils.instance";

    /** Alias for {@code MorphTargetUtils} add-key helper. */
    public static final String MODELING_MORPH_TARGET_UTILS_ADD_KEY =
            "cubism.editor-command.modeling.morph-target-utils.add-key";

    /** Alias for {@code MorphTargetUtils} active morph targets helper. */
    public static final String MODELING_MORPH_TARGET_UTILS_ACTIVE_LIST =
            "cubism.editor-command.modeling.morph-target-utils.active-list";

    /** Alias for {@code ACDrawableForm} class. */
    public static final String MODELING_DRAWABLE_FORM_CLASS = "cubism.editor-command.modeling.drawable-form.class";

    /** Alias for {@code ACDrawableForm.getOpacity}. */
    public static final String MODELING_DRAWABLE_FORM_GET_OPACITY =
            "cubism.editor-command.modeling.drawable-form.get-opacity";

    /** Alias for {@code ACDrawableForm.setOpacity}. */
    public static final String MODELING_DRAWABLE_FORM_SET_OPACITY =
            "cubism.editor-command.modeling.drawable-form.set-opacity";

    /** Alias for {@code ACDrawableForm.getDrawOrder}. */
    public static final String MODELING_DRAWABLE_FORM_GET_DRAW_ORDER =
            "cubism.editor-command.modeling.drawable-form.get-draw-order";

    /** Alias for {@code ACDrawableForm.setDrawOrder}. */
    public static final String MODELING_DRAWABLE_FORM_SET_DRAW_ORDER =
            "cubism.editor-command.modeling.drawable-form.set-draw-order";

    /** Alias for {@code ACDrawableForm.getMultiplyColor}. */
    public static final String MODELING_DRAWABLE_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.drawable-form.get-multiply-color";

    /** Alias for {@code ACDrawableForm.getScreenColor}. */
    public static final String MODELING_DRAWABLE_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.drawable-form.get-screen-color";

    /** Alias for {@code ACDeformerForm} class. */
    public static final String MODELING_DEFORMER_FORM_CLASS = "cubism.editor-command.modeling.deformer-form.class";

    /** Alias for {@code ACDeformerForm.getOpacity}. */
    public static final String MODELING_DEFORMER_FORM_GET_OPACITY =
            "cubism.editor-command.modeling.deformer-form.get-opacity";

    /** Alias for {@code ACDeformerForm.setOpacity}. */
    public static final String MODELING_DEFORMER_FORM_SET_OPACITY =
            "cubism.editor-command.modeling.deformer-form.set-opacity";

    /** Alias for {@code ACDeformerForm.getMultiplyColor}. */
    public static final String MODELING_DEFORMER_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.deformer-form.get-multiply-color";

    /** Alias for {@code ACDeformerForm.getScreenColor}. */
    public static final String MODELING_DEFORMER_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.deformer-form.get-screen-color";

    /** Alias for {@code CPartForm} class. */
    public static final String MODELING_PART_FORM_CLASS = "cubism.editor-command.modeling.part-form.class";

    /** Alias for {@code CPartForm.getOpacity}. */
    public static final String MODELING_PART_FORM_GET_OPACITY = "cubism.editor-command.modeling.part-form.get-opacity";

    /** Alias for {@code CPartForm.setOpacity}. */
    public static final String MODELING_PART_FORM_SET_OPACITY = "cubism.editor-command.modeling.part-form.set-opacity";

    /** Alias for {@code CPartForm.getDrawOrder}. */
    public static final String MODELING_PART_FORM_GET_DRAW_ORDER =
            "cubism.editor-command.modeling.part-form.get-draw-order";

    /** Alias for {@code CPartForm.setDrawOrder}. */
    public static final String MODELING_PART_FORM_SET_DRAW_ORDER =
            "cubism.editor-command.modeling.part-form.set-draw-order";

    /** Alias for {@code CPartForm.getMultiplyColor}. */
    public static final String MODELING_PART_FORM_GET_MULTIPLY_COLOR =
            "cubism.editor-command.modeling.part-form.get-multiply-color";

    /** Alias for {@code CPartForm.getScreenColor}. */
    public static final String MODELING_PART_FORM_GET_SCREEN_COLOR =
            "cubism.editor-command.modeling.part-form.get-screen-color";

    /** Alias for {@code CFloatColor.getR}. */
    public static final String MODELING_FLOAT_COLOR_GET_R = "cubism.editor-command.modeling.float-color.get-r";

    /** Alias for {@code CFloatColor.getG}. */
    public static final String MODELING_FLOAT_COLOR_GET_G = "cubism.editor-command.modeling.float-color.get-g";

    /** Alias for {@code CFloatColor.getB}. */
    public static final String MODELING_FLOAT_COLOR_GET_B = "cubism.editor-command.modeling.float-color.get-b";

    /** Alias for {@code CFloatColor.setR}. */
    public static final String MODELING_FLOAT_COLOR_SET_R = "cubism.editor-command.modeling.float-color.set-r";

    /** Alias for {@code CFloatColor.setG}. */
    public static final String MODELING_FLOAT_COLOR_SET_G = "cubism.editor-command.modeling.float-color.set-g";

    /** Alias for {@code CFloatColor.setB}. */
    public static final String MODELING_FLOAT_COLOR_SET_B = "cubism.editor-command.modeling.float-color.set-b";

    /** Alias for {@code CFloatColor.setA}. */
    public static final String MODELING_FLOAT_COLOR_SET_A = "cubism.editor-command.modeling.float-color.set-a";

    /** Alias for {@code CFloatColor.clamp}. */
    public static final String MODELING_FLOAT_COLOR_CLAMP = "cubism.editor-command.modeling.float-color.clamp";

    /** Alias for {@code ACParameterControllableHandler.createUndo_forKeyformGridSourceEdit}. */
    public static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_GRID_EDIT =
            "cubism.editor-command.modeling.controllable-handler.create-undo-grid-edit";

    /** Alias for {@code ACParameterControllableHandler.createUndo_forKeyformMorphTargetSetEdit}. */
    public static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_MORPH_EDIT =
            "cubism.editor-command.modeling.controllable-handler.create-undo-morph-edit";

    /** Alias for {@code ACParameterControllableHandler.changeTargetDeformer}. */
    public static final String MODELING_CONTROLLABLE_HANDLER_CHANGE_TARGET_DEFORMER =
            "cubism.editor-command.modeling.controllable-handler.change-target-deformer";

    /** Alias for {@code CDeformerGuid} companion field. */
    public static final String MODELING_DEFORMER_GUID_COMPANION =
            "cubism.editor-command.modeling.deformer-guid.companion";

    /** Alias for {@code CDeformerGuid} root/empty getter. */
    public static final String MODELING_DEFORMER_GUID_ROOT = "cubism.editor-command.modeling.deformer-guid.root";

    /** Alias for {@code ACDrawableSource.getTargetDeformerGuid}. */
    public static final String MODELING_DRAWABLE_SOURCE_TARGET_DEFORMER_GUID =
            "cubism.editor-command.modeling.drawable-source.target-deformer-guid";

    /** Alias for {@code CArtMeshSource.getIndices}. */
    public static final String MODELING_ART_MESH_SOURCE_INDICES =
            "cubism.editor-command.modeling.art-mesh-source.indices";

    /** Alias for {@code CModel.getArtMesh}. */
    public static final String MODELING_MODEL_GET_ART_MESH = "cubism.editor-command.modeling.model.get-art-mesh";

    /** Alias for {@code CModel.getArtPath}. */
    public static final String MODELING_MODEL_GET_ART_PATH = "cubism.editor-command.modeling.model.get-art-path";

    /** Alias for {@code CModel.getParameterSet}. */
    public static final String MODELING_MODEL_PARAMETER_SET = "cubism.editor-command.modeling.model.parameter-set";

    /** Alias for {@code CParameterSet.deepCopy}. */
    public static final String MODELING_PARAMETER_SET_DEEP_COPY =
            "cubism.editor-command.modeling.parameter-set.deep-copy";

    /** Alias for {@code CParameterSet.setDefaultValues}. */
    public static final String MODELING_PARAMETER_SET_SET_DEFAULT_VALUES =
            "cubism.editor-command.modeling.parameter-set.set-default-values";

    /** Alias for {@code CParameterSet.setValue}. */
    public static final String MODELING_PARAMETER_SET_SET_VALUE =
            "cubism.editor-command.modeling.parameter-set.set-value";

    /** Alias for {@code CParameterSet.setValuesById}. */
    public static final String MODELING_PARAMETER_SET_SET_VALUES_BY_ID =
            "cubism.editor-command.modeling.parameter-set.set-values-by-id";

    /** Alias for {@code CArtMesh.getAllPointRefEx}. */
    public static final String MODELING_ART_MESH_ALL_POINT_REF_EX =
            "cubism.editor-command.modeling.art-mesh.all-point-ref-ex";

    /** Alias for {@code MeshPointRefEx} position getter. */
    public static final String MODELING_MESH_POINT_REF_EX_POS = "cubism.editor-command.modeling.mesh-point-ref-ex.pos";

    /** Alias for {@code CArtPath.getAllPointRefEx}. */
    public static final String MODELING_ART_PATH_ALL_POINT_REF_EX =
            "cubism.editor-command.modeling.art-path.all-point-ref-ex";

    /** Alias for {@code ArtPathPointRefEx} position getter. */
    public static final String MODELING_ART_PATH_POINT_REF_EX_POS =
            "cubism.editor-command.modeling.art-path-point-ref-ex.pos";

    /** Alias for {@code CArtPathSource.getSelection}. */
    public static final String MODELING_ART_PATH_SOURCE_SELECTION =
            "cubism.editor-command.modeling.art-path-source.selection";

    /** Alias for {@code ACParameterControllableSelection.getPointSelector}. */
    public static final String MODELING_CONTROLLABLE_SELECTION_POINT_SELECTOR =
            "cubism.editor-command.modeling.controllable-selection.point-selector";

    /** Alias for {@code PointSelector.getSelectedPoints}. */
    public static final String MODELING_POINT_SELECTOR_SELECTED_POINTS =
            "cubism.editor-command.modeling.point-selector.selected-points";

    /** Alias for {@code CArtPathForm.getAllPointRef}. */
    public static final String MODELING_ART_PATH_FORM_ALL_POINT_REF =
            "cubism.editor-command.modeling.art-path-form.all-point-ref";

    /** Alias for {@code ArtPathPointRef.getSourcePoint}. */
    public static final String MODELING_ART_PATH_POINT_REF_SOURCE_POINT =
            "cubism.editor-command.modeling.art-path-point-ref.source-point";

    /** Alias for {@code CArtPathPoint.getCurvePointPosition}. */
    public static final String MODELING_ART_PATH_POINT_CURVE_POSITION =
            "cubism.editor-command.modeling.art-path-point.curve-position";

    /** Alias for {@code CSplineCurvePoint.setPoint}. */
    public static final String MODELING_SPLINE_CURVE_POINT_SET_POINT =
            "cubism.editor-command.modeling.spline-curve-point.set-point";

    /** Alias for {@code GVector2.getX}. */
    public static final String MODELING_GVECTOR2_GET_X = "cubism.editor-command.modeling.gvector2.get-x";

    /** Alias for {@code GVector2.getY}. */
    public static final String MODELING_GVECTOR2_GET_Y = "cubism.editor-command.modeling.gvector2.get-y";

    /** Alias for {@code CMeshProjector} constructor. */
    public static final String MODELING_MESH_PROJECTOR_CTOR = "cubism.editor-command.modeling.mesh-projector.ctor";

    /** Alias for {@code CMeshProjector} static transform-points helper. */
    public static final String MODELING_MESH_PROJECTOR_TRANSFORM_POINTS =
            "cubism.editor-command.modeling.mesh-projector.transform-points";

    /** Alias for view updater singleton field. */
    public static final String MODELING_VIEW_UPDATER_INSTANCE = "cubism.editor-command.modeling.view-updater.instance";

    /** Alias for view updater model update method. */
    public static final String MODELING_VIEW_UPDATER_UPDATE_MODEL =
            "cubism.editor-command.modeling.view-updater.update-model";

    /** Alias for model update context constructor. */
    public static final String MODELING_MODEL_UPDATE_CONTEXT_CTOR =
            "cubism.editor-command.modeling.model-update-context.ctor";
}

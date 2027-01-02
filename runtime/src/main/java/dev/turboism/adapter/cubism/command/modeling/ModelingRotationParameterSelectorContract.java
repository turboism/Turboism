package dev.turboism.adapter.cubism.command.modeling;

/** Selector alias constants for adding a custom parameter for rotation deformers. */
public final class ModelingRotationParameterSelectorContract {
    /** Selector alias for {@code CModelSource.getParameterSourceSet()}. */
    public static final String MODELING_MODEL_SOURCE_PARAMETER_SOURCE_SET =
            "cubism.editor-command.modeling.model-source.parameter-source-set";

    /** Selector alias for {@code CModelSource.getRootParameterGroup()}. */
    public static final String MODELING_MODEL_SOURCE_ROOT_PARAMETER_GROUP =
            "cubism.editor-command.modeling.model-source.root-parameter-group";

    /** Selector alias for {@code CModelSource.getHandler()}. */
    public static final String MODELING_MODEL_SOURCE_HANDLER = "cubism.editor-command.modeling.model-source.handler";

    /** Selector alias for {@code CModelSource.setup()}. */
    public static final String MODELING_MODEL_SOURCE_SETUP = "cubism.editor-command.modeling.model-source.setup";

    /** Selector alias for {@code CParameterSourceSet.get(CParameterId)}. */
    public static final String MODELING_PARAMETER_SOURCE_SET_GET_BY_ID =
            "cubism.editor-command.modeling.parameter-source-set.get-by-id";

    /** Selector alias for {@code CParameterId(String)} constructor. */
    public static final String MODELING_PARAMETER_ID_CTOR = "cubism.editor-command.modeling.parameter-id.ctor";

    /** Selector alias for {@code CParameterSource} 8-argument constructor. */
    public static final String MODELING_PARAMETER_SOURCE_CTOR = "cubism.editor-command.modeling.parameter-source.ctor";

    /** Selector alias for {@code CParameterSource$Type.NORMAL} enum constant. */
    public static final String MODELING_PARAMETER_SOURCE_TYPE_NORMAL =
            "cubism.editor-command.modeling.parameter-source.type-normal";

    /** Selector alias for {@code CParameterGroup.getChildren()}. */
    public static final String MODELING_PARAMETER_GROUP_CHILDREN =
            "cubism.editor-command.modeling.parameter-group.children";

    /** Selector alias for {@code ModelHandler.a(CParameterGroup, CParameterSource, int)}. */
    public static final String MODELING_MODEL_HANDLER_ADD_PARAMETER =
            "cubism.editor-command.modeling.model-handler.add-parameter";

    /** Selector alias for {@code CRotationDeformerForm.getAngle()}. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_GET_ANGLE =
            "cubism.editor-command.modeling.rotation-deformer-form.get-angle";

    /** Selector alias for {@code CRotationDeformerForm.setAngle(float)}. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_SET_ANGLE =
            "cubism.editor-command.modeling.rotation-deformer-form.set-angle";

    /** Selector alias for {@code KeyformUtils} singleton field ({@code 5.2.00+}). */
    public static final String MODELING_KEYFORM_UTILS_INSTANCE =
            "cubism.editor-command.modeling.keyform-utils.instance";

    /** Selector alias for {@code KeyformUtils.a(ACParameterControllableSource, KeyformUtils$a)} ({@code 5.2.00+}). */
    public static final String MODELING_KEYFORM_UTILS_ADD_KEY = "cubism.editor-command.modeling.keyform-utils.add-key";

    /** Selector alias for {@code KeyformUtils$a(CParameterGuid, List)} constructor ({@code 5.2.00+}). */
    public static final String MODELING_KEYFORM_UTILS_KEY_PARAM_CTOR =
            "cubism.editor-command.modeling.keyform-utils.key-param.ctor";

    private ModelingRotationParameterSelectorContract() {}
}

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

    /**
     * Core selector aliases required across all Cubism versions ({@code 5.0.00+}) for creating a
     * custom parameter on rotation deformers.
     */
    private static final String[] CORE_SELECTORS = {
        MODELING_MODEL_SOURCE_PARAMETER_SOURCE_SET,
        MODELING_MODEL_SOURCE_ROOT_PARAMETER_GROUP,
        MODELING_MODEL_SOURCE_HANDLER,
        MODELING_MODEL_SOURCE_SETUP,
        MODELING_PARAMETER_SOURCE_SET_GET_BY_ID,
        MODELING_PARAMETER_ID_CTOR,
        MODELING_PARAMETER_SOURCE_CTOR,
        MODELING_PARAMETER_SOURCE_TYPE_NORMAL,
        MODELING_PARAMETER_GROUP_CHILDREN,
        MODELING_MODEL_HANDLER_ADD_PARAMETER,
        MODELING_ROTATION_DEFORMER_FORM_GET_ANGLE,
        MODELING_ROTATION_DEFORMER_FORM_SET_ANGLE
    };

    /** Selector aliases required on Cubism {@code 5.2.00+} when {@code KeyformUtils} is available. */
    private static final String[] KEYFORM_UTILS_SELECTORS = {
        MODELING_KEYFORM_UTILS_INSTANCE, MODELING_KEYFORM_UTILS_ADD_KEY, MODELING_KEYFORM_UTILS_KEY_PARAM_CTOR
    };

    /**
     * Returns the core selector aliases required across all Cubism versions for rotation-deformer
     * parameter creation.
     *
     * @return copy of the core selector alias array
     */
    public static String[] coreSelectors() {
        return CORE_SELECTORS.clone();
    }

    /**
     * Returns the {@code KeyformUtils} selector aliases required on Cubism {@code 5.2.00+}.
     *
     * @return copy of the {@code KeyformUtils} selector alias array
     */
    public static String[] keyformUtilsSelectors() {
        return KEYFORM_UTILS_SELECTORS.clone();
    }

    private ModelingRotationParameterSelectorContract() {}
}

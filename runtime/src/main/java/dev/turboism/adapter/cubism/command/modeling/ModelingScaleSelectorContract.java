package dev.turboism.adapter.cubism.command.modeling;

/** Selector alias constants for modeling scale commands. */
public final class ModelingScaleSelectorContract {
    /** Selector alias for {@code ACForm.transform} default overload. */
    public static final String MODELING_ACFORM_TRANSFORM_DEFAULT =
            "cubism.editor-command.modeling.acform.transform-default";

    /** Selector alias for {@code AffineTransform} constructor. */
    public static final String MODELING_AFFINE_TRANSFORM_CTOR = "cubism.editor-command.modeling.affine-transform.ctor";

    /** Selector alias for {@code CAffine} constructor. */
    public static final String MODELING_CAFFINE_CTOR = "cubism.editor-command.modeling.caffine.ctor";

    /** Selector alias for {@code CAffine.scale}. */
    public static final String MODELING_CAFFINE_SCALE = "cubism.editor-command.modeling.caffine.scale";

    /** Selector alias for {@code CAffine.translate}. */
    public static final String MODELING_CAFFINE_TRANSLATE = "cubism.editor-command.modeling.caffine.translate";

    /** Selector alias for controllable current keyform accessor. */
    public static final String MODELING_CONTROLLABLE_CURRENT_KEYFORM =
            "cubism.editor-command.modeling.controllable.current-keyform";

    /** Selector alias for creating a keyform undo edit on the controllable handler. */
    public static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT =
            "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit";

    /** Selector alias for {@code Copyable.copy} default overload. */
    public static final String MODELING_COPYABLE_COPY_DEFAULT = "cubism.editor-command.modeling.copyable.copy-default";

    /** Selector alias for drawable form bounds rectangle accessor. */
    public static final String MODELING_DRAWABLE_FORM_BOUNDS_RECT =
            "cubism.editor-command.modeling.drawable-form.bounds-rect";

    /** Selector alias for drawable form class check. */
    public static final String MODELING_DRAWABLE_FORM_CLASS = "cubism.editor-command.modeling.drawable-form.class";

    /** Selector alias for {@code GRectF} constructor. */
    public static final String MODELING_GRECTF_CTOR = "cubism.editor-command.modeling.grectf.ctor";

    /** Selector alias for {@code GRectF.getCenter}. */
    public static final String MODELING_GRECTF_GET_CENTER = "cubism.editor-command.modeling.grectf.get-center";

    /** Selector alias for {@code GVector2.getX}. */
    public static final String MODELING_GVECTOR2_GET_X = "cubism.editor-command.modeling.gvector2.get-x";

    /** Selector alias for {@code GVector2.getY}. */
    public static final String MODELING_GVECTOR2_GET_Y = "cubism.editor-command.modeling.gvector2.get-y";

    /** Selector alias for modeling model object lookup. */
    public static final String MODELING_MODEL_GET_OBJECT = "cubism.editor-command.modeling.model.get-object";

    /** Selector alias for rotation deformer form class check. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_CLASS =
            "cubism.editor-command.modeling.rotation-deformer-form.class";

    /** Selector alias for rotation deformer form scale getter. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_GET_SCALE =
            "cubism.editor-command.modeling.rotation-deformer-form.get-scale";

    /** Selector alias for rotation deformer form scale setter. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_SET_SCALE =
            "cubism.editor-command.modeling.rotation-deformer-form.set-scale";

    /** Selector alias for warp deformer form class check. */
    public static final String MODELING_WARP_DEFORMER_FORM_CLASS =
            "cubism.editor-command.modeling.warp-deformer-form.class";

    private ModelingScaleSelectorContract() {}
}

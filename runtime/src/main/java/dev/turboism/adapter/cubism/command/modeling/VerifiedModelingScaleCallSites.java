package dev.turboism.adapter.cubism.command.modeling;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.Objects;

/**
 * Prebound host call sites, constructors, class checks, and selector aliases for
 * {@code RESIZE_ARTMESH_WITH_SCALE} multi-object modeling scaling.
 */
public final class VerifiedModelingScaleCallSites implements AutoCloseable {

    /** Alias for {@code ACDrawableForm} class. */
    public static final String MODELING_DRAWABLE_FORM_CLASS = "cubism.editor-command.modeling.drawable-form.class";

    /** Alias for {@code GVector2.getX}. */
    public static final String MODELING_GVECTOR2_GET_X = "cubism.editor-command.modeling.gvector2.get-x";

    /** Alias for {@code GVector2.getY}. */
    public static final String MODELING_GVECTOR2_GET_Y = "cubism.editor-command.modeling.gvector2.get-y";

    /** Alias for {@code CEViewContext_FormAnimationView} class. */
    public static final String MODELING_VIEW_CONTEXT_FORM_ANIMATION_VIEW =
            "cubism.editor-command.modeling.view-context.form-animation.class";

    /** Alias for {@code CModel.getObject}. */
    public static final String MODELING_MODEL_GET_OBJECT = "cubism.editor-command.modeling.model.get-object";

    /** Alias for {@code ACParameterControllable.getCurrentKeyform}. */
    public static final String MODELING_CONTROLLABLE_CURRENT_KEYFORM =
            "cubism.editor-command.modeling.controllable.current-keyform";

    /** Alias for {@code CWarpDeformerForm} class. */
    public static final String MODELING_WARP_DEFORMER_FORM_CLASS =
            "cubism.editor-command.modeling.warp-deformer-form.class";

    /** Alias for {@code ACDrawableForm.getBoundsRect}. */
    public static final String MODELING_DRAWABLE_FORM_BOUNDS_RECT =
            "cubism.editor-command.modeling.drawable-form.bounds-rect";

    /** Alias for {@code GRectF(float, float, float, float)} constructor. */
    public static final String MODELING_GRECTF_CTOR = "cubism.editor-command.modeling.grectf.ctor";

    /** Alias for {@code GRectF.getCenter}. */
    public static final String MODELING_GRECTF_GET_CENTER = "cubism.editor-command.modeling.grectf.get-center";

    /** Alias for {@code CAffine()} constructor. */
    public static final String MODELING_CAFFINE_CTOR = "cubism.editor-command.modeling.caffine.ctor";

    /** Alias for {@code CAffine.translate}. */
    public static final String MODELING_CAFFINE_TRANSLATE = "cubism.editor-command.modeling.caffine.translate";

    /** Alias for {@code CAffine.scale}. */
    public static final String MODELING_CAFFINE_SCALE = "cubism.editor-command.modeling.caffine.scale";

    /** Alias for {@code AffineTransform(CAffine)} constructor. */
    public static final String MODELING_AFFINE_TRANSFORM_CTOR = "cubism.editor-command.modeling.affine-transform.ctor";

    /** Alias for {@code ACForm.transform$default}. */
    public static final String MODELING_ACFORM_TRANSFORM_DEFAULT =
            "cubism.editor-command.modeling.acform.transform-default";

    /** Alias for {@code ICopyable.copy$default}. */
    public static final String MODELING_COPYABLE_COPY_DEFAULT = "cubism.editor-command.modeling.copyable.copy-default";

    /** Alias for {@code CRotationDeformerForm} class. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_CLASS =
            "cubism.editor-command.modeling.rotation-deformer-form.class";

    /** Alias for {@code CRotationDeformerForm.getScale}. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_GET_SCALE =
            "cubism.editor-command.modeling.rotation-deformer-form.get-scale";

    /** Alias for {@code CRotationDeformerForm.setScale}. */
    public static final String MODELING_ROTATION_DEFORMER_FORM_SET_SCALE =
            "cubism.editor-command.modeling.rotation-deformer-form.set-scale";

    private static final String MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT =
            "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit";

    private final VerifiedCallSiteBundle bundle;
    private final VerifiedClassCheck viewContextFormAnimationViewClass;
    private final VerifiedClassCheck warpDeformerFormClass;
    private final VerifiedClassCheck drawableFormClass;
    private final VerifiedClassCheck rotationDeformerFormClass;
    private final VerifiedMethodCallSite modelGetObject;
    private final VerifiedMethodCallSite controllableCurrentKeyform;
    private final VerifiedMethodCallSite controllableHandlerCreateUndoKeyformEdit;
    private final VerifiedMethodCallSite drawableFormBoundsRect;
    private final VerifiedMethodCallSite grectfGetCenter;
    private final VerifiedMethodCallSite gvector2GetX;
    private final VerifiedMethodCallSite gvector2GetY;
    private final VerifiedMethodCallSite caffineTranslate;
    private final VerifiedMethodCallSite caffineScale;
    private final VerifiedMethodCallSite rotationDeformerFormGetScale;
    private final VerifiedMethodCallSite rotationDeformerFormSetScale;
    private final VerifiedMethodCallSite acformTransformDefaultStatic;
    private final VerifiedMethodCallSite copyableCopyDefaultStatic;
    private final VerifiedConstructorCallSite grectfCtor;
    private final VerifiedConstructorCallSite caffineCtor;
    private final VerifiedConstructorCallSite affineTransformCtor;

    private VerifiedModelingScaleCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.viewContextFormAnimationViewClass = bundle.bindClassOptional(MODELING_VIEW_CONTEXT_FORM_ANIMATION_VIEW);
        this.warpDeformerFormClass = bundle.bindClassOptional(MODELING_WARP_DEFORMER_FORM_CLASS);
        this.drawableFormClass = bundle.bindClassOptional(MODELING_DRAWABLE_FORM_CLASS);
        this.rotationDeformerFormClass = bundle.bindClassOptional(MODELING_ROTATION_DEFORMER_FORM_CLASS);
        this.modelGetObject = bundle.bindOptional(MODELING_MODEL_GET_OBJECT);
        this.controllableCurrentKeyform = bundle.bindOptional(MODELING_CONTROLLABLE_CURRENT_KEYFORM);
        this.controllableHandlerCreateUndoKeyformEdit =
                bundle.bindOptional(MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT);
        this.drawableFormBoundsRect = bundle.bindOptional(MODELING_DRAWABLE_FORM_BOUNDS_RECT);
        this.grectfGetCenter = bundle.bindOptional(MODELING_GRECTF_GET_CENTER);
        this.gvector2GetX = bundle.bindOptional(MODELING_GVECTOR2_GET_X);
        this.gvector2GetY = bundle.bindOptional(MODELING_GVECTOR2_GET_Y);
        this.caffineTranslate = bundle.bindOptional(MODELING_CAFFINE_TRANSLATE);
        this.caffineScale = bundle.bindOptional(MODELING_CAFFINE_SCALE);
        this.rotationDeformerFormGetScale = bundle.bindOptional(MODELING_ROTATION_DEFORMER_FORM_GET_SCALE);
        this.rotationDeformerFormSetScale = bundle.bindOptional(MODELING_ROTATION_DEFORMER_FORM_SET_SCALE);
        this.acformTransformDefaultStatic = bundle.bindStaticOptional(MODELING_ACFORM_TRANSFORM_DEFAULT);
        this.copyableCopyDefaultStatic = bundle.bindStaticOptional(MODELING_COPYABLE_COPY_DEFAULT);
        this.grectfCtor = bundle.bindConstructorOptional(MODELING_GRECTF_CTOR);
        this.caffineCtor = bundle.bindConstructorOptional(MODELING_CAFFINE_CTOR);
        this.affineTransformCtor = bundle.bindConstructorOptional(MODELING_AFFINE_TRANSFORM_CTOR);
    }

    /**
     * Binds the modeling-scale call-site table against the given verified member resolver.
     *
     * @param resolver the modeling-command verified member resolver
     * @return the bound call-site table
     */
    public static VerifiedModelingScaleCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(
                Objects.requireNonNull(resolver, "resolver"), VerifiedModelingScaleCallSites::new);
    }

    private static <T> T require(final T site, final String alias) {
        if (site == null) {
            throw new IllegalStateException("verified selector is not bound for alias " + alias);
        }
        return site;
    }

    /**
     * Returns the class check for {@code CEViewContext_FormAnimationView}.
     *
     * @return the bound class check
     */
    public VerifiedClassCheck viewContextFormAnimationViewClass() {
        return require(viewContextFormAnimationViewClass, MODELING_VIEW_CONTEXT_FORM_ANIMATION_VIEW);
    }

    /**
     * Returns the class check for {@code CWarpDeformerForm}.
     *
     * @return the bound class check
     */
    public VerifiedClassCheck warpDeformerFormClass() {
        return require(warpDeformerFormClass, MODELING_WARP_DEFORMER_FORM_CLASS);
    }

    /**
     * Returns the class check for {@code ACDrawableForm}.
     *
     * @return the bound class check
     */
    public VerifiedClassCheck drawableFormClass() {
        return require(drawableFormClass, MODELING_DRAWABLE_FORM_CLASS);
    }

    /**
     * Returns the class check for {@code CRotationDeformerForm}.
     *
     * @return the bound class check
     */
    public VerifiedClassCheck rotationDeformerFormClass() {
        return require(rotationDeformerFormClass, MODELING_ROTATION_DEFORMER_FORM_CLASS);
    }

    /**
     * Returns the call site for {@code CModel.getObject}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite modelGetObject() {
        return require(modelGetObject, MODELING_MODEL_GET_OBJECT);
    }

    /**
     * Returns the call site for {@code ACParameterControllable.getCurrentKeyform}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite controllableCurrentKeyform() {
        return require(controllableCurrentKeyform, MODELING_CONTROLLABLE_CURRENT_KEYFORM);
    }

    /**
     * Returns the call site for {@code ACParameterControllableHandler.createUndo_forKeyformEdit}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite controllableHandlerCreateUndoKeyformEdit() {
        return require(
                controllableHandlerCreateUndoKeyformEdit, MODELING_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT);
    }

    /**
     * Returns the call site for {@code ACDrawableForm.getBoundsRect}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite drawableFormBoundsRect() {
        return require(drawableFormBoundsRect, MODELING_DRAWABLE_FORM_BOUNDS_RECT);
    }

    /**
     * Returns the call site for {@code GRectF.getCenter}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite grectfGetCenter() {
        return require(grectfGetCenter, MODELING_GRECTF_GET_CENTER);
    }

    /**
     * Returns the call site for {@code GVector2.getX}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite gvector2GetX() {
        return require(gvector2GetX, MODELING_GVECTOR2_GET_X);
    }

    /**
     * Returns the call site for {@code GVector2.getY}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite gvector2GetY() {
        return require(gvector2GetY, MODELING_GVECTOR2_GET_Y);
    }

    /**
     * Returns the call site for {@code CAffine.translate}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite caffineTranslate() {
        return require(caffineTranslate, MODELING_CAFFINE_TRANSLATE);
    }

    /**
     * Returns the call site for {@code CAffine.scale}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite caffineScale() {
        return require(caffineScale, MODELING_CAFFINE_SCALE);
    }

    /**
     * Returns the call site for {@code CRotationDeformerForm.getScale}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite rotationDeformerFormGetScale() {
        return require(rotationDeformerFormGetScale, MODELING_ROTATION_DEFORMER_FORM_GET_SCALE);
    }

    /**
     * Returns the call site for {@code CRotationDeformerForm.setScale}.
     *
     * @return the bound method call site
     */
    public VerifiedMethodCallSite rotationDeformerFormSetScale() {
        return require(rotationDeformerFormSetScale, MODELING_ROTATION_DEFORMER_FORM_SET_SCALE);
    }

    /**
     * Returns the static call site for {@code ACForm.transform$default}.
     *
     * @return the bound static method call site
     */
    public VerifiedMethodCallSite acformTransformDefaultStatic() {
        return require(acformTransformDefaultStatic, MODELING_ACFORM_TRANSFORM_DEFAULT);
    }

    /**
     * Returns the static call site for {@code ICopyable.copy$default}.
     *
     * @return the bound static method call site
     */
    public VerifiedMethodCallSite copyableCopyDefaultStatic() {
        return require(copyableCopyDefaultStatic, MODELING_COPYABLE_COPY_DEFAULT);
    }

    /**
     * Returns the constructor call site for {@code GRectF(float, float, float, float)}.
     *
     * @return the bound constructor call site
     */
    public VerifiedConstructorCallSite newGrectfCtor() {
        return require(grectfCtor, MODELING_GRECTF_CTOR);
    }

    /**
     * Returns the constructor call site for {@code CAffine()}.
     *
     * @return the bound constructor call site
     */
    public VerifiedConstructorCallSite newCaffineCtor() {
        return require(caffineCtor, MODELING_CAFFINE_CTOR);
    }

    /**
     * Returns the constructor call site for {@code AffineTransform(CAffine)}.
     *
     * @return the bound constructor call site
     */
    public VerifiedConstructorCallSite newAffineTransformCtor() {
        return require(affineTransformCtor, MODELING_AFFINE_TRANSFORM_CTOR);
    }

    @Override
    public void close() {
        bundle.close();
    }
}

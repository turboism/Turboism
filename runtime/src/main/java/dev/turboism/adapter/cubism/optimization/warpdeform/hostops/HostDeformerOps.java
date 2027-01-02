package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import java.util.List;

/**
 * Host-accessor contract for deformers, warp/rotation forms, and controllable sources.
 */
public interface HostDeformerOps {

    /**
     * Returns the source of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get source
     */
    Object deformerGetSource(Object deformer);

    /**
     * Reads the update version of a controllable {@code source}.
     *
     * @param source the source
     * @return the source get update version
     */
    int sourceGetUpdateVersion(Object source);

    /**
     * Reads the last synchronized update version of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get copied update version
     */
    int deformerGetCopiedUpdateVersion(Object deformer);

    /**
     * Checks whether {@code deformer} requires deformed-form recalculation.
     *
     * @param deformer the deformer
     * @return {@code true} if deformer get dirty deformed form succeeds
     */
    boolean deformerGetDirtyDeformedForm(Object deformer);

    /**
     * Sets the dirty deformed-form flag on {@code deformer}.
     *
     * @param deformer the deformer
     * @param dirty whether dirty is enabled
     */
    void deformerSetDirtyDeformedForm(Object deformer, boolean dirty);

    /**
     * Checks whether {@code deformer} or any ancestor lies outside parameters.
     *
     * @param deformer the deformer
     * @return {@code true} if deformer is param outside hierarchy succeeds
     */
    boolean deformerIsParamOutsideHierarchy(Object deformer);

    /**
     * Returns the interpolated form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get interpolated form
     */
    Object deformerGetInterpolatedForm(Object deformer);

    /**
     * Returns the deformed form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get deformed form
     */
    Object deformerGetDeformedForm(Object deformer);

    /**
     * Returns the affected form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get affected form
     */
    Object deformerGetAffectedForm(Object deformer);

    /**
     * Returns the active calculated form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get calculated form
     */
    Object deformerGetCalculatedForm(Object deformer);

    /**
     * Returns the local animated form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get local animated form
     */
    Object deformerGetLocalAnimatedForm(Object deformer);

    /**
     * Returns the animated form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get animated form
     */
    Object deformerGetAnimatedForm(Object deformer);

    /**
     * Returns the pre-deform form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get pre deform form
     */
    Object deformerGetPreDeformForm(Object deformer);

    /**
     * Returns the pre-clamp morphed form of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get pre clamp morphed form
     */
    Object deformerGetPreClampMorphedForm(Object deformer);

    /**
     * Stores the pre-clamp morphed form on {@code deformer}.
     *
     * @param deformer the deformer
     * @param form the form
     */
    void deformerSetPreClampMorphedForm(Object deformer, Object form);

    /**
     * Returns the GUID of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get guid
     */
    Object deformerGetGuid(Object deformer);

    /**
     * Returns the parent target deformer GUID of {@code deformer}.
     *
     * @param deformer the deformer
     * @return the deformer get target guid
     */
    Object deformerGetTargetGuid(Object deformer);

    /**
     * Assigns the deformed form buffer on {@code deformer}.
     *
     * @param deformer the deformer
     * @param form the form
     */
    void deformerSetDeformedForm(Object deformer, Object form);

    /**
     * Returns the backing float coordinates of warp {@code form}.
     *
     * @param form the form
     * @return the warp form get positions
     */
    float[] warpFormGetPositions(Object form);

    /**
     * Replaces the backing float coordinates of warp {@code form}.
     *
     * @param form the form
     * @param positions the positions
     */
    void warpFormSetPositions(Object form, float[] positions);

    /**
     * Reads origin X coordinate of rotation deformer {@code form}.
     *
     * @param form the form
     * @return the rot form get origin x
     */
    float rotFormGetOriginX(Object form);

    /**
     * Reads origin Y coordinate of rotation deformer {@code form}.
     *
     * @param form the form
     * @return the rot form get origin y
     */
    float rotFormGetOriginY(Object form);

    /**
     * Reads the local scale of rotation deformer {@code form}.
     *
     * @param form the form
     * @return the rot form get scale
     */
    float rotFormGetScale(Object form);

    /**
     * Reads the local angle of rotation deformer {@code form}.
     *
     * @param form the form
     * @return the rot form get angle
     */
    float rotFormGetAngle(Object form);

    /**
     * Checks horizontal reflection flag on rotation deformer {@code form}.
     *
     * @param form the form
     * @return {@code true} if rot form is reflect x succeeds
     */
    boolean rotFormIsReflectX(Object form);

    /**
     * Checks vertical reflection flag on rotation deformer {@code form}.
     *
     * @param form the form
     * @return {@code true} if rot form is reflect y succeeds
     */
    boolean rotFormIsReflectY(Object form);

    /**
     * Writes origin X coordinate of rotation deformer {@code form}.
     *
     * @param form the form
     * @param originX the origin x
     */
    void rotFormSetOriginX(Object form, float originX);

    /**
     * Writes origin Y coordinate of rotation deformer {@code form}.
     *
     * @param form the form
     * @param originY the origin y
     */
    void rotFormSetOriginY(Object form, float originY);

    /**
     * Writes the local scale of rotation deformer {@code form}.
     *
     * @param form the form
     * @param scale the scale
     */
    void rotFormSetScale(Object form, float scale);

    /**
     * Writes the local angle of rotation deformer {@code form}.
     *
     * @param form the form
     * @param angle the angle
     */
    void rotFormSetAngle(Object form, float angle);

    /**
     * Writes horizontal reflection flag on rotation deformer {@code form}.
     *
     * @param form the form
     * @param reflectX whether reflect x is enabled
     */
    void rotFormSetReflectX(Object form, boolean reflectX);

    /**
     * Writes vertical reflection flag on rotation deformer {@code form}.
     *
     * @param form the form
     * @param reflectY whether reflect y is enabled
     */
    void rotFormSetReflectY(Object form, boolean reflectY);

    /**
     * Returns keyforms stored on {@code source}.
     *
     * @param source the source
     * @return the source get keyforms
     */
    List<?> sourceGetKeyforms(Object source);

    /**
     * Returns the default keyform on {@code source}.
     *
     * @param source the source
     * @return the source get default key form
     */
    Object sourceGetDefaultKeyForm(Object source);

    /**
     * Returns the extended keyform grid source when active on {@code source}.
     *
     * @param source the source
     * @return the source get ext keyform grid
     */
    Object sourceGetExtKeyformGrid(Object source);

    /**
     * Returns the base keyform grid source on {@code source}.
     *
     * @param source the source
     * @return the source get keyform grid
     */
    Object sourceGetKeyformGrid(Object source);

    /**
     * Returns the coordinate type on {@code source}.
     *
     * @param source the source
     * @return the source get coord type
     */
    Object sourceGetCoordType(Object source);

    /**
     * Returns morph targets declared on {@code source}.
     *
     * @param source the source
     * @return the source get morph targets
     */
    List<?> sourceGetMorphTargets(Object source);

    /**
     * Returns the base morph-target set on {@code source}.
     *
     * @param source the source
     * @return the source get morph set
     */
    Object sourceGetMorphSet(Object source);

    /**
     * Returns the extended morph-target set when active on {@code source}.
     *
     * @param source the source
     * @return the source get ext morph set
     */
    Object sourceGetExtMorphSet(Object source);

    /**
     * Checks direct visibility on controllable {@code source}.
     *
     * @param source the source
     * @return {@code true} if controllable source is visible succeeds
     */
    boolean controllableSourceIsVisible(Object source);

    /**
     * Checks hierarchical visibility on controllable {@code source}.
     *
     * @param source the source
     * @return {@code true} if controllable source is visible hierarchy succeeds
     */
    boolean controllableSourceIsVisibleHierarchy(Object source);

    /**
     * Returns enclosing parent {@code CPartSource} of {@code source}, or {@code null}.
     *
     * @param source the source
     * @return the controllable source get parent
     */
    Object controllableSourceGetParent(Object source);

    /**
     * Returns enclosing parent {@code CPartGuid} of {@code source}, or {@code null}.
     *
     * @param source the source
     * @return the controllable source get parent guid
     */
    Object controllableSourceGetParentGuid(Object source);

    /**
     * Reads opacity on deformer {@code form}.
     *
     * @param form the form
     * @return the deformer form get opacity
     */
    float deformerFormGetOpacity(Object form);

    /**
     * Returns multiply color on deformer {@code form}.
     *
     * @param form the form
     * @return the deformer form get multiply color
     */
    Object deformerFormGetMultiplyColor(Object form);

    /**
     * Returns screen color on deformer {@code form}.
     *
     * @param form the form
     * @return the deformer form get screen color
     */
    Object deformerFormGetScreenColor(Object form);

    /**
     * Writes opacity on deformer {@code form}.
     *
     * @param form the form
     * @param opacity the opacity
     */
    void deformerFormSetOpacity(Object form, float opacity);

    /**
     * Reads coordinate type on deformer {@code form}.
     *
     * @param form the form
     * @return the deformer form get coord type
     */
    Object deformerFormGetCoordType(Object form);

    /**
     * Writes coordinate type on deformer {@code form}.
     *
     * @param form the form
     * @param coordType the coord type
     */
    void deformerFormSetCoordType(Object form, Object coordType);

    /**
     * Computes cumulative scale, opacity, and tint colors for {@code deformer}.
     *
     * @param deformer the deformer
     * @param parent the parent
     * @param isRotation whether is rotation
     */
    void updateDeformerTotals(Object deformer, Object parent, boolean isRotation);

    /**
     * Transforms child {@code deformer} using {@code parent} and clears dirty state.
     *
     * @param deformer the deformer
     * @param parent the parent
     */
    void transformDeformerIfChild(Object deformer, Object parent);
}

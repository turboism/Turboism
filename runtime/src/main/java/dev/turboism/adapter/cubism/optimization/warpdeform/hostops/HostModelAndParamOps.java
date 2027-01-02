package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import java.util.List;

/**
 * Host-accessor contract for model collections, parameters, float colors, and generic forms.
 */
public interface HostModelAndParamOps {

    /**
     * Returns all deformers attached to {@code model}.
     *
     * @param model the model
     * @return the model get all deformers
     */
    List<?> modelGetAllDeformers(Object model);

    /**
     * Returns all ArtMeshes attached to {@code model}.
     *
     * @param model the model
     * @return the model get all art meshes
     */
    List<?> modelGetAllArtMeshes(Object model);

    /**
     * Returns all parts attached to {@code model}.
     *
     * @param model the model
     * @return the model get all parts
     */
    List<?> modelGetAllParts(Object model);

    /**
     * Returns all ArtPaths attached to {@code model}.
     *
     * @param model the model
     * @return the model get all art paths
     */
    List<?> modelGetAllArtPaths(Object model);

    /**
     * Returns all affecters attached to {@code model}.
     *
     * @param model the model
     * @return the model get all affecters
     */
    List<?> modelGetAllAffecters(Object model);

    /**
     * Returns the parameter set owned by {@code model}.
     *
     * @param model the model
     * @return the model get parameter set
     */
    Object modelGetParameterSet(Object model);

    /**
     * Resolves a deformer by {@code guid} on {@code model}.
     *
     * @param model the model
     * @param guid the guid
     * @return the model get deformer
     */
    Object modelGetDeformer(Object model, Object guid);

    /**
     * Reads the last updated timestamp in milliseconds from {@code model}.
     *
     * @param model the model
     * @return the model get last updated time
     */
    long modelGetLastUpdatedTime(Object model);

    /**
     * Updates the last updated timestamp in milliseconds on {@code model}.
     *
     * @param model the model
     * @param timeMs the time ms
     */
    void modelSetLastUpdatedTime(Object model, long timeMs);

    /**
     * Reads the update version counter from {@code paramSet}.
     *
     * @param paramSet the param set
     * @return the param set get update version
     */
    int paramSetGetUpdateVersion(Object paramSet);

    /**
     * Returns all parameters in {@code paramSet}.
     *
     * @param paramSet the param set
     * @return the param set get parameters
     */
    List<?> paramSetGetParameters(Object paramSet);

    /**
     * Reads parameter value from {@code param}.
     *
     * @param param the param
     * @return the param get value
     */
    float paramGetValue(Object param);

    /**
     * Returns the GUID of {@code param}.
     *
     * @param param the param
     * @return the param get guid
     */
    Object paramGetGuid(Object param);

    /**
     * Returns the source of {@code param}.
     *
     * @param param the param
     * @return the param get source
     */
    Object paramGetSource(Object param);

    /**
     * Returns the GUID of {@code paramSource}.
     *
     * @param paramSource the param source
     * @return the param source get guid
     */
    Object paramSourceGetGuid(Object paramSource);

    /**
     * Reads the maximum parameter value from {@code paramSource}.
     *
     * @param paramSource the param source
     * @return the param source get max value
     */
    float paramSourceGetMaxValue(Object paramSource);

    /**
     * Reads red channel from {@code floatColor}.
     *
     * @param floatColor the float color
     * @return the color get r
     */
    float colorGetR(Object floatColor);

    /**
     * Reads green channel from {@code floatColor}.
     *
     * @param floatColor the float color
     * @return the color get g
     */
    float colorGetG(Object floatColor);

    /**
     * Reads blue channel from {@code floatColor}.
     *
     * @param floatColor the float color
     * @return the color get b
     */
    float colorGetB(Object floatColor);

    /**
     * Reads alpha channel from {@code floatColor}.
     *
     * @param floatColor the float color
     * @return the color get a
     */
    float colorGetA(Object floatColor);

    /**
     * Writes red channel on {@code floatColor}.
     *
     * @param floatColor the float color
     * @param value the value
     */
    void colorSetR(Object floatColor, float value);

    /**
     * Writes green channel on {@code floatColor}.
     *
     * @param floatColor the float color
     * @param value the value
     */
    void colorSetG(Object floatColor, float value);

    /**
     * Writes blue channel on {@code floatColor}.
     *
     * @param floatColor the float color
     * @param value the value
     */
    void colorSetB(Object floatColor, float value);

    /**
     * Writes alpha channel on {@code floatColor}.
     *
     * @param floatColor the float color
     * @param value the value
     */
    void colorSetA(Object floatColor, float value);

    /**
     * Clamps {@code floatColor} channels to valid bounds.
     *
     * @param floatColor the float color
     * @return the float color clamp
     */
    Object floatColorClamp(Object floatColor);

    /**
     * Returns the source owning {@code form}.
     *
     * @param form the form
     * @return the form get source
     */
    Object formGetSource(Object form);

    /**
     * Reads edit version counter on {@code form}.
     *
     * @param form the form
     * @return the form get edit version
     */
    int formGetEditVersion(Object form);

    /**
     * Checks whether {@code form} evaluated outside parameter bounds.
     *
     * @param form the form
     * @return {@code true} if form is parameter outside succeeds
     */
    boolean formIsParameterOutside(Object form);

    /**
     * Resets blendable {@code form} accumulators to zero.
     *
     * @param form the form
     */
    void formZero(Object form);

    /**
     * Accumulates weighted {@code src} into {@code dst}.
     *
     * @param dst the dst
     * @param src the src
     * @param weight the weight
     */
    void formBlend(Object dst, Object src, float weight);

    /**
     * Finalizes accumulated blend state on {@code form}.
     *
     * @param form the form
     */
    void formPostBlend(Object form);

    /**
     * Checks structural compatibility between forms {@code a} and {@code b}.
     *
     * @param a the a value
     * @param b the b value
     * @return {@code true} if form is compatible succeeds
     */
    boolean formIsCompatible(Object a, Object b);

    /**
     * Deep-copies {@code form} using {@code copyInfo}.
     *
     * @param form the form
     * @param copyInfo the copy info
     * @return the form deep copy
     */
    Object formDeepCopy(Object form, Object copyInfo);

    /**
     * Reinitializes {@code dst} from {@code src} using {@code copyInfo}.
     *
     * @param dst the dst
     * @param src the src
     * @param copyInfo the copy info
     */
    void formReinit(Object dst, Object src, Object copyInfo);
}

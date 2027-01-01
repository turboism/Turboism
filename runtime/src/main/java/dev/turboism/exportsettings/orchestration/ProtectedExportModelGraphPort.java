package dev.turboism.exportsettings.orchestration;

import java.io.File;
import java.util.List;

/**
 * Narrow host port for model-source object graph inspection, parameter evaluation, drawable/object
 * naming, deformer hierarchy traversal, and feature-flag queries during protected export.
 */
public interface ProtectedExportModelGraphPort {

    // ------------------------------------------------------------------
    // Model source census
    // ------------------------------------------------------------------

    /**
     * The modeling document owning a model source, or {@code null}.
     *
     * @param modelSource the model source
     * @return the model source document
     */
    Object modelSourceDocument(Object modelSource);

    /**
     * The live model instance of a model source, or {@code null}.
     *
     * @param modelSource the model source
     * @return the model source current instance
     */
    Object modelSourceCurrentInstance(Object modelSource);

    /**
     * Every deformer source in the model source, in model order (immutable).
     *
     * @param modelSource the model source
     * @return the all deformers
     */
    List<?> allDeformers(Object modelSource);

    /**
     * Every parameter-controllable object in the model source (immutable).
     *
     * @param modelSource the model source
     * @return the all objects
     */
    List<?> allObjects(Object modelSource);

    /**
     * Every art mesh source in the model source (immutable).
     *
     * @param modelSource the model source
     * @return the all art meshes
     */
    List<?> allArtMeshes(Object modelSource);

    /**
     * Every part source in the model source, including the root (immutable).
     *
     * @param modelSource the model source
     * @return the all parts
     */
    List<?> allParts(Object modelSource);

    /**
     * The model source's synthetic root part — present in {@link #allParts} but
     * never serialized by the native exporter — or {@code null} when absent.
     *
     * @param modelSource the model source
     * @return the root part
     */
    Object rootPart(Object modelSource);

    /**
     * Every parameter in the model source, in model order (immutable).
     *
     * @param modelSource the model source
     * @return the all parameters
     */
    List<?> allParameters(Object modelSource);

    /**
     * Physics settings sources — outside the parameter-controllable census.
     * Pass-through content: admitted untouched and pinned by identity and
     * structure signature so a mid-session mutation is a drift rejection.
     *
     * @param modelSource the model source
     * @return the all physics settings
     */
    List<?> allPhysicsSettings(Object modelSource);

    /**
     * Motion-sync settings sources — outside the parameter-controllable census.
     * Same pass-through semantics as physics settings.
     *
     * @param modelSource the model source
     * @return the all motion sync settings
     */
    List<?> allMotionSyncSettings(Object modelSource);

    /**
     * Stable model GUID string of a model source.
     *
     * @param modelSource the model source
     * @return the model source guid
     */
    String modelSourceGuid(Object modelSource);

    /**
     * Serializes the live model source to {@code target}
     * ({@code CModelSource.saveModel(File, boolean)}) — the in-memory state the
     * protected export must stage, including edits not yet written to disk.
     * Pure serialization: it never touches the owning document's dirty flag,
     * undo state, selection or file binding.
     *
     * @return {@code true} when the host serializer reported success
     * @param modelSource the model source
     * @param target the target
     */
    boolean serializeModelSource(Object modelSource, File target);

    /**
     * Parameter objects of the model instance's live parameter set (empty when absent).
     *
     * @param modelSource the model source
     * @return the live parameters
     */
    List<?> liveParameters(Object modelSource);

    /**
     * Parameter ID string of a live parameter instance.
     *
     * @param parameter the parameter
     * @return the parameter instance id
     */
    String parameterInstanceId(Object parameter);

    /**
     * Current value of a live parameter instance, or {@code Float.NaN} when unreadable.
     *
     * @param parameter the parameter
     * @return the parameter instance value
     */
    float parameterInstanceValue(Object parameter);

    /**
     * Writes a live parameter instance's value ({@code CParameter.setValue}).
     * Behavior sampling only — used on the disposable copy's model instance,
     * never the authoring document.
     *
     * @param parameterInstance the parameter instance
     * @param value the value
     */
    void setParameterInstanceValue(Object parameterInstance, float value);

    /**
     * Re-evaluates a model instance's calculated forms
     * ({@code CModel.reinitModelInstance_exe} — the self-contained "update
     * model" path that tolerates null view context). Behavior sampling only.
     *
     * @param modelInstance the model instance
     */
    void evaluateModelInstance(Object modelInstance);

    /**
     * Instance ArtMeshes of a live model instance (empty when unreadable).
     *
     * @param modelInstance the model instance
     * @return the model instance art meshes
     */
    List<?> modelInstanceArtMeshes(Object modelInstance);

    /**
     * The source object an instance ArtMesh evaluates, or {@code null}.
     *
     * @param artMeshInstance the art mesh instance
     * @return the art mesh instance source
     */
    Object artMeshInstanceSource(Object artMeshInstance);

    /**
     * Evaluated vertex positions of an instance ArtMesh's calculated form —
     * post-deformation geometry in model space — or {@code null} when the form
     * cannot be read.
     *
     * @param artMeshInstance the art mesh instance
     * @return the evaluated art mesh positions
     */
    float[] evaluatedArtMeshPositions(Object artMeshInstance);

    // ------------------------------------------------------------------
    // Object identity
    // ------------------------------------------------------------------

    /**
     * Stable GUID string of a parameter-controllable source.
     *
     * @param source the source
     * @return the object guid
     */
    String objectGuid(Object source);

    /**
     * ID string of a parameter-controllable source.
     *
     * @param source the source
     * @return the object id string
     */
    String objectIdString(Object source);

    /**
     * Local name of a parameter-controllable source.
     *
     * @param source the source
     * @return the object local name
     */
    String objectLocalName(Object source);

    /**
     * Rewrites a source's local name — disposable-copy obfuscation only.
     *
     * @param source the source
     * @param name the name
     */
    void setObjectLocalName(Object source, String name);

    /**
     * Drawable ID string of an ArtMesh source, or {@code null} when unreadable.
     *
     * @param drawableSource the drawable source
     * @return the drawable id string
     */
    String drawableIdString(Object drawableSource);

    /**
     * Rewrites an ArtMesh source's drawable ID — disposable-copy obfuscation only.
     *
     * @param drawableSource the drawable source
     * @param idString the id string
     */
    void setDrawableId(Object drawableSource, String idString);

    /**
     * Parameter ID string of a parameter <em>source</em>. Parameter sources are
     * not parameter-controllable sources — they need their own accessor.
     *
     * @param parameterSource the parameter source
     * @return the parameter source id string
     */
    String parameterSourceIdString(Object parameterSource);

    /**
     * Stable GUID string of a parameter source ({@code CParameterSource.getGuid}).
     * Physics input/output entries reference their parameter through this GUID —
     * the census resolves it to the pinned parameter ID so a physics reference
     * that cannot be resolved fails closed.
     *
     * @param parameterSource the parameter source
     * @return the parameter source guid
     */
    String parameterSourceGuid(Object parameterSource);

    /**
     * Display name of a parameter source, or {@code null} when unreadable.
     *
     * @param parameterSource the parameter source
     * @return the parameter source name
     */
    String parameterSourceName(Object parameterSource);

    /**
     * Minimum of a parameter source's evaluable range, or {@code null} unreadable.
     *
     * @param parameterSource the parameter source
     * @return the parameter source min value
     */
    Float parameterSourceMinValue(Object parameterSource);

    /**
     * Maximum of a parameter source's evaluable range, or {@code null} unreadable.
     *
     * @param parameterSource the parameter source
     * @return the parameter source max value
     */
    Float parameterSourceMaxValue(Object parameterSource);

    /**
     * A parameter source's default value, or {@code null} when unreadable.
     *
     * @param parameterSource the parameter source
     * @return the parameter source default value
     */
    Float parameterSourceDefaultValue(Object parameterSource);

    /**
     * A parameter source's repeat flag, or {@code null} when unreadable.
     *
     * @param parameterSource the parameter source
     * @return {@code true} if parameter source repeat succeeds
     */
    Boolean parameterSourceRepeat(Object parameterSource);

    /**
     * Keyform bindings of a controllable source across both its keyform grids
     * (normal and extended), deduplicated by identity. Empty when the source has
     * no grid.
     *
     * @param controllableSource the controllable source
     * @return the keyform bindings
     */
    List<?> keyformBindings(Object controllableSource);

    /**
     * Parameter ID string a keyform binding targets, or {@code null} when absent.
     *
     * @param binding the binding
     * @return the keyform binding parameter id
     */
    String keyformBindingParameterId(Object binding);

    /**
     * Key positions a keyform binding contributes to its parameter (immutable).
     *
     * @param binding the binding
     * @return the keyform binding keys
     */
    List<Float> keyformBindingKeys(Object binding);

    /**
     * True when {@code object} is a deformer source.
     *
     * @param object the object
     * @return {@code true} if is deformer source
     */
    boolean isDeformerSource(Object object);

    /**
     * True when {@code object} is a parameter-controllable source — the
     * supertype of every member {@link #allObjects} may carry. Objects failing
     * this check have no pinnable identity and cannot pass through.
     *
     * @param object the object
     * @return {@code true} if is controllable source
     */
    boolean isControllableSource(Object object);

    /**
     * Stable family token for a census object — {@code warp}, {@code rotation},
     * {@code artmesh}, {@code part}, {@code glue}, {@code art-path},
     * {@code alias}, a package-derived token such as {@code deform-path}, or a
     * bounded {@code unknown:<class-clue>} token when no family matches.
     * Diagnostics only; never {@code null} and never longer than a short token.
     *
     * @param object the object
     * @return the census family
     */
    String censusFamily(Object object);

    /**
     * True when {@code object} is a warp deformer source.
     *
     * @param object the object
     * @return {@code true} if is warp deformer
     */
    boolean isWarpDeformer(Object object);

    /**
     * True when {@code object} is a rotation deformer source.
     *
     * @param object the object
     * @return {@code true} if is rotation deformer
     */
    boolean isRotationDeformer(Object object);

    /**
     * True when {@code object} is an art mesh source.
     *
     * @param object the object
     * @return {@code true} if is art mesh source
     */
    boolean isArtMeshSource(Object object);

    /**
     * True when {@code object} is a part source.
     *
     * @param object the object
     * @return {@code true} if is part source
     */
    boolean isPartSource(Object object);

    /**
     * True when {@code object} is a Glue affecter source. Glue is admitted as an
     * untouched pass-through channel: it is never flattened, renamed or
     * re-identified, but it is still censused so a mutation during the session is
     * detected instead of silently published.
     *
     * @param object the object
     * @return {@code true} if is glue source
     */
    boolean isGlueSource(Object object);

    /**
     * Ordered {@code [targetArtMeshA, targetArtMeshB]} stable-GUID strings of one
     * Glue source's mesh references; a {@code null} entry means the reference did
     * not resolve to a live source. Glue references ride on GUIDs, which ArtMesh
     * name/ID obfuscation never rewrites — the census pins them so a drift is a
     * rejection rather than an invisible reference break.
     *
     * @param glueSource the glue source
     * @return the glue target guids
     */
    List<String> glueTargetGuids(Object glueSource);

    /**
     * Child-membership GUID strings of a part source — the part palette nesting
     * (child parts and member drawables/deformers). Empty when none or unreadable.
     *
     * @param partSource the part source
     * @return the part child guids
     */
    List<String> partChildGuids(Object partSource);

    /**
     * Parent-edge GUID string of a controllable source
     * ({@code getTargetDeformerGuid}) — the parent deformer a source hangs
     * under, or {@code null} for a root-level member. Flattening may
     * legitimately re-root a pass-through object's parent edge (the removed
     * deformer), so the drift check treats a transition to {@code null} as
     * legal and any other change as drift.
     *
     * @param source the source
     * @return the source target deformer guid
     */
    String sourceTargetDeformerGuid(Object source);

    /**
     * Ordered reference-GUID strings a pass-through object carries, composed
     * per family: Glue returns its two target ArtMesh GUIDs, an ArtPath its
     * brush GUID then clip-mask GUIDs, an alias its reference-object GUID then
     * clip-mask GUIDs, a Part its clip-mask GUIDs, an ArtMesh its clip-mask
     * GUIDs; a family without references returns an empty list. Entries are
     * {@code null} when the reference slot is unset. These references ride on
     * stable GUIDs, which ArtMesh name/ID obfuscation never rewrites — the
     * census pins them so a drift is a rejection rather than an invisible
     * reference break.
     *
     * @param source the source
     * @return the pass through reference guids
     */
    List<String> passThroughReferenceGuids(Object source);

    /**
     * Ordered {@code key=value} flag tokens pinning the host-reported content
     * flags of a source — drawable clip-inversion, part offscreen/clipping/
     * color-composition/alpha-composition, alias flags — empty for families
     * without pinnable flags or on hosts that do not expose them. Tokens are
     * deterministic so a silent flag mutation is a drift rejection.
     *
     * @param source the source
     * @return the pass through flag signature
     */
    List<String> passThroughFlagSignature(Object source);

    /**
     * Deformer GUID string; the receiver must be a deformer source.
     *
     * @param deformerSource the deformer source
     * @return the deformer guid
     */
    String deformerGuid(Object deformerSource);

    /**
     * Target (parent) deformer GUID string, or {@code null} when absent.
     *
     * @param deformerSource the deformer source
     * @return the deformer target guid
     */
    String deformerTargetGuid(Object deformerSource);

    // ------------------------------------------------------------------
    // Deformer structure inspection (flatten diagnostics)
    // ------------------------------------------------------------------

    /**
     * Direct children of a deformer source — every controllable source whose
     * target deformer is this one ({@code ACDeformerSource.getDeformerChildren}).
     * Drawables and nested deformers alike; empty for a childless deformer.
     *
     * @param deformerSource the deformer source
     * @return the deformer children
     */
    List<?> deformerChildren(Object deformerSource);

    // ------------------------------------------------------------------
    // Extended-interpolation eligibility gate
    // ------------------------------------------------------------------

    /**
     * Whether any object of the model source uses extended interpolation.
     *
     * <p>Reads every object's keyform grid bindings host-side: a non-{@code LINEAR}
     * extended-interpolation type or an illegal-extended flag counts as usage. This is
     * the host-resolved form of the planner's unresolved preflight condition; when it
     * returns {@code true} (or cannot be proven {@code false}) the export rejects.</p>
     *
     * @param modelSource the model source
     * @return {@code true} if uses extended interpolation succeeds
     */
    boolean usesExtendedInterpolation(Object modelSource);

    /**
     * Whether a single parameter-controllable source (e.g. a deformer) uses extended interpolation.
     *
     * @param controllableSource the controllable source
     * @return {@code true} if uses extended interpolation for source succeeds
     */
    boolean usesExtendedInterpolationForSource(Object controllableSource);

    /**
     * Content feature families the host reports for a model source via its own
     * {@code contain*} gates — the authoritative semantic checks for content
     * the object census cannot see (blend/multiply/screen color, morph-target
     * parameters and enhancements, aliases, art paths, inverted clipping, quad
     * transforms, offscreen rendering, motion sync). Detected families are
     * pass-through content: the returned tokens are pinned in the census so a
     * feature silently appearing or disappearing mid-session is a drift
     * rejection. Empty means the host detects none of them.
     *
     * @param modelSource the model source
     * @return the model feature flags
     */
    List<String> modelFeatureFlags(Object modelSource);

    /**
     * Content structures embedded inside an otherwise-allowed controllable
     * source — invisible to the {@link #allObjects} census because they live in
     * members, not the object list: keyform morph-target sets, extended morph
     * target sets and any attached extension objects (deform-path skinning
     * lives here). They are pass-through content: the token list is pinned in
     * the census so a mutation or serialization loss is a drift rejection.
     * Empty means the source carries none of them.
     *
     * @param controllableSource the controllable source
     * @return the embedded content families
     */
    List<String> embeddedContentFamilies(Object controllableSource);
}

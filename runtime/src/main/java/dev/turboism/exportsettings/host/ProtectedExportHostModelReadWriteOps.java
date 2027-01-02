package dev.turboism.exportsettings.host;

import static dev.turboism.exportsettings.host.ProtectedExportHostVocabulary.*;

import dev.turboism.adapter.cubism.profile.CubismExportHostProfile;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Model-object-graph half of {@link VerifiedProtectedExportHostOperations}: the model source
 * census reads, the drawable/parameter/deformer reflection reads and the two rewrites the
 * protected ArtMesh obfuscation pass needs, plus the embedded-content and family facts the
 * census pins.
 *
 * <p>Package-private and read-mostly on purpose. It never decides whether a rewrite is
 * admissible — {@code ProtectedExportOrchestrator} owns that — and it never carries a host
 * object out of the package. Every member access still resolves through
 * {@link VerifiedMemberResolver}, so a stale or tampered host fails closed here exactly as it
 * did inside the operations facade.</p>
 */
final class ProtectedExportHostModelReadWriteOps {

    private final GeneratedProtectedExportCallSites handles;
    private final boolean cubism52;
    private final Map<String, String> admittedFeatureGates;

    /**
     * Binds the reads to one exact-version resolver. {@code cubism52} gates the alias and part
     * clip-mask members the reviewed 5.2.03 surface does not declare; the gate roster is the one
     * the admitted record verified.
     */
    ProtectedExportHostModelReadWriteOps(
            final VerifiedMemberResolver resolver,
            final boolean cubism52,
            final Map<String, String> admittedFeatureGates) {
        this(
                GeneratedProtectedExportCallSites.bind(Objects.requireNonNull(resolver, "resolver")),
                cubism52,
                admittedFeatureGates);
    }

    ProtectedExportHostModelReadWriteOps(
            final GeneratedProtectedExportCallSites handles,
            final boolean cubism52,
            final Map<String, String> admittedFeatureGates) {
        this.handles = Objects.requireNonNull(handles, "handles");
        this.cubism52 = cubism52;
        this.admittedFeatureGates = Objects.requireNonNull(admittedFeatureGates, "admittedFeatureGates");
    }

    GeneratedProtectedExportCallSites handles() {
        return handles;
    }

    // ------------------------------------------------------------------
    // Model source census
    // ------------------------------------------------------------------

    Object modelSourceDocument(final Object modelSource) {
        return modelSource == null ? null : handles.msDocument().invoke(modelSource);
    }

    Object modelSourceCurrentInstance(final Object modelSource) {
        return modelSource == null ? null : handles.msInstance().invoke(modelSource);
    }

    List<?> allDeformers(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msDeformers().invoke(verified));
    }

    List<?> allObjects(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msObjects().invoke(verified));
    }

    List<?> allArtMeshes(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msArtMeshes().invoke(verified));
    }

    List<?> allParts(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msParts().invoke(verified));
    }

    Object rootPart(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return handles.msRootPart().invoke(verified);
    }

    List<?> allParameters(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msParameters().invoke(verified));
    }

    List<?> allPhysicsSettings(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msPhysics().invoke(verified));
    }

    List<?> allMotionSyncSettings(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        return listOf(handles.msMotionSync().invoke(verified));
    }

    String modelSourceGuid(final Object modelSource) {
        final Object verified = requireModelSource(modelSource);
        final Object guid = handles.msGuid().invoke(verified);
        return guid == null ? null : (String) handles.guidUuid().invoke(guid);
    }

    private Object requireModelSource(final Object modelSource) {
        if (!handles.modelSourceClass().isInstance(modelSource)) {
            throw new IllegalStateException("object is not a verified model source");
        }
        return modelSource;
    }

    boolean serializeModelSource(final Object modelSource, final File target) {
        Objects.requireNonNull(target, "target");
        // saveModel(File, Z) is the model source's own serializer — the same
        // entry CModelingDocument.saveDocument delegates to, minus the
        // document-state updates (saved timestamp, project wiring) that would
        // disturb the live session. The boolean is the developer-mode
        // save-obfuscation flag; staging always writes the un-obfuscated form
        // because the copy's census must match the live census before the
        // planned obfuscation pass rewrites it.
        final Object verified = requireModelSource(modelSource);
        return Boolean.TRUE.equals(handles.msSaveModel().invoke(verified, target, Boolean.FALSE));
    }

    List<?> liveParameters(final Object modelSource) {
        final Object instance = modelSourceCurrentInstance(modelSource);
        if (instance == null || !handles.modelClass().isInstance(instance)) {
            return List.of();
        }
        final Object parameterSet = handles.modelParameterSet().invoke(instance);
        if (parameterSet == null || !handles.parameterSetClass().isInstance(parameterSet)) {
            return List.of();
        }
        return listOf(handles.parameterSetParameters().invoke(parameterSet));
    }

    String parameterInstanceId(final Object parameter) {
        if (parameter == null || !handles.parameterInstanceClass().isInstance(parameter)) {
            return null;
        }
        final Object id = handles.parameterInstanceId().invoke(parameter);
        return id == null ? null : (String) handles.idString().invoke(id);
    }

    float parameterInstanceValue(final Object parameter) {
        if (parameter == null || !handles.parameterInstanceClass().isInstance(parameter)) {
            return Float.NaN;
        }
        final Object value = handles.parameterInstanceValue().invoke(parameter);
        return value instanceof Number n ? n.floatValue() : Float.NaN;
    }

    /**
     * {@code CParameter.setValue} on a live parameter instance — behavior-sampling
     * writes only ever land on the disposable copy's model instance.
     */
    void setParameterInstanceValue(final Object parameterInstance, final float value) {
        if (!handles.parameterInstanceClass().isInstance(parameterInstance)) {
            throw new IllegalStateException("object is not a parameter instance");
        }
        handles.parameterInstanceSetValue().invoke(parameterInstance, value);
    }

    /**
     * {@code CModel.reinitModelInstance_exe} — the self-contained "update model"
     * evaluation: rebuilds instance objects and refreshes calculated forms with
     * no view context required.
     */
    void evaluateModelInstance(final Object modelInstance) {
        if (!handles.modelClass().isInstance(modelInstance)) {
            throw new IllegalStateException("object is not a model instance");
        }
        handles.modelReinitExe().invoke(modelInstance);
    }

    List<?> modelInstanceArtMeshes(final Object modelInstance) {
        if (!handles.modelClass().isInstance(modelInstance)) {
            return List.of();
        }
        return listOf(handles.modelArtMeshes().invoke(modelInstance));
    }

    Object artMeshInstanceSource(final Object artMeshInstance) {
        if (!handles.artMeshInstanceClass().isInstance(artMeshInstance)) {
            return null;
        }
        return handles.artMeshInstanceSource().invoke(artMeshInstance);
    }

    float[] evaluatedArtMeshPositions(final Object artMeshInstance) {
        if (!handles.artMeshInstanceClass().isInstance(artMeshInstance)) {
            return null;
        }
        final Object form = handles.artMeshInstanceForm().invoke(artMeshInstance);
        if (!handles.artMeshFormClass().isInstance(form)) {
            return null;
        }
        final Object positions = handles.artMeshFormPositions().invoke(form);
        return positions instanceof float[] array ? array.clone() : null;
    }

    // ------------------------------------------------------------------
    // Controllable / drawable / parameter reflections
    // ------------------------------------------------------------------

    /**
     * {@code ACDeformerSource.getDeformerChildren} — every controllable source
     * whose target deformer is this one. Drawable children carry no keyform
     * bindings of their own here; the caller filters by class.
     */
    List<?> deformerChildren(final Object deformerSource) {
        if (!handles.deformerClass().isInstance(deformerSource)) {
            return List.of();
        }
        return listOf(handles.deformerChildren().invoke(deformerSource));
    }

    /**
     * Bakes a single deformer directly into its children at the model layer
     * ({@code ModelHandler.a(List, CModel, true)}) without mutating editor selection state.
     */
    void bakeDeformer(final Object modelSource, final Object modelInstance, final Object deformer) {
        final Object verifiedSource = requireModelSource(modelSource);
        if (!handles.modelClass().isInstance(modelInstance)) {
            throw new IllegalStateException("object is not a verified model instance");
        }
        if (!handles.deformerClass().isInstance(deformer)) {
            throw new IllegalStateException("object is not a verified deformer source");
        }
        final Object handler = handles.msHandler().invoke(verifiedSource);
        if (handler == null || !handles.modelHandlerClass().isInstance(handler)) {
            throw new IllegalStateException("model source does not expose a verified model handler");
        }
        handles.modelHandlerBakeDeformer().invoke(handler, List.of(deformer), modelInstance, Boolean.TRUE);
    }

    /**
     * Rewrites a parameter-controllable source's local name. Used only by the protected
     * ArtMesh obfuscation pass on the disposable copy (never on the authoring document).
     */
    void setObjectLocalName(final Object source, final String name) {
        handles.sourceSetLocalName()
                .invoke(Objects.requireNonNull(source, "source"), Objects.requireNonNull(name, "name"));
    }

    /**
     * Rewrites a drawable source's ID on the disposable copy. Rejecting callers that are
     * not drawable sources keeps the M5 pass scoped to ArtMesh identities.
     */
    void setDrawableId(final Object drawableSource, final String idString) {
        if (!handles.drawableClass().isInstance(drawableSource)) {
            throw new IllegalStateException("object is not a drawable source");
        }
        final Object newId = handles.drawableIdCreate().construct(idString);
        handles.drawableIdSet().invoke(drawableSource, newId);
    }

    /** Drawable-specific ID string of an ArtMesh/drawable source. */
    String drawableIdString(final Object drawableSource) {
        if (!handles.drawableClass().isInstance(drawableSource)) {
            return null;
        }
        final Object id = handles.drawableIdGet().invoke(drawableSource);
        return id == null ? null : (String) handles.idString().invoke(id);
    }

    /**
     * Parameter sources are not parameter-controllable: their ID is a
     * {@code CParameterId} reached through the source's own accessor.
     */
    String parameterSourceIdString(final Object parameterSource) {
        if (!handles.parameterClass().isInstance(parameterSource)) {
            return null;
        }
        final Object id = handles.parameterSourceId().invoke(parameterSource);
        return id == null ? null : (String) handles.idString().invoke(id);
    }

    String parameterSourceName(final Object parameterSource) {
        if (!handles.parameterClass().isInstance(parameterSource)) {
            return null;
        }
        final Object name = handles.parameterSourceName().invoke(parameterSource);
        return name instanceof String text ? text : null;
    }

    Float parameterSourceMinValue(final Object parameterSource) {
        return floatParameterMember(handles.parameterSourceMin(), parameterSource);
    }

    Float parameterSourceMaxValue(final Object parameterSource) {
        return floatParameterMember(handles.parameterSourceMax(), parameterSource);
    }

    Float parameterSourceDefaultValue(final Object parameterSource) {
        return floatParameterMember(handles.parameterSourceDefault(), parameterSource);
    }

    Boolean parameterSourceRepeat(final Object parameterSource) {
        if (!handles.parameterClass().isInstance(parameterSource)) {
            return null;
        }
        final Object repeat = handles.parameterSourceRepeat().invoke(parameterSource);
        return repeat instanceof Boolean flag ? flag : null;
    }

    /**
     * All keyform bindings of a controllable source across both its grids — the same
     * grid pair the extended-interpolation gate reads, deduplicated by identity so a
     * shared grid object is only counted once.
     */
    List<?> keyformBindings(final Object controllableSource) {
        final java.util.Set<Object> grids = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        final List<Object> bindings = new ArrayList<>();
        for (VerifiedMethodCallSite gridSite :
                new VerifiedMethodCallSite[] {handles.sourceGrid(), handles.sourceExtGrid()}) {
            final Object grid = controllableSource == null ? null : gridSite.invoke(controllableSource);
            if (grid == null || !grids.add(grid) || !handles.gridClass().isInstance(grid)) {
                continue;
            }
            bindings.addAll(listOf(handles.gridBindings().invoke(grid)));
        }
        return List.copyOf(bindings);
    }

    String keyformBindingParameterId(final Object binding) {
        if (!handles.bindingClass().isInstance(binding)) {
            return null;
        }
        final Object id = handles.bindingParameterId().invoke(binding);
        return id == null ? null : (String) handles.idString().invoke(id);
    }

    List<Float> keyformBindingKeys(final Object binding) {
        if (!handles.bindingClass().isInstance(binding)) {
            return List.of();
        }
        final Object keys = handles.bindingKeys().invoke(binding);
        if (!(keys instanceof List<?> list)) {
            return List.of();
        }
        final List<Float> positions = new ArrayList<>();
        for (Object key : list) {
            if (key instanceof Number number) {
                positions.add(number.floatValue());
            }
        }
        return List.copyOf(positions);
    }

    boolean isPartSource(final Object object) {
        return handles.partClass().isInstance(object);
    }

    boolean isGlueSource(final Object object) {
        return handles.glueClass().isInstance(object);
    }

    List<String> glueTargetGuids(final Object glueSource) {
        if (!handles.glueClass().isInstance(glueSource)) {
            return List.of();
        }
        final List<String> targets = new ArrayList<>(2);
        for (VerifiedMethodCallSite targetSite :
                new VerifiedMethodCallSite[] {handles.glueTargetA(), handles.glueTargetB()}) {
            final Object mesh = targetSite.invoke(glueSource);
            targets.add(mesh == null || !handles.artMeshClass().isInstance(mesh) ? null : objectGuid(mesh));
        }
        return java.util.Collections.unmodifiableList(targets);
    }

    List<String> partChildGuids(final Object partSource) {
        if (!handles.partClass().isInstance(partSource)) {
            return List.of();
        }
        final Object guids = handles.partChildGuids().invoke(partSource);
        if (!(guids instanceof List<?> list)) {
            return List.of();
        }
        final List<String> children = new ArrayList<>();
        for (Object guid : list) {
            final Object uuid = guid == null ? null : handles.guidUuid().invoke(guid);
            if (uuid instanceof String text) {
                children.add(text);
            }
        }
        return List.copyOf(children);
    }

    boolean isControllableSource(final Object object) {
        return handles.controllableClass().isInstance(object);
    }

    String sourceTargetDeformerGuid(final Object source) {
        if (source == null || !handles.controllableClass().isInstance(source)) {
            return null;
        }
        final Object target = handles.sourceTargetDeformer().invoke(source);
        return target == null ? null : (String) handles.guidUuid().invoke(target);
    }

    /**
     * Ordered reference GUIDs a census member carries, composed per family. Glue
     * targets are resolved mesh GUIDs; ArtPath carries its brush GUID followed by
     * clip-mask GUIDs; an alias carries its reference-object GUID followed by
     * clip-mask GUIDs; parts and ArtMeshes carry clip-mask GUIDs. Reference slots
     * that are unset read as {@code null} entries so the census can pin their
     * presence-or-absence exactly.
     */
    List<String> passThroughReferenceGuids(final Object source) {
        if (source == null) {
            return List.of();
        }
        if (handles.glueClass().isInstance(source)) {
            return glueTargetGuids(source);
        }
        final List<String> references = new ArrayList<>();
        if (handles.artPathClass().isInstance(source)) {
            references.add(readGuid(handles.artPathBrush().invoke(source)));
            references.addAll(clipGuidStrings(handles.drawableClipGuids().invoke(source)));
            return java.util.Collections.unmodifiableList(references);
        }
        if (!cubism52 && handles.aliasClass().isInstance(source)) {
            references.add(readGuid(handles.aliasReference().invoke(source)));
            references.addAll(clipGuidStrings(handles.aliasClipGuids().invoke(source)));
            return java.util.Collections.unmodifiableList(references);
        }
        if (!cubism52 && handles.partClass().isInstance(source)) {
            references.addAll(clipGuidStrings(handles.partClipGuids().invoke(source)));
            return java.util.Collections.unmodifiableList(references);
        }
        if (handles.drawableClass().isInstance(source)) {
            references.addAll(clipGuidStrings(handles.drawableClipGuids().invoke(source)));
        }
        return java.util.Collections.unmodifiableList(references);
    }

    /**
     * Ordered {@code key=value} flag tokens for the source's content flags. The
     * token order is fixed per family so census equality is deterministic.
     */
    List<String> passThroughFlagSignature(final Object source) {
        if (source == null) {
            return List.of();
        }
        final List<String> flags = new ArrayList<>();
        if (!cubism52 && handles.aliasClass().isInstance(source)) {
            flags.add("invertClipping=" + flagValue(handles.aliasInvertClip(), source));
            flags.add("useOffscreen=" + flagValue(handles.aliasUseOffscreen(), source));
            flags.add("colorComposition="
                    + enumName(handles.aliasColorComposition().invoke(source)));
            flags.add("alphaComposition="
                    + enumName(handles.aliasAlphaComposition().invoke(source)));
            flags.add("circulated=" + flagValue(handles.aliasCirculated(), source));
            return List.copyOf(flags);
        }
        if (!cubism52 && handles.partClass().isInstance(source)) {
            flags.add("useOffscreen=" + flagValue(handles.partUseOffscreen(), source));
            flags.add("invertClipping=" + flagValue(handles.partInvertClip(), source));
            flags.add("colorComposition="
                    + enumName(handles.partColorComposition().invoke(source)));
            flags.add("alphaComposition="
                    + enumName(handles.partAlphaComposition().invoke(source)));
            return List.copyOf(flags);
        }
        if (handles.drawableClass().isInstance(source)) {
            flags.add("invertClipping=" + flagValue(handles.drawableInvertClip(), source));
        }
        return List.copyOf(flags);
    }

    /** Float member of a parameter source, or {@code null} when unreadable. */
    private Float floatParameterMember(final VerifiedMethodCallSite callSite, final Object parameterSource) {
        if (!handles.parameterClass().isInstance(parameterSource)) {
            return null;
        }
        final Object value = callSite.invoke(parameterSource);
        return value instanceof Number number ? number.floatValue() : null;
    }

    /** The {@code getUuidString} of a GUID object, or {@code null} when unset. */
    String readGuid(final Object guid) {
        return guid == null ? null : (String) handles.guidUuid().invoke(guid);
    }

    /** UUID strings of a GUID list member ({@code CArrayList<CClipGuid>} etc.). */
    private List<String> clipGuidStrings(final Object guids) {
        if (!(guids instanceof List<?> list)) {
            return List.of();
        }
        final List<String> result = new ArrayList<>(list.size());
        for (Object guid : list) {
            result.add(readGuid(guid));
        }
        return java.util.Collections.unmodifiableList(result);
    }

    /** Boolean member rendered as a signature token value. */
    String flagValue(final VerifiedMethodCallSite callSite, final Object source) {
        return String.valueOf(callSite.invoke(source));
    }

    /** Enum member rendered by name; falls back to the value's string form. */
    static String enumName(final Object value) {
        return value instanceof Enum<?> enumeration ? enumeration.name() : String.valueOf(value);
    }

    // ------------------------------------------------------------------
    // Object identity
    // ------------------------------------------------------------------

    String objectGuid(final Object source) {
        final Object guid = source == null ? null : handles.sourceGuid().invoke(source);
        return guid == null ? null : (String) handles.guidUuid().invoke(guid);
    }

    String objectIdString(final Object source) {
        final Object id = source == null ? null : handles.sourceId().invoke(source);
        return id == null ? null : (String) handles.idString().invoke(id);
    }

    String objectLocalName(final Object source) {
        final Object name = source == null ? null : handles.sourceLocalName().invoke(source);
        return name instanceof String text ? text : null;
    }

    boolean isDeformerSource(final Object object) {
        return handles.deformerClass().isInstance(object);
    }

    boolean isWarpDeformer(final Object object) {
        return handles.warpClass().isInstance(object);
    }

    boolean isRotationDeformer(final Object object) {
        return handles.rotationClass().isInstance(object);
    }

    boolean isArtMeshSource(final Object object) {
        return handles.artMeshClass().isInstance(object);
    }

    String deformerGuid(final Object deformerSource) {
        final Object guid =
                deformerSource == null ? null : handles.deformerGuid().invoke(deformerSource);
        return guid == null ? null : (String) handles.guidUuid().invoke(guid);
    }

    String deformerTargetGuid(final Object deformerSource) {
        final Object guid =
                deformerSource == null ? null : handles.deformerTarget().invoke(deformerSource);
        return guid == null ? null : (String) handles.guidUuid().invoke(guid);
    }

    // ------------------------------------------------------------------
    // Extended-interpolation eligibility gate
    // ------------------------------------------------------------------

    boolean usesExtendedInterpolation(final Object modelSource) {
        // Both grid accessors can return the same instance; dedupe by identity so a
        // binding is only judged once. A binding with a non-LINEAR extended type or
        // the illegal flag counts as extended-interpolation usage.
        final java.util.Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Object object : allObjects(modelSource)) {
            if (usesExtendedInterpolationForSource(object, seen)) {
                return true;
            }
        }
        return false;
    }

    boolean usesExtendedInterpolationForSource(final Object controllableSource) {
        if (controllableSource == null) {
            return false;
        }
        final java.util.Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        return usesExtendedInterpolationForSource(controllableSource, seen);
    }

    private boolean usesExtendedInterpolationForSource(final Object object, final java.util.Set<Object> seen) {
        if (object == null) {
            return false;
        }
        for (VerifiedMethodCallSite gridSite :
                new VerifiedMethodCallSite[] {handles.sourceGrid(), handles.sourceExtGrid()}) {
            final Object grid = gridSite.invoke(object);
            if (grid == null || !seen.add(grid) || !handles.gridClass().isInstance(grid)) {
                continue;
            }
            for (Object binding : listOf(handles.gridBindings().invoke(grid))) {
                if (binding == null || !handles.bindingClass().isInstance(binding)) {
                    continue;
                }
                if (Boolean.TRUE.equals(handles.bindingIllegal().invoke(binding))) {
                    return true;
                }
                final Object type = handles.bindingExtType().invoke(binding);
                if (type instanceof Enum<?> extended && !"LINEAR".equals(extended.name())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The admitted model source's own {@code contain*} gates — the host's semantic answer
     * to feature content the object census cannot see. Each predicate maps to a stable
     * family token; detected families are pass-through content pinned by the census,
     * never a rejection reason. The gate roster is the exact one the admitted record
     * verified: on 5.2.03 the three 5.3-only predicates are absent because the gated
     * features cannot exist in a 5.2 document.
     */
    List<String> modelFeatureFlags(final Object modelSource) {
        if (modelSource == null) {
            return List.of();
        }
        final List<String> detected = new ArrayList<>();
        for (Map.Entry<String, String> gate : admittedFeatureGates.entrySet()) {
            if (Boolean.TRUE.equals(featureGateCallSite(gate.getKey()).invoke(modelSource))) {
                detected.add(gate.getValue());
            }
        }
        return List.copyOf(detected);
    }

    private VerifiedMethodCallSite featureGateCallSite(final String alias) {
        return switch (alias) {
            case MS_CONTAIN_MULTIPLY -> handles.msContainMultiply();
            case MS_CONTAIN_SCREEN -> handles.msContainScreen();
            case MS_CONTAIN_MORPH -> handles.msContainMorph();
            case MS_CONTAIN_MORPH_ENH -> handles.msContainMorphEnh();
            case MS_CONTAIN_ADVANCED_BLEND -> handles.msContainAdvancedBlend();
            case MS_CONTAIN_ART_PATH -> handles.msContainArtPath();
            case MS_CONTAIN_ALIAS -> handles.msContainAlias();
            case MS_CONTAIN_INVERT_CLIP -> handles.msContainInvertClip();
            case MS_CONTAIN_QUAD -> handles.msContainQuad();
            case MS_CONTAIN_OFFSCREEN -> handles.msContainOffscreen();
            case MS_CONTAIN_MOTION_SYNC -> handles.msContainMotionSync();
            case MS_CONTAIN_MOTION_SYNC_FIX -> handles.msContainMotionSyncFix();
            default -> throw new IllegalArgumentException("Unknown protected-export feature gate alias: " + alias);
        };
    }

    // ------------------------------------------------------------------
    // Embedded content families
    // ------------------------------------------------------------------

    /**
     * Extension classes that the editor installs on ordinary sources for every
     * model: texture inputs carry the atlas mapping, editable-mesh /
     * mesh-generator / warp-bezier / original-shape extensions carry standard
     * edit-time data. They are not feature carriers, so their presence alone
     * does not mark the source. Any other extension class (glue deform-path
     * skinning, art path, auto-yure, controller, rotate-3d, subdivision,
     * topology observer, extended interpolation, or an unknown future type)
     * is recorded as pass-through content the census pins.
     */
    private static final Set<String> STANDARD_EXTENSION_CLASSES = CubismExportHostProfile.STANDARD_EXTENSION_CLASSES;

    /**
     * Structures embedded inside a controllable source that never appear in the
     * object census: a keyform morph-target set with actual targets, an
     * extended morph-target set, or a non-standard extension object attached to
     * the source. Extension classes are named in the token so a census drift is
     * diagnosable; the tokens pin the content rather than reject it.
     */
    List<String> embeddedContentFamilies(final Object controllableSource) {
        if (controllableSource == null) {
            return List.of();
        }
        final List<String> detected = new ArrayList<>();
        final Object morphSet = handles.sourceMorphSet().invoke(controllableSource);
        if (morphSet != null
                && handles.morphSetClass().isInstance(morphSet)
                && !listOf(handles.morphSetTargets().invoke(morphSet)).isEmpty()) {
            detected.add("keyform-morph-target-set");
        }
        if (handles.sourceExtMorphSet().invoke(controllableSource) != null) {
            detected.add("extended-morph-target-set");
        }
        for (Object extension : listOf(handles.sourceExtensions().invoke(controllableSource))) {
            if (extension != null
                    && !STANDARD_EXTENSION_CLASSES.contains(extension.getClass().getName())) {
                detected.add("extension:" + extension.getClass().getName());
            }
        }
        return List.copyOf(detected);
    }

    /**
     * Family tokens for census objects, keyed by the reviewed model package
     * layout of the admitted builds. Deform-path skinning classes live under
     * the glue package, so the more specific prefix must be tested first.
     * Classes absent from an admitted build (aliases do not exist on 5.2.03)
     * simply never match there.
     */
    private static final List<Map.Entry<String, String>> FAMILY_PREFIXES = CubismExportHostProfile.FAMILY_PREFIXES;

    /**
     * Classifies a census object by its class-hierarchy package — a pure
     * {@code getClass()} read that never resolves host members. Unknown
     * families degrade to a bounded simple-name clue, never a stack of
     * internal detail.
     */
    String censusFamily(final Object object) {
        if (object == null) {
            return "unknown";
        }
        for (Class<?> type = object.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            final String name = type.getName();
            for (Map.Entry<String, String> family : FAMILY_PREFIXES) {
                if (name.startsWith(family.getKey())) {
                    return family.getValue();
                }
            }
        }
        final String clue = object.getClass().getSimpleName().replaceAll("[^A-Za-z0-9_$]", "-");
        return "unknown:" + (clue.isBlank() ? "object" : clue.substring(0, Math.min(clue.length(), 48)));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    static List<?> listOf(final Object value) {
        return value instanceof List<?> list ? List.copyOf(list) : List.of();
    }
}

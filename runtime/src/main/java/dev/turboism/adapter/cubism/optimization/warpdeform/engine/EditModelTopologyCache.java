package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyBaselines.SelectedDeformerBaseline;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyBaselines.SelectedMeshBaseline;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.TopologyAndElisionSupport;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * Per-model cached DAG topology, parameter/form snapshots, and deformer overlay epochs.
 *
 * <p>Rebuilt whenever model membership, parent linkage, visible ArtMesh set, or glue wiring
 * changes, so steady edit drag frames detect dirty roots without reconstructing maps. All host
 * model, document, context, and node references are held weakly so cached values never pin their
 * {@link WeakIdentityMap} key {@code CModel}.</p>
 */
public final class EditModelTopologyCache {

    /** Creates an empty topology cache. */
    public EditModelTopologyCache() {}

    private static final int INITIAL_LIST_CAPACITY = 4;
    private static final int ROTATION_SCALAR_STRIDE = 4;
    private static final int HASH_PRIME = 31;
    private static final WeakReference<Object>[] EMPTY_WEAK_ARRAY = newWeakArray(0);

    /** Field {@code modelRef}. */
    public WeakReference<Object> modelRef;
    /** Field {@code modelSourceRef}. */
    public WeakReference<Object> modelSourceRef;
    /** Field {@code documentRef}. */
    public WeakReference<Object> documentRef;
    /** Field {@code viewContextRef}. */
    public WeakReference<Object> viewContextRef;
    /** Field {@code renderContextRef}. */
    public WeakReference<Object> renderContextRef;

    boolean lastEditing;

    int lastParamUpdateVersion;
    float[] lastParamValues;

    int lastModelOpacityBits;
    long lastBaseColorHash;
    /** Field {@code lastRenderTypeRef}. */
    public WeakReference<Object> lastRenderTypeRef;

    int lastZOffsetBits;
    boolean lastSubDivision;
    boolean lastSyncPartVis;
    boolean lastOptimizeArtMesh;
    boolean lastUpdCtxSubDiv;
    boolean lastUpdCtxA;
    boolean lastUpdCtxF;
    int lastUpdCtxGlueIntensityBits;
    boolean lastHighLightDeformerChild;
    boolean lastHideSelectedState;
    boolean lastMaskWarning;
    boolean lastBlendModeWarning;
    int lastAppearanceOpacityBits;
    /** Field {@code lastUpdCtxSelection}. */
    public WeakReference<Object>[] lastUpdCtxSelection = EMPTY_WEAK_ARRAY;

    int lastPartsCount;
    int[] lastPartSignatures = new int[0];
    /** Field {@code parts}. */
    public WeakReference<Object>[] parts = EMPTY_WEAK_ARRAY;
    /** Field {@code partSources}. */
    public WeakReference<Object>[] partSources = EMPTY_WEAK_ARRAY;

    boolean[] partVisHierarchy = new boolean[0];
    long lastDeformerKeyformEpoch;
    long lastMeshKeyformEpoch;
    /** Field {@code lastGridMutationEpoch}. */
    public long lastGridMutationEpoch;
    /** Field {@code lastLocalMeshEpoch}. */
    public long lastLocalMeshEpoch;

    long lastDirectLocalMeshEpoch;
    /** Field {@code lastTopologyMutationEpoch}. */
    public long lastTopologyMutationEpoch;
    /** Field {@code lastLocalDeformerEpoch}. */
    public long lastLocalDeformerEpoch;
    /** Field {@code lastGlueMutationEpoch}. */
    public long lastGlueMutationEpoch;

    long lastExternalMutationVersion;
    int emptyOrNullGMeshCount;
    /** Field {@code unsupportedDeformerCount}. */
    public int unsupportedDeformerCount;
    /** Field {@code missingChildDeformedFormCount}. */
    public int missingChildDeformedFormCount;
    /** Field {@code animatedDeformerCount}. */
    public int animatedDeformerCount;

    int lastAliasesCount;
    boolean hasAnyConflictPolygon;

    // Deformer DAG topology partitioned strictly by tree depth.
    /** Field {@code deformers}. */
    public WeakReference<Object>[] deformers;
    /** Field {@code isWarp}. */
    public boolean[] isWarp;
    /** Field {@code isRotation}. */
    public boolean[] isRotation;
    /** Field {@code deformerParentIdx}. */
    public int[] deformerParentIdx;
    /** Field {@code deformerChildren}. */
    public int[][] deformerChildren;

    int[][] levelDeformers;
    int maxDepth;

    // Exact visible ArtMesh snapshot and parent/glue wiring.
    /** Field {@code allArtMeshes}. */
    public WeakReference<Object>[] allArtMeshes;
    /** Field {@code visibleMeshes}. */
    public WeakReference<Object>[] visibleMeshes;
    /** Field {@code visibleMeshSources}. */
    public WeakReference<Object>[] visibleMeshSources;
    /** Field {@code visibleMeshIndexByRef}. */
    public final WeakIdentityMap<Object, Integer> visibleMeshIndexByRef = new WeakIdentityMap<>();
    /** Field {@code visibleMeshIndicesBySource}. */
    public final WeakIdentityMap<Object, int[]> visibleMeshIndicesBySource = new WeakIdentityMap<>();

    int[] meshParentDeformerIdx;
    int[][] deformerChildMeshes;
    boolean hasArtPaths;
    int[] artPathDeformerIdx;

    /** Field {@code affecters}. */
    public WeakReference<Object>[] affecters;

    boolean allAffectersGlue;
    /** Field {@code glueMeshAVisibleIdx}. */
    public int[] glueMeshAVisibleIdx;
    /** Field {@code glueMeshBVisibleIdx}. */
    public int[] glueMeshBVisibleIdx;
    /** Field {@code meshGlueAdjacency}. */
    public int[][] meshGlueAdjacency;
    /** Field {@code glueIndicesBySource}. */
    public final WeakIdentityMap<Object, int[]> glueIndicesBySource = new WeakIdentityMap<>();

    // O(1) per-deformer baseline fingerprints (version stamps and weak form references only).
    /** Field {@code deformerSources}. */
    public WeakReference<Object>[] deformerSources;
    /** Field {@code lastDefSourceUpdateVer}. */
    public int[] lastDefSourceUpdateVer;

    int[] lastDefCopiedUpdateVer;
    /** Field {@code lastDefKeyformVersionStamp}. */
    public int[] lastDefKeyformVersionStamp;
    /** Field {@code lastDefInterpForm}. */
    public WeakReference<Object>[] lastDefInterpForm;
    /** Field {@code lastDefInterpEditVer}. */
    public int[] lastDefInterpEditVer;
    /** Field {@code lastDefMissingChildDeformedForm}. */
    public boolean[] lastDefMissingChildDeformedForm;
    /** Field {@code lastDefAnimated}. */
    public boolean[] lastDefAnimated;

    // O(1) per-visible-ArtMesh baseline fingerprints (version stamps and weak references only).
    int[] lastMeshVer;
    int[] lastMeshCopiedVer;
    int[] lastMeshKeyformVersionStamp;
    /** Field {@code lastMeshInterpForm}. */
    public WeakReference<Object>[] lastMeshInterpForm;

    int[] lastMeshInterpEditVer;
    int[] lastMeshDrawOrder;
    boolean[] lastMeshVisible;
    boolean[] lastMeshVisHierarchy;
    int[] meshParentPartIdx;
    /** Field {@code lastMeshParentGuid}. */
    public WeakReference<Object>[] lastMeshParentGuid;

    int[] lastMeshKeyformCount;
    float[][] lastMeshGMeshPosRefs;

    // Deep float[]/color baselines tracked strictly for currently selected or hovered objects.
    /** Field {@code selectedDeformerBaselines}. */
    public final WeakIdentityMap<Object, SelectedDeformerBaseline> selectedDeformerBaselines = new WeakIdentityMap<>();
    /** Field {@code selectedMeshBaselines}. */
    public final WeakIdentityMap<Object, SelectedMeshBaseline> selectedMeshBaselines = new WeakIdentityMap<>();

    // Per-glue baseline fingerprints.
    /** Field {@code lastGlueCachedVer}. */
    public int[] lastGlueCachedVer;
    /** Field {@code lastGlueSourceVer}. */
    public int[] lastGlueSourceVer;
    /** Field {@code lastGlueIntensityBits}. */
    public int[] lastGlueIntensityBits;
    /** Field {@code lastGlueWeights}. */
    public float[][] lastGlueWeights;
    /** Field {@code lastGlueBindUids}. */
    public long[][] lastGlueBindUids;
    /** Field {@code lastGlueKeyformIntensityBits}. */
    public int[][] lastGlueKeyformIntensityBits;

    // Per-deformer geometry epochs shared with overlay elision (weakly identity-indexed).
    /** Field {@code deformerEpochs}. */
    public final WeakIdentityMap<Object, Long> deformerEpochs = new WeakIdentityMap<>();
    /** Field {@code deformerIndexByRef}. */
    public final WeakIdentityMap<Object, Integer> deformerIndexByRef = new WeakIdentityMap<>();
    /** Field {@code deformerIndicesBySource}. */
    public final WeakIdentityMap<Object, int[]> deformerIndicesBySource = new WeakIdentityMap<>();

    long nextEpoch = 1L;
    /** Field {@code validBaseline}. */
    public boolean validBaseline;

    // One-frame appearance-skip state armed by coreUpdate and drained by artMeshAppearance.
    Thread skipThread;
    int remainingAppearanceChecks;
    boolean[] activeDirtyMeshes;
    /** Field {@code activeDirtyMeshStampArray}. */
    public int[] activeDirtyMeshStampArray;

    int activeDirtyMeshStamp;

    /**
     * Executes {@code matchesModel}.
     * @param candidate candidate
     * @return result
     */
    public boolean matchesModel(final Object candidate) {
        return candidate != null && matchesWeakRef(modelRef, candidate);
    }

    Object viewContext() {
        return deref(viewContextRef);
    }

    static <T> T deref(final WeakReference<T> ref) {
        return TopologyAndElisionSupport.deref(ref);
    }

    /**
     * Executes {@code toWeakRef}.
     * @param <T> referent type
     * @param target target
     * @return result
     */
    public static <T> WeakReference<T> toWeakRef(final T target) {
        return TopologyAndElisionSupport.toWeakRef(target);
    }

    /**
     * Executes {@code updateWeakRef}.
     * @param <T> referent type
     * @param existing existing
     * @param target target
     * @return result
     */
    public static <T> WeakReference<T> updateWeakRef(final WeakReference<T> existing, final T target) {
        return TopologyAndElisionSupport.updateWeakRef(existing, target);
    }

    /**
     * Executes {@code matchesWeakRef}.
     * @param ref ref
     * @param current current
     * @return result
     */
    public static boolean matchesWeakRef(final WeakReference<?> ref, final Object current) {
        return TopologyAndElisionSupport.matchesWeakRef(ref, current);
    }

    /**
     * Executes {@code newWeakArray}.
     * @param length length
     * @return result
     */
    public static WeakReference<Object>[] newWeakArray(final int length) {
        return TopologyAndElisionSupport.newWeakArray(length);
    }

    /**
     * Executes {@code armAppearanceSkip}.
     * @param thread thread
     * @param dirtyMeshes dirtyMeshes
     */
    public void armAppearanceSkip(final Thread thread, final boolean[] dirtyMeshes) {
        this.skipThread = thread;
        this.remainingAppearanceChecks = dirtyMeshes == null ? 0 : dirtyMeshes.length;
        this.activeDirtyMeshes = dirtyMeshes;
        this.activeDirtyMeshStampArray = null;
        this.activeDirtyMeshStamp = 0;
    }

    /**
     * Executes {@code armAppearanceSkip}.
     * @param thread thread
     * @param dirtyMeshStamp dirtyMeshStamp
     * @param activeDirtyMeshStamp activeDirtyMeshStamp
     * @param visibleMeshCount visibleMeshCount
     */
    public void armAppearanceSkip(
            final Thread thread,
            final int[] dirtyMeshStamp,
            final int activeDirtyMeshStamp,
            final int visibleMeshCount) {
        this.skipThread = thread;
        this.remainingAppearanceChecks = dirtyMeshStamp == null ? 0 : Math.max(0, visibleMeshCount);
        this.activeDirtyMeshes = null;
        this.activeDirtyMeshStampArray = dirtyMeshStamp;
        this.activeDirtyMeshStamp = activeDirtyMeshStamp;
    }

    void disarmAppearanceSkip() {
        this.skipThread = null;
        this.remainingAppearanceChecks = 0;
        this.activeDirtyMeshes = null;
        this.activeDirtyMeshStampArray = null;
        this.activeDirtyMeshStamp = 0;
    }

    /**
     * Returns true when structural model lists, DAG parent edges, visible meshes, and glues match.
     * @param model model
     * @param modelSource modelSource
     * @param doc doc
     * @param viewCtx viewCtx
     * @param updCtx updCtx
     * @param renderCtx renderCtx
     * @param visibleMeshesArg visibleMeshesArg
     * @param h h
     * @return result
     * @throws Throwable on host invocation error
     */
    public boolean matchesTopologyAndGlobals(
            final Object model,
            final Object modelSource,
            final Object doc,
            final Object viewCtx,
            final Object updCtx,
            final Object renderCtx,
            final List<?> visibleMeshesArg,
            final EditSubtreeHandles h)
            throws Throwable {
        return matchesVisibleMeshes(visibleMeshesArg)
                && matchesGlobalsAndBoundary(model, modelSource, doc, viewCtx, updCtx, renderCtx, visibleMeshesArg, h)
                && matchesFullTopologyBody(model, h);
    }

    private boolean matchesVisibleMeshes(final List<?> visibleMeshesArg) {
        if (visibleMeshes == null || visibleMeshesArg == null || visibleMeshesArg.size() != visibleMeshes.length) {
            return false;
        }
        for (int i = 0; i < visibleMeshes.length; i++) {
            if (!matchesWeakRef(visibleMeshes[i], visibleMeshesArg.get(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tier-1 O(1) validation executed every frame: weak-reference identities, visible-mesh count,
     * global render/appearance scalars, subdivision guard, and alias count.
     */
    boolean matchesGlobalsAndBoundary(
            final Object model,
            final Object modelSource,
            final Object doc,
            final Object viewCtx,
            final Object updCtx,
            final Object renderCtx,
            final List<?> visibleMeshesArg,
            final EditSubtreeHandles h)
            throws Throwable {
        if (!validBaseline
                || h == null
                || !matchesWeakRef(modelRef, model)
                || !matchesWeakRef(modelSourceRef, modelSource)
                || !matchesWeakRef(documentRef, doc)
                || !matchesWeakRef(viewContextRef, viewCtx)
                || !matchesWeakRef(renderContextRef, renderCtx)) {
            return false;
        }
        if (visibleMeshes == null || visibleMeshesArg == null || visibleMeshesArg.size() != visibleMeshes.length) {
            return false;
        }
        final Object baseColor = (Object) h.modelGetBaseColor.invokeExact(model);
        final long baseHash = EditSubtreeHandles.packCColorRgba(h, baseColor);
        final int opacityBits = Float.floatToRawIntBits((float) h.modelGetOpacity.invokeExact(model));
        final Object renderType = (Object) h.modelGetRenderType.invokeExact(model);
        final int zBits = Float.floatToRawIntBits((float) h.modelGetZOffset.invokeExact(model));
        final boolean subDiv = (boolean) h.modelGetSubDivisionEnabled.invokeExact(model);
        final boolean syncPartVis = (boolean) h.modelGetSyncPartVis.invokeExact(model);
        final Object drawSetting = (Object) h.appSettingGetDraw.invokeExact(h.appSettingInstance());
        final boolean optimizeMesh = (boolean) h.drawSettingGetOptimizeArtMesh.invokeExact(drawSetting);
        final boolean ctxSubDiv = (boolean) h.updCtxGetSubDivision.invokeExact(updCtx);
        final boolean ctxA = (boolean) h.updCtxGetBoolA.invokeExact(updCtx);
        final boolean ctxF = (boolean) h.updCtxGetBoolF.invokeExact(updCtx);
        final int ctxGlueIntensityBits = Float.floatToRawIntBits((float) h.updCtxGetGlueIntensity.invokeExact(updCtx));
        if (opacityBits != lastModelOpacityBits
                || baseHash != lastBaseColorHash
                || !matchesWeakRef(lastRenderTypeRef, renderType)
                || zBits != lastZOffsetBits
                || subDiv != lastSubDivision
                || syncPartVis != lastSyncPartVis
                || optimizeMesh != lastOptimizeArtMesh
                || ctxSubDiv != lastUpdCtxSubDiv
                || ctxA != lastUpdCtxA
                || ctxF != lastUpdCtxF
                || ctxGlueIntensityBits != lastUpdCtxGlueIntensityBits
                || !matchesAppearanceGlobals(viewCtx, updCtx, h)) {
            return false;
        }
        if ((ctxSubDiv && subDiv)) {
            // Subdivision dynamically regenerates geometry; keep stock path when enabled.
            return false;
        }

        final Object aliasesObj =
                h.modelGetAllAliases == null ? null : (Object) h.modelGetAllAliases.invokeExact(model);
        final int aliasSize = aliasesObj instanceof List<?> list ? list.size() : 0;
        return aliasSize == lastAliasesCount && aliasSize <= 0;
    }

    /**
     * Tier-2 full-model structural and visibility validation, run only when topology epoch gating
     * is unavailable or a mutation epoch changed.
     */
    boolean matchesFullTopology(final Object model, final List<?> visibleMeshesArg, final EditSubtreeHandles h)
            throws Throwable {
        return matchesVisibleMeshes(visibleMeshesArg) && matchesFullTopologyBody(model, h);
    }

    private boolean matchesFullTopologyBody(final Object model, final EditSubtreeHandles h) throws Throwable {
        final HostOps acc = h.acc;
        final boolean optimizeMesh = lastOptimizeArtMesh;

        final List<?> parts = acc.modelGetAllParts(model);
        if (parts == null || parts.size() != lastPartsCount) {
            return false;
        }
        for (int i = 0; i < parts.size(); i++) {
            final Object part = parts.get(i);
            if (!matchesWeakRef(this.parts[i], part)
                    || !matchesWeakRef(this.partSources[i], acc.partGetSource(part))
                    || EditModelTopologyBaselines.partSignature(part, acc) != lastPartSignatures[i]) {
                return false;
            }
        }

        final List<?> defList = acc.modelGetAllDeformers(model);
        if (defList == null || deformers == null || defList.size() != deformers.length) {
            return false;
        }
        for (int i = 0; i < deformers.length; i++) {
            final Object d = defList.get(i);
            if (!matchesWeakRef(deformers[i], d) || !matchesWeakRef(deformerSources[i], acc.deformerGetSource(d))) {
                return false;
            }
            final Object pGuid = acc.deformerGetTargetGuid(d);
            final Object resolvedParent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : acc.modelGetDeformer(model, pGuid);
            final int expectedParent = deformerParentIdx[i];
            if (expectedParent < 0) {
                if (resolvedParent != null) {
                    return false;
                }
            } else if (!matchesWeakRef(deformers[expectedParent], resolvedParent)) {
                return false;
            }
        }

        final List<?> meshList = acc.modelGetAllArtMeshes(model);
        if (meshList == null || allArtMeshes == null || meshList.size() != allArtMeshes.length) {
            return false;
        }
        int visCursor = 0;
        for (int i = 0; i < meshList.size(); i++) {
            final Object m = meshList.get(i);
            if (!matchesWeakRef(allArtMeshes[i], m)) {
                return false;
            }
            final Object src = acc.meshGetSource(m);
            final boolean vis = !optimizeMesh || acc.controllableSourceIsVisibleHierarchy(src);
            if (vis) {
                if (visCursor >= visibleMeshes.length
                        || !matchesWeakRef(visibleMeshes[visCursor], m)
                        || !matchesWeakRef(visibleMeshSources[visCursor], src)) {
                    return false;
                }
                final Object pGuid = acc.meshGetTargetGuid(m);
                final Object resolvedParent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                        ? null
                        : acc.modelGetDeformer(model, pGuid);
                final int expectedParent = meshParentDeformerIdx[visCursor];
                if (expectedParent < 0) {
                    if (resolvedParent != null) {
                        return false;
                    }
                } else if (!matchesWeakRef(deformers[expectedParent], resolvedParent)) {
                    return false;
                }
                visCursor++;
            }
        }
        if (visCursor != visibleMeshes.length) {
            return false;
        }

        final List<?> affList = acc.modelGetAllAffecters(model);
        if (affList == null || affecters == null || affList.size() != affecters.length) {
            return false;
        }
        for (int i = 0; i < affecters.length; i++) {
            if (!matchesWeakRef(affecters[i], affList.get(i))) {
                return false;
            }
        }
        final List<?> pathList = acc.modelGetAllArtPaths(model);
        if (pathList == null) {
            return false;
        }
        if (hasArtPaths != !pathList.isEmpty() || pathList.size() != artPathDeformerIdx.length) {
            return false;
        }
        for (int i = 0; i < pathList.size(); i++) {
            final Object pGuid = (Object) h.artPathGetTargetGuid.invokeExact(pathList.get(i));
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : acc.modelGetDeformer(model, pGuid);
            final Integer found = parent == null ? null : deformerIndexByRef.get(parent);
            final int idx = parent == null ? -1 : (found == null ? -2 : found);
            if (idx != artPathDeformerIdx[i]) {
                return false;
            }
        }
        return true;
    }

    private void captureAppearanceGlobals(final Object viewCtx, final Object updCtx, final EditSubtreeHandles h)
            throws Throwable {
        lastHighLightDeformerChild = EditModelTopologyAppearanceSupport.readHighLightDeformerChild(h);
        lastHideSelectedState = EditModelTopologyAppearanceSupport.readHideSelectedState(h);
        lastMaskWarning = EditModelTopologyAppearanceSupport.readMaskWarning(h);
        lastBlendModeWarning = EditModelTopologyAppearanceSupport.readBlendModeWarning(h);
        lastAppearanceOpacityBits = EditModelTopologyAppearanceSupport.readAppearanceOpacityBits(viewCtx, h);
        lastUpdCtxSelection = lastHighLightDeformerChild
                ? EditModelTopologyAppearanceSupport.snapshotSelection(updCtx, h)
                : EMPTY_WEAK_ARRAY;
    }

    private boolean matchesAppearanceGlobals(final Object viewCtx, final Object updCtx, final EditSubtreeHandles h)
            throws Throwable {
        final boolean highLight = EditModelTopologyAppearanceSupport.readHighLightDeformerChild(h);
        if (highLight != lastHighLightDeformerChild
                || EditModelTopologyAppearanceSupport.readHideSelectedState(h) != lastHideSelectedState
                || EditModelTopologyAppearanceSupport.readMaskWarning(h) != lastMaskWarning
                || EditModelTopologyAppearanceSupport.readBlendModeWarning(h) != lastBlendModeWarning
                || EditModelTopologyAppearanceSupport.readAppearanceOpacityBits(viewCtx, h)
                        != lastAppearanceOpacityBits) {
            return false;
        }
        return !highLight || EditModelTopologyAppearanceSupport.selectionMatches(updCtx, h, lastUpdCtxSelection);
    }

    void captureFullBaseline(
            final Object model,
            final Object modelSource,
            final Object doc,
            final Object viewCtx,
            final Object updCtx,
            final Object renderCtx,
            final Object paramSet,
            final boolean editing,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        validBaseline = false;
        this.modelRef = updateWeakRef(this.modelRef, model);
        this.modelSourceRef = updateWeakRef(this.modelSourceRef, modelSource);
        this.documentRef = updateWeakRef(this.documentRef, doc);
        this.viewContextRef = updateWeakRef(this.viewContextRef, viewCtx);
        this.renderContextRef = updateWeakRef(this.renderContextRef, renderCtx);
        this.lastEditing = editing;

        captureParameters(paramSet, h);

        final Object baseColor = (Object) h.modelGetBaseColor.invokeExact(model);
        lastBaseColorHash = EditSubtreeHandles.packCColorRgba(h, baseColor);
        lastModelOpacityBits = Float.floatToRawIntBits((float) h.modelGetOpacity.invokeExact(model));
        lastRenderTypeRef = updateWeakRef(lastRenderTypeRef, (Object) h.modelGetRenderType.invokeExact(model));
        lastZOffsetBits = Float.floatToRawIntBits((float) h.modelGetZOffset.invokeExact(model));
        lastSubDivision = (boolean) h.modelGetSubDivisionEnabled.invokeExact(model);
        lastSyncPartVis = (boolean) h.modelGetSyncPartVis.invokeExact(model);
        final Object drawSetting = (Object) h.appSettingGetDraw.invokeExact(h.appSettingInstance());
        lastOptimizeArtMesh = (boolean) h.drawSettingGetOptimizeArtMesh.invokeExact(drawSetting);
        lastUpdCtxSubDiv = (boolean) h.updCtxGetSubDivision.invokeExact(updCtx);
        lastUpdCtxA = (boolean) h.updCtxGetBoolA.invokeExact(updCtx);
        lastUpdCtxF = (boolean) h.updCtxGetBoolF.invokeExact(updCtx);
        lastUpdCtxGlueIntensityBits = Float.floatToRawIntBits((float) h.updCtxGetGlueIntensity.invokeExact(updCtx));
        captureAppearanceGlobals(viewCtx, updCtx, h);

        final Object aliasesObj =
                h.modelGetAllAliases == null ? null : (Object) h.modelGetAllAliases.invokeExact(model);
        lastAliasesCount = aliasesObj instanceof List<?> list ? list.size() : 0;

        final Object partsObj = (Object) h.modelGetAllParts.invokeExact(model);
        if (!(partsObj instanceof List<?> parts)) {
            return;
        }
        lastPartsCount = parts.size();
        lastPartSignatures = new int[parts.size()];
        this.parts = newWeakArray(lastPartsCount);
        partSources = newWeakArray(lastPartsCount);
        partVisHierarchy = new boolean[lastPartsCount];
        final IdentityHashMap<Object, Integer> partSourceIndexByRef = new IdentityHashMap<>(lastPartsCount);
        for (int i = 0; i < parts.size(); i++) {
            final Object part = parts.get(i);
            final Object pSrc = h.acc.partGetSource(part);
            this.parts[i] = toWeakRef(part);
            partSources[i] = toWeakRef(pSrc);
            if (pSrc != null) {
                partSourceIndexByRef.put(pSrc, i);
                partVisHierarchy[i] = h.acc.controllableSourceIsVisibleHierarchy(pSrc);
            }
            lastPartSignatures[i] = EditModelTopologyBaselines.partSignature(part, h.acc);
        }

        hasAnyConflictPolygon = false;
        if (h.conflictPolygonFlag && h.conflictPolyInterface != null) {
            final Object drawablesObj = (Object) h.modelGetAllDrawables.invokeExact(model);
            if (drawablesObj instanceof List<?> drawables) {
                for (final Object dr : drawables) {
                    if (h.conflictPolyInterface.isInstance(dr) && (int) h.conflictGetCount.invokeExact(dr) != 0) {
                        hasAnyConflictPolygon = true;
                        break;
                    }
                }
            }
        }

        buildDeformerDag(model, h);
        buildMeshAndGlueTopology(model, h);
        buildArtPathMapping(model, h);

        selectedDeformerBaselines.clear();
        selectedMeshBaselines.clear();
        snapshotAllDeformerStates(activeEditSources, h, fullArrayHashes);
        snapshotAllMeshStates(partSourceIndexByRef, activeEditSources, h, fullArrayHashes);
        snapshotAllGlueStates(h);

        // Advance deformer epochs so overlay elision detects refreshed post-native forms.
        nextEpoch++;
        deformerEpochs.clear();
        for (final WeakReference<Object> dRef : deformers) {
            final Object d = deref(dRef);
            if (d != null) {
                deformerEpochs.put(d, nextEpoch);
            }
        }
        validBaseline = true;
    }

    private void buildDeformerDag(final Object model, final EditSubtreeHandles h) throws Throwable {
        final EditModelTopologyDagBuilder.BuiltDeformerDag dag =
                EditModelTopologyDagBuilder.buildDeformerDag(model, h, deformerIndexByRef, deformerIndicesBySource);
        deformers = dag.deformers();
        deformerSources = dag.deformerSources();
        isWarp = dag.isWarp();
        isRotation = dag.isRotation();
        deformerParentIdx = dag.deformerParentIdx();
        deformerChildren = dag.deformerChildren();
        levelDeformers = dag.levelDeformers();
        maxDepth = dag.maxDepth();
        unsupportedDeformerCount = dag.unsupportedDeformerCount();
    }

    private void buildMeshAndGlueTopology(final Object model, final EditSubtreeHandles h) throws Throwable {
        final EditModelTopologyDagBuilder.BuiltMeshAndGlueTopology built =
                EditModelTopologyDagBuilder.buildMeshAndGlueTopology(
                        model,
                        h,
                        lastOptimizeArtMesh,
                        deformers == null ? 0 : deformers.length,
                        deformerIndexByRef,
                        visibleMeshIndexByRef,
                        visibleMeshIndicesBySource,
                        glueIndicesBySource);
        allArtMeshes = built.allArtMeshes();
        visibleMeshes = built.visibleMeshes();
        visibleMeshSources = built.visibleMeshSources();
        meshParentDeformerIdx = built.meshParentDeformerIdx();
        deformerChildMeshes = built.deformerChildMeshes();
        affecters = built.affecters();
        allAffectersGlue = built.allAffectersGlue();
        glueMeshAVisibleIdx = built.glueMeshAVisibleIdx();
        glueMeshBVisibleIdx = built.glueMeshBVisibleIdx();
        meshGlueAdjacency = built.meshGlueAdjacency();
    }

    private void buildArtPathMapping(final Object model, final EditSubtreeHandles h) throws Throwable {
        artPathDeformerIdx = EditModelTopologyDagBuilder.buildArtPathDeformerMapping(model, h, deformerIndexByRef);
        hasArtPaths = artPathDeformerIdx.length > 0;
    }

    private void snapshotAllDeformerStates(
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        final int n = deformers.length;
        lastDefSourceUpdateVer = new int[n];
        lastDefCopiedUpdateVer = new int[n];
        lastDefKeyformVersionStamp = new int[n];
        lastDefInterpForm = newWeakArray(n);
        lastDefInterpEditVer = new int[n];
        lastDefMissingChildDeformedForm = new boolean[n];
        lastDefAnimated = new boolean[n];
        missingChildDeformedFormCount = 0;
        animatedDeformerCount = 0;
        for (int i = 0; i < n; i++) {
            final Object src = deref(deformerSources[i]);
            final boolean captureSelected =
                    activeEditSources != null && src != null && activeEditSources.containsKey(src);
            recordDeformerSnapshot(i, captureSelected, true, h, fullArrayHashes);
        }
    }

    void recordDeformerSnapshot(
            final int i, final boolean captureSelectedDeep, final EditSubtreeHandles h, final LongAdder fullArrayHashes)
            throws Throwable {
        recordDeformerSnapshot(i, captureSelectedDeep, true, h, fullArrayHashes);
    }

    boolean recordDeformerSnapshot(
            final int i,
            final boolean captureSelectedDeep,
            final boolean recomputeKeyformStamp,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        final HostOps acc = h.acc;
        final Object d = deref(deformers[i]);
        final Object src = deref(deformerSources[i]);
        if (d == null || src == null) {
            return false;
        }
        lastDefSourceUpdateVer[i] = acc.sourceGetUpdateVersion(src);
        lastDefCopiedUpdateVer[i] = acc.deformerGetCopiedUpdateVersion(d);
        if (recomputeKeyformStamp) {
            lastDefKeyformVersionStamp[i] = computeKeyformVersionStamp(src, h);
        }
        final Object form = acc.deformerGetInterpolatedForm(d);
        lastDefInterpForm[i] = updateWeakRef(lastDefInterpForm[i], form);
        lastDefInterpEditVer[i] = form == null ? -1 : acc.formGetEditVersion(form);
        final boolean missingChildDeformed = deformerParentIdx[i] >= 0 && acc.deformerGetDeformedForm(d) == null;
        if (lastDefMissingChildDeformedForm != null && missingChildDeformed != lastDefMissingChildDeformedForm[i]) {
            missingChildDeformedFormCount += missingChildDeformed ? 1 : -1;
            lastDefMissingChildDeformedForm[i] = missingChildDeformed;
        }
        final boolean animated = acc.deformerGetAnimatedForm(d) != null || acc.deformerGetLocalAnimatedForm(d) != null;
        if (lastDefAnimated != null && animated != lastDefAnimated[i]) {
            animatedDeformerCount += animated ? 1 : -1;
            lastDefAnimated[i] = animated;
        }
        if (captureSelectedDeep) {
            selectedDeformerBaselines.put(
                    src, SelectedDeformerBaseline.capture(src, form, isWarp[i], isRotation[i], h, fullArrayHashes));
        }
        return true;
    }

    private void snapshotAllMeshStates(
            final IdentityHashMap<Object, Integer> partSourceIndexByRef,
            final IdentityHashMap<Object, Boolean> activeEditSources,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        final int mCount = visibleMeshes.length;
        lastMeshVer = new int[mCount];
        lastMeshCopiedVer = new int[mCount];
        lastMeshKeyformVersionStamp = new int[mCount];
        lastMeshInterpForm = newWeakArray(mCount);
        lastMeshInterpEditVer = new int[mCount];
        lastMeshDrawOrder = new int[mCount];
        lastMeshVisible = new boolean[mCount];
        lastMeshVisHierarchy = new boolean[mCount];
        meshParentPartIdx = new int[mCount];
        lastMeshParentGuid = newWeakArray(mCount);
        lastMeshKeyformCount = new int[mCount];
        lastMeshGMeshPosRefs = new float[mCount][];
        emptyOrNullGMeshCount = mCount;
        for (int i = 0; i < mCount; i++) {
            final Object mSrc = deref(visibleMeshSources[i]);
            final Object parentSrc = mSrc == null ? null : h.acc.controllableSourceGetParent(mSrc);
            final Integer pIdx = parentSrc == null ? null : partSourceIndexByRef.get(parentSrc);
            meshParentPartIdx[i] = pIdx != null ? pIdx : -1;
            final boolean captureSelected =
                    activeEditSources != null && mSrc != null && activeEditSources.containsKey(mSrc);
            recordMeshSnapshot(i, captureSelected, true, h, fullArrayHashes);
        }
    }

    void recordMeshSnapshot(
            final int i, final boolean captureSelectedDeep, final EditSubtreeHandles h, final LongAdder fullArrayHashes)
            throws Throwable {
        recordMeshSnapshot(i, captureSelectedDeep, true, h, fullArrayHashes);
    }

    boolean recordMeshSnapshot(
            final int i,
            final boolean captureSelectedDeep,
            final boolean recomputeKeyformStamp,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        final HostOps acc = h.acc;
        final Object m = deref(visibleMeshes[i]);
        final Object src = deref(visibleMeshSources[i]);
        if (m == null || src == null) {
            return false;
        }
        lastMeshVer[i] = acc.meshSourceGetMeshVersion(src);
        lastMeshCopiedVer[i] = acc.meshGetCopiedMeshVersion(m);
        if (recomputeKeyformStamp) {
            lastMeshKeyformVersionStamp[i] = computeKeyformVersionStamp(src, h);
            final List<?> kfs = acc.sourceGetKeyforms(src);
            lastMeshKeyformCount[i] = kfs == null ? 0 : kfs.size();
        }
        lastMeshParentGuid[i] = updateWeakRef(lastMeshParentGuid[i], acc.controllableSourceGetParentGuid(src));
        final Object form = acc.meshGetInterpolatedForm(m);
        lastMeshInterpForm[i] = updateWeakRef(lastMeshInterpForm[i], form);
        lastMeshInterpEditVer[i] = form == null ? -1 : acc.formGetEditVersion(form);
        lastMeshDrawOrder[i] = acc.meshGetDrawOrder(m);
        lastMeshVisible[i] = acc.controllableSourceIsVisible(src);
        lastMeshVisHierarchy[i] = acc.controllableSourceIsVisibleHierarchy(src);
        if (captureSelectedDeep) {
            selectedMeshBaselines.put(src, SelectedMeshBaseline.capture(src, form, h, fullArrayHashes));
        }
        final Object container = acc.meshGetContainer(m);
        final Object gmesh = container == null ? null : acc.meshContainerGetMesh(container);
        final float[] prevPos = lastMeshGMeshPosRefs[i];
        final boolean prevEmpty = prevPos == null || prevPos.length == 0;
        final float[] newPos = gmesh == null ? null : acc.meshBaseGetPositions(gmesh);
        final boolean newEmpty = newPos == null || newPos.length == 0;
        if (prevEmpty != newEmpty) {
            emptyOrNullGMeshCount += newEmpty ? 1 : -1;
        }
        lastMeshGMeshPosRefs[i] = newPos;
        return true;
    }

    private void snapshotAllGlueStates(final EditSubtreeHandles h) throws Throwable {
        final int aCount = affecters.length;
        lastGlueCachedVer = new int[aCount];
        lastGlueSourceVer = new int[aCount];
        lastGlueIntensityBits = new int[aCount];
        lastGlueWeights = new float[aCount][];
        lastGlueBindUids = new long[aCount][];
        lastGlueKeyformIntensityBits = new int[aCount][];
        for (int i = 0; i < aCount; i++) {
            recordGlueSnapshot(i, h);
        }
    }

    void recordGlueSnapshot(final int i, final EditSubtreeHandles h) throws Throwable {
        final HostOps acc = h.acc;
        final Object aff = deref(affecters[i]);
        if (aff == null || !h.glueClass.isInstance(aff)) {
            return;
        }
        lastGlueCachedVer[i] = acc.glueGetCachedEditVersion(aff);
        final Object src = acc.glueGetSource(aff);
        lastGlueSourceVer[i] = acc.glueSourceGetEditVersion(src);
        final Object form = acc.glueGetInterpolatedForm(aff);
        lastGlueIntensityBits[i] = form == null ? 0 : Float.floatToRawIntBits(acc.glueFormGetIntensity(form));
        lastGlueWeights[i] =
                TopologyAndElisionSupport.copyFloatsInto(acc.glueSourceGetWeights(src), lastGlueWeights[i]);
        lastGlueBindUids[i] =
                TopologyAndElisionSupport.copyLongsInto(acc.glueSourceGetBindVertexUids(src), lastGlueBindUids[i]);
        lastGlueKeyformIntensityBits[i] = EditModelTopologyBaselines.captureGlueKeyformIntensities(
                acc.sourceGetKeyforms(src), lastGlueKeyformIntensityBits[i], acc);
    }

    /** Detects versioned and unversioned in-place glue weight, bind-UID, and keyform intensity edits. */
    boolean isGlueDirty(final int i, final EditSubtreeHandles h) {
        return isGlueDirty(i, h.acc);
    }

    boolean isGlueDirty(final int i, final HostOps acc) {
        return EditModelTopologyBaselines.isGlueDirtyAt(
                deref(affecters[i]),
                lastGlueCachedVer[i],
                lastGlueSourceVer[i],
                lastGlueIntensityBits[i],
                lastGlueWeights[i],
                lastGlueBindUids[i],
                lastGlueKeyformIntensityBits[i],
                acc);
    }

    void captureParameters(final Object paramSet, final EditSubtreeHandles h) throws Throwable {
        final HostOps acc = h.acc;
        lastParamUpdateVersion = acc.paramSetGetUpdateVersion(paramSet);
        lastParamValues = EditModelTopologyBaselines.captureParameterValues(paramSet, lastParamValues, acc);
    }

    boolean parametersUnchanged(final Object paramSet, final EditSubtreeHandles h) throws Throwable {
        final HostOps acc = h.acc;
        return acc.paramSetGetUpdateVersion(paramSet) == lastParamUpdateVersion
                && EditModelTopologyBaselines.parameterValuesUnchanged(paramSet, lastParamValues, acc);
    }

    static int computeKeyformVersionStamp(final Object source, final EditSubtreeHandles h) {
        return EditModelTopologyBaselines.computeKeyformVersionStamp(source, h);
    }

    static int computeKeyformVersionStamp(final Object source, final HostOps acc) {
        return EditModelTopologyBaselines.computeKeyformVersionStamp(source, acc);
    }
}

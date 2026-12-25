package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * Per-model cached DAG topology, parameter/form snapshots, and deformer overlay epochs.
 *
 * <p>Rebuilt whenever model membership, parent linkage, visible ArtMesh set, or glue wiring
 * changes, so steady edit drag frames detect dirty roots without reconstructing maps. All host
 * model, document, context, and node references are held weakly so cached values never pin their
 * {@link WeakIdentityMap} key {@code CModel}.</p>
 */
final class EditModelTopologyCache {

    private static final int INITIAL_LIST_CAPACITY = 4;
    private static final int ROTATION_SCALAR_STRIDE = 4;
    private static final int HASH_PRIME = 31;
    private static final WeakReference<Object>[] EMPTY_WEAK_ARRAY = newWeakArray(0);

    WeakReference<Object> modelRef;
    WeakReference<Object> modelSourceRef;
    WeakReference<Object> documentRef;
    WeakReference<Object> viewContextRef;
    WeakReference<Object> renderContextRef;
    boolean lastEditing;

    int lastParamUpdateVersion;
    float[] lastParamValues;

    int lastModelOpacityBits;
    long lastBaseColorHash;
    WeakReference<Object> lastRenderTypeRef;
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
    WeakReference<Object>[] lastUpdCtxSelection = EMPTY_WEAK_ARRAY;
    int lastPartsCount;
    int[] lastPartSignatures = new int[0];
    WeakReference<Object>[] parts = EMPTY_WEAK_ARRAY;
    WeakReference<Object>[] partSources = EMPTY_WEAK_ARRAY;
    boolean[] partVisHierarchy = new boolean[0];
    long lastDeformerKeyformEpoch;
    long lastMeshKeyformEpoch;
    long lastGridMutationEpoch;
    long lastLocalMeshEpoch;
    long lastDirectLocalMeshEpoch;
    long lastTopologyMutationEpoch;
    long lastLocalDeformerEpoch;
    long lastGlueMutationEpoch;
    long lastExternalMutationVersion;
    int emptyOrNullGMeshCount;
    int unsupportedDeformerCount;
    int missingChildDeformedFormCount;
    int animatedDeformerCount;
    int lastAliasesCount;
    boolean hasAnyConflictPolygon;

    // Deformer DAG topology partitioned strictly by tree depth.
    WeakReference<Object>[] deformers;
    boolean[] isWarp;
    boolean[] isRotation;
    int[] deformerParentIdx;
    int[][] deformerChildren;
    int[][] levelDeformers;
    int maxDepth;

    // Exact visible ArtMesh snapshot and parent/glue wiring.
    WeakReference<Object>[] allArtMeshes;
    WeakReference<Object>[] visibleMeshes;
    WeakReference<Object>[] visibleMeshSources;
    final WeakIdentityMap<Object, Integer> visibleMeshIndexByRef = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, int[]> visibleMeshIndicesBySource = new WeakIdentityMap<>();
    int[] meshParentDeformerIdx;
    int[][] deformerChildMeshes;
    boolean hasArtPaths;
    int[] artPathDeformerIdx;

    WeakReference<Object>[] affecters;
    boolean allAffectersGlue;
    int[] glueMeshAVisibleIdx;
    int[] glueMeshBVisibleIdx;
    int[][] meshGlueAdjacency;
    final WeakIdentityMap<Object, int[]> glueIndicesBySource = new WeakIdentityMap<>();

    // O(1) per-deformer baseline fingerprints (version stamps and weak form references only).
    WeakReference<Object>[] deformerSources;
    int[] lastDefSourceUpdateVer;
    int[] lastDefCopiedUpdateVer;
    int[] lastDefKeyformVersionStamp;
    WeakReference<Object>[] lastDefInterpForm;
    int[] lastDefInterpEditVer;
    boolean[] lastDefMissingChildDeformedForm;
    boolean[] lastDefAnimated;

    // O(1) per-visible-ArtMesh baseline fingerprints (version stamps and weak references only).
    int[] lastMeshVer;
    int[] lastMeshCopiedVer;
    int[] lastMeshKeyformVersionStamp;
    WeakReference<Object>[] lastMeshInterpForm;
    int[] lastMeshInterpEditVer;
    int[] lastMeshDrawOrder;
    boolean[] lastMeshVisible;
    boolean[] lastMeshVisHierarchy;
    int[] meshParentPartIdx;
    WeakReference<Object>[] lastMeshParentGuid;
    int[] lastMeshKeyformCount;
    float[][] lastMeshGMeshPosRefs;

    // Deep float[]/color baselines tracked strictly for currently selected or hovered objects.
    final WeakIdentityMap<Object, SelectedDeformerBaseline> selectedDeformerBaselines = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, SelectedMeshBaseline> selectedMeshBaselines = new WeakIdentityMap<>();

    // Per-glue baseline fingerprints.
    int[] lastGlueCachedVer;
    int[] lastGlueSourceVer;
    int[] lastGlueIntensityBits;
    float[][] lastGlueWeights;
    long[][] lastGlueBindUids;
    int[][] lastGlueKeyformIntensityBits;

    // Per-deformer geometry epochs shared with overlay elision (weakly identity-indexed).
    final WeakIdentityMap<Object, Long> deformerEpochs = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, Integer> deformerIndexByRef = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, int[]> deformerIndicesBySource = new WeakIdentityMap<>();
    long nextEpoch = 1L;
    boolean validBaseline;

    // One-frame appearance-skip state armed by coreUpdate and drained by artMeshAppearance.
    Thread skipThread;
    int remainingAppearanceChecks;
    boolean[] activeDirtyMeshes;
    int[] activeDirtyMeshStampArray;
    int activeDirtyMeshStamp;

    boolean matchesModel(final Object candidate) {
        return candidate != null && matchesWeakRef(modelRef, candidate);
    }

    Object viewContext() {
        return deref(viewContextRef);
    }

    static <T> T deref(final WeakReference<T> ref) {
        return ref == null ? null : ref.get();
    }

    static <T> WeakReference<T> toWeakRef(final T target) {
        return target == null ? null : new WeakReference<>(target);
    }

    static <T> WeakReference<T> updateWeakRef(final WeakReference<T> existing, final T target) {
        if (target == null) {
            return null;
        }
        if (existing != null && existing.get() == target) {
            return existing;
        }
        return new WeakReference<>(target);
    }

    static boolean matchesWeakRef(final WeakReference<?> ref, final Object current) {
        if (ref == null) {
            return current == null;
        }
        final Object recorded = ref.get();
        return recorded != null && recorded == current;
    }

    // Java forbids generic array creation; array slots only store WeakReference<Object> entries.
    @SuppressWarnings("unchecked")
    static WeakReference<Object>[] newWeakArray(final int length) {
        return (WeakReference<Object>[]) new WeakReference<?>[length];
    }

    void armAppearanceSkip(final Thread thread, final boolean[] dirtyMeshes) {
        this.skipThread = thread;
        this.remainingAppearanceChecks = dirtyMeshes == null ? 0 : dirtyMeshes.length;
        this.activeDirtyMeshes = dirtyMeshes;
        this.activeDirtyMeshStampArray = null;
        this.activeDirtyMeshStamp = 0;
    }

    void armAppearanceSkip(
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

    /** Returns true when structural model lists, DAG parent edges, visible meshes, and glues match. */
    boolean matchesTopologyAndGlobals(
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
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
        final boolean optimizeMesh = lastOptimizeArtMesh;

        final List<?> parts = acc.modelGetAllParts(model);
        if (parts == null || parts.size() != lastPartsCount) {
            return false;
        }
        for (int i = 0; i < parts.size(); i++) {
            final Object part = parts.get(i);
            if (!matchesWeakRef(this.parts[i], part)
                    || !matchesWeakRef(this.partSources[i], acc.partGetSource(part))
                    || partSignature(part, acc) != lastPartSignatures[i]) {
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
        lastHighLightDeformerChild = readHighLightDeformerChild(h);
        lastHideSelectedState = readHideSelectedState(h);
        lastMaskWarning = readMaskWarning(h);
        lastBlendModeWarning = readBlendModeWarning(h);
        lastAppearanceOpacityBits = readAppearanceOpacityBits(viewCtx, h);
        lastUpdCtxSelection = lastHighLightDeformerChild ? snapshotSelection(updCtx, h) : EMPTY_WEAK_ARRAY;
    }

    private boolean matchesAppearanceGlobals(final Object viewCtx, final Object updCtx, final EditSubtreeHandles h)
            throws Throwable {
        final boolean highLight = readHighLightDeformerChild(h);
        if (highLight != lastHighLightDeformerChild
                || readHideSelectedState(h) != lastHideSelectedState
                || readMaskWarning(h) != lastMaskWarning
                || readBlendModeWarning(h) != lastBlendModeWarning
                || readAppearanceOpacityBits(viewCtx, h) != lastAppearanceOpacityBits) {
            return false;
        }
        return !highLight || selectionMatches(updCtx, h, lastUpdCtxSelection);
    }

    private static boolean readHighLightDeformerChild(final EditSubtreeHandles h) throws Throwable {
        if (h.devSettingGetHighLightDeformerChild == null) {
            return false;
        }
        final Object devSetting = (Object) h.appSettingGetDev.invokeExact(h.appSettingInstance());
        return devSetting != null && (boolean) h.devSettingGetHighLightDeformerChild.invokeExact(devSetting);
    }

    private static boolean readHideSelectedState(final EditSubtreeHandles h) throws Throwable {
        final Object canvasSetting = (Object) h.appSettingGetCanvas.invokeExact(h.appSettingInstance());
        return canvasSetting != null && (boolean) h.canvasSettingGetHideSelected.invokeExact(canvasSetting);
    }

    private static boolean readMaskWarning(final EditSubtreeHandles h) throws Throwable {
        if (h.appSettingGetGui == null || h.guiSettingGetWarning == null || h.warningIsVisibleMask == null) {
            return false;
        }
        final Object guiSetting = (Object) h.appSettingGetGui.invokeExact(h.appSettingInstance());
        final Object warning = guiSetting == null ? null : (Object) h.guiSettingGetWarning.invokeExact(guiSetting);
        return warning != null && (boolean) h.warningIsVisibleMask.invokeExact(warning);
    }

    private static boolean readBlendModeWarning(final EditSubtreeHandles h) throws Throwable {
        if (h.appSettingGetGui == null || h.guiSettingGetWarning == null || h.warningIsBlendMode == null) {
            return false;
        }
        final Object guiSetting = (Object) h.appSettingGetGui.invokeExact(h.appSettingInstance());
        final Object warning = guiSetting == null ? null : (Object) h.guiSettingGetWarning.invokeExact(guiSetting);
        return warning != null && (boolean) h.warningIsBlendMode.invokeExact(warning);
    }

    private static int readAppearanceOpacityBits(final Object viewCtx, final EditSubtreeHandles h) throws Throwable {
        if (viewCtx == null
                || !h.modelingViewClass.isInstance(viewCtx)
                || h.modelingViewGetAppearanceSetting == null
                || h.appearanceSettingGetD == null) {
            return 0;
        }
        final Object setting = (Object) h.modelingViewGetAppearanceSetting.invokeExact(viewCtx);
        return setting == null ? 0 : Float.floatToRawIntBits((float) h.appearanceSettingGetD.invokeExact(setting));
    }

    private static WeakReference<Object>[] snapshotSelection(final Object updCtx, final EditSubtreeHandles h)
            throws Throwable {
        if (updCtx == null || h.updCtxGetSelection == null) {
            return EMPTY_WEAK_ARRAY;
        }
        final Object raw = (Object) h.updCtxGetSelection.invokeExact(updCtx);
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return EMPTY_WEAK_ARRAY;
        }
        final int size = list.size();
        final WeakReference<Object>[] copy = newWeakArray(size);
        for (int i = 0; i < size; i++) {
            copy[i] = toWeakRef(list.get(i));
        }
        return copy;
    }

    private static boolean selectionMatches(
            final Object updCtx, final EditSubtreeHandles h, final WeakReference<Object>[] expected) throws Throwable {
        if (updCtx == null || h.updCtxGetSelection == null) {
            return expected.length == 0;
        }
        final Object raw = (Object) h.updCtxGetSelection.invokeExact(updCtx);
        if (!(raw instanceof List<?> list)) {
            return expected.length == 0;
        }
        final int size = list.size();
        if (size != expected.length) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (!matchesWeakRef(expected[i], list.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** Captures a full clean baseline immediately after native {@code updateModel} completes. */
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
            lastPartSignatures[i] = partSignature(part, h.acc);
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
        final Object defObj = (Object) h.modelGetAllDeformers.invokeExact(model);
        final List<?> defList = defObj instanceof List<?> list ? list : List.of();
        final int n = defList.size();
        deformers = newWeakArray(n);
        deformerSources = newWeakArray(n);
        isWarp = new boolean[n];
        isRotation = new boolean[n];
        deformerParentIdx = new int[n];
        deformerIndexByRef.clear();
        deformerIndicesBySource.clear();
        unsupportedDeformerCount = 0;
        final IdentityHashMap<Object, List<Integer>> bySourceLists = new IdentityHashMap<>(n);

        for (int i = 0; i < n; i++) {
            final Object d = defList.get(i);
            final Object src = (Object) h.deformerGetSource.invokeExact(d);
            deformers[i] = toWeakRef(d);
            deformerSources[i] = toWeakRef(src);
            isWarp[i] = h.warpDeformerClass.isInstance(d);
            isRotation[i] = h.rotDeformerClass.isInstance(d);
            if (!isWarp[i] && !isRotation[i]) {
                unsupportedDeformerCount++;
            }
            if (d != null) {
                deformerIndexByRef.put(d, i);
            }
            if (src != null) {
                bySourceLists.computeIfAbsent(src, unused -> new ArrayList<>(1)).add(i);
            }
        }
        for (final Map.Entry<Object, List<Integer>> entry : bySourceLists.entrySet()) {
            final List<Integer> list = entry.getValue();
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            deformerIndicesBySource.put(entry.getKey(), arr);
        }

        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] childLists = new List[n];
        for (int i = 0; i < n; i++) {
            childLists[i] = new ArrayList<>(INITIAL_LIST_CAPACITY);
        }
        for (int i = 0; i < n; i++) {
            final Object pGuid = (Object) h.deformerGetTargetGuid.invokeExact(defList.get(i));
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : (Object) h.modelGetDeformer.invokeExact(model, pGuid);
            final Integer found = parent == null ? null : deformerIndexByRef.get(parent);
            final int pIdx = found == null ? -1 : found;
            deformerParentIdx[i] = pIdx;
            if (pIdx >= 0) {
                childLists[pIdx].add(i);
            }
        }
        deformerChildren = new int[n][];
        for (int i = 0; i < n; i++) {
            final List<Integer> kids = childLists[i];
            final int[] arr = new int[kids.size()];
            for (int k = 0; k < kids.size(); k++) {
                arr[k] = kids.get(k);
            }
            deformerChildren[i] = arr;
        }

        final int[] depth = new int[n];
        Arrays.fill(depth, -1);
        int highest = -1;
        for (int i = 0; i < n; i++) {
            final int d = computeDepth(i, depth);
            if (d > highest) {
                highest = d;
            }
        }
        maxDepth = Math.max(0, highest);
        final int levelCount = n == 0 ? 0 : maxDepth + 1;
        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] byLevel = new List[levelCount];
        for (int l = 0; l < levelCount; l++) {
            byLevel[l] = new ArrayList<>();
        }
        for (int i = 0; i < n; i++) {
            byLevel[depth[i]].add(i);
        }
        levelDeformers = new int[levelCount][];
        for (int l = 0; l < levelCount; l++) {
            final List<Integer> group = byLevel[l];
            final int[] arr = new int[group.size()];
            for (int j = 0; j < group.size(); j++) {
                arr[j] = group.get(j);
            }
            levelDeformers[l] = arr;
        }
    }

    private int computeDepth(final int index, final int[] depth) {
        if (depth[index] >= 0) {
            return depth[index];
        }
        final int parent = deformerParentIdx[index];
        if (parent < 0) {
            depth[index] = 0;
            return 0;
        }
        // Guard malformed cycles against unbounded recursion by capping at node count.
        int cursor = parent;
        int d = 1;
        while (cursor >= 0 && d <= depth.length) {
            if (depth[cursor] >= 0) {
                depth[index] = depth[cursor] + d;
                return depth[index];
            }
            cursor = deformerParentIdx[cursor];
            d++;
        }
        depth[index] = d;
        return d;
    }

    private void buildMeshAndGlueTopology(final Object model, final EditSubtreeHandles h) throws Throwable {
        final Object allObj = (Object) h.modelGetAllArtMeshes.invokeExact(model);
        final List<?> allList = allObj instanceof List<?> list ? list : List.of();
        allArtMeshes = newWeakArray(allList.size());
        final List<Object> visible = new ArrayList<>(allList.size());
        final List<Object> visibleSources = new ArrayList<>(allList.size());
        final List<Integer> parentIndices = new ArrayList<>(allList.size());
        visibleMeshIndexByRef.clear();
        visibleMeshIndicesBySource.clear();
        final Map<Object, Integer> visibleIndexByGuid = new java.util.HashMap<>(allList.size());
        final IdentityHashMap<Object, List<Integer>> bySourceLists = new IdentityHashMap<>(allList.size());

        for (int i = 0; i < allList.size(); i++) {
            final Object m = allList.get(i);
            allArtMeshes[i] = toWeakRef(m);
            final Object src = (Object) h.meshGetSource.invokeExact(m);
            final boolean isVis = !lastOptimizeArtMesh || (boolean) h.meshSourceIsVisibleHierarchy.invokeExact(src);
            if (!isVis) {
                continue;
            }
            final Object pGuid = (Object) h.meshGetTargetGuid.invokeExact(m);
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : (Object) h.modelGetDeformer.invokeExact(model, pGuid);
            final Integer foundParent = parent == null ? null : deformerIndexByRef.get(parent);
            final int pIdx = foundParent == null ? -1 : foundParent;
            final int visIdx = visible.size();
            visible.add(m);
            visibleSources.add(src);
            parentIndices.add(pIdx);
            if (m != null) {
                visibleMeshIndexByRef.put(m, visIdx);
            }
            if (src != null) {
                bySourceLists.computeIfAbsent(src, unused -> new ArrayList<>(1)).add(visIdx);
            }
            visibleIndexByGuid.put((Object) h.meshGetGuid.invokeExact(m), visIdx);
        }
        for (final Map.Entry<Object, List<Integer>> entry : bySourceLists.entrySet()) {
            final List<Integer> list = entry.getValue();
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            visibleMeshIndicesBySource.put(entry.getKey(), arr);
        }
        visibleMeshes = newWeakArray(visible.size());
        visibleMeshSources = newWeakArray(visibleSources.size());
        for (int i = 0; i < visible.size(); i++) {
            visibleMeshes[i] = toWeakRef(visible.get(i));
            visibleMeshSources[i] = toWeakRef(visibleSources.get(i));
        }
        meshParentDeformerIdx = new int[parentIndices.size()];
        final int nDef = deformers == null ? 0 : deformers.length;
        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] childMeshLists = new List[nDef];
        for (int i = 0; i < parentIndices.size(); i++) {
            final int pIdx = parentIndices.get(i);
            meshParentDeformerIdx[i] = pIdx;
            if (pIdx >= 0 && pIdx < nDef) {
                if (childMeshLists[pIdx] == null) {
                    childMeshLists[pIdx] = new ArrayList<>(INITIAL_LIST_CAPACITY);
                }
                childMeshLists[pIdx].add(i);
            }
        }
        deformerChildMeshes = new int[nDef][];
        for (int d = 0; d < nDef; d++) {
            final List<Integer> list = childMeshLists[d];
            if (list == null) {
                deformerChildMeshes[d] = null;
            } else {
                final int[] arr = new int[list.size()];
                for (int k = 0; k < list.size(); k++) {
                    arr[k] = list.get(k);
                }
                deformerChildMeshes[d] = arr;
            }
        }

        final Object affObj = (Object) h.modelGetAllAffecters.invokeExact(model);
        final List<?> affList = affObj instanceof List<?> list ? list : List.of();
        affecters = newWeakArray(affList.size());
        allAffectersGlue = true;
        glueMeshAVisibleIdx = new int[affecters.length];
        glueMeshBVisibleIdx = new int[affecters.length];
        glueIndicesBySource.clear();
        final IdentityHashMap<Object, List<Integer>> glueBySourceLists = new IdentityHashMap<>(affList.size());
        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw List[]
        final List<Integer>[] adj = new List[visibleMeshes.length];
        for (int i = 0; i < affList.size(); i++) {
            final Object aff = affList.get(i);
            affecters[i] = toWeakRef(aff);
            if (!h.glueClass.isInstance(aff)) {
                allAffectersGlue = false;
                glueMeshAVisibleIdx[i] = -1;
                glueMeshBVisibleIdx[i] = -1;
                continue;
            }
            final Object src = (Object) h.glueGetSource.invokeExact(aff);
            if (src != null) {
                glueBySourceLists
                        .computeIfAbsent(src, unused -> new ArrayList<>(1))
                        .add(i);
            }
            final Object guidA = (Object) h.glueSourceGetMeshAGuid.invokeExact(src);
            final Object guidB = (Object) h.glueSourceGetMeshBGuid.invokeExact(src);
            final Integer idxA = visibleIndexByGuid.get(guidA);
            final Integer idxB = visibleIndexByGuid.get(guidB);
            glueMeshAVisibleIdx[i] = idxA != null ? idxA : -1;
            glueMeshBVisibleIdx[i] = idxB != null ? idxB : -1;
            if (glueMeshAVisibleIdx[i] >= 0) {
                if (adj[glueMeshAVisibleIdx[i]] == null) {
                    adj[glueMeshAVisibleIdx[i]] = new ArrayList<>(INITIAL_LIST_CAPACITY);
                }
                adj[glueMeshAVisibleIdx[i]].add(i);
            }
            if (glueMeshBVisibleIdx[i] >= 0) {
                if (adj[glueMeshBVisibleIdx[i]] == null) {
                    adj[glueMeshBVisibleIdx[i]] = new ArrayList<>(INITIAL_LIST_CAPACITY);
                }
                adj[glueMeshBVisibleIdx[i]].add(i);
            }
        }
        for (final Map.Entry<Object, List<Integer>> entry : glueBySourceLists.entrySet()) {
            final List<Integer> list = entry.getValue();
            final int[] arr = new int[list.size()];
            for (int k = 0; k < list.size(); k++) {
                arr[k] = list.get(k);
            }
            glueIndicesBySource.put(entry.getKey(), arr);
        }
        meshGlueAdjacency = new int[visibleMeshes.length][];
        for (int i = 0; i < visibleMeshes.length; i++) {
            final List<Integer> list = adj[i];
            if (list == null) {
                meshGlueAdjacency[i] = null;
            } else {
                final int[] arr = new int[list.size()];
                for (int k = 0; k < list.size(); k++) {
                    arr[k] = list.get(k);
                }
                meshGlueAdjacency[i] = arr;
            }
        }
    }

    private void buildArtPathMapping(final Object model, final EditSubtreeHandles h) throws Throwable {
        final Object pathObj = (Object) h.modelGetAllArtPaths.invokeExact(model);
        final List<?> pathList = pathObj instanceof List<?> list ? list : List.of();
        hasArtPaths = !pathList.isEmpty();
        artPathDeformerIdx = new int[pathList.size()];
        for (int i = 0; i < pathList.size(); i++) {
            final Object pGuid = (Object) h.artPathGetTargetGuid.invokeExact(pathList.get(i));
            final Object parent = pGuid == null || pGuid.equals(h.emptyDeformerGuid.get())
                    ? null
                    : (Object) h.modelGetDeformer.invokeExact(model, pGuid);
            final Integer found = parent == null ? null : deformerIndexByRef.get(parent);
            artPathDeformerIdx[i] = found == null ? -1 : found;
        }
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
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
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
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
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
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
        final Object aff = deref(affecters[i]);
        if (aff == null || !h.glueClass.isInstance(aff)) {
            return;
        }
        lastGlueCachedVer[i] = acc.glueGetCachedEditVersion(aff);
        final Object src = acc.glueGetSource(aff);
        lastGlueSourceVer[i] = acc.glueSourceGetEditVersion(src);
        final Object form = acc.glueGetInterpolatedForm(aff);
        lastGlueIntensityBits[i] = form == null ? 0 : Float.floatToRawIntBits(acc.glueFormGetIntensity(form));
        lastGlueWeights[i] = copyFloatsInto(acc.glueSourceGetWeights(src), lastGlueWeights[i]);
        lastGlueBindUids[i] = copyLongsInto(acc.glueSourceGetBindVertexUids(src), lastGlueBindUids[i]);
        lastGlueKeyformIntensityBits[i] =
                captureGlueKeyformIntensities(acc.sourceGetKeyforms(src), lastGlueKeyformIntensityBits[i], acc);
    }

    /** Detects versioned and unversioned in-place glue weight, bind-UID, and keyform intensity edits. */
    boolean isGlueDirty(final int i, final EditSubtreeHandles h) {
        return isGlueDirty(i, h.acc);
    }

    boolean isGlueDirty(final int i, final EditSubtreeCompiledAccessors.HostOps acc) {
        final Object aff = deref(affecters[i]);
        if (aff == null) {
            return true;
        }
        final Object src = acc.glueGetSource(aff);
        final Object form = acc.glueGetInterpolatedForm(aff);
        if (acc.glueGetCachedEditVersion(aff) != lastGlueCachedVer[i]
                || acc.glueSourceGetEditVersion(src) != lastGlueSourceVer[i]) {
            return true;
        }
        if (form != null && Float.floatToRawIntBits(acc.glueFormGetIntensity(form)) != lastGlueIntensityBits[i]) {
            return true;
        }
        if (!floatArraysRawEqual(acc.glueSourceGetWeights(src), lastGlueWeights[i])) {
            return true;
        }
        if (!Arrays.equals(acc.glueSourceGetBindVertexUids(src), lastGlueBindUids[i])) {
            return true;
        }
        return !glueKeyformIntensitiesEqual(acc.sourceGetKeyforms(src), lastGlueKeyformIntensityBits[i], acc);
    }

    private static float[] copyFloatsInto(final float[] source, final float[] target) {
        if (source == null) {
            return null;
        }
        final float[] out = target != null && target.length == source.length ? target : new float[source.length];
        System.arraycopy(source, 0, out, 0, source.length);
        return out;
    }

    private static long[] copyLongsInto(final long[] source, final long[] target) {
        if (source == null) {
            return null;
        }
        final long[] out = target != null && target.length == source.length ? target : new long[source.length];
        System.arraycopy(source, 0, out, 0, source.length);
        return out;
    }

    private static boolean floatArraysRawEqual(final float[] first, final float[] second) {
        if (first == second) {
            return true;
        }
        if (first == null || second == null || first.length != second.length) {
            return false;
        }
        for (int i = 0; i < first.length; i++) {
            if (Float.floatToRawIntBits(first[i]) != Float.floatToRawIntBits(second[i])) {
                return false;
            }
        }
        return true;
    }

    private static int[] captureGlueKeyformIntensities(
            final List<?> keyforms, final int[] target, final EditSubtreeCompiledAccessors.HostOps acc) {
        if (keyforms == null) {
            return null;
        }
        final int size = keyforms.size();
        final int[] out = target != null && target.length == size ? target : new int[size];
        for (int i = 0; i < size; i++) {
            final Object kf = keyforms.get(i);
            out[i] = kf == null ? 0 : Float.floatToRawIntBits(acc.glueFormGetIntensity(kf));
        }
        return out;
    }

    private static boolean glueKeyformIntensitiesEqual(
            final List<?> keyforms, final int[] baseline, final EditSubtreeCompiledAccessors.HostOps acc) {
        if (keyforms == null) {
            return baseline == null;
        }
        final int size = keyforms.size();
        if (baseline == null || baseline.length != size) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            final Object kf = keyforms.get(i);
            final int bits = kf == null ? 0 : Float.floatToRawIntBits(acc.glueFormGetIntensity(kf));
            if (bits != baseline[i]) {
                return false;
            }
        }
        return true;
    }

    void captureParameters(final Object paramSet, final EditSubtreeHandles h) throws Throwable {
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
        lastParamUpdateVersion = acc.paramSetGetUpdateVersion(paramSet);
        final List<?> params = acc.paramSetGetParameters(paramSet);
        if (params == null) {
            lastParamValues = null;
            return;
        }
        if (lastParamValues == null || lastParamValues.length != params.size()) {
            lastParamValues = new float[params.size()];
        }
        for (int i = 0; i < params.size(); i++) {
            lastParamValues[i] = acc.paramGetValue(params.get(i));
        }
    }

    boolean parametersUnchanged(final Object paramSet, final EditSubtreeHandles h) throws Throwable {
        final EditSubtreeCompiledAccessors.HostOps acc = h.acc;
        if (acc.paramSetGetUpdateVersion(paramSet) != lastParamUpdateVersion) {
            return false;
        }
        final List<?> params = acc.paramSetGetParameters(paramSet);
        if (params == null || lastParamValues == null || params.size() != lastParamValues.length) {
            return false;
        }
        for (int i = 0; i < params.size(); i++) {
            final float cur = acc.paramGetValue(params.get(i));
            if (Float.floatToRawIntBits(cur) != Float.floatToRawIntBits(lastParamValues[i])) {
                return false;
            }
        }
        return true;
    }

    /** Computes an O(keyforms) integer version stamp without hashing position arrays or unpacking colors. */
    static int computeKeyformVersionStamp(final Object source, final EditSubtreeHandles h) {
        return computeKeyformVersionStamp(source, h.acc);
    }

    static int computeKeyformVersionStamp(final Object source, final EditSubtreeCompiledAccessors.HostOps acc) {
        final List<?> kfs = acc.sourceGetKeyforms(source);
        if (kfs == null) {
            return 0;
        }
        int stamp = kfs.size();
        for (int i = 0; i < kfs.size(); i++) {
            final Object kf = kfs.get(i);
            stamp *= HASH_PRIME;
            if (kf != null) {
                stamp += System.identityHashCode(kf) * HASH_PRIME + acc.formGetEditVersion(kf);
            }
        }
        return stamp;
    }

    static int computeDeformerKeyformSignature(
            final Object source,
            final boolean isWarp,
            final boolean isRotation,
            final EditSubtreeHandles h,
            final LongAdder fullArrayHashes)
            throws Throwable {
        final Object kfsObj = (Object) h.sourceGetKeyforms.invokeExact(source);
        if (!(kfsObj instanceof List<?> kfs)) {
            return 0;
        }
        int sum = kfs.size();
        for (final Object kf : kfs) {
            if (kf == null) {
                sum *= HASH_PRIME;
                continue;
            }
            sum = mixFormHeader(
                    sum,
                    kf,
                    (float) h.deformerFormGetOpacity.invokeExact(kf),
                    (Object) h.deformerFormGetMultiplyColor.invokeExact(kf),
                    (Object) h.deformerFormGetScreenColor.invokeExact(kf),
                    h);
            if (isWarp) {
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(kf);
                if (fullArrayHashes != null) {
                    fullArrayHashes.increment();
                }
                sum = sum * HASH_PRIME + Arrays.hashCode(pos);
            } else if (isRotation) {
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetOriginX.invokeExact(kf));
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetOriginY.invokeExact(kf));
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetAngle.invokeExact(kf));
                sum = sum * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetScale.invokeExact(kf));
                sum = sum * HASH_PRIME + ((boolean) h.rotFormIsReflectX.invokeExact(kf) ? 1 : 0);
                sum = sum * HASH_PRIME + ((boolean) h.rotFormIsReflectY.invokeExact(kf) ? 1 : 0);
            }
        }
        return sum;
    }

    static int computeMeshKeyformSignature(
            final Object source, final EditSubtreeHandles h, final LongAdder fullArrayHashes) throws Throwable {
        final Object kfsObj = (Object) h.sourceGetKeyforms.invokeExact(source);
        if (!(kfsObj instanceof List<?> kfs)) {
            return 0;
        }
        int sum = kfs.size();
        for (final Object kf : kfs) {
            if (kf == null) {
                sum *= HASH_PRIME;
                continue;
            }
            sum = mixFormHeader(
                    sum,
                    kf,
                    (float) h.meshFormGetOpacity.invokeExact(kf),
                    (Object) h.meshFormGetMultiplyColor.invokeExact(kf),
                    (Object) h.meshFormGetScreenColor.invokeExact(kf),
                    h);
            final float[] pos = (float[]) h.meshFormGetPositions.invokeExact(kf);
            if (fullArrayHashes != null) {
                fullArrayHashes.increment();
            }
            sum = sum * HASH_PRIME + Arrays.hashCode(pos);
        }
        return sum;
    }

    private static void captureRgba(final Object color, final float[] dst, final EditSubtreeHandles h)
            throws Throwable {
        dst[0] = (float) h.floatColorGetR.invokeExact(color);
        dst[1] = (float) h.floatColorGetG.invokeExact(color);
        dst[2] = (float) h.floatColorGetB.invokeExact(color);
        dst[3] = (float) h.floatColorGetA.invokeExact(color);
    }

    /** Deep baseline scoped to a single selected or hovered deformer to detect unversioned handle drags. */
    static final class SelectedDeformerBaseline {
        static final int DIFF_NONE = 0;
        static final int DIFF_LOCAL = 1;
        static final int DIFF_KEYFORM = 2;

        final int keyformSig;
        final WeakReference<Object> interpFormRef;
        final int opacityBits;
        final float[] multiplyRgba = new float[ROTATION_SCALAR_STRIDE];
        final float[] screenRgba = new float[ROTATION_SCALAR_STRIDE];
        final float[] warpPositions;
        final float[] rotScalars;
        final boolean rotReflectX;
        final boolean rotReflectY;

        private SelectedDeformerBaseline(
                final int keyformSig,
                final Object interpForm,
                final int opacityBits,
                final float[] warpPositions,
                final float[] rotScalars,
                final boolean rotReflectX,
                final boolean rotReflectY) {
            this.keyformSig = keyformSig;
            this.interpFormRef = toWeakRef(interpForm);
            this.opacityBits = opacityBits;
            this.warpPositions = warpPositions;
            this.rotScalars = rotScalars;
            this.rotReflectX = rotReflectX;
            this.rotReflectY = rotReflectY;
        }

        static SelectedDeformerBaseline capture(
                final Object src,
                final Object interpForm,
                final boolean isWarp,
                final boolean isRotation,
                final EditSubtreeHandles h,
                final LongAdder fullArrayHashes)
                throws Throwable {
            final int kfSig = computeDeformerKeyformSignature(src, isWarp, isRotation, h, fullArrayHashes);
            if (interpForm == null) {
                return new SelectedDeformerBaseline(kfSig, null, 0, null, null, false, false);
            }
            final int opacity = Float.floatToRawIntBits((float) h.deformerFormGetOpacity.invokeExact(interpForm));
            float[] wPos = null;
            float[] rSc = null;
            boolean rX = false;
            boolean rY = false;
            if (isWarp) {
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(interpForm);
                wPos = pos == null ? null : pos.clone();
            } else if (isRotation) {
                rSc = new float[] {
                    (float) h.rotFormGetOriginX.invokeExact(interpForm),
                    (float) h.rotFormGetOriginY.invokeExact(interpForm),
                    (float) h.rotFormGetAngle.invokeExact(interpForm),
                    (float) h.rotFormGetScale.invokeExact(interpForm)
                };
                rX = (boolean) h.rotFormIsReflectX.invokeExact(interpForm);
                rY = (boolean) h.rotFormIsReflectY.invokeExact(interpForm);
            }
            final SelectedDeformerBaseline b =
                    new SelectedDeformerBaseline(kfSig, interpForm, opacity, wPos, rSc, rX, rY);
            captureRgba((Object) h.deformerFormGetMultiplyColor.invokeExact(interpForm), b.multiplyRgba, h);
            captureRgba((Object) h.deformerFormGetScreenColor.invokeExact(interpForm), b.screenRgba, h);
            return b;
        }

        int diff(
                final Object src,
                final Object curForm,
                final boolean isWarp,
                final boolean isRotation,
                final EditSubtreeHandles h,
                final LongAdder fullArrayHashes)
                throws Throwable {
            if (!matchesWeakRef(interpFormRef, curForm)) {
                return DIFF_LOCAL;
            }
            final int curKfSig = computeDeformerKeyformSignature(src, isWarp, isRotation, h, fullArrayHashes);
            if (curKfSig != keyformSig) {
                return DIFF_KEYFORM;
            }
            if (curForm == null) {
                return DIFF_NONE;
            }
            if (Float.floatToRawIntBits((float) h.deformerFormGetOpacity.invokeExact(curForm)) != opacityBits) {
                return DIFF_LOCAL;
            }
            final Object mul = (Object) h.deformerFormGetMultiplyColor.invokeExact(curForm);
            final Object scr = (Object) h.deformerFormGetScreenColor.invokeExact(curForm);
            if (!EditSubtreeHandles.sameFloatColor(
                            multiplyRgba[0], multiplyRgba[1], multiplyRgba[2], multiplyRgba[3], mul, h)
                    || !EditSubtreeHandles.sameFloatColor(
                            screenRgba[0], screenRgba[1], screenRgba[2], screenRgba[3], scr, h)) {
                return DIFF_LOCAL;
            }
            if (isWarp) {
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(curForm);
                if (fullArrayHashes != null) {
                    fullArrayHashes.increment();
                }
                return Arrays.equals(pos, warpPositions) ? DIFF_NONE : DIFF_LOCAL;
            }
            if (isRotation) {
                final boolean sameScalars = Float.floatToRawIntBits((float) h.rotFormGetOriginX.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[0])
                        && Float.floatToRawIntBits((float) h.rotFormGetOriginY.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[1])
                        && Float.floatToRawIntBits((float) h.rotFormGetAngle.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[2])
                        && Float.floatToRawIntBits((float) h.rotFormGetScale.invokeExact(curForm))
                                == Float.floatToRawIntBits(rotScalars[3])
                        && (boolean) h.rotFormIsReflectX.invokeExact(curForm) == rotReflectX
                        && (boolean) h.rotFormIsReflectY.invokeExact(curForm) == rotReflectY;
                return sameScalars ? DIFF_NONE : DIFF_LOCAL;
            }
            return DIFF_NONE;
        }
    }

    /** Deep baseline scoped to a single selected or hovered ArtMesh. */
    static final class SelectedMeshBaseline {
        final int keyformSig;
        final WeakReference<Object> interpFormRef;
        final int opacityBits;
        final long colorHash;

        private SelectedMeshBaseline(
                final int keyformSig, final Object interpForm, final int opacityBits, final long colorHash) {
            this.keyformSig = keyformSig;
            this.interpFormRef = toWeakRef(interpForm);
            this.opacityBits = opacityBits;
            this.colorHash = colorHash;
        }

        static SelectedMeshBaseline capture(
                final Object src, final Object interpForm, final EditSubtreeHandles h, final LongAdder fullArrayHashes)
                throws Throwable {
            final int kfSig = computeMeshKeyformSignature(src, h, fullArrayHashes);
            if (interpForm == null) {
                return new SelectedMeshBaseline(kfSig, null, 0, 0L);
            }
            final int opacity = Float.floatToRawIntBits((float) h.meshFormGetOpacity.invokeExact(interpForm));
            final long mh =
                    EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetMultiplyColor.invokeExact(interpForm));
            final long sh =
                    EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetScreenColor.invokeExact(interpForm));
            return new SelectedMeshBaseline(kfSig, interpForm, opacity, mh * HASH_PRIME + sh);
        }

        boolean matches(
                final Object src, final Object curForm, final EditSubtreeHandles h, final LongAdder fullArrayHashes)
                throws Throwable {
            if (!matchesWeakRef(interpFormRef, curForm)) {
                return false;
            }
            if (computeMeshKeyformSignature(src, h, fullArrayHashes) != keyformSig) {
                return false;
            }
            if (curForm == null) {
                return true;
            }
            if (Float.floatToRawIntBits((float) h.meshFormGetOpacity.invokeExact(curForm)) != opacityBits) {
                return false;
            }
            final long mh =
                    EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetMultiplyColor.invokeExact(curForm));
            final long sh = EditSubtreeHandles.packColorRgba(h, (Object) h.meshFormGetScreenColor.invokeExact(curForm));
            return (mh * HASH_PRIME + sh) == colorHash;
        }
    }

    private static int mixFormHeader(
            final int seed,
            final Object kf,
            final float opacity,
            final Object mul,
            final Object scr,
            final EditSubtreeHandles h)
            throws Throwable {
        int sum = seed * HASH_PRIME + System.identityHashCode(kf);
        sum = sum * HASH_PRIME + (int) h.formGetEditVersion.invokeExact(kf);
        sum = sum * HASH_PRIME + Float.floatToRawIntBits(opacity);
        final long mulHash = mul == null ? 0L : EditSubtreeHandles.packColorRgba(h, mul);
        final long scrHash = scr == null ? 0L : EditSubtreeHandles.packColorRgba(h, scr);
        sum = sum * HASH_PRIME + Long.hashCode(mulHash);
        return sum * HASH_PRIME + Long.hashCode(scrHash);
    }

    private static int partSignature(final Object part, final EditSubtreeCompiledAccessors.HostOps acc) {
        final Object src = acc.partGetSource(part);
        int sig = System.identityHashCode(part);
        sig = sig * HASH_PRIME + (acc.partSourceIsVisible(src) ? 1 : 0);
        sig = sig * HASH_PRIME + (acc.partSourceIsVisibleHierarchy(src) ? 1 : 0);
        sig = sig * HASH_PRIME + acc.partGetDrawOrder(part);
        final Object form = acc.partGetInterpolatedForm(part);
        sig = sig * HASH_PRIME + System.identityHashCode(form);
        if (form != null) {
            sig = sig * HASH_PRIME + acc.formGetEditVersion(form);
        }
        return sig;
    }
}

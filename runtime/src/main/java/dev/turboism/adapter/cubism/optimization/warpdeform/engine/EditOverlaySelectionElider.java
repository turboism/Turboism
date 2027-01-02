package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.TopologyAndElisionSupport;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Selection-draw pass and ArtMesh-selection overlay elision collaborator.
 */
public final class EditOverlaySelectionElider {

    private static final long HASH_PRIME = 31L;
    private static final long BOOL_TRUE_HASH = 1231L;
    private static final long BOOL_FALSE_HASH = 1237L;
    private static final long NULL_SENTINEL_HASH = 17L;
    private static final long UNINIT_LAZY_HASH = -19937L;
    private static final long IMMEDIATE_SIG_UNKNOWN = Long.MIN_VALUE;
    private static final long IMMEDIATE_SIG_COLLISION_FALLBACK = 1L;
    private static final String SELECTION_DRAW_KEY = WarpDeformHostDescriptors.SELECTION_DRAW_KEY;

    private final EditSubtreeHandles h;
    private final Supplier<EditModelTopologyCache> latestCacheSupplier;
    final WeakIdentityMap<Object, SelectionDrawState> selectionDrawStates = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, ArtMeshSelectionState> artMeshSelectionStates = new WeakIdentityMap<>();

    final LongAdder selectionDrawElisions = new LongAdder();
    final LongAdder selectionDrawUpdates = new LongAdder();
    final LongAdder selectionMeshElisions = new LongAdder();
    final LongAdder selectionMeshCreateElisions = new LongAdder();
    final LongAdder selectionSetVolatileElisions = new LongAdder();

    private Object cachedSelMeshPack;
    private boolean cachedSelHide;
    private Object cachedSelHover;
    private Set<?> cachedSelWSet;
    private Set<?> cachedSelXSet;
    private Set<Object> cachedSelGGuids = Set.of();
    private boolean cachedSelHasHover;
    private boolean cachedSelHasW;
    private boolean cachedSelHasX;
    private boolean cachedSelHasG;
    private Object lastSelEvalEntity;
    private Object lastSelEvalPack;
    private boolean lastSelEvalSelected;
    private boolean lastSelEvalGlued;
    private boolean lastSelEvalActive;
    private volatile boolean selectionDrawPassActive;
    private volatile Thread selectionDrawPassThread;

    EditOverlaySelectionElider(
            final EditSubtreeHandles handles, final Supplier<EditModelTopologyCache> latestCacheSupplier) {
        this.h = handles;
        this.latestCacheSupplier = latestCacheSupplier;
    }

    void clearCaches() {
        selectionDrawStates.clear();
        artMeshSelectionStates.clear();
        endSelectionDrawPass();
        resetSelMeshFrameCache();
    }

    private void beginSelectionDrawPass() {
        selectionDrawPassThread = Thread.currentThread();
        selectionDrawPassActive = true;
    }

    boolean isSelectionDrawPassActiveOnCurrentThread() {
        return selectionDrawPassActive && selectionDrawPassThread == Thread.currentThread();
    }

    private void endSelectionDrawPass() {
        selectionDrawPassActive = false;
        selectionDrawPassThread = null;
    }

    private void resetSelMeshFrameCache() {
        cachedSelMeshPack = null;
        cachedSelHide = false;
        cachedSelHover = null;
        cachedSelWSet = null;
        cachedSelXSet = null;
        cachedSelGGuids = Set.of();
        cachedSelHasHover = false;
        cachedSelHasW = false;
        cachedSelHasX = false;
        cachedSelHasG = false;
        lastSelEvalEntity = null;
        lastSelEvalPack = null;
        lastSelEvalSelected = false;
        lastSelEvalGlued = false;
        lastSelEvalActive = false;
    }

    /**
     * Entry gate for {@code updateSelectionDraw} ({@code J.D}/{@code K.D}/{@code K.E}).
     * Skips full-canvas selection entity scans when model geometry, selection, camera,
     * cursor, and view settings match the previous recorded pass.
     */
    boolean tryElideSelectionDraw(final Object viewHolder) {
        endSelectionDrawPass();
        if (viewHolder == null || !hasSelectionDrawHandles()) {
            return false;
        }
        SelectionDrawState state = null;
        try {
            state = selectionDrawStates.getOrCompute(viewHolder, SelectionDrawState::new);
            state.clearPending();
            if (!populateSelectionContext(viewHolder, state)) {
                state.valid = false;
                state.clearPending();
                return false;
            }
            final WeakReference<Object>[] volatileRefs = state.volatileEntityRefs;
            if (state.valid
                    && matchesWeakRef(state.lastActionPackRef, state.pendingActionPack)
                    && matchesWeakRef(state.lastModelRef, state.pendingModel)
                    && state.lastSig == state.pendingSig
                    && volatileRefs != null
                    && allReferentsAlive(volatileRefs)) {
                final Object sceneGraph = state.pendingSceneGraph;
                boolean allReplayed = true;
                for (final WeakReference<Object> entityRef : volatileRefs) {
                    final Object entity = entityRef.get();
                    if (entity == null) {
                        allReplayed = false;
                        break;
                    }
                    h.sceneGraphSetVolatile.invokeExact(sceneGraph, entity);
                }
                if (allReplayed) {
                    state.clearPending();
                    selectionDrawElisions.increment();
                    return true;
                }
            }
            state.valid = false;
            state.capturePreWillRender(h.sceneGraphWillRenderField.get(state.pendingSceneGraph));
            state.preImmediateSig = snapshotImmediateDrawer(state.pendingImmediateDrawer);
            state.preImmediateKnown = state.preImmediateSig != IMMEDIATE_SIG_UNKNOWN;
            state.pendingRecord = true;
            beginSelectionDrawPass();
            resetSelMeshFrameCache();
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (state != null) {
                state.clearPending();
            }
            return false;
        }
    }

    /** Records volatile selection draw entities emitted by a native {@code updateSelectionDraw} pass. */
    void recordSelectionDraw(final Object viewHolder) {
        if (viewHolder == null || !hasSelectionDrawHandles()) {
            endSelectionDrawPass();
            return;
        }
        try {
            final SelectionDrawState state = selectionDrawStates.get(viewHolder);
            if (state == null || !state.pendingRecord || state.pendingSceneGraph == null) {
                return;
            }
            final Object sceneGraph = state.pendingSceneGraph;
            final Object immediateDrawer = state.pendingImmediateDrawer;
            final boolean preImmediateKnown = state.preImmediateKnown;
            final long preImmediateSig = state.preImmediateSig;
            state.pendingRecord = false;
            state.pendingSceneGraph = null;
            state.pendingImmediateDrawer = null;
            state.preImmediateKnown = false;
            final long postImmediateSig = snapshotImmediateDrawer(immediateDrawer);
            final boolean emittedImmediateDraws = immediateDrawer != null
                    && (!preImmediateKnown
                            || postImmediateSig == IMMEDIATE_SIG_UNKNOWN
                            || postImmediateSig != preImmediateSig);
            if (emittedImmediateDraws) {
                // Immediate-mode pools clear every frame, so replay via setVolatile would drop them.
                state.invalidatePending();
            } else {
                state.recordAddedVolatiles(h.sceneGraphWillRenderField.get(sceneGraph));
            }
            state.pendingModel = null;
            state.pendingActionPack = null;
            selectionDrawUpdates.increment();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        } finally {
            endSelectionDrawPass();
            resetSelMeshFrameCache();
        }
    }

    /**
     * Lazy creation gate for {@code new DrawEntity_ArtMesh_Selection(artMesh)} when the overlay is inactive.
     * Returns {@code true} only when all active-overlay predicates are off.
     */
    boolean canElideArtMeshSelectionCreate(
            final Object artMesh, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (isSelected || isGlued || artMesh == null || actionPack == null || h.meshSourceGetSelection == null) {
            return false;
        }
        try {
            if (isArtMeshOverlayActiveByMesh(artMesh, actionPack, false, false)) {
                return false;
            }
            selectionMeshCreateElisions.increment();
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Per-mesh elision gate for {@code DrawEntity_ArtMesh_Selection.update} during active drag frames.
     * Skips rebuilding unchanged inactive ArtMesh selection entities when all overlay flags remain off.
     */
    boolean tryElideArtMeshSelectionUpdate(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (drawEntity == null
                || actionPack == null
                || h.artMeshSelectionDrawGetMesh == null
                || h.meshSourceGetSelection == null) {
            return false;
        }
        try {
            final boolean active = isArtMeshOverlayActiveForEntity(drawEntity, actionPack, isSelected, isGlued);
            recordLastSelEval(drawEntity, actionPack, isSelected, isGlued, active);
            final ArtMeshSelectionState state =
                    artMeshSelectionStates.getOrCompute(drawEntity, ArtMeshSelectionState::new);
            if (!state.initialized) {
                state.initialized = true;
                state.cleanlyDisabled = !active;
                return false;
            }
            if (!active && state.cleanlyDisabled) {
                selectionMeshElisions.increment();
                return true;
            }
            state.cleanlyDisabled = !active;
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Volatile-registration gate for {@code DrawEntity_ArtMesh_Selection} strictly using inactive-overlay predicates.
     * Never checks {@code !entity.getEnabled()}, because {@code preRender()} disables volatile entities before {@code K.E()}.
     */
    boolean shouldElideArtMeshSetVolatile(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued) {
        if (isSelected
                || isGlued
                || drawEntity == null
                || actionPack == null
                || h.artMeshSelectionDrawGetMesh == null
                || h.meshSourceGetSelection == null) {
            return false;
        }
        try {
            final boolean active;
            if (lastSelEvalEntity == drawEntity
                    && lastSelEvalPack == actionPack
                    && !lastSelEvalSelected
                    && !lastSelEvalGlued) {
                active = lastSelEvalActive;
            } else {
                active = isArtMeshOverlayActiveForEntity(drawEntity, actionPack, false, false);
            }
            if (!active) {
                selectionSetVolatileElisions.increment();
                return true;
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void recordLastSelEval(
            final Object drawEntity,
            final Object actionPack,
            final boolean isSelected,
            final boolean isGlued,
            final boolean active) {
        lastSelEvalEntity = drawEntity;
        lastSelEvalPack = actionPack;
        lastSelEvalSelected = isSelected;
        lastSelEvalGlued = isGlued;
        lastSelEvalActive = active;
    }

    private boolean isArtMeshOverlayActiveForEntity(
            final Object drawEntity, final Object actionPack, final boolean isSelected, final boolean isGlued)
            throws Throwable {
        if (cachedSelMeshPack != actionPack) {
            refreshSelMeshFrameCache(actionPack);
        }
        if (cachedSelHide) {
            return false;
        }
        if (isSelected || isGlued) {
            return true;
        }
        if (!cachedSelHasHover && !cachedSelHasW && !cachedSelHasX && !cachedSelHasG) {
            return false;
        }
        final Object mesh = (Object) h.artMeshSelectionDrawGetMesh.invokeExact(drawEntity);
        return mesh == null || isMeshMatchedByOverlaySets(mesh);
    }

    private boolean isArtMeshOverlayActiveByMesh(
            final Object mesh, final Object actionPack, final boolean isSelected, final boolean isGlued)
            throws Throwable {
        if (cachedSelMeshPack != actionPack) {
            refreshSelMeshFrameCache(actionPack);
        }
        if (cachedSelHide) {
            return false;
        }
        if (isSelected || isGlued) {
            return true;
        }
        if (!cachedSelHasHover && !cachedSelHasW && !cachedSelHasX && !cachedSelHasG) {
            return false;
        }
        return isMeshMatchedByOverlaySets(mesh);
    }

    private boolean isMeshMatchedByOverlaySets(final Object mesh) throws Throwable {
        if (cachedSelHasHover) {
            final Object src = h.acc.meshGetSource(mesh);
            final Object selection = src == null ? null : (Object) h.meshSourceGetSelection.invokeExact(src);
            if (cachedSelHover.equals(selection)) {
                return true;
            }
        }
        if (cachedSelHasW || cachedSelHasX) {
            final Object guid = h.acc.meshGetGuid(mesh);
            if (guid != null
                    && ((cachedSelHasW && cachedSelWSet.contains(guid))
                            || (cachedSelHasX && cachedSelXSet.contains(guid)))) {
                return true;
            }
        }
        if (cachedSelHasG) {
            final Object targetGuid = h.acc.meshGetTargetGuid(mesh);
            return targetGuid != null && cachedSelGGuids.contains(targetGuid);
        }
        return false;
    }

    private void refreshSelMeshFrameCache(final Object actionPack) throws Throwable {
        if (cachedSelMeshPack == actionPack) {
            return;
        }
        final Object canvasSetting = (Object) h.appSettingGetCanvas.invokeExact(h.appSettingInstance());
        cachedSelHide = (boolean) h.canvasSettingGetHideSelected.invokeExact(canvasSetting);
        final Object editMode = (Object) h.actionPackGetEditMode.invokeExact(actionPack);
        final Object selector = editMode == null ? null : (Object) h.editModeMainGetSelector.invokeExact(editMode);
        cachedSelHover = selector == null ? null : (Object) h.selectorGetHoveringObject.invokeExact(selector);
        cachedSelWSet = h.actionPackGetW == null ? null : (Set<?>) (Object) h.actionPackGetW.invokeExact(actionPack);
        cachedSelXSet =
                h.actionPackGetXSet == null ? null : (Set<?>) (Object) h.actionPackGetXSet.invokeExact(actionPack);
        final Object devSetting = (Object) h.appSettingGetDev.invokeExact(h.appSettingInstance());
        final boolean showChildUnderWarp = (boolean) h.devSettingGetShowChildUnderWarp.invokeExact(devSetting)
                && (boolean) h.warpOIsCtrlChildMode.invokeExact(h.warpOInstance.get());
        final Object gRaw = showChildUnderWarp ? (Object) h.actionPackGetG.invokeExact(actionPack) : null;
        if (gRaw instanceof List<?> gList && !gList.isEmpty()) {
            final Set<Object> guids = new HashSet<>(gList.size());
            for (final Object gd : gList) {
                final Object g = h.acc.deformerGetGuid(gd);
                if (g != null) {
                    guids.add(g);
                }
            }
            cachedSelGGuids = guids;
        } else {
            cachedSelGGuids = Set.of();
        }
        cachedSelHasHover = cachedSelHover != null
                && (h.artMeshSelectionClass == null || h.artMeshSelectionClass.isInstance(cachedSelHover));
        cachedSelHasW = cachedSelWSet != null && !cachedSelWSet.isEmpty();
        cachedSelHasX = cachedSelXSet != null && !cachedSelXSet.isEmpty();
        cachedSelHasG = !cachedSelGGuids.isEmpty();
        cachedSelMeshPack = actionPack;
    }

    private boolean hasSelectionDrawHandles() {
        return h.overlayViewGetModelingView != null
                && h.overlayViewGetCompletePack != null
                && h.overlayViewGetModel != null
                && h.completePackGetCurrentViewContext != null
                && h.modelingViewGetDevelopSetting != null
                && h.developSettingGetC != null
                && h.modelingViewGetAppearanceSetting != null
                && h.appearanceSettingGetA != null
                && h.modelingViewIsDrawableLocked != null
                && h.modelingViewIsDrawableEditable != null
                && h.modelingViewIsBoundingBoxVisible != null
                && h.modelingViewIsGridVisible != null
                && h.modelingViewIsControllerVisible != null
                && h.sceneGraphWillRenderField != null
                && (h.actionPackGetQ != null || h.actionPackGetS != null);
    }

    private boolean populateSelectionContext(final Object viewHolder, final SelectionDrawState state) throws Throwable {
        final Object modelingView = (Object) h.overlayViewGetModelingView.invokeExact(viewHolder);
        final Object completePack = (Object) h.overlayViewGetCompletePack.invokeExact(viewHolder);
        final Object model = (Object) h.overlayViewGetModel.invokeExact(viewHolder);
        if (modelingView == null || completePack == null || model == null) {
            return false;
        }
        if (h.formAnimViewClass != null && h.formAnimViewClass.isInstance(modelingView)) {
            return false;
        }
        final Object devSetting = (Object) h.modelingViewGetDevelopSetting.invokeExact(modelingView);
        if (devSetting == null || !(boolean) h.developSettingGetC.invokeExact(devSetting)) {
            return false;
        }
        final Object appSettingView = (Object) h.modelingViewGetAppearanceSetting.invokeExact(modelingView);
        if (appSettingView == null || !(boolean) h.appearanceSettingGetA.invokeExact(appSettingView)) {
            return false;
        }
        final Object actionPack = (Object) h.modelingViewGetLastActionPack.invokeExact(modelingView);
        if (actionPack == null || !h.actionPackClass.isInstance(actionPack)) {
            return false;
        }
        final Object editMode = (Object) h.actionPackGetEditMode.invokeExact(actionPack);
        if (editMode == null || !h.editModeMainClass.isInstance(editMode)) {
            return false;
        }
        final Object selector = (Object) h.editModeMainGetSelector.invokeExact(editMode);
        if (selector == null) {
            return false;
        }
        final Object sceneGraph = (Object) h.modelingViewGetSceneGraph.invokeExact(modelingView);
        if (sceneGraph == null) {
            return false;
        }
        Object immediateDrawer = null;
        if (h.modelingViewGetRenderSystem != null) {
            final Object renderSystem = (Object) h.modelingViewGetRenderSystem.invokeExact(modelingView);
            if (renderSystem != null) {
                if (h.renderSystemGetImmediateDrawer == null
                        || h.immediateDrawerPoolsField == null
                        || h.immediatePoolActiveMapField == null) {
                    return false;
                }
                immediateDrawer = (Object) h.renderSystemGetImmediateDrawer.invokeExact(renderSystem);
            }
        }

        final Object paramSet = h.acc.modelGetParameterSet(model);
        long sig = h.acc.modelGetLastUpdatedTime(model);
        sig = sig * HASH_PRIME + (paramSet == null ? 0 : h.acc.paramSetGetUpdateVersion(paramSet));
        final EditModelTopologyCache subtreeCache = latestCacheSupplier.get();
        sig = sig * HASH_PRIME + (subtreeCache == null ? 0L : subtreeCache.nextEpoch);
        sig = sig * HASH_PRIME
                + ((Object) h.completePackGetCurrentViewContext.invokeExact(completePack) == modelingView
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.modelingViewIsDrawableLocked.invokeExact(modelingView)
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.modelingViewIsDrawableEditable.invokeExact(modelingView)
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.modelingViewIsDeformerVisible.invokeExact(modelingView)
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.modelingViewIsBoundingBoxVisible.invokeExact(modelingView)
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.modelingViewIsGridVisible.invokeExact(modelingView) ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.modelingViewIsControllerVisible.invokeExact(modelingView)
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);

        final Object canvasSetting = (Object) h.appSettingGetCanvas.invokeExact(h.appSettingInstance());
        sig = sig * HASH_PRIME
                + ((boolean) h.canvasSettingGetHideSelected.invokeExact(canvasSetting)
                        ? BOOL_TRUE_HASH
                        : BOOL_FALSE_HASH);
        if (h.canvasSettingGetShowPopupHovering != null) {
            sig = sig * HASH_PRIME
                    + ((boolean) h.canvasSettingGetShowPopupHovering.invokeExact(canvasSetting)
                            ? BOOL_TRUE_HASH
                            : BOOL_FALSE_HASH);
        }
        final Object rotSetting = (Object) h.deformerSettingGetRotDeformer.invokeExact(
                (Object) h.appSettingGetDeformer.invokeExact(h.appSettingInstance()));
        sig = sig * HASH_PRIME + System.identityHashCode((Object) h.rotSettingGetMode.invokeExact(rotSetting));
        final Object artMeshSetting = h.appArtMeshInstance();
        if (artMeshSetting != null && h.artMeshSettingGetShowPoint != null) {
            sig = sig * HASH_PRIME
                    + ((boolean) h.artMeshSettingGetShowPoint.invokeExact(artMeshSetting)
                            ? BOOL_TRUE_HASH
                            : BOOL_FALSE_HASH);
        }

        sig = sig * HASH_PRIME + System.identityHashCode(selector);
        sig = sig * HASH_PRIME + System.identityHashCode((Object) h.viewGetEditMode.invokeExact(modelingView));
        final Object hovering = (Object) h.selectorGetHoveringObject.invokeExact(selector);
        sig = sig * HASH_PRIME + System.identityHashCode(hovering);
        sig = sig * HASH_PRIME + (int) h.selectorGetSelectedCount.invokeExact(selector);
        sig = sig * HASH_PRIME + listIdentityHash((Object) h.selectorGetSelectedObjects.invokeExact(selector));
        if (!h.actionPackQIsAbstract && h.actionPackGetQ != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(h, actionPack, h.actionPackLazyEField, h.actionPackGetQ);
        }
        if (h.actionPackGetS != null) {
            final HostHandles.HostField sLazy =
                    h.actionPackQIsAbstract ? h.actionPackLazyEField : h.actionPackLazyGField;
            sig = sig * HASH_PRIME + hashLazyActionList(h, actionPack, sLazy, h.actionPackGetS);
        }
        if (h.actionPackGetU != null) {
            final HostHandles.HostField uLazy =
                    h.actionPackQIsAbstract ? h.actionPackLazyGField : h.actionPackLazyIField;
            sig = sig * HASH_PRIME + hashLazyActionList(h, actionPack, uLazy, h.actionPackGetU);
        }
        sig = sig * HASH_PRIME + listIdentityHash((Object) h.actionPackGetF.invokeExact(actionPack));
        sig = sig * HASH_PRIME + listIdentityHash((Object) h.actionPackGetG.invokeExact(actionPack));
        if (h.actionPackGetDeformers != null) {
            sig = sig * HASH_PRIME + listIdentityHash((Object) h.actionPackGetDeformers.invokeExact(actionPack));
        }
        if (h.actionPackGetK != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(h, actionPack, h.actionPackLazyAField, h.actionPackGetK);
        }
        if (h.actionPackGetD != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(h, actionPack, h.actionPackLazyQField, h.actionPackGetD);
        }
        if (h.actionPackGetLList != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(h, actionPack, h.actionPackLazyBField, h.actionPackGetLList);
        }
        if (h.actionPackGetAm != null) {
            sig = sig * HASH_PRIME + System.identityHashCode((Object) h.actionPackGetAm.invokeExact(actionPack));
        }
        if (h.actionPackGetW != null) {
            final Object wObj = (Object) h.actionPackGetW.invokeExact(actionPack);
            sig = sig * HASH_PRIME + (wObj instanceof Set<?> s ? s.size() : 0);
        }
        if (h.actionPackGetXSet != null) {
            final Object xObj = (Object) h.actionPackGetXSet.invokeExact(actionPack);
            sig = sig * HASH_PRIME + (xObj instanceof Set<?> s ? s.size() : 0);
        }
        sig = sig * HASH_PRIME
                + ((boolean) h.actionPackGetL.invokeExact(actionPack) ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        sig = sig * HASH_PRIME
                + ((boolean) h.actionPackGetM.invokeExact(actionPack) ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        if (h.actionPackGetP != null) {
            sig = sig * HASH_PRIME
                    + ((boolean) h.actionPackGetP.invokeExact(actionPack) ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        }

        final Object camMgr = (Object) h.modelingViewGetCameraManager.invokeExact(modelingView);
        if (camMgr != null) {
            sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.cameraGetScale.invokeExact(camMgr));
            if (h.cameraGetWrapper != null && h.cameraWrapperGetLookAt != null && h.vec3GetX != null) {
                final Object wrapper = (Object) h.cameraGetWrapper.invokeExact(camMgr);
                final Object lookAt = wrapper == null ? null : (Object) h.cameraWrapperGetLookAt.invokeExact(wrapper);
                if (lookAt != null) {
                    sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.vec3GetX.invokeExact(lookAt));
                    sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.vec3GetY.invokeExact(lookAt));
                    sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.vec3GetZ.invokeExact(lookAt));
                }
            }
        }
        if (h.completePackGetMainViewPanel != null && h.glPanelGetWidth != null && h.glPanelGetHeight != null) {
            Object panel = null;
            try {
                panel = (Object) h.completePackGetMainViewPanel.invokeExact(completePack);
            } catch (final NullPointerException ignored) {
                // Early-init or headless contexts without an attached MainFrameCtrl return null panel.
            }
            if (panel != null) {
                sig = sig * HASH_PRIME + (int) h.glPanelGetWidth.invokeExact(panel);
                sig = sig * HASH_PRIME + (int) h.glPanelGetHeight.invokeExact(panel);
            }
        }
        if (h.utilBInstance.get() != null && h.utilBGetMousePos != null && h.pointGetX != null && h.pointGetY != null) {
            Object pt = null;
            try {
                pt = (Object) h.utilBGetMousePos.invokeExact(h.utilBInstance.get());
            } catch (final java.awt.HeadlessException | NullPointerException ignored) {
                // Headless JVMs or uninitialized pointer state skip pointer hash.
            }
            if (pt != null) {
                sig = sig * HASH_PRIME + (int) h.pointGetX.invokeExact(pt);
                sig = sig * HASH_PRIME + (int) h.pointGetY.invokeExact(pt);
            }
        }
        state.pendingModel = model;
        state.pendingActionPack = actionPack;
        state.pendingSceneGraph = sceneGraph;
        state.pendingImmediateDrawer = immediateDrawer;
        state.pendingSig = sig;
        return true;
    }

    /** Captures a signature of active immediate-mode pools to detect per-frame draws cleared after render. */
    private long snapshotImmediateDrawer(final Object immediateDrawer) throws Throwable {
        if (immediateDrawer == null) {
            return 0L;
        }
        final Object poolsObj = h.immediateDrawerPoolsField.get(immediateDrawer);
        if (!(poolsObj instanceof List<?> pools)) {
            return IMMEDIATE_SIG_UNKNOWN;
        }
        long sig = pools.size();
        for (int i = 0; i < pools.size(); i++) {
            final Object pool = pools.get(i);
            if (pool == null) {
                continue;
            }
            final Object activeMapObj = h.immediatePoolActiveMapField.get(pool);
            if (!(activeMapObj instanceof java.util.Map<?, ?> activeMap)) {
                return IMMEDIATE_SIG_UNKNOWN;
            }
            sig = sig * HASH_PRIME + activeMap.size();
            if (activeMap.isEmpty()) {
                continue;
            }
            for (final Object drawer : activeMap.values()) {
                if (drawer == null) {
                    continue;
                }
                sig = sig * HASH_PRIME + System.identityHashCode(drawer);
                sig = sig * HASH_PRIME + readImmediateDrawerCount(drawer);
            }
        }
        return sig == IMMEDIATE_SIG_UNKNOWN ? IMMEDIATE_SIG_COLLISION_FALLBACK : sig;
    }

    private int readImmediateDrawerCount(final Object drawer) throws Throwable {
        if (h.immediateItemGetEntity == null) {
            return 0;
        }
        final Object entity = (Object) h.immediateItemGetEntity.invokeExact(drawer);
        if (entity == null) {
            return 0;
        }
        if (h.simpleLinesEntityClass != null
                && h.simpleLinesEntityClass.isInstance(entity)
                && h.simpleLinesGetLineRenderer != null
                && h.lineRendererGetLinePointCount != null) {
            final Object renderer = (Object) h.simpleLinesGetLineRenderer.invokeExact(entity);
            return renderer == null ? 0 : (int) h.lineRendererGetLinePointCount.invokeExact(renderer);
        }
        if (h.simplePointsEntityClass != null
                && h.simplePointsEntityClass.isInstance(entity)
                && h.simplePointsGetPointRenderer != null
                && h.pointRendererGetPointCount != null) {
            final Object renderer = (Object) h.simplePointsGetPointRenderer.invokeExact(entity);
            return renderer == null ? 0 : (int) h.pointRendererGetPointCount.invokeExact(renderer);
        }
        if (h.simpleMeshEntityClass != null
                && h.simpleMeshEntityClass.isInstance(entity)
                && h.simpleMeshGetContainer != null
                && h.meshBaseGetIndexCount != null) {
            final Object container = (Object) h.simpleMeshGetContainer.invokeExact(entity);
            final Object mesh = container == null ? null : (Object) h.meshContainerGetMesh.invokeExact(container);
            return mesh == null ? 0 : (int) h.meshBaseGetIndexCount.invokeExact(mesh);
        }
        return (boolean) h.entityGetEnabled.invokeExact(entity) ? 1 : 0;
    }

    static long hashLazyActionList(
            final EditSubtreeHandles h,
            final Object actionPack,
            final HostHandles.HostField lazyField,
            final java.lang.invoke.MethodHandle getter)
            throws Throwable {
        if (lazyField != null && h.kotlinLazyClass != null && h.lazyIsInitialized != null) {
            final Object lazyObj = lazyField.get(actionPack);
            if (lazyObj != null
                    && h.kotlinLazyClass.isInstance(lazyObj)
                    && !(boolean) h.lazyIsInitialized.invokeExact(lazyObj)) {
                return UNINIT_LAZY_HASH;
            }
        }
        return listIdentityHash((Object) getter.invokeExact(actionPack));
    }

    static Set<Object> extractTargetGuids(final EditSubtreeHandles h, final Object rawList) throws Throwable {
        if (!(rawList instanceof List<?> list) || list.isEmpty()) {
            return Set.of();
        }
        final Set<Object> guids = new HashSet<>(list.size());
        for (final Object controllable : list) {
            if (controllable == null) {
                continue;
            }
            final Object ctrlSrc = (Object) h.controllableGetSource.invokeExact(controllable);
            final Object targetGuid =
                    ctrlSrc == null ? null : (Object) h.controllableSourceGetTargetGuid.invokeExact(ctrlSrc);
            if (targetGuid != null) {
                guids.add(targetGuid);
            }
        }
        return guids;
    }

    private static long listIdentityHash(final Object raw) {
        return TopologyAndElisionSupport.listIdentityHash(raw);
    }

    private static <T> T deref(final WeakReference<T> ref) {
        return TopologyAndElisionSupport.deref(ref);
    }

    private static <T> WeakReference<T> updateWeakRef(final WeakReference<T> existing, final T target) {
        return TopologyAndElisionSupport.updateWeakRef(existing, target);
    }

    private static boolean matchesWeakRef(final WeakReference<?> ref, final Object current) {
        return TopologyAndElisionSupport.matchesWeakRef(ref, current);
    }

    private static boolean allReferentsAlive(final WeakReference<Object>[] refs) {
        return TopologyAndElisionSupport.allReferentsAlive(refs);
    }

    /** Internal type {@code SelectionDrawState}. */
    public static final class SelectionDrawState extends TopologyAndElisionSupport.SelectionDrawState {}

    private static final class ArtMeshSelectionState {
        boolean initialized;
        boolean cleanlyDisabled;
    }
}

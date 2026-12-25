package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Unchanged-deformer overlay elision coordinator for Cubism {@code K$b.a} (5.1+) and {@code J.E/F} (5.0.x).
 *
 * <p>Skips {@code draw.update(actionPack, selected)} and child-entity scans on clean, unselected
 * deformers whose geometry epoch and global overlay state match the previous pass, while still
 * keeping {@code setEnabled} and {@code GSceneGraph.setVolatile} synchronized every frame.</p>
 */
final class EditOverlayElisionCoordinator {

    private static final long HASH_PRIME = 31L;
    private static final long BOOL_TRUE_HASH = 1231L;
    private static final long BOOL_FALSE_HASH = 1237L;
    private static final long NULL_SENTINEL_HASH = 17L;
    private static final long UNINIT_LAZY_HASH = -19937L;
    private static final long IMMEDIATE_SIG_UNKNOWN = Long.MIN_VALUE;
    private static final long IMMEDIATE_SIG_COLLISION_FALLBACK = 1L;
    private static final String SELECTION_DRAW_KEY = WarpDeformEditTarget.SELECTION_DRAW_KEY;

    private final EditSubtreeHandles h;
    private final Supplier<EditModelTopologyCache> latestCacheSupplier;
    private final Runnable fullArrayHashRecorder;
    final WeakIdentityMap<Object, OverlayEntry> entries = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, SelectionDrawState> selectionDrawStates = new WeakIdentityMap<>();
    final WeakIdentityMap<Object, ArtMeshSelectionState> artMeshSelectionStates = new WeakIdentityMap<>();

    final LongAdder overlayElisions = new LongAdder();
    final LongAdder overlayUpdates = new LongAdder();
    final LongAdder selectionDrawElisions = new LongAdder();
    final LongAdder selectionDrawUpdates = new LongAdder();
    final LongAdder selectionMeshElisions = new LongAdder();
    final LongAdder selectionMeshCreateElisions = new LongAdder();
    final LongAdder selectionSetVolatileElisions = new LongAdder();

    private long cachedGlobalActionHash = Long.MIN_VALUE;
    private boolean cachedGlobalValid;
    private Set<Object> cachedRGuids = Set.of();
    private Set<Object> cachedFDeformers = Set.of();
    private Set<Object> cachedGDeformers = Set.of();
    private Set<Object> cachedGDeformerGuids = Set.of();
    private long legacyLastGlobalSig = Long.MIN_VALUE;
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
    private Object memoActionPack;
    private Object memoEditMode;
    private boolean memoHideSelected;
    private boolean memoIsDeformerVisible;
    private Object memoRotMode;
    private long memoActionSig;
    private long memoNonActionSig;
    private FrameGlobalState memoFrameGlobalState;
    private volatile boolean selectionDrawPassActive;
    private volatile Thread selectionDrawPassThread;
    private Thread pendingOverlayThread;
    private Object pendingOverlayDeformer;
    private Object pendingOverlayActionPack;
    private boolean pendingOverlayHideSelected;
    private boolean pendingOverlayIsDeformerVisible;
    private Object pendingOverlayRotMode;
    private FrameGlobalState pendingOverlayFrame;

    EditOverlayElisionCoordinator(final EditSubtreeHandles handles, final EditSubtreeCoordinator subtreeCoordinator) {
        this(
                handles,
                subtreeCoordinator == null ? () -> null : subtreeCoordinator::latestCacheSnapshot,
                subtreeCoordinator == null ? () -> {} : subtreeCoordinator.fullArrayHashes::increment);
    }

    EditOverlayElisionCoordinator(
            final EditSubtreeHandles handles,
            final Supplier<EditModelTopologyCache> latestCacheSupplier,
            final Runnable fullArrayHashRecorder) {
        this.h = handles;
        this.latestCacheSupplier = latestCacheSupplier;
        this.fullArrayHashRecorder = fullArrayHashRecorder;
    }

    void clearCaches() {
        entries.clear();
        selectionDrawStates.clear();
        artMeshSelectionStates.clear();
        cachedGlobalValid = false;
        cachedGlobalActionHash = Long.MIN_VALUE;
        legacyLastGlobalSig = Long.MIN_VALUE;
        cachedRGuids = Set.of();
        cachedFDeformers = Set.of();
        cachedGDeformers = Set.of();
        cachedGDeformerGuids = Set.of();
        endSelectionDrawPass();
        resetSelMeshFrameCache();
    }

    private void beginSelectionDrawPass() {
        invalidateFrameGlobalMemo();
        clearPendingOverlayFrame();
        selectionDrawPassThread = Thread.currentThread();
        selectionDrawPassActive = true;
    }

    private void endSelectionDrawPass() {
        selectionDrawPassActive = false;
        selectionDrawPassThread = null;
        invalidateFrameGlobalMemo();
        clearPendingOverlayFrame();
    }

    private void invalidateFrameGlobalMemo() {
        memoActionPack = null;
        memoEditMode = null;
        memoRotMode = null;
        memoFrameGlobalState = null;
    }

    private void clearPendingOverlayFrame() {
        pendingOverlayThread = null;
        pendingOverlayDeformer = null;
        pendingOverlayActionPack = null;
        pendingOverlayHideSelected = false;
        pendingOverlayIsDeformerVisible = false;
        pendingOverlayRotMode = null;
        pendingOverlayFrame = null;
    }

    private void stashPendingOverlayFrame(
            final Object deformer,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack,
            final FrameGlobalState frame) {
        pendingOverlayThread = Thread.currentThread();
        pendingOverlayDeformer = deformer;
        pendingOverlayActionPack = actionPack;
        pendingOverlayHideSelected = hideSelected;
        pendingOverlayIsDeformerVisible = isDeformerVisible;
        pendingOverlayRotMode = rotMode;
        pendingOverlayFrame = frame;
    }

    private FrameGlobalState consumePendingOverlayFrame(
            final Object deformer,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack) {
        final FrameGlobalState frame = pendingOverlayFrame;
        final boolean matched = frame != null
                && pendingOverlayThread == Thread.currentThread()
                && pendingOverlayDeformer == deformer
                && pendingOverlayActionPack == actionPack
                && pendingOverlayHideSelected == hideSelected
                && pendingOverlayIsDeformerVisible == isDeformerVisible
                && pendingOverlayRotMode == rotMode;
        clearPendingOverlayFrame();
        return matched ? frame : null;
    }

    private void resetSelMeshFrameCache() {
        cachedSelMeshPack = null;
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
     * Entry gate for Cubism 5.1+ {@code K$b.a}. Returns {@code true} when overlay work for
     * {@code deformer} is safely elided (with {@code setEnabled} and {@code setVolatile} synced).
     */
    boolean tryElideOverlay(
            final Object deformer,
            final Object sceneGraph,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack) {
        clearPendingOverlayFrame();
        if (deformer == null
                || sceneGraph == null
                || rotMode == null
                || actionPack == null
                || !h.actionPackClass.isInstance(actionPack)) {
            return false;
        }
        try {
            final Object editMode = (Object) h.actionPackGetEditMode.invokeExact(actionPack);
            if (editMode == null) {
                return false;
            }
            final FrameGlobalState frame =
                    captureFrameGlobal(actionPack, editMode, hideSelected, isDeformerVisible, rotMode);
            if (frame == null) {
                return false;
            }
            if (tryElideOverlayWithFrame(deformer, sceneGraph, hideSelected, isDeformerVisible, rotMode, frame)) {
                return true;
            }
            stashPendingOverlayFrame(deformer, hideSelected, isDeformerVisible, rotMode, actionPack, frame);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            clearPendingOverlayFrame();
            return false;
        }
    }

    private boolean tryElideOverlayWithFrame(
            final Object deformer,
            final Object sceneGraph,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final FrameGlobalState frame)
            throws Throwable {
        final OverlayEntry entry = entries.get(deformer);
        if (entry == null || entry.lastGlobalSig != frame.globalSig) {
            return false;
        }
        final Object src = (Object) h.deformerGetSource.invokeExact(deformer);
        if (src == null) {
            return false;
        }
        final boolean visInHier = (boolean) h.sourceIsVisibleHierarchy.invokeExact(src);
        final boolean showOverlay = visInHier && !hideSelected;
        if (showOverlay != entry.lastShowOverlay) {
            return false;
        }

        if (!showOverlay) {
            syncEntityEnabled(deformer, isDeformerVisible);
            overlayElisions.increment();
            return true;
        }

        final Object primaryDraw = deref(entry.primaryDrawRef);
        if (primaryDraw == null || (Object) h.entityGetParent.invokeExact(primaryDraw) != deformer) {
            return false;
        }
        final boolean isWarp = h.warpDeformerClass.isInstance(deformer);
        final boolean isRot = !isWarp && h.rotDeformerClass.isInstance(deformer);
        if (!isWarp && !isRot) {
            return false;
        }
        final boolean useBone = isRot && resolveUseBoneUi(src, rotMode);
        if (useBone != entry.lastUseBone || !matchesDrawType(primaryDraw, isWarp, useBone)) {
            return false;
        }
        if (isDeformerAffectedOrSelected(deformer, src, frame)) {
            return false;
        }
        if (!matchesDeformerGeometry(deformer, isWarp, entry)) {
            return false;
        }

        syncEntityEnabled(deformer, isDeformerVisible);
        syncEntityEnabled(primaryDraw, isDeformerVisible);
        h.sceneGraphSetVolatile.invokeExact(sceneGraph, primaryDraw);
        overlayElisions.increment();
        return true;
    }

    /** Records updated overlay metadata on normal return of {@code K$b.a}. */
    void recordUpdatedOverlay(
            final Object deformer,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode,
            final Object actionPack) {
        final FrameGlobalState stashedFrame =
                consumePendingOverlayFrame(deformer, hideSelected, isDeformerVisible, rotMode, actionPack);
        if (deformer == null || rotMode == null || actionPack == null || !h.actionPackClass.isInstance(actionPack)) {
            return;
        }
        try {
            final FrameGlobalState frame;
            if (stashedFrame != null) {
                frame = stashedFrame;
            } else {
                final Object editMode = (Object) h.actionPackGetEditMode.invokeExact(actionPack);
                if (editMode == null) {
                    return;
                }
                frame = captureFrameGlobal(actionPack, editMode, hideSelected, isDeformerVisible, rotMode);
                if (frame == null) {
                    return;
                }
            }
            final Object src = (Object) h.deformerGetSource.invokeExact(deformer);
            if (src == null) {
                return;
            }
            final boolean showOverlay = (boolean) h.sourceIsVisibleHierarchy.invokeExact(src) && !hideSelected;
            final boolean isWarp = h.warpDeformerClass.isInstance(deformer);
            final boolean useBone =
                    !isWarp && h.rotDeformerClass.isInstance(deformer) && resolveUseBoneUi(src, rotMode);
            final Object draw = showOverlay ? findDrawEntity(deformer, isWarp, useBone) : null;
            if (showOverlay && draw == null) {
                return;
            }
            final OverlayEntry entry = entries.getOrCompute(deformer, OverlayEntry::new);
            recordEntryState(entry, deformer, isWarp, showOverlay, useBone, draw, frame.globalSig);
            overlayUpdates.increment();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Entry gate for Cubism 5.0.x {@code J.E}/{@code J.F}. Elides unchanged unselected deformers
     * and updates only dirty or selected deformers when every deformer already has a cached entity.
     */
    boolean tryElideLegacyOverlayLoop(final Object jView) {
        if (jView == null || !h.legacyOverlayModel) {
            return false;
        }
        try {
            final Object modelingView = (Object) h.jViewGetModelingView.invokeExact(jView);
            if (modelingView == null) {
                return false;
            }
            final Object actionPack = (Object) h.modelingViewGetLastActionPack.invokeExact(modelingView);
            if (actionPack == null || !h.actionPackClass.isInstance(actionPack)) {
                return false;
            }
            final Object editMode = (Object) h.actionPackGetEditMode.invokeExact(actionPack);
            if (editMode == null) {
                return false;
            }
            final Object deformersObj = (Object) h.actionPackGetDeformers.invokeExact(actionPack);
            if (!(deformersObj instanceof List<?> deformers)) {
                return false;
            }

            final Object canvasSetting = (Object) h.appSettingGetCanvas.invokeExact(h.appSettingInstance());
            final boolean hideSelected = (boolean) h.canvasSettingGetHideSelected.invokeExact(canvasSetting);
            final boolean isDeformerVisible = (boolean) h.modelingViewIsDeformerVisible.invokeExact(modelingView);
            final Object defSetting = (Object) h.appSettingGetDeformer.invokeExact(h.appSettingInstance());
            final Object rotSetting = (Object) h.deformerSettingGetRotDeformer.invokeExact(defSetting);
            final Object rotMode = (Object) h.rotSettingGetMode.invokeExact(rotSetting);
            final FrameGlobalState frame =
                    captureFrameGlobal(actionPack, editMode, hideSelected, isDeformerVisible, rotMode);
            if (frame == null || legacyLastGlobalSig != frame.globalSig) {
                return false;
            }
            final Object sceneGraph = (Object) h.modelingViewGetSceneGraph.invokeExact(modelingView);
            if (sceneGraph == null) {
                return false;
            }

            // Verify every deformer already has a valid cached entry matching its current mode & visibility.
            final int count = deformers.size();
            final OverlayEntry[] resolvedEntries = new OverlayEntry[count];
            final Object[] resolvedDraws = new Object[count];
            final boolean[] showFlags = new boolean[count];
            final boolean[] dirtyFlags = new boolean[count];
            for (int i = 0; i < count; i++) {
                final Object d = deformers.get(i);
                final OverlayEntry entry = entries.get(d);
                if (entry == null) {
                    return false;
                }
                final Object src = (Object) h.deformerGetSource.invokeExact(d);
                if (src == null) {
                    return false;
                }
                final boolean show = (boolean) h.sourceIsVisibleHierarchy.invokeExact(src) && !hideSelected;
                if (show != entry.lastShowOverlay) {
                    return false;
                }
                if (show) {
                    final Object primaryDraw = deref(entry.primaryDrawRef);
                    if (primaryDraw == null || (Object) h.entityGetParent.invokeExact(primaryDraw) != d) {
                        return false;
                    }
                    final boolean isWarp = h.warpDeformerClass.isInstance(d);
                    final boolean isRot = !isWarp && h.rotDeformerClass.isInstance(d);
                    if (!isWarp && !isRot) {
                        return false;
                    }
                    final boolean useBone = isRot && resolveUseBoneUi(src, rotMode);
                    if (useBone != entry.lastUseBone || !matchesDrawType(primaryDraw, isWarp, useBone)) {
                        return false;
                    }
                    resolvedDraws[i] = primaryDraw;
                    dirtyFlags[i] =
                            isDeformerAffectedOrSelected(d, src, frame) || !matchesDeformerGeometry(d, isWarp, entry);
                }
                resolvedEntries[i] = entry;
                showFlags[i] = show;
            }

            for (int i = 0; i < count; i++) {
                final Object d = deformers.get(i);
                final OverlayEntry entry = resolvedEntries[i];
                if (!showFlags[i]) {
                    overlayElisions.increment();
                    continue;
                }
                final Object primaryDraw = resolvedDraws[i];
                syncEntityEnabled(primaryDraw, true);
                if (!dirtyFlags[i]) {
                    h.sceneGraphSetVolatile.invokeExact(sceneGraph, primaryDraw);
                    overlayElisions.increment();
                    continue;
                }
                final Object guid = (Object) h.deformerGetGuid.invokeExact(d);
                final boolean isSelected =
                        guid != null && (boolean) h.selectorIsSelected.invokeExact(frame.selector, guid);
                final boolean isWarp = h.warpDeformerClass.isInstance(d);
                invokeLegacyDrawUpdate(primaryDraw, actionPack, isSelected, isWarp, entry.lastUseBone);
                h.sceneGraphSetVolatile.invokeExact(sceneGraph, primaryDraw);
                recordEntryState(entry, d, isWarp, true, entry.lastUseBone, primaryDraw, frame.globalSig);
                overlayUpdates.increment();
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /** Captures post-native overlay draw entities for Cubism 5.0.x {@code J.E}/{@code J.F}. */
    void recordLegacyOverlayLoop(final Object jView) {
        if (jView == null || !h.legacyOverlayModel) {
            return;
        }
        try {
            final Object modelingView = (Object) h.jViewGetModelingView.invokeExact(jView);
            if (modelingView == null) {
                return;
            }
            final Object actionPack = (Object) h.modelingViewGetLastActionPack.invokeExact(modelingView);
            if (actionPack == null || !h.actionPackClass.isInstance(actionPack)) {
                return;
            }
            final Object editMode = (Object) h.actionPackGetEditMode.invokeExact(actionPack);
            if (editMode == null) {
                return;
            }
            final Object deformersObj = (Object) h.actionPackGetDeformers.invokeExact(actionPack);
            if (!(deformersObj instanceof List<?> deformers)) {
                return;
            }
            final Object canvasSetting = (Object) h.appSettingGetCanvas.invokeExact(h.appSettingInstance());
            final boolean hideSelected = (boolean) h.canvasSettingGetHideSelected.invokeExact(canvasSetting);
            final boolean isDeformerVisible = (boolean) h.modelingViewIsDeformerVisible.invokeExact(modelingView);
            final Object defSetting = (Object) h.appSettingGetDeformer.invokeExact(h.appSettingInstance());
            final Object rotSetting = (Object) h.deformerSettingGetRotDeformer.invokeExact(defSetting);
            final Object rotMode = (Object) h.rotSettingGetMode.invokeExact(rotSetting);
            final FrameGlobalState frame =
                    captureFrameGlobal(actionPack, editMode, hideSelected, isDeformerVisible, rotMode);
            if (frame == null) {
                return;
            }
            legacyLastGlobalSig = frame.globalSig;
            for (final Object d : deformers) {
                final Object src = (Object) h.deformerGetSource.invokeExact(d);
                if (src == null) {
                    continue;
                }
                final boolean show = (boolean) h.sourceIsVisibleHierarchy.invokeExact(src) && !hideSelected;
                final boolean isWarp = h.warpDeformerClass.isInstance(d);
                final boolean useBone = !isWarp && h.rotDeformerClass.isInstance(d) && resolveUseBoneUi(src, rotMode);
                final Object draw = show ? findDrawEntity(d, isWarp, useBone) : null;
                final OverlayEntry entry = entries.getOrCompute(d, OverlayEntry::new);
                recordEntryState(entry, d, isWarp, show, useBone, draw, frame.globalSig);
                overlayUpdates.increment();
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private FrameGlobalState captureFrameGlobal(
            final Object actionPack,
            final Object editMode,
            final boolean hideSelected,
            final boolean isDeformerVisible,
            final Object rotMode)
            throws Throwable {
        if (selectionDrawPassActive
                && selectionDrawPassThread == Thread.currentThread()
                && memoFrameGlobalState != null
                && memoActionPack == actionPack
                && memoEditMode == editMode
                && memoHideSelected == hideSelected
                && memoIsDeformerVisible == isDeformerVisible
                && memoRotMode == rotMode) {
            return memoFrameGlobalState;
        }
        final Object selector = (Object) h.editModeMainGetSelector.invokeExact(editMode);
        if (selector == null) {
            return null;
        }
        final Object hovering = (Object) h.selectorGetHoveringObject.invokeExact(selector);
        final int selectedCount = (int) h.selectorGetSelectedCount.invokeExact(selector);
        final Object selObjRaw = (Object) h.selectorGetSelectedObjects.invokeExact(selector);
        final Object rRaw = (Object) h.actionPackGetSelected.invokeExact(actionPack);
        final Object fRaw = (Object) h.actionPackGetF.invokeExact(actionPack);
        final Object gRaw = (Object) h.actionPackGetG.invokeExact(actionPack);
        final boolean flagL = (boolean) h.actionPackGetL.invokeExact(actionPack);
        final boolean flagM = (boolean) h.actionPackGetM.invokeExact(actionPack);

        final Object devSetting = (Object) h.appSettingGetDev.invokeExact(h.appSettingInstance());
        final boolean showChildUnderWarp = (boolean) h.devSettingGetShowChildUnderWarp.invokeExact(devSetting)
                && (boolean) h.warpOIsCtrlChildMode.invokeExact(h.warpOInstance.get());

        final float cameraScale = resolveCameraScale();

        final long selHash = listIdentityHash(selObjRaw);
        final long rHash = listIdentityHash(rRaw);
        final long fHash = listIdentityHash(fRaw);
        final long gHash = listIdentityHash(gRaw);

        long actionSig = System.identityHashCode(selector);
        actionSig = actionSig * HASH_PRIME + System.identityHashCode(hovering);
        actionSig = actionSig * HASH_PRIME + selectedCount;
        actionSig = actionSig * HASH_PRIME + selHash;
        actionSig = actionSig * HASH_PRIME + rHash;
        actionSig = actionSig * HASH_PRIME + fHash;
        actionSig = actionSig * HASH_PRIME + gHash;
        actionSig = actionSig * HASH_PRIME + (flagL ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        actionSig = actionSig * HASH_PRIME + (flagM ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);

        long nonActionSig = hideSelected ? BOOL_TRUE_HASH : BOOL_FALSE_HASH;
        nonActionSig = nonActionSig * HASH_PRIME + (isDeformerVisible ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        nonActionSig = nonActionSig * HASH_PRIME + System.identityHashCode(rotMode);
        nonActionSig = nonActionSig * HASH_PRIME + (showChildUnderWarp ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
        nonActionSig = nonActionSig * HASH_PRIME + Float.floatToRawIntBits(cameraScale);

        if (memoFrameGlobalState != null
                && memoActionPack == actionPack
                && memoEditMode == editMode
                && memoHideSelected == hideSelected
                && memoIsDeformerVisible == isDeformerVisible
                && memoRotMode == rotMode
                && memoActionSig == actionSig
                && memoNonActionSig == nonActionSig) {
            return memoFrameGlobalState;
        }
        if (!cachedGlobalValid || cachedGlobalActionHash != actionSig) {
            cachedRGuids = extractTargetGuids(rRaw);
            cachedFDeformers = toIdentitySet(fRaw);
            cachedGDeformers = toIdentitySet(gRaw);
            cachedGDeformerGuids = extractDeformerGuids(gRaw);
            cachedGlobalActionHash = actionSig;
            cachedGlobalValid = true;
        }
        final long combined = actionSig * HASH_PRIME + nonActionSig;
        final FrameGlobalState built = new FrameGlobalState(
                combined, selector, cachedRGuids, cachedFDeformers, cachedGDeformers, cachedGDeformerGuids);
        memoActionPack = actionPack;
        memoEditMode = editMode;
        memoHideSelected = hideSelected;
        memoIsDeformerVisible = isDeformerVisible;
        memoRotMode = rotMode;
        memoActionSig = actionSig;
        memoNonActionSig = nonActionSig;
        memoFrameGlobalState = built;
        return built;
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
            sig = sig * HASH_PRIME + hashLazyActionList(actionPack, h.actionPackLazyEField, h.actionPackGetQ);
        }
        if (h.actionPackGetS != null) {
            final HostHandles.HostField sLazy =
                    h.actionPackQIsAbstract ? h.actionPackLazyEField : h.actionPackLazyGField;
            sig = sig * HASH_PRIME + hashLazyActionList(actionPack, sLazy, h.actionPackGetS);
        }
        if (h.actionPackGetU != null) {
            final HostHandles.HostField uLazy =
                    h.actionPackQIsAbstract ? h.actionPackLazyGField : h.actionPackLazyIField;
            sig = sig * HASH_PRIME + hashLazyActionList(actionPack, uLazy, h.actionPackGetU);
        }
        sig = sig * HASH_PRIME + listIdentityHash((Object) h.actionPackGetF.invokeExact(actionPack));
        sig = sig * HASH_PRIME + listIdentityHash((Object) h.actionPackGetG.invokeExact(actionPack));
        if (h.actionPackGetDeformers != null) {
            sig = sig * HASH_PRIME + listIdentityHash((Object) h.actionPackGetDeformers.invokeExact(actionPack));
        }
        if (h.actionPackGetK != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(actionPack, h.actionPackLazyAField, h.actionPackGetK);
        }
        if (h.actionPackGetD != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(actionPack, h.actionPackLazyQField, h.actionPackGetD);
        }
        if (h.actionPackGetLList != null) {
            sig = sig * HASH_PRIME + hashLazyActionList(actionPack, h.actionPackLazyBField, h.actionPackGetLList);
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

    private long hashLazyActionList(
            final Object actionPack, final HostHandles.HostField lazyField, final java.lang.invoke.MethodHandle getter)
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

    private float resolveCameraScale() throws Throwable {
        final EditModelTopologyCache recent = latestCacheSupplier.get();
        final Object viewCtx = recent == null ? null : recent.viewContext();
        if (viewCtx != null && h.modelingViewClass.isInstance(viewCtx)) {
            final Object camMgr = (Object) h.modelingViewGetCameraManager.invokeExact(viewCtx);
            if (camMgr != null) {
                return (float) h.cameraGetScale.invokeExact(camMgr);
            }
        }
        return 0.0f;
    }

    private boolean isDeformerAffectedOrSelected(final Object deformer, final Object src, final FrameGlobalState frame)
            throws Throwable {
        if (frame.fDeformers.contains(deformer) || frame.gDeformers.contains(deformer)) {
            return true;
        }
        final Object guid = (Object) h.deformerGetGuid.invokeExact(deformer);
        if (guid != null) {
            if ((boolean) h.selectorIsSelected.invokeExact(frame.selector, guid)) {
                return true;
            }
            if (frame.rGuids.contains(guid)) {
                return true;
            }
        }
        if (!frame.gDeformerGuids.isEmpty()) {
            final Object targetGuid = (Object) h.deformerGetTargetGuid.invokeExact(deformer);
            if (targetGuid != null && frame.gDeformerGuids.contains(targetGuid)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesDeformerGeometry(final Object deformer, final boolean isWarp, final OverlayEntry entry)
            throws Throwable {
        if ((boolean) h.deformerGetDirtyDeformedForm.invokeExact(deformer)) {
            return false;
        }
        final EditModelTopologyCache recent = latestCacheSupplier.get();
        if (recent != null && recent.validBaseline) {
            final Long epoch = recent.deformerEpochs.get(deformer);
            if (epoch != null) {
                if (!entry.lastEpochKnown || deref(entry.lastSubtreeCacheRef) != recent || entry.lastEpoch != epoch) {
                    return false;
                }
                if (!isWarp) {
                    final long geomSig = computeDeformerGeomSig(deformer, false);
                    return entry.lastGeomSigKnown && entry.lastGeomSig == geomSig;
                }
                final Object calcForm = (Object) h.deformerGetCalculatedForm.invokeExact(deformer);
                final Object defForm = (Object) h.deformerGetDeformedForm.invokeExact(deformer);
                final Object interpForm = (Object) h.deformerGetInterpolatedForm.invokeExact(deformer);
                final int interpEditVer = interpForm == null ? -1 : (int) h.formGetEditVersion.invokeExact(interpForm);
                final Object source = (Object) h.deformerGetSource.invokeExact(deformer);
                final int sourceUpdateVersion =
                        source == null ? -1 : (int) h.sourceGetUpdateVersion.invokeExact(source);
                return entry.lastGeomFormsKnown
                        && matchesWeakRef(entry.lastCalcFormRef, calcForm)
                        && matchesWeakRef(entry.lastDefFormRef, defForm)
                        && matchesWeakRef(entry.lastInterpFormRef, interpForm)
                        && entry.lastInterpEditVer == interpEditVer
                        && entry.lastSourceUpdateVersion == sourceUpdateVersion;
            }
        }
        final long geomSig = computeDeformerGeomSig(deformer, isWarp);
        return entry.lastGeomSigKnown && entry.lastGeomSig == geomSig;
    }

    private void recordEntryState(
            final OverlayEntry entry,
            final Object deformer,
            final boolean isWarp,
            final boolean showOverlay,
            final boolean useBone,
            final Object draw,
            final long globalSig)
            throws Throwable {
        entry.lastShowOverlay = showOverlay;
        entry.lastUseBone = useBone;
        entry.primaryDrawRef = updateWeakRef(entry.primaryDrawRef, draw);
        entry.lastGlobalSig = globalSig;

        final Object calcForm = (Object) h.deformerGetCalculatedForm.invokeExact(deformer);
        final Object defForm = (Object) h.deformerGetDeformedForm.invokeExact(deformer);
        final Object interpForm = (Object) h.deformerGetInterpolatedForm.invokeExact(deformer);
        entry.lastCalcFormRef = updateWeakRef(entry.lastCalcFormRef, calcForm);
        entry.lastDefFormRef = updateWeakRef(entry.lastDefFormRef, defForm);
        entry.lastInterpFormRef = updateWeakRef(entry.lastInterpFormRef, interpForm);
        entry.lastInterpEditVer = interpForm == null ? -1 : (int) h.formGetEditVersion.invokeExact(interpForm);
        final Object source = (Object) h.deformerGetSource.invokeExact(deformer);
        entry.lastSourceUpdateVersion = source == null ? -1 : (int) h.sourceGetUpdateVersion.invokeExact(source);
        entry.lastGeomFormsKnown = true;

        final EditModelTopologyCache recent = latestCacheSupplier.get();
        final Long epoch = recent != null && recent.validBaseline ? recent.deformerEpochs.get(deformer) : null;
        if (epoch != null) {
            entry.lastSubtreeCacheRef = updateWeakRef(entry.lastSubtreeCacheRef, recent);
            entry.lastEpoch = epoch;
            entry.lastEpochKnown = true;
            if (!isWarp) {
                entry.lastGeomSig = computeDeformerGeomSig(deformer, false);
                entry.lastGeomSigKnown = true;
            } else {
                // Skip float[] hashing on WarpDeformers when active subtree epochs cover this model frame.
                entry.lastGeomSigKnown = false;
            }
            return;
        }
        entry.lastSubtreeCacheRef = null;
        entry.lastEpochKnown = false;
        entry.lastGeomSig = computeDeformerGeomSig(deformer, isWarp);
        entry.lastGeomSigKnown = true;
    }

    private long computeDeformerGeomSig(final Object deformer, final boolean isWarp) throws Throwable {
        final Object calcForm = (Object) h.deformerGetCalculatedForm.invokeExact(deformer);
        final Object defForm = (Object) h.deformerGetDeformedForm.invokeExact(deformer);
        final Object interpForm = (Object) h.deformerGetInterpolatedForm.invokeExact(deformer);
        long sig = System.identityHashCode(calcForm);
        sig = sig * HASH_PRIME + System.identityHashCode(defForm);
        sig = sig * HASH_PRIME + System.identityHashCode(interpForm);
        if (interpForm != null) {
            sig = sig * HASH_PRIME + (int) h.formGetEditVersion.invokeExact(interpForm);
        }
        if (calcForm != null) {
            if (isWarp) {
                final Object source = (Object) h.deformerGetSource.invokeExact(deformer);
                sig = sig * HASH_PRIME
                        + (source == null ? NULL_SENTINEL_HASH : (int) h.sourceGetUpdateVersion.invokeExact(source));
                final float[] pos = (float[]) h.warpFormGetPositions.invokeExact(calcForm);
                fullArrayHashRecorder.run();
                sig = sig * HASH_PRIME + (pos == null ? NULL_SENTINEL_HASH : Arrays.hashCode(pos));
            } else {
                sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetOriginX.invokeExact(calcForm));
                sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetOriginY.invokeExact(calcForm));
                sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetAngle.invokeExact(calcForm));
                sig = sig * HASH_PRIME + Float.floatToRawIntBits((float) h.rotFormGetScale.invokeExact(calcForm));
                sig = sig * HASH_PRIME
                        + ((boolean) h.rotFormIsReflectX.invokeExact(calcForm) ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
                sig = sig * HASH_PRIME
                        + ((boolean) h.rotFormIsReflectY.invokeExact(calcForm) ? BOOL_TRUE_HASH : BOOL_FALSE_HASH);
            }
        }
        return sig;
    }

    private Object findDrawEntity(final Object deformer, final boolean isWarp, final boolean useBone) throws Throwable {
        final Object childrenObj = (Object) h.deformerGetChildren.invokeExact(deformer);
        if (!(childrenObj instanceof Iterable<?> children)) {
            return null;
        }
        final Class<?> targetDrawClass =
                isWarp ? h.warpDrawClass : (useBone ? h.rotDrawBoneClass : h.rotDrawNormalClass);
        for (final Object child : children) {
            if (targetDrawClass.isInstance(child)) {
                return child;
            }
        }
        return null;
    }

    private void invokeLegacyDrawUpdate(
            final Object draw,
            final Object actionPack,
            final boolean isSelected,
            final boolean isWarp,
            final boolean useBone)
            throws Throwable {
        if (isWarp) {
            h.warpDrawUpdate.invokeExact(draw, actionPack, isSelected);
        } else if (useBone) {
            h.rotBoneDrawUpdate.invokeExact(draw, actionPack, isSelected);
        } else {
            h.rotNormalDrawUpdate.invokeExact(draw, actionPack, isSelected);
        }
    }

    private boolean resolveUseBoneUi(final Object src, final Object rotMode) throws Throwable {
        if (rotMode == h.rotModeBoneField.get(null)) {
            return true;
        }
        return rotMode == h.rotModeAutoField.get(null) && (boolean) h.rotSourceGetUseBoneUi.invokeExact(src);
    }

    private boolean matchesDrawType(final Object draw, final boolean isWarp, final boolean useBone) {
        if (isWarp) {
            return h.warpDrawClass.isInstance(draw);
        }
        return useBone ? h.rotDrawBoneClass.isInstance(draw) : h.rotDrawNormalClass.isInstance(draw);
    }

    private void syncEntityEnabled(final Object entity, final boolean enabled) throws Throwable {
        if ((boolean) h.entityGetEnabled.invokeExact(entity) != enabled) {
            h.entitySetEnabled.invokeExact(entity, enabled);
        }
    }

    private Set<Object> extractTargetGuids(final Object rawList) throws Throwable {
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

    private Set<Object> extractDeformerGuids(final Object rawList) throws Throwable {
        if (!(rawList instanceof List<?> list) || list.isEmpty()) {
            return Set.of();
        }
        final Set<Object> guids = new HashSet<>(list.size());
        for (final Object gd : list) {
            if (gd == null) {
                continue;
            }
            final Object guid = (Object) h.deformerGetGuid.invokeExact(gd);
            if (guid != null) {
                guids.add(guid);
            }
        }
        return guids;
    }

    private static Set<Object> toIdentitySet(final Object rawList) {
        if (!(rawList instanceof List<?> list) || list.isEmpty()) {
            return Set.of();
        }
        final IdentityHashMap<Object, Boolean> map = new IdentityHashMap<>(list.size());
        for (final Object item : list) {
            if (item != null) {
                map.put(item, Boolean.TRUE);
            }
        }
        return map.keySet();
    }

    private static long listIdentityHash(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return NULL_SENTINEL_HASH;
        }
        long hash = list.size();
        for (int i = 0; i < list.size(); i++) {
            hash = hash * HASH_PRIME + System.identityHashCode(list.get(i));
        }
        return hash;
    }

    static <T> T deref(final WeakReference<T> ref) {
        return ref == null ? null : ref.get();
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

    static boolean allReferentsAlive(final WeakReference<Object>[] refs) {
        for (final WeakReference<Object> ref : refs) {
            if (ref == null || ref.get() == null) {
                return false;
            }
        }
        return true;
    }

    private record FrameGlobalState(
            long globalSig,
            Object selector,
            Set<Object> rGuids,
            Set<Object> fDeformers,
            Set<Object> gDeformers,
            Set<Object> gDeformerGuids) {}

    static final class SelectionDrawState {
        final IdentityHashMap<Object, Boolean> preWillRender = new IdentityHashMap<>();
        WeakReference<Object> lastModelRef;
        WeakReference<Object> lastActionPackRef;
        long lastSig;
        WeakReference<Object>[] volatileEntityRefs;
        boolean valid;
        Object pendingModel;
        Object pendingActionPack;
        Object pendingSceneGraph;
        Object pendingImmediateDrawer;
        long preImmediateSig;
        boolean preImmediateKnown;
        long pendingSig;
        boolean pendingRecord;

        void clearPending() {
            pendingRecord = false;
            pendingSceneGraph = null;
            pendingImmediateDrawer = null;
            preImmediateKnown = false;
            pendingModel = null;
            pendingActionPack = null;
        }

        void invalidatePending() {
            preWillRender.clear();
            volatileEntityRefs = null;
            lastModelRef = null;
            lastActionPackRef = null;
            valid = false;
        }

        void capturePreWillRender(final Object willRenderRaw) {
            preWillRender.clear();
            if (willRenderRaw instanceof Iterable<?> entities) {
                for (final Object entity : entities) {
                    if (entity != null) {
                        preWillRender.put(entity, Boolean.TRUE);
                    }
                }
            }
        }

        void recordAddedVolatiles(final Object willRenderRaw) {
            if (!(willRenderRaw instanceof java.util.Collection<?> entities)) {
                volatileEntityRefs = null;
                lastModelRef = null;
                lastActionPackRef = null;
                valid = false;
                preWillRender.clear();
                return;
            }
            int count = 0;
            for (final Object entity : entities) {
                if (entity != null && !preWillRender.containsKey(entity)) {
                    count++;
                }
            }
            final WeakReference<Object>[] added = EditModelTopologyCache.newWeakArray(count);
            int k = 0;
            for (final Object entity : entities) {
                if (entity != null && !preWillRender.containsKey(entity)) {
                    added[k++] = new WeakReference<>(entity);
                }
            }
            preWillRender.clear();
            this.volatileEntityRefs = added;
            this.lastModelRef = updateWeakRef(this.lastModelRef, pendingModel);
            this.lastActionPackRef = updateWeakRef(this.lastActionPackRef, pendingActionPack);
            this.lastSig = pendingSig;
            this.valid = true;
        }
    }

    private static final class ArtMeshSelectionState {
        boolean initialized;
        boolean cleanlyDisabled;
    }

    static final class OverlayEntry {
        WeakReference<Object> primaryDrawRef;
        boolean lastShowOverlay;
        boolean lastUseBone;
        long lastGlobalSig;
        WeakReference<EditModelTopologyCache> lastSubtreeCacheRef;
        long lastEpoch;
        boolean lastEpochKnown;
        WeakReference<Object> lastCalcFormRef;
        WeakReference<Object> lastDefFormRef;
        WeakReference<Object> lastInterpFormRef;
        int lastInterpEditVer;
        /** Source edit counter that gates the host's cached Bezier controller grid. */
        int lastSourceUpdateVersion;

        boolean lastGeomFormsKnown;
        long lastGeomSig;
        boolean lastGeomSigKnown;
    }
}

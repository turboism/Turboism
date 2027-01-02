package dev.turboism.adapter.cubism.optimization.warpdeform.engine;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.TopologyAndElisionSupport;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.HashSet;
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
public final class EditOverlayElisionCoordinator {

    private static final long HASH_PRIME = 31L;
    private static final long BOOL_TRUE_HASH = 1231L;
    private static final long BOOL_FALSE_HASH = 1237L;
    private static final long NULL_SENTINEL_HASH = 17L;

    private final EditSubtreeHandles h;
    private final Supplier<EditModelTopologyCache> latestCacheSupplier;
    private final Runnable fullArrayHashRecorder;
    private final EditOverlaySelectionElider selectionElider;
    /** Field {@code entries}. */
    public final WeakIdentityMap<Object, OverlayEntry> entries = new WeakIdentityMap<>();
    /** Field {@code selectionDrawStates}. */
    public final WeakIdentityMap<Object, EditOverlaySelectionElider.SelectionDrawState> selectionDrawStates;

    /** Field {@code overlayElisions}. */
    public final LongAdder overlayElisions = new LongAdder();
    /** Field {@code overlayUpdates}. */
    public final LongAdder overlayUpdates = new LongAdder();
    /** Field {@code selectionDrawElisions}. */
    public final LongAdder selectionDrawElisions;
    /** Field {@code selectionDrawUpdates}. */
    public final LongAdder selectionDrawUpdates;
    /** Field {@code selectionMeshElisions}. */
    public final LongAdder selectionMeshElisions;
    /** Field {@code selectionMeshCreateElisions}. */
    public final LongAdder selectionMeshCreateElisions;
    /** Field {@code selectionSetVolatileElisions}. */
    public final LongAdder selectionSetVolatileElisions;

    private long cachedGlobalActionHash = Long.MIN_VALUE;
    private boolean cachedGlobalValid;
    private Set<Object> cachedRGuids = Set.of();
    private Set<Object> cachedFDeformers = Set.of();
    private Set<Object> cachedGDeformers = Set.of();
    private Set<Object> cachedGDeformerGuids = Set.of();
    private long legacyLastGlobalSig = Long.MIN_VALUE;
    private Object memoActionPack;
    private Object memoEditMode;
    private boolean memoHideSelected;
    private boolean memoIsDeformerVisible;
    private Object memoRotMode;
    private long memoActionSig;
    private long memoNonActionSig;
    private FrameGlobalState memoFrameGlobalState;
    private Thread pendingOverlayThread;
    private Object pendingOverlayDeformer;
    private Object pendingOverlayActionPack;
    private boolean pendingOverlayHideSelected;
    private boolean pendingOverlayIsDeformerVisible;
    private Object pendingOverlayRotMode;
    private FrameGlobalState pendingOverlayFrame;

    /**
     * Creates a {@code EditOverlayElisionCoordinator} instance.
     * @param handles handles
     * @param subtreeCoordinator subtreeCoordinator
     */
    public EditOverlayElisionCoordinator(
            final EditSubtreeHandles handles, final EditSubtreeCoordinator subtreeCoordinator) {
        this(
                handles,
                subtreeCoordinator == null ? () -> null : subtreeCoordinator::latestCacheSnapshot,
                subtreeCoordinator == null ? () -> {} : subtreeCoordinator.fullArrayHashes::increment);
    }

    /**
     * Creates a {@code EditOverlayElisionCoordinator} instance.
     * @param handles handles
     * @param latestCacheSupplier latestCacheSupplier
     * @param fullArrayHashRecorder fullArrayHashRecorder
     */
    public EditOverlayElisionCoordinator(
            final EditSubtreeHandles handles,
            final Supplier<EditModelTopologyCache> latestCacheSupplier,
            final Runnable fullArrayHashRecorder) {
        this.h = handles;
        this.latestCacheSupplier = latestCacheSupplier;
        this.fullArrayHashRecorder = fullArrayHashRecorder;
        this.selectionElider = new EditOverlaySelectionElider(handles, latestCacheSupplier);
        this.selectionDrawStates = selectionElider.selectionDrawStates;
        this.selectionDrawElisions = selectionElider.selectionDrawElisions;
        this.selectionDrawUpdates = selectionElider.selectionDrawUpdates;
        this.selectionMeshElisions = selectionElider.selectionMeshElisions;
        this.selectionMeshCreateElisions = selectionElider.selectionMeshCreateElisions;
        this.selectionSetVolatileElisions = selectionElider.selectionSetVolatileElisions;
    }

    /** Executes {@code clearCaches}. */
    public void clearCaches() {
        entries.clear();
        selectionElider.clearCaches();
        cachedGlobalValid = false;
        cachedGlobalActionHash = Long.MIN_VALUE;
        legacyLastGlobalSig = Long.MIN_VALUE;
        cachedRGuids = Set.of();
        cachedFDeformers = Set.of();
        cachedGDeformers = Set.of();
        cachedGDeformerGuids = Set.of();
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

    /**
     * Entry gate for Cubism 5.1+ {@code K$b.a}. Returns {@code true} when overlay work for
     * {@code deformer} is safely elided (with {@code setEnabled} and {@code setVolatile} synced).
     * @param deformer deformer
     * @param sceneGraph sceneGraph
     * @param hideSelected hideSelected
     * @param isDeformerVisible isDeformerVisible
     * @param rotMode rotMode
     * @param actionPack actionPack
     * @return result
     */
    public boolean tryElideOverlay(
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

    /**
     * Records updated overlay metadata on normal return of {@code K$b.a}.
     * @param deformer deformer
     * @param hideSelected hideSelected
     * @param isDeformerVisible isDeformerVisible
     * @param rotMode rotMode
     * @param actionPack actionPack
     */
    public void recordUpdatedOverlay(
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
     * @param jView jView
     * @return result
     */
    public boolean tryElideLegacyOverlayLoop(final Object jView) {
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

    /**
     * Captures post-native overlay draw entities for Cubism 5.0.x {@code J.E}/{@code J.F}.
     * @param jView jView
     */
    public void recordLegacyOverlayLoop(final Object jView) {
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
        if (selectionElider.isSelectionDrawPassActiveOnCurrentThread()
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
            cachedRGuids = EditOverlaySelectionElider.extractTargetGuids(h, rRaw);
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
     * Executes {@code tryElideSelectionDraw}.
     * @param viewHolder viewHolder
     * @return result
     */
    public boolean tryElideSelectionDraw(final Object viewHolder) {
        invalidateFrameGlobalMemo();
        clearPendingOverlayFrame();
        return selectionElider.tryElideSelectionDraw(viewHolder);
    }

    /**
     * Executes {@code recordSelectionDraw}.
     * @param viewHolder viewHolder
     */
    public void recordSelectionDraw(final Object viewHolder) {
        try {
            selectionElider.recordSelectionDraw(viewHolder);
        } finally {
            invalidateFrameGlobalMemo();
            clearPendingOverlayFrame();
        }
    }

    /**
     * Executes {@code canElideArtMeshSelectionCreate}.
     * @param viewHolder viewHolder
     * @param mesh mesh
     * @param selected selected
     * @param glued glued
     * @return result
     */
    public boolean canElideArtMeshSelectionCreate(
            final Object viewHolder, final Object mesh, final boolean selected, final boolean glued) {
        return selectionElider.canElideArtMeshSelectionCreate(viewHolder, mesh, selected, glued);
    }

    /**
     * Executes {@code tryElideArtMeshSelectionUpdate}.
     * @param viewHolder viewHolder
     * @param drawEntity drawEntity
     * @param selected selected
     * @param glued glued
     * @return result
     */
    public boolean tryElideArtMeshSelectionUpdate(
            final Object viewHolder, final Object drawEntity, final boolean selected, final boolean glued) {
        return selectionElider.tryElideArtMeshSelectionUpdate(viewHolder, drawEntity, selected, glued);
    }

    /**
     * Executes {@code shouldElideArtMeshSetVolatile}.
     * @param viewHolder viewHolder
     * @param drawEntity drawEntity
     * @param selected selected
     * @param glued glued
     * @return result
     */
    public boolean shouldElideArtMeshSetVolatile(
            final Object viewHolder, final Object drawEntity, final boolean selected, final boolean glued) {
        return selectionElider.shouldElideArtMeshSetVolatile(viewHolder, drawEntity, selected, glued);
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
        return TopologyAndElisionSupport.toIdentitySet(rawList);
    }

    private static long listIdentityHash(final Object raw) {
        return TopologyAndElisionSupport.listIdentityHash(raw);
    }

    static <T> T deref(final WeakReference<T> ref) {
        return TopologyAndElisionSupport.deref(ref);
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
     * Executes {@code allReferentsAlive}.
     * @param refs refs
     * @return result
     */
    public static boolean allReferentsAlive(final WeakReference<Object>[] refs) {
        return TopologyAndElisionSupport.allReferentsAlive(refs);
    }

    private record FrameGlobalState(
            long globalSig,
            Object selector,
            Set<Object> rGuids,
            Set<Object> fDeformers,
            Set<Object> gDeformers,
            Set<Object> gDeformerGuids) {}

    /** Internal type {@code OverlayEntry}. */
    public static final class OverlayEntry {
        /** Field {@code primaryDrawRef}. */
        public WeakReference<Object> primaryDrawRef;

        boolean lastShowOverlay;
        boolean lastUseBone;
        long lastGlobalSig;
        /** Field {@code lastSubtreeCacheRef}. */
        public WeakReference<EditModelTopologyCache> lastSubtreeCacheRef;

        long lastEpoch;
        boolean lastEpochKnown;
        /** Field {@code lastCalcFormRef}. */
        public WeakReference<Object> lastCalcFormRef;
        /** Field {@code lastDefFormRef}. */
        public WeakReference<Object> lastDefFormRef;
        /** Field {@code lastInterpFormRef}. */
        public WeakReference<Object> lastInterpFormRef;

        int lastInterpEditVer;
        /** Source edit counter that gates the host's cached Bezier controller grid. */
        int lastSourceUpdateVersion;

        boolean lastGeomFormsKnown;
        long lastGeomSig;
        boolean lastGeomSigKnown;
    }
}

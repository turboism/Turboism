package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.JTable;
import javax.swing.JTree;

/**
 * Eliminates Deformer palette {@code CDeformerTreeTable} retention leaks and skips redundant
 * {@code a(boolean)} tree rebuilds when hierarchy, names, visibility, locks, and context match.
 */
final class DeformerPaletteHelper {

    private static final String HOST_BINDINGS = "deformer-palette";
    private static final String GET_SOURCE_METHOD = "get_source";
    private static final String GET_SOURCE_FALLBACK_METHOD = "getSource";
    private static final String EXPAND_DEFORMER_METHOD = "expandByObjectGuidDeformerPalette";
    private static final String HANDLER_FULL_SYNC_METHOD = OptimizationPersistenceHostNames.HANDLER_FULL_SYNC_METHOD;
    private static final String HANDLER_TREE_SYNC_METHOD = OptimizationPersistenceHostNames.HANDLER_TREE_SYNC_METHOD;
    private static final String REPAINT_FLAG_ERROR = OptimizationPersistenceHostNames.REPAINT_FLAG_ERROR;

    private final WeakIdentityMap<Object, TreeTableSupport.CachedPanelState> cachedStates = new WeakIdentityMap<>();
    private final Listener statsListener;
    private final TreeTableSupport.Detacher detacher;

    private final Class<?> modelingViewContextClass;
    private final HostHandles.HostField panelCompletePackField;
    private final HostHandles.HostField panelTreeTableField;
    private final HostHandles.HostField panelHandlerField;
    private final HostHandles.HostField panelInitFlagField;
    private final List<HostHandles.HostField> panelBoolFilterFields;
    private final MethodHandle panelGetDoc;
    private final MethodHandle panelGetModel;
    private final MethodHandle panelGetModelSource;
    private final MethodHandle panelGetViewContext;
    private final MethodHandle handlerSyncSelection;
    private final MethodHandle handlerSyncTreeSelection;
    private final HostHandles.HostField handlerSelectionListField;
    private final Class<?> deformerNodeClass;
    private final List<HostHandles.HostField> handlerClearFields;

    private final MethodHandle packGetUpdateManager;
    private final MethodHandle packRepaintCanvas;
    private final Object repaintCanvasDefaultFlag;
    private final MethodHandle updateMgrSelectionGuids;
    private final MethodHandle updateMgrExpandDeformer;

    private final MethodHandle modelGetAllDeformers;
    private final MethodHandle modelGetAllArtMeshes;
    private final MethodHandle modelGetAllArtPaths;
    private final MethodHandle modelSourceGetAllParts;
    private final MethodHandle modelSourceGetRootPart;

    private final MethodHandle objGetSource;
    private final MethodHandle sourceGetGuid;
    private final MethodHandle sourceGetTargetDeformerGuid;
    private final MethodHandle sourceGetId;
    private final MethodHandle sourceGetLocalName;
    private final MethodHandle sourceIsVisible;
    private final MethodHandle sourceIsLocked;
    private final MethodHandle sourceIsLockedInHierarchy;
    private final MethodHandle partGetChildGuids;

    /** Callback receiving telemetry events for deformer tree detach and reuse. */
    interface Listener {
        void onDeformerTreeDetached();

        void onDeformerTreeReused();

        default void onDeformerEpochFastHit() {}

        default void onDeformerFingerprintFallback() {}
    }

    DeformerPaletteHelper(
            final ClassLoader loader,
            final MemoryLeakMitigationTarget target,
            final TreeTableSupport.Detacher detacher,
            final Listener listener)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(target, "target");
        this.detacher = Objects.requireNonNull(detacher, "detacher");
        this.statsListener = Objects.requireNonNull(listener, "listener");

        final HostTableHandleBinder binder = HostTableHandleBinder.forVersion(HOST_BINDINGS, target.version(), loader);

        final Class<?> panelClass = binder.loadClass("deformerPanel");
        final Class<?> handlerClass = binder.loadClass("deformerHandler");
        final Class<?> completePackClass = binder.loadClass("completePack");
        final Class<?> modelingDocClass = binder.loadClass("modelingDoc");
        final Class<?> cModelClass = binder.loadClass("model");
        final Class<?> modelSourceClass = binder.loadClass("modelSource");
        final Class<?> viewContextClass = binder.loadClass("viewContext");
        modelingViewContextClass = binder.loadClass("modelingViewContext");

        panelCompletePackField = TreeTableSupport.findUniqueFieldByAssignableType(panelClass, completePackClass);
        panelTreeTableField = binder.field("panelTreeTable");
        panelHandlerField = binder.field("panelHandler");
        final Field initFlagField = resolveInitFlagField(panelClass, target.deformerInitFlagField());
        final String initFlagName = initFlagField == null ? null : initFlagField.getName();
        panelInitFlagField =
                initFlagField == null ? binder.optionalField("panelInitFlag") : HostHandles.field(initFlagField);

        final List<HostHandles.HostField> bools = new java.util.ArrayList<>();
        for (final Field f : panelClass.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())
                    && f.getType() == boolean.class
                    && !f.getName().equals(initFlagName)) {
                bools.add(HostHandles.field(f));
            }
        }
        panelBoolFilterFields = List.copyOf(bools);

        panelGetDoc = HostHandles.unreflect(TreeTableSupport.findSingleMethodByReturn(panelClass, modelingDocClass))
                .asType(MethodType.methodType(Object.class, Object.class));
        panelGetModel = HostHandles.unreflect(TreeTableSupport.findSingleMethodByReturn(panelClass, cModelClass))
                .asType(MethodType.methodType(Object.class, Object.class));
        panelGetModelSource = HostHandles.unreflect(
                        TreeTableSupport.findSingleMethodByReturn(panelClass, modelSourceClass))
                .asType(MethodType.methodType(Object.class, Object.class));
        panelGetViewContext = HostHandles.unreflect(
                        TreeTableSupport.findSingleMethodByReturn(panelClass, viewContextClass))
                .asType(MethodType.methodType(Object.class, Object.class));

        final Method fullSyncMethod =
                TreeTableSupport.findOptionalPublicNoArgVoidMethod(handlerClass, HANDLER_FULL_SYNC_METHOD);
        if (fullSyncMethod != null) {
            handlerSyncSelection =
                    HostHandles.unreflect(fullSyncMethod).asType(MethodType.methodType(void.class, Object.class));
            handlerSyncTreeSelection = null;
            handlerSelectionListField = null;
            deformerNodeClass = null;
        } else {
            // Cubism 5.0-5.2 declares private h() for button state; public g() updates JTree paths only.
            handlerSyncSelection = null;
            final Method treeSyncMethod =
                    TreeTableSupport.findOptionalPublicNoArgVoidMethod(handlerClass, HANDLER_TREE_SYNC_METHOD);
            handlerSyncTreeSelection = treeSyncMethod == null
                    ? null
                    : HostHandles.unreflect(treeSyncMethod).asType(MethodType.methodType(void.class, Object.class));
            handlerSelectionListField =
                    TreeTableSupport.findOptionalUniqueFieldByAssignableType(handlerClass, ArrayList.class);
            deformerNodeClass = binder.optionalClass("deformerNode");
        }
        final List<HostHandles.HostField> clearables = new java.util.ArrayList<>();
        for (final Field f : handlerClass.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())
                    && !Modifier.isFinal(f.getModifiers())
                    && !f.getType().isPrimitive()
                    && Collection.class.isAssignableFrom(f.getType())) {
                clearables.add(HostHandles.field(f));
            }
        }
        handlerClearFields = List.copyOf(clearables);

        final Class<?> updateMgrClass = binder.loadClass("updateManager");
        packGetUpdateManager =
                binder.virtual("packGetUpdateManager", MethodType.methodType(Object.class, Object.class));
        packRepaintCanvas =
                binder.virtual("packRepaintCanvas", MethodType.methodType(void.class, Object.class, Object.class));
        try {
            repaintCanvasDefaultFlag = binder.field("repaintCanvasDefaultFlag").get(null);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException(REPAINT_FLAG_ERROR, failure);
        }
        updateMgrSelectionGuids =
                binder.virtual("updateMgrSelectionGuids", MethodType.methodType(List.class, Object.class));
        final Method expandMethod = resolveOptionalMethod(updateMgrClass, EXPAND_DEFORMER_METHOD, List.class);
        updateMgrExpandDeformer = expandMethod == null
                ? null
                : HostHandles.unreflect(expandMethod)
                        .asType(MethodType.methodType(void.class, Object.class, List.class));

        modelGetAllDeformers = binder.virtual("modelGetAllDeformers", MethodType.methodType(List.class, Object.class));
        modelGetAllArtMeshes = binder.virtual("modelGetAllArtMeshes", MethodType.methodType(List.class, Object.class));
        modelGetAllArtPaths = binder.virtual("modelGetAllArtPaths", MethodType.methodType(List.class, Object.class));
        modelSourceGetAllParts =
                binder.virtual("modelSourceGetAllParts", MethodType.methodType(List.class, Object.class));
        final Method getRootPartMethod = TreeTableSupport.findOptionalNoArgMethod(modelSourceClass, "getRootPart");
        modelSourceGetRootPart = getRootPartMethod == null
                ? null
                : HostHandles.unreflect(getRootPartMethod).asType(MethodType.methodType(Object.class, Object.class));

        final Class<?> objClass = binder.loadClass("controllable");
        final Class<?> sourceClass = binder.loadClass("controllableSource");

        Method getSourceMethod = TreeTableSupport.findOptionalNoArgMethod(objClass, GET_SOURCE_METHOD);
        if (getSourceMethod == null) {
            getSourceMethod = TreeTableSupport.findNoArgMethod(objClass, GET_SOURCE_FALLBACK_METHOD);
        }
        objGetSource = HostHandles.unreflect(getSourceMethod).asType(MethodType.methodType(Object.class, Object.class));

        sourceGetGuid = HostHandles.unreflect(TreeTableSupport.findNoArgMethod(sourceClass, "getGuid"))
                .asType(MethodType.methodType(Object.class, Object.class));
        sourceGetTargetDeformerGuid = HostHandles.unreflect(
                        TreeTableSupport.findNoArgMethod(sourceClass, "getTargetDeformerGuid"))
                .asType(MethodType.methodType(Object.class, Object.class));
        sourceGetId = HostHandles.unreflect(TreeTableSupport.findNoArgMethod(sourceClass, "getId"))
                .asType(MethodType.methodType(Object.class, Object.class));
        sourceGetLocalName = binder.virtual("sourceGetLocalName", MethodType.methodType(String.class, Object.class));
        sourceIsVisible = binder.virtual("sourceIsVisible", MethodType.methodType(boolean.class, Object.class));
        sourceIsLocked = binder.virtual("sourceIsLocked", MethodType.methodType(boolean.class, Object.class));
        sourceIsLockedInHierarchy =
                binder.virtual("sourceIsLockedInHierarchy", MethodType.methodType(boolean.class, Object.class));
        partGetChildGuids = binder.virtual("partGetChildGuids", MethodType.methodType(List.class, Object.class));
    }

    /** Detaches obsolete {@code CDeformerTreeTable} references before installing {@code nextTree}. */
    void onBeforeSetTreeTable(final Object panel, final Object nextTree) {
        if (panel == null) {
            return;
        }
        try {
            final Object previous = panelTreeTableField.get(panel);
            if (previous != null && previous != nextTree && detacher.detachTreeTable(previous)) {
                statsListener.onDeformerTreeDetached();
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Detaches active tree tables, clears cached snapshots, and resets init state on panel close. */
    void onPanelClosed(final Object panel) {
        if (panel == null) {
            return;
        }
        cachedStates.remove(panel);
        try {
            final Object current = panelTreeTableField.get(panel);
            if (current != null && detacher.detachTreeTable(current)) {
                statsListener.onDeformerTreeDetached();
            }
            if (panelInitFlagField != null) {
                panelInitFlagField.set(panel, Boolean.FALSE);
            }
            if (current != null) {
                panelTreeTableField.set(panel, null);
            }
            final Object handler = panelHandlerField.get(panel);
            if (handler != null) {
                for (final HostHandles.HostField f : handlerClearFields) {
                    final Object val = f.get(handler);
                    if (val instanceof Collection<?> col) {
                        col.clear();
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Checks whether the existing {@code CDeformerTreeTable} matches document, model, view context,
     * filter booleans, hierarchy, names, visibility, and locks; skips rebuild when unchanged.
     *
     * <p>Uses a two-level check: Level 1 validates document identity, O(1) panel metadata/filter
     * fingerprint, and event-driven model/document epochs without scanning deformer, mesh, path,
     * or part collections. Level 2 runs {@link #computeModelFingerprint} on epoch advance or
     * metadata change, refreshing cached epochs when the full fingerprint still matches.</p>
     */
    boolean tryReuseDeformerPalette(final Object panel, final boolean skipExpand) {
        if (panel == null) {
            return false;
        }
        try {
            final Object viewCtx = (Object) panelGetViewContext.invokeExact(panel);
            if (!modelingViewContextClass.isInstance(viewCtx)) {
                return false;
            }
            final Object doc = (Object) panelGetDoc.invokeExact(panel);
            final Object model = (Object) panelGetModel.invokeExact(panel);
            final Object modelSource = (Object) panelGetModelSource.invokeExact(panel);
            if (doc == null || model == null || modelSource == null) {
                return false;
            }

            final Object currentTree = panelTreeTableField.get(panel);
            final Object handler = panelHandlerField.get(panel);
            final boolean initialized =
                    panelInitFlagField != null && Boolean.TRUE.equals(panelInitFlagField.get(panel));
            final long globalEpoch = OptimizationRuntimeSignals.currentPaletteModelEpoch();
            final long docEpoch = OptimizationRuntimeSignals.currentPaletteDocumentEpoch(doc);
            final long panelMetaFingerprint = computePanelMetaFingerprint(panel, viewCtx, doc, model, modelSource);

            final TreeTableSupport.CachedPanelState prev = cachedStates.get(panel);
            if (currentTree != null
                    && handler != null
                    && initialized
                    && prev != null
                    && prev.fingerprint != 0L
                    && prev.docRef.get() == doc
                    && prev.panelMetaFingerprint == panelMetaFingerprint
                    && prev.globalModelEpoch == globalEpoch
                    && prev.docModelEpoch == docEpoch) {
                statsListener.onDeformerEpochFastHit();
                finishDeformerReuse(panel, currentTree, handler, skipExpand);
                return true;
            }

            if (currentTree == null || handler == null || !initialized) {
                final long fingerprint = computeModelFingerprint(panelMetaFingerprint, model, modelSource);
                cachedStates.put(
                        panel,
                        new TreeTableSupport.CachedPanelState(
                                doc, panelMetaFingerprint, fingerprint, globalEpoch, docEpoch));
                return false;
            }

            statsListener.onDeformerFingerprintFallback();
            final long fingerprint = computeModelFingerprint(panelMetaFingerprint, model, modelSource);
            cachedStates.put(
                    panel,
                    new TreeTableSupport.CachedPanelState(
                            doc, panelMetaFingerprint, fingerprint, globalEpoch, docEpoch));
            if (fingerprint == 0L || prev == null || prev.docRef.get() != doc || prev.fingerprint != fingerprint) {
                return false;
            }

            finishDeformerReuse(panel, currentTree, handler, skipExpand);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void finishDeformerReuse(
            final Object panel, final Object currentTree, final Object handler, final boolean skipExpand)
            throws Throwable {
        final Object pack = panelCompletePackField.get(panel);
        if (!skipExpand && pack != null && updateMgrExpandDeformer != null) {
            final Object updateMgr = (Object) packGetUpdateManager.invokeExact(pack);
            if (updateMgr != null) {
                final List<?> selectedGuids = (List<?>) updateMgrSelectionGuids.invokeExact(updateMgr);
                updateMgrExpandDeformer.invokeExact(updateMgr, selectedGuids);
            }
        }
        if (handlerSyncSelection != null) {
            handlerSyncSelection.invokeExact(handler);
        } else if (handlerSyncTreeSelection != null) {
            handlerSyncTreeSelection.invokeExact(handler);
            final Object rawTree = detacher.treeTableJTreeField().get(currentTree);
            if (rawTree instanceof JTree jTree) {
                TreeTableSupport.syncSelectionListFromTree(
                        handler, handlerSelectionListField, jTree, deformerNodeClass);
            }
        }
        if (pack != null && repaintCanvasDefaultFlag != null) {
            packRepaintCanvas.invokeExact(pack, repaintCanvasDefaultFlag);
        }
        final JTable jTable = (JTable) detacher.treeTableGetJTable().invokeExact(currentTree);
        if (jTable != null) {
            jTable.repaint();
        }
        statsListener.onDeformerTreeReused();
    }

    private long computePanelMetaFingerprint(
            final Object panel, final Object viewCtx, final Object doc, final Object model, final Object modelSource)
            throws Throwable {
        long h = TreeTableSupport.FNV_OFFSET_BASIS;
        h = TreeTableSupport.mix(h, System.identityHashCode(doc));
        h = TreeTableSupport.mix(h, System.identityHashCode(model));
        h = TreeTableSupport.mix(h, System.identityHashCode(modelSource));
        h = TreeTableSupport.mix(h, System.identityHashCode(viewCtx));
        h = TreeTableSupport.mix(h, System.identityHashCode(viewCtx.getClass()));

        for (final HostHandles.HostField f : panelBoolFilterFields) {
            h = TreeTableSupport.mix(h, Boolean.TRUE.equals(f.get(panel)) ? 1L : 0L);
        }
        h = TreeTableSupport.mix(h, dev.turboism.ui.deformertree.NativeDeformerTreeCustomObjectBridge.revision());
        return h;
    }

    private long computeModelFingerprint(final long panelMetaFingerprint, final Object model, final Object modelSource)
            throws Throwable {
        long h = panelMetaFingerprint;
        h = mixControllables(h, (List<?>) modelGetAllDeformers.invokeExact(model));
        if (h == 0L) {
            return 0L;
        }
        h = mixControllables(h, (List<?>) modelGetAllArtMeshes.invokeExact(model));
        if (h == 0L) {
            return 0L;
        }
        h = mixControllables(h, (List<?>) modelGetAllArtPaths.invokeExact(model));
        if (h == 0L) {
            return 0L;
        }

        if (modelSourceGetRootPart != null) {
            final Object rootPart = (Object) modelSourceGetRootPart.invokeExact(modelSource);
            h = mixPartSource(h, rootPart);
        }
        final List<?> allParts = (List<?>) modelSourceGetAllParts.invokeExact(modelSource);
        if (allParts == null) {
            return TreeTableSupport.mixMissingList(h);
        }
        h = TreeTableSupport.mix(h, allParts.size());
        for (int i = 0, n = allParts.size(); i < n; i++) {
            h = mixPartSource(h, allParts.get(i));
        }
        return h == 0L ? 1L : h;
    }

    private long mixControllables(long h, final List<?> objects) throws Throwable {
        if (objects == null) {
            return TreeTableSupport.mixMissingList(h);
        }
        h = TreeTableSupport.mix(h, objects.size());
        for (int i = 0, n = objects.size(); i < n; i++) {
            final Object obj = objects.get(i);
            if (obj == null) {
                h = TreeTableSupport.mix(h, 0L);
                continue;
            }
            h = TreeTableSupport.mix(h, System.identityHashCode(obj));
            final Object src = (Object) objGetSource.invokeExact(obj);
            if (src == null) {
                return 0L;
            }
            h = mixSourceMetadata(h, src);
        }
        return h;
    }

    private long mixPartSource(long h, final Object partSource) throws Throwable {
        if (partSource == null) {
            return TreeTableSupport.mix(h, 0L);
        }
        h = mixSourceMetadata(h, partSource);
        final List<?> childGuids = (List<?>) partGetChildGuids.invokeExact(partSource);
        if (childGuids == null) {
            return TreeTableSupport.mixMissingList(h);
        }
        h = TreeTableSupport.mix(h, childGuids.size());
        for (int i = 0, n = childGuids.size(); i < n; i++) {
            h = TreeTableSupport.mixNullableHash(h, childGuids.get(i));
        }
        return h;
    }

    private long mixSourceMetadata(long h, final Object src) throws Throwable {
        h = TreeTableSupport.mix(h, System.identityHashCode(src));
        h = TreeTableSupport.mix(h, System.identityHashCode(src.getClass()));
        h = TreeTableSupport.mixNullableHash(h, (Object) sourceGetGuid.invokeExact(src));
        h = TreeTableSupport.mixNullableHash(h, (Object) sourceGetTargetDeformerGuid.invokeExact(src));
        h = TreeTableSupport.mixNullableHash(h, (Object) sourceGetId.invokeExact(src));
        h = TreeTableSupport.mixString(h, (String) sourceGetLocalName.invokeExact(src));
        h = TreeTableSupport.mix(h, (boolean) sourceIsVisible.invokeExact(src) ? 1L : 0L);
        h = TreeTableSupport.mix(h, (boolean) sourceIsLocked.invokeExact(src) ? 1L : 0L);
        h = TreeTableSupport.mix(h, (boolean) sourceIsLockedInHierarchy.invokeExact(src) ? 1L : 0L);
        return h;
    }

    private static Field resolveInitFlagField(final Class<?> panelClass, final String configuredName) {
        Field lastMutableBool = null;
        for (final Field f : panelClass.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && f.getType() == boolean.class) {
                if (f.getName().equals(configuredName)) {
                    return f;
                }
                if (!Modifier.isFinal(f.getModifiers())) {
                    lastMutableBool = f;
                }
            }
        }
        return lastMutableBool;
    }

    private static Method resolveOptionalMethod(final Class<?> owner, final String name, final Class<?> paramType) {
        try {
            return HostHandleBinder.publicMethod(owner, name, paramType);
        } catch (final NoSuchMethodException missing) {
            return null;
        }
    }
}

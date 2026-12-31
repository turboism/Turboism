package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.awt.event.MouseListener;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

/**
 * Eliminates {@code CPartsTreeTable} / {@code util.KeyListener} retention leaks and skips
 * redundant Parts palette rebuilds when model structure, metadata, visibility, locks, filters,
 * and search text match.
 */
final class PartsPaletteHelper {

    private static final String HOST_BINDINGS = "parts-palette";
    private static final String PART_SOURCE_CLASS_NAME = "com.live2d.cubism.doc.model.parts.CPartSource";
    private static final String ART_MESH_CLASS_NAME = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource";
    private static final String ART_PATH_CLASS_NAME = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource";
    private static final String ALIAS_SOURCE_CLASS_NAME = OptimizationPersistenceHostNames.aliasSourceClassDefault();

    private final ParameterRefresh parameterRefresh;

    /**
     * Event-driven parameter-refresh context backed by {@link OptimizationRuntimeSignals}'s
     * {@code ThreadLocal} depth counter woven around {@code parameterRefreshOwner.invoke()}.
     */
    record ParameterRefresh(boolean armed) {
        boolean coversCanvas() {
            return armed
                    && SwingUtilities.isEventDispatchThread()
                    && !OptimizationRuntimeSignals.isAsyncReadbackActive()
                    && OptimizationRuntimeSignals.isInParameterRefresh();
        }
    }

    private final WeakIdentityMap<Object, TreeTableSupport.CachedPanelState> cachedStates = new WeakIdentityMap<>();
    private final Listener statsListener;
    private final TreeTableSupport.Detacher detacher;

    // parts.b accessors
    private final HostHandles.HostField partsCompletePackField;
    private final HostHandles.HostField partsTreeTableField;
    private final HostHandles.HostField partsInteractionField;
    private final HostHandles.HostField partsInitFlagField;
    private final List<HostHandles.HostField> partsBoolFilterFields;
    private final List<HostHandles.HostField> partsTextFields;
    private final List<HostHandles.HostField> partsTwoStateButtons;
    private final List<NestedToggle> partsNestedToggles;
    private final List<HostHandles.HostField> partsCheckBoxes;
    private final MethodHandle partsGetDoc;
    private final MethodHandle partsGetModel;
    private final MethodHandle partsGetViewContext;
    private final MethodHandle partsGetTopParts;
    private final MethodHandle interactionSync;
    private final List<HostHandles.HostField> interactionClearFields;

    // Document / Model / Node / Update accessors
    private final MethodHandle packGetUpdateManager;
    private final MethodHandle packRepaintCanvas;
    private final Object repaintCanvasPartsFlag;
    private final MethodHandle updateMgrSelectionGuids;
    private final MethodHandle updateMgrExpandParts;
    private final MethodHandle modelGetDrawable;
    private final MethodHandle modelGetPart;
    private final MethodHandle controllableGetId;
    private final MethodHandle controllableGetGuid;
    private final MethodHandle idGetString;
    private final MethodHandle controllableGetName;
    private final MethodHandle controllableIsVisible;
    private final MethodHandle controllableIsLocked;
    private final MethodHandle controllableIsLockedInHierarchy;
    private final MethodHandle partGetChildren;
    private final MethodHandle partGetGuid;
    private final MethodHandle partGetDrawOrder;
    private final MethodHandle modelGetAlias;
    private final MethodHandle aliasGetGuid;
    private final MethodHandle aliasGetDrawOrder;
    private final MethodHandle artMeshGetAlphaComp;
    private final MethodHandle artMeshGetColorComp;
    private final MethodHandle artMeshGetClipGuids;
    private final MethodHandle artMeshGetInvertMask;
    private final MethodHandle artMeshGetGuid;
    private final MethodHandle drawableIsClipper;
    private final MethodHandle drawableGetDrawOrder;
    private final MethodHandle textFieldGetText;
    private final MethodHandle twoStateGetState;
    private final MethodHandle checkBoxIsSelected;

    interface Listener {
        void onTreeDetached();

        void onTreeReused();

        default void onEpochFastHit() {}

        default void onFingerprintFallback() {}
    }

    PartsPaletteHelper(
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

        final Class<?> partsPanelClass = binder.loadClass("partsPanel");
        final Class<?> completePackClass = binder.loadClass("completePack");
        parameterRefresh = new ParameterRefresh(target.parameterRefreshOwner() != null
                && !target.parameterRefreshOwner().isBlank());
        final Class<?> textFieldClass = binder.loadClass("textField");
        final Class<?> twoStateClass = binder.loadClass("twoStateBtn");
        final Class<?> checkBoxClass = binder.loadClass("checkBox");

        partsCompletePackField = TreeTableSupport.findUniqueFieldByAssignableType(partsPanelClass, completePackClass);
        partsTreeTableField = binder.field("partsTreeTable");
        partsInteractionField = findOptionalFieldByPackagePrefix(partsPanelClass, MouseListener.class);
        final HostHandles.HostField initFlagField = findLastMutableBooleanField(partsPanelClass);
        final String initFlagName = initFlagField == null ? null : initFlagField.name();
        partsInitFlagField = initFlagField;

        final List<HostHandles.HostField> bools = new ArrayList<>();
        final List<HostHandles.HostField> texts = new ArrayList<>();
        final List<HostHandles.HostField> btns = new ArrayList<>();
        final List<NestedToggle> nestedToggles = new ArrayList<>();
        final List<HostHandles.HostField> cbs = new ArrayList<>();
        for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(partsPanelClass)) {
            if (f.type() == boolean.class) {
                if (!f.name().equals(initFlagName)) {
                    bools.add(f);
                }
            } else if (textFieldClass.isAssignableFrom(f.type())) {
                texts.add(f);
            } else if (twoStateClass.isAssignableFrom(f.type())) {
                btns.add(f);
            } else if (checkBoxClass.isAssignableFrom(f.type())) {
                cbs.add(f);
            } else {
                collectNestedToggles(partsPanelClass, f, twoStateClass, nestedToggles);
            }
        }
        partsBoolFilterFields = List.copyOf(bools);
        partsTextFields = List.copyOf(texts);
        partsTwoStateButtons = List.copyOf(btns);
        partsNestedToggles = List.copyOf(nestedToggles);
        partsCheckBoxes = List.copyOf(cbs);

        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType voidUnary = MethodType.methodType(void.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType objBinary = MethodType.methodType(Object.class, Object.class, Object.class);

        partsGetDoc = binder.virtual("partsGetDoc", objUnary);
        partsGetModel = binder.virtual("partsGetModel", objUnary);
        final MethodHandle directViewContext = binder.optionalVirtual("partsGetViewContext", objUnary);
        partsGetViewContext = directViewContext != null
                ? directViewContext
                : HostHandles.optionalSingleNoArgVirtualByReturn(
                        partsPanelClass, binder.loadClass("viewContext"), objUnary);
        partsGetTopParts = binder.virtual("partsGetTopParts", MethodType.methodType(List.class, Object.class));

        if (partsInteractionField != null) {
            final Class<?> interactionClass = partsInteractionField.type();
            // Cubism 5.3+ exposes public f() for selection sync; 5.0-5.2 uses public e() while f() is private.
            if (binder.hasPublicVirtualMethod(interactionClass, "interactionFullSync")) {
                interactionSync = binder.virtual(interactionClass, "interactionFullSync", voidUnary);
            } else if (binder.hasPublicVirtualMethod(interactionClass, "interactionLegacySync")) {
                interactionSync = binder.virtual(interactionClass, "interactionLegacySync", voidUnary);
            } else {
                interactionSync = null;
            }
            final List<HostHandles.HostField> icFields = new ArrayList<>();
            for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(interactionClass)) {
                if (!f.isFinal() && !f.type().isPrimitive()) {
                    icFields.add(f);
                }
            }
            interactionClearFields = List.copyOf(icFields);
        } else {
            interactionSync = null;
            interactionClearFields = List.of();
        }

        packGetUpdateManager = binder.virtual("packGetUpdateManager", objUnary);
        packRepaintCanvas =
                binder.virtual("packRepaintCanvas", MethodType.methodType(void.class, Object.class, Object.class));
        try {
            repaintCanvasPartsFlag = binder.field("repaintCanvasPartsFlag").get(null);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException(
                    OptimizationPersistenceHostNames.COVERS_CANVAS_MEMBER_FRAGMENT, failure);
        }
        updateMgrSelectionGuids =
                binder.virtual("updateMgrSelectionGuids", MethodType.methodType(List.class, Object.class));
        updateMgrExpandParts =
                binder.virtual("updateMgrExpandParts", MethodType.methodType(void.class, Object.class, List.class));

        final Class<?> modelClass = binder.loadClass("model");
        binder.loadClass("modelSource");
        final Class<?> controllableClass = binder.loadClass("controllableSource");
        final Class<?> partSourceClass = binder.loadClass("partSource");
        final Class<?> artMeshClass = binder.loadClass("artMeshSource");
        final Class<?> partClass = binder.optionalClass("part");
        final Class<?> aliasClass = binder.optionalClass("alias");
        final Class<?> drawableClass = binder.loadClass("drawable");

        final HostHandles.ResolvedMethod idMethod =
                binder.virtualZeroArgReference(controllableClass, "controllableGetId", objUnary, false);
        controllableGetId = idMethod.handle();
        final HostHandles.ResolvedMethod controllableGuidMethod =
                optionalZeroArgRef(binder, controllableClass, "controllableGetGuid", objUnary);
        controllableGetGuid = controllableGuidMethod == null ? null : controllableGuidMethod.handle();
        idGetString = binder.virtual(
                idMethod.returnType(), "idGetString", MethodType.methodType(String.class, Object.class));
        controllableGetName = binder.virtual("controllableGetName", MethodType.methodType(String.class, Object.class));
        // The tree node caches visibility and lock state in its own eye and lock cells.
        // The palette therefore must rebuild when either flag changes.
        controllableIsVisible =
                binder.virtual("controllableIsVisible", MethodType.methodType(boolean.class, Object.class));
        controllableIsLocked =
                binder.virtual("controllableIsLocked", MethodType.methodType(boolean.class, Object.class));
        controllableIsLockedInHierarchy =
                binder.virtual("controllableIsLockedInHierarchy", MethodType.methodType(boolean.class, Object.class));
        partGetChildren = binder.virtual("partGetChildren", MethodType.methodType(List.class, Object.class));
        final HostHandles.ResolvedMethod partGuidMethod =
                optionalZeroArgRef(binder, partSourceClass, "partGetGuid", objUnary);
        partGetGuid = partGuidMethod == null ? null : partGuidMethod.handle();
        modelGetPart = partGuidMethod == null
                ? null
                : optionalModelLookup(binder, modelClass, "modelGetPart", partClass, partGuidMethod.returnType(), objBinary);
        partGetDrawOrder = modelGetPart == null ? null : binder.optionalVirtual("partGetDrawOrder", intUnary);
        final Class<?> aliasSourceClass = binder.optionalClass("aliasSource");
        final HostHandles.ResolvedMethod aliasGuidMethod = aliasSourceClass == null
                ? null
                : optionalZeroArgRef(binder, aliasSourceClass, "aliasGetGuid", objUnary);
        aliasGetGuid = aliasGuidMethod == null ? null : aliasGuidMethod.handle();
        modelGetAlias = aliasGuidMethod == null
                ? null
                : optionalModelLookup(
                        binder, modelClass, "modelGetAlias", aliasClass, aliasGuidMethod.returnType(), objBinary);
        aliasGetDrawOrder = modelGetAlias == null ? null : binder.optionalVirtual("aliasGetDrawOrder", intUnary);

        final HostHandles.ResolvedMethod alphaCompMethod =
                optionalZeroArgRef(binder, artMeshClass, "artMeshGetAlphaComp", objUnary);
        artMeshGetAlphaComp = alphaCompMethod == null ? null : alphaCompMethod.handle();
        final HostHandles.ResolvedMethod colorCompMethod =
                optionalZeroArgRef(binder, artMeshClass, "artMeshGetColorComp", objUnary);
        artMeshGetColorComp = colorCompMethod == null ? null : colorCompMethod.handle();
        artMeshGetClipGuids = binder.virtualZeroArgReference(
                        artMeshClass, "artMeshGetClipGuids", MethodType.methodType(Collection.class, Object.class), false)
                .handle();
        artMeshGetInvertMask =
                binder.virtual("artMeshGetInvertMask", MethodType.methodType(boolean.class, Object.class));
        final HostHandles.ResolvedMethod artMeshGuidMethod =
                binder.virtualZeroArgReference(artMeshClass, "artMeshGetGuid", objUnary, false);
        artMeshGetGuid = artMeshGuidMethod.handle();
        final MethodHandle resolvedGetDrawable = optionalModelLookup(
                binder, modelClass, "modelGetDrawable", drawableClass, artMeshGuidMethod.returnType(), objBinary);
        if (resolvedGetDrawable == null) {
            modelGetDrawable = binder.virtual("modelGetDrawable", objBinary);
        } else {
            modelGetDrawable = resolvedGetDrawable;
        }
        drawableIsClipper = binder.virtual("drawableIsClipper", MethodType.methodType(boolean.class, Object.class));
        drawableGetDrawOrder = binder.optionalVirtual("drawableGetDrawOrder", intUnary);

        textFieldGetText = binder.virtual("textFieldGetText", MethodType.methodType(String.class, Object.class));
        twoStateGetState = binder.virtualZeroArgReference(twoStateClass, "twoStateGetState", objUnary, false).handle();
        checkBoxIsSelected = binder.virtual("checkBoxIsSelected", MethodType.methodType(boolean.class, Object.class));
    }

    private static HostHandles.ResolvedMethod optionalZeroArgRef(
            final HostTableHandleBinder binder,
            final Class<?> owner,
            final String bindingId,
            final MethodType shape) {
        try {
            return binder.virtualZeroArgReference(owner, bindingId, shape, false);
        } catch (final HostHandles.HostMemberRefused | IllegalStateException ignored) {
            return null;
        }
    }

    private static MethodHandle optionalModelLookup(
            final HostTableHandleBinder binder,
            final Class<?> modelClass,
            final String bindingId,
            final Class<?> returnType,
            final Class<?> paramType,
            final MethodType shape) {
        try {
            final MethodHandle direct = binder.optionalVirtual(modelClass, bindingId, shape);
            if (direct != null) {
                return direct;
            }
            if (returnType == null || paramType == null) {
                return null;
            }
            final String descriptor = MethodType.methodType(returnType, paramType).toMethodDescriptorString();
            return HostHandles.virtual(modelClass, binder.memberName(bindingId), descriptor, shape);
        } catch (final HostHandles.HostMemberRefused | IllegalStateException ignored) {
            return null;
        }
    }

    /**
     * Records the two-state buttons that the panel stores inside its own nested filter carriers.
     *
     * <p>The parts palette keeps each object-type filter in a nested helper object instead of a
     * direct panel field, so a plain panel-field scan cannot observe them.</p>
     */
    private static void collectNestedToggles(
            final Class<?> partsPanelClass,
            final HostHandles.HostField carrierField,
            final Class<?> twoStateClass,
            final List<NestedToggle> collected) {
        final Class<?> carrierClass = carrierField.type();
        if (carrierClass.getEnclosingClass() != partsPanelClass) {
            return;
        }
        for (final HostHandles.HostField inner : HostHandles.declaredInstanceFields(carrierClass)) {
            if (twoStateClass.isAssignableFrom(inner.type())) {
                collected.add(new NestedToggle(carrierField, inner));
            }
        }
    }

    /** Points at one two-state button stored inside a nested panel field. */
    private record NestedToggle(HostHandles.HostField carrier, HostHandles.HostField button) {}

    /** Detaches an obsolete or closing {@code CPartsTreeTable} from global AWT and Swing roots. */
    void detachTreeTable(final Object treeTable) {
        if (detacher.detachTreeTable(treeTable)) {
            statsListener.onTreeDetached();
        }
    }

    /** Detaches replaced tree tables inside {@code parts.b.a(CTreeTable)} before storing {@code nextTree}. */
    void onBeforeSetTreeTable(final Object partsPanel, final Object nextTree) {
        if (partsPanel == null) {
            return;
        }
        try {
            final Object previous = partsTreeTableField.get(partsPanel);
            if (previous != null && previous != nextTree) {
                detachTreeTable(previous);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Detaches active tree tables, resets init state, and clears interaction node lists on panel close ({@code y()} / {@code w()}). */
    void onPartsPanelClosed(final Object partsPanel) {
        if (partsPanel == null) {
            return;
        }
        cachedStates.remove(partsPanel);
        try {
            final Object current = partsTreeTableField.get(partsPanel);
            if (current != null) {
                detachTreeTable(current);
                if (partsInitFlagField != null) {
                    // Reset the Kotlin init flag before clearing the lateinit tree field so the next rebuild skips
                    // x()/k().
                    partsInitFlagField.set(partsPanel, Boolean.FALSE);
                    partsTreeTableField.set(partsPanel, null);
                }
            } else if (partsInitFlagField != null) {
                partsInitFlagField.set(partsPanel, Boolean.FALSE);
            }
            if (partsInteractionField != null) {
                final Object interaction = partsInteractionField.get(partsPanel);
                if (interaction != null) {
                    for (final HostHandles.HostField f : interactionClearFields) {
                        final Object val = f.get(interaction);
                        if (val instanceof Collection<?> col) {
                            col.clear();
                        } else {
                            f.set(interaction, null);
                        }
                    }
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Checks whether the existing {@code CPartsTreeTable} matches current document, model, filter,
     * visibility, lock, and search state; if so, refreshes selection/highlight and returns
     * {@code true} to skip rebuild.
     *
     * <p>Uses a two-level check: Level 1 verifies document identity, O(1) panel metadata/filter/
     * custom-object-revision fingerprint, and event-driven model/document epochs without scanning
     * model nodes. Level 2 runs {@link #computeModelFingerprint} only when the epoch advanced or
     * context changed, refreshing cached epochs when the full fingerprint is unchanged to avoid
     * unnecessary tree destruction.</p>
     */
    boolean tryReusePartsPalette(
            final Object partsPanel, final boolean skipSelectionSync, final boolean expandToSelection) {
        if (partsPanel == null) {
            return false;
        }
        try {
            final Object doc = (Object) partsGetDoc.invokeExact(partsPanel);
            if (doc == null) {
                return false;
            }
            final Object currentTree = partsTreeTableField.get(partsPanel);
            final boolean initialized =
                    partsInitFlagField != null && Boolean.TRUE.equals(partsInitFlagField.get(partsPanel));
            final Object model = (Object) partsGetModel.invokeExact(partsPanel);
            final Object viewCtx = (Object) partsGetViewContext.invokeExact(partsPanel);
            final long globalEpoch = OptimizationRuntimeSignals.currentPaletteModelEpoch();
            final long docEpoch = OptimizationRuntimeSignals.currentPaletteDocumentEpoch(doc);
            final long panelMetaFingerprint = computePanelMetaFingerprint(partsPanel, doc, model, viewCtx);

            final TreeTableSupport.CachedPanelState prev = cachedStates.get(partsPanel);
            if (currentTree != null
                    && initialized
                    && prev != null
                    && prev.docRef.get() == doc
                    && prev.panelMetaFingerprint == panelMetaFingerprint
                    && prev.globalModelEpoch == globalEpoch
                    && prev.docModelEpoch == docEpoch) {
                statsListener.onEpochFastHit();
                finishPartsReuse(partsPanel, currentTree, skipSelectionSync, expandToSelection);
                return true;
            }

            if (currentTree == null || !initialized) {
                final long fingerprint = computeModelFingerprint(panelMetaFingerprint, partsPanel, model);
                cachedStates.put(
                        partsPanel,
                        new TreeTableSupport.CachedPanelState(
                                doc, panelMetaFingerprint, fingerprint, globalEpoch, docEpoch));
                return false;
            }

            statsListener.onFingerprintFallback();
            final long fingerprint = computeModelFingerprint(panelMetaFingerprint, partsPanel, model);
            cachedStates.put(
                    partsPanel,
                    new TreeTableSupport.CachedPanelState(
                            doc, panelMetaFingerprint, fingerprint, globalEpoch, docEpoch));
            if (prev == null || prev.docRef.get() != doc || prev.fingerprint != fingerprint) {
                return false;
            }

            finishPartsReuse(partsPanel, currentTree, skipSelectionSync, expandToSelection);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void finishPartsReuse(
            final Object partsPanel,
            final Object currentTree,
            final boolean skipSelectionSync,
            final boolean expandToSelection)
            throws Throwable {
        final Object pack = partsCompletePackField.get(partsPanel);
        if (!skipSelectionSync && expandToSelection && pack != null) {
            final Object updateMgr = (Object) packGetUpdateManager.invokeExact(pack);
            if (updateMgr != null) {
                final List<?> selectedGuids = (List<?>) updateMgrSelectionGuids.invokeExact(updateMgr);
                updateMgrExpandParts.invokeExact(updateMgr, selectedGuids);
            }
        }
        if (pack != null && repaintCanvasPartsFlag != null && !parameterRefresh.coversCanvas()) {
            packRepaintCanvas.invokeExact(pack, repaintCanvasPartsFlag);
        }
        if (partsInteractionField != null && interactionSync != null) {
            final Object interaction = partsInteractionField.get(partsPanel);
            if (interaction != null) {
                interactionSync.invokeExact(interaction);
            }
        }
        final JTable jTable = (JTable) detacher.treeTableGetJTable().invokeExact(currentTree);
        if (jTable != null) {
            jTable.repaint();
        }
        statsListener.onTreeReused();
    }

    private long computePanelMetaFingerprint(
            final Object partsPanel, final Object doc, final Object model, final Object viewCtx) throws Throwable {
        long h = TreeTableSupport.FNV_OFFSET_BASIS;
        h = TreeTableSupport.mix(h, System.identityHashCode(doc));
        h = TreeTableSupport.mix(h, System.identityHashCode(model));
        h = TreeTableSupport.mix(h, System.identityHashCode(viewCtx));

        for (final HostHandles.HostField f : partsBoolFilterFields) {
            h = TreeTableSupport.mix(h, Boolean.TRUE.equals(f.get(partsPanel)) ? 1L : 0L);
        }
        for (final HostHandles.HostField f : partsTextFields) {
            final Object tf = f.get(partsPanel);
            final String text = tf == null ? "" : (String) textFieldGetText.invokeExact(tf);
            h = TreeTableSupport.mixString(h, text);
        }
        for (final HostHandles.HostField f : partsTwoStateButtons) {
            final Object btn = f.get(partsPanel);
            final Object state = btn == null ? null : (Object) twoStateGetState.invokeExact(btn);
            h = TreeTableSupport.mix(h, System.identityHashCode(state));
        }
        for (final NestedToggle toggle : partsNestedToggles) {
            final Object carrier = toggle.carrier().get(partsPanel);
            final Object btn = carrier == null ? null : toggle.button().get(carrier);
            final Object state = btn == null ? null : (Object) twoStateGetState.invokeExact(btn);
            h = TreeTableSupport.mix(h, System.identityHashCode(state));
        }
        for (final HostHandles.HostField f : partsCheckBoxes) {
            final Object cb = f.get(partsPanel);
            final boolean sel = cb != null && (boolean) checkBoxIsSelected.invokeExact(cb);
            h = TreeTableSupport.mix(h, sel ? 1L : 0L);
        }
        h = TreeTableSupport.mix(h, dev.turboism.ui.partstree.NativePartsTreeCustomObjectBridge.revision());
        return h;
    }

    private long computeModelFingerprint(final long panelMetaFingerprint, final Object partsPanel, final Object model)
            throws Throwable {
        long h = panelMetaFingerprint;
        final List<?> topParts = (List<?>) partsGetTopParts.invokeExact(partsPanel);
        if (topParts != null && !topParts.isEmpty()) {
            h = mixNodeList(h, topParts, model);
        }
        return h;
    }

    private long mixNodeList(long h, final List<?> nodes, final Object model) throws Throwable {
        if (nodes == null) {
            return TreeTableSupport.mixMissingList(h);
        }
        h = TreeTableSupport.mix(h, nodes.size());
        for (final Object node : nodes) {
            if (node == null) {
                h = TreeTableSupport.mix(h, 0L);
                continue;
            }
            h = TreeTableSupport.mix(h, System.identityHashCode(node));
            h = TreeTableSupport.mix(h, System.identityHashCode(node.getClass()));
            final Object idObj = (Object) controllableGetId.invokeExact(node);
            final String idStr = idObj == null ? "" : (String) idGetString.invokeExact(idObj);
            h = TreeTableSupport.mixString(h, idStr);
            final String localName = (String) controllableGetName.invokeExact(node);
            h = TreeTableSupport.mixString(h, localName);
            // The tree node caches visible and locked state for its own cells.
            // A toggle from another palette must therefore invalidate the cached tree.
            h = TreeTableSupport.mix(h, (boolean) controllableIsVisible.invokeExact(node) ? 1L : 0L);
            h = TreeTableSupport.mix(h, (boolean) controllableIsLocked.invokeExact(node) ? 1L : 0L);
            h = TreeTableSupport.mix(h, (boolean) controllableIsLockedInHierarchy.invokeExact(node) ? 1L : 0L);

            final Class<?> cls = node.getClass();
            final String clsName = cls.getName();
            if (clsName.equals(PART_SOURCE_CLASS_NAME)) {
                // CPartsTreeTable nodes cache calculated draw order on construction.
                if (model != null && partGetGuid != null && modelGetPart != null && partGetDrawOrder != null) {
                    final Object guid = (Object) partGetGuid.invokeExact(node);
                    final Object part = guid == null ? null : (Object) modelGetPart.invokeExact(model, guid);
                    if (part != null) {
                        h = TreeTableSupport.mix(h, (int) partGetDrawOrder.invokeExact(part));
                    }
                }
                final List<?> sub = (List<?>) partGetChildren.invokeExact(node);
                h = mixNodeList(h, sub, model);
            } else if (clsName.equals(ART_MESH_CLASS_NAME)) {
                if (artMeshGetAlphaComp != null) {
                    final Object alpha = (Object) artMeshGetAlphaComp.invokeExact(node);
                    h = TreeTableSupport.mix(h, System.identityHashCode(alpha));
                }
                if (artMeshGetColorComp != null) {
                    final Object colorComp = (Object) artMeshGetColorComp.invokeExact(node);
                    h = TreeTableSupport.mix(h, System.identityHashCode(colorComp));
                }
                final Collection<?> clips = (Collection<?>) artMeshGetClipGuids.invokeExact(node);
                h = TreeTableSupport.mix(h, clips == null ? 0L : clips.size());
                final boolean inv = (boolean) artMeshGetInvertMask.invokeExact(node);
                h = TreeTableSupport.mix(h, inv ? 1L : 0L);
                final Object drawable;
                if (model != null) {
                    final Object guid = (Object) artMeshGetGuid.invokeExact(node);
                    drawable = guid == null ? null : (Object) modelGetDrawable.invokeExact(model, guid);
                } else {
                    drawable = null;
                }
                final boolean clipper = drawable != null && (boolean) drawableIsClipper.invokeExact(drawable);
                h = TreeTableSupport.mix(h, clipper ? 1L : 0L);
                if (drawable != null && drawableGetDrawOrder != null) {
                    h = TreeTableSupport.mix(h, (int) drawableGetDrawOrder.invokeExact(drawable));
                }
            } else if (clsName.equals(ART_PATH_CLASS_NAME)) {
                if (model != null && controllableGetGuid != null && drawableGetDrawOrder != null) {
                    final Object guid = (Object) controllableGetGuid.invokeExact(node);
                    final Object drawable = guid == null ? null : (Object) modelGetDrawable.invokeExact(model, guid);
                    if (drawable != null) {
                        h = TreeTableSupport.mix(h, (int) drawableGetDrawOrder.invokeExact(drawable));
                    }
                }
            } else if (clsName.equals(ALIAS_SOURCE_CLASS_NAME)) {
                if (model != null && aliasGetGuid != null && modelGetAlias != null && aliasGetDrawOrder != null) {
                    final Object guid = (Object) aliasGetGuid.invokeExact(node);
                    final Object alias = guid == null ? null : (Object) modelGetAlias.invokeExact(model, guid);
                    if (alias != null) {
                        h = TreeTableSupport.mix(h, (int) aliasGetDrawOrder.invokeExact(alias));
                    }
                }
            }
        }
        return h;
    }

    private static HostHandles.HostField findLastMutableBooleanField(final Class<?> panelClass) {
        HostHandles.HostField candidate = null;
        for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(panelClass)) {
            if (!f.isFinal() && f.type() == boolean.class) {
                candidate = f;
            }
        }
        return candidate;
    }

    private static HostHandles.HostField findOptionalFieldByPackagePrefix(
            final Class<?> owner, final Class<?> assignable) {
        for (final HostHandles.HostField f : HostHandles.declaredInstanceFields(owner)) {
            if (assignable.isAssignableFrom(f.type())
                    && f.type().getPackageName().equals("com.live2d.cubism.view.palette.parts")) {
                return f;
            }
        }
        return null;
    }
}

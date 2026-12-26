package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.event.MouseListener;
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
import javax.swing.SwingUtilities;

/**
 * Eliminates {@code CPartsTreeTable} / {@code util.KeyListener} retention leaks and skips
 * redundant Parts palette rebuilds when model structure, metadata, visibility, locks, filters,
 * and search text match.
 */
final class PartsPaletteHelper {

    private static final String MODEL_DOC_CLASS = "com/live2d/cubism/doc/modeling/CModelingDocument";
    private static final String CMODEL_CLASS = "com/live2d/cubism/doc/model/CModel";
    private static final String MODEL_SOURCE_CLASS = "com/live2d/cubism/doc/model/CModelSource";
    private static final String CONTROLLABLE_CLASS = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String PART_SOURCE_CLASS = "com/live2d/cubism/doc/model/parts/CPartSource";
    private static final String PART_SOURCE_CLASS_NAME = "com.live2d.cubism.doc.model.parts.CPartSource";
    private static final String ART_MESH_CLASS = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    private static final String ART_MESH_CLASS_NAME = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource";
    private static final String ART_PATH_CLASS_NAME = "com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource";
    private static final String ALIAS_SOURCE_CLASS = "com/live2d/cubism/doc/model/alias/CAliasSource";
    private static final String ALIAS_SOURCE_CLASS_NAME = "com.live2d.cubism.doc.model.alias.CAliasSource";
    private static final String DRAWABLE_CLASS = "com/live2d/cubism/doc/model/drawable/ACDrawable";
    private static final String GET_GUID_METHOD = "getGuid";
    private static final String GET_PART_METHOD = "getPart";
    private static final String GET_ALIAS_METHOD = "getAlias";
    private static final String GET_DRAW_ORDER_METHOD = "getDrawOrder";
    private static final String VIEW_CONTEXT_CLASS = "com/live2d/cubism/view/context/CEViewContext";
    private static final String COMPLETE_PACK_CLASS = "com/live2d/cubism/pack/CECompletePack";
    private static final String UPDATE_MANAGER_CLASS = "com/live2d/cubism/CEUpdateManager";
    private static final String REPAINT_TYPE_CLASS = OptimizationPersistenceHostNames.REPAINT_TYPE_CLASS2;
    private static final String TEXT_FIELD_CLASS = "com/live2d/ui/control/CTextField";
    private static final String TWO_STATE_BTN_CLASS = "com/live2d/ui/control/CTwoStateIconButton";
    private static final String CHECK_BOX_CLASS = "com/live2d/ui/control/CCheckBox";
    private static final String PARTS_INTERACTION_CLASS = OptimizationPersistenceHostNames.PARTS_INTERACTION_CLASS;
    private static final String INTERACTION_FULL_SYNC_METHOD =
            OptimizationPersistenceHostNames.INTERACTION_FULL_SYNC_METHOD;
    private static final String INTERACTION_LEGACY_SYNC_METHOD =
            OptimizationPersistenceHostNames.INTERACTION_LEGACY_SYNC_METHOD;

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

        final Class<?> partsPanelClass = HostHandles.load(loader, MemoryLeakMitigationTarget.PARTS_PANEL_OWNER);
        final Class<?> completePackClass = HostHandles.load(loader, COMPLETE_PACK_CLASS);
        parameterRefresh = new ParameterRefresh(target.parameterRefreshOwner() != null
                && !target.parameterRefreshOwner().isBlank());
        final Class<?> modelingDocClass = HostHandles.load(loader, MODEL_DOC_CLASS);
        final Class<?> cModelClass = HostHandles.load(loader, CMODEL_CLASS);
        final Class<?> viewContextClass = HostHandles.load(loader, VIEW_CONTEXT_CLASS);
        final Class<?> textFieldClass = HostHandles.load(loader, TEXT_FIELD_CLASS);
        final Class<?> twoStateClass = HostHandles.load(loader, TWO_STATE_BTN_CLASS);
        final Class<?> checkBoxClass = HostHandles.load(loader, CHECK_BOX_CLASS);

        partsCompletePackField = TreeTableSupport.findUniqueFieldByAssignableType(partsPanelClass, completePackClass);
        partsTreeTableField = HostHandles.field(partsPanelClass, MemoryLeakMitigationTarget.TREE_TABLE_FIELD);
        partsInteractionField =
                findOptionalFieldByPackagePrefix(partsPanelClass, PARTS_INTERACTION_CLASS, MouseListener.class);
        final String initFlagName = TreeTableSupport.resolveLastMutableBooleanFieldName(partsPanelClass);
        partsInitFlagField = initFlagName == null ? null : HostHandles.field(partsPanelClass, initFlagName);

        final List<HostHandles.HostField> bools = new ArrayList<>();
        final List<HostHandles.HostField> texts = new ArrayList<>();
        final List<HostHandles.HostField> btns = new ArrayList<>();
        final List<NestedToggle> nestedToggles = new ArrayList<>();
        final List<HostHandles.HostField> cbs = new ArrayList<>();
        for (final Field f : partsPanelClass.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            if (f.getType() == boolean.class) {
                if (!f.getName().equals(initFlagName)) {
                    bools.add(HostHandles.field(partsPanelClass, f.getName()));
                }
            } else if (textFieldClass.isAssignableFrom(f.getType())) {
                texts.add(HostHandles.field(partsPanelClass, f.getName()));
            } else if (twoStateClass.isAssignableFrom(f.getType())) {
                btns.add(HostHandles.field(partsPanelClass, f.getName()));
            } else if (checkBoxClass.isAssignableFrom(f.getType())) {
                cbs.add(HostHandles.field(partsPanelClass, f.getName()));
            } else {
                collectNestedToggles(partsPanelClass, f, twoStateClass, nestedToggles);
            }
        }
        partsBoolFilterFields = List.copyOf(bools);
        partsTextFields = List.copyOf(texts);
        partsTwoStateButtons = List.copyOf(btns);
        partsNestedToggles = List.copyOf(nestedToggles);
        partsCheckBoxes = List.copyOf(cbs);

        partsGetDoc = HostHandles.unreflect(
                        TreeTableSupport.findSingleMethodByReturn(partsPanelClass, modelingDocClass))
                .asType(MethodType.methodType(Object.class, Object.class));
        partsGetModel = HostHandles.unreflect(TreeTableSupport.findSingleMethodByReturn(partsPanelClass, cModelClass))
                .asType(MethodType.methodType(Object.class, Object.class));
        partsGetViewContext = HostHandles.unreflect(
                        TreeTableSupport.findSingleMethodByReturn(partsPanelClass, viewContextClass))
                .asType(MethodType.methodType(Object.class, Object.class));
        partsGetTopParts = HostHandles.unreflect(TreeTableSupport.findNoArgListMethod(partsPanelClass))
                .asType(MethodType.methodType(List.class, Object.class));

        if (partsInteractionField != null) {
            final Class<?> interactionClass = partsInteractionField.type();
            // Cubism 5.3+ exposes public f() for selection sync; 5.0-5.2 uses public e() while f() is private.
            Method syncMethod =
                    TreeTableSupport.findOptionalPublicNoArgVoidMethod(interactionClass, INTERACTION_FULL_SYNC_METHOD);
            if (syncMethod == null) {
                syncMethod = TreeTableSupport.findOptionalPublicNoArgVoidMethod(
                        interactionClass, INTERACTION_LEGACY_SYNC_METHOD);
            }
            interactionSync = syncMethod == null
                    ? null
                    : HostHandles.unreflect(syncMethod).asType(MethodType.methodType(void.class, Object.class));
            final List<HostHandles.HostField> icFields = new ArrayList<>();
            for (final Field f : interactionClass.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                if (Modifier.isFinal(f.getModifiers())) {
                    continue;
                }
                if (!f.getType().isPrimitive()) {
                    icFields.add(HostHandles.field(interactionClass, f.getName()));
                }
            }
            interactionClearFields = List.copyOf(icFields);
        } else {
            interactionSync = null;
            interactionClearFields = List.of();
        }

        final Class<?> updateMgrClass = HostHandles.load(loader, UPDATE_MANAGER_CLASS);
        final Class<?> repaintEnumClass = HostHandles.load(loader, REPAINT_TYPE_CLASS);
        packGetUpdateManager = HostHandles.virtual(
                completePackClass,
                "getUpdateManager",
                "()L" + UPDATE_MANAGER_CLASS + ";",
                MethodType.methodType(Object.class, Object.class));
        packRepaintCanvas = HostHandles.virtual(
                completePackClass,
                "repaintCanvas",
                "(L" + REPAINT_TYPE_CLASS + ";)V",
                MethodType.methodType(void.class, Object.class, Object.class));
        try {
            repaintCanvasPartsFlag = HostHandles.field(
                            repaintEnumClass, OptimizationPersistenceHostNames.REPAINT_CANVAS_PARTS_FLAG)
                    .get(null);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException(
                    OptimizationPersistenceHostNames.COVERS_CANVAS_MEMBER_FRAGMENT, failure);
        }
        updateMgrSelectionGuids = HostHandles.virtual(
                updateMgrClass,
                "getSelectionGuidList",
                "()Ljava/util/List;",
                MethodType.methodType(List.class, Object.class));
        updateMgrExpandParts = HostHandles.virtual(
                updateMgrClass,
                "expandByObjectGuidPartsPalette",
                "(Ljava/util/List;)V",
                MethodType.methodType(void.class, Object.class, List.class));

        HostHandles.load(loader, MODEL_SOURCE_CLASS);
        final Class<?> controllableClass = HostHandles.load(loader, CONTROLLABLE_CLASS);
        final Class<?> partSourceClass = HostHandles.load(loader, PART_SOURCE_CLASS);
        final Class<?> artMeshClass = HostHandles.load(loader, ART_MESH_CLASS);
        final Class<?> drawableClass = HostHandles.load(loader, DRAWABLE_CLASS);
        final Method getIdMethod = TreeTableSupport.findNoArgMethod(controllableClass, "getId");
        controllableGetId =
                HostHandles.unreflect(getIdMethod).asType(MethodType.methodType(Object.class, Object.class));
        final Method controllableGuidMethod =
                TreeTableSupport.findOptionalNoArgMethod(controllableClass, GET_GUID_METHOD);
        controllableGetGuid = controllableGuidMethod == null
                ? null
                : HostHandles.unreflect(controllableGuidMethod)
                        .asType(MethodType.methodType(Object.class, Object.class));
        idGetString = HostHandles.virtual(
                getIdMethod.getReturnType(),
                "getIdString",
                "()Ljava/lang/String;",
                MethodType.methodType(String.class, Object.class));
        controllableGetName = HostHandles.virtual(
                controllableClass,
                "getLocalName",
                "()Ljava/lang/String;",
                MethodType.methodType(String.class, Object.class));
        // The tree node caches visibility and lock state in its own eye and lock cells.
        // The palette therefore must rebuild when either flag changes.
        controllableIsVisible = HostHandles.virtual(
                controllableClass, "isVisible", "()Z", MethodType.methodType(boolean.class, Object.class));
        controllableIsLocked = HostHandles.virtual(
                controllableClass, "isLocked", "()Z", MethodType.methodType(boolean.class, Object.class));
        controllableIsLockedInHierarchy = HostHandles.virtual(
                controllableClass, "isLockedInHierarchy", "()Z", MethodType.methodType(boolean.class, Object.class));
        partGetChildren = HostHandles.virtual(
                partSourceClass, "getChildren", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        final Method partGuidMethod = TreeTableSupport.findOptionalNoArgMethod(partSourceClass, GET_GUID_METHOD);
        partGetGuid = partGuidMethod == null
                ? null
                : HostHandles.unreflect(partGuidMethod).asType(MethodType.methodType(Object.class, Object.class));
        Method getPartMethod = null;
        if (partGuidMethod != null) {
            try {
                getPartMethod =
                        ReflectAccess.publicMethod(cModelClass, GET_PART_METHOD, partGuidMethod.getReturnType());
            } catch (final NoSuchMethodException ignored) {
                getPartMethod = null;
            }
        }
        modelGetPart = getPartMethod == null
                ? null
                : HostHandles.unreflect(getPartMethod)
                        .asType(MethodType.methodType(Object.class, Object.class, Object.class));
        final Method partDrawOrderMethod = getPartMethod == null
                ? null
                : TreeTableSupport.findOptionalNoArgMethod(getPartMethod.getReturnType(), GET_DRAW_ORDER_METHOD);
        partGetDrawOrder = partDrawOrderMethod == null
                ? null
                : HostHandles.unreflect(partDrawOrderMethod).asType(MethodType.methodType(int.class, Object.class));
        final Class<?> aliasSourceClass = findOptionalClass(loader, ALIAS_SOURCE_CLASS);
        final Method aliasGuidMethod = aliasSourceClass == null
                ? null
                : TreeTableSupport.findOptionalNoArgMethod(aliasSourceClass, GET_GUID_METHOD);
        aliasGetGuid = aliasGuidMethod == null
                ? null
                : HostHandles.unreflect(aliasGuidMethod).asType(MethodType.methodType(Object.class, Object.class));
        Method getAliasMethod = null;
        if (aliasGuidMethod != null) {
            try {
                getAliasMethod =
                        ReflectAccess.publicMethod(cModelClass, GET_ALIAS_METHOD, aliasGuidMethod.getReturnType());
            } catch (final NoSuchMethodException ignored) {
                getAliasMethod = null;
            }
        }
        modelGetAlias = getAliasMethod == null
                ? null
                : HostHandles.unreflect(getAliasMethod)
                        .asType(MethodType.methodType(Object.class, Object.class, Object.class));
        final Method aliasDrawOrderMethod = getAliasMethod == null
                ? null
                : TreeTableSupport.findOptionalNoArgMethod(getAliasMethod.getReturnType(), GET_DRAW_ORDER_METHOD);
        aliasGetDrawOrder = aliasDrawOrderMethod == null
                ? null
                : HostHandles.unreflect(aliasDrawOrderMethod).asType(MethodType.methodType(int.class, Object.class));

        final Method alphaMethod = TreeTableSupport.findOptionalNoArgMethod(artMeshClass, "getAlphaComposition");
        artMeshGetAlphaComp = alphaMethod == null
                ? null
                : HostHandles.unreflect(alphaMethod).asType(MethodType.methodType(Object.class, Object.class));
        final Method colorMethod = TreeTableSupport.findOptionalNoArgMethod(artMeshClass, "getColorComposition");
        artMeshGetColorComp = colorMethod == null
                ? null
                : HostHandles.unreflect(colorMethod).asType(MethodType.methodType(Object.class, Object.class));
        final Method clipListMethod = TreeTableSupport.findNoArgMethod(artMeshClass, "getClipGuidList");
        artMeshGetClipGuids =
                HostHandles.unreflect(clipListMethod).asType(MethodType.methodType(Collection.class, Object.class));
        artMeshGetInvertMask = HostHandles.virtual(
                artMeshClass, "getInvertClippingMask", "()Z", MethodType.methodType(boolean.class, Object.class));
        final Method artGuidMethod = TreeTableSupport.findNoArgMethod(artMeshClass, GET_GUID_METHOD);
        artMeshGetGuid = HostHandles.unreflect(artGuidMethod).asType(MethodType.methodType(Object.class, Object.class));
        modelGetDrawable = HostHandles.virtual(
                cModelClass,
                "getDrawable",
                "(L" + artGuidMethod.getReturnType().getName().replace('.', '/') + ";)L" + DRAWABLE_CLASS + ";",
                MethodType.methodType(Object.class, Object.class, Object.class));
        drawableIsClipper = HostHandles.virtual(
                drawableClass, "isClipper", "()Z", MethodType.methodType(boolean.class, Object.class));
        final Method drawableDrawOrderMethod =
                TreeTableSupport.findOptionalNoArgMethod(drawableClass, GET_DRAW_ORDER_METHOD);
        drawableGetDrawOrder = drawableDrawOrderMethod == null
                ? null
                : HostHandles.unreflect(drawableDrawOrderMethod).asType(MethodType.methodType(int.class, Object.class));

        textFieldGetText = HostHandles.virtual(
                textFieldClass, "getText", "()Ljava/lang/String;", MethodType.methodType(String.class, Object.class));
        final Method stateMethod = TreeTableSupport.findNoArgMethod(twoStateClass, "getState");
        twoStateGetState = HostHandles.unreflect(stateMethod).asType(MethodType.methodType(Object.class, Object.class));
        checkBoxIsSelected = HostHandles.virtual(
                checkBoxClass, "isSelected", "()Z", MethodType.methodType(boolean.class, Object.class));
    }

    /**
     * Records the two-state buttons that the panel stores inside its own nested filter carriers.
     *
     * <p>The parts palette keeps each object-type filter in a nested helper object instead of a
     * direct panel field, so a plain panel-field scan cannot observe them.</p>
     */
    private static void collectNestedToggles(
            final Class<?> partsPanelClass,
            final Field carrierField,
            final Class<?> twoStateClass,
            final List<NestedToggle> collected)
            throws ReflectiveOperationException {
        final Class<?> carrierClass = carrierField.getType();
        if (carrierClass.getEnclosingClass() != partsPanelClass) {
            return;
        }
        for (final Field inner : carrierClass.getDeclaredFields()) {
            if (!Modifier.isStatic(inner.getModifiers()) && twoStateClass.isAssignableFrom(inner.getType())) {
                collected.add(new NestedToggle(
                        HostHandles.field(partsPanelClass, carrierField.getName()),
                        HostHandles.field(carrierClass, inner.getName())));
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

    private static Class<?> findOptionalClass(final ClassLoader loader, final String internalName) {
        try {
            return Class.forName(internalName.replace('/', '.'), false, loader);
        } catch (final ClassNotFoundException absent) {
            return null;
        }
    }

    private static HostHandles.HostField findOptionalFieldByPackagePrefix(
            final Class<?> owner, final String className, final Class<?> assignable)
            throws ReflectiveOperationException {
        for (final Field f : owner.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())
                    && assignable.isAssignableFrom(f.getType())
                    && f.getType().getPackageName().equals("com.live2d.cubism.view.palette.parts")) {
                return HostHandles.field(owner, f.getName());
            }
        }
        return null;
    }
}

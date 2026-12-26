package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.ui.partstree.NativePartsTreeCustomObjectBridge;
import dev.turboism.ui.partstree.PartsTreeSyntheticEntry;
import java.awt.Component;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.tree.TreePath;

/**
 * Injects synthetic custom object nodes into the Cubism Parts palette UI tree and routes Swing
 * rendering, mouse, keyboard, and drag-and-drop events safely around native Parts listeners.
 */
final class PartsTreeCustomObjectAdapter {

    private static final String APP_CTRL_CLASS = "com/live2d/cubism/CEAppCtrl";
    private static final String MODEL_SOURCE_CLASS = "com/live2d/cubism/doc/model/CModelSource";
    private static final String CMODEL_CLASS = "com/live2d/cubism/doc/model/CModel";
    private static final String PART_SOURCE_CLASS = "com/live2d/cubism/doc/model/parts/CPartSource";
    private static final String CONTROLLABLE_SOURCE_CLASS = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    private static final String PART_GUID_CLASS = "com/live2d/type/CPartGuid";
    private static final String COMPLETE_PACK_CLASS = "com/live2d/cubism/pack/CECompletePack";
    private static final String TREE_TABLE_CLASS = "com/live2d/ui/treeTable/CTreeTable";
    private static final String TEXT_FIELD_CLASS = "com/live2d/ui/control/CTextField";
    private static final String GUID_CLASS = "com/live2d/type/Guid";
    private static final String PART_ID_CLASS = "com/live2d/cubism/doc/model/id/CPartId";
    private static final String MAIN_FRAME_CTRL_CLASS = "com/live2d/cubism/view/CEMainFrameCtrl";
    private static final String INSPECTOR_PALETTE_CLASS =
            "com/live2d/cubism/view/palette/inspector/CEPaletteCtrl_Inspector";
    private static final String INSPECTOR_VIEW_CTRL_CLASS =
            "com/live2d/cubism/view/palette/inspector/CEPaletteCtrl_Inspector$ViewCtrlInspector";
    private static final String CSCROLL_PANE_CLASS = "com/live2d/ui/container/CScrollPane";
    private static final String CWIDGET_CLASS = "com/live2d/ui/CWidget";
    private static final String SYNTHETIC_GUID_NAMESPACE = "turboism:parts-tree-custom:";
    private static final String GET_OBJECT_DESC = "()Ljava/lang/Object;";
    private static final String SET_OBJECT_DESC = "(Ljava/lang/Object;)V";
    private static final String GET_CHILDREN_DESC = "()Ljava/util/List;";
    private static final String SET_CHILDREN_DESC = "(Ljava/util/List;)V";
    private static final String SET_STRING_DESC = "(Ljava/lang/String;)V";
    private static final String SET_BOOLEAN_DESC = "(Ljava/lang/Boolean;)V";

    private static final int COLUMN_VISIBLE = 0;
    private static final int COLUMN_LOCKED = 1;
    private static final int DOUBLE_CLICK_COUNT = 2;
    private static final int DRAG_START_THRESHOLD_PX = 4;
    private static final int IMMEDIATE_INSPECTOR_DELAY_MS = 0;

    private static final DataFlavor SYNTHETIC_ENTRY_FLAVOR = new DataFlavor(
            DataFlavor.javaJVMLocalObjectMimeType + ";class=" + PartsTreeSyntheticEntry.class.getName(),
            "Turboism Parts Tree Custom Object");

    private final Class<?> partSourceClass;
    private final Class<?> controllableSourceClass;
    private final Class<?> treeNodeBaseClass;
    private final Class<?> visualMetaClass;
    private final Constructor<?> partGuidUuidCtor;
    private final Constructor<?> visualMetaCtor;
    private final MethodHandle appCtrlInstance;
    private final MethodHandle appCtrlGetCompletePack;
    private final MethodHandle panelGetModelSource;
    private final MethodHandle panelGetModel;
    private final MethodHandle panelGetCompletePack;
    private final MethodHandle panelGetTreeTable;
    private final MethodHandle panelGetSearchField;
    private final MethodHandle searchFieldGetText;
    private final MethodHandle modelSourceGetGuid;
    private final MethodHandle modelSourceGetRootPart;
    private final MethodHandle controllableGetGuid;
    private final MethodHandle guidGetUuidString;
    private final MethodHandle partGetId;
    private final MethodHandle partIdGetString;
    private final MethodHandle packUpdatePartPalette;
    private final MethodHandle packUpdateInspector;
    private final MethodHandle packGetMainFrameCtrl;
    private final MethodHandle mainFrameGetInspectorPalette;
    private final MethodHandle inspectorPaletteGetViewCtrl;
    private final Field viewCtrlInspectorInternalField;
    private final Field inspectorScrollPaneField;
    private final Field inspectorContainerField;
    private final MethodHandle inspectorContainerGetWidget;
    private final MethodHandle cWidgetGetJComponent;
    private final MethodHandle cScrollPaneGetJScrollPane;
    private final MethodHandle treeTableGetJTable;
    private final MethodHandle treeTableGetJTree;
    private final MethodHandle nodeGetUserObject;
    private final MethodHandle nodeSetUserObject;
    private final MethodHandle nodeSetGuid;
    private final MethodHandle nodeGetChildren;
    private final MethodHandle nodeSetChildren;
    private final MethodHandle nodeSetName;
    private final MethodHandle nodeSetVisible;
    private final MethodHandle nodeSetLocked;
    private final MethodHandle nodeSetId;

    private final AtomicReference<WeakReference<Object>> lastCompletePack = new AtomicReference<>();
    private final AtomicReference<WeakReference<Object>> lastInspectorCtrl = new AtomicReference<>();
    private final AtomicReference<WeakReference<Component>> savedNativeInspectorView = new AtomicReference<>();
    private final AtomicReference<InspectedKey> activeInspectedKey = new AtomicReference<>();
    private final AtomicBoolean refreshQueued = new AtomicBoolean(false);

    private record InspectedKey(String pluginId, String modelGuid, String objectId) {}

    private record PendingAddition(PartsTreeSyntheticEntry entry, Object node) {}

    private volatile Constructor<?> cachedNodeCtor;
    private volatile MethodHandle cachedSetControllableSource;
    private volatile MethodHandle cachedSetVisualMeta;
    private volatile Class<?> cachedNodeClass;

    PartsTreeCustomObjectAdapter(final ClassLoader loader) throws ReflectiveOperationException {
        this(loader, PartsTreeCustomObjectHostProfile.defaultProfile());
    }

    PartsTreeCustomObjectAdapter(final ClassLoader loader, final PartsTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(profile, "profile");
        final Class<?> appCtrlClass = HostHandles.load(loader, APP_CTRL_CLASS);
        final Class<?> panelClass = HostHandles.load(loader, profile.partsPanelOwner());
        final Class<?> modelSourceClass = HostHandles.load(loader, MODEL_SOURCE_CLASS);
        final Class<?> cModelClass = HostHandles.load(loader, CMODEL_CLASS);
        this.partSourceClass = HostHandles.load(loader, PART_SOURCE_CLASS);
        this.controllableSourceClass = HostHandles.load(loader, CONTROLLABLE_SOURCE_CLASS);
        final Class<?> partGuidClass = HostHandles.load(loader, PART_GUID_CLASS);
        this.partGuidUuidCtor = ReflectAccess.publicConstructor(partGuidClass, UUID.class);
        Class<?> resolvedVisualMeta = null;
        Constructor<?> resolvedVisualMetaCtor = null;
        try {
            resolvedVisualMeta = HostHandles.load(loader, profile.partsVisualMetaClass());
            resolvedVisualMetaCtor =
                    ReflectAccess.publicConstructor(resolvedVisualMeta, controllableSourceClass, cModelClass);
        } catch (final ReflectiveOperationException ignored) {
            // Optional metadata helper present only on Cubism 5.3+.
        }
        this.visualMetaClass = resolvedVisualMeta;
        this.visualMetaCtor = resolvedVisualMetaCtor;
        final Class<?> packClass = HostHandles.load(loader, COMPLETE_PACK_CLASS);
        final Class<?> treeTableClass = HostHandles.load(loader, TREE_TABLE_CLASS);
        this.treeNodeBaseClass = HostHandles.load(loader, profile.treeNodeBaseClass());
        final Class<?> textFieldClass = HostHandles.load(loader, TEXT_FIELD_CLASS);
        final Class<?> guidClass = HostHandles.load(loader, GUID_CLASS);
        final Class<?> partIdClass = HostHandles.load(loader, PART_ID_CLASS);

        appCtrlInstance = HostHandles.unreflect(ReflectAccess.publicMethod(appCtrlClass, "access$get_instance$cp"))
                .asType(MethodType.methodType(Object.class));
        appCtrlGetCompletePack = HostHandles.virtual(
                appCtrlClass,
                "getCompletePack",
                "()Lcom/live2d/cubism/pack/CECompletePack;",
                MethodType.methodType(Object.class, Object.class));
        panelGetModelSource = unreflectByReturn(panelClass, modelSourceClass);
        panelGetModel = unreflectByReturn(panelClass, cModelClass);
        panelGetCompletePack = unreflectByReturn(panelClass, packClass);
        panelGetTreeTable = unreflectByReturn(panelClass, treeTableClass);
        panelGetSearchField = unreflectOptionalByReturn(panelClass, textFieldClass);
        searchFieldGetText = HostHandles.virtual(
                textFieldClass, "getText", "()Ljava/lang/String;", MethodType.methodType(String.class, Object.class));
        modelSourceGetGuid = HostHandles.unreflect(ReflectAccess.publicMethod(modelSourceClass, "getGuid"))
                .asType(MethodType.methodType(Object.class, Object.class));
        modelSourceGetRootPart = HostHandles.unreflect(ReflectAccess.publicMethod(modelSourceClass, "getRootPart"))
                .asType(MethodType.methodType(Object.class, Object.class));
        controllableGetGuid = HostHandles.unreflect(ReflectAccess.publicMethod(controllableSourceClass, "getGuid"))
                .asType(MethodType.methodType(Object.class, Object.class));
        guidGetUuidString = HostHandles.virtual(
                guidClass, "getUuidString", "()Ljava/lang/String;", MethodType.methodType(String.class, Object.class));
        partGetId = HostHandles.unreflect(ReflectAccess.publicMethod(partSourceClass, "getId"))
                .asType(MethodType.methodType(Object.class, Object.class));
        partIdGetString = HostHandles.virtual(
                partIdClass, "getIdString", "()Ljava/lang/String;", MethodType.methodType(String.class, Object.class));
        packUpdatePartPalette = HostHandles.virtual(
                packClass, "updatePartPalette", "(Z)V", MethodType.methodType(void.class, Object.class, boolean.class));
        MethodHandle resolvedUpdateInspector = null;
        MethodHandle resolvedGetMainFrame = null;
        MethodHandle resolvedGetInspectorPalette = null;
        MethodHandle resolvedGetViewCtrl = null;
        Field resolvedInternalField = null;
        Field resolvedScrollField = null;
        Field resolvedContainerField = null;
        MethodHandle resolvedContainerWidget = null;
        MethodHandle resolvedWidgetJComponent = null;
        MethodHandle resolvedScrollPaneSwing = null;
        try {
            final Class<?> mainFrameClass = HostHandles.load(loader, MAIN_FRAME_CTRL_CLASS);
            final Class<?> inspectorPaletteClass = HostHandles.load(loader, INSPECTOR_PALETTE_CLASS);
            final Class<?> viewCtrlClass = HostHandles.load(loader, INSPECTOR_VIEW_CTRL_CLASS);
            final Class<?> internalCtrlClass = HostHandles.load(loader, profile.inspectorCtrlOwner());
            final Class<?> containerClass = HostHandles.load(loader, profile.inspectorContainerClass());
            final Class<?> cScrollPaneClass = HostHandles.load(loader, CSCROLL_PANE_CLASS);
            final Class<?> cWidgetClass = HostHandles.load(loader, CWIDGET_CLASS);

            resolvedUpdateInspector = HostHandles.virtual(
                    packClass, "updateInspector", "(I)V", MethodType.methodType(void.class, Object.class, int.class));
            resolvedGetMainFrame = unreflectNoArg(packClass, "getMainFrameCtrl", Object.class);
            resolvedGetInspectorPalette = unreflectNoArg(mainFrameClass, "getPaletteCtrl_inspector", Object.class);
            resolvedGetViewCtrl = unreflectByReturn(inspectorPaletteClass, viewCtrlClass);
            resolvedInternalField = openUniqueFieldByType(viewCtrlClass, internalCtrlClass);
            resolvedScrollField = openUniqueFieldByType(internalCtrlClass, cScrollPaneClass);
            resolvedContainerField = openUniqueFieldByType(internalCtrlClass, containerClass);
            resolvedContainerWidget = unreflectByReturn(containerClass, cWidgetClass);
            resolvedWidgetJComponent = unreflectNoArg(cWidgetClass, "getJComponent", JComponent.class);
            resolvedScrollPaneSwing = unreflectNoArg(cScrollPaneClass, "getJScrollPane", JScrollPane.class);
        } catch (final ReflectiveOperationException ignored) {
            // Optional Inspector palette bridge degrades cleanly if host Inspector internals differ.
        }
        packUpdateInspector = resolvedUpdateInspector;
        packGetMainFrameCtrl = resolvedGetMainFrame;
        mainFrameGetInspectorPalette = resolvedGetInspectorPalette;
        inspectorPaletteGetViewCtrl = resolvedGetViewCtrl;
        viewCtrlInspectorInternalField = resolvedInternalField;
        inspectorScrollPaneField = resolvedScrollField;
        inspectorContainerField = resolvedContainerField;
        inspectorContainerGetWidget = resolvedContainerWidget;
        cWidgetGetJComponent = resolvedWidgetJComponent;
        cScrollPaneGetJScrollPane = resolvedScrollPaneSwing;
        treeTableGetJTable = unreflectNoArg(treeTableClass, "getJTable", JTable.class);
        treeTableGetJTree = unreflectNoArg(treeTableClass, "getJTree", JTree.class);

        final PartsTreeCustomObjectHostProfile.NodeSelectors selectors = profile.nodeSelectors();
        nodeGetUserObject = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.getUserObjectMethod(),
                GET_OBJECT_DESC,
                MethodType.methodType(Object.class, Object.class));
        nodeSetUserObject = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setUserObjectMethod(),
                SET_OBJECT_DESC,
                MethodType.methodType(void.class, Object.class, Object.class));
        nodeSetGuid = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setGuidMethod(),
                SET_OBJECT_DESC,
                MethodType.methodType(void.class, Object.class, Object.class));
        nodeGetChildren = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.getChildrenMethod(),
                GET_CHILDREN_DESC,
                MethodType.methodType(List.class, Object.class));
        nodeSetChildren = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setChildrenMethod(),
                SET_CHILDREN_DESC,
                MethodType.methodType(void.class, Object.class, List.class));
        nodeSetName = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setNameMethod(),
                SET_STRING_DESC,
                MethodType.methodType(void.class, Object.class, String.class));
        nodeSetVisible = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setVisibleMethod(),
                SET_BOOLEAN_DESC,
                MethodType.methodType(void.class, Object.class, Boolean.class));
        nodeSetLocked = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setLockedMethod(),
                SET_BOOLEAN_DESC,
                MethodType.methodType(void.class, Object.class, Boolean.class));
        nodeSetId = HostHandles.virtual(
                treeNodeBaseClass,
                selectors.setIdMethod(),
                SET_OBJECT_DESC,
                MethodType.methodType(void.class, Object.class, Object.class));
    }

    PartsTreeCustomObjectAdapter(
            final Function<String, Class<?>> classes,
            final Function<String, MethodHandle> handles,
            final Constructor<?> partGuidUuidCtor) {
        this.partSourceClass = classes.apply("partSourceClass");
        this.controllableSourceClass = classes.apply("controllableSourceClass");
        this.treeNodeBaseClass = classes.apply("treeNodeBaseClass");
        this.visualMetaClass = null;
        this.partGuidUuidCtor = partGuidUuidCtor;
        this.visualMetaCtor = null;
        this.appCtrlInstance = handles.apply("appCtrlInstance");
        this.appCtrlGetCompletePack = handles.apply("appCtrlGetCompletePack");
        this.panelGetModelSource = handles.apply("panelGetModelSource");
        this.panelGetModel = handles.apply("panelGetModel");
        this.panelGetCompletePack = handles.apply("panelGetCompletePack");
        this.panelGetTreeTable = handles.apply("panelGetTreeTable");
        this.panelGetSearchField = handles.apply("panelGetSearchField");
        this.searchFieldGetText = handles.apply("searchFieldGetText");
        this.modelSourceGetGuid = handles.apply("modelSourceGetGuid");
        this.modelSourceGetRootPart = handles.apply("modelSourceGetRootPart");
        this.controllableGetGuid = handles.apply("controllableGetGuid");
        this.guidGetUuidString = handles.apply("guidGetUuidString");
        this.partGetId = handles.apply("partGetId");
        this.partIdGetString = handles.apply("partIdGetString");
        this.packUpdatePartPalette = handles.apply("packUpdatePartPalette");
        this.packUpdateInspector = null;
        this.packGetMainFrameCtrl = null;
        this.mainFrameGetInspectorPalette = null;
        this.inspectorPaletteGetViewCtrl = null;
        this.viewCtrlInspectorInternalField = null;
        this.inspectorScrollPaneField = null;
        this.inspectorContainerField = null;
        this.inspectorContainerGetWidget = null;
        this.cWidgetGetJComponent = null;
        this.cScrollPaneGetJScrollPane = null;
        this.treeTableGetJTable = handles.apply("treeTableGetJTable");
        this.treeTableGetJTree = handles.apply("treeTableGetJTree");
        this.nodeGetUserObject = handles.apply("nodeGetUserObject");
        this.nodeSetUserObject = handles.apply("nodeSetUserObject");
        this.nodeSetGuid = handles.apply("nodeSetGuid");
        this.nodeGetChildren = handles.apply("nodeGetChildren");
        this.nodeSetChildren = handles.apply("nodeSetChildren");
        this.nodeSetName = handles.apply("nodeSetName");
        this.nodeSetVisible = handles.apply("nodeSetVisible");
        this.nodeSetLocked = handles.apply("nodeSetLocked");
        this.nodeSetId = handles.apply("nodeSetId");
    }

    /** Injects registered synthetic objects into the freshly built Parts tree hierarchy. */
    void onAfterBuildTree(final Object partsPanel, final Object rootNode) throws Throwable {
        if (partsPanel == null || rootNode == null) {
            return;
        }
        captureCompletePack(partsPanel);
        if (!NativePartsTreeCustomObjectBridge.hasAnyObjects()) {
            return;
        }
        final Object modelSource = (Object) panelGetModelSource.invokeExact(partsPanel);
        if (modelSource == null) {
            return;
        }
        final Object guid = (Object) modelSourceGetGuid.invokeExact(modelSource);
        if (guid == null) {
            return;
        }
        final String rawModelGuid = (String) guidGetUuidString.invokeExact(guid);
        final String modelGuid = CubismModelIdentity.resolveForModelSource(modelSource, rawModelGuid);
        final List<PartsTreeSyntheticEntry> entries = NativePartsTreeCustomObjectBridge.entriesForModel(modelGuid);
        if (entries.isEmpty()) {
            return;
        }
        final Object model = (Object) panelGetModel.invokeExact(partsPanel);
        if (model == null) {
            return;
        }
        final String filter = readSearchQuery(partsPanel);
        final Object rootPartSource = modelSourceGetRootPart.invokeExact(modelSource);
        final Constructor<?> nodeCtor = resolveNodeMembers(rootNode.getClass());
        final Map<String, Object> partNodesById = new HashMap<>();
        indexPartNodes(rootNode, partNodesById);

        final Map<Object, List<PendingAddition>> additionsByParent = new HashMap<>();
        for (final PartsTreeSyntheticEntry entry : entries) {
            if (!matchesFilter(entry, filter)) {
                continue;
            }
            final Object parentNode = resolveParentNode(entry, rootNode, partNodesById);
            final Object fallbackSource = resolveFallbackSource(parentNode, rootPartSource);
            final Object syntheticNode = createSyntheticNode(nodeCtor, entry, model, fallbackSource);
            additionsByParent
                    .computeIfAbsent(parentNode, ignored -> new ArrayList<>())
                    .add(new PendingAddition(entry, syntheticNode));
        }
        for (final Map.Entry<Object, List<PendingAddition>> batch : additionsByParent.entrySet()) {
            final Object parent = batch.getKey();
            final List<?> existing = (List<?>) nodeGetChildren.invokeExact(parent);
            final List<Object> merged = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
            for (final PendingAddition addition : batch.getValue()) {
                final int anchorIndex =
                        findLinkedTargetIndex(merged, addition.entry().object().linkedTargetGuids());
                if (anchorIndex >= 0) {
                    merged.add(anchorIndex, addition.node());
                } else {
                    merged.add(addition.node());
                }
            }
            nodeSetChildren.invokeExact(parent, merged);
        }
    }

    /** Wraps mouse, keyboard, and drag-and-drop handlers on the active Parts table. */
    void onAfterAttachTable(final Object partsPanel) throws Throwable {
        if (partsPanel == null) {
            return;
        }
        captureCompletePack(partsPanel);
        final Object treeTable = (Object) panelGetTreeTable.invokeExact(partsPanel);
        if (treeTable == null) {
            return;
        }
        final JTable table = (JTable) treeTableGetJTable.invokeExact(treeTable);
        final JTree tree = (JTree) treeTableGetJTree.invokeExact(treeTable);
        if (table == null || tree == null) {
            return;
        }
        wrapTableMouseListeners(table, tree);
        wrapTableKeyListeners(table, tree);
    }

    /** Styles a rendered Parts tree cell when {@code value} wraps a synthetic custom object. */
    void onAfterRenderCell(final Object renderedComponent, final Object value) throws Throwable {
        if (!(renderedComponent instanceof Component rendered)
                || value == null
                || !treeNodeBaseClass.isInstance(value)) {
            return;
        }
        final Object userObject = nodeGetUserObject.invokeExact(value);
        NativePartsTreeCustomObjectBridge.styleSyntheticRow(rendered, userObject);
    }

    /** Reports whether {@code treeNode} wraps a Turboism synthetic custom object payload. */
    boolean isSyntheticNode(final Object treeNode) throws Throwable {
        if (treeNode == null || !treeNodeBaseClass.isInstance(treeNode)) {
            return false;
        }
        return nodeGetUserObject.invokeExact(treeNode) instanceof PartsTreeSyntheticEntry;
    }

    /** Restores native Inspector viewport immediately before Cubism renders a native selection. */
    void onBeforeInspectorUpdate(final Object inspectorCtrl, final Object selectionList) {
        if (inspectorCtrl != null) {
            lastInspectorCtrl.set(new WeakReference<>(inspectorCtrl));
        }
        if (activeInspectedKey.get() != null) {
            restoreNativeInspector(inspectorCtrl, false);
        }
    }

    /** Restores native Inspector viewport cleanly during bridge shutdown or reload. */
    void restoreInspectorOnClose() {
        if (activeInspectedKey.get() == null) {
            return;
        }
        final Runnable restore = () -> restoreNativeInspector(null, true);
        if (SwingUtilities.isEventDispatchThread()) {
            restore.run();
        } else {
            SwingUtilities.invokeLater(restore);
        }
    }

    /** Schedules one coalesced Parts palette and active custom Inspector refresh on the EDT. */
    void requestPartsPaletteRefresh() {
        if (!refreshQueued.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            refreshQueued.set(false);
            final Object pack = resolveCompletePack();
            if (pack != null) {
                try {
                    packUpdatePartPalette.invokeExact(pack, false);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
            refreshActiveCustomInspector();
        });
    }

    private Object resolveCompletePack() {
        final WeakReference<Object> ref = lastCompletePack.get();
        final Object cached = ref == null ? null : ref.get();
        if (cached != null) {
            return cached;
        }
        try {
            final Object appCtrl = (Object) appCtrlInstance.invokeExact();
            if (appCtrl == null) {
                return null;
            }
            final Object pack = (Object) appCtrlGetCompletePack.invokeExact(appCtrl);
            if (pack != null) {
                lastCompletePack.set(new WeakReference<>(pack));
            }
            return pack;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private void showCustomInspector(final PartsTreeSyntheticEntry rawEntry) {
        if (rawEntry == null || inspectorScrollPaneField == null || cScrollPaneGetJScrollPane == null) {
            return;
        }
        final PartsTreeSyntheticEntry entry = NativePartsTreeCustomObjectBridge.findEntry(
                        rawEntry.pluginId(),
                        rawEntry.object().modelGuid(),
                        rawEntry.object().objectId())
                .orElse(rawEntry);
        final Object inspectorCtrl = resolveInspectorController();
        if (inspectorCtrl == null) {
            return;
        }
        try {
            final JScrollPane swingScroll = resolveInspectorScrollPane(inspectorCtrl);
            if (swingScroll == null) {
                return;
            }
            final Component nativeView = resolveNativeInspectorView(inspectorCtrl, swingScroll);
            if (nativeView != null) {
                savedNativeInspectorView.set(new WeakReference<>(nativeView));
            }
            final JComponent customView = NativePartsTreeCustomObjectBridge.buildInspectorComponent(
                    entry, this::refreshActiveCustomInspector);
            if (customView == null) {
                return;
            }
            final InspectedKey nextKey = new InspectedKey(
                    entry.pluginId(), entry.object().modelGuid(), entry.object().objectId());
            final InspectedKey previousKey = activeInspectedKey.getAndSet(nextKey);
            final JScrollBar verticalBar = swingScroll.getVerticalScrollBar();
            final int preservedScroll = nextKey.equals(previousKey) && verticalBar != null ? verticalBar.getValue() : 0;

            swingScroll.setViewportView(customView);
            swingScroll.revalidate();
            swingScroll.repaint();
            if (preservedScroll > 0) {
                SwingUtilities.invokeLater(() -> {
                    final JScrollBar bar = swingScroll.getVerticalScrollBar();
                    if (bar != null && nextKey.equals(activeInspectedKey.get())) {
                        bar.setValue(Math.min(preservedScroll, bar.getMaximum()));
                    }
                });
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void refreshActiveCustomInspector() {
        final InspectedKey key = activeInspectedKey.get();
        if (key == null) {
            return;
        }
        final Optional<PartsTreeSyntheticEntry> latest =
                NativePartsTreeCustomObjectBridge.findEntry(key.pluginId(), key.modelGuid(), key.objectId());
        if (latest.isPresent()) {
            showCustomInspector(latest.get());
        } else {
            restoreNativeInspector(null, true);
        }
    }

    private void restoreNativeInspector(final Object inspectorCtrlOverride, final boolean triggerNativeRefresh) {
        if (activeInspectedKey.getAndSet(null) == null) {
            return;
        }
        final Object inspectorCtrl =
                inspectorCtrlOverride != null ? inspectorCtrlOverride : resolveInspectorController();
        try {
            if (inspectorCtrl != null) {
                final JScrollPane swingScroll = resolveInspectorScrollPane(inspectorCtrl);
                final Component nativeView = resolveNativeInspectorView(inspectorCtrl, null);
                if (swingScroll != null
                        && nativeView != null
                        && swingScroll.getViewport() != null
                        && swingScroll.getViewport().getView() != nativeView) {
                    swingScroll.setViewportView(nativeView);
                    swingScroll.revalidate();
                    swingScroll.repaint();
                }
            }
            if (triggerNativeRefresh && packUpdateInspector != null) {
                final Object pack = resolveCompletePack();
                if (pack != null) {
                    packUpdateInspector.invokeExact(pack, IMMEDIATE_INSPECTOR_DELAY_MS);
                }
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private Object resolveInspectorController() {
        final WeakReference<Object> cachedRef = lastInspectorCtrl.get();
        final Object cached = cachedRef == null ? null : cachedRef.get();
        if (cached != null) {
            return cached;
        }
        if (packGetMainFrameCtrl == null
                || mainFrameGetInspectorPalette == null
                || inspectorPaletteGetViewCtrl == null
                || viewCtrlInspectorInternalField == null) {
            return null;
        }
        final Object pack = resolveCompletePack();
        if (pack == null) {
            return null;
        }
        try {
            final Object mainFrame = (Object) packGetMainFrameCtrl.invokeExact(pack);
            if (mainFrame == null) {
                return null;
            }
            final Object palette = (Object) mainFrameGetInspectorPalette.invokeExact(mainFrame);
            if (palette == null) {
                return null;
            }
            final Object viewCtrl = (Object) inspectorPaletteGetViewCtrl.invokeExact(palette);
            if (viewCtrl == null) {
                return null;
            }
            final Object internalCtrl = viewCtrlInspectorInternalField.get(viewCtrl);
            if (internalCtrl != null) {
                lastInspectorCtrl.set(new WeakReference<>(internalCtrl));
            }
            return internalCtrl;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private JScrollPane resolveInspectorScrollPane(final Object inspectorCtrl) throws Throwable {
        final Object cScrollPane = inspectorScrollPaneField.get(inspectorCtrl);
        if (cScrollPane == null) {
            return null;
        }
        return (JScrollPane) cScrollPaneGetJScrollPane.invokeExact(cScrollPane);
    }

    private Component resolveNativeInspectorView(final Object inspectorCtrl, final JScrollPane fallbackScroll)
            throws Throwable {
        if (inspectorContainerField != null && inspectorContainerGetWidget != null && cWidgetGetJComponent != null) {
            final Object container = inspectorContainerField.get(inspectorCtrl);
            if (container != null) {
                final Object widget = (Object) inspectorContainerGetWidget.invokeExact(container);
                if (widget != null) {
                    final JComponent swing = (JComponent) cWidgetGetJComponent.invokeExact(widget);
                    if (swing != null) {
                        return swing;
                    }
                }
            }
        }
        final WeakReference<Component> savedRef = savedNativeInspectorView.get();
        final Component saved = savedRef == null ? null : savedRef.get();
        if (saved != null) {
            return saved;
        }
        if (fallbackScroll != null && fallbackScroll.getViewport() != null) {
            return fallbackScroll.getViewport().getView();
        }
        return null;
    }

    private void captureCompletePack(final Object partsPanel) throws Throwable {
        final Object pack = (Object) panelGetCompletePack.invokeExact(partsPanel);
        if (pack != null) {
            lastCompletePack.set(new WeakReference<>(pack));
        }
    }

    private String readSearchQuery(final Object partsPanel) throws Throwable {
        if (panelGetSearchField == null) {
            return "";
        }
        final Object searchField = (Object) panelGetSearchField.invokeExact(partsPanel);
        if (searchField == null) {
            return "";
        }
        final String text = (String) searchFieldGetText.invokeExact(searchField);
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean matchesFilter(final PartsTreeSyntheticEntry entry, final String lowerFilter) {
        if (lowerFilter.isEmpty()) {
            return true;
        }
        if (entry.formattedLabel().toLowerCase(Locale.ROOT).contains(lowerFilter)) {
            return true;
        }
        return entry.object().tooltip().toLowerCase(Locale.ROOT).contains(lowerFilter);
    }

    private Constructor<?> resolveNodeMembers(final Class<?> nodeClass) throws ReflectiveOperationException {
        Constructor<?> ctor = cachedNodeCtor;
        if (ctor != null && cachedNodeClass == nodeClass) {
            return ctor;
        }
        Constructor<?> matched = null;
        for (final Constructor<?> candidate : nodeClass.getConstructors()) {
            final Class<?>[] params = candidate.getParameterTypes();
            if (params.length == 3 && params[0] == Object.class && List.class.isAssignableFrom(params[1])) {
                matched = candidate;
                break;
            }
        }
        if (matched == null) {
            throw new NoSuchMethodException("Missing Parts tree node constructor on " + nodeClass.getName());
        }
        MethodHandle controllableSetter = null;
        MethodHandle visualMetaSetter = null;
        for (final Method method : nodeClass.getMethods()) {
            if (!Modifier.isPublic(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != void.class
                    || method.getParameterCount() != 1) {
                continue;
            }
            final Class<?> paramType = method.getParameterTypes()[0];
            if (paramType == controllableSourceClass) {
                controllableSetter = HostHandles.unreflect(method)
                        .asType(MethodType.methodType(void.class, Object.class, Object.class));
            } else if (visualMetaClass != null && paramType == visualMetaClass) {
                visualMetaSetter = HostHandles.unreflect(method)
                        .asType(MethodType.methodType(void.class, Object.class, Object.class));
            }
        }
        cachedSetControllableSource = controllableSetter;
        cachedSetVisualMeta = visualMetaSetter;
        cachedNodeCtor = matched;
        cachedNodeClass = nodeClass;
        return matched;
    }

    private Object resolveFallbackSource(final Object parentNode, final Object rootPartSource) throws Throwable {
        if (parentNode != null) {
            final Object parentUserObj = nodeGetUserObject.invokeExact(parentNode);
            if (controllableSourceClass.isInstance(parentUserObj)) {
                return parentUserObj;
            }
        }
        return rootPartSource;
    }

    private Object createSyntheticNode(
            final Constructor<?> nodeCtor,
            final PartsTreeSyntheticEntry entry,
            final Object model,
            final Object fallbackSource)
            throws Throwable {
        final Object node = nodeCtor.newInstance(entry, List.of(), model);
        nodeSetName.invokeExact(node, entry.formattedLabel());
        nodeSetVisible.invokeExact(node, Boolean.valueOf(entry.object().visible()));
        nodeSetLocked.invokeExact(node, Boolean.valueOf(entry.object().locked()));
        nodeSetUserObject.invokeExact(node, (Object) entry);
        final UUID syntheticUuid = UUID.nameUUIDFromBytes((SYNTHETIC_GUID_NAMESPACE
                        + entry.object().modelGuid()
                        + ":"
                        + entry.object().objectId())
                .getBytes(StandardCharsets.UTF_8));
        nodeSetGuid.invokeExact(node, partGuidUuidCtor.newInstance(syntheticUuid));
        nodeSetId.invokeExact(node, (Object) entry.object().objectId());
        // Initialize host lateinit source and visual metadata slots so native renderers never throw.
        final MethodHandle controllableSetter = cachedSetControllableSource;
        if (controllableSetter != null && fallbackSource != null) {
            controllableSetter.invokeExact(node, fallbackSource);
        }
        final MethodHandle visualMetaSetter = cachedSetVisualMeta;
        if (visualMetaSetter != null && visualMetaCtor != null && fallbackSource != null) {
            visualMetaSetter.invokeExact(node, visualMetaCtor.newInstance(fallbackSource, model));
        }
        return node;
    }

    private void indexPartNodes(final Object node, final Map<String, Object> partNodesById) throws Throwable {
        final Object userObject = nodeGetUserObject.invokeExact(node);
        if (partSourceClass.isInstance(userObject)) {
            final Object id = (Object) partGetId.invokeExact(userObject);
            if (id != null) {
                final String idString = (String) partIdGetString.invokeExact(id);
                if (idString != null && !idString.isEmpty()) {
                    partNodesById.put(idString, node);
                }
            }
        }
        final List<?> children = (List<?>) nodeGetChildren.invokeExact(node);
        if (children != null) {
            for (final Object child : children) {
                if (child != null) {
                    indexPartNodes(child, partNodesById);
                }
            }
        }
    }

    private static Object resolveParentNode(
            final PartsTreeSyntheticEntry entry, final Object rootNode, final Map<String, Object> partNodesById) {
        final Optional<PartId> parentPartId = entry.object().parentPartId();
        if (parentPartId.isPresent()) {
            final Object found = partNodesById.get(parentPartId.get().value());
            if (found != null) {
                return found;
            }
        }
        return rootNode;
    }

    private int findLinkedTargetIndex(final List<Object> siblings, final List<String> linkedTargetGuids)
            throws Throwable {
        if (siblings == null || siblings.isEmpty() || linkedTargetGuids == null || linkedTargetGuids.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < siblings.size(); i++) {
            final Object child = siblings.get(i);
            if (child == null || !treeNodeBaseClass.isInstance(child)) {
                continue;
            }
            final Object userObject = nodeGetUserObject.invokeExact(child);
            if (controllableSourceClass.isInstance(userObject)) {
                final Object guid = (Object) controllableGetGuid.invokeExact(userObject);
                if (guid != null) {
                    final String uuid = (String) guidGetUuidString.invokeExact(guid);
                    if (uuid != null && linkedTargetGuids.contains(uuid)) {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private PartsTreeSyntheticEntry syntheticEntryAtRow(final JTree tree, final int row) {
        if (row < 0) {
            return null;
        }
        final TreePath path = tree.getPathForRow(row);
        if (path == null) {
            return null;
        }
        final Object node = path.getLastPathComponent();
        if (node == null || !treeNodeBaseClass.isInstance(node)) {
            return null;
        }
        try {
            final Object userObject = nodeGetUserObject.invokeExact(node);
            return userObject instanceof PartsTreeSyntheticEntry entry ? entry : null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Optional<PartId> partIdAtRow(final JTree tree, final int row) {
        if (row < 0) {
            return Optional.empty();
        }
        final TreePath path = tree.getPathForRow(row);
        if (path == null) {
            return Optional.empty();
        }
        final Object node = path.getLastPathComponent();
        if (node == null || !treeNodeBaseClass.isInstance(node)) {
            return Optional.empty();
        }
        try {
            final Object userObject = nodeGetUserObject.invokeExact(node);
            if (!partSourceClass.isInstance(userObject)) {
                return Optional.empty();
            }
            final Object id = (Object) partGetId.invokeExact(userObject);
            if (id == null) {
                return Optional.empty();
            }
            final String idString = (String) partIdGetString.invokeExact(id);
            return idString == null || idString.isBlank() ? Optional.empty() : Optional.of(new PartId(idString));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    private void wrapTableMouseListeners(final JTable table, final JTree tree) {
        final MouseListener[] existingMouse = table.getMouseListeners();
        for (final MouseListener listener : existingMouse) {
            if (listener instanceof SyntheticAwareMouseBridge) {
                return;
            }
        }
        final MouseMotionListener[] existingMotion = table.getMouseMotionListeners();
        for (final MouseListener listener : existingMouse) {
            table.removeMouseListener(listener);
        }
        for (final MouseMotionListener listener : existingMotion) {
            table.removeMouseMotionListener(listener);
        }
        final SyntheticAwareMouseBridge bridge =
                new SyntheticAwareMouseBridge(table, tree, List.of(existingMouse), List.of(existingMotion));
        table.addMouseListener(bridge);
        table.addMouseMotionListener(bridge);
    }

    private void wrapTableKeyListeners(final JTable table, final JTree tree) {
        final KeyListener[] existingKeys = table.getKeyListeners();
        for (final KeyListener listener : existingKeys) {
            if (listener instanceof SyntheticAwareKeyBridge) {
                return;
            }
        }
        for (final KeyListener listener : existingKeys) {
            table.removeKeyListener(listener);
        }
        table.addKeyListener(new SyntheticAwareKeyBridge(table, tree, List.of(existingKeys)));
    }

    private final class SyntheticAwareMouseBridge implements MouseListener, MouseMotionListener {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final List<MouseListener> mouseDelegates;
        private final List<MouseMotionListener> motionDelegates;
        private boolean activeSyntheticPress;
        private boolean popupShownOnPress;
        private int pressX;
        private int pressY;
        private boolean dragStarted;

        private SyntheticAwareMouseBridge(
                final JTable table,
                final JTree tree,
                final List<MouseListener> mouseDelegates,
                final List<MouseMotionListener> motionDelegates) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.mouseDelegates = mouseDelegates;
            this.motionDelegates = motionDelegates;
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table != null && tree != null) {
                final int row = table.rowAtPoint(event.getPoint());
                final PartsTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    activeSyntheticPress = true;
                    popupShownOnPress = false;
                    dragStarted = false;
                    pressX = event.getX();
                    pressY = event.getY();
                    table.setRowSelectionInterval(row, row);
                    final int col = table.columnAtPoint(event.getPoint());
                    if (event.isPopupTrigger()) {
                        popupShownOnPress = true;
                        showCustomInspector(entry);
                        NativePartsTreeCustomObjectBridge.showContextMenu(table, event.getX(), event.getY(), entry);
                    } else if (SwingUtilities.isLeftMouseButton(event)) {
                        if (col == COLUMN_VISIBLE) {
                            NativePartsTreeCustomObjectBridge.dispatchVisibilityToggled(
                                    entry, !entry.object().visible());
                        } else if (col == COLUMN_LOCKED) {
                            NativePartsTreeCustomObjectBridge.dispatchLockToggled(
                                    entry, !entry.object().locked());
                        } else {
                            NativePartsTreeCustomObjectBridge.dispatchSelected(entry);
                        }
                        showCustomInspector(entry);
                    }
                    event.consume();
                    return;
                }
            }
            activeSyntheticPress = false;
            popupShownOnPress = false;
            dragStarted = false;
            if (activeInspectedKey.get() != null) {
                restoreNativeInspector(null, true);
            }
            for (final MouseListener delegate : mouseDelegates) {
                delegate.mousePressed(event);
            }
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table != null && tree != null) {
                final int row = table.rowAtPoint(event.getPoint());
                final PartsTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (activeSyntheticPress || entry != null) {
                    final boolean alreadyShown = popupShownOnPress;
                    activeSyntheticPress = false;
                    popupShownOnPress = false;
                    dragStarted = false;
                    if (entry != null
                            && !alreadyShown
                            && (event.isPopupTrigger() || SwingUtilities.isRightMouseButton(event))) {
                        table.setRowSelectionInterval(row, row);
                        NativePartsTreeCustomObjectBridge.showContextMenu(table, event.getX(), event.getY(), entry);
                    }
                    event.consume();
                    return;
                }
            }
            for (final MouseListener delegate : mouseDelegates) {
                delegate.mouseReleased(event);
            }
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table != null && tree != null) {
                final int row = table.rowAtPoint(event.getPoint());
                final PartsTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    if (SwingUtilities.isLeftMouseButton(event)
                            && event.getClickCount() == DOUBLE_CLICK_COUNT
                            && table.columnAtPoint(event.getPoint()) > COLUMN_LOCKED) {
                        NativePartsTreeCustomObjectBridge.dispatchActivated(entry);
                    }
                    event.consume();
                    return;
                }
            }
            for (final MouseListener delegate : mouseDelegates) {
                delegate.mouseClicked(event);
            }
        }

        @Override
        public void mouseEntered(final MouseEvent event) {
            for (final MouseListener delegate : mouseDelegates) {
                delegate.mouseEntered(event);
            }
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            for (final MouseListener delegate : mouseDelegates) {
                delegate.mouseExited(event);
            }
        }

        @Override
        public void mouseDragged(final MouseEvent event) {
            if (activeSyntheticPress) {
                if (!dragStarted
                        && SwingUtilities.isLeftMouseButton(event)
                        && (Math.abs(event.getX() - pressX) >= DRAG_START_THRESHOLD_PX
                                || Math.abs(event.getY() - pressY) >= DRAG_START_THRESHOLD_PX)) {
                    final JTable table = tableRef.get();
                    final JTree tree = treeRef.get();
                    if (table != null && tree != null) {
                        final PartsTreeSyntheticEntry entry = syntheticEntryAtRow(tree, table.getSelectedRow());
                        if (entry != null) {
                            dragStarted = true;
                            startSyntheticDrag(table, tree, entry, event);
                        }
                    }
                }
                event.consume();
                return;
            }
            for (final MouseMotionListener delegate : motionDelegates) {
                delegate.mouseDragged(event);
            }
        }

        @Override
        public void mouseMoved(final MouseEvent event) {
            for (final MouseMotionListener delegate : motionDelegates) {
                delegate.mouseMoved(event);
            }
        }
    }

    private void startSyntheticDrag(
            final JTable table, final JTree tree, final PartsTreeSyntheticEntry entry, final MouseEvent event) {
        final TransferHandler previous = table.getTransferHandler();
        final TransferHandler syntheticHandler = new SyntheticOnlyTransferHandler(table, tree, entry, previous);
        table.setTransferHandler(syntheticHandler);
        syntheticHandler.exportAsDrag(table, event, TransferHandler.MOVE);
    }

    private final class SyntheticAwareKeyBridge implements KeyListener {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final List<KeyListener> delegates;

        private SyntheticAwareKeyBridge(final JTable table, final JTree tree, final List<KeyListener> delegates) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.delegates = delegates;
        }

        @Override
        public void keyPressed(final KeyEvent event) {
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table != null && tree != null) {
                final int row = table.getSelectedRow();
                final PartsTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    if (event.getKeyCode() == KeyEvent.VK_DELETE || event.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
                        NativePartsTreeCustomObjectBridge.dispatchDeleteRequested(entry);
                        event.consume();
                        return;
                    }
                    if (event.getKeyCode() == KeyEvent.VK_ENTER) {
                        NativePartsTreeCustomObjectBridge.dispatchActivated(entry);
                        event.consume();
                        return;
                    }
                }
            }
            for (final KeyListener delegate : delegates) {
                delegate.keyPressed(event);
            }
        }

        @Override
        public void keyTyped(final KeyEvent event) {
            for (final KeyListener delegate : delegates) {
                delegate.keyTyped(event);
            }
        }

        @Override
        public void keyReleased(final KeyEvent event) {
            for (final KeyListener delegate : delegates) {
                delegate.keyReleased(event);
            }
            final int code = event.getKeyCode();
            if (code == KeyEvent.VK_UP
                    || code == KeyEvent.VK_DOWN
                    || code == KeyEvent.VK_PAGE_UP
                    || code == KeyEvent.VK_PAGE_DOWN
                    || code == KeyEvent.VK_HOME
                    || code == KeyEvent.VK_END) {
                SwingUtilities.invokeLater(() -> {
                    final JTable table = tableRef.get();
                    final JTree tree = treeRef.get();
                    if (table == null || tree == null) {
                        return;
                    }
                    final PartsTreeSyntheticEntry entry = syntheticEntryAtRow(tree, table.getSelectedRow());
                    if (entry != null) {
                        showCustomInspector(entry);
                    } else if (activeInspectedKey.get() != null) {
                        restoreNativeInspector(null, true);
                    }
                });
            }
        }
    }

    /** Temporarily replaces the table transfer handler solely for the lifetime of a synthetic row drag. */
    private final class SyntheticOnlyTransferHandler extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final PartsTreeSyntheticEntry draggedEntry;
        private final TransferHandler previousHandler;

        private SyntheticOnlyTransferHandler(
                final JTable table,
                final JTree tree,
                final PartsTreeSyntheticEntry draggedEntry,
                final TransferHandler previousHandler) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.draggedEntry = draggedEntry;
            this.previousHandler = previousHandler;
        }

        @Override
        public int getSourceActions(final JComponent component) {
            return MOVE;
        }

        @Override
        protected Transferable createTransferable(final JComponent component) {
            return new SyntheticEntryTransferable(draggedEntry);
        }

        @Override
        public boolean canImport(final TransferSupport support) {
            if (!support.isDataFlavorSupported(SYNTHETIC_ENTRY_FLAVOR) || !support.isDrop()) {
                return false;
            }
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table == null || tree == null) {
                return false;
            }
            final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
            return partIdAtRow(tree, row).isPresent();
        }

        @Override
        public boolean importData(final TransferSupport support) {
            if (!support.isDataFlavorSupported(SYNTHETIC_ENTRY_FLAVOR) || !support.isDrop()) {
                return false;
            }
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table == null || tree == null) {
                return false;
            }
            final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
            final Optional<PartId> targetPartId = partIdAtRow(tree, row);
            if (targetPartId.isEmpty()) {
                return false;
            }
            try {
                final Object data = support.getTransferable().getTransferData(SYNTHETIC_ENTRY_FLAVOR);
                if (data instanceof PartsTreeSyntheticEntry entry) {
                    NativePartsTreeCustomObjectBridge.dispatchReparentRequested(entry, targetPartId);
                    return true;
                }
            } catch (final Exception ignored) {
                return false;
            }
            return false;
        }

        @Override
        protected void exportDone(final JComponent source, final Transferable data, final int action) {
            final JTable table = tableRef.get();
            if (table != null && table.getTransferHandler() == this) {
                table.setTransferHandler(previousHandler);
            }
        }
    }

    private record SyntheticEntryTransferable(PartsTreeSyntheticEntry entry) implements Transferable {

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {SYNTHETIC_ENTRY_FLAVOR};
        }

        @Override
        public boolean isDataFlavorSupported(final DataFlavor flavor) {
            return SYNTHETIC_ENTRY_FLAVOR.equals(flavor);
        }

        @Override
        public Object getTransferData(final DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return entry;
        }
    }

    private static Field openUniqueFieldByType(final Class<?> owner, final Class<?> fieldType)
            throws ReflectiveOperationException {
        Field found = null;
        for (final Field field : owner.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getType() == fieldType) {
                if (found != null) {
                    throw new NoSuchFieldException(
                            "Ambiguous field type " + fieldType.getName() + " on " + owner.getName());
                }
                found = field;
            }
        }
        if (found == null) {
            throw new NoSuchFieldException("Missing field of type " + fieldType.getName() + " on " + owner.getName());
        }
        ReflectAccess.open(found);
        return found;
    }

    private static MethodHandle unreflectByReturn(final Class<?> owner, final Class<?> returnType)
            throws ReflectiveOperationException {
        Method found = null;
        for (final Method method : owner.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == returnType) {
                if (found != null) {
                    throw new NoSuchMethodException(
                            "Ambiguous return type " + returnType.getName() + " on " + owner.getName());
                }
                found = method;
            }
        }
        if (found == null) {
            throw new NoSuchMethodException("Missing " + returnType.getName() + " getter on " + owner.getName());
        }
        return HostHandles.unreflect(found).asType(MethodType.methodType(Object.class, Object.class));
    }

    private static MethodHandle unreflectOptionalByReturn(final Class<?> owner, final Class<?> returnType)
            throws ReflectiveOperationException {
        for (final Method method : owner.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers())
                    && method.getParameterCount() == 0
                    && method.getReturnType() == returnType) {
                return HostHandles.unreflect(method).asType(MethodType.methodType(Object.class, Object.class));
            }
        }
        return null;
    }

    private static MethodHandle unreflectNoArg(final Class<?> owner, final String name, final Class<?> expectedReturn)
            throws ReflectiveOperationException {
        final Method method = ReflectAccess.publicMethod(owner, name);
        return HostHandles.unreflect(method).asType(MethodType.methodType(expectedReturn, Object.class));
    }
}

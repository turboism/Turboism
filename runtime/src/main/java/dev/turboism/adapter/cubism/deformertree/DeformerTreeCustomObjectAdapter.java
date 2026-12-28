package dev.turboism.adapter.cubism.deformertree;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.ui.deformertree.DeformerTreeSyntheticEntry;
import dev.turboism.ui.deformertree.NativeDeformerTreeCustomObjectBridge;
import dev.turboism.ui.host.EdtDispatch;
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
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
 * Injects synthetic custom object nodes into the Cubism Deformer palette UI tree with full
 * parent/child hierarchy support (under root, native deformers, or parent custom objects, and
 * optionally re-nesting native deformers/drawables beneath custom objects) without mutating
 * {@code CModelSource} or {@code .cmo3} files.
 */
final class DeformerTreeCustomObjectAdapter {

    private static final String HOST_BINDINGS = "deformer-tree-custom-object";
    private static final String SYNTHETIC_GUID_NAMESPACE = "turboism:deformer-tree-custom:";

    private static final int COLUMN_VISIBLE = 0;
    private static final int COLUMN_LOCKED = 1;
    private static final int DOUBLE_CLICK_COUNT = 2;
    private static final int DRAG_START_THRESHOLD_PX = 4;
    private static final int IMMEDIATE_INSPECTOR_DELAY_MS = 0;
    private static final int MAX_CYCLE_DEPTH = 256;

    private static final DataFlavor SYNTHETIC_ENTRY_FLAVOR = new DataFlavor(
            DataFlavor.javaJVMLocalObjectMimeType + ";class=" + DeformerTreeSyntheticEntry.class.getName(),
            "Turboism Deformer Tree Custom Object");

    private final Class<?> controllableSourceClass;
    private final Class<?> treeNodeBaseClass;
    private final Constructor<?> deformerGuidUuidCtor;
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
    private final MethodHandle packUpdateDeformerPalette;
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
    private final AtomicReference<String> lastPressedNativeGuid = new AtomicReference<>();
    private final AtomicBoolean refreshQueued = new AtomicBoolean(false);

    private record InspectedKey(String pluginId, String modelGuid, String objectId) {}

    private record PendingAddition(DeformerTreeSyntheticEntry entry, Object node) {}

    private volatile Constructor<?> cachedNodeCtor;
    private volatile MethodHandle cachedSetControllableSource;
    private volatile Class<?> cachedNodeClass;

    DeformerTreeCustomObjectAdapter(final ClassLoader loader) throws ReflectiveOperationException {
        this(loader, DeformerTreeCustomObjectHostProfile.defaultProfile());
    }

    DeformerTreeCustomObjectAdapter(final ClassLoader loader, final DeformerTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(profile, "profile");
        final HostHandleBinder binder = HostHandleBinder.forVersion(HOST_BINDINGS, profile.hostVersion(), loader);
        final Class<?> appCtrlClass = binder.loadClass("appCtrl");
        final Class<?> panelClass = binder.loadClass("deformerPanel");
        final Class<?> modelSourceClass = binder.loadClass("modelSource");
        final Class<?> cModelClass = binder.loadClass("model");
        this.controllableSourceClass = binder.loadClass("controllableSource");
        final Class<?> deformerGuidClass = binder.loadClass("deformerGuid");
        this.deformerGuidUuidCtor =
                dev.turboism.core.reflect.HostHandleBinder.publicConstructor(deformerGuidClass, UUID.class);
        final Class<?> packClass = binder.loadClass("completePack");
        final Class<?> treeTableClass = binder.loadClass("treeTable");
        this.treeNodeBaseClass = binder.loadClass("treeNodeBase");
        final Class<?> textFieldClass = binder.loadClass("textField");

        appCtrlInstance = HostHandles.unreflect(dev.turboism.core.reflect.HostHandleBinder.publicMethod(
                        appCtrlClass, hostSymbol("appCtrl.accessGetInstanceCp")))
                .asType(MethodType.methodType(Object.class));
        appCtrlGetCompletePack =
                binder.virtual("appCtrlGetCompletePack", MethodType.methodType(Object.class, Object.class));
        panelGetModelSource = unreflectByReturn(panelClass, modelSourceClass);
        panelGetModel = unreflectByReturn(panelClass, cModelClass);
        panelGetCompletePack = unreflectByReturn(panelClass, packClass);
        panelGetTreeTable = unreflectByReturn(panelClass, treeTableClass);
        panelGetSearchField = unreflectOptionalByReturn(panelClass, textFieldClass);
        searchFieldGetText = binder.virtual("searchFieldGetText", MethodType.methodType(String.class, Object.class));
        modelSourceGetGuid = HostHandles.unreflect(dev.turboism.core.reflect.HostHandleBinder.publicMethod(
                        modelSourceClass, hostSymbol("modelSource.getGuid")))
                .asType(MethodType.methodType(Object.class, Object.class));
        modelSourceGetRootPart = HostHandles.unreflect(dev.turboism.core.reflect.HostHandleBinder.publicMethod(
                        modelSourceClass, hostSymbol("modelSource.getRootPart")))
                .asType(MethodType.methodType(Object.class, Object.class));
        controllableGetGuid = HostHandles.unreflect(dev.turboism.core.reflect.HostHandleBinder.publicMethod(
                        controllableSourceClass, hostSymbol("controllableSource.getGuid")))
                .asType(MethodType.methodType(Object.class, Object.class));
        guidGetUuidString = binder.virtual("guidGetUuidString", MethodType.methodType(String.class, Object.class));
        packUpdateDeformerPalette = binder.virtual(
                "packUpdateDeformerPalette", MethodType.methodType(void.class, Object.class, boolean.class));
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
            final Class<?> mainFrameClass = binder.optionalClass("mainFrameCtrl");
            final Class<?> inspectorPaletteClass = binder.optionalClass("inspectorPalette");
            final Class<?> viewCtrlClass = binder.optionalClass("inspectorViewCtrl");
            final Class<?> internalCtrlClass = binder.optionalClass("inspectorCtrl");
            final Class<?> containerClass = binder.optionalClass("inspectorContainer");
            final Class<?> cScrollPaneClass = binder.optionalClass("scrollPane");
            final Class<?> cWidgetClass = binder.optionalClass("widget");
            if (mainFrameClass != null
                    && inspectorPaletteClass != null
                    && viewCtrlClass != null
                    && internalCtrlClass != null
                    && containerClass != null
                    && cScrollPaneClass != null
                    && cWidgetClass != null) {
                resolvedUpdateInspector = binder.optionalVirtual(
                        "packUpdateInspector", MethodType.methodType(void.class, Object.class, int.class));
                resolvedGetMainFrame = unreflectNoArg(packClass, "getMainFrameCtrl", Object.class);
                resolvedGetInspectorPalette = unreflectNoArg(mainFrameClass, "getPaletteCtrl_inspector", Object.class);
                resolvedGetViewCtrl = unreflectByReturn(inspectorPaletteClass, viewCtrlClass);
                resolvedInternalField = openUniqueFieldByType(viewCtrlClass, internalCtrlClass);
                resolvedScrollField = openUniqueFieldByType(internalCtrlClass, cScrollPaneClass);
                resolvedContainerField = openUniqueFieldByType(internalCtrlClass, containerClass);
                resolvedContainerWidget = unreflectByReturn(containerClass, cWidgetClass);
                resolvedWidgetJComponent = unreflectNoArg(cWidgetClass, "getJComponent", JComponent.class);
                resolvedScrollPaneSwing = unreflectNoArg(cScrollPaneClass, "getJScrollPane", JScrollPane.class);
            }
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

        nodeGetUserObject = binder.virtual("nodeGetUserObject", MethodType.methodType(Object.class, Object.class));
        nodeSetUserObject =
                binder.virtual("nodeSetUserObject", MethodType.methodType(void.class, Object.class, Object.class));
        nodeSetGuid = binder.virtual("nodeSetGuid", MethodType.methodType(void.class, Object.class, Object.class));
        nodeGetChildren = binder.virtual("nodeGetChildren", MethodType.methodType(List.class, Object.class));
        nodeSetChildren =
                binder.virtual("nodeSetChildren", MethodType.methodType(void.class, Object.class, List.class));
        nodeSetName = binder.virtual("nodeSetName", MethodType.methodType(void.class, Object.class, String.class));
        nodeSetVisible =
                binder.virtual("nodeSetVisible", MethodType.methodType(void.class, Object.class, Boolean.class));
        nodeSetLocked = binder.virtual("nodeSetLocked", MethodType.methodType(void.class, Object.class, Boolean.class));
        nodeSetId = binder.virtual("nodeSetId", MethodType.methodType(void.class, Object.class, Object.class));
    }

    DeformerTreeCustomObjectAdapter(
            final Function<String, Class<?>> classes,
            final Function<String, MethodHandle> handles,
            final Constructor<?> deformerGuidUuidCtor) {
        this.controllableSourceClass = classes.apply("controllableSourceClass");
        this.treeNodeBaseClass = classes.apply("treeNodeBaseClass");
        this.deformerGuidUuidCtor = deformerGuidUuidCtor;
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
        this.packUpdateDeformerPalette = handles.apply("packUpdateDeformerPalette");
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

    /** Injects registered synthetic objects into the freshly built Deformer tree hierarchy. */
    void onAfterBuildTree(final Object deformerPanel, final Object rootNode) throws Throwable {
        if (deformerPanel == null || rootNode == null) {
            return;
        }
        captureCompletePack(deformerPanel);
        if (!NativeDeformerTreeCustomObjectBridge.hasAnyObjects()) {
            return;
        }
        final Object modelSource = (Object) panelGetModelSource.invokeExact(deformerPanel);
        if (modelSource == null) {
            return;
        }
        final Object guid = (Object) modelSourceGetGuid.invokeExact(modelSource);
        if (guid == null) {
            return;
        }
        final String rawModelGuid = (String) guidGetUuidString.invokeExact(guid);
        final String modelGuid = CubismModelIdentity.resolveForModelSource(modelSource, rawModelGuid);
        final List<DeformerTreeSyntheticEntry> entries =
                NativeDeformerTreeCustomObjectBridge.entriesForModel(modelGuid);
        if (entries.isEmpty()) {
            return;
        }
        final Object model = (Object) panelGetModel.invokeExact(deformerPanel);
        if (model == null) {
            return;
        }
        final String filter = readSearchQuery(deformerPanel);
        final Object rootPartSource = modelSourceGetRootPart.invokeExact(modelSource);
        final Constructor<?> nodeCtor = resolveNodeMembers(rootNode.getClass());

        final Map<String, Object> nativeNodesByGuid = new HashMap<>();
        final IdentityHashMap<Object, Object> parentByNode = new IdentityHashMap<>();
        final Object[] fallbackHolder = new Object[] {rootPartSource};
        indexNativeNodes(rootNode, null, nativeNodesByGuid, parentByNode, fallbackHolder);
        final Object fallbackSource = fallbackHolder[0];

        final List<DeformerTreeSyntheticEntry> visibleEntries = new ArrayList<>();
        final Map<String, DeformerTreeSyntheticEntry> entriesById = new LinkedHashMap<>();
        final Map<String, Object> syntheticNodesById = new LinkedHashMap<>();
        for (final DeformerTreeSyntheticEntry entry : entries) {
            if (!matchesFilter(entry, filter)) {
                continue;
            }
            visibleEntries.add(entry);
            entriesById.put(entry.object().objectId(), entry);
        }
        if (visibleEntries.isEmpty()) {
            return;
        }

        for (final DeformerTreeSyntheticEntry entry : visibleEntries) {
            final Object syntheticNode = createSyntheticNode(nodeCtor, entry, model, fallbackSource);
            syntheticNodesById.put(entry.object().objectId(), syntheticNode);
        }

        // Step 1: Attach each synthetic node to its resolved parent (synthetic bone -> native deformer -> root).
        final IdentityHashMap<Object, List<PendingAddition>> additionsByParent = new IdentityHashMap<>();
        for (final DeformerTreeSyntheticEntry entry : visibleEntries) {
            final Object syntheticNode = syntheticNodesById.get(entry.object().objectId());
            final Object parentNode =
                    resolveParentNode(entry, rootNode, entriesById, syntheticNodesById, nativeNodesByGuid);
            parentByNode.put(syntheticNode, parentNode);
            additionsByParent
                    .computeIfAbsent(parentNode, ignored -> new ArrayList<>())
                    .add(new PendingAddition(entry, syntheticNode));
        }

        for (final Map.Entry<Object, List<PendingAddition>> batch : additionsByParent.entrySet()) {
            final Object parent = batch.getKey();
            final List<?> existing = (List<?>) nodeGetChildren.invokeExact(parent);
            final List<Object> merged = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
            for (final PendingAddition addition : batch.getValue()) {
                merged.add(addition.node());
            }
            nodeSetChildren.invokeExact(parent, merged);
        }

        // Step 2: Re-nest native children (deformers / ArtMeshes / ArtPaths) under synthetic bone deformers.
        final Set<Object> movedNativeNodes = new HashSet<>();
        for (final DeformerTreeSyntheticEntry entry : visibleEntries) {
            final List<String> childGuids = entry.object().childNativeObjectGuids();
            if (childGuids.isEmpty()) {
                continue;
            }
            final Object syntheticNode = syntheticNodesById.get(entry.object().objectId());
            final List<Object> attachedNativeChildren = new ArrayList<>();
            for (final String childGuid : childGuids) {
                final Object nativeNode = nativeNodesByGuid.get(childGuid);
                if (nativeNode == null || nativeNode == rootNode || movedNativeNodes.contains(nativeNode)) {
                    continue;
                }
                if (isAncestorOf(nativeNode, syntheticNode, parentByNode)) {
                    continue;
                }
                final Object previousParent = parentByNode.get(nativeNode);
                if (previousParent == null || previousParent == syntheticNode) {
                    continue;
                }
                removeChildNode(previousParent, nativeNode);
                parentByNode.put(nativeNode, syntheticNode);
                movedNativeNodes.add(nativeNode);
                attachedNativeChildren.add(nativeNode);
            }
            if (!attachedNativeChildren.isEmpty()) {
                final List<?> existing = (List<?>) nodeGetChildren.invokeExact(syntheticNode);
                final List<Object> merged = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
                merged.addAll(attachedNativeChildren);
                nodeSetChildren.invokeExact(syntheticNode, merged);
            }
        }
    }

    /** Wraps mouse, keyboard, and drag-and-drop handlers on the active Deformer table. */
    void onAfterAttachTable(final Object deformerPanel) throws Throwable {
        if (deformerPanel == null) {
            return;
        }
        captureCompletePack(deformerPanel);
        final Object treeTable = (Object) panelGetTreeTable.invokeExact(deformerPanel);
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
        wrapTableTransferHandler(table, tree);
    }

    /** Styles a rendered Deformer tree cell when {@code value} wraps a synthetic custom object. */
    void onAfterRenderCell(final Object renderedComponent, final Object value) throws Throwable {
        if (!(renderedComponent instanceof Component rendered)
                || value == null
                || !treeNodeBaseClass.isInstance(value)) {
            return;
        }
        final Object userObject = nodeGetUserObject.invokeExact(value);
        NativeDeformerTreeCustomObjectBridge.styleSyntheticRow(rendered, userObject);
    }

    /** Restores native Inspector viewport cleanly during bridge shutdown or reload. */
    void restoreInspectorOnClose() {
        if (activeInspectedKey.get() == null) {
            return;
        }
        final Runnable restore = () -> restoreNativeInspector(null, true);
        EdtDispatch.post("deformer tree restore inspector", restore);
    }

    /** Schedules one coalesced Deformer palette and active custom Inspector refresh on the EDT. */
    void requestDeformerPaletteRefresh() {
        if (!refreshQueued.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            refreshQueued.set(false);
            final Object pack = resolveCompletePack();
            if (pack != null) {
                try {
                    packUpdateDeformerPalette.invokeExact(pack, false);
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

    private void showCustomInspector(final DeformerTreeSyntheticEntry rawEntry) {
        if (rawEntry == null || inspectorScrollPaneField == null || cScrollPaneGetJScrollPane == null) {
            return;
        }
        final DeformerTreeSyntheticEntry entry = NativeDeformerTreeCustomObjectBridge.findEntry(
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
            final JComponent customView = NativeDeformerTreeCustomObjectBridge.buildInspectorComponent(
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
        final Optional<DeformerTreeSyntheticEntry> latest =
                NativeDeformerTreeCustomObjectBridge.findEntry(key.pluginId(), key.modelGuid(), key.objectId());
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

    private void captureCompletePack(final Object deformerPanel) throws Throwable {
        final Object pack = (Object) panelGetCompletePack.invokeExact(deformerPanel);
        if (pack != null) {
            lastCompletePack.set(new WeakReference<>(pack));
        }
    }

    private String readSearchQuery(final Object deformerPanel) throws Throwable {
        if (panelGetSearchField == null) {
            return "";
        }
        final Object searchField = (Object) panelGetSearchField.invokeExact(deformerPanel);
        if (searchField == null) {
            return "";
        }
        final String text = (String) searchFieldGetText.invokeExact(searchField);
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean matchesFilter(final DeformerTreeSyntheticEntry entry, final String lowerFilter) {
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
            throw new NoSuchMethodException("Missing Deformer tree node constructor on " + nodeClass.getName());
        }
        MethodHandle controllableSetter = null;
        for (final Method method : nodeClass.getMethods()) {
            if (!Modifier.isPublic(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != void.class
                    || method.getParameterCount() != 1) {
                continue;
            }
            if (method.getParameterTypes()[0] == controllableSourceClass) {
                controllableSetter = HostHandles.unreflect(method)
                        .asType(MethodType.methodType(void.class, Object.class, Object.class));
                break;
            }
        }
        cachedSetControllableSource = controllableSetter;
        cachedNodeCtor = matched;
        cachedNodeClass = nodeClass;
        return matched;
    }

    private Object createSyntheticNode(
            final Constructor<?> nodeCtor,
            final DeformerTreeSyntheticEntry entry,
            final Object model,
            final Object fallbackSource)
            throws Throwable {
        final Object node = dev.turboism.core.reflect.HostHandleBinder.newInstance(nodeCtor, entry, List.of(), model);
        nodeSetName.invokeExact(node, entry.formattedLabel());
        nodeSetVisible.invokeExact(node, Boolean.valueOf(entry.object().visible()));
        nodeSetLocked.invokeExact(node, Boolean.valueOf(entry.object().locked()));
        nodeSetUserObject.invokeExact(node, (Object) entry);
        final UUID syntheticUuid = UUID.nameUUIDFromBytes((SYNTHETIC_GUID_NAMESPACE
                        + entry.object().modelGuid()
                        + ":"
                        + entry.object().objectId())
                .getBytes(StandardCharsets.UTF_8));
        nodeSetGuid.invokeExact(
                node, dev.turboism.core.reflect.HostHandleBinder.newInstance(deformerGuidUuidCtor, syntheticUuid));
        nodeSetId.invokeExact(node, (Object) entry.object().objectId());
        // Initialize host lateinit controllable source slot so native renderers never throw.
        final MethodHandle controllableSetter = cachedSetControllableSource;
        if (controllableSetter != null && fallbackSource != null) {
            controllableSetter.invokeExact(node, fallbackSource);
        }
        return node;
    }

    private void indexNativeNodes(
            final Object node,
            final Object parent,
            final Map<String, Object> nativeNodesByGuid,
            final IdentityHashMap<Object, Object> parentByNode,
            final Object[] fallbackHolder)
            throws Throwable {
        if (parent != null) {
            parentByNode.put(node, parent);
        }
        final Object userObject = nodeGetUserObject.invokeExact(node);
        if (controllableSourceClass.isInstance(userObject)) {
            if (fallbackHolder[0] == null) {
                fallbackHolder[0] = userObject;
            }
            final Object guid = (Object) controllableGetGuid.invokeExact(userObject);
            if (guid != null) {
                final String uuid = (String) guidGetUuidString.invokeExact(guid);
                if (uuid != null && !uuid.isEmpty()) {
                    nativeNodesByGuid.put(uuid, node);
                }
            }
        }
        final List<?> children = (List<?>) nodeGetChildren.invokeExact(node);
        if (children != null) {
            for (final Object child : children) {
                if (child != null) {
                    indexNativeNodes(child, node, nativeNodesByGuid, parentByNode, fallbackHolder);
                }
            }
        }
    }

    private static Object resolveParentNode(
            final DeformerTreeSyntheticEntry entry,
            final Object rootNode,
            final Map<String, DeformerTreeSyntheticEntry> entriesById,
            final Map<String, Object> syntheticNodesById,
            final Map<String, Object> nativeNodesByGuid) {
        final Optional<String> parentObjectId = entry.object().parentObjectId();
        if (parentObjectId.isPresent()) {
            final String parentId = parentObjectId.get();
            final Object parentSynthetic = syntheticNodesById.get(parentId);
            if (parentSynthetic != null
                    && !wouldCreateSyntheticCycle(entry.object().objectId(), parentId, entriesById)) {
                return parentSynthetic;
            }
        }
        final Optional<String> parentNativeGuid = entry.object().parentNativeDeformerGuid();
        if (parentNativeGuid.isPresent()) {
            final Object parentNative = nativeNodesByGuid.get(parentNativeGuid.get());
            if (parentNative != null) {
                return parentNative;
            }
        }
        return rootNode;
    }

    private static boolean wouldCreateSyntheticCycle(
            final String objectId, final String candidateParentId, final Map<String, DeformerTreeSyntheticEntry> byId) {
        if (objectId.equals(candidateParentId)) {
            return true;
        }
        String cursor = candidateParentId;
        for (int depth = 0; depth < MAX_CYCLE_DEPTH && cursor != null; depth++) {
            final DeformerTreeSyntheticEntry current = byId.get(cursor);
            if (current == null) {
                return false;
            }
            final Optional<String> nextParent = current.object().parentObjectId();
            if (nextParent.isEmpty()) {
                return false;
            }
            if (objectId.equals(nextParent.get())) {
                return true;
            }
            cursor = nextParent.get();
        }
        return true;
    }

    private static boolean isAncestorOf(
            final Object potentialAncestor, final Object node, final IdentityHashMap<Object, Object> parentByNode) {
        Object cursor = node;
        for (int depth = 0; depth < MAX_CYCLE_DEPTH && cursor != null; depth++) {
            if (cursor == potentialAncestor) {
                return true;
            }
            cursor = parentByNode.get(cursor);
        }
        return false;
    }

    private void removeChildNode(final Object parentNode, final Object childToRemove) throws Throwable {
        final List<?> existing = (List<?>) nodeGetChildren.invokeExact(parentNode);
        if (existing == null || existing.isEmpty()) {
            return;
        }
        final List<Object> updated = new ArrayList<>(existing.size());
        boolean removed = false;
        for (final Object item : existing) {
            if (!removed && item == childToRemove) {
                removed = true;
                continue;
            }
            updated.add(item);
        }
        if (removed) {
            nodeSetChildren.invokeExact(parentNode, updated);
        }
    }

    private DeformerTreeSyntheticEntry syntheticEntryAtRow(final JTree tree, final int row) {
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
            return userObject instanceof DeformerTreeSyntheticEntry entry ? entry : null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Optional<String> nativeObjectGuidAtRow(final JTree tree, final int row) {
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
            if (!controllableSourceClass.isInstance(userObject)) {
                return Optional.empty();
            }
            final Object guid = (Object) controllableGetGuid.invokeExact(userObject);
            if (guid == null) {
                return Optional.empty();
            }
            final String uuid = (String) guidGetUuidString.invokeExact(guid);
            return uuid == null || uuid.isBlank() ? Optional.empty() : Optional.of(uuid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    private Optional<DeformerTreeParentTarget> parentTargetAtRow(
            final JTree tree, final int row, final String draggedObjectId) {
        if (row < 0) {
            return Optional.of(DeformerTreeParentTarget.root());
        }
        final DeformerTreeSyntheticEntry targetSynthetic = syntheticEntryAtRow(tree, row);
        if (targetSynthetic != null) {
            final String targetId = targetSynthetic.object().objectId();
            if (targetId.equals(draggedObjectId)) {
                return Optional.empty();
            }
            return Optional.of(DeformerTreeParentTarget.customObject(targetId));
        }
        final Optional<String> nativeGuid = nativeObjectGuidAtRow(tree, row);
        if (nativeGuid.isPresent()) {
            return Optional.of(DeformerTreeParentTarget.nativeObject(nativeGuid.get()));
        }
        return Optional.of(DeformerTreeParentTarget.root());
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

    private void wrapTableTransferHandler(final JTable table, final JTree tree) {
        final TransferHandler existing = table.getTransferHandler();
        if (existing instanceof SyntheticDropAwareTransferHandler || existing instanceof SyntheticOnlyTransferHandler) {
            return;
        }
        table.setTransferHandler(new SyntheticDropAwareTransferHandler(table, tree, existing));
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
                final DeformerTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    lastPressedNativeGuid.set(null);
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
                        NativeDeformerTreeCustomObjectBridge.showContextMenu(table, event.getX(), event.getY(), entry);
                    } else if (SwingUtilities.isLeftMouseButton(event)) {
                        if (col == COLUMN_VISIBLE) {
                            NativeDeformerTreeCustomObjectBridge.dispatchVisibilityToggled(
                                    entry, !entry.object().visible());
                        } else if (col == COLUMN_LOCKED) {
                            NativeDeformerTreeCustomObjectBridge.dispatchLockToggled(
                                    entry, !entry.object().locked());
                        } else {
                            NativeDeformerTreeCustomObjectBridge.dispatchSelected(entry);
                        }
                        showCustomInspector(entry);
                    }
                    event.consume();
                    return;
                }
                lastPressedNativeGuid.set(nativeObjectGuidAtRow(tree, row).orElse(null));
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
                final DeformerTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (activeSyntheticPress || entry != null) {
                    final boolean alreadyShown = popupShownOnPress;
                    activeSyntheticPress = false;
                    popupShownOnPress = false;
                    dragStarted = false;
                    if (entry != null
                            && !alreadyShown
                            && (event.isPopupTrigger() || SwingUtilities.isRightMouseButton(event))) {
                        table.setRowSelectionInterval(row, row);
                        NativeDeformerTreeCustomObjectBridge.showContextMenu(table, event.getX(), event.getY(), entry);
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
                final DeformerTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    if (SwingUtilities.isLeftMouseButton(event)
                            && event.getClickCount() == DOUBLE_CLICK_COUNT
                            && table.columnAtPoint(event.getPoint()) > COLUMN_LOCKED) {
                        NativeDeformerTreeCustomObjectBridge.dispatchActivated(entry);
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
                        final DeformerTreeSyntheticEntry entry = syntheticEntryAtRow(tree, table.getSelectedRow());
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
            final JTable table, final JTree tree, final DeformerTreeSyntheticEntry entry, final MouseEvent event) {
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
                final DeformerTreeSyntheticEntry entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    if (event.getKeyCode() == KeyEvent.VK_DELETE || event.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
                        NativeDeformerTreeCustomObjectBridge.dispatchDeleteRequested(entry);
                        event.consume();
                        return;
                    }
                    if (event.getKeyCode() == KeyEvent.VK_ENTER) {
                        NativeDeformerTreeCustomObjectBridge.dispatchActivated(entry);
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
                    final DeformerTreeSyntheticEntry entry = syntheticEntryAtRow(tree, table.getSelectedRow());
                    if (entry != null) {
                        showCustomInspector(entry);
                    } else if (activeInspectedKey.get() != null) {
                        restoreNativeInspector(null, true);
                    }
                });
            }
        }
    }

    /**
     * Wraps the native table {@link TransferHandler} so dragging a native deformer/drawable onto a
     * synthetic bone deformer attaches it as a child instead of failing inside native DnD logic.
     */
    private final class SyntheticDropAwareTransferHandler extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final TransferHandler delegate;

        private SyntheticDropAwareTransferHandler(
                final JTable table, final JTree tree, final TransferHandler delegate) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.delegate = delegate;
        }

        @Override
        public int getSourceActions(final JComponent component) {
            return delegate != null ? delegate.getSourceActions(component) : NONE;
        }

        @Override
        public void exportAsDrag(final JComponent component, final java.awt.event.InputEvent event, final int action) {
            if (delegate != null) {
                delegate.exportAsDrag(component, event, action);
            }
        }

        @Override
        public boolean canImport(final TransferSupport support) {
            if (support.isDrop()) {
                final JTable table = tableRef.get();
                final JTree tree = treeRef.get();
                if (table != null && tree != null) {
                    final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
                    final DeformerTreeSyntheticEntry targetSynthetic = syntheticEntryAtRow(tree, row);
                    if (targetSynthetic != null) {
                        final String draggedNativeGuid = lastPressedNativeGuid.get();
                        return draggedNativeGuid != null && !draggedNativeGuid.isBlank();
                    }
                }
            }
            return delegate != null && delegate.canImport(support);
        }

        @Override
        public boolean importData(final TransferSupport support) {
            if (support.isDrop()) {
                final JTable table = tableRef.get();
                final JTree tree = treeRef.get();
                if (table != null && tree != null) {
                    final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
                    final DeformerTreeSyntheticEntry targetSynthetic = syntheticEntryAtRow(tree, row);
                    if (targetSynthetic != null) {
                        final String draggedNativeGuid = lastPressedNativeGuid.getAndSet(null);
                        if (draggedNativeGuid != null && !draggedNativeGuid.isBlank()) {
                            NativeDeformerTreeCustomObjectBridge.dispatchNativeChildAttachRequested(
                                    targetSynthetic, draggedNativeGuid);
                            return true;
                        }
                        return false;
                    }
                }
            }
            return delegate != null && delegate.importData(support);
        }
    }

    /** Temporarily replaces the table transfer handler solely for the lifetime of a synthetic row drag. */
    private final class SyntheticOnlyTransferHandler extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final DeformerTreeSyntheticEntry draggedEntry;
        private final TransferHandler previousHandler;

        private SyntheticOnlyTransferHandler(
                final JTable table,
                final JTree tree,
                final DeformerTreeSyntheticEntry draggedEntry,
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
            return parentTargetAtRow(tree, row, draggedEntry.object().objectId())
                    .isPresent();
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
            final Optional<DeformerTreeParentTarget> target =
                    parentTargetAtRow(tree, row, draggedEntry.object().objectId());
            if (target.isEmpty()) {
                return false;
            }
            try {
                final Object data = support.getTransferable().getTransferData(SYNTHETIC_ENTRY_FLAVOR);
                if (data instanceof DeformerTreeSyntheticEntry entry) {
                    NativeDeformerTreeCustomObjectBridge.dispatchReparentRequested(entry, target.get());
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

    private record SyntheticEntryTransferable(DeformerTreeSyntheticEntry entry) implements Transferable {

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
        for (final Field field : dev.turboism.core.reflect.HostHandleBinder.declaredFields(owner)) {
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
        dev.turboism.core.reflect.HostHandleBinder.open(found);
        return found;
    }

    private static MethodHandle unreflectByReturn(final Class<?> owner, final Class<?> returnType)
            throws ReflectiveOperationException {
        Method found = null;
        for (final Method method : dev.turboism.core.reflect.HostHandleBinder.declaredMethods(owner)) {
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
        for (final Method method : dev.turboism.core.reflect.HostHandleBinder.declaredMethods(owner)) {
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
        final Method method = dev.turboism.core.reflect.HostHandleBinder.publicMethod(owner, name);
        return HostHandles.unreflect(method).asType(MethodType.methodType(expectedReturn, Object.class));
    }
}

package dev.turboism.adapter.cubism.customtree;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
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
import java.util.List;
import java.util.Locale;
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
 * Shared adapter core consolidating host handle binding, synthetic tree-node creation,
 * Inspector viewport switching, coalesced EDT palette refreshes, and Swing mouse/keyboard/DnD
 * interception for custom-object tree palettes.
 *
 * @param <E> synthetic tree entry type
 * @param <T> drag-and-drop reparent target type
 */
public final class CustomTreeAdapterCore<E, T> {

    private static final int COLUMN_VISIBLE = 0;
    private static final int COLUMN_LOCKED = 1;
    private static final int DOUBLE_CLICK_COUNT = 2;
    private static final int DRAG_START_THRESHOLD_PX = 4;
    private static final int IMMEDIATE_INSPECTOR_DELAY_MS = 0;

    /**
     * Static binding keys and palette metadata required by {@link CustomTreeAdapterCore}.
     *
     * @param panelClassKey binder class key for the palette panel
     * @param guidClassKey binder class key for the synthetic GUID value class
     * @param packUpdatePaletteKey binder virtual method key for refreshing the palette
     * @param syntheticGuidNamespace deterministic UUID namespace prefix
     * @param restoreInspectorLabel EDT task label used when restoring Inspector on close
     * @param missingNodeCtorPrefix error message prefix when the tree-node constructor is absent
     * @param entryClass runtime class of synthetic entry objects
     * @param syntheticEntryFlavor JVM-local {@link DataFlavor} for synthetic row drag-and-drop
     * @param extraNodeSetterParamType optional extra setter parameter type resolved on tree-node classes
     * @param <E> synthetic tree entry type
     */
    public record Config<E>(
            String panelClassKey,
            String guidClassKey,
            String packUpdatePaletteKey,
            String syntheticGuidNamespace,
            String restoreInspectorLabel,
            String missingNodeCtorPrefix,
            Class<E> entryClass,
            DataFlavor syntheticEntryFlavor,
            Class<?> extraNodeSetterParamType) {

        /**
         * Validates required configuration fields.
         *
         * @param panelClassKey binder class key for the palette panel
         * @param guidClassKey binder class key for the synthetic GUID value class
         * @param packUpdatePaletteKey binder virtual method key for refreshing the palette
         * @param syntheticGuidNamespace deterministic UUID namespace prefix
         * @param restoreInspectorLabel EDT task label used when restoring Inspector on close
         * @param missingNodeCtorPrefix error message prefix when the tree-node constructor is absent
         * @param entryClass runtime class of synthetic entry objects
         * @param syntheticEntryFlavor JVM-local {@link DataFlavor} for synthetic row drag-and-drop
         * @param extraNodeSetterParamType optional extra setter parameter type resolved on tree-node classes
         */
        public Config {
            Objects.requireNonNull(panelClassKey, "panelClassKey");
            Objects.requireNonNull(guidClassKey, "guidClassKey");
            Objects.requireNonNull(packUpdatePaletteKey, "packUpdatePaletteKey");
            Objects.requireNonNull(syntheticGuidNamespace, "syntheticGuidNamespace");
            Objects.requireNonNull(restoreInspectorLabel, "restoreInspectorLabel");
            Objects.requireNonNull(missingNodeCtorPrefix, "missingNodeCtorPrefix");
            Objects.requireNonNull(entryClass, "entryClass");
            Objects.requireNonNull(syntheticEntryFlavor, "syntheticEntryFlavor");
        }
    }

    /**
     * Palette-specific callbacks invoked by {@link CustomTreeAdapterCore}.
     *
     * @param <E> synthetic tree entry type
     * @param <T> drag-and-drop reparent target type
     */
    public interface TreeDelegate<E, T> {

        /**
         * Reports whether any custom objects are currently registered for this palette.
         *
         * @return {@code true} when at least one synthetic object exists
         */
        boolean hasAnyObjects();

        /**
         * Returns registered synthetic entries for the resolved model identity.
         *
         * @param modelGuid resolved model identity
         * @return ordered list of synthetic entries
         */
        List<E> entriesForModel(String modelGuid);

        /**
         * Looks up the latest snapshot of an entry by composite identity.
         *
         * @param pluginId owning plugin ID
         * @param modelGuid resolved model identity
         * @param objectId custom object ID
         * @return latest entry when still registered
         */
        Optional<E> findEntry(String pluginId, String modelGuid, String objectId);

        /**
         * Returns the owning plugin ID of {@code entry}.
         *
         * @param entry synthetic entry
         * @return plugin ID
         */
        String pluginId(E entry);

        /**
         * Returns the model GUID of {@code entry}.
         *
         * @param entry synthetic entry
         * @return model GUID
         */
        String modelGuid(E entry);

        /**
         * Returns the object ID of {@code entry}.
         *
         * @param entry synthetic entry
         * @return object ID
         */
        String objectId(E entry);

        /**
         * Returns the formatted display label of {@code entry}.
         *
         * @param entry synthetic entry
         * @return formatted label
         */
        String formattedLabel(E entry);

        /**
         * Returns the tooltip text of {@code entry}.
         *
         * @param entry synthetic entry
         * @return tooltip text
         */
        String tooltip(E entry);

        /**
         * Returns whether {@code entry} is currently visible.
         *
         * @param entry synthetic entry
         * @return visibility flag
         */
        boolean visible(E entry);

        /**
         * Returns whether {@code entry} is currently locked.
         *
         * @param entry synthetic entry
         * @return lock flag
         */
        boolean locked(E entry);

        /**
         * Populates {@code rootNode} with synthetic nodes for {@code entries}.
         *
         * @param core shared adapter core
         * @param rootNode freshly built native tree root node
         * @param entries registered entries for the model
         * @param model host model instance
         * @param rootPartSource root part fallback source
         * @param lowerFilter lowercase trimmed search query (empty when unfiltered)
         * @param nodeCtor resolved 3-arg native tree-node constructor
         * @throws Throwable on host reflection failure
         */
        void populateTree(
                CustomTreeAdapterCore<E, T> core,
                Object rootNode,
                List<E> entries,
                Object model,
                Object rootPartSource,
                String lowerFilter,
                Constructor<?> nodeCtor)
                throws Throwable;

        /**
         * Applies custom row styling when {@code userObject} is a synthetic entry.
         *
         * @param rendered rendered Swing cell component
         * @param userObject node user object
         */
        void styleSyntheticRow(Component rendered, Object userObject);

        /**
         * Builds the custom Inspector Swing component for {@code entry}.
         *
         * @param entry synthetic entry
         * @param refreshCallback callback triggering an Inspector refresh
         * @return custom Inspector component, or {@code null} if unavailable
         */
        JComponent buildInspectorComponent(E entry, Runnable refreshCallback);

        /**
         * Shows the context menu for {@code entry} at {@code (x, y)}.
         *
         * @param table host tree-table
         * @param x click X coordinate
         * @param y click Y coordinate
         * @param entry synthetic entry
         */
        void showContextMenu(JTable table, int x, int y, E entry);

        /**
         * Dispatches a visibility toggle event.
         *
         * @param entry synthetic entry
         * @param nextVisible toggled visibility state
         */
        void dispatchVisibilityToggled(E entry, boolean nextVisible);

        /**
         * Dispatches a lock toggle event.
         *
         * @param entry synthetic entry
         * @param nextLocked toggled lock state
         */
        void dispatchLockToggled(E entry, boolean nextLocked);

        /**
         * Dispatches a selection event.
         *
         * @param entry synthetic entry
         */
        void dispatchSelected(E entry);

        /**
         * Dispatches an activation (double-click / Enter) event.
         *
         * @param entry synthetic entry
         */
        void dispatchActivated(E entry);

        /**
         * Dispatches a delete-requested (Delete / Backspace) event.
         *
         * @param entry synthetic entry
         */
        void dispatchDeleteRequested(E entry);

        /**
         * Resolves a valid reparent drop target at {@code row} for {@code draggedEntry}.
         *
         * @param tree host JTree
         * @param row drop row index
         * @param draggedEntry entry being dragged
         * @return resolved target when drop is valid
         */
        Optional<T> dropTargetAtRow(JTree tree, int row, E draggedEntry);

        /**
         * Dispatches a reparent request after a synthetic row drop completes.
         *
         * @param entry dragged synthetic entry
         * @param target resolved drop target
         */
        void dispatchReparentRequested(E entry, T target);

        /**
         * Initializes optional palette-specific node members (such as visual metadata) after
         * common synthetic node fields are populated.
         *
         * @param node newly created synthetic tree node
         * @param model host model instance
         * @param fallbackSource fallback native controllable source
         * @param extraSetter optional resolved extra setter handle (may be {@code null})
         * @throws Throwable on host reflection failure
         */
        default void initializeExtraNodeMembers(
                final Object node, final Object model, final Object fallbackSource, final MethodHandle extraSetter)
                throws Throwable {}

        /**
         * Reports whether native rows can be dragged and dropped onto synthetic rows.
         *
         * @return {@code true} to wrap the table's {@link TransferHandler} for native-to-synthetic drops
         */
        default boolean supportsNativeDropOntoSynthetic() {
            return false;
        }

        /** Called when a synthetic row receives a mouse press. */
        default void onSyntheticRowPressed() {}

        /**
         * Called when a non-synthetic row receives a mouse press.
         *
         * @param tree host JTree
         * @param row pressed row index
         */
        default void onNativeRowPressed(final JTree tree, final int row) {}

        /**
         * Reports whether a native drag can be dropped onto {@code targetSynthetic}.
         *
         * @param targetSynthetic target synthetic row entry
         * @return {@code true} when drop is allowed
         */
        default boolean canImportNativeDropOntoSynthetic(final E targetSynthetic) {
            return false;
        }

        /**
         * Imports a native drag dropped onto {@code targetSynthetic}.
         *
         * @param targetSynthetic target synthetic row entry
         * @return {@code true} when import succeeded
         */
        default boolean importNativeDropOntoSynthetic(final E targetSynthetic) {
            return false;
        }
    }

    private record InspectedKey(String pluginId, String modelGuid, String objectId) {}

    private final Config<E> config;
    private final TreeDelegate<E, T> delegate;
    private final Class<?> controllableSourceClass;
    private final Class<?> treeNodeBaseClass;
    private final Constructor<?> guidUuidCtor;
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
    private final MethodHandle packUpdatePalette;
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

    private volatile Constructor<?> cachedNodeCtor;
    private volatile MethodHandle cachedSetControllableSource;
    private volatile MethodHandle cachedExtraNodeSetter;
    private volatile Class<?> cachedNodeClass;

    /**
     * Binds all shared Cubism host handles using {@code binder}.
     *
     * @param binder version-scoped host handle binder
     * @param config palette configuration
     * @param delegate palette-specific callbacks
     * @throws ReflectiveOperationException when mandatory host members cannot be resolved
     */
    public CustomTreeAdapterCore(
            final HostHandleBinder binder, final Config<E> config, final TreeDelegate<E, T> delegate)
            throws ReflectiveOperationException {
        Objects.requireNonNull(binder, "binder");
        this.config = Objects.requireNonNull(config, "config");
        this.delegate = Objects.requireNonNull(delegate, "delegate");

        final Class<?> appCtrlClass = binder.loadClass("appCtrl");
        final Class<?> panelClass = binder.loadClass(config.panelClassKey());
        final Class<?> modelSourceClass = binder.loadClass("modelSource");
        final Class<?> cModelClass = binder.loadClass("model");
        this.controllableSourceClass = binder.loadClass("controllableSource");
        final Class<?> guidClass = binder.loadClass(config.guidClassKey());
        this.guidUuidCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(guidClass, UUID.class);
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
        packUpdatePalette = binder.virtual(
                config.packUpdatePaletteKey(), MethodType.methodType(void.class, Object.class, boolean.class));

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

    /**
     * Creates an adapter core backed by explicit stub classes and handles for unit testing.
     *
     * @param classes class lookup function
     * @param handles handle lookup function
     * @param guidUuidCtor constructor accepting a single {@link UUID}
     * @param config palette configuration
     * @param delegate palette-specific callbacks
     */
    public CustomTreeAdapterCore(
            final Function<String, Class<?>> classes,
            final Function<String, MethodHandle> handles,
            final Constructor<?> guidUuidCtor,
            final Config<E> config,
            final TreeDelegate<E, T> delegate) {
        this.config = Objects.requireNonNull(config, "config");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.controllableSourceClass = classes.apply("controllableSourceClass");
        this.treeNodeBaseClass = classes.apply("treeNodeBaseClass");
        this.guidUuidCtor = guidUuidCtor;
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
        this.packUpdatePalette = handles.apply(config.packUpdatePaletteKey());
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

    /**
     * Captures the active complete pack, resolves the current model identity, and delegates
     * synthetic node injection into {@code rootNode}.
     *
     * @param panel host palette panel instance
     * @param rootNode freshly built native tree root node
     * @throws Throwable on host reflection failure
     */
    public void onAfterBuildTree(final Object panel, final Object rootNode) throws Throwable {
        if (panel == null || rootNode == null) {
            return;
        }
        captureCompletePack(panel);
        if (!delegate.hasAnyObjects()) {
            return;
        }
        final Object modelSource = (Object) panelGetModelSource.invokeExact(panel);
        if (modelSource == null) {
            return;
        }
        final Object guid = (Object) modelSourceGetGuid.invokeExact(modelSource);
        if (guid == null) {
            return;
        }
        final String rawModelGuid = (String) guidGetUuidString.invokeExact(guid);
        final String modelGuid = CubismModelIdentity.resolveForModelSource(modelSource, rawModelGuid);
        final List<E> entries = delegate.entriesForModel(modelGuid);
        if (entries.isEmpty()) {
            return;
        }
        final Object model = (Object) panelGetModel.invokeExact(panel);
        if (model == null) {
            return;
        }
        final String filter = readSearchQuery(panel);
        final Object rootPartSource = modelSourceGetRootPart.invokeExact(modelSource);
        final Constructor<?> nodeCtor = resolveNodeMembers(rootNode.getClass());
        delegate.populateTree(this, rootNode, entries, model, rootPartSource, filter, nodeCtor);
    }

    /**
     * Wraps mouse, keyboard, and optional drop-aware transfer handlers on the active palette table.
     *
     * @param panel host palette panel instance
     * @throws Throwable on host reflection failure
     */
    public void onAfterAttachTable(final Object panel) throws Throwable {
        if (panel == null) {
            return;
        }
        captureCompletePack(panel);
        final Object treeTable = (Object) panelGetTreeTable.invokeExact(panel);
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
        if (delegate.supportsNativeDropOntoSynthetic()) {
            wrapTableTransferHandler(table, tree);
        }
    }

    /**
     * Styles a rendered tree cell when {@code value} wraps a synthetic custom object.
     *
     * @param renderedComponent rendered Swing component
     * @param value tree node value passed to the renderer
     * @throws Throwable on host reflection failure
     */
    public void onAfterRenderCell(final Object renderedComponent, final Object value) throws Throwable {
        if (!(renderedComponent instanceof Component rendered)
                || value == null
                || !treeNodeBaseClass.isInstance(value)) {
            return;
        }
        final Object userObject = nodeGetUserObject.invokeExact(value);
        delegate.styleSyntheticRow(rendered, userObject);
    }

    /**
     * Reports whether {@code treeNode} wraps a synthetic custom object entry of {@code entryClass}.
     *
     * @param treeNode candidate tree node
     * @return {@code true} when {@code treeNode} holds a synthetic entry
     * @throws Throwable on host reflection failure
     */
    public boolean isSyntheticNode(final Object treeNode) throws Throwable {
        if (treeNode == null || !treeNodeBaseClass.isInstance(treeNode)) {
            return false;
        }
        return config.entryClass().isInstance(nodeGetUserObject.invokeExact(treeNode));
    }

    /**
     * Restores the native Inspector viewport immediately before Cubism renders a native selection.
     *
     * @param inspectorCtrl host Inspector internal controller
     * @param selectionList host selection list
     */
    public void onBeforeInspectorUpdate(final Object inspectorCtrl, final Object selectionList) {
        if (inspectorCtrl != null) {
            lastInspectorCtrl.set(new WeakReference<>(inspectorCtrl));
        }
        if (activeInspectedKey.get() != null) {
            restoreNativeInspector(inspectorCtrl, false);
        }
    }

    /** Restores native Inspector viewport cleanly during bridge shutdown or reload. */
    public void restoreInspectorOnClose() {
        if (activeInspectedKey.get() == null) {
            return;
        }
        final Runnable restore = () -> restoreNativeInspector(null, true);
        EdtDispatch.post(config.restoreInspectorLabel(), restore);
    }

    /** Schedules one coalesced palette and active custom Inspector refresh on the Swing EDT. */
    public void requestPaletteRefresh() {
        if (!refreshQueued.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            refreshQueued.set(false);
            final Object pack = resolveCompletePack();
            if (pack != null) {
                try {
                    packUpdatePalette.invokeExact(pack, false);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
            refreshActiveCustomInspector();
        });
    }

    /**
     * Tests whether {@code entry} matches the lowercase search filter.
     *
     * @param entry synthetic entry
     * @param lowerFilter lowercase trimmed search query
     * @return {@code true} when the entry should remain visible
     */
    public boolean matchesFilter(final E entry, final String lowerFilter) {
        if (lowerFilter.isEmpty()) {
            return true;
        }
        if (delegate.formattedLabel(entry).toLowerCase(Locale.ROOT).contains(lowerFilter)) {
            return true;
        }
        return delegate.tooltip(entry).toLowerCase(Locale.ROOT).contains(lowerFilter);
    }

    /**
     * Constructs and initializes a native tree node carrying {@code entry}.
     *
     * @param nodeCtor resolved 3-arg native tree-node constructor
     * @param entry synthetic entry payload
     * @param model host model instance
     * @param fallbackSource fallback native controllable source
     * @return initialized native tree node
     * @throws Throwable on host reflection failure
     */
    public Object createSyntheticNode(
            final Constructor<?> nodeCtor, final E entry, final Object model, final Object fallbackSource)
            throws Throwable {
        final Object node = dev.turboism.core.reflect.HostHandleBinder.newInstance(nodeCtor, entry, List.of(), model);
        nodeSetName.invokeExact(node, delegate.formattedLabel(entry));
        nodeSetVisible.invokeExact(node, Boolean.valueOf(delegate.visible(entry)));
        nodeSetLocked.invokeExact(node, Boolean.valueOf(delegate.locked(entry)));
        nodeSetUserObject.invokeExact(node, (Object) entry);
        final UUID syntheticUuid = UUID.nameUUIDFromBytes(
                (config.syntheticGuidNamespace() + delegate.modelGuid(entry) + ":" + delegate.objectId(entry))
                        .getBytes(StandardCharsets.UTF_8));
        nodeSetGuid.invokeExact(
                node, dev.turboism.core.reflect.HostHandleBinder.newInstance(guidUuidCtor, syntheticUuid));
        nodeSetId.invokeExact(node, (Object) delegate.objectId(entry));
        final MethodHandle controllableSetter = cachedSetControllableSource;
        if (controllableSetter != null && fallbackSource != null) {
            controllableSetter.invokeExact(node, fallbackSource);
        }
        delegate.initializeExtraNodeMembers(node, model, fallbackSource, cachedExtraNodeSetter);
        return node;
    }

    /**
     * Returns whether {@code candidate} is an instance of the bound tree-node base class.
     *
     * @param candidate object to test
     * @return {@code true} when {@code candidate} is a host tree node
     */
    public boolean isTreeNode(final Object candidate) {
        return candidate != null && treeNodeBaseClass.isInstance(candidate);
    }

    /**
     * Returns whether {@code candidate} is an instance of the bound controllable-source class.
     *
     * @param candidate object to test
     * @return {@code true} when {@code candidate} is a host controllable source
     */
    public boolean isControllableSource(final Object candidate) {
        return candidate != null && controllableSourceClass.isInstance(candidate);
    }

    /**
     * Reads the user object stored on a host tree node.
     *
     * @param node host tree node
     * @return node user object
     * @throws Throwable on host reflection failure
     */
    public Object nodeGetUserObject(final Object node) throws Throwable {
        return nodeGetUserObject.invokeExact(node);
    }

    /**
     * Reads the child list of a host tree node.
     *
     * @param node host tree node
     * @return child list (may be {@code null})
     * @throws Throwable on host reflection failure
     */
    public List<?> nodeGetChildren(final Object node) throws Throwable {
        return (List<?>) nodeGetChildren.invokeExact(node);
    }

    /**
     * Replaces the child list of a host tree node.
     *
     * @param node host tree node
     * @param children replacement child list
     * @throws Throwable on host reflection failure
     */
    public void nodeSetChildren(final Object node, final List<Object> children) throws Throwable {
        nodeSetChildren.invokeExact(node, children);
    }

    /**
     * Removes {@code childToRemove} by identity from {@code parentNode}'s child list.
     *
     * @param parentNode host parent tree node
     * @param childToRemove child node to remove
     * @throws Throwable on host reflection failure
     */
    public void removeChildNode(final Object parentNode, final Object childToRemove) throws Throwable {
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

    /**
     * Extracts the UUID string of a host controllable source object.
     *
     * @param controllableSource host controllable source
     * @return UUID string, or {@code null} if absent
     * @throws Throwable on host reflection failure
     */
    public String controllableGuid(final Object controllableSource) throws Throwable {
        if (!isControllableSource(controllableSource)) {
            return null;
        }
        final Object guid = (Object) controllableGetGuid.invokeExact(controllableSource);
        if (guid == null) {
            return null;
        }
        return (String) guidGetUuidString.invokeExact(guid);
    }

    /**
     * Returns the synthetic entry at {@code row} in {@code tree}, or {@code null} for native rows.
     *
     * @param tree host JTree
     * @param row row index
     * @return synthetic entry or {@code null}
     */
    public E syntheticEntryAtRow(final JTree tree, final int row) {
        final Object userObject = userObjectAtRow(tree, row);
        return config.entryClass().isInstance(userObject) ? config.entryClass().cast(userObject) : null;
    }

    /**
     * Returns the node user object at {@code row} in {@code tree}, or {@code null} if unavailable.
     *
     * @param tree host JTree
     * @param row row index
     * @return user object or {@code null}
     */
    public Object userObjectAtRow(final JTree tree, final int row) {
        if (row < 0) {
            return null;
        }
        final TreePath path = tree.getPathForRow(row);
        if (path == null) {
            return null;
        }
        final Object node = path.getLastPathComponent();
        if (!isTreeNode(node)) {
            return null;
        }
        try {
            return nodeGetUserObject.invokeExact(node);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Returns the native controllable-source UUID string at {@code row} in {@code tree}.
     *
     * @param tree host JTree
     * @param row row index
     * @return native object GUID when present
     */
    public Optional<String> nativeObjectGuidAtRow(final JTree tree, final int row) {
        final Object userObject = userObjectAtRow(tree, row);
        if (!isControllableSource(userObject)) {
            return Optional.empty();
        }
        try {
            final String uuid = controllableGuid(userObject);
            return uuid == null || uuid.isBlank() ? Optional.empty() : Optional.of(uuid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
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

    private void showCustomInspector(final E rawEntry) {
        if (rawEntry == null || inspectorScrollPaneField == null || cScrollPaneGetJScrollPane == null) {
            return;
        }
        final E entry = delegate.findEntry(
                        delegate.pluginId(rawEntry), delegate.modelGuid(rawEntry), delegate.objectId(rawEntry))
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
            final JComponent customView = delegate.buildInspectorComponent(entry, this::refreshActiveCustomInspector);
            if (customView == null) {
                return;
            }
            final InspectedKey nextKey =
                    new InspectedKey(delegate.pluginId(entry), delegate.modelGuid(entry), delegate.objectId(entry));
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
        final Optional<E> latest = delegate.findEntry(key.pluginId(), key.modelGuid(), key.objectId());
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

    private void captureCompletePack(final Object panel) throws Throwable {
        final Object pack = (Object) panelGetCompletePack.invokeExact(panel);
        if (pack != null) {
            lastCompletePack.set(new WeakReference<>(pack));
        }
    }

    private String readSearchQuery(final Object panel) throws Throwable {
        if (panelGetSearchField == null) {
            return "";
        }
        final Object searchField = (Object) panelGetSearchField.invokeExact(panel);
        if (searchField == null) {
            return "";
        }
        final String text = (String) searchFieldGetText.invokeExact(searchField);
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
    }

    private Constructor<?> resolveNodeMembers(final Class<?> nodeClass) throws ReflectiveOperationException {
        final Constructor<?> ctor = cachedNodeCtor;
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
            throw new NoSuchMethodException(config.missingNodeCtorPrefix() + nodeClass.getName());
        }
        MethodHandle controllableSetter = null;
        MethodHandle extraSetter = null;
        final Class<?> extraParamType = config.extraNodeSetterParamType();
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
            } else if (extraParamType != null && paramType == extraParamType) {
                extraSetter = HostHandles.unreflect(method)
                        .asType(MethodType.methodType(void.class, Object.class, Object.class));
            }
        }
        cachedSetControllableSource = controllableSetter;
        cachedExtraNodeSetter = extraSetter;
        cachedNodeCtor = matched;
        cachedNodeClass = nodeClass;
        return matched;
    }

    private void wrapTableMouseListeners(final JTable table, final JTree tree) {
        final MouseListener[] existingMouse = table.getMouseListeners();
        for (final MouseListener listener : existingMouse) {
            if (listener instanceof CustomTreeAdapterCore<?, ?>.SyntheticAwareMouseBridge) {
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
            if (listener instanceof CustomTreeAdapterCore<?, ?>.SyntheticAwareKeyBridge) {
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
        if (existing instanceof CustomTreeAdapterCore<?, ?>.SyntheticDropAwareTransferHandler
                || existing instanceof CustomTreeAdapterCore<?, ?>.SyntheticOnlyTransferHandler) {
            return;
        }
        table.setTransferHandler(new SyntheticDropAwareTransferHandler(table, tree, existing));
    }

    private void startSyntheticDrag(final JTable table, final JTree tree, final E entry, final MouseEvent event) {
        final TransferHandler previous = table.getTransferHandler();
        final TransferHandler syntheticHandler = new SyntheticOnlyTransferHandler(table, tree, entry, previous);
        table.setTransferHandler(syntheticHandler);
        syntheticHandler.exportAsDrag(table, event, TransferHandler.MOVE);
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
                final E entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    delegate.onSyntheticRowPressed();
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
                        delegate.showContextMenu(table, event.getX(), event.getY(), entry);
                    } else if (SwingUtilities.isLeftMouseButton(event)) {
                        if (col == COLUMN_VISIBLE) {
                            delegate.dispatchVisibilityToggled(entry, !delegate.visible(entry));
                        } else if (col == COLUMN_LOCKED) {
                            delegate.dispatchLockToggled(entry, !delegate.locked(entry));
                        } else {
                            delegate.dispatchSelected(entry);
                        }
                        showCustomInspector(entry);
                    }
                    event.consume();
                    return;
                }
                delegate.onNativeRowPressed(tree, row);
            }
            activeSyntheticPress = false;
            popupShownOnPress = false;
            dragStarted = false;
            if (activeInspectedKey.get() != null) {
                restoreNativeInspector(null, true);
            }
            for (final MouseListener mouseDelegate : mouseDelegates) {
                mouseDelegate.mousePressed(event);
            }
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table != null && tree != null) {
                final int row = table.rowAtPoint(event.getPoint());
                final E entry = syntheticEntryAtRow(tree, row);
                if (activeSyntheticPress || entry != null) {
                    final boolean alreadyShown = popupShownOnPress;
                    activeSyntheticPress = false;
                    popupShownOnPress = false;
                    dragStarted = false;
                    if (entry != null
                            && !alreadyShown
                            && (event.isPopupTrigger() || SwingUtilities.isRightMouseButton(event))) {
                        table.setRowSelectionInterval(row, row);
                        delegate.showContextMenu(table, event.getX(), event.getY(), entry);
                    }
                    event.consume();
                    return;
                }
            }
            for (final MouseListener mouseDelegate : mouseDelegates) {
                mouseDelegate.mouseReleased(event);
            }
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table != null && tree != null) {
                final int row = table.rowAtPoint(event.getPoint());
                final E entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    if (SwingUtilities.isLeftMouseButton(event)
                            && event.getClickCount() == DOUBLE_CLICK_COUNT
                            && table.columnAtPoint(event.getPoint()) > COLUMN_LOCKED) {
                        delegate.dispatchActivated(entry);
                    }
                    event.consume();
                    return;
                }
            }
            for (final MouseListener mouseDelegate : mouseDelegates) {
                mouseDelegate.mouseClicked(event);
            }
        }

        @Override
        public void mouseEntered(final MouseEvent event) {
            for (final MouseListener mouseDelegate : mouseDelegates) {
                mouseDelegate.mouseEntered(event);
            }
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            for (final MouseListener mouseDelegate : mouseDelegates) {
                mouseDelegate.mouseExited(event);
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
                        final E entry = syntheticEntryAtRow(tree, table.getSelectedRow());
                        if (entry != null) {
                            dragStarted = true;
                            startSyntheticDrag(table, tree, entry, event);
                        }
                    }
                }
                event.consume();
                return;
            }
            for (final MouseMotionListener motionDelegate : motionDelegates) {
                motionDelegate.mouseDragged(event);
            }
        }

        @Override
        public void mouseMoved(final MouseEvent event) {
            for (final MouseMotionListener motionDelegate : motionDelegates) {
                motionDelegate.mouseMoved(event);
            }
        }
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
                final E entry = syntheticEntryAtRow(tree, row);
                if (entry != null) {
                    if (event.getKeyCode() == KeyEvent.VK_DELETE || event.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
                        delegate.dispatchDeleteRequested(entry);
                        event.consume();
                        return;
                    }
                    if (event.getKeyCode() == KeyEvent.VK_ENTER) {
                        delegate.dispatchActivated(entry);
                        event.consume();
                        return;
                    }
                }
            }
            for (final KeyListener keyDelegate : delegates) {
                keyDelegate.keyPressed(event);
            }
        }

        @Override
        public void keyTyped(final KeyEvent event) {
            for (final KeyListener keyDelegate : delegates) {
                keyDelegate.keyTyped(event);
            }
        }

        @Override
        public void keyReleased(final KeyEvent event) {
            for (final KeyListener keyDelegate : delegates) {
                keyDelegate.keyReleased(event);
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
                    final E entry = syntheticEntryAtRow(tree, table.getSelectedRow());
                    if (entry != null) {
                        showCustomInspector(entry);
                    } else if (activeInspectedKey.get() != null) {
                        restoreNativeInspector(null, true);
                    }
                });
            }
        }
    }

    private final class SyntheticDropAwareTransferHandler extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final TransferHandler delegateHandler;

        private SyntheticDropAwareTransferHandler(
                final JTable table, final JTree tree, final TransferHandler delegateHandler) {
            this.tableRef = new WeakReference<>(table);
            this.treeRef = new WeakReference<>(tree);
            this.delegateHandler = delegateHandler;
        }

        @Override
        public int getSourceActions(final JComponent component) {
            return delegateHandler != null ? delegateHandler.getSourceActions(component) : NONE;
        }

        @Override
        public void exportAsDrag(final JComponent component, final java.awt.event.InputEvent event, final int action) {
            if (delegateHandler != null) {
                delegateHandler.exportAsDrag(component, event, action);
            }
        }

        @Override
        public boolean canImport(final TransferSupport support) {
            if (support.isDrop()) {
                final JTable table = tableRef.get();
                final JTree tree = treeRef.get();
                if (table != null && tree != null) {
                    final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
                    final E targetSynthetic = syntheticEntryAtRow(tree, row);
                    if (targetSynthetic != null) {
                        return delegate.canImportNativeDropOntoSynthetic(targetSynthetic);
                    }
                }
            }
            return delegateHandler != null && delegateHandler.canImport(support);
        }

        @Override
        public boolean importData(final TransferSupport support) {
            if (support.isDrop()) {
                final JTable table = tableRef.get();
                final JTree tree = treeRef.get();
                if (table != null && tree != null) {
                    final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
                    final E targetSynthetic = syntheticEntryAtRow(tree, row);
                    if (targetSynthetic != null) {
                        return delegate.importNativeDropOntoSynthetic(targetSynthetic);
                    }
                }
            }
            return delegateHandler != null && delegateHandler.importData(support);
        }
    }

    private final class SyntheticOnlyTransferHandler extends TransferHandler {

        private final WeakReference<JTable> tableRef;
        private final WeakReference<JTree> treeRef;
        private final E draggedEntry;
        private final TransferHandler previousHandler;

        private SyntheticOnlyTransferHandler(
                final JTable table, final JTree tree, final E draggedEntry, final TransferHandler previousHandler) {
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
            if (!support.isDataFlavorSupported(config.syntheticEntryFlavor()) || !support.isDrop()) {
                return false;
            }
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table == null || tree == null) {
                return false;
            }
            final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
            return delegate.dropTargetAtRow(tree, row, draggedEntry).isPresent();
        }

        @Override
        public boolean importData(final TransferSupport support) {
            if (!support.isDataFlavorSupported(config.syntheticEntryFlavor()) || !support.isDrop()) {
                return false;
            }
            final JTable table = tableRef.get();
            final JTree tree = treeRef.get();
            if (table == null || tree == null) {
                return false;
            }
            final int row = table.rowAtPoint(support.getDropLocation().getDropPoint());
            final Optional<T> target = delegate.dropTargetAtRow(tree, row, draggedEntry);
            if (target.isEmpty()) {
                return false;
            }
            try {
                final Object data = support.getTransferable().getTransferData(config.syntheticEntryFlavor());
                if (config.entryClass().isInstance(data)) {
                    delegate.dispatchReparentRequested(config.entryClass().cast(data), target.get());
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

    private final class SyntheticEntryTransferable implements Transferable {

        private final E entry;

        private SyntheticEntryTransferable(final E entry) {
            this.entry = entry;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[] {config.syntheticEntryFlavor()};
        }

        @Override
        public boolean isDataFlavorSupported(final DataFlavor flavor) {
            return config.syntheticEntryFlavor().equals(flavor);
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

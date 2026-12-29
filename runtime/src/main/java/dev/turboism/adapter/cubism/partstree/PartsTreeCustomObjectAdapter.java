package dev.turboism.adapter.cubism.partstree;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.customtree.CustomTreeAdapterCore;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.ui.partstree.NativePartsTreeCustomObjectBridge;
import dev.turboism.ui.partstree.PartsTreeSyntheticEntry;
import java.awt.Component;
import java.awt.datatransfer.DataFlavor;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTree;

/**
 * Injects synthetic custom object nodes into the Cubism Parts palette UI tree and routes Swing
 * rendering, mouse, keyboard, and drag-and-drop events safely around native Parts listeners.
 */
final class PartsTreeCustomObjectAdapter {

    private static final String HOST_BINDINGS = "parts-tree-custom-object";

    private static final DataFlavor SYNTHETIC_ENTRY_FLAVOR = new DataFlavor(
            DataFlavor.javaJVMLocalObjectMimeType + ";class=" + PartsTreeSyntheticEntry.class.getName(),
            "Turboism Parts Tree Custom Object");

    private record PendingAddition(PartsTreeSyntheticEntry entry, Object node) {}

    private final Class<?> partSourceClass;
    private final Constructor<?> visualMetaCtor;
    private final MethodHandle partGetId;
    private final MethodHandle partIdGetString;
    private final CustomTreeAdapterCore<PartsTreeSyntheticEntry, PartId> core;

    PartsTreeCustomObjectAdapter(final ClassLoader loader) throws ReflectiveOperationException {
        this(loader, PartsTreeCustomObjectHostProfile.defaultProfile());
    }

    PartsTreeCustomObjectAdapter(final ClassLoader loader, final PartsTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(profile, "profile");
        final HostHandleBinder binder = HostHandleBinder.forVersion(HOST_BINDINGS, profile.hostVersion(), loader);
        this.partSourceClass = binder.loadClass("partSource");
        final Class<?> controllableSourceClass = binder.loadClass("controllableSource");
        final Class<?> cModelClass = binder.loadClass("model");
        Class<?> resolvedVisualMeta = binder.optionalClass("visualMeta");
        Constructor<?> resolvedVisualMetaCtor = null;
        if (resolvedVisualMeta != null) {
            try {
                resolvedVisualMetaCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(
                        resolvedVisualMeta, controllableSourceClass, cModelClass);
            } catch (final ReflectiveOperationException ignored) {
                resolvedVisualMeta = null;
            }
        }
        this.visualMetaCtor = resolvedVisualMetaCtor;
        this.partGetId = HostHandles.unreflect(dev.turboism.core.reflect.HostHandleBinder.publicMethod(
                        partSourceClass, hostSymbol("controllableSource.getId")))
                .asType(MethodType.methodType(Object.class, Object.class));
        this.partIdGetString = binder.virtual("partIdGetString", MethodType.methodType(String.class, Object.class));
        this.core = new CustomTreeAdapterCore<>(binder, coreConfig(resolvedVisualMeta), new PartsTreeDelegate());
    }

    PartsTreeCustomObjectAdapter(
            final Function<String, Class<?>> classes,
            final Function<String, MethodHandle> handles,
            final Constructor<?> partGuidUuidCtor) {
        this.partSourceClass = classes.apply("partSourceClass");
        this.visualMetaCtor = null;
        this.partGetId = handles.apply("partGetId");
        this.partIdGetString = handles.apply("partIdGetString");
        this.core = new CustomTreeAdapterCore<>(
                classes, handles, partGuidUuidCtor, coreConfig(null), new PartsTreeDelegate());
    }

    private static CustomTreeAdapterCore.Config<PartsTreeSyntheticEntry> coreConfig(final Class<?> visualMetaClass) {
        return new CustomTreeAdapterCore.Config<>(
                "partsPanel",
                "partGuid",
                "packUpdatePartPalette",
                "turboism:parts-tree-custom:",
                "parts tree restore inspector",
                "Missing Parts tree node constructor on ",
                PartsTreeSyntheticEntry.class,
                SYNTHETIC_ENTRY_FLAVOR,
                visualMetaClass);
    }

    /** Injects registered synthetic objects into the freshly built Parts tree hierarchy. */
    void onAfterBuildTree(final Object partsPanel, final Object rootNode) throws Throwable {
        core.onAfterBuildTree(partsPanel, rootNode);
    }

    /** Wraps mouse, keyboard, and drag-and-drop handlers on the active Parts table. */
    void onAfterAttachTable(final Object partsPanel) throws Throwable {
        core.onAfterAttachTable(partsPanel);
    }

    /** Styles a rendered Parts tree cell when {@code value} wraps a synthetic custom object. */
    void onAfterRenderCell(final Object renderedComponent, final Object value) throws Throwable {
        core.onAfterRenderCell(renderedComponent, value);
    }

    /** Reports whether {@code treeNode} wraps a Turboism synthetic custom object payload. */
    boolean isSyntheticNode(final Object treeNode) throws Throwable {
        return core.isSyntheticNode(treeNode);
    }

    /** Restores native Inspector viewport immediately before Cubism renders a native selection. */
    void onBeforeInspectorUpdate(final Object inspectorCtrl, final Object selectionList) {
        core.onBeforeInspectorUpdate(inspectorCtrl, selectionList);
    }

    /** Restores native Inspector viewport cleanly during bridge shutdown or reload. */
    void restoreInspectorOnClose() {
        core.restoreInspectorOnClose();
    }

    /** Schedules one coalesced Parts palette and active custom Inspector refresh on the EDT. */
    void requestPartsPaletteRefresh() {
        core.requestPaletteRefresh();
    }

    private final class PartsTreeDelegate
            implements CustomTreeAdapterCore.TreeDelegate<PartsTreeSyntheticEntry, PartId> {

        @Override
        public boolean hasAnyObjects() {
            return NativePartsTreeCustomObjectBridge.hasAnyObjects();
        }

        @Override
        public List<PartsTreeSyntheticEntry> entriesForModel(final String modelGuid) {
            return NativePartsTreeCustomObjectBridge.entriesForModel(modelGuid);
        }

        @Override
        public Optional<PartsTreeSyntheticEntry> findEntry(
                final String pluginId, final String modelGuid, final String objectId) {
            return NativePartsTreeCustomObjectBridge.findEntry(pluginId, modelGuid, objectId);
        }

        @Override
        public String pluginId(final PartsTreeSyntheticEntry entry) {
            return entry.pluginId();
        }

        @Override
        public String modelGuid(final PartsTreeSyntheticEntry entry) {
            return entry.object().modelGuid();
        }

        @Override
        public String objectId(final PartsTreeSyntheticEntry entry) {
            return entry.object().objectId();
        }

        @Override
        public String formattedLabel(final PartsTreeSyntheticEntry entry) {
            return entry.formattedLabel();
        }

        @Override
        public String tooltip(final PartsTreeSyntheticEntry entry) {
            return entry.object().tooltip();
        }

        @Override
        public boolean visible(final PartsTreeSyntheticEntry entry) {
            return entry.object().visible();
        }

        @Override
        public boolean locked(final PartsTreeSyntheticEntry entry) {
            return entry.object().locked();
        }

        @Override
        public void populateTree(
                final CustomTreeAdapterCore<PartsTreeSyntheticEntry, PartId> adapterCore,
                final Object rootNode,
                final List<PartsTreeSyntheticEntry> entries,
                final Object model,
                final Object rootPartSource,
                final String lowerFilter,
                final Constructor<?> nodeCtor)
                throws Throwable {
            final Map<String, Object> partNodesById = new HashMap<>();
            indexPartNodes(adapterCore, rootNode, partNodesById);

            final Map<Object, List<PendingAddition>> additionsByParent = new HashMap<>();
            for (final PartsTreeSyntheticEntry entry : entries) {
                if (!adapterCore.matchesFilter(entry, lowerFilter)) {
                    continue;
                }
                final Object parentNode = resolveParentNode(entry, rootNode, partNodesById);
                final Object fallbackSource = resolveFallbackSource(adapterCore, parentNode, rootPartSource);
                final Object syntheticNode = adapterCore.createSyntheticNode(nodeCtor, entry, model, fallbackSource);
                additionsByParent
                        .computeIfAbsent(parentNode, ignored -> new ArrayList<>())
                        .add(new PendingAddition(entry, syntheticNode));
            }
            for (final Map.Entry<Object, List<PendingAddition>> batch : additionsByParent.entrySet()) {
                final Object parent = batch.getKey();
                final List<?> existing = adapterCore.nodeGetChildren(parent);
                final List<Object> merged = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
                for (final PendingAddition addition : batch.getValue()) {
                    final int anchorIndex = findLinkedTargetIndex(
                            adapterCore, merged, addition.entry().object().linkedTargetGuids());
                    if (anchorIndex >= 0) {
                        merged.add(anchorIndex, addition.node());
                    } else {
                        merged.add(addition.node());
                    }
                }
                adapterCore.nodeSetChildren(parent, merged);
            }
        }

        @Override
        public void initializeExtraNodeMembers(
                final Object node, final Object model, final Object fallbackSource, final MethodHandle extraSetter)
                throws Throwable {
            if (extraSetter != null && visualMetaCtor != null && fallbackSource != null) {
                extraSetter.invokeExact(
                        node,
                        dev.turboism.core.reflect.HostHandleBinder.newInstance(visualMetaCtor, fallbackSource, model));
            }
        }

        @Override
        public void styleSyntheticRow(final Component rendered, final Object userObject) {
            NativePartsTreeCustomObjectBridge.styleSyntheticRow(rendered, userObject);
        }

        @Override
        public JComponent buildInspectorComponent(final PartsTreeSyntheticEntry entry, final Runnable refreshCallback) {
            return NativePartsTreeCustomObjectBridge.buildInspectorComponent(entry, refreshCallback);
        }

        @Override
        public void showContextMenu(final JTable table, final int x, final int y, final PartsTreeSyntheticEntry entry) {
            NativePartsTreeCustomObjectBridge.showContextMenu(table, x, y, entry);
        }

        @Override
        public void dispatchVisibilityToggled(final PartsTreeSyntheticEntry entry, final boolean nextVisible) {
            NativePartsTreeCustomObjectBridge.dispatchVisibilityToggled(entry, nextVisible);
        }

        @Override
        public void dispatchLockToggled(final PartsTreeSyntheticEntry entry, final boolean nextLocked) {
            NativePartsTreeCustomObjectBridge.dispatchLockToggled(entry, nextLocked);
        }

        @Override
        public void dispatchSelected(final PartsTreeSyntheticEntry entry) {
            NativePartsTreeCustomObjectBridge.dispatchSelected(entry);
        }

        @Override
        public void dispatchActivated(final PartsTreeSyntheticEntry entry) {
            NativePartsTreeCustomObjectBridge.dispatchActivated(entry);
        }

        @Override
        public void dispatchDeleteRequested(final PartsTreeSyntheticEntry entry) {
            NativePartsTreeCustomObjectBridge.dispatchDeleteRequested(entry);
        }

        @Override
        public Optional<PartId> dropTargetAtRow(
                final JTree tree, final int row, final PartsTreeSyntheticEntry draggedEntry) {
            return partIdAtRow(tree, row);
        }

        @Override
        public void dispatchReparentRequested(final PartsTreeSyntheticEntry entry, final PartId targetPartId) {
            NativePartsTreeCustomObjectBridge.dispatchReparentRequested(entry, Optional.of(targetPartId));
        }
    }

    private Object resolveFallbackSource(
            final CustomTreeAdapterCore<PartsTreeSyntheticEntry, PartId> adapterCore,
            final Object parentNode,
            final Object rootPartSource)
            throws Throwable {
        if (parentNode != null) {
            final Object parentUserObj = adapterCore.nodeGetUserObject(parentNode);
            if (adapterCore.isControllableSource(parentUserObj)) {
                return parentUserObj;
            }
        }
        return rootPartSource;
    }

    private void indexPartNodes(
            final CustomTreeAdapterCore<PartsTreeSyntheticEntry, PartId> adapterCore,
            final Object node,
            final Map<String, Object> partNodesById)
            throws Throwable {
        final Object userObject = adapterCore.nodeGetUserObject(node);
        if (partSourceClass.isInstance(userObject)) {
            final Object id = (Object) partGetId.invokeExact(userObject);
            if (id != null) {
                final String idString = (String) partIdGetString.invokeExact(id);
                if (idString != null && !idString.isEmpty()) {
                    partNodesById.put(idString, node);
                }
            }
        }
        final List<?> children = adapterCore.nodeGetChildren(node);
        if (children != null) {
            for (final Object child : children) {
                if (child != null) {
                    indexPartNodes(adapterCore, child, partNodesById);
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

    private int findLinkedTargetIndex(
            final CustomTreeAdapterCore<PartsTreeSyntheticEntry, PartId> adapterCore,
            final List<Object> siblings,
            final List<String> linkedTargetGuids)
            throws Throwable {
        if (siblings == null || siblings.isEmpty() || linkedTargetGuids == null || linkedTargetGuids.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < siblings.size(); i++) {
            final Object child = siblings.get(i);
            if (!adapterCore.isTreeNode(child)) {
                continue;
            }
            final Object userObject = adapterCore.nodeGetUserObject(child);
            final String uuid = adapterCore.controllableGuid(userObject);
            if (uuid != null && linkedTargetGuids.contains(uuid)) {
                return i;
            }
        }
        return -1;
    }

    private Optional<PartId> partIdAtRow(final JTree tree, final int row) {
        final Object userObject = core.userObjectAtRow(tree, row);
        if (userObject == null || !partSourceClass.isInstance(userObject)) {
            return Optional.empty();
        }
        try {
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
}

package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.customtree.CustomTreeAdapterCore;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.ui.deformertree.DeformerTreeSyntheticEntry;
import dev.turboism.ui.deformertree.NativeDeformerTreeCustomObjectBridge;
import java.awt.Component;
import java.awt.datatransfer.DataFlavor;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTree;

/**
 * Injects synthetic custom object nodes into the Cubism Deformer palette UI tree with full
 * parent/child hierarchy support (under root, native deformers, or parent custom objects, and
 * optionally re-nesting native deformers/drawables beneath custom objects) without mutating
 * {@code CModelSource} or {@code .cmo3} files.
 */
final class DeformerTreeCustomObjectAdapter {

    private static final String HOST_BINDINGS = "deformer-tree-custom-object";
    private static final int MAX_CYCLE_DEPTH = 256;

    private static final DataFlavor SYNTHETIC_ENTRY_FLAVOR = new DataFlavor(
            DataFlavor.javaJVMLocalObjectMimeType + ";class=" + DeformerTreeSyntheticEntry.class.getName(),
            "Turboism Deformer Tree Custom Object");

    private static final CustomTreeAdapterCore.Config<DeformerTreeSyntheticEntry> CORE_CONFIG =
            new CustomTreeAdapterCore.Config<>(
                    "deformerPanel",
                    "deformerGuid",
                    "packUpdateDeformerPalette",
                    "turboism:deformer-tree-custom:",
                    "deformer tree restore inspector",
                    "Missing Deformer tree node constructor on ",
                    DeformerTreeSyntheticEntry.class,
                    SYNTHETIC_ENTRY_FLAVOR,
                    null);

    private record PendingAddition(DeformerTreeSyntheticEntry entry, Object node) {}

    private final AtomicReference<String> lastPressedNativeGuid = new AtomicReference<>();
    private final CustomTreeAdapterCore<DeformerTreeSyntheticEntry, DeformerTreeParentTarget> core;

    DeformerTreeCustomObjectAdapter(final ClassLoader loader) throws ReflectiveOperationException {
        this(loader, DeformerTreeCustomObjectHostProfile.defaultProfile());
    }

    DeformerTreeCustomObjectAdapter(final ClassLoader loader, final DeformerTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(profile, "profile");
        final HostTableHandleBinder binder =
                HostTableHandleBinder.forVersion(HOST_BINDINGS, profile.hostVersion(), loader);
        this.core = new CustomTreeAdapterCore<>(binder, CORE_CONFIG, new DeformerTreeDelegate());
    }

    DeformerTreeCustomObjectAdapter(
            final Function<String, Class<?>> classes,
            final Function<String, MethodHandle> handles,
            final Constructor<?> deformerGuidUuidCtor) {
        this.core = new CustomTreeAdapterCore<>(
                classes, handles, deformerGuidUuidCtor, CORE_CONFIG, new DeformerTreeDelegate());
    }

    /** Injects registered synthetic objects into the freshly built Deformer tree hierarchy. */
    void onAfterBuildTree(final Object deformerPanel, final Object rootNode) throws Throwable {
        core.onAfterBuildTree(deformerPanel, rootNode);
    }

    /** Wraps mouse, keyboard, and drag-and-drop handlers on the active Deformer table. */
    void onAfterAttachTable(final Object deformerPanel) throws Throwable {
        core.onAfterAttachTable(deformerPanel);
    }

    /** Styles a rendered Deformer tree cell when {@code value} wraps a synthetic custom object. */
    void onAfterRenderCell(final Object renderedComponent, final Object value) throws Throwable {
        core.onAfterRenderCell(renderedComponent, value);
    }

    /** Restores native Inspector viewport cleanly during bridge shutdown or reload. */
    void restoreInspectorOnClose() {
        core.restoreInspectorOnClose();
    }

    /** Schedules one coalesced Deformer palette and active custom Inspector refresh on the EDT. */
    void requestDeformerPaletteRefresh() {
        core.requestPaletteRefresh();
    }

    private final class DeformerTreeDelegate
            implements CustomTreeAdapterCore.TreeDelegate<DeformerTreeSyntheticEntry, DeformerTreeParentTarget> {

        @Override
        public boolean hasAnyObjects() {
            return NativeDeformerTreeCustomObjectBridge.hasAnyObjects();
        }

        @Override
        public List<DeformerTreeSyntheticEntry> entriesForModel(final String modelGuid) {
            return NativeDeformerTreeCustomObjectBridge.entriesForModel(modelGuid);
        }

        @Override
        public Optional<DeformerTreeSyntheticEntry> findEntry(
                final String pluginId, final String modelGuid, final String objectId) {
            return NativeDeformerTreeCustomObjectBridge.findEntry(pluginId, modelGuid, objectId);
        }

        @Override
        public String pluginId(final DeformerTreeSyntheticEntry entry) {
            return entry.pluginId();
        }

        @Override
        public String modelGuid(final DeformerTreeSyntheticEntry entry) {
            return entry.object().modelGuid();
        }

        @Override
        public String objectId(final DeformerTreeSyntheticEntry entry) {
            return entry.object().objectId();
        }

        @Override
        public String formattedLabel(final DeformerTreeSyntheticEntry entry) {
            return entry.formattedLabel();
        }

        @Override
        public String tooltip(final DeformerTreeSyntheticEntry entry) {
            return entry.object().tooltip();
        }

        @Override
        public boolean visible(final DeformerTreeSyntheticEntry entry) {
            return entry.object().visible();
        }

        @Override
        public boolean locked(final DeformerTreeSyntheticEntry entry) {
            return entry.object().locked();
        }

        @Override
        public void populateTree(
                final CustomTreeAdapterCore<DeformerTreeSyntheticEntry, DeformerTreeParentTarget> adapterCore,
                final Object rootNode,
                final List<DeformerTreeSyntheticEntry> entries,
                final Object model,
                final Object rootPartSource,
                final String lowerFilter,
                final Constructor<?> nodeCtor)
                throws Throwable {
            final Map<String, Object> nativeNodesByGuid = new HashMap<>();
            final IdentityHashMap<Object, Object> parentByNode = new IdentityHashMap<>();
            final Object[] fallbackHolder = new Object[] {rootPartSource};
            indexNativeNodes(adapterCore, rootNode, null, nativeNodesByGuid, parentByNode, fallbackHolder);
            final Object fallbackSource = fallbackHolder[0];

            final List<DeformerTreeSyntheticEntry> visibleEntries = new ArrayList<>();
            final Map<String, DeformerTreeSyntheticEntry> entriesById = new LinkedHashMap<>();
            final Map<String, Object> syntheticNodesById = new LinkedHashMap<>();
            for (final DeformerTreeSyntheticEntry entry : entries) {
                if (!adapterCore.matchesFilter(entry, lowerFilter)) {
                    continue;
                }
                visibleEntries.add(entry);
                entriesById.put(entry.object().objectId(), entry);
            }
            if (visibleEntries.isEmpty()) {
                return;
            }

            for (final DeformerTreeSyntheticEntry entry : visibleEntries) {
                final Object syntheticNode = adapterCore.createSyntheticNode(nodeCtor, entry, model, fallbackSource);
                syntheticNodesById.put(entry.object().objectId(), syntheticNode);
            }

            // Step 1: Attach each synthetic node to its resolved parent (synthetic bone -> native deformer -> root).
            final IdentityHashMap<Object, List<PendingAddition>> additionsByParent = new IdentityHashMap<>();
            for (final DeformerTreeSyntheticEntry entry : visibleEntries) {
                final Object syntheticNode =
                        syntheticNodesById.get(entry.object().objectId());
                final Object parentNode =
                        resolveParentNode(entry, rootNode, entriesById, syntheticNodesById, nativeNodesByGuid);
                parentByNode.put(syntheticNode, parentNode);
                additionsByParent
                        .computeIfAbsent(parentNode, ignored -> new ArrayList<>())
                        .add(new PendingAddition(entry, syntheticNode));
            }

            for (final Map.Entry<Object, List<PendingAddition>> batch : additionsByParent.entrySet()) {
                final Object parent = batch.getKey();
                final List<?> existing = adapterCore.nodeGetChildren(parent);
                final List<Object> merged = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
                for (final PendingAddition addition : batch.getValue()) {
                    merged.add(addition.node());
                }
                adapterCore.nodeSetChildren(parent, merged);
            }

            // Step 2: Re-nest native children (deformers / ArtMeshes / ArtPaths) under synthetic bone deformers.
            final Set<Object> movedNativeNodes = new HashSet<>();
            for (final DeformerTreeSyntheticEntry entry : visibleEntries) {
                final List<String> childGuids = entry.object().childNativeObjectGuids();
                if (childGuids.isEmpty()) {
                    continue;
                }
                final Object syntheticNode =
                        syntheticNodesById.get(entry.object().objectId());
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
                    adapterCore.removeChildNode(previousParent, nativeNode);
                    parentByNode.put(nativeNode, syntheticNode);
                    movedNativeNodes.add(nativeNode);
                    attachedNativeChildren.add(nativeNode);
                }
                if (!attachedNativeChildren.isEmpty()) {
                    final List<?> existing = adapterCore.nodeGetChildren(syntheticNode);
                    final List<Object> merged = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
                    merged.addAll(attachedNativeChildren);
                    adapterCore.nodeSetChildren(syntheticNode, merged);
                }
            }
        }

        @Override
        public void styleSyntheticRow(final Component rendered, final Object userObject) {
            NativeDeformerTreeCustomObjectBridge.styleSyntheticRow(rendered, userObject);
        }

        @Override
        public JComponent buildInspectorComponent(
                final DeformerTreeSyntheticEntry entry, final Runnable refreshCallback) {
            return NativeDeformerTreeCustomObjectBridge.buildInspectorComponent(entry, refreshCallback);
        }

        @Override
        public void showContextMenu(
                final JTable table, final int x, final int y, final DeformerTreeSyntheticEntry entry) {
            NativeDeformerTreeCustomObjectBridge.showContextMenu(table, x, y, entry);
        }

        @Override
        public void dispatchVisibilityToggled(final DeformerTreeSyntheticEntry entry, final boolean nextVisible) {
            NativeDeformerTreeCustomObjectBridge.dispatchVisibilityToggled(entry, nextVisible);
        }

        @Override
        public void dispatchLockToggled(final DeformerTreeSyntheticEntry entry, final boolean nextLocked) {
            NativeDeformerTreeCustomObjectBridge.dispatchLockToggled(entry, nextLocked);
        }

        @Override
        public void dispatchSelected(final DeformerTreeSyntheticEntry entry) {
            NativeDeformerTreeCustomObjectBridge.dispatchSelected(entry);
        }

        @Override
        public void dispatchActivated(final DeformerTreeSyntheticEntry entry) {
            NativeDeformerTreeCustomObjectBridge.dispatchActivated(entry);
        }

        @Override
        public void dispatchDeleteRequested(final DeformerTreeSyntheticEntry entry) {
            NativeDeformerTreeCustomObjectBridge.dispatchDeleteRequested(entry);
        }

        @Override
        public Optional<DeformerTreeParentTarget> dropTargetAtRow(
                final JTree tree, final int row, final DeformerTreeSyntheticEntry draggedEntry) {
            return parentTargetAtRow(tree, row, draggedEntry.object().objectId());
        }

        @Override
        public void dispatchReparentRequested(
                final DeformerTreeSyntheticEntry entry, final DeformerTreeParentTarget target) {
            NativeDeformerTreeCustomObjectBridge.dispatchReparentRequested(entry, target);
        }

        @Override
        public boolean supportsNativeDropOntoSynthetic() {
            return true;
        }

        @Override
        public void onSyntheticRowPressed() {
            lastPressedNativeGuid.set(null);
        }

        @Override
        public void onNativeRowPressed(final JTree tree, final int row) {
            lastPressedNativeGuid.set(core.nativeObjectGuidAtRow(tree, row).orElse(null));
        }

        @Override
        public boolean canImportNativeDropOntoSynthetic(final DeformerTreeSyntheticEntry targetSynthetic) {
            final String draggedNativeGuid = lastPressedNativeGuid.get();
            return draggedNativeGuid != null && !draggedNativeGuid.isBlank();
        }

        @Override
        public boolean importNativeDropOntoSynthetic(final DeformerTreeSyntheticEntry targetSynthetic) {
            final String draggedNativeGuid = lastPressedNativeGuid.getAndSet(null);
            if (draggedNativeGuid != null && !draggedNativeGuid.isBlank()) {
                NativeDeformerTreeCustomObjectBridge.dispatchNativeChildAttachRequested(
                        targetSynthetic, draggedNativeGuid);
                return true;
            }
            return false;
        }
    }

    private void indexNativeNodes(
            final CustomTreeAdapterCore<DeformerTreeSyntheticEntry, DeformerTreeParentTarget> adapterCore,
            final Object node,
            final Object parent,
            final Map<String, Object> nativeNodesByGuid,
            final IdentityHashMap<Object, Object> parentByNode,
            final Object[] fallbackHolder)
            throws Throwable {
        if (parent != null) {
            parentByNode.put(node, parent);
        }
        final Object userObject = adapterCore.nodeGetUserObject(node);
        if (adapterCore.isControllableSource(userObject)) {
            if (fallbackHolder[0] == null) {
                fallbackHolder[0] = userObject;
            }
            final String uuid = adapterCore.controllableGuid(userObject);
            if (uuid != null && !uuid.isEmpty()) {
                nativeNodesByGuid.put(uuid, node);
            }
        }
        final List<?> children = adapterCore.nodeGetChildren(node);
        if (children != null) {
            for (final Object child : children) {
                if (child != null) {
                    indexNativeNodes(adapterCore, child, node, nativeNodesByGuid, parentByNode, fallbackHolder);
                }
            }
        }
    }

    private Optional<DeformerTreeParentTarget> parentTargetAtRow(
            final JTree tree, final int row, final String draggedObjectId) {
        if (row < 0) {
            return Optional.of(DeformerTreeParentTarget.root());
        }
        final DeformerTreeSyntheticEntry targetSynthetic = core.syntheticEntryAtRow(tree, row);
        if (targetSynthetic != null) {
            final String targetId = targetSynthetic.object().objectId();
            if (targetId.equals(draggedObjectId)) {
                return Optional.empty();
            }
            return Optional.of(DeformerTreeParentTarget.customObject(targetId));
        }
        final Optional<String> nativeGuid = core.nativeObjectGuidAtRow(tree, row);
        if (nativeGuid.isPresent()) {
            return Optional.of(DeformerTreeParentTarget.nativeObject(nativeGuid.get()));
        }
        return Optional.of(DeformerTreeParentTarget.root());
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
}

package dev.turboism.adapter.cubism.partstree;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.partstree.NativePartsTreeCustomObjectBridge;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Loader-neutral property bridge routing Parts palette bytecode hooks into
 * {@link PartsTreeCustomObjectAdapter}.
 */
public final class PartsTreeCustomObjectBridge implements AutoCloseable {

    /** Property slot for {@code BiConsumer<Object, Object>} invoked after the host tree builder returns the root. */
    public static final String AFTER_BUILD_TREE_SLOT = "turboism.parts-tree-custom.after-build-tree";

    /** Property slot for {@code Consumer<Object>} invoked after the host attaches the Parts tree table. */
    public static final String AFTER_ATTACH_TABLE_SLOT = "turboism.parts-tree-custom.after-attach-table";

    /** Property slot for {@code Predicate<Object>} testing whether a tree node represents a synthetic custom object. */
    public static final String IS_SYNTHETIC_NODE_SLOT = "turboism.parts-tree-custom.is-synthetic-node";

    /** Property slot for {@code BiConsumer<Object, Object>} invoked before native Inspector updates. */
    public static final String BEFORE_INSPECTOR_UPDATE_SLOT = "turboism.parts-tree-custom.before-inspector-update";

    /** Property slot for {@code BiConsumer<Object, Object>} invoked after native tree-cell rendering. */
    public static final String AFTER_RENDER_CELL_SLOT = "turboism.parts-tree-custom.after-render-cell";

    private static final String ALREADY_INSTALLED_MESSAGE = "Parts tree custom object bridge is already installed.";
    private static final String SLOT_OCCUPIED_MESSAGE = "Parts tree custom object bridge slot occupied: ";

    private final PartsTreeCustomObjectAdapter adapter;
    private final PartsTreeCustomObjectCoordinator coordinator;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final BiConsumer<Object, Object> afterBuildTreeSlot = this::onAfterBuildTree;
    private final Consumer<Object> afterAttachTableSlot = this::onAfterAttachTable;
    private final Predicate<Object> isSyntheticNodeSlot = this::isSyntheticNode;
    private final BiConsumer<Object, Object> beforeInspectorUpdateSlot = this::onBeforeInspectorUpdate;
    private final BiConsumer<Object, Object> afterRenderCellSlot = this::onAfterRenderCell;
    private final Runnable refreshListener;
    private Properties installedProperties;
    private AutoCloseable uiBridgeHandle;

    /**
     * Creates a bridge bound to the verified host class loader and session coordinator.
     *
     * @param loader Cubism host class loader
     * @param coordinator session-scoped custom object coordinator
     * @throws ReflectiveOperationException when mandatory Parts tree host members cannot be resolved
     */
    public PartsTreeCustomObjectBridge(final ClassLoader loader, final PartsTreeCustomObjectCoordinator coordinator)
            throws ReflectiveOperationException {
        this(loader, coordinator, PartsTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Creates a bridge bound to the verified host class loader, coordinator, and reviewed profile.
     *
     * @param loader Cubism host class loader
     * @param coordinator session-scoped custom object coordinator
     * @param profile reviewed Parts tree selector profile for the running Cubism version
     * @throws ReflectiveOperationException when mandatory Parts tree host members cannot be resolved
     */
    public PartsTreeCustomObjectBridge(
            final ClassLoader loader,
            final PartsTreeCustomObjectCoordinator coordinator,
            final PartsTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.adapter = new PartsTreeCustomObjectAdapter(loader, Objects.requireNonNull(profile, "profile"));
        this.refreshListener = adapter::requestPartsPaletteRefresh;
    }

    /** Publishes callback slots and attaches the coordinator refresh listener. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : new String[] {
                AFTER_BUILD_TREE_SLOT,
                AFTER_ATTACH_TABLE_SLOT,
                IS_SYNTHETIC_NODE_SLOT,
                BEFORE_INSPECTOR_UPDATE_SLOT,
                AFTER_RENDER_CELL_SLOT
            }) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException(SLOT_OCCUPIED_MESSAGE + key);
                }
            }
            HostSlotRegistry.put(properties, AFTER_BUILD_TREE_SLOT, afterBuildTreeSlot);
            HostSlotRegistry.put(properties, AFTER_ATTACH_TABLE_SLOT, afterAttachTableSlot);
            HostSlotRegistry.put(properties, IS_SYNTHETIC_NODE_SLOT, isSyntheticNodeSlot);
            HostSlotRegistry.put(properties, BEFORE_INSPECTOR_UPDATE_SLOT, beforeInspectorUpdateSlot);
            HostSlotRegistry.put(properties, AFTER_RENDER_CELL_SLOT, afterRenderCellSlot);
            installedProperties = properties;
        }
        uiBridgeHandle = NativePartsTreeCustomObjectBridge.install(coordinator);
        coordinator.addRefreshListener(refreshListener);
        active.set(true);
    }

    private void onAfterBuildTree(final Object partsPanel, final Object rootNode) {
        if (!active.get()) {
            return;
        }
        try {
            adapter.onAfterBuildTree(partsPanel, rootNode);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void onAfterAttachTable(final Object partsPanel) {
        if (!active.get()) {
            return;
        }
        try {
            adapter.onAfterAttachTable(partsPanel);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private boolean isSyntheticNode(final Object treeNode) {
        if (!active.get()) {
            return false;
        }
        try {
            return adapter.isSyntheticNode(treeNode);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void onBeforeInspectorUpdate(final Object inspectorCtrl, final Object selectionList) {
        if (!active.get()) {
            return;
        }
        try {
            adapter.onBeforeInspectorUpdate(inspectorCtrl, selectionList);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void onAfterRenderCell(final Object renderedComponent, final Object treeNode) {
        if (!active.get()) {
            return;
        }
        try {
            adapter.onAfterRenderCell(renderedComponent, treeNode);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        coordinator.removeRefreshListener(refreshListener);
        adapter.restoreInspectorOnClose();
        if (uiBridgeHandle != null) {
            try {
                uiBridgeHandle.close();
            } catch (final Exception ignored) {
                // Close continues so property slots always release cleanly.
            }
            uiBridgeHandle = null;
        }
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, AFTER_BUILD_TREE_SLOT, afterBuildTreeSlot);
                HostSlotRegistry.remove(properties, AFTER_ATTACH_TABLE_SLOT, afterAttachTableSlot);
                HostSlotRegistry.remove(properties, IS_SYNTHETIC_NODE_SLOT, isSyntheticNodeSlot);
                HostSlotRegistry.remove(properties, BEFORE_INSPECTOR_UPDATE_SLOT, beforeInspectorUpdateSlot);
                HostSlotRegistry.remove(properties, AFTER_RENDER_CELL_SLOT, afterRenderCellSlot);
            }
        }
    }
}

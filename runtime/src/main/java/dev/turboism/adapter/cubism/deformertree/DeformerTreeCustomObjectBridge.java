package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator;
import dev.turboism.ui.deformertree.NativeDeformerTreeCustomObjectBridge;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Loader-neutral property bridge routing Deformer palette bytecode hooks into
 * {@link DeformerTreeCustomObjectAdapter}.
 */
public final class DeformerTreeCustomObjectBridge implements AutoCloseable {

    /** Property slot for {@code BiConsumer<Object, Object>} invoked after the host tree builder returns the root. */
    public static final String AFTER_BUILD_TREE_SLOT = "turboism.deformer-tree-custom.after-build-tree";

    /** Property slot for {@code Consumer<Object>} invoked after the host attaches the Deformer tree table. */
    public static final String AFTER_ATTACH_TABLE_SLOT = "turboism.deformer-tree-custom.after-attach-table";

    /** Property slot for {@code BiConsumer<Object, Object>} invoked after native tree-cell rendering. */
    public static final String AFTER_RENDER_CELL_SLOT = "turboism.deformer-tree-custom.after-render-cell";

    private static final String ALREADY_INSTALLED_MESSAGE = "Deformer tree custom object bridge is already installed.";
    private static final String SLOT_OCCUPIED_MESSAGE = "Deformer tree custom object bridge slot occupied: ";

    private final DeformerTreeCustomObjectAdapter adapter;
    private final DeformerTreeCustomObjectCoordinator coordinator;
    private final AtomicBoolean active = new AtomicBoolean(false);
    private final BiConsumer<Object, Object> afterBuildTreeSlot = this::onAfterBuildTree;
    private final Consumer<Object> afterAttachTableSlot = this::onAfterAttachTable;
    private final BiConsumer<Object, Object> afterRenderCellSlot = this::onAfterRenderCell;
    private final Runnable refreshListener;
    private Properties installedProperties;
    private AutoCloseable uiBridgeHandle;

    /**
     * Creates a bridge bound to the verified host class loader and session coordinator.
     *
     * @param loader Cubism host class loader
     * @param coordinator session-scoped custom object coordinator
     * @throws ReflectiveOperationException when mandatory Deformer tree host members cannot be resolved
     */
    public DeformerTreeCustomObjectBridge(
            final ClassLoader loader, final DeformerTreeCustomObjectCoordinator coordinator)
            throws ReflectiveOperationException {
        this(loader, coordinator, DeformerTreeCustomObjectHostProfile.defaultProfile());
    }

    /**
     * Creates a bridge bound to the verified host class loader, coordinator, and reviewed profile.
     *
     * @param loader Cubism host class loader
     * @param coordinator session-scoped custom object coordinator
     * @param profile reviewed Deformer tree selector profile for the running Cubism version
     * @throws ReflectiveOperationException when mandatory Deformer tree host members cannot be resolved
     */
    public DeformerTreeCustomObjectBridge(
            final ClassLoader loader,
            final DeformerTreeCustomObjectCoordinator coordinator,
            final DeformerTreeCustomObjectHostProfile profile)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.adapter = new DeformerTreeCustomObjectAdapter(loader, Objects.requireNonNull(profile, "profile"));
        this.refreshListener = adapter::requestDeformerPaletteRefresh;
    }

    /** Publishes callback slots and attaches the coordinator refresh listener. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key :
                    new String[] {AFTER_BUILD_TREE_SLOT, AFTER_ATTACH_TABLE_SLOT, AFTER_RENDER_CELL_SLOT}) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException(SLOT_OCCUPIED_MESSAGE + key);
                }
            }
            HostSlotRegistry.put(properties, AFTER_BUILD_TREE_SLOT, afterBuildTreeSlot);
            HostSlotRegistry.put(properties, AFTER_ATTACH_TABLE_SLOT, afterAttachTableSlot);
            HostSlotRegistry.put(properties, AFTER_RENDER_CELL_SLOT, afterRenderCellSlot);
            installedProperties = properties;
        }
        uiBridgeHandle = NativeDeformerTreeCustomObjectBridge.install(coordinator);
        coordinator.addRefreshListener(refreshListener);
        active.set(true);
    }

    private void onAfterBuildTree(final Object deformerPanel, final Object rootNode) {
        if (!active.get()) {
            return;
        }
        try {
            adapter.onAfterBuildTree(deformerPanel, rootNode);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void onAfterAttachTable(final Object deformerPanel) {
        if (!active.get()) {
            return;
        }
        try {
            adapter.onAfterAttachTable(deformerPanel);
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
                HostSlotRegistry.remove(properties, AFTER_RENDER_CELL_SLOT, afterRenderCellSlot);
            }
        }
    }
}

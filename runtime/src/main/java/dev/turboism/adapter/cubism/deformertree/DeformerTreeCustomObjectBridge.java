package dev.turboism.adapter.cubism.deformertree;

import dev.turboism.adapter.cubism.customtree.CustomTreeSlotBridgeSupport;
import dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator;
import dev.turboism.ui.deformertree.NativeDeformerTreeCustomObjectBridge;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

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
    private final CustomTreeSlotBridgeSupport support;
    private final Map<String, Object> slots;
    private final Runnable refreshListener;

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
        this.support = new CustomTreeSlotBridgeSupport(ALREADY_INSTALLED_MESSAGE, SLOT_OCCUPIED_MESSAGE);
        final Map<String, Object> slotMap = new LinkedHashMap<>();
        slotMap.put(AFTER_BUILD_TREE_SLOT, support.biConsumerSlot(adapter::onAfterBuildTree));
        slotMap.put(AFTER_ATTACH_TABLE_SLOT, support.consumerSlot(adapter::onAfterAttachTable));
        slotMap.put(AFTER_RENDER_CELL_SLOT, support.biConsumerSlot(adapter::onAfterRenderCell));
        this.slots = Map.copyOf(slotMap);
    }

    /** Publishes callback slots and attaches the coordinator refresh listener. */
    public synchronized void install() {
        support.install(
                slots,
                () -> NativeDeformerTreeCustomObjectBridge.install(coordinator),
                () -> coordinator.addRefreshListener(refreshListener));
    }

    @Override
    public synchronized void close() {
        support.close(() -> coordinator.removeRefreshListener(refreshListener), adapter::restoreInspectorOnClose);
    }
}

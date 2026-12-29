package dev.turboism.adapter.cubism.partstree;

import dev.turboism.adapter.cubism.customtree.CustomTreeSlotBridgeSupport;
import dev.turboism.ui.partstree.NativePartsTreeCustomObjectBridge;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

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
    private final CustomTreeSlotBridgeSupport support;
    private final Map<String, Object> slots;
    private final Runnable refreshListener;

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
        this.support = new CustomTreeSlotBridgeSupport(ALREADY_INSTALLED_MESSAGE, SLOT_OCCUPIED_MESSAGE);
        final Map<String, Object> slotMap = new LinkedHashMap<>();
        slotMap.put(AFTER_BUILD_TREE_SLOT, support.biConsumerSlot(adapter::onAfterBuildTree));
        slotMap.put(AFTER_ATTACH_TABLE_SLOT, support.consumerSlot(adapter::onAfterAttachTable));
        slotMap.put(IS_SYNTHETIC_NODE_SLOT, support.predicateSlot(adapter::isSyntheticNode));
        slotMap.put(BEFORE_INSPECTOR_UPDATE_SLOT, support.biConsumerSlot(adapter::onBeforeInspectorUpdate));
        slotMap.put(AFTER_RENDER_CELL_SLOT, support.biConsumerSlot(adapter::onAfterRenderCell));
        this.slots = Map.copyOf(slotMap);
    }

    /** Publishes callback slots and attaches the coordinator refresh listener. */
    public synchronized void install() {
        support.install(
                slots,
                () -> NativePartsTreeCustomObjectBridge.install(coordinator),
                () -> coordinator.addRefreshListener(refreshListener));
    }

    @Override
    public synchronized void close() {
        support.close(() -> coordinator.removeRefreshListener(refreshListener), adapter::restoreInspectorOnClose);
    }
}

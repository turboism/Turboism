package dev.turboism.ui.table;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent;
import dev.turboism.sdk.ui.table.SceneTableItemOrderEvent;
import dev.turboism.sdk.ui.table.SceneTableService;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import java.util.List;
import java.util.Objects;

/** Runtime-owned Scene table bridge; native hosts call the publish methods. */
public final class RuntimeSceneTableService implements SceneTableService {

    private final Host host;
    private volatile RuntimeEventBroker eventBroker;
    private volatile TableSnapshot latestSnapshot;

    /**
     * Creates a new {@code RuntimeSceneTableService} instance.
     *
     * @param host the host
     */
    public RuntimeSceneTableService(final Host host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Attaches the session event broker used to publish scene-table observations.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value) {
                throw new IllegalStateException("Scene-table event Broker is already attached");
            }
            eventBroker = value;
        }
        final TableSnapshot current = latestSnapshot;
        if (current != null) {
            value.publishRuntimeRetained(new SceneTableSnapshotEvent(current));
        }
    }

    /**
     * Returns the latest detached scene-table snapshot, when one has been observed.
     *
     * @return the latest snapshot
     */
    public java.util.Optional<TableSnapshot> latestSnapshot() {
        return java.util.Optional.ofNullable(latestSnapshot);
    }

    @Override
    public void setHeader(final String tableId, final String columnId, final String label) {
        requireSceneTable(tableId);
        host.setHeader(Requirements.text(columnId, "columnId"), Objects.requireNonNull(label, "label"));
    }

    @Override
    public void setItemPosition(final String tableId, final String itemId, final int position) {
        requireSceneTable(tableId);
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative");
        }
        host.setItemPosition(Requirements.text(itemId, "itemId"), position);
    }

    @Override
    public void setItemOrder(final String tableId, final List<String> itemIds) {
        requireSceneTable(tableId);
        host.setItemOrder(List.copyOf(Objects.requireNonNull(itemIds, "itemIds")));
    }

    @Override
    public void setManualReordering(final String tableId, final boolean enabled) {
        requireSceneTable(tableId);
        host.setManualReordering(enabled);
    }

    @Override
    public boolean isAvailable() {
        return host.available();
    }

    /**
     * Publishes a detached header-click observation without invoking plugin code on Swing EDT.
     *
     * @param columnId the column id
     */
    public void publishHeaderClick(final String columnId) {
        publish(new SceneTableHeaderClickEvent(
                new HeaderClick(SCENE_TABLE_ID, Requirements.text(columnId, "columnId"))));
    }

    /**
     * Records and asynchronously publishes the latest detached Scene-table state.
     *
     * @param snapshot the snapshot
     */
    public void publishSnapshot(final TableSnapshot snapshot) {
        final TableSnapshot event = Objects.requireNonNull(snapshot, "snapshot");
        requireSceneTable(event.tableId());
        latestSnapshot = event;
        publishRetained(new SceneTableSnapshotEvent(event));
    }

    /**
     * Publishes a detached native reorder observation without retaining it for replay.
     *
     * @param event the event
     */
    public void publishItemOrderChanged(final ItemOrderChanged event) {
        final ItemOrderChanged published = Objects.requireNonNull(event, "event");
        requireSceneTable(published.tableId());
        publish(new SceneTableItemOrderEvent(published));
    }

    private void publish(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker != null) {
            broker.publishRuntime(event);
        }
    }

    private void publishRetained(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker != null) {
            broker.publishRuntimeRetained(event);
        }
    }

    private static void requireSceneTable(final String tableId) {
        if (!SCENE_TABLE_ID.equals(tableId)) {
            throw new IllegalArgumentException("unsupported tableId: " + tableId);
        }
    }

    /** Host seam the scene-table service drives for its single supported table. */
    public interface Host {
        /**
         * Renames one column header.
         *
         * @param columnId the column to rename
         * @param label the new header text
         */
        void setHeader(String columnId, String label);

        /**
         * Moves one item to an absolute position.
         *
         * @param itemId the row to move
         * @param position the target index
         */
        void setItemPosition(String itemId, int position);

        /**
         * Reorders all rows to the given id order.
         *
         * @param itemIds the complete row ordering
         */
        void setItemOrder(List<String> itemIds);

        /**
         * Enables or disables the host's own drag-to-reorder affordance.
         *
         * @param enabled whether users may reorder rows manually
         */
        void setManualReordering(boolean enabled);

        /**
         * @return {@code true} while a live host binding serves this seam; the
         *         default answers for a bound host
         */
        default boolean available() {
            return true;
        }
    }
}

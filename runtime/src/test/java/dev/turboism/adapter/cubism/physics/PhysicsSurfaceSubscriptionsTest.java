package dev.turboism.adapter.cubism.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableSurface;
import dev.turboism.sdk.ui.table.HostTableSurfaceService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

/**
 * Regression coverage for broker-migration subscription handles.
 *
 * <p>The coordinator binds temporary synchronous broker subscriptions before the session broker is
 * attached. A subscription keeps one stable handle for its lifetime, so the registration handed to a
 * caller must still detach the binding that is current after migration. When migration replaced the
 * tracked entry instead, a later close removed nothing and leaked the migrated registration for the
 * rest of the session.
 */
class PhysicsSurfaceSubscriptionsTest {

    private static final String INTERNAL_OWNER_ID = "dev.turboism.runtime.physics-editor";
    private static final String PLUGIN_ID = "dev.example.physics-subscriptions";
    private static final String TABLE_ID = HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID;
    private static final String SURFACE_ID = HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID;

    private static final PhysicsEditorHostProfile SURFACE_PROFILE = new PhysicsEditorHostProfile(
            "test/PhysicsSurfaceSubscriptionsTest$RowOuter",
            "getTableArea",
            "this$0",
            "getPhysicsSettingsSourceSet",
            "getSources",
            "getEnable",
            "setEnable",
            "getGuid",
            "begin",
            "commit",
            "rollback");

    @Test
    void closingPanelSubscriptionAfterMigrationRemovesTheBoundRegistration() {
        final RuntimeEventBroker temporary = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker migrated = RuntimeEventBroker.synchronousOnly();
        final PhysicsSurfaceSubscriptions registry = new PhysicsSurfaceSubscriptions();
        final var subscription = registry.addPanelSubscriptionLocked(
                temporary,
                temporary.pluginOwner(INTERNAL_OWNER_ID),
                temporary.pluginOwner(PLUGIN_ID),
                PhysicsEditorCoordinator.PANEL_LIFECYCLE_OPERATION_ID,
                SURFACE_ID,
                event -> {});
        final Registration beforeMigration = subscription.registration();

        final List<Registration> previous = new ArrayList<>();
        registry.migrateLocked(migrated, migrated.pluginOwner(INTERNAL_OWNER_ID), previous);
        previous.forEach(Registration::close);

        assertNotSame(beforeMigration, subscription.registration(), "migration must rebind the subscription");
        final Registration current = subscription.registration();
        assertSame(
                current, registry.removePanelSubscriptionLocked(subscription), "close must detach the current binding");
        current.close();
        assertTrue(
                remainingRegistrations(registry).isEmpty(),
                "a panel subscription closed after migration must not survive in the registry");
    }

    @Test
    void closingTableSubscriptionAfterMigrationRemovesTheBoundRegistration() {
        final RuntimeEventBroker temporary = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker migrated = RuntimeEventBroker.synchronousOnly();
        final PhysicsSurfaceSubscriptions registry = new PhysicsSurfaceSubscriptions();
        final var subscription = registry.addTableSubscriptionLocked(
                temporary, temporary.pluginOwner(INTERNAL_OWNER_ID), null, null, TABLE_ID, event -> {});
        assertTrue(registry.hasTableSubscriptionLocked(TABLE_ID));

        final List<Registration> previous = new ArrayList<>();
        registry.migrateLocked(migrated, migrated.pluginOwner(INTERNAL_OWNER_ID), previous);
        assertEquals(1, previous.size(), "migration must hand the previous registration back for closing");
        previous.forEach(Registration::close);

        final Registration current = subscription.registration();
        assertSame(
                current, registry.removeTableSubscriptionLocked(subscription), "close must detach the current binding");
        assertFalse(registry.hasTableSubscriptionLocked(TABLE_ID));
        current.close();
        assertTrue(
                remainingRegistrations(registry).isEmpty(),
                "a table subscription closed after migration must not survive in the registry");
    }

    @Test
    void closingRowSubscriptionAfterMigrationRemovesTheBoundRegistration() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final SurfaceFixture fixture = surfaceFixture(coordinator);
        try {
            final AtomicInteger deliveries = new AtomicInteger();
            final Registration handle = fixture.surface()
                    .subscribeRowChanges(
                            coordinator.eventBroker.pluginOwner(PLUGIN_ID), rows -> deliveries.incrementAndGet());
            flushEdt();

            final RuntimeEventBroker migrated = RuntimeEventBroker.synchronousOnly();
            final List<Registration> previous = new ArrayList<>();
            synchronized (coordinator.lock) {
                coordinator.eventBroker = migrated;
                fixture.surface().migrateRowListenersLocked(previous);
            }
            assertEquals(1, previous.size(), "migration must hand the previous row registration back for closing");
            previous.forEach(Registration::close);

            fixture.source().setEnable(false);
            fixture.surface().publishRowsIfChanged();
            assertEquals(1, deliveries.get(), "the migrated row subscription must stay live after migration");

            handle.close();
            fixture.source().setEnable(true);
            fixture.surface().publishRowsIfChanged();
            assertEquals(1, deliveries.get(), "a closed row subscription must not receive migrated row changes");

            final List<Registration> remaining = new ArrayList<>();
            fixture.surface().drainRowRegistrationsLocked(remaining);
            assertTrue(
                    remaining.isEmpty(),
                    "a row subscription closed after migration must not survive in the surface registry");
        } finally {
            fixture.surface().close();
            coordinator.close();
        }
    }

    @Test
    void closingSubscriptionAfterTwoMigrationsRemovesTheBoundRegistration() {
        final RuntimeEventBroker temporary = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker second = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker third = RuntimeEventBroker.synchronousOnly();
        final PhysicsSurfaceSubscriptions registry = new PhysicsSurfaceSubscriptions();
        final PluginEventOwnerKey owner = temporary.pluginOwner(PLUGIN_ID);
        final var panel = registry.addPanelSubscriptionLocked(
                temporary,
                temporary.pluginOwner(INTERNAL_OWNER_ID),
                owner,
                PhysicsEditorCoordinator.PANEL_LIFECYCLE_OPERATION_ID,
                SURFACE_ID,
                event -> {});
        final var table = registry.addTableSubscriptionLocked(
                temporary,
                temporary.pluginOwner(INTERNAL_OWNER_ID),
                owner,
                PhysicsEditorCoordinator.TABLE_LIFECYCLE_OPERATION_ID,
                TABLE_ID,
                event -> {});

        final List<Registration> firstMigration = new ArrayList<>();
        registry.migrateLocked(second, second.pluginOwner(INTERNAL_OWNER_ID), firstMigration);
        firstMigration.forEach(Registration::close);
        final List<Registration> secondMigration = new ArrayList<>();
        registry.migrateLocked(third, third.pluginOwner(INTERNAL_OWNER_ID), secondMigration);
        secondMigration.forEach(Registration::close);
        assertEquals(2, firstMigration.size());
        assertEquals(2, secondMigration.size());

        final Registration currentPanel = panel.registration();
        final Registration currentTable = table.registration();
        assertSame(currentPanel, registry.removePanelSubscriptionLocked(panel));
        assertSame(currentTable, registry.removeTableSubscriptionLocked(table));
        currentPanel.close();
        currentTable.close();
        assertTrue(
                remainingRegistrations(registry).isEmpty(),
                "every migrated registration must be released by the original handle");
    }

    @Test
    void closingOneSubscriptionTwiceKeepsSiblingSubscriptionsBound() {
        final RuntimeEventBroker temporary = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker migrated = RuntimeEventBroker.synchronousOnly();
        final PhysicsSurfaceSubscriptions registry = new PhysicsSurfaceSubscriptions();
        final PluginEventOwnerKey owner = temporary.pluginOwner(PLUGIN_ID);
        final var first = registry.addPanelSubscriptionLocked(
                temporary,
                temporary.pluginOwner(INTERNAL_OWNER_ID),
                owner,
                PhysicsEditorCoordinator.PANEL_LIFECYCLE_OPERATION_ID,
                SURFACE_ID,
                event -> {});
        final var sibling = registry.addPanelSubscriptionLocked(
                temporary,
                temporary.pluginOwner(INTERNAL_OWNER_ID),
                owner,
                PhysicsEditorCoordinator.PANEL_LIFECYCLE_OPERATION_ID,
                SURFACE_ID,
                event -> {});

        final List<Registration> previous = new ArrayList<>();
        registry.migrateLocked(migrated, migrated.pluginOwner(INTERNAL_OWNER_ID), previous);
        previous.forEach(Registration::close);

        final Registration current = first.registration();
        assertSame(current, registry.removePanelSubscriptionLocked(first));
        current.close();
        assertNull(
                registry.removePanelSubscriptionLocked(first),
                "closing an already closed subscription must not remove anything");
        assertSame(
                sibling.registration(),
                registry.removePanelSubscriptionLocked(sibling),
                "the sibling subscription must stay bound across a repeated close");

        final List<Registration> remaining = new ArrayList<>();
        registry.drainRegistrationsLocked(remaining);
        assertTrue(remaining.isEmpty());
    }

    @Test
    void closingBeforeMigrationDoesNotResurrectTheSubscription() {
        final RuntimeEventBroker temporary = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker migrated = RuntimeEventBroker.synchronousOnly();
        final PhysicsSurfaceSubscriptions registry = new PhysicsSurfaceSubscriptions();
        final var subscription = registry.addTableSubscriptionLocked(
                temporary, temporary.pluginOwner(INTERNAL_OWNER_ID), null, null, TABLE_ID, event -> {});
        registry.removeTableSubscriptionLocked(subscription).close();

        final List<Registration> previous = new ArrayList<>();
        registry.migrateLocked(migrated, migrated.pluginOwner(INTERNAL_OWNER_ID), previous);

        assertTrue(previous.isEmpty(), "migration must not rebind a subscription that already closed");
        assertTrue(remainingRegistrations(registry).isEmpty());
    }

    @Test
    void coordinatorTableRegistrationStopsDeliveryAfterBrokerMigration() {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        try {
            final AtomicInteger deliveries = new AtomicInteger();
            final Registration handle = coordinator.subscribeTables(
                    coordinator.eventBroker.pluginOwner(PLUGIN_ID), TABLE_ID, event -> deliveries.incrementAndGet());
            coordinator.attachEventBroker(RuntimeEventBroker.synchronousOnly());

            final HostTableSurface surface = surfaceFixture(coordinator).surface();
            publishTableOpened(coordinator, surface);
            assertEquals(1, deliveries.get(), "the migrated table subscription must stay live after attachEventBroker");

            handle.close();
            handle.close();
            publishTableOpened(coordinator, surface);
            assertEquals(1, deliveries.get(), "a closed table subscription must not receive migrated table events");
        } finally {
            coordinator.close();
        }
    }

    @Test
    void coordinatorPanelRegistrationStopsDeliveryAfterBrokerMigration() {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        try {
            final AtomicInteger deliveries = new AtomicInteger();
            final Registration handle = coordinator.subscribeSurfaces(
                    coordinator.eventBroker.pluginOwner(PLUGIN_ID), SURFACE_ID, event -> deliveries.incrementAndGet());
            coordinator.attachEventBroker(RuntimeEventBroker.synchronousOnly());

            final HostPanelSurface surface = stubPanelSurface();
            publishPanelOpened(coordinator, surface);
            assertEquals(1, deliveries.get(), "the migrated panel subscription must stay live after attachEventBroker");

            handle.close();
            handle.close();
            publishPanelOpened(coordinator, surface);
            assertEquals(1, deliveries.get(), "a closed panel subscription must not receive migrated panel events");
        } finally {
            coordinator.close();
        }
    }

    private static void publishTableOpened(final PhysicsEditorCoordinator coordinator, final HostTableSurface surface) {
        PhysicsSurfaceSubscriptions.publishTableSurfaceEvent(
                coordinator.eventBroker, TABLE_ID, new HostTableEvent(HostTableEvent.Kind.OPENED, surface));
    }

    private static void publishPanelOpened(final PhysicsEditorCoordinator coordinator, final HostPanelSurface surface) {
        PhysicsSurfaceSubscriptions.publishPanelSurfaceEvent(
                coordinator.eventBroker,
                SURFACE_ID,
                new HostPanelSurfaceEvent(HostPanelSurfaceEvent.Kind.OPENED, surface));
    }

    private static List<Registration> remainingRegistrations(final PhysicsSurfaceSubscriptions registry) {
        final List<Registration> remaining = new ArrayList<>();
        registry.drainRegistrationsLocked(remaining);
        return remaining;
    }

    private static SurfaceFixture surfaceFixture(final PhysicsEditorCoordinator coordinator) {
        final RowSource source = new RowSource("group-a", true);
        final RowOuter outer = new RowOuter(source);
        final DefaultTableModel model =
                new DefaultTableModel(new Object[][] {{true, 1}}, new Object[] {"Enabled", "Priority"});
        return new SurfaceFixture(
                new PhysicsNativeTableSurface(coordinator, new JTable(model), outer, SURFACE_PROFILE), source);
    }

    // Runs the deferred row-listener installation so publishRowsIfChanged starts from the host row state.
    private static void flushEdt() throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return;
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static HostPanelSurface stubPanelSurface() {
        return new HostPanelSurface() {
            @Override
            public String surfaceId() {
                return SURFACE_ID;
            }

            @Override
            public Registration attachSectionedContent(
                    final SlotPosition position,
                    final List<HostPanelSection> sections,
                    final Consumer<String> onSectionHeaderClick) {
                return () -> {};
            }

            @Override
            public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {}

            @Override
            public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
                return Optional.empty();
            }

            @Override
            public Registration subscribePhysicsParameterState(
                    final Consumer<PhysicsSimulatorParameterState> listener) {
                return () -> {};
            }
        };
    }

    private record SurfaceFixture(PhysicsNativeTableSurface surface, RowSource source) {}

    /** Host stand-in whose group list feeds {@link PhysicsNativeTableSurface#rows()}. */
    static final class RowOuter {
        private final List<RowSource> sources;

        RowOuter(final RowSource... sources) {
            this.sources = new ArrayList<>(List.of(sources));
        }

        public RowSourceSet getPhysicsSettingsSourceSet() {
            return new RowSourceSet(List.copyOf(sources));
        }
    }

    record RowSourceSet(List<RowSource> sources) {
        public List<RowSource> getSources() {
            return sources;
        }
    }

    static final class RowSource {
        private final String guid;
        private boolean enabled;

        RowSource(final String guid, final boolean enabled) {
            this.guid = guid;
            this.enabled = enabled;
        }

        public String getGuid() {
            return guid;
        }

        public boolean getEnable() {
            return enabled;
        }

        public void setEnable(final boolean value) {
            this.enabled = value;
        }
    }
}

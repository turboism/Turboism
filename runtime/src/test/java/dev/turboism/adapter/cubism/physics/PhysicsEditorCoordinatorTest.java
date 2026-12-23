package dev.turboism.adapter.cubism.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.NativePhysicsParameterOverview;
import dev.turboism.permissions.ServiceGateInstaller;
import dev.turboism.sdk.cubism.physics.PhysicsEditorContribution;
import dev.turboism.sdk.cubism.physics.PhysicsEditorService;
import dev.turboism.sdk.plugin.DisposableScope;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

class PhysicsEditorCoordinatorTest {

    @Test
    void pluginScopedServiceForwardsDelegateAvailability() {
        final PhysicsEditorService unavailable =
                scoped(PhysicsEditorService.unavailable(), new DisposableScope(), () -> true);
        assertFalse(unavailable.isAvailable(), "a scoped view of the sentinel reports unavailable");

        final PhysicsEditorService available =
                scoped(new PhysicsEditorCoordinator(), new DisposableScope(), () -> true);
        assertTrue(available.isAvailable(), "a scoped view of the live coordinator reports available");
    }

    /**
     * The gated view of a physics editor service, exactly as the capability factory installs it:
     * fenced by the owning scope's liveness, delegating to {@code delegate}.
     */
    private static PhysicsEditorService scoped(
            final PhysicsEditorService delegate,
            final DisposableScope scope,
            final java.util.function.BooleanSupplier scopeActive) {
        return ServiceGateInstaller.install(
                PhysicsEditorService.class,
                delegate,
                dev.turboism.permissions.PermissionChecker.allowAll(),
                scope,
                scopeActive,
                ServiceGateInstaller.rowsFor(PhysicsEditorService.class));
    }

    @Test
    void coordinatorReportsUnavailableAfterClose() {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        assertTrue(coordinator.isAvailable());
        coordinator.close();
        assertFalse(coordinator.isAvailable(), "a closed coordinator must report unavailable");
    }

    @Test
    void parameterPanelHookIgnoresForeignPanelsAndClosesCleanly() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final var registration = coordinator.contribute(new PhysicsEditorContribution(true, true));
        onEdt(() -> {
            coordinator.onParameterPanelConstructed(new Object());
            return null;
        });
        assertNull(
                NativePhysicsParameterOverview.attach(new Object(), java.util.Locale.ENGLISH),
                "an unreviewed panel is refused without touching the host layout");
        registration.close();
        coordinator.close();
    }

    private static final PhysicsEditorHostProfile PROFILE = new PhysicsEditorHostProfile(
            Panel.class.getName().replace('.', '/'),
            "getTableArea",
            "this$0",
            "l",
            "getSources",
            "getEnable",
            "setEnable",
            "getGuid",
            "b",
            "n",
            "d");

    @Test
    void headerToggleUsesOneHostTransactionAndRestoresFlagsWhenThePanelReopens() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, true, false);

        final Panel first = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(first, PROFILE));
        flushEdt();

        assertEquals("indeterminate", first.table.getTableHeader().getClientProperty("turboism.physics.state"));
        clickEnableHeader(first.table);
        assertEquals(List.of(true, true, true), outer.values());
        assertEquals(List.of("begin", "commit"), outer.transactions);

        outer.sources.forEach(source -> source.setEnable(false));
        final Panel reopened = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(reopened, PROFILE));
        flushEdt();

        assertEquals(List.of(true, true, true), outer.values());
        assertEquals(List.of("begin", "commit", "begin", "commit"), outer.transactions);
        assertEquals("selected", reopened.table.getTableHeader().getClientProperty("turboism.physics.state"));
    }

    @Test
    void headerIconReflectsTheCurrentAggregateSelectionState() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, false));
        final Panel panel = onEdt(() -> new Panel(new Outer(false, false)));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        final int unselectedPixels = onEdt(() -> headerIconPixels(panel.table, false));
        clickEnableHeader(panel.table);
        final int selectedPixels = onEdt(() -> headerIconPixels(panel.table, false));

        assertNotEquals(unselectedPixels, selectedPixels);
    }

    @Test
    void hoveredButtonHeaderKeepsTheAggregateSelectionState() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, false));
        final Panel panel = onEdt(() -> new Panel(new Outer(false, false)));
        onEdt(() -> panel.table
                .getTableHeader()
                .setDefaultRenderer((table, value, selected, focused, row, column) ->
                        focused ? new JButton(value.toString()) : new JLabel(value.toString())));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        final int unselectedHoverPixels = onEdt(() -> headerIconPixels(panel.table, true));
        clickEnableHeader(panel.table);
        final int selectedHoverPixels = onEdt(() -> headerIconPixels(panel.table, true));

        assertNotEquals(unselectedHoverPixels, selectedHoverPixels);
    }

    @Test
    void hostPublishedRowStateIsNotWrittenIntoTheModelTwice() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, false));
        final Panel panel = onEdt(() -> new Panel(new Outer(false, true, false)));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();
        panel.model.writes = 0;

        clickEnableHeader(panel.table);

        assertEquals(3, panel.model.writes);
    }

    @Test
    void ordinaryRowEditsAreAlsoRetainedWhenThePanelReopens() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel first = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(first, PROFILE));
        flushEdt();

        onEdt(() -> {
            outer.sources.get(1).setEnable(true);
            first.table.getModel().setValueAt(true, 1, 0);
        });
        flushEdt();
        outer.sources.forEach(source -> source.setEnable(false));

        final Panel reopened = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(reopened, PROFILE));
        flushEdt();

        assertEquals(List.of(false, true), outer.values());
        assertEquals(List.of("begin", "commit"), outer.transactions);
    }

    @Test
    void failedBulkMutationRollsBackAndDoesNotReplaceTheRetainedState() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();
        outer.failAt = 1;

        clickEnableHeader(panel.table);

        assertEquals(List.of(false, false), outer.values());
        assertEquals(List.of("begin", "rollback"), outer.transactions);
        assertFalse(panel.table.getTableHeader().isEnabled());
    }

    @Test
    void closingTheContributionRemovesTheHeaderBehavior() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final var registration = coordinator.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        registration.close();
        clickEnableHeader(panel.table);

        assertEquals(List.of(false, false), outer.values());
        assertTrue(outer.transactions.isEmpty());
    }

    @Test
    void pluginScopeCloseRevokesContributionAndInstalledBehavior() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        service.contribute(new PhysicsEditorContribution(true, true));
        final Outer outer = new Outer(false, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        scope.close();
        flushEdt();

        clickEnableHeader(panel.table);
        assertEquals(List.of(false, false), outer.values());
        assertTrue(outer.transactions.isEmpty());
        // The contribution slot is released for the next contributor on the shared coordinator.
        coordinator.contribute(new PhysicsEditorContribution(true, false)).close();
    }

    @Test
    void retainedStateIsScopedPerModelIdentity() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<String> activeModel =
                new java.util.concurrent.atomic.AtomicReference<>("model-A");
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator(
                new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry(),
                () -> java.util.Locale.ENGLISH,
                () -> java.util.Optional.ofNullable(activeModel.get()));
        coordinator.contribute(new PhysicsEditorContribution(true, true));

        final Outer modelA = new Outer(true, true);
        final Panel panelA = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(panelA, PROFILE));
        flushEdt();

        // Disable g0 on model A via ordinary row edit.
        onEdt(() -> {
            modelA.sources.get(0).setEnable(false);
            panelA.table.getModel().setValueAt(false, 0, 0);
        });
        flushEdt();

        // Switch to model B which shares the same group GUIDs ("g0", "g1") and starts enabled.
        activeModel.set("model-B");
        final Outer modelB = new Outer(true, true);
        final Panel panelB = onEdt(() -> new Panel(modelB));
        onEdt(() -> coordinator.onPanelConstructed(panelB, PROFILE));
        flushEdt();

        assertEquals(List.of(true, true), modelB.values(), "model A's disabled g0 must not bleed into model B");
        assertTrue(modelB.transactions.isEmpty(), "model B needs no restore transaction");

        // Reopen model A with reset host flags: model A's retained state still restores.
        activeModel.set("model-A");
        modelA.sources.forEach(source -> source.setEnable(true));
        final Panel reopenedA = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedA, PROFILE));
        flushEdt();

        assertEquals(List.of(false, true), modelA.values(), "model A restores its own retained enable flags");
    }

    @Test
    void removeModelAndContributionUnregisterClearRetainedState() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<String> activeModel =
                new java.util.concurrent.atomic.AtomicReference<>("model-A");
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator(
                new dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry(),
                () -> java.util.Locale.ENGLISH,
                () -> java.util.Optional.ofNullable(activeModel.get()));
        final var registration = coordinator.contribute(new PhysicsEditorContribution(true, true));

        final Outer modelA = new Outer(true, true);
        final Panel panelA = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(panelA, PROFILE));
        flushEdt();
        clickEnableHeader(panelA.table); // all false
        assertEquals(List.of(false, false), modelA.values());

        // Closing model A clears its retained map so reopening does not re-apply old state.
        coordinator.removeModel("model-A");
        modelA.sources.forEach(source -> source.setEnable(true));
        modelA.transactions.clear();
        final Panel reopenedAfterRemove = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedAfterRemove, PROFILE));
        flushEdt();
        assertEquals(List.of(true, true), modelA.values(), "removed model must not restore stale flags");
        assertTrue(modelA.transactions.isEmpty());

        // Re-record retained state, then unregister contribution: retained state is cleared.
        clickEnableHeader(reopenedAfterRemove.table); // all false
        assertEquals(List.of(false, false), modelA.values());
        registration.close();

        coordinator.contribute(new PhysicsEditorContribution(true, true));
        modelA.sources.forEach(source -> source.setEnable(true));
        modelA.transactions.clear();
        final Panel reopenedAfterUnregister = onEdt(() -> new Panel(modelA));
        onEdt(() -> coordinator.onPanelConstructed(reopenedAfterUnregister, PROFILE));
        flushEdt();
        assertEquals(
                List.of(true, true), modelA.values(), "unregistering a contribution must clear retained enable flags");
        assertTrue(modelA.transactions.isEmpty());
    }

    @Test
    void contributeOnClosedScopeIsRejectedWithoutClaimingTheSharedSlot() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        scope.close();

        assertThrows(IllegalStateException.class, () -> service.contribute(new PhysicsEditorContribution(true, false)));

        coordinator.contribute(new PhysicsEditorContribution(false, true)).close();
    }

    @Test
    void scopedRegistrationCloseIsIdempotentAcrossScopeClose() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        final var registration = service.contribute(new PhysicsEditorContribution(true, false));

        registration.close();
        registration.close();
        scope.close();
        registration.close();

        coordinator.contribute(new PhysicsEditorContribution(false, true)).close();
    }

    @Test
    void contributionAttemptedWhileScopeClosesLeavesNoLiveRegistration() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        scope.register(() -> {
            scopeActive.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService service = scoped(coordinator, scope, scopeActive::get);
        final AtomicBoolean contributed = new AtomicBoolean();
        scope.register(() -> {
            try {
                service.contribute(new PhysicsEditorContribution(false, true));
                contributed.set(true);
            } catch (IllegalStateException expected) {
                // stale service or a scope-closed race must reject the contribution
            }
        });

        scope.close();

        assertFalse(contributed.get());
        // Whatever interleaving occurred, the shared coordinator slot is free.
        coordinator.contribute(new PhysicsEditorContribution(true, false)).close();
    }

    @Test
    void closingOneScopeLeavesSharedCoordinatorUsableForOtherPlugins() throws Exception {
        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final AtomicBoolean activeA = new AtomicBoolean(true);
        final AtomicBoolean activeB = new AtomicBoolean(true);
        scopeA.register(() -> {
            activeA.set(false);
        });
        scopeB.register(() -> {
            activeB.set(false);
        });
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final PhysicsEditorService serviceA = scoped(coordinator, scopeA, activeA::get);
        final PhysicsEditorService serviceB = scoped(coordinator, scopeB, activeB::get);

        serviceA.contribute(new PhysicsEditorContribution(true, false));
        scopeA.close();

        // Plugin B still owns the shared coordinator after plugin A leaves.
        serviceB.contribute(new PhysicsEditorContribution(false, true)).close();
        coordinator.contribute(new PhysicsEditorContribution(true, false)).close();
        scopeB.close();
    }

    @Test
    void hostTableSurfaceExposesHeaderCheckBoxAndBulkMutationWithoutLegacyContribution() throws Exception {
        final PhysicsEditorCoordinator coordinator = new PhysicsEditorCoordinator();
        final java.util.concurrent.atomic.AtomicReference<dev.turboism.sdk.ui.table.HostTableSurface> opened =
                new java.util.concurrent.atomic.AtomicReference<>();
        final var subscription = coordinator.subscribeTables(
                dev.turboism.sdk.ui.table.HostTableSurfaceService.PHYSICS_GROUPS_TABLE_ID,
                event -> opened.set(event.surface()));

        final Outer outer = new Outer(true, false);
        final Panel panel = onEdt(() -> new Panel(outer));
        onEdt(() -> coordinator.onPanelConstructed(panel, PROFILE));
        flushEdt();

        final var surface = opened.get();
        org.junit.jupiter.api.Assertions.assertNotNull(surface);
        assertEquals(2, surface.rows().size());
        final AtomicBoolean clicked = new AtomicBoolean();
        final var headerReg = surface.setColumnHeaderCheckBox(
                0, dev.turboism.sdk.ui.table.HeaderCheckState.INDETERMINATE, () -> clicked.set(true));
        flushEdt();

        clickEnableHeader(panel.table);
        assertTrue(clicked.get(), "left-clicking the decorated column header must invoke the plugin callback");

        surface.applyRowEnabledStates(java.util.Map.of("g0", true, "g1", true));
        flushEdt();
        assertEquals(List.of(true, true), outer.values());

        headerReg.close();
        subscription.close();
        coordinator.close();
    }

    private static void clickEnableHeader(final JTable table) throws Exception {
        onEdt(() -> {
            final int x = table.getTableHeader().getHeaderRect(0).x + 2;
            final MouseEvent event = new MouseEvent(
                    table.getTableHeader(),
                    MouseEvent.MOUSE_CLICKED,
                    System.currentTimeMillis(),
                    0,
                    x,
                    2,
                    1,
                    false,
                    MouseEvent.BUTTON1);
            for (var listener : table.getTableHeader().getMouseListeners()) listener.mouseClicked(event);
        });
        flushEdt();
    }

    private static int headerIconPixels(final JTable table, final boolean focused) {
        final var renderer = table.getTableHeader().getDefaultRenderer();
        final Component component = renderer.getTableCellRendererComponent(
                table, table.getColumnModel().getColumn(0).getHeaderValue(), false, focused, -1, 0);
        final Icon icon = component instanceof JLabel label ? label.getIcon() : ((AbstractButton) component).getIcon();
        final BufferedImage image =
                new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            icon.paintIcon(component, graphics, 0, 0);
        } finally {
            graphics.dispose();
        }
        int pixels = 1;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) pixels = 31 * pixels + image.getRGB(x, y);
        }
        return pixels;
    }

    private static void flushEdt() throws Exception {
        onEdt(() -> {});
    }

    private static <T> T onEdt(final ThrowingSupplier<T> supplier) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return supplier.get();
        final Object[] result = new Object[1];
        final Throwable[] failure = new Throwable[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                result[0] = supplier.get();
            } catch (Throwable throwable) {
                failure[0] = throwable;
            }
        });
        if (failure[0] != null) throw new RuntimeException(failure[0]);
        @SuppressWarnings("unchecked")
        final T value = (T) result[0];
        return value;
    }

    private static void onEdt(final ThrowingRunnable runnable) throws Exception {
        onEdt(() -> {
            runnable.run();
            return null;
        });
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    static final class Panel {
        private final Outer this$0;
        private final CountingTableModel model;
        private final JTable table;

        Panel(final Outer outer) {
            this.this$0 = outer;
            this.model = new CountingTableModel(
                    outer.sources.stream()
                            .map(source -> new Object[] {source.getEnable(), 1, source.getGuid(), "", "", "", ""})
                            .toArray(Object[][]::new),
                    new Object[] {"Enabled", "Priority", "Name", "Input", "Output", "Normalization", "Preview"});
            this.table = new JTable(model);
            outer.model = model;
        }

        public TableArea getTableArea() {
            return new TableArea(table);
        }
    }

    record TableArea(JTable table) {
        public JTable getJTable() {
            return table;
        }
    }

    static final class CountingTableModel extends DefaultTableModel {
        private int writes;

        CountingTableModel(final Object[][] data, final Object[] columns) {
            super(data, columns);
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == 0 ? Boolean.class : columnIndex == 1 ? Integer.class : String.class;
        }

        @Override
        public void setValueAt(final Object value, final int row, final int column) {
            writes++;
            super.setValueAt(value, row, column);
        }
    }

    static final class Outer {
        private final List<Source> sources = new ArrayList<>();
        private final List<String> transactions = new ArrayList<>();
        private List<Boolean> checkpoint;
        private int failAt = -1;
        private int writes;
        private CountingTableModel model;

        Outer(final boolean... values) {
            for (int index = 0; index < values.length; index++)
                sources.add(new Source(this, "g" + index, values[index]));
        }

        private SourceSet l() {
            return new SourceSet(sources);
        }

        private Object b() {
            transactions.add("begin");
            checkpoint = values();
            writes = 0;
            return new Object();
        }

        private void n() {
            transactions.add("commit");
            if (model != null) {
                for (int index = 0; index < sources.size(); index++)
                    model.setValueAt(sources.get(index).getEnable(), index, 0);
            }
        }

        private void d() {
            transactions.add("rollback");
            for (int index = 0; index < sources.size(); index++) sources.get(index).enabled = checkpoint.get(index);
        }

        private List<Boolean> values() {
            return sources.stream().map(Source::getEnable).toList();
        }
    }

    record SourceSet(List<Source> sources) {
        public List<Source> getSources() {
            return sources;
        }
    }

    static final class Source {
        private final Outer owner;
        private final String guid;
        private boolean enabled;

        Source(final Outer owner, final String guid, final boolean enabled) {
            this.owner = owner;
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
            if (owner.writes++ == owner.failAt) throw new IllegalStateException("fixture failure");
            enabled = value;
        }
    }
}

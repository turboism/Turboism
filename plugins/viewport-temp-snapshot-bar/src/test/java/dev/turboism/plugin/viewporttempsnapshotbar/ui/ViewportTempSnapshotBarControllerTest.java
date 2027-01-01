package dev.turboism.plugin.viewporttempsnapshotbar.ui;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.viewporttempsnapshotbar.ViewportTempSnapshotBarPlugin;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotSlotState;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class ViewportTempSnapshotBarControllerTest {

    @Test
    void rendersAllFourSlotStatesAndSupportsPrimarySecondaryHideAndMenuActions() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService(stateOf(
                new TempSnapshotSlotState(0, false, false, false),
                new TempSnapshotSlotState(1, true, false, false),
                new TempSnapshotSlotState(2, true, true, false),
                new TempSnapshotSlotState(3, false, false, true)));
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicReference<Runnable> uiReadyCallback = new AtomicReference<>();

        final PluginContext context =
                fakeContext(service, published, actions, eventBus, uiReadyCallback, true, new AtomicInteger());

        try (ViewportTempSnapshotBarController controller = new ViewportTempSnapshotBarController(context)) {
            controller.start();

            // Verify 10 global commands + 1 internal widget action
            assertEquals(11, actions.size());
            for (int i = 0; i < ModelingTempSnapshotService.SLOT_COUNT; i++) {
                final ActionRegistry.Action toggle =
                        actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_TOGGLE.get(i));
                final ActionRegistry.Action save =
                        actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(i));
                assertEquals(ActionScope.GLOBAL_COMMAND, toggle.scope());
                assertEquals(
                        Optional.of(ViewportTempSnapshotBarController.DEFAULT_TOGGLE_SHORTCUTS.get(i)),
                        toggle.defaultShortcut());
                assertEquals(ActionScope.GLOBAL_COMMAND, save.scope());
                assertEquals(
                        Optional.of(ViewportTempSnapshotBarController.DEFAULT_SAVE_SHORTCUTS.get(i)),
                        save.defaultShortcut());
            }
            assertEquals(
                    ActionScope.GLOBAL_COMMAND,
                    actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_HIDE).scope());
            assertEquals(
                    Optional.of(ViewportTempSnapshotBarController.DEFAULT_HIDE_SHORTCUT),
                    actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_HIDE).defaultShortcut());
            assertEquals(
                    ActionScope.GLOBAL_COMMAND,
                    actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_REFRESH)
                            .scope());
            assertEquals(
                    Optional.of(ViewportTempSnapshotBarController.DEFAULT_REFRESH_SHORTCUT),
                    actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_REFRESH)
                            .defaultShortcut());
            assertEquals(
                    ActionScope.INTERNAL_WIDGET,
                    actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_MENU).scope());

            // Verify top horizontal strip layout and all 4 slot visual states
            assertEquals(1, published.size());
            final HorizontalPanelContribution initial = lastPublished(published);
            assertTrue(initial.visible());
            assertEquals(HorizontalToolbarContribution.HorizontalSide.TOP, initial.side());
            assertEquals(ViewportTempSnapshotBarController.CONTRIBUTION_ID, initial.contributionId());

            final List<HorizontalStripView.ChipButton> chips = chipButtons(initial.content());
            assertEquals(5, chips.size());

            // Slot 1: empty -> primary calls save(0), secondary calls save(0)
            assertEquals("S1 \u25CB", chips.get(0).label());
            assertFalse(chips.get(0).emphasized());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(0),
                    chips.get(0).actionId());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(0),
                    chips.get(0).secondaryActionId());

            // Slot 2: saved inactive -> primary calls toggle(1), secondary calls save(1)
            assertEquals("S2", chips.get(1).label());
            assertFalse(chips.get(1).emphasized());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_TOGGLE.get(1),
                    chips.get(1).actionId());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(1),
                    chips.get(1).secondaryActionId());

            // Slot 3: visible active -> emphasized=true, primary calls toggle(2), secondary calls save(2)
            assertEquals("S3 \u25CF", chips.get(2).label());
            assertTrue(chips.get(2).emphasized());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_TOGGLE.get(2),
                    chips.get(2).actionId());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(2),
                    chips.get(2).secondaryActionId());

            // Slot 4: savePending -> pending label
            assertEquals("S4...", chips.get(3).label());
            assertFalse(chips.get(3).emphasized());

            // Hide button is enabled while slot 3 is visible
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.CONTROL_HIDE_ID,
                    chips.get(4).id());
            assertTrue(chips.get(4).enabled());

            // Compact menu has 4 save items + 1 refresh item
            final HorizontalStripView.MenuButton menu = menuButton(initial.content());
            assertEquals(5, menu.items().size());
            assertTrue(menu.items().get(3).selected());
            assertEquals(
                    ViewportTempSnapshotBarViewBuilder.MENU_VALUE_REFRESH,
                    menu.items().get(4).value());

            // Clicking empty slot 1 primary action invokes save(0)
            actions.get(chips.get(0).actionId()).handler().accept(emptyActionContext());
            assertEquals(List.of("save:0"), service.calls);
            assertEquals(
                    "S1...",
                    chipButtons(lastPublished(published).content()).get(0).label());

            // Clicking saved slot 2 primary action invokes toggle(1) and switches visible slot to 1
            actions.get(chips.get(1).actionId()).handler().accept(emptyActionContext());
            assertEquals(List.of("save:0", "toggle:1"), service.calls);
            final List<HorizontalStripView.ChipButton> afterToggle =
                    chipButtons(lastPublished(published).content());
            assertTrue(afterToggle.get(1).emphasized());
            assertFalse(afterToggle.get(2).emphasized());

            // Secondary action on saved slot 2 invokes save(1) to overwrite
            actions.get(afterToggle.get(1).secondaryActionId()).handler().accept(emptyActionContext());
            assertEquals(List.of("save:0", "toggle:1", "save:1"), service.calls);

            // Hide chip invokes hide() and disables Hide button once no slot is visible
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_HIDE)
                    .handler()
                    .accept(emptyActionContext());
            assertEquals(List.of("save:0", "toggle:1", "save:1", "hide"), service.calls);
            assertFalse(chipButtons(lastPublished(published).content()).get(4).enabled());

            // Menu save slot 3 invokes save(2)
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_MENU)
                    .handler()
                    .accept(uiActionContext(UiActionEvent.selection(
                            ViewportTempSnapshotBarViewBuilder.CONTROL_MENU_ID,
                            ViewportTempSnapshotBarViewBuilder.MENU_VALUE_SAVE_PREFIX + "2")));
            assertEquals("save:2", service.calls.get(service.calls.size() - 1));

            // View deduplication: refreshing with unchanged state does not republish
            final int countBeforeRefresh = published.size();
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_MENU)
                    .handler()
                    .accept(uiActionContext(UiActionEvent.selection(
                            ViewportTempSnapshotBarViewBuilder.CONTROL_MENU_ID,
                            ViewportTempSnapshotBarViewBuilder.MENU_VALUE_REFRESH)));
            assertEquals(countBeforeRefresh, published.size());
        }
    }

    @Test
    void refreshesOnLifecycleEventsAndHandlesAllOperationStatusesCleanly() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService(allEmptyState());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();

        final PluginContext context =
                fakeContext(service, published, actions, eventBus, new AtomicReference<>(), true, new AtomicInteger());

        try (ViewportTempSnapshotBarController controller = new ViewportTempSnapshotBarController(context)) {
            controller.start();
            assertEquals(1, published.size());

            // Toggling an empty slot returns SLOT_EMPTY and keeps strip visible without error
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_TOGGLE.get(0))
                    .handler()
                    .accept(emptyActionContext());
            assertEquals(List.of("toggle:0"), service.calls);
            assertTrue(lastPublished(published).visible());

            // Hiding when nothing is visible returns NO_OP cleanly
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_HIDE)
                    .handler()
                    .accept(emptyActionContext());
            assertEquals(List.of("toggle:0", "hide"), service.calls);
            assertTrue(lastPublished(published).visible());

            // External ModelingTempSnapshotLifecycleEvent.After (e.g., from MCP) refreshes strip immediately
            service.state = stateOf(
                    new TempSnapshotSlotState(0, true, true, false),
                    new TempSnapshotSlotState(1, false, false, false),
                    new TempSnapshotSlotState(2, false, false, false),
                    new TempSnapshotSlotState(3, false, false, false));
            eventBus.publish(new ModelingTempSnapshotLifecycleEvent.After(
                    ModelingTempSnapshotLifecycleEvent.Operation.SHOW, 0, Optional.of("mcp"), true));
            assertTrue(chipButtons(lastPublished(published).content()).get(0).emphasized());
            assertTrue(chipButtons(lastPublished(published).content()).get(4).enabled());

            // Document CLOSE hides strip immediately; SWITCH_ACTIVE restores it
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE, true, Optional.empty(), Optional.empty()));
            assertFalse(lastPublished(published).visible());
            assertTrue(lastPublished(published).content().items().isEmpty());

            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true, Optional.empty(), Optional.empty()));
            assertTrue(lastPublished(published).visible());

            // NOT_MODELING_VIEW status from an operation fails closed and hides strip
            service.forcedStatus = TempSnapshotOperationStatus.NOT_MODELING_VIEW;
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(1))
                    .handler()
                    .accept(emptyActionContext());
            assertFalse(lastPublished(published).visible());

            // Recover and test UNAVAILABLE status also fails closed
            service.forcedStatus = null;
            controller.refreshFromHost();
            assertTrue(lastPublished(published).visible());

            service.forcedStatus = TempSnapshotOperationStatus.UNAVAILABLE;
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_HIDE)
                    .handler()
                    .accept(emptyActionContext());
            assertFalse(lastPublished(published).visible());
        }
    }

    @Test
    void failsClosedOutsideModelingViewOrWhenHostUnavailableAndRecoversOnHostReady() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService(TempSnapshotState.notModelingView());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicReference<Runnable> uiReadyCallback = new AtomicReference<>();

        final PluginContext context =
                fakeContext(service, published, actions, eventBus, uiReadyCallback, true, new AtomicInteger());

        try (ViewportTempSnapshotBarController controller = new ViewportTempSnapshotBarController(context)) {
            controller.start();
            assertFalse(lastPublished(published).visible());
            assertTrue(lastPublished(published).content().items().isEmpty());

            // Shortcuts while service unavailable degrade cleanly to no-op
            service.available.set(false);
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(0))
                    .handler()
                    .accept(emptyActionContext());
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_TOGGLE.get(0))
                    .handler()
                    .accept(emptyActionContext());
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_HIDE)
                    .handler()
                    .accept(emptyActionContext());
            assertTrue(service.calls.isEmpty());

            // When modeling view becomes available and onUiHostReady fires, strip appears
            service.available.set(true);
            service.state = allEmptyState();
            uiReadyCallback.get().run();
            assertTrue(lastPublished(published).visible());
            assertEquals(5, chipButtons(lastPublished(published).content()).size());
        }

        // When UiHostCapabilityService is unavailable, start() registers nothing
        final List<HorizontalPanelContribution> unavailablePublished = new ArrayList<>();
        final Map<String, ActionRegistry.Action> unavailableActions = new LinkedHashMap<>();
        final FakeEventBus unavailableBus = new FakeEventBus();
        final PluginContext unavailableContext = fakeContext(
                service,
                unavailablePublished,
                unavailableActions,
                unavailableBus,
                new AtomicReference<>(),
                false,
                new AtomicInteger());
        try (ViewportTempSnapshotBarController controller = new ViewportTempSnapshotBarController(unavailableContext)) {
            controller.start();
            assertTrue(unavailablePublished.isEmpty());
            assertTrue(unavailableActions.isEmpty());
            assertEquals(0, unavailableBus.totalListeners());
        }
    }

    @Test
    void releasesAllRegistrationsAcrossRepeatedEnableDisableAndShutdown() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService(allEmptyState());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicInteger openPanelRegistrations = new AtomicInteger();

        final PluginContext context = fakeContext(
                service, published, actions, eventBus, new AtomicReference<>(), true, openPanelRegistrations);

        final ViewportTempSnapshotBarPlugin plugin = new ViewportTempSnapshotBarPlugin();
        plugin.init(context);

        plugin.enable();
        assertEquals(11, actions.size());
        assertEquals(2, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        // Second enable is idempotent
        plugin.enable();
        assertEquals(11, actions.size());
        assertEquals(2, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        plugin.disable();
        assertTrue(actions.isEmpty());
        assertEquals(0, eventBus.totalListeners());
        assertEquals(0, openPanelRegistrations.get());

        // Re-enable and shutdown cleanly releases everything again
        plugin.enable();
        assertEquals(11, actions.size());
        assertEquals(2, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        plugin.shutdown();
        assertTrue(actions.isEmpty());
        assertEquals(0, eventBus.totalListeners());
        assertEquals(0, openPanelRegistrations.get());
    }

    @Test
    void publishClosesPreviousContributionBeforeRegisteringReplacement() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService(allEmptyState());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicInteger openPanelRegistrations = new AtomicInteger();
        final AtomicInteger maxOpenPanelRegistrations = new AtomicInteger();
        final List<String> panelLifecycleEvents = new ArrayList<>();

        final PluginContext context = fakeContext(
                service,
                published,
                actions,
                eventBus,
                new AtomicReference<>(),
                true,
                openPanelRegistrations,
                maxOpenPanelRegistrations,
                panelLifecycleEvents,
                new ArrayList<>());

        try (ViewportTempSnapshotBarController controller = new ViewportTempSnapshotBarController(context)) {
            controller.start();
            assertEquals(1, openPanelRegistrations.get());
            assertEquals(1, maxOpenPanelRegistrations.get());

            // Trigger two state transitions that republish the horizontal strip
            actions.get(ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(0))
                    .handler()
                    .accept(emptyActionContext());
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE, true, Optional.empty(), Optional.empty()));

            assertEquals(1, openPanelRegistrations.get());
            assertEquals(1, maxOpenPanelRegistrations.get());
            assertEquals(List.of("register:1", "close:1", "register:2", "close:2", "register:3"), panelLifecycleEvents);
        }
        assertEquals(0, openPanelRegistrations.get());
        assertEquals(
                List.of("register:1", "close:1", "register:2", "close:2", "register:3", "close:3"),
                panelLifecycleEvents);
    }

    @Test
    void disableCompletesAllRemainingCleanupAndResetsStateWhenListenerDisposalThrows() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService(allEmptyState());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        eventBus.failOnCloseForType = ProjectDocumentLifecycleEvent.After.class;
        final AtomicReference<Runnable> uiReadyCallback = new AtomicReference<>();
        final AtomicInteger openPanelRegistrations = new AtomicInteger();
        final List<String> errorLogs = new ArrayList<>();

        final PluginContext context = fakeContext(
                service,
                published,
                actions,
                eventBus,
                uiReadyCallback,
                true,
                openPanelRegistrations,
                new AtomicInteger(),
                new ArrayList<>(),
                errorLogs);

        final ViewportTempSnapshotBarPlugin plugin = new ViewportTempSnapshotBarPlugin();
        plugin.init(context);
        plugin.enable();

        assertEquals(11, actions.size());
        assertEquals(2, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());
        assertTrue(uiReadyCallback.get() != null);

        // Even though ProjectDocumentLifecycleEvent.After's close() throws, disable() does not throw,
        // still unregisters all remaining listeners, actions, and panel contribution, and logs the failure.
        assertDoesNotThrow(plugin::disable);

        assertTrue(actions.isEmpty());
        assertEquals(0, eventBus.totalListeners());
        assertEquals(0, openPanelRegistrations.get());
        assertEquals(null, uiReadyCallback.get());
        assertFalse(errorLogs.isEmpty());

        // Plugin state is cleanly reset so re-enabling and shutting down work normally
        eventBus.failOnCloseForType = null;
        assertDoesNotThrow(plugin::enable);
        assertEquals(11, actions.size());
        assertEquals(2, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        assertDoesNotThrow(plugin::shutdown);
        assertTrue(actions.isEmpty());
        assertEquals(0, eventBus.totalListeners());
        assertEquals(0, openPanelRegistrations.get());
    }

    private static TempSnapshotState allEmptyState() {
        return stateOf(
                new TempSnapshotSlotState(0, false, false, false),
                new TempSnapshotSlotState(1, false, false, false),
                new TempSnapshotSlotState(2, false, false, false),
                new TempSnapshotSlotState(3, false, false, false));
    }

    private static TempSnapshotState stateOf(final TempSnapshotSlotState... slots) {
        int visibleSlot = -1;
        int pendingSlot = -1;
        for (final TempSnapshotSlotState slot : slots) {
            if (slot.visible()) {
                visibleSlot = slot.slotIndex();
            }
            if (slot.savePending()) {
                pendingSlot = slot.slotIndex();
            }
        }
        return new TempSnapshotState(true, true, List.of(slots), visibleSlot, pendingSlot);
    }

    private static HorizontalPanelContribution lastPublished(final List<HorizontalPanelContribution> published) {
        return published.get(published.size() - 1);
    }

    private static List<HorizontalStripView.ChipButton> chipButtons(final HorizontalStripView view) {
        return view.items().stream()
                .filter(HorizontalStripView.ChipButton.class::isInstance)
                .map(HorizontalStripView.ChipButton.class::cast)
                .toList();
    }

    private static HorizontalStripView.MenuButton menuButton(final HorizontalStripView view) {
        return view.items().stream()
                .filter(HorizontalStripView.MenuButton.class::isInstance)
                .map(HorizontalStripView.MenuButton.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static ActionRegistry.ActionContext emptyActionContext() {
        return new ActionRegistry.ActionContext() {};
    }

    private static ActionRegistry.ActionContext uiActionContext(final UiActionEvent event) {
        return new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(event);
            }
        };
    }

    private static final class FakeTempSnapshotService implements ModelingTempSnapshotService {
        private final AtomicBoolean available = new AtomicBoolean(true);
        private final List<String> calls = new ArrayList<>();
        private TempSnapshotState state;
        private TempSnapshotOperationStatus forcedStatus;

        private FakeTempSnapshotService(final TempSnapshotState initialState) {
            this.state = initialState;
        }

        @Override
        public boolean isAvailable() {
            return available.get();
        }

        @Override
        public TempSnapshotState state() {
            if (!available.get()) {
                return TempSnapshotState.unavailable();
            }
            return state;
        }

        @Override
        public TempSnapshotOperationResult save(final int slotIndex) {
            calls.add("save:" + slotIndex);
            if (forcedStatus != null) {
                return new TempSnapshotOperationResult(
                        forcedStatus, slotIndex, TempSnapshotState.unavailable(), "forced");
            }
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state, "invalid slot");
            }
            final List<TempSnapshotSlotState> updated = new ArrayList<>(SLOT_COUNT);
            for (final TempSnapshotSlotState slot : state.slots()) {
                if (slot.slotIndex() == slotIndex) {
                    updated.add(new TempSnapshotSlotState(slotIndex, slot.saved(), slot.visible(), true));
                } else {
                    updated.add(slot);
                }
            }
            state = stateOf(updated.toArray(TempSnapshotSlotState[]::new));
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, slotIndex, state, "saved");
        }

        @Override
        public TempSnapshotOperationResult show(final int slotIndex) {
            calls.add("show:" + slotIndex);
            return toggle(slotIndex);
        }

        @Override
        public TempSnapshotOperationResult toggle(final int slotIndex) {
            calls.add("toggle:" + slotIndex);
            if (forcedStatus != null) {
                return new TempSnapshotOperationResult(
                        forcedStatus, slotIndex, TempSnapshotState.unavailable(), "forced");
            }
            final TempSnapshotSlotState target = state.slots().get(slotIndex);
            if (!target.saved()) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.SLOT_EMPTY, slotIndex, state, "slot empty");
            }
            final boolean nextVisible = !target.visible();
            final List<TempSnapshotSlotState> updated = new ArrayList<>(SLOT_COUNT);
            for (final TempSnapshotSlotState slot : state.slots()) {
                final boolean vis = slot.slotIndex() == slotIndex && nextVisible;
                updated.add(new TempSnapshotSlotState(slot.slotIndex(), slot.saved(), vis, slot.savePending()));
            }
            state = stateOf(updated.toArray(TempSnapshotSlotState[]::new));
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, slotIndex, state, "toggled");
        }

        @Override
        public TempSnapshotOperationResult hide() {
            calls.add("hide");
            if (forcedStatus != null) {
                return new TempSnapshotOperationResult(forcedStatus, -1, TempSnapshotState.unavailable(), "forced");
            }
            if (state.visibleSlotIndex() < 0) {
                return new TempSnapshotOperationResult(TempSnapshotOperationStatus.NO_OP, -1, state, "already hidden");
            }
            final List<TempSnapshotSlotState> updated = new ArrayList<>(SLOT_COUNT);
            for (final TempSnapshotSlotState slot : state.slots()) {
                updated.add(new TempSnapshotSlotState(slot.slotIndex(), slot.saved(), false, slot.savePending()));
            }
            state = stateOf(updated.toArray(TempSnapshotSlotState[]::new));
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, -1, state, "hidden");
        }
    }

    private static final class FakeEventBus implements EventBus {
        private final Map<Class<?>, List<Consumer<TurboismEvent>>> listeners = new LinkedHashMap<>();
        private Class<?> failOnCloseForType;

        @Override
        @SuppressWarnings("unchecked")
        public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
            final Consumer<TurboismEvent> wrapped = event -> listener.accept((T) event);
            listeners.computeIfAbsent(type, ignored -> new ArrayList<>()).add(wrapped);
            return () -> {
                listeners.getOrDefault(type, List.of()).remove(wrapped);
                if (type.equals(failOnCloseForType)) {
                    throw new IllegalStateException("simulated listener close failure for " + type.getSimpleName());
                }
            };
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<T> listener) {
            return subscribe(type, listener);
        }

        @Override
        public void publish(final TurboismEvent event) {
            final List<Consumer<TurboismEvent>> registered = listeners.get(event.getClass());
            if (registered != null) {
                for (final Consumer<TurboismEvent> listener : List.copyOf(registered)) {
                    listener.accept(event);
                }
            }
        }

        int totalListeners() {
            return listeners.values().stream().mapToInt(List::size).sum();
        }
    }

    private static PluginContext fakeContext(
            final ModelingTempSnapshotService tempSnapshotService,
            final List<HorizontalPanelContribution> published,
            final Map<String, ActionRegistry.Action> actions,
            final FakeEventBus eventBus,
            final AtomicReference<Runnable> uiReadyCallback,
            final boolean uiHostAvailable,
            final AtomicInteger openPanelRegistrations) {
        return fakeContext(
                tempSnapshotService,
                published,
                actions,
                eventBus,
                uiReadyCallback,
                uiHostAvailable,
                openPanelRegistrations,
                new AtomicInteger(),
                new ArrayList<>(),
                new ArrayList<>());
    }

    private static PluginContext fakeContext(
            final ModelingTempSnapshotService tempSnapshotService,
            final List<HorizontalPanelContribution> published,
            final Map<String, ActionRegistry.Action> actions,
            final FakeEventBus eventBus,
            final AtomicReference<Runnable> uiReadyCallback,
            final boolean uiHostAvailable,
            final AtomicInteger openPanelRegistrations,
            final AtomicInteger maxOpenPanelRegistrations,
            final List<String> panelLifecycleEvents,
            final List<String> errorLogs) {
        final PluginLogger noopLogger = new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                errorLogs.add(message);
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                errorLogs.add(message + ": " + throwable.getMessage());
            }
        };

        final AtomicInteger panelSequence = new AtomicInteger();
        final UiHostCapabilityService uiHost = uiHostAvailable
                ? (UiHostCapabilityService) Proxy.newProxyInstance(
                        UiHostCapabilityService.class.getClassLoader(),
                        new Class<?>[] {UiHostCapabilityService.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "isAvailable" -> true;
                            case "contributeHorizontalPanel" -> {
                                published.add((HorizontalPanelContribution) args[0]);
                                final int id = panelSequence.incrementAndGet();
                                panelLifecycleEvents.add("register:" + id);
                                final int openNow = openPanelRegistrations.incrementAndGet();
                                maxOpenPanelRegistrations.accumulateAndGet(openNow, Math::max);
                                final AtomicBoolean closed = new AtomicBoolean(false);
                                yield (Registration) () -> {
                                    if (closed.compareAndSet(false, true)) {
                                        panelLifecycleEvents.add("close:" + id);
                                        openPanelRegistrations.decrementAndGet();
                                    }
                                };
                            }
                            case "onUiHostReady" -> {
                                uiReadyCallback.set((Runnable) args[0]);
                                yield (Registration) () -> uiReadyCallback.set(null);
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        })
                : UiHostCapabilityService.unavailable();

        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("tempSnapshots".equals(method.getName())) {
                        return tempSnapshotService;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        final ActionRegistry actionRegistry = (id, action) -> {
            actions.put(id, action);
            return () -> actions.remove(id);
        };

        final PluginServiceDirectory serviceDirectory = (PluginServiceDirectory) Proxy.newProxyInstance(
                PluginServiceDirectory.class.getClassLoader(),
                new Class<?>[] {PluginServiceDirectory.class},
                (proxy, method, args) -> {
                    if ("find".equals(method.getName())) {
                        final Class<?> type = (Class<?>) args[0];
                        if (type == UiHostCapabilityService.class) {
                            return Optional.of(uiHost);
                        }
                        return Optional.empty();
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        final DisposableScope scope = new DisposableScope();
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "logger" -> noopLogger;
                        case "services" -> serviceDirectory;
                        case "cubism" -> cubism;
                        case "actions" -> actionRegistry;
                        case "eventBus" -> eventBus;
                        case "localization" -> PluginLocalization.unavailable();
                        case "disposableScope" -> scope;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }
}

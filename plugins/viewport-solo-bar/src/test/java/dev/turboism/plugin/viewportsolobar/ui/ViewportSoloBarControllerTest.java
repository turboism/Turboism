package dev.turboism.plugin.viewportsolobar.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.viewportsolobar.ViewportSoloBarPlugin;
import dev.turboism.plugin.viewportsolobar.model.SoloPresetConfig;
import dev.turboism.plugin.viewportsolobar.model.SoloPresetMode;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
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

final class ViewportSoloBarControllerTest {

    @Test
    void togglesAtomicallyGuardsEmptySelectionAndRefreshesOnEventsForCubism53() {
        final SoloPresetConfig config = SoloPresetConfig.loadDefault();
        final FakeSoloService soloService = new FakeSoloService(
                true,
                new ModelingSoloState(
                        false,
                        List.of("M_Existing"),
                        config.preset(SoloPresetMode.DIM).maskColorRgba(),
                        true,
                        Optional.of(true),
                        Optional.of(true)));
        final AtomicReference<SelectionSummary> selection = new AtomicReference<>(SelectionSummary.empty());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicReference<Runnable> uiReadyCallback = new AtomicReference<>();

        final PluginContext context = fakeContext(
                soloService, selection, published, actions, eventBus, uiReadyCallback, true, new AtomicInteger());

        try (ViewportSoloBarController controller = new ViewportSoloBarController(context, config)) {
            controller.start();

            // Verify global actions and default shortcut registration
            assertEquals(
                    ActionScope.GLOBAL_COMMAND,
                    actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).scope());
            assertEquals(
                    Optional.of(ViewportSoloBarController.DEFAULT_TOGGLE_SHORTCUT),
                    actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).defaultShortcut());
            assertEquals(
                    ActionScope.GLOBAL_COMMAND,
                    actions.get(ViewportSoloBarViewBuilder.ACTION_UPDATE_TARGETS)
                            .scope());
            assertEquals(
                    ActionScope.GLOBAL_COMMAND,
                    actions.get(ViewportSoloBarViewBuilder.ACTION_MODE_DIM).scope());
            assertEquals(
                    ActionScope.GLOBAL_COMMAND,
                    actions.get(ViewportSoloBarViewBuilder.ACTION_MODE_HIDE).scope());
            assertEquals(
                    ActionScope.INTERNAL_WIDGET,
                    actions.get(ViewportSoloBarViewBuilder.ACTION_PRESET_MENU).scope());

            // Initial state is visible, inactive, and exposes 4 menu items on 5.3.00+
            assertEquals(1, published.size());
            assertTrue(published.get(0).visible());
            final HorizontalStripView.MenuButton initialMenu =
                    menuButton(published.get(0).content());
            assertEquals(4, initialMenu.items().size());

            // Empty selection when inactive -> strict no-op without clearing existing targets
            actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).handler().accept(emptyActionContext());
            assertTrue(soloService.requests.isEmpty());
            assertEquals(List.of("M_Existing"), soloService.state.targetObjectIds());

            // Select two objects and toggle solo ON atomically
            final SelectionSummary twoSelected = selectionOf("M_EyeL", "D_Head");
            selection.set(twoSelected);
            eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), twoSelected));

            actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).handler().accept(emptyActionContext());
            assertEquals(1, soloService.requests.size());
            final ModelingSoloUpdateRequest enterRequest = soloService.requests.get(0);
            assertEquals(Optional.of(true), enterRequest.active());
            assertEquals(Optional.of(List.of("M_EyeL", "D_Head")), enterRequest.targetObjectIds());
            assertEquals(Optional.of(config.preset(SoloPresetMode.DIM).maskColorRgba()), enterRequest.maskColorRgba());
            assertEquals(Optional.of(true), enterRequest.applyOpacity());
            assertEquals(Optional.of(true), enterRequest.applyColor());

            final HorizontalStripView.ChipButton activeChip =
                    chipButton(lastPublished(published).content());
            assertTrue(activeChip.emphasized());
            assertEquals("Solo (2)", activeChip.label());

            // Secondary action updates solo targets in place while active
            final SelectionSummary oneSelected = selectionOf("M_Mouth");
            selection.set(oneSelected);
            eventBus.publish(new SelectionChangedEvent(twoSelected, oneSelected));
            actions.get(ViewportSoloBarViewBuilder.ACTION_UPDATE_TARGETS)
                    .handler()
                    .accept(emptyActionContext());
            assertEquals(2, soloService.requests.size());
            assertEquals(Optional.empty(), soloService.requests.get(1).active());
            assertEquals(
                    Optional.of(List.of("M_Mouth")), soloService.requests.get(1).targetObjectIds());
            assertEquals(
                    "Solo (1)", chipButton(lastPublished(published).content()).label());

            // Preset menu toggles 5.3 display controls
            actions.get(ViewportSoloBarViewBuilder.ACTION_PRESET_MENU)
                    .handler()
                    .accept(uiActionContext(UiActionEvent.selection(
                            ViewportSoloBarViewBuilder.CONTROL_PRESET_ID,
                            ViewportSoloBarViewBuilder.MENU_VALUE_TOGGLE_COLOR)));
            assertEquals(3, soloService.requests.size());
            assertEquals(Optional.of(false), soloService.requests.get(2).applyColor());
            assertEquals(Optional.empty(), soloService.requests.get(2).applyOpacity());

            // External ModelingSoloStateChangedEvent (e.g. from MCP or native Cubism menu) updates bar immediately
            final ModelingSoloState externalHideState = new ModelingSoloState(
                    true,
                    List.of("M_A", "M_B", "M_C"),
                    config.preset(SoloPresetMode.HIDE).maskColorRgba(),
                    true,
                    Optional.of(true),
                    Optional.of(false));
            soloService.state = externalHideState;
            eventBus.publish(new ModelingSoloStateChangedEvent(soloService.state, externalHideState));
            assertEquals(
                    "Solo (3)", chipButton(lastPublished(published).content()).label());
            assertTrue(menuButton(lastPublished(published).content()).label().startsWith("Hide"));

            // Toggling solo OFF atomically sets active=false only
            actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).handler().accept(emptyActionContext());
            assertEquals(4, soloService.requests.size());
            assertEquals(Optional.of(false), soloService.requests.get(3).active());
            assertTrue(soloService.requests.get(3).targetObjectIds().isEmpty());
            assertFalse(chipButton(lastPublished(published).content()).emphasized());

            // Document CLOSE hides strip; SWITCH_ACTIVE restores strip
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE, true, Optional.empty(), Optional.empty()));
            assertFalse(lastPublished(published).visible());

            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true, Optional.empty(), Optional.empty()));
            assertTrue(lastPublished(published).visible());
        }
    }

    @Test
    void degradesCleanlyOnCubism50To52WithoutDisplayControls() {
        final SoloPresetConfig config = SoloPresetConfig.loadDefault();
        final FakeSoloService soloService = new FakeSoloService(
                false,
                new ModelingSoloState(
                        false,
                        List.of(),
                        config.preset(SoloPresetMode.DIM).maskColorRgba(),
                        false,
                        Optional.empty(),
                        Optional.empty()));
        final AtomicReference<SelectionSummary> selection = new AtomicReference<>(selectionOf("M_Face"));
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();

        final PluginContext context = fakeContext(
                soloService,
                selection,
                published,
                actions,
                eventBus,
                new AtomicReference<>(),
                true,
                new AtomicInteger());

        try (ViewportSoloBarController controller = new ViewportSoloBarController(context, config)) {
            controller.start();

            // Menu has only Dim and Hide (no 5.3-only toggles)
            final HorizontalStripView.MenuButton menu =
                    menuButton(lastPublished(published).content());
            assertEquals(2, menu.items().size());

            // Switch to Hide preset -> sets alpha=0.0f maskColorRgba with empty display controls
            actions.get(ViewportSoloBarViewBuilder.ACTION_MODE_HIDE).handler().accept(emptyActionContext());
            assertEquals(1, soloService.requests.size());
            final ModelingSoloUpdateRequest hideRequest = soloService.requests.get(0);
            assertFalse(hideRequest.modifiesDisplayControls());
            assertTrue(hideRequest.applyOpacity().isEmpty());
            assertTrue(hideRequest.applyColor().isEmpty());
            assertEquals(0.0f, hideRequest.maskColorRgba().orElseThrow().alpha());

            // Enter solo -> never populates applyOpacity/applyColor
            actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).handler().accept(emptyActionContext());
            assertEquals(2, soloService.requests.size());
            assertFalse(soloService.requests.get(1).modifiesDisplayControls());
            assertEquals(Optional.of(true), soloService.requests.get(1).active());

            // Even if 5.3 menu payload is dispatched directly, controller ignores it without failing
            actions.get(ViewportSoloBarViewBuilder.ACTION_PRESET_MENU)
                    .handler()
                    .accept(uiActionContext(UiActionEvent.selection(
                            ViewportSoloBarViewBuilder.CONTROL_PRESET_ID,
                            ViewportSoloBarViewBuilder.MENU_VALUE_TOGGLE_OPACITY)));
            assertEquals(2, soloService.requests.size());
        }
    }

    @Test
    void hidesStripWhenActiveViewIsNotModelingViewAndRecoversWhenAvailable() {
        final SoloPresetConfig config = SoloPresetConfig.loadDefault();
        final FakeSoloService soloService = new FakeSoloService(
                true,
                new ModelingSoloState(
                        false,
                        List.of(),
                        config.preset(SoloPresetMode.DIM).maskColorRgba(),
                        true,
                        Optional.of(true),
                        Optional.of(true)));
        soloService.available.set(false);
        final AtomicReference<SelectionSummary> selection = new AtomicReference<>(selectionOf("M_Eye"));
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicReference<Runnable> uiReadyCallback = new AtomicReference<>();

        final PluginContext context = fakeContext(
                soloService, selection, published, actions, eventBus, uiReadyCallback, true, new AtomicInteger());

        try (ViewportSoloBarController controller = new ViewportSoloBarController(context, config)) {
            controller.start();
            assertFalse(lastPublished(published).visible());

            // Toggle while unavailable swallows UnsupportedOperationException cleanly
            actions.get(ViewportSoloBarViewBuilder.ACTION_TOGGLE).handler().accept(emptyActionContext());
            assertTrue(soloService.requests.isEmpty());

            // When modeling view becomes available and host ready fires, strip appears
            soloService.available.set(true);
            uiReadyCallback.get().run();
            assertTrue(lastPublished(published).visible());
        }
    }

    @Test
    void releasesAllRegistrationsAcrossRepeatedEnableDisableAndShutdown() {
        final SoloPresetConfig config = SoloPresetConfig.loadDefault();
        final FakeSoloService soloService = new FakeSoloService(
                true,
                new ModelingSoloState(
                        false,
                        List.of(),
                        config.preset(SoloPresetMode.DIM).maskColorRgba(),
                        true,
                        Optional.of(true),
                        Optional.of(true)));
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicInteger openPanelRegistrations = new AtomicInteger();

        final PluginContext context = fakeContext(
                soloService,
                new AtomicReference<>(SelectionSummary.empty()),
                published,
                actions,
                eventBus,
                new AtomicReference<>(),
                true,
                openPanelRegistrations);

        final ViewportSoloBarPlugin plugin = new ViewportSoloBarPlugin();
        plugin.init(context);

        plugin.enable();
        assertEquals(5, actions.size());
        assertEquals(3, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        // Second enable is idempotent
        plugin.enable();
        assertEquals(5, actions.size());
        assertEquals(3, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        plugin.disable();
        assertTrue(actions.isEmpty());
        assertEquals(0, eventBus.totalListeners());
        assertEquals(0, openPanelRegistrations.get());

        // Re-enable and shutdown cleanly releases everything again
        plugin.enable();
        assertEquals(5, actions.size());
        assertEquals(3, eventBus.totalListeners());
        assertEquals(1, openPanelRegistrations.get());

        plugin.shutdown();
        assertTrue(actions.isEmpty());
        assertEquals(0, eventBus.totalListeners());
        assertEquals(0, openPanelRegistrations.get());
    }

    private static HorizontalPanelContribution lastPublished(final List<HorizontalPanelContribution> published) {
        return published.get(published.size() - 1);
    }

    private static HorizontalStripView.ChipButton chipButton(final HorizontalStripView view) {
        return view.items().stream()
                .filter(HorizontalStripView.ChipButton.class::isInstance)
                .map(HorizontalStripView.ChipButton.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static HorizontalStripView.MenuButton menuButton(final HorizontalStripView view) {
        return view.items().stream()
                .filter(HorizontalStripView.MenuButton.class::isInstance)
                .map(HorizontalStripView.MenuButton.class::cast)
                .findFirst()
                .orElseThrow();
    }

    private static SelectionSummary selectionOf(final String... objectIds) {
        final List<ModelObjectId> ids = new ArrayList<>(objectIds.length);
        for (final String id : objectIds) {
            ids.add(new ModelObjectId(id));
        }
        return new SelectionSummary(
                Optional.empty(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), ids);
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

    private static final class FakeSoloService implements ModelingSoloService {
        private final boolean supportsDisplayControls;
        private final AtomicBoolean available = new AtomicBoolean(true);
        private final List<ModelingSoloUpdateRequest> requests = new ArrayList<>();
        private ModelingSoloState state;

        private FakeSoloService(final boolean supportsDisplayControls, final ModelingSoloState initialState) {
            this.supportsDisplayControls = supportsDisplayControls;
            this.state = initialState;
        }

        @Override
        public boolean isAvailable() {
            return available.get();
        }

        @Override
        public ModelingSoloState state() {
            if (!available.get()) {
                throw new UnsupportedOperationException("not a modeling view");
            }
            return state;
        }

        @Override
        public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
            if (!available.get()) {
                throw new UnsupportedOperationException("not a modeling view");
            }
            if (request.modifiesDisplayControls() && !supportsDisplayControls) {
                throw new UnsupportedOperationException("display controls unsupported on <5.3.00");
            }
            requests.add(request);
            final boolean active = request.active().orElse(state.active());
            final List<String> targets = request.targetObjectIds().orElse(state.targetObjectIds());
            final Color color = request.maskColorRgba().orElse(state.maskColorRgba());
            final Optional<Boolean> applyOpacity = supportsDisplayControls
                    ? Optional.of(
                            request.applyOpacity().orElse(state.applyOpacity().orElse(false)))
                    : Optional.empty();
            final Optional<Boolean> applyColor = supportsDisplayControls
                    ? Optional.of(request.applyColor().orElse(state.applyColor().orElse(false)))
                    : Optional.empty();
            state = new ModelingSoloState(active, targets, color, supportsDisplayControls, applyOpacity, applyColor);
            return state;
        }
    }

    private static final class FakeEventBus implements EventBus {
        private final Map<Class<?>, List<Consumer<TurboismEvent>>> listeners = new LinkedHashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
            final Consumer<TurboismEvent> wrapped = event -> listener.accept((T) event);
            listeners.computeIfAbsent(type, ignored -> new ArrayList<>()).add(wrapped);
            return () -> listeners.getOrDefault(type, List.of()).remove(wrapped);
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
            final ModelingSoloService soloService,
            final AtomicReference<SelectionSummary> currentSelection,
            final List<HorizontalPanelContribution> published,
            final Map<String, ActionRegistry.Action> actions,
            final FakeEventBus eventBus,
            final AtomicReference<Runnable> uiReadyCallback,
            final boolean uiHostAvailable,
            final AtomicInteger openPanelRegistrations) {
        final PluginLogger noopLogger = new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {}

            @Override
            public void error(final String message, final Throwable throwable) {}
        };

        final UiHostCapabilityService uiHost = uiHostAvailable
                ? (UiHostCapabilityService) Proxy.newProxyInstance(
                        UiHostCapabilityService.class.getClassLoader(),
                        new Class<?>[] {UiHostCapabilityService.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "isAvailable" -> true;
                            case "contributeHorizontalPanel" -> {
                                published.add((HorizontalPanelContribution) args[0]);
                                openPanelRegistrations.incrementAndGet();
                                final AtomicBoolean closed = new AtomicBoolean(false);
                                yield (Registration) () -> {
                                    if (closed.compareAndSet(false, true)) {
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

        final SelectionQueryService queryService = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return currentSelection.get();
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return List.of();
            }
        };

        final CubismModel fakeModel = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("modelingSolo".equals(method.getName())) {
                        return soloService;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        final CubismModelAccess modelAccess = () -> fakeModel;

        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("model".equals(method.getName())) {
                        return modelAccess;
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
                        case "selectionQuery" -> queryService;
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

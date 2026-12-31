package dev.turboism.plugin.canvasbreadcrumbbar.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNodeKind;
import dev.turboism.plugin.canvasbreadcrumbbar.service.BreadcrumbHierarchyResolverTest;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.TurboismEvent;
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

final class CanvasBreadcrumbBarControllerTest {

    @Test
    void refreshesOnSelectionModelObjectHistoryAndDocumentEventsAndDispatchesSelectActions() {
        final AtomicReference<CubismModel> activeModel =
                new AtomicReference<>(BreadcrumbHierarchyResolverTest.fakeModel(
                        List.of(
                                BreadcrumbHierarchyResolverTest.fakeRotation("D_Root", "Root", null),
                                BreadcrumbHierarchyResolverTest.fakeWarp("D_Head", "Head", "D_Root")),
                        List.of(BreadcrumbHierarchyResolverTest.fakeDrawable("M_Eye", "Eye", "D_Head"))));
        final AtomicReference<SelectionSummary> currentSelection = new AtomicReference<>(SelectionSummary.empty());

        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final List<SelectionCall> selectionCalls = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();

        final PluginContext context =
                fakeContext(activeModel, currentSelection, published, selectionCalls, actions, eventBus, true);

        try (CanvasBreadcrumbBarController controller = new CanvasBreadcrumbBarController(context)) {
            controller.start();
            // Initial empty selection publishes hidden strip once
            assertEquals(1, published.size());
            assertFalse(published.get(0).visible());

            // SelectionChangedEvent shows breadcrumb bar
            final SelectionSummary eyeSelection = BreadcrumbHierarchyResolverTest.selectionOf("M_Eye");
            currentSelection.set(eyeSelection);
            eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), eyeSelection));
            assertEquals(2, published.size());
            assertTrue(published.get(1).visible());

            // Duplicate selection does NOT republish
            eventBus.publish(new SelectionChangedEvent(eyeSelection, eyeSelection));
            assertEquals(2, published.size());

            // ModelObjectLifecycleEvent.After (RENAME) refreshes displayed label
            activeModel.set(BreadcrumbHierarchyResolverTest.fakeModel(
                    List.of(
                            BreadcrumbHierarchyResolverTest.fakeRotation("D_Root", "Character Root", null),
                            BreadcrumbHierarchyResolverTest.fakeWarp("D_Head", "Head", "D_Root")),
                    List.of(BreadcrumbHierarchyResolverTest.fakeDrawable("M_Eye", "Eye", "D_Head"))));
            eventBus.publish(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    ModelObjectKind.ROTATION_DEFORMER,
                    Optional.of(new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "D_Root")),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.of("Character Root")));
            assertEquals(3, published.size());
            final HorizontalStripView renamedStrip = published.get(2).content();
            assertTrue(renamedStrip.items().stream()
                    .anyMatch(c ->
                            c instanceof HorizontalStripView.ChipButton chip && "Character Root".equals(chip.label())));

            // HistoryLifecycleEvent.After (UNDO) refreshes
            activeModel.set(BreadcrumbHierarchyResolverTest.fakeModel(
                    List.of(
                            BreadcrumbHierarchyResolverTest.fakeRotation("D_Root", "Root", null),
                            BreadcrumbHierarchyResolverTest.fakeWarp("D_Head", "Head", "D_Root")),
                    List.of(BreadcrumbHierarchyResolverTest.fakeDrawable("M_Eye", "Eye", "D_Head"))));
            eventBus.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 2));
            assertEquals(4, published.size());

            // Clicking primary select action dispatches selectObject(ref, false)
            assertEquals(
                    ActionScope.INTERNAL_WIDGET,
                    actions.get(BreadcrumbBarViewBuilder.ACTION_SELECT).scope());
            assertEquals(
                    ActionScope.INTERNAL_WIDGET,
                    actions.get(BreadcrumbBarViewBuilder.ACTION_FOCUS).scope());
            actions.get(BreadcrumbBarViewBuilder.ACTION_SELECT)
                    .handler()
                    .accept(uiActionContext(UiActionEvent.selection(
                            "breadcrumb.node.0", BreadcrumbNodeKind.ROTATION_DEFORMER.encodeToken("D_Root"))));
            assertEquals(1, selectionCalls.size());
            assertEquals(
                    new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "D_Root"),
                    selectionCalls.get(0).ref());
            assertFalse(selectionCalls.get(0).focusViewport());

            // Clicking focus action dispatches selectObject(ref, true)
            actions.get(BreadcrumbBarViewBuilder.ACTION_FOCUS)
                    .handler()
                    .accept(uiActionContext(UiActionEvent.selection(
                            "breadcrumb.node.1", BreadcrumbNodeKind.WARP_DEFORMER.encodeToken("D_Head"))));
            assertEquals(2, selectionCalls.size());
            assertEquals(
                    new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_Head"),
                    selectionCalls.get(1).ref());
            assertTrue(selectionCalls.get(1).focusViewport());

            // Closing project document hides the strip
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE, true, Optional.empty(), Optional.empty()));
            assertFalse(published.get(published.size() - 1).visible());
        }
    }

    @Test
    void degradesGracefullyWhenUiHostIsUnavailable() {
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final PluginContext context = fakeContext(
                new AtomicReference<>(null),
                new AtomicReference<>(SelectionSummary.empty()),
                published,
                new ArrayList<>(),
                new LinkedHashMap<>(),
                new FakeEventBus(),
                false);

        try (CanvasBreadcrumbBarController controller = new CanvasBreadcrumbBarController(context)) {
            controller.start();
            assertTrue(published.isEmpty());
        }
    }

    @Test
    void reusesHierarchyCacheAcrossSelectionsAndShortCircuitsUnchangedSelectionKey() {
        final AtomicInteger deformerAllCalls = new AtomicInteger();
        final AtomicInteger drawableAllCalls = new AtomicInteger();
        final CubismModel model = BreadcrumbHierarchyResolverTest.countingModel(
                new AtomicReference<>(new ModelId("Model_Live")),
                new AtomicReference<>(List.of(
                        BreadcrumbHierarchyResolverTest.fakeRotation("D_Root", "Root", null),
                        BreadcrumbHierarchyResolverTest.fakeWarp("D_Head", "Head", "D_Root"),
                        BreadcrumbHierarchyResolverTest.fakeWarp("D_Body", "Body", "D_Root"))),
                new AtomicReference<>(List.of(
                        BreadcrumbHierarchyResolverTest.fakeDrawable("M_Eye", "Eye", "D_Head"),
                        BreadcrumbHierarchyResolverTest.fakeDrawable("M_Torso", "Torso", "D_Body"))),
                deformerAllCalls,
                drawableAllCalls,
                new AtomicBoolean(false));

        final AtomicReference<CubismModel> activeModel = new AtomicReference<>(model);
        final AtomicReference<SelectionSummary> currentSelection = new AtomicReference<>(SelectionSummary.empty());
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final FakeEventBus eventBus = new FakeEventBus();

        final PluginContext context = fakeContext(
                activeModel, currentSelection, published, new ArrayList<>(), new LinkedHashMap<>(), eventBus, true);

        try (CanvasBreadcrumbBarController controller = new CanvasBreadcrumbBarController(context)) {
            controller.start();
            assertEquals(1, published.size());
            assertEquals(0, deformerAllCalls.get());
            assertEquals(0, drawableAllCalls.get());

            // First real selection scans the model once.
            final SelectionSummary eyeSelection = BreadcrumbHierarchyResolverTest.selectionOf("M_Eye");
            currentSelection.set(eyeSelection);
            eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), eyeSelection));
            assertEquals(2, published.size());
            assertEquals(1, deformerAllCalls.get());
            assertEquals(1, drawableAllCalls.get());

            // Parameter-only selection change with identical object selection key short-circuits cleanly.
            final SelectionSummary eyeWithParam = new SelectionSummary(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(new ParameterId("ParamAngleX")),
                    List.of(),
                    List.of(),
                    List.of(new ModelObjectId("M_Eye")));
            eventBus.publish(new SelectionChangedEvent(eyeSelection, eyeWithParam));
            assertEquals(2, published.size());
            assertEquals(1, deformerAllCalls.get());
            assertEquals(1, drawableAllCalls.get());

            // Switching across different objects reuses the cached index with zero additional model scans.
            final SelectionSummary bodySelection = BreadcrumbHierarchyResolverTest.selectionOf("D_Body");
            currentSelection.set(bodySelection);
            eventBus.publish(new SelectionChangedEvent(eyeSelection, bodySelection));
            assertEquals(3, published.size());
            assertEquals(1, deformerAllCalls.get());
            assertEquals(1, drawableAllCalls.get());

            final SelectionSummary torsoSelection = BreadcrumbHierarchyResolverTest.selectionOf("M_Torso");
            currentSelection.set(torsoSelection);
            eventBus.publish(new SelectionChangedEvent(bodySelection, torsoSelection));
            assertEquals(4, published.size());
            assertEquals(1, deformerAllCalls.get());
            assertEquals(1, drawableAllCalls.get());
            assertTrue(published.get(3).content().items().stream()
                    .anyMatch(item ->
                            item instanceof HorizontalStripView.ChipButton chip && "Torso".equals(chip.label())));
        }
    }

    @Test
    void invalidatesCacheOnLifecycleEventsForSameModelInstanceAndRecoversFromScanErrors() {
        final AtomicInteger deformerAllCalls = new AtomicInteger();
        final AtomicInteger drawableAllCalls = new AtomicInteger();
        final AtomicBoolean failScan = new AtomicBoolean(false);
        final AtomicReference<String> rootName = new AtomicReference<>("Root");
        final AtomicReference<String> eyeParent = new AtomicReference<>("D_Head");

        final CubismModel model = BreadcrumbHierarchyResolverTest.countingModel(
                new AtomicReference<>(new ModelId("Model_SameInstance")),
                new AtomicReference<>(List.of(
                        BreadcrumbHierarchyResolverTest.mutableRotation(
                                "D_Root", rootName, new AtomicReference<>(null)),
                        BreadcrumbHierarchyResolverTest.fakeWarp("D_Head", "Head", "D_Root"),
                        BreadcrumbHierarchyResolverTest.fakeWarp("D_Body", "Body", "D_Root"))),
                new AtomicReference<>(List.of(BreadcrumbHierarchyResolverTest.mutableDrawable(
                        "M_Eye", new AtomicReference<>("Eye"), eyeParent))),
                deformerAllCalls,
                drawableAllCalls,
                failScan);

        final AtomicReference<CubismModel> activeModel = new AtomicReference<>(model);
        final SelectionSummary eyeSelection = BreadcrumbHierarchyResolverTest.selectionOf("M_Eye");
        final AtomicReference<SelectionSummary> currentSelection = new AtomicReference<>(eyeSelection);
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final FakeEventBus eventBus = new FakeEventBus();

        final PluginContext context = fakeContext(
                activeModel, currentSelection, published, new ArrayList<>(), new LinkedHashMap<>(), eventBus, true);

        try (CanvasBreadcrumbBarController controller = new CanvasBreadcrumbBarController(context)) {
            controller.start();
            assertEquals(1, published.size());
            assertTrue(published.get(0).visible());
            assertEquals(1, deformerAllCalls.get());

            // ModelObjectLifecycleEvent.After (RENAME) invalidates cache even on the same CubismModel instance.
            rootName.set("Character Root");
            eventBus.publish(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    ModelObjectKind.ROTATION_DEFORMER,
                    Optional.of(new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "D_Root")),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.of("Character Root")));
            assertEquals(2, deformerAllCalls.get());
            assertEquals(2, published.size());
            assertTrue(published.get(1).content().items().stream()
                    .anyMatch(item -> item instanceof HorizontalStripView.ChipButton chip
                            && "Character Root".equals(chip.label())));

            // ModelObjectLifecycleEvent.After (REPARENT) invalidates cache and refreshes hierarchy path.
            eyeParent.set("D_Body");
            eventBus.publish(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.REPARENT,
                    ModelObjectKind.ART_MESH,
                    Optional.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "M_Eye")),
                    Optional.of(new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_Body")),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            assertEquals(3, deformerAllCalls.get());
            assertEquals(3, published.size());
            assertTrue(published.get(2).content().items().stream()
                    .anyMatch(item ->
                            item instanceof HorizontalStripView.ChipButton chip && "Body".equals(chip.label())));

            // HistoryLifecycleEvent.After (UNDO) invalidates cache and restores previous state.
            rootName.set("Root");
            eyeParent.set("D_Head");
            eventBus.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 2));
            assertEquals(4, deformerAllCalls.get());
            assertEquals(4, published.size());
            assertTrue(published.get(3).content().items().stream()
                    .anyMatch(item ->
                            item instanceof HorizontalStripView.ChipButton chip && "Head".equals(chip.label())));

            // ProjectDocumentLifecycleEvent.After (CLOSE) invalidates cache and hides strip.
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE, true, Optional.empty(), Optional.empty()));
            assertEquals(5, published.size());
            assertFalse(published.get(4).visible());

            // ProjectDocumentLifecycleEvent.After (SWITCH_ACTIVE) rescans and restores visible strip.
            eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true, Optional.empty(), Optional.empty()));
            assertEquals(5, deformerAllCalls.get());
            assertEquals(6, published.size());
            assertTrue(published.get(5).visible());

            // Transient scan failure falls back to hidden emptyView() without poisoning cache, then recovers.
            failScan.set(true);
            eventBus.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.REDO, true, 2, 2));
            assertEquals(6, deformerAllCalls.get());
            assertEquals(7, published.size());
            assertFalse(published.get(6).visible());

            failScan.set(false);
            eventBus.publish(new SelectionChangedEvent(SelectionSummary.empty(), eyeSelection));
            assertEquals(7, deformerAllCalls.get());
            assertEquals(8, published.size());
            assertTrue(published.get(7).visible());
        }
    }

    private record SelectionCall(ModelObjectReference ref, boolean focusViewport) {}

    private static ActionRegistry.ActionContext uiActionContext(final UiActionEvent event) {
        return new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(event);
            }
        };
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
    }

    private static PluginContext fakeContext(
            final AtomicReference<CubismModel> activeModel,
            final AtomicReference<SelectionSummary> currentSelection,
            final List<HorizontalPanelContribution> published,
            final List<SelectionCall> selectionCalls,
            final Map<String, ActionRegistry.Action> actions,
            final FakeEventBus eventBus,
            final boolean uiHostAvailable) {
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
                                yield (Registration) () -> {};
                            }
                            case "onUiHostReady" -> (Registration) () -> {};
                            default -> throw new UnsupportedOperationException(method.getName());
                        })
                : UiHostCapabilityService.unavailable();

        final ModelSelectionService selectionService = new ModelSelectionService() {
            @Override
            public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
                selectionCalls.add(new SelectionCall(target, focusViewport));
                return ModelSelectionResult.selected();
            }

            @Override
            public ModelSelectionResult selectParameter(final dev.turboism.sdk.cubism.id.ParameterId parameterId) {
                return ModelSelectionResult.unavailable("unused");
            }
        };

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

        final CubismModelAccess modelAccess = () -> {
            final CubismModel model = activeModel.get();
            if (model == null) {
                throw new IllegalStateException("no active model");
            }
            return model;
        };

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
                        if (type == ModelSelectionService.class) {
                            return Optional.of(selectionService);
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
                        case "localization" -> dev.turboism.sdk.i18n.PluginLocalization.unavailable();
                        case "disposableScope" -> scope;
                        default -> throw new UnsupportedOperationException(method.getName());
                    };
                });
    }
}

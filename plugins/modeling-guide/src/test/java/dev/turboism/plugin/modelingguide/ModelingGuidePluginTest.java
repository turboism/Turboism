package dev.turboism.plugin.modelingguide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.RecordingPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.test.ui.RecordingUiHost;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class ModelingGuidePluginTest {

    @Test
    void loadsPersistedAnglesAndWritesCreateDeleteAdjustAndToolbarToggle() throws Exception {
        final String modelId = "model-1";
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        storage.seed(
                GuideAngleStore.storagePathFor(modelId), GuideAngleStore.serialize(modelId, Map.of("guide-1", 35.0f)));
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingEventBus events = new RecordingEventBus();
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RecordingMainToolbar toolbar = new RecordingMainToolbar();
        final FakeGuideService service = new FakeGuideService();
        service.add(new ModelingGuide(GuideId.of("guide-1"), GuideOrientation.HORIZONTAL, 128.0f, 0.0f));
        final PluginContext context = FakePluginContext.builder()
                .cubism(facadeWithModel(modelId))
                .localization(FakePluginContext.passThroughLocalization())
                .logger(logger)
                .storage(storage)
                .actions(actions)
                .eventBus(events)
                .uiHost(uiHost)
                .uiScheduler(FakeDirectUiScheduler.direct())
                .service(ModelingGuideService.class, service)
                .service(MainToolbarRegistry.class, toolbar)
                .build();
        final ModelingGuidePlugin plugin = new ModelingGuidePlugin();
        plugin.init(context);
        plugin.enable();

        assertEquals(35.0f, service.guides().get(0).angleDegrees(), 0.001f);
        assertTrue(uiHost.embeddedPanels.stream().anyMatch(panel -> panel.id().equals(ModelingGuidePlugin.PANEL_ID)));
        assertTrue(uiHost.embeddedPanels.get(0).content().toString().contains("35.0"));
        assertEquals(1, toolbar.contributions.size());
        assertEquals(
                ModelingGuidePlugin.ACTION_CONSTRAINT_TOGGLE,
                toolbar.contributions.get(0).actionId());
        assertTrue(toolbar.contributions.get(0).icons().normal().contains("off"));

        actions.execute(ModelingGuidePlugin.ACTION_CONSTRAINT_TOGGLE);
        assertTrue(service.isDirectionConstraintEnabled());
        assertTrue(toolbar.contributions.get(0).icons().normal().contains("on"));

        actions.execute(
                ModelingGuidePlugin.ACTION_ANGLE_APPLY,
                actionContext(UiActionEvent.text(ModelingGuidePlugin.ANGLE_INPUT_PREFIX + "guide-1", "70")));
        assertEquals(70.0f, service.guides().get(0).angleDegrees(), 0.001f);
        assertEquals(Map.of("guide-1", 70.0f), loadAngles(storage, logger, modelId));

        service.add(new ModelingGuide(GuideId.of("guide-2"), GuideOrientation.VERTICAL, 64.0f, 90.0f));
        events.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.RECORD, true, 2, 2));
        assertEquals(Map.of("guide-1", 70.0f, "guide-2", 90.0f), loadAngles(storage, logger, modelId));

        service.replace(new ModelingGuide(GuideId.of("guide-2"), GuideOrientation.HORIZONTAL, 64.0f, 12.0f));
        events.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.RECORD, true, 3, 3));
        assertEquals(Map.of("guide-1", 70.0f, "guide-2", 12.0f), loadAngles(storage, logger, modelId));

        final long writesBeforeAdjust = storage.operations().stream()
                .filter(op -> op.startsWith("writeUtf8:"))
                .count();
        service.replace(new ModelingGuide(GuideId.of("guide-2"), GuideOrientation.HORIZONTAL, 80.0f, 12.0f));
        events.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.RECORD, true, 4, 4));
        final long writesAfterAdjust = storage.operations().stream()
                .filter(op -> op.startsWith("writeUtf8:"))
                .count();
        assertEquals(writesBeforeAdjust + 1, writesAfterAdjust);
        assertEquals(Map.of("guide-1", 70.0f, "guide-2", 12.0f), loadAngles(storage, logger, modelId));

        service.remove("guide-1");
        events.publish(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 5, 5));
        assertEquals(Map.of("guide-2", 12.0f), loadAngles(storage, logger, modelId));

        events.publish(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN,
                true,
                Optional.of("doc-1"),
                Optional.of(DocumentKind.MODEL)));
        assertEquals(Map.of("guide-2", 12.0f), loadAngles(storage, logger, modelId));

        plugin.disable();
        assertFalse(service.isDirectionConstraintEnabled());
        assertEquals(1, service.resetCount);
        assertTrue(actions.ids().isEmpty());
        assertTrue(uiHost.embeddedPanels.isEmpty());
        assertTrue(toolbar.contributions.isEmpty());
    }

    private static Map<String, Float> loadAngles(
            final InMemoryPluginStorage storage, final RecordingPluginLogger logger, final String modelId)
            throws Exception {
        return new GuideAngleStore(storage, logger)
                .load(modelId)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS);
    }

    private static ActionRegistry.ActionContext actionContext(final UiActionEvent event) {
        return new ActionRegistry.ActionContext() {
            @Override
            public Optional<UiActionEvent> uiEvent() {
                return Optional.of(event);
            }
        };
    }

    private static CubismFacade facadeWithModel(final String modelId) {
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if (method.getName().equals("id")) {
                        return new ModelId(modelId);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final CubismModelAccess access = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "active" -> model;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if (method.getName().equals("model")) {
                        return access;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class FakeGuideService implements ModelingGuideService {

        private final List<ModelingGuide> guides = new ArrayList<>();
        private final List<Consumer<List<ModelingGuide>>> listeners = new CopyOnWriteArrayList<>();
        private boolean constraintEnabled;
        private int resetCount;

        void add(final ModelingGuide guide) {
            guides.add(guide);
        }

        void replace(final ModelingGuide guide) {
            for (int index = 0; index < guides.size(); index++) {
                if (guides.get(index).id().equals(guide.id())) {
                    guides.set(index, guide);
                    return;
                }
            }
            guides.add(guide);
        }

        void remove(final String guideId) {
            guides.removeIf(guide -> guide.id().value().equals(guideId));
        }

        @Override
        public List<ModelingGuide> guides() {
            return List.copyOf(guides);
        }

        @Override
        public boolean setGuideAngle(final GuideId id, final float angleDegrees) {
            for (int index = 0; index < guides.size(); index++) {
                final ModelingGuide current = guides.get(index);
                if (!current.id().equals(id)) {
                    continue;
                }
                guides.set(
                        index,
                        new ModelingGuide(current.id(), current.orientation(), current.position(), angleDegrees));
                notifyListeners();
                return true;
            }
            return false;
        }

        @Override
        public void resetGuideAngles() {
            resetCount++;
            for (int index = 0; index < guides.size(); index++) {
                final ModelingGuide current = guides.get(index);
                guides.set(
                        index,
                        new ModelingGuide(
                                current.id(),
                                current.orientation(),
                                current.position(),
                                current.orientation().baseAngleDegrees()));
            }
            notifyListeners();
        }

        @Override
        public void setDirectionConstraintEnabled(final boolean enabled) {
            constraintEnabled = enabled;
        }

        @Override
        public boolean isDirectionConstraintEnabled() {
            return constraintEnabled;
        }

        @Override
        public Registration observe(final Consumer<List<ModelingGuide>> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        private void notifyListeners() {
            for (final Consumer<List<ModelingGuide>> listener : List.copyOf(listeners)) {
                listener.accept(List.copyOf(guides));
            }
        }
    }

    private static final class RecordingMainToolbar implements MainToolbarRegistry {

        private final List<MainToolbarButtonContribution> contributions = new ArrayList<>();

        @Override
        public Registration contribute(final MainToolbarContribution contribution) {
            throw new UnsupportedOperationException("button contributions only");
        }

        @Override
        public Registration contributeButton(final MainToolbarButtonContribution contribution) {
            contributions.add(contribution);
            return () -> contributions.remove(contribution);
        }
    }
}

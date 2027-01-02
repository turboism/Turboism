package dev.turboism.plugin.viewportsolobar.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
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
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class RestPosePreviewControllerTest {

    @Test
    void toggleEntersAndExitsRestPoseAndManagesCapsuleAndEscapeBinding() {
        final FakeModel model = new FakeModel("doc-1", true);
        model.addParameter("ParamAngleX", 15.0F, 0.0F);
        model.addParameter("ParamEyeLOpen", 0.35F, 1.0F);

        final Harness harness = new Harness(model);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();

            // Initial state: visible, inactive chip, toggle action bound to Alt+T, Escape not registered.
            final ActionRegistry.Action toggle = harness.actions.get(RestPosePreviewController.ACTION_TOGGLE);
            assertNotNull(toggle);
            assertEquals(Optional.of(RestPosePreviewController.DEFAULT_TOGGLE_SHORTCUT), toggle.defaultShortcut());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));

            final HorizontalPanelContribution initial = harness.lastPublished();
            assertTrue(initial.visible());
            assertEquals(HorizontalToolbarContribution.HorizontalSide.TOP, initial.side());
            final HorizontalStripView.ChipButton initialChip = chip(initial);
            assertEquals("Rest Pose", initialChip.label());
            assertFalse(initialChip.emphasized());

            // Enter Rest Pose: all parameters jump to defaults via applyTransientValues (never setValue).
            invoke(toggle);
            assertEquals(0.0F, model.value("ParamAngleX"));
            assertEquals(1.0F, model.value("ParamEyeLOpen"));
            assertEquals(0, model.setValueCalls);
            assertEquals(1, model.transientApplyCalls);
            assertTrue(chip(harness.lastPublished()).emphasized());
            assertNotNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
            assertEquals(
                    Optional.of("Escape"),
                    harness.actions.get(RestPosePreviewController.ACTION_EXIT).defaultShortcut());

            // Toggle again: losslessly restores saved Active Pose and unregisters Escape.
            invoke(toggle);
            assertEquals(15.0F, model.value("ParamAngleX"));
            assertEquals(0.35F, model.value("ParamEyeLOpen"));
            assertEquals(0, model.setValueCalls);
            assertEquals(2, model.transientApplyCalls);
            assertFalse(chip(harness.lastPublished()).emphasized());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        }
        assertTrue(harness.actions.isEmpty());
        assertEquals(0, harness.eventBus.totalListeners());
        assertEquals(0, harness.openPanelRegistrations.get());
    }

    @Test
    void escapeActionExitsRestPoseAndRestoresSavedActivePose() {
        final FakeModel model = new FakeModel("doc-1", true);
        model.addParameter("ParamAngleX", -22.5F, 0.0F);
        model.addParameter("ParamBreath", 0.8F, 0.0F);

        final Harness harness = new Harness(model);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();

            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));
            assertEquals(0.0F, model.value("ParamBreath"));

            final ActionRegistry.Action exit = harness.actions.get(RestPosePreviewController.ACTION_EXIT);
            assertNotNull(exit);
            invoke(exit);

            assertEquals(-22.5F, model.value("ParamAngleX"));
            assertEquals(0.8F, model.value("ParamBreath"));
            assertFalse(chip(harness.lastPublished()).emphasized());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        }
    }

    @Test
    void synchronousRestoreRunsBeforeDocumentSaveAndCloseAndFileSaveAndClose() {
        final FakeModel model = new FakeModel("doc-1", true);
        model.addParameter("ParamAngleX", 18.0F, 0.0F);

        final Harness harness = new Harness(model);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();

            // 1. ProjectDocumentLifecycleEvent.Before(SAVE)
            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));
            harness.eventBus.publish(new ProjectDocumentLifecycleEvent.Before(
                    ProjectDocumentLifecycleEvent.Operation.SAVE,
                    Optional.of("doc-1"),
                    Optional.of(DocumentKind.MODEL)));
            assertEquals(18.0F, model.value("ParamAngleX"));
            assertFalse(chip(harness.lastPublished()).emphasized());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));

            // 2. ProjectFileLifecycleEvent.Before(SAVE)
            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));
            harness.eventBus.publish(new ProjectFileLifecycleEvent.Before(new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.SAVE,
                    Optional.of("doc-1"),
                    "Model",
                    Optional.of("model.cmo3"))));
            assertEquals(18.0F, model.value("ParamAngleX"));
            assertFalse(chip(harness.lastPublished()).emphasized());

            // 3. ProjectDocumentLifecycleEvent.Before(CLOSE)
            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));
            harness.eventBus.publish(new ProjectDocumentLifecycleEvent.Before(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE,
                    Optional.of("doc-1"),
                    Optional.of(DocumentKind.MODEL)));
            assertEquals(18.0F, model.value("ParamAngleX"));
            assertFalse(harness.lastPublished().visible());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        }
    }

    @Test
    void manualParameterEditOrStructureChangeExitsPreviewWithoutOverwritingUserValue() {
        final FakeModel model = new FakeModel("doc-1", true);
        model.addParameter("ParamAngleX", 15.0F, 0.0F);
        model.addParameter("ParamAngleY", -10.0F, 0.0F);

        final Harness harness = new Harness(model);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();

            // Enter Rest Pose, then simulate a manual user drag on ParamAngleX -> 9.0F
            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));
            model.setRawValue("ParamAngleX", 9.0F);
            harness.eventBus.publish(new ParameterValueEvent.On(model.parameter("ParamAngleX"), 0.0F, 9.0F));

            assertEquals(9.0F, model.value("ParamAngleX"), "manual edit must not be overwritten by stale snapshot");
            assertFalse(chip(harness.lastPublished()).emphasized());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));

            // Re-enter Rest Pose, then simulate a parameter structure mutation (e.g. parameter added)
            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertTrue(chip(harness.lastPublished()).emphasized());
            harness.eventBus.publish(new ParameterStructureLifecycleEvent.After(
                    ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                    "doc-1",
                    List.of(new ParameterId("ParamNew")),
                    Optional.empty(),
                    Optional.empty(),
                    true));
            assertFalse(chip(harness.lastPublished()).emphasized());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        }
    }

    @Test
    void perDocumentSnapshotsAreIsolatedAcrossDocumentSwitchesAndRestoredOnClose() {
        final FakeModel doc1 = new FakeModel("doc-1", true);
        doc1.addParameter("ParamAngleX", 15.0F, 0.0F);
        final FakeModel doc2 = new FakeModel("doc-2", true);
        doc2.addParameter("ParamAngleX", -20.0F, 0.0F);

        final Harness harness = new Harness(doc1);
        final RestPosePreviewController controller = new RestPosePreviewController(harness.context);
        controller.start();

        // Enter Rest Pose on doc-1
        invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
        assertEquals(0.0F, doc1.value("ParamAngleX"));
        assertTrue(chip(harness.lastPublished()).emphasized());

        // Switch to doc-2: doc-2 is not in Rest Pose, so chip becomes inactive and Escape unregisters.
        harness.activeModel.set(doc2);
        harness.eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                true,
                Optional.of("doc-2"),
                Optional.of(DocumentKind.MODEL)));
        assertFalse(chip(harness.lastPublished()).emphasized());
        assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        assertEquals(-20.0F, doc2.value("ParamAngleX"));

        // Switch back to doc-1: doc-1 is still in Rest Pose, so chip becomes emphasized and Escape re-registers.
        harness.activeModel.set(doc1);
        harness.eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                true,
                Optional.of("doc-1"),
                Optional.of(DocumentKind.MODEL)));
        assertTrue(chip(harness.lastPublished()).emphasized());
        assertNotNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));

        // Closing the controller restores doc-1's Active Pose and releases all registrations.
        controller.close();
        assertEquals(15.0F, doc1.value("ParamAngleX"));
        assertTrue(harness.actions.isEmpty());
        assertEquals(0, harness.openPanelRegistrations.get());
    }

    @Test
    void degradesGracefullyWhenTransientPreviewIsUnsupportedOrNoActiveModelExists() {
        final FakeModel unsupported = new FakeModel("doc-unsupported", false);
        unsupported.addParameter("ParamAngleX", 10.0F, 0.0F);

        final Harness harness = new Harness(unsupported);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();
            assertFalse(harness.lastPublished().visible());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));

            // Toggle is a safe no-op when capability is unsupported.
            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(10.0F, unsupported.value("ParamAngleX"));
            assertFalse(harness.lastPublished().visible());

            // Switching to no active model also keeps capsule hidden.
            harness.activeModel.set(null);
            harness.eventBus.publish(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CLOSE,
                    true,
                    Optional.of("doc-unsupported"),
                    Optional.of(DocumentKind.MODEL)));
            assertFalse(harness.lastPublished().visible());
        }
    }

    @Test
    void restoreFailureRereadsNativeParametersAndRecoversSurvivingParametersOnMissingParameter() {
        final FakeModel model = new FakeModel("doc-1", true);
        model.addParameter("ParamAngleX", 15.0F, 0.0F);
        model.addParameter("ParamRemoved", 0.5F, 0.0F);

        final Harness harness = new Harness(model);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();

            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));
            assertTrue(chip(harness.lastPublished()).emphasized());

            // Simulate a parameter disappearing before restore without an intervening structure event.
            model.removeParameter("ParamRemoved");
            final int readsBeforeRestore = model.getValueCalls;

            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));

            assertTrue(model.getValueCalls > readsBeforeRestore, "restore failure must re-read live native values");
            assertEquals(15.0F, model.value("ParamAngleX"), "surviving parameter must still be restored");
            assertTrue(harness.lastPublished().visible());
            assertFalse(chip(harness.lastPublished()).emphasized());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        }
    }

    @Test
    void unrecoverableRestoreFailureForcesNativeRereadAndHidesStrip() {
        final FakeModel model = new FakeModel("doc-1", true);
        model.addParameter("ParamAngleX", 12.0F, 0.0F);

        final Harness harness = new Harness(model);
        try (RestPosePreviewController controller = new RestPosePreviewController(harness.context)) {
            controller.start();

            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));
            assertEquals(0.0F, model.value("ParamAngleX"));

            model.failNextTransientApply = true;
            final int readsBeforeRestore = model.getValueCalls;

            invoke(harness.actions.get(RestPosePreviewController.ACTION_TOGGLE));

            assertTrue(
                    model.getValueCalls > readsBeforeRestore,
                    "unrecoverable restore failure must still force a fresh native value read");
            assertFalse(harness.lastPublished().visible());
            assertNull(harness.actions.get(RestPosePreviewController.ACTION_EXIT));
        }
    }

    private static void invoke(final ActionRegistry.Action action) {
        action.handler().accept(null);
    }

    private static HorizontalStripView.ChipButton chip(final HorizontalPanelContribution contribution) {
        assertEquals(1, contribution.content().items().size());
        return (HorizontalStripView.ChipButton) contribution.content().items().get(0);
    }

    private static final class Harness {
        final AtomicReference<CubismModel> activeModel;
        final List<HorizontalPanelContribution> published = new ArrayList<>();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final FakeEventBus eventBus = new FakeEventBus();
        final AtomicInteger openPanelRegistrations = new AtomicInteger();
        final PluginContext context;

        Harness(final CubismModel initialModel) {
            this.activeModel = new AtomicReference<>(initialModel);
            final PluginLogger logger = new PluginLogger() {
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

            final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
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
                        case "onUiHostReady" -> (Registration) () -> {};
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final PluginServiceDirectory services = (PluginServiceDirectory) Proxy.newProxyInstance(
                    PluginServiceDirectory.class.getClassLoader(),
                    new Class<?>[] {PluginServiceDirectory.class},
                    (proxy, method, args) -> {
                        if ("find".equals(method.getName()) && args[0] == UiHostCapabilityService.class) {
                            return Optional.of(uiHost);
                        }
                        return Optional.empty();
                    });

            final ActionRegistry actionRegistry = (id, action) -> {
                actions.put(id, action);
                return () -> actions.remove(id, action);
            };

            final CubismModelAccess modelAccess = new CubismModelAccess() {
                @Override
                public boolean isAvailable() {
                    return activeModel.get() != null;
                }

                @Override
                public CubismModel active() {
                    final CubismModel current = activeModel.get();
                    if (current == null) {
                        throw new IllegalStateException("no active model");
                    }
                    return current;
                }
            };

            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        if ("model".equals(method.getName())) {
                            return modelAccess;
                        }
                        throw new UnsupportedOperationException(method.getName());
                    });

            this.context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "logger" -> logger;
                        case "services" -> services;
                        case "actions" -> actionRegistry;
                        case "eventBus" -> eventBus;
                        case "cubism" -> cubism;
                        case "localization" -> PluginLocalization.unavailable();
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        HorizontalPanelContribution lastPublished() {
            return published.get(published.size() - 1);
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

    private static final class FakeModel implements CubismModel {
        private final ModelId id;
        private final boolean supportsTransient;
        private final Map<ParameterId, FakeParameter> parameters = new LinkedHashMap<>();
        int transientApplyCalls;
        int setValueCalls;
        int getValueCalls;
        boolean failNextTransientApply;

        FakeModel(final String id, final boolean supportsTransient) {
            this.id = new ModelId(id);
            this.supportsTransient = supportsTransient;
        }

        void addParameter(final String paramId, final float value, final float defaultValue) {
            final ParameterId pid = new ParameterId(paramId);
            parameters.put(pid, new FakeParameter(pid, value, defaultValue));
        }

        void removeParameter(final String paramId) {
            parameters.remove(new ParameterId(paramId));
        }

        float value(final String paramId) {
            return parameters.get(new ParameterId(paramId)).value;
        }

        void setRawValue(final String paramId, final float value) {
            parameters.get(new ParameterId(paramId)).value = value;
        }

        Parameter parameter(final String paramId) {
            return parameters.get(new ParameterId(paramId));
        }

        @Override
        public ModelId id() {
            return id;
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return List.copyOf(parameters.values());
                }

                @Override
                public Parameter find(final ParameterId parameterId) {
                    final FakeParameter found = parameters.get(parameterId);
                    if (found == null) {
                        throw new NoSuchElementException(parameterId.value());
                    }
                    return found;
                }

                @Override
                public void applyTransientValues(final Map<ParameterId, Float> values) {
                    if (!supportsTransient) {
                        throw new UnsupportedOperationException("transient preview unsupported");
                    }
                    if (values.isEmpty()) {
                        return;
                    }
                    if (failNextTransientApply) {
                        failNextTransientApply = false;
                        throw new IllegalStateException("simulated transient apply failure");
                    }
                    transientApplyCalls++;
                    for (final Map.Entry<ParameterId, Float> entry : values.entrySet()) {
                        if (!parameters.containsKey(entry.getKey())) {
                            throw new NoSuchElementException(entry.getKey().value());
                        }
                    }
                    for (final Map.Entry<ParameterId, Float> entry : values.entrySet()) {
                        parameters.get(entry.getKey()).value = entry.getValue();
                    }
                }
            };
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {}

        private final class FakeParameter implements Parameter {
            private final ParameterId pid;
            private float value;
            private final float defaultValue;

            FakeParameter(final ParameterId pid, final float value, final float defaultValue) {
                this.pid = pid;
                this.value = value;
                this.defaultValue = defaultValue;
            }

            @Override
            public ParameterId id() {
                return pid;
            }

            @Override
            public float getValue() {
                getValueCalls++;
                return value;
            }

            @Override
            public float getMinimumValue() {
                return -30.0F;
            }

            @Override
            public float getMaximumValue() {
                return 30.0F;
            }

            @Override
            public float getDefaultValue() {
                return defaultValue;
            }

            @Override
            public void setValue(final float newValue) {
                setValueCalls++;
                this.value = newValue;
            }
        }
    }
}

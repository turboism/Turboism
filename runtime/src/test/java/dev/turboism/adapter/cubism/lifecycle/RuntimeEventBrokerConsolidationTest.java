package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.preview.PreviewSurfaceRegistryTestSupport;
import dev.turboism.adapter.cubism.preview.RuntimePreviewFrameService;
import dev.turboism.adapter.cubism.preview.RuntimePreviewSurfaceRegistry;
import dev.turboism.adapter.cubism.textureatlas.RuntimeTextureAtlasEditorUi;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract;
import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.keybinding.RuntimeKeybindingService;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mcp.McpConnectionRegistry;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.pluginmanagement.RuntimePluginAutoUpdater;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.hook.EditorLifecycleHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.test.Stubs;
import dev.turboism.ui.RuntimeUiHostCapabilityService;
import dev.turboism.ui.UiHostStateSource;
import dev.turboism.ui.action.RuntimeEditorUiActionRouter;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.EditorUiHostFailure;
import dev.turboism.ui.host.EditorUiHostSnapshot;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import dev.turboism.ui.panel.RuntimeHostViewPanelRegistry;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import dev.turboism.update.FrameworkUpdateCoordinator;
import dev.turboism.update.FrameworkUpdateTestSupport;
import dev.turboism.update.RuntimeFrameworkUpdates;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RuntimeEventBrokerConsolidationTest {

    @Test
    void editorLifecycleHooksFireStrictlyOnceAcrossStartupLateReplayAndSynchronousExit() throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final EditorLifecycleCoordinator editor = new EditorLifecycleCoordinator();
        editor.attachEventBroker(broker);
        final ProjectLifecycleHookRegistry registry =
                new ProjectLifecycleHookRegistry(new ProjectFileLifecycleCoordinator(), editor);

        final List<String> eagerEvents = new CopyOnWriteArrayList<>();
        final CountDownLatch eagerStartupLatch = new CountDownLatch(3);
        final DisposableScope eagerScope = new DisposableScope();
        final RuntimeEventBroker.Owner eagerOwner = broker.admit("plugin-eager");
        registry.register(
                observeDescriptor("plugin-eager"),
                List.of(new AllSixEditorHooksPlugin("eager", eagerEvents, eagerStartupLatch)),
                logger(),
                eagerScope,
                broker,
                eagerOwner.key());
        eagerOwner.activate();

        editor.publishStartup("5.3.02");
        assertTrue(eagerStartupLatch.await(2, TimeUnit.SECONDS));

        // Register a late-loaded plugin after startup to verify retained replay fires strictly once per phase.
        final List<String> lateEvents = new CopyOnWriteArrayList<>();
        final CountDownLatch lateStartupLatch = new CountDownLatch(3);
        final DisposableScope lateScope = new DisposableScope();
        final RuntimeEventBroker.Owner lateOwner = broker.admit("plugin-late");
        registry.register(
                observeDescriptor("plugin-late"),
                List.of(new AllSixEditorHooksPlugin("late", lateEvents, lateStartupLatch)),
                logger(),
                lateScope,
                broker,
                lateOwner.key());
        lateOwner.activate();
        assertTrue(lateStartupLatch.await(2, TimeUnit.SECONDS));

        // Exit callbacks must execute synchronously on the calling thread and strictly once.
        final EditorLifecycleCoordinator.ExitInvocation exitInvocation = editor.beginExit("5.3.02");
        assertEquals(
                List.of("eager:beforeStartup", "eager:onStarted", "eager:afterStartup", "eager:beforeExit"),
                eagerEvents);
        assertEquals(
                List.of("late:beforeStartup", "late:onStarted", "late:afterStartup", "late:beforeExit"), lateEvents);

        editor.completeExit(exitInvocation, true, null);
        assertEquals(
                List.of(
                        "eager:beforeStartup",
                        "eager:onStarted",
                        "eager:afterStartup",
                        "eager:beforeExit",
                        "eager:onExiting",
                        "eager:afterExit"),
                eagerEvents);
        assertEquals(
                List.of(
                        "late:beforeStartup",
                        "late:onStarted",
                        "late:afterStartup",
                        "late:beforeExit",
                        "late:onExiting",
                        "late:afterExit"),
                lateEvents);

        eagerScope.close();
        lateScope.close();
        editor.close();
        scheduler.shutdown();
    }

    @Test
    void allSevenLifecycleCoordinatorsSkipLegacyRegistrationTraversalWhenBrokerIsAttached() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final AtomicInteger legacyInvocations = new AtomicInteger();

        // 1. EditorLifecycleCoordinator
        final EditorLifecycleCoordinator editor = new EditorLifecycleCoordinator();
        editor.attachEventBroker(broker);
        editor.register(new EditorLifecycleCoordinator.PluginHooks(
                observeDescriptor("legacy-editor"),
                List.of(new EditorLifecycleHooks() {
                    @Override
                    public void onEditorStarted(final EditorLifecycleSnapshot snapshot) {
                        legacyInvocations.incrementAndGet();
                    }

                    @Override
                    public void beforeEditorExit(final EditorLifecycleSnapshot snapshot) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger(),
                true));
        editor.publishStartup("5.3.02");
        final var exit = editor.beginExit("5.3.02");
        editor.completeExit(exit, true, null);
        editor.close();

        // 2. ProjectFileLifecycleCoordinator
        final ProjectFileLifecycleCoordinator projectFiles = new ProjectFileLifecycleCoordinator();
        projectFiles.attachEventBroker(broker);
        projectFiles.register(new ProjectFileLifecycleCoordinator.PluginHooks(
                observeDescriptor("legacy-file"),
                List.of(new ModelFileHooks() {
                    @Override
                    public void beforeOpenModel(final ProjectFileOperation operation) {
                        legacyInvocations.incrementAndGet();
                    }

                    @Override
                    public void afterOpenModel(final ProjectFileOperationResult result) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                List.of(),
                logger(),
                true));
        final var fileInvocation = projectFiles.begin(new ProjectFileOperation(
                ProjectContentKind.MODEL, ProjectFileOperationType.OPEN, Optional.of("m1"), "Model", Optional.empty()));
        projectFiles.complete(
                fileInvocation,
                new ProjectContentSnapshot(
                        "m1", "Model", ProjectContentKind.MODEL, Optional.empty(), List.of(), List.of()),
                true,
                null);
        projectFiles.close();

        // 3. ParameterLifecycleCoordinator
        final ParameterLifecycleCoordinator parameters = new ParameterLifecycleCoordinator();
        parameters.attachEventBroker(broker);
        parameters.register(new ParameterLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-param"),
                List.of(new ParameterHooks() {
                    @Override
                    public float beforeSetParameterValue(final Parameter parameter, final float value) {
                        legacyInvocations.incrementAndGet();
                        return value;
                    }

                    @Override
                    public void afterSetParameterValue(final Parameter parameter, final float value) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger()));
        final AtomicReference<Float> paramVal = new AtomicReference<>(0.0F);
        final Parameter parameter = stubProxy(Parameter.class, paramVal);
        parameters.setValue(parameter, 1.0F, paramVal::set);
        parameters.close();

        // 4. PartLifecycleCoordinator
        final PartLifecycleCoordinator parts = new PartLifecycleCoordinator();
        parts.attachEventBroker(broker);
        parts.register(new PartLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-part"),
                List.of(new PartHooks() {
                    @Override
                    public float beforeSetPartOpacity(final Part part, final float opacity) {
                        legacyInvocations.incrementAndGet();
                        return opacity;
                    }

                    @Override
                    public void afterSetPartOpacity(final Part part, final float opacity) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger()));
        final AtomicReference<Float> partOpacity = new AtomicReference<>(1.0F);
        final Part part = stubProxy(Part.class, partOpacity);
        parts.setOpacity(part, 0.5F, partOpacity::set);
        parts.close();

        // 5. DrawableLifecycleCoordinator
        final DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
        drawables.attachEventBroker(broker);
        drawables.register(new DrawableLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-drawable"),
                List.of(new DrawableHooks() {
                    @Override
                    public float beforeSetDrawableOpacity(final Drawable drawable, final float opacity) {
                        legacyInvocations.incrementAndGet();
                        return opacity;
                    }
                }),
                logger()));
        final AtomicReference<Float> drawableOpacity = new AtomicReference<>(1.0F);
        final Drawable drawable = stubProxy(Drawable.class, drawableOpacity);
        drawables.setOpacity(drawable, 0.5F, drawableOpacity::set);
        drawables.close();

        // 6. DeformerLifecycleCoordinator
        final DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
        deformers.attachEventBroker(broker);
        deformers.register(new DeformerLifecycleCoordinator.PluginHooks(
                allPermissionsDescriptor("legacy-deformer"),
                List.of(new DeformerHooks() {
                    @Override
                    public float beforeSetDeformerOpacity(final Deformer deformer, final float opacity) {
                        legacyInvocations.incrementAndGet();
                        return opacity;
                    }
                }),
                logger()));
        final AtomicReference<Float> deformerOpacity = new AtomicReference<>(1.0F);
        final Deformer deformer = stubProxy(Deformer.class, deformerOpacity);
        deformers.setOpacity(deformer, 0.5F, deformerOpacity::set);
        deformers.close();

        // 7. SemanticOperationLifecycleCoordinator
        final SemanticOperationLifecycleCoordinator semantics = new SemanticOperationLifecycleCoordinator();
        semantics.attachEventBroker(broker);
        semantics.register(new SemanticOperationLifecycleCoordinator.PluginHooks(
                observeDescriptor("legacy-semantic"),
                List.of(new SemanticOperationHooks() {
                    @Override
                    public void beforeCubismOperation(final CubismOperationEvent event) {
                        legacyInvocations.incrementAndGet();
                    }

                    @Override
                    public void afterCubismOperation(final CubismOperationEvent event) {
                        legacyInvocations.incrementAndGet();
                    }
                }),
                logger()));
        semantics.runConfirmed(
                CubismOperation.UPDATE_MODEL, CubismOperationOrigin.TURBOISM_API, Optional.of("param-1"), () -> {});
        semantics.close();

        assertEquals(
                0, legacyInvocations.get(), "No legacy registration should run when RuntimeEventBroker is attached");
    }

    @Test
    void allEightSdkHookInterfacesAreDeprecatedWithoutRemoval() {
        final List<Class<?>> hookInterfaces = List.of(
                AnimationFileHooks.class,
                DeformerHooks.class,
                DrawableHooks.class,
                EditorLifecycleHooks.class,
                ModelFileHooks.class,
                ParameterHooks.class,
                PartHooks.class,
                SemanticOperationHooks.class);

        for (final Class<?> hookInterface : hookInterfaces) {
            final Deprecated annotation = hookInterface.getAnnotation(Deprecated.class);
            assertNotNull(annotation, hookInterface.getSimpleName() + " must be annotated with @Deprecated");
            assertFalse(annotation.forRemoval(), hookInterface.getSimpleName() + " must keep forRemoval = false");
        }
    }

    private record RetainedTestEventA(String label) implements EventBus.TurboismEvent {}

    private record RetainedTestEventB(String label) implements EventBus.TurboismEvent {}

    @Test
    void subscribeInternalSkipsRetainedReplayWhileSubscribeInternalRetainedReplaysInOrder() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final PluginEventOwnerKey owner = broker.pluginOwner("turboism.test.internal-replay");

        broker.publishRuntimeSyncRetained(new RetainedTestEventA("first"));
        broker.publishRuntimeSyncRetained(new RetainedTestEventB("second"));

        final List<String> nonRetainedReceived = new ArrayList<>();
        final Registration nonRetainedReg = broker.subscribeInternal(
                owner,
                EventBus.TurboismEvent.class,
                EventPriority.NORMAL,
                event -> nonRetainedReceived.add(event.toString()));
        assertTrue(
                nonRetainedReceived.isEmpty(),
                "subscribeInternal must not replay previously retained events for an ACTIVE internal owner");

        final List<String> retainedReceived = new ArrayList<>();
        final Registration retainedReg =
                broker.subscribeInternalRetained(owner, EventBus.TurboismEvent.class, EventPriority.NORMAL, event -> {
                    if (event instanceof RetainedTestEventA a) {
                        retainedReceived.add(a.label());
                    } else if (event instanceof RetainedTestEventB b) {
                        retainedReceived.add(b.label());
                    }
                });
        assertEquals(
                List.of("first", "second"),
                retainedReceived,
                "subscribeInternalRetained must replay retained events in publication order");

        // Live publications must reach both subscriptions.
        broker.publishRuntimeSyncRetained(new RetainedTestEventA("third"));
        assertEquals(1, nonRetainedReceived.size(), "subscribeInternal must receive subsequent live events");
        assertEquals(List.of("first", "second", "third"), retainedReceived);

        nonRetainedReg.close();
        retainedReg.close();
    }

    @Test
    void allTwelveMigratedComponentsIsolateSubscriberFailuresAndRecordSubscriberFailedDiagnostic(
            @TempDir final Path tempDir) throws Exception {
        final RuntimeScheduler scheduler = scheduler();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, diagnostics::add);
        final ExecutorService io = Executors.newSingleThreadExecutor();
        try {
            // 1. EditorLifecycleCoordinator
            int before = subscriberFailedCount(diagnostics);
            final EditorLifecycleCoordinator editor = new EditorLifecycleCoordinator();
            editor.attachEventBroker(broker);
            final CountDownLatch editorHealthy = new CountDownLatch(1);
            editor.registerStartupListener(snapshot -> {
                throw new RuntimeException("editor startup boom");
            });
            editor.registerStartupListener(snapshot -> editorHealthy.countDown());
            editor.publishStartup("5.3.02");
            assertTrue(editorHealthy.await(2, TimeUnit.SECONDS), "EditorLifecycleCoordinator must isolate failure");
            awaitSubscriberFailed(diagnostics, before);
            editor.close();

            // 2. RuntimeEditorUiHostLifecycle
            before = subscriberFailedCount(diagnostics);
            final RuntimeEditorUiHostLifecycle uiLifecycle = new RuntimeEditorUiHostLifecycle();
            uiLifecycle.attachEventBroker(broker);
            final AtomicInteger uiHealthy = new AtomicInteger();
            uiLifecycle.subscribe(snapshot -> {
                if (snapshot.state() == EditorUiHostSnapshot.State.CONNECTING) {
                    throw new RuntimeException("ui host boom");
                }
            });
            uiLifecycle.subscribe(snapshot -> {
                if (snapshot.state() == EditorUiHostSnapshot.State.CONNECTING) {
                    uiHealthy.incrementAndGet();
                }
            });
            uiLifecycle.connecting();
            assertEquals(1, uiHealthy.get(), "RuntimeEditorUiHostLifecycle must isolate failure");
            awaitSubscriberFailed(diagnostics, before);
            uiLifecycle.close();

            // 3. RuntimePreviewSurfaceRegistry
            before = subscriberFailedCount(diagnostics);
            final AtomicReference<JPanel> focusedPanel = new AtomicReference<>();
            try (RuntimePreviewSurfaceRegistry previewRegistry =
                    PreviewSurfaceRegistryTestSupport.withFocusProbe(c -> c == focusedPanel.get())) {
                previewRegistry.attachEventBroker(broker);
                final CountDownLatch previewHealthy = new CountDownLatch(1);
                PreviewSurfaceRegistryTestSupport.subscribeFocusEvents(previewRegistry, event -> {
                    throw new RuntimeException("preview focus boom");
                });
                PreviewSurfaceRegistryTestSupport.subscribeFocusEvents(
                        previewRegistry, event -> previewHealthy.countDown());
                final JPanel surface = PreviewSurfaceRegistryTestSupport.newSurface();
                focusedPanel.set(surface);
                previewRegistry.register(PreviewSurfaceRegistryTestSupport.stubPanel(surface));
                flushEdt();
                PreviewSurfaceRegistryTestSupport.notifyFocusStateChanged(previewRegistry);
                assertTrue(
                        previewHealthy.await(2, TimeUnit.SECONDS),
                        "RuntimePreviewSurfaceRegistry must isolate failure");
                awaitSubscriberFailed(diagnostics, before);
            }

            // 4. RuntimeActionRegistry
            before = subscriberFailedCount(diagnostics);
            final RuntimeActionRegistry actionRegistry = new RuntimeActionRegistry(
                    scheduler, ignored -> {}, "plugin.actions", PermissionChecker.allowAll(), broker);
            final AtomicInteger actionHealthy = new AtomicInteger();
            actionRegistry.listen(() -> {
                throw new RuntimeException("action registry boom");
            });
            actionRegistry.listen(actionHealthy::incrementAndGet);
            final Registration actionReg = actionRegistry.register(
                    "test.action", stubProxy(ActionRegistry.Action.class, new AtomicReference<>(0.0F)));
            assertEquals(1, actionHealthy.get(), "RuntimeActionRegistry must isolate failure");
            awaitSubscriberFailed(diagnostics, before);
            actionReg.close();

            // 5. RuntimeEditorUiActionRouter
            before = subscriberFailedCount(diagnostics);
            final RuntimeEditorUiActionRouter actionRouter = new RuntimeEditorUiActionRouter();
            actionRouter.attachEventBroker(broker);
            final AtomicInteger routerHealthy = new AtomicInteger();
            actionRouter.listen(() -> {
                throw new RuntimeException("action router boom");
            });
            actionRouter.listen(routerHealthy::incrementAndGet);
            final Registration routerReg = actionRouter.register("plugin.actions", actionRegistry);
            assertEquals(1, routerHealthy.get(), "RuntimeEditorUiActionRouter must isolate failure");
            awaitSubscriberFailed(diagnostics, before);
            routerReg.close();
            actionRouter.close();

            // 6. RuntimeTextureAtlasEditorUi
            before = subscriberFailedCount(diagnostics);
            final RuntimeTextureAtlasEditorUi atlasUi = new RuntimeTextureAtlasEditorUi();
            atlasUi.attachEventBroker(broker);
            final VerifiedMemberResolver atlasResolver = TestVerifiedResolvers.create(
                    "5.3.02",
                    VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID),
                    List.of(StaticSelector.classSelector(
                            "test.ui", Object.class.getName().replace('.', '/'))),
                    RuntimeEventBrokerConsolidationTest.class.getClassLoader());
            atlasUi.bind(1, atlasResolver);
            final AtomicInteger atlasHealthy = new AtomicInteger();
            atlasUi.registerBindListener(view -> {
                throw new RuntimeException("atlas bind boom");
            });
            atlasUi.registerBindListener(view -> atlasHealthy.incrementAndGet());
            atlasUi.ingress().accept(new JPanel());
            assertEquals(1, atlasHealthy.get(), "RuntimeTextureAtlasEditorUi must isolate failure");
            awaitSubscriberFailed(diagnostics, before);
            atlasUi.close();

            // 7. RuntimeHostViewPanelRegistry
            before = subscriberFailedCount(diagnostics);
            final RuntimeHostViewPanelRegistry panelRegistry = new RuntimeHostViewPanelRegistry();
            panelRegistry.attachEventBroker(broker);
            final AtomicInteger panelHealthy = new AtomicInteger();
            panelRegistry.registerBindListener(HostViewAnchors.TEXTURE_ATLAS_EDITOR, view -> {
                throw new RuntimeException("host view bind boom");
            });
            panelRegistry.registerBindListener(
                    HostViewAnchors.TEXTURE_ATLAS_EDITOR, view -> panelHealthy.incrementAndGet());
            panelRegistry.bind(HostViewAnchors.TEXTURE_ATLAS_EDITOR, new JPanel());
            assertEquals(1, panelHealthy.get(), "RuntimeHostViewPanelRegistry must isolate failure");
            awaitSubscriberFailed(diagnostics, before);

            // 8. FrameworkUpdateCoordinator
            before = subscriberFailedCount(diagnostics);
            try (FrameworkUpdateCoordinator coordinator =
                    FrameworkUpdateTestSupport.newCoordinator(tempDir.resolve("coord"), io)) {
                coordinator.attachEventBroker(broker);
                final AtomicBoolean coordArmed = new AtomicBoolean();
                final AtomicInteger coordHealthy = new AtomicInteger();
                coordinator.subscribe(status -> {
                    if (coordArmed.get()) {
                        throw new RuntimeException("coordinator boom");
                    }
                });
                coordinator.subscribe(status -> {
                    if (coordArmed.get()) {
                        coordHealthy.incrementAndGet();
                    }
                });
                coordArmed.set(true);
                coordinator.reset();
                assertEquals(1, coordHealthy.get(), "FrameworkUpdateCoordinator must isolate failure");
                awaitSubscriberFailed(diagnostics, before);
            }

            // 9. RuntimeFrameworkUpdates
            before = subscriberFailedCount(diagnostics);
            try (FrameworkUpdateCoordinator coordinator =
                            FrameworkUpdateTestSupport.newCoordinator(tempDir.resolve("fw"), io);
                    RuntimeFrameworkUpdates frameworkUpdates =
                            FrameworkUpdateTestSupport.newFrameworkUpdates(coordinator, io)) {
                frameworkUpdates.attachEventBroker(broker);
                final AtomicBoolean fwArmed = new AtomicBoolean();
                final AtomicInteger fwHealthy = new AtomicInteger();
                frameworkUpdates.subscribe(snapshot -> {
                    if (fwArmed.get()) {
                        throw new RuntimeException("framework updates boom");
                    }
                });
                frameworkUpdates.subscribe(snapshot -> {
                    if (fwArmed.get()) {
                        fwHealthy.incrementAndGet();
                    }
                });
                fwArmed.set(true);
                coordinator.reset();
                assertEquals(1, fwHealthy.get(), "RuntimeFrameworkUpdates must isolate failure");
                awaitSubscriberFailed(diagnostics, before);
            }

            // 10. RuntimePluginAutoUpdater
            before = subscriberFailedCount(diagnostics);
            final RuntimeSettingsService autoUpdateOffSettings = new RuntimeSettingsService() {
                private RuntimeSettings value = new RuntimeSettings(false, "INFO", false, false, false);

                @Override
                public RuntimeSettings read() {
                    return value;
                }

                @Override
                public RuntimeSettings save(final RuntimeSettings settings) {
                    value = settings;
                    return value;
                }

                @Override
                public DockCleanupResult cleanEmptyDocks() {
                    return new DockCleanupResult("done");
                }
            };
            try (RuntimePluginAutoUpdater pluginUpdater = new RuntimePluginAutoUpdater(
                    tempDir.resolve("plugins-home"),
                    scheduler,
                    autoUpdateOffSettings,
                    Optional::empty,
                    ignored -> {})) {
                pluginUpdater.attachEventBroker(broker);
                pluginUpdater.bindSessionSafeMode(true);
                final AtomicInteger pluginUpdaterHealthy = new AtomicInteger();
                pluginUpdater.subscribePluginUpdates(snapshot -> {
                    throw new RuntimeException("plugin auto updater boom");
                });
                pluginUpdater.subscribePluginUpdates(snapshot -> pluginUpdaterHealthy.incrementAndGet());
                pluginUpdater.checkForPluginUpdates().toCompletableFuture().get(5, TimeUnit.SECONDS);
                assertTrue(pluginUpdaterHealthy.get() >= 1, "RuntimePluginAutoUpdater must isolate failure");
                awaitSubscriberFailed(diagnostics, before);
            }

            // 11. McpConnectionRegistry
            before = subscriberFailedCount(diagnostics);
            try (McpConnectionRegistry mcpRegistry = new McpConnectionRegistry()) {
                mcpRegistry.attachEventBroker(broker);
                final CountDownLatch mcpHealthy = new CountDownLatch(1);
                mcpRegistry.subscribe(snapshot -> {
                    if (snapshot.isPresent()) {
                        throw new RuntimeException("mcp boom");
                    }
                });
                mcpRegistry.subscribe(snapshot -> {
                    if (snapshot.isPresent()) {
                        mcpHealthy.countDown();
                    }
                });
                final Registration published = mcpRegistry.publish(
                        "plugin.mcp", new McpHttpConnection(URI.create("http://127.0.0.1:43199/mcp"), "2025-11-25"));
                assertTrue(mcpHealthy.await(2, TimeUnit.SECONDS), "McpConnectionRegistry must isolate failure");
                awaitSubscriberFailed(diagnostics, before);
                published.close();
            }

            // 12. RuntimeKeybindingService
            before = subscriberFailedCount(diagnostics);
            final RuntimeEditorUiActionRouter keybindingRouter = new RuntimeEditorUiActionRouter();
            keybindingRouter.attachEventBroker(broker);
            try (RuntimeKeybindingService keybindingService = new RuntimeKeybindingService(
                    tempDir.resolve("keybindings.properties"),
                    keybindingRouter,
                    pluginId -> pluginId,
                    ignored -> {},
                    nativeId -> "")) {
                keybindingService.attachEventBroker(broker);
                final CountDownLatch keybindingHealthy = new CountDownLatch(1);
                keybindingService.listen(() -> {
                    throw new RuntimeException("keybinding boom");
                });
                keybindingService.listen(keybindingHealthy::countDown);
                keybindingService.addNativeCommand("Consolidation Test", "Ctrl+Shift+F9");
                assertTrue(
                        keybindingHealthy.await(2, TimeUnit.SECONDS), "RuntimeKeybindingService must isolate failure");
                awaitSubscriberFailed(diagnostics, before);
            } finally {
                keybindingRouter.close();
            }
        } finally {
            io.shutdownNow();
            scheduler.shutdown();
        }
    }

    @Test
    void keybindingServiceRetainsNoUnmanagedCopyOnWriteListenerList() throws Exception {
        for (final Field field : RuntimeKeybindingService.class.getDeclaredFields()) {
            assertFalse(
                    CopyOnWriteArrayList.class.isAssignableFrom(field.getType()),
                    "RuntimeKeybindingService must not retain unmanaged CopyOnWriteArrayList field: "
                            + field.getName());
        }
        final Class<?> listenerRegistryClass = Class.forName("dev.turboism.keybinding.KeybindingChangeListeners");
        for (final Field field : listenerRegistryClass.getDeclaredFields()) {
            assertFalse(
                    CopyOnWriteArrayList.class.isAssignableFrom(field.getType()),
                    "KeybindingChangeListeners must not retain unmanaged CopyOnWriteArrayList field: "
                            + field.getName());
        }
    }

    @Test
    void previewSurfaceRegistryDropsFocusListenersAndDeliversSingleFocusEventToFrameService() throws Exception {
        for (Field field : RuntimePreviewSurfaceRegistry.class.getDeclaredFields()) {
            assertFalse(
                    field.getName().equals("focusListeners"),
                    "RuntimePreviewSurfaceRegistry must not retain private focusListeners field");
        }
        for (Method method : RuntimePreviewSurfaceRegistry.class.getDeclaredMethods()) {
            assertFalse(
                    method.getName().equals("addFocusListener"),
                    "RuntimePreviewSurfaceRegistry must not retain addFocusListener method");
        }

        final RuntimeScheduler scheduler = scheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final AtomicReference<JPanel> focusedPanel = new AtomicReference<>();
        final DisposableScope scope = new DisposableScope();
        try (RuntimePreviewSurfaceRegistry registry =
                PreviewSurfaceRegistryTestSupport.withFocusProbe(c -> c == focusedPanel.get())) {
            registry.attachEventBroker(broker);
            final RuntimePreviewFrameService frameService =
                    new RuntimePreviewFrameService(registry, PermissionChecker.allowAll(), scope);
            final List<PreviewFocusEvent> observed = new CopyOnWriteArrayList<>();
            final CountDownLatch focusedDelivered = new CountDownLatch(1);
            final Registration sub = frameService.subscribeFocusChanges(event -> {
                observed.add(event);
                if (event.kind() == PreviewFocusEvent.Kind.FOCUSED) {
                    focusedDelivered.countDown();
                }
            });

            final JPanel surface = PreviewSurfaceRegistryTestSupport.newSurface();
            focusedPanel.set(surface);
            registry.register(PreviewSurfaceRegistryTestSupport.stubPanel(surface));
            flushEdt();
            PreviewSurfaceRegistryTestSupport.notifyFocusStateChanged(registry);

            assertTrue(
                    focusedDelivered.await(2, TimeUnit.SECONDS),
                    "RuntimePreviewFrameService must receive FOCUSED event");
            // Give the scheduler a drain cycle and confirm strictly one FOCUSED delivery occurred.
            final CountDownLatch brokerDrained = new CountDownLatch(1);
            final PluginEventOwnerKey probeOwner = broker.pluginOwner("turboism.test.preview-drain");
            final Registration probeReg = broker.subscribeInternal(
                    probeOwner, RetainedTestEventA.class, EventPriority.NORMAL, ignored -> brokerDrained.countDown());
            broker.publishRuntime(new RetainedTestEventA("drain"));
            assertTrue(brokerDrained.await(2, TimeUnit.SECONDS));
            final long focusedCount = observed.stream()
                    .filter(event -> event.kind() == PreviewFocusEvent.Kind.FOCUSED)
                    .count();
            assertEquals(1L, focusedCount, "Focus change must deliver strictly one FOCUSED PreviewFocusEvent");

            probeReg.close();
            sub.close();
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void mcpConnectionRegistryReleasesMonitorBeforePublishRevokeAndCloseCallbacks() {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        registry.attachEventBroker(broker);

        final List<Boolean> holdsLockOnCallback = new ArrayList<>();
        final List<Optional<McpHttpConnection>> currentInsideCallback = new ArrayList<>();
        final AtomicBoolean reentrantPublishAttempted = new AtomicBoolean();
        final AtomicReference<Registration> reentrantRegistration = new AtomicReference<>();

        final McpHttpConnection firstEndpoint =
                new McpHttpConnection(URI.create("http://127.0.0.1:43201/mcp"), "2025-11-25");
        final McpHttpConnection reentrantEndpoint =
                new McpHttpConnection(URI.create("http://127.0.0.1:43202/mcp"), "2025-11-25");

        final Registration subscription = registry.subscribe(snapshot -> {
            holdsLockOnCallback.add(Thread.holdsLock(registry));
            currentInsideCallback.add(registry.current());
            if (snapshot.isPresent()
                    && snapshot.get().equals(firstEndpoint)
                    && reentrantPublishAttempted.compareAndSet(false, true)) {
                // Reentrant publish from inside a subscriber callback must succeed without deadlock.
                reentrantRegistration.set(registry.publish("plugin.mcp", reentrantEndpoint));
            }
        });

        final Registration firstReg = registry.publish("plugin.mcp", firstEndpoint);
        assertEquals(Optional.of(reentrantEndpoint), registry.current());
        assertNotNull(reentrantRegistration.get());

        // Revocation callback must also run without holding the registry monitor.
        reentrantRegistration.get().close();
        firstReg.close();

        // Publish one more endpoint and close the registry to verify close() releases the monitor too.
        registry.publish("plugin.mcp", firstEndpoint);
        registry.close();
        subscription.close();

        assertFalse(holdsLockOnCallback.isEmpty(), "Expected subscriber callbacks during publish, revoke, and close");
        assertTrue(
                holdsLockOnCallback.stream().noneMatch(Boolean::booleanValue),
                "McpConnectionRegistry must never hold its monitor while invoking subscriber callbacks");
        assertEquals(holdsLockOnCallback.size(), currentInsideCallback.size());
    }

    @Test
    void editorUiHostLifecycleRunsWithdrawalsStrictlyBeforeBrokerSubscribersAndNotifiesUiHostReady() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        lifecycle.attachEventBroker(broker);

        final List<String> order = new ArrayList<>();
        lifecycle.registerHookWithdrawal(() -> order.add("withdrawal"));
        lifecycle.subscribe(snapshot -> {
            if (snapshot.state() == EditorUiHostSnapshot.State.ABSENT
                    || snapshot.state() == EditorUiHostSnapshot.State.FAILED
                    || snapshot.state() == EditorUiHostSnapshot.State.CLOSED) {
                order.add("subscriber:" + snapshot.state().name());
            }
        });

        // 1. READY -> ABSENT
        final long gen1 = lifecycle.connecting().generation();
        lifecycle.ready(gen1, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
        order.clear();
        lifecycle.absent();
        assertEquals(
                List.of("withdrawal", "subscriber:ABSENT"),
                order,
                "withdrawalCallbacks must run strictly before broker subscribers on ABSENT");

        // 2. READY -> FAILED
        final long gen2 = lifecycle.connecting().generation();
        lifecycle.ready(gen2, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
        order.clear();
        lifecycle.failed(EditorUiHostFailure.host(EditorUiHostFailure.Code.HOST_UNAVAILABLE, "host ui fault"));
        assertEquals(
                List.of("withdrawal", "subscriber:FAILED"),
                order,
                "withdrawalCallbacks must run strictly before broker subscribers on FAILED");

        // 3. RuntimeUiHostCapabilityService.onUiHostReady fires when PANEL & MENU become ready
        try (EditorUiContributionAuthority authority = new EditorUiContributionAuthority(lifecycle)) {
            final DisposableScope scope = new DisposableScope();
            final RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                    PermissionChecker.allowAll(),
                    "plugin.readiness.broker",
                    UiHostStateSource.DEFAULT,
                    scope,
                    StatusToolbarAdapter.safeMode(),
                    UiSurfaceAdapter.safeMode(),
                    null,
                    authority);
            final AtomicInteger readyCount = new AtomicInteger();
            final Registration readyReg = service.onUiHostReady(readyCount::incrementAndGet);
            assertEquals(0, readyCount.get());

            final long gen3 = lifecycle.connecting().generation();
            lifecycle.ready(gen3, EnumSet.of(EditorUiFamily.PANEL));
            assertEquals(0, readyCount.get());
            lifecycle.ready(gen3, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(1, readyCount.get(), "onUiHostReady must fire once PANEL and MENU become ready");

            readyReg.close();
            scope.close();
        }

        // 4. READY -> CLOSED
        order.clear();
        lifecycle.close();
        assertEquals(
                List.of("withdrawal", "subscriber:CLOSED"),
                order,
                "withdrawalCallbacks must run strictly before broker subscribers on CLOSED");
    }

    private static int subscriberFailedCount(final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics) {
        int count = 0;
        for (RuntimeEventBroker.DeliveryDiagnostic diagnostic : diagnostics) {
            if (diagnostic.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED) {
                count++;
            }
        }
        return count;
    }

    private static void awaitSubscriberFailed(
            final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics, final int previousCount)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (subscriberFailedCount(diagnostics) <= previousCount && System.nanoTime() < deadline) {
            Thread.sleep(10L);
        }
        assertTrue(
                subscriberFailedCount(diagnostics) > previousCount,
                "Expected DeliveryDiagnostic.Code.SUBSCRIBER_FAILED to be recorded");
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static final class AllSixEditorHooksPlugin implements TurboismPlugin, EditorLifecycleHooks {
        private final String prefix;
        private final List<String> events;
        private final CountDownLatch startupLatch;

        private AllSixEditorHooksPlugin(
                final String prefix, final List<String> events, final CountDownLatch startupLatch) {
            this.prefix = prefix;
            this.events = events;
            this.startupLatch = startupLatch;
        }

        @Override
        public void beforeEditorStartup(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":beforeStartup");
            startupLatch.countDown();
        }

        @Override
        public void onEditorStarted(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":onStarted");
            startupLatch.countDown();
        }

        @Override
        public void afterEditorStartup(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":afterStartup");
            startupLatch.countDown();
        }

        @Override
        public void beforeEditorExit(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":beforeExit");
        }

        @Override
        public void onEditorExiting(final EditorLifecycleSnapshot editor) {
            events.add(prefix + ":onExiting");
        }

        @Override
        public void afterEditorExit(final EditorExitResult result) {
            events.add(prefix + ":afterExit");
        }
    }

    private static <T> T stubProxy(final Class<T> type, final AtomicReference<Float> scalarValue) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            final String name = method.getName();
            if (name.equals("getValue") || name.equals("getOpacity") || name.equals("opacity")) {
                return scalarValue.get();
            }
            final Class<?> returnType = method.getReturnType();
            if (returnType == String.class) {
                return type.getSimpleName() + "-1";
            }
            if (returnType == float.class) {
                return 0.0F;
            }
            if (returnType == double.class) {
                return 0.0D;
            }
            if (returnType == int.class) {
                return 0;
            }
            if (returnType == long.class) {
                return 0L;
            }
            if (returnType == byte.class) {
                return (byte) 0;
            }
            if (returnType == short.class) {
                return (short) 0;
            }
            if (returnType == boolean.class) {
                return false;
            }
            if (returnType == int[].class) {
                return new int[0];
            }
            if (returnType == float[].class) {
                return new float[0];
            }
            if (returnType == Optional.class) {
                return Optional.empty();
            }
            if (returnType == List.class) {
                return List.of();
            }
            return null;
        }));
    }

    private static PluginDescriptor observeDescriptor(final String id) {
        return Stubs.descriptorBuilder(id)
                .permissions(List.of(Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE)))
                .build();
    }

    private static PluginDescriptor allPermissionsDescriptor(final String id) {
        return Stubs.descriptorBuilder(id)
                .permissions(List.of(
                        Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE),
                        Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT)))
                .build();
    }

    private static PluginLogger logger() {
        return Stubs.noopLogger();
    }

    private static RuntimeScheduler scheduler() {
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 8, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
    }
}

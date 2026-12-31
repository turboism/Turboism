package dev.turboism.plugin.acp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.ui.AcpChatWindow;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class TurboismAcpPluginLifecycleTest {

    @Test
    void agentWindowAutoConnectsOnlyForTheAgentTarget() {
        assertEquals(true, TurboismAcpPlugin.shouldAutoConnect(true));
        assertEquals(false, TurboismAcpPlugin.shouldAutoConnect(false));
    }

    @Test
    void firstOpenStartsAutoConnectBeforeClaimingWindowFocus() {
        final java.util.ArrayList<String> order = new java.util.ArrayList<>();

        TurboismAcpPlugin.presentAgentWindow(() -> order.add("connect"), () -> order.add("focus"));

        assertEquals(List.of("connect", "focus"), order);
    }

    @Test
    void reopeningWithoutAutoConnectStillClaimsWindowFocus() {
        final AtomicInteger focused = new AtomicInteger();

        TurboismAcpPlugin.presentAgentWindow(null, focused::incrementAndGet);

        assertEquals(1, focused.get());
    }

    @Test
    void settingsOpenClaimsFocusWithoutStartingConnectionWork() {
        final AtomicInteger focused = new AtomicInteger();
        final AtomicInteger connections = new AtomicInteger();

        TurboismAcpPlugin.presentSettingsWindow(focused::incrementAndGet);

        assertEquals(1, focused.get());
        assertEquals(0, connections.get());
    }

    @Test
    void queuedWindowOpenReturnsSafelyAfterDisableClosesSettings() throws Exception {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        final DisposableScope runtimeScope = new DisposableScope();
        final AtomicInteger actions = new AtomicInteger();
        final AtomicInteger menus = new AtomicInteger();
        final AtomicInteger toolbar = new AtomicInteger();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin(() -> {
            entered.countDown();
            try {
                if (!release.await(2, TimeUnit.SECONDS)) {
                    throw new AssertionError("window-open test latch timed out");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        });
        plugin.init(context(config, runtimeScope, actions, menus, toolbar));
        plugin.enable();
        final java.lang.reflect.Method showWindow = plugin.getClass()
                .getDeclaredMethod(
                        "showWindow",
                        Class.forName("dev.turboism.plugin.acp.TurboismAcpPlugin$WindowTarget"),
                        long.class);
        showWindow.setAccessible(true);
        final Object agentTarget = java.util.Arrays.stream(showWindow.getParameterTypes()[0].getEnumConstants())
                .filter(value -> "AGENT".equals(value.toString()))
                .findFirst()
                .orElseThrow();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread opener = new Thread(
                () -> {
                    try {
                        showWindow.invoke(plugin, agentTarget, 0L);
                    } catch (Throwable thrown) {
                        failure.set(thrown);
                    }
                },
                "acp-window-open-race");
        opener.start();
        assertEquals(true, entered.await(2, TimeUnit.SECONDS));

        plugin.disable();
        release.countDown();
        opener.join(2000L);

        assertEquals(false, opener.isAlive());
        assertEquals(null, failure.get());
        assertEquals(0, config.activeReadScopes());
        assertEquals(0, config.activeWriteScopes());
        plugin.shutdown();
    }

    @Test
    void recreatesConfigScopesAfterDisableAndRuntimeScopeClosure() throws Exception {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        final DisposableScope runtimeScope = new DisposableScope();
        final AtomicInteger actions = new AtomicInteger();
        final AtomicInteger menus = new AtomicInteger();
        final AtomicInteger toolbar = new AtomicInteger();
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin();
        plugin.init(context(config, runtimeScope, actions, menus, toolbar));

        plugin.enable();
        final AcpPluginSettings first = settings(plugin);
        assertEquals(true, first.writeUserSettings("custom", "first-agent", "Persist these user instructions."));
        first.writeSessionId("session-1");
        assertEquals("custom", first.agentId());
        assertEquals("first-agent", first.customCommand());
        assertEquals("session-1", first.sessionId());
        assertEquals("Persist these user instructions.", first.initialPrompt().orElse(""));
        assertEquals(1, config.activeReadScopes());
        assertEquals(1, config.activeWriteScopes());
        assertEquals(2, actions.get());
        assertEquals(0, menus.get());
        assertEquals(1, toolbar.get());

        plugin.disable();
        runtimeScope.close();
        assertEquals(0, config.activeReadScopes());
        assertEquals(0, config.activeWriteScopes());
        assertEquals(0, actions.get());
        assertEquals(0, menus.get());
        assertEquals(0, toolbar.get());
        assertEquals("first-agent", first.customCommand());

        plugin.enable();
        final AcpPluginSettings second = settings(plugin);
        assertNotSame(first, second);
        assertEquals("custom", second.agentId());
        assertEquals("first-agent", second.customCommand());
        assertEquals("session-1", second.sessionId());
        assertEquals("Persist these user instructions.", second.initialPrompt().orElse(""));
        assertEquals(true, second.writeUserSettings("custom", "second-agent", ""));
        assertEquals("second-agent", second.customCommand());
        assertEquals(1, config.activeReadScopes());
        assertEquals(1, config.activeWriteScopes());
        assertEquals(2, actions.get());
        assertEquals(0, menus.get());
        assertEquals(1, toolbar.get());

        plugin.shutdown();
        assertEquals(0, config.activeReadScopes());
        assertEquals(0, config.activeWriteScopes());
        assertEquals(0, actions.get());
        assertEquals(0, menus.get());
        assertEquals(0, toolbar.get());
    }

    @Test
    void toolbarFailureDuringEnableRollsBackActionsAndSettings() throws Exception {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        final DisposableScope runtimeScope = new DisposableScope();
        final AtomicInteger actions = new AtomicInteger();
        final AtomicInteger menus = new AtomicInteger();
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin();
        final PluginContext context = contextWithFailingToolbar(config, runtimeScope, actions, menus);
        plugin.init(context);

        assertThrows(IllegalStateException.class, plugin::enable);
        assertEquals(0, actions.get(), "actions must be rolled back on enable failure");
        assertEquals(0, menus.get());
        assertEquals(0, config.activeReadScopes(), "config scopes must be closed on enable failure");
        assertEquals(0, config.activeWriteScopes());
    }

    @Test
    void disableClosesRegistrationsInReverseOrder() throws Exception {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        final DisposableScope runtimeScope = new DisposableScope();
        final List<String> closeEvents = new ArrayList<>();
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin();
        final PluginContext context = contextWithOrderRecording(config, runtimeScope, closeEvents);
        plugin.init(context);
        plugin.enable();

        plugin.disable();

        assertEquals(List.of("close-toolbar", "close-action-settings", "close-action-agent"), closeEvents);
        plugin.shutdown();
    }

    @Test
    void shutdownKeepsFatalFailurePrimaryWhenSettingsCleanupAlsoFails() {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        config.readCloseFailure = new IllegalStateException("settings close failed");
        final AtomicInteger actions = new AtomicInteger();
        final AtomicInteger menus = new AtomicInteger();
        final AtomicInteger toolbar = new AtomicInteger();
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin();
        plugin.init(context(config, new DisposableScope(), actions, menus, toolbar));
        plugin.enable();
        final VirtualMachineError fatal = new VirtualMachineError("fatal registration cleanup") {};
        plugin.disposalScope().register(() -> {
            throw fatal;
        });

        assertSame(fatal, assertThrows(VirtualMachineError.class, plugin::shutdown));
        assertTrue(java.util.Arrays.asList(fatal.getSuppressed()).contains(config.readCloseFailure));
        assertThrows(IllegalStateException.class, plugin::context);
        assertEquals(0, actions.get());
        assertEquals(0, menus.get());
        assertEquals(0, toolbar.get());
        assertEquals(0, config.activeReadScopes());
        assertEquals(0, config.activeWriteScopes());
    }

    @Test
    void queuedSettingsOpenAndDeferredCleanupStayInTheirOwnGeneration() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var scheduler = new TestUiScheduler();
        scheduler.queueOpens = true;
        final var scope = new DisposableScope();
        final var base =
                context(new ScopeAwareConfig(), scope, new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final var plugin = new TurboismAcpPlugin();
        plugin.init(withScheduler(base, scheduler));
        plugin.enable();
        final var open = TurboismAcpPlugin.class.getDeclaredMethod("openSettingsWindow");
        open.setAccessible(true);
        open.invoke(plugin);
        assertEquals(1, scheduler.opens.size());
        plugin.disable();
        plugin.enable();
        onEdt(scheduler.opens.remove(0));
        assertEquals(null, field(plugin, "window"), "old open must not cross re-enable");
        open.invoke(plugin);
        onEdt(scheduler.opens.remove(0));
        final var old = (java.awt.Window) field(field(plugin, "window"), "settingsFrame");
        scheduler.fenced = true;
        scheduler.deferTeardown = true;
        plugin.disable();
        assertTrue(old.isDisplayable());
        assertEquals(1, scheduler.teardowns);
        scheduler.fenced = false;
        plugin.enable();
        open.invoke(plugin);
        onEdt(scheduler.opens.remove(0));
        final var fresh = (java.awt.Window) field(field(plugin, "window"), "settingsFrame");
        try {
            onEdt(scheduler.cleanups.get(0));
            onEdt(scheduler.cleanups.get(0));
            assertEquals(false, old.isDisplayable());
            assertTrue(fresh.isDisplayable());
        } finally {
            scheduler.deferTeardown = false;
            onEdt(plugin::shutdown);
            plugin.disable();
            scope.close();
        }
        assertEquals(false, fresh.isDisplayable());
        assertEquals(2, scheduler.teardowns);
    }

    private static final class TestUiScheduler implements dev.turboism.sdk.ui.UiScheduler {
        boolean fenced;
        boolean deferTeardown;
        boolean queueOpens;
        int teardowns;
        final java.util.List<Runnable> opens = new java.util.ArrayList<>();
        final java.util.List<Runnable> cleanups = new java.util.ArrayList<>();

        @Override
        public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
            if (!fenced) {
                if (queueOpens) opens.add(work);
                else javax.swing.SwingUtilities.invokeLater(work);
            }
            return () -> {};
        }

        @Override
        public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                final Runnable work, final java.time.Duration delay) {
            return runOnUiThread(work);
        }

        @Override
        public boolean runUiTeardown(final Runnable cleanup, final java.time.Duration timeout) {
            teardowns++;
            if (deferTeardown) {
                cleanups.add(cleanup);
                return false;
            }
            onEdt(cleanup);
            return true;
        }
    }

    private static void onEdt(final Runnable work) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) work.run();
        else {
            try {
                javax.swing.SwingUtilities.invokeAndWait(work);
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        }
    }

    private static PluginContext withScheduler(final PluginContext base, final TestUiScheduler scheduler) {
        return (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    if (method.getName().equals("uiScheduler")) return scheduler;
                    try {
                        return method.invoke(base, args);
                    } catch (java.lang.reflect.InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }

    @Test
    void subscribesToDocumentLifecycleParentForSwitchActiveDemand() throws Exception {
        final var method = TurboismAcpPlugin.class.getMethod(
                "onProjectDocumentLifecycle", dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.class);
        assertTrue(method.isAnnotationPresent(dev.turboism.sdk.event.SubscribeEvent.class));
        assertTrue(method.getParameterTypes()[0].isAssignableFrom(
                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.class));
    }

    @Test
    void subscribesToCubismOperationLifecycleAfterOnly() throws Exception {
        final var method = TurboismAcpPlugin.class.getMethod(
                "onCubismOperationLifecycle", dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After.class);
        assertTrue(method.isAnnotationPresent(dev.turboism.sdk.event.SubscribeEvent.class));
        assertEquals(
                dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After.class, method.getParameterTypes()[0]);
    }

    @Test
    void pluginManifestDeclaresAllPermissionsRequiredByEventSubscribers() throws Exception {
        final String manifestJson;
        try (java.io.InputStream stream =
                TurboismAcpPlugin.class.getResourceAsStream("/META-INF/turboism/plugin.json")) {
            assertTrue(stream != null, "plugin.json must be present on the plugin classpath");
            manifestJson = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        final int permissionsStart = manifestJson.indexOf("\"permissions\"");
        assertTrue(permissionsStart >= 0, "plugin.json must declare a permissions section");
        final int arrayStart = manifestJson.indexOf('[', permissionsStart);
        final int arrayEnd = manifestJson.indexOf(']', arrayStart);
        assertTrue(arrayStart >= 0 && arrayEnd > arrayStart, "plugin.json permissions must be a JSON array");
        final String permissionsSection = manifestJson.substring(arrayStart, arrayEnd + 1);
        final java.util.Set<String> declaredPermissions = new java.util.LinkedHashSet<>();
        final java.util.regex.Matcher idMatcher =
                java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(permissionsSection);
        while (idMatcher.find()) {
            declaredPermissions.add(idMatcher.group(1));
        }

        final List<java.lang.reflect.Method> subscribers = java.util.Arrays.stream(TurboismAcpPlugin.class.getMethods())
                .filter(method -> method.isAnnotationPresent(dev.turboism.sdk.event.SubscribeEvent.class))
                .toList();
        assertTrue(!subscribers.isEmpty(), "TurboismAcpPlugin must expose @SubscribeEvent handlers");
        assertTrue(
                declaredPermissions.contains(dev.turboism.sdk.permission.PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                "plugin.json must declare turboism.event.subscribe");

        for (final java.lang.reflect.Method subscriber : subscribers) {
            assertEquals(1, subscriber.getParameterCount(), "event subscriber must accept one event parameter");
            final Class<?> eventType = subscriber.getParameterTypes()[0];
            final String requiredPermission;
            if (eventType == dev.turboism.sdk.cubism.event.SelectionChangedEvent.class) {
                requiredPermission = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_SELECTION_OBSERVE;
            } else if (eventType == dev.turboism.sdk.cubism.event.CubismActivityChangedEvent.class
                    || eventType == dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.class) {
                requiredPermission = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PROJECT_READ;
            } else if (eventType == dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After.class
                    || eventType == dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.After.class
                    || eventType == dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After.class
                    || eventType == dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After.class) {
                requiredPermission = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE;
            } else {
                throw new AssertionError(
                        "Unhandled @SubscribeEvent parameter type in manifest permission test: " + eventType.getName());
            }
            assertTrue(
                    declaredPermissions.contains(requiredPermission),
                    "plugin.json must declare " + requiredPermission + " for @SubscribeEvent " + subscriber.getName()
                            + "(" + eventType.getSimpleName() + ")");
        }
    }

    @Test
    void targetSdkRefreshesOnWindowOpenPluginEventsActivationAndDropdownWithoutPolling() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var scheduler = new TestUiScheduler();
        scheduler.queueOpens = true;
        final var scope = new DisposableScope();
        final var editorVersion = new AtomicReference<>(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_2);
        final var supportedVersionReads = new AtomicInteger();
        final var supported = List.of(
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_3_3,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_0,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_2,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_0,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_3,
                dev.turboism.sdk.cubism.model.ModelTargetVersion.LATEST_NO_SDK);
        final dev.turboism.sdk.cubism.model.CubismModel fakeModel =
                (dev.turboism.sdk.cubism.model.CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.model.CubismModel.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModel.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "targetVersion" -> Optional.ofNullable(editorVersion.get());
                            case "supportedTargetVersions" -> {
                                supportedVersionReads.incrementAndGet();
                                yield supported;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
        final dev.turboism.sdk.cubism.model.CubismModelAccess modelAccess =
                new dev.turboism.sdk.cubism.model.CubismModelAccess() {
                    @Override
                    public dev.turboism.sdk.cubism.model.CubismModel active() {
                        return fakeModel;
                    }
                };
        final dev.turboism.sdk.cubism.CubismFacade cubismFacade =
                (dev.turboism.sdk.cubism.CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.CubismFacade.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.CubismFacade.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "model" -> modelAccess;
                            case "activeProject" -> Optional.empty();
                            case "activeDocument" -> Optional.empty();
                            default -> null;
                        });
        final dev.turboism.sdk.task.PluginTaskScheduler failingTasks =
                (dev.turboism.sdk.task.PluginTaskScheduler) java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.task.PluginTaskScheduler.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.task.PluginTaskScheduler.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "isAvailable" -> true;
                            case "scheduleWithFixedDelay" ->
                                throw new AssertionError("ACP plugin must not schedule periodic target SDK polling");
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
        final var base =
                context(new ScopeAwareConfig(), scope, new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final PluginContext testContext = (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "uiScheduler" -> scheduler;
                    case "cubism" -> cubismFacade;
                    case "tasks" -> failingTasks;
                    default -> {
                        try {
                            yield method.invoke(base, args);
                        } catch (java.lang.reflect.InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                    }
                });
        final var plugin = new TurboismAcpPlugin();
        plugin.init(testContext);
        plugin.enable();
        try {
            final var open = TurboismAcpPlugin.class.getDeclaredMethod("openAgentWindow");
            open.setAccessible(true);
            open.invoke(plugin);
            drainQueuedUi(scheduler);

            final var controller = (AcpChatController) field(plugin, "controller");
            final var window = (AcpChatWindow) field(plugin, "window");
            assertEquals(AcpTargetSdk.SDK_4_2, controller.targetSdk());
            assertEquals(1, supportedVersionReads.get());

            // CubismActivityChangedEvent refreshes target SDK without re-enumerating host versions
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_0);
            final var now = java.time.Instant.now();
            plugin.onCubismActivityChanged(new dev.turboism.sdk.cubism.event.CubismActivityChangedEvent(
                    dev.turboism.sdk.cubism.CubismActivitySnapshot.inactive(now),
                    new dev.turboism.sdk.cubism.CubismActivitySnapshot(true, Optional.empty(), now)));
            drainQueuedUi(scheduler);
            assertEquals(AcpTargetSdk.SDK_5_0, controller.targetSdk());
            assertEquals(1, supportedVersionReads.get());

            // ProjectDocumentLifecycleEvent.After refreshes target SDK without re-enumerating host versions
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_3_3);
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.empty(),
                    Optional.empty()));
            drainQueuedUi(scheduler);
            assertEquals(AcpTargetSdk.SDK_3_3, controller.targetSdk());
            assertEquals(1, supportedVersionReads.get());

            // Unconfirmed or unrelated CubismOperationLifecycleEvent.After events do not refresh
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.LATEST_NO_SDK);
            plugin.onCubismOperationLifecycle(new dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After(
                    new dev.turboism.sdk.cubism.event.CubismOperationEvent(
                            1L,
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL_SETTINGS,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            Optional.empty(),
                            Optional.empty()),
                    false));
            plugin.onCubismOperationLifecycle(new dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After(
                    new dev.turboism.sdk.cubism.event.CubismOperationEvent(
                            2L,
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            Optional.empty(),
                            Optional.empty()),
                    true));
            assertEquals(0, scheduler.opens.size());
            assertEquals(AcpTargetSdk.SDK_3_3, controller.targetSdk());

            // Confirmed UPDATE_MODEL_SETTINGS refreshes target SDK
            plugin.onCubismOperationLifecycle(new dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After(
                    new dev.turboism.sdk.cubism.event.CubismOperationEvent(
                            3L,
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL_SETTINGS,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            Optional.empty(),
                            Optional.empty()),
                    true));
            drainQueuedUi(scheduler);
            assertEquals(AcpTargetSdk.LATEST_NO_SDK, controller.targetSdk());
            assertEquals(1, supportedVersionReads.get());

            // Window activation refreshes target SDK
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_3);
            final var agentFrame = (java.awt.Window) field(window, "agentFrame");
            onEdt(() -> {
                for (var listener : agentFrame.getWindowListeners()) {
                    listener.windowActivated(
                            new java.awt.event.WindowEvent(agentFrame, java.awt.event.WindowEvent.WINDOW_ACTIVATED));
                }
            });
            drainQueuedUi(scheduler);
            assertEquals(AcpTargetSdk.SDK_5_3, controller.targetSdk());
            assertEquals(1, supportedVersionReads.get());

            // Target SDK dropdown open refreshes target SDK
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_4_0);
            final var targetSdkButton = (javax.swing.JButton) field(window, "composerTargetSdk");
            onEdt(() -> {
                for (var listener : targetSdkButton.getActionListeners()) {
                    listener.actionPerformed(new java.awt.event.ActionEvent(
                            targetSdkButton, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
                }
            });
            drainQueuedUi(scheduler);
            assertEquals(AcpTargetSdk.SDK_4_0, controller.targetSdk());
            assertEquals(1, supportedVersionReads.get());

            // Queued refresh from before disable() must be ignored after disable()
            editorVersion.set(dev.turboism.sdk.cubism.model.ModelTargetVersion.CUBISM_5_0);
            plugin.onCubismOperationLifecycle(new dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent.After(
                    new dev.turboism.sdk.cubism.event.CubismOperationEvent(
                            4L,
                            dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_MODEL_SETTINGS,
                            dev.turboism.sdk.cubism.event.CubismOperationOrigin.TURBOISM_API,
                            Optional.empty(),
                            Optional.empty()),
                    true));
            assertEquals(1, scheduler.opens.size());
            plugin.disable();
            drainQueuedUi(scheduler);
            assertEquals(AcpTargetSdk.SDK_4_0, controller.targetSdk());
        } finally {
            onEdt(plugin::shutdown);
            plugin.disable();
            scope.close();
        }
    }

    @Test
    void lifecycleEventsInvalidateEntityIndexUpdateSelectionAndClearOnDisable() throws Exception {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        final DisposableScope scope = new DisposableScope();
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin();
        final PluginContext context =
                context(config, scope, new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        plugin.init(context);
        plugin.enable();
        try {
            final var index = (dev.turboism.plugin.acp.support.AcpModelEntityIndex) field(plugin, "entityIndex");
            index.snapshot(context);
            assertEquals(false, index.isDirty());

            // SelectionChangedEvent updates currentSelection.
            final var emptySummary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                    Optional.empty(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of());
            final var selectionSummary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                    List.of(new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshHair")),
                    List.of(),
                    List.of(new dev.turboism.sdk.cubism.id.ModelObjectId("ArtMeshHair")));
            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(emptySummary, selectionSummary));
            final var captured =
                    (dev.turboism.plugin.acp.support.AcpSelectionContext) field(plugin, "currentSelection");
            assertTrue(captured.hasSelection());
            assertEquals(List.of("ArtMeshHair"), captured.selectedObjectIds());
            assertEquals(Optional.of("ArtMeshHair"), captured.activeArtMeshId());
            assertEquals(Optional.of("ParamAngleX"), captured.activeParameterId());

            // History RECORD / TRANSACTION and failed UNDO must not invalidate.
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));
            assertEquals(false, index.isDirty());
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.TRANSACTION, true, 2, 2));
            assertEquals(false, index.isDirty());
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO, false, 2, 2));
            assertEquals(false, index.isDirty());

            // Succeeded UNDO, REDO, MOVE_TO invalidate.
            for (var kind : List.of(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO,
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.REDO,
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.MOVE_TO)) {
                index.snapshot(context);
                plugin.onHistoryLifecycle(
                        new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(kind, true, 2, 1));
                assertTrue(index.isDirty(), "History " + kind + " must invalidate entity index");
            }

            // Document SAVE must not invalidate; CLOSE clears both index and selection.
            index.snapshot(context);
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SAVE,
                    true,
                    Optional.of("model.cmo3"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            assertEquals(false, index.isDirty());

            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.CLOSE,
                    true,
                    Optional.of("model.cmo3"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            assertTrue(index.isDirty());
            assertEquals(dev.turboism.plugin.acp.support.AcpSelectionContext.EMPTY, field(plugin, "currentSelection"));

            // ModelObjectLifecycleEvent.After invalidates only on success.
            index.snapshot(context);
            plugin.onModelObjectLifecycle(new dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Operation.RENAME,
                    dev.turboism.sdk.cubism.model.ModelObjectKind.ART_MESH,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    false,
                    Optional.empty()));
            assertEquals(false, index.isDirty());
            plugin.onModelObjectLifecycle(new dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Operation.RENAME,
                    dev.turboism.sdk.cubism.model.ModelObjectKind.ART_MESH,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            assertTrue(index.isDirty());

            // ParameterStructureLifecycleEvent.After invalidates only on success.
            index.snapshot(context);
            plugin.onParameterStructureLifecycle(
                    new dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.After(
                            dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                            "model-1",
                            List.of(),
                            Optional.empty(),
                            Optional.empty(),
                            false));
            assertEquals(false, index.isDirty());
            plugin.onParameterStructureLifecycle(
                    new dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.After(
                            dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                            "model-1",
                            List.of(),
                            Optional.empty(),
                            Optional.empty(),
                            true));
            assertTrue(index.isDirty());

            // CubismActivityChangedEvent clears selection and invalidates index when active project changes.
            index.snapshot(context);
            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(emptySummary, selectionSummary));
            final var now = java.time.Instant.now();
            final var projectA = new dev.turboism.sdk.cubism.ProjectSnapshot(
                    "proj-a", "A.cmo3", Optional.empty(), List.of(), List.of());
            plugin.onCubismActivityChanged(new dev.turboism.sdk.cubism.event.CubismActivityChangedEvent(
                    new dev.turboism.sdk.cubism.CubismActivitySnapshot(true, Optional.of(projectA), now),
                    new dev.turboism.sdk.cubism.CubismActivitySnapshot(true, Optional.empty(), now)));
            assertTrue(index.isDirty());
            assertEquals(dev.turboism.plugin.acp.support.AcpSelectionContext.EMPTY, field(plugin, "currentSelection"));

            // disable() clears index and selection.
            index.snapshot(context);
            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(emptySummary, selectionSummary));
            plugin.disable();
            assertTrue(index.isDirty());
            assertEquals(dev.turboism.plugin.acp.support.AcpSelectionContext.EMPTY, field(plugin, "currentSelection"));
        } finally {
            plugin.shutdown();
            scope.close();
        }
    }

    @Test
    void closedWindowSkipsSelectionCapabilityReadsOnSelectionAndLifecycleEvents() throws Exception {
        final ScopeAwareConfig config = new ScopeAwareConfig();
        final DisposableScope scope = new DisposableScope();
        final AtomicInteger selectionReads = new AtomicInteger();
        final var base = context(config, scope, new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final var activeDoc = new dev.turboism.sdk.cubism.DocumentSnapshot(
                "doc-1", "sample.cmo3", "sample.cmo3", Optional.empty(), Optional.empty());
        final var readService = (dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService)
                java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "isAvailable" -> true;
                            case "selection" -> {
                                selectionReads.incrementAndGet();
                                yield new dev.turboism.sdk.cubism.SelectionSnapshot(
                                        List.of("FromHost"),
                                        Optional.of("FromHost"),
                                        Optional.empty(),
                                        Optional.empty());
                            }
                            default -> Optional.empty();
                        });
        final PluginContext context = withSelectionReadService(base, null, Optional.of(activeDoc), readService);
        final TurboismAcpPlugin plugin = new TurboismAcpPlugin();
        plugin.init(context);
        plugin.enable();
        try {
            final var emptySummary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                    Optional.empty(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of());
            final var selectionSummary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                    List.of(new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshHair")),
                    List.of(),
                    List.of(new dev.turboism.sdk.cubism.id.ModelObjectId("ArtMeshHair")));

            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(emptySummary, selectionSummary));
            assertEquals(
                    List.of("ArtMeshHair"), plugin.currentSelectionForTest().selectedObjectIds());
            assertEquals(0, selectionReads.get());

            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(selectionSummary, emptySummary));
            assertEquals(dev.turboism.plugin.acp.support.AcpSelectionContext.EMPTY, plugin.currentSelectionForTest());
            assertEquals(0, selectionReads.get());

            plugin.onModelObjectLifecycle(new dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent.Operation.RENAME,
                    dev.turboism.sdk.cubism.model.ModelObjectKind.ART_MESH,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            plugin.onParameterStructureLifecycle(
                    new dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.After(
                            dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                            "model-1",
                            List.of(),
                            Optional.empty(),
                            Optional.empty(),
                            true));
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO, true, 2, 1));
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("sample.cmo3"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            final var now = java.time.Instant.now();
            plugin.onCubismActivityChanged(new dev.turboism.sdk.cubism.event.CubismActivityChangedEvent(
                    dev.turboism.sdk.cubism.CubismActivitySnapshot.inactive(now),
                    new dev.turboism.sdk.cubism.CubismActivitySnapshot(true, Optional.empty(), now)));

            assertEquals(0, selectionReads.get(), "Closed ACP window must never invoke readService.selection()");
        } finally {
            plugin.shutdown();
            scope.close();
        }
    }

    @Test
    void openWindowConsumesSelectionEventDirectlyAndRefreshesOnLifecycleEvents() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var scheduler = new TestUiScheduler();
        scheduler.queueOpens = true;
        final var scope = new DisposableScope();
        final AtomicInteger selectionReads = new AtomicInteger();
        final var hostSelection = new AtomicReference<>(new dev.turboism.sdk.cubism.SelectionSnapshot(
                List.of("InitialMesh"), Optional.of("InitialMesh"), Optional.empty(), Optional.empty()));
        final var activeDoc = new dev.turboism.sdk.cubism.DocumentSnapshot(
                "doc-1", "sample.cmo3", "sample.cmo3", Optional.empty(), Optional.empty());
        final var readService = (dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService)
                java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "isAvailable" -> true;
                            case "selection" -> {
                                selectionReads.incrementAndGet();
                                yield hostSelection.get();
                            }
                            default -> Optional.empty();
                        });
        final var base =
                context(new ScopeAwareConfig(), scope, new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        final PluginContext testContext =
                withSelectionReadService(base, scheduler, Optional.of(activeDoc), readService);
        final var plugin = new TurboismAcpPlugin();
        plugin.init(testContext);
        plugin.enable();
        try {
            final var open = TurboismAcpPlugin.class.getDeclaredMethod("openAgentWindow");
            open.setAccessible(true);
            open.invoke(plugin);
            drainQueuedUi(scheduler);

            assertEquals(1, selectionReads.get(), "Opening window reads initial selection once");
            assertEquals(
                    List.of("InitialMesh"), plugin.currentSelectionForTest().selectedObjectIds());

            final var emptySummary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                    Optional.empty(), Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), List.of());
            final var selectionSummary = new dev.turboism.sdk.cubism.service.query.SelectionSummary(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX")),
                    List.of(new dev.turboism.sdk.cubism.id.ArtMeshId("ArtMeshHair")),
                    List.of(),
                    List.of(new dev.turboism.sdk.cubism.id.ModelObjectId("ArtMeshHair")));

            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(emptySummary, selectionSummary));
            drainQueuedUi(scheduler);
            assertEquals(
                    List.of("ArtMeshHair"), plugin.currentSelectionForTest().selectedObjectIds());
            assertEquals(1, selectionReads.get(), "onSelectionChanged must consume event payload without readSafely");

            plugin.onSelectionChanged(
                    new dev.turboism.sdk.cubism.event.SelectionChangedEvent(selectionSummary, emptySummary));
            drainQueuedUi(scheduler);
            assertEquals(dev.turboism.plugin.acp.support.AcpSelectionContext.EMPTY, plugin.currentSelectionForTest());
            assertEquals(1, selectionReads.get(), "Empty selection event must not fall back to readSafely");

            hostSelection.set(new dev.turboism.sdk.cubism.SelectionSnapshot(
                    List.of("AfterUndoMesh"), Optional.of("AfterUndoMesh"), Optional.empty(), Optional.empty()));
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO, true, 2, 1));
            drainQueuedUi(scheduler);
            assertEquals(2, selectionReads.get(), "Open window refreshes selection via readSafely on UNDO");
            assertEquals(
                    List.of("AfterUndoMesh"), plugin.currentSelectionForTest().selectedObjectIds());
        } finally {
            onEdt(plugin::shutdown);
            plugin.disable();
            scope.close();
        }
    }

    private static PluginContext withSelectionReadService(
            final PluginContext base,
            final TestUiScheduler scheduler,
            final Optional<dev.turboism.sdk.cubism.DocumentSnapshot> activeModelDocument,
            final dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService readService) {
        final dev.turboism.sdk.cubism.CubismFacade cubismFacade =
                (dev.turboism.sdk.cubism.CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                        dev.turboism.sdk.cubism.CubismFacade.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.CubismFacade.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "model" -> dev.turboism.sdk.cubism.model.CubismModelAccess.unavailable();
                            case "activeModelDocument" -> activeModelDocument;
                            case "activeDocument" -> activeModelDocument;
                            case "activeProject" -> Optional.empty();
                            default -> null;
                        });
        return (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "uiScheduler" -> scheduler != null ? scheduler : base.uiScheduler();
                    case "cubism" -> cubismFacade;
                    case "services" ->
                        dev.turboism.sdk.plugin.PluginServices.builder()
                                .install(
                                        dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService.class,
                                        readService)
                                .fallback(base.services())
                                .build();
                    default -> {
                        try {
                            yield method.invoke(base, args);
                        } catch (java.lang.reflect.InvocationTargetException failure) {
                            throw failure.getCause();
                        }
                    }
                });
    }

    private static void drainQueuedUi(final TestUiScheduler scheduler) {
        while (!scheduler.opens.isEmpty()) {
            onEdt(scheduler.opens.remove(0));
        }
    }

    private static Object field(final Object target, final String name) throws Exception {
        final var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static PluginContext context(
            final ScopeAwareConfig config,
            final DisposableScope scope,
            final AtomicInteger actions,
            final AtomicInteger menus,
            final AtomicInteger toolbar) {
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
        final PluginLocalization localization = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
        final ActionRegistry actionRegistry = (id, action) -> {
            assertEquals(id, action.id());
            return registration(actions);
        };
        final MenuRegistry menuRegistry = contribution -> registration(menus);
        final MainToolbarRegistry toolbarRegistry = new MainToolbarRegistry() {
            @Override
            public Registration contribute(final MainToolbarContribution contribution) {
                throw new AssertionError("production plugin must use typed toolbar contribution");
            }

            @Override
            public Registration contributeButton(final MainToolbarButtonContribution contribution) {
                assertEquals(TurboismAcpPlugin.TOOLBAR_CONTRIBUTION_ID, contribution.contributionId());
                assertEquals(TurboismAcpPlugin.OPEN_ACTION_ID, contribution.actionId());
                assertEquals("icons/main-toolbar-acp.png", contribution.icons().normal());
                assertEquals(
                        Optional.of("icons/main-toolbar-acp-hover.png"),
                        contribution.icons().hover());
                assertEquals(
                        MainToolbarRegistry.Position.AFTER,
                        contribution.placement().position());
                assertEquals(
                        Optional.of(MainToolbarRegistry.Anchor.HOST_HOME_ENTRY),
                        contribution.placement().anchor());
                assertEquals(11, contribution.order());
                return registration(toolbar);
            }
        };
        return (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "uiScheduler" -> new dev.turboism.test.ui.FakeDirectUiScheduler();
                    case "logger" -> logger;
                    case "localization" -> localization;
                    case "config" -> config;
                    case "paths" -> paths();
                    case "actions" -> actionRegistry;
                    case "menus" -> menuRegistry;
                    case "disposableScope" -> scope;
                    case "cubism" ->
                        (dev.turboism.sdk.cubism.CubismFacade) java.lang.reflect.Proxy.newProxyInstance(
                                dev.turboism.sdk.cubism.CubismFacade.class.getClassLoader(),
                                new Class<?>[] {dev.turboism.sdk.cubism.CubismFacade.class},
                                (facadeProxy, facadeMethod, facadeArgs) -> "model".equals(facadeMethod.getName())
                                        ? dev.turboism.sdk.cubism.model.CubismModelAccess.unavailable()
                                        : null);
                    case "tasks" -> dev.turboism.sdk.task.PluginTaskScheduler.unavailable();
                    case "toString" -> "TurboismAcpPluginLifecycleTestContext";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (arguments == null ? null : arguments[0]);
                    case "services" ->
                        dev.turboism.sdk.plugin.PluginServices.builder()
                                .install(dev.turboism.sdk.ui.toolbar.MainToolbarRegistry.class, toolbarRegistry)
                                .fallback(dev.turboism.sdk.plugin.PluginServices.of((PluginContext) proxy))
                                .build();
                    default ->
                        throw new UnsupportedOperationException("unused PluginContext method: " + method.getName());
                });
    }

    private static PluginContext contextWithFailingToolbar(
            final ScopeAwareConfig config,
            final DisposableScope scope,
            final AtomicInteger actions,
            final AtomicInteger menus) {
        final PluginContext base = context(config, scope, actions, menus, new AtomicInteger());
        final MainToolbarRegistry failingToolbar = new MainToolbarRegistry() {
            @Override
            public Registration contribute(final MainToolbarContribution contribution) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Registration contributeButton(final MainToolbarButtonContribution contribution) {
                throw new IllegalStateException("fixture toolbar failure");
            }
        };
        return (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "services" ->
                        dev.turboism.sdk.plugin.PluginServices.builder()
                                .install(dev.turboism.sdk.ui.toolbar.MainToolbarRegistry.class, failingToolbar)
                                .fallback(base.services())
                                .build();
                    default -> method.invoke(base, arguments);
                });
    }

    private static PluginContext contextWithOrderRecording(
            final ScopeAwareConfig config, final DisposableScope scope, final List<String> closeEvents) {
        final ActionRegistry actionRegistry = (id, action) -> {
            final String label =
                    TurboismAcpPlugin.SETTINGS_ACTION_ID.equals(id) ? "close-action-settings" : "close-action-agent";
            final AtomicBoolean closed = new AtomicBoolean();
            return () -> {
                if (closed.compareAndSet(false, true)) {
                    closeEvents.add(label);
                }
            };
        };
        final MenuRegistry menuRegistry = contribution -> {
            throw new AssertionError("Agent settings must stay out of the plugin menu");
        };
        final MainToolbarRegistry toolbarRegistry = new MainToolbarRegistry() {
            @Override
            public Registration contribute(final MainToolbarContribution contribution) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Registration contributeButton(final MainToolbarButtonContribution contribution) {
                final AtomicBoolean closed = new AtomicBoolean();
                return () -> {
                    if (closed.compareAndSet(false, true)) {
                        closeEvents.add("close-toolbar");
                    }
                };
            }
        };
        final PluginContext base =
                context(config, scope, new AtomicInteger(), new AtomicInteger(), new AtomicInteger());
        return (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "actions" -> actionRegistry;
                    case "menus" -> menuRegistry;
                    case "services" ->
                        dev.turboism.sdk.plugin.PluginServices.builder()
                                .install(dev.turboism.sdk.ui.toolbar.MainToolbarRegistry.class, toolbarRegistry)
                                .fallback(base.services())
                                .build();
                    default -> method.invoke(base, arguments);
                });
    }

    private static dev.turboism.sdk.plugin.PluginPaths paths() {
        final java.nio.file.Path root = java.nio.file.Path.of(
                        System.getProperty("java.io.tmpdir"), "turboism-acp-lifecycle-test")
                .toAbsolutePath()
                .normalize();
        return FakePluginPaths.builder(root.resolve("data/dev.turboism.plugin.acp"))
                .configDir(root.resolve("config/dev.turboism.plugin.acp"))
                .stateDir(root.resolve("state/dev.turboism.plugin.acp"))
                .cacheDir(root.resolve("cache/dev.turboism.plugin.acp"))
                .build();
    }

    private static Registration registration(final AtomicInteger count) {
        count.incrementAndGet();
        final AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (closed.compareAndSet(false, true)) count.decrementAndGet();
        };
    }

    private static AcpPluginSettings settings(final TurboismAcpPlugin plugin) throws ReflectiveOperationException {
        final java.lang.reflect.Field field = plugin.getClass().getDeclaredField("settings");
        field.setAccessible(true);
        return (AcpPluginSettings) field.get(plugin);
    }

    private static final class ScopeAwareConfig implements PluginConfigRegistry {
        private final Map<String, String> values = new LinkedHashMap<>();
        private final AtomicInteger readScopes = new AtomicInteger();
        private final AtomicInteger writeScopes = new AtomicInteger();
        private RuntimeException readCloseFailure;

        @Override
        public Registration readScope(final String relativePath) {
            final Registration scope = registration(readScopes);
            return () -> {
                scope.close();
                if (readCloseFailure != null) throw readCloseFailure;
            };
        }

        @Override
        public Registration writeScope(final String relativePath) {
            return registration(writeScopes);
        }

        @Override
        public Optional<String> readString(final String relativePath, final String key) {
            requireActive(readScopes, "read");
            return Optional.ofNullable(values.get(key));
        }

        @Override
        public void writeString(final String relativePath, final String key, final String value) {
            requireActive(writeScopes, "write");
            values.put(key, value);
        }

        @Override
        public CompletionStage<Void> registerSchema(final ConfigSchema schema, final List<ConfigMigration> migrations) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public <T> CompletionStage<ConfigWriteResult> write(
                final ConfigKey<T> key, final T value, final long expectedRevision) {
            throw new UnsupportedOperationException("not used");
        }

        private int activeReadScopes() {
            return readScopes.get();
        }

        private int activeWriteScopes() {
            return writeScopes.get();
        }

        private static void requireActive(final AtomicInteger scopes, final String operation) {
            if (scopes.get() == 0) {
                throw new IllegalStateException("Config " + operation + " scope is not registered");
            }
        }
    }
}

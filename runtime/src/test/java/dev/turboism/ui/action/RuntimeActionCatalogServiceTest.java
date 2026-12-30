package dev.turboism.ui.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.action.RuntimeActionRegistry;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.keybinding.RuntimeKeybindingService;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.action.ActionDescriptor;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimeActionCatalogServiceTest {

    private static final String CALLER = "dev.turboism.plugin.caller";
    private static final String OWNER = "dev.turboism.plugin.owner";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-29T00:00:00Z"), ZoneOffset.UTC);

    private final List<String> logLines = new CopyOnWriteArrayList<>();
    private RuntimeScheduler scheduler;
    private RuntimeEditorUiActionRouter router;

    @AfterEach
    void shutdown() {
        if (router != null) {
            router.close();
        }
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    @Test
    void enumeratesEveryOwnerRegistryWithLabelsAndShortcuts() {
        // Given
        router = new RuntimeEditorUiActionRouter();
        final RuntimeActionRegistry ownerRegistry = registry(OWNER);
        ownerRegistry.register("owner.open", ActionRegistry.Action.of("owner.open", "Open Owner", ignored -> {}));
        ownerRegistry.register(
                "owner.bound", ActionRegistry.Action.of("owner.bound", "  ", "Ctrl+Shift+O", ignored -> {}));
        final RuntimeActionCatalogService catalog = catalog(CALLER, List.of(invokeGrant()));

        // When
        final List<ActionDescriptor> descriptors = catalog.actions();

        // Then
        assertEquals(2, descriptors.size());
        assertEquals(
                new ActionDescriptor(OWNER, "owner.open", "Open Owner", java.util.Optional.empty()),
                descriptors.get(0));
        // A blank label degrades to the action id.
        assertEquals(
                new ActionDescriptor(OWNER, "owner.bound", "owner.bound", java.util.Optional.of("Ctrl+Shift+O")),
                descriptors.get(1));
    }

    @Test
    void enumerationIncludesCallerOwnedActions() {
        // Given — the seam filters nothing; row policy belongs to consumers.
        router = new RuntimeEditorUiActionRouter();
        registry(CALLER).register("caller.open", ActionRegistry.Action.of("caller.open", "Caller", ignored -> {}));
        final RuntimeActionCatalogService catalog = catalog(CALLER, List.of(invokeGrant()));

        // Then
        assertEquals(1, catalog.actions().size());
        assertEquals(CALLER, catalog.actions().get(0).pluginId());
    }

    @Test
    void enumerationIsEmptyWithoutInvokePermission() {
        // Given
        router = new RuntimeEditorUiActionRouter();
        registry(OWNER).register("owner.open", ActionRegistry.Action.of("owner.open", "Open", ignored -> {}));

        // Then
        assertTrue(catalog(CALLER, List.of()).actions().isEmpty());
    }

    @Test
    void invokeRoutesToOwnerHandlerAndAuditsCaller() throws InterruptedException {
        // Given
        router = new RuntimeEditorUiActionRouter();
        final CountDownLatch handled = new CountDownLatch(1);
        registry(OWNER)
                .register("owner.open", ActionRegistry.Action.of("owner.open", "Open", ignored -> handled.countDown()));
        final RuntimeActionCatalogService catalog = catalog(CALLER, List.of(invokeGrant()));

        // When
        catalog.invoke(OWNER, "owner.open");

        // Then
        assertTrue(handled.await(2, TimeUnit.SECONDS));
        assertTrue(logLines.stream().anyMatch(line -> line.contains(CALLER) && line.contains(OWNER + "/owner.open")));
    }

    @Test
    void invokeWithoutPermissionIsRefused() {
        // Given
        router = new RuntimeEditorUiActionRouter();
        registry(OWNER).register("owner.open", ActionRegistry.Action.of("owner.open", "Open", ignored -> {}));

        // Then
        assertThrows(
                CubismPermissionException.class,
                () -> catalog(CALLER, List.of()).invoke(OWNER, "owner.open"));
    }

    @Test
    void invokeUnknownTargetIsSilent() {
        // Given
        router = new RuntimeEditorUiActionRouter();
        final RuntimeActionCatalogService catalog = catalog(CALLER, List.of(invokeGrant()));

        // When/Then — absent owner and absent action id are no-ops, matching the router.
        catalog.invoke("dev.turboism.plugin.absent", "nope");
        registry(OWNER);
        catalog.invoke(OWNER, "nope");
    }

    @Test
    void shortcutsSubscriptionAndOpenKeybindingsReflectKeybindingServiceState() {
        router = new RuntimeEditorUiActionRouter();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final List<dev.turboism.internal.core.KeybindingService.Row> rows = List.of(
                new dev.turboism.internal.core.KeybindingService.Row(
                        "plugin:" + OWNER + "/owner.run",
                        dev.turboism.internal.core.KeybindingService.Scope.PLUGIN,
                        "Owner",
                        "Run Owner",
                        OWNER,
                        "owner.run",
                        "Ctrl+Shift+R",
                        "Ctrl+R",
                        "Ctrl+Shift+R",
                        false,
                        false,
                        false,
                        "",
                        ""),
                new dev.turboism.internal.core.KeybindingService.Row(
                        "plugin:" + OWNER + "/owner.disabled",
                        dev.turboism.internal.core.KeybindingService.Scope.PLUGIN,
                        "Owner",
                        "Disabled Action",
                        OWNER,
                        "owner.disabled",
                        "",
                        "Ctrl+D",
                        "",
                        true,
                        false,
                        false,
                        "",
                        ""),
                new dev.turboism.internal.core.KeybindingService.Row(
                        "native:menu/file-save",
                        dev.turboism.internal.core.KeybindingService.Scope.NATIVE,
                        "",
                        "File › Save",
                        "",
                        "",
                        "Ctrl+Alt+S",
                        "Ctrl+S",
                        "Ctrl+Alt+S",
                        false,
                        false,
                        false,
                        "",
                        dev.turboism.sdk.cubism.command.EditorCommand.SAVE.id()));
        final dev.turboism.internal.core.KeybindingService keybindings = stubKeybindingService(rows, listeners);
        final List<String> openedTargets = new CopyOnWriteArrayList<>();
        final RuntimeActionCatalogService catalog = new RuntimeActionCatalogService(
                CALLER,
                router,
                new CubismPermissionGate(CALLER, List.of(invokeGrant()), event -> {}, CLOCK),
                noopLogger(),
                keybindings,
                (rowId, query) -> {
                    openedTargets.add(rowId + "|" + query);
                    return true;
                });

        final dev.turboism.sdk.action.ActionCatalogService.ShortcutSnapshot snapshot = catalog.shortcuts();
        final var runInfo = snapshot.forAction(OWNER, "owner.run").orElseThrow();
        assertEquals(java.util.Optional.of("Ctrl+Shift+R"), runInfo.effectiveShortcut());
        assertEquals(false, runInfo.disabled());
        assertEquals(java.util.Optional.of("plugin:" + OWNER + "/owner.run"), runInfo.keybindingRowId());

        final var disabledInfo = snapshot.forAction(OWNER, "owner.disabled").orElseThrow();
        assertTrue(disabledInfo.effectiveShortcut().isEmpty());
        assertTrue(disabledInfo.disabled());

        final var saveInfo = snapshot.forCommand(dev.turboism.sdk.cubism.command.EditorCommand.SAVE)
                .orElseThrow();
        assertEquals(java.util.Optional.of("Ctrl+Alt+S"), saveInfo.effectiveShortcut());
        assertEquals(java.util.Optional.of("native:menu/file-save"), saveInfo.keybindingRowId());

        final java.util.concurrent.atomic.AtomicInteger events = new java.util.concurrent.atomic.AtomicInteger();
        final dev.turboism.sdk.plugin.Registration reg = catalog.subscribeShortcutChanges(events::incrementAndGet);
        listeners.forEach(Runnable::run);
        assertEquals(1, events.get());
        reg.close();
        listeners.forEach(Runnable::run);
        assertEquals(1, events.get());

        assertTrue(catalog.openKeybindings("native:menu/file-save", "Save"));
        assertEquals(List.of("native:menu/file-save|Save"), openedTargets);
    }

    @Test
    void shortcutsSubscriptionAndOpenKeybindingsFailClosedWithoutInvokePermission() {
        router = new RuntimeEditorUiActionRouter();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final dev.turboism.internal.core.KeybindingService keybindings = stubKeybindingService(
                List.of(new dev.turboism.internal.core.KeybindingService.Row(
                        "native:menu/file-save",
                        dev.turboism.internal.core.KeybindingService.Scope.NATIVE,
                        "",
                        "Save",
                        "",
                        "",
                        "",
                        "Ctrl+S",
                        "Ctrl+S",
                        false,
                        false,
                        false,
                        "",
                        dev.turboism.sdk.cubism.command.EditorCommand.SAVE.id())),
                listeners);
        final java.util.concurrent.atomic.AtomicBoolean openerCalled = new java.util.concurrent.atomic.AtomicBoolean();
        final RuntimeActionCatalogService denied = new RuntimeActionCatalogService(
                CALLER,
                router,
                new CubismPermissionGate(CALLER, List.of(), event -> {}, CLOCK),
                noopLogger(),
                keybindings,
                (rowId, query) -> {
                    openerCalled.set(true);
                    return true;
                });

        assertEquals(dev.turboism.sdk.action.ActionCatalogService.ShortcutSnapshot.EMPTY, denied.shortcuts());
        denied.subscribeShortcutChanges(() -> {}).close();
        assertTrue(listeners.isEmpty());
        assertEquals(false, denied.openKeybindings("native:menu/file-save", "Save"));
        assertEquals(false, openerCalled.get());
    }

    @Test
    void enumeratesActionScopeAndRefusesDirectInvocationOfInternalWidgetActions() throws InterruptedException {
        // Given
        router = new RuntimeEditorUiActionRouter();
        final CountDownLatch widgetInvoked = new CountDownLatch(1);
        final RuntimeActionRegistry ownerRegistry = registry(OWNER);
        ownerRegistry.register("owner.global", ActionRegistry.Action.of("owner.global", "Global", ignored -> {}));
        ownerRegistry.register("owner.widget", ActionRegistry.Action.internalWidget("owner.widget", "Widget", ctx -> {
            if (ctx.uiEvent().isPresent()) {
                widgetInvoked.countDown();
            }
        }));
        final RuntimeActionCatalogService catalog = catalog(CALLER, List.of(invokeGrant()));

        // When
        final List<ActionDescriptor> descriptors = catalog.actions();

        // Then — scope metadata is propagated to ActionDescriptor
        assertEquals(2, descriptors.size());
        assertEquals(ActionScope.GLOBAL_COMMAND, descriptors.get(0).scope());
        assertEquals(ActionScope.INTERNAL_WIDGET, descriptors.get(1).scope());

        // Direct contextless catalog invocation of INTERNAL_WIDGET is refused and logged
        assertThrows(IllegalArgumentException.class, () -> catalog.invoke(OWNER, "owner.widget"));
        assertEquals(1, widgetInvoked.getCount());
        assertTrue(
                logLines.stream().anyMatch(line -> line.contains("refused") && line.contains(OWNER + "/owner.widget")));

        // Panel-originated UiActionEvent routing through RuntimeEditorUiActionRouter still works
        router.invoke(OWNER, "owner.widget", java.util.Optional.of(UiActionEvent.toggle("slider.1", true)));
        assertTrue(widgetInvoked.await(2, TimeUnit.SECONDS));
    }

    @Test
    void subscribeShortcutChangesAutoUnsubscribesWhenDisposableScopeCloses(@TempDir final Path tempDir)
            throws Exception {
        router = new RuntimeEditorUiActionRouter();
        registry(OWNER);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        router.attachEventBroker(broker);
        final RuntimeKeybindingService keybindings = new RuntimeKeybindingService(
                tempDir.resolve("keybindings.properties"), router, id -> id, ignored -> {}, nativeId -> "");
        keybindings.attachEventBroker(broker);
        keybindings.load();

        final RuntimeEventBroker.Owner pluginOwner = broker.admit(CALLER);
        final RuntimeEventBroker.Owner sentinelOwner = broker.admit("dev.turboism.plugin.sentinel");
        final DisposableScope scope = new DisposableScope();
        final RuntimeActionCatalogService catalog = new RuntimeActionCatalogService(
                CALLER,
                router,
                new CubismPermissionGate(CALLER, List.of(invokeGrant()), event -> {}, CLOCK),
                noopLogger(),
                keybindings,
                null,
                scope,
                pluginOwner.key());

        final AtomicInteger pluginCalls = new AtomicInteger();
        final CountDownLatch firstDelivery = new CountDownLatch(1);
        final CountDownLatch secondSentinelDelivery = new CountDownLatch(2);
        // Intentionally ignore the returned Registration to verify DisposableScope auto-cleanup.
        catalog.subscribeShortcutChanges(() -> {
            pluginCalls.incrementAndGet();
            firstDelivery.countDown();
        });
        keybindings.listen(sentinelOwner.key(), secondSentinelDelivery::countDown);
        pluginOwner.activate();
        sentinelOwner.activate();

        final String customRow = keybindings.addNativeCommand("Custom One", "Ctrl+Shift+7");
        assertTrue(firstDelivery.await(3, TimeUnit.SECONDS));
        assertEquals(1, pluginCalls.get());

        scope.close();

        keybindings.bind(customRow, "Ctrl+Shift+8");
        assertTrue(secondSentinelDelivery.await(3, TimeUnit.SECONDS));
        assertEquals(1, pluginCalls.get(), "closing DisposableScope must auto-unsubscribe shortcut listener");

        sentinelOwner.beginClosing();
        assertTrue(sentinelOwner.awaitQuiescence(Duration.ofSeconds(2)));
        sentinelOwner.close();
        pluginOwner.beginClosing();
        assertTrue(pluginOwner.awaitQuiescence(Duration.ofSeconds(2)));
        pluginOwner.close();
        keybindings.close();
    }

    @Test
    void subscribeShortcutChangesRejectsSealedScopeWithoutRegisteringRoute() throws Exception {
        router = new RuntimeEditorUiActionRouter();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final dev.turboism.internal.core.KeybindingService keybindings = stubKeybindingService(List.of(), listeners);
        final DisposableScope sealedScope = new DisposableScope();
        sealedScope.close();

        final RuntimeActionCatalogService catalog = new RuntimeActionCatalogService(
                CALLER,
                router,
                new CubismPermissionGate(CALLER, List.of(invokeGrant()), event -> {}, CLOCK),
                noopLogger(),
                keybindings,
                null,
                sealedScope,
                null);

        final Registration reg = catalog.subscribeShortcutChanges(() -> {});
        assertTrue(listeners.isEmpty(), "sealed DisposableScope must not register any shortcut listener");
        reg.close();
    }

    @Test
    void subscribeShortcutChangesSupportsIdempotentManualAndScopeClose() throws Exception {
        router = new RuntimeEditorUiActionRouter();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final dev.turboism.internal.core.KeybindingService keybindings = stubKeybindingService(List.of(), listeners);
        final DisposableScope scope = new DisposableScope();

        final RuntimeActionCatalogService catalog = new RuntimeActionCatalogService(
                CALLER,
                router,
                new CubismPermissionGate(CALLER, List.of(invokeGrant()), event -> {}, CLOCK),
                noopLogger(),
                keybindings,
                null,
                scope,
                null);

        final AtomicInteger calls = new AtomicInteger();
        final Registration reg = catalog.subscribeShortcutChanges(calls::incrementAndGet);
        listeners.forEach(Runnable::run);
        assertEquals(1, calls.get());

        reg.close();
        reg.close();
        scope.close();
        assertTrue(listeners.isEmpty());
        listeners.forEach(Runnable::run);
        assertEquals(1, calls.get());
    }

    private static dev.turboism.internal.core.KeybindingService stubKeybindingService(
            final List<dev.turboism.internal.core.KeybindingService.Row> rows, final List<Runnable> listeners) {
        return new dev.turboism.internal.core.KeybindingService() {
            @Override
            public List<Row> snapshot() {
                return rows;
            }

            @Override
            public void bind(final String rowId, final String keystroke) {}

            @Override
            public void disable(final String rowId) {}

            @Override
            public void reset(final String rowId) {}

            @Override
            public void setNativeStroke(final String rowId, final String nativeStroke) {}

            @Override
            public String addNativeCommand(final String label, final String nativeStroke) {
                return "";
            }

            @Override
            public void removeRow(final String rowId) {}

            @Override
            public void resetAll() {}

            @Override
            public String exportProfileJson() {
                return "{}";
            }

            @Override
            public ProfileImportPreview previewImportProfileJson(final String json) {
                return ProfileImportPreview.empty();
            }

            @Override
            public void importProfileJson(final String json) {}

            @Override
            public dev.turboism.sdk.plugin.Registration listen(final Runnable listener) {
                listeners.add(listener);
                return () -> listeners.remove(listener);
            }

            @Override
            public dev.turboism.sdk.plugin.Registration suspendInterception() {
                return () -> {};
            }
        };
    }

    private PluginLogger noopLogger() {
        return new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {
                logLines.add(message);
            }

            @Override
            public void warn(final String message) {
                logLines.add(message);
            }

            @Override
            public void error(final String message) {}

            @Override
            public void error(final String message, final Throwable error) {}
        };
    }

    private RuntimeActionRegistry registry(final String owner) {
        if (scheduler == null) {
            scheduler = new RuntimeScheduler(
                    new DefaultWorkBudgetPolicy(),
                    new PluginWorkExecutorRegistry(1, 2, event -> {}, CLOCK),
                    event -> {});
        }
        final RuntimeActionRegistry registry = new RuntimeActionRegistry(
                scheduler, problem -> {}, owner, dev.turboism.permissions.PermissionChecker.allowAll());
        router.register(owner, registry);
        return registry;
    }

    private RuntimeActionCatalogService catalog(final String caller, final List<PluginPermission> grants) {
        return new RuntimeActionCatalogService(
                caller, router, new CubismPermissionGate(caller, grants, event -> {}, CLOCK), new PluginLogger() {
                    @Override
                    public void debug(final String message) {}

                    @Override
                    public void info(final String message) {
                        logLines.add(message);
                    }

                    @Override
                    public void warn(final String message) {
                        logLines.add(message);
                    }

                    @Override
                    public void error(final String message) {}

                    @Override
                    public void error(final String message, final Throwable error) {}
                });
    }

    private static PluginPermission invokeGrant() {
        return new PluginPermission() {
            @Override
            public String id() {
                return PermissionIds.TURBOISM_ACTION_INVOKE;
            }

            @Override
            public String scope() {
                return "application";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}

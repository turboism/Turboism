package dev.turboism.plugin.commandpalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Entry-path test: the plugin registers exactly one action (with the declared Ctrl+K
 * default shortcut) and one Turboism-menu contribution, and both land in the disposable
 * scope so disable withdraws them.
 */
class CommandPalettePluginTest {

    @Test
    void enableRegistersOpenActionWithCtrlKAndMenuEntry() throws Exception {
        final StubPluginContext context = new StubPluginContext();
        final CommandPalettePlugin plugin = new CommandPalettePlugin();

        plugin.init(context);
        plugin.enable();

        assertEquals(1, context.actionIds.size());
        assertEquals(CommandPalettePlugin.ACTION_ID, context.actionIds.get(0));
        final ActionRegistry.Action action = context.actions.get(0);
        assertTrue(action.defaultShortcut().isPresent());
        assertEquals("Ctrl+K", action.defaultShortcut().get());
        assertEquals(1, context.menuPaths.size());
        assertTrue(context.menuPaths.get(0).startsWith("Turboism/"));

        plugin.disable();
        plugin.shutdown();
    }

    @Test
    void queuedOpenCannotCreatePaletteAfterDisable() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final StubPluginContext context = new StubPluginContext();
        final CommandPalettePlugin plugin = new CommandPalettePlugin();
        plugin.init(context);
        plugin.enable();
        final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeLater(() -> {
            entered.countDown();
            try {
                if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("EDT release");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        });
        assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS));
        try {
            context.actions.get(0).handler().accept(new ActionRegistry.ActionContext() {});
            plugin.disable();
        } finally {
            release.countDown();
        }
        javax.swing.SwingUtilities.invokeAndWait(() -> {});
        final java.lang.reflect.Field field = CommandPalettePlugin.class.getDeclaredField("palette");
        field.setAccessible(true);
        final Object window = ((java.util.concurrent.atomic.AtomicReference<?>) field.get(plugin)).get();
        try {
            org.junit.jupiter.api.Assertions.assertNull(window, "queued open must not resurrect a disabled palette");
        } finally {
            plugin.shutdown();
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
        }
    }

    private static final class StubPluginContext extends FakePluginContext {
        final TestUiScheduler scheduler = new TestUiScheduler();
        final List<String> actionIds = new ArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final List<String> menuPaths = new ArrayList<>();
        private final DisposableScope scope = new DisposableScope();

        StubPluginContext() {
            super(FakePluginContext.builder());
        }

        @Override
        public dev.turboism.sdk.ui.UiScheduler uiScheduler() {
            if (scheduler.fenced) throw new IllegalStateException("generation fenced: uiScheduler accessor");
            return scheduler;
        }

        @Override
        public ActionRegistry actions() {
            return (id, action) -> {
                actionIds.add(id);
                actions.add(action);
                return () -> {};
            };
        }

        @Override
        public MenuRegistry menus() {
            return contribution -> {
                menuPaths.add(contribution.menuPath());
                return () -> {};
            };
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }
    }

    private static final class TestUiScheduler implements dev.turboism.sdk.ui.UiScheduler {
        boolean fenced;
        boolean deferTeardown;
        boolean queueOpens;
        int teardowns;
        final List<Runnable> opens = new ArrayList<>();
        final List<Runnable> cleanups = new ArrayList<>();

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

    private static Object palette(final CommandPalettePlugin plugin) throws Exception {
        final var field = CommandPalettePlugin.class.getDeclaredField("palette");
        field.setAccessible(true);
        return ((java.util.concurrent.atomic.AtomicReference<?>) field.get(plugin)).get();
    }

    private static java.awt.Window frame(final Object palette) throws Exception {
        final var field = CommandPaletteDialog.class.getDeclaredField("dialog");
        field.setAccessible(true);
        return (java.awt.Window) field.get(palette);
    }

    @Test
    void oldOpenCannotCrossDisableAndReenable() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var context = new StubPluginContext();
        context.scheduler.queueOpens = true;
        final var plugin = new CommandPalettePlugin();
        plugin.init(context);
        plugin.enable();
        context.actions.get(0).handler().accept(new ActionRegistry.ActionContext() {});
        assertEquals(1, context.scheduler.opens.size());
        plugin.disable();
        plugin.enable();
        onEdt(context.scheduler.opens.remove(0));
        org.junit.jupiter.api.Assertions.assertNull(palette(plugin));
        plugin.shutdown();
    }

    @Test
    void deferredFencedCleanupDisposesOnlyCapturedWindow() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var context = new StubPluginContext();
        final var plugin = new CommandPalettePlugin();
        plugin.init(context);
        plugin.enable();
        context.actions.get(0).handler().accept(new ActionRegistry.ActionContext() {});
        onEdt(() -> {});
        final var old = frame(palette(plugin));
        context.scheduler.fenced = true;
        context.scheduler.deferTeardown = true;
        plugin.disable();
        assertTrue(old.isDisplayable(), "false means cleanup remains pending");
        assertEquals(1, context.scheduler.teardowns);
        context.scheduler.fenced = false;
        plugin.enable();
        context.actions.get(1).handler().accept(new ActionRegistry.ActionContext() {});
        onEdt(() -> {});
        final var fresh = frame(palette(plugin));
        try {
            onEdt(context.scheduler.cleanups.get(0));
            onEdt(context.scheduler.cleanups.get(0));
            org.junit.jupiter.api.Assertions.assertFalse(old.isDisplayable());
            assertTrue(fresh.isDisplayable(), "late cleanup must not dispose the new generation");
        } finally {
            context.scheduler.deferTeardown = false;
            onEdt(plugin::shutdown);
            plugin.disable();
            context.scope.close();
        }
        org.junit.jupiter.api.Assertions.assertFalse(fresh.isDisplayable());
        assertEquals(2, context.scheduler.teardowns, "repeated lifecycle cleanup is idempotent");
    }

    @Test
    void openingDialogShowsInitialCommandsWithRecentCommandsFirst() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final java.util.Set<dev.turboism.sdk.cubism.command.EditorCommand> catalogCommands =
                new java.util.LinkedHashSet<>();
        for (final dev.turboism.sdk.cubism.command.EditorCommand cmd :
                dev.turboism.sdk.cubism.command.EditorCommand.values()) {
            catalogCommands.add(cmd);
            if (catalogCommands.size() == 11) {
                break;
            }
        }
        catalogCommands.add(dev.turboism.sdk.cubism.command.EditorCommand.UNDO);
        final int expectedSize = catalogCommands.size();
        final DialogTestContext context = new DialogTestContext(
                catalogCommands, dev.turboism.sdk.cubism.command.EditorCommandResult.Status.EXECUTED, true, null, true);
        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            onEdt(() -> {
                final CommandPaletteDialog dialog = new CommandPaletteDialog(context, () -> "Search");
                holder[0] = dialog;
                dialog.show();
                final var list = field(dialog, "list", javax.swing.JList.class);
                assertEquals(expectedSize, list.getModel().getSize());
                assertEquals(CommandPaletteDialog.MAX_VISIBLE_ROWS, list.getVisibleRowCount());
                assertEquals(0, list.getSelectedIndex());
                assertEquals("list", field(dialog, "activeBodyCard", String.class));

                final CommandMatcher.Entry undoEntry = CommandMatcher.Entry.command(
                        dev.turboism.sdk.cubism.command.EditorCommand.UNDO,
                        dev.turboism.sdk.cubism.command.EditorCommand.UNDO.id(),
                        "Undo");
                dialog.close();
                dialog.execute(undoEntry);
                dialog.show();
                final CommandMatcher.Match first =
                        (CommandMatcher.Match) list.getModel().getElementAt(0);
                assertEquals(
                        dev.turboism.sdk.cubism.command.EditorCommand.UNDO.id(),
                        first.entry().id());
            });
        } finally {
            if (holder[0] != null) {
                onEdt(holder[0]::dispose);
            }
        }
    }

    @Test
    void zeroMatchQueryAndEmptyCatalogShowLocalizedEmptyStateInsteadOfHidingBody() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final DialogTestContext populatedContext = new DialogTestContext(
                java.util.Set.of(dev.turboism.sdk.cubism.command.EditorCommand.UNDO),
                dev.turboism.sdk.cubism.command.EditorCommandResult.Status.EXECUTED,
                true,
                null,
                true);
        final DialogTestContext emptyContext = new DialogTestContext(
                java.util.Set.of(),
                dev.turboism.sdk.cubism.command.EditorCommandResult.Status.EXECUTED,
                true,
                null,
                true);
        final CommandPaletteDialog[] dialogs = new CommandPaletteDialog[2];
        try {
            onEdt(() -> {
                final CommandPaletteDialog dialog = new CommandPaletteDialog(populatedContext, () -> "Search");
                dialogs[0] = dialog;
                dialog.show();
                final var input = field(dialog, "input", javax.swing.JTextField.class);
                input.setText("zzzz_no_such_command");
                invokeMethod(dialog, "relayout");
                final var emptyTitle = field(dialog, "emptyTitleLabel", javax.swing.JLabel.class);
                final var bodyPanel = field(dialog, "bodyPanel", javax.swing.JPanel.class);
                assertTrue(bodyPanel.isVisible());
                assertEquals("empty", field(dialog, "activeBodyCard", String.class));
                assertEquals("No matching commands", emptyTitle.getText());
            });

            onEdt(() -> {
                final CommandPaletteDialog emptyDialog = new CommandPaletteDialog(emptyContext, () -> "Search");
                dialogs[1] = emptyDialog;
                emptyDialog.show();
                final var emptyTitle = field(emptyDialog, "emptyTitleLabel", javax.swing.JLabel.class);
                assertEquals("empty", field(emptyDialog, "activeBodyCard", String.class));
                assertEquals("No commands available", emptyTitle.getText());
            });
        } finally {
            for (final CommandPaletteDialog dialog : dialogs) {
                if (dialog != null) {
                    onEdt(dialog::dispose);
                }
            }
        }
    }

    @Test
    void failedCommandAndActionExecutionsNotifyHostStatusBarWithPlainWarnings() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        for (final dev.turboism.sdk.cubism.command.EditorCommandResult.Status status :
                dev.turboism.sdk.cubism.command.EditorCommandResult.Status.values()) {
            if (status == dev.turboism.sdk.cubism.command.EditorCommandResult.Status.EXECUTED) {
                continue;
            }
            final DialogTestContext context = new DialogTestContext(
                    java.util.Set.of(dev.turboism.sdk.cubism.command.EditorCommand.UNDO), status, true, null, true);
            final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
            try {
                onEdt(() -> {
                    final CommandPaletteDialog dialog = new CommandPaletteDialog(context, () -> "Search");
                    holder[0] = dialog;
                    dialog.execute(CommandMatcher.Entry.command(
                            dev.turboism.sdk.cubism.command.EditorCommand.UNDO, "undo", "Undo"));
                });
            } finally {
                if (holder[0] != null) {
                    onEdt(holder[0]::dispose);
                }
            }
            assertEquals(1, context.notifications.size(), "expected warning for " + status);
            final var notification = context.notifications.get(0);
            assertEquals("WARNING", notification.severity());
            assertTrue(notification.message().contains("Undo"));
            org.junit.jupiter.api.Assertions.assertFalse(
                    notification.message().contains(status.name()),
                    "must not leak raw enum name " + status.name() + " in " + notification.message());
        }

        // Missing EditorCommandService
        final DialogTestContext noCommandService = new DialogTestContext(null, null, true, null, true);
        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            onEdt(() -> {
                final CommandPaletteDialog dialog = new CommandPaletteDialog(noCommandService, () -> "Search");
                holder[0] = dialog;
                dialog.execute(CommandMatcher.Entry.command(
                        dev.turboism.sdk.cubism.command.EditorCommand.UNDO, "undo", "Undo"));
            });
        } finally {
            if (holder[0] != null) {
                onEdt(holder[0]::dispose);
            }
        }
        assertEquals(1, noCommandService.notifications.size());
        assertEquals("WARNING", noCommandService.notifications.get(0).severity());

        // ActionCatalogService.invoke throws RuntimeException
        final DialogTestContext throwingAction = new DialogTestContext(
                java.util.Set.of(),
                dev.turboism.sdk.cubism.command.EditorCommandResult.Status.EXECUTED,
                true,
                new IllegalStateException("internal failure"),
                true);
        try {
            onEdt(() -> {
                final CommandPaletteDialog dialog = new CommandPaletteDialog(throwingAction, () -> "Search");
                holder[0] = dialog;
                dialog.execute(CommandMatcher.Entry.action("other.plugin", "other.run", "Run Other"));
            });
        } finally {
            if (holder[0] != null) {
                onEdt(holder[0]::dispose);
            }
        }
        assertEquals(1, throwingAction.notifications.size());
        assertEquals("WARNING", throwingAction.notifications.get(0).severity());
        org.junit.jupiter.api.Assertions.assertFalse(
                throwingAction.notifications.get(0).message().contains("IllegalStateException"));
    }

    @Test
    void unavailableStatusServiceFallsBackToDismissibleInlineStatusLabel() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final DialogTestContext context = new DialogTestContext(
                java.util.Set.of(dev.turboism.sdk.cubism.command.EditorCommand.UNDO),
                dev.turboism.sdk.cubism.command.EditorCommandResult.Status.INVALID_STATE,
                true,
                null,
                false);
        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            onEdt(() -> {
                final CommandPaletteDialog dialog = new CommandPaletteDialog(context, () -> "Search");
                holder[0] = dialog;
                dialog.show();
                dialog.close();
                dialog.execute(CommandMatcher.Entry.command(
                        dev.turboism.sdk.cubism.command.EditorCommand.UNDO, "undo", "Undo"));
                final var inlinePanel = field(dialog, "inlineStatusPanel", javax.swing.JPanel.class);
                final var inlineLabel = field(dialog, "inlineStatusLabel", javax.swing.JLabel.class);
                final var dismissButton = field(dialog, "inlineStatusDismiss", javax.swing.JButton.class);
                assertTrue(inlinePanel.isVisible());
                assertTrue(inlineLabel.getText().contains("Undo"));
                dismissButton.doClick();
                org.junit.jupiter.api.Assertions.assertFalse(inlinePanel.isVisible());
            });
        } finally {
            if (holder[0] != null) {
                onEdt(holder[0]::dispose);
            }
        }
    }

    private static <T> T field(final Object target, final String name, final Class<T> type) {
        try {
            final var declared = target.getClass().getDeclaredField(name);
            declared.setAccessible(true);
            return type.cast(declared.get(target));
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void invokeMethod(final Object target, final String name) {
        try {
            final var method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static final class DialogTestContext extends FakePluginContext {
        final List<dev.turboism.sdk.ui.StatusNotification> notifications = new ArrayList<>();
        private final dev.turboism.sdk.cubism.command.EditorCommandService commandService;
        private final dev.turboism.sdk.action.ActionCatalogService actionCatalogService;
        private final dev.turboism.sdk.ui.UiHostCapabilityService uiHostService;

        DialogTestContext(
                final java.util.Set<dev.turboism.sdk.cubism.command.EditorCommand> availableCommands,
                final dev.turboism.sdk.cubism.command.EditorCommandResult.Status executeStatus,
                final boolean actionCatalogAvailable,
                final RuntimeException actionInvokeFailure,
                final boolean statusServiceAvailable) {
            super(FakePluginContext.builder());
            this.commandService = availableCommands == null
                    ? dev.turboism.sdk.cubism.command.EditorCommandService.unavailable()
                    : new dev.turboism.sdk.cubism.command.EditorCommandService() {
                        @Override
                        public java.util.Set<dev.turboism.sdk.cubism.command.EditorCommand> available() {
                            return availableCommands;
                        }

                        @Override
                        public dev.turboism.sdk.cubism.command.EditorCommandResult execute(
                                final dev.turboism.sdk.cubism.command.EditorCommand command) {
                            return new dev.turboism.sdk.cubism.command.EditorCommandResult(executeStatus, command.id());
                        }

                        @Override
                        public dev.turboism.sdk.cubism.command.EditorCommandResult execute(
                                final dev.turboism.sdk.cubism.command.EditorFileCommandRequest request) {
                            return new dev.turboism.sdk.cubism.command.EditorCommandResult(
                                    executeStatus, request.commandId());
                        }

                        @Override
                        public dev.turboism.sdk.cubism.command.EditorCommandResult execute(
                                final dev.turboism.sdk.cubism.command.EditorParameterizedRequest request) {
                            return new dev.turboism.sdk.cubism.command.EditorCommandResult(
                                    executeStatus, request.commandId());
                        }
                    };
            this.actionCatalogService = !actionCatalogAvailable
                    ? dev.turboism.sdk.action.ActionCatalogService.unavailable()
                    : new dev.turboism.sdk.action.ActionCatalogService() {
                        @Override
                        public List<dev.turboism.sdk.action.ActionDescriptor> actions() {
                            return List.of();
                        }

                        @Override
                        public void invoke(final String pluginId, final String actionId) {
                            if (actionInvokeFailure != null) {
                                throw actionInvokeFailure;
                            }
                        }
                    };
            this.uiHostService = !statusServiceAvailable
                    ? dev.turboism.sdk.ui.UiHostCapabilityService.unavailable()
                    : (dev.turboism.sdk.ui.UiHostCapabilityService) java.lang.reflect.Proxy.newProxyInstance(
                            dev.turboism.sdk.ui.UiHostCapabilityService.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.ui.UiHostCapabilityService.class},
                            (proxy, method, args) -> {
                                if ("isAvailable".equals(method.getName())) {
                                    return true;
                                }
                                if ("notifyStatus".equals(method.getName())) {
                                    notifications.add((dev.turboism.sdk.ui.StatusNotification) args[0]);
                                    return (dev.turboism.sdk.plugin.Registration) () -> {};
                                }
                                throw new UnsupportedOperationException(method.getName());
                            });
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.cubism.command.EditorCommandService.class, () -> commandService)
                    .supply(dev.turboism.sdk.action.ActionCatalogService.class, () -> actionCatalogService)
                    .supply(dev.turboism.sdk.ui.UiHostCapabilityService.class, () -> uiHostService)
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }
}

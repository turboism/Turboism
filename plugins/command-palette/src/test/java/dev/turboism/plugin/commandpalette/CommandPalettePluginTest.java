package dev.turboism.plugin.commandpalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.ModelEntityIndex;
import dev.turboism.plugin.commandpalette.ui.CommandPaletteDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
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
    void enableSubscribesOnlyToAfterLifecycleEventsAndFiltersHistoryInvalidation() throws Exception {
        final StubPluginContext context = new StubPluginContext();
        final CommandPalettePlugin plugin = new CommandPalettePlugin();

        plugin.init(context);
        plugin.enable();

        assertEquals(
                Set.of(
                        ProjectDocumentLifecycleEvent.After.class,
                        ModelObjectLifecycleEvent.After.class,
                        ParameterStructureLifecycleEvent.After.class,
                        HistoryLifecycleEvent.After.class,
                        WorkspaceLifecycleEvent.After.class),
                context.eventBus.subscribedTypes.keySet(),
                "CommandPalettePlugin must subscribe only to concrete .After lifecycle events");

        final ModelEntityIndex index = entityIndex(plugin);
        // Mark clean by reading once (empty services -> clean empty cache).
        index.entries(context);
        assertFalse(index.isDirty());

        // History RECORD and TRANSACTION must NOT invalidate.
        context.eventBus.dispatch(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));
        assertFalse(index.isDirty(), "History RECORD must not invalidate entity index");
        context.eventBus.dispatch(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.TRANSACTION, true, 2, 2));
        assertFalse(index.isDirty(), "History TRANSACTION must not invalidate entity index");

        // Failed UNDO must NOT invalidate.
        context.eventBus.dispatch(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, false, 2, 2));
        assertFalse(index.isDirty(), "Failed History UNDO must not invalidate entity index");

        // Succeeded UNDO, REDO, MOVE_TO MUST invalidate.
        for (final HistoryLifecycleEvent.Kind kind : List.of(
                HistoryLifecycleEvent.Kind.UNDO, HistoryLifecycleEvent.Kind.REDO, HistoryLifecycleEvent.Kind.MOVE_TO)) {
            index.entries(context);
            assertFalse(index.isDirty());
            context.eventBus.dispatch(new HistoryLifecycleEvent.After(kind, true, 2, 1));
            assertTrue(index.isDirty(), "Succeeded History " + kind + " must invalidate entity index");
        }

        // Document SAVE and failed document events must NOT invalidate.
        index.entries(context);
        context.eventBus.dispatch(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SAVE,
                true,
                Optional.of("doc"),
                Optional.of(DocumentKind.MODEL)));
        assertFalse(index.isDirty(), "Document SAVE must not invalidate entity index");
        context.eventBus.dispatch(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN,
                false,
                Optional.of("doc"),
                Optional.of(DocumentKind.MODEL)));
        assertFalse(index.isDirty(), "Failed document OPEN must not invalidate entity index");

        // Document CLOSE clears and marks dirty.
        context.eventBus.dispatch(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                Optional.of("doc"),
                Optional.of(DocumentKind.MODEL)));
        assertTrue(index.isDirty(), "Document CLOSE must clear and mark entity index dirty");

        // ModelObjectLifecycleEvent.After invalidates only on success.
        index.entries(context);
        context.eventBus.dispatch(new ModelObjectLifecycleEvent.After(
                ModelObjectLifecycleEvent.Operation.RENAME,
                ModelObjectKind.ART_MESH,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                false,
                Optional.empty()));
        assertFalse(index.isDirty());
        context.eventBus.dispatch(new ModelObjectLifecycleEvent.After(
                ModelObjectLifecycleEvent.Operation.RENAME,
                ModelObjectKind.ART_MESH,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                true,
                Optional.empty()));
        assertTrue(index.isDirty());

        // ParameterStructureLifecycleEvent.After invalidates only on success.
        index.entries(context);
        context.eventBus.dispatch(new ParameterStructureLifecycleEvent.After(
                ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                "model-1",
                List.of(),
                Optional.empty(),
                Optional.empty(),
                false));
        assertFalse(index.isDirty());
        context.eventBus.dispatch(new ParameterStructureLifecycleEvent.After(
                ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER,
                "model-1",
                List.of(),
                Optional.empty(),
                Optional.empty(),
                true));
        assertTrue(index.isDirty());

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
        final RecordingEventBus eventBus = new RecordingEventBus();
        final List<String> actionIds = new ArrayList<>();
        final List<ActionRegistry.Action> actions = new ArrayList<>();
        final List<String> menuPaths = new ArrayList<>();
        final List<Runnable> shortcutListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.concurrent.atomic.AtomicReference<dev.turboism.sdk.action.ActionCatalogService.ShortcutSnapshot>
                shortcutSnapshot = new java.util.concurrent.atomic.AtomicReference<>(
                        dev.turboism.sdk.action.ActionCatalogService.ShortcutSnapshot.EMPTY);
        private final DisposableScope scope = new DisposableScope();

        StubPluginContext() {
            super(FakePluginContext.builder());
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            final dev.turboism.sdk.action.ActionCatalogService actionCatalog =
                    new dev.turboism.sdk.action.ActionCatalogService() {
                        @Override
                        public List<dev.turboism.sdk.action.ActionDescriptor> actions() {
                            return List.of(new dev.turboism.sdk.action.ActionDescriptor(
                                    "dev.turboism.plugin.other",
                                    "other.run",
                                    "Run Other",
                                    java.util.Optional.of("Ctrl+R")));
                        }

                        @Override
                        public void invoke(final String pluginId, final String actionId) {}

                        @Override
                        public ShortcutSnapshot shortcuts() {
                            return shortcutSnapshot.get();
                        }

                        @Override
                        public dev.turboism.sdk.plugin.Registration subscribeShortcutChanges(final Runnable listener) {
                            shortcutListeners.add(listener);
                            return () -> shortcutListeners.remove(listener);
                        }
                    };
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.action.ActionCatalogService.class, () -> actionCatalog)
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }

        @Override
        public EventBus eventBus() {
            return eventBus;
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

    private static final class RecordingEventBus implements EventBus {
        final Map<Class<?>, List<Consumer<Object>>> subscribedTypes = new LinkedHashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public <T extends TurboismEvent> Registration subscribe(final Class<T> eventType, final Consumer<T> listener) {
            subscribedTypes
                    .computeIfAbsent(eventType, ignored -> new ArrayList<>())
                    .add((Consumer<Object>) (Consumer<?>) listener);
            return () -> {};
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> eventType, final EventPriority priority, final Consumer<T> listener) {
            return subscribe(eventType, listener);
        }

        @Override
        public void publish(final TurboismEvent event) {
            dispatch(event);
        }

        void dispatch(final Object event) {
            final List<Consumer<Object>> listeners = subscribedTypes.get(event.getClass());
            if (listeners != null) {
                for (final Consumer<Object> listener : listeners) {
                    listener.accept(event);
                }
            }
        }
    }

    private static final class TestUiScheduler implements dev.turboism.sdk.ui.UiScheduler {
        boolean fenced;
        boolean deferTeardown;
        boolean queueOpens;
        int teardowns;
        final List<Runnable> opens = new java.util.concurrent.CopyOnWriteArrayList<>();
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

    private static ModelEntityIndex entityIndex(final CommandPalettePlugin plugin) throws Exception {
        final var field = CommandPalettePlugin.class.getDeclaredField("entityIndex");
        field.setAccessible(true);
        return (ModelEntityIndex) field.get(plugin);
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
    void shortcutChangeNotificationRefreshesOpenPaletteAndUnsubscribesOnDisable() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var context = new StubPluginContext();
        context.scheduler.queueOpens = true;
        final var plugin = new CommandPalettePlugin();
        plugin.init(context);
        plugin.enable();
        try {
            assertEquals(1, context.shortcutListeners.size(), "enable must subscribe to shortcut changes");
            context.actions.get(0).handler().accept(new ActionRegistry.ActionContext() {});
            assertFalse(context.scheduler.opens.isEmpty(), "open action must schedule UI work");
            onEdt(() -> {
                while (!context.scheduler.opens.isEmpty()) {
                    context.scheduler.opens.remove(0).run();
                }
                final CommandPaletteDialog dialog;
                try {
                    dialog = (CommandPaletteDialog) palette(plugin);
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
                assertTrue(dialog != null && dialog.isShowing());
                assertEquals("Ctrl+R", dialog.selectedEntry().shortcut());

                context.shortcutSnapshot.set(new dev.turboism.sdk.action.ActionCatalogService.ShortcutSnapshot(
                        java.util.Map.of(
                                dev.turboism.sdk.action.ActionCatalogService.ShortcutSnapshot.actionKey(
                                        "dev.turboism.plugin.other", "other.run"),
                                new dev.turboism.sdk.action.ActionCatalogService.ShortcutInfo(
                                        java.util.Optional.of("Ctrl+Shift+M"),
                                        false,
                                        java.util.Optional.of("plugin:dev.turboism.plugin.other/other.run"))),
                        java.util.Map.of()));
                context.shortcutListeners.forEach(Runnable::run);
                assertFalse(context.scheduler.opens.isEmpty(), "shortcut change must schedule UI refresh");
                while (!context.scheduler.opens.isEmpty()) {
                    context.scheduler.opens.remove(0).run();
                }
                assertEquals("Ctrl+Shift+M", dialog.selectedEntry().shortcut());
            });

            plugin.disable();
            assertEquals(0, context.shortcutListeners.size(), "disable must unsubscribe shortcut listener");
        } finally {
            plugin.shutdown();
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
        }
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
}

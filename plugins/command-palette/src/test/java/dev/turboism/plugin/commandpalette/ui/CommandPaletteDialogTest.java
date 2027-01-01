package dev.turboism.plugin.commandpalette.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.plugin.commandpalette.domain.PinnedCommandStore;
import dev.turboism.plugin.commandpalette.domain.RecentCommandStore;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionDescriptor;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginDescriptor;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javax.swing.DefaultListModel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CommandPaletteDialogTest {

    @Test
    void sectionedListDoesNotRenderOffscreenCellsOnLayout() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            final DefaultListModel<PaletteRow> model = new DefaultListModel<>();
            final var list = CommandPaletteDialog.createSectionedResultList(model);
            final var renderer = list.getCellRenderer();
            final AtomicInteger renders = new AtomicInteger();
            list.setCellRenderer((view, row, index, selected, focused) -> {
                renders.incrementAndGet();
                return renderer.getListCellRendererComponent(view, row, index, selected, focused);
            });
            final JScrollPane scroll = new JScrollPane(list);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setSize(new Dimension(560, 280));

            final List<CommandMatcher.Entry> entries = new ArrayList<>();
            for (int index = 0; index < 300; index++) {
                entries.add(CommandMatcher.Entry.action("test.plugin", "command." + index, "Command " + index));
            }
            for (final String query : List.of("", "c", "co", "com")) {
                model.clear();
                model.addAll(PaletteRow.buildRows(query, entries, List.of("command.1", "command.2"), "Recent", "All"));
                list.getPreferredSize();
                scroll.doLayout();
                scroll.getViewport().doLayout();
                assertTrue(list.getScrollableTracksViewportWidth());
                assertEquals(scroll.getViewport().getExtentSize().width, list.getWidth());
            }
            assertEquals(0, renders.get());
        });
    }

    @Test
    void openShowsRecentAboveAllAndEmptyStateClearQueryRestoresList() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.COPY, EditorCommand.CREATE_WARP_HANDLER, EditorCommand.UNDO),
                List.of(new ActionDescriptor("dev.turboism.plugin.other", "other.run", "Run Other", Optional.empty())),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null);
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());
        store.record("create.warp.handler").toCompletableFuture().get(5, TimeUnit.SECONDS);

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();

                assertTrue(palette.isShowing());
                assertFalse(palette.errorBanner().isVisible());
                assertInstanceOf(PaletteRow.Header.class, palette.listModel().getElementAt(0));
                assertEquals(1, palette.resultList().getSelectedIndex());
                assertEquals("create.warp.handler", palette.selectedEntry().id());
                assertTrue(palette.footerSelectionText().contains("Editor Command"));
                assertTrue(palette.footerSelectionText().contains("create.warp.handler"));

                // Non-matching query displays empty state with Clear Query button
                palette.inputField().setText("zzzz-no-match");
                assertEquals(0, palette.listModel().getSize());
                assertTrue(palette.clearQueryButton().isVisible());
                assertTrue(palette.clearInputButton().isVisible());

                // Clicking Clear Query restores categorized list
                palette.clearQueryButton().doClick();
                assertEquals("", palette.inputField().getText());
                assertTrue(palette.listModel().getSize() > 0);
                assertEquals(1, palette.resultList().getSelectedIndex());
                assertFalse(palette.clearInputButton().isVisible());

                // Escape clears non-empty query without closing; second Escape closes
                palette.inputField().setText("copy");
                palette.inputField().getActionMap().get("escape").actionPerformed(new ActionEvent(this, 0, "escape"));
                assertEquals("", palette.inputField().getText());
                assertTrue(palette.isShowing());

                palette.inputField().getActionMap().get("escape").actionPerformed(new ActionEvent(this, 0, "escape"));
                assertFalse(palette.isShowing());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void failedCommandReopensWithInlineErrorBannerAndPartialEffectWarning() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.CREATE_WARP_HANDLER, EditorCommand.UNDO),
                List.of(),
                cmd -> cmd == EditorCommand.CREATE_WARP_HANDLER
                        ? new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, cmd.id())
                        : new EditorCommandResult(EditorCommandResult.Status.FAILED, cmd.id()),
                null);
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("create.warp.handler");
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing(), "palette should reopen on INVALID_STATE failure");
                assertTrue(palette.errorBanner().isVisible());
                assertTrue(palette.errorMessage().contains("editor state"));
                assertTrue(store.snapshot().isEmpty(), "failed command must not be added to recent history");

                // Dismiss hides banner
                palette.dismissErrorButton().doClick();
                assertFalse(palette.errorBanner().isVisible());

                // Trigger FAILED status and verify partial-changes warning
                palette.inputField().setText("undo");
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing(), "palette should reopen on FAILED status");
                assertTrue(palette.errorBanner().isVisible());
                assertTrue(
                        palette.errorMessage().toLowerCase().contains("partial"),
                        "FAILED error banner must warn that partial changes may have occurred");
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void actionExceptionShowsInlineErrorAndExecutedCommandRecordsHistory() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.COPY),
                List.of(new ActionDescriptor(
                        "dev.turboism.plugin.other", "other.boom", "Boom Action", Optional.empty())),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                new RuntimeException("boom failure"));
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("other.boom");
                assertTrue(palette.footerSelectionText().contains("Plugin Action"));
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing());
                assertTrue(palette.errorBanner().isVisible());
                assertTrue(palette.errorMessage().contains("boom failure"));

                // Executing a succeeding command closes palette and records recent history
                palette.inputField().setText("copy");
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(holder[0].isShowing());
                assertEquals(List.of("copy"), store.snapshot());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void internalWidgetActionsAreExcludedAndRejectedInvocationDoesNotPolluteRecentStore() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.COPY),
                List.of(
                        new ActionDescriptor(
                                "dev.turboism.plugin.rotation-chain-ik-fk",
                                "ik.bend.auto",
                                "Toggle Auto Bend",
                                Optional.empty(),
                                ActionScope.INTERNAL_WIDGET),
                        new ActionDescriptor(
                                "dev.turboism.plugin.other",
                                "other.refused",
                                "Refused Action",
                                Optional.empty(),
                                ActionScope.GLOBAL_COMMAND)),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                new IllegalArgumentException("Action is an internal panel widget callback"));
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("Toggle Auto Bend");
                assertEquals(0, palette.listModel().getSize());

                palette.inputField().setText("other.refused");
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(holder[0].isShowing());
                assertTrue(holder[0].errorBanner().isVisible());
                assertTrue(holder[0].errorMessage().contains("internal panel widget callback"));
                assertTrue(store.snapshot().isEmpty());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void shellActionsShowCoreShellSourceShortcutBadgeAndAltPPinToggle() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.COPY),
                List.of(
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.settings.open", "Settings", Optional.of("Ctrl+Alt+S")),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.core.keybindings.open",
                                "Keybindings",
                                Optional.of("Ctrl+Shift+K")),
                        new ActionDescriptor("turboism.core", "settings.safe-mode", "Safe Mode", Optional.empty())),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null);
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        recentStore.record("turboism.core.settings.open").toCompletableFuture().get(5, TimeUnit.SECONDS);
        recentStore.record("copy").toCompletableFuture().get(5, TimeUnit.SECONDS);
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();

                assertTrue(palette.footerHintsText().contains("Alt+P"));

                // Search for Core Shell Settings action
                palette.inputField().setText("settings");
                assertEquals(
                        "turboism.core.settings.open", palette.selectedEntry().id());
                assertEquals("Ctrl+Alt+S", palette.selectedEntry().shortcut());
                assertTrue(palette.footerSelectionText().contains("Core Shell"));
                assertTrue(palette.footerSelectionText().contains("turboism.core.settings.open"));

                // Verify shortcut badge is rendered on the row
                final var rendererComponent = palette.resultList()
                        .getCellRenderer()
                        .getListCellRendererComponent(
                                palette.resultList(), palette.listModel().getElementAt(0), 0, true, false);
                final var matchRenderer = assertInstanceOf(PaletteMatchRenderer.class, rendererComponent);
                assertTrue(matchRenderer.isShortcutBadgeVisible());
                assertEquals("Ctrl+Alt+S", matchRenderer.renderedShortcutText());
                assertFalse(matchRenderer.isPinIndicatorVisible());

                // Trigger Alt+P (togglePin) to pin Settings
                palette.inputField()
                        .getActionMap()
                        .get("togglePin")
                        .actionPerformed(new ActionEvent(this, 0, "togglePin"));
                assertTrue(pinnedStore.isPinned("turboism.core.settings.open"));

                // Clear query: Pinned section appears first with Settings, Recent contains only copy
                palette.clearQuery();
                assertEquals(
                        "Pinned",
                        assertInstanceOf(
                                        PaletteRow.Header.class,
                                        palette.listModel().getElementAt(0))
                                .title());
                assertEquals(
                        "turboism.core.settings.open",
                        assertInstanceOf(
                                        PaletteRow.Item.class,
                                        palette.listModel().getElementAt(1))
                                .match()
                                .entry()
                                .id());
                assertEquals(
                        "Recent",
                        assertInstanceOf(
                                        PaletteRow.Header.class,
                                        palette.listModel().getElementAt(2))
                                .title());
                assertEquals(
                        "copy",
                        assertInstanceOf(
                                        PaletteRow.Item.class,
                                        palette.listModel().getElementAt(3))
                                .match()
                                .entry()
                                .id());

                // Pinned row renders with pin indicator visible
                final var pinnedComponent = palette.resultList()
                        .getCellRenderer()
                        .getListCellRendererComponent(
                                palette.resultList(), palette.listModel().getElementAt(1), 1, true, false);
                assertTrue(assertInstanceOf(PaletteMatchRenderer.class, pinnedComponent)
                        .isPinIndicatorVisible());

                // Trigger Alt+P again to unpin Settings -> Pinned section disappears
                palette.inputField()
                        .getActionMap()
                        .get("togglePin")
                        .actionPerformed(new ActionEvent(this, 0, "togglePin"));
                assertFalse(pinnedStore.isPinned("turboism.core.settings.open"));
                assertEquals(
                        "Recent",
                        assertInstanceOf(
                                        PaletteRow.Header.class,
                                        palette.listModel().getElementAt(0))
                                .title());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void staleFocusEventsDoNotCloseErrorReopenUntilBannerDismissedAndRefocused() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.CREATE_WARP_HANDLER),
                List.of(),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, cmd.id()),
                null);
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();

                // Orphan focus loss before focus gain must not close a freshly opened palette
                palette.dialog().dispatchEvent(new WindowEvent(palette.dialog(), WindowEvent.WINDOW_LOST_FOCUS));
                assertTrue(palette.isShowing(), "orphan focus loss before focus gain must not close palette");

                // Trigger a failing command so the palette reopens with the inline error banner
                palette.inputField().setText("create.warp.handler");
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing(), "palette should reopen on failure");
                assertTrue(palette.errorBanner().isVisible(), "inline error banner should be visible");

                // Stale focus gained + lost events while error banner is visible must not close palette
                palette.dialog().dispatchEvent(new WindowEvent(palette.dialog(), WindowEvent.WINDOW_GAINED_FOCUS));
                palette.dialog().dispatchEvent(new WindowEvent(palette.dialog(), WindowEvent.WINDOW_LOST_FOCUS));
                assertTrue(
                        palette.isShowing(), "stale focus events while error banner is visible must not close palette");
                assertTrue(palette.errorBanner().isVisible());

                // Dismissing the error banner re-enables focus-loss closing once focused
                palette.dismissErrorButton().doClick();
                assertFalse(palette.errorBanner().isVisible());
                palette.dialog().dispatchEvent(new WindowEvent(palette.dialog(), WindowEvent.WINDOW_GAINED_FOCUS));
                palette.dialog().dispatchEvent(new WindowEvent(palette.dialog(), WindowEvent.WINDOW_LOST_FOCUS));
                assertFalse(
                        palette.isShowing(),
                        "palette should close on focus loss after dismissing banner and gaining focus");
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void recentProjectSearchPinOpenAndFailureInlineBanner() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final List<RecentFileId> opened = new ArrayList<>();
        final List<RecentFileSummary> recentFiles = List.of(
                new RecentFileSummary(
                        new RecentFileId("1"),
                        "Haru.cmo3",
                        Optional.empty(),
                        Optional.of("/workspace/models/Haru.cmo3")),
                new RecentFileSummary(
                        new RecentFileId("2"),
                        "Missing.can3",
                        Optional.empty(),
                        Optional.of("/workspace/anim/Missing.can3")));
        final RecentFileService recentFileService = new RecentFileService() {
            @Override
            public List<RecentFileSummary> list() {
                return recentFiles;
            }

            @Override
            public boolean open(final RecentFileId id) {
                opened.add(id);
                return "1".equals(id.value());
            }
        };
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.COPY),
                List.of(),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null,
                recentFileService);
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();

                // Fuzzy search by path fragment matches Haru.cmo3
                palette.inputField().setText("models/haru");
                assertEquals(
                        CommandMatcher.Kind.PROJECT, palette.selectedEntry().kind());
                assertEquals("project:1", palette.selectedEntry().id());
                assertTrue(palette.footerSelectionText().contains("Recent Model"));
                assertTrue(palette.footerSelectionText().contains("/workspace/models/Haru.cmo3"));

                // Alt+P pins the project entry
                palette.inputField()
                        .getActionMap()
                        .get("togglePin")
                        .actionPerformed(new ActionEvent(this, 0, "togglePin"));
                assertTrue(pinnedStore.isPinned("project:1"));

                // Clearing query displays Pinned section with the pinned project
                palette.clearQuery();
                assertEquals(
                        "Pinned",
                        assertInstanceOf(
                                        PaletteRow.Header.class,
                                        palette.listModel().getElementAt(0))
                                .title());
                assertEquals(
                        "project:1",
                        assertInstanceOf(
                                        PaletteRow.Item.class,
                                        palette.listModel().getElementAt(1))
                                .match()
                                .entry()
                                .id());

                // Search for failing animation project
                palette.inputField().setText("Missing.can3");
                assertTrue(palette.footerSelectionText().contains("Recent Animation"));
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing(), "palette should reopen when RecentFileService.open returns false");
                assertTrue(palette.errorBanner().isVisible());
                assertTrue(palette.errorMessage().contains("Missing.can3"));
                assertTrue(recentStore.snapshot().isEmpty(), "failed open must not be recorded in recent history");

                // Open succeeding model project -> closes palette and records recent history
                palette.inputField().setText("Haru.cmo3");
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(holder[0].isShowing());
                assertEquals(List.of(new RecentFileId("2"), new RecentFileId("1")), opened);
                assertEquals(List.of("project:1"), recentStore.snapshot());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void refreshFromShortcutsUpdatesBadgesPreservingQueryAndSelection() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.SAVE, EditorCommand.UNDO),
                List.of(new ActionDescriptor(
                        "dev.turboism.plugin.other", "other.run", "Run Other", Optional.of("Ctrl+R"))),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null);
        context.shortcutSnapshot.set(new ActionCatalogService.ShortcutSnapshot(
                java.util.Map.of(
                        ActionCatalogService.ShortcutSnapshot.actionKey("dev.turboism.plugin.other", "other.run"),
                        new ActionCatalogService.ShortcutInfo(
                                Optional.of("Ctrl+R"),
                                false,
                                Optional.of("plugin:dev.turboism.plugin.other/other.run"))),
                java.util.Map.of(
                        EditorCommand.SAVE,
                        new ActionCatalogService.ShortcutInfo(
                                Optional.of("Ctrl+S"), false, Optional.of("native:menu/file-save")))));
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();
                palette.inputField().setText("run");
                assertEquals("other.run", palette.selectedEntry().id());
                assertEquals("Ctrl+R", palette.selectedEntry().shortcut());

                context.shortcutSnapshot.set(new ActionCatalogService.ShortcutSnapshot(
                        java.util.Map.of(
                                ActionCatalogService.ShortcutSnapshot.actionKey(
                                        "dev.turboism.plugin.other", "other.run"),
                                new ActionCatalogService.ShortcutInfo(
                                        Optional.of("Ctrl+Alt+9"),
                                        false,
                                        Optional.of("plugin:dev.turboism.plugin.other/other.run"))),
                        java.util.Map.of()));
                palette.refreshFromShortcuts();

                assertEquals("run", palette.inputField().getText());
                assertEquals("other.run", palette.selectedEntry().id());
                assertEquals("Ctrl+Alt+9", palette.selectedEntry().shortcut());
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void altKAndContextMenuOpenKeybindingsForCommandsAndActionsButNotProjects() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecentFileService recentFiles = new RecentFileService() {
            @Override
            public List<RecentFileSummary> list() {
                return List.of(new RecentFileSummary(
                        new RecentFileId("1"), "Haru.cmo3", Optional.empty(), Optional.of("/workspace/Haru.cmo3")));
            }

            @Override
            public boolean open(final RecentFileId id) {
                return true;
            }
        };
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.SAVE),
                List.of(new ActionDescriptor(
                        "dev.turboism.plugin.other", "other.run", "Run Other", Optional.of("Ctrl+R"))),
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null,
                recentFiles);
        context.shortcutSnapshot.set(new ActionCatalogService.ShortcutSnapshot(
                java.util.Map.of(
                        ActionCatalogService.ShortcutSnapshot.actionKey("dev.turboism.plugin.other", "other.run"),
                        new ActionCatalogService.ShortcutInfo(
                                Optional.of("Ctrl+R"),
                                false,
                                Optional.of("plugin:dev.turboism.plugin.other/other.run"))),
                java.util.Map.of(
                        EditorCommand.SAVE,
                        new ActionCatalogService.ShortcutInfo(
                                Optional.of("Ctrl+S"), false, Optional.of("native:menu/file-save")))));
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();

                // Project row: Alt+K is a no-op and palette remains open
                palette.inputField().setText("Haru.cmo3");
                assertEquals(
                        CommandMatcher.Kind.PROJECT, palette.selectedEntry().kind());
                assertFalse(palette.configureShortcutSelection());
                assertTrue(palette.isShowing());
                assertTrue(context.openedKeybindings.isEmpty());

                // Command row: Alt+K action closes palette and opens Keybindings with exact native row id
                palette.inputField().setText("save");
                assertEquals(
                        CommandMatcher.Kind.COMMAND, palette.selectedEntry().kind());
                palette.inputField()
                        .getActionMap()
                        .get("configureShortcut")
                        .actionPerformed(new ActionEvent(this, 0, "configureShortcut"));
                assertFalse(palette.isShowing());
                assertEquals(List.of("native:menu/file-save|Save"), context.openedKeybindings);

                // Action row: context menu item triggers openKeybindings with plugin row id
                palette.show();
                palette.inputField().setText("Run Other");
                assertEquals(CommandMatcher.Kind.ACTION, palette.selectedEntry().kind());
                palette.configureShortcutMenuItemForTest().setEnabled(true);
                palette.configureShortcutMenuItemForTest().doClick();
                assertFalse(palette.isShowing());
                assertEquals(
                        List.of("native:menu/file-save|Save", "plugin:dev.turboism.plugin.other/other.run|Run Other"),
                        context.openedKeybindings);
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void queryTypingEmitsSingleListDataEventAndHandlesThousandsOfEntriesOnEdt() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final List<ActionDescriptor> actions = new ArrayList<>(3_000);
        for (int i = 0; i < 3_000; i++) {
            actions.add(new ActionDescriptor(
                    "bench.plugin", "bench.action." + i, "Mesh Layer Part " + i, Optional.empty()));
        }
        final TestContext context = new TestContext(
                storage,
                Set.of(EditorCommand.COPY),
                actions,
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null);
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, () -> "Search commands, Enter to run");
                holder[0] = palette;
                palette.show();

                final int[] eventCount = {0};
                palette.listModel().addListDataListener(new javax.swing.event.ListDataListener() {
                    @Override
                    public void intervalAdded(final javax.swing.event.ListDataEvent e) {
                        eventCount[0]++;
                    }

                    @Override
                    public void intervalRemoved(final javax.swing.event.ListDataEvent e) {
                        eventCount[0]++;
                    }

                    @Override
                    public void contentsChanged(final javax.swing.event.ListDataEvent e) {
                        eventCount[0]++;
                    }
                });

                // Simulate single keystrokes (insert/backspace) and verify each triggers exactly 1 ListDataEvent
                // (not 2 from DefaultListModel.clear() + addAll()).
                final javax.swing.text.Document doc = palette.inputField().getDocument();
                try {
                    for (final char ch : new char[] {'m', 'e', 's', 'h', ' ', '1', '2', '3', '4'}) {
                        eventCount[0] = 0;
                        doc.insertString(doc.getLength(), String.valueOf(ch), null);
                        assertEquals(
                                1,
                                eventCount[0],
                                "Expected exactly 1 ListDataEvent when typing '" + ch + "', got " + eventCount[0]);
                    }
                    assertEquals("bench.action.1234", palette.selectedEntry().id());

                    // Backspace single character
                    eventCount[0] = 0;
                    doc.remove(doc.getLength() - 1, 1);
                    assertEquals(1, eventCount[0], "Expected exactly 1 ListDataEvent on backspace");

                    // Clear all text at once
                    eventCount[0] = 0;
                    doc.remove(0, doc.getLength());
                    assertEquals(1, eventCount[0], "Expected exactly 1 ListDataEvent on clearing query");

                    // Insert non-matching query
                    eventCount[0] = 0;
                    doc.insertString(0, "zzznomatch", null);
                    assertEquals(1, eventCount[0], "Expected exactly 1 ListDataEvent on zero-match query");
                } catch (javax.swing.text.BadLocationException e) {
                    throw new AssertionError(e);
                }
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void onQueryChangedCoalescesRelayoutAndSkipsRedundantPackWhenHeightUnchanged() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final List<ActionDescriptor> actions = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            actions.add(new ActionDescriptor(
                    "dev.turboism.plugin.other", "other.item." + i, "Item Alpha " + i, Optional.empty()));
        }
        final TestContext context = new TestContext(
                storage,
                Set.of(),
                actions,
                cmd -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, cmd.id()),
                null);
        final RecentCommandStore store = new RecentCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        final AtomicInteger relayoutCount = new AtomicInteger();
        final AtomicReference<java.util.concurrent.CountDownLatch> nextRelayout = new AtomicReference<>();
        try {
            final java.util.concurrent.CountDownLatch firstBatchRelayout = new java.util.concurrent.CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, store, () -> "Search commands, Enter to run");
                holder[0] = palette;
                // Isolate this relayout-coalescing test from spurious X11 focus-loss events between EDT turns;
                // focus-loss closing is verified separately.
                for (final var listener : palette.dialog().getWindowFocusListeners()) {
                    palette.dialog().removeWindowFocusListener(listener);
                }
                palette.show();
                final int packsAfterShow = palette.packCountForTest();
                assertEquals(1, packsAfterShow, "initial show() should pack exactly once");

                nextRelayout.set(firstBatchRelayout);
                palette.onRelayoutForTest(() -> {
                    relayoutCount.incrementAndGet();
                    final java.util.concurrent.CountDownLatch latch = nextRelayout.get();
                    if (latch != null) {
                        latch.countDown();
                    }
                });

                // Multiple queries in the same EDT turn that keep visible rows capped at MAX_VISIBLE_ROWS.
                palette.inputField().setText("I");
                palette.inputField().setText("It");
                palette.inputField().setText("Item");
                palette.inputField().setText("Item Alpha");
                assertEquals(0, relayoutCount.get(), "relayout must be coalesced off-turn");
                assertEquals(packsAfterShow, palette.packCountForTest(), "relayout must be coalesced off-turn");
            });
            // Await the single coalesced invokeLater relayout via event-driven latch, then drain EDT.
            assertTrue(firstBatchRelayout.await(5, TimeUnit.SECONDS), "first coalesced relayout should complete");
            SwingUtilities.invokeAndWait(() -> {});

            final java.util.concurrent.CountDownLatch secondBatchRelayout = new java.util.concurrent.CountDownLatch(1);
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing(), "palette should remain showing during relayout coalescing test");
                assertEquals(1, relayoutCount.get(), "four edits in one EDT turn must coalesce into one relayout");
                assertEquals(
                        1,
                        palette.packCountForTest(),
                        "unchanged height (capped at MAX_VISIBLE_ROWS) must skip redundant dialog.pack()");

                nextRelayout.set(secondBatchRelayout);
                // Narrowing to 1 match changes height and triggers a single coalesced pack().
                palette.inputField().setText("Item Alpha 1");
                palette.inputField().setText("Item Alpha 19");
                assertEquals(1, relayoutCount.get(), "height-changing relayout must also coalesce off-turn");
                assertEquals(1, palette.packCountForTest(), "height-changing pack must not run synchronously");
            });
            assertTrue(secondBatchRelayout.await(5, TimeUnit.SECONDS), "second coalesced relayout should complete");
            SwingUtilities.invokeAndWait(() -> {});
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(2, relayoutCount.get(), "two height-changing edits in one EDT turn must coalesce");
                assertEquals(
                        2,
                        holder[0].packCountForTest(),
                        "multiple height-changing edits in one EDT turn must coalesce into one pack()");
            });
        } finally {
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void asyncEntityRefreshUpdatesOpenDialogAndPreservesTypedEntityQuery() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final java.util.concurrent.CountDownLatch scanStarted = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseScan = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.ExecutorService worker =
                java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "palette-async-entity"));

        final dev.turboism.sdk.cubism.service.query.HierarchyNode root =
                new dev.turboism.sdk.cubism.service.query.HierarchyNode(
                        new dev.turboism.sdk.cubism.id.ModelObjectId("ModelRoot"),
                        "Model",
                        dev.turboism.sdk.cubism.service.query.HierarchyNode.Kind.MODEL,
                        Optional.empty(),
                        List.of());
        final dev.turboism.sdk.cubism.service.query.HierarchyNode hair =
                new dev.turboism.sdk.cubism.service.query.HierarchyNode(
                        new dev.turboism.sdk.cubism.id.ModelObjectId("ArtMeshHair"),
                        "Hair Front",
                        dev.turboism.sdk.cubism.service.query.HierarchyNode.Kind.ART_MESH,
                        Optional.of(root.id()),
                        List.of());
        final dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService hierarchyService =
                new dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService() {
                    @Override
                    public Optional<dev.turboism.sdk.cubism.service.query.ModelHierarchy> currentHierarchy() {
                        assertFalse(SwingUtilities.isEventDispatchThread(), "model scan must not run on Swing EDT");
                        scanStarted.countDown();
                        try {
                            assertTrue(releaseScan.await(5, TimeUnit.SECONDS));
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(interrupted);
                        }
                        return Optional.of(
                                new dev.turboism.sdk.cubism.service.query.ModelHierarchy(root, List.of(root, hair)));
                    }

                    @Override
                    public List<dev.turboism.sdk.cubism.service.query.HierarchyNode> childrenOf(
                            final dev.turboism.sdk.cubism.id.ModelObjectId id) {
                        return List.of();
                    }

                    @Override
                    public Optional<dev.turboism.sdk.cubism.service.query.HierarchyNode> findNode(
                            final dev.turboism.sdk.cubism.id.ModelObjectId id) {
                        return Optional.empty();
                    }
                };
        final dev.turboism.sdk.task.PluginTaskScheduler taskScheduler =
                new dev.turboism.sdk.task.PluginTaskScheduler() {
                    @Override
                    public dev.turboism.sdk.task.TaskSubmission submit(
                            final dev.turboism.sdk.task.PluginTaskRequest request) {
                        final CompletableFuture<dev.turboism.sdk.task.TaskOutcome> completion =
                                new CompletableFuture<>();
                        worker.submit(() -> {
                            try {
                                request.action().run(new dev.turboism.sdk.plugin.CancellationToken() {
                                    @Override
                                    public boolean isCancellationRequested() {
                                        return false;
                                    }

                                    @Override
                                    public void checkCanceled() {}
                                });
                                final dev.turboism.sdk.task.TaskRunOutcome runOutcome =
                                        new dev.turboism.sdk.task.TaskRunOutcome(
                                                1,
                                                dev.turboism.sdk.task.TaskRunOutcomeStatus.SUCCEEDED,
                                                Optional.empty());
                                completion.complete(new dev.turboism.sdk.task.TaskOutcome(
                                        request.id(),
                                        dev.turboism.sdk.task.TaskOutcomeStatus.SUCCEEDED,
                                        1,
                                        Optional.of(runOutcome),
                                        Optional.empty()));
                            } catch (Exception failure) {
                                final dev.turboism.sdk.task.TaskFailure detail = new dev.turboism.sdk.task.TaskFailure(
                                        "TEST_FAILURE", String.valueOf(failure.getMessage()));
                                final dev.turboism.sdk.task.TaskRunOutcome runOutcome =
                                        new dev.turboism.sdk.task.TaskRunOutcome(
                                                1,
                                                dev.turboism.sdk.task.TaskRunOutcomeStatus.FAILED,
                                                Optional.of(detail));
                                completion.complete(new dev.turboism.sdk.task.TaskOutcome(
                                        request.id(),
                                        dev.turboism.sdk.task.TaskOutcomeStatus.FAILED,
                                        1,
                                        Optional.of(runOutcome),
                                        Optional.of(detail)));
                            }
                        });
                        final dev.turboism.sdk.task.TaskHandle handle = new dev.turboism.sdk.task.TaskHandle() {
                            @Override
                            public dev.turboism.sdk.task.TaskId id() {
                                return request.id();
                            }

                            @Override
                            public dev.turboism.sdk.task.TaskProgress progress() {
                                return new dev.turboism.sdk.task.TaskProgress(0, Optional.empty());
                            }

                            @Override
                            public boolean cancel() {
                                return false;
                            }

                            @Override
                            public java.util.concurrent.CompletionStage<dev.turboism.sdk.task.TaskOutcome>
                                    completion() {
                                return completion;
                            }

                            @Override
                            public void close() {}
                        };
                        return new dev.turboism.sdk.task.TaskSubmission(
                                dev.turboism.sdk.task.TaskSubmissionStatus.ACCEPTED, handle, Optional.empty());
                    }

                    @Override
                    @Deprecated
                    public dev.turboism.sdk.task.TaskSubmission scheduleWithFixedDelay(
                            final dev.turboism.sdk.task.FixedDelayTaskRequest request) {
                        throw new UnsupportedOperationException("Periodic polling must not be used");
                    }
                };
        final dev.turboism.sdk.ui.UiScheduler swingUiScheduler = new dev.turboism.sdk.ui.UiScheduler() {
            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable task) {
                if (SwingUtilities.isEventDispatchThread()) {
                    task.run();
                } else {
                    SwingUtilities.invokeLater(task);
                }
                return () -> {};
            }

            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                    final Runnable task, final java.time.Duration delay) {
                throw new UnsupportedOperationException("Delayed UI scheduling must not be used");
            }
        };

        final FakePluginContext context =
                new FakePluginContext(
                        FakePluginContext.builder().tasks(taskScheduler).uiScheduler(swingUiScheduler)) {
                    @Override
                    public PluginServiceDirectory services() {
                        return PluginServices.builder()
                                .supply(
                                        dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService.class,
                                        () -> hierarchyService)
                                .fallback(PluginServices.of(this))
                                .build();
                    }
                };
        final dev.turboism.plugin.commandpalette.domain.ModelEntityIndex entityIndex =
                new dev.turboism.plugin.commandpalette.domain.ModelEntityIndex();
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final RecentCommandStore recentStore = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinnedStore = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = new CommandPaletteDialog(
                        context, recentStore, pinnedStore, entityIndex, () -> "Search commands, or type @");
                holder[0] = palette;
                // show() returns immediately without blocking on hierarchyService.
                palette.show();
                assertTrue(palette.isShowing());
                palette.inputField().setText("@mesh hair");
                assertEquals(0, palette.listModel().getSize());
            });

            assertTrue(scanStarted.await(5, TimeUnit.SECONDS), "async scan should start on worker thread");
            releaseScan.countDown();

            // Wait for worker completion and EDT UI update.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            boolean updated = false;
            while (System.nanoTime() < deadline && !updated) {
                final boolean[] ready = new boolean[1];
                SwingUtilities.invokeAndWait(() -> {
                    ready[0] = holder[0].listModel().getSize() == 1
                            && "@mesh hair".equals(holder[0].inputField().getText())
                            && holder[0].selectedEntry() != null
                            && "Hair Front".equals(holder[0].selectedEntry().name());
                });
                if (ready[0]) {
                    updated = true;
                } else {
                    Thread.onSpinWait();
                }
            }
            assertTrue(updated, "async refresh must preserve '@mesh hair' query and populate matched entity");
        } finally {
            worker.shutdownNow();
            if (holder[0] != null) {
                SwingUtilities.invokeAndWait(holder[0]::dispose);
            }
        }
    }

    @Test
    void commandPaletteSourcesContainNoTimerOrPollingPrimitives() throws Exception {
        final java.nio.file.Path mainSrc = java.nio.file.Path.of("src/main/java/dev/turboism/plugin/commandpalette");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(mainSrc)) {
            final List<java.nio.file.Path> javaFiles =
                    files.filter(path -> path.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty(), "expected command-palette Java sources under " + mainSrc);
            for (final java.nio.file.Path file : javaFiles) {
                final String source = java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8);
                final String rel = mainSrc.relativize(file).toString();
                assertFalse(source.contains("javax.swing.Timer"), rel + " must not use javax.swing.Timer");
                assertFalse(source.contains("java.util.Timer"), rel + " must not use java.util.Timer");
                assertFalse(
                        source.contains("ScheduledExecutorService"), rel + " must not use ScheduledExecutorService");
                assertFalse(source.contains("scheduleWithFixedDelay"), rel + " must not use scheduleWithFixedDelay");
            }
        }
    }

    private static final class TestContext extends FakePluginContext {
        private final PluginStorage storage;
        private final EditorCommandService commandService;
        private final ActionCatalogService actionService;
        private final RecentFileService recentFileService;
        private final DisposableScope scope = new DisposableScope();
        final AtomicReference<ActionCatalogService.ShortcutSnapshot> shortcutSnapshot =
                new AtomicReference<>(ActionCatalogService.ShortcutSnapshot.EMPTY);
        final List<String> openedKeybindings = new ArrayList<>();

        TestContext(
                final PluginStorage storage,
                final Set<EditorCommand> commands,
                final List<ActionDescriptor> actions,
                final Function<EditorCommand, EditorCommandResult> executor,
                final RuntimeException actionFailure) {
            this(storage, commands, actions, executor, actionFailure, RecentFileService.unavailable());
        }

        TestContext(
                final PluginStorage storage,
                final Set<EditorCommand> commands,
                final List<ActionDescriptor> actions,
                final Function<EditorCommand, EditorCommandResult> executor,
                final RuntimeException actionFailure,
                final RecentFileService recentFileService) {
            super(FakePluginContext.builder());
            this.storage = storage;
            this.recentFileService = recentFileService;
            this.commandService = new EditorCommandService() {
                @Override
                public Set<EditorCommand> available() {
                    return new LinkedHashSet<>(commands);
                }

                @Override
                public EditorCommandResult execute(final EditorCommand command) {
                    return executor.apply(command);
                }

                @Override
                public EditorCommandResult execute(final EditorFileCommandRequest request) {
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                }

                @Override
                public EditorCommandResult execute(final EditorParameterizedRequest request) {
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                }
            };
            this.actionService = new ActionCatalogService() {
                @Override
                public List<ActionDescriptor> actions() {
                    return actions;
                }

                @Override
                public void invoke(final String pluginId, final String actionId) {
                    if (actionFailure != null) {
                        throw actionFailure;
                    }
                }

                @Override
                public ShortcutSnapshot shortcuts() {
                    return shortcutSnapshot.get();
                }

                @Override
                public boolean openKeybindings(final String keybindingRowId, final String fallbackQuery) {
                    openedKeybindings.add(keybindingRowId + "|" + fallbackQuery);
                    return true;
                }
            };
        }

        @Override
        public PluginDescriptor descriptor() {
            return FakePluginDescriptor.testDescriptor("dev.turboism.plugin.command-palette");
        }

        @Override
        public PluginStorage storage() {
            return storage;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public PluginServiceDirectory services() {
            return PluginServices.builder()
                    .supply(EditorCommandService.class, () -> commandService)
                    .supply(ActionCatalogService.class, () -> actionService)
                    .supply(RecentFileService.class, () -> recentFileService)
                    .fallback(PluginServices.of(this))
                    .build();
        }
    }
}

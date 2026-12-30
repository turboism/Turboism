package dev.turboism.plugin.commandpalette.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.commandpalette.domain.CommandMatcher;
import dev.turboism.plugin.commandpalette.domain.PinnedCommandStore;
import dev.turboism.plugin.commandpalette.domain.RecentCommandStore;
import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionDescriptor;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceInfo;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginDescriptor;
import dev.turboism.test.storage.InMemoryPluginStorage;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CommandPaletteWorkspaceTest {

    private static final WorkspaceInfo MODELING = new WorkspaceInfo(new WorkspaceId("modeling"), "Modeling");
    private static final WorkspaceInfo ANIMATION = new WorkspaceInfo(new WorkspaceId("animation"), "Animation");
    private static final WorkspaceInfo PHYSICS = new WorkspaceInfo(new WorkspaceId("physics"), "Physics");

    @Test
    void asyncWorkspaceRefreshPopulatesEntriesFuzzyMatchesAndShowsActiveBadge() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final CompletableFuture<WorkspaceStatus> pendingStatus = new CompletableFuture<>();
        final WorkspaceStatus readyStatus = new WorkspaceStatus(
                WorkspaceStatus.Availability.AVAILABLE,
                Optional.of(MODELING),
                List.of(MODELING, ANIMATION, PHYSICS),
                Optional.empty());
        final StubWorkspaceService workspaceService = new StubWorkspaceService(readyStatus);
        workspaceService.nextCurrentFuture = pendingStatus;

        final WorkspaceContext context = new WorkspaceContext(storage, Set.of(EditorCommand.UNDO), workspaceService);
        final RecentCommandStore recent = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinned = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, recent, pinned, () -> "Search commands");
                holder[0] = palette;
                palette.show();
                assertTrue(palette.isShowing());
                assertFalse(palette.errorBanner().isVisible());
            });

            pendingStatus.complete(readyStatus);
            flushEdt();

            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                palette.inputField().setText("workspace:switch:modeling");
                final CommandMatcher.Entry active = palette.selectedEntry();
                assertNotNull(active);
                assertEquals(CommandMatcher.Kind.WORKSPACE, active.kind());
                assertEquals("workspace:switch:modeling", active.id());
                assertTrue(active.activeWorkspace());
                assertEquals("Active", active.shortcut());
                assertTrue(palette.footerSelectionText().contains("Active Workspace"));

                palette.inputField().setText("anim");
                final CommandMatcher.Entry animation = palette.selectedEntry();
                assertNotNull(animation);
                assertEquals("workspace:switch:animation", animation.id());
                assertFalse(animation.activeWorkspace());
                assertEquals("Workspace", animation.shortcut());
                assertTrue(palette.footerSelectionText().contains("Workspace"));

                palette.inputField().setText("Save Default Workspace");
                assertEquals("workspace:update-default", palette.selectedEntry().id());

                palette.inputField().setText("Reset Default Workspace");
                assertEquals("workspace:reset-default", palette.selectedEntry().id());
            });
        } finally {
            dispose(holder[0]);
        }
    }

    @Test
    void switchWorkspaceExecutesAsynchronouslyRecordsRecentPinsAndUpdatesActiveBadge() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final WorkspaceStatus initialStatus = new WorkspaceStatus(
                WorkspaceStatus.Availability.AVAILABLE,
                Optional.of(MODELING),
                List.of(MODELING, ANIMATION),
                Optional.empty());
        final StubWorkspaceService workspaceService = new StubWorkspaceService(initialStatus);
        final WorkspaceContext context = new WorkspaceContext(storage, Set.of(EditorCommand.UNDO), workspaceService);
        final RecentCommandStore recent = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinned = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, recent, pinned, () -> "Search commands");
                holder[0] = palette;
                palette.show();
            });
            flushEdt();

            final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                palette.inputField().setText("workspace:switch:animation");
                assertEquals(
                        "workspace:switch:animation", palette.selectedEntry().id());

                // Pin with Alt+P
                palette.inputField()
                        .getActionMap()
                        .get("togglePin")
                        .actionPerformed(new ActionEvent(this, 0, "togglePin"));
                assertTrue(pinned.isPinned("workspace:switch:animation"));

                // Execute selection
                execution.set(palette.executeSelection());
            });
            execution.get().get(5, TimeUnit.SECONDS);
            flushEdt();

            assertEquals(List.of("animation"), workspaceService.switchedIds);
            assertTrue(recent.snapshot().contains("workspace:switch:animation"));

            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertFalse(palette.isShowing());
                assertFalse(palette.errorBanner().isVisible());

                // Reopen: animation should now be active and pinned
                palette.show();
            });
            flushEdt();

            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                palette.inputField().setText("workspace:switch:animation");
                final CommandMatcher.Entry animation = palette.selectedEntry();
                assertNotNull(animation);
                assertTrue(animation.activeWorkspace());
                assertEquals("Active", animation.shortcut());
            });
        } finally {
            dispose(holder[0]);
        }
    }

    @Test
    void workspaceOperationOutcomesAndPermissionDenialShowLocalizedInlineFeedback() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final WorkspaceStatus status = new WorkspaceStatus(
                WorkspaceStatus.Availability.AVAILABLE,
                Optional.of(MODELING),
                List.of(MODELING, ANIMATION),
                Optional.empty());
        final StubWorkspaceService workspaceService = new StubWorkspaceService(status);
        final WorkspaceContext context = new WorkspaceContext(storage, Set.of(EditorCommand.UNDO), workspaceService);
        final RecentCommandStore recent = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinned = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                holder[0] = new CommandPaletteDialog(context, recent, pinned, () -> "Search commands");
            });

            for (final WorkspaceOperationResult.Outcome outcome : List.of(
                    WorkspaceOperationResult.Outcome.NO_CHANGE,
                    WorkspaceOperationResult.Outcome.NOT_FOUND,
                    WorkspaceOperationResult.Outcome.UNAVAILABLE,
                    WorkspaceOperationResult.Outcome.FAILED,
                    WorkspaceOperationResult.Outcome.VETOED)) {
                workspaceService.forcedSwitchOutcome.set(outcome);
                runPaletteQueryAndSubmit(holder[0], "workspace:switch:animation");
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(holder[0].isShowing(), "palette should reopen for outcome " + outcome);
                    assertTrue(holder[0].errorBanner().isVisible(), "banner should be visible for outcome " + outcome);
                    assertFalse(holder[0].errorMessage().isBlank());
                });
            }

            // Permission denial on updateDefault
            workspaceService.denyWrites = true;
            runPaletteQueryAndSubmit(holder[0], "workspace:update-default");
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(holder[0].isShowing());
                assertTrue(holder[0].errorBanner().isVisible());
                assertTrue(holder[0].errorMessage().toLowerCase().contains("permission"));
            });

            // Successful updateDefault and resetToDefault close cleanly without error banner
            workspaceService.denyWrites = false;
            runPaletteQueryAndSubmit(holder[0], "workspace:update-default");
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(holder[0].isShowing());
                assertFalse(holder[0].errorBanner().isVisible());
            });
            assertEquals(1, workspaceService.updateDefaultCount);

            runPaletteQueryAndSubmit(holder[0], "workspace:reset-default");
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(holder[0].isShowing());
                assertFalse(holder[0].errorBanner().isVisible());
            });
            assertEquals(1, workspaceService.resetDefaultCount);
        } finally {
            dispose(holder[0]);
        }
    }

    @Test
    void unavailableWorkspaceServiceHidesEntriesSilentlyAndKeepsCommandsWorking() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final WorkspaceContext context =
                new WorkspaceContext(storage, Set.of(EditorCommand.UNDO), WorkspaceService.unavailable());
        final RecentCommandStore recent = new RecentCommandStore(storage, context.logger());
        final PinnedCommandStore pinned = new PinnedCommandStore(storage, context.logger());

        final CommandPaletteDialog[] holder = new CommandPaletteDialog[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette =
                        new CommandPaletteDialog(context, recent, pinned, () -> "Search commands");
                holder[0] = palette;
                palette.show();
            });
            flushEdt();

            SwingUtilities.invokeAndWait(() -> {
                final CommandPaletteDialog palette = holder[0];
                assertTrue(palette.isShowing());
                assertFalse(palette.errorBanner().isVisible());

                palette.inputField().setText("workspace:");
                assertEquals(0, palette.listModel().getSize());

                palette.inputField().setText("undo");
                assertNotNull(palette.selectedEntry());
                assertEquals(EditorCommand.UNDO.id(), palette.selectedEntry().id());
            });
        } finally {
            dispose(holder[0]);
        }
    }

    private static void runPaletteQueryAndSubmit(final CommandPaletteDialog palette, final String query)
            throws Exception {
        SwingUtilities.invokeAndWait(palette::show);
        flushEdt();
        final AtomicReference<CompletableFuture<Void>> execution = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            palette.inputField().setText(query);
            execution.set(palette.executeSelection());
        });
        execution.get().get(5, TimeUnit.SECONDS);
        flushEdt();
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static void dispose(final CommandPaletteDialog dialog) throws Exception {
        if (dialog != null) {
            SwingUtilities.invokeAndWait(dialog::dispose);
        }
    }

    private static final class StubWorkspaceService implements WorkspaceService {
        private WorkspaceStatus status;
        private CompletableFuture<WorkspaceStatus> nextCurrentFuture;
        private final AtomicReference<WorkspaceOperationResult.Outcome> forcedSwitchOutcome = new AtomicReference<>();
        private boolean denyWrites;
        private final List<String> switchedIds = new ArrayList<>();
        private int updateDefaultCount;
        private int resetDefaultCount;

        StubWorkspaceService(final WorkspaceStatus initialStatus) {
            this.status = initialStatus;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public CompletionStage<WorkspaceStatus> current() {
            final CompletableFuture<WorkspaceStatus> custom = nextCurrentFuture;
            if (custom != null) {
                nextCurrentFuture = null;
                return custom;
            }
            return CompletableFuture.completedFuture(status);
        }

        @Override
        public CompletionStage<WorkspaceOperationResult> switchTo(final WorkspaceId workspaceId) {
            if (denyWrites) {
                throw new CubismPermissionException("denied");
            }
            final WorkspaceOperationResult.Outcome forced = forcedSwitchOutcome.getAndSet(null);
            if (forced != null) {
                return CompletableFuture.completedFuture(
                        new WorkspaceOperationResult(forced, status, Optional.empty()));
            }
            switchedIds.add(workspaceId.value());
            final Optional<WorkspaceInfo> target = status.available().stream()
                    .filter(info -> info.id().equals(workspaceId))
                    .findFirst();
            if (target.isEmpty()) {
                return CompletableFuture.completedFuture(new WorkspaceOperationResult(
                        WorkspaceOperationResult.Outcome.NOT_FOUND, status, Optional.empty()));
            }
            status = new WorkspaceStatus(
                    WorkspaceStatus.Availability.AVAILABLE, target, status.available(), Optional.empty());
            return CompletableFuture.completedFuture(
                    new WorkspaceOperationResult(WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()));
        }

        @Override
        public CompletionStage<WorkspaceOperationResult> updateDefault() {
            if (denyWrites) {
                throw new CubismPermissionException("denied");
            }
            updateDefaultCount++;
            return CompletableFuture.completedFuture(
                    new WorkspaceOperationResult(WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()));
        }

        @Override
        public CompletionStage<WorkspaceOperationResult> resetToDefault() {
            if (denyWrites) {
                throw new CubismPermissionException("denied");
            }
            resetDefaultCount++;
            return CompletableFuture.completedFuture(
                    new WorkspaceOperationResult(WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()));
        }
    }

    private static final class WorkspaceContext extends FakePluginContext {
        private final PluginStorage storage;
        private final EditorCommandService commands;
        private final WorkspaceService workspaceService;
        private final DisposableScope scope = new DisposableScope();

        WorkspaceContext(
                final PluginStorage storage,
                final Set<EditorCommand> availableCommands,
                final WorkspaceService workspaceService) {
            super(FakePluginContext.builder().storage(storage));
            this.storage = storage;
            this.workspaceService = workspaceService;
            this.commands = new EditorCommandService() {
                @Override
                public Set<EditorCommand> available() {
                    return availableCommands;
                }

                @Override
                public EditorCommandResult execute(final EditorCommand command) {
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.id());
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
                    .supply(EditorCommandService.class, () -> commands)
                    .supply(ActionCatalogService.class, () -> new ActionCatalogService() {
                        @Override
                        public List<ActionDescriptor> actions() {
                            return List.of();
                        }

                        @Override
                        public void invoke(final String pluginId, final String actionId) {}
                    })
                    .supply(WorkspaceService.class, () -> workspaceService)
                    .fallback(PluginServices.of(this))
                    .build();
        }
    }
}

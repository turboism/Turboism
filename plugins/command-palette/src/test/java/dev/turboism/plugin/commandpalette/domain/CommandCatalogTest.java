package dev.turboism.plugin.commandpalette.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceInfo;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceService;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginDescriptor;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Catalog composition: host commands and plugin actions merge into one row set, action
 * rows carry their owner's identity, and the palette's own action plus the shell's
 * {@code turboism.core} internals stay out of the results.
 */
class CommandCatalogTest {

    private static final String SELF = "dev.turboism.plugin.command-palette";

    @Test
    void entriesMergeCommandsAndForeignActions() {
        final StubContext context = new StubContext(
                Set.of(EditorCommand.UNDO),
                List.of(
                        new ActionDescriptor(
                                "dev.turboism.plugin.perf-stats",
                                "perf-stats.window.show",
                                "Performance",
                                Optional.empty()),
                        new ActionDescriptor(
                                "dev.turboism.plugin.ui-theme",
                                "ui-theme.manager.open",
                                "Theme Manager",
                                Optional.empty())));

        final List<CommandMatcher.Entry> entries = CommandCatalog.entries(context);

        assertEquals(3, entries.size());
        final CommandMatcher.Entry action = entries.stream()
                .filter(entry -> entry.kind() == CommandMatcher.Kind.ACTION)
                .findFirst()
                .orElseThrow();
        assertEquals("dev.turboism.plugin.perf-stats", action.pluginId());
        assertEquals("perf-stats.window.show", action.id());
        assertEquals("Performance", action.name());
        assertTrue(entries.stream()
                .anyMatch(
                        entry -> entry.kind() == CommandMatcher.Kind.COMMAND && entry.command() == EditorCommand.UNDO));
    }

    @Test
    void actionsExcludeSelfAndShellRegistrations() {
        final StubContext context = new StubContext(
                Set.of(),
                List.of(
                        new ActionDescriptor(SELF, "command-palette.open", "Command Palette", Optional.empty()),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.plugins.disable.x", "Disable X", Optional.empty()),
                        new ActionDescriptor("dev.turboism.plugin.other", "other.go", "Go", Optional.empty())));

        final List<CommandMatcher.Entry> entries = CommandCatalog.actions(context);

        assertEquals(1, entries.size());
        assertEquals("other.go", entries.get(0).id());
        assertEquals("dev.turboism.plugin.other", entries.get(0).pluginId());
    }

    @Test
    void actionsExcludeInternalWidgetScopedDescriptors() {
        final StubContext context = new StubContext(
                Set.of(),
                List.of(
                        new ActionDescriptor(
                                "dev.turboism.plugin.rotation-chain-ik-fk",
                                "ik.bend.auto",
                                "Toggle Auto Bend",
                                Optional.empty(),
                                ActionScope.INTERNAL_WIDGET),
                        new ActionDescriptor(
                                "dev.turboism.plugin.rotation-chain-ik-fk",
                                "fk.apply",
                                "Apply FK Chain",
                                Optional.empty(),
                                ActionScope.GLOBAL_COMMAND),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.core.settings.open",
                                "Settings",
                                Optional.of("Ctrl+Alt+S"),
                                ActionScope.GLOBAL_COMMAND)));

        final List<CommandMatcher.Entry> entries = CommandCatalog.actions(context);

        assertEquals(2, entries.size());
        assertTrue(entries.stream().noneMatch(entry -> entry.id().equals("ik.bend.auto")));
        assertTrue(entries.stream().anyMatch(entry -> entry.id().equals("fk.apply")));
        assertTrue(entries.stream().anyMatch(entry -> entry.id().equals("turboism.core.settings.open")));
    }

    @Test
    void actionsIncludeAllowlistedShellActionsWithShortcutsAndExcludeInternals() {
        final StubContext context = new StubContext(
                Set.of(),
                List.of(
                        new ActionDescriptor(SELF, "command-palette.open", "Command Palette", Optional.of("Ctrl+K")),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.settings.open", "Settings", Optional.of("Ctrl+Alt+S")),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.core.market.open",
                                "Plugin Market",
                                Optional.of("Ctrl+Alt+M")),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.plugins.open", "Plugins", Optional.of("Ctrl+Alt+P")),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.core.plugin-settings.open",
                                "Plugin Settings",
                                Optional.empty()),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.core.keybindings.open",
                                "Keybindings",
                                Optional.of("Ctrl+Shift+K")),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.logs.open", "Logs", Optional.of("Ctrl+Alt+L")),
                        new ActionDescriptor("turboism.core", "turboism.core.about.open", "About", Optional.empty()),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.guide.open", "Guide", Optional.of("Ctrl+Alt+G")),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.plugins.install", "Install Plugin", Optional.empty()),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.core.plugins.update.check",
                                "Check for Plugin Updates",
                                Optional.empty()),
                        // Excluded internal shell actions
                        new ActionDescriptor("turboism.core", "turboism.core.open", "Open Turboism", Optional.empty()),
                        new ActionDescriptor("turboism.core", "settings.safe-mode", "Safe Mode", Optional.empty()),
                        new ActionDescriptor(
                                "turboism.core",
                                "turboism.panel-tab.toggle-floating",
                                "Toggle Floating",
                                Optional.empty()),
                        new ActionDescriptor(
                                "turboism.core", "turboism.core.plugins.disable.x", "Disable X", Optional.empty())));

        final List<CommandMatcher.Entry> entries = CommandCatalog.actions(context);

        assertEquals(CommandCatalog.SHELL_ACTION_ALLOWLIST.size(), entries.size());
        final Set<String> returnedIds =
                entries.stream().map(CommandMatcher.Entry::id).collect(java.util.stream.Collectors.toSet());
        assertEquals(CommandCatalog.SHELL_ACTION_ALLOWLIST, returnedIds);

        final CommandMatcher.Entry settings = entries.stream()
                .filter(entry -> entry.id().equals("turboism.core.settings.open"))
                .findFirst()
                .orElseThrow();
        assertEquals("turboism.core", settings.pluginId());
        assertEquals("Ctrl+Alt+S", settings.shortcut());

        final CommandMatcher.Entry about = entries.stream()
                .filter(entry -> entry.id().equals("turboism.core.about.open"))
                .findFirst()
                .orElseThrow();
        assertEquals(null, about.shortcut());
    }

    @Test
    void missingOrDeniedCatalogYieldsNoActionRows() {
        // No catalog installed at all (unavailable sentinel resolves to null).
        assertTrue(CommandCatalog.actions(new StubContext(Set.of(), null)).isEmpty());

        // Catalog installed but enumerates nothing — e.g. the invoke permission denied.
        final StubContext denied = new StubContext(Set.of(), List.of());
        assertTrue(CommandCatalog.actions(denied).isEmpty());
    }

    @Test
    void projectsIndexRecentModelsAndAnimationsAndMergeIntoEntries() {
        final List<RecentFileSummary> recentFiles = List.of(
                new RecentFileSummary(
                        new RecentFileId("1"), "Haru.cmo3", Optional.empty(), Optional.of("/workspace/Haru.cmo3")),
                new RecentFileSummary(
                        new RecentFileId("2"), "Dance.can3", Optional.empty(), Optional.of("/workspace/Dance.can3")));
        final StubContext context = new StubContext(Set.of(EditorCommand.UNDO), List.of(), recentFiles, false);

        final List<CommandMatcher.Entry> projects = CommandCatalog.projects(context);
        assertEquals(2, projects.size());
        assertEquals(CommandMatcher.Kind.PROJECT, projects.get(0).kind());
        assertEquals("project:1", projects.get(0).id());
        assertEquals("Haru.cmo3", projects.get(0).name());
        assertEquals("/workspace/Haru.cmo3", projects.get(0).path());
        assertEquals(".cmo3", projects.get(0).shortcut());
        assertEquals(new RecentFileId("1"), projects.get(0).recentFileId());
        assertEquals("project:2", projects.get(1).id());
        assertEquals(".can3", projects.get(1).shortcut());

        final List<CommandMatcher.Entry> all = CommandCatalog.entries(context);
        assertEquals(3, all.size());
        assertEquals(
                2,
                all.stream()
                        .filter(e -> e.kind() == CommandMatcher.Kind.PROJECT)
                        .count());
    }

    @Test
    void missingOrThrowingRecentFileServiceFailsClosed() {
        // Unavailable sentinel yields empty project list
        assertTrue(CommandCatalog.projects(new StubContext(Set.of(), List.of(), null, false))
                .isEmpty());

        // Throwing service (e.g. permission denied or runtime error) yields empty project list without failing entries
        final StubContext throwing = new StubContext(Set.of(EditorCommand.SAVE), List.of(), List.of(), true);
        assertTrue(CommandCatalog.projects(throwing).isEmpty());
        assertEquals(1, CommandCatalog.entries(throwing).size());
    }

    @Test
    void entriesSyncEffectiveShortcutsForActionsAndHostCommands() {
        final ActionCatalogService.ShortcutSnapshot snapshot = new ActionCatalogService.ShortcutSnapshot(
                java.util.Map.of(
                        ActionCatalogService.ShortcutSnapshot.actionKey("dev.turboism.plugin.other", "other.rebound"),
                        new ActionCatalogService.ShortcutInfo(
                                Optional.of("Ctrl+Shift+R"),
                                false,
                                Optional.of("plugin:dev.turboism.plugin.other/other.rebound")),
                        ActionCatalogService.ShortcutSnapshot.actionKey("dev.turboism.plugin.other", "other.disabled"),
                        new ActionCatalogService.ShortcutInfo(
                                Optional.empty(),
                                true,
                                Optional.of("plugin:dev.turboism.plugin.other/other.disabled"))),
                java.util.Map.of(
                        EditorCommand.SAVE,
                        new ActionCatalogService.ShortcutInfo(
                                Optional.of("Ctrl+Alt+S"), false, Optional.of("native:menu/file-save")),
                        EditorCommand.UNDO,
                        new ActionCatalogService.ShortcutInfo(
                                Optional.empty(), true, Optional.of("native:menu/edit-undo"))));
        final StubContext context = new StubContext(
                Set.of(EditorCommand.SAVE, EditorCommand.UNDO, EditorCommand.REDO),
                List.of(
                        new ActionDescriptor(
                                "dev.turboism.plugin.other", "other.rebound", "Rebound", Optional.of("Ctrl+R")),
                        new ActionDescriptor(
                                "dev.turboism.plugin.other", "other.disabled", "Disabled", Optional.of("Ctrl+D")),
                        new ActionDescriptor(
                                "dev.turboism.plugin.other", "other.fallback", "Fallback", Optional.of("Ctrl+F"))),
                List.of(new RecentFileSummary(
                        new RecentFileId("1"), "Haru.cmo3", Optional.empty(), Optional.of("/workspace/Haru.cmo3"))),
                false,
                snapshot);

        final List<CommandMatcher.Entry> entries = CommandCatalog.entries(context);
        final java.util.Map<String, CommandMatcher.Entry> byId = new java.util.LinkedHashMap<>();
        for (final CommandMatcher.Entry entry : entries) {
            byId.put(entry.id(), entry);
        }

        assertEquals("Ctrl+Shift+R", byId.get("other.rebound").shortcut());
        assertEquals(null, byId.get("other.disabled").shortcut());
        assertEquals("Ctrl+F", byId.get("other.fallback").shortcut());
        assertEquals("Ctrl+Alt+S", byId.get(EditorCommand.SAVE.id()).shortcut());
        assertEquals(null, byId.get(EditorCommand.UNDO.id()).shortcut());
        assertEquals(null, byId.get(EditorCommand.REDO.id()).shortcut());

        assertTrue(CommandCatalog.supportsKeybindingConfig(byId.get("other.rebound")));
        assertTrue(CommandCatalog.supportsKeybindingConfig(byId.get(EditorCommand.SAVE.id())));
        assertEquals(false, CommandCatalog.supportsKeybindingConfig(byId.get("project:1")));
        assertEquals(
                Optional.of("plugin:dev.turboism.plugin.other/other.rebound"),
                CommandCatalog.keybindingRowId(snapshot, byId.get("other.rebound")));
        assertEquals(
                Optional.of("native:menu/file-save"),
                CommandCatalog.keybindingRowId(snapshot, byId.get(EditorCommand.SAVE.id())));
        assertEquals(Optional.empty(), CommandCatalog.keybindingRowId(snapshot, byId.get(EditorCommand.REDO.id())));
    }

    @Test
    void linearMergeMatchesFullCaseInsensitiveSortAndPreservesBaseFirstTieOrder() {
        final StubContext context = new StubContext(
                Set.of(EditorCommand.UNDO, EditorCommand.SAVE, EditorCommand.COPY),
                List.of(
                        new ActionDescriptor("dev.turboism.plugin.other", "other.alpha", "Alpha", Optional.empty()),
                        new ActionDescriptor("dev.turboism.plugin.other", "other.hair", "Hair", Optional.empty())));
        final List<CommandMatcher.Entry> modelEntities = List.of(
                CommandMatcher.Entry.parameter(
                        new dev.turboism.sdk.cubism.id.ParameterId("ParamAngleX"), "Angle X", "Param"),
                CommandMatcher.Entry.modelObject(
                        new dev.turboism.sdk.cubism.model.ModelObjectReference(
                                dev.turboism.sdk.cubism.model.ModelObjectKind.ART_MESH, "ArtMeshHair"),
                        "hair",
                        "ArtMesh"),
                CommandMatcher.Entry.modelObject(
                        new dev.turboism.sdk.cubism.model.ModelObjectReference(
                                dev.turboism.sdk.cubism.model.ModelObjectKind.PART, "PartZeta"),
                        "Zeta Part",
                        "Part"));
        final CommandCatalog.ModelEntitySnapshot snapshot =
                new CommandCatalog.ModelEntitySnapshot(modelEntities, CommandCatalog.ModelEntityStatus.AVAILABLE);

        final List<CommandMatcher.Entry> merged = CommandCatalog.entries(context, snapshot);

        final List<CommandMatcher.Entry> expected = new java.util.ArrayList<>(CommandCatalog.baseEntries(context));
        expected.addAll(modelEntities);
        expected.sort(java.util.Comparator.comparing(CommandMatcher.Entry::name, String.CASE_INSENSITIVE_ORDER));

        assertEquals(expected, merged);

        // Empty model entity list returns the base entries directly without re-sorting/copying.
        final List<CommandMatcher.Entry> base = CommandCatalog.baseEntries(context);
        assertTrue(base == CommandCatalog.mergeEntries(base, List.of()));
    }

    @Test
    void workspacesAsyncProducesSwitchEntriesWithActiveBadgeAndLayoutActions() throws Exception {
        final WorkspaceInfo modeling = new WorkspaceInfo(new WorkspaceId("modeling"), "Modeling");
        final WorkspaceInfo animation = new WorkspaceInfo(new WorkspaceId("animation"), "Animation");
        final WorkspaceStatus status = new WorkspaceStatus(
                WorkspaceStatus.Availability.AVAILABLE,
                Optional.of(modeling),
                List.of(modeling, animation),
                Optional.empty());
        final WorkspaceService workspaceService = new WorkspaceService() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public CompletionStage<WorkspaceStatus> current() {
                return CompletableFuture.completedFuture(status);
            }

            @Override
            public CompletionStage<WorkspaceOperationResult> switchTo(final WorkspaceId workspaceId) {
                return CompletableFuture.completedFuture(new WorkspaceOperationResult(
                        WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()));
            }

            @Override
            public CompletionStage<WorkspaceOperationResult> updateDefault() {
                return CompletableFuture.completedFuture(new WorkspaceOperationResult(
                        WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()));
            }

            @Override
            public CompletionStage<WorkspaceOperationResult> resetToDefault() {
                return CompletableFuture.completedFuture(new WorkspaceOperationResult(
                        WorkspaceOperationResult.Outcome.CHANGED, status, Optional.empty()));
            }
        };
        final StubContext context = new StubContext(
                Set.of(EditorCommand.UNDO),
                List.of(),
                null,
                false,
                ActionCatalogService.ShortcutSnapshot.EMPTY,
                workspaceService);

        final List<CommandMatcher.Entry> workspaces =
                CommandCatalog.workspacesAsync(context).toCompletableFuture().get(5, TimeUnit.SECONDS);

        assertEquals(4, workspaces.size());
        final CommandMatcher.Entry first = workspaces.get(0);
        assertEquals(CommandMatcher.Kind.WORKSPACE, first.kind());
        assertEquals(CommandMatcher.WorkspaceActionKind.SWITCH, first.workspaceActionKind());
        assertEquals("workspace:switch:modeling", first.id());
        assertEquals("Modeling", first.name());
        assertEquals(new WorkspaceId("modeling"), first.workspaceId());
        assertTrue(first.activeWorkspace());
        assertEquals("Active", first.shortcut());

        final CommandMatcher.Entry second = workspaces.get(1);
        assertEquals("workspace:switch:animation", second.id());
        assertEquals("Animation", second.name());
        assertEquals(false, second.activeWorkspace());
        assertEquals("Workspace", second.shortcut());

        assertEquals("workspace:update-default", workspaces.get(2).id());
        assertEquals(
                CommandMatcher.WorkspaceActionKind.UPDATE_DEFAULT,
                workspaces.get(2).workspaceActionKind());
        assertEquals("workspace:reset-default", workspaces.get(3).id());
        assertEquals(
                CommandMatcher.WorkspaceActionKind.RESET_DEFAULT,
                workspaces.get(3).workspaceActionKind());

        final List<CommandMatcher.Entry> merged = CommandCatalog.entries(context, new ModelEntityIndex(), workspaces);
        assertEquals(5, merged.size());
        assertEquals(false, CommandCatalog.supportsKeybindingConfig(first));
    }

    @Test
    void unavailableOrDeniedWorkspaceServiceFailsClosed() throws Exception {
        final StubContext unavailableContext = new StubContext(
                Set.of(EditorCommand.UNDO),
                List.of(),
                null,
                false,
                ActionCatalogService.ShortcutSnapshot.EMPTY,
                WorkspaceService.unavailable());
        assertTrue(CommandCatalog.workspacesAsync(unavailableContext)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS)
                .isEmpty());

        final WorkspaceService deniedSync = new WorkspaceService() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public CompletionStage<WorkspaceStatus> current() {
                throw new CubismPermissionException("denied");
            }

            @Override
            public CompletionStage<WorkspaceOperationResult> switchTo(final WorkspaceId workspaceId) {
                throw new CubismPermissionException("denied");
            }

            @Override
            public CompletionStage<WorkspaceOperationResult> updateDefault() {
                throw new CubismPermissionException("denied");
            }

            @Override
            public CompletionStage<WorkspaceOperationResult> resetToDefault() {
                throw new CubismPermissionException("denied");
            }
        };
        final StubContext deniedContext = new StubContext(
                Set.of(EditorCommand.UNDO),
                List.of(),
                null,
                false,
                ActionCatalogService.ShortcutSnapshot.EMPTY,
                deniedSync);
        assertTrue(CommandCatalog.workspacesAsync(deniedContext)
                .toCompletableFuture()
                .get(5, TimeUnit.SECONDS)
                .isEmpty());
        assertEquals(1, CommandCatalog.entries(deniedContext).size());
    }

    private static final class StubContext extends FakePluginContext {
        private final EditorCommandService commands;
        private final ActionCatalogService catalog;
        private final RecentFileService recentFiles;
        private final WorkspaceService workspaceService;
        private final DisposableScope scope = new DisposableScope();

        StubContext(final Set<EditorCommand> availableCommands, final List<ActionDescriptor> actionDescriptors) {
            this(availableCommands, actionDescriptors, null, false);
        }

        StubContext(
                final Set<EditorCommand> availableCommands,
                final List<ActionDescriptor> actionDescriptors,
                final List<RecentFileSummary> recentFileEntries,
                final boolean throwOnRecentList) {
            this(
                    availableCommands,
                    actionDescriptors,
                    recentFileEntries,
                    throwOnRecentList,
                    ActionCatalogService.ShortcutSnapshot.EMPTY,
                    WorkspaceService.unavailable());
        }

        StubContext(
                final Set<EditorCommand> availableCommands,
                final List<ActionDescriptor> actionDescriptors,
                final List<RecentFileSummary> recentFileEntries,
                final boolean throwOnRecentList,
                final ActionCatalogService.ShortcutSnapshot shortcutSnapshot) {
            this(
                    availableCommands,
                    actionDescriptors,
                    recentFileEntries,
                    throwOnRecentList,
                    shortcutSnapshot,
                    WorkspaceService.unavailable());
        }

        StubContext(
                final Set<EditorCommand> availableCommands,
                final List<ActionDescriptor> actionDescriptors,
                final List<RecentFileSummary> recentFileEntries,
                final boolean throwOnRecentList,
                final ActionCatalogService.ShortcutSnapshot shortcutSnapshot,
                final WorkspaceService workspaceService) {
            super(FakePluginContext.builder());
            this.workspaceService = workspaceService;
            commands = new EditorCommandService() {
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
            catalog = actionDescriptors == null
                    ? ActionCatalogService.unavailable()
                    : new ActionCatalogService() {
                        @Override
                        public List<ActionDescriptor> actions() {
                            return actionDescriptors;
                        }

                        @Override
                        public void invoke(final String pluginId, final String actionId) {}

                        @Override
                        public ShortcutSnapshot shortcuts() {
                            return shortcutSnapshot;
                        }
                    };
            recentFiles = recentFileEntries == null && !throwOnRecentList
                    ? RecentFileService.unavailable()
                    : new RecentFileService() {
                        @Override
                        public List<RecentFileSummary> list() {
                            if (throwOnRecentList) {
                                throw new SecurityException("permission denied");
                            }
                            return recentFileEntries;
                        }

                        @Override
                        public boolean open(final RecentFileId id) {
                            return true;
                        }
                    };
        }

        @Override
        public dev.turboism.sdk.plugin.PluginDescriptor descriptor() {
            return FakePluginDescriptor.testDescriptor(SELF);
        }

        public EditorCommandService editorCommands() {
            return commands;
        }

        public ActionCatalogService actionCatalog() {
            return catalog;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .supply(dev.turboism.sdk.cubism.command.EditorCommandService.class, () -> this.editorCommands())
                    .supply(dev.turboism.sdk.action.ActionCatalogService.class, () -> this.actionCatalog())
                    .supply(RecentFileService.class, () -> this.recentFiles)
                    .supply(WorkspaceService.class, () -> this.workspaceService)
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }
}

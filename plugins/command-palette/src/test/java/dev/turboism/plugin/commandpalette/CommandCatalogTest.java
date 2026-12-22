package dev.turboism.plugin.commandpalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionCatalogService;
import dev.turboism.sdk.action.ActionDescriptor;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginDescriptor;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

    private static final class StubContext extends FakePluginContext {
        private final EditorCommandService commands;
        private final ActionCatalogService catalog;
        private final DisposableScope scope = new DisposableScope();

        StubContext(final Set<EditorCommand> availableCommands, final List<ActionDescriptor> actionDescriptors) {
            super(FakePluginContext.builder());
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
                    .fallback(dev.turboism.sdk.plugin.PluginServices.of(this))
                    .build();
        }
    }
}

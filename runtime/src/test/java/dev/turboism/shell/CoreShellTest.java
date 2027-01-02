package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.GuidePreferences;
import dev.turboism.internal.core.OptimizationSettingsService;
import dev.turboism.internal.core.ShellServices;
import dev.turboism.kernel.KernelLog;
import dev.turboism.kernel.LocalPluginRuntime;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.PsdDocumentSnapshot;
import dev.turboism.sdk.cubism.RenderStatusSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.TextureAtlasSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.ViewportSnapshot;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextSourceSnapshot;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import dev.turboism.shell.settings.OptimizationSettingsContribution;
import dev.turboism.shell.settings.SettingsWindows;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.updates.UpdateNotesWindow;
import dev.turboism.shell.updates.UpdateWindows;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoreShellTest {

    @TempDir
    Path temporary;

    @Test
    void enableRegistersHomeActionAndMainToolbarContribution() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext();
        CoreShell plugin = plugin();

        plugin.start(context);

        assertTrue(context.actions().actions().stream()
                .map(ActionRegistry.Action::id)
                .toList()
                .containsAll(List.of("turboism.core.open", "turboism.core.logs.open", "turboism.core.about.open")));
        assertEquals(
                List.of(new MainToolbarRegistry.MainToolbarButtonContribution(
                        "turboism.core.home-entry",
                        "turboism.core.open",
                        "main-toolbar.home.aria-label",
                        "main-toolbar.home.tooltip",
                        MainToolbarRegistry.IconVariants.normal("icons/main-toolbar-installer.png"),
                        MainToolbarRegistry.Placement.after(MainToolbarRegistry.Anchor.HOST_HOME_ENTRY),
                        10)),
                context.mainToolbar().buttonContributions());
        // Exact placement of every settings row lives in one reviewable snapshot; see
        // settingsLayoutMatchesTheReviewedSnapshot. This test only keeps the structural invariants.
        int minToggleIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Toggle)
                .mapToInt(c -> c.index().orElseThrow())
                .min()
                .orElseThrow();
        int legacySectionIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> "performance.section.legacy".equals(c.id()))
                .mapToInt(c -> c.index().orElseThrow())
                .findFirst()
                .orElseThrow();
        int maxMainToggleIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Toggle)
                .mapToInt(c -> c.index().orElseThrow())
                .filter(index -> index < legacySectionIndex)
                .max()
                .orElseThrow();
        int minLegacyToggleIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Toggle)
                .mapToInt(c -> c.index().orElseThrow())
                .filter(index -> index > legacySectionIndex)
                .min()
                .orElseThrow();
        int presetIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(c.id()))
                .mapToInt(c -> c.index().orElseThrow())
                .findFirst()
                .orElseThrow();
        int minJvmInputOrChoiceIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> !OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(c.id()))
                .filter(c -> c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Text
                        || c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Choice)
                .mapToInt(c -> c.index().orElseThrow())
                .min()
                .orElseThrow();
        int maxJvmInputOrChoiceIndex = context.uiHost().settingsContributions().stream()
                .filter(c -> !OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(c.id()))
                .filter(c -> c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Text
                        || c.control() instanceof dev.turboism.sdk.ui.settings.SettingsControl.Choice)
                .mapToInt(c -> c.index().orElseThrow())
                .max()
                .orElseThrow();
        assertTrue(
                presetIndex < minToggleIndex,
                "The optimization preset selector must appear above all checkboxes on the Performance tab");
        assertTrue(
                maxMainToggleIndex < minJvmInputOrChoiceIndex,
                "Main optimization and JVM toggle checkboxes must appear above JVM input fields and dropdowns");
        assertTrue(
                maxJvmInputOrChoiceIndex < legacySectionIndex && legacySectionIndex < minLegacyToggleIndex,
                "The Legacy & Experimental section must appear at the bottom after JVM & Memory controls");
        assertTrue(context.uiHost().settingsContributions().stream()
                .allMatch(contribution -> contribution.tab().id().equals("performance")));
        assertEquals(1, context.uiHost().panelContributions().size());
        final EmbeddedPanelContribution panel =
                context.uiHost().panelContributions().get(0);
        assertEquals("turboism.panel.main", panel.id());
        assertTrue(!panel.content().toString().contains("Turboism"));
        assertTrue(!panel.content().toString().contains("open-settings"));
        assertTrue(!panel.content().toString().contains("open-plugin-management"));
        assertTrue(!panel.content().toString().contains("open-logs"));
        assertTrue(!panel.content().toString().contains("open-about"));
        assertTrue(!panel.content().toString().contains("Settings"));
        assertTrue(!panel.content().toString().contains("Plugin Management"));
        assertTrue(!panel.content().toString().contains("Logs"));
        assertTrue(!panel.content().toString().contains("Safe Mode"));
        assertEquals(
                List.of(
                        "Turboism/Plugin Market…:turboism.core.market.open:10",
                        "Turboism/Manage Plugins…:turboism.core.plugins.open:11",
                        "Turboism/Plugin Settings…:turboism.core.plugin-settings.open:12",
                        "Turboism/Turboism Settings…:turboism.core.settings.open:21",
                        "Turboism/Keybindings:turboism.core.keybindings.open:22",
                        "Turboism/Logs:turboism.core.logs.open:23",
                        "Turboism/About:turboism.core.about.open:90"),
                context.menus().contributions().stream()
                        .map(value -> value.menuPath() + ":" + value.actionId() + ":" + value.order())
                        .toList());
    }

    @Test
    void enabledTextIconPreferenceKeepsMainToolbarContributionContract() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext();
        CoreShell plugin = plugin(true);

        plugin.start(context);

        assertEquals(
                List.of(new MainToolbarRegistry.MainToolbarButtonContribution(
                        "turboism.core.home-entry",
                        "turboism.core.open",
                        "main-toolbar.home.aria-label",
                        "main-toolbar.home.tooltip",
                        new MainToolbarRegistry.IconVariants(
                                "icons/main-toolbar-home.png",
                                Optional.of("icons/main-toolbar-home-hover.png"),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty(),
                                Optional.empty()),
                        MainToolbarRegistry.Placement.after(MainToolbarRegistry.Anchor.HOST_HOME_ENTRY),
                        10)),
                context.mainToolbar().buttonContributions());
    }

    @Test
    void homeActionRoutesToSettingsWindow_whenInvoked() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext();
        CoreShell plugin = plugin();
        try {
            plugin.start(context);
            context.actions().execute("turboism.core.open");

            // The toolbar home action routes to the settings window (CoreDialogs
            // dispatches window construction to the EDT), never activating the
            // blank Turboism panel tab, and never emitting a status notification.
            assertTrue(context.uiHost().activatedPanels().isEmpty());
            assertTrue(context.uiHost().notifications().isEmpty());
        } finally {
            closePluginScope(context);
        }
    }

    @Test
    void cleanEmptyDocksActionUsesRuntimeSettingsService() throws Exception {
        final int[] cleanups = {0};
        final RuntimeSettingsService settings = new RuntimeSettingsService() {
            private RuntimeSettings value = new RuntimeSettings(false, "INFO", false, false, false);

            @Override
            public RuntimeSettings read() {
                return value;
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings next) {
                value = next;
                return value;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                cleanups[0]++;
                return new DockCleanupResult("Empty dock cleanup completed.");
            }
        };
        final CoreShell plugin = new CoreShell(new ShellServices(settings, plugins()));
        final RecordingPluginContext context = new RecordingPluginContext();

        plugin.start(context);
        context.actions().execute("settings.clean-empty-docks");

        assertEquals(1, cleanups[0]);
    }

    @Test
    void startupGuideOpensOnceAndRecordsOnlyTheUserDismissal() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "opening the guide requires a visible AWT display");
        final boolean[] show = {true};
        final int[] marks = {0};
        final GuidePreferences guide = new GuidePreferences() {
            @Override
            public boolean shouldShowGuide() {
                return show[0];
            }

            @Override
            public void markGuideSeen() {
                show[0] = false;
                marks[0]++;
            }
        };
        final CoreShell plugin = plugin(guide);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        final InfoWindows info = plugin.infoWindows();
        assertNull(info.guideWindowForTesting(), "the guide waits for the startup delay");
        context.stepDelayedUiWork();
        SwingUtilities.invokeAndWait(() -> {});
        final GuideWindow guideWindow = info.guideWindowForTesting();
        assertNotNull(guideWindow, "the pending startup guide must open");
        assertTrue(guideWindow.isShowing());
        assertEquals(0, marks[0], "opening the guide records nothing");

        SwingUtilities.invokeAndWait(guideWindow::close);
        assertEquals(1, marks[0], "the user dismissal is recorded once");
        assertFalse(show[0]);

        final CoreShell second = plugin(guide);
        final RecordingPluginContext secondContext = new RecordingPluginContext();
        secondContext.useInlineUiScheduler();
        second.start(secondContext);
        assertFalse(secondContext.hasDelayedUiWork(), "a recorded dismissal schedules no guide");
        assertNull(second.infoWindows().guideWindowForTesting(), "a recorded dismissal never opens again");
        second.close();
        plugin.close();
    }

    @Test
    void startupUpdateNotesOpensOnceAndRecordsOnlyTheUserDismissal() throws Exception {
        Assumptions.assumeFalse(
                GraphicsEnvironment.isHeadless(), "showing release notes requires a visible AWT display");
        final java.util.List<String> marked = new java.util.ArrayList<>();
        final dev.turboism.internal.core.UpdateNotesService updateNotes =
                new dev.turboism.internal.core.UpdateNotesService() {
                    @Override
                    public java.util.Optional<ReleaseNotes> pendingReleaseNotes() {
                        return marked.contains("0.70.3")
                                ? java.util.Optional.empty()
                                : java.util.Optional.of(new ReleaseNotes(
                                        "0.70.3",
                                        java.util.Optional.of("0.70.2"),
                                        java.util.Map.of("en", "### Added\n\n- Release item")));
                    }

                    @Override
                    public void markReleaseNotesSeen(final String version) {
                        marked.add(version);
                    }
                };
        final CoreShell first = plugin(GuidePreferences.unavailable(), updateNotes);
        final RecordingPluginContext firstContext = new RecordingPluginContext();
        firstContext.useInlineUiScheduler();
        first.start(firstContext);
        assertNull(first.updateWindows().updateNotesWindowForTesting(), "notes wait for the startup delay");
        firstContext.stepDelayedUiWork();
        SwingUtilities.invokeAndWait(() -> {});
        final UpdateNotesWindow firstWindow = first.updateWindows().updateNotesWindowForTesting();
        assertNotNull(firstWindow, "pending release notes must open");
        assertTrue(firstWindow.isShowing());
        assertTrue(marked.isEmpty(), "opening release notes records no acknowledgment");
        first.close();
        assertTrue(marked.isEmpty(), "shell teardown must not record acknowledgment");

        final CoreShell second = plugin(GuidePreferences.unavailable(), updateNotes);
        final RecordingPluginContext secondContext = new RecordingPluginContext();
        secondContext.useInlineUiScheduler();
        second.start(secondContext);
        secondContext.stepDelayedUiWork();
        SwingUtilities.invokeAndWait(() -> {});
        final UpdateNotesWindow secondWindow = second.updateWindows().updateNotesWindowForTesting();
        assertNotNull(secondWindow);
        SwingUtilities.invokeAndWait(secondWindow::close);
        assertEquals(List.of("0.70.3"), marked);

        final CoreShell third = plugin(GuidePreferences.unavailable(), updateNotes);
        final RecordingPluginContext thirdContext = new RecordingPluginContext();
        thirdContext.useInlineUiScheduler();
        third.start(thirdContext);
        assertFalse(thirdContext.hasDelayedUiWork(), "acknowledged release notes schedule no startup popup");
        assertNull(third.updateWindows().updateNotesWindowForTesting());
        third.close();
        second.close();
    }

    @Test
    void disposableScopeClosesActionAndToolbarContribution() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext();
        CoreShell plugin = plugin();

        plugin.start(context);
        context.disposableScope().close();

        assertTrue(context.actions().actions().isEmpty());
        assertTrue(context.mainToolbar().buttonContributions().isEmpty());
        assertTrue(context.uiHost().panelContributions().isEmpty());
        assertTrue(context.uiHost().settingsContributions().isEmpty());
        assertTrue(context.menus().contributions().isEmpty());
    }

    /**
     * The shell handle owns the windows it created: closing it must release the plugin-details
     * executor and stop the log refresh timer itself, not leave them to whichever disposable
     * scope a composition happens to close afterwards. The log window is opened first so the
     * timer assertion is not vacuous.
     */
    @Test
    void closeReleasesTheCoreWindowsItCreated() throws Exception {
        Assumptions.assumeFalse(
                GraphicsEnvironment.isHeadless(), "opening the logs window requires a visible AWT display");
        final CoreShell plugin = plugin();
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        assertNotNull(plugin.windowHost(), "start must create the shell window host");
        assertFalse(plugin.windowsReleased(), "the core windows are open until the shell closes");

        context.actions().execute("turboism.core.logs.open");
        SwingUtilities.invokeAndWait(() -> {});
        assertTrue(
                plugin.infoWindows().refreshTimerRunning(), "the opened logs window schedules the one-second refresh");

        plugin.close();

        assertFalse(plugin.infoWindows().refreshTimerRunning(), "CoreShell.close must stop the log refresh timer");
        assertTrue(
                plugin.windowsReleased(),
                "CoreShell.close must release the core windows and shut the plugin-details executor");
        SwingUtilities.invokeAndWait(() -> {});
    }

    /**
     * The production close path reaches the shell through the runtime-owned entry point: the
     * runtime fences the generation, closes the shell handle on its lifecycle lane, then disposes
     * the shell scope. The windows the shell created must be released on that path, not only by
     * the scope disposal that happens to follow it.
     */
    @Test
    void runtimeClosePathReleasesTheShellWindows() throws Exception {
        final java.util.concurrent.atomic.AtomicReference<CoreShell> admitted =
                new java.util.concurrent.atomic.AtomicReference<>();
        final Path home = temporary.resolve("runtime-close-home");
        final RuntimeScheduler scheduler = new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 16, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
        final HostSession host = new HostSession(Optional::empty);
        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final LocalPluginRuntime runtime =
                    new LocalPluginRuntime(home, scheduler, host.adapterAccess(), log, services -> {
                        final CoreShell shell = new CoreShell(services);
                        admitted.set(shell);
                        return shell;
                    });
            try {
                runtime.loadAll();
                final CoreShell shell = admitted.get();
                assertNotNull(shell, "the runtime must admit the shell");
                assertNotNull(shell.windowHost(), "the admitted shell must create its shell window host");
                assertFalse(shell.windowsReleased(), "the core windows are open while the runtime runs");
            } finally {
                runtime.close();
            }
            assertTrue(admitted.get().windowsReleased(), "the runtime close path must release the shell windows");
        } finally {
            host.close();
            scheduler.shutdown();
        }
    }

    @Test
    void installActionUsesInteractiveRequestAndScopeClosesManagement() throws Exception {
        final RecordingPluginContext context = new RecordingPluginContext();
        final RecordingPluginManagement management = new RecordingPluginManagement();
        final CoreShell plugin = plugin(management);

        plugin.start(context);
        context.actions().execute("turboism.core.plugins.install");

        assertEquals(1, management.requests);
        assertEquals(0, management.synchronousInstalls);
        context.disposableScope().close();
        assertTrue(management.closed);
    }

    @Test
    void pluginActionFailureIsReportedAndPanelRefreshesWithoutThrowing() throws Exception {
        final RecordingPluginContext context = new RecordingPluginContext();
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return List.of(new PluginInfo(
                        "example.plugin",
                        "Example",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "other",
                        List.of()));
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("Unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("Unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                throw new IllegalStateException("duplicate desired-state write");
            }
        };
        final CoreShell plugin = plugin(management);
        try {
            plugin.start(context);
            context.actions().execute("turboism.core.plugins.disable.example.plugin");

            final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (!context.recordedLogger().warnings.contains("Plugin operation failed safely.")
                    && System.nanoTime() < deadline) {
                SwingUtilities.invokeAndWait(() -> {});
                Thread.sleep(10L);
            }

            assertEquals(1, context.uiHost().panelContributions().size());
            assertTrue(context.recordedLogger().warnings.contains("Plugin operation failed safely."));
        } finally {
            closePluginScope(context);
        }
    }

    @Test
    void pluginToggleAndUninstallActionsRunOffEdtAndCompleteOnEdt() throws Exception {
        final java.util.concurrent.atomic.AtomicBoolean confirmOnEdt = new java.util.concurrent.atomic.AtomicBoolean();
        final RecordingPluginContext context = new RecordingPluginContext(new RecordingUiHost() {
            @Override
            public boolean confirmDialog(final DialogRequest request) {
                confirmOnEdt.set(SwingUtilities.isEventDispatchThread());
                return true;
            }
        });
        final java.util.concurrent.atomic.AtomicBoolean calledOnEdt = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.CountDownLatch opEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseOps = new java.util.concurrent.CountDownLatch(1);
        final java.util.List<String> calls = java.util.Collections.synchronizedList(new ArrayList<>());
        final CorePluginManagement management = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return List.of(new PluginInfo(
                        "example.plugin",
                        "Example",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "other",
                        List.of()));
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("Unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                if (SwingUtilities.isEventDispatchThread()) {
                    calledOnEdt.set(true);
                }
                calls.add("uninstall:" + id);
                return OperationResult.accepted("PLUGIN_UNINSTALL_PENDING", "Uninstalled " + id);
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                if (SwingUtilities.isEventDispatchThread()) {
                    calledOnEdt.set(true);
                }
                opEntered.countDown();
                try {
                    releaseOps.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                calls.add("setEnabled:" + id + ":" + enabled);
                return OperationResult.accepted(
                        enabled ? "PLUGIN_ENABLE_PENDING" : "PLUGIN_DISABLE_PENDING",
                        (enabled ? "Enabled " : "Disabled ") + id);
            }
        };
        final CoreShell plugin = plugin(management);
        try {
            plugin.start(context);

            final long[] edtElapsedMs = new long[1];
            SwingUtilities.invokeAndWait(() -> {
                final long start = System.nanoTime();
                context.actions().execute("turboism.core.plugins.disable.example.plugin");
                context.actions().execute("turboism.core.plugins.enable.example.plugin");
                context.actions().execute("turboism.core.plugins.uninstall.example.plugin");
                edtElapsedMs[0] = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            });

            assertTrue(
                    opEntered.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "first plugin operation must start on background lane");
            assertTrue(
                    edtElapsedMs[0] < 50L,
                    "EDT action dispatch must not block on plugin operation (elapsedMs=" + edtElapsedMs[0] + ")");
            releaseOps.countDown();

            final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (context.recordedLogger().infos.stream()
                                    .filter(msg -> msg.startsWith("Disabled ")
                                            || msg.startsWith("Enabled ")
                                            || msg.startsWith("Uninstalled "))
                                    .count()
                            < 3
                    && System.nanoTime() < deadline) {
                SwingUtilities.invokeAndWait(() -> {});
                Thread.sleep(10L);
            }

            assertTrue(confirmOnEdt.get(), "uninstall confirmation dialog must run on the Swing EDT");
            assertFalse(calledOnEdt.get(), "setEnabled() and uninstall() must never run on the Swing EDT");
            assertEquals(
                    List.of(
                            "setEnabled:example.plugin:false",
                            "setEnabled:example.plugin:true",
                            "uninstall:example.plugin"),
                    calls);
            assertEquals(1, context.uiHost().panelContributions().size());
        } finally {
            releaseOps.countDown();
            closePluginScope(context);
        }
        assertTrue(plugin.pluginOperationExecutorShutdown(), "plugin operation executor must shut down on scope close");
    }

    @Test
    void enableAllowsMainToolbar_whenPermissionGranted() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext(new PermissionGatedUiHost(true, true));
        CoreShell plugin = plugin();

        plugin.start(context);

        assertEquals(1, context.mainToolbar().buttonContributions().size());
    }

    @Test
    void startDeniesMainToolbar_whenPermissionMissing() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext(new PermissionGatedUiHost(false, true));
        CoreShell plugin = plugin();

        CubismPermissionException denied = assertThrows(CubismPermissionException.class, () -> plugin.start(context));
        assertTrue(denied.getMessage().contains(PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE));
        assertTrue(context.mainToolbar().buttonContributions().isEmpty());
    }

    @Test
    void homeActionDoesNotRequireStatusNotificationPermission() throws Exception {
        RecordingPluginContext context = new RecordingPluginContext(new PermissionGatedUiHost(true, false));
        CoreShell plugin = plugin();
        try {
            plugin.start(context);
            context.actions().execute("turboism.core.open");

            assertTrue(context.uiHost().activatedPanels().isEmpty());
            assertEquals(List.of(), context.uiHost().notifications());
        } finally {
            closePluginScope(context);
        }
    }

    @Test
    void homeActionOwnedSettingsWindowIsReleasedWhenTheScopeCloses() throws Exception {
        final RecordingPluginContext context = new RecordingPluginContext();
        final CoreShell plugin = plugin();
        plugin.start(context);
        // Settle any start-time window work so the diff below observes only the
        // window this action opens.
        SwingUtilities.invokeAndWait(() -> {});
        final Set<Window> before = new HashSet<>(List.of(Window.getWindows()));
        final List<Window> owned;
        try {
            context.actions().execute("turboism.core.open");
            SwingUtilities.invokeAndWait(() -> {});
            owned = Arrays.stream(Window.getWindows())
                    .filter(window -> !before.contains(window) && window.isShowing())
                    .toList();
            if (GraphicsEnvironment.isHeadless()) {
                // No AWT window can exist without a display; there is nothing to leak.
                assertTrue(owned.isEmpty());
            } else {
                assertEquals(1, owned.size(), "the home action must open exactly one settings window");
                assertTrue(owned.get(0).isDisplayable(), "the settings window must be shown");
            }
        } finally {
            closePluginScope(context);
        }
        for (Window window : owned) {
            assertFalse(window.isDisplayable(), "the owned settings window must be disposed with the plugin scope");
        }
    }

    @Test
    void anAvailableUpdateIsShownAsAClickablePersistentCanvasHintWithoutPolling() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.10"),
                java.util.OptionalLong.of(5L),
                false,
                true));

        // The update is presented in the host's own drawing-area hint, not in the docked panel.
        assertTrue(context.uiHost().panelContributions().stream()
                .noneMatch(contribution -> contribution.content().toString().contains("updates")));
        assertEquals(List.of(), context.uiHost().notifications());

        final RecordedHint hint = context.uiHost().lastCanvasHint();
        assertNotNull(hint, "an available update must issue a canvas hint");
        assertEquals("turboism-update-available", hint.notification.id());
        assertEquals("Turboism update available", hint.notification.message());
        assertTrue(hint.notification.onClick().isPresent(), "the hint must be clickable");
        assertEquals(dev.turboism.sdk.ui.CanvasHintNotification.UNTIL_DISMISSED, hint.notification.durationSeconds());

        // The hint is persistent and event-driven: no delayed EDT polling or renew calls.
        assertFalse(context.hasDelayedUiWork(), "an available update must not schedule delayed UI polling");
        assertEquals(0, hint.renewals, "the persistent hint must not be renewed by polling");
        assertFalse(hint.closed);
    }

    @Test
    void theCanvasHintClearsItselfOnceTheUpdateIsNoLongerOffered() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.10"),
                java.util.OptionalLong.of(5L),
                false,
                true));
        final RecordedHint hint = context.uiHost().lastCanvasHint();
        assertNotNull(hint);

        // The terminal snapshot immediately closes the persistent hint.
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UP_TO_DATE,
                "0.43.10 (stable, Build 4)",
                Optional.empty(),
                java.util.OptionalLong.empty(),
                false,
                false));
        assertTrue(hint.closed, "a resolved update must clear its hint");
        assertEquals(0, hint.renewals);
    }

    @Test
    void terminalUpdateStatusesAndShellShutdownImmediatelyCloseTheUpdateHint() throws Exception {
        for (CoreUpdateService.Status terminalStatus : List.of(
                CoreUpdateService.Status.UNAVAILABLE,
                CoreUpdateService.Status.DISABLED,
                CoreUpdateService.Status.CLOSED)) {
            final FakeUpdateService updates = new FakeUpdateService();
            final CoreShell plugin = plugin(updates);
            final RecordingPluginContext context = new RecordingPluginContext();
            context.useInlineUiScheduler();

            plugin.start(context);
            updates.publish(new CoreUpdateService.Snapshot(
                    CoreUpdateService.Status.UPDATE_AVAILABLE,
                    "0.43.10 (stable, Build 4)",
                    Optional.of("0.43.10"),
                    java.util.OptionalLong.of(5L),
                    false,
                    true));
            final RecordedHint hint = context.uiHost().lastCanvasHint();
            assertNotNull(hint);
            assertFalse(context.hasDelayedUiWork());

            updates.publish(new CoreUpdateService.Snapshot(
                    terminalStatus,
                    "0.43.10 (stable, Build 4)",
                    Optional.empty(),
                    java.util.OptionalLong.empty(),
                    false,
                    false));
            assertTrue(hint.closed, terminalStatus + " must immediately close the update hint");
            assertEquals(0, hint.renewals);
        }

        // Closing the shell itself must also close an active update hint immediately.
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.10"),
                java.util.OptionalLong.of(5L),
                false,
                true));
        final RecordedHint hint = context.uiHost().lastCanvasHint();
        assertNotNull(hint);
        assertFalse(hint.closed);

        plugin.close();
        assertTrue(hint.closed, "closing the shell must immediately close the update hint");
        assertEquals(0, hint.renewals);
    }

    @Test
    void aCheckInFlightLeavesTheExistingHintAloneInsteadOfFlickering() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.10"),
                java.util.OptionalLong.of(5L),
                false,
                true));
        final RecordedHint hint = context.uiHost().lastCanvasHint();
        assertNotNull(hint);

        // Starting another check says nothing about the update, so the message stays readable.
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.CHECKING,
                "0.43.10 (stable, Build 4)",
                Optional.empty(),
                java.util.OptionalLong.empty(),
                true,
                false));
        assertFalse(hint.closed);
        assertEquals(1, context.uiHost().canvasHints.size());
        // The persistent hint remains open without scheduling any delayed polling work.
        assertFalse(context.hasDelayedUiWork());
        assertEquals(0, hint.renewals);
        assertFalse(hint.closed);
    }

    @Test
    void aNewerOfferedBuildReplacesTheHintMessageInsteadOfLeavingTheOldOne() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.10"),
                java.util.OptionalLong.of(5L),
                false,
                true));
        final RecordedHint first = context.uiHost().lastCanvasHint();
        assertNotNull(first);

        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.11"),
                java.util.OptionalLong.of(6L),
                false,
                true));

        assertTrue(first.closed, "the previous build's message must not stay on screen");
        final RecordedHint second = context.uiHost().lastCanvasHint();
        assertNotNull(second);
        assertTrue(second != first, "a newer build must present a fresh hint, not reuse the old one");
        assertFalse(second.closed);
        assertEquals(2, context.uiHost().canvasHints.size());
    }

    @Test
    void aQuietAutomaticFailureShowsNothingWhileAManualCheckReportsItsResult() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);

        // An automatic failure is silent: no hint, no notification.
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UNAVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.empty(),
                java.util.OptionalLong.empty(),
                false,
                false));
        assertEquals(List.of(), context.uiHost().notifications());
        assertNull(context.uiHost().lastDismissibleCanvasHint());
        assertNull(context.uiHost().lastCanvasHint());

        // The same failure, but the user asked for it, must say so.
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UNAVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.empty(),
                java.util.OptionalLong.empty(),
                true,
                false));
        final RecordedHint result = context.uiHost().lastDismissibleCanvasHint();
        assertNotNull(result, "a user-requested failure must be reported");
        assertEquals("Turboism updates are currently unavailable.", result.notification.message());
        assertTrue(result.notification.onClick().isPresent(), "the result hint must dismiss on click");
        assertEquals(List.of(), context.uiHost().notifications());
    }

    @Test
    void anUpToDateManualCheckIsReportedButAnAutomaticOneIsNot() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UP_TO_DATE,
                "0.43.10 (stable, Build 4)",
                Optional.empty(),
                java.util.OptionalLong.empty(),
                false,
                false));
        assertNull(context.uiHost().lastDismissibleCanvasHint());

        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UP_TO_DATE,
                "0.43.10 (stable, Build 4)",
                Optional.empty(),
                java.util.OptionalLong.empty(),
                true,
                false));
        final RecordedHint result = context.uiHost().lastDismissibleCanvasHint();
        assertNotNull(result);
        assertEquals("Turboism 0.43.10 (stable, Build 4) is up to date.", result.notification.message());
    }

    @Test
    void clickingTheCanvasHintOpensTheUpdateWindow() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();
        final List<String> opened = new ArrayList<>();
        UpdateWindows.setTestUpdatesWindowObserver(() -> opened.add("updates"));
        try {
            plugin.start(context);
            updates.publish(new CoreUpdateService.Snapshot(
                    CoreUpdateService.Status.UPDATE_AVAILABLE,
                    "0.43.10 (stable, Build 4)",
                    Optional.of("0.43.11"),
                    java.util.OptionalLong.of(7L),
                    false,
                    true));
            final RecordedHint hint = context.uiHost().lastCanvasHint();
            assertNotNull(hint);
            hint.notification.onClick().orElseThrow().run();
            assertTrue(hint.closed, "opening the window must retire the hint");
        } finally {
            UpdateWindows.clearTestUpdatesWindowObserver();
        }

        assertEquals(List.of("updates"), opened, "the hint must open the update window");
    }

    @Test
    void aDismissedBuildDoesNotComeStraightBackButANewerOneDoes() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.11"),
                java.util.OptionalLong.of(7L),
                false,
                true));
        final RecordedHint dismissed = context.uiHost().lastCanvasHint();
        assertNotNull(dismissed);
        dismissed.notification.onClick().orElseThrow().run();

        // The same offered build must not reappear merely because another snapshot arrived.
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.11"),
                java.util.OptionalLong.of(7L),
                false,
                true));
        assertEquals(1, context.uiHost().canvasHints.size(), "the dismissed build reappeared");

        // A newer build is new information, so it is shown even though the last one was dismissed.
        updates.publish(new CoreUpdateService.Snapshot(
                CoreUpdateService.Status.UPDATE_AVAILABLE,
                "0.43.10 (stable, Build 4)",
                Optional.of("0.43.12"),
                java.util.OptionalLong.of(8L),
                false,
                true));
        assertEquals(2, context.uiHost().canvasHints.size());
        assertTrue(context.uiHost().lastCanvasHint() != dismissed, "a newer build must present a fresh hint");
    }

    @Test
    void aCheckForUpdatesMenuItemIsContributedWithoutAddingToTheDockedPanel() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();

        plugin.start(context);

        assertTrue(context.menus().contributions().stream()
                .anyMatch(contribution -> CoreUpdateService.MANUAL_CHECK_ACTION_ID.equals(contribution.actionId())));
        assertTrue(context.uiHost().panelContributions().stream()
                .noneMatch(contribution -> contribution.content().toString().contains("updates")));
    }

    @Test
    void updatePreferenceToggleIsContributedForTheRuntimeUpdateService() throws Exception {
        final FakeUpdateService updates = new FakeUpdateService();
        final CoreShell plugin = plugin(updates);
        final RecordingPluginContext context = new RecordingPluginContext();

        plugin.start(context);

        assertTrue(context.uiHost().settingsContributions().stream()
                .anyMatch(contribution -> "turboism-updates-automatic".equals(contribution.id())));
        assertTrue(context.uiHost().settingsContributions().stream()
                .anyMatch(contribution -> "turboism-updates-channel".equals(contribution.id())));
    }

    @Test
    void stagedPluginUpdatesShowDismissibleCanvasHintAndContributeStartupPreferenceToggle() throws Exception {
        final FakePluginAutoUpdateManagement management = new FakePluginAutoUpdateManagement();
        final CoreShell plugin = plugin(management);
        final RecordingPluginContext context = new RecordingPluginContext();
        context.useInlineUiScheduler();

        plugin.start(context);

        assertTrue(management.started, "plugin auto-updater must be started by the shell");
        assertTrue(context.uiHost().settingsContributions().stream()
                .anyMatch(contribution -> "turboism-plugin-updates-automatic".equals(contribution.id())
                        && "startup".equals(contribution.tab().id())));

        management.publish(new dev.turboism.pluginmanagement.PluginAutoUpdateControl.Snapshot(
                dev.turboism.pluginmanagement.PluginAutoUpdateControl.Status.UPDATES_STAGED,
                java.util.Map.of("dev.turboism.plugin.mcp", "0.2.0"),
                false,
                true));

        final RecordedHint hint = context.uiHost().lastDismissibleCanvasHint();
        assertNotNull(hint, "staged plugin updates must emit a dismissible canvas hint");
        assertEquals("turboism-plugin-updates-ready", hint.notification.id());
        assertEquals("Official plugin updates are ready; restart Cubism to apply", hint.notification.message());
        assertTrue(hint.notification.onClick().isPresent());
    }

    /**
     * Releases everything this test's context owns. {@link ShellWindowHost#close()} dispatches
     * dialog disposal to the EDT, so the drain below must complete before the test returns:
     * a leaked non-modal settings window can otherwise be picked up as the active window by
     * a later dialog test in the same JVM.
     */
    @Test
    void settingsLayoutMatchesTheReviewedSnapshot() throws Exception {
        final RecordingPluginContext context = new RecordingPluginContext();
        plugin().start(context);
        final List<SettingsContribution> contributions =
                new ArrayList<>(context.uiHost().settingsContributions());
        contributions.sort(java.util.Comparator.comparing((SettingsContribution contribution) ->
                        contribution.index().orElse(Integer.MAX_VALUE))
                .thenComparing(SettingsContribution::id));
        final StringBuilder rendered = new StringBuilder();
        rendered.append("# Turboism settings layout: <tab> <index> <kind> <id>\n");
        rendered.append("# Sorted by tab, then render index. Update this file deliberately when a row is\n");
        rendered.append("# added, removed, reordered or retyped - it is the single place layout is pinned.\n");
        for (final SettingsContribution contribution : contributions) {
            rendered.append(contribution.tab().id())
                    .append(' ')
                    .append(contribution.index().orElseThrow())
                    .append(' ')
                    .append(kind(contribution.control()))
                    .append(' ')
                    .append(contribution.id())
                    .append('\n');
        }
        final String actual = rendered.toString();
        final String expected;
        try (var stream = CoreShellTest.class.getResourceAsStream("settings-layout.txt")) {
            assertTrue(stream != null, "settings layout snapshot is missing from test resources");
            expected = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        if (!expected.equals(actual)) {
            // Leave the rendered layout next to the report so a deliberate change is a copy away.
            final java.nio.file.Path actualFile = java.nio.file.Path.of("build", "settings-layout-actual.txt");
            java.nio.file.Files.createDirectories(actualFile.getParent());
            java.nio.file.Files.writeString(actualFile, actual, java.nio.charset.StandardCharsets.UTF_8);
        }
        assertEquals(
                expected,
                actual,
                () -> "Settings layout changed. Review build/settings-layout-actual.txt, then update\n"
                        + "runtime/src/test/resources/dev/turboism/shell/settings-layout.txt.");
    }

    private static String kind(final SettingsControl control) {
        if (control instanceof SettingsControl.Toggle) return "toggle";
        if (control instanceof SettingsControl.Choice) return "choice";
        if (control instanceof SettingsControl.Text) return "text";
        if (control instanceof SettingsControl.FilePath) return "file-path";
        if (control instanceof SettingsControl.Note) return "note";
        throw new AssertionError("Unhandled settings control: " + control.getClass());
    }

    private static void closePluginScope(final RecordingPluginContext context) throws Exception {
        context.disposableScope().close();
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static CoreShell plugin() {
        return plugin(false);
    }

    private static CoreShell plugin(final boolean useTextIcon) {
        return new CoreShell(new ShellServices(settings(useTextIcon), plugins()));
    }

    private static CoreShell plugin(final GuidePreferences guide) {
        return plugin(guide, dev.turboism.internal.core.UpdateNotesService.unavailable());
    }

    private static CoreShell plugin(
            final GuidePreferences guide, final dev.turboism.internal.core.UpdateNotesService updateNotes) {
        return new CoreShell(new ShellServices(
                settings(),
                CubismJvmSettingsService.unavailable(),
                OptimizationSettingsService.unavailable(),
                dev.turboism.sdk.ui.settings.SettingsContributionSource.empty(),
                plugins(),
                ShellServices.FloatingPanelActions.unavailable(),
                dev.turboism.sdk.runtime.RuntimeLogReader.unavailable(),
                CoreUpdateService.unavailable(),
                dev.turboism.internal.core.KeybindingService.unavailable(),
                guide,
                updateNotes));
    }

    private static CoreShell plugin(final CoreUpdateService updates) {
        return new CoreShell(new ShellServices(
                settings(),
                CubismJvmSettingsService.unavailable(),
                OptimizationSettingsService.unavailable(),
                dev.turboism.sdk.ui.settings.SettingsContributionSource.empty(),
                plugins(),
                ShellServices.FloatingPanelActions.unavailable(),
                dev.turboism.sdk.runtime.RuntimeLogReader.unavailable(),
                updates,
                dev.turboism.internal.core.KeybindingService.unavailable(),
                dev.turboism.internal.core.GuidePreferences.unavailable(),
                dev.turboism.internal.core.UpdateNotesService.unavailable()));
    }

    /** Scripted update service used to drive core UI behaviour without any network access. */
    private static final class FakeUpdateService implements CoreUpdateService {
        private final java.util.concurrent.CopyOnWriteArrayList<java.util.function.Consumer<Snapshot>> listeners =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private volatile Snapshot current = Snapshot.idle("0.43.10 (stable, Build 4)");
        private volatile Preferences stored = new Preferences(true);
        private boolean started;
        private boolean closed;
        private int manualChecks;

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public Snapshot snapshot() {
            return current;
        }

        @Override
        public Preferences preferences() {
            return stored;
        }

        @Override
        public void start() {
            started = true;
        }

        @Override
        public java.util.concurrent.CompletionStage<Snapshot> checkManual() {
            manualChecks++;
            return java.util.concurrent.CompletableFuture.completedFuture(current);
        }

        @Override
        public PreferenceSaveResult savePreferences(final Preferences preferences) {
            stored = preferences;
            return PreferenceSaveResult.success();
        }

        @Override
        public Registration subscribe(final java.util.function.Consumer<Snapshot> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        @Override
        public void close() {
            closed = true;
        }

        void publish(final Snapshot snapshot) {
            current = snapshot;
            for (final java.util.function.Consumer<Snapshot> listener : listeners) {
                listener.accept(snapshot);
            }
        }
    }

    private static final class FakePluginAutoUpdateManagement
            implements CorePluginManagement, dev.turboism.pluginmanagement.PluginAutoUpdateControl {
        private final java.util.concurrent.CopyOnWriteArrayList<java.util.function.Consumer<Snapshot>> listeners =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private volatile Snapshot current = Snapshot.idle();
        private volatile boolean automaticEnabled = true;
        private boolean started;

        @Override
        public List<PluginInfo> plugins() {
            return List.of();
        }

        @Override
        public OperationResult install() {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public OperationResult uninstall(final String id) {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public OperationResult setEnabled(final String id, final boolean enabled) {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public boolean autoUpdateAvailable() {
            return true;
        }

        @Override
        public Snapshot pluginUpdateSnapshot() {
            return current;
        }

        @Override
        public boolean automaticPluginUpdatesEnabled() {
            return automaticEnabled;
        }

        @Override
        public CoreUpdateService.PreferenceSaveResult saveAutomaticPluginUpdatesEnabled(final boolean enabled) {
            automaticEnabled = enabled;
            return CoreUpdateService.PreferenceSaveResult.success();
        }

        @Override
        public void startPluginAutoUpdater() {
            started = true;
        }

        @Override
        public java.util.concurrent.CompletionStage<Snapshot> checkForPluginUpdates() {
            return java.util.concurrent.CompletableFuture.completedFuture(current);
        }

        @Override
        public Registration subscribePluginUpdates(final java.util.function.Consumer<Snapshot> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        @Override
        public void close() {}

        void publish(final Snapshot snapshot) {
            current = snapshot;
            for (final java.util.function.Consumer<Snapshot> listener : listeners) {
                listener.accept(snapshot);
            }
        }
    }

    private static CoreShell plugin(final CorePluginManagement management) {
        return new CoreShell(new ShellServices(settings(), management));
    }

    private static dev.turboism.sdk.runtime.RuntimeSettingsService settings() {
        return settings(false);
    }

    private static dev.turboism.sdk.runtime.RuntimeSettingsService settings(final boolean useTextIcon) {
        return new dev.turboism.sdk.runtime.RuntimeSettingsService() {
            private dev.turboism.sdk.runtime.RuntimeSettings value = new dev.turboism.sdk.runtime.RuntimeSettings(
                    false, "INFO", 100, false, false, false, false, "system", useTextIcon);

            @Override
            public dev.turboism.sdk.runtime.RuntimeSettings read() {
                return value;
            }

            @Override
            public dev.turboism.sdk.runtime.RuntimeSettings save(dev.turboism.sdk.runtime.RuntimeSettings settings) {
                value = settings;
                return value;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return new DockCleanupResult("Empty dock cleanup completed.");
            }
        };
    }

    private static CorePluginManagement plugins() {
        return new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return List.of();
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("Unavailable");
            }

            @Override
            public OperationResult uninstall(String id) {
                return OperationResult.rejected("Unavailable");
            }

            @Override
            public OperationResult setEnabled(String id, boolean enabled) {
                return OperationResult.rejected("Unavailable");
            }
        };
    }

    private static final class RecordingPluginManagement implements CorePluginManagement {
        private int requests;
        private int synchronousInstalls;
        private boolean closed;

        @Override
        public List<PluginInfo> plugins() {
            return List.of();
        }

        @Override
        public OperationResult install() {
            synchronousInstalls++;
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public void requestInstall(final java.util.function.Consumer<OperationResult> completion) {
            requests++;
            completion.accept(OperationResult.rejected("Cancelled"));
        }

        @Override
        public OperationResult uninstall(final String id) {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public OperationResult setEnabled(final String id, final boolean enabled) {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class PendingPluginManagement implements CorePluginManagement {
        private boolean disabled;

        @Override
        public List<PluginInfo> plugins() {
            return List.of(new PluginInfo(
                    "example.plugin",
                    "Example",
                    "1.0.0",
                    "",
                    "ENABLED",
                    disabled ? "DISABLED" : "ENABLED",
                    false,
                    disabled ? Optional.of("DISABLE") : Optional.empty(),
                    "other",
                    List.of()));
        }

        @Override
        public OperationResult install() {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public OperationResult uninstall(final String id) {
            return OperationResult.rejected("Unavailable");
        }

        @Override
        public OperationResult setEnabled(final String id, final boolean enabled) {
            disabled = !enabled;
            return OperationResult.accepted(
                    enabled ? "PLUGIN_ENABLE_PENDING" : "PLUGIN_DISABLE_PENDING",
                    (enabled ? "Enable" : "Disable") + " is pending; restart Cubism to apply it.");
        }
    }

    private static final class RecordingPluginContext implements PluginContext {
        private final RecordingActionRegistry actions = new RecordingActionRegistry();
        private final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        private final RecordingUiHost uiHost;
        private final ContextMenuRegistry contextMenu = new ContextMenuRegistry() {
            @Override
            public Registration contribute(final ContextMenuContribution contribution) {
                return () -> {};
            }
        };
        private final RecordingMainToolbarRegistry mainToolbar;
        private final DisposableScope disposableScope = new DisposableScope();
        private final PluginLogger logger = new NoopPluginLogger();
        private final CubismReadCapabilityService cubismRead = new ProjectReadCapabilityService();

        RecordingPluginContext() {
            this(new RecordingUiHost());
        }

        RecordingPluginContext(final RecordingUiHost uiHost) {
            this.uiHost = uiHost;
            this.mainToolbar = new RecordingMainToolbarRegistry(uiHost);
        }

        NoopPluginLogger recordedLogger() {
            return (NoopPluginLogger) logger;
        }

        @Override
        public PluginDescriptor descriptor() {
            return null;
        }

        @Override
        public PluginLogger logger() {
            return logger;
        }

        @Override
        public PluginPaths paths() {
            return null;
        }

        @Override
        public CubismFacade cubism() {
            return null;
        }

        @Override
        public CubismReadCapabilityService cubismRead() {
            return cubismRead;
        }

        @Override
        public List<PluginPermission> permissions() {
            return List.of();
        }

        @Override
        public EventBus eventBus() {
            return null;
        }

        @Override
        public RecordingActionRegistry actions() {
            return actions;
        }

        @Override
        public RecordingMenuRegistry menus() {
            return menus;
        }

        RecordingMainToolbarRegistry mainToolbar() {
            return mainToolbar;
        }

        ContextMenuRegistry contextMenu() {
            return contextMenu;
        }

        RecordingUiHost uiHost() {
            return uiHost;
        }

        @Override
        public dev.turboism.sdk.plugin.PluginServiceDirectory services() {
            return dev.turboism.sdk.plugin.PluginServices.builder()
                    .install(dev.turboism.sdk.ui.toolbar.MainToolbarRegistry.class, mainToolbar)
                    .install(ContextMenuRegistry.class, contextMenu)
                    .install(dev.turboism.sdk.ui.UiHostCapabilityService.class, uiHost)
                    .install(dev.turboism.sdk.runtime.RuntimeSettingsService.class, runtimeSettings)
                    .build();
        }

        @Override
        public PluginLocalization localization() {
            return new PluginLocalization() {
                @Override
                public Locale locale() {
                    return Locale.ENGLISH;
                }

                @Override
                public String text(final String key) {
                    return switch (key) {
                        case "main-toolbar.menu-root.label" -> "Turboism";
                        case "main-toolbar.market-menu.label" -> "Plugin Market…";
                        case "main-toolbar.plugins-menu.label" -> "Manage Plugins…";
                        case "main-toolbar.plugin-settings-menu.label" -> "Plugin Settings…";
                        case "main-toolbar.settings-menu.label" -> "Turboism Settings…";
                        case "context-menu.panel-tab.float" -> "Float";
                        case "main-toolbar.logs-menu.label" -> "Logs";
                        case "main-toolbar.keybindings-menu.label" -> "Keybindings";
                        case "main-toolbar.about-menu.label" -> "About";
                        case SettingsWindows.NEW_USER_GUIDE_LABEL_KEY -> "New User Guide";
                        default -> key;
                    };
                }

                @Override
                public String format(final String key, final Object... arguments) {
                    return text(key);
                }

                @Override
                public boolean contains(final String key) {
                    return key.equals("main-toolbar.menu-root.label")
                            || key.equals("main-toolbar.market-menu.label")
                            || key.equals("main-toolbar.plugins-menu.label")
                            || key.equals("main-toolbar.plugin-settings-menu.label")
                            || key.equals("main-toolbar.settings-menu.label")
                            || key.equals("context-menu.panel-tab.float")
                            || key.equals("main-toolbar.logs-menu.label")
                            || key.equals("main-toolbar.keybindings-menu.label")
                            || key.equals("main-toolbar.about-menu.label")
                            || key.equals(SettingsWindows.NEW_USER_GUIDE_LABEL_KEY);
                }
            };
        }

        @Override
        public PluginConfigRegistry config() {
            return null;
        }

        private final dev.turboism.sdk.runtime.RuntimeSettingsService runtimeSettings =
                new dev.turboism.sdk.runtime.RuntimeSettingsService() {
                    private dev.turboism.sdk.runtime.RuntimeSettings settings =
                            new dev.turboism.sdk.runtime.RuntimeSettings(false, "INFO", false, false, false);

                    @Override
                    public dev.turboism.sdk.runtime.RuntimeSettings read() {
                        return settings;
                    }

                    @Override
                    public dev.turboism.sdk.runtime.RuntimeSettings save(
                            final dev.turboism.sdk.runtime.RuntimeSettings value) {
                        settings = value;
                        return settings;
                    }

                    @Override
                    public DockCleanupResult cleanEmptyDocks() {
                        return new DockCleanupResult("Empty dock cleanup completed.");
                    }
                };

        private UiScheduler uiScheduler;
        private final List<Runnable> delayed = new ArrayList<>();

        /**
         * Runs immediate UI work inline so snapshots can be asserted deterministically, while
         * holding delayed work back. A condition watch re-arms itself from its own delayed tick, so
         * running that inline would recurse; the test steps it explicitly instead.
         */
        void useInlineUiScheduler() {
            uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    work.run();
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final java.time.Duration delay) {
                    delayed.add(work);
                    return () -> delayed.remove(work);
                }
            };
        }

        /** Runs the oldest pending delayed task, as the real scheduler would on its next tick. */
        void stepDelayedUiWork() {
            if (delayed.isEmpty()) throw new IllegalStateException("no delayed UI work is pending");
            final Runnable next = delayed.remove(0);
            next.run();
        }

        boolean hasDelayedUiWork() {
            return !delayed.isEmpty();
        }

        @Override
        public UiScheduler uiScheduler() {
            return uiScheduler;
        }

        @Override
        public DiagnosticReport diagnostics() {
            return null;
        }

        @Override
        public DisposableScope disposableScope() {
            return disposableScope;
        }
    }

    private static final class RecordingActionRegistry implements ActionRegistry {
        private final List<Action> actions = new ArrayList<>();

        List<Action> actions() {
            return actions;
        }

        @Override
        public Registration register(String id, Action action) {
            actions.add(action);
            return () -> actions.remove(action);
        }

        void execute(String id) {
            actions.stream()
                    .filter(action -> action.id().equals(id))
                    .findFirst()
                    .orElseThrow()
                    .handler()
                    .accept(new ActionContext() {});
        }
    }

    private static final class RecordingMenuRegistry implements MenuRegistry {
        private final List<MenuContribution> contributions = new ArrayList<>();

        List<MenuContribution> contributions() {
            return contributions;
        }

        @Override
        public Registration contribute(final MenuContribution contribution) {
            contributions.add(contribution);
            return () -> contributions.remove(contribution);
        }
    }

    private static final class RecordingMainToolbarRegistry implements MainToolbarRegistry {
        private final RecordingUiHost uiHost;
        private final List<MainToolbarButtonContribution> buttonContributions = new ArrayList<>();

        private RecordingMainToolbarRegistry(final RecordingUiHost uiHost) {
            this.uiHost = uiHost;
        }

        List<MainToolbarButtonContribution> buttonContributions() {
            return buttonContributions;
        }

        @Override
        public Registration contribute(final MainToolbarContribution contribution) {
            return uiHost.contributeMainToolbar(contribution);
        }

        @Override
        public Registration contributeButton(final MainToolbarButtonContribution contribution) {
            uiHost.requireMainToolbarPermission();
            buttonContributions.add(contribution);
            return () -> buttonContributions.remove(contribution);
        }
    }

    private static class RecordingUiHost implements UiHostCapabilityService {
        private final List<EmbeddedPanelContribution> panelContributions = new ArrayList<>();
        final List<RecordedHint> canvasHints = new ArrayList<>();
        final List<RecordedHint> dismissibleCanvasHints = new ArrayList<>();
        private final List<EmbeddedPanelId> activatedPanels = new ArrayList<>();
        private final List<StatusNotification> notifications = new ArrayList<>();
        private final List<dev.turboism.sdk.ui.settings.SettingsContribution> settingsContributions = new ArrayList<>();

        void requireMainToolbarPermission() {}

        List<EmbeddedPanelContribution> panelContributions() {
            return panelContributions;
        }

        List<EmbeddedPanelId> activatedPanels() {
            return activatedPanels;
        }

        List<StatusNotification> notifications() {
            return notifications;
        }

        List<dev.turboism.sdk.ui.settings.SettingsContribution> settingsContributions() {
            return settingsContributions;
        }

        @Override
        public Registration contributeOverlay(OverlayContribution contribution) {
            throw new UnsupportedOperationException("overlay contributions are not used by this plugin test");
        }

        @Override
        public Registration contributeBoundingBoxOverlayButton(
                final dev.turboism.sdk.ui.BoundingBoxOverlayButton contribution) {
            throw new UnsupportedOperationException("bounding-box buttons are not used by this plugin test");
        }

        @Override
        public ContextSourceSnapshot contextSource() {
            throw new UnsupportedOperationException("context source is not used by this plugin test");
        }

        @Override
        public ViewportSnapshot viewport() {
            throw new UnsupportedOperationException("viewport is not used by this plugin test");
        }

        @Override
        public Registration openDialog(DialogRequest request) {
            throw new UnsupportedOperationException("dialogs are not used by this plugin test");
        }

        @Override
        public boolean confirmDialog(DialogRequest request) {
            throw new UnsupportedOperationException("dialogs are not used by this plugin test");
        }

        @Override
        public Registration contributeSettings(final dev.turboism.sdk.ui.settings.SettingsContribution contribution) {
            settingsContributions.add(contribution);
            return () -> settingsContributions.remove(contribution);
        }

        @Override
        public Registration contributeEmbeddedPanel(final EmbeddedPanelContribution contribution) {
            panelContributions.add(contribution);
            return () -> panelContributions.remove(contribution);
        }

        @Override
        public void activateEmbeddedPanel(final EmbeddedPanelId panelId) {
            activatedPanels.add(panelId);
        }

        @Override
        public Optional<String> requestFile(FileChooserRequest request) {
            throw new UnsupportedOperationException("file requests are not used by this plugin test");
        }

        @Override
        public Registration notifyStatus(StatusNotification notification) {
            notifications.add(notification);
            return () -> notifications.remove(notification);
        }

        @Override
        public dev.turboism.sdk.ui.CanvasHintHandle notifyCanvasHint(
                final dev.turboism.sdk.ui.CanvasHintNotification notification) {
            final RecordedHint recorded = new RecordedHint(notification);
            canvasHints.add(recorded);
            return recorded;
        }

        @Override
        public dev.turboism.sdk.ui.CanvasHintHandle notifyDismissibleCanvasHint(
                final dev.turboism.sdk.ui.CanvasHintNotification notification) {
            final RecordedHint recorded = new RecordedHint(notification.withOnClick(() -> {}));
            dismissibleCanvasHints.add(recorded);
            return recorded;
        }

        RecordedHint lastCanvasHint() {
            return canvasHints.isEmpty() ? null : canvasHints.get(canvasHints.size() - 1);
        }

        RecordedHint lastDismissibleCanvasHint() {
            return dismissibleCanvasHints.isEmpty()
                    ? null
                    : dismissibleCanvasHints.get(dismissibleCanvasHints.size() - 1);
        }

        @Override
        public Registration contributeContextMenu(ContextMenuRegistry.ContextMenuContribution contribution) {
            throw new UnsupportedOperationException("context menus are not used by this plugin test");
        }

        @Override
        public Registration contributeMainToolbar(MainToolbarRegistry.MainToolbarContribution contribution) {
            requireMainToolbarPermission();
            return () -> {};
        }

        @Override
        public Registration contributePaletteToolbar(PaletteToolbarRegistry.PaletteToolbarContribution contribution) {
            throw new UnsupportedOperationException("palette toolbar is not used by this plugin test");
        }
    }

    /** One recorded canvas hint plus whether the plugin still holds it open. */
    private static final class RecordedHint implements dev.turboism.sdk.ui.CanvasHintHandle {
        final dev.turboism.sdk.ui.CanvasHintNotification notification;
        int renewals;
        boolean closed;

        RecordedHint(final dev.turboism.sdk.ui.CanvasHintNotification notification) {
            this.notification = notification;
        }

        @Override
        public void renew() {
            if (!closed) renewals++;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class PermissionGatedUiHost extends RecordingUiHost {
        private final boolean allowMainToolbar;
        private final boolean allowStatusNotify;

        PermissionGatedUiHost(final boolean allowMainToolbar, final boolean allowStatusNotify) {
            this.allowMainToolbar = allowMainToolbar;
            this.allowStatusNotify = allowStatusNotify;
        }

        @Override
        void requireMainToolbarPermission() {
            if (!allowMainToolbar) {
                throw new CubismPermissionException("Missing required permission "
                        + PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE + " for ui.main-toolbar.contribute");
            }
        }

        @Override
        public Registration notifyStatus(StatusNotification notification) {
            if (!allowStatusNotify) {
                throw new CubismPermissionException("Missing required permission "
                        + PermissionIds.TURBOISM_UI_STATUS_NOTIFY + " for ui.status.notify");
            }
            return super.notifyStatus(notification);
        }
    }

    private static final class ProjectReadCapabilityService implements CubismReadCapabilityService {
        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.of(new ProjectSnapshot(
                    "project-1",
                    "Demo Project",
                    Optional.of(Path.of("project/demo")),
                    List.of(new DocumentSnapshot("doc-1", "Model", "model.cmo3", Optional.empty(), Optional.empty()))));
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            throw unsupported();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            throw unsupported();
        }

        @Override
        public SelectionSnapshot selection() {
            throw unsupported();
        }

        @Override
        public List<ParameterSnapshot> parameters() {
            throw unsupported();
        }

        @Override
        public List<ModelObjectSnapshot> modelObjects() {
            throw unsupported();
        }

        @Override
        public List<ArtMeshSnapshot> meshes() {
            throw unsupported();
        }

        @Override
        public List<DeformerSnapshot> deformers() {
            throw unsupported();
        }

        @Override
        public List<PsdDocumentSnapshot> psdDocuments() {
            throw unsupported();
        }

        @Override
        public List<ClipMaskSnapshot> clipMasks() {
            throw unsupported();
        }

        @Override
        public List<TextureAtlasSnapshot> textureAtlases() {
            throw unsupported();
        }

        @Override
        public Optional<RenderStatusSnapshot> renderStatus() {
            throw unsupported();
        }

        @Override
        public Optional<WorkspaceSnapshot> workspace() {
            return Optional.of(
                    new WorkspaceSnapshot("workspace-1", "Modeling", "layouts/workspace-1", List.of("project-1")));
        }

        @Override
        public Optional<ThemeStatusSnapshot> themeStatus() {
            throw unsupported();
        }

        private static UnsupportedOperationException unsupported() {
            return new UnsupportedOperationException("not used by this plugin test");
        }
    }

    private static final class NoopPluginLogger implements PluginLogger {
        private final List<String> infos = java.util.Collections.synchronizedList(new ArrayList<>());
        private final List<String> warnings = java.util.Collections.synchronizedList(new ArrayList<>());

        @Override
        public void debug(String message) {}

        @Override
        public void info(String message) {
            infos.add(message);
        }

        @Override
        public void warn(String message) {
            warnings.add(message);
        }

        @Override
        public void error(String message) {}

        @Override
        public void error(String message, Throwable throwable) {}
    }
}

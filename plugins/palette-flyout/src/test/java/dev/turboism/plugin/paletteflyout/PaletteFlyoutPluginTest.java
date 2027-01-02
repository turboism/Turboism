package dev.turboism.plugin.paletteflyout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.ui.PaletteFlyoutRequest;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class PaletteFlyoutPluginTest {

    @Test
    void iconCatalogMapsNativeAndCustomPalettesToExpectedIcons() {
        assertEquals(
                PaletteIconCatalog.ICON_WARP_DEFORMER,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER)));
        assertEquals(
                PaletteIconCatalog.ICON_PART,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.parts", "Parts", false, PaletteTabInfo.Kind.PARTS)));
        assertEquals(
                PaletteIconCatalog.ICON_PROJECT,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.project", "Project", false, PaletteTabInfo.Kind.PROJECT)));
        assertEquals(
                PaletteIconCatalog.ICON_PARAM,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.param", "Parameter", false, PaletteTabInfo.Kind.PARAMETER)));
        assertEquals(
                PaletteIconCatalog.ICON_TOOL_DETAILS,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.tool", "Tool Details", false, PaletteTabInfo.Kind.TOOL_DETAILS)));
        assertEquals(
                PaletteIconCatalog.ICON_INSPECTOR,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.inspector", "Inspector", false, PaletteTabInfo.Kind.INSPECTOR)));
        assertEquals(
                PaletteIconCatalog.ICON_PARAM_INSPECTOR,
                PaletteIconCatalog.iconPathFor(new PaletteTabInfo(
                        "native.paramIns", "Parameter Inspector", false, PaletteTabInfo.Kind.PARAMETER_INSPECTOR)));
        assertEquals(
                PaletteIconCatalog.ICON_RESOURCE,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.resource", "Resource", false, PaletteTabInfo.Kind.RESOURCE)));
        assertEquals(
                PaletteIconCatalog.ICON_RESOURCE,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("native.library", "Library", false, PaletteTabInfo.Kind.LIBRARY)));
        assertEquals(
                PaletteIconCatalog.ICON_PERF_STATS,
                PaletteIconCatalog.iconPathFor(new PaletteTabInfo(
                        "turboism:dev.turboism.plugin.perf-stats:perf-stats.chart",
                        "Performance",
                        true,
                        PaletteTabInfo.Kind.CUSTOM)));
        assertEquals(
                PaletteIconCatalog.ICON_TURBOISM,
                PaletteIconCatalog.iconPathFor(
                        new PaletteTabInfo("turboism:demo:panel", "Demo", true, PaletteTabInfo.Kind.CUSTOM)));
        assertFalse(PaletteIconCatalog.buttonIdFor("turboism:demo:panel").contains(":"));

        final List<PaletteTabInfo> sorted = PaletteIconCatalog.sortTabs(List.of(
                new PaletteTabInfo(
                        "turboism:dev.turboism.plugin.perf-stats:perf-stats.chart",
                        "Performance",
                        true,
                        PaletteTabInfo.Kind.CUSTOM),
                new PaletteTabInfo("turboism:core:turboism.panel.main", "Turboism", true, PaletteTabInfo.Kind.CUSTOM),
                new PaletteTabInfo("native.log", "Log", false, PaletteTabInfo.Kind.LOG),
                new PaletteTabInfo("native.tool", "Tool Details", false, PaletteTabInfo.Kind.TOOL_DETAILS),
                new PaletteTabInfo("native.inspector", "Inspector", false, PaletteTabInfo.Kind.INSPECTOR),
                new PaletteTabInfo("native.param", "Parameter", false, PaletteTabInfo.Kind.PARAMETER),
                new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER),
                new PaletteTabInfo("native.parts", "Parts", false, PaletteTabInfo.Kind.PARTS),
                new PaletteTabInfo("native.project", "Project", false, PaletteTabInfo.Kind.PROJECT)));
        assertEquals(
                List.of(
                        "native.project",
                        "native.parts",
                        "native.deformer",
                        "native.param",
                        "native.inspector",
                        "native.tool",
                        "native.log",
                        "turboism:core:turboism.panel.main",
                        "turboism:dev.turboism.plugin.perf-stats:perf-stats.chart"),
                sorted.stream().map(PaletteTabInfo::paletteId).toList());
    }

    @Test
    void retriesUnchangedTabsAfterCanvasBecomesAvailable() {
        final AtomicBoolean ready = new AtomicBoolean();
        final AtomicInteger mounts = new AtomicInteger();
        final UiHostCapabilityService host = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" ->
                        List.of(new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER));
                    case "contributeVerticalToolbar" -> {
                        if (!ready.get()) {
                            throw new IllegalStateException("Canvas unavailable");
                        }
                        mounts.incrementAndGet();
                        yield (Registration) () -> {};
                    }
                    default -> null;
                });
        final PaletteFlyoutPlugin plugin = new PaletteFlyoutPlugin();
        plugin.init(stubContext(host, new LinkedHashMap<>()));
        plugin.enable();
        ready.set(true);
        plugin.syncTabs();
        plugin.syncTabs();
        assertEquals(1, mounts.get());
        plugin.disable();
    }

    @Test
    void mountsAutomaticallyWhenOnUiHostReadyFiresAndClosesRegistrationOnDisable() {
        final AtomicBoolean ready = new AtomicBoolean();
        final AtomicInteger mounts = new AtomicInteger();
        final AtomicBoolean readyRegistrationClosed = new AtomicBoolean();
        final AtomicReference<Runnable> onReadyCallback = new AtomicReference<>();
        final UiHostCapabilityService host = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" ->
                        List.of(new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER));
                    case "onUiHostReady" -> {
                        onReadyCallback.set((Runnable) args[0]);
                        yield (Registration) () -> readyRegistrationClosed.set(true);
                    }
                    case "contributeVerticalToolbar" -> {
                        if (!ready.get()) {
                            throw new IllegalStateException("Canvas unavailable");
                        }
                        mounts.incrementAndGet();
                        yield (Registration) () -> {};
                    }
                    default -> null;
                });
        final PaletteFlyoutPlugin plugin = new PaletteFlyoutPlugin();
        plugin.init(stubContext(host, new LinkedHashMap<>()));
        plugin.enable();
        assertNotNull(onReadyCallback.get(), "enable() must subscribe to uiHost.onUiHostReady");
        assertEquals(0, mounts.get(), "must not mount before host is ready");

        ready.set(true);
        onReadyCallback.get().run();
        assertEquals(1, mounts.get(), "onUiHostReady callback must trigger syncTabs and mount toolbar");

        plugin.disable();
        assertTrue(readyRegistrationClosed.get(), "disable() must close the onUiHostReady registration");
    }

    @Test
    void mountsFlyoutWhenCanvasAppearsAfterPanelAndMenuAlreadyReady() {
        final AtomicBoolean canvasPresent = new AtomicBoolean(false);
        final AtomicInteger mounts = new AtomicInteger();
        final AtomicReference<Runnable> onReadyCallback = new AtomicReference<>();
        final UiHostCapabilityService host = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" ->
                        List.of(new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER));
                    case "onUiHostReady" -> {
                        final Runnable listener = (Runnable) args[0];
                        onReadyCallback.set(listener);
                        // Simulate PANEL+MENU already ready before canvas exists: fires immediately on subscribe.
                        listener.run();
                        yield (Registration) () -> {};
                    }
                    case "contributeVerticalToolbar" -> {
                        if (!canvasPresent.get()) {
                            throw new IllegalStateException("Canvas unavailable");
                        }
                        mounts.incrementAndGet();
                        yield (Registration) () -> {};
                    }
                    default -> null;
                });
        final PaletteFlyoutPlugin plugin = new PaletteFlyoutPlugin();
        plugin.init(stubContext(host, new LinkedHashMap<>()));
        plugin.enable();
        assertEquals(0, mounts.get(), "initial mount on PANEL+MENU ready fails while canvas is absent");

        // Canvas materializes later and shared readiness observer re-notifies onUiHostReady.
        canvasPresent.set(true);
        onReadyCallback.get().run();
        assertEquals(1, mounts.get(), "flyout must mount once late canvas triggers onUiHostReady");
        plugin.disable();
    }

    @Test
    void pluginContributesButtonsTogglesConcurrentFlyoutsAndCleansUpOnDisable() {
        final List<PaletteTabInfo> tabs = List.of(
                new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER),
                new PaletteTabInfo("native.tool", "Tool Details", false, PaletteTabInfo.Kind.TOOL_DETAILS),
                new PaletteTabInfo("turboism:demo:main", "Turboism", true, PaletteTabInfo.Kind.CUSTOM));
        final AtomicInteger openCount = new AtomicInteger();
        final AtomicInteger closeCount = new AtomicInteger();
        final AtomicBoolean toolbarClosed = new AtomicBoolean();
        final AtomicReference<VerticalToolbarContribution> activeToolbar = new AtomicReference<>();
        final AtomicReference<PaletteFlyoutRequest> lastOpenedRequest = new AtomicReference<>();

        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" -> tabs;
                    case "openPaletteFlyout" -> {
                        lastOpenedRequest.set((PaletteFlyoutRequest) args[0]);
                        openCount.incrementAndGet();
                        yield (Registration) closeCount::incrementAndGet;
                    }
                    case "contributeVerticalToolbar" -> {
                        activeToolbar.set((VerticalToolbarContribution) args[0]);
                        toolbarClosed.set(false);
                        yield (Registration) () -> toolbarClosed.set(true);
                    }
                    default -> null;
                });
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final PluginContext context = stubContext(uiHost, actions);

        final PaletteFlyoutPlugin plugin = new PaletteFlyoutPlugin();
        plugin.init(context);
        plugin.enable();

        assertNotNull(activeToolbar.get());
        assertEquals(
                VerticalToolbarContribution.VerticalSide.RIGHT,
                activeToolbar.get().side());
        assertEquals(3, activeToolbar.get().buttons().size());
        assertEquals(3, actions.size());

        final VerticalToolbarContribution.ToolButton deformerButton =
                activeToolbar.get().buttons().get(0);
        final VerticalToolbarContribution.ToolButton toolButton =
                activeToolbar.get().buttons().get(1);

        // Open Deformer flyout
        actions.get(deformerButton.actionId()).handler().accept(null);
        assertEquals("native.deformer", lastOpenedRequest.get().paletteId());
        assertEquals(1, openCount.get());
        assertEquals(0, closeCount.get());

        // Open Tool Details concurrently without closing Deformer
        actions.get(toolButton.actionId()).handler().accept(null);
        assertEquals("native.tool", lastOpenedRequest.get().paletteId());
        assertEquals(2, openCount.get());
        assertEquals(0, closeCount.get());

        // Clicking Tool Details again dismisses only Tool Details
        actions.get(toolButton.actionId()).handler().accept(null);
        assertEquals(1, closeCount.get());

        // Disable cleans up remaining open flyouts, toolbar, and actions
        plugin.disable();
        assertEquals(2, closeCount.get());
        assertTrue(toolbarClosed.get());
        assertTrue(actions.isEmpty());
    }

    @Test
    void groupSettingsCreateAssignDeleteHideAndAutoRemoveEmptyGroups() {
        final List<PaletteTabInfo> tabs = List.of(
                new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER),
                new PaletteTabInfo("native.param", "Parameter", false, PaletteTabInfo.Kind.PARAMETER),
                new PaletteTabInfo("native.tool", "Tool Details", false, PaletteTabInfo.Kind.TOOL_DETAILS));
        final AtomicInteger closeCount = new AtomicInteger();
        final List<VerticalToolbarContribution> activeToolbars = new ArrayList<>();
        final List<SettingsContribution> contributedSettings = new ArrayList<>();
        final Map<String, String> storedConfig = new LinkedHashMap<>();

        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" -> tabs;
                    case "openPaletteFlyout" -> (Registration) closeCount::incrementAndGet;
                    case "contributeVerticalToolbar" -> {
                        final VerticalToolbarContribution contribution = (VerticalToolbarContribution) args[0];
                        activeToolbars.add(contribution);
                        yield (Registration) () -> activeToolbars.remove(contribution);
                    }
                    case "contributeSettings" -> {
                        final SettingsContribution contribution = (SettingsContribution) args[0];
                        contributedSettings.add(contribution);
                        yield (Registration) () -> contributedSettings.remove(contribution);
                    }
                    default -> null;
                });
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final PluginContext context = stubContext(uiHost, actions, storedConfig);

        final PaletteFlyoutPlugin plugin = new PaletteFlyoutPlugin();
        plugin.init(context);
        plugin.enable();

        // Default: all tabs belong to Group 1 (one toolbar contribution, no Delete Group dropdown).
        assertEquals(1, activeToolbars.size());
        assertEquals(
                PaletteFlyoutPlugin.toolbarIdForGroup(1), activeToolbars.get(0).contributionId());
        assertEquals(3, activeToolbars.get(0).buttons().size());

        final SettingsControl.Choice paramChoice = findChoiceByLabel(contributedSettings, "Parameter");
        assertEquals("1", paramChoice.binding().read());

        // Assign Parameter to Group 2 explicitly.
        paramChoice.binding().write("2");
        assertEquals(2, activeToolbars.size());
        assertEquals(
                PaletteFlyoutPlugin.toolbarIdForGroup(1), activeToolbars.get(0).contributionId());
        assertEquals(2, activeToolbars.get(0).buttons().size());
        assertEquals(
                PaletteFlyoutPlugin.toolbarIdForGroup(2), activeToolbars.get(1).contributionId());
        assertEquals(1, activeToolbars.get(1).buttons().size());
        assertEquals("Parameter", activeToolbars.get(1).buttons().get(0).tooltipKey());

        // Assigning Tool Details to Group 2 shares Group 2 cleanly with Parameter.
        findChoiceByLabel(contributedSettings, "Tool Details").binding().write("2");
        assertEquals(2, activeToolbars.size());
        assertEquals(2, activeToolbars.get(1).buttons().size());

        // Moving both back to Group 1 empties Group 2, so Group 2 is removed automatically.
        findChoiceByLabel(contributedSettings, "Parameter").binding().write("1");
        findChoiceByLabel(contributedSettings, "Tool Details").binding().write("1");
        assertEquals(1, activeToolbars.size());
        assertEquals(3, activeToolbars.get(0).buttons().size());

        // Assign Parameter to Group 2, then delete Group 2 via the Delete Group selector.
        findChoiceByLabel(contributedSettings, "Parameter").binding().write("2");
        assertEquals(2, activeToolbars.size());
        final SettingsControl.Choice deleteGroupChoice = contributedSettings.stream()
                .map(SettingsContribution::control)
                .filter(SettingsControl.Choice.class::isInstance)
                .map(SettingsControl.Choice.class::cast)
                .filter(choice -> "palette-flyout.delete-group".equals(choice.id()))
                .findFirst()
                .orElseThrow();
        assertTrue(
                deleteGroupChoice.binding().defaultValue().isEmpty(),
                "delete-group action control must not declare a persistent default");
        final SettingsControl.Choice parameterChoice = findChoiceByLabel(contributedSettings, "Parameter");
        assertEquals(
                Optional.of(Integer.toString(PaletteFlyoutSettings.DEFAULT_GROUP)),
                parameterChoice.binding().defaultValue());
        deleteGroupChoice.binding().write("2");
        assertEquals(1, activeToolbars.size());
        assertEquals(3, activeToolbars.get(0).buttons().size());

        // Hiding Deformer closes its open flyout and removes its sidebar button.
        final VerticalToolbarContribution.ToolButton deformerButton =
                activeToolbars.get(0).buttons().get(0);
        actions.get(deformerButton.actionId()).handler().accept(null);
        findChoiceByLabel(contributedSettings, "Deformer").binding().write(PaletteFlyoutSettings.HIDDEN_VALUE);
        assertEquals(1, closeCount.get());
        assertEquals(2, activeToolbars.get(0).buttons().size());

        plugin.disable();
        assertTrue(contributedSettings.isEmpty());
    }

    @Test
    void viewOptionSettingsContributeTogglesAndReopenOpenFlyoutsWithUpdatedRequest() {
        final List<PaletteTabInfo> tabs =
                List.of(new PaletteTabInfo("native.param", "Parameter", false, PaletteTabInfo.Kind.PARAMETER));
        final List<PaletteFlyoutRequest> openedRequests = new ArrayList<>();
        final AtomicInteger closeCount = new AtomicInteger();
        final List<SettingsContribution> contributedSettings = new ArrayList<>();
        final Map<String, String> storedConfig = new LinkedHashMap<>();

        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" -> tabs;
                    case "openPaletteFlyout" -> {
                        openedRequests.add((PaletteFlyoutRequest) args[0]);
                        yield (Registration) closeCount::incrementAndGet;
                    }
                    case "contributeVerticalToolbar" -> (Registration) () -> {};
                    case "contributeSettings" -> {
                        final SettingsContribution contribution = (SettingsContribution) args[0];
                        contributedSettings.add(contribution);
                        yield (Registration) () -> contributedSettings.remove(contribution);
                    }
                    default -> null;
                });
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final PluginContext context = stubContext(uiHost, actions, storedConfig);

        final PaletteFlyoutPlugin plugin = new PaletteFlyoutPlugin();
        plugin.init(context);
        plugin.enable();

        final List<String> orderedIds = contributedSettings.stream()
                .sorted(java.util.Comparator.comparingInt(c -> c.index().orElse(Integer.MAX_VALUE)))
                .map(SettingsContribution::id)
                .toList();
        assertEquals(
                List.of(
                        "palette-flyout.section.sync",
                        "palette-flyout.sync-scroll-position",
                        "palette-flyout.sync-selection",
                        "palette-flyout.sync-filter",
                        "palette-flyout.sync-expand-state",
                        "palette-flyout.section.groups",
                        "palette-flyout.note",
                        PaletteFlyoutSettings.controlIdFor("native.param")),
                orderedIds);

        final SettingsControl.Toggle scrollToggle =
                findToggleById(contributedSettings, "palette-flyout.sync-scroll-position");
        final SettingsControl.Toggle selectionToggle =
                findToggleById(contributedSettings, "palette-flyout.sync-selection");
        final SettingsControl.Toggle filterToggle = findToggleById(contributedSettings, "palette-flyout.sync-filter");
        final SettingsControl.Toggle expandToggle =
                findToggleById(contributedSettings, "palette-flyout.sync-expand-state");
        assertFalse(scrollToggle.binding().read());
        assertFalse(selectionToggle.binding().read());
        assertFalse(filterToggle.binding().read());
        assertFalse(expandToggle.binding().read());
        assertEquals(Optional.of(Boolean.FALSE), scrollToggle.binding().defaultValue());
        assertEquals(Optional.of(Boolean.FALSE), selectionToggle.binding().defaultValue());
        assertEquals(Optional.of(Boolean.FALSE), filterToggle.binding().defaultValue());
        assertEquals(Optional.of(Boolean.FALSE), expandToggle.binding().defaultValue());

        final String paramActionId = PaletteFlyoutPlugin.ACTION_ID_PREFIX
                + PaletteIconCatalog.buttonIdFor(tabs.get(0).paletteId());
        actions.get(paramActionId).handler().accept(null);
        assertEquals(1, openedRequests.size());
        assertFalse(openedRequests.get(0).syncScrollPosition());
        assertFalse(openedRequests.get(0).syncSelection());
        assertFalse(openedRequests.get(0).syncFilter());
        assertFalse(openedRequests.get(0).syncExpandState());

        scrollToggle.binding().write(true);
        assertEquals("true", storedConfig.get(PaletteFlyoutSettings.SYNC_SCROLL_KEY));
        assertEquals(1, closeCount.get());
        assertEquals(2, openedRequests.size());
        assertTrue(openedRequests.get(1).syncScrollPosition());

        selectionToggle.binding().write(true);
        assertEquals("true", storedConfig.get(PaletteFlyoutSettings.SYNC_SELECTION_KEY));
        assertEquals(2, closeCount.get());
        assertEquals(3, openedRequests.size());
        assertTrue(openedRequests.get(2).syncSelection());

        filterToggle.binding().write(true);
        assertEquals("true", storedConfig.get(PaletteFlyoutSettings.SYNC_FILTER_KEY));
        assertEquals(3, closeCount.get());
        assertEquals(4, openedRequests.size());
        assertTrue(openedRequests.get(3).syncFilter());

        expandToggle.binding().write(true);
        assertEquals("true", storedConfig.get(PaletteFlyoutSettings.SYNC_EXPAND_KEY));
        assertEquals(4, closeCount.get());
        assertEquals(5, openedRequests.size());
        assertTrue(openedRequests.get(4).syncExpandState());

        scrollToggle.binding().write(scrollToggle.binding().defaultValue().orElseThrow());
        selectionToggle.binding().write(selectionToggle.binding().defaultValue().orElseThrow());
        filterToggle.binding().write(filterToggle.binding().defaultValue().orElseThrow());
        expandToggle.binding().write(expandToggle.binding().defaultValue().orElseThrow());
        assertFalse(scrollToggle.binding().read());
        assertFalse(selectionToggle.binding().read());
        assertFalse(filterToggle.binding().read());
        assertFalse(expandToggle.binding().read());

        plugin.disable();
    }

    private static SettingsControl.Toggle findToggleById(
            final List<SettingsContribution> contributions, final String id) {
        return contributions.stream()
                .map(SettingsContribution::control)
                .filter(SettingsControl.Toggle.class::isInstance)
                .map(SettingsControl.Toggle.class::cast)
                .filter(toggle -> id.equals(toggle.id()))
                .findFirst()
                .orElseThrow();
    }

    private static SettingsControl.Choice findChoiceByLabel(
            final List<SettingsContribution> contributions, final String label) {
        return contributions.stream()
                .map(SettingsContribution::control)
                .filter(SettingsControl.Choice.class::isInstance)
                .map(SettingsControl.Choice.class::cast)
                .filter(choice -> label.equals(choice.label()))
                .findFirst()
                .orElseThrow();
    }

    private static PluginContext stubContext(
            final UiHostCapabilityService uiHost, final Map<String, ActionRegistry.Action> actions) {
        return stubContext(uiHost, actions, new LinkedHashMap<>());
    }

    private static PluginContext stubContext(
            final UiHostCapabilityService uiHost,
            final Map<String, ActionRegistry.Action> actions,
            final Map<String, String> storedConfig) {
        final DisposableScope scope = new DisposableScope();
        final PluginConfigRegistry config = (PluginConfigRegistry) Proxy.newProxyInstance(
                PluginConfigRegistry.class.getClassLoader(),
                new Class<?>[] {PluginConfigRegistry.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "readScope", "writeScope" -> (Registration) () -> {};
                    case "readString" -> Optional.ofNullable(storedConfig.get(args[1]));
                    case "writeString" -> {
                        storedConfig.put((String) args[1], (String) args[2]);
                        yield null;
                    }
                    default -> null;
                });
        final ActionRegistry actionRegistry = (ActionRegistry) Proxy.newProxyInstance(
                ActionRegistry.class.getClassLoader(), new Class<?>[] {ActionRegistry.class}, (proxy, method, args) -> {
                    if ("register".equals(method.getName())) {
                        final String id = (String) args[0];
                        final ActionRegistry.Action action = (ActionRegistry.Action) args[1];
                        actions.put(id, action);
                        return (Registration) () -> actions.remove(id);
                    }
                    return null;
                });
        final PluginServiceDirectory services = (PluginServiceDirectory) Proxy.newProxyInstance(
                PluginServiceDirectory.class.getClassLoader(),
                new Class<?>[] {PluginServiceDirectory.class},
                (proxy, method, args) -> {
                    if ("require".equals(method.getName()) && args[0] == UiHostCapabilityService.class) {
                        return uiHost;
                    }
                    if ("find".equals(method.getName()) && args[0] == UiHostCapabilityService.class) {
                        return Optional.of(uiHost);
                    }
                    return null;
                });
        final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(),
                new Class<?>[] {PluginLogger.class},
                (proxy, method, args) -> null);
        final PluginLocalization localization = (PluginLocalization) Proxy.newProxyInstance(
                PluginLocalization.class.getClassLoader(),
                new Class<?>[] {PluginLocalization.class},
                (proxy, method, args) -> {
                    if ("format".equals(method.getName())) {
                        return args[0] + ":" + args[1];
                    }
                    if ("text".equals(method.getName())) {
                        return String.valueOf(args[0]);
                    }
                    return "";
                });
        final PluginTaskScheduler tasks = (PluginTaskScheduler) Proxy.newProxyInstance(
                PluginTaskScheduler.class.getClassLoader(),
                new Class<?>[] {PluginTaskScheduler.class},
                (proxy, method, args) -> {
                    if ("isAvailable".equals(method.getName())) {
                        return false;
                    }
                    return null;
                });
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "services" -> services;
                    case "actions" -> actionRegistry;
                    case "config" -> config;
                    case "logger" -> logger;
                    case "localization" -> localization;
                    case "tasks" -> tasks;
                    case "disposableScope" -> scope;
                    default -> null;
                });
    }
}

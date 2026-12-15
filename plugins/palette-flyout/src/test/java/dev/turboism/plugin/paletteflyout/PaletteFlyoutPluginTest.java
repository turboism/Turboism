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
    void visibilitySettingsFilterSidebarButtonsAndCloseHiddenFlyouts() {
        final List<PaletteTabInfo> tabs = List.of(
                new PaletteTabInfo("native.deformer", "Deformer", false, PaletteTabInfo.Kind.DEFORMER),
                new PaletteTabInfo("native.tool", "Tool Details", false, PaletteTabInfo.Kind.TOOL_DETAILS));
        final AtomicInteger closeCount = new AtomicInteger();
        final AtomicReference<VerticalToolbarContribution> activeToolbar = new AtomicReference<>();
        final List<SettingsContribution> contributedSettings = new ArrayList<>();
        final Map<String, String> storedConfig = new LinkedHashMap<>();

        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "listPaletteTabs" -> tabs;
                    case "openPaletteFlyout" -> (Registration) closeCount::incrementAndGet;
                    case "contributeVerticalToolbar" -> {
                        activeToolbar.set((VerticalToolbarContribution) args[0]);
                        yield (Registration) () -> {};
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

        assertEquals(2, activeToolbar.get().buttons().size());
        final SettingsControl.Toggle deformerToggle = contributedSettings.stream()
                .map(SettingsContribution::control)
                .filter(SettingsControl.Toggle.class::isInstance)
                .map(SettingsControl.Toggle.class::cast)
                .filter(toggle -> "Deformer".equals(toggle.label()))
                .findFirst()
                .orElseThrow();
        assertTrue(deformerToggle.binding().read());

        // Open Deformer flyout, then hide Deformer in settings: flyout closes and button disappears.
        final VerticalToolbarContribution.ToolButton deformerButton =
                activeToolbar.get().buttons().get(0);
        actions.get(deformerButton.actionId()).handler().accept(null);
        deformerToggle.binding().write(false);

        assertFalse(deformerToggle.binding().read());
        assertEquals(1, closeCount.get());
        assertEquals(1, activeToolbar.get().buttons().size());
        assertEquals("Tool Details", activeToolbar.get().buttons().get(0).tooltipKey());

        // Re-enabling Deformer restores the button in sorted order.
        deformerToggle.binding().write(true);
        assertEquals(2, activeToolbar.get().buttons().size());
        assertEquals("Deformer", activeToolbar.get().buttons().get(0).tooltipKey());

        plugin.disable();
        assertTrue(contributedSettings.isEmpty());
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

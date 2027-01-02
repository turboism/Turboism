package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.sdk.ui.settings.SettingsTab;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.shell.service.MainToolbarHomeEntryService;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.ui.menu.TopMenuText;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.Container;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Tests for Requirement B:
 * - Top-level menu branded "Turboism" across all runtime locales;
 * - Top-level menu item structure and ordering;
 * - Dedicated Plugin Settings window routing and control isolation.
 */
class PluginMenuAndSettingsWindowTest {

    @Test
    void topLevelMenuIsBrandedTurboismInAllLocales() {
        assertEquals("Turboism", TopMenuText.sharedRootLabel(Locale.ENGLISH));
        assertEquals("Turboism", TopMenuText.sharedRootLabel(Locale.SIMPLIFIED_CHINESE));
        assertEquals("Turboism", TopMenuText.sharedRootLabel(Locale.TRADITIONAL_CHINESE));
        assertEquals("Turboism", TopMenuText.sharedRootLabel(Locale.JAPANESE));
        assertEquals("Turboism", TopMenuText.sharedRootLabel(Locale.KOREAN));
    }

    @Test
    void menuItemsStructureAndOrderingMatchRedesign() {
        final List<String> registered = new ArrayList<>();
        final MenuRegistry menus = contribution -> {
            registered.add(contribution.menuPath() + ":" + contribution.actionId() + ":" + contribution.order());
            return () -> {};
        };

        final PluginLocalization i18n = stubLocalization();
        final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> null);
        final MainToolbarRegistry mainToolbar = (MainToolbarRegistry) Proxy.newProxyInstance(
                MainToolbarRegistry.class.getClassLoader(),
                new Class<?>[] {MainToolbarRegistry.class},
                (proxy, method, args) -> null);

        final MainToolbarHomeEntryService service = new MainToolbarHomeEntryService(uiHost, mainToolbar, menus, i18n);

        service.registerPluginMarketMenu();
        service.registerPluginManagementMenu();
        service.registerPluginSettingsMenu();
        service.registerSettingsMenu();
        service.registerKeybindingsMenu();
        service.registerLogsMenu();
        service.registerAboutMenu();

        assertEquals(
                List.of(
                        "Turboism/Plugin Market…:turboism.core.market.open:10",
                        "Turboism/Manage Plugins…:turboism.core.plugins.open:11",
                        "Turboism/Plugin Settings…:turboism.core.plugin-settings.open:12",
                        "Turboism/Settings:turboism.core.settings.open:21",
                        "Turboism/Keybindings:turboism.core.keybindings.open:22",
                        "Turboism/Logs:turboism.core.logs.open:23",
                        "Turboism/About:turboism.core.about.open:90"),
                registered);
    }

    @Test
    void dedicatedPluginSettingsWindowRendersOnlyExternalPluginSettings() {
        final SettingsContributionStore store = new SettingsContributionStore();

        // Framework contribution
        store.register(
                CorePluginManagement.CORE_PLUGIN_ID,
                new SettingsContribution(
                        "core.jvm",
                        new SettingsTab("startup", "Startup"),
                        new SettingsControl.Toggle(
                                "core.toggle", "Enable Core Feature", SettingsBinding.of(() -> true, v -> {}))));

        // External plugin contribution
        final AtomicBoolean pluginSettingSaved = new AtomicBoolean(false);
        store.register(
                "dev.turboism.plugin.mcp",
                new SettingsContribution(
                        "mcp.port",
                        new SettingsTab("mcp", "MCP Configuration"),
                        new SettingsControl.Toggle(
                                "mcp.enabled",
                                "Enable MCP Server",
                                SettingsBinding.of(() -> false, pluginSettingSaved::set))));

        // Contributing plugin ids must exclude framework core
        assertEquals(List.of("dev.turboism.plugin.mcp"), store.contributingPluginIds());

        // Snapshot for external plugin must contain only that plugin's tab
        final var mcpTabs = store.snapshotForPlugin("dev.turboism.plugin.mcp");
        assertEquals(1, mcpTabs.size());
        assertEquals("mcp", mcpTabs.get(0).id());

        // Snapshot for framework must contain only framework tab
        final var frameworkTabs = store.snapshotFramework();
        assertEquals(1, frameworkTabs.size());
        assertEquals("startup", frameworkTabs.get(0).id());
    }

    @Test
    void pluginSettingsWindowGroupsSectionNotesIntoCollapsibleSections() throws Exception {
        final SettingsTab tab = new SettingsTab("demo", "Demo");
        final List<SettingsControl> controls = List.of(
                new SettingsControl.Note("demo.section.first", "First Section"),
                new SettingsControl.Toggle("demo.toggle", "Toggle A", SettingsBinding.of(() -> true, ignored -> {})),
                new SettingsControl.Note("demo.helper-note", "Helper caption"),
                new SettingsControl.Note("demo.section.second", "Second Section"),
                new SettingsControl.Text("demo.text", "Field B", 20, SettingsBinding.of(() -> "ok", ignored -> {})));
        final SettingsSnapshot.Tab snapshot = new SettingsSnapshot.Tab(
                tab.id(),
                tab.title(),
                OptionalInt.empty(),
                controls.stream()
                        .map(control -> new SettingsSnapshot.Entry(
                                "dev.turboism.plugin.demo", new SettingsContribution(control.id(), tab, control)))
                        .toList());
        final CorePluginManagement mgmt = (CorePluginManagement) Proxy.newProxyInstance(
                CorePluginManagement.class.getClassLoader(),
                new Class<?>[] {CorePluginManagement.class},
                (proxy, method, args) -> List.of());
        final PluginSettingsWindow.ControlRenderer renderer = (owner, panel, row, control) -> {
            if (control instanceof SettingsControl.Toggle toggle) {
                ShellWindowHost.addFormRow(panel, row, new JCheckBox(toggle.label()), new JLabel());
            } else {
                ShellWindowHost.addFormRow(panel, row, new JLabel(control.label()), new JLabel());
            }
            return () -> true;
        };
        final PluginSettingsWindow window = new PluginSettingsWindow(stubLocalization(), null, mgmt, renderer);
        final Method render =
                PluginSettingsWindow.class.getDeclaredMethod("renderPluginTabs", JDialog.class, List.class, List.class);
        render.setAccessible(true);

        SwingUtilities.invokeAndWait(() -> {
            try {
                final List<BooleanSupplier> saves = new ArrayList<>();
                final JPanel container = (JPanel) render.invoke(window, null, List.of(snapshot), saves);
                assertEquals(3, saves.size(), "only non-section controls should register save callbacks");
                final JScrollPane scroll = assertInstanceOf(JScrollPane.class, container.getComponent(0));
                final JPanel form = (JPanel) ((Container) scroll.getViewport().getView()).getComponent(0);
                final List<JPanel> sections = new ArrayList<>();
                for (var child : form.getComponents()) {
                    if (child instanceof JPanel panel && panel.getBorder() != null) {
                        sections.add(panel);
                    }
                }
                assertEquals(2, sections.size(), "expected two collapsible sections");
                final JPanel firstContent = (JPanel) sections.get(0).getComponent(0);
                assertTrue(firstContent.getComponentCount() >= 4, "first section should hold toggle + helper note");
                final JPanel secondContent = (JPanel) sections.get(1).getComponent(0);
                assertTrue(secondContent.getComponentCount() >= 2, "second section should hold text field");
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
    }

    @Test
    void singlePluginModalDialogRendersIdenticalSectionsAndSavesBindings() throws Exception {
        final SettingsContributionStore store = new SettingsContributionStore();
        final SettingsTab tab = new SettingsTab("protected-export", "Protected Export");
        final AtomicBoolean savedToggle = new AtomicBoolean(false);
        store.register(
                "dev.turboism.plugin.protected-export",
                new SettingsContribution(
                        "protected-export.section.first",
                        tab,
                        OptionalInt.of(10),
                        new SettingsControl.Note("protected-export.section.first", "Section One")));
        store.register(
                "dev.turboism.plugin.protected-export",
                new SettingsContribution(
                        "protected-export.visible-watermark-enabled",
                        tab,
                        OptionalInt.of(20),
                        new SettingsControl.Toggle(
                                "protected-export.visible-watermark-enabled",
                                "Visible Watermark",
                                SettingsBinding.of(() -> false, savedToggle::set))));
        store.register(
                "dev.turboism.plugin.protected-export",
                new SettingsContribution(
                        "protected-export.section.second",
                        tab,
                        OptionalInt.of(30),
                        new SettingsControl.Note("protected-export.section.second", "Section Two")));
        store.register(
                "dev.turboism.plugin.protected-export",
                new SettingsContribution(
                        "protected-export.visible-watermark-color",
                        tab,
                        OptionalInt.of(40),
                        new SettingsControl.Text(
                                "protected-export.visible-watermark-color",
                                "Color",
                                10,
                                SettingsBinding.of(() -> "#E02424", ignored -> {}))));

        final CorePluginManagement mgmt = (CorePluginManagement) Proxy.newProxyInstance(
                CorePluginManagement.class.getClassLoader(),
                new Class<?>[] {CorePluginManagement.class},
                (proxy, method, args) -> List.of());
        final PluginSettingsWindow.ControlRenderer renderer = (owner, panel, row, control) -> {
            if (control instanceof SettingsControl.Toggle toggle) {
                final JCheckBox box = new JCheckBox(
                        toggle.label(), Boolean.TRUE.equals(toggle.binding().read()));
                box.setName(toggle.id());
                ShellWindowHost.addFormRow(panel, row, box, new JLabel());
                return () -> {
                    toggle.binding().write(box.isSelected());
                    return true;
                };
            }
            ShellWindowHost.addFormRow(panel, row, new JLabel(control.label()), new JLabel());
            return () -> true;
        };
        final PluginSettingsWindow window = new PluginSettingsWindow(stubLocalization(), store, mgmt, renderer);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog modal = window.createModalDialogForPlugin(null, "dev.turboism.plugin.protected-export");
            if (modal == null) {
                return; // Headless JVM returns null from TurboismWindowFactory.
            }
            try {
                assertTrue(modal.isModal(), "single-plugin settings popup must be modal");
                assertEquals(PluginSettingsWindow.SINGLE_PLUGIN_DIALOG_NAME, modal.getName());
                final JCheckBox toggleBox = findCheckBoxByName(modal, "protected-export.visible-watermark-enabled");
                assertTrue(toggleBox != null, "rendered toggle must appear inside single-plugin modal");
                toggleBox.setSelected(true);
                final javax.swing.JButton okButton = findButtonByText(modal, "common.ok");
                assertTrue(okButton != null, "OK button must exist in modal footer");
                okButton.doClick();
                assertTrue(savedToggle.get(), "clicking OK must persist updated plugin settings");
            } finally {
                modal.dispose();
            }
        });
    }

    @Test
    void pluginSettingsWindowsNeverCallPluginsOnEdtAndUpdateDisplayNamesAsync() throws Exception {
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                "dev.turboism.plugin.demo",
                new SettingsContribution(
                        "demo.toggle",
                        new SettingsTab("demo", "Demo Tab"),
                        new SettingsControl.Toggle(
                                "demo.toggle", "Toggle", SettingsBinding.of(() -> false, ignored -> {}))));

        final AtomicBoolean calledOnEdt = new AtomicBoolean(false);
        final java.util.concurrent.CountDownLatch pluginsEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releasePlugins = new java.util.concurrent.CountDownLatch(1);
        final CorePluginManagement mgmt = (CorePluginManagement) Proxy.newProxyInstance(
                CorePluginManagement.class.getClassLoader(),
                new Class<?>[] {CorePluginManagement.class},
                (proxy, method, args) -> {
                    if ("plugins".equals(method.getName())) {
                        if (SwingUtilities.isEventDispatchThread()) {
                            calledOnEdt.set(true);
                        }
                        pluginsEntered.countDown();
                        releasePlugins.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        return List.of(new CorePluginManagement.PluginInfo(
                                "dev.turboism.plugin.demo",
                                "Friendly Demo Plugin",
                                "1.0.0",
                                "",
                                "ENABLED",
                                "ENABLED",
                                false,
                                java.util.Optional.empty(),
                                "other",
                                List.of()));
                    }
                    return null;
                });

        final java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            final PluginSettingsWindow window = new PluginSettingsWindow(
                    stubLocalization(), store, mgmt, (owner, panel, row, control) -> () -> true, executor);
            final java.util.concurrent.atomic.AtomicReference<JDialog> modalRef =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final java.util.concurrent.atomic.AtomicReference<JDialog> unifiedRef =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final Method createDialog =
                    PluginSettingsWindow.class.getDeclaredMethod("createDialog", java.util.Optional.class);
            createDialog.setAccessible(true);

            SwingUtilities.invokeAndWait(() -> {
                try {
                    final JDialog unified = (JDialog) createDialog.invoke(window, java.util.Optional.empty());
                    unifiedRef.set(unified);
                    final JDialog modal = window.createModalDialogForPlugin(null, "dev.turboism.plugin.demo");
                    modalRef.set(modal);
                    if (modal != null) {
                        assertTrue(
                                modal.getTitle().startsWith("Demo Tab"),
                                "modal must open immediately with fallback tab title");
                    }
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });

            if (unifiedRef.get() == null && modalRef.get() == null) {
                return; // Headless JVM returns null dialogs.
            }

            assertTrue(
                    pluginsEntered.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "background metadata lookup must start off the EDT");
            assertTrue(!calledOnEdt.get(), "plugins.plugins() must never be called on the Swing EDT");
            releasePlugins.countDown();

            // Wait for background executor to finish both lookups, then flush the EDT.
            executor.submit(() -> {}).get(5, java.util.concurrent.TimeUnit.SECONDS);
            SwingUtilities.invokeAndWait(() -> {
                if (modalRef.get() != null) {
                    assertTrue(
                            modalRef.get().getTitle().startsWith("Friendly Demo Plugin"),
                            "modal title must update asynchronously once metadata loads: "
                                    + modalRef.get().getTitle());
                    modalRef.get().dispose();
                }
                if (unifiedRef.get() != null) {
                    final javax.swing.JList<?> list = findList(unifiedRef.get());
                    assertTrue(list != null && list.getModel().getSize() == 1);
                    assertTrue(
                            list.getModel().getElementAt(0).toString().contains("Friendly Demo Plugin"),
                            "unified list display name must update asynchronously");
                    unifiedRef.get().dispose();
                }
            });
            assertTrue(!calledOnEdt.get(), "plugins.plugins() must never be called on the Swing EDT");
        } finally {
            releasePlugins.countDown();
            executor.shutdownNow();
        }
    }

    private static javax.swing.JList<?> findList(final Container root) {
        for (var component : root.getComponents()) {
            if (component instanceof javax.swing.JList<?> list) {
                return list;
            }
            if (component instanceof Container nested) {
                final javax.swing.JList<?> found = findList(nested);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JCheckBox findCheckBoxByName(final Container root, final String name) {
        for (var component : root.getComponents()) {
            if (component instanceof JCheckBox box && name.equals(box.getName())) {
                return box;
            }
            if (component instanceof Container nested) {
                final JCheckBox found = findCheckBoxByName(nested, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static javax.swing.JButton findButtonByText(final Container root, final String text) {
        for (var component : root.getComponents()) {
            if (component instanceof javax.swing.JButton button && text.equals(button.getText())) {
                return button;
            }
            if (component instanceof Container nested) {
                final javax.swing.JButton found = findButtonByText(nested, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static PluginLocalization stubLocalization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(String key) {
                return switch (key) {
                    case "main-toolbar.menu-root.label" -> "Turboism";
                    case "main-toolbar.market-menu.label" -> "Plugin Market…";
                    case "main-toolbar.plugins-menu.label" -> "Manage Plugins…";
                    case "main-toolbar.plugin-settings-menu.label" -> "Plugin Settings…";
                    case "main-toolbar.settings-menu.label" -> "Settings";
                    case "main-toolbar.logs-menu.label" -> "Logs";
                    case "main-toolbar.keybindings-menu.label" -> "Keybindings";
                    case "main-toolbar.about-menu.label" -> "About";
                    default -> key;
                };
            }

            @Override
            public String format(String key, Object... arguments) {
                return text(key);
            }

            @Override
            public boolean contains(String key) {
                return true;
            }
        };
    }
}

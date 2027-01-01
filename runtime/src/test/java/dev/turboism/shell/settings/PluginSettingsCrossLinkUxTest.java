package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import dev.turboism.shell.management.PluginManagementWindows;
import dev.turboism.shell.market.PluginMarketWindow;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.ui.panel.CollapsibleSection;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.table.TableColumnModel;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies contextual Settings bridges across Installed Plugins, Details, and Plugin Market,
 * live search / no-flash display names / cross-tab validation / Apply feedback / actionable empty
 * state in Plugin Settings, 6-column table sizing, and collapsed technical Details metadata.
 */
class PluginSettingsCrossLinkUxTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @TempDir
    Path tempHome;

    @Test
    void installedPluginsAndDetailsSettingsButtonsEnableOnlyWhenPluginContributesSettings() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                "dev.turboism.configurable",
                new SettingsContribution(
                        "cfg.toggle",
                        new SettingsTab("cfg", "Configurable Settings"),
                        new SettingsControl.Toggle("cfg.toggle", "Enable", SettingsBinding.of(() -> true, v -> {}))));

        final List<CorePluginManagement.PluginInfo> list = List.of(
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.configurable",
                        "Configurable Plugin",
                        "1.2.0",
                        "Has settings",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of("mesh")),
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.plain",
                        "Plain Plugin",
                        "1.0.0",
                        "No settings",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()));

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows =
                    new PluginManagementWindows(host, i18n, store, stubManagement(list));
            SwingUtilities.invokeAndWait(() -> {
                final JDialog pluginsDialog = windows.createPluginsDialog();
                try {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    final JButton settingsButton = (JButton) get(windows, "settingsButton");

                    // 8 sized columns (including compact Enabled checkbox) that fit within 960px.
                    assertEquals(PluginManagementWindows.PluginTableModel.COLUMN_COUNT, table.getColumnCount());
                    final TableColumnModel cols = table.getColumnModel();
                    int totalPreferred = 0;
                    for (int i = 0; i < cols.getColumnCount(); i++) {
                        final int expectedMin = i == PluginManagementWindows.PluginTableModel.COLUMN_ENABLED ? 50 : 65;
                        assertTrue(cols.getColumn(i).getMinWidth() >= expectedMin);
                        totalPreferred += cols.getColumn(i).getPreferredWidth();
                    }
                    assertTrue(totalPreferred <= 960, "column preferred widths must fit 960px dialog");

                    model.setPlugins(list);
                    assertFalse(settingsButton.isEnabled(), "no selection -> Settings disabled");

                    table.setRowSelectionInterval(0, 0);
                    assertTrue(settingsButton.isEnabled(), "configurable plugin -> Settings enabled");

                    table.setRowSelectionInterval(1, 1);
                    assertFalse(settingsButton.isEnabled(), "plain plugin -> Settings disabled");
                } finally {
                    pluginsDialog.dispose();
                }

                final JDialog configurableDetails =
                        windows.createPluginDetailsDialog(CorePluginManagement.PluginDetails.summary(list.get(0)));
                try {
                    final JButton detailsSettings = findButtonByName(configurableDetails, "plugins.settings");
                    assertNotNull(detailsSettings);
                    assertTrue(detailsSettings.isEnabled());
                } finally {
                    configurableDetails.dispose();
                }

                final JDialog plainDetails =
                        windows.createPluginDetailsDialog(CorePluginManagement.PluginDetails.summary(list.get(1)));
                try {
                    final JButton detailsSettings = findButtonByName(plainDetails, "plugins.settings");
                    assertNotNull(detailsSettings);
                    assertFalse(detailsSettings.isEnabled());
                } finally {
                    plainDetails.dispose();
                }
            });
        }
    }

    @Test
    void detailsDialogCollapsesTechnicalSectionByDefaultAndLocalizesEventImportSuffixes() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization ja =
                loadLocalization("META-INF/turboism/i18n/messages_ja.properties", Locale.JAPANESE);
        final CorePluginManagement.PluginInfo info = new CorePluginManagement.PluginInfo(
                "dev.turboism.events",
                "Event Plugin",
                "2.0.0",
                "Emits and consumes events",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "integration",
                List.of("events"));
        final CorePluginManagement.PluginDetails details = new CorePluginManagement.PluginDetails(
                info,
                "[0.68.0,1.0.0)",
                List.of(new CorePluginManagement.Author("Turboism", Optional.empty())),
                "Apache-2.0",
                Optional.of("https://turboism.dev"),
                List.of(),
                List.of(),
                List.of("events"),
                false,
                "swing",
                List.of("dev.turboism.EventsPlugin"),
                List.of("META-INF/events"),
                "dev.turboism.events.messages",
                List.of("en", "ja"),
                List.of(),
                List.of(
                        new CorePluginManagement.EventImport("provider.a", "ready", "1.0", "ReadyEvent", true),
                        new CorePluginManagement.EventImport("provider.b", "hint", "1.0", "HintEvent", false)),
                Optional.empty());

        final String formattedImports = PluginManagementWindows.formatEventImports(ja, details.eventImports());
        assertTrue(formattedImports.contains("必須"), "required suffix must be localized in Japanese");
        assertTrue(formattedImports.contains("任意"), "optional suffix must be localized in Japanese");
        assertFalse(formattedImports.contains(" required"), "hardcoded English required suffix must not appear");
        assertFalse(formattedImports.contains(" optional"), "hardcoded English optional suffix must not appear");

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows =
                    new PluginManagementWindows(host, ja, List::of, stubManagement(List.of(info)));
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createPluginDetailsDialog(details);
                try {
                    final JPanel techSection = findPanelByName(dialog, "plugins.details.technical-section");
                    assertNotNull(techSection, "technical manifest section must exist");
                    assertFalse(
                            techSection.getComponent(0).isVisible(),
                            "technical manifest section must be collapsed by default");
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void pluginMarketRendersSettingsButtonOnlyForInstalledConfigurablePlugins() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final CorePluginManagement.PluginInfo installedConfigurable = new CorePluginManagement.PluginInfo(
                "dev.turboism.plugin.cfg",
                "Configurable",
                "1.0.0",
                "Desc",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "modeling",
                List.of());
        final CorePluginManagement.PluginInfo installedPlain = new CorePluginManagement.PluginInfo(
                "dev.turboism.plugin.plain",
                "Plain",
                "1.0.0",
                "Desc",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "modeling",
                List.of());

        try (var management = new RuntimePluginManagementService(
                tempHome, Optional::empty, () -> List.of(installedConfigurable, installedPlain))) {
            final PluginMarketService market = management.marketService();
            final PluginCatalog.CatalogPlugin cfgCatalog = catalogPlugin("dev.turboism.plugin.cfg", "Configurable");
            final PluginCatalog.CatalogPlugin plainCatalog = catalogPlugin("dev.turboism.plugin.plain", "Plain");
            final PluginCatalog.CatalogPlugin remoteCatalog = catalogPlugin("dev.turboism.plugin.remote", "Remote");
            final PluginCatalog catalog = new PluginCatalog(
                    PluginCatalog.FORMAT,
                    2,
                    1,
                    Instant.now(),
                    "0".repeat(64),
                    "test-key",
                    List.of(cfgCatalog, plainCatalog, remoteCatalog));
            final PluginMarketService.MarketSnapshot snapshot =
                    market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final AtomicReference<String> openedPluginId = new AtomicReference<>();
            final AtomicReference<Window> openedOwner = new AtomicReference<>();
            final PluginMarketWindow marketWindow = new PluginMarketWindow(
                    i18n, market, management, Locale.ENGLISH, "dev.turboism.plugin.cfg"::equals, (owner, pluginId) -> {
                        openedOwner.set(owner);
                        openedPluginId.set(pluginId);
                    });

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = (JDialog) invoke(marketWindow, "createDialog");
                try {
                    set(marketWindow, "dialog", dialog);
                    set(marketWindow, "snapshot", snapshot);
                    final JPanel detailContainer = (JPanel) get(marketWindow, "detailContainer");

                    invoke(marketWindow, "updateDetailPane", PluginCatalog.CatalogPlugin.class, cfgCatalog);
                    final JButton cfgBtn = findButtonByName(detailContainer, "market.action.settings");
                    assertNotNull(cfgBtn, "installed configurable plugin must show Settings button");
                    assertTrue(cfgBtn.isEnabled());
                    cfgBtn.doClick();
                    assertEquals("dev.turboism.plugin.cfg", openedPluginId.get());
                    assertEquals(dialog, openedOwner.get());

                    invoke(marketWindow, "updateDetailPane", PluginCatalog.CatalogPlugin.class, plainCatalog);
                    assertNull(
                            findButtonByName(detailContainer, "market.action.settings"),
                            "installed plugin without settings must omit Settings button");

                    invoke(marketWindow, "updateDetailPane", PluginCatalog.CatalogPlugin.class, remoteCatalog);
                    assertNull(
                            findButtonByName(detailContainer, "market.action.settings"),
                            "not-installed plugin must omit Settings button");
                } finally {
                    if (dialog != null) {
                        dialog.dispose();
                    }
                }
            });
        }
    }

    @Test
    void pluginSettingsSearchNoRawIdFlashValidationNavigationApplyFeedbackAndEmptyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);

        // 1. Actionable empty state when zero plugins contribute settings.
        final AtomicBoolean openedPlugins = new AtomicBoolean();
        final AtomicBoolean openedMarket = new AtomicBoolean();
        final PluginSettingsWindow emptyWindow = new PluginSettingsWindow(
                i18n,
                new SettingsContributionStore(),
                stubManagement(List.of()),
                (owner, panel, row, control) -> () -> true,
                null,
                () -> openedPlugins.set(true),
                () -> openedMarket.set(true));
        SwingUtilities.invokeAndWait(() -> {
            final JDialog emptyDialog = (JDialog) invoke(emptyWindow, "createDialog", Optional.class, Optional.empty());
            try {
                final JButton pluginsBtn = findButtonByName(emptyDialog, "plugin-settings.empty.open-plugins");
                final JButton marketBtn = findButtonByName(emptyDialog, "plugin-settings.empty.open-market");
                assertNotNull(pluginsBtn);
                assertNotNull(marketBtn);
                pluginsBtn.doClick();
                marketBtn.doClick();
                assertTrue(openedPlugins.get());
                assertTrue(openedMarket.get());
            } finally {
                emptyDialog.dispose();
            }
        });

        // 2. Non-empty settings window: no raw-ID flash, live search, cross-plugin/tab validation navigation, Apply
        // feedback.
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                "dev.turboism.alpha",
                new SettingsContribution(
                        "alpha.toggle",
                        new SettingsTab("alpha.general", "Alpha General"),
                        new SettingsControl.Toggle(
                                "alpha.toggle", "Alpha Toggle", SettingsBinding.of(() -> true, v -> {}))));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.first",
                        new SettingsTab("beta.basic", "Beta Basic", OptionalInt.of(1)),
                        new SettingsControl.Toggle(
                                "beta.first", "Beta Basic", SettingsBinding.of(() -> true, v -> {}))));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.failing",
                        new SettingsTab("beta.advanced", "Beta Advanced", OptionalInt.of(2)),
                        new SettingsControl.Text(
                                "beta.failing", "Port", 10, SettingsBinding.of(() -> "bad", v -> {}))));

        final AtomicBoolean allowBetaSave = new AtomicBoolean(false);
        final PluginSettingsWindow.ControlRenderer renderer = (owner, panel, row, control) -> {
            ShellWindowHost.addFormRow(panel, row, new JLabel(control.label()), new JLabel());
            if ("beta.failing".equals(control.id())) {
                return allowBetaSave::get;
            }
            return () -> true;
        };
        final PluginSettingsWindow window =
                new PluginSettingsWindow(i18n, store, stubManagement(List.of()), renderer, null, null, null);
        // Seed cache for alpha only; beta falls back to its first tab title ("Beta Basic") instead of raw ID.
        window.cachePluginDisplayNames(List.of(new CorePluginManagement.PluginInfo(
                "dev.turboism.alpha",
                "Alpha Tools",
                "1.0.0",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "modeling",
                List.of())));

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = (JDialog) invoke(window, "createDialog", Optional.class, Optional.empty());
            try {
                final JList<?> list = findComponent(dialog, JList.class);
                final JTextField search = findTextFieldByName(dialog, PluginSettingsWindow.SEARCH_FIELD_NAME);
                final ActionFeedback feedback = findComponent(dialog, ActionFeedback.class);
                final JButton applyButton = findButtonByText(dialog, i18n.text("common.apply"));
                assertNotNull(list);
                assertNotNull(search);
                assertNotNull(feedback);
                assertNotNull(applyButton);

                // Immediate display names with no raw-ID flash.
                assertEquals(2, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Alpha Tools"));
                assertTrue(list.getModel().getElementAt(1).toString().contains("Beta Basic"));

                // Search by tab title ("Advanced") filters down to Beta.
                search.setText("Advanced");
                assertEquals(1, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Beta Basic"));

                // Search by plugin ID ("dev.turboism.alpha") filters down to Alpha (hiding Beta).
                search.setText("dev.turboism.alpha");
                assertEquals(1, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Alpha Tools"));

                // Trigger Apply while Beta is filtered out and its second tab fails validation.
                applyButton.doClick();
                assertEquals("", search.getText(), "validation failure on hidden plugin must clear search filter");
                assertEquals(2, list.getModel().getSize());
                assertEquals(1, list.getSelectedIndex(), "sidebar must switch to failing plugin");
                final JTabbedPane betaTabs = findComponent(dialog, JTabbedPane.class);
                assertNotNull(betaTabs);
                assertEquals(1, betaTabs.getSelectedIndex(), "inner tabbed pane must switch to failing tab");
                assertEquals(i18n.text("plugin-settings.validation-failed"), feedback.statusText());

                // Unmatched query shows zero entries, then Apply after fixing succeeds and shows confirmation.
                search.setText("does-not-match-anything");
                assertEquals(0, list.getModel().getSize());
                search.setText("");
                assertEquals(2, list.getModel().getSize());

                allowBetaSave.set(true);
                applyButton.doClick();
                assertEquals(i18n.text("plugin-settings.saved"), feedback.statusText());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void pluginSettingsSearchMatchesControlsSectionsNotesChoicesAndHighlightsNavigation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);

        final SettingsContributionStore store = new SettingsContributionStore();
        // Single-tab plugin with a collapsible section.
        final SettingsTab alphaTab = new SettingsTab("alpha.general", "Alpha General");
        store.register(
                "dev.turboism.alpha",
                new SettingsContribution(
                        "section.render",
                        alphaTab,
                        OptionalInt.of(1),
                        new SettingsControl.Note("section.render", "Rendering Pipeline")));
        store.register(
                "dev.turboism.alpha",
                new SettingsContribution(
                        "alpha.accel",
                        alphaTab,
                        OptionalInt.of(2),
                        new SettingsControl.Toggle(
                                "alpha.accel", "Hardware Sync Acceleration", SettingsBinding.of(() -> true, v -> {}))));

        // Multi-tab plugin with a collapsible section on the second tab containing Text, Note, and Choice.
        final SettingsTab betaBasic = new SettingsTab("beta.basic", "Beta Basic", OptionalInt.of(1));
        final SettingsTab betaAdvanced = new SettingsTab("beta.advanced", "Beta Advanced", OptionalInt.of(2));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.autosave",
                        betaBasic,
                        OptionalInt.of(1),
                        new SettingsControl.Toggle(
                                "beta.autosave", "Auto Save", SettingsBinding.of(() -> true, v -> {}))));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "section.network",
                        betaAdvanced,
                        OptionalInt.of(1),
                        new SettingsControl.Note("section.network", "Network Proxy")));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.port",
                        betaAdvanced,
                        OptionalInt.of(2),
                        new SettingsControl.Text(
                                "beta.port", "Proxy Sync Port", 10, SettingsBinding.of(() -> "8080", v -> {}))));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.tls-note",
                        betaAdvanced,
                        OptionalInt.of(3),
                        new SettingsControl.Note("beta.tls-note", "Requires restart for TLS certificates")));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.protocol",
                        betaAdvanced,
                        OptionalInt.of(4),
                        new SettingsControl.Choice(
                                "beta.protocol",
                                "Transport Protocol",
                                List.of(
                                        new SettingsControl.Option("tcp", "Standard TCP"),
                                        new SettingsControl.Option("quic", "QUIC Experimental")),
                                SettingsBinding.of(() -> "tcp", v -> {}))));

        final List<CorePluginManagement.PluginInfo> resolvedPlugins = List.of(
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.alpha",
                        "Alpha Renderer",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "rendering",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.beta",
                        "Beta Networking",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "network",
                        List.of()));

        final List<Runnable> metadataTasks = new ArrayList<>();
        final PluginSettingsWindow.ControlRenderer renderer = (owner, panel, row, control) -> {
            final JLabel label = new JLabel(control.label());
            label.setName("label." + control.id());
            ShellWindowHost.addFormRow(panel, row, label, new JLabel());
            return () -> true;
        };
        final PluginSettingsWindow window = new PluginSettingsWindow(
                i18n, store, stubManagement(resolvedPlugins), renderer, metadataTasks::add, null, null);

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = (JDialog) invoke(window, "createDialog", Optional.class, Optional.empty());
            try {
                final JList<?> list = findComponent(dialog, JList.class);
                final JTextField search = findTextFieldByName(dialog, PluginSettingsWindow.SEARCH_FIELD_NAME);
                final JTabbedPane betaTabs = findComponent(dialog, JTabbedPane.class);
                assertNotNull(list);
                assertNotNull(search);
                assertNotNull(betaTabs);

                final JLabel portLabel = findLabelByName(dialog, "label.beta.port");
                final JLabel noteLabel = findLabelByName(dialog, "label.beta.tls-note");
                final JLabel protocolLabel = findLabelByName(dialog, "label.beta.protocol");
                final JLabel accelLabel = findLabelByName(dialog, "label.alpha.accel");
                assertNotNull(portLabel);
                assertNotNull(noteLabel);
                assertNotNull(protocolLabel);
                assertNotNull(accelLabel);

                final Color originalPortBg = portLabel.getBackground();
                final Border originalPortBorder = portLabel.getBorder();
                final boolean originalPortOpaque = portLabel.isOpaque();

                final JPanel betaSection = findCollapsibleSectionContaining(dialog, portLabel);
                final JPanel alphaSection = findCollapsibleSectionContaining(dialog, accelLabel);
                assertNotNull(betaSection, "Beta collapsible section must exist");
                assertNotNull(alphaSection, "Alpha collapsible section must exist");

                // 1. Control label match switches tab, expands collapsed section, and highlights only matched row.
                betaTabs.setSelectedIndex(0);
                CollapsibleSection.setExpanded(betaSection, false);
                assertFalse(CollapsibleSection.isExpanded(betaSection));

                search.setText("Proxy Sync Port");
                assertEquals(1, list.getModel().getSize());
                assertEquals(1, betaTabs.getSelectedIndex(), "must switch to tab containing matched control");
                assertTrue(CollapsibleSection.isExpanded(betaSection), "must expand collapsed section");
                assertTrue(isSearchHighlighted(portLabel), "matched control label must be highlighted");
                assertFalse(isSearchHighlighted(protocolLabel), "unmatched sibling must not be highlighted");

                // 2. Note description match expands section and highlights Note label.
                CollapsibleSection.setExpanded(betaSection, false);
                search.setText("TLS certificates");
                assertEquals(1, list.getModel().getSize());
                assertEquals(1, betaTabs.getSelectedIndex());
                assertTrue(CollapsibleSection.isExpanded(betaSection));
                assertTrue(isSearchHighlighted(noteLabel), "matched Note label must be highlighted");
                assertFalse(isSearchHighlighted(portLabel), "previous match highlight must be cleared");

                // 3. Choice option label match filters to Beta, switches tab, expands section, highlights Choice row.
                betaTabs.setSelectedIndex(0);
                CollapsibleSection.setExpanded(betaSection, false);
                search.setText("QUIC Experimental");
                assertEquals(1, list.getModel().getSize());
                assertEquals(1, betaTabs.getSelectedIndex());
                assertTrue(CollapsibleSection.isExpanded(betaSection));
                assertTrue(isSearchHighlighted(protocolLabel), "matched Choice row must be highlighted");

                // 4. Collapsible section title match on single-tab plugin expands section and highlights controls.
                CollapsibleSection.setExpanded(alphaSection, false);
                search.setText("Rendering Pipeline");
                assertEquals(1, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Alpha"));
                assertTrue(CollapsibleSection.isExpanded(alphaSection), "single-tab section must expand on match");
                assertTrue(isSearchHighlighted(accelLabel), "control in matched section must be highlighted");

                // 5. Async display-name refresh preserves setting index and highlight state.
                assertFalse(metadataTasks.isEmpty(), "async metadata refresh task should be queued");
                for (Runnable task : metadataTasks) {
                    task.run();
                }
                assertEquals(1, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Alpha Renderer"));
                assertTrue(isSearchHighlighted(accelLabel), "highlight must survive async display-name refresh");

                // 6. Switching plugins while a shared search keyword is active moves highlights to the newly selected
                // plugin.
                search.setText("Sync");
                assertEquals(2, list.getModel().getSize());
                assertTrue(isSearchHighlighted(accelLabel), "initially selected plugin must be highlighted");
                assertFalse(isSearchHighlighted(portLabel));

                list.setSelectedIndex(1);
                assertFalse(isSearchHighlighted(accelLabel), "previous plugin highlight must clear on switch");
                assertTrue(isSearchHighlighted(portLabel), "newly selected plugin match must be highlighted");
                assertEquals(1, betaTabs.getSelectedIndex());

                // 7. Plugin ID-only match does not force tab switch, expand collapsed sections, or highlight controls.
                betaTabs.setSelectedIndex(0);
                CollapsibleSection.setExpanded(betaSection, false);
                search.setText("dev.turboism.beta");
                assertEquals(1, list.getModel().getSize());
                assertEquals(0, betaTabs.getSelectedIndex(), "ID-only match must not force tab switch");
                assertFalse(
                        CollapsibleSection.isExpanded(betaSection), "ID-only match must not expand collapsed sections");
                assertTrue(findHighlightedComponents(dialog).isEmpty(), "ID-only match must not highlight controls");

                // 8. Clearing search restores original background, border, and opaque properties.
                search.setText("Proxy Sync Port");
                assertTrue(isSearchHighlighted(portLabel));
                search.setText("");
                assertTrue(findHighlightedComponents(dialog).isEmpty(), "clearing search must remove all highlights");
                assertEquals(originalPortOpaque, portLabel.isOpaque());
                assertEquals(originalPortBg, portLabel.getBackground());
                assertEquals(originalPortBorder, portLabel.getBorder());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void allSixLocaleBundlesContainAllNewKeys() throws Exception {
        final List<String> requiredKeys = List.of(
                "plugins.settings",
                "plugins.column.status",
                "plugins.status.after-restart",
                "plugins.details.technical-section",
                "plugins.details.event-import.required",
                "plugins.details.event-import.optional",
                "market.action.settings",
                "plugin-settings.search",
                "plugin-settings.search.tooltip",
                "plugin-settings.no-matches",
                "plugin-settings.no-plugins.guidance",
                "plugin-settings.empty.open-plugins",
                "plugin-settings.empty.open-market",
                "plugin-settings.status.hint",
                "plugin-settings.saved",
                "plugin-settings.validation-failed");

        for (final String bundlePath : ALL_BUNDLES) {
            final PluginLocalization i18n = loadLocalization(bundlePath, Locale.ENGLISH);
            for (final String key : requiredKeys) {
                assertTrue(i18n.contains(key), bundlePath + " is missing key " + key);
                assertFalse(i18n.text(key).isBlank(), bundlePath + " has blank value for " + key);
            }
        }
    }

    private static PluginCatalog.CatalogPlugin catalogPlugin(final String id, final String name) {
        final PluginCatalog.CatalogArtifact artifact = new PluginCatalog.CatalogArtifact(
                PluginCatalog.CatalogArtifact.MEDIA_TYPE,
                id + ".jar",
                "https://turboism.dev/" + id + ".jar",
                "0".repeat(64),
                "1".repeat(64),
                1024L);
        final PluginCatalog.CatalogRelease release = new PluginCatalog.CatalogRelease(
                "1.0.0",
                PluginCatalog.CatalogRelease.CHANNEL_STABLE,
                PluginCatalog.CatalogRelease.STATUS_ACTIVE,
                Instant.parse("2026-01-01T00:00:00Z"),
                "modeling",
                List.of("test"),
                "[0.68.0,1.0.0)",
                false,
                List.of(),
                List.of("linux-x64"),
                List.of(),
                List.of(),
                "https://turboism.dev/releases/1.0.0",
                Optional.empty(),
                artifact,
                true,
                PluginCatalog.CatalogRelease.RUNTIME_JAVA);
        return new PluginCatalog.CatalogPlugin(
                id,
                id.replace('.', '-'),
                name,
                "Summary for " + name,
                PluginCatalog.CatalogPlugin.TRUST_OFFICIAL,
                "Turboism",
                "Apache-2.0",
                "https://turboism.dev",
                "https://turboism.dev/support",
                Map.of("en", new PluginCatalog.CatalogLocalization(name, "Summary for " + name)),
                List.of(release));
    }

    private static CorePluginManagement stubManagement(final List<CorePluginManagement.PluginInfo> list) {
        return new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return list;
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String id) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String id, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }
        };
    }

    private static PluginLocalization loadLocalization(final String resourcePath, final Locale locale)
            throws Exception {
        final Properties props = new Properties();
        try (InputStream in =
                PluginSettingsCrossLinkUxTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                return props.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    private static <T extends Component> T findComponent(final Container root, final Class<T> type) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container nested) {
                final T found = findComponent(nested, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JButton findButtonByName(final Container root, final String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && name.equals(button.getName())) {
                return button;
            }
            if (child instanceof Container nested) {
                final JButton found = findButtonByName(nested, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JButton findButtonByText(final Container root, final String text) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && text.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container nested) {
                final JButton found = findButtonByText(nested, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JTextField findTextFieldByName(final Container root, final String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JTextField field && name.equals(field.getName())) {
                return field;
            }
            if (child instanceof Container nested) {
                final JTextField found = findTextFieldByName(nested, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JPanel findPanelByName(final Container root, final String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JPanel panel && name.equals(panel.getName())) {
                return panel;
            }
            if (child instanceof Container nested) {
                final JPanel found = findPanelByName(nested, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JLabel findLabelByName(final Container root, final String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof JLabel label && name.equals(label.getName())) {
                return label;
            }
            if (child instanceof Container nested) {
                final JLabel found = findLabelByName(nested, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JPanel findCollapsibleSectionContaining(final Container root, final Component target) {
        Container current = target.getParent();
        while (current != null && current != root) {
            if (current instanceof JPanel panel
                    && panel.getBorder() != null
                    && panel.getBorder().getClass().getName().contains("CollapsibleTitledBorder")) {
                return panel;
            }
            current = current.getParent();
        }
        return null;
    }

    private static boolean isSearchHighlighted(final JComponent component) {
        return Boolean.TRUE.equals(component.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));
    }

    private static List<JComponent> findHighlightedComponents(final Container root) {
        final List<JComponent> highlighted = new ArrayList<>();
        collectHighlightedComponents(root, highlighted);
        return highlighted;
    }

    private static void collectHighlightedComponents(final Container root, final List<JComponent> out) {
        for (Component child : root.getComponents()) {
            if (child instanceof JComponent jc && isSearchHighlighted(jc)) {
                out.add(jc);
            }
            if (child instanceof Container nested) {
                collectHighlightedComponents(nested, out);
            }
        }
    }

    private static Object get(final Object target, final String name) {
        try {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void set(final Object target, final String name, final Object value) {
        try {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static Object invoke(final Object target, final String name) {
        return invoke(target, name, null, null);
    }

    private static Object invoke(final Object target, final String name, final Class<?> type, final Object arg) {
        try {
            final Method method = type == null
                    ? target.getClass().getDeclaredMethod(name)
                    : target.getClass().getDeclaredMethod(name, type);
            method.setAccessible(true);
            return type == null ? method.invoke(target) : method.invoke(target, arg);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}

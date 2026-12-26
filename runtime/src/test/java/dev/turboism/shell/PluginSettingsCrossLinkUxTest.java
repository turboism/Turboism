package dev.turboism.shell;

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
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, i18n, store, stubManagement(list), (owner, panel, row, control) -> () -> true);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog pluginsDialog = windows.createPluginsDialog();
                try {
                    final JTable table = (JTable) get(windows, "pluginTable");
                    final PluginManagementWindows.PluginTableModel model =
                            (PluginManagementWindows.PluginTableModel) get(windows, "pluginTableModel");
                    final JButton settingsButton = (JButton) get(windows, "settingsButton");

                    // 6 sized columns that fit within 900px.
                    assertEquals(6, table.getColumnCount());
                    final TableColumnModel cols = table.getColumnModel();
                    int totalPreferred = 0;
                    for (int i = 0; i < cols.getColumnCount(); i++) {
                        assertTrue(cols.getColumn(i).getMinWidth() >= 65);
                        totalPreferred += cols.getColumn(i).getPreferredWidth();
                    }
                    assertTrue(totalPreferred <= 900, "column preferred widths must fit 900px dialog");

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
            final PluginManagementWindows windows = new PluginManagementWindows(
                    host, ja, List::of, stubManagement(List.of(info)), (owner, panel, row, control) -> () -> true);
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
    void pluginSettingsSearchIndexesControlsNotesSectionsAndChoiceOptionsWithHighlightNavigation() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);

        final SettingsContributionStore store = new SettingsContributionStore();
        // Single-tab plugin ("dev.turboism.alpha") with a collapsible section and a shared keyword ("shared-mode").
        store.register(
                "dev.turboism.alpha",
                new SettingsContribution(
                        "section.alpha.capture",
                        new SettingsTab("alpha.general", "Alpha General"),
                        OptionalInt.of(1),
                        new SettingsControl.Note("section.alpha.capture", "Capture Pipeline")));
        store.register(
                "dev.turboism.alpha",
                new SettingsContribution(
                        "alpha.shared",
                        new SettingsTab("alpha.general", "Alpha General"),
                        OptionalInt.of(2),
                        new SettingsControl.Toggle(
                                "alpha.shared", "Shared Mode Toggle", SettingsBinding.of(() -> true, v -> {}))));

        // Multi-tab plugin ("dev.turboism.beta") with 2 tabs, a Note, a collapsed section, and a Choice option.
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.first",
                        new SettingsTab("beta.basic", "Beta Basic", OptionalInt.of(1)),
                        OptionalInt.of(1),
                        new SettingsControl.Toggle(
                                "beta.first", "Basic Toggle", SettingsBinding.of(() -> true, v -> {}))));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.note",
                        new SettingsTab("beta.advanced", "Beta Advanced", OptionalInt.of(2)),
                        OptionalInt.of(1),
                        new SettingsControl.Note("beta.note", "Restart renderer after changing shader cache")));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "section.beta.network",
                        new SettingsTab("beta.advanced", "Beta Advanced", OptionalInt.of(2)),
                        OptionalInt.of(2),
                        new SettingsControl.Note("section.beta.network", "Network Diagnostics")));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.transport",
                        new SettingsTab("beta.advanced", "Beta Advanced", OptionalInt.of(2)),
                        OptionalInt.of(3),
                        new SettingsControl.Choice(
                                "beta.transport",
                                "Transport Profile",
                                List.of(
                                        new SettingsControl.Option("balanced", "Balanced Mode"),
                                        new SettingsControl.Option("low_latency", "Ultra Low Latency")),
                                SettingsBinding.of(() -> "balanced", v -> {}))));
        store.register(
                "dev.turboism.beta",
                new SettingsContribution(
                        "beta.shared",
                        new SettingsTab("beta.advanced", "Beta Advanced", OptionalInt.of(2)),
                        OptionalInt.of(4),
                        new SettingsControl.Text(
                                "beta.shared", "Shared Mode Endpoint", 12, SettingsBinding.of(() -> "", v -> {}))));

        final PluginSettingsWindow.ControlRenderer renderer = (owner, panel, row, control) -> {
            final JLabel label = new JLabel(control.label());
            label.setName("label." + control.id());
            final JLabel value = new JLabel();
            ShellWindowHost.addFormRow(panel, row, label, value);
            return () -> true;
        };

        final List<CorePluginManagement.PluginInfo> pluginInfos = List.of(
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.alpha",
                        "Alpha Capture",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "dev.turboism.beta",
                        "Beta Engine",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()));

        final PluginSettingsWindow window =
                new PluginSettingsWindow(i18n, store, stubManagement(pluginInfos), renderer, Runnable::run, null, null);
        window.cachePluginDisplayNames(List.of(pluginInfos.get(0)));

        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = (JDialog) invoke(window, "createDialog", Optional.class, Optional.empty());
            try {
                final JList<?> list = findComponent(dialog, JList.class);
                final JTextField search = findTextFieldByName(dialog, PluginSettingsWindow.SEARCH_FIELD_NAME);
                final JTabbedPane betaTabs = findComponent(dialog, JTabbedPane.class);
                assertNotNull(list);
                assertNotNull(search);
                assertNotNull(betaTabs);

                final JLabel alphaToggleLabel = findLabelByName(dialog, "label.alpha.shared");
                final JLabel betaNoteLabel = findLabelByName(dialog, "label.beta.note");
                final JLabel betaTransportLabel = findLabelByName(dialog, "label.beta.transport");
                final JLabel betaSharedLabel = findLabelByName(dialog, "label.beta.shared");
                assertNotNull(alphaToggleLabel);
                assertNotNull(betaNoteLabel);
                assertNotNull(betaTransportLabel);
                assertNotNull(betaSharedLabel);

                final boolean originalNoteOpaque = betaNoteLabel.isOpaque();
                final Color originalNoteBg = betaNoteLabel.getBackground();
                final Border originalNoteBorder = betaNoteLabel.getBorder();

                final JPanel alphaSection = findCollapsibleSectionContaining(alphaToggleLabel);
                final JPanel betaSection = findCollapsibleSectionContaining(betaTransportLabel);
                assertNotNull(alphaSection);
                assertNotNull(betaSection);

                // 1. Search by Note text matches Beta, switches to tab 1, highlights the Note label.
                betaTabs.setSelectedIndex(0);
                search.setText("shader cache");
                assertEquals(1, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Beta"));
                assertEquals(1, betaTabs.getSelectedIndex(), "matching Note must switch to its tab");
                assertEquals(
                        Boolean.TRUE,
                        betaNoteLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY),
                        "matching Note label must be highlighted");
                assertEquals(
                        ShellThemeTokens.segmentActiveBadge(ShellThemeTokens.isDark(betaNoteLabel))
                                .background(),
                        betaNoteLabel.getBackground());
                assertNull(betaTransportLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));

                // 2. Clearing search restores original background, border, opacity, and highlight marker.
                search.setText("");
                assertEquals(2, list.getModel().getSize());
                assertNull(betaNoteLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));
                assertEquals(originalNoteOpaque, betaNoteLabel.isOpaque());
                assertEquals(originalNoteBg, betaNoteLabel.getBackground());
                assertEquals(originalNoteBorder, betaNoteLabel.getBorder());

                // 3. Collapsed section expands when searching by section title ("Diagnostics").
                betaTabs.setSelectedIndex(0);
                CollapsibleSection.setExpanded(betaSection, false);
                assertFalse(betaSection.getComponent(0).isVisible());
                search.setText("Diagnostics");
                assertEquals(1, list.getModel().getSize());
                assertEquals(1, betaTabs.getSelectedIndex());
                assertTrue(betaSection.getComponent(0).isVisible(), "collapsed section must expand on title match");
                assertEquals(
                        Boolean.TRUE,
                        betaTransportLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));
                assertEquals(
                        Boolean.TRUE,
                        betaSharedLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));

                // 4. Collapsed section expands when searching by Choice option label ("Ultra Low Latency").
                search.setText("");
                betaTabs.setSelectedIndex(0);
                CollapsibleSection.setExpanded(betaSection, false);
                assertFalse(betaSection.getComponent(0).isVisible());
                search.setText("Ultra Low Latency");
                assertEquals(1, list.getModel().getSize());
                assertEquals(1, betaTabs.getSelectedIndex());
                assertTrue(betaSection.getComponent(0).isVisible(), "collapsed section must expand on Choice option");
                assertEquals(
                        Boolean.TRUE,
                        betaTransportLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));
                assertNull(betaSharedLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));

                // 5. Single-tab plugin expands collapsed section and highlights matched control.
                search.setText("");
                CollapsibleSection.setExpanded(alphaSection, false);
                assertFalse(alphaSection.getComponent(0).isVisible());
                search.setText("Capture Pipeline");
                assertEquals(1, list.getModel().getSize());
                assertTrue(list.getModel().getElementAt(0).toString().contains("Alpha Capture"));
                assertTrue(alphaSection.getComponent(0).isVisible(), "single-tab plugin section must expand");
                assertEquals(
                        Boolean.TRUE,
                        alphaToggleLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));

                // 6. Switching plugins while a shared setting query is active transfers highlights & expands section.
                search.setText("");
                CollapsibleSection.setExpanded(alphaSection, false);
                CollapsibleSection.setExpanded(betaSection, false);
                betaTabs.setSelectedIndex(0);
                search.setText("Shared Mode");
                assertEquals(2, list.getModel().getSize());
                assertEquals(0, list.getSelectedIndex());
                assertTrue(alphaSection.getComponent(0).isVisible());
                assertEquals(
                        Boolean.TRUE,
                        alphaToggleLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));
                assertNull(betaSharedLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));

                list.setSelectedIndex(1);
                assertNull(
                        alphaToggleLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY),
                        "switching plugin must clear previous plugin highlights");
                assertEquals(1, betaTabs.getSelectedIndex(), "switching plugin must jump to matching tab");
                assertTrue(betaSection.getComponent(0).isVisible(), "switching plugin must expand matching section");
                assertEquals(
                        Boolean.TRUE,
                        betaSharedLabel.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY));

                // 7. Plugin-name/ID-only match does not force tab switching or highlight controls.
                search.setText("");
                list.setSelectedIndex(1);
                betaTabs.setSelectedIndex(1);
                search.setText("dev.turboism.beta");
                assertEquals(1, list.getModel().getSize());
                assertEquals(1, betaTabs.getSelectedIndex(), "ID-only match must preserve current tab");
                assertTrue(
                        findHighlightedComponents(dialog).isEmpty(),
                        "ID-only match must not highlight any setting controls");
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

    private static JPanel findCollapsibleSectionContaining(final Component target) {
        Container current = target.getParent();
        while (current != null) {
            if (current instanceof JPanel panel
                    && panel.getBorder() != null
                    && panel.getBorder().getClass().getSimpleName().equals("CollapsibleTitledBorder")) {
                return panel;
            }
            current = current.getParent();
        }
        return null;
    }

    private static List<JComponent> findHighlightedComponents(final Container root) {
        final List<JComponent> found = new ArrayList<>();
        collectHighlightedComponents(root, found);
        return found;
    }

    private static void collectHighlightedComponents(final Container root, final List<JComponent> found) {
        for (Component child : root.getComponents()) {
            if (child instanceof JComponent component
                    && Boolean.TRUE.equals(
                            component.getClientProperty(PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY))) {
                found.add(component);
            }
            if (child instanceof Container nested) {
                collectHighlightedComponents(nested, found);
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

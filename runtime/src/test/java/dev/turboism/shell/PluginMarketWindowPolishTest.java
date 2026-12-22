package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.pluginmanagement.PendingPluginOperations;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.PluginCatalogStateStore;
import dev.turboism.pluginmanagement.PluginCatalogVerifier;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginMarketWindowPolishTest {

    @TempDir
    Path home;

    @Test
    void darkAndLightThemesApplyHighContrastBadgesAndThemedReadme() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");

        final Object oldPanelBg = UIManager.get("Panel.background");
        final Object oldPanelFg = UIManager.get("Panel.foreground");
        final Object oldEditorBg = UIManager.get("EditorPane.background");
        final Object oldEditorFg = UIManager.get("EditorPane.foreground");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installedPlugins());
                var market = createMarketService(mgmt)) {
            final CatalogPlugin official =
                    plugin("dev.turboism.mesh", "mesh-relaxer", "Mesh Relaxer", true, "modeling", true);
            final CatalogPlugin thirdParty =
                    plugin("com.studio.rig", "auto-rig", "Auto Rig Helper", false, "workflow", false);
            final PluginCatalog catalog = catalogOf(official, thirdParty);
            final MarketSnapshot snap =
                    market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            // Dark theme check
            UIManager.put("Panel.background", new Color(0x1f, 0x1f, 0x23));
            UIManager.put("Panel.foreground", new Color(0xe3, 0xe2, 0xe6));
            UIManager.put("EditorPane.background", new Color(0x12, 0x13, 0x16));
            UIManager.put("EditorPane.foreground", new Color(0xe3, 0xe2, 0xe6));

            final var darkWindow = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(darkWindow, "createDialog");
                try {
                    final JEditorPane readme = (JEditorPane) get(darkWindow, "readmePane");
                    readme.setBackground(new Color(0x12, 0x13, 0x16));
                    readme.setForeground(new Color(0xe3, 0xe2, 0xe6));
                    invoke(darkWindow, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");

                    invoke(darkWindow, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, thirdParty);
                    final JPanel detail = (JPanel) get(darkWindow, "detailContainer");
                    final JLabel trust = findLabelByText(detail, "Third-party");
                    final JLabel hotReload = findLabelByText(detail, "Restart required");
                    assertNotNull(trust);
                    assertNotNull(hotReload);
                    assertTrue(trust.isOpaque());
                    assertTrue(hotReload.isOpaque());
                    assertTrue(
                            PluginMarketWindow.isDarkBackground(trust.getBackground()),
                            "Dark badge must not use pastel bg");
                    assertTrue(
                            PluginMarketWindow.isDarkBackground(hotReload.getBackground()),
                            "Dark hot-reload badge must not use pastel bg");
                    assertTrue(contrastRatio(trust.getForeground(), trust.getBackground()) >= 4.5);
                    assertTrue(contrastRatio(hotReload.getForeground(), hotReload.getBackground()) >= 4.5);
                    assertTrue(readme.getText().contains("#121316"), "README HTML must use dark pane background");
                    assertTrue(readme.getText().contains("#8ab4f8"), "README HTML must use dark link color");

                    invoke(darkWindow, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, official);
                    final JLabel officialTrust = findLabelByText(detail, "Official");
                    final JLabel supportedHot = findLabelByText(detail, "Supported");
                    assertNotNull(officialTrust);
                    assertNotNull(supportedHot);
                    assertTrue(contrastRatio(officialTrust.getForeground(), officialTrust.getBackground()) >= 4.5);
                    assertTrue(contrastRatio(supportedHot.getForeground(), supportedHot.getBackground()) >= 4.5);
                } finally {
                    dlg.dispose();
                }
            });

            // Light theme check
            UIManager.put("Panel.background", new Color(0xf5, 0xf5, 0xf5));
            UIManager.put("Panel.foreground", new Color(0x20, 0x21, 0x24));
            UIManager.put("EditorPane.background", Color.WHITE);
            UIManager.put("EditorPane.foreground", new Color(0x20, 0x21, 0x24));

            final var lightWindow = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(lightWindow, "createDialog");
                try {
                    final JEditorPane readme = (JEditorPane) get(lightWindow, "readmePane");
                    readme.setBackground(Color.WHITE);
                    readme.setForeground(new Color(0x20, 0x21, 0x24));
                    invoke(
                            lightWindow,
                            "applySnapshot",
                            new Class<?>[] {MarketSnapshot.class, String.class},
                            snap,
                            " ");
                    invoke(lightWindow, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, thirdParty);
                    final JPanel detail = (JPanel) get(lightWindow, "detailContainer");
                    final JLabel trust = findLabelByText(detail, "Third-party");
                    final JLabel hotReload = findLabelByText(detail, "Restart required");
                    assertNotNull(trust);
                    assertNotNull(hotReload);
                    assertTrue(contrastRatio(trust.getForeground(), trust.getBackground()) >= 4.5);
                    assertTrue(contrastRatio(hotReload.getForeground(), hotReload.getBackground()) >= 4.5);
                    assertTrue(readme.getText().contains("#ffffff"), "README HTML must use light pane background");
                    assertTrue(readme.getText().contains("#155dfc"), "README HTML must use light link color");
                } finally {
                    dlg.dispose();
                }
            });
        } finally {
            UIManager.put("Panel.background", oldPanelBg);
            UIManager.put("Panel.foreground", oldPanelFg);
            UIManager.put("EditorPane.background", oldEditorBg);
            UIManager.put("EditorPane.foreground", oldEditorFg);
        }
    }

    @Test
    void readmeHyperlinkListenerOpensHttpLinksAndAlertsOnFailure() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = createMarketService(mgmt)) {
            final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            final List<String> opened = new ArrayList<>();
            final AtomicInteger alerts = new AtomicInteger();
            window.linkOpener = url -> {
                opened.add(url);
                return url.startsWith("https://ok.");
            };
            window.openFailureNotifier = alerts::incrementAndGet;

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(window, "createDialog");
                try {
                    final JEditorPane readme = (JEditorPane) get(window, "readmePane");
                    final HyperlinkListener[] listeners = readme.getHyperlinkListeners();
                    assertTrue(listeners.length > 0, "readmePane must register a HyperlinkListener");
                    final HyperlinkEvent okEvent = new HyperlinkEvent(
                            readme, HyperlinkEvent.EventType.ACTIVATED, new URL("https://ok.example.com/docs"));
                    for (HyperlinkListener l : listeners) l.hyperlinkUpdate(okEvent);
                    assertEquals(List.of("https://ok.example.com/docs"), opened);
                    assertEquals(0, alerts.get());

                    final HyperlinkEvent failEvent = new HyperlinkEvent(
                            readme, HyperlinkEvent.EventType.ACTIVATED, new URL("https://fail.example.com/docs"));
                    for (HyperlinkListener l : listeners) l.hyperlinkUpdate(failEvent);
                    assertEquals(1, alerts.get(), "Failed link open must show localized alert");

                    // Non-HTTP scheme with real ShellWindowHost.openHttpLink must be blocked and alert
                    window.linkOpener = ShellWindowHost::openHttpLink;
                    final HyperlinkEvent fileEvent =
                            new HyperlinkEvent(readme, HyperlinkEvent.EventType.ACTIVATED, null, "file:///etc/passwd");
                    for (HyperlinkListener l : listeners) l.hyperlinkUpdate(fileEvent);
                    assertEquals(2, alerts.get(), "Non-HTTP link must be rejected and alert");
                } catch (Exception e) {
                    throw new AssertionError(e);
                } finally {
                    dlg.dispose();
                }
            });
        }
    }

    @Test
    void sourceColumnHeaderColumnSevenWidthLocalizedCategoriesAndEmptyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = createMarketService(mgmt)) {
            final CatalogPlugin knownCat = plugin("dev.turboism.flow", "flow", "Flow Helper", true, "workflow", true);
            final CatalogPlugin unknownCat =
                    plugin("com.other.custom", "custom", "Custom Tool", false, "custom-experimental", true);
            final PluginCatalog catalog = catalogOf(knownCat, unknownCat);
            final MarketSnapshot snap =
                    market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(window, "createDialog");
                try {
                    final JTable table = (JTable) get(window, "table");
                    final var model = (PluginMarketWindow.MarketTableModel) get(window, "tableModel");
                    assertEquals("Source", model.getColumnName(5));
                    assertTrue(
                            table.getColumnModel().getColumn(6).getPreferredWidth() >= 100,
                            "Column 7 (index 6) must have an explicit preferred width");

                    invoke(window, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");

                    // Localized category & raw fallback in table
                    assertEquals("Workflow", model.getValueAt(0, 3));
                    assertEquals("custom-experimental", model.getValueAt(1, 3));

                    // Localized category in dropdown
                    final JComboBox<?> categoryCombo = (JComboBox<?>) get(window, "categoryCombo");
                    final List<String> comboLabels = new ArrayList<>();
                    for (int i = 0; i < categoryCombo.getItemCount(); i++) {
                        comboLabels.add(categoryCombo.getItemAt(i).toString());
                    }
                    assertTrue(comboLabels.contains("Workflow"));
                    assertTrue(comboLabels.contains("custom-experimental"));

                    // Localized category in detail pane
                    invoke(window, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, knownCat);
                    final JPanel detail = (JPanel) get(window, "detailContainer");
                    assertNotNull(findLabelByText(detail, "[Workflow]"));

                    invoke(window, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, unknownCat);
                    assertNotNull(findLabelByText(detail, "[custom-experimental]"));

                    // Filter by localized category
                    for (int i = 0; i < categoryCombo.getItemCount(); i++) {
                        if ("Workflow".equals(categoryCombo.getItemAt(i).toString())) {
                            categoryCombo.setSelectedIndex(i);
                            break;
                        }
                    }
                    assertEquals(1, table.getRowCount());

                    // Filter to zero results -> market.status.empty
                    final JTextField searchField = (JTextField) get(window, "searchField");
                    searchField.setText("does-not-exist-anywhere");
                    assertEquals(0, table.getRowCount());
                    assertNotNull(
                            findLabelByText(detail, "No plugins found matching current filter."),
                            "Empty filter result must display market.status.empty in detailContainer");
                } finally {
                    dlg.dispose();
                }
            });
        }
    }

    @Test
    void installedPluginShowsReadmeLoadingStateBeforeResolution() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installedPlugins());
                var market = createMarketService(mgmt)) {
            final CatalogPlugin installed =
                    plugin("dev.turboism.mesh", "mesh-relaxer", "Mesh Relaxer", true, "modeling", true);
            final MarketSnapshot snap =
                    market.snapshot(catalogOf(installed)).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(window, "createDialog");
                try {
                    invoke(window, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");
                    invoke(window, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, installed);
                    final JEditorPane readme = (JEditorPane) get(window, "readmePane");
                    assertTrue(
                            readme.getText().contains("Loading README"),
                            "Installed plugin must display market.readme.loading while loadReadme runs");
                } finally {
                    dlg.dispose();
                }
            });
        }
    }

    @Test
    void operationFailureUsesFormatterAndShowsIndeterminateProgressBar() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = createMarketService(mgmt)) {
            final CatalogPlugin p = plugin("dev.turboism.mesh", "mesh-relaxer", "Mesh Relaxer", true, "modeling", true);
            final MarketSnapshot snap =
                    market.snapshot(catalogOf(p)).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            final CompletableFuture<OperationResult> pending = new CompletableFuture<>();
            final JDialog[] holder = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    holder[0] = (JDialog) invoke(window, "createDialog");
                    invoke(window, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");
                    final JProgressBar progress = (JProgressBar) get(window, "progressBar");
                    assertTrue(progress.isIndeterminate());
                    assertFalse(progress.isVisible());

                    invoke(window, "runOperation", new Class<?>[] {CatalogPlugin.class, Supplier.class}, p, (Supplier<
                                    CompletionStage<OperationResult>>)
                            () -> pending);
                    assertTrue(progress.isVisible(), "Progress bar must be visible while operation is active");
                });

                pending.completeExceptionally(new SocketTimeoutException("Read timed out"));
                // Wait for EDT callback
                SwingUtilities.invokeAndWait(() -> {});
                SwingUtilities.invokeAndWait(() -> {
                    final JProgressBar progress = (JProgressBar) get(window, "progressBar");
                    final JLabel status = (JLabel) get(window, "statusLabel");
                    assertFalse(progress.isVisible(), "Progress bar must hide after failure");
                    assertTrue(
                            status.getText().contains("Connection timed out"),
                            "Error must be formatted with UpdateFailureFormatter: " + status.getText());
                    assertFalse(status.getText().contains("SocketTimeoutException"));
                });
            } finally {
                if (holder[0] != null) {
                    SwingUtilities.invokeAndWait(() -> holder[0].dispose());
                }
            }
        }
    }

    @Test
    void uninstallRequiresConfirmationAndCancelsWhenDeclined() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installedPlugins());
                var market = createMarketService(mgmt)) {
            final CatalogPlugin installed =
                    plugin("dev.turboism.mesh", "mesh-relaxer", "Mesh Relaxer", true, "modeling", true);
            final MarketSnapshot snap =
                    market.snapshot(catalogOf(installed)).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            final AtomicReference<String> confirmedName = new AtomicReference<>();
            final AtomicBoolean allowUninstall = new AtomicBoolean(false);
            window.uninstallConfirmer = name -> {
                confirmedName.set(name);
                return allowUninstall.get();
            };

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(window, "createDialog");
                try {
                    invoke(window, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");
                    invoke(window, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, installed);
                    final JPanel detail = (JPanel) get(window, "detailContainer");
                    final JButton uninstallBtn = findButtonByText(detail, "Uninstall");
                    assertNotNull(uninstallBtn);
                    assertTrue(uninstallBtn.isEnabled());

                    // Decline confirmation -> no active operation started
                    uninstallBtn.doClick();
                    assertEquals("Mesh Relaxer", confirmedName.get());
                    final JProgressBar progress = (JProgressBar) get(window, "progressBar");
                    assertFalse(progress.isVisible(), "Declining confirmation must not start uninstall");
                } finally {
                    dlg.dispose();
                }
            });
        }
    }

    @Test
    void quickFilterAndStatusComboStaySynchronized() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installedPlugins());
                var market = createMarketService(mgmt)) {
            final CatalogPlugin installed =
                    plugin("dev.turboism.mesh", "mesh-relaxer", "Mesh Relaxer", true, "modeling", true);
            final CatalogPlugin notInstalled =
                    plugin("com.studio.rig", "auto-rig", "Auto Rig Helper", false, "workflow", true);
            final MarketSnapshot snap = market.snapshot(catalogOf(installed, notInstalled))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);

            final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dlg = (JDialog) invoke(window, "createDialog");
                try {
                    invoke(window, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");
                    final JComboBox<?> statusCombo = (JComboBox<?>) get(window, "statusCombo");
                    final JToggleButton allBtn = (JToggleButton) get(window, "quickAllBtn");
                    final JToggleButton installedBtn = (JToggleButton) get(window, "quickInstalledBtn");
                    final JToggleButton notInstalledBtn = (JToggleButton) get(window, "quickNotInstalledBtn");
                    final JTable table = (JTable) get(window, "table");

                    // Selecting Not Installed in statusCombo selects quickNotInstalledBtn
                    statusCombo.setSelectedIndex(3); // NOT_INSTALLED
                    assertTrue(notInstalledBtn.isSelected());
                    assertEquals(1, table.getRowCount());

                    // Clicking quickInstalledBtn resets statusCombo to All (index 0) and shows installed plugin
                    installedBtn.doClick();
                    assertEquals(0, statusCombo.getSelectedIndex());
                    assertTrue(installedBtn.isSelected());
                    assertEquals(1, table.getRowCount());

                    // Selecting Update Available in statusCombo selects quickInstalledBtn
                    statusCombo.setSelectedIndex(2); // UPDATE_AVAILABLE
                    assertTrue(installedBtn.isSelected());

                    // Selecting Incompatible in statusCombo selects quickAllBtn
                    statusCombo.setSelectedIndex(4); // INCOMPATIBLE
                    assertTrue(allBtn.isSelected());

                    // Clicking quickAllBtn resets statusCombo to All and shows both plugins
                    allBtn.doClick();
                    assertEquals(0, statusCombo.getSelectedIndex());
                    assertEquals(2, table.getRowCount());
                } finally {
                    dlg.dispose();
                }
            });
        }
    }

    @Test
    void renderDarkAndLightVerificationScreenshots() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires AWT display");
        final Object oldPanelBg = UIManager.get("Panel.background");
        final Object oldPanelFg = UIManager.get("Panel.foreground");
        final Object oldLabelFg = UIManager.get("Label.foreground");
        final Object oldViewportBg = UIManager.get("Viewport.background");
        final Object oldBorderTitleFg = UIManager.get("TitledBorder.titleColor");
        final Object oldEditorBg = UIManager.get("EditorPane.background");
        final Object oldEditorFg = UIManager.get("EditorPane.foreground");
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installedPlugins());
                var market = createMarketService(mgmt)) {
            final CatalogPlugin mesh =
                    plugin("dev.turboism.mesh", "mesh-relaxer", "Mesh Relaxer", true, "modeling", true);
            final CatalogPlugin rig = plugin("com.studio.rig", "auto-rig", "Auto Rig Helper", false, "workflow", false);
            final CatalogPlugin atlas =
                    plugin("dev.turboism.atlas", "atlas-inspector", "Atlas Inspector", true, "performance", true);
            final MarketSnapshot snap = market.snapshot(catalogOf(mesh, rig, atlas))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);

            // Dark screenshot
            UIManager.put("Panel.background", new Color(0x1f, 0x1f, 0x23));
            UIManager.put("Panel.foreground", new Color(0xe3, 0xe2, 0xe6));
            UIManager.put("Label.foreground", new Color(0xe3, 0xe2, 0xe6));
            UIManager.put("Viewport.background", new Color(0x12, 0x13, 0x16));
            UIManager.put("TitledBorder.titleColor", new Color(0xc5, 0xc6, 0xd0));
            UIManager.put("EditorPane.background", new Color(0x12, 0x13, 0x16));
            UIManager.put("EditorPane.foreground", new Color(0xe3, 0xe2, 0xe6));
            captureScreenshot(market, mgmt, snap, rig, true, new File("/tmp/plugin-market-dark.png"));

            // Light screenshot
            UIManager.put("Panel.background", new Color(0xf5, 0xf5, 0xf5));
            UIManager.put("Panel.foreground", new Color(0x20, 0x21, 0x24));
            UIManager.put("Label.foreground", oldLabelFg);
            UIManager.put("Viewport.background", oldViewportBg);
            UIManager.put("TitledBorder.titleColor", oldBorderTitleFg);
            UIManager.put("EditorPane.background", Color.WHITE);
            UIManager.put("EditorPane.foreground", new Color(0x20, 0x21, 0x24));
            captureScreenshot(market, mgmt, snap, rig, false, new File("/tmp/plugin-market-light.png"));
        } finally {
            UIManager.put("Panel.background", oldPanelBg);
            UIManager.put("Panel.foreground", oldPanelFg);
            UIManager.put("Label.foreground", oldLabelFg);
            UIManager.put("Viewport.background", oldViewportBg);
            UIManager.put("TitledBorder.titleColor", oldBorderTitleFg);
            UIManager.put("EditorPane.background", oldEditorBg);
            UIManager.put("EditorPane.foreground", oldEditorFg);
        }
    }

    private void captureScreenshot(
            final PluginMarketService market,
            final RuntimePluginManagementService mgmt,
            final MarketSnapshot snap,
            final CatalogPlugin selected,
            final boolean dark,
            final File output)
            throws Exception {
        final var window = new PluginMarketWindow(englishLocalization(), market, mgmt, Locale.ENGLISH);
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dlg = (JDialog) invoke(window, "createDialog");
            try {
                if (dark) {
                    applyDarkSurface(dlg.getContentPane());
                }
                final JEditorPane readme = (JEditorPane) get(window, "readmePane");
                readme.setBackground(dark ? new Color(0x12, 0x13, 0x16) : Color.WHITE);
                readme.setForeground(dark ? new Color(0xe3, 0xe2, 0xe6) : new Color(0x20, 0x21, 0x24));
                dlg.pack();
                dlg.setSize(1050, 680);
                invoke(window, "applySnapshot", new Class<?>[] {MarketSnapshot.class, String.class}, snap, " ");
                invoke(window, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, selected);
                if (dark) {
                    applyDarkSurface(dlg.getContentPane());
                    // Re-render detail pane so badges keep explicit dark colors
                    invoke(window, "updateDetailPane", new Class<?>[] {CatalogPlugin.class}, selected);
                }
                dlg.validate();
                dlg.doLayout();
                dlg.getContentPane().doLayout();
                final BufferedImage img = new BufferedImage(1050, 680, BufferedImage.TYPE_INT_ARGB);
                final Graphics2D g2 = img.createGraphics();
                dlg.getRootPane().printAll(g2);
                g2.dispose();
                ImageIO.write(img, "PNG", output);
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                dlg.dispose();
            }
        });
        assertTrue(output.exists() && output.length() > 0);
    }

    private static void applyDarkSurface(final Component component) {
        if (component instanceof JTable table) {
            table.setBackground(new Color(0x12, 0x13, 0x16));
            table.setForeground(new Color(0xe3, 0xe2, 0xe6));
            table.getTableHeader().setBackground(new Color(0x1f, 0x1f, 0x23));
            table.getTableHeader().setForeground(new Color(0xc5, 0xc6, 0xd0));
        } else if (component instanceof JPanel || component instanceof JLabel) {
            if (!component.isOpaque() || component instanceof JPanel) {
                component.setBackground(new Color(0x1f, 0x1f, 0x23));
                component.setForeground(new Color(0xe3, 0xe2, 0xe6));
            }
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                applyDarkSurface(child);
            }
        }
    }

    private PluginMarketService createMarketService(final RuntimePluginManagementService mgmt) {
        return new PluginMarketService(
                home,
                new PluginCatalogClient(),
                new PluginCatalogVerifier(),
                new PluginCatalogStateStore(home),
                new PendingPluginOperations(home),
                mgmt,
                () -> Optional.of("5.3.04"),
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                ignored -> {});
    }

    private static List<PluginInfo> installedPlugins() {
        return List.of(new PluginInfo(
                "dev.turboism.mesh",
                "Mesh Relaxer",
                "1.4.2",
                "Smooths dense artmesh vertex layouts",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "modeling",
                List.of("mesh")));
    }

    private static PluginCatalog catalogOf(final CatalogPlugin... plugins) {
        return new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(plugins));
    }

    private static CatalogPlugin plugin(
            final String id,
            final String slug,
            final String name,
            final boolean official,
            final String category,
            final boolean hotReload) {
        return new CatalogPlugin(
                id,
                slug,
                name,
                "Summary for " + name,
                official ? "official" : "reviewed-third-party",
                official ? "Turboism Team" : "Kuro Studio",
                "MIT",
                "https://github.com/turboism/" + slug,
                "https://github.com/turboism/" + slug + "/issues",
                Map.of(),
                List.of(new CatalogRelease(
                        "1.4.2",
                        "stable",
                        "active",
                        Instant.now(),
                        category,
                        List.of("rigging", "deformers"),
                        "[0.67.0,1.0.0)",
                        true,
                        List.of("5.3.04"),
                        List.of("windows-x64"),
                        List.of(),
                        List.of(new CatalogPermission("turboism.file.read", "application", "Read files")),
                        "https://turboism.dev/plugins/" + slug,
                        Optional.empty(),
                        new CatalogArtifact(
                                "application/java-archive",
                                slug + ".jar",
                                "https://github.com/turboism/" + slug,
                                "0".repeat(64),
                                "0".repeat(64),
                                1024L),
                        hotReload)));
    }

    private static PluginLocalization englishLocalization() {
        final Map<String, String> messages = Map.ofEntries(
                Map.entry("common.turboism", "Turboism"),
                Map.entry("common.cancel", "Cancel"),
                Map.entry("common.refresh", "Refresh"),
                Map.entry("market.title", "Plugin Market"),
                Map.entry("market.column.source", "Source"),
                Map.entry("market.search", "Search plugins…"),
                Map.entry("market.filter.category", "Category:"),
                Map.entry("market.filter.tag", "Tag:"),
                Map.entry("market.filter.author", "Author:"),
                Map.entry("market.filter.state", "Status:"),
                Map.entry("market.filter.runtime", "Runtime:"),
                Map.entry("market.filter.quick.all", "All"),
                Map.entry("market.filter.quick.installed", "Installed"),
                Map.entry("market.filter.quick.not-installed", "Not Installed"),
                Map.entry("market.state.all", "All"),
                Map.entry("market.state.installed", "Installed"),
                Map.entry("market.state.update-available", "Update Available"),
                Map.entry("market.state.not-installed", "Not Installed"),
                Map.entry("market.state.incompatible", "Incompatible"),
                Map.entry("market.state.load-failed", "Plugin Failed to Load"),
                Map.entry("market.official", "Official"),
                Map.entry("market.third-party", "Third-party"),
                Map.entry("market.hot-reload.supported", "Supported"),
                Map.entry("market.hot-reload.restart-required", "Restart required"),
                Map.entry("market.action.install", "Install"),
                Map.entry("market.action.update", "Update"),
                Map.entry("market.action.uninstall", "Uninstall"),
                Map.entry("market.action.enable", "Enable"),
                Map.entry("market.action.disable", "Disable"),
                Map.entry("market.action.open-browser", "Open in Browser"),
                Map.entry("market.readme.loading", "Loading README…"),
                Map.entry("market.status.loading", "Loading plugin catalog…"),
                Map.entry("market.status.empty", "No plugins found matching current filter."),
                Map.entry("market.status.error", "Failed to load plugin catalog."),
                Map.entry("market.status.install-failed", "Install failed: {0}"),
                Map.entry("updates.install.retry", "Retry"),
                Map.entry("updates.error.timeout", "Connection timed out"),
                Map.entry("plugins.uninstall.confirm", "Uninstall {0}? Plugin settings and data will be kept."),
                Map.entry("plugins.details.name", "Name"),
                Map.entry("plugins.column.runtime", "Runtime"),
                Map.entry("plugins.details.version", "Version"),
                Map.entry("plugins.details.category", "Category"),
                Map.entry("plugins.details.author", "Author"),
                Map.entry("plugins.details.license", "License"),
                Map.entry("plugins.details.tags", "Tags"),
                Map.entry("plugins.details.api", "SDK API compatibility range"),
                Map.entry("plugins.details.state", "Current state"),
                Map.entry("plugins.details.readme", "README"),
                Map.entry("plugins.details.open-failed", "Could not open the external link."),
                Map.entry("plugins.runtime.all", "All"),
                Map.entry("plugins.runtime.java", "Java"),
                Map.entry("plugins.runtime.python", "Python"),
                Map.entry("plugin.category.modeling", "Modeling"),
                Map.entry("plugin.category.workflow", "Workflow"),
                Map.entry("plugin.category.performance", "Performance"));
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return messages.getOrDefault(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                if ("market.stats".equals(key)) {
                    return "Total: " + arguments[0] + " | Installed: " + arguments[1];
                }
                if ("market.stats.filtered".equals(key)) {
                    return "Total: " + arguments[0] + " (" + arguments[2] + " shown) | Installed: " + arguments[1];
                }
                if ("market.status.install-failed".equals(key)) {
                    return "Install failed: " + arguments[0];
                }
                if ("plugins.uninstall.confirm".equals(key)) {
                    return "Uninstall " + arguments[0] + "? Plugin settings and data will be kept.";
                }
                return text(key);
            }

            @Override
            public boolean contains(final String key) {
                return messages.containsKey(key);
            }
        };
    }

    private static double contrastRatio(final Color fg, final Color bg) {
        final double l1 = relativeLuminance(fg);
        final double l2 = relativeLuminance(bg);
        final double lighter = Math.max(l1, l2);
        final double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    private static double relativeLuminance(final Color color) {
        final double r = linearize(color.getRed() / 255.0);
        final double g = linearize(color.getGreen() / 255.0);
        final double b = linearize(color.getBlue() / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(final double channel) {
        return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    private static JLabel findLabelByText(final Container root, final String expected) {
        for (Component child : root.getComponents()) {
            if (child instanceof JLabel label && expected.equals(label.getText())) {
                return label;
            }
            if (child instanceof Container container) {
                final JLabel found = findLabelByText(container, expected);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static JButton findButtonByText(final Container root, final String expected) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton button && expected.equals(button.getText())) {
                return button;
            }
            if (child instanceof Container container) {
                final JButton found = findButtonByText(container, expected);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static Object get(final Object target, final String name) {
        try {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object invoke(final Object target, final String name) {
        return invoke(target, name, new Class<?>[0]);
    }

    private static Object invoke(final Object target, final String name, final Class<?>[] types, final Object... args) {
        try {
            final Method method = target.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}

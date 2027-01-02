package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.config.optimization.OptimizationPreset;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Verifies default-value contracts, single-item & page-level reset-to-defaults, and cross-tab live
 * search across {@link SettingsWindows}, {@link SettingsControlRenderer}, {@link
 * SettingsFooterPanel}, and {@link PluginSettingsWindow}.
 */
class SettingsDefaultsResetAndSearchTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> REQUIRED_KEYS = List.of(
            SettingsControlRenderer.RESET_CONTROL_LABEL_KEY,
            SettingsControlRenderer.RESET_CONTROL_TOOLTIP_KEY,
            SettingsControlRenderer.RESET_CONTROL_MENU_KEY,
            SettingsFooterPanel.RESET_PAGE_LABEL_KEY,
            SettingsFooterPanel.RESET_PAGE_TOOLTIP_KEY,
            SettingsFooterPanel.RESET_PAGE_TOOLTIP_ALREADY_DEFAULT_KEY,
            SettingsFooterPanel.RESET_PAGE_TOOLTIP_NO_DEFAULTS_KEY,
            SettingsFooterPanel.RESET_PAGE_TITLE_KEY,
            SettingsFooterPanel.RESET_PAGE_CONFIRM_KEY,
            SettingsFooterPanel.RESET_PAGE_DONE_KEY,
            "settings.search.placeholder",
            "settings.search.tooltip",
            "settings.search.count",
            "settings.search.no-matches",
            "settings.search.prev",
            "settings.search.next",
            "settings.search.clear");

    @Test
    void allSixLanguageBundlesContainEveryResetAndSearchKey() throws Exception {
        final ClassLoader loader = SettingsDefaultsResetAndSearchTest.class.getClassLoader();
        for (String bundlePath : ALL_BUNDLES) {
            final Properties properties = new Properties();
            try (InputStream stream = loader.getResourceAsStream(bundlePath)) {
                assertNotNull(stream, "Missing bundle: " + bundlePath);
                properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
            for (String key : REQUIRED_KEYS) {
                final String value = properties.getProperty(key);
                assertNotNull(value, "Missing key " + key + " in " + bundlePath);
                assertFalse(value.isBlank(), "Blank value for key " + key + " in " + bundlePath);
            }
        }
    }

    @Test
    void singleControlResetButtonContextMenuValidationAndDirtyTransaction() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization(Locale.ENGLISH);
        final AtomicReference<String> choiceValue = new AtomicReference<>("b");
        final AtomicBoolean toggleValue = new AtomicBoolean(true);
        final AtomicReference<String> textValue = new AtomicReference<>("custom");
        final AtomicReference<String> passwordValue = new AtomicReference<>("secret");
        final AtomicReference<String> fileValue = new AtomicReference<>("/tmp/custom");
        final AtomicReference<String> noDefaultValue = new AtomicReference<>("keep");
        final AtomicReference<String> guardedValue = new AtomicReference<>("custom-guarded");
        final AtomicInteger rejectedShown = new AtomicInteger();

        SettingsControlRenderer.setTestRejectedChangeDisplayer((owner, decision) -> rejectedShown.incrementAndGet());
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsContributionStore store = new SettingsContributionStore();
            final SettingsTab tab = new SettingsTab("custom", "Custom");
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.choice",
                            tab,
                            OptionalInt.of(1),
                            new SettingsControl.Choice(
                                    "demo.choice",
                                    "Choice",
                                    List.of(
                                            new SettingsControl.Option("a", "Alpha"),
                                            new SettingsControl.Option("b", "Beta")),
                                    SettingsBinding.of(choiceValue::get, choiceValue::set, "a"))));
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.toggle",
                            tab,
                            OptionalInt.of(2),
                            new SettingsControl.Toggle(
                                    "demo.toggle",
                                    "Toggle",
                                    SettingsBinding.of(toggleValue::get, toggleValue::set, false))));
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.text",
                            tab,
                            OptionalInt.of(3),
                            new SettingsControl.Text(
                                    "demo.text",
                                    "Text",
                                    16,
                                    SettingsBinding.of(textValue::get, textValue::set, "default-text"))));
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.password",
                            tab,
                            OptionalInt.of(4),
                            new SettingsControl.Password(
                                    "demo.password",
                                    "Password",
                                    16,
                                    SettingsBinding.of(passwordValue::get, passwordValue::set, ""),
                                    "Clear")));
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.file",
                            tab,
                            OptionalInt.of(5),
                            new SettingsControl.FilePath(
                                    "demo.file",
                                    "File",
                                    16,
                                    SettingsBinding.of(fileValue::get, fileValue::set, ""),
                                    "Browse",
                                    Optional::empty)));
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.nodefault",
                            tab,
                            OptionalInt.of(6),
                            new SettingsControl.Text(
                                    "demo.nodefault",
                                    "No Default",
                                    16,
                                    SettingsBinding.of(noDefaultValue::get, noDefaultValue::set))));
            store.register(
                    "demo.plugin",
                    new SettingsContribution(
                            "demo.guarded",
                            tab,
                            OptionalInt.of(7),
                            new SettingsControl.Text(
                                    "demo.guarded",
                                    "Guarded",
                                    16,
                                    SettingsBinding.of(guardedValue::get, guardedValue::set, "default-guarded"),
                                    (current, candidate) -> "default-guarded".equals(candidate)
                                            ? SettingsChangeDecision.rejected("Blocked", "Cannot reset")
                                            : SettingsChangeDecision.allow())));

            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(new AtomicReference<>(defaultRuntimeSettings())),
                    store::snapshot,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JTabbedPane tabs = findFirstOfType(dialog, JTabbedPane.class);
                    assertNotNull(tabs);
                    selectTab(tabs, "Custom");
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(footer);

                    // Control without default must NOT render an inline reset button or context menu
                    assertNull(findButtonByName(dialog, "demo.nodefault.reset"));

                    // Non-default controls show inline reset buttons
                    final JButton choiceReset = findButtonByName(dialog, "demo.choice.reset");
                    final JButton toggleReset = findButtonByName(dialog, "demo.toggle.reset");
                    final JButton textReset = findButtonByName(dialog, "demo.text.reset");
                    final JButton passwordReset = findButtonByName(dialog, "demo.password.reset");
                    final JButton fileReset = findButtonByName(dialog, "demo.file.reset");
                    final JButton guardedReset = findButtonByName(dialog, "demo.guarded.reset");
                    assertNotNull(choiceReset);
                    assertNotNull(toggleReset);
                    assertNotNull(textReset);
                    assertNotNull(passwordReset);
                    assertNotNull(fileReset);
                    assertNotNull(guardedReset);
                    assertTrue(choiceReset.isVisible());
                    assertTrue(toggleReset.isVisible());
                    assertTrue(textReset.isVisible());
                    assertTrue(passwordReset.isVisible());
                    assertTrue(fileReset.isVisible());

                    // Clicking reset mutates UI only (does not persist until Apply/OK)
                    choiceReset.doClick();
                    assertFalse(choiceReset.isVisible());
                    assertEquals("b", choiceValue.get(), "Reset must not persist before Apply/OK");
                    assertTrue(footer.isDirty(), "Resetting a persisted non-default value must mark dirty");
                    assertTrue(footer.applyButton().isEnabled());

                    // Right-click context menu resets text control
                    final JTextField textField = findTextFieldWithValue(dialog, "custom");
                    assertNotNull(textField);
                    final JPopupMenu popup = textField.getComponentPopupMenu();
                    assertNotNull(popup);
                    final JMenuItem resetItem = (JMenuItem) popup.getComponent(0);
                    resetItem.doClick();
                    assertEquals("default-text", textField.getText());
                    assertFalse(textReset.isVisible());
                    assertEquals("custom", textValue.get(), "Context-menu reset must not persist before Apply/OK");

                    // Validation rejection preserves current value and invokes displayer
                    final JTextField guardedField = findTextFieldWithValue(dialog, "custom-guarded");
                    assertNotNull(guardedField);
                    guardedReset.doClick();
                    assertEquals("custom-guarded", guardedField.getText());
                    assertEquals(1, rejectedShown.get());

                    // Reset toggle, password, file
                    toggleReset.doClick();
                    passwordReset.doClick();
                    fileReset.doClick();
                    assertFalse(toggleReset.isVisible());
                    assertFalse(passwordReset.isVisible());
                    assertFalse(fileReset.isVisible());

                    // Apply persists the reset values
                    footer.applyButton().doClick();
                    assertEquals("a", choiceValue.get());
                    assertFalse(toggleValue.get());
                    assertEquals("default-text", textValue.get());
                    assertEquals("", passwordValue.get());
                    assertEquals("", fileValue.get());
                    assertFalse(footer.isDirty());
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            SettingsControlRenderer.clearTestRejectedChangeDisplayer();
        }
    }

    @Test
    void pageResetConfirmationIsolationAndCancelDiscard() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization(Locale.ENGLISH);
        // Start with non-default values on Runtime tab AND Startup tab
        // (Startup flags default to true, so false is non-default)
        final RuntimeSettings nonDefault =
                new RuntimeSettings(true, "DEBUG", 512, false, false, false, true, "ja", true);
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(nonDefault);
        final AtomicBoolean confirmAnswer = new AtomicBoolean(false);
        final AtomicInteger confirmCalls = new AtomicInteger();

        SettingsFooterPanel.setTestResetConfirmPrompter((owner, title, message, resetLabel, cancelLabel) -> {
            confirmCalls.incrementAndGet();
            return confirmAnswer.get();
        });
        SettingsCloseGuard.setTestPrompter(
                (owner, title, message, save, discard, keep) -> SettingsCloseGuard.UnsavedDecision.DISCARD);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(stored),
                    List::of,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JTabbedPane tabs = findFirstOfType(dialog, JTabbedPane.class);
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(tabs);
                    assertNotNull(footer);
                    final JButton resetPage = footer.resetDefaultsButton();
                    assertNotNull(resetPage);

                    // Runtime tab starts non-default -> Reset Page enabled
                    assertTrue(resetPage.isEnabled());

                    // Declining confirmation leaves values untouched
                    confirmAnswer.set(false);
                    resetPage.doClick();
                    assertEquals(1, confirmCalls.get());
                    assertTrue(resetPage.isEnabled());
                    assertFalse(footer.isDirty());

                    // Confirming resets ONLY Runtime tab (Startup tab stays non-default!)
                    confirmAnswer.set(true);
                    resetPage.doClick();
                    assertEquals(2, confirmCalls.get());
                    assertFalse(resetPage.isEnabled(), "Runtime tab is now at defaults");
                    assertTrue(footer.isDirty(), "Resetting persisted non-default values marks form dirty");
                    assertEquals(nonDefault, stored.get(), "Page reset must not write to disk before Apply/OK");

                    // Switching to Startup tab -> Reset Page re-enables because Startup was NOT touched
                    selectTab(tabs, i18n.text("settings.tab.startup"));
                    assertTrue(resetPage.isEnabled(), "Startup tab must remain untouched by Runtime tab reset");

                    // Cancel discards pending reset without persisting
                    footer.cancelButton().doClick();
                    assertEquals(nonDefault, stored.get(), "Cancel must discard reset changes");
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            SettingsFooterPanel.clearTestResetConfirmPrompter();
            SettingsCloseGuard.clearTestPrompter();
        }
    }

    @Test
    void performanceTabPageResetSyncsPresetToBalanced() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization(Locale.ENGLISH);
        final Map<String, Boolean> flags = new HashMap<>();
        for (Optimization opt : OptimizationCatalog.persisted()) {
            flags.put(opt.key(), false); // Start at OFF preset (non-default!)
        }
        final var optService = new dev.turboism.internal.core.OptimizationSettingsService() {
            @Override
            public boolean enabled(final String key) {
                return flags.getOrDefault(key, false);
            }

            @Override
            public void setEnabled(final String key, final boolean enabled) {
                flags.put(key, enabled);
            }
        };
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register("turboism.core", OptimizationSettingsContribution.createPreset(i18n, optService));
        for (SettingsContribution contribution : OptimizationSettingsContribution.create(i18n, optService)) {
            store.register("turboism.core", contribution);
        }

        SettingsFooterPanel.setTestResetConfirmPrompter((owner, title, message, resetLabel, cancelLabel) -> true);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(new AtomicReference<>(defaultRuntimeSettings())),
                    store::snapshot,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JTabbedPane tabs = findFirstOfType(dialog, JTabbedPane.class);
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(tabs);
                    assertNotNull(footer);
                    selectTab(tabs, i18n.text("settings.tab.performance"));

                    final JButton resetPage = footer.resetDefaultsButton();
                    assertNotNull(resetPage);
                    assertTrue(resetPage.isEnabled(), "Performance tab at OFF preset must enable page reset");

                    resetPage.doClick();
                    assertFalse(resetPage.isEnabled(), "Performance tab must be at defaults after page reset");
                    assertTrue(footer.isDirty());

                    // Verify preset combo is now BALANCED
                    final JComboBox<?> presetCombo =
                            findComboWithOption(dialog, OptimizationPreset.BALANCED.configValue());
                    assertNotNull(presetCombo);
                    assertEquals(
                            OptimizationPreset.BALANCED.configValue(),
                            ((SettingsControl.Option) presetCombo.getSelectedItem()).value());

                    // Apply persists balanced defaults
                    footer.applyButton().doClick();
                    for (Optimization opt : OptimizationCatalog.persisted()) {
                        assertEquals(
                                OptimizationCatalog.isDefaultEnabled(opt),
                                flags.get(opt.key()),
                                "Flag " + opt + " should match default");
                    }
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            SettingsFooterPanel.clearTestResetConfirmPrompter();
        }
    }

    @Test
    void pluginSettingsUnifiedAndModalWindowsSupportPageAndItemReset() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization(Locale.ENGLISH);
        final AtomicReference<String> alphaValue = new AtomicReference<>("non-default");
        final AtomicReference<String> betaValue = new AtomicReference<>("beta-default");
        final AtomicReference<String> gammaValue = new AtomicReference<>("gamma-no-default");

        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                "plugin.alpha",
                new SettingsContribution(
                        "alpha.text",
                        new SettingsTab("alpha.tab", "Alpha"),
                        OptionalInt.of(1),
                        new SettingsControl.Text(
                                "alpha.text",
                                "Alpha Setting",
                                16,
                                SettingsBinding.of(alphaValue::get, alphaValue::set, "alpha-default"))));
        store.register(
                "plugin.beta",
                new SettingsContribution(
                        "beta.text",
                        new SettingsTab("beta.tab", "Beta"),
                        OptionalInt.of(1),
                        new SettingsControl.Text(
                                "beta.text",
                                "Beta Setting",
                                16,
                                SettingsBinding.of(betaValue::get, betaValue::set, "beta-default"))));
        store.register(
                "plugin.gamma",
                new SettingsContribution(
                        "gamma.text",
                        new SettingsTab("gamma.tab", "Gamma"),
                        OptionalInt.of(1),
                        new SettingsControl.Text(
                                "gamma.text",
                                "Gamma Setting",
                                16,
                                SettingsBinding.of(gammaValue::get, gammaValue::set))));

        SettingsFooterPanel.setTestResetConfirmPrompter((owner, title, message, resetLabel, cancelLabel) -> true);
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsControlRenderer renderer = new SettingsControlRenderer(host, i18n, () -> null, ignored -> {});
            final PluginSettingsWindow pluginWindow = new PluginSettingsWindow(i18n, store, emptyPlugins(), renderer);

            // 1. Unified sidebar dialog
            SwingUtilities.invokeAndWait(() -> {
                pluginWindow.show(Optional.empty());
                final JDialog dialog = pluginWindow.currentDialog();
                assertNotNull(dialog);
                try {
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    final JList<?> pluginList = findFirstOfType(dialog, JList.class);
                    assertNotNull(footer);
                    assertNotNull(pluginList);
                    final JButton resetPage = footer.resetDefaultsButton();
                    assertNotNull(resetPage);

                    // Select Alpha (non-default) -> reset enabled with default tooltip
                    pluginList.setSelectedIndex(0);
                    assertTrue(resetPage.isEnabled());
                    assertEquals(i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_KEY), resetPage.getToolTipText());

                    // Select Beta (already at default) -> reset disabled with already-default tooltip
                    pluginList.setSelectedIndex(1);
                    assertFalse(resetPage.isEnabled());
                    assertEquals(
                            i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_ALREADY_DEFAULT_KEY),
                            resetPage.getToolTipText());

                    // Select Gamma (no defaults declared) -> reset disabled with no-defaults tooltip
                    pluginList.setSelectedIndex(2);
                    assertFalse(resetPage.isEnabled());
                    assertEquals(
                            i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_NO_DEFAULTS_KEY),
                            resetPage.getToolTipText());

                    // Switch back to Alpha -> reset enabled -> reset page -> disabled with already-default tooltip ->
                    // Apply
                    pluginList.setSelectedIndex(0);
                    assertTrue(resetPage.isEnabled());
                    assertEquals(i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_KEY), resetPage.getToolTipText());
                    resetPage.doClick();
                    assertFalse(resetPage.isEnabled());
                    assertEquals(
                            i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_ALREADY_DEFAULT_KEY),
                            resetPage.getToolTipText());
                    assertTrue(footer.isDirty());
                    assertEquals("non-default", alphaValue.get());
                    footer.applyButton().doClick();
                    assertEquals("alpha-default", alphaValue.get());
                } finally {
                    dialog.dispose();
                }
            });

            // 2. Single-plugin modal dialogs (resettable -> already-default, and no-defaults)
            alphaValue.set("modal-non-default");
            SwingUtilities.invokeAndWait(() -> {
                final JDialog modal = pluginWindow.createModalDialogForPlugin(null, "plugin.alpha");
                try {
                    final SettingsFooterPanel footer = findFirstOfType(modal, SettingsFooterPanel.class);
                    assertNotNull(footer);
                    final JButton resetPage = footer.resetDefaultsButton();
                    assertNotNull(resetPage);
                    assertTrue(resetPage.isEnabled());
                    assertEquals(i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_KEY), resetPage.getToolTipText());

                    resetPage.doClick();
                    assertFalse(resetPage.isEnabled());
                    assertEquals(
                            i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_ALREADY_DEFAULT_KEY),
                            resetPage.getToolTipText());
                    assertTrue(footer.isDirty());
                    footer.applyButton().doClick();
                    assertEquals("alpha-default", alphaValue.get());
                } finally {
                    modal.dispose();
                }
            });
            SwingUtilities.invokeAndWait(() -> {
                final JDialog noDefaultsModal = pluginWindow.createModalDialogForPlugin(null, "plugin.gamma");
                try {
                    final SettingsFooterPanel footer = findFirstOfType(noDefaultsModal, SettingsFooterPanel.class);
                    assertNotNull(footer);
                    final JButton resetPage = footer.resetDefaultsButton();
                    assertNotNull(resetPage);
                    assertFalse(resetPage.isEnabled());
                    assertEquals(
                            i18n.text(SettingsFooterPanel.RESET_PAGE_TOOLTIP_NO_DEFAULTS_KEY),
                            resetPage.getToolTipText());
                } finally {
                    noDefaultsModal.dispose();
                }
            });
        } finally {
            SettingsFooterPanel.clearTestResetConfirmPrompter();
        }
    }

    @Test
    void crossTabLiveSearchMatchesEnglishAndChineseSwitchesTabsExpandsSectionsAndClearsOnEscape() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        // Verify both English and Simplified Chinese search
        verifyCrossTabSearch(Locale.ENGLISH, "splash", "ZGC", "Legacy", "settings.tab.startup");
        verifyCrossTabSearch(Locale.SIMPLIFIED_CHINESE, "启动画面", "ZGC", "实验", "settings.tab.startup");
    }

    private void verifyCrossTabSearch(
            final Locale locale,
            final String startupQuery,
            final String optionQuery,
            final String collapsedSectionQuery,
            final String expectedStartupTabKey)
            throws Exception {
        final PluginLocalization i18n = loadLocalization(locale);
        final Map<String, Boolean> flags = new HashMap<>();
        for (Optimization opt : OptimizationCatalog.persisted()) {
            flags.put(opt.key(), OptimizationCatalog.isDefaultEnabled(opt));
        }
        final var optService = new dev.turboism.internal.core.OptimizationSettingsService() {
            @Override
            public boolean enabled(final String key) {
                return flags.getOrDefault(key, false);
            }

            @Override
            public void setEnabled(final String key, final boolean enabled) {
                flags.put(key, enabled);
            }
        };
        final var jvmService = new dev.turboism.internal.core.CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return CubismJvm.BUNDLED;
            }

            @Override
            public CubismJvm save(final CubismJvm value) {
                return value;
            }
        };
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register("turboism.core", OptimizationSettingsContribution.createPreset(i18n, optService));
        for (SettingsContribution contribution : OptimizationSettingsContribution.create(i18n, optService)) {
            store.register("turboism.core", contribution);
        }
        store.register("turboism.core", CubismJvmSettingsContribution.createGcMode(i18n, jvmService));

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(new AtomicReference<>(defaultRuntimeSettings())),
                    store::snapshot,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JTabbedPane tabs = findFirstOfType(dialog, JTabbedPane.class);
                    final JTextField searchField = findTextFieldByName(dialog, SettingsWindows.SEARCH_FIELD_NAME);
                    final JLabel countLabel = findLabelByName(dialog, SettingsWindows.SEARCH_COUNT_LABEL_NAME);
                    final JButton nextButton = findButtonByName(dialog, SettingsWindows.SEARCH_NEXT_BUTTON_NAME);
                    final JButton prevButton = findButtonByName(dialog, SettingsWindows.SEARCH_PREV_BUTTON_NAME);
                    final JButton clearButton = findButtonByName(dialog, SettingsWindows.SEARCH_CLEAR_BUTTON_NAME);
                    assertNotNull(tabs);
                    assertNotNull(searchField);
                    assertNotNull(countLabel);
                    assertNotNull(nextButton);
                    assertNotNull(prevButton);
                    assertNotNull(clearButton);

                    // Starts on Runtime tab (index 0)
                    assertEquals(0, tabs.getSelectedIndex());

                    // 1. Search for Startup tab setting -> auto-switches tab!
                    searchField.setText(startupQuery);
                    assertEquals(i18n.text(expectedStartupTabKey), tabs.getTitleAt(tabs.getSelectedIndex()));
                    assertTrue(countLabel.getText().startsWith("1 / "));
                    assertTrue(clearButton.isEnabled());

                    // 2. Search for Choice option text ("ZGC") -> jumps to Performance tab!
                    searchField.setText(optionQuery);
                    assertEquals(i18n.text("settings.tab.performance"), tabs.getTitleAt(tabs.getSelectedIndex()));
                    assertTrue(countLabel.getText().startsWith("1 / "));

                    // 3. Search inside initially collapsed Legacy section -> auto-expands section!
                    searchField.setText(collapsedSectionQuery);
                    assertEquals(i18n.text("settings.tab.performance"), tabs.getTitleAt(tabs.getSelectedIndex()));
                    assertTrue(nextButton.isEnabled());
                    assertTrue(prevButton.isEnabled());
                    final String firstCount = countLabel.getText();
                    nextButton.doClick();
                    final String secondCount = countLabel.getText();
                    if (!firstCount.endsWith("/ 1")) {
                        assertTrue(secondCount.startsWith("2 / "));
                        prevButton.doClick();
                        assertEquals(firstCount, countLabel.getText());
                    }

                    // 4. Non-matching query shows localized "No matches"
                    searchField.setText("zz-nonexistent-setting-xyz");
                    assertEquals(i18n.text("settings.search.no-matches"), countLabel.getText());
                    assertFalse(nextButton.isEnabled());
                    assertFalse(prevButton.isEnabled());

                    // 5. Escape clears search
                    final Object key = searchField
                            .getInputMap(JComponent.WHEN_FOCUSED)
                            .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                    assertNotNull(key);
                    final Action action = searchField.getActionMap().get(key);
                    assertNotNull(action);
                    action.actionPerformed(new ActionEvent(searchField, ActionEvent.ACTION_PERFORMED, "clear"));
                    assertEquals("", searchField.getText());
                    assertEquals("", countLabel.getText());
                    assertFalse(clearButton.isEnabled());
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    private static PluginLocalization loadLocalization(final Locale locale) throws IOException {
        final String path = Locale.SIMPLIFIED_CHINESE.equals(locale)
                ? "META-INF/turboism/i18n/messages_zh_Hans.properties"
                : "META-INF/turboism/i18n/messages.properties";
        final Properties properties = new Properties();
        try (InputStream stream =
                SettingsDefaultsResetAndSearchTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream);
            properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public boolean contains(final String key) {
                return properties.containsKey(key);
            }

            @Override
            public String text(final String key) {
                return properties.getProperty(key, key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }
        };
    }

    private static RuntimeSettings defaultRuntimeSettings() {
        return new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false);
    }

    private static RuntimeSettingsService inMemorySettings(final AtomicReference<RuntimeSettings> ref) {
        return new RuntimeSettingsService() {
            @Override
            public RuntimeSettings read() {
                return ref.get();
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings settings) {
                ref.set(settings);
                return settings;
            }

            @Override
            public DockCleanupResult cleanEmptyDocks() {
                return new DockCleanupResult("done");
            }
        };
    }

    private static CorePluginManagement emptyPlugins() {
        return new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return List.of();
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

    private static void selectTab(final JTabbedPane tabs, final String title) {
        for (int i = 0; i < tabs.getTabCount(); i++) {
            if (title.equals(tabs.getTitleAt(i))) {
                tabs.setSelectedIndex(i);
                return;
            }
        }
        throw new AssertionError("Tab not found: " + title);
    }

    private static <T extends Component> T findFirstOfType(final Container root, final Class<T> type) {
        for (Component c : collectAll(root)) {
            if (type.isInstance(c)) {
                return type.cast(c);
            }
        }
        return null;
    }

    private static JButton findButtonByName(final Container root, final String name) {
        for (Component c : collectAll(root)) {
            if (c instanceof JButton button && name.equals(button.getName())) {
                return button;
            }
        }
        return null;
    }

    private static JTextField findTextFieldByName(final Container root, final String name) {
        for (Component c : collectAll(root)) {
            if (c instanceof JTextField field && name.equals(field.getName())) {
                return field;
            }
        }
        return null;
    }

    private static JTextField findTextFieldWithValue(final Container root, final String value) {
        for (Component c : collectAll(root)) {
            if (c instanceof JTextField field && !(field instanceof JPasswordField) && value.equals(field.getText())) {
                return field;
            }
        }
        return null;
    }

    private static JLabel findLabelByName(final Container root, final String name) {
        for (Component c : collectAll(root)) {
            if (c instanceof JLabel label && name.equals(label.getName())) {
                return label;
            }
        }
        return null;
    }

    private static JComboBox<?> findComboWithOption(final Container root, final String optionValue) {
        for (Component c : collectAll(root)) {
            if (c instanceof JComboBox<?> combo) {
                for (int i = 0; i < combo.getItemCount(); i++) {
                    if (combo.getItemAt(i) instanceof SettingsControl.Option opt && optionValue.equals(opt.value())) {
                        return combo;
                    }
                }
            }
        }
        return null;
    }

    private static List<Component> collectAll(final Container root) {
        final List<Component> result = new ArrayList<>();
        collectRecursive(root, result);
        return result;
    }

    private static void collectRecursive(final Container parent, final List<Component> out) {
        for (Component child : parent.getComponents()) {
            out.add(child);
            if (child instanceof Container container) {
                collectRecursive(container, out);
            }
        }
    }
}

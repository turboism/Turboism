package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.config.optimization.OptimizationPreset;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsActionHandle;
import dev.turboism.sdk.ui.settings.SettingsActionProgress;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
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
import java.awt.event.WindowEvent;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JPasswordField;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Verifies event-driven dirty state tracking, footer Apply/hint linkage, unified close/cancel
 * guards, non-destructive reopen behavior, and localization parity across all three settings
 * windows.
 */
class SettingsDirtyStateAndCloseGuardTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> REQUIRED_KEYS = List.of(
            SettingsCloseGuard.UNSAVED_HINT_KEY,
            SettingsCloseGuard.TITLE_KEY,
            SettingsCloseGuard.MESSAGE_KEY,
            SettingsCloseGuard.SAVE_AND_CLOSE_KEY,
            SettingsCloseGuard.DISCARD_KEY,
            SettingsCloseGuard.KEEP_EDITING_KEY);

    @Test
    void frameworkSettingsTracksBuiltInControlsRevertsApplyAndCleanCloseWithoutPrompt() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(defaultRuntimeSettings());
        final AtomicInteger promptCount = new AtomicInteger();
        SettingsCloseGuard.setTestPrompter((owner, title, message, save, discard, keep) -> {
            promptCount.incrementAndGet();
            return SettingsCloseGuard.UnsavedDecision.KEEP_EDITING;
        });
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
                    assertEquals(WindowConstants.DO_NOTHING_ON_CLOSE, dialog.getDefaultCloseOperation());
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(footer);
                    assertFalse(footer.applyButton().isEnabled(), "Apply must start disabled when clean");
                    assertFalse(footer.isDirty());

                    // 1. JCheckBox dirty -> revert -> clean
                    final JCheckBox safeMode = findCheckBox(dialog, i18n.text("settings.safe-mode"));
                    assertNotNull(safeMode);
                    safeMode.doClick();
                    assertTrue(footer.applyButton().isEnabled());
                    assertEquals(
                            i18n.text(SettingsCloseGuard.UNSAVED_HINT_KEY),
                            footer.feedback().statusText());
                    safeMode.doClick();
                    assertFalse(footer.applyButton().isEnabled(), "Reverting checkbox must disable Apply");
                    assertTrue(footer.feedback().statusText().isBlank(), "Reverting must clear unsaved hint");

                    // 2. JComboBox dirty -> revert -> clean
                    final JComboBox<String> logLevel = findComboWithItem(dialog, "DEBUG");
                    assertNotNull(logLevel);
                    logLevel.setSelectedItem("DEBUG");
                    assertTrue(footer.applyButton().isEnabled());
                    logLevel.setSelectedItem("INFO");
                    assertFalse(footer.applyButton().isEnabled(), "Reverting combo must disable Apply");

                    // 3. JSpinner dirty -> Apply -> clean & success message preserved
                    final JSpinner maxLogStorage = findFirstOfType(dialog, JSpinner.class);
                    assertNotNull(maxLogStorage);
                    maxLogStorage.setValue(256);
                    assertTrue(footer.applyButton().isEnabled());
                    footer.applyButton().doClick();
                    assertEquals(256, stored.get().maxLogStorageMiB());
                    assertFalse(footer.applyButton().isEnabled(), "Apply must disable after saving");
                    assertEquals(
                            i18n.text("settings.saved.immediate"),
                            footer.feedback().statusText());

                    // 4. Clean close via Cancel does not prompt
                    dialog.setVisible(true);
                    footer.cancelButton().doClick();
                    assertFalse(dialog.isVisible());
                    assertEquals(0, promptCount.get(), "Clean close must not prompt");
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            SettingsCloseGuard.clearTestPrompter();
        }
    }

    @Test
    void frameworkSettingsCloseGuardHandlesKeepDiscardSaveAndNonDestructiveReopen() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(defaultRuntimeSettings());
        final AtomicReference<SettingsCloseGuard.UnsavedDecision> nextDecision =
                new AtomicReference<>(SettingsCloseGuard.UnsavedDecision.KEEP_EDITING);
        final AtomicInteger promptCount = new AtomicInteger();
        SettingsCloseGuard.setTestPrompter((owner, title, message, save, discard, keep) -> {
            promptCount.incrementAndGet();
            return nextDecision.get();
        });
        SettingsWindows.setTestMessageDisplayer((owner, title, message) -> {});
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(stored),
                    List::of,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(windows::showSettings);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog first = windows.currentSettingsDialog();
                assertNotNull(first);
                assertTrue(first.isVisible());
                final SettingsFooterPanel footer = findFirstOfType(first, SettingsFooterPanel.class);
                assertNotNull(footer);
                final JCheckBox safeMode = findCheckBox(first, i18n.text("settings.safe-mode"));
                assertNotNull(safeMode);
                safeMode.doClick();
                assertTrue(footer.applyButton().isEnabled());

                // Reopening while visible must keep the same dialog instance and preserve unsaved edits.
                windows.showSettings();
            });
            SwingUtilities.invokeAndWait(() -> {
                final JDialog current = windows.currentSettingsDialog();
                assertNotNull(current);
                assertTrue(current.isVisible());
                final JCheckBox safeMode = findCheckBox(current, i18n.text("settings.safe-mode"));
                assertNotNull(safeMode);
                assertTrue(safeMode.isSelected(), "Reopening must preserve unsaved checkbox edit");

                // 1. Escape with KEEP_EDITING keeps dialog open and unsaved edit intact.
                nextDecision.set(SettingsCloseGuard.UnsavedDecision.KEEP_EDITING);
                triggerEscape(current);
                assertEquals(1, promptCount.get());
                assertTrue(current.isVisible());
                assertFalse(stored.get().safeMode());

                // 2. Window closing with DISCARD closes without saving.
                nextDecision.set(SettingsCloseGuard.UnsavedDecision.DISCARD);
                fireWindowClosing(current);
                assertEquals(2, promptCount.get());
                assertFalse(current.isVisible());
                assertFalse(stored.get().safeMode());

                // 3. Reopening after DISCARD rebuilds cleanly from persisted state.
                windows.showSettings();
            });
            SwingUtilities.invokeAndWait(() -> {
                final JDialog reopened = windows.currentSettingsDialog();
                assertNotNull(reopened);
                assertTrue(reopened.isVisible());
                final SettingsFooterPanel footer = findFirstOfType(reopened, SettingsFooterPanel.class);
                assertNotNull(footer);
                final JCheckBox safeMode = findCheckBox(reopened, i18n.text("settings.safe-mode"));
                assertNotNull(safeMode);
                assertFalse(safeMode.isSelected(), "Reopening after discard must reload persisted value");
                assertFalse(footer.applyButton().isEnabled());

                // 4. Cancel with SAVE_AND_CLOSE saves and closes.
                safeMode.doClick();
                nextDecision.set(SettingsCloseGuard.UnsavedDecision.SAVE_AND_CLOSE);
                footer.cancelButton().doClick();
                assertEquals(3, promptCount.get());
                assertFalse(reopened.isVisible());
                assertTrue(stored.get().safeMode());
            });
        } finally {
            SettingsCloseGuard.clearTestPrompter();
            SettingsWindows.clearTestMessageDisplayer();
        }
    }

    @Test
    void performanceGroupToggleAndPresetDriveDirtyStateWithoutPresetItselfBeingDirty() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(defaultRuntimeSettings());
        final Map<Optimization, Boolean> flags = new HashMap<>();
        for (Optimization opt : OptimizationCatalog.persisted()) {
            flags.put(opt, OptimizationCatalog.isDefaultEnabled(opt));
        }
        final SettingsContributionStore store = new SettingsContributionStore();
        final SettingsTab perfTab =
                new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200));
        final List<SettingsControl.Option> presetOptions = List.of(
                new SettingsControl.Option(OptimizationPreset.BALANCED.configValue(), "Balanced"),
                new SettingsControl.Option(OptimizationPreset.OFF.configValue(), "Off"),
                new SettingsControl.Option(OptimizationPreset.CUSTOM.configValue(), "Custom"));
        store.register(
                CorePluginManagement.CORE_PLUGIN_ID,
                new SettingsContribution(
                        OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID,
                        perfTab,
                        OptionalInt.of(10),
                        new SettingsControl.Choice(
                                OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID,
                                "Preset",
                                presetOptions,
                                SettingsBinding.of(() -> OptimizationPreset.BALANCED.configValue(), ignored -> {}))));
        store.register(
                CorePluginManagement.CORE_PLUGIN_ID,
                new SettingsContribution(
                        "performance.section.rendering",
                        perfTab,
                        OptionalInt.of(20),
                        new SettingsControl.Note("performance.section.rendering", "Rendering")));
        final Optimization sampleOpt = OptimizationCatalog.defaultEnabled().get(0);
        store.register(
                CorePluginManagement.CORE_PLUGIN_ID,
                new SettingsContribution(
                        sampleOpt.contributionId(),
                        perfTab,
                        OptionalInt.of(30),
                        new SettingsControl.Toggle(
                                sampleOpt.contributionId(),
                                "Sample Opt",
                                SettingsBinding.of(() -> flags.get(sampleOpt), v -> flags.put(sampleOpt, v)))));

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(stored),
                    store::snapshot,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(footer);
                    assertFalse(footer.applyButton().isEnabled());

                    // Clicking section group toggle changes optimization and marks dirty.
                    final JCheckBox groupToggle = findCheckBoxByName(dialog, "performance.section.rendering.toggle");
                    assertNotNull(groupToggle);
                    groupToggle.doClick();
                    assertTrue(footer.applyButton().isEnabled(), "Group toggle change must mark form dirty");

                    // Clicking group toggle back restores original state and clears dirty.
                    groupToggle.doClick();
                    assertFalse(footer.applyButton().isEnabled(), "Reverting group toggle must clear dirty");

                    // Selecting OFF preset updates optimizations and marks dirty.
                    final JComboBox<?> presetCombo =
                            findComboWithOptionValue(dialog, OptimizationPreset.OFF.configValue());
                    assertNotNull(presetCombo);
                    selectOptionValue(presetCombo, OptimizationPreset.OFF.configValue());
                    assertTrue(footer.applyButton().isEnabled(), "Preset batch change must mark form dirty");

                    // Selecting BALANCED restores defaults and clears dirty.
                    selectOptionValue(presetCombo, OptimizationPreset.BALANCED.configValue());
                    assertFalse(
                            footer.applyButton().isEnabled(), "Restoring defaults via preset must clear dirty state");
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void unifiedPluginSettingsTracksAllControlsIgnoresSearchAndPreservesEditsOnReopen() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final SettingsContributionStore store = new SettingsContributionStore();
        final AtomicReference<String> textVal = new AtomicReference<>("initial");
        final AtomicReference<String> passwordVal = new AtomicReference<>("secret");
        final AtomicReference<String> fileVal = new AtomicReference<>("/orig/path");
        final AtomicReference<String> choiceVal = new AtomicReference<>("a");
        final AtomicBoolean toggleVal = new AtomicBoolean(false);

        final SettingsTab tabA = new SettingsTab("plugin-a.general", "Plugin A");
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.text",
                        tabA,
                        OptionalInt.of(10),
                        new SettingsControl.Text(
                                "a.text", "Text", 16, SettingsBinding.of(textVal::get, textVal::set))));
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.password",
                        tabA,
                        OptionalInt.of(20),
                        new SettingsControl.Password(
                                "a.password",
                                "Password",
                                16,
                                SettingsBinding.of(passwordVal::get, passwordVal::set),
                                (prev, next) -> SettingsChangeDecision.allow(),
                                Optional.of("Clear"))));
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.file",
                        tabA,
                        OptionalInt.of(30),
                        new SettingsControl.FilePath(
                                "a.file",
                                "File",
                                16,
                                SettingsBinding.of(fileVal::get, fileVal::set),
                                "Browse",
                                () -> Optional.of("/browsed/path"))));
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.choice",
                        tabA,
                        OptionalInt.of(40),
                        new SettingsControl.Choice(
                                "a.choice",
                                "Choice",
                                List.of(
                                        new SettingsControl.Option("a", "Option A"),
                                        new SettingsControl.Option("b", "Option B")),
                                SettingsBinding.of(choiceVal::get, choiceVal::set))));
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.toggle",
                        tabA,
                        OptionalInt.of(50),
                        new SettingsControl.Toggle(
                                "a.toggle", "Toggle", SettingsBinding.of(toggleVal::get, toggleVal::set))));
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.note", tabA, OptionalInt.of(60), new SettingsControl.Note("a.note", "Read-only note")));
        store.register(
                "dev.turboism.plugin.a",
                new SettingsContribution(
                        "a.action",
                        tabA,
                        OptionalInt.of(70),
                        new SettingsControl.Action("a.action", "Run Check", noopAction())));

        final AtomicReference<String> pluginBVal = new AtomicReference<>("b-init");
        store.register(
                "dev.turboism.plugin.b",
                new SettingsContribution(
                        "b.text",
                        new SettingsTab("plugin-b.general", "Plugin B"),
                        OptionalInt.of(10),
                        new SettingsControl.Text(
                                "b.text", "Plugin B Text", 16, SettingsBinding.of(pluginBVal::get, pluginBVal::set))));

        final AtomicReference<SettingsCloseGuard.UnsavedDecision> nextDecision =
                new AtomicReference<>(SettingsCloseGuard.UnsavedDecision.DISCARD);
        final AtomicInteger promptCount = new AtomicInteger();
        SettingsCloseGuard.setTestPrompter((owner, title, message, save, discard, keep) -> {
            promptCount.incrementAndGet();
            return nextDecision.get();
        });

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsControlRenderer renderer = new SettingsControlRenderer(host, i18n, () -> null, d -> {});
            final PluginSettingsWindow window = new PluginSettingsWindow(i18n, store, emptyPlugins(), renderer);

            SwingUtilities.invokeAndWait(() -> window.show(Optional.of("dev.turboism.plugin.a")));
            final AtomicReference<JDialog> firstDialogRef = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = window.currentDialog();
                assertNotNull(dialog);
                assertTrue(dialog.isVisible());
                firstDialogRef.set(dialog);
                assertEquals(WindowConstants.DO_NOTHING_ON_CLOSE, dialog.getDefaultCloseOperation());

                final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                assertNotNull(footer);
                assertFalse(footer.applyButton().isEnabled());

                // Typing in searchField must NOT mark dirty or enable Apply.
                final JTextField searchField = findTextFieldByName(dialog, PluginSettingsWindow.SEARCH_FIELD_NAME);
                assertNotNull(searchField);
                searchField.setText("Plugin A");
                assertFalse(footer.applyButton().isEnabled(), "Search field must not trigger dirty state");
                assertEquals(
                        i18n.text("plugin-settings.status.hint"),
                        footer.feedback().statusText());

                // Password Clear button marks dirty; restoring original clears dirty.
                final JPasswordField passwordField = findFirstOfType(dialog, JPasswordField.class);
                final JButton clearBtn = findButtonByName(dialog, "a.password.clear");
                assertNotNull(passwordField);
                assertNotNull(clearBtn);
                clearBtn.doClick();
                assertTrue(footer.applyButton().isEnabled());
                passwordField.setText("secret");
                assertFalse(footer.applyButton().isEnabled());

                // FilePath Browse button marks dirty; restoring clears dirty.
                final JButton browseBtn = findButtonByText(dialog, "Browse");
                assertNotNull(browseBtn);
                browseBtn.doClick();
                assertTrue(footer.applyButton().isEnabled());
                final List<JTextField> textFields = findAllOfType(dialog, JTextField.class);
                final JTextField fileField = textFields.stream()
                        .filter(f -> "/browsed/path".equals(f.getText()))
                        .findFirst()
                        .orElse(null);
                assertNotNull(fileField);
                fileField.setText("/orig/path");
                assertFalse(footer.applyButton().isEnabled());

                // Edit text in Plugin A and leave searchField filtering only Plugin A.
                final JTextField aTextField = textFields.stream()
                        .filter(f -> "initial".equals(f.getText()))
                        .findFirst()
                        .orElse(null);
                assertNotNull(aTextField);
                aTextField.setText("edited-in-a");
                assertTrue(footer.applyButton().isEnabled());

                // Reopen targeting Plugin B while Plugin A has unsaved edits and search filter hides Plugin B.
                window.show(Optional.of("dev.turboism.plugin.b"));
            });
            SwingUtilities.invokeAndWait(() -> {
                final JDialog current = window.currentDialog();
                assertSame(firstDialogRef.get(), current, "Reopen must reuse the existing visible dialog");
                final JTextField searchField = findTextFieldByName(current, PluginSettingsWindow.SEARCH_FIELD_NAME);
                assertNotNull(searchField);
                assertEquals("", searchField.getText(), "Reopen must clear search filter to reveal target plugin");
                final JList<?> pluginList = findFirstOfType(current, JList.class);
                assertNotNull(pluginList);
                assertEquals(1, pluginList.getSelectedIndex(), "Target plugin B must be selected");
                final SettingsFooterPanel footer = findFirstOfType(current, SettingsFooterPanel.class);
                assertNotNull(footer);
                assertTrue(footer.applyButton().isEnabled(), "Unsaved edit in Plugin A must remain dirty");

                // Discard closes and disposes; reopening loads fresh persisted values.
                nextDecision.set(SettingsCloseGuard.UnsavedDecision.DISCARD);
                triggerEscape(current);
                assertEquals(1, promptCount.get());
                assertFalse(current.isVisible());
                assertEquals("initial", textVal.get());

                window.show(Optional.of("dev.turboism.plugin.a"));
            });
            SwingUtilities.invokeAndWait(() -> {
                final JDialog rebuilt = window.currentDialog();
                assertNotNull(rebuilt);
                assertNotSame(firstDialogRef.get(), rebuilt, "Reopening after discard must create a fresh dialog");
                final SettingsFooterPanel footer = findFirstOfType(rebuilt, SettingsFooterPanel.class);
                assertNotNull(footer);
                assertFalse(footer.applyButton().isEnabled());
                final boolean hasOriginal =
                        findAllOfType(rebuilt, JTextField.class).stream().anyMatch(f -> "initial".equals(f.getText()));
                assertTrue(hasOriginal, "Fresh dialog must load persisted value, not discarded dirty edit");
                rebuilt.dispose();
            });
        } finally {
            SettingsCloseGuard.clearTestPrompter();
        }
    }

    @Test
    void singlePluginModalKeepsDialogOpenOnValidationFailureDuringSaveAndClose() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final SettingsContributionStore store = new SettingsContributionStore();
        final AtomicReference<String> value = new AtomicReference<>("good");
        store.register(
                "dev.turboism.plugin.modal",
                new SettingsContribution(
                        "modal.field",
                        new SettingsTab("modal.tab", "Modal Plugin"),
                        OptionalInt.of(10),
                        new SettingsControl.Text(
                                "modal.field",
                                "Endpoint",
                                16,
                                SettingsBinding.of(value::get, value::set),
                                (prev, proposed) -> proposed.contains("invalid")
                                        ? SettingsChangeDecision.rejected("Invalid", "Bad endpoint")
                                        : SettingsChangeDecision.allow())));

        final AtomicReference<SettingsCloseGuard.UnsavedDecision> decision =
                new AtomicReference<>(SettingsCloseGuard.UnsavedDecision.SAVE_AND_CLOSE);
        final AtomicInteger promptCount = new AtomicInteger();
        final List<String> rejectedTitles = new ArrayList<>();
        SettingsCloseGuard.setTestPrompter((owner, title, message, save, discard, keep) -> {
            promptCount.incrementAndGet();
            return decision.get();
        });
        SettingsControlRenderer.setTestRejectedChangeDisplayer(
                (owner, rejected) -> rejectedTitles.add(rejected.title()));

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsControlRenderer renderer = new SettingsControlRenderer(host, i18n, () -> null, d -> {});
            final PluginSettingsWindow window = new PluginSettingsWindow(i18n, store, emptyPlugins(), renderer);

            SwingUtilities.invokeAndWait(() -> {
                final JDialog modal = window.createModalDialogForPlugin(null, "dev.turboism.plugin.modal");
                assertNotNull(modal);
                try {
                    assertEquals(WindowConstants.DO_NOTHING_ON_CLOSE, modal.getDefaultCloseOperation());
                    final SettingsFooterPanel footer = findFirstOfType(modal, SettingsFooterPanel.class);
                    final JTextField field = findFirstOfType(modal, JTextField.class);
                    assertNotNull(footer);
                    assertNotNull(field);
                    assertFalse(footer.applyButton().isEnabled());

                    // Enter invalid value, attempt close with SAVE_AND_CLOSE -> must NOT dispose!
                    field.setText("invalid-url");
                    assertTrue(footer.applyButton().isEnabled());
                    modal.pack();
                    assertTrue(modal.isDisplayable());
                    triggerEscape(modal);
                    assertEquals(1, promptCount.get());
                    assertEquals(List.of("Invalid"), rejectedTitles);
                    assertTrue(modal.isDisplayable(), "Modal must stay open when Save and Close fails validation");
                    assertEquals(
                            i18n.text("plugin-settings.validation-failed"),
                            footer.feedback().statusText());
                    assertTrue(footer.feedback().isErrorTone());
                    assertEquals("good", value.get());

                    // Reverting back to clean after a validation error clears stale ERROR tone and restores idle hint.
                    field.setText("good");
                    assertFalse(footer.applyButton().isEnabled(), "Reverting invalid edit must disable Apply");
                    assertFalse(footer.feedback().isErrorTone(), "Clean revert must clear stale error tone");
                    assertTrue(footer.feedback().isIdleTone(), "Clean revert must restore idle tone");
                    assertEquals(
                            i18n.text("plugin-settings.status.hint"),
                            footer.feedback().statusText(),
                            "Clean revert must restore idle hint text");

                    // Enter valid edit and Save & Close -> saves and disposes!
                    field.setText("valid-url");
                    fireWindowClosing(modal);
                    assertEquals(2, promptCount.get());
                    assertFalse(modal.isDisplayable(), "Modal must dispose after valid Save and Close");
                    assertEquals("valid-url", value.get());
                } finally {
                    modal.dispose();
                }
            });
        } finally {
            SettingsCloseGuard.clearTestPrompter();
            SettingsControlRenderer.clearTestRejectedChangeDisplayer();
        }
    }

    @Test
    void dismissClearsSettingsSlotSoPendingAsyncActionCompletionDoesNotReopenSettings() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(defaultRuntimeSettings());
        final CompletableFuture<SettingsActionResult> pendingCompletion = new CompletableFuture<>();
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                CorePluginManagement.CORE_PLUGIN_ID,
                new SettingsContribution(
                        "async.action",
                        new SettingsTab("runtime", i18n.text("settings.tab.runtime"), OptionalInt.of(100)),
                        OptionalInt.of(90),
                        new SettingsControl.Action("async.action", "Run Async Check", () -> new SettingsActionHandle() {
                            @Override
                            public SettingsActionProgress progress() {
                                return SettingsActionProgress.indeterminate("Working");
                            }

                            @Override
                            public dev.turboism.sdk.plugin.Registration onProgress(
                                    final java.util.function.Consumer<SettingsActionProgress> listener) {
                                return () -> {};
                            }

                            @Override
                            public CompletionStage<SettingsActionResult> completion() {
                                return pendingCompletion;
                            }

                            @Override
                            public boolean cancel() {
                                return false;
                            }
                        })));

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(stored),
                    store::snapshot,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(windows::showSettings);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.currentSettingsDialog();
                assertNotNull(dialog);
                assertTrue(dialog.isDisplayable());
                final JButton actionButton = findButtonByText(dialog, "Run Async Check");
                assertNotNull(actionButton);
                actionButton.doClick();

                final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                assertNotNull(footer);
                footer.cancelButton().doClick();

                assertFalse(dialog.isDisplayable(), "Dismiss must dispose the settings dialog");
                assertNull(windows.currentSettingsDialog(), "Dismiss must clear settingsSlot");
            });

            // Complete the async action after the user dismissed settings; dialog must stay closed.
            pendingCompletion.complete(SettingsActionResult.succeeded("Done", "Completed"));
            SwingUtilities.invokeAndWait(() -> assertNull(
                    windows.currentSettingsDialog(),
                    "Pending async SettingsAction completion must not reopen dismissed settings"));
        }
    }

    @Test
    void closeGuardIgnoresDisposedAndReentrantCloseEvents() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(defaultRuntimeSettings());
        final AtomicInteger promptCount = new AtomicInteger();
        final AtomicReference<JDialog> activeDialog = new AtomicReference<>();
        SettingsCloseGuard.setTestPrompter((owner, title, message, save, discard, keep) -> {
            final int count = promptCount.incrementAndGet();
            // Simulate a reentrant Escape arriving while the confirmation prompt is already open.
            if (count == 1 && activeDialog.get() != null) {
                triggerEscape(activeDialog.get());
            }
            return SettingsCloseGuard.UnsavedDecision.DISCARD;
        });

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host,
                    i18n,
                    inMemorySettings(stored),
                    List::of,
                    emptyPlugins(),
                    KeybindingService.unavailable(),
                    () -> {});

            SwingUtilities.invokeAndWait(windows::showSettings);
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.currentSettingsDialog();
                assertNotNull(dialog);
                activeDialog.set(dialog);
                final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                assertNotNull(footer);
                final JCheckBox safeMode = findCheckBox(dialog, i18n.text("settings.safe-mode"));
                assertNotNull(safeMode);
                safeMode.doClick();
                assertTrue(footer.applyButton().isEnabled());

                footer.cancelButton().doClick();
                assertEquals(1, promptCount.get(), "Reentrant Escape during prompt must not open a second prompt");
                assertFalse(dialog.isDisplayable());
                assertNull(windows.currentSettingsDialog());

                // Queued follow-up Cancel / ESC / windowClosing events on disposed dialog must be no-ops.
                footer.cancelButton().doClick();
                triggerEscape(dialog);
                fireWindowClosing(dialog);
                assertEquals(1, promptCount.get(), "Disposed dialog must not re-enter close guard or prompt again");
            });
        } finally {
            SettingsCloseGuard.clearTestPrompter();
        }
    }

    @Test
    void allCoreLocalizationBundlesDefineUnsavedHintAndCloseConfirmationKeys() throws IOException {
        for (final String bundlePath : ALL_BUNDLES) {
            final Properties props = new Properties();
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(bundlePath)) {
                assertNotNull(stream, "Missing bundle: " + bundlePath);
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
            for (final String key : REQUIRED_KEYS) {
                final String val = props.getProperty(key);
                assertNotNull(val, "Missing key " + key + " in " + bundlePath);
                assertFalse(val.isBlank(), "Blank key " + key + " in " + bundlePath);
            }
        }
    }

    private static void triggerEscape(final JDialog dialog) {
        final Object actionKey = dialog.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
        assertNotNull(actionKey, "Dialog must bind VK_ESCAPE to close guard");
        final Action action = dialog.getRootPane().getActionMap().get(actionKey);
        assertNotNull(action, "Escape action must exist in rootPane ActionMap");
        action.actionPerformed(new ActionEvent(dialog.getRootPane(), ActionEvent.ACTION_PERFORMED, "escape"));
    }

    private static void fireWindowClosing(final JDialog dialog) {
        final WindowEvent event = new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING);
        for (var listener : dialog.getWindowListeners()) {
            listener.windowClosing(event);
        }
    }

    private static RuntimeSettings defaultRuntimeSettings() {
        return new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false);
    }

    private static RuntimeSettingsService inMemorySettings(final AtomicReference<RuntimeSettings> stored) {
        return new RuntimeSettingsService() {
            @Override
            public RuntimeSettings read() {
                return stored.get();
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings value) {
                stored.set(value);
                return value;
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

    private static SettingsAction noopAction() {
        return () -> new SettingsActionHandle() {
            @Override
            public SettingsActionProgress progress() {
                return SettingsActionProgress.indeterminate("Running");
            }

            @Override
            public dev.turboism.sdk.plugin.Registration onProgress(
                    final java.util.function.Consumer<SettingsActionProgress> listener) {
                return () -> {};
            }

            @Override
            public CompletionStage<SettingsActionResult> completion() {
                return CompletableFuture.completedFuture(SettingsActionResult.succeeded("Done", "OK"));
            }

            @Override
            public boolean cancel() {
                return false;
            }
        };
    }

    private static PluginLocalization loadLocalization() throws IOException {
        final Properties props = new Properties();
        try (InputStream stream = SettingsDirtyStateAndCloseGuardTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/i18n/messages.properties")) {
            assertNotNull(stream);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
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

    private static JCheckBox findCheckBox(final Container root, final String text) {
        for (JCheckBox box : findAllOfType(root, JCheckBox.class)) {
            if (text.equals(box.getText())) return box;
        }
        return null;
    }

    private static JCheckBox findCheckBoxByName(final Container root, final String name) {
        for (JCheckBox box : findAllOfType(root, JCheckBox.class)) {
            if (name.equals(box.getName())) return box;
        }
        return null;
    }

    private static JTextField findTextFieldByName(final Container root, final String name) {
        for (JTextField field : findAllOfType(root, JTextField.class)) {
            if (name.equals(field.getName())) return field;
        }
        return null;
    }

    private static JButton findButtonByName(final Container root, final String name) {
        for (JButton button : findAllOfType(root, JButton.class)) {
            if (name.equals(button.getName())) return button;
        }
        return null;
    }

    private static JButton findButtonByText(final Container root, final String text) {
        for (JButton button : findAllOfType(root, JButton.class)) {
            if (text.equals(button.getText())) return button;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static JComboBox<String> findComboWithItem(final Container root, final String item) {
        for (JComboBox<?> combo : findAllOfType(root, JComboBox.class)) {
            for (int i = 0; i < combo.getItemCount(); i++) {
                if (item.equals(combo.getItemAt(i))) {
                    return (JComboBox<String>) combo;
                }
            }
        }
        return null;
    }

    private static JComboBox<?> findComboWithOptionValue(final Container root, final String value) {
        for (JComboBox<?> combo : findAllOfType(root, JComboBox.class)) {
            for (int i = 0; i < combo.getItemCount(); i++) {
                final Object item = combo.getItemAt(i);
                if (item instanceof SettingsControl.Option option && value.equals(option.value())) {
                    return combo;
                }
            }
        }
        return null;
    }

    private static void selectOptionValue(final JComboBox<?> combo, final String value) {
        for (int i = 0; i < combo.getItemCount(); i++) {
            final Object item = combo.getItemAt(i);
            if (item instanceof SettingsControl.Option option && value.equals(option.value())) {
                combo.setSelectedIndex(i);
                return;
            }
        }
        throw new AssertionError("Option not found: " + value);
    }

    private static <T extends Component> T findFirstOfType(final Container root, final Class<T> type) {
        final List<T> matches = findAllOfType(root, type);
        return matches.isEmpty() ? null : matches.get(0);
    }

    private static <T extends Component> List<T> findAllOfType(final Container root, final Class<T> type) {
        final List<T> result = new ArrayList<>();
        collectOfType(root, type, result);
        return result;
    }

    private static <T extends Component> void collectOfType(
            final Container container, final Class<T> type, final List<T> out) {
        for (Component child : container.getComponents()) {
            if (type.isInstance(child)) {
                out.add(type.cast(child));
            }
            if (child instanceof JTabbedPane tabs) {
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    final Component tabComponent = tabs.getComponentAt(i);
                    if (tabComponent instanceof Container tabContainer) {
                        collectOfType(tabContainer, type, out);
                    }
                }
            } else if (child instanceof Container childContainer) {
                collectOfType(childContainer, type, out);
            }
        }
    }
}

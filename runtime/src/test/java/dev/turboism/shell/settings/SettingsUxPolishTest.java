package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.GraalRuntimeFailureFormatter;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class SettingsUxPolishTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    @Test
    void localeDropdownRendersFriendlyNativeNamesAndPersistsExactBcp47Codes() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties");
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final RuntimeSettingsService service = inMemorySettingsService(stored, null);

        final List<String> messages = new ArrayList<>();
        SettingsWindows.setTestMessageDisplayer((owner, title, message) -> messages.add(message));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host, i18n, service, List::of, emptyPlugins(), KeybindingService.unavailable(), () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JComboBox<String> localeCombo = findLocaleCombo(dialog);
                    assertNotNull(localeCombo, "Language dropdown should exist");
                    final JList<String> probeList = new JList<>();

                    assertEquals("Automatic", renderedComboText(localeCombo, probeList, "system"));
                    assertEquals("English", renderedComboText(localeCombo, probeList, "en"));
                    assertEquals("日本語", renderedComboText(localeCombo, probeList, "ja"));
                    assertEquals("한국어", renderedComboText(localeCombo, probeList, "ko"));
                    assertEquals("简体中文", renderedComboText(localeCombo, probeList, "zh-Hans"));
                    assertEquals("繁體中文", renderedComboText(localeCombo, probeList, "zh-Hant"));

                    localeCombo.setSelectedItem("zh-Hans");
                    clickButton(dialog, i18n.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });

            assertEquals("zh-Hans", stored.get().locale());
            assertEquals(List.of(i18n.text("settings.saved")), messages);
        } finally {
            SettingsWindows.clearTestMessageDisplayer();
        }
    }

    @Test
    void dirtyStateTrackingDifferentiatesUnchangedImmediateAndRestartChanges() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties");
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final RuntimeSettingsService service = inMemorySettingsService(stored, null);

        final List<String> messages = new ArrayList<>();
        SettingsWindows.setTestMessageDisplayer((owner, title, message) -> messages.add(message));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host, i18n, service, List::of, emptyPlugins(), KeybindingService.unavailable(), () -> {});

            // 1. Unchanged -> closes silently without confirmation dialog
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    clickButton(dialog, i18n.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });
            assertTrue(messages.isEmpty(), "Expected no modal when settings are unchanged, got: " + messages);

            // 2. Immediate-only change (Log level) -> closes silently without confirmation modal
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JComboBox<String> logLevelCombo = findComboWithItem(dialog, "DEBUG");
                    assertNotNull(logLevelCombo);
                    logLevelCombo.setSelectedItem("DEBUG");
                    clickButton(dialog, i18n.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });
            assertEquals("DEBUG", stored.get().logLevel());
            assertTrue(messages.isEmpty(), "Expected no blocking modal on immediate save, got: " + messages);

            // 2b. Clicking Apply updates inline ActionFeedback without closing or showing a modal
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JComboBox<String> logLevelCombo = findComboWithItem(dialog, "WARN");
                    assertNotNull(logLevelCombo);
                    logLevelCombo.setSelectedItem("WARN");
                    clickButton(dialog, i18n.text("common.apply"));
                    final ActionFeedback feedback = findFirstOfType(dialog, ActionFeedback.class);
                    assertNotNull(feedback, "Expected shared ActionFeedback bar in SettingsWindows");
                    assertEquals(i18n.text("settings.saved.immediate"), feedback.statusText());
                } finally {
                    dialog.dispose();
                }
            });
            assertEquals("WARN", stored.get().logLevel());
            assertTrue(messages.isEmpty(), "Expected no modal on Apply, got: " + messages);

            // 3. Restart-requiring change (Safe Mode) -> shows restart notice
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JCheckBox safeMode = findCheckBox(dialog, i18n.text("settings.safe-mode"));
                    assertNotNull(safeMode);
                    safeMode.setSelected(true);
                    clickButton(dialog, i18n.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });
            assertTrue(stored.get().safeMode());
            assertEquals(List.of(i18n.text("settings.saved")), messages);
        } finally {
            SettingsWindows.clearTestMessageDisplayer();
        }
    }

    @Test
    void contributedControlsTrackImmediateVsRestartDirtyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties");
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final RuntimeSettingsService service = inMemorySettingsService(stored, null);

        final boolean[] autoUpdate = {false};
        final boolean[] perfFlag = {false};
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                "core",
                new SettingsContribution(
                        "turboism-updates-automatic",
                        new SettingsTab("startup", i18n.text("settings.tab.startup"), OptionalInt.of(100)),
                        OptionalInt.of(10),
                        new SettingsControl.Toggle(
                                "turboism-updates-automatic",
                                "Auto update",
                                SettingsBinding.of(() -> autoUpdate[0], v -> autoUpdate[0] = v))));
        store.register(
                "core",
                new SettingsContribution(
                        "perf-flag",
                        new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                        OptionalInt.of(10),
                        new SettingsControl.Toggle(
                                "perf-flag",
                                "Perf flag",
                                SettingsBinding.of(() -> perfFlag[0], v -> perfFlag[0] = v))));

        final List<String> messages = new ArrayList<>();
        SettingsWindows.setTestMessageDisplayer((owner, title, message) -> messages.add(message));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host, i18n, service, store::snapshot, emptyPlugins(), KeybindingService.unavailable(), () -> {});

            // Startup update toggle is immediate -> closes silently without confirmation modal
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JCheckBox toggle = findCheckBox(dialog, "Auto update");
                    assertNotNull(toggle);
                    toggle.doClick();
                    clickButton(dialog, i18n.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });
            assertTrue(autoUpdate[0]);
            assertTrue(messages.isEmpty(), "Expected no modal for immediate contributed toggle, got: " + messages);

            // Performance tab toggle requires restart -> restart confirmation
            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JCheckBox toggle = findCheckBox(dialog, "Perf flag");
                    assertNotNull(toggle);
                    toggle.doClick();
                    clickButton(dialog, i18n.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });
            assertTrue(perfFlag[0]);
            assertEquals(List.of(i18n.text("settings.saved")), messages);
        } finally {
            SettingsWindows.clearTestMessageDisplayer();
        }
    }

    @Test
    void saveFailureWithNullMessageUsesLocalizedFallbackKey() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization ja = loadLocalization("META-INF/turboism/i18n/messages_ja.properties");
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final RuntimeSettingsService failingService =
                inMemorySettingsService(stored, new RuntimeException((String) null));

        final List<String> messages = new ArrayList<>();
        SettingsWindows.setTestMessageDisplayer((owner, title, message) -> messages.add(message));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host, ja, failingService, List::of, emptyPlugins(), KeybindingService.unavailable(), () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    final JCheckBox safeMode = findCheckBox(dialog, ja.text("settings.safe-mode"));
                    assertNotNull(safeMode);
                    safeMode.setSelected(true);
                    clickButton(dialog, ja.text("common.ok"));
                } finally {
                    dialog.dispose();
                }
            });

            assertEquals(List.of(ja.text("settings.save-failed")), messages);
            assertFalse(messages.get(0).contains("Failed to save settings."), "Should not use hardcoded English");
        } finally {
            SettingsWindows.clearTestMessageDisplayer();
        }
    }

    @Test
    void runtimeAndMaintenanceControlsHaveWrappedLocalizedTooltips() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties");
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final RuntimeSettingsService service = inMemorySettingsService(stored, null);

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsWindows windows = new SettingsWindows(
                    host, i18n, service, List::of, emptyPlugins(), KeybindingService.unavailable(), () -> {});

            SwingUtilities.invokeAndWait(() -> {
                final JDialog dialog = windows.createSettingsDialog();
                try {
                    assertTooltipContains(findComboWithItem(dialog, "DEBUG"), i18n.text("settings.log-level.tooltip"));
                    assertTooltipContains(
                            findFirstOfType(dialog, JSpinner.class), i18n.text("settings.max-log-storage-mib.tooltip"));
                    assertTooltipContains(findLocaleCombo(dialog), i18n.text("settings.locale.tooltip"));
                    assertTooltipContains(
                            findCheckBox(dialog, i18n.text("settings.safe-mode")),
                            i18n.text("settings.safe-mode.tooltip"));
                    assertTooltipContains(
                            findCheckBox(dialog, i18n.text("settings.use-text-icon")),
                            i18n.text("settings.use-text-icon.tooltip"));
                    assertTooltipContains(
                            findCheckBox(dialog, i18n.text("settings.separate-export-save-directory")),
                            i18n.text("settings.separate-export-save-directory.tooltip"));

                    assertTooltipContains(
                            findButton(dialog, i18n.text("settings.clean-empty-docks")),
                            i18n.text("settings.clean-empty-docks.tooltip"));
                    assertTooltipContains(
                            findButton(dialog, i18n.text("settings.new-user-guide")),
                            i18n.text("settings.new-user-guide.tooltip"));
                    assertTooltipContains(
                            findButton(dialog, i18n.text("settings.open-home")),
                            i18n.text("settings.open-home.tooltip"));
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    void graalVmInstallFailureFormatsPlainMessageAndSupportsRetry() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties");
        final AtomicInteger installAttempts = new AtomicInteger();
        final CubismJvmSettingsService jvmService = new CubismJvmSettingsService() {
            private CubismJvm current = CubismJvm.BUNDLED;

            @Override
            public CubismJvm read() {
                return current;
            }

            @Override
            public CubismJvm save(final CubismJvm value) {
                current = value;
                return value;
            }

            @Override
            public ManagedRuntimeStatus managedRuntimeStatus() {
                return new ManagedRuntimeStatus(
                        ManagedRuntimeState.ABSENT,
                        MANAGED_GRAAL_VERSION,
                        MANAGED_JAVA_VERSION,
                        Optional.empty(),
                        0L,
                        0L,
                        "",
                        "");
            }

            @Override
            public ManagedRuntimeOperation installManagedRuntime() {
                final int attempt = installAttempts.incrementAndGet();
                final ManagedRuntimeStatus terminal =
                        switch (attempt) {
                            case 1 ->
                                new ManagedRuntimeStatus(
                                        ManagedRuntimeState.FAILED,
                                        MANAGED_GRAAL_VERSION,
                                        MANAGED_JAVA_VERSION,
                                        Optional.empty(),
                                        0L,
                                        0L,
                                        "GRAAL_RUNTIME_DOWNLOAD_TIMEOUT",
                                        "raw timeout");
                            case 2 ->
                                new ManagedRuntimeStatus(
                                        ManagedRuntimeState.FAILED,
                                        MANAGED_GRAAL_VERSION,
                                        MANAGED_JAVA_VERSION,
                                        Optional.empty(),
                                        0L,
                                        0L,
                                        "GRAAL_RUNTIME_HOST_PROBE_FAILED",
                                        "raw host probe");
                            default ->
                                new ManagedRuntimeStatus(
                                        ManagedRuntimeState.READY,
                                        MANAGED_GRAAL_VERSION,
                                        MANAGED_JAVA_VERSION,
                                        Optional.empty(),
                                        100L,
                                        100L,
                                        "",
                                        "ready");
                        };
                return new ManagedRuntimeOperation() {
                    @Override
                    public ManagedRuntimeStatus status() {
                        return terminal;
                    }

                    @Override
                    public CompletionStage<ManagedRuntimeStatus> completion() {
                        return CompletableFuture.completedFuture(terminal);
                    }

                    @Override
                    public boolean cancel() {
                        return false;
                    }
                };
            }
        };

        final SettingsContribution contribution = CubismJvmSettingsContribution.create(i18n, jvmService);
        final SettingsControl.Choice choice = (SettingsControl.Choice) contribution.control();
        final var decision = choice.validator().validate("bundled", "graalvm");
        assertTrue(decision.action().isPresent(), "Expected managed GraalVM install action");

        final SettingsActionResult firstResult = decision.action()
                .orElseThrow()
                .action()
                .start()
                .completion()
                .toCompletableFuture()
                .join();
        assertFalse(firstResult.succeeded());
        assertFalse(firstResult.message().contains("GRAAL_RUNTIME_"));
        assertEquals(i18n.text(GraalRuntimeFailureFormatter.ERROR_TIMEOUT_KEY), firstResult.message());

        final SettingsActionResult secondResult = decision.action()
                .orElseThrow()
                .action()
                .start()
                .completion()
                .toCompletableFuture()
                .join();
        assertFalse(secondResult.succeeded());
        assertFalse(secondResult.message().contains("GRAAL_RUNTIME_"));
        assertEquals(i18n.text(GraalRuntimeFailureFormatter.ERROR_HOST_PROBE_KEY), secondResult.message());

        final SettingsActionResult thirdResult = decision.action()
                .orElseThrow()
                .action()
                .start()
                .completion()
                .toCompletableFuture()
                .join();
        assertTrue(thirdResult.succeeded());

        // Verify SettingsControlRenderer retries via failureRetryPrompter on retryable failure
        installAttempts.set(0);
        final List<String> shownFailureMessages = new ArrayList<>();
        final List<String> retryLabels = new ArrayList<>();
        final AtomicInteger promptCount = new AtomicInteger();
        SettingsControlRenderer.setTestFailureRetryPrompter((owner, title, message, retryLabel, cancelLabel) -> {
            shownFailureMessages.add(message);
            retryLabels.add(retryLabel);
            return promptCount.incrementAndGet() == 1; // Retry once, then cancel
        });
        try (ShellWindowHost host = new ShellWindowHost()) {
            final AtomicInteger succeeded = new AtomicInteger();
            final SettingsControlRenderer renderer =
                    new SettingsControlRenderer(host, i18n, () -> null, d -> succeeded.incrementAndGet());
            SwingUtilities.invokeAndWait(
                    () -> renderer.runSettingsAction(null, decision.action().orElseThrow()));

            final long deadline = System.currentTimeMillis() + 5000L;
            while (promptCount.get() < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L);
            }
            assertEquals(2, installAttempts.get(), "Expected initial attempt + 1 retry");
            assertEquals(2, shownFailureMessages.size());
            assertEquals(i18n.text(GraalRuntimeFailureFormatter.ERROR_TIMEOUT_KEY), shownFailureMessages.get(0));
            assertEquals(i18n.text(GraalRuntimeFailureFormatter.ERROR_HOST_PROBE_KEY), shownFailureMessages.get(1));
            assertEquals(List.of("Retry", "Retry"), retryLabels);
            assertEquals(0, succeeded.get());
        } finally {
            SettingsControlRenderer.clearTestFailureRetryPrompter();
        }
    }

    @Test
    void performanceTooltipsUseDynamicCatalogCountsAndPlainLanguageAcrossAllBundles() throws IOException {
        final String totalCount =
                Integer.toString(OptimizationCatalog.persisted().size());
        final String defaultCount =
                Integer.toString(OptimizationCatalog.defaultEnabled().size());

        try (ShellWindowHost host = new ShellWindowHost()) {
            for (String bundlePath : ALL_BUNDLES) {
                final Properties props = loadBundle(bundlePath);
                final PluginLocalization i18n = localizationFrom(props);

                final String rawPresetTooltip = props.getProperty("settings.performance.preset.tooltip", "");
                assertTrue(rawPresetTooltip.contains("{0}"), bundlePath + " preset tooltip missing {0}");
                assertTrue(rawPresetTooltip.contains("{1}"), bundlePath + " preset tooltip missing {1}");
                assertFalse(rawPresetTooltip.contains("43"), bundlePath + " preset tooltip still hardcodes 43");
                assertFalse(rawPresetTooltip.contains("32"), bundlePath + " preset tooltip still hardcodes 32");

                final String rawRecTooltip = props.getProperty("settings.performance.recommendation.tooltip", "");
                assertTrue(rawRecTooltip.contains("{0}"), bundlePath + " recommendation tooltip missing {0}");
                assertFalse(rawRecTooltip.contains("32"), bundlePath + " recommendation tooltip still hardcodes 32");

                final SettingsControlRenderer renderer = new SettingsControlRenderer(host, i18n, () -> null, d -> {});
                final String formattedPreset = renderer.formatTooltipForKey("settings.performance.preset.tooltip");
                assertTrue(
                        formattedPreset.contains(totalCount),
                        bundlePath + " formatted preset tooltip missing total count");
                assertTrue(
                        formattedPreset.contains(defaultCount),
                        bundlePath + " formatted preset tooltip missing default count");

                final String formattedRec = renderer.formatTooltipForKey("settings.performance.recommendation.tooltip");
                assertTrue(
                        formattedRec.contains(defaultCount),
                        bundlePath + " formatted recommendation tooltip missing default count");

                final String memNote = props.getProperty("settings.cubism-jvm.memory-profile-note", "");
                assertFalse(memNote.contains("-Xmx"), bundlePath + " memory-profile-note still mentions -Xmx");
                assertFalse(
                        memNote.toLowerCase(Locale.ROOT).contains("soft-reference"),
                        bundlePath + " memory-profile-note still mentions soft-reference");

                for (String requiredKey : List.of(
                        "common.retry",
                        "settings.save-failed",
                        "settings.saved.immediate",
                        "settings.log-level.tooltip",
                        "settings.max-log-storage-mib.tooltip",
                        "settings.locale.tooltip",
                        "settings.safe-mode.tooltip",
                        "settings.use-text-icon.tooltip",
                        "settings.separate-export-save-directory.tooltip",
                        "settings.clean-empty-docks.tooltip",
                        "settings.new-user-guide.tooltip",
                        "settings.open-home.tooltip")) {
                    assertTrue(props.containsKey(requiredKey), bundlePath + " missing required key: " + requiredKey);
                    assertFalse(props.getProperty(requiredKey).isBlank(), bundlePath + " blank key: " + requiredKey);
                }
            }
        }
    }

    private static String renderedComboText(
            final JComboBox<String> combo, final JList<String> probeList, final String value) {
        final Component rendered = combo.getRenderer().getListCellRendererComponent(probeList, value, 0, false, false);
        assertTrue(rendered instanceof JLabel, "Expected JLabel from ListCellRenderer");
        return ((JLabel) rendered).getText();
    }

    private static void assertTooltipContains(final JComponent component, final String expectedText) {
        assertNotNull(component, "Component should exist");
        final String tooltip = component.getToolTipText();
        assertNotNull(tooltip, "Tooltip should be attached to " + component);
        assertTrue(tooltip.startsWith("<html>"), "Tooltip should be HTML-wrapped: " + tooltip);
        assertTrue(
                tooltip.contains(expectedText),
                "Expected tooltip to contain [" + expectedText + "] but was: " + tooltip);
    }

    @SuppressWarnings("unchecked")
    private static JComboBox<String> findLocaleCombo(final Container root) {
        return findComboWithItem(root, "zh-Hans");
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

    private static JCheckBox findCheckBox(final Container root, final String text) {
        for (JCheckBox box : findAllOfType(root, JCheckBox.class)) {
            if (text.equals(box.getText())) return box;
        }
        return null;
    }

    private static JButton findButton(final Container root, final String text) {
        for (JButton button : findAllOfType(root, JButton.class)) {
            if (text.equals(button.getText())) return button;
        }
        return null;
    }

    private static void clickButton(final Container root, final String text) {
        final JButton button = findButton(root, text);
        assertNotNull(button, "Button not found: " + text);
        button.doClick();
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

    private static RuntimeSettingsService inMemorySettingsService(
            final AtomicReference<RuntimeSettings> stored, final RuntimeException saveError) {
        return new RuntimeSettingsService() {
            @Override
            public RuntimeSettings read() {
                return stored.get();
            }

            @Override
            public RuntimeSettings save(final RuntimeSettings value) {
                if (saveError != null) throw saveError;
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

    private static PluginLocalization loadLocalization(final String resourcePath) throws IOException {
        return localizationFrom(loadBundle(resourcePath));
    }

    private static Properties loadBundle(final String resourcePath) throws IOException {
        final Properties props = new Properties();
        try (InputStream stream = SettingsUxPolishTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "Missing resource: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
        }
        return props;
    }

    private static PluginLocalization localizationFrom(final Properties props) {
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
}

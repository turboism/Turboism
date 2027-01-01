package dev.turboism.shell.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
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
import dev.turboism.sdk.ui.settings.SettingsDecisionAction;
import dev.turboism.sdk.ui.settings.SettingsTab;
import dev.turboism.shell.shared.CoreDialogs;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Verifies unified settings footer, cross-tab validation focus, dialog severity, and push-based progress. */
class SettingsFooterAndProgressTest {

    @Test
    void settingsWindowsUsesSharedFooterAndReportsRestartNoticeInActionFeedbackOnApply() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final List<String> modalMessages = new ArrayList<>();
        SettingsWindows.setTestMessageDisplayer((owner, title, message) -> modalMessages.add(message));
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
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(footer, "SettingsWindows must use shared SettingsFooterPanel");
                    assertSame(footer.okButton(), dialog.getRootPane().getDefaultButton());
                    assertEquals("default", footer.okButton().getClientProperty("JButton.buttonType"));

                    final JCheckBox safeMode = findCheckBox(dialog, i18n.text("settings.safe-mode"));
                    assertNotNull(safeMode);
                    safeMode.setSelected(true);
                    footer.applyButton().doClick();

                    assertTrue(stored.get().safeMode());
                    assertEquals(i18n.text("settings.saved"), footer.feedback().statusText());
                    assertTrue(modalMessages.isEmpty(), "Apply must not open a blocking modal");
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            SettingsWindows.clearTestMessageDisplayer();
        }
    }

    @Test
    void validationFailureOnInactiveTabSwitchesTabAndFocusesInvalidFieldInSettingsWindows() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicReference<RuntimeSettings> stored = new AtomicReference<>(
                new RuntimeSettings(false, "INFO", 128, false, false, false, false, "system", false));
        final AtomicReference<String> pathValue = new AtomicReference<>("");
        final AtomicReference<String> secretValue = new AtomicReference<>("");
        final SettingsContributionStore store = new SettingsContributionStore();
        store.register(
                "core",
                new SettingsContribution(
                        "custom.path",
                        new SettingsTab("performance", i18n.text("settings.tab.performance"), OptionalInt.of(200)),
                        OptionalInt.of(10),
                        new SettingsControl.Text(
                                "custom.path",
                                "Custom Path",
                                20,
                                SettingsBinding.of(pathValue::get, pathValue::set),
                                (previous, proposed) -> proposed.contains("bad")
                                        ? SettingsChangeDecision.rejected("Invalid Path", "Path is invalid")
                                        : SettingsChangeDecision.allow())));
        store.register(
                "core",
                new SettingsContribution(
                        "custom.secret",
                        new SettingsTab("startup", i18n.text("settings.tab.startup"), OptionalInt.of(300)),
                        OptionalInt.of(10),
                        new SettingsControl.Password(
                                "custom.secret",
                                "Secret",
                                16,
                                SettingsBinding.of(secretValue::get, secretValue::set),
                                (previous, proposed) -> proposed.equals("weak")
                                        ? SettingsChangeDecision.rejected("Weak Secret", "Secret is too weak")
                                        : SettingsChangeDecision.allow(),
                                Optional.empty())));

        final List<String> rejectedTitles = new ArrayList<>();
        SettingsControlRenderer.setTestRejectedChangeDisplayer(
                (owner, decision) -> rejectedTitles.add(decision.title()));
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
                    final JTabbedPane tabs = findFirstOfType(dialog, JTabbedPane.class);
                    final SettingsFooterPanel footer = findFirstOfType(dialog, SettingsFooterPanel.class);
                    assertNotNull(tabs);
                    assertNotNull(footer);

                    final JTextField pathField = findFirstOfType((Container) tabs.getComponentAt(1), JTextField.class);
                    assertNotNull(pathField);
                    pathField.setText("bad/path");
                    tabs.setSelectedIndex(0); // Runtime tab (inactive Performance tab holds pathField)

                    footer.applyButton().doClick();

                    assertEquals(1, tabs.getSelectedIndex(), "Must switch to Performance tab on rejected text field");
                    assertEquals(List.of("Invalid Path"), rejectedTitles);
                    assertEquals(
                            i18n.text("plugin-settings.validation-failed"),
                            footer.feedback().statusText());

                    // Fix text field, enter weak password on Startup tab, switch back to Runtime tab, and save.
                    pathField.setText("valid/path");
                    final JPasswordField secretField =
                            findFirstOfType((Container) tabs.getComponentAt(2), JPasswordField.class);
                    assertNotNull(secretField);
                    secretField.setText("weak");
                    tabs.setSelectedIndex(0);

                    footer.okButton().doClick();

                    assertEquals(2, tabs.getSelectedIndex(), "Must switch to Startup tab on rejected password field");
                    assertEquals(List.of("Invalid Path", "Weak Secret"), rejectedTitles);
                } finally {
                    dialog.dispose();
                }
            });
        } finally {
            SettingsControlRenderer.clearTestRejectedChangeDisplayer();
        }
    }

    @Test
    void coreDialogsHelpersUseExpectedSeverityLevels() {
        final JOptionPane errorPane = CoreDialogs.createMessagePane("Save failed", JOptionPane.ERROR_MESSAGE);
        assertEquals(JOptionPane.ERROR_MESSAGE, errorPane.getMessageType());

        final JOptionPane warningPane = CoreDialogs.createMessagePane("Invalid input", JOptionPane.WARNING_MESSAGE);
        assertEquals(JOptionPane.WARNING_MESSAGE, warningPane.getMessageType());
    }

    @Test
    void cubismJvmInstallHandleForwardsPushProgressEventsAndDetachesOnClose() throws Exception {
        final PluginLocalization i18n = loadLocalization();
        final CopyOnWriteArrayList<Consumer<CubismJvmSettingsService.ManagedRuntimeStatus>> listeners =
                new CopyOnWriteArrayList<>();
        final CompletableFuture<CubismJvmSettingsService.ManagedRuntimeStatus> completion = new CompletableFuture<>();
        final AtomicReference<CubismJvmSettingsService.ManagedRuntimeStatus> currentStatus =
                new AtomicReference<>(new CubismJvmSettingsService.ManagedRuntimeStatus(
                        CubismJvmSettingsService.ManagedRuntimeState.ABSENT,
                        CubismJvmSettingsService.MANAGED_GRAAL_VERSION,
                        CubismJvmSettingsService.MANAGED_JAVA_VERSION,
                        Optional.empty(),
                        0L,
                        0L,
                        "",
                        ""));

        final CubismJvmSettingsService service = new CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return CubismJvm.BUNDLED;
            }

            @Override
            public CubismJvm save(final CubismJvm value) {
                return value;
            }

            @Override
            public ManagedRuntimeStatus managedRuntimeStatus() {
                return currentStatus.get();
            }

            @Override
            public ManagedRuntimeOperation installManagedRuntime() {
                return new ManagedRuntimeOperation() {
                    @Override
                    public ManagedRuntimeStatus status() {
                        return currentStatus.get();
                    }

                    @Override
                    public Runnable onStatus(final Consumer<ManagedRuntimeStatus> listener) {
                        listeners.add(listener);
                        return () -> listeners.remove(listener);
                    }

                    @Override
                    public CompletionStage<ManagedRuntimeStatus> completion() {
                        return completion;
                    }

                    @Override
                    public boolean cancel() {
                        return false;
                    }
                };
            }
        };

        final SettingsContribution contribution = CubismJvmSettingsContribution.create(i18n, service);
        final SettingsControl.Choice choice = (SettingsControl.Choice) contribution.control();
        final SettingsActionHandle handle = choice.validator()
                .validate("bundled", "graalvm")
                .action()
                .orElseThrow()
                .action()
                .start();

        final List<SettingsActionProgress> received = new ArrayList<>();
        final Registration registration = handle.onProgress(received::add);
        assertEquals(1, listeners.size());

        final CubismJvmSettingsService.ManagedRuntimeStatus downloading =
                new CubismJvmSettingsService.ManagedRuntimeStatus(
                        CubismJvmSettingsService.ManagedRuntimeState.INSTALLING,
                        CubismJvmSettingsService.MANAGED_GRAAL_VERSION,
                        CubismJvmSettingsService.MANAGED_JAVA_VERSION,
                        Optional.empty(),
                        5L * 1024L * 1024L,
                        10L * 1024L * 1024L,
                        "",
                        "downloading");
        currentStatus.set(downloading);
        listeners.forEach(listener -> listener.accept(downloading));

        assertEquals(1, received.size());
        assertEquals(5L * 1024L * 1024L, received.get(0).completed());
        assertEquals(10L * 1024L * 1024L, received.get(0).total());

        registration.close();
        assertTrue(listeners.isEmpty(), "Closing Registration must detach status listener");
    }

    @Test
    void settingsControlRendererDrivesProgressFromPushEventsAndDetachesOnFinish() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires display");
        final PluginLocalization i18n = loadLocalization();
        final AtomicBoolean listenerAttached = new AtomicBoolean(false);
        final AtomicReference<Consumer<SettingsActionProgress>> listenerRef = new AtomicReference<>();
        final CompletableFuture<SettingsActionResult> completion = new CompletableFuture<>();
        final CountDownLatch detached = new CountDownLatch(1);
        final CountDownLatch completedUi = new CountDownLatch(1);

        final SettingsAction action = () -> new SettingsActionHandle() {
            @Override
            public SettingsActionProgress progress() {
                return SettingsActionProgress.indeterminate("Starting...");
            }

            @Override
            public Registration onProgress(final Consumer<SettingsActionProgress> listener) {
                listenerAttached.set(true);
                listenerRef.set(listener);
                return () -> {
                    listenerAttached.set(false);
                    listenerRef.set(null);
                    detached.countDown();
                };
            }

            @Override
            public CompletionStage<SettingsActionResult> completion() {
                return completion;
            }

            @Override
            public boolean cancel() {
                return false;
            }
        };

        try (ShellWindowHost host = new ShellWindowHost()) {
            final SettingsControlRenderer renderer =
                    new SettingsControlRenderer(host, i18n, () -> null, d -> completedUi.countDown());
            SwingUtilities.invokeAndWait(
                    () -> renderer.runSettingsAction(null, new SettingsDecisionAction("Install", action)));

            assertTrue(listenerAttached.get(), "Renderer must attach progress listener");
            final Consumer<SettingsActionProgress> listener = listenerRef.get();
            assertNotNull(listener);

            listener.accept(new SettingsActionProgress(50L, 100L, "Downloading 50%"));
            listener.accept(SettingsActionProgress.indeterminate("Verifying..."));

            // Complete with a failed result intercepted by testFailureRetryPrompter so no blocking dialog opens.
            final CountDownLatch failureHandled = new CountDownLatch(1);
            SettingsControlRenderer.setTestFailureRetryPrompter((owner, title, message, retry, cancel) -> {
                failureHandled.countDown();
                return false;
            });
            try {
                completion.complete(SettingsActionResult.failed("Failed", "Simulated failure"));
                assertTrue(detached.await(5, TimeUnit.SECONDS), "Progress listener must detach on completion");
                assertTrue(failureHandled.await(5, TimeUnit.SECONDS), "Completion handler must run on EDT");
                assertFalse(listenerAttached.get());
            } finally {
                SettingsControlRenderer.clearTestFailureRetryPrompter();
            }
        }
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

    private static PluginLocalization loadLocalization() throws IOException {
        final Properties props = new Properties();
        try (InputStream stream = SettingsFooterAndProgressTest.class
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

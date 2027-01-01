package dev.turboism.plugin.webdavbackup.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.config.InMemoryConfigRegistry;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class WebDavBackupWindowTest {

    private static final UiScheduler EDT_SCHEDULER = new UiScheduler() {
        @Override
        public Registration runOnUiThread(final Runnable work) {
            SwingUtilities.invokeLater(work);
            return () -> {};
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
            SwingUtilities.invokeLater(work);
            return () -> {};
        }
    };

    private static PluginLocalization englishLocalization() {
        final ResourceBundle bundle = ResourceBundle.getBundle("META-INF/turboism/i18n/messages", Locale.ENGLISH);
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public boolean contains(final String key) {
                return bundle.containsKey(key);
            }

            @Override
            public String text(final String key) {
                return bundle.containsKey(key) ? bundle.getString(key) : key;
            }

            @Override
            public String text(final String key, final String fallback) {
                return bundle.containsKey(key) ? bundle.getString(key) : fallback;
            }

            @Override
            public String format(final String key, final Object... args) {
                final String pattern = text(key);
                return java.text.MessageFormat.format(pattern, args);
            }
        };
    }

    @Test
    void maskedPasswordPreservesClearsAndReplacesStoredCredential() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final InMemoryConfigRegistry registry = new InMemoryConfigRegistry()
                .set(WebDavConfigSchema.ENABLED, true)
                .set(WebDavConfigSchema.URL, "https://dav.studio.example/dav/live2d")
                .set(WebDavConfigSchema.USERNAME, "studio_artist")
                .set(WebDavConfigSchema.PASSWORD, "initial-secret")
                .set(WebDavConfigSchema.REMOTE_PATH, "/live2d-backups")
                .set(WebDavConfigSchema.VERIFY_TLS, true)
                .set(WebDavConfigSchema.TIMEOUT_SECONDS, 30)
                .set(WebDavConfigSchema.REMOTE_TRIGGER, WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name());
        final WebDavConfigWriter writer = new WebDavConfigWriter(registry);
        final WebDavSyncHistory history = new WebDavSyncHistory();

        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    history,
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            writer.readConfigAsync()
                                    .whenComplete((cfg, err) -> onLoaded.accept(err == null ? cfg : null));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            writer.saveWindowSettingsAsync(
                                            enabled,
                                            url,
                                            username,
                                            passwordUpdate,
                                            newPassword,
                                            remotePath,
                                            verifyTls,
                                            remoteTrigger,
                                            timeoutSeconds)
                                    .whenComplete((ok, err) -> onResult.accept(err == null && Boolean.TRUE.equals(ok)));
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                            onResult.accept(new WebDavBackupWindow.ProbeResult(true, "Connected"));
                        }

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();

            final JPasswordField passwordField = find(window.dialogForTests(), "webdav.password", JPasswordField.class);
            final JButton clearButton = find(window.dialogForTests(), "webdav.clearPassword", JButton.class);
            final JButton saveButton = find(window.dialogForTests(), "webdav.saveSettings", JButton.class);
            final JTextField usernameField = find(window.dialogForTests(), "webdav.username", JTextField.class);

            assertNotEquals(0, passwordField.getEchoChar(), "password field must be masked");
            assertEquals(
                    0,
                    passwordField.getPassword().length,
                    "stored password must not be prefilled into the password field");
            final JLabel passwordHint = find(window.dialogForTests(), "webdav.passwordHint", JLabel.class);
            assertTrue(passwordHint.isVisible(), "a visible hint must explain that a password is stored");
            assertFalse(passwordHint.getText().isBlank(), "stored password hint must not be empty");

            // 1. Save without touching password -> preserves stored password
            usernameField.setText("updated_artist");
            saveButton.doClick();
            assertEquals(
                    "initial-secret", registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());
            assertEquals(
                    "updated_artist", registry.get(WebDavConfigSchema.USERNAME).orElseThrow());

            // 2. Click Clear + Save -> writes empty string
            clearButton.doClick();
            saveButton.doClick();
            assertEquals("", registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());
            assertFalse(passwordHint.isVisible(), "clearing the password must hide the stored hint");

            // 3. Type new password + Save -> writes new password
            passwordField.setText("brand-new-secret");
            saveButton.doClick();
            assertEquals(
                    "brand-new-secret",
                    registry.get(WebDavConfigSchema.PASSWORD).orElseThrow());

            window.dispose();
        });
    }

    @Test
    void inlineConnectionTestShowsSpinnerAndRendersBannerAndRetryTriggersCallback() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final WebDavSyncHistory history = new WebDavSyncHistory();
        history.recordSuccess("miku_rig_02.cmo3", 25_270_681L);
        history.recordSuccess("haru_v4.cmo3", 19_293_798L);
        final var failed = history.recordFailure(
                "haru_v4.cmo3",
                19_293_798L,
                "Upload failed: authentication rejected (401). Update password and retry.",
                null);

        final CountDownLatch probeStarted = new CountDownLatch(1);
        final CountDownLatch releaseProbe = new CountDownLatch(1);
        final AtomicLong retriedId = new AtomicLong(-1);
        final AtomicInteger retryAllCount = new AtomicInteger();
        final AtomicBoolean buttonDisabledDuringProbe = new AtomicBoolean();
        final AtomicBoolean spinnerVisibleDuringProbe = new AtomicBoolean();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    history,
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(new WebDavConfig(
                                    true,
                                    URI.create("https://dav.studio.example/dav/live2d"),
                                    "studio_artist",
                                    "stored-secret",
                                    "/live2d-backups",
                                    true,
                                    3,
                                    500L,
                                    30,
                                    WebDavConfig.RemoteTrigger.SAVE_TRIGGERED));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                            final Thread t = new Thread(() -> {
                                probeStarted.countDown();
                                try {
                                    releaseProbe.await(5, TimeUnit.SECONDS);
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                }
                                onResult.accept(
                                        new WebDavBackupWindow.ProbeResult(
                                                false,
                                                "Could not reach server. Check the Server URL and network connection, then test again."));
                            });
                            t.setDaemon(true);
                            t.start();
                        }

                        @Override
                        public void retryEvent(final long eventId) {
                            retriedId.set(eventId);
                        }

                        @Override
                        public void retryAllFailed() {
                            retryAllCount.incrementAndGet();
                        }
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();
            window.dialogForTests().setSize(920, 520);
            window.dialogForTests().doLayout();

            final JButton testBtn = find(window.dialogForTests(), "webdav.testConnection", JButton.class);
            final JProgressBar spinner = find(window.dialogForTests(), "webdav.testSpinner", JProgressBar.class);
            assertFalse(spinner.isVisible(), "spinner must be hidden initially");

            testBtn.doClick();
            buttonDisabledDuringProbe.set(!testBtn.isEnabled());
            spinnerVisibleDuringProbe.set(spinner.isVisible());
        });

        assertTrue(probeStarted.await(5, TimeUnit.SECONDS));
        assertTrue(buttonDisabledDuringProbe.get(), "Test connection button must disable during probe");
        assertTrue(spinnerVisibleDuringProbe.get(), "Inline spinner must appear during probe");

        releaseProbe.countDown();

        // Wait for EDT callback to complete
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            final AtomicBoolean done = new AtomicBoolean();
            SwingUtilities.invokeAndWait(() -> {
                final JButton testBtn = find(ref.get().dialogForTests(), "webdav.testConnection", JButton.class);
                done.set(testBtn.isEnabled());
            });
            if (done.get()) {
                break;
            }
            Thread.sleep(25);
        }

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            final JButton testBtn = find(window.dialogForTests(), "webdav.testConnection", JButton.class);
            final JProgressBar spinner = find(window.dialogForTests(), "webdav.testSpinner", JProgressBar.class);
            assertTrue(testBtn.isEnabled(), "Test connection button must re-enable after probe");
            assertFalse(spinner.isVisible(), "Inline spinner must hide after probe");
            assertTrue(window.statusBannerTextForTests().contains("Could not reach server"));

            // Trigger per-item Retry and header Retry Failed
            final JButton retryBtn = find(window.dialogForTests(), "webdav.retry." + failed.id(), JButton.class);
            retryBtn.doClick();
            assertEquals(failed.id(), retriedId.get());

            final JButton retryFailedBtn = find(window.dialogForTests(), "webdav.retryFailed", JButton.class);
            retryFailedBtn.doClick();
            assertEquals(1, retryAllCount.get());

            // Optional screenshot capture when requested via system property
            final String screenshotPath = System.getProperty("webdav.screenshot.path");
            if (screenshotPath != null && !screenshotPath.isBlank()) {
                try {
                    window.dialogForTests().setVisible(true);
                    window.dialogForTests().validate();
                    final Component content = window.dialogForTests().getContentPane();
                    final BufferedImage img = new BufferedImage(
                            Math.max(1, content.getWidth()),
                            Math.max(1, content.getHeight()),
                            BufferedImage.TYPE_INT_ARGB);
                    final Graphics2D g = img.createGraphics();
                    content.paintAll(g);
                    g.dispose();
                    ImageIO.write(img, "png", new File(screenshotPath));
                } catch (Exception ignored) {
                    // Best-effort visual capture
                }
            }

            window.dispose();
        });
    }

    @Test
    void paletteResolvesDistinctContrastingLightAndDarkThemesHeadless() {
        final WebDavBackupWindow.ThemePalette light =
                WebDavBackupWindow.paletteFor(dev.turboism.sdk.ui.UiHostColorMode.LIGHT);
        final WebDavBackupWindow.ThemePalette dark =
                WebDavBackupWindow.paletteFor(dev.turboism.sdk.ui.UiHostColorMode.DARK);

        assertNotEquals(light.leftBackground(), dark.leftBackground());
        assertNotEquals(light.rightBackground(), dark.rightBackground());
        assertNotEquals(light.inputBackground(), dark.inputBackground());
        assertNotEquals(light.textPrimary(), dark.textPrimary());
        assertNotEquals(light.border(), dark.border());
        assertNotEquals(light.errorBanner().background(), dark.errorBanner().background());
        assertNotEquals(light.successBanner().background(), dark.successBanner().background());
        assertNotEquals(light.infoBanner().background(), dark.infoBanner().background());

        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(light.leftBackground()));
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(light.textPrimary()));
        assertTrue(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(dark.leftBackground()));
        assertFalse(dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark(dark.textPrimary()));
    }

    @Test
    void applyThemeSwitchesDialogControlsBetweenLightAndDarkModes() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final WebDavSyncHistory history = new WebDavSyncHistory();
        history.recordSuccess("miku_rig_02.cmo3", 1024L);
        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    history,
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                            onResult.accept(new WebDavBackupWindow.ProbeResult(true, "Connected"));
                        }

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            try {
                final JTextField urlField = find(window.dialogForTests(), "webdav.serverUrl", JTextField.class);
                final JButton saveBtn = find(window.dialogForTests(), "webdav.saveSettings", JButton.class);

                window.applyTheme(dev.turboism.sdk.ui.UiHostColorMode.LIGHT);
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.surfaceBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.LIGHT),
                        window.dialogForTests().getContentPane().getBackground());
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.inputBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.LIGHT),
                        urlField.getBackground());
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.primaryActionBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.LIGHT),
                        saveBtn.getBackground());

                window.applyTheme(dev.turboism.sdk.ui.UiHostColorMode.DARK);
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.surfaceBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.DARK),
                        window.dialogForTests().getContentPane().getBackground());
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.inputBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.DARK),
                        urlField.getBackground());
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.primaryActionBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.DARK),
                        saveBtn.getBackground());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void saveDisablesButtonPreventsOverlappingSavesAndHandlesFailure() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicInteger saveCalls = new AtomicInteger();
        final AtomicReference<Consumer<Boolean>> pendingSaveCallback = new AtomicReference<>();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            saveCalls.incrementAndGet();
                            pendingSaveCallback.set(onResult);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();

            final JButton saveBtn = find(window.dialogForTests(), "webdav.saveSettings", JButton.class);
            saveBtn.doClick();
            assertFalse(saveBtn.isEnabled(), "Save button must disable while save is in flight");
            // Overlapping click while save is in flight must be ignored.
            saveBtn.doClick();
            assertEquals(1, saveCalls.get(), "Overlapping save clicks must not invoke saveConfig twice");
        });

        // Deliver failure off-EDT and verify button re-enables and error banner renders.
        pendingSaveCallback.get().accept(false);
        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.saveSettings", JButton.class)
                .isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            final JButton saveBtn = find(window.dialogForTests(), "webdav.saveSettings", JButton.class);
            assertTrue(saveBtn.isEnabled(), "Save button must re-enable after save failure");
            assertTrue(window.statusBannerTextForTests().contains("Could not save"));

            // Trigger a second save and complete with success.
            saveBtn.doClick();
            assertFalse(saveBtn.isEnabled());
            assertEquals(2, saveCalls.get());
        });

        pendingSaveCallback.get().accept(true);
        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.saveSettings", JButton.class)
                .isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            assertTrue(window.statusBannerTextForTests().contains("saved"));
            window.dispose();
        });
    }

    @Test
    void staleAsyncLoadDoesNotOverwriteNewerLoadOrUserEdits() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicReference<Consumer<WebDavConfig>> firstLoad = new AtomicReference<>();
        final AtomicReference<Consumer<WebDavConfig>> secondLoad = new AtomicReference<>();
        final AtomicInteger loadCount = new AtomicInteger();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            final int call = loadCount.incrementAndGet();
                            if (call == 1) {
                                firstLoad.set(onLoaded);
                            } else {
                                secondLoad.set(onLoaded);
                            }
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost(); // load #1
            window.reloadFromHost(); // load #2
        });

        // Complete load #2 first, then stale load #1.
        secondLoad.get().accept(sampleConfig("newer_artist", "new-secret"));
        awaitEdtCondition(() -> "newer_artist"
                .equals(find(ref.get().dialogForTests(), "webdav.username", JTextField.class)
                        .getText()));

        firstLoad.get().accept(sampleConfig("stale_artist", "old-secret"));
        SwingUtilities.invokeAndWait(() -> {
            final JTextField usernameField = find(ref.get().dialogForTests(), "webdav.username", JTextField.class);
            assertEquals("newer_artist", usernameField.getText(), "stale load must not overwrite newer load result");

            // Start load #3, then edit username before load #3 completes.
            ref.get().reloadFromHost();
            usernameField.setText("user_typed_artist");
        });

        secondLoad.get().accept(sampleConfig("late_server_artist", "late-secret"));
        SwingUtilities.invokeAndWait(() -> {
            final JTextField usernameField = find(ref.get().dialogForTests(), "webdav.username", JTextField.class);
            assertEquals(
                    "user_typed_artist",
                    usernameField.getText(),
                    "in-flight load must not overwrite newer user form edits");
            ref.get().dispose();
        });
    }

    @Test
    void disposeDuringInFlightLoadAndSaveIgnoresCallbacksSafely() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicReference<Consumer<WebDavConfig>> pendingLoad = new AtomicReference<>();
        final AtomicReference<Consumer<Boolean>> pendingSave = new AtomicReference<>();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            if (pendingLoad.get() == null) {
                                onLoaded.accept(sampleConfig("initial_artist", "secret"));
                                pendingLoad.set(ignored -> {});
                            } else {
                                pendingLoad.set(onLoaded);
                            }
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            pendingSave.set(onResult);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost(); // initial sync populate
            find(window.dialogForTests(), "webdav.saveSettings", JButton.class).doClick();
            window.reloadFromHost(); // second load left in-flight
            window.dispose();
        });

        // Complete both callbacks after dispose() from a non-EDT thread; must not throw or touch disposed UI.
        pendingLoad.get().accept(sampleConfig("after_dispose_artist", "secret"));
        pendingSave.get().accept(true);
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(ref.get().dialogForTests().isDisplayable());
            assertEquals("", ref.get().statusBannerTextForTests());
        });
    }

    @Test
    void delayedConfigRegistryDoesNotBlockSwingEdtOnOpenOrSave() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicInteger completedReads = new AtomicInteger();
        final AtomicInteger completedWrites = new AtomicInteger();
        final ScheduledExecutorService ioLane = Executors.newSingleThreadScheduledExecutor(r -> {
            final Thread t = new Thread(r, "test-webdav-slow-io");
            t.setDaemon(true);
            return t;
        });
        try {
            final InMemoryConfigRegistry delayedRegistry = new InMemoryConfigRegistry() {
                @Override
                public <T> CompletionStage<ConfigReadResult<T>> read(final ConfigKey<T> key) {
                    final CompletionStage<ConfigReadResult<T>> immediate = super.read(key);
                    final CompletableFuture<ConfigReadResult<T>> delayed = new CompletableFuture<>();
                    ioLane.schedule(
                            () -> immediate.whenComplete((v, err) -> {
                                completedReads.incrementAndGet();
                                if (err != null) {
                                    delayed.completeExceptionally(err);
                                } else {
                                    delayed.complete(v);
                                }
                            }),
                            100L,
                            TimeUnit.MILLISECONDS);
                    return delayed;
                }

                @Override
                public <T> CompletionStage<ConfigWriteResult> write(
                        final ConfigKey<T> key, final T value, final long expectedRevision) {
                    final CompletableFuture<ConfigWriteResult> delayed = new CompletableFuture<>();
                    ioLane.schedule(
                            () -> super.write(key, value, expectedRevision).whenComplete((v, err) -> {
                                completedWrites.incrementAndGet();
                                if (err != null) {
                                    delayed.completeExceptionally(err);
                                } else {
                                    delayed.complete(v);
                                }
                            }),
                            100L,
                            TimeUnit.MILLISECONDS);
                    return delayed;
                }
            };
            delayedRegistry
                    .set(WebDavConfigSchema.ENABLED, true)
                    .set(WebDavConfigSchema.URL, "https://dav.studio.example/dav/live2d")
                    .set(WebDavConfigSchema.USERNAME, "slow_disk_artist")
                    .set(WebDavConfigSchema.PASSWORD, "stored-secret")
                    .set(WebDavConfigSchema.REMOTE_PATH, "/live2d-backups")
                    .set(WebDavConfigSchema.VERIFY_TLS, true)
                    .set(WebDavConfigSchema.TIMEOUT_SECONDS, 30)
                    .set(WebDavConfigSchema.REMOTE_TRIGGER, WebDavConfig.RemoteTrigger.SAVE_TRIGGERED.name());

            final WebDavConfigWriter writer = new WebDavConfigWriter(delayedRegistry);
            final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();
            final AtomicLong openElapsedMs = new AtomicLong();

            final AtomicInteger completedReadsAtOpen = new AtomicInteger(-1);
            SwingUtilities.invokeAndWait(() -> {
                final WebDavBackupWindow window = new WebDavBackupWindow(
                        englishLocalization(),
                        new WebDavSyncHistory(),
                        new WebDavBackupWindow.HostActions() {
                            @Override
                            public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                                writer.readConfigAsync()
                                        .whenComplete((cfg, err) -> onLoaded.accept(err == null ? cfg : null));
                            }

                            @Override
                            public void saveConfig(
                                    final boolean enabled,
                                    final String url,
                                    final String username,
                                    final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                    final String newPassword,
                                    final String remotePath,
                                    final boolean verifyTls,
                                    final WebDavConfig.RemoteTrigger remoteTrigger,
                                    final int timeoutSeconds,
                                    final Consumer<Boolean> onResult) {
                                writer.saveWindowSettingsAsync(
                                                enabled,
                                                url,
                                                username,
                                                passwordUpdate,
                                                newPassword,
                                                remotePath,
                                                verifyTls,
                                                remoteTrigger,
                                                timeoutSeconds)
                                        .whenComplete(
                                                (ok, err) -> onResult.accept(err == null && Boolean.TRUE.equals(ok)));
                            }

                            @Override
                            public void testConnection(
                                    final WebDavConfig candidate,
                                    final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                            @Override
                            public void retryEvent(final long eventId) {}

                            @Override
                            public void retryAllFailed() {}
                        },
                        EDT_SCHEDULER);
                ref.set(window);
                final long start = System.nanoTime();
                window.showAndFront();
                openElapsedMs.set(Duration.ofNanos(System.nanoTime() - start).toMillis());
                completedReadsAtOpen.set(completedReads.get());
            });

            assertEquals(0, completedReadsAtOpen.get(), "showAndFront must not block EDT waiting for config reads");
            assertTrue(
                    openElapsedMs.get() < 500L,
                    "showAndFront must return promptly on EDT under 100ms-per-op I/O, took "
                            + openElapsedMs.get()
                            + " ms");

            awaitEdtCondition(() -> "slow_disk_artist"
                    .equals(find(ref.get().dialogForTests(), "webdav.username", JTextField.class)
                            .getText()));

            final AtomicLong saveElapsedMs = new AtomicLong();
            final AtomicInteger completedWritesAtSave = new AtomicInteger(-1);
            SwingUtilities.invokeAndWait(() -> {
                final WebDavBackupWindow window = ref.get();
                find(window.dialogForTests(), "webdav.username", JTextField.class)
                        .setText("saved_async_artist");
                final JButton saveBtn = find(window.dialogForTests(), "webdav.saveSettings", JButton.class);
                final long start = System.nanoTime();
                saveBtn.doClick();
                saveElapsedMs.set(Duration.ofNanos(System.nanoTime() - start).toMillis());
                completedWritesAtSave.set(completedWrites.get());
                assertFalse(saveBtn.isEnabled(), "Save button must disable while delayed save runs");
            });

            assertEquals(0, completedWritesAtSave.get(), "Save click must not block EDT waiting for config writes");
            assertTrue(
                    saveElapsedMs.get() < 500L,
                    "Save click must return promptly on EDT under 100ms-per-op I/O, took "
                            + saveElapsedMs.get()
                            + " ms");

            awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.saveSettings", JButton.class)
                    .isEnabled());

            SwingUtilities.invokeAndWait(() -> {
                final WebDavBackupWindow window = ref.get();
                assertTrue(window.statusBannerTextForTests().contains("saved"));
                assertEquals(
                        "saved_async_artist",
                        delayedRegistry.get(WebDavConfigSchema.USERNAME).orElseThrow());
                window.dispose();
            });
        } finally {
            ioLane.shutdownNow();
        }
    }

    @Test
    void remoteBackupsTabRefreshesFiltersNewestFirstAndRestoresCopyAsynchronously() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final java.time.Instant older = java.time.Instant.parse("2026-08-08T10:00:00Z");
        final java.time.Instant newer = java.time.Instant.parse("2026-08-08T14:30:00Z");
        final java.time.Instant newest = java.time.Instant.parse("2026-08-09T09:15:00Z");

        final AtomicReference<Consumer<WebDavBackupWindow.RemoteListResult>> pendingList = new AtomicReference<>();
        final AtomicReference<Consumer<WebDavBackupWindow.RestoreResult>> pendingRestore = new AtomicReference<>();
        final AtomicReference<String> restoredFileName = new AtomicReference<>();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}

                        @Override
                        public void listRemoteBackups(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                            pendingList.set(onResult);
                        }

                        @Override
                        public void restoreRemoteBackup(
                                final WebDavConfig candidate,
                                final dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry entry,
                                final Consumer<WebDavBackupWindow.RestoreResult> onResult) {
                            restoredFileName.set(entry.fileName());
                            pendingRestore.set(onResult);
                        }
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();
            window.dialogForTests().setSize(960, 560);
            window.dialogForTests().doLayout();

            final javax.swing.JTabbedPane tabs =
                    find(window.dialogForTests(), "webdav.rightTabs", javax.swing.JTabbedPane.class);
            tabs.setSelectedIndex(1);

            final JButton refreshBtn = find(window.dialogForTests(), "webdav.remoteBackups.refresh", JButton.class);
            final JButton restoreBtn = find(window.dialogForTests(), "webdav.remoteBackups.restore", JButton.class);
            final JProgressBar spinner =
                    find(window.dialogForTests(), "webdav.remoteBackups.spinner", JProgressBar.class);

            assertFalse(restoreBtn.isEnabled(), "Restore button must be disabled before a snapshot is selected");
            refreshBtn.doClick();
            assertFalse(refreshBtn.isEnabled(), "Refresh button must disable while listing is in flight");
            assertTrue(spinner.isVisible(), "Remote list spinner must show while listing is in flight");
        });

        // Deliver unsorted entries off-EDT; window must sort newest first.
        pendingList
                .get()
                .accept(new WebDavBackupWindow.RemoteListResult(
                        true,
                        java.util.List.of(
                                new dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry(
                                        "haru_v4_2026_08_08.cmo3", 19_293_798L, java.util.Optional.of(older)),
                                new dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry(
                                        "miku_rig_03_2026_08_09.cmo3", 25_270_681L, java.util.Optional.of(newest)),
                                new dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry(
                                        "miku_rig_02_2026_08_08.cmo3", 24_117_248L, java.util.Optional.of(newer))),
                        ""));

        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.remoteBackups.refresh", JButton.class)
                .isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            @SuppressWarnings("unchecked")
            final javax.swing.JList<dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry> list =
                    find(window.dialogForTests(), "webdav.remoteBackups.list", javax.swing.JList.class);
            final JTextField filter = find(window.dialogForTests(), "webdav.remoteBackups.filter", JTextField.class);
            final JButton restoreBtn = find(window.dialogForTests(), "webdav.remoteBackups.restore", JButton.class);

            assertEquals(3, list.getModel().getSize());
            assertEquals(
                    "miku_rig_03_2026_08_09.cmo3",
                    list.getModel().getElementAt(0).fileName());
            assertEquals(
                    "miku_rig_02_2026_08_08.cmo3",
                    list.getModel().getElementAt(1).fileName());
            assertEquals(
                    "haru_v4_2026_08_08.cmo3", list.getModel().getElementAt(2).fileName());

            // Event-driven filename filter narrows rows immediately without timers.
            filter.setText("miku");
            assertEquals(2, list.getModel().getSize());
            assertEquals(
                    "miku_rig_03_2026_08_09.cmo3",
                    list.getModel().getElementAt(0).fileName());
            assertEquals(
                    "miku_rig_02_2026_08_08.cmo3",
                    list.getModel().getElementAt(1).fileName());

            // Clear filter and select newest snapshot.
            filter.setText("");
            assertEquals(3, list.getModel().getSize());
            list.setSelectedIndex(0);
            assertTrue(restoreBtn.isEnabled(), "Selecting a snapshot must enable Restore as Copy");

            // Trigger async restore.
            restoreBtn.doClick();
            assertFalse(restoreBtn.isEnabled(), "Restore button must disable while download is in flight");
            assertEquals("miku_rig_03_2026_08_09.cmo3", restoredFileName.get());
            assertTrue(
                    window.remoteStatusBannerTextForTests().contains("miku_rig_03_2026_08_09.cmo3"),
                    "Restore in-progress status must render in remote tab banner");
            assertEquals("", window.statusBannerTextForTests(), "Left settings banner must stay untouched");
        });

        pendingRestore
                .get()
                .accept(new WebDavBackupWindow.RestoreResult(
                        true,
                        "miku_rig_03_2026_08_09.cmo3",
                        "/home/studio/.turboism/plugins/webdav-backup/data/restored",
                        ""));

        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.remoteBackups.restore", JButton.class)
                .isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            assertTrue(
                    window.remoteStatusBannerTextForTests().contains("miku_rig_03_2026_08_09.cmo3"),
                    "Restore success banner must include saved filename");
            assertTrue(
                    window.remoteStatusBannerTextForTests()
                            .contains("/home/studio/.turboism/plugins/webdav-backup/data/restored"),
                    "Restore success banner must include saved directory path");
            assertEquals("", window.statusBannerTextForTests(), "Left settings banner must stay untouched");

            // Optional Light/Dark visual capture when requested via system property
            captureThemedScreenshot(
                    window,
                    dev.turboism.sdk.ui.UiHostColorMode.LIGHT,
                    System.getProperty("webdav.remote.screenshot.light"));
            captureThemedScreenshot(
                    window,
                    dev.turboism.sdk.ui.UiHostColorMode.DARK,
                    System.getProperty("webdav.remote.screenshot.dark"));

            // Verify error banner on failed refresh.
            find(window.dialogForTests(), "webdav.remoteBackups.refresh", JButton.class)
                    .doClick();
        });

        pendingList
                .get()
                .accept(new WebDavBackupWindow.RemoteListResult(
                        false, java.util.List.of(), "Authentication failed (HTTP 401). Check username and password."));

        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.remoteBackups.refresh", JButton.class)
                .isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            assertTrue(
                    window.remoteStatusBannerTextForTests().contains("401"),
                    "Remote refresh failure must render in remote tab banner");
            assertEquals("", window.statusBannerTextForTests(), "Left settings banner must stay untouched");
            window.dispose();
        });
    }

    @Test
    void remoteBackupsTabAutoLoadsOnceOnFirstEntryAndAfterAsyncConfigLoad() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        // Case 1: Config already loaded before switching tabs -> auto-loads once, never repeats on tab toggle.
        final AtomicInteger listCalls = new AtomicInteger();
        final AtomicReference<Consumer<WebDavBackupWindow.RemoteListResult>> pendingList = new AtomicReference<>();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}

                        @Override
                        public void listRemoteBackups(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                            listCalls.incrementAndGet();
                            pendingList.set(onResult);
                        }
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();
            assertEquals(0, listCalls.get(), "Remote backups must not load while Activity tab is selected");

            final javax.swing.JTabbedPane tabs =
                    find(window.dialogForTests(), "webdav.rightTabs", javax.swing.JTabbedPane.class);
            tabs.setSelectedIndex(1);
            assertEquals(1, listCalls.get(), "First switch to Remote Backups tab must auto-load once");
        });

        pendingList.get().accept(new WebDavBackupWindow.RemoteListResult(true, java.util.List.of(), ""));
        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.remoteBackups.refresh", JButton.class)
                .isEnabled());

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            final javax.swing.JTabbedPane tabs =
                    find(window.dialogForTests(), "webdav.rightTabs", javax.swing.JTabbedPane.class);
            tabs.setSelectedIndex(0);
            tabs.setSelectedIndex(1);
            assertEquals(1, listCalls.get(), "Subsequent switches to Remote Backups tab must not auto-load again");
            window.dispose();
        });

        // Case 2: Async config loads AFTER switching to Remote Backups tab -> triggers once upon config arrival.
        final AtomicInteger delayedListCalls = new AtomicInteger();
        final AtomicReference<Consumer<WebDavConfig>> pendingConfig = new AtomicReference<>();
        final AtomicReference<WebDavBackupWindow> delayedRef = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            pendingConfig.set(onLoaded);
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}

                        @Override
                        public void listRemoteBackups(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                            delayedListCalls.incrementAndGet();
                            onResult.accept(new WebDavBackupWindow.RemoteListResult(true, java.util.List.of(), ""));
                        }
                    },
                    EDT_SCHEDULER);
            delayedRef.set(window);
            window.reloadFromHost();
            final javax.swing.JTabbedPane tabs =
                    find(window.dialogForTests(), "webdav.rightTabs", javax.swing.JTabbedPane.class);
            tabs.setSelectedIndex(1);
            assertEquals(
                    0, delayedListCalls.get(), "Unconfigured form must not trigger auto-load or misleading errors");
            assertEquals("", window.statusBannerTextForTests());
            assertEquals("", window.remoteStatusBannerTextForTests());
        });

        pendingConfig.get().accept(sampleConfig("async_artist", "secret"));
        awaitEdtCondition(() -> delayedListCalls.get() == 1);

        SwingUtilities.invokeAndWait(() -> {
            assertEquals(1, delayedListCalls.get());
            delayedRef.get().dispose();
        });
    }

    @Test
    void synchronousExceptionsResetBusyStateAndShowLocalizedErrorInCorrectBanner() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicBoolean throwOnList = new AtomicBoolean(false);
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                            throw new IllegalStateException("sync probe failure");
                        }

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}

                        @Override
                        public void listRemoteBackups(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                            if (throwOnList.get()) {
                                throw new IllegalStateException("sync list failure");
                            }
                            onResult.accept(new WebDavBackupWindow.RemoteListResult(
                                    true,
                                    java.util.List.of(new dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry(
                                            "haru_sync_err.cmo3", 1024L, java.util.Optional.empty())),
                                    ""));
                        }

                        @Override
                        public void restoreRemoteBackup(
                                final WebDavConfig candidate,
                                final dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry entry,
                                final Consumer<WebDavBackupWindow.RestoreResult> onResult) {
                            throw new IllegalStateException("sync restore failure");
                        }
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();

            // 1. Synchronous exception from testConnection -> resets test button & spinner, left banner shows error.
            final JButton testBtn = find(window.dialogForTests(), "webdav.testConnection", JButton.class);
            final JProgressBar testSpinner = find(window.dialogForTests(), "webdav.testSpinner", JProgressBar.class);
            testBtn.doClick();
            assertTrue(testBtn.isEnabled(), "Test connection button must re-enable after sync exception");
            assertFalse(testSpinner.isVisible(), "Test spinner must hide after sync exception");
            assertTrue(window.statusBannerTextForTests().contains("Operation failed"));
            assertEquals("", window.remoteStatusBannerTextForTests());

            // Switch to Remote Backups tab (loads one item cleanly).
            final javax.swing.JTabbedPane tabs =
                    find(window.dialogForTests(), "webdav.rightTabs", javax.swing.JTabbedPane.class);
            tabs.setSelectedIndex(1);
        });

        awaitEdtCondition(() -> find(ref.get().dialogForTests(), "webdav.remoteBackups.list", javax.swing.JList.class)
                        .getModel()
                        .getSize()
                == 1);

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            final JButton refreshBtn = find(window.dialogForTests(), "webdav.remoteBackups.refresh", JButton.class);
            final JButton restoreBtn = find(window.dialogForTests(), "webdav.remoteBackups.restore", JButton.class);
            final JProgressBar remoteSpinner =
                    find(window.dialogForTests(), "webdav.remoteBackups.spinner", JProgressBar.class);
            @SuppressWarnings("unchecked")
            final javax.swing.JList<dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry> list =
                    find(window.dialogForTests(), "webdav.remoteBackups.list", javax.swing.JList.class);

            // 2. Synchronous exception from listRemoteBackups -> resets refresh button & spinner, remote banner shows
            // error.
            throwOnList.set(true);
            refreshBtn.doClick();
            assertTrue(refreshBtn.isEnabled(), "Refresh button must re-enable after sync exception");
            assertFalse(remoteSpinner.isVisible(), "Remote spinner must hide after sync exception");
            assertTrue(window.remoteStatusBannerTextForTests().contains("Operation failed"));

            // 3. Synchronous exception from restoreRemoteBackup -> resets restore button & spinner, remote banner shows
            // error.
            list.setSelectedIndex(0);
            assertTrue(restoreBtn.isEnabled());
            restoreBtn.doClick();
            assertTrue(restoreBtn.isEnabled(), "Restore button must re-enable after sync exception");
            assertFalse(remoteSpinner.isVisible(), "Remote spinner must hide after sync exception");
            assertTrue(window.remoteStatusBannerTextForTests().contains("Operation failed"));

            window.dispose();
        });
    }

    @Test
    void openRestoredFolderButtonCallsHostActionAndHandlesUnavailableAndTheming() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicInteger openCalls = new AtomicInteger();
        final AtomicReference<WebDavBackupWindow.OpenDirectoryResult> nextResult =
                new AtomicReference<>(new WebDavBackupWindow.OpenDirectoryResult(true, "/data/restored", ""));

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                            onResult.accept(new WebDavBackupWindow.ProbeResult(
                                    false,
                                    "A very long left-column diagnostic error message that spans well beyond two lines "
                                            + "so we can verify the settings status banner grows beyond the old 60px cap "
                                            + "without truncating any characters."));
                        }

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}

                        @Override
                        public void listRemoteBackups(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                            onResult.accept(new WebDavBackupWindow.RemoteListResult(true, java.util.List.of(), ""));
                        }

                        @Override
                        public WebDavBackupWindow.OpenDirectoryResult openRestoredDirectory() {
                            openCalls.incrementAndGet();
                            return nextResult.get();
                        }
                    },
                    EDT_SCHEDULER);
            try {
                window.reloadFromHost();
                window.dialogForTests().setSize(920, 560);
                window.dialogForTests().doLayout();

                final JButton openDirBtn =
                        find(window.dialogForTests(), "webdav.remoteBackups.openRestoredFolder", JButton.class);
                final javax.swing.JPanel remoteBanner =
                        find(window.dialogForTests(), "webdav.remoteBackups.statusBanner", javax.swing.JPanel.class);
                final javax.swing.JPanel leftBanner =
                        find(window.dialogForTests(), "webdav.statusBanner", javax.swing.JPanel.class);

                // 1. Successful open invokes host action.
                openDirBtn.doClick();
                assertEquals(1, openCalls.get());

                // 2. Unavailable open shows localized path guidance in remote banner without touching left banner.
                nextResult.set(new WebDavBackupWindow.OpenDirectoryResult(
                        false, "/home/artist/.turboism/plugins/webdav-backup/data/restored", ""));
                openDirBtn.doClick();
                assertEquals(2, openCalls.get());
                assertTrue(
                        window.remoteStatusBannerTextForTests()
                                .contains("/home/artist/.turboism/plugins/webdav-backup/data/restored"),
                        "Unavailable open-directory feedback must show the directory path");
                assertEquals("", window.statusBannerTextForTests());

                // 3. Long error banner grows beyond 60px without truncation.
                find(window.dialogForTests(), "webdav.testConnection", JButton.class)
                        .doClick();
                window.dialogForTests().validate();
                assertTrue(
                        leftBanner.getPreferredSize().height > 60,
                        "Left status banner must expand beyond 60px for long wrapped errors, got "
                                + leftBanner.getPreferredSize().height);

                // 4. Light and Dark themes update remote banner and Open Restored Folder button.
                window.applyTheme(dev.turboism.sdk.ui.UiHostColorMode.LIGHT);
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.secondaryActionBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.LIGHT),
                        openDirBtn.getBackground());
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.errorBanner(
                                        dev.turboism.sdk.ui.UiHostColorMode.LIGHT)
                                .background(),
                        remoteBanner.getBackground());

                window.applyTheme(dev.turboism.sdk.ui.UiHostColorMode.DARK);
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.secondaryActionBackground(
                                dev.turboism.sdk.ui.UiHostColorMode.DARK),
                        openDirBtn.getBackground());
                assertEquals(
                        dev.turboism.sdk.ui.window.TurboismThemeTokens.errorBanner(
                                        dev.turboism.sdk.ui.UiHostColorMode.DARK)
                                .background(),
                        remoteBanner.getBackground());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void showAndFrontOnVisibleWindowPreservesUnsavedEditsAndRevertingClearsDirtyState() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicInteger loadCalls = new AtomicInteger();
        final AtomicInteger promptCalls = new AtomicInteger();
        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            loadCalls.incrementAndGet();
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            try {
                window.setUnsavedPrompterForTests((owner, title, msg, save, discard, keep) -> {
                    promptCalls.incrementAndGet();
                    return WebDavBackupWindow.UnsavedDecision.KEEP_EDITING;
                });

                window.showAndFront();
                assertEquals(1, loadCalls.get(), "initial showAndFront must load config");
                assertFalse(window.isDirtyForTests(), "freshly loaded form must be clean");

                final JTextField usernameField = find(window.dialogForTests(), "webdav.username", JTextField.class);
                usernameField.setText("edited_artist");
                assertTrue(window.isDirtyForTests(), "editing a field must mark the form dirty");

                // Re-showing an already visible window must bring it to front without reloading/overwriting edits.
                window.showAndFront();
                assertEquals(1, loadCalls.get(), "re-showing visible window must not reload from host");
                assertEquals("edited_artist", usernameField.getText(), "unsaved edits must survive showAndFront");

                // Reverting back to the loaded value must clear dirty state and allow closing without prompt.
                usernameField.setText("studio_artist");
                assertFalse(window.isDirtyForTests(), "reverting field back to loaded value must clear dirty state");

                dispatchWindowClosing(window.dialogForTests());
                assertEquals(0, promptCalls.get(), "closing a clean form must not prompt");
                assertFalse(window.dialogForTests().isVisible(), "clean form must hide on close");
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void closeGuardPromptsOnWindowCloseAndEscapeForKeepDiscardSaveAndSaveInFlight() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicInteger loadCalls = new AtomicInteger();
        final AtomicInteger saveCalls = new AtomicInteger();
        final AtomicInteger promptCalls = new AtomicInteger();
        final AtomicReference<WebDavBackupWindow.UnsavedDecision> nextDecision =
                new AtomicReference<>(WebDavBackupWindow.UnsavedDecision.KEEP_EDITING);
        final AtomicReference<Consumer<Boolean>> pendingSaveCallback = new AtomicReference<>();
        final AtomicBoolean failNextSaveImmediately = new AtomicBoolean(false);
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            loadCalls.incrementAndGet();
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            saveCalls.incrementAndGet();
                            if (failNextSaveImmediately.getAndSet(false)) {
                                onResult.accept(false);
                            } else {
                                pendingSaveCallback.set(onResult);
                            }
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            assertEquals(
                    WindowConstants.DO_NOTHING_ON_CLOSE,
                    window.dialogForTests().getDefaultCloseOperation(),
                    "dialog must use DO_NOTHING_ON_CLOSE for guarded close");
            window.setUnsavedPrompterForTests((owner, title, msg, save, discard, keep) -> {
                promptCalls.incrementAndGet();
                return nextDecision.get();
            });

            window.showAndFront();
            final JTextField usernameField = find(window.dialogForTests(), "webdav.username", JTextField.class);
            usernameField.setText("unsaved_artist");

            // 1. KEEP_EDITING via window closing keeps dialog open with edits intact.
            nextDecision.set(WebDavBackupWindow.UnsavedDecision.KEEP_EDITING);
            dispatchWindowClosing(window.dialogForTests());
            assertEquals(1, promptCalls.get());
            assertTrue(window.dialogForTests().isVisible());
            assertEquals("unsaved_artist", usernameField.getText());

            // 2. DISCARD via Escape hides dialog, discards edits, and reloads on next showAndFront.
            nextDecision.set(WebDavBackupWindow.UnsavedDecision.DISCARD);
            triggerEscape(window.dialogForTests());
            assertEquals(2, promptCalls.get());
            assertFalse(window.dialogForTests().isVisible());
            assertFalse(window.isDirtyForTests());

            window.showAndFront();
            assertEquals(2, loadCalls.get(), "reopening after discard must reload from host");
            assertEquals("studio_artist", usernameField.getText());

            // 3. SAVE_AND_CLOSE with save failure keeps dialog open and dirty.
            usernameField.setText("failed_save_artist");
            failNextSaveImmediately.set(true);
            nextDecision.set(WebDavBackupWindow.UnsavedDecision.SAVE_AND_CLOSE);
            dispatchWindowClosing(window.dialogForTests());
            assertEquals(3, promptCalls.get());
            assertEquals(1, saveCalls.get());
            assertTrue(window.dialogForTests().isVisible(), "failed save must keep dialog open");
            assertTrue(window.isDirtyForTests(), "failed save must leave form dirty");

            // 4. SAVE_AND_CLOSE with async save in flight blocks duplicate close/Escape until completion.
            nextDecision.set(WebDavBackupWindow.UnsavedDecision.SAVE_AND_CLOSE);
            triggerEscape(window.dialogForTests());
            assertEquals(4, promptCalls.get());
            assertEquals(2, saveCalls.get());
            assertTrue(window.dialogForTests().isVisible(), "dialog must stay open while save is in flight");

            dispatchWindowClosing(window.dialogForTests());
            triggerEscape(window.dialogForTests());
            assertEquals(4, promptCalls.get(), "close attempts during in-flight save must not re-prompt");
            assertEquals(2, saveCalls.get(), "close attempts during in-flight save must not re-submit");
        });

        // Complete the async save; dialog must now hide and become clean.
        pendingSaveCallback.get().accept(true);
        awaitEdtCondition(() -> !ref.get().dialogForTests().isVisible());

        SwingUtilities.invokeAndWait(() -> {
            assertFalse(ref.get().isDirtyForTests(), "successful save-and-close must clear dirty state");
            ref.get().dispose();
        });
    }

    @Test
    void clearPasswordShowsPendingClearHintBeforeSavePreservesStateOnFailureAndResetsOnNewInput() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicBoolean saveSucceeds = new AtomicBoolean(false);
        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "initial-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(saveSucceeds.get());
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            try {
                window.reloadFromHost();
                final JLabel passwordHint = find(window.dialogForTests(), "webdav.passwordHint", JLabel.class);
                final JPasswordField passwordField =
                        find(window.dialogForTests(), "webdav.password", JPasswordField.class);
                final JButton clearButton = find(window.dialogForTests(), "webdav.clearPassword", JButton.class);
                final JButton saveButton = find(window.dialogForTests(), "webdav.saveSettings", JButton.class);

                final String storedHint = passwordHint.getText();
                assertTrue(passwordHint.isVisible());
                assertFalse(window.isDirtyForTests());

                // Clicking Clear before saving must show a distinct pending-clear hint and mark form dirty.
                clearButton.doClick();
                assertTrue(window.isDirtyForTests(), "pending password clear must mark form dirty");
                assertTrue(passwordHint.isVisible(), "pending clear hint must remain visible before save");
                assertNotEquals(storedHint, passwordHint.getText(), "pending clear hint must differ from stored hint");
                assertTrue(
                        passwordHint.getText().contains("cleared when you save"),
                        "pending clear hint should explain password clears on save");

                // Save failure must preserve the stored password / pending-clear state.
                saveSucceeds.set(false);
                saveButton.doClick();
                assertTrue(passwordHint.isVisible(), "failed save must keep pending clear hint visible");
                assertTrue(window.isDirtyForTests(), "failed save must keep dirty state");

                // Typing a new password after Clear must exit pending-clear state and restore normal hint.
                passwordField.setText("replacement-secret");
                assertTrue(passwordHint.isVisible());
                assertEquals(storedHint, passwordHint.getText(), "typing a new password must restore normal hint");
                assertTrue(window.isDirtyForTests());

                // Clicking Clear again and saving successfully must hide the hint and clear dirty state.
                clearButton.doClick();
                saveSucceeds.set(true);
                saveButton.doClick();
                assertFalse(passwordHint.isVisible(), "saving after clear must hide password hint");
                assertFalse(window.isDirtyForTests(), "saving after clear must clear dirty state");
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void cancelableConnectionTestCancelsPromptlyDiscardsLateCallbackAndCleansUpOnDispose() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires a display");

        final AtomicInteger cancelCalls = new AtomicInteger();
        final AtomicReference<Consumer<WebDavBackupWindow.ProbeResult>> firstCallback = new AtomicReference<>();
        final AtomicReference<Consumer<WebDavBackupWindow.ProbeResult>> secondCallback = new AtomicReference<>();
        final AtomicInteger probeCalls = new AtomicInteger();
        final AtomicReference<WebDavBackupWindow> ref = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = new WebDavBackupWindow(
                    englishLocalization(),
                    new WebDavSyncHistory(),
                    new WebDavBackupWindow.HostActions() {
                        @Override
                        public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                            onLoaded.accept(sampleConfig("studio_artist", "stored-secret"));
                        }

                        @Override
                        public void saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds,
                                final Consumer<Boolean> onResult) {
                            onResult.accept(true);
                        }

                        @Override
                        public void testConnection(
                                final WebDavConfig candidate,
                                final Consumer<WebDavBackupWindow.ProbeResult> onResult) {}

                        @Override
                        public Registration testConnectionCancelable(
                                final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                            final int call = probeCalls.incrementAndGet();
                            if (call == 1) {
                                firstCallback.set(onResult);
                            } else {
                                secondCallback.set(onResult);
                            }
                            return cancelCalls::incrementAndGet;
                        }

                        @Override
                        public void retryEvent(final long eventId) {}

                        @Override
                        public void retryAllFailed() {}
                    },
                    EDT_SCHEDULER);
            ref.set(window);
            window.reloadFromHost();

            final JButton testBtn = find(window.dialogForTests(), "webdav.testConnection", JButton.class);
            final JButton cancelBtn = find(window.dialogForTests(), "webdav.cancelTest", JButton.class);
            final JProgressBar spinner = find(window.dialogForTests(), "webdav.testSpinner", JProgressBar.class);

            assertFalse(cancelBtn.isVisible(), "cancel button must be hidden initially");
            assertFalse(spinner.isVisible(), "spinner must be hidden initially");

            // Start probe #1 -> Test disabled, Cancel + spinner visible.
            testBtn.doClick();
            assertFalse(testBtn.isEnabled(), "Test connection button must disable during probe");
            assertTrue(cancelBtn.isVisible(), "Cancel button must be visible during probe");
            assertTrue(cancelBtn.isEnabled(), "Cancel button must be enabled during probe");
            assertTrue(spinner.isVisible(), "Spinner must be visible during probe");

            // Click Cancel -> immediate UI restore + cancellation handle invoked + cancelled banner shown.
            cancelBtn.doClick();
            assertEquals(1, cancelCalls.get(), "clicking Cancel must invoke cancellation registration");
            assertTrue(testBtn.isEnabled(), "Test connection button must re-enable immediately on cancel");
            assertFalse(cancelBtn.isVisible(), "Cancel button must hide on cancel");
            assertFalse(spinner.isVisible(), "Spinner must hide on cancel");
            assertTrue(
                    window.statusBannerTextForTests().contains("cancelled"),
                    "cancelled banner must be displayed after cancel");

            // Start probe #2 immediately after cancelling probe #1.
            testBtn.doClick();
            assertEquals(2, probeCalls.get());
            assertFalse(testBtn.isEnabled());
            assertTrue(cancelBtn.isVisible());
        });

        // Deliver late callback from cancelled probe #1 -> must be ignored without resetting probe #2.
        firstCallback.get().accept(new WebDavBackupWindow.ProbeResult(false, "Late stale failure"));
        SwingUtilities.invokeAndWait(() -> {
            final WebDavBackupWindow window = ref.get();
            final JButton testBtn = find(window.dialogForTests(), "webdav.testConnection", JButton.class);
            final JButton cancelBtn = find(window.dialogForTests(), "webdav.cancelTest", JButton.class);
            assertFalse(testBtn.isEnabled(), "stale callback from cancelled probe must not finish active probe #2");
            assertTrue(cancelBtn.isVisible(), "active probe #2 must remain cancelable");
            assertFalse(
                    window.statusBannerTextForTests().contains("Late stale failure"),
                    "stale callback must not overwrite status banner");

            // Disposing the window must also cancel the in-flight probe #2.
            window.dispose();
            assertEquals(2, cancelCalls.get(), "dispose() must cancel any in-flight connection probe");
        });
    }

    private static void dispatchWindowClosing(final JDialog dialog) {
        dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
    }

    private static void triggerEscape(final JDialog dialog) {
        final Object key = dialog.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
        assertEquals(WebDavBackupWindow.ESCAPE_ACTION_KEY, key, "Escape key must be bound to close guard");
        dialog.getRootPane()
                .getActionMap()
                .get(key)
                .actionPerformed(new ActionEvent(dialog.getRootPane(), ActionEvent.ACTION_PERFORMED, "escape"));
    }

    private static void captureThemedScreenshot(
            final WebDavBackupWindow window, final dev.turboism.sdk.ui.UiHostColorMode mode, final String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            window.applyTheme(mode);
            window.dialogForTests().setSize(980, 620);
            window.dialogForTests().setVisible(true);
            window.dialogForTests().validate();
            final Component content = window.dialogForTests().getContentPane();
            final BufferedImage img = new BufferedImage(
                    Math.max(1, content.getWidth()), Math.max(1, content.getHeight()), BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = img.createGraphics();
            content.paintAll(g);
            g.dispose();
            ImageIO.write(img, "png", new File(path));
        } catch (Exception ignored) {
            // Best-effort visual capture
        }
    }

    private static WebDavConfig sampleConfig(final String username, final String password) {
        return new WebDavConfig(
                true,
                URI.create("https://dav.studio.example/dav/live2d"),
                username,
                password,
                "/live2d-backups",
                true,
                3,
                500L,
                30,
                WebDavConfig.RemoteTrigger.SAVE_TRIGGERED);
    }

    private static void awaitEdtCondition(final java.util.function.BooleanSupplier condition) throws Exception {
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            final AtomicBoolean matched = new AtomicBoolean();
            SwingUtilities.invokeAndWait(() -> matched.set(condition.getAsBoolean()));
            if (matched.get()) {
                return;
            }
            Thread.sleep(20L);
        }
        final AtomicBoolean matched = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> matched.set(condition.getAsBoolean()));
        assertTrue(matched.get(), "Timed out waiting for EDT condition");
    }

    private static <T extends Component> T find(final Container root, final String name, final Class<T> type) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                final T found = find(container, name, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}

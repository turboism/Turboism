package dev.turboism.plugin.webdavbackup.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.config.InMemoryConfigRegistry;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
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
                        public WebDavConfig loadConfig() {
                            return writer.readConfig();
                        }

                        @Override
                        public boolean saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds) {
                            return writer.saveWindowSettings(
                                    enabled,
                                    url,
                                    username,
                                    passwordUpdate,
                                    newPassword,
                                    remotePath,
                                    verifyTls,
                                    remoteTrigger,
                                    timeoutSeconds);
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
                        public WebDavConfig loadConfig() {
                            return new WebDavConfig(
                                    true,
                                    URI.create("https://dav.studio.example/dav/live2d"),
                                    "studio_artist",
                                    "stored-secret",
                                    "/live2d-backups",
                                    true,
                                    3,
                                    500L,
                                    30,
                                    WebDavConfig.RemoteTrigger.SAVE_TRIGGERED);
                        }

                        @Override
                        public boolean saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds) {
                            return true;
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
                        public WebDavConfig loadConfig() {
                            return new WebDavConfig(
                                    true,
                                    URI.create("https://dav.studio.example/dav/live2d"),
                                    "studio_artist",
                                    "secret",
                                    "/live2d-backups",
                                    true,
                                    3,
                                    500L,
                                    30,
                                    WebDavConfig.RemoteTrigger.SAVE_TRIGGERED);
                        }

                        @Override
                        public boolean saveConfig(
                                final boolean enabled,
                                final String url,
                                final String username,
                                final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                                final String newPassword,
                                final String remotePath,
                                final boolean verifyTls,
                                final WebDavConfig.RemoteTrigger remoteTrigger,
                                final int timeoutSeconds) {
                            return true;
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

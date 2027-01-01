package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.internal.core.CorePluginManagement.PendingChange;
import dev.turboism.internal.core.CorePluginManagement.PendingChanges;
import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.shell.management.PendingChangesBanner;
import dev.turboism.shell.management.PluginManagementWindows;
import dev.turboism.shell.market.PluginMarketWindow;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.shared.UpdateFailureFormatter;
import dev.turboism.shell.updates.FrameworkUpdatesWindow;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end Swing UI and localization tests for embedded pending plugin changes review and recovery. */
class PluginPendingChangesRecoveryUiTest {

    private static final List<String> ALL_BUNDLES = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties");

    private static final List<String> REQUIRED_PENDING_KEYS = List.of(
            "updates.error.pending_review_required",
            "updates.error.pending_recovery_required",
            "updates.error.framework_recovery_pending",
            "updates.error.plan_changed",
            "updates.error.pending_busy",
            "updates.error.pending_worker_required",
            "updates.error.pending_unavailable",
            "updates.plugins.open-management",
            "plugins.pending.banner.ready.title",
            "plugins.pending.banner.ready.description",
            "plugins.pending.banner.failed.title",
            "plugins.pending.banner.failed.description",
            "plugins.pending.banner.framework-recovery.title",
            "plugins.pending.banner.framework-recovery.description",
            "plugins.pending.banner.recovery-required.title",
            "plugins.pending.banner.recovery-required.description",
            "plugins.pending.banner.show-details",
            "plugins.pending.banner.hide-details",
            "plugins.pending.banner.discard",
            "plugins.pending.banner.item",
            "plugins.pending.banner.item-no-version",
            "plugins.pending.discard.confirm.title",
            "plugins.pending.discard.confirm.header",
            "plugins.pending.discard.confirm.note",
            "plugins.pending.discard.busy",
            "plugins.pending.discard.success");

    private static final List<PluginInfo> SAMPLE_PLUGINS = List.of(
            new PluginInfo(
                    "dev.turboism.core",
                    "Turboism Core",
                    "0.68.0",
                    "Built-in core",
                    "ENABLED",
                    "ENABLED",
                    true,
                    Optional.empty(),
                    "system",
                    List.of()),
            new PluginInfo(
                    "dev.turboism.demo",
                    "Demo Plugin",
                    "1.0.0",
                    "Demo description",
                    "ENABLED",
                    "ENABLED",
                    false,
                    Optional.empty(),
                    "workflow",
                    List.of()));

    @TempDir
    Path tempDir;

    @Test
    void pendingEmptyAndUnavailableKeepBannerCompletelyHidden() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final ControllablePluginManagement management =
                new ControllablePluginManagement(new PendingChanges("", "PLUGIN_PENDING_EMPTY", List.of()));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(host, i18n, List::of, management);
            final JDialog dialog = edt(windows::createPluginsDialog);
            try {
                edtRun(() -> windows.refreshPlugins());
                await(() -> management.pendingReads.get() >= 1
                        && !windows.pendingChangesBanner().isVisible());
                assertFalse(management.pendingReadOnEdt.get(), "pendingChanges() must not run on EDT");
                assertFalse(edt(() -> windows.pendingChangesBanner().isVisible()));

                management.pendingState.set(new PendingChanges("", "PLUGIN_PENDING_UNAVAILABLE", List.of()));
                edtRun(() -> windows.refreshPlugins());
                await(() -> management.pendingReads.get() >= 2);
                assertFalse(edt(() -> windows.pendingChangesBanner().isVisible()));
            } finally {
                edtRun(dialog::dispose);
            }
        }
    }

    @Test
    void failedPendingChangesDisplayItemsConfirmDiscardAndRestoreOperations() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final PendingChanges failed = new PendingChanges(
                "snap-failed-1",
                "PLUGIN_PENDING_FAILED",
                List.of(
                        new PendingChange("dev.turboism.alpha", "UPDATE", "2.1.0"),
                        new PendingChange("dev.turboism.beta", "UNINSTALL", "")));
        final ControllablePluginManagement management = new ControllablePluginManagement(failed);
        management.discardHandler.set(snapshot -> {
            assertEquals("snap-failed-1", snapshot);
            management.pendingState.set(new PendingChanges("", "PLUGIN_PENDING_EMPTY", List.of()));
            return OperationResult.accepted("PLUGIN_PENDING_DISCARDED", "Discarded");
        });

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(host, i18n, List::of, management);
            final AtomicReference<PendingChanges> confirmedPending = new AtomicReference<>();
            windows.setPendingDiscardConfirmer(pending -> {
                confirmedPending.set(pending);
                return true;
            });
            final JDialog dialog = edt(windows::createPluginsDialog);
            try {
                edtRun(() -> windows.refreshPlugins());
                await(() -> windows.pendingChangesBanner().isVisible());

                final PendingChangesBanner banner = windows.pendingChangesBanner();
                assertFalse(management.pendingReadOnEdt.get(), "pendingChanges() must run on background worker");
                assertTrue(edt(() -> banner.titleLabel().getText().contains("2")));
                assertTrue(edt(() -> banner.discardButton().isEnabled()));
                // Failed pending changes auto-expand details so user immediately sees affected plugins.
                assertTrue(edt(banner::isDetailsExpanded));
                final String details = edt(() -> banner.detailsArea().getText());
                assertTrue(details.contains("dev.turboism.alpha"));
                assertTrue(details.contains("2.1.0"));
                assertTrue(details.contains("dev.turboism.beta"));

                // Toggle collapse and expand.
                edtRun(() -> banner.toggleDetailsButton().doClick());
                assertFalse(edt(banner::isDetailsExpanded));
                edtRun(() -> banner.toggleDetailsButton().doClick());
                assertTrue(edt(banner::isDetailsExpanded));
                maybeCaptureScreenshot(dialog, 920, 560, "plugin-management-pending-failed.png");

                // Click Cancel Pending Changes -> confirms, calls discardPendingChanges on worker, refreshes & hides.
                edtRun(() -> banner.discardButton().doClick());
                await(() -> !banner.isVisible());
                assertEquals(failed, confirmedPending.get());
                assertEquals(1, management.discardCalls.get());
                assertFalse(management.discardOnEdt.get(), "discardPendingChanges() must run on background worker");
                final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                assertTrue(edt(() -> feedback.statusText().contains("cancelled")));
            } finally {
                edtRun(dialog::dispose);
            }
        }
    }

    @Test
    void readyPendingChangesAllowCancelAndRefresh() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final PendingChanges ready = new PendingChanges(
                "snap-ready-42",
                "PLUGIN_PENDING_READY",
                List.of(new PendingChange("dev.turboism.gamma", "INSTALL", "1.3.0")));
        final ControllablePluginManagement management = new ControllablePluginManagement(ready);
        management.discardHandler.set(snapshot -> {
            assertEquals("snap-ready-42", snapshot);
            management.pendingState.set(new PendingChanges("", "PLUGIN_PENDING_EMPTY", List.of()));
            return OperationResult.accepted("PLUGIN_PENDING_DISCARDED", "Discarded");
        });

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(host, i18n, List::of, management);
            windows.setPendingDiscardConfirmer(pending -> true);
            final JDialog dialog = edt(windows::createPluginsDialog);
            try {
                edtRun(() -> windows.refreshPlugins());
                await(() -> windows.pendingChangesBanner().isVisible());
                final PendingChangesBanner banner = windows.pendingChangesBanner();
                assertTrue(edt(() -> banner.discardButton().isEnabled()));
                assertFalse(edt(banner::isDetailsExpanded), "READY state starts collapsed until expanded");

                edtRun(() -> banner.discardButton().doClick());
                await(() -> !banner.isVisible());
                assertEquals(1, management.discardCalls.get());
            } finally {
                edtRun(dialog::dispose);
            }
        }
    }

    @Test
    void frameworkRecoveryAndCorruptRecoveryDisableDiscardButtonAndShowGuidance() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final ControllablePluginManagement management = new ControllablePluginManagement(new PendingChanges(
                "snap-fw",
                "PLUGIN_FRAMEWORK_RECOVERY_PENDING",
                List.of(new PendingChange("dev.turboism.alpha", "UPDATE", "2.0.0"))));

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(host, i18n, List::of, management);
            final JDialog dialog = edt(windows::createPluginsDialog);
            try {
                edtRun(() -> windows.refreshPlugins());
                await(() -> windows.pendingChangesBanner().isVisible());
                final PendingChangesBanner banner = windows.pendingChangesBanner();
                assertFalse(edt(() -> banner.discardButton().isEnabled()));
                assertTrue(edt(() -> banner.descriptionArea().getText().contains("framework update")));

                // Corrupt journal: PLUGIN_PENDING_RECOVERY_REQUIRED with empty snapshot.
                management.pendingState.set(new PendingChanges("", "PLUGIN_PENDING_RECOVERY_REQUIRED", List.of()));
                edtRun(() -> windows.refreshPlugins());
                await(() -> banner.descriptionArea().getText().contains("damaged"));
                assertTrue(edt(banner::isVisible));
                assertFalse(edt(() -> banner.discardButton().isEnabled()));
            } finally {
                edtRun(dialog::dispose);
            }
        }
    }

    @Test
    void planChangedAndBusyRejectionsShowLocalizedMessageAndReloadLatestSnapshot() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final PendingChanges initial = new PendingChanges(
                "snap-v1",
                "PLUGIN_PENDING_READY",
                List.of(new PendingChange("dev.turboism.alpha", "INSTALL", "1.0.0")));
        final PendingChanges refreshed = new PendingChanges(
                "snap-v2",
                "PLUGIN_PENDING_READY",
                List.of(
                        new PendingChange("dev.turboism.alpha", "INSTALL", "1.0.0"),
                        new PendingChange("dev.turboism.beta", "UPDATE", "2.0.0")));
        final ControllablePluginManagement management = new ControllablePluginManagement(initial);
        management.discardHandler.set(snapshot -> {
            management.pendingState.set(refreshed);
            return OperationResult.rejected("PLUGIN_PLAN_CHANGED", "Stale snapshot");
        });

        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(host, i18n, List::of, management);
            windows.setPendingDiscardConfirmer(pending -> true);
            final JDialog dialog = edt(windows::createPluginsDialog);
            try {
                edtRun(() -> windows.refreshPlugins());
                await(() -> windows.pendingChangesBanner().isVisible());
                final int readsBefore = management.pendingReads.get();

                edtRun(() -> windows.pendingChangesBanner().discardButton().doClick());
                await(() -> management.pendingReads.get() > readsBefore
                        && windows.pendingChangesBanner().titleLabel().getText().contains("2"));
                final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                assertTrue(edt(() -> feedback.statusText().contains("updated while you were reviewing")));

                // Now test PLUGIN_PENDING_BUSY.
                management.discardHandler.set(
                        snapshot -> OperationResult.rejected("PLUGIN_PENDING_BUSY", "Worker busy"));
                final int readsBeforeBusy = management.pendingReads.get();
                edtRun(() -> windows.pendingChangesBanner().discardButton().doClick());
                await(() -> management.pendingReads.get() > readsBeforeBusy);
                assertTrue(edt(() -> feedback.statusText().contains("currently running")));
            } finally {
                edtRun(dialog::dispose);
            }
        }
    }

    @Test
    void operationCompletedRecoveryRequiredFormatsLocalizedMessageAndHighlightsBanner() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final ControllablePluginManagement management = new ControllablePluginManagement(new PendingChanges(
                "snap-failed-9",
                "PLUGIN_PENDING_FAILED",
                List.of(new PendingChange("dev.turboism.broken", "UPDATE", "3.0.0"))));
        try (ShellWindowHost host = new ShellWindowHost()) {
            final PluginManagementWindows windows = new PluginManagementWindows(host, i18n, List::of, management);
            final JDialog dialog = edt(windows::createPluginsDialog);
            try {
                final int readsBefore = management.pendingReads.get();
                edtRun(() -> windows.operationCompleted(
                        OperationResult.rejected("PLUGIN_PENDING_RECOVERY_REQUIRED", "Recovery required")));
                await(() -> management.pendingReads.get() > readsBefore
                        && windows.pendingChangesBanner().isVisible()
                        && windows.pendingChangesBanner().isHighlighted());
                final ActionFeedback feedback = (ActionFeedback) get(windows, "pluginFeedback");
                assertTrue(edt(() -> feedback.statusText().contains("paused")));
            } finally {
                edtRun(dialog::dispose);
            }
        }
    }

    @Test
    void frameworkUpdatesWindowSurfacesOpenPluginManagementOnPendingReviewRequired() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final AtomicInteger openedCount = new AtomicInteger();
        final StubDiscovery discovery = new StubDiscovery();
        final FrameworkUpdatesWindow window = edt(() -> new FrameworkUpdatesWindow(
                i18n,
                discovery,
                new ControllablePluginManagement(new PendingChanges("", "PLUGIN_PENDING_EMPTY", List.of())),
                null,
                target -> {
                    throw new IllegalStateException("PLUGIN_PENDING_REVIEW_REQUIRED");
                },
                System::nanoTime,
                row -> "",
                (from, to, locale) -> Optional.empty(),
                null,
                null,
                openedCount::incrementAndGet));
        try {
            edtRun(window::show);
            await(() -> window.currentPlanState() == FrameworkUpdatesWindow.PlanState.PLAN_FAILED);
            assertTrue(edt(() -> window.openPluginManagementButton().isVisible()));
            assertTrue(edt(() -> window.openPluginManagementButton().isEnabled()));
            assertTrue(edt(() -> window.currentDetailText().contains("Plugin Management")));
            final JFrame frame = (JFrame) get(window, "window");
            if (frame != null) {
                maybeCaptureScreenshot(frame, 1040, 640, "framework-updates-pending-review.png");
            }
            edtRun(() -> window.openPluginManagementButton().doClick());
            assertEquals(1, openedCount.get());
        } finally {
            edtRun(window::close);
        }
    }

    @Test
    void pluginMarketWindowSurfacesOpenPluginManagementOnPendingRecoveryRequired() throws Exception {
        final PluginLocalization i18n = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        final AtomicInteger openedCount = new AtomicInteger();
        try (var management = new RuntimePluginManagementService(tempDir, Optional::empty, List::of)) {
            final PluginMarketWindow window = new PluginMarketWindow(
                    i18n,
                    management.marketService(),
                    management,
                    Locale.ENGLISH,
                    null,
                    null,
                    openedCount::incrementAndGet);
            final ActionFeedback feedback = new ActionFeedback(i18n);
            edtRun(() -> {
                set(window, "actionFeedback", feedback);
                invoke(
                        window,
                        "handleOperationResult",
                        new Class<?>[] {OperationResult.class, Runnable.class},
                        OperationResult.rejected("PLUGIN_PENDING_RECOVERY_REQUIRED", "Pending recovery required"),
                        null);
                assertTrue(feedback.statusText().contains("paused"));
                final JButton actionButton = feedback.actionButton();
                assertTrue(actionButton.isVisible());
                assertEquals(i18n.text("updates.plugins.open-management"), actionButton.getText());
                actionButton.doClick();
            });
            assertEquals(1, openedCount.get());
        }
    }

    @Test
    void updateFailureFormatterAndAllSixLocaleBundlesContainPendingKeys() throws Exception {
        final PluginLocalization en = loadLocalization("META-INF/turboism/i18n/messages.properties", Locale.ENGLISH);
        assertEquals(
                en.text("updates.error.pending_review_required"),
                UpdateFailureFormatter.format(en, new IllegalStateException("PLUGIN_PENDING_REVIEW_REQUIRED")));
        assertEquals(
                en.text("updates.error.pending_recovery_required"),
                UpdateFailureFormatter.formatCode(en, "PLUGIN_PENDING_RECOVERY_REQUIRED", "raw"));
        assertEquals(
                en.text("updates.error.framework_recovery_pending"),
                UpdateFailureFormatter.formatCode(en, "PLUGIN_FRAMEWORK_RECOVERY_PENDING", "raw"));
        assertEquals(
                en.text("updates.error.plan_changed"),
                UpdateFailureFormatter.formatCode(en, "PLUGIN_PLAN_CHANGED", "raw"));
        assertEquals(
                en.text("updates.error.pending_busy"),
                UpdateFailureFormatter.formatCode(en, "PLUGIN_PENDING_BUSY", "raw"));
        assertEquals(
                en.text("updates.error.pending_worker_required"),
                UpdateFailureFormatter.formatCode(en, "PLUGIN_PENDING_WORKER_REQUIRED", "raw"));
        assertEquals(
                en.text("updates.error.pending_unavailable"),
                UpdateFailureFormatter.formatCode(en, "PLUGIN_PENDING_UNAVAILABLE", "raw"));

        for (String bundle : ALL_BUNDLES) {
            final Properties props = loadProperties(bundle);
            for (String key : REQUIRED_PENDING_KEYS) {
                final String value = props.getProperty(key);
                assertNotNull(value, "Missing key " + key + " in " + bundle);
                assertFalse(value.isBlank(), "Blank value for " + key + " in " + bundle);
            }
        }
    }

    @Test
    void noPollingTimersOrSleepLoopsIntroducedInModifiedShellFiles() throws Exception {
        final Path shellDir = Path.of("src/main/java/dev/turboism/shell");
        final List<String> files = List.of(
                "management/PendingChangesBanner.java",
                "management/PluginManagementWindows.java",
                "updates/FrameworkUpdatesWindow.java",
                "market/PluginMarketWindow.java",
                "shared/ActionFeedback.java",
                "shared/UpdateFailureFormatter.java");
        for (String file : files) {
            final String content = Files.readString(shellDir.resolve(file), StandardCharsets.UTF_8);
            assertFalse(content.contains("javax.swing.Timer"), file + " must not use javax.swing.Timer");
            assertFalse(content.contains("java.util.Timer"), file + " must not use java.util.Timer");
            assertFalse(content.contains("ScheduledExecutorService"), file + " must not use ScheduledExecutorService");
            assertFalse(content.contains("Thread.sleep"), file + " must not use Thread.sleep");
        }
    }

    private static void maybeCaptureScreenshot(
            final javax.swing.RootPaneContainer window, final int width, final int height, final String fileName)
            throws Exception {
        final String dir =
                System.getProperty("turboism.pendingScreenshotsDir", System.getenv("TURBOISM_PENDING_SCREENSHOTS_DIR"));
        if (dir == null || dir.isBlank()) {
            return;
        }
        final BufferedImage image = edt(() -> {
            if (window instanceof java.awt.Window awtWindow) {
                awtWindow.setSize(width, height);
                if (!awtWindow.isDisplayable()) {
                    awtWindow.addNotify();
                }
                awtWindow.validate();
            }
            final Component content = window.getContentPane();
            content.setSize(width, height);
            content.doLayout();
            content.validate();
            final BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g2 = canvas.createGraphics();
            try {
                content.printAll(g2);
            } finally {
                g2.dispose();
            }
            return canvas;
        });
        ImageIO.write(image, "png", Path.of(dir).resolve(fileName).toFile());
    }

    private static <T> T edt(final Callable<T> action) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return action.call();
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                result.set(action.call());
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
        return result.get();
    }

    private static void edtRun(final Runnable action) throws Exception {
        edt(() -> {
            action.run();
            return null;
        });
    }

    private static void await(final Callable<Boolean> condition) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(edt(condition))) return;
            Thread.sleep(15);
        }
        throw new AssertionError("Timed out waiting for UI condition");
    }

    private static Object get(final Object target, final String fieldName) {
        try {
            final Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void set(final Object target, final String fieldName, final Object value) {
        try {
            final Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void invoke(
            final Object target, final String methodName, final Class<?>[] paramTypes, final Object... args) {
        try {
            final Method method = target.getClass().getDeclaredMethod(methodName, paramTypes);
            method.setAccessible(true);
            method.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Properties loadProperties(final String resource) throws Exception {
        final Properties properties = new Properties();
        try (InputStream stream =
                PluginPendingChangesRecoveryUiTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, "Missing bundle: " + resource);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
        }
        return properties;
    }

    private static PluginLocalization loadLocalization(final String resource, final Locale locale) throws Exception {
        final Properties properties = loadProperties(resource);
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
            public String format(final String key, final Object... args) {
                return new MessageFormat(text(key), locale).format(args);
            }
        };
    }

    private static final class ControllablePluginManagement implements CorePluginManagement {
        final AtomicReference<PendingChanges> pendingState;
        final AtomicReference<java.util.function.Function<String, OperationResult>> discardHandler =
                new AtomicReference<>(snapshot -> OperationResult.accepted("PLUGIN_PENDING_DISCARDED", "Discarded"));
        final AtomicInteger pendingReads = new AtomicInteger();
        final AtomicInteger discardCalls = new AtomicInteger();
        final AtomicBoolean pendingReadOnEdt = new AtomicBoolean();
        final AtomicBoolean discardOnEdt = new AtomicBoolean();

        ControllablePluginManagement(final PendingChanges initialPending) {
            this.pendingState = new AtomicReference<>(initialPending);
        }

        @Override
        public List<PluginInfo> plugins() {
            return SAMPLE_PLUGINS;
        }

        @Override
        public PendingChanges pendingChanges() {
            pendingReads.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                pendingReadOnEdt.set(true);
            }
            return pendingState.get();
        }

        @Override
        public OperationResult discardPendingChanges(final String expectedSnapshot) {
            discardCalls.incrementAndGet();
            if (SwingUtilities.isEventDispatchThread()) {
                discardOnEdt.set(true);
            }
            return discardHandler.get().apply(expectedSnapshot);
        }

        @Override
        public OperationResult install() {
            return OperationResult.accepted("OK", "ok");
        }

        @Override
        public OperationResult uninstall(final String pluginId) {
            return OperationResult.accepted("OK", "ok");
        }

        @Override
        public OperationResult setEnabled(final String pluginId, final boolean enabled) {
            return OperationResult.accepted("OK", "ok");
        }

        @Override
        public void close() {}
    }

    private static final class StubDiscovery implements CoreUpdateService {
        private final CoreFrameworkUpdates updates = new CoreFrameworkUpdates() {
            @Override
            public Snapshot snapshot() {
                return new Snapshot(Phase.IDLE, "", 0, 0, "");
            }

            @Override
            public Registration subscribe(final Consumer<Snapshot> listener) {
                return () -> {};
            }

            @Override
            public CompletionStage<Snapshot> download() {
                return CompletableFuture.completedFuture(snapshot());
            }

            @Override
            public CompletionStage<Snapshot> installOnExit() {
                return CompletableFuture.completedFuture(snapshot());
            }

            @Override
            public void cancel() {}

            @Override
            public void reset() {}
        };

        @Override
        public Snapshot snapshot() {
            return new Snapshot(
                    Status.UPDATE_AVAILABLE,
                    "0.43.0",
                    Optional.of("0.44.0"),
                    OptionalLong.of(44),
                    false,
                    false,
                    Optional.empty(),
                    Optional.empty(),
                    Map.of("en", "Release notes"));
        }

        @Override
        public List<VersionOption> installableVersions() {
            return List.of(new VersionOption("0.44.0", 44L));
        }

        @Override
        public Registration subscribe(final Consumer<Snapshot> listener) {
            return () -> {};
        }

        @Override
        public CompletionStage<Snapshot> checkManual() {
            return CompletableFuture.completedFuture(snapshot());
        }

        @Override
        public CoreFrameworkUpdates frameworkUpdates() {
            return updates;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public void start() {}

        @Override
        public Preferences preferences() {
            return new Preferences(true, CHANNEL_STABLE);
        }

        @Override
        public PreferenceSaveResult savePreferences(final Preferences preferences) {
            return new PreferenceSaveResult(true, "");
        }

        @Override
        public void close() {}
    }
}

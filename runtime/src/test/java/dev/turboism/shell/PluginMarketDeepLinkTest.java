package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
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
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginMarketDeepLinkTest {

    @TempDir
    Path home;

    @Test
    void deepLinkSelectsPluginByIdOrSlugShowsNonBlockingBannerAndLoadsReadmeWithoutModalWarning() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginCatalogClient remoteClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    if (uri.toString().contains("dev.turboism.plugin.demo-tool")
                            && uri.toString().endsWith("/README.md")) {
                        return simpleHttpResponse(uri, 200, "# Official Tool README\n\nReadable while banner is open.");
                    }
                    if (uri.toString().contains("dev.turboism.plugin.clean-third")
                            && uri.toString().endsWith("/README.md")) {
                        return simpleHttpResponse(uri, 200, "# Clean Third-Party README\n\nZero permissions needed.");
                    }
                    if (uri.toString().contains("dev.turboism.plugin.risky-third")
                            && uri.toString().endsWith("/README.md")) {
                        return simpleHttpResponse(uri, 200, "# Risky Third-Party README\n\nReview permissions.");
                    }
                    throw new IOException("Offline");
                });

        final CatalogPlugin officialPlugin = samplePlugin(
                "dev.turboism.plugin.demo-tool", "demo-tool", "Official Tool", CatalogPlugin.TRUST_OFFICIAL, List.of());
        final CatalogPlugin zeroPermThirdParty = samplePlugin(
                "dev.turboism.plugin.clean-third", "clean-third", "Clean Third-Party", "third-party", List.of());
        final CatalogPlugin riskyThirdParty = samplePlugin(
                "dev.turboism.plugin.risky-third",
                "risky-third",
                "Risky Third-Party",
                "third-party",
                List.of(
                        new CatalogPermission("turboism.process.run", "application", "Run helper"),
                        new CatalogPermission("turboism.file.read", "user", "Read presets")));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT,
                2,
                1,
                Instant.now(),
                "0".repeat(64),
                "test-key",
                List.of(officialPlugin, zeroPermThirdParty, riskyThirdParty));

        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        remoteClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        management,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snapshot = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final PluginLocalization i18n = ShellResultLocalizerTest.loadLocalizationForTest(
                    "META-INF/turboism/i18n/messages_en.properties", Locale.ENGLISH);
            final var window = new PluginMarketWindow(i18n, market, management, Locale.ENGLISH);
            final AtomicInteger modalConfirmCalls = new AtomicInteger();
            window.setPermissionConfirmer((plugin, release) -> {
                modalConfirmCalls.incrementAndGet();
                return false;
            });

            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invoke(window, "createDialog");
                    set(window, "dialog", dialogRef[0]);

                    // 1. Official zero-permission plugin opened by slug
                    set(window, "pendingDeepLinkTarget", "demo-tool");
                    invoke(
                            window,
                            "applySnapshot",
                            new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                            new Object[] {snapshot, " ", false});

                    final CatalogPlugin selected = (CatalogPlugin) get(window, "selectedPlugin");
                    assertNotNull(selected);
                    assertEquals("dev.turboism.plugin.demo-tool", selected.id());
                    assertEquals(0, modalConfirmCalls.get(), "Deep link must not trigger blocking modal warning");
                    assertTrue(window.hasActiveDeepLinkConfirmation());
                    assertEquals("dev.turboism.plugin.demo-tool", window.activeDeepLinkConfirmationPluginId());
                    assertEquals(
                            PluginMarketWindow.PluginOperationPhase.IDLE,
                            window.operationPhase("dev.turboism.plugin.demo-tool"),
                            "Deep link must never auto-install without explicit user confirmation");

                    final JLabel trust = findByName(dialogRef[0], "market.deeplink.banner.trust", JLabel.class);
                    final JLabel version = findByName(dialogRef[0], "market.deeplink.banner.version", JLabel.class);
                    final JTextComponent message =
                            findByName(dialogRef[0], "market.deeplink.banner.message", JTextComponent.class);
                    final JTextComponent perms =
                            findByName(dialogRef[0], "market.deeplink.banner.permissions", JTextComponent.class);
                    assertNotNull(trust);
                    assertEquals(i18n.text("market.official"), trust.getText());
                    assertNotNull(version);
                    assertEquals("v1.0.0", version.getText());
                    assertNotNull(message);
                    assertTrue(message.getText().contains("Official Tool"));
                    assertNotNull(perms);
                    assertEquals(i18n.text("market.permissions.none"), perms.getText());
                });

                // README must load while the deep-link banner remains visible
                waitForReadmeContains(window, "Official Tool README");
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(window.hasActiveDeepLinkConfirmation());
                    final JButton cancelBtn = findByName(dialogRef[0], "market.deeplink.banner.cancel", JButton.class);
                    assertNotNull(cancelBtn);
                    cancelBtn.doClick();
                    assertFalse(window.hasActiveDeepLinkConfirmation());
                    assertNull(findByName(dialogRef[0], "market.deeplink.banner", Component.class));
                    assertEquals(
                            PluginMarketWindow.PluginOperationPhase.IDLE,
                            window.operationPhase("dev.turboism.plugin.demo-tool"));

                    // 2. Zero-permission third-party plugin opened by exact ID
                    set(window, "pendingDeepLinkTarget", "dev.turboism.plugin.clean-third");
                    invoke(
                            window,
                            "applySnapshot",
                            new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                            new Object[] {snapshot, " ", false});
                    assertEquals(0, modalConfirmCalls.get());
                    assertEquals(
                            i18n.text("market.third-party"),
                            findByName(dialogRef[0], "market.deeplink.banner.trust", JLabel.class)
                                    .getText());
                    assertEquals(
                            i18n.text("market.permissions.none"),
                            findByName(dialogRef[0], "market.deeplink.banner.permissions", JTextComponent.class)
                                    .getText());

                    // 3. Permissioned third-party plugin opened by exact ID
                    set(window, "pendingDeepLinkTarget", "dev.turboism.plugin.risky-third");
                    invoke(
                            window,
                            "applySnapshot",
                            new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                            new Object[] {snapshot, " ", false});
                    assertEquals(0, modalConfirmCalls.get());
                    assertNotNull(findByName(dialogRef[0], "market.deeplink.banner.risk.high", JLabel.class));
                    assertNotNull(findByName(dialogRef[0], "market.deeplink.banner.risk.medium", JLabel.class));
                    final String riskyPermText = findByName(
                                    dialogRef[0], "market.deeplink.banner.permissions", JTextComponent.class)
                            .getText();
                    assertTrue(riskyPermText.contains("High Risk"));
                    assertTrue(riskyPermText.contains("Run external processes"));
                    assertTrue(riskyPermText.contains("Medium Risk"));
                    assertTrue(riskyPermText.contains("Read local files"));

                    // Explicit confirm dismisses banner and starts install workflow
                    assertTrue(window.confirmActiveDeepLink());
                    assertFalse(window.hasActiveDeepLinkConfirmation());
                });
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void catalogLoadFailureClearsStaleDeepLinkTargetBeforeSubsequentRefresh() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        final PluginCatalogClient failingClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    throw new IOException("Simulated network outage");
                });
        final CatalogPlugin officialPlugin = samplePlugin(
                "dev.turboism.plugin.demo-tool", "demo-tool", "Official Tool", CatalogPlugin.TRUST_OFFICIAL, List.of());
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "test-key", List.of(officialPlugin));

        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        failingClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        management,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snapshot = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final var window = new PluginMarketWindow(i18n, market, management, Locale.ENGLISH);
            final JDialog[] dialogRef = new JDialog[1];
            try {
                SwingUtilities.invokeAndWait(() -> {
                    dialogRef[0] = (JDialog) invoke(window, "createDialog");
                    set(window, "dialog", dialogRef[0]);
                });

                window.openForDeepLink("demo-tool");

                // Wait for refreshCatalog exceptionally branch to mark catalogLoadFailed on EDT
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                final AtomicBoolean failed = new AtomicBoolean();
                while (System.nanoTime() < deadline) {
                    SwingUtilities.invokeAndWait(() -> failed.set((Boolean) get(window, "catalogLoadFailed")));
                    if (failed.get()) {
                        break;
                    }
                    Thread.sleep(20);
                }
                assertTrue(failed.get(), "Expected catalog load to fail against offline client");

                // Subsequent manual refresh snapshot must not replay the stale deep link
                SwingUtilities.invokeAndWait(() -> {
                    assertNull(get(window, "pendingDeepLinkTarget"));
                    assertFalse(window.hasActiveDeepLinkConfirmation());
                    invoke(
                            window,
                            "applySnapshot",
                            new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                            new Object[] {snapshot, " ", false});
                    assertFalse(
                            window.hasActiveDeepLinkConfirmation(),
                            "Stale deep-link target must not reactivate after catalog failure");
                    assertNull(findByName(dialogRef[0], "market.deeplink.banner", Component.class));
                });
            } finally {
                window.close();
                if (dialogRef[0] != null) {
                    SwingUtilities.invokeAndWait(() -> dialogRef[0].dispose());
                }
            }
        }
    }

    @Test
    void unknownPluginIdShowsSafeErrorAndNeverPromptsInstall() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");
        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PluginMarketService market = management.marketService();
            final PluginCatalog catalog =
                    new PluginCatalog(PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "test-key", List.of());
            final var snapshot = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final var window = new PluginMarketWindow(i18n, market, management, Locale.ENGLISH);
            final AtomicInteger confirmCalls = new AtomicInteger();
            window.setPermissionConfirmer((plugin, release) -> {
                confirmCalls.incrementAndGet();
                return true;
            });

            SwingUtilities.invokeAndWait(() -> {
                final Object dialog = invoke(window, "createDialog");
                set(window, "dialog", dialog);
                set(window, "pendingDeepLinkTarget", "nonexistent.plugin");
                invoke(
                        window,
                        "applySnapshot",
                        new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                        new Object[] {snapshot, " ", false});
                assertEquals(0, confirmCalls.get());
                assertFalse(window.hasActiveDeepLinkConfirmation());
                final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                assertTrue(feedback.statusText().contains("market.deeplink.not-found"));
            });
            window.close();
        }
    }

    private static void waitForReadmeContains(final PluginMarketWindow window, final String expected) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        final String[] readmeText = new String[1];
        while (System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> {
                final JEditorPane pane = (JEditorPane) get(window, "readmePane");
                readmeText[0] = pane.getText();
            });
            if (readmeText[0] != null && readmeText[0].contains(expected)) {
                return;
            }
            Thread.sleep(25);
        }
        assertTrue(
                readmeText[0] != null && readmeText[0].contains(expected),
                "Expected README to contain \"" + expected + "\", got: " + readmeText[0]);
    }

    private static HttpURLConnection simpleHttpResponse(final URI uri, final int status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return new HttpURLConnection(uri.toURL()) {
            @Override
            public void disconnect() {}

            @Override
            public boolean usingProxy() {
                return false;
            }

            @Override
            public void connect() {}

            @Override
            public int getResponseCode() {
                return status;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }

    private static CatalogPlugin samplePlugin(
            final String id,
            final String slug,
            final String name,
            final String trust,
            final List<CatalogPermission> permissions) {
        final CatalogArtifact artifact = new CatalogArtifact(
                CatalogArtifact.MEDIA_TYPE,
                slug + "-1.0.0.jar",
                "https://github.com/turboism/demo/releases/download/v1.0.0/" + slug + "-1.0.0.jar",
                "a".repeat(64),
                "b".repeat(64),
                1024L);
        final CatalogRelease release = new CatalogRelease(
                "1.0.0",
                CatalogRelease.CHANNEL_STABLE,
                CatalogRelease.STATUS_ACTIVE,
                Instant.now(),
                "workflow",
                List.of("demo"),
                FrameworkBuildInfo.current().apiVersion().toString(),
                false,
                List.of(),
                List.of("windows-x64", "linux-x64", "macos-arm64", "macos-x64"),
                List.of(),
                permissions,
                "https://github.com/turboism/demo/releases/tag/v1.0.0",
                Optional.empty(),
                artifact,
                true);
        return new CatalogPlugin(
                id,
                slug,
                name,
                "A demo plugin for deep-link testing.",
                trust,
                "Turboism",
                "MIT",
                "https://github.com/turboism/demo",
                "https://github.com/turboism/demo/issues",
                Map.of(),
                List.of(release));
    }

    private static <T extends Component> T findByName(final Container root, final String name, final Class<T> type) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName()) && type.isInstance(c)) {
                return type.cast(c);
            }
            if (c instanceof Container child) {
                final T found = findByName(child, name, type);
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
        return invoke(target, name, new Class<?>[0], new Object[0]);
    }

    private static Object invoke(final Object target, final String name, final Class<?>[] types, final Object[] args) {
        try {
            final Method method = target.getClass().getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}

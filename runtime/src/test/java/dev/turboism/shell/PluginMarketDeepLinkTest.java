package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginMarketDeepLinkTest {

    @TempDir
    Path home;

    @Test
    void deepLinkSelectsPluginByIdOrSlugAndAlwaysPromptsConfirmationBeforeInstall() throws Exception {
        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PluginMarketService market = management.marketService();
            final CatalogPlugin officialPlugin =
                    samplePlugin("dev.turboism.plugin.demo-tool", "demo-tool", CatalogPlugin.TRUST_OFFICIAL);
            final PluginCatalog catalog = new PluginCatalog(
                    PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "test-key", List.of(officialPlugin));
            final var snapshot = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
            final var window = new PluginMarketWindow(i18n, market, management, Locale.ENGLISH);
            final AtomicInteger confirmCalls = new AtomicInteger();
            final AtomicReference<String> confirmedPluginId = new AtomicReference<>();
            // Decline confirmation so we verify confirmation is mandatory even for official plugins
            // and no download/install executes when declined.
            window.setPermissionConfirmer((plugin, release) -> {
                confirmCalls.incrementAndGet();
                confirmedPluginId.set(plugin.id());
                return false;
            });

            SwingUtilities.invokeAndWait(() -> {
                final Object dialog = invoke(window, "createDialog");
                set(window, "dialog", dialog);
                // First test lookup by slug
                set(window, "pendingDeepLinkTarget", "demo-tool");
                invoke(
                        window,
                        "applySnapshot",
                        new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                        new Object[] {snapshot, " ", false});
                final CatalogPlugin selected = (CatalogPlugin) get(window, "selectedPlugin");
                assertNotNull(selected);
                assertEquals("dev.turboism.plugin.demo-tool", selected.id());
                assertEquals(1, confirmCalls.get());
                assertEquals("dev.turboism.plugin.demo-tool", confirmedPluginId.get());

                // Second test lookup by exact id
                set(window, "pendingDeepLinkTarget", "dev.turboism.plugin.demo-tool");
                invoke(
                        window,
                        "applySnapshot",
                        new Class<?>[] {PluginMarketService.MarketSnapshot.class, String.class, boolean.class},
                        new Object[] {snapshot, " ", false});
                assertEquals(2, confirmCalls.get());
            });
            window.close();
        }
    }

    @Test
    void unknownPluginIdShowsSafeErrorAndNeverPromptsInstall() throws Exception {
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
                final ActionFeedback feedback = (ActionFeedback) get(window, "actionFeedback");
                assertTrue(feedback.statusText().contains("market.deeplink.not-found"));
            });
            window.close();
        }
    }

    private static CatalogPlugin samplePlugin(final String id, final String slug, final String trust) {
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
                List.of(),
                "https://github.com/turboism/demo/releases/tag/v1.0.0",
                Optional.empty(),
                artifact,
                true);
        return new CatalogPlugin(
                id,
                slug,
                "Demo Tool",
                "A demo plugin for deep-link testing.",
                trust,
                "Turboism",
                "MIT",
                "https://github.com/turboism/demo",
                "https://github.com/turboism/demo/issues",
                Map.of(),
                List.of(release));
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

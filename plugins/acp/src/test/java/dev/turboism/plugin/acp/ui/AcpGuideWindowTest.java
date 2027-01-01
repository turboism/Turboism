package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.ui.dialog.AcpGuideWindow;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class AcpGuideWindowTest {

    private static final List<String> CATALOGS = List.of(
            "META-INF/turboism/i18n/messages.properties",
            "META-INF/turboism/i18n/messages_en.properties",
            "META-INF/turboism/i18n/messages_zh_Hans.properties",
            "META-INF/turboism/i18n/messages_zh_Hant.properties",
            "META-INF/turboism/i18n/messages_ja.properties",
            "META-INF/turboism/i18n/messages_ko.properties");

    private static final PluginLocalization PASS_THROUGH = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    @Test
    void pageModelCoversCapabilitiesControlsCredentialsAndPreferencesAcrossAllCatalogs() throws IOException {
        final List<AcpGuideWindow.Page> pages = AcpGuideWindow.pages();
        assertEquals(4, pages.size());
        for (final AcpGuideWindow.Page page : pages) {
            assertFalse(page.titleKey().isBlank());
            assertFalse(page.introKey().isBlank());
            assertEquals(3, page.bulletKeys().size());
        }

        for (final String catalogPath : CATALOGS) {
            final Properties bundle = loadProperties(catalogPath);
            assertNonBlank(bundle, catalogPath, "button.guide");
            assertNonBlank(bundle, catalogPath, "guide.window.title");
            assertNonBlank(bundle, catalogPath, "guide.window.close");
            assertNonBlank(bundle, catalogPath, "guide.nav.previous");
            assertNonBlank(bundle, catalogPath, "guide.nav.next");
            assertNonBlank(bundle, catalogPath, "guide.nav.finish");
            for (final AcpGuideWindow.Page page : pages) {
                assertNonBlank(bundle, catalogPath, page.titleKey());
                assertNonBlank(bundle, catalogPath, page.introKey());
                for (final String bulletKey : page.bulletKeys()) {
                    assertNonBlank(bundle, catalogPath, bulletKey);
                }
            }
        }

        final List<TurboismCardPageView> views = AcpGuideWindow.buildPages(PASS_THROUGH, ignored -> {});
        assertEquals(pages.size(), views.size());
        assertEquals("guide.page.capabilities.title", views.get(0).title());
        assertEquals("guide.page.interface.title", views.get(1).title());
        assertEquals("guide.page.credentials.title", views.get(2).title());
        assertEquals("guide.page.preferences.title", views.get(3).title());
    }

    @Test
    void navigationClampsAndRecordsSingleDismissal() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing the guide needs an AWT display");
        final AtomicInteger dismissals = new AtomicInteger();
        final AtomicReference<AcpGuideWindow> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(
                () -> created.set(new AcpGuideWindow(null, PASS_THROUGH, dismissals::incrementAndGet)));
        final AcpGuideWindow guide = created.get();
        try {
            SwingUtilities.invokeAndWait(guide::show);
            assertTrue(guide.isShowing());
            assertEquals(0, guide.pageIndex());

            SwingUtilities.invokeAndWait(guide::previous);
            assertEquals(0, guide.pageIndex());

            SwingUtilities.invokeAndWait(guide::next);
            assertEquals(1, guide.pageIndex());

            SwingUtilities.invokeAndWait(guide::next);
            assertEquals(2, guide.pageIndex());

            SwingUtilities.invokeAndWait(guide::next);
            assertEquals(3, guide.pageIndex());
            assertTrue(guide.isShowing());

            SwingUtilities.invokeAndWait(guide::next);
            assertFalse(guide.isShowing());
            assertEquals(1, dismissals.get());

            SwingUtilities.invokeAndWait(guide::close);
            assertEquals(1, dismissals.get());
        } finally {
            SwingUtilities.invokeAndWait(guide::dispose);
        }
    }

    @Test
    void chatWindowTeardownDisposesOpenGuideWithoutRecordingDismissal() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing the guide needs an AWT display");
        final AtomicInteger dismissals = new AtomicInteger();
        final AtomicReference<AcpChatWindow> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow chat = new AcpChatWindow(PASS_THROUGH, "codex", null, "");
            chat.bindGuideDismissed(dismissals::incrementAndGet);
            created.set(chat);
        });
        final AcpChatWindow chat = created.get();
        try {
            SwingUtilities.invokeAndWait(chat::showGuide);
            final AcpGuideWindow guide = chat.guideWindowForTesting();
            assertNotNull(guide);
            assertTrue(guide.isShowing());
        } finally {
            SwingUtilities.invokeAndWait(chat::dispose);
        }
        assertEquals(0, dismissals.get(), "disposing the chat window must not mark the guide dismissed");
    }

    private static Properties loadProperties(final String resourcePath) throws IOException {
        final Properties properties = new Properties();
        try (InputStream in = AcpGuideWindowTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "missing i18n catalog: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
        }
        return properties;
    }

    private static void assertNonBlank(final Properties bundle, final String catalog, final String key) {
        final String value = bundle.getProperty(key);
        assertNotNull(value, catalog + " is missing key " + key);
        assertFalse(value.isBlank(), catalog + " has blank value for key " + key);
    }
}

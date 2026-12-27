package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.net.HttpLinks;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JCheckBox;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class GuideWindowTest {

    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    @Test
    void pageModelExposesThreePagesWithSafeLinksOnly() {
        final List<GuideWindow.Page> pages = GuideWindow.pages();

        assertEquals(3, pages.size());
        for (final GuideWindow.Page page : pages) {
            assertFalse(page.titleKey().isBlank());
            assertFalse(page.introKey().isBlank());
            assertTrue(page.bulletKeys().size() >= 3);
            assertFalse(page.links().isEmpty(), "every page offers an official channel");
            for (final GuideWindow.Link link : page.links()) {
                assertTrue(HttpLinks.isAllowed(link.url()), "guide links must be http(s): " + link.url());
            }
        }
    }

    @Test
    void pluginsPageUsesIntroBulletsWithoutInteractiveCheckboxes() throws Exception {
        final AtomicReference<List<TurboismCardPageView>> built = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> built.set(GuideWindow.buildPages(I18N, ignored -> {})));
        final List<TurboismCardPageView> views = built.get();

        assertEquals(3, views.size());
        final TurboismCardPageView pluginsPage = views.get(1);
        assertEquals("guide.page.plugins.title", pluginsPage.title());
        assertEquals(
                List.of(
                        "guide.page.plugins.install",
                        "guide.page.plugins.manage",
                        "guide.page.plugins.market",
                        "guide.page.plugins.develop"),
                pluginsPage.bullets());
        assertTrue(GuideWindow.pages().get(1).links().stream()
                .anyMatch(link -> "guide.link.plugin-dev".equals(link.labelKey())
                        && GuideWindow.PLUGIN_DEV_DOCS_URL.equals(link.url())));
        assertFalse(containsCheckBox(pluginsPage), "plugins page must stay a static intro without checkboxes");
    }

    private static boolean containsCheckBox(final Component component) {
        if (component instanceof JCheckBox) {
            return true;
        }
        if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                if (containsCheckBox(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void navigationClampsAtBothEndsAndRecordsOneDismissal() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing the card needs an AWT display");
        final AtomicInteger dismissals = new AtomicInteger();
        final AtomicReference<GuideWindow> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> created.set(new GuideWindow(I18N, dismissals::incrementAndGet)));
        final GuideWindow guide = created.get();
        try {
            SwingUtilities.invokeAndWait(guide::show);
            assertTrue(guide.isShowing());
            assertEquals(0, guide.pageIndex());

            SwingUtilities.invokeAndWait(guide::previous);
            assertEquals(0, guide.pageIndex(), "the first page has no previous page");

            SwingUtilities.invokeAndWait(guide::next);
            assertEquals(1, guide.pageIndex());
            SwingUtilities.invokeAndWait(guide::next);
            assertEquals(2, guide.pageIndex());

            SwingUtilities.invokeAndWait(guide::next);
            assertFalse(guide.isShowing(), "advancing past the last page finishes the guide");
            assertEquals(1, dismissals.get());

            SwingUtilities.invokeAndWait(guide::close);
            assertEquals(1, dismissals.get(), "a repeated dismissal is recorded once");
        } finally {
            SwingUtilities.invokeAndWait(guide::dispose);
        }
    }
}

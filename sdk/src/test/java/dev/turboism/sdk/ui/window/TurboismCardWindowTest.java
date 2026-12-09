package dev.turboism.sdk.ui.window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class TurboismCardWindowTest {

    private static final TurboismCardWindow.NavigationLabels LABELS =
            new TurboismCardWindow.NavigationLabels("Close", "Previous", "Next", "Finish");

    @Test
    void markdownRenderingEscapesRawHtmlAndBlocksUnsafeUrls() {
        final String html = TurboismCardPageView.markdownHtml(
                "Welcome <script>",
                "Read **bold** and `code_*raw*`",
                List.of("Visit [Turboism](https://turboism.dev) or [file](javascript:alert(1))"),
                List.of("Keep `a & b` literal"));

        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("<strong>bold</strong>"));
        assertTrue(html.contains("<code>code_*raw*</code>"));
        assertTrue(html.contains("<a href=\"https://turboism.dev\">Turboism</a>"));
        assertFalse(html.contains("javascript:alert(1)"));
        assertTrue(html.contains("<code>a &amp; b</code>"));
    }

    @Test
    void rejectsEmptyPageList() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new TurboismCardWindow(null, "Empty", LABELS, ignored -> List.of(), () -> {}));
    }

    @Test
    void navigationClampsAndDisposeDoesNotTriggerDismissal() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "showing the card requires an AWT display");
        final AtomicInteger dismissals = new AtomicInteger();
        final AtomicReference<TurboismCardWindow> created = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> created.set(new TurboismCardWindow(
                null,
                "Guide",
                LABELS,
                ignored -> List.of(
                        TurboismCardPageView.plain("One", List.of("First")),
                        TurboismCardPageView.plain("Two", List.of("Second"))),
                dismissals::incrementAndGet)));
        final TurboismCardWindow window = created.get();
        try {
            SwingUtilities.invokeAndWait(window::show);
            assertTrue(window.isShowing());
            assertEquals(0, window.pageIndex());

            SwingUtilities.invokeAndWait(window::previous);
            assertEquals(0, window.pageIndex());

            SwingUtilities.invokeAndWait(window::next);
            assertEquals(1, window.pageIndex());

            SwingUtilities.invokeAndWait(window::next);
            assertFalse(window.isShowing());
            assertEquals(1, dismissals.get());

            SwingUtilities.invokeAndWait(window::close);
            assertEquals(1, dismissals.get());

            SwingUtilities.invokeAndWait(window::show);
            assertTrue(window.isShowing());
        } finally {
            SwingUtilities.invokeAndWait(window::dispose);
        }
        assertEquals(1, dismissals.get(), "dispose must not record a user dismissal");
    }
}

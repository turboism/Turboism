package dev.turboism.ui;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CardWindowRequest;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismCardWindow;
import java.awt.GraphicsEnvironment;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Runtime bridge backing {@link CardWindowRequest} with {@link TurboismCardWindow} on the Swing EDT.
 *
 * <p>Degrades cleanly in headless JVMs without throwing {@link java.awt.HeadlessException}.</p>
 */
final class RuntimeCardWindow {

    private RuntimeCardWindow() {}

    static Registration open(final CardWindowRequest request) {
        Objects.requireNonNull(request, "request");
        final AtomicBoolean disposed = new AtomicBoolean();
        if (GraphicsEnvironment.isHeadless()) {
            return () -> disposed.set(true);
        }
        final AtomicReference<TurboismCardWindow> active = new AtomicReference<>();
        final AtomicBoolean dismissed = new AtomicBoolean();
        final Runnable onDismissed = () -> {
            if (!dismissed.compareAndSet(false, true)) {
                return;
            }
            if (request.onDismissed() != null) {
                request.onDismissed().run();
            }
        };
        onEdt(() -> {
            if (disposed.get()) {
                return;
            }
            final TurboismCardWindow window = new TurboismCardWindow(
                    null,
                    request.windowTitle(),
                    toNavigationLabels(request.navigation()),
                    linkOpener -> toPageViews(request.pages(), linkOpener),
                    onDismissed);
            active.set(window);
            if (disposed.get()) {
                window.dispose();
                return;
            }
            window.show();
        });
        return () -> {
            if (!disposed.compareAndSet(false, true)) {
                return;
            }
            onEdt(() -> {
                final TurboismCardWindow window = active.getAndSet(null);
                if (window != null) {
                    window.dispose();
                }
            });
        };
    }

    private static TurboismCardWindow.NavigationLabels toNavigationLabels(
            final CardWindowRequest.NavigationLabels labels) {
        return new TurboismCardWindow.NavigationLabels(
                labels.closeTooltip(), labels.previousTooltip(), labels.nextTooltip(), labels.finishTooltip());
    }

    private static List<TurboismCardPageView> toPageViews(
            final List<CardWindowRequest.Page> pages, final Consumer<String> linkOpener) {
        return pages.stream().map(page -> toPageView(page, linkOpener)).toList();
    }

    private static TurboismCardPageView toPageView(
            final CardWindowRequest.Page page, final Consumer<String> linkOpener) {
        final List<TurboismCardPageView.Link> links = page.links().stream()
                .map(link -> new TurboismCardPageView.Link(link.label(), link.url()))
                .toList();
        final TurboismCardPageView.ClosingSection closing = page.closingSection() == null
                ? null
                : new TurboismCardPageView.ClosingSection(
                        page.closingSection().title(),
                        page.closingSection().body(),
                        new TurboismCardPageView.Link(
                                page.closingSection().link().label(),
                                page.closingSection().link().url()));
        if (page.markdown()) {
            return TurboismCardPageView.markdown(
                    page.title(), page.intro(), page.paragraphs(), page.bullets(), links, linkOpener, closing);
        }
        return TurboismCardPageView.plain(page.title(), page.intro(), page.bullets(), links, linkOpener, closing);
    }

    private static void onEdt(final Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }
}

package dev.turboism.shell;

import dev.turboism.core.net.HttpLinks;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismCardWindow;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Core shell wrapper over {@link TurboismCardWindow} that adds host link-failure alerts and author-support links.
 */
final class FramelessCardWindow {

    static final int CARD_WIDTH = TurboismCardWindow.CARD_WIDTH;
    static final int CARD_HEIGHT = TurboismCardWindow.CARD_HEIGHT;

    private static final String AUTHOR_SUPPORT_TITLE_KEY = "card.author-support.title";
    private static final String AUTHOR_SUPPORT_BODY_KEY = "card.author-support.body";
    private static final String NAV_PREVIOUS_KEY = "guide.nav.previous";
    private static final String NAV_NEXT_KEY = "guide.nav.next";
    private static final String NAV_FINISH_KEY = "guide.nav.finish";
    private static final String COMMON_TITLE_KEY = "common.turboism";
    private static final String OPEN_FAILED_KEY = "guide.open-failed";

    private final PluginLocalization i18n;
    private final TurboismCardWindow window;

    static TurboismCardPageView.ClosingSection authorSupport(final PluginLocalization i18n) {
        return new TurboismCardPageView.ClosingSection(
                i18n.text(AUTHOR_SUPPORT_TITLE_KEY),
                i18n.text(AUTHOR_SUPPORT_BODY_KEY),
                new TurboismCardPageView.Link(
                        i18n.text(InfoWindows.ABOUT_SPONSOR_LABEL_KEY), TurboismEndpoints.SPONSOR_PAGE_URL));
    }

    FramelessCardWindow(
            final PluginLocalization i18n,
            final String windowTitle,
            final String closeTooltip,
            final Function<Consumer<String>, List<TurboismCardPageView>> pageFactory,
            final Runnable onDismissed) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(windowTitle, "windowTitle");
        Objects.requireNonNull(closeTooltip, "closeTooltip");
        Objects.requireNonNull(pageFactory, "pageFactory");
        Objects.requireNonNull(onDismissed, "onDismissed");

        final TurboismCardWindow.NavigationLabels labels = new TurboismCardWindow.NavigationLabels(
                closeTooltip, i18n.text(NAV_PREVIOUS_KEY), i18n.text(NAV_NEXT_KEY), i18n.text(NAV_FINISH_KEY));
        this.window = new TurboismCardWindow(
                CoreDialogs.owner(), windowTitle, labels, pageFactory, this::openLink, onDismissed);
    }

    /** Opens the card on its first page and defers the dismissal callback until the user closes it. */
    void show() {
        window.show();
    }

    /** Hides the card as a user dismissal and fires the dismissal callback once per show cycle. */
    void close() {
        window.close();
    }

    /** Releases the native window during shell teardown without reporting a user dismissal. */
    void dispose() {
        window.dispose();
    }

    void next() {
        window.next();
    }

    void previous() {
        window.previous();
    }

    void showPage(final int page) {
        window.showPage(page);
    }

    /** Test seam: the zero-based page index currently shown. */
    int pageIndex() {
        return window.pageIndex();
    }

    /** Test seam: total number of card pages. */
    int pageCount() {
        return window.pageCount();
    }

    /** Test seam: immutable page views managed by this card window. */
    List<TurboismCardPageView> pages() {
        return window.pages();
    }

    /** Test seam: whether the native dialog is visible on screen. */
    boolean isShowing() {
        return window.isShowing();
    }

    void openLink(final String value) {
        if (HttpLinks.isAllowed(value) && ShellWindowHost.openHttpLink(value)) return;
        CoreDialogs.message(window.dialog(), i18n.text(COMMON_TITLE_KEY), i18n.text(OPEN_FAILED_KEY));
    }
}

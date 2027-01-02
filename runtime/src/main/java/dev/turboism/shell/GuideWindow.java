package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.shell.shared.FramelessCardWindow;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The one-time product guide: a frameless card with three pages built on {@link FramelessCardWindow}.
 */
public final class GuideWindow {

    /** Shell UI constant {@code CARD_WIDTH}. */
    public static final int CARD_WIDTH = FramelessCardWindow.CARD_WIDTH;
    /** Shell UI constant {@code CARD_HEIGHT}. */
    public static final int CARD_HEIGHT = FramelessCardWindow.CARD_HEIGHT;

    /** Shell UI constant {@code DOCUMENTATION_URL}. */
    public static final String DOCUMENTATION_URL = TurboismEndpoints.DOCS_ORIGIN;
    /** Shell UI constant {@code PLUGIN_DEV_DOCS_URL}. */
    public static final String PLUGIN_DEV_DOCS_URL = TurboismEndpoints.PLUGIN_DEV_DOCS_URL;
    /** Shell UI constant {@code ISSUES_URL}. */
    public static final String ISSUES_URL = TurboismEndpoints.GITHUB_ISSUES_URL;

    /** Static page model: localized text keys plus fixed first-party links, never feed data. */
    private static final List<Page> PAGES = List.of(
            new Page(
                    "guide.page.about.title",
                    "guide.page.about.intro",
                    List.of(
                            "guide.page.about.capabilities",
                            "guide.page.about.dependencies",
                            "guide.page.about.update"),
                    List.of(
                            new Link("guide.link.website", InfoWindows.ABOUT_HOMEPAGE),
                            new Link("guide.link.download", TurboismEndpoints.DOWNLOAD_PAGE_URL),
                            new Link("guide.link.docs", DOCUMENTATION_URL))),
            new Page(
                    "guide.page.plugins.title",
                    "guide.page.plugins.intro",
                    List.of(
                            "guide.page.plugins.install",
                            "guide.page.plugins.manage",
                            "guide.page.plugins.market",
                            "guide.page.plugins.develop"),
                    List.of(
                            new Link("guide.link.market", TurboismEndpoints.PLUGIN_MARKET_URL),
                            new Link("guide.link.plugin-dev", PLUGIN_DEV_DOCS_URL))),
            new Page(
                    "guide.page.support.title",
                    "guide.page.support.intro",
                    List.of("guide.page.support.logs", "guide.page.support.issues", "guide.page.support.security"),
                    List.of(
                            new Link("guide.link.issues", ISSUES_URL),
                            new Link("guide.link.docs", DOCUMENTATION_URL))));

    private final FramelessCardWindow window;

    /**
     * Creates a new {@link GuideWindow} instance.
     *
     * @param i18n the i18n
     * @param onDismissed the on dismissed
     */
    public GuideWindow(final PluginLocalization i18n, final Runnable onDismissed) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(onDismissed, "onDismissed");
        this.window = new FramelessCardWindow(
                i18n,
                i18n.text("guide.window.title"),
                i18n.text("guide.window.close"),
                linkOpener -> buildPages(i18n, linkOpener),
                onDismissed);
    }

    /** Opens the card on its first page and reports nothing until the user dismisses it. */
    public void show() {
        window.show();
    }

    /** Hides the card as a user dismissal, which is the only path that records the guide as seen. */
    public void close() {
        window.close();
    }

    /** Releases the native window during shell teardown without recording a dismissal. */
    public void dispose() {
        window.dispose();
    }

    /** Handles next. */
    public void next() {
        window.next();
    }

    /** Handles previous. */
    public void previous() {
        window.previous();
    }

    /**
     * Shows page.
     *
     * @param page the page
     */
    public void showPage(final int page) {
        window.showPage(page);
    }

    /** Test seam: the page currently shown, counted from zero. */
    int pageIndex() {
        return window.pageIndex();
    }

    /**
     * Test seam: whether the native card is on screen.
     *
     * @return the result
     */
    public boolean isShowing() {
        return window.isShowing();
    }

    /**
     * Test seam: the immutable page model, so key wiring is verified without a display.
     *
     * @return the result
     */
    public static List<Page> pages() {
        return PAGES;
    }

    /**
     * Handles build pages.
     *
     * @param i18n the i18n
     * @param linkOpener the link opener
     * @return the result
     */
    public static List<TurboismCardPageView> buildPages(
            final PluginLocalization i18n, final Consumer<String> linkOpener) {
        final List<TurboismCardPageView> views = new ArrayList<>(PAGES.size());
        final int lastPage = PAGES.size() - 1;
        final TurboismCardPageView.ClosingSection authorSupport = FramelessCardWindow.authorSupport(i18n);
        for (int index = 0; index < PAGES.size(); index++) {
            final boolean isLastPage = index == lastPage;
            views.add(createPage(i18n, PAGES.get(index), linkOpener, isLastPage ? authorSupport : null, isLastPage));
        }
        return List.copyOf(views);
    }

    private static TurboismCardPageView createPage(
            final PluginLocalization i18n,
            final Page page,
            final Consumer<String> linkOpener,
            final TurboismCardPageView.ClosingSection closingSection,
            final boolean includeCommunity) {
        final List<String> bullets = page.bulletKeys().stream().map(i18n::text).toList();
        final List<TurboismCardPageView.Link> links = page.links().stream()
                .map(link -> new TurboismCardPageView.Link(i18n.text(link.labelKey()), link.url()))
                .toList();
        final TurboismCardPageView view = TurboismCardPageView.plain(
                i18n.text(page.titleKey()), i18n.text(page.introKey()), bullets, links, linkOpener, closingSection);
        return includeCommunity ? FramelessCardWindow.appendCommunitySection(view, i18n) : view;
    }

    /** One guide page: localized title and body keys, bullet lines, and fixed footer links. */
    record Page(String titleKey, String introKey, List<String> bulletKeys, List<Link> links) {
        Page {
            Objects.requireNonNull(titleKey, "titleKey");
            Objects.requireNonNull(introKey, "introKey");
            bulletKeys = List.copyOf(bulletKeys);
            links = List.copyOf(links);
        }
    }

    /** A footer link: a localized label plus the URL it opens. */
    record Link(String labelKey, String url) {
        Link {
            Objects.requireNonNull(labelKey, "labelKey");
            Objects.requireNonNull(url, "url");
        }
    }
}

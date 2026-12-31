package dev.turboism.plugin.acp.ui.dialog;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismCardWindow;
import java.awt.Window;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Introduces ACP controls, project access, agent credentials, and modeling preferences. */
public final class AcpGuideWindow {

    private static final String WINDOW_TITLE_KEY = "guide.window.title";
    private static final String WINDOW_CLOSE_KEY = "guide.window.close";
    private static final String NAV_PREVIOUS_KEY = "guide.nav.previous";
    private static final String NAV_NEXT_KEY = "guide.nav.next";
    private static final String NAV_FINISH_KEY = "guide.nav.finish";

    private static final List<Page> PAGES = List.of(
            new Page(
                    "guide.page.capabilities.title",
                    "guide.page.capabilities.intro",
                    List.of(
                            "guide.page.capabilities.authoring",
                            "guide.page.capabilities.verification",
                            "guide.page.capabilities.knowledge")),
            new Page(
                    "guide.page.interface.title",
                    "guide.page.interface.intro",
                    List.of(
                            "guide.page.interface.read",
                            "guide.page.interface.write",
                            "guide.page.interface.controls")),
            new Page(
                    "guide.page.credentials.title",
                    "guide.page.credentials.intro",
                    List.of(
                            "guide.page.credentials.no-credentials",
                            "guide.page.credentials.non-secret-storage",
                            "guide.page.credentials.user-control")),
            new Page(
                    "guide.page.preferences.title",
                    "guide.page.preferences.intro",
                    List.of(
                            "guide.page.preferences.extract",
                            "guide.page.preferences.prompt",
                            "guide.page.preferences.auto-reuse")));

    private final TurboismCardWindow window;

    /**
     * Creates a localized onboarding guide window owned by the given window.
     *
     * @param owner parent window for positioning
     * @param i18n plugin localization bundle
     * @param onDismissed callback invoked when the user dismisses the guide
     */
    public AcpGuideWindow(final Window owner, final PluginLocalization i18n, final Runnable onDismissed) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(onDismissed, "onDismissed");
        final TurboismCardWindow.NavigationLabels labels = new TurboismCardWindow.NavigationLabels(
                i18n.text(WINDOW_CLOSE_KEY),
                i18n.text(NAV_PREVIOUS_KEY),
                i18n.text(NAV_NEXT_KEY),
                i18n.text(NAV_FINISH_KEY));
        this.window = new TurboismCardWindow(
                owner, i18n.text(WINDOW_TITLE_KEY), labels, linkOpener -> buildPages(i18n, linkOpener), onDismissed);
    }

    /** Opens the guide on its first page and defers dismissal notification until closed by the user. */
    public void show() {
        window.show();
    }

    /** Brings an open guide card to the front without resetting its current page. */
    public void focus() {
        window.focus();
    }

    /** Hides the guide as a user dismissal so the caller can persist completion once. */
    public void close() {
        window.close();
    }

    /** Releases native window resources during plugin teardown without recording a dismissal. */
    public void dispose() {
        window.dispose();
    }

    /** Advances the guide to the next page. */
    public void next() {
        window.next();
    }

    /** Moves the guide to the previous page. */
    public void previous() {
        window.previous();
    }

    /**
     * Displays the guide page at the given zero-based index.
     *
     * @param page zero-based page index
     */
    public void showPage(final int page) {
        window.showPage(page);
    }

    /**
     * Returns the zero-based page index currently shown.
     *
     * @return current page index
     */
    public int pageIndex() {
        return window.pageIndex();
    }

    /**
     * Reports whether the guide card is currently visible on screen.
     *
     * @return {@code true} when visible
     */
    public boolean isShowing() {
        return window.isShowing();
    }

    /**
     * Returns the immutable list of guide page descriptors for offline i18n verification.
     *
     * @return ordered guide page descriptors
     */
    public static List<Page> pages() {
        return PAGES;
    }

    /**
     * Builds localized Markdown-rendered card pages for the onboarding flow.
     *
     * @param i18n plugin localization bundle
     * @param linkOpener callback opening clicked documentation links
     * @return ordered card page views
     */
    public static List<TurboismCardPageView> buildPages(
            final PluginLocalization i18n, final Consumer<String> linkOpener) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(linkOpener, "linkOpener");
        return PAGES.stream()
                .map(page -> TurboismCardPageView.markdown(
                        i18n.text(page.titleKey()),
                        i18n.text(page.introKey()),
                        List.of(),
                        page.bulletKeys().stream().map(i18n::text).toList(),
                        List.of(),
                        linkOpener,
                        null))
                .toList();
    }

    /**
     * Immutable descriptor pairing localized heading, intro, and bullet keys for one guide page.
     *
     * @param titleKey localization key for the page heading
     * @param introKey localization key for the introductory paragraph
     * @param bulletKeys localization keys for bullet items
     */
    public record Page(String titleKey, String introKey, List<String> bulletKeys) {
        /**
         * Validates required localization keys and defensively copies bullet keys.
         *
         * @param titleKey localization key for the page heading
         * @param introKey localization key for the introductory paragraph
         * @param bulletKeys localization keys for bullet items
         */
        public Page {
            Objects.requireNonNull(titleKey, "titleKey");
            Objects.requireNonNull(introKey, "introKey");
            bulletKeys = List.copyOf(bulletKeys);
        }
    }
}

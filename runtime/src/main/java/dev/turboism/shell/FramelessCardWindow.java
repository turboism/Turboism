package dev.turboism.shell;

import dev.turboism.core.net.HttpLinks;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismCardWindow;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JEditorPane;
import javax.swing.JScrollPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.StyleConstants;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;

/**
 * Core shell wrapper over {@link TurboismCardWindow} that adds host link-failure alerts and author-support links.
 */
final class FramelessCardWindow {

    static final int CARD_WIDTH = TurboismCardWindow.CARD_WIDTH;
    static final int CARD_HEIGHT = TurboismCardWindow.CARD_HEIGHT;

    private static final String AUTHOR_SUPPORT_TITLE_KEY = "card.author-support.title";
    private static final String AUTHOR_SUPPORT_BODY_KEY = "card.author-support.body";
    private static final String COMMUNITY_TITLE_KEY = "card.community.title";
    private static final String COMMUNITY_BODY_KEY = "card.community.body";
    private static final String COMMUNITY_LINK_SEPARATOR = " / ";
    private static final String COMMUNITY_CODE_FORMAT = "<code>%s</code>";
    private static final String COMMUNITY_SECTION_FORMAT =
            "<h2>%s</h2><p class=\"body\">%s</p><p class=\"body\"><a href=\"%s\">%s</a>%s%s</p>";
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

    /** Appends the community closing subsection to a card page without changing the public SDK surface. */
    static TurboismCardPageView appendCommunitySection(final TurboismCardPageView page, final PluginLocalization i18n) {
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(i18n, "i18n");
        if (page.getLayout() instanceof BorderLayout layout) {
            final Component center = layout.getLayoutComponent(BorderLayout.CENTER);
            if (center instanceof JScrollPane scroll
                    && scroll.getViewport().getView() instanceof JEditorPane editor
                    && editor.getDocument() instanceof HTMLDocument doc) {
                final Element body =
                        doc.getElement(doc.getDefaultRootElement(), StyleConstants.NameAttribute, HTML.Tag.BODY);
                if (body != null) {
                    try {
                        doc.insertBeforeEnd(body, communitySectionHtml(i18n));
                        editor.setCaretPosition(0);
                    } catch (BadLocationException | IOException ignored) {
                        // Preserves the base page if Swing rejects document mutation.
                    }
                }
            }
        }
        return page;
    }

    static String communitySectionHtml(final PluginLocalization i18n) {
        final String title = ShellHtml.escape(i18n.text(COMMUNITY_TITLE_KEY));
        final String body = ShellHtml.escape(i18n.text(COMMUNITY_BODY_KEY));
        final String discordLabel = ShellHtml.escape(i18n.text(InfoWindows.ABOUT_DISCORD_LABEL_KEY));
        final String qqNumber = ShellHtml.escape(TurboismEndpoints.QQ_GROUP_NUMBER);
        final String qqText = ShellHtml.escape(
                        i18n.format(InfoWindows.ABOUT_QQ_GROUP_KEY, TurboismEndpoints.QQ_GROUP_NUMBER))
                .replace(qqNumber, COMMUNITY_CODE_FORMAT.formatted(qqNumber));
        return COMMUNITY_SECTION_FORMAT.formatted(
                title,
                body,
                ShellHtml.escape(TurboismEndpoints.DISCORD_INVITE_URL),
                discordLabel,
                COMMUNITY_LINK_SEPARATOR,
                qqText);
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

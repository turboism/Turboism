package dev.turboism.shell.shared;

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
public final class FramelessCardWindow {

    /** Shell UI constant {@code CARD_WIDTH}. */
    public static final int CARD_WIDTH = TurboismCardWindow.CARD_WIDTH;
    /** Shell UI constant {@code CARD_HEIGHT}. */
    public static final int CARD_HEIGHT = TurboismCardWindow.CARD_HEIGHT;
    /** Shell UI constant {@code ABOUT_SPONSOR_LABEL_KEY}. */
    public static final String ABOUT_SPONSOR_LABEL_KEY = "about.support-me";
    /** Shell UI constant {@code ABOUT_DISCORD_LABEL_KEY}. */
    public static final String ABOUT_DISCORD_LABEL_KEY = "about.discord";
    /** Shell UI constant {@code ABOUT_QQ_GROUP_KEY}. */
    public static final String ABOUT_QQ_GROUP_KEY = "about.qq-group";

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

    /**
     * Handles author support.
     *
     * @param i18n the i18n
     * @return the result
     */
    public static TurboismCardPageView.ClosingSection authorSupport(final PluginLocalization i18n) {
        return new TurboismCardPageView.ClosingSection(
                i18n.text(AUTHOR_SUPPORT_TITLE_KEY),
                i18n.text(AUTHOR_SUPPORT_BODY_KEY),
                new TurboismCardPageView.Link(i18n.text(ABOUT_SPONSOR_LABEL_KEY), TurboismEndpoints.SPONSOR_PAGE_URL));
    }
    /**
     * Appends the community closing subsection to a card page without changing the public SDK surface.
     *
     * @param page the page
     * @param i18n the i18n
     * @return the result
     */
    public static TurboismCardPageView appendCommunitySection(
            final TurboismCardPageView page, final PluginLocalization i18n) {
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

    /**
     * Handles community section html.
     *
     * @param i18n the i18n
     * @return the result
     */
    public static String communitySectionHtml(final PluginLocalization i18n) {
        final String title = ShellHtml.escape(i18n.text(COMMUNITY_TITLE_KEY));
        final String body = ShellHtml.escape(i18n.text(COMMUNITY_BODY_KEY));
        final String discordLabel = ShellHtml.escape(i18n.text(ABOUT_DISCORD_LABEL_KEY));
        final String qqNumber = ShellHtml.escape(TurboismEndpoints.QQ_GROUP_NUMBER);
        final String qqText = ShellHtml.escape(i18n.format(ABOUT_QQ_GROUP_KEY, TurboismEndpoints.QQ_GROUP_NUMBER))
                .replace(qqNumber, COMMUNITY_CODE_FORMAT.formatted(qqNumber));
        return COMMUNITY_SECTION_FORMAT.formatted(
                title,
                body,
                ShellHtml.escape(TurboismEndpoints.DISCORD_INVITE_URL),
                discordLabel,
                COMMUNITY_LINK_SEPARATOR,
                qqText);
    }

    /**
     * Creates a new {@link FramelessCardWindow} instance.
     *
     * @param i18n the i18n
     * @param windowTitle the window title
     * @param closeTooltip the close tooltip
     * @param pageFactory the page factory
     * @param onDismissed the on dismissed
     */
    public FramelessCardWindow(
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
    public void show() {
        window.show();
    }
    /** Hides the card as a user dismissal and fires the dismissal callback once per show cycle. */
    public void close() {
        window.close();
    }
    /** Releases the native window during shell teardown without reporting a user dismissal. */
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
    /**
     * Test seam: the zero-based page index currently shown.
     *
     * @return the result
     */
    public int pageIndex() {
        return window.pageIndex();
    }
    /**
     * Test seam: total number of card pages.
     *
     * @return the result
     */
    public int pageCount() {
        return window.pageCount();
    }
    /**
     * Test seam: immutable page views managed by this card window.
     *
     * @return the result
     */
    public List<TurboismCardPageView> pages() {
        return window.pages();
    }
    /**
     * Test seam: whether the native dialog is visible on screen.
     *
     * @return the result
     */
    public boolean isShowing() {
        return window.isShowing();
    }

    /**
     * Handles open link.
     *
     * @param value the value
     */
    public void openLink(final String value) {
        if (HttpLinks.isAllowed(value) && ShellWindowHost.openHttpLink(value)) return;
        CoreDialogs.message(window.dialog(), i18n.text(COMMON_TITLE_KEY), i18n.text(OPEN_FAILED_KEY));
    }
}

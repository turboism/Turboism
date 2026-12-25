package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginCategoryRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;

/**
 * The one-time product guide: a frameless card with three pages built on {@link FramelessCardWindow},
 * featuring an interactive bundled-plugin starter checklist grouped by official categories and an
 * Import Existing Profile shortcut.
 */
final class GuideWindow {

    static final int CARD_WIDTH = FramelessCardWindow.CARD_WIDTH;
    static final int CARD_HEIGHT = FramelessCardWindow.CARD_HEIGHT;

    static final String DOCUMENTATION_URL = TurboismEndpoints.DOCS_ORIGIN;
    static final String ISSUES_URL = TurboismEndpoints.GITHUB_ISSUES_URL;
    static final String IMPORT_PROFILE_BUTTON_KEY = "guide.action.import-profile";
    static final String RESTART_NOTICE_KEY = "guide.plugins.restart-required";

    private static final String PLUGIN_CATEGORY_PREFIX = "plugin.category.";
    private static final String PLUGINS_EMPTY_KEY = "guide.plugins.empty";
    private static final String PLUGINS_TOGGLE_FAILED_KEY = "guide.plugins.toggle-failed";
    private static final List<String> CATEGORY_DISPLAY_ORDER = List.of(
            "modeling",
            "workflow",
            "appearance",
            "analysis",
            "performance",
            "integration",
            "system",
            "development",
            PluginCategoryRegistry.FALLBACK);
    private static final Color CATEGORY_HEADING_COLOR = new Color(0x1F2937);
    private static final Color DESCRIPTION_COLOR = new Color(0x5A6577);
    private static final Color NOTICE_BG = new Color(0xFFF7E6);
    private static final Color NOTICE_BORDER = new Color(0xE6B800);
    private static final Color NOTICE_FG = new Color(0x664D03);
    private static final Color ERROR_FG = new Color(0xB42318);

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
                            new Link("guide.link.download", UpdateWindows.UPDATE_DOWNLOAD_PAGE),
                            new Link("guide.link.docs", DOCUMENTATION_URL))),
            new Page(
                    "guide.page.plugins.title",
                    "guide.page.plugins.intro",
                    List.of("guide.page.plugins.install", "guide.page.plugins.manage", "guide.page.plugins.market"),
                    List.of(new Link("guide.link.market", PluginManagementWindows.PLUGIN_MARKET_PAGE))),
            new Page(
                    "guide.page.support.title",
                    "guide.page.support.intro",
                    List.of("guide.page.support.logs", "guide.page.support.issues", "guide.page.support.security"),
                    List.of(
                            new Link("guide.link.issues", ISSUES_URL),
                            new Link("guide.link.docs", DOCUMENTATION_URL))));

    private final FramelessCardWindow window;

    GuideWindow(final PluginLocalization i18n, final Runnable onDismissed) {
        this(i18n, null, null, onDismissed);
    }

    GuideWindow(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final Runnable importProfileAction,
            final Runnable onDismissed) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(onDismissed, "onDismissed");
        this.window = new FramelessCardWindow(
                i18n,
                i18n.text("guide.window.title"),
                i18n.text("guide.window.close"),
                linkOpener -> plugins == null && importProfileAction == null
                        ? buildPages(i18n, linkOpener)
                        : buildPages(i18n, plugins, importProfileAction, linkOpener),
                onDismissed);
    }

    /** Opens the card on its first page and reports nothing until the user dismisses it. */
    void show() {
        window.show();
    }

    /** Hides the card as a user dismissal, which is the only path that records the guide as seen. */
    void close() {
        window.close();
    }

    /** Releases the native window during shell teardown without recording a dismissal. */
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

    /** Test seam: the page currently shown, counted from zero. */
    int pageIndex() {
        return window.pageIndex();
    }

    /** Test seam: immutable page views managed by this guide window. */
    List<TurboismCardPageView> pageViews() {
        return window.pages();
    }

    /** Test seam: whether the native card is on screen. */
    boolean isShowing() {
        return window.isShowing();
    }

    /** Test seam: the immutable page model, so key wiring is verified without a display. */
    static List<Page> pages() {
        return PAGES;
    }

    static List<TurboismCardPageView> buildPages(final PluginLocalization i18n, final Consumer<String> linkOpener) {
        final List<TurboismCardPageView> views = new ArrayList<>(PAGES.size());
        final int lastPage = PAGES.size() - 1;
        final TurboismCardPageView.ClosingSection authorSupport = FramelessCardWindow.authorSupport(i18n);
        for (int index = 0; index < PAGES.size(); index++) {
            views.add(createPage(i18n, PAGES.get(index), linkOpener, index == lastPage ? authorSupport : null));
        }
        return List.copyOf(views);
    }

    static List<TurboismCardPageView> buildPages(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final Runnable importProfileAction,
            final Consumer<String> linkOpener) {
        final List<TurboismCardPageView> views = new ArrayList<>(PAGES.size());
        final int lastPage = PAGES.size() - 1;
        final TurboismCardPageView.ClosingSection authorSupport = FramelessCardWindow.authorSupport(i18n);
        for (int index = 0; index < PAGES.size(); index++) {
            final Page page = PAGES.get(index);
            if (index == 1) {
                views.add(createInteractivePluginsPage(i18n, page, plugins, importProfileAction, linkOpener));
            } else {
                views.add(createPage(i18n, page, linkOpener, index == lastPage ? authorSupport : null));
            }
        }
        return List.copyOf(views);
    }

    private static TurboismCardPageView createInteractivePluginsPage(
            final PluginLocalization i18n,
            final Page page,
            final CorePluginManagement plugins,
            final Runnable importProfileAction,
            final Consumer<String> linkOpener) {
        final JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setOpaque(false);

        final JPanel statusBanner = new JPanel(new BorderLayout());
        statusBanner.setBackground(NOTICE_BG);
        statusBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(NOTICE_BORDER), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        final JLabel statusLabel = new JLabel(wrapBannerHtml(i18n.text(RESTART_NOTICE_KEY)));
        statusLabel.setForeground(NOTICE_FG);
        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 12f));
        statusBanner.add(statusLabel, BorderLayout.CENTER);
        statusBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusBanner.setVisible(false);
        final Component statusSpacer = Box.createVerticalStrut(8);
        statusSpacer.setVisible(false);
        root.add(statusBanner);
        root.add(statusSpacer);

        if (importProfileAction != null) {
            final JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            actionRow.setOpaque(false);
            actionRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            final JButton importButton = new JButton(i18n.text(IMPORT_PROFILE_BUTTON_KEY));
            importButton.addActionListener(ignored -> importProfileAction.run());
            actionRow.add(importButton);
            actionRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, actionRow.getPreferredSize().height + 4));
            root.add(actionRow);
            root.add(Box.createVerticalStrut(10));
        }

        final Map<String, List<CorePluginManagement.PluginInfo>> grouped = groupPluginsByCategory(plugins);
        if (grouped.isEmpty()) {
            final JLabel empty = new JLabel(i18n.text(PLUGINS_EMPTY_KEY));
            empty.setForeground(DESCRIPTION_COLOR);
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            root.add(empty);
        } else {
            for (Map.Entry<String, List<CorePluginManagement.PluginInfo>> entry : grouped.entrySet()) {
                final JLabel categoryLabel = new JLabel(i18n.text(PLUGIN_CATEGORY_PREFIX + entry.getKey()));
                categoryLabel.setForeground(CATEGORY_HEADING_COLOR);
                categoryLabel.setFont(categoryLabel.getFont().deriveFont(Font.BOLD, 13f));
                categoryLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
                categoryLabel.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
                root.add(categoryLabel);

                for (CorePluginManagement.PluginInfo plugin : entry.getValue()) {
                    final boolean initialEnabled = !"DISABLED".equalsIgnoreCase(plugin.desiredState());
                    final JCheckBox checkBox = new JCheckBox(plugin.name(), initialEnabled);
                    checkBox.setOpaque(false);
                    checkBox.setAlignmentX(Component.LEFT_ALIGNMENT);
                    checkBox.setActionCommand(plugin.id());
                    checkBox.addActionListener(ignored -> {
                        final boolean desired = checkBox.isSelected();
                        final CorePluginManagement.OperationResult result = plugins.setEnabled(plugin.id(), desired);
                        if (result.accepted()) {
                            statusLabel.setForeground(NOTICE_FG);
                            statusLabel.setText(wrapBannerHtml(i18n.text(RESTART_NOTICE_KEY)));
                            statusBanner.setMaximumSize(
                                    new Dimension(Integer.MAX_VALUE, statusBanner.getPreferredSize().height + 2));
                            statusBanner.setVisible(true);
                            statusSpacer.setVisible(true);
                        } else {
                            checkBox.setSelected(!desired);
                            statusLabel.setForeground(ERROR_FG);
                            final String detail = result.message().isBlank()
                                    ? i18n.text(PLUGINS_TOGGLE_FAILED_KEY)
                                    : result.message();
                            statusLabel.setText(wrapBannerHtml(detail));
                            statusBanner.setMaximumSize(
                                    new Dimension(Integer.MAX_VALUE, statusBanner.getPreferredSize().height + 2));
                            statusBanner.setVisible(true);
                            statusSpacer.setVisible(true);
                        }
                        root.revalidate();
                        root.repaint();
                    });
                    root.add(checkBox);
                    if (!plugin.description().isBlank()) {
                        final JLabel desc = new JLabel(plugin.description());
                        desc.setForeground(DESCRIPTION_COLOR);
                        desc.setFont(desc.getFont().deriveFont(11.5f));
                        desc.setBorder(BorderFactory.createEmptyBorder(0, 24, 4, 0));
                        desc.setAlignmentX(Component.LEFT_ALIGNMENT);
                        root.add(desc);
                    }
                }
            }
        }

        statusBanner.setMaximumSize(new Dimension(Integer.MAX_VALUE, statusBanner.getPreferredSize().height + 2));

        final List<TurboismCardPageView.Link> links = page.links().stream()
                .map(link -> new TurboismCardPageView.Link(i18n.text(link.labelKey()), link.url()))
                .toList();
        return createInteractiveCardPage(
                i18n.text(page.titleKey()), i18n.text(page.introKey()), root, links, linkOpener);
    }

    /**
     * Composes an interactive page inside a standard {@link TurboismCardPageView} without extending
     * the public SDK surface: keeps the header and footer links from {@link TurboismCardPageView#plain}
     * and places {@code interactiveContent} inside a dedicated vertical scroll pane.
     */
    private static TurboismCardPageView createInteractiveCardPage(
            final String title,
            final String intro,
            final JPanel interactiveContent,
            final List<TurboismCardPageView.Link> links,
            final Consumer<String> linkOpener) {
        final TurboismCardPageView pageView = TurboismCardPageView.plain(title, intro, List.of(), links, linkOpener);
        if (pageView.getLayout() instanceof BorderLayout border) {
            final Component center = border.getLayoutComponent(BorderLayout.CENTER);
            if (center instanceof JScrollPane headerScroll) {
                final Component header = headerScroll.getViewport().getView();
                pageView.remove(headerScroll);
                if (header != null) {
                    pageView.add(header, BorderLayout.NORTH);
                }
            }
        }
        final JPanel bodyContainer = new JPanel(new BorderLayout());
        bodyContainer.setOpaque(false);
        bodyContainer.add(interactiveContent, BorderLayout.NORTH);

        final JScrollPane scroll = new JScrollPane(bodyContainer);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        pageView.add(scroll, BorderLayout.CENTER);
        pageView.revalidate();
        return pageView;
    }

    private static String wrapBannerHtml(final String raw) {
        final String escaped = raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<html><body style='width: 420px'>" + escaped + "</body></html>";
    }

    /** Groups non-core installed plugins by official {@link PluginCategoryRegistry} order. */
    static Map<String, List<CorePluginManagement.PluginInfo>> groupPluginsByCategory(
            final CorePluginManagement plugins) {
        if (plugins == null) {
            return Map.of();
        }
        final Map<String, List<CorePluginManagement.PluginInfo>> buckets = new LinkedHashMap<>();
        for (String category : CATEGORY_DISPLAY_ORDER) {
            if (PluginCategoryRegistry.isRegistered(category) || PluginCategoryRegistry.FALLBACK.equals(category)) {
                buckets.put(category, new ArrayList<>());
            }
        }
        final List<CorePluginManagement.PluginInfo> sorted = plugins.plugins().stream()
                .filter(plugin -> !plugin.core())
                .sorted(Comparator.comparing(CorePluginManagement.PluginInfo::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(CorePluginManagement.PluginInfo::id))
                .toList();
        for (CorePluginManagement.PluginInfo plugin : sorted) {
            final String category = PluginCategoryRegistry.presentation(plugin.category());
            buckets.computeIfAbsent(category, ignored -> new ArrayList<>()).add(plugin);
        }
        final Map<String, List<CorePluginManagement.PluginInfo>> nonEmpty = new LinkedHashMap<>();
        buckets.forEach((category, list) -> {
            if (!list.isEmpty()) {
                nonEmpty.put(category, List.copyOf(list));
            }
        });
        return nonEmpty;
    }

    private static TurboismCardPageView createPage(
            final PluginLocalization i18n,
            final Page page,
            final Consumer<String> linkOpener,
            final TurboismCardPageView.ClosingSection closingSection) {
        final List<String> bullets = page.bulletKeys().stream().map(i18n::text).toList();
        final List<TurboismCardPageView.Link> links = page.links().stream()
                .map(link -> new TurboismCardPageView.Link(i18n.text(link.labelKey()), link.url()))
                .toList();
        return TurboismCardPageView.plain(
                i18n.text(page.titleKey()), i18n.text(page.introKey()), bullets, links, linkOpener, closingSection);
    }

    /** One guide page: localized title and body keys, three bullets, and fixed footer links. */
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

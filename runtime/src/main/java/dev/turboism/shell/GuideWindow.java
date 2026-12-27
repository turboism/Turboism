package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginCategoryRegistry;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;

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
    private static final String GUIDE_PLUGIN_OP_THREAD_NAME = "turboism-guide-plugin-op";
    private static final int DESCRIPTION_FALLBACK_WIDTH = CARD_WIDTH - 96;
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

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final Executor pluginOperationExecutor;
    private final ExecutorService ownedPluginExecutor;
    private final BooleanSupplier hostClosed;
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final FramelessCardWindow window;
    private InteractivePluginsController pluginsController;

    GuideWindow(final PluginLocalization i18n, final Runnable onDismissed) {
        this(i18n, null, null, null, () -> false, onDismissed);
    }

    GuideWindow(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final Runnable importProfileAction,
            final Runnable onDismissed) {
        this(i18n, plugins, importProfileAction, null, () -> false, onDismissed);
    }

    GuideWindow(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final Runnable importProfileAction,
            final Executor pluginOperationExecutor,
            final BooleanSupplier hostClosed,
            final Runnable onDismissed) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = plugins;
        this.hostClosed = hostClosed != null ? hostClosed : () -> false;
        Objects.requireNonNull(onDismissed, "onDismissed");
        if (pluginOperationExecutor != null) {
            this.pluginOperationExecutor = pluginOperationExecutor;
            this.ownedPluginExecutor = null;
        } else if (plugins != null) {
            this.ownedPluginExecutor =
                    RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(GUIDE_PLUGIN_OP_THREAD_NAME));
            this.pluginOperationExecutor = this.ownedPluginExecutor;
        } else {
            this.pluginOperationExecutor = null;
            this.ownedPluginExecutor = null;
        }
        this.window = new FramelessCardWindow(
                i18n,
                i18n.text("guide.window.title"),
                i18n.text("guide.window.close"),
                linkOpener -> plugins == null && importProfileAction == null
                        ? buildPages(i18n, linkOpener)
                        : buildInteractivePages(importProfileAction, linkOpener),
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
        disposed.set(true);
        if (ownedPluginExecutor != null) {
            ownedPluginExecutor.shutdownNow();
        }
        window.dispose();
    }

    /** Synchronizes plugin checkbox selections from live metadata and shows the restart banner when needed. */
    void syncPluginStates(final boolean restartRequired) {
        if (isInactive()) {
            return;
        }
        final InteractivePluginsController controller = pluginsController;
        if (controller != null) {
            controller.syncFromPlugins(restartRequired);
        }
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

    private boolean isInactive() {
        return disposed.get() || hostClosed.getAsBoolean();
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
        return buildPages(i18n, plugins, importProfileAction, null, () -> false, linkOpener);
    }

    static List<TurboismCardPageView> buildPages(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final Runnable importProfileAction,
            final Executor pluginOperationExecutor,
            final BooleanSupplier inactive,
            final Consumer<String> linkOpener) {
        final List<TurboismCardPageView> views = new ArrayList<>(PAGES.size());
        final int lastPage = PAGES.size() - 1;
        final TurboismCardPageView.ClosingSection authorSupport = FramelessCardWindow.authorSupport(i18n);
        for (int index = 0; index < PAGES.size(); index++) {
            final Page page = PAGES.get(index);
            if (index == 1) {
                final InteractivePluginsController controller = new InteractivePluginsController(
                        i18n,
                        plugins,
                        importProfileAction,
                        pluginOperationExecutor,
                        inactive != null ? inactive : () -> false);
                views.add(controller.createPageView(page, linkOpener));
            } else {
                views.add(createPage(i18n, page, linkOpener, index == lastPage ? authorSupport : null));
            }
        }
        return List.copyOf(views);
    }

    private List<TurboismCardPageView> buildInteractivePages(
            final Runnable importProfileAction, final Consumer<String> linkOpener) {
        final List<TurboismCardPageView> views = new ArrayList<>(PAGES.size());
        final int lastPage = PAGES.size() - 1;
        final TurboismCardPageView.ClosingSection authorSupport = FramelessCardWindow.authorSupport(i18n);
        for (int index = 0; index < PAGES.size(); index++) {
            final Page page = PAGES.get(index);
            if (index == 1) {
                final InteractivePluginsController controller = new InteractivePluginsController(
                        i18n, plugins, importProfileAction, pluginOperationExecutor, this::isInactive);
                this.pluginsController = controller;
                views.add(controller.createPageView(page, linkOpener));
            } else {
                views.add(createPage(i18n, page, linkOpener, index == lastPage ? authorSupport : null));
            }
        }
        return List.copyOf(views);
    }

    private static final class InteractivePluginsController {
        private final PluginLocalization i18n;
        private final CorePluginManagement plugins;
        private final Runnable importProfileAction;
        private final Executor pluginOperationExecutor;
        private final BooleanSupplier inactive;
        private final Map<String, JCheckBox> pluginCheckBoxes = new LinkedHashMap<>();
        private JPanel root;
        private JPanel statusBanner;
        private JLabel statusLabel;
        private Component statusSpacer;

        private InteractivePluginsController(
                final PluginLocalization i18n,
                final CorePluginManagement plugins,
                final Runnable importProfileAction,
                final Executor pluginOperationExecutor,
                final BooleanSupplier inactive) {
            this.i18n = i18n;
            this.plugins = plugins;
            this.importProfileAction = importProfileAction;
            this.pluginOperationExecutor = pluginOperationExecutor;
            this.inactive = inactive;
        }

        private TurboismCardPageView createPageView(final Page page, final Consumer<String> linkOpener) {
            root = new JPanel();
            root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
            root.setOpaque(false);

            final ShellThemeTokens.BadgeColors noticeColors = ShellThemeTokens.hotReloadRestartBadge();
            statusBanner = new JPanel(new BorderLayout());
            statusBanner.setBackground(noticeColors.background());
            statusBanner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(noticeColors.border()),
                    BorderFactory.createEmptyBorder(6, 8, 6, 8)));
            statusLabel = new JLabel(wrapBannerHtml(i18n.text(RESTART_NOTICE_KEY)));
            statusLabel.setForeground(noticeColors.foreground());
            statusLabel.setFont(statusLabel.getFont().deriveFont(Font.BOLD, 12f));
            statusBanner.add(statusLabel, BorderLayout.CENTER);
            statusBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
            statusBanner.setVisible(false);
            statusSpacer = Box.createVerticalStrut(8);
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
                empty.setForeground(ShellThemeTokens.mutedForeground());
                empty.setAlignmentX(Component.LEFT_ALIGNMENT);
                root.add(empty);
            } else {
                for (Map.Entry<String, List<CorePluginManagement.PluginInfo>> entry : grouped.entrySet()) {
                    final JLabel categoryLabel = new JLabel(i18n.text(PLUGIN_CATEGORY_PREFIX + entry.getKey()));
                    categoryLabel.setForeground(TurboismThemeTokens.textPrimary());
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
                        checkBox.addActionListener(ignored -> togglePluginAsync(plugin.id(), checkBox));
                        pluginCheckBoxes.put(plugin.id(), checkBox);
                        root.add(checkBox);
                        if (!plugin.description().isBlank()) {
                            root.add(createWrappingDescription(plugin.description(), checkBox.getFont()));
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

        private void togglePluginAsync(final String pluginId, final JCheckBox checkBox) {
            if (inactive.getAsBoolean() || plugins == null) {
                return;
            }
            final boolean desired = checkBox.isSelected();
            checkBox.setEnabled(false);
            final Runnable workerTask = () -> {
                if (inactive.getAsBoolean()) {
                    return;
                }
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.setEnabled(pluginId, desired);
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", failure.getMessage() == null ? "" : failure.getMessage());
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> completeToggleOnEdt(checkBox, desired, finalResult));
            };
            if (pluginOperationExecutor == null) {
                completeToggleOnEdt(
                        checkBox,
                        desired,
                        CorePluginManagement.OperationResult.rejected("PLUGIN_OPERATION_FAILED", ""));
                return;
            }
            try {
                pluginOperationExecutor.execute(workerTask);
            } catch (RejectedExecutionException rejected) {
                if (!inactive.getAsBoolean()) {
                    checkBox.setEnabled(true);
                    checkBox.setSelected(!desired);
                }
            }
        }

        private void completeToggleOnEdt(
                final JCheckBox checkBox, final boolean desired, final CorePluginManagement.OperationResult result) {
            if (inactive.getAsBoolean()) {
                return;
            }
            checkBox.setEnabled(true);
            if (result != null && result.accepted()) {
                showNoticeBanner(ShellResultLocalizer.formatAccepted(i18n, result));
            } else {
                checkBox.setSelected(!desired);
                showErrorBanner(ShellResultLocalizer.formatRejected(i18n, result));
            }
            root.revalidate();
            root.repaint();
        }

        private void syncFromPlugins(final boolean restartRequired) {
            if (inactive.getAsBoolean() || plugins == null || root == null) {
                return;
            }
            final Map<String, Boolean> desiredStates = new HashMap<>();
            for (CorePluginManagement.PluginInfo info : plugins.plugins()) {
                desiredStates.put(info.id(), !"DISABLED".equalsIgnoreCase(info.desiredState()));
            }
            for (Map.Entry<String, JCheckBox> entry : pluginCheckBoxes.entrySet()) {
                final Boolean enabled = desiredStates.get(entry.getKey());
                if (enabled != null) {
                    entry.getValue().setSelected(enabled);
                }
            }
            if (restartRequired) {
                showNoticeBanner(i18n.text(RESTART_NOTICE_KEY));
            }
            root.revalidate();
            root.repaint();
        }

        private void showNoticeBanner(final String message) {
            final ShellThemeTokens.BadgeColors noticeColors = ShellThemeTokens.hotReloadRestartBadge();
            statusBanner.setBackground(noticeColors.background());
            statusBanner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(noticeColors.border()),
                    BorderFactory.createEmptyBorder(6, 8, 6, 8)));
            statusLabel.setForeground(noticeColors.foreground());
            statusLabel.setText(wrapBannerHtml(message));
            statusBanner.setMaximumSize(new Dimension(Integer.MAX_VALUE, statusBanner.getPreferredSize().height + 2));
            statusBanner.setVisible(true);
            statusSpacer.setVisible(true);
        }

        private void showErrorBanner(final String message) {
            final TurboismThemeTokens.BannerColors errorColors = TurboismThemeTokens.errorBanner();
            statusBanner.setBackground(errorColors.background());
            statusBanner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(errorColors.border()), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
            statusLabel.setForeground(ShellThemeTokens.errorForeground());
            statusLabel.setText(wrapBannerHtml(message));
            statusBanner.setMaximumSize(new Dimension(Integer.MAX_VALUE, statusBanner.getPreferredSize().height + 2));
            statusBanner.setVisible(true);
            statusSpacer.setVisible(true);
        }
    }

    private static JTextArea createWrappingDescription(final String description, final Font baseFont) {
        final JTextArea desc = new JTextArea(description) {
            @Override
            public Dimension getPreferredSize() {
                final int targetWidth = resolveWrapWidth(this);
                if (targetWidth > 0 && getWidth() == 0) {
                    setSize(new Dimension(targetWidth, Short.MAX_VALUE));
                }
                final Dimension preferred = super.getPreferredSize();
                return targetWidth > 0 ? new Dimension(targetWidth, preferred.height) : preferred;
            }

            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        desc.setEditable(false);
        desc.setFocusable(false);
        desc.setOpaque(false);
        desc.setLineWrap(true);
        desc.setWrapStyleWord(true);
        desc.setForeground(ShellThemeTokens.mutedForeground());
        desc.setFont(baseFont.deriveFont(11.5f));
        desc.setBorder(BorderFactory.createEmptyBorder(0, 24, 4, 0));
        desc.setAlignmentX(Component.LEFT_ALIGNMENT);
        return desc;
    }

    private static int resolveWrapWidth(final Component component) {
        Container parent = component.getParent();
        while (parent != null) {
            if (parent.getWidth() > 0) {
                return parent.getWidth();
            }
            parent = parent.getParent();
        }
        return DESCRIPTION_FALLBACK_WIDTH;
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
        final JPanel bodyContainer = new ViewportWidthTrackingPanel();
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

    /** Panel that tracks the enclosing {@link JScrollPane} viewport width so wrapped text never clips horizontally. */
    private static final class ViewportWidthTrackingPanel extends JPanel implements Scrollable {
        private ViewportWidthTrackingPanel() {
            super(new BorderLayout());
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(final Rectangle visibleRect, final int orientation, final int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(
                final Rectangle visibleRect, final int orientation, final int direction) {
            return Math.max(24, visibleRect.height);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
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

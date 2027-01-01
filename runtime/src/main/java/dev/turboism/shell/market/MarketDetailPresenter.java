package dev.turboism.shell.market;

import dev.turboism.core.version.PluginVersion;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.pluginmanagement.PluginMetricsClient;
import dev.turboism.pluginmanagement.PluginMetricsClient.MetricCounts;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.PluginMarketReasonView;
import dev.turboism.shell.shared.ShellHtml;
import dev.turboism.shell.shared.ShellResultLocalizer;
import dev.turboism.shell.shared.ShellThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;

/**
 * Builds and updates the Plugin Market detail pane, including header card, metadata strip, Python
 * compatibility guidance, permission summary, version selector, and async README/changelog tabs.
 */
public final class MarketDetailPresenter {

    private static final String MARKET_BASE_URL = TurboismEndpoints.PLUGIN_MARKET_ITEM_PREFIX;
    private static final int DETAIL_META_HGAP = 6;
    private static final int DETAIL_META_VGAP = 4;
    private static final int DETAIL_ACTIONS_HGAP = 6;
    private static final int LIKE_ICON_SIZE = 12;
    private static final int MAX_README_CACHE_SIZE = 32;

    /** Placeholder state shown in the detail pane when no plugin is selected. */
    public enum EmptyState {
        /** Catalog snapshot is still loading. */
        LOADING,
        /** Catalog snapshot failed to load. */
        LOAD_FAILED,
        /** Catalog loaded but no plugin row is selected. */
        NO_SELECTION,
        /** Active filters matched zero plugins. */
        FILTER_EMPTY
    }

    /** Host callbacks into the owning Plugin Market window. */
    public interface Host {
        /**
         * Returns whether an install, update, or rollback operation is active for the plugin.
         *
         * @param pluginId plugin identifier
         * @return {@code true} if the plugin is busy
         */
        boolean isPluginBusy(String pluginId);

        /**
         * Returns whether the installed plugin exposes a settings dialog.
         *
         * @param pluginId plugin identifier
         * @return {@code true} if plugin settings are available
         */
        boolean hasPluginSettings(String pluginId);

        /**
         * Opens the settings dialog for the specified plugin.
         *
         * @param pluginId plugin identifier
         */
        void openPluginSettings(String pluginId);

        /**
         * Opens an external URL in the user's browser.
         *
         * @param url target URL
         */
        void openUrl(String url);

        /** Triggers a catalog refresh from the market window. */
        void refreshCatalog();

        /** Triggers a re-check of the Python runtime environment. */
        void recheckPythonEnvironment();

        /**
         * Starts a rollback flow for the given plugin and target release.
         *
         * @param plugin catalog plugin metadata
         * @param loc localized plugin metadata
         * @param installedVersion currently installed version
         * @param targetRel target release to roll back to
         */
        void startRollback(
                CatalogPlugin plugin, CatalogPluginLocalized loc, String installedVersion, CatalogRelease targetRel);

        /**
         * Starts an install or update flow for the given plugin and target release.
         *
         * @param plugin catalog plugin metadata
         * @param loc localized plugin metadata
         * @param targetRel target release to install or update to
         */
        void startInstallOrUpdate(CatalogPlugin plugin, CatalogPluginLocalized loc, CatalogRelease targetRel);

        /**
         * Prompts for confirmation and uninstalls the given plugin.
         *
         * @param plugin catalog plugin metadata
         * @param loc localized plugin metadata
         */
        void confirmAndUninstall(CatalogPlugin plugin, CatalogPluginLocalized loc);

        /**
         * Enables or disables an installed plugin.
         *
         * @param plugin catalog plugin metadata
         * @param nextEnabled {@code true} to enable, {@code false} to disable
         */
        void toggleEnabled(CatalogPlugin plugin, boolean nextEnabled);

        /**
         * Re-renders the detail pane if the specified plugin is still selected.
         *
         * @param pluginId plugin identifier
         */
        void refreshSelectedDetailIfMatches(String pluginId);
    }

    private final PluginLocalization i18n;
    private final PluginMarketService marketService;
    private final Locale currentLocale;
    private final MarketMetricsState metricsState;
    private final Host host;
    private final Map<String, String> selectedVersionByPlugin = new HashMap<>();
    private final Set<String> expandedOfficialPermissions = new HashSet<>();
    private final Map<ReadmeCacheKey, String> readmeMarkdownCache =
            new LinkedHashMap<>(MAX_README_CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<ReadmeCacheKey, String> eldest) {
                    return size() > MAX_README_CACHE_SIZE;
                }
            };
    private final Map<ReadmeCacheKey, Optional<String>> changelogMarkdownCache =
            new LinkedHashMap<>(MAX_README_CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<ReadmeCacheKey, Optional<String>> eldest) {
                    return size() > MAX_README_CACHE_SIZE;
                }
            };
    private long detailGeneration;
    private long changelogGeneration;
    private int selectedDetailTabIndex;
    private CompletableFuture<?> pendingReadme;
    private CompletableFuture<?> pendingChangelog;
    private ReadmeCacheKey displayedReadmeKey;
    private ReadmeCacheKey displayedChangelogKey;

    /**
     * Creates a detail pane presenter for the Plugin Market window.
     *
     * @param i18n localization helper
     * @param marketService market service used to fetch README and changelog documents
     * @param currentLocale active UI locale
     * @param metricsState shared download and like metrics state
     * @param host owning window callbacks
     */
    public MarketDetailPresenter(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final Locale currentLocale,
            final MarketMetricsState metricsState,
            final Host host) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.marketService = Objects.requireNonNull(marketService, "marketService");
        this.currentLocale = Objects.requireNonNull(currentLocale, "currentLocale");
        this.metricsState = Objects.requireNonNull(metricsState, "metricsState");
        this.host = Objects.requireNonNull(host, "host");
    }

    /** Cancels pending README/changelog fetches and clears caches when the market window closes. */
    public void resetOnClose() {
        detailGeneration++;
        changelogGeneration++;
        displayedReadmeKey = null;
        displayedChangelogKey = null;
        readmeMarkdownCache.clear();
        changelogMarkdownCache.clear();
        if (pendingReadme != null) pendingReadme.cancel(false);
        if (pendingChangelog != null) pendingChangelog.cancel(false);
    }

    /**
     * Rebuilds the detail pane for the selected plugin or renders the appropriate empty state.
     *
     * @param detailContainer container panel receiving the detail layout
     * @param readmePane shared editor pane for README rendering
     * @param changelogPane shared editor pane for changelog rendering
     * @param snapshot current market snapshot
     * @param plugin selected plugin, or {@code null} to display {@code emptyState}
     * @param resetTabIndex {@code true} to reset the active tab back to README
     * @param emptyState placeholder state to display when {@code plugin} is {@code null}
     * @param catalogLoadErrorDetail optional error message shown when {@code emptyState} is {@link EmptyState#LOAD_FAILED}
     * @return created detail tabbed pane, or {@code null} when an empty state was rendered
     */
    public JTabbedPane populateDetailPane(
            final JPanel detailContainer,
            final JEditorPane readmePane,
            final JEditorPane changelogPane,
            final MarketSnapshot snapshot,
            final CatalogPlugin plugin,
            final boolean resetTabIndex,
            final EmptyState emptyState,
            final String catalogLoadErrorDetail) {
        if (resetTabIndex) {
            selectedDetailTabIndex = 0;
        }
        final long generation = ++detailGeneration;
        changelogGeneration++;
        if (pendingReadme != null) pendingReadme.cancel(false);
        if (pendingChangelog != null) pendingChangelog.cancel(false);
        detailContainer.removeAll();
        if (plugin == null) {
            displayedReadmeKey = null;
            displayedChangelogKey = null;
            detailContainer.add(
                    MarketDetailViewSupport.createDetailEmptyView(i18n, host, emptyState, catalogLoadErrorDetail),
                    BorderLayout.CENTER);
            detailContainer.revalidate();
            detailContainer.repaint();
            return null;
        }

        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final PluginMarketStatus status = snapshot.statuses().get(plugin.id());
        final List<CatalogRelease> compatibleReleases = status.compatibleReleases();
        final CatalogRelease targetRel = resolveSelectedRelease(plugin, status);
        final MetricCounts counts = metricsState.metricsFor(plugin.id());
        final boolean pluginBusy = host.isPluginBusy(plugin.id());

        final JPanel headerCard =
                buildHeaderCard(plugin, loc, status, snapshot, compatibleReleases, targetRel, counts, pluginBusy);
        final JPanel metadataStrip = buildMetadataStrip(plugin, status, targetRel);

        final JPanel topStack = new JPanel();
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        headerCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        metadataStrip.setAlignmentX(Component.LEFT_ALIGNMENT);
        topStack.add(headerCard);
        topStack.add(metadataStrip);
        if (status.type() == StatusType.INCOMPATIBLE) {
            status.compatibilityDetail()
                    .filter(detail -> detail.rejection() == PluginReleaseCompatibility.Rejection.PYTHON_VERSION)
                    .ifPresent(detail -> {
                        final JPanel pythonBanner =
                                MarketDetailViewSupport.createPythonGuidanceBanner(i18n, host, detail);
                        pythonBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
                        topStack.add(pythonBanner);
                    });
        }
        final JComponent permissionsSection = MarketDetailViewSupport.createPermissionsSection(
                i18n, host, expandedOfficialPermissions, plugin, targetRel);
        permissionsSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        topStack.add(permissionsSection);
        if (targetRel.hasTruncatedReasons()) {
            final JEditorPane notice =
                    PluginMarketReasonView.truncationNotice(i18n, MARKET_BASE_URL + plugin.slug(), host::openUrl);
            notice.setAlignmentX(Component.LEFT_ALIGNMENT);
            topStack.add(notice);
        }

        final JPanel readmeSection =
                buildReadmeSection(readmePane, snapshot, plugin, loc, targetRel, pluginBusy, generation);
        final JPanel changelogSection = buildChangelogSection(changelogPane, targetRel);

        final JTabbedPane detailTabs = new JTabbedPane();
        detailTabs.setName("market.detail.tabs");
        detailTabs.addTab(i18n.text("plugins.details.readme"), readmeSection);
        detailTabs.addTab(i18n.text("market.details.changelog"), changelogSection);
        if (status.type() == StatusType.UPDATE_AVAILABLE) {
            detailTabs.setForegroundAt(1, ShellThemeTokens.primaryActionBackground());
        }
        final int targetTabIndex = selectedDetailTabIndex == 1 ? 1 : 0;
        detailTabs.setSelectedIndex(targetTabIndex);
        detailTabs.addChangeListener(ignored -> {
            selectedDetailTabIndex = detailTabs.getSelectedIndex();
            if (selectedDetailTabIndex == 1) {
                loadChangelogForDetail(changelogPane, snapshot, generation, plugin, targetRel, pluginBusy);
            }
        });
        if (targetTabIndex == 1) {
            loadChangelogForDetail(changelogPane, snapshot, generation, plugin, targetRel, pluginBusy);
        }

        detailContainer.add(topStack, BorderLayout.NORTH);
        detailContainer.add(detailTabs, BorderLayout.CENTER);
        detailContainer.revalidate();
        detailContainer.repaint();
        return detailTabs;
    }

    private JPanel buildHeaderCard(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final PluginMarketStatus status,
            final MarketSnapshot snapshot,
            final List<CatalogRelease> compatibleReleases,
            final CatalogRelease targetRel,
            final MetricCounts counts,
            final boolean pluginBusy) {
        final JPanel headerCard = new JPanel();
        headerCard.setLayout(new BoxLayout(headerCard, BoxLayout.Y_AXIS));
        headerCard.setBackground(ShellThemeTokens.cardBackground());
        headerCard.setOpaque(true);
        headerCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)));

        final JPanel titleRow = new JPanel(new BorderLayout(8, 0));
        titleRow.setOpaque(false);
        final JLabel nameLabel = new JLabel(loc.name());
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 17f));
        titleRow.add(nameLabel, BorderLayout.CENTER);

        final JPanel actions = MarketDetailViewSupport.createWrapRowPanel(DETAIL_ACTIONS_HGAP, DETAIL_META_VGAP);
        final JButton installOrUpdateBtn = new JButton();
        installOrUpdateBtn.setName("market.action.primary");
        final JButton uninstallBtn = new JButton(i18n.text("market.action.uninstall"));
        final JButton toggleBtn = new JButton();

        final boolean isInstalled = status.type() == StatusType.INSTALLED
                || status.type() == StatusType.UPDATE_AVAILABLE
                || status.type() == StatusType.LOAD_FAILED;

        int versionCompare = 0;
        boolean hasComparableInstalled = false;
        if (status.installedVersion().isPresent()) {
            try {
                versionCompare = PluginVersion.parse(targetRel.version())
                        .compareTo(PluginVersion.parse(status.installedVersion().get()));
                hasComparableInstalled = true;
            } catch (IllegalArgumentException ignored) {
                hasComparableInstalled = false;
            }
        }
        final boolean isRollback = hasComparableInstalled && versionCompare < 0;

        if (status.type() == StatusType.INCOMPATIBLE || compatibleReleases.isEmpty()) {
            installOrUpdateBtn.setText(i18n.text("market.action.install"));
            installOrUpdateBtn.setEnabled(false);
        } else if (!isInstalled || status.installedVersion().isEmpty()) {
            installOrUpdateBtn.setText(i18n.text("market.action.install"));
            installOrUpdateBtn.setEnabled(true);
        } else if (versionCompare > 0) {
            installOrUpdateBtn.setText(i18n.text("market.action.update"));
            installOrUpdateBtn.setEnabled(true);
        } else if (isRollback) {
            installOrUpdateBtn.setText(i18n.text("market.action.rollback"));
            installOrUpdateBtn.setEnabled(true);
        } else {
            installOrUpdateBtn.setText(i18n.text("market.state.installed"));
            installOrUpdateBtn.setEnabled(false);
        }
        if (installOrUpdateBtn.isEnabled()) {
            installOrUpdateBtn.setBackground(ShellThemeTokens.primaryActionBackground());
            installOrUpdateBtn.setForeground(ShellThemeTokens.primaryActionForeground());
        }

        if (isInstalled) {
            final boolean canUninstall = !CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id());
            uninstallBtn.setEnabled(canUninstall);
            uninstallBtn.setForeground(ShellThemeTokens.errorForeground());

            final CorePluginManagement.PluginInfo info = snapshot.installed().stream()
                    .filter(p -> p.id().equals(plugin.id()))
                    .findFirst()
                    .orElse(null);
            final boolean enabled = info == null || "ENABLED".equals(info.desiredState());
            toggleBtn.setText(enabled ? i18n.text("market.action.disable") : i18n.text("market.action.enable"));
            toggleBtn.setEnabled(true);
            toggleBtn.addActionListener(e -> host.toggleEnabled(plugin, !enabled));
        } else {
            uninstallBtn.setEnabled(false);
        }

        if (isRollback) {
            final String installedVersion = status.installedVersion().orElse("");
            installOrUpdateBtn.addActionListener(e -> host.startRollback(plugin, loc, installedVersion, targetRel));
        } else {
            installOrUpdateBtn.addActionListener(e -> host.startInstallOrUpdate(plugin, loc, targetRel));
        }
        uninstallBtn.addActionListener(e -> host.confirmAndUninstall(plugin, loc));

        if (pluginBusy) {
            installOrUpdateBtn.setEnabled(false);
            uninstallBtn.setEnabled(false);
            toggleBtn.setEnabled(false);
        }

        final JButton likeBtn = createLikeButton(plugin, counts);

        if (!compatibleReleases.isEmpty()) {
            final JComboBox<ReleaseOption> versionCombo =
                    createVersionSelector(plugin, status, compatibleReleases, targetRel, pluginBusy);
            actions.add(new JLabel(i18n.text("market.version.label")));
            actions.add(versionCombo);
            actions.add(installOrUpdateBtn);
        } else if (status.type() == StatusType.NOT_INSTALLED || status.type() == StatusType.UPDATE_AVAILABLE) {
            actions.add(installOrUpdateBtn);
        }
        if (isInstalled) {
            if (host.hasPluginSettings(plugin.id())) {
                final JButton settingsBtn = new JButton(i18n.text("market.action.settings"));
                settingsBtn.setName("market.action.settings");
                settingsBtn.setEnabled(!pluginBusy);
                settingsBtn.addActionListener(e -> host.openPluginSettings(plugin.id()));
                actions.add(settingsBtn);
            }
            actions.add(toggleBtn);
            actions.add(uninstallBtn);
        }
        titleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, titleRow.getPreferredSize().height));

        final JPanel metaRow = MarketDetailViewSupport.createWrapRowPanel(DETAIL_META_HGAP, DETAIL_META_VGAP);
        final JLabel trustBadge = MarketDetailViewSupport.createPill(
                plugin.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party"),
                plugin.isOfficial() ? ShellThemeTokens.officialBadge() : ShellThemeTokens.thirdPartyBadge());
        final JLabel versionBadge =
                MarketDetailViewSupport.createPill("v" + targetRel.version(), ShellThemeTokens.neutralBadge());
        final JLabel categoryBadge = MarketDetailViewSupport.createPill(
                MarketFilterSupport.localizeCategory(i18n, targetRel.category()), ShellThemeTokens.neutralBadge());
        final JLabel hotReloadBadge = MarketDetailViewSupport.createPill(
                targetRel.hotReload()
                        ? i18n.text("market.hot-reload.supported")
                        : i18n.text("market.hot-reload.restart-required"),
                targetRel.hotReload()
                        ? ShellThemeTokens.hotReloadSupportedBadge()
                        : ShellThemeTokens.hotReloadRestartBadge());
        final JLabel downloadsMetricLabel =
                new JLabel("\u2193 " + PluginMetricsClient.formatCompactCount(counts.downloads()));
        downloadsMetricLabel.setForeground(ShellThemeTokens.mutedForeground());
        downloadsMetricLabel.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 4));

        metaRow.add(trustBadge);
        metaRow.add(versionBadge);
        metaRow.add(categoryBadge);
        metaRow.add(hotReloadBadge);
        if (targetRel.requiresPython().isPresent()) {
            metaRow.add(MarketDetailViewSupport.createPill(
                    "Python " + targetRel.requiresPython().orElseThrow(), ShellThemeTokens.neutralBadge()));
        }
        metaRow.add(downloadsMetricLabel);
        metaRow.add(likeBtn);

        final JLabel summaryLabel =
                new JLabel("<html><body style='width: 340px;'>" + ShellHtml.escape(loc.summary()) + "</body></html>");
        summaryLabel.setForeground(ShellThemeTokens.mutedForeground());
        summaryLabel.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));

        for (final JComponent part : new JComponent[] {titleRow, actions, metaRow, summaryLabel}) {
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        headerCard.add(titleRow);
        if (actions.getComponentCount() > 0) {
            headerCard.add(Box.createVerticalStrut(6));
            headerCard.add(actions);
        }
        headerCard.add(Box.createVerticalStrut(6));
        headerCard.add(metaRow);
        headerCard.add(summaryLabel);
        return headerCard;
    }

    private JPanel buildMetadataStrip(
            final CatalogPlugin plugin, final PluginMarketStatus status, final CatalogRelease targetRel) {
        final JPanel metadataStrip = new JPanel(new GridBagLayout());
        metadataStrip.setBackground(ShellThemeTokens.cardSubtleBackground());
        metadataStrip.setOpaque(true);
        metadataStrip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(8, 14, 8, 14)));

        MarketDetailViewSupport.addMetadataPair(
                metadataStrip, 0, 0, i18n.text("plugins.details.author"), plugin.author());
        MarketDetailViewSupport.addMetadataPair(
                metadataStrip, 0, 2, i18n.text("plugins.details.license"), plugin.license());
        MarketDetailViewSupport.addMetadataPair(
                metadataStrip, 1, 0, i18n.text("plugins.details.tags"), String.join(", ", targetRel.tags()));
        MarketDetailViewSupport.addMetadataPair(
                metadataStrip, 1, 2, i18n.text("plugins.details.api"), targetRel.turboismApi());
        MarketDetailViewSupport.addFullWidthMetadataRow(
                metadataStrip,
                2,
                i18n.text("plugins.details.state"),
                ShellResultLocalizer.formatMarketStatus(i18n, status),
                MarketWindowSupport.statusForeground(status.type(), ShellThemeTokens.isDark()));
        return metadataStrip;
    }

    private JPanel buildReadmeSection(
            final JEditorPane readmePane,
            final MarketSnapshot snapshot,
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final CatalogRelease targetRel,
            final boolean pluginBusy,
            final long generation) {
        final JPanel readmeHeader = new JPanel(new BorderLayout(8, 0));
        readmeHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(8, 14, 6, 14)));
        final JLabel readmeTitle = new JLabel(i18n.text("plugins.details.readme"));
        readmeTitle.setFont(readmeTitle.getFont().deriveFont(Font.BOLD, 12f));
        final JButton openBrowserLink = new JButton(i18n.text("market.action.open-browser"));
        openBrowserLink.setBorderPainted(false);
        openBrowserLink.setContentAreaFilled(false);
        openBrowserLink.setFocusPainted(false);
        openBrowserLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        openBrowserLink.setForeground(ShellThemeTokens.linkForeground());
        openBrowserLink.addActionListener(e -> host.openUrl(MARKET_BASE_URL + plugin.slug()));
        readmeHeader.add(readmeTitle, BorderLayout.WEST);
        readmeHeader.add(openBrowserLink, BorderLayout.EAST);

        final String fallbackMarkdown = "# " + loc.name() + "\n\n" + loc.summary() + "\n\n> "
                + i18n.text("market.readme.unavailable") + "\n\n[" + i18n.text("market.action.open-browser") + "]("
                + MARKET_BASE_URL + plugin.slug() + ")";
        final ReadmeCacheKey readmeKey =
                new ReadmeCacheKey(plugin.id(), targetRel.version(), currentLocale.toLanguageTag());
        final String cachedReadme = readmeMarkdownCache.get(readmeKey);
        if (cachedReadme != null) {
            if (!readmeKey.equals(displayedReadmeKey)) {
                readmePane.setText(MarketWindowSupport.renderMarkdownHtml(readmePane, cachedReadme));
                readmePane.setCaretPosition(0);
                displayedReadmeKey = readmeKey;
            }
        } else if (pluginBusy) {
            if (!readmeKey.equals(displayedReadmeKey)) {
                displayedReadmeKey = null;
                readmePane.setText(MarketWindowSupport.renderMarkdownHtml(
                        readmePane, i18n.text("market.readme.operation-in-progress")));
                readmePane.setCaretPosition(0);
            }
        } else {
            displayedReadmeKey = null;
            readmePane.setText(MarketWindowSupport.renderMarkdownHtml(readmePane, i18n.text("market.readme.loading")));
            readmePane.setCaretPosition(0);
            final long catalogVersion = snapshot != null ? snapshot.catalog().catalogVersion() : 0L;
            final var readmeRequest = marketService
                    .loadReadme(catalogVersion, plugin, targetRel, currentLocale)
                    .toCompletableFuture();
            pendingReadme = readmeRequest;
            readmeRequest
                    .thenAccept(readme -> CoreDialogs.onEdt(() -> {
                        if (generation != detailGeneration) return;
                        if (readme.isPresent()) {
                            final String markdown = readme.get();
                            readmeMarkdownCache.put(readmeKey, markdown);
                            displayedReadmeKey = readmeKey;
                            readmePane.setText(MarketWindowSupport.renderMarkdownHtml(readmePane, markdown));
                            readmePane.setCaretPosition(0);
                        } else {
                            displayedReadmeKey = null;
                            readmePane.setText(MarketWindowSupport.renderMarkdownHtml(readmePane, fallbackMarkdown));
                            readmePane.setCaretPosition(0);
                        }
                    }))
                    .exceptionally(ignored -> {
                        CoreDialogs.onEdt(() -> {
                            if (generation != detailGeneration) return;
                            displayedReadmeKey = null;
                            readmePane.setText(MarketWindowSupport.renderMarkdownHtml(readmePane, fallbackMarkdown));
                            readmePane.setCaretPosition(0);
                        });
                        return null;
                    });
        }

        final JScrollPane readmeScroll = new JScrollPane(readmePane);
        readmeScroll.setBorder(BorderFactory.createEmptyBorder());
        final JPanel readmeSection = new JPanel(new BorderLayout());
        readmeSection.add(readmeHeader, BorderLayout.NORTH);
        readmeSection.add(readmeScroll, BorderLayout.CENTER);
        return readmeSection;
    }

    private JPanel buildChangelogSection(final JEditorPane changelogPane, final CatalogRelease targetRel) {
        final JPanel changelogHeader = new JPanel(new BorderLayout(8, 0));
        changelogHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(8, 14, 6, 14)));
        final JLabel changelogTitle = new JLabel(i18n.text("market.details.changelog") + " — v" + targetRel.version());
        changelogTitle.setFont(changelogTitle.getFont().deriveFont(Font.BOLD, 12f));
        changelogHeader.add(changelogTitle, BorderLayout.WEST);
        final String releaseUrl = targetRel.releaseUrl();
        if (MarketDetailViewSupport.isSafeHttpUrl(releaseUrl)) {
            final JButton openReleaseLink = new JButton(i18n.text("market.changelog.open-release"));
            openReleaseLink.setName("market.action.open-release");
            openReleaseLink.setBorderPainted(false);
            openReleaseLink.setContentAreaFilled(false);
            openReleaseLink.setFocusPainted(false);
            openReleaseLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            openReleaseLink.setForeground(ShellThemeTokens.linkForeground());
            openReleaseLink.addActionListener(e -> host.openUrl(releaseUrl));
            changelogHeader.add(openReleaseLink, BorderLayout.EAST);
        }

        final JScrollPane changelogScroll = new JScrollPane(changelogPane);
        changelogScroll.setBorder(BorderFactory.createEmptyBorder());
        final JPanel changelogSection = new JPanel(new BorderLayout());
        changelogSection.add(changelogHeader, BorderLayout.NORTH);
        changelogSection.add(changelogScroll, BorderLayout.CENTER);
        return changelogSection;
    }

    private void loadChangelogForDetail(
            final JEditorPane changelogPane,
            final MarketSnapshot snapshot,
            final long detailGen,
            final CatalogPlugin plugin,
            final CatalogRelease targetRel,
            final boolean pluginBusy) {
        if (changelogPane == null) {
            return;
        }
        final ReadmeCacheKey changelogKey =
                new ReadmeCacheKey(plugin.id(), targetRel.version(), currentLocale.toLanguageTag());
        final Optional<String> cached = changelogMarkdownCache.get(changelogKey);
        if (cached != null) {
            if (!changelogKey.equals(displayedChangelogKey)) {
                renderChangelogResult(changelogPane, targetRel, cached);
                displayedChangelogKey = changelogKey;
            }
            return;
        }
        if (pluginBusy) {
            if (!changelogKey.equals(displayedChangelogKey)) {
                displayedChangelogKey = null;
                changelogPane.setText(MarketWindowSupport.renderMarkdownHtml(
                        changelogPane, i18n.text("market.readme.operation-in-progress")));
                changelogPane.setCaretPosition(0);
            }
            return;
        }
        final long cg = ++changelogGeneration;
        if (pendingChangelog != null) {
            pendingChangelog.cancel(false);
        }
        displayedChangelogKey = null;
        changelogPane.setText(
                MarketWindowSupport.renderMarkdownHtml(changelogPane, i18n.text("market.changelog.loading")));
        changelogPane.setCaretPosition(0);
        final long catalogVersion = snapshot != null ? snapshot.catalog().catalogVersion() : 0L;
        final CompletableFuture<Optional<String>> request = marketService
                .loadChangelog(catalogVersion, plugin, targetRel, currentLocale)
                .toCompletableFuture();
        pendingChangelog = request;
        request.whenComplete((result, failure) -> CoreDialogs.onEdt(() -> {
            if (detailGen != detailGeneration || cg != changelogGeneration) {
                return;
            }
            final Optional<String> resolved = failure == null && result != null ? result : Optional.empty();
            if (failure == null) {
                changelogMarkdownCache.put(changelogKey, resolved);
            }
            displayedChangelogKey = changelogKey;
            renderChangelogResult(changelogPane, targetRel, resolved);
        }));
    }

    private void renderChangelogResult(
            final JEditorPane changelogPane, final CatalogRelease targetRel, final Optional<String> changelog) {
        if (changelog.isPresent() && !changelog.get().isBlank()) {
            changelogPane.setText(MarketWindowSupport.renderMarkdownHtml(changelogPane, changelog.get()));
            changelogPane.setCaretPosition(0);
            return;
        }
        final StringBuilder fallback = new StringBuilder("> ").append(i18n.text("market.changelog.unavailable"));
        final String releaseUrl = targetRel.releaseUrl();
        if (MarketDetailViewSupport.isSafeHttpUrl(releaseUrl)) {
            fallback.append("\n\n[")
                    .append(i18n.text("market.changelog.open-release"))
                    .append("](")
                    .append(releaseUrl)
                    .append(")");
        }
        changelogPane.setText(MarketWindowSupport.renderMarkdownHtml(changelogPane, fallback.toString()));
        changelogPane.setCaretPosition(0);
    }

    private CatalogRelease resolveSelectedRelease(final CatalogPlugin plugin, final PluginMarketStatus status) {
        final List<CatalogRelease> compatible = status.compatibleReleases();
        if (!compatible.isEmpty()) {
            final String preferredVersion = selectedVersionByPlugin.get(plugin.id());
            if (preferredVersion != null) {
                for (CatalogRelease release : compatible) {
                    if (preferredVersion.equals(release.version())) {
                        return release;
                    }
                }
            }
            return status.targetRelease().orElse(compatible.get(0));
        }
        return status.targetRelease().orElse(plugin.releases().get(0));
    }

    private JComboBox<ReleaseOption> createVersionSelector(
            final CatalogPlugin plugin,
            final PluginMarketStatus status,
            final List<CatalogRelease> compatibleReleases,
            final CatalogRelease selectedRelease,
            final boolean pluginBusy) {
        final String installedVer = status.installedVersion().orElse(null);
        final String latestVer = compatibleReleases.get(0).version();
        final ReleaseOption[] options = new ReleaseOption[compatibleReleases.size()];
        ReleaseOption selectedOption = null;
        for (int i = 0; i < compatibleReleases.size(); i++) {
            final CatalogRelease rel = compatibleReleases.get(i);
            final StringBuilder label = new StringBuilder("v").append(rel.version());
            if (rel.version().equals(installedVer)) {
                label.append(" (").append(i18n.text("market.state.installed")).append(")");
            } else if (rel.version().equals(latestVer)) {
                label.append(" (").append(i18n.text("market.version.latest")).append(")");
            }
            options[i] = new ReleaseOption(rel, label.toString());
            if (rel.version().equals(selectedRelease.version())) {
                selectedOption = options[i];
            }
        }
        final JComboBox<ReleaseOption> combo = new JComboBox<>(options);
        combo.setName("market.version.selector");
        if (selectedOption != null) {
            combo.setSelectedItem(selectedOption);
        }
        combo.setEnabled(compatibleReleases.size() > 1 && !pluginBusy);
        combo.addActionListener(ignored -> {
            final ReleaseOption picked = (ReleaseOption) combo.getSelectedItem();
            if (picked == null) {
                return;
            }
            final String version = picked.release().version();
            if (!Objects.equals(selectedVersionByPlugin.get(plugin.id()), version)) {
                selectedVersionByPlugin.put(plugin.id(), version);
                host.refreshSelectedDetailIfMatches(plugin.id());
            }
        });
        return combo;
    }

    private JButton createLikeButton(final CatalogPlugin plugin, final MetricCounts counts) {
        final boolean isLiked = metricsState.isLiked(plugin.id());
        final Color foreground =
                isLiked ? ShellThemeTokens.likeActiveBadge().foreground() : ShellThemeTokens.mutedForeground();

        final JButton button = new JButton(PluginMetricsClient.formatCompactCount(counts.likes()));
        button.setIcon(new MarketTableSupport.HeartIcon(LIKE_ICON_SIZE, isLiked));
        button.setIconTextGap(4);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 11f));
        button.setForeground(foreground);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setOpaque(false);
        button.setFocusable(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        button.setEnabled(!metricsState.isTogglingLike(plugin.id()));
        button.addActionListener(e -> metricsState.toggleLike(plugin));
        return button;
    }

    private record ReadmeCacheKey(String pluginId, String version, String localeTag) {}

    private record ReleaseOption(CatalogRelease release, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}

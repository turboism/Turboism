package dev.turboism.shell.market;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlan;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlanStep;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.BulkUpdatePreviewDialog;
import dev.turboism.shell.shared.PluginMarketReasonView;
import dev.turboism.shell.shared.PluginReadmeRenderer;
import dev.turboism.shell.shared.ShellThemeTokens;
import java.awt.Color;
import java.awt.Window;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JButton;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;

/** Shared UI helpers and confirmation dialogs for {@link PluginMarketWindow}. */
final class MarketWindowSupport {

    private static final String MARKET_BASE_URL = TurboismEndpoints.PLUGIN_MARKET_ITEM_PREFIX;

    private MarketWindowSupport() {}

    static JEditorPane createMarkdownPane(final String componentName, final Consumer<String> openUrl) {
        final JEditorPane pane = new JEditorPane("text/html", "");
        if (componentName != null) {
            pane.setName(componentName);
        }
        pane.setEditable(false);
        pane.setCaretPosition(0);
        pane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                final String target = event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
                if (target != null && !target.isBlank()) {
                    openUrl.accept(target);
                }
            }
        });
        return pane;
    }

    static String renderMarkdownHtml(final JEditorPane pane, final String markdown) {
        final Color fg = pane != null && pane.getForeground() != null
                ? pane.getForeground()
                : Objects.requireNonNullElse(UIManager.getColor("EditorPane.foreground"), Color.BLACK);
        final Color bg = pane != null && pane.getBackground() != null
                ? pane.getBackground()
                : Objects.requireNonNullElse(UIManager.getColor("EditorPane.background"), Color.WHITE);
        return PluginReadmeRenderer.render(markdown, fg, bg);
    }

    static boolean confirmPermissions(
            final Window owner,
            final PluginLocalization i18n,
            final Locale currentLocale,
            final CatalogPlugin plugin,
            final CatalogRelease release,
            final Consumer<String> openUrl) {
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final JEditorPane permissions = PluginMarketReasonView.permissions(
                i18n, loc.name(), plugin.isOfficial(), release, MARKET_BASE_URL + plugin.slug(), openUrl);
        final boolean thirdPartyWithPermissions =
                !plugin.isOfficial() && !release.permissions().isEmpty();
        return MarketConfirmationDialogs.confirmHtmlScrollDialog(
                owner, i18n, permissions, "market.permission.confirm.title", 320, thirdPartyWithPermissions);
    }

    static boolean confirmDependencyInstall(
            final Window owner,
            final PluginLocalization i18n,
            final Locale currentLocale,
            final CatalogPlugin targetPlugin,
            final InstallPlan plan,
            final Consumer<String> openUrl) {
        final CatalogPluginLocalized targetLoc = PluginMarketService.localizePlugin(targetPlugin, currentLocale);
        final InstallPlanStep targetStep = plan.steps().get(plan.steps().size() - 1);
        final List<PluginMarketReasonView.DependencyInstallItem> dependencies = plan.dependencySteps().stream()
                .map(step -> {
                    final CatalogPluginLocalized depLoc =
                            PluginMarketService.localizePlugin(step.plugin(), currentLocale);
                    return new PluginMarketReasonView.DependencyInstallItem(
                            depLoc.name(),
                            step.plugin().id(),
                            step.release().version(),
                            step.plugin().isOfficial());
                })
                .toList();
        final List<PluginMarketReasonView.BulkPermissionItem> permissionItems = plan.steps().stream()
                .filter(step -> !step.plugin().isOfficial())
                .map(step -> {
                    final CatalogPluginLocalized stepLoc =
                            PluginMarketService.localizePlugin(step.plugin(), currentLocale);
                    return new PluginMarketReasonView.BulkPermissionItem(
                            stepLoc.name(),
                            step.release().version(),
                            step.release(),
                            MARKET_BASE_URL + step.plugin().slug());
                })
                .toList();
        final JEditorPane view = PluginMarketReasonView.dependencyInstallConfirmation(
                i18n, targetLoc.name(), targetStep.release().version(), dependencies, permissionItems, openUrl);
        return MarketConfirmationDialogs.confirmHtmlScrollDialog(
                owner,
                i18n,
                view,
                "market.dependencies.confirm.title",
                permissionItems.isEmpty() ? 260 : 380,
                !permissionItems.isEmpty());
    }

    static Color statusForeground(final StatusType type, final boolean dark) {
        if (type == null) return ShellThemeTokens.mutedForeground(dark);
        return switch (type) {
            case INSTALLED -> ShellThemeTokens.successForeground(dark);
            case UPDATE_AVAILABLE -> ShellThemeTokens.linkForeground(dark);
            case INCOMPATIBLE, LOAD_FAILED -> ShellThemeTokens.errorForeground(dark);
            case NOT_INSTALLED -> ShellThemeTokens.mutedForeground(dark);
        };
    }

    static Optional<List<String>> selectBulkUpdatePluginIds(
            final Window owner,
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final long catalogVersion,
            final Locale currentLocale,
            final List<MarketOperationCoordinator.UpdateCandidate> candidates,
            final Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
                    bulkUpdatePreviewConfirmer,
            final Consumer<String> openUrl) {
        final List<BulkUpdatePreviewDialog.UpdateItem> previewItems = candidates.stream()
                .map(item -> new BulkUpdatePreviewDialog.UpdateItem(
                        item.plugin(),
                        item.localized().name(),
                        item.installedVersion(),
                        item.release(),
                        MARKET_BASE_URL + item.plugin().slug()))
                .toList();
        final Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
                confirmer = bulkUpdatePreviewConfirmer != null
                        ? bulkUpdatePreviewConfirmer
                        : items -> BulkUpdatePreviewDialog.show(
                                owner, i18n, marketService, catalogVersion, currentLocale, items, openUrl);
        return confirmer
                .apply(previewItems)
                .map(list -> list.stream().map(item -> item.plugin().id()).toList());
    }

    static void updateStatsLabel(
            final PluginLocalization i18n,
            final MarketSnapshot snapshot,
            final PluginMarketWindow.StatusFilter statusFilter,
            final JLabel pluginStatsLabel,
            final JButton clearFiltersBtn,
            final PluginMarketWindow.MarketTableModel tableModel,
            final JTable table,
            final boolean hasActiveFilters) {
        if (pluginStatsLabel == null || tableModel == null) {
            return;
        }
        final int marketTotal = tableModel.getRowCount();
        final int visibleCount = table != null ? table.getRowCount() : marketTotal;
        final int localInstalled = snapshot == null
                ? 0
                : (int) snapshot.installed().stream()
                        .filter(p -> !dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID.equals(p.id()))
                        .count();
        if (marketTotal == 0) {
            pluginStatsLabel.setText(" ");
        } else if (visibleCount == marketTotal) {
            pluginStatsLabel.setText(i18n.format("market.stats", marketTotal, localInstalled));
        } else {
            pluginStatsLabel.setText(i18n.format("market.stats.filtered", marketTotal, localInstalled, visibleCount));
        }
        if (clearFiltersBtn != null) {
            clearFiltersBtn.setVisible(hasActiveFilters);
        }
    }

    static MarketDetailPresenter.Host createDetailHost(
            final java.util.function.Predicate<String> isPluginBusy,
            final java.util.function.Predicate<String> hasPluginSettings,
            final Consumer<String> openPluginSettings,
            final Consumer<String> openUrl,
            final Runnable refreshCatalog,
            final Runnable recheckPythonEnvironment,
            final RollbackStarter startRollback,
            final InstallOrUpdateStarter startInstallOrUpdate,
            final java.util.function.BiConsumer<CatalogPlugin, CatalogPluginLocalized> confirmAndUninstall,
            final java.util.function.BiConsumer<CatalogPlugin, Boolean> toggleEnabled,
            final Consumer<String> refreshSelectedDetailIfMatches) {
        return new MarketDetailPresenter.Host() {
            @Override
            public boolean isPluginBusy(final String pluginId) {
                return isPluginBusy.test(pluginId);
            }

            @Override
            public boolean hasPluginSettings(final String pluginId) {
                return hasPluginSettings.test(pluginId);
            }

            @Override
            public void openPluginSettings(final String pluginId) {
                openPluginSettings.accept(pluginId);
            }

            @Override
            public void openUrl(final String url) {
                openUrl.accept(url);
            }

            @Override
            public void refreshCatalog() {
                refreshCatalog.run();
            }

            @Override
            public void recheckPythonEnvironment() {
                recheckPythonEnvironment.run();
            }

            @Override
            public void startRollback(
                    final CatalogPlugin plugin,
                    final CatalogPluginLocalized loc,
                    final String installedVersion,
                    final CatalogRelease targetRel) {
                startRollback.start(plugin, loc, installedVersion, targetRel);
            }

            @Override
            public void startInstallOrUpdate(
                    final CatalogPlugin plugin, final CatalogPluginLocalized loc, final CatalogRelease targetRel) {
                startInstallOrUpdate.start(plugin, loc, targetRel);
            }

            @Override
            public void confirmAndUninstall(final CatalogPlugin plugin, final CatalogPluginLocalized loc) {
                confirmAndUninstall.accept(plugin, loc);
            }

            @Override
            public void toggleEnabled(final CatalogPlugin plugin, final boolean nextEnabled) {
                toggleEnabled.accept(plugin, nextEnabled);
            }

            @Override
            public void refreshSelectedDetailIfMatches(final String pluginId) {
                refreshSelectedDetailIfMatches.accept(pluginId);
            }
        };
    }

    @FunctionalInterface
    interface RollbackStarter {
        void start(CatalogPlugin plugin, CatalogPluginLocalized loc, String installedVersion, CatalogRelease targetRel);
    }

    @FunctionalInterface
    interface InstallOrUpdateStarter {
        void start(CatalogPlugin plugin, CatalogPluginLocalized loc, CatalogRelease targetRel);
    }
}

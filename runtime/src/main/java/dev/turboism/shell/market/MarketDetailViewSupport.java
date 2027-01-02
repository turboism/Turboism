package dev.turboism.shell.market;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.PluginMarketReasonView;
import dev.turboism.shell.shared.ShellHtml;
import dev.turboism.shell.shared.ShellResultLocalizer;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.ui.panel.WrapFlowLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.Border;

/** Stateless Swing view builders for {@link MarketDetailPresenter}. */
final class MarketDetailViewSupport {

    private static final String MARKET_BASE_URL = TurboismEndpoints.PLUGIN_MARKET_ITEM_PREFIX;
    private static final int DETAIL_META_HGAP = 6;

    private MarketDetailViewSupport() {}

    static JComponent createDetailEmptyView(
            final PluginLocalization i18n,
            final MarketDetailPresenter.Host host,
            final MarketDetailPresenter.EmptyState state,
            final String catalogLoadErrorDetail) {
        if (state == MarketDetailPresenter.EmptyState.LOAD_FAILED) {
            final JPanel stack = new JPanel();
            stack.setOpaque(false);
            stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
            stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

            final JLabel title = new JLabel(i18n.text("market.status.error"), SwingConstants.CENTER);
            title.setName("market.detail.empty-state");
            title.setAlignmentX(Component.CENTER_ALIGNMENT);
            title.setFont(title.getFont().deriveFont(Font.BOLD, 13f));
            title.setForeground(ShellThemeTokens.errorForeground());
            stack.add(title);

            if (catalogLoadErrorDetail != null && !catalogLoadErrorDetail.isBlank()) {
                stack.add(Box.createVerticalStrut(6));
                final JLabel detail = new JLabel(
                        "<html><div style='text-align:center;width:320px;'>"
                                + ShellHtml.escape(catalogLoadErrorDetail)
                                + "</div></html>",
                        SwingConstants.CENTER);
                detail.setAlignmentX(Component.CENTER_ALIGNMENT);
                detail.setForeground(ShellThemeTokens.mutedForeground());
                stack.add(detail);
            }

            stack.add(Box.createVerticalStrut(12));
            final JButton retryBtn = new JButton(i18n.text("updates.install.retry"));
            retryBtn.setName("market.detail.retry");
            retryBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
            retryBtn.addActionListener(ignored -> host.refreshCatalog());
            stack.add(retryBtn);

            final JPanel centered = new JPanel(new GridBagLayout());
            centered.setOpaque(false);
            centered.add(stack, new GridBagConstraints());
            return centered;
        }
        final String key =
                switch (state) {
                    case LOADING -> "market.status.loading";
                    case NO_SELECTION -> "market.status.select-plugin";
                    case FILTER_EMPTY -> "market.status.empty";
                    case LOAD_FAILED -> "market.status.error";
                };
        final JLabel empty = new JLabel(i18n.text(key), SwingConstants.CENTER);
        empty.setName("market.detail.empty-state");
        empty.setForeground(ShellThemeTokens.mutedForeground());
        empty.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        return empty;
    }

    static JComponent createPermissionsSection(
            final PluginLocalization i18n,
            final MarketDetailPresenter.Host host,
            final Set<String> expandedOfficialPermissions,
            final CatalogPlugin plugin,
            final CatalogRelease targetRel) {
        final List<PluginCatalog.CatalogPermission> perms = targetRel.permissions();
        final JPanel section = new JPanel();
        section.setName("market.detail.permissions");
        section.setLayout(new BoxLayout(section, BoxLayout.Y_AXIS));
        section.setBackground(ShellThemeTokens.cardSubtleBackground());
        section.setOpaque(true);
        section.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(8, 14, 8, 14)));

        final JPanel header = createWrapRowPanel(DETAIL_META_HGAP, 2);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);

        final String titleText = perms.isEmpty()
                ? i18n.text("plugins.details.permissions")
                : i18n.format("market.permissions.count", perms.size());
        final JLabel title = new JLabel(titleText);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        header.add(title);

        if (perms.isEmpty()) {
            final JLabel noneLabel = new JLabel(i18n.text("market.permissions.none"));
            noneLabel.setName("market.detail.permissions.empty");
            noneLabel.setForeground(ShellThemeTokens.mutedForeground());
            header.add(noneLabel);
            section.add(header);
            return section;
        }

        long highCount = 0;
        long mediumCount = 0;
        for (PluginCatalog.CatalogPermission perm : perms) {
            final var risk = PluginMarketReasonView.classifyRisk(perm.id());
            if (risk == PluginMarketReasonView.PermissionRiskLevel.HIGH) {
                highCount++;
            } else if (risk == PluginMarketReasonView.PermissionRiskLevel.MEDIUM) {
                mediumCount++;
            }
        }
        if (highCount > 0) {
            final JLabel highPill = createPill(
                    i18n.text("market.permission.risk.high") + " · " + highCount, ShellThemeTokens.thirdPartyBadge());
            highPill.setName("market.detail.permissions.high-badge");
            header.add(highPill);
        }
        if (mediumCount > 0) {
            final JLabel mediumPill = createPill(
                    i18n.text("market.permission.risk.medium") + " · " + mediumCount,
                    ShellThemeTokens.hotReloadRestartBadge());
            mediumPill.setName("market.detail.permissions.medium-badge");
            header.add(mediumPill);
        }

        final boolean showList;
        if (plugin.isOfficial()) {
            final boolean expanded = expandedOfficialPermissions.contains(plugin.id());
            final JButton toggle = new JButton(i18n.format(
                    expanded ? "market.permissions.toggle.hide" : "market.permissions.toggle.show", perms.size()));
            toggle.setName("market.detail.permissions.toggle");
            toggle.setMargin(new Insets(0, 4, 0, 4));
            toggle.setBorderPainted(false);
            toggle.setContentAreaFilled(false);
            toggle.setFocusPainted(false);
            toggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            toggle.setForeground(ShellThemeTokens.linkForeground());
            toggle.addActionListener(ignored -> {
                if (expandedOfficialPermissions.contains(plugin.id())) {
                    expandedOfficialPermissions.remove(plugin.id());
                } else {
                    expandedOfficialPermissions.add(plugin.id());
                }
                host.refreshSelectedDetailIfMatches(plugin.id());
            });
            header.add(toggle);
            showList = expanded;
        } else {
            showList = true;
        }

        section.add(header);
        if (showList) {
            final JEditorPane listPane = PluginMarketReasonView.detailPermissions(
                    i18n, targetRel, MARKET_BASE_URL + plugin.slug(), host::openUrl, section.getBackground());
            listPane.setName("market.detail.permissions.list");
            final JScrollPane permScroll = new JScrollPane(listPane);
            permScroll.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
            permScroll.setOpaque(false);
            permScroll.getViewport().setOpaque(false);
            final int prefHeight = Math.min(120, Math.max(44, perms.size() * 26 + 14));
            permScroll.setPreferredSize(new Dimension(380, prefHeight));
            permScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 120));
            permScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
            section.add(permScroll);
        }
        return section;
    }

    static JPanel createPythonGuidanceBanner(
            final PluginLocalization i18n,
            final MarketDetailPresenter.Host host,
            final PluginReleaseCompatibility.CompatibilityDetail detail) {
        final JPanel banner = new JPanel();
        banner.setName("market.python.guidance.banner");
        banner.setLayout(new BoxLayout(banner, BoxLayout.Y_AXIS));
        banner.setOpaque(true);
        banner.setBackground(ShellThemeTokens.cardBackground());
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)));

        final JLabel title = new JLabel(i18n.text("market.python.guidance.title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        title.setForeground(ShellThemeTokens.warningForeground());
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JTextArea reason = createWrappingBannerText(
                ShellResultLocalizer.formatPythonGuidanceDetail(i18n, detail), UIManager.getColor("Label.foreground"));
        reason.setName("market.python.guidance.reason");

        final JTextArea paths =
                createWrappingBannerText(i18n.text("market.python.guidance.paths"), ShellThemeTokens.mutedForeground());
        paths.setName("market.python.guidance.paths");

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JButton guideButton = new JButton(i18n.text("market.action.python-guide"));
        guideButton.setName("market.action.python-guide");
        guideButton.addActionListener(ignored -> host.openUrl(TurboismEndpoints.DOCS_ORIGIN));

        final JButton recheckButton = new JButton(i18n.text("market.action.recheck-python"));
        recheckButton.setName("market.action.recheck-python");
        recheckButton.addActionListener(ignored -> host.recheckPythonEnvironment());

        actions.add(guideButton);
        actions.add(recheckButton);

        banner.add(title);
        banner.add(Box.createVerticalStrut(4));
        banner.add(reason);
        banner.add(Box.createVerticalStrut(4));
        banner.add(paths);
        banner.add(Box.createVerticalStrut(8));
        banner.add(actions);
        return banner;
    }

    static boolean isSafeHttpUrl(final String url) {
        return url != null && !url.isBlank() && (url.startsWith("https://") || url.startsWith("http://"));
    }

    static JPanel createWrapRowPanel(final int hgap, final int vgap) {
        final JPanel panel = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, hgap, vgap)) {
            @Override
            public Dimension getMaximumSize() {
                final Dimension preferred = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, preferred.height);
            }
        };
        panel.setOpaque(false);
        return panel;
    }

    static JLabel createPill(final String text, final ShellThemeTokens.BadgeColors colors) {
        final JLabel pill = new JLabel(text);
        pill.setOpaque(true);
        pill.setBackground(colors.background());
        pill.setForeground(colors.foreground());
        pill.setFont(pill.getFont().deriveFont(Font.BOLD, 11f));
        final Border line = BorderFactory.createLineBorder(colors.border(), 1);
        final Border pad = BorderFactory.createEmptyBorder(2, 7, 2, 7);
        pill.setBorder(BorderFactory.createCompoundBorder(line, pad));
        return pill;
    }

    static void addMetadataPair(
            final JPanel panel, final int row, final int colOffset, final String label, final String value) {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = row;
        gbc.gridx = colOffset;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(2, colOffset == 0 ? 0 : 16, 2, 8);
        final JLabel keyLabel = new JLabel(label);
        keyLabel.setForeground(ShellThemeTokens.mutedForeground());
        panel.add(keyLabel, gbc);

        gbc.gridx = colOffset + 1;
        gbc.weightx = 0.5;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(2, 0, 2, 0);
        final JLabel valLabel = new JLabel(value != null && !value.isBlank() ? value : "-");
        panel.add(valLabel, gbc);
    }

    static void addFullWidthMetadataRow(
            final JPanel panel, final int row, final String label, final String value, final Color valueColor) {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = row;
        gbc.gridx = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(4, 0, 0, 8);
        final JLabel keyLabel = new JLabel(label);
        keyLabel.setForeground(ShellThemeTokens.mutedForeground());
        panel.add(keyLabel, gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 0, 0, 0);
        final JLabel valLabel = new JLabel(value != null && !value.isBlank() ? value : "-");
        if (valueColor != null) {
            valLabel.setForeground(valueColor);
        }
        panel.add(valLabel, gbc);
    }

    static JTextArea createWrappingBannerText(final String text, final Color foreground) {
        final JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder());
        final Font labelFont = UIManager.getFont("Label.font");
        if (labelFont != null) {
            area.setFont(labelFont);
        }
        if (foreground != null) {
            area.setForeground(foreground);
        }
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        return area;
    }
}

package dev.turboism.shell;

import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Color;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;

/** Plain-text catalog reasons and structured, risk-tiered permission views with online README links. */
final class PluginMarketReasonView {

    /** Risk severity tier for a declared plugin permission, aligned with Plugin Directory capability scoring. */
    enum PermissionRiskLevel {
        HIGH,
        MEDIUM,
        STANDARD
    }

    private static final Set<String> HIGH_RISK_IDS = Set.of("turboism.process.run", "turboism.host.unsafe");
    private static final Set<String> MEDIUM_RISK_IDS =
            Set.of("turboism.file.read", "turboism.file.write", "turboism.network.fetch");

    private static final Map<String, String> EXACT_NAME_KEYS = Map.ofEntries(
            Map.entry("turboism.process.run", "market.permission.name.process-run"),
            Map.entry("turboism.host.unsafe", "market.permission.name.host-unsafe"),
            Map.entry("turboism.file.read", "market.permission.name.file-read"),
            Map.entry("turboism.file.write", "market.permission.name.file-write"),
            Map.entry("turboism.network.fetch", "market.permission.name.network-fetch"),
            Map.entry("turboism.cubism.model.read", "market.permission.name.cubism-model-read"),
            Map.entry("turboism.cubism.model.observe", "market.permission.name.cubism-model-read"),
            Map.entry("turboism.cubism.parameter.read", "market.permission.name.cubism-model-read"),
            Map.entry("turboism.cubism.selection.observe", "market.permission.name.cubism-model-read"),
            Map.entry("turboism.cubism.model.write", "market.permission.name.cubism-model-write"),
            Map.entry("turboism.cubism.model.intercept", "market.permission.name.cubism-model-write"),
            Map.entry("turboism.cubism.mesh.automesh.contribute", "market.permission.name.cubism-model-write"),
            Map.entry("turboism.cubism.edit", "market.permission.name.cubism-edit"),
            Map.entry("turboism.cubism.project.read", "market.permission.name.cubism-project-read"),
            Map.entry("turboism.cubism.recent-file.read", "market.permission.name.cubism-project-read"),
            Map.entry("turboism.cubism.backup.observe", "market.permission.name.cubism-project-read"),
            Map.entry("turboism.config.plugin.read", "market.permission.name.config-plugin"),
            Map.entry("turboism.config.plugin.write", "market.permission.name.config-plugin"),
            Map.entry("turboism.mcp.connection.read", "market.permission.name.mcp-connection"),
            Map.entry("turboism.mcp.connection.publish", "market.permission.name.mcp-connection"));

    private PluginMarketReasonView() {}

    /** Classifies a declared permission identifier into high, medium, or standard risk. */
    static PermissionRiskLevel classifyRisk(final String permissionId) {
        if (permissionId == null || permissionId.isBlank()) {
            return PermissionRiskLevel.STANDARD;
        }
        final String normalized = permissionId.trim().toLowerCase(Locale.ROOT);
        if (HIGH_RISK_IDS.contains(normalized)
                || normalized.startsWith("turboism.process.")
                || normalized.startsWith("turboism.host.")) {
            return PermissionRiskLevel.HIGH;
        }
        if (MEDIUM_RISK_IDS.contains(normalized)
                || normalized.startsWith("turboism.file.")
                || normalized.startsWith("turboism.network.")) {
            return PermissionRiskLevel.MEDIUM;
        }
        return PermissionRiskLevel.STANDARD;
    }

    /** Returns the localized risk badge label for the given tier. */
    static String riskLabel(final PluginLocalization i18n, final PermissionRiskLevel risk) {
        return switch (risk) {
            case HIGH -> i18n.text("market.permission.risk.high");
            case MEDIUM -> i18n.text("market.permission.risk.medium");
            case STANDARD -> i18n.text("market.permission.risk.standard");
        };
    }

    /** Returns a user-facing localized name for a permission ID, falling back to namespace or generic label. */
    static String localizePermissionName(final PluginLocalization i18n, final String permissionId) {
        if (permissionId == null || permissionId.isBlank()) {
            return i18n.text("market.permission.name.generic");
        }
        final String normalized = permissionId.trim().toLowerCase(Locale.ROOT);
        final String exactKey = EXACT_NAME_KEYS.get(normalized);
        if (exactKey != null) {
            return i18n.text(exactKey);
        }
        if (normalized.startsWith("turboism.process.")) {
            return i18n.text("market.permission.name.process-run");
        }
        if (normalized.startsWith("turboism.host.")) {
            return i18n.text("market.permission.name.host-unsafe");
        }
        if (normalized.startsWith("turboism.file.")) {
            return normalized.contains("write")
                    ? i18n.text("market.permission.name.file-write")
                    : i18n.text("market.permission.name.file-read");
        }
        if (normalized.startsWith("turboism.network.")) {
            return i18n.text("market.permission.name.network-fetch");
        }
        if (normalized.startsWith("turboism.ui.")) {
            return i18n.text("market.permission.name.ui-contribute");
        }
        if (normalized.startsWith("turboism.config.")) {
            return i18n.text("market.permission.name.config-plugin");
        }
        if (normalized.startsWith("turboism.mcp.")) {
            return i18n.text("market.permission.name.mcp-connection");
        }
        if (normalized.startsWith("turboism.action.") || normalized.startsWith("turboism.event.")) {
            return i18n.text("market.permission.name.action-event");
        }
        if (normalized.startsWith("turboism.cubism.")) {
            return normalized.contains("write") || normalized.contains("edit")
                    ? i18n.text("market.permission.name.cubism-model-write")
                    : i18n.text("market.permission.name.cubism-model-read");
        }
        return i18n.text("market.permission.name.generic");
    }

    /** Returns a localized scope name for {@code application} or {@code user}, falling back to raw scope text. */
    static String localizeScope(final PluginLocalization i18n, final String scope) {
        if (scope == null || scope.isBlank()) {
            return "";
        }
        final String normalized = scope.trim().toLowerCase(Locale.ROOT);
        if ("application".equals(normalized)) {
            return i18n.text("market.permission.scope.application");
        }
        if ("user".equals(normalized)) {
            return i18n.text("market.permission.scope.user");
        }
        return scope;
    }

    /** Returns permissions sorted from highest risk to lowest while preserving relative order within each tier. */
    static List<CatalogPermission> sortByRisk(final List<CatalogPermission> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return List.of();
        }
        return permissions.stream()
                .sorted(Comparator.comparingInt(p -> classifyRisk(p.id()).ordinal()))
                .toList();
    }

    /** Builds a concise risk-tiered text summary of declared permissions for inline confirmation banners. */
    static String formatPermissionSummary(final PluginLocalization i18n, final List<CatalogPermission> permissions) {
        if (permissions == null || permissions.isEmpty()) {
            return i18n.text("market.permissions.none");
        }
        final StringBuilder summary = new StringBuilder();
        for (CatalogPermission permission : sortByRisk(permissions)) {
            if (summary.length() > 0) {
                summary.append(" · ");
            }
            final PermissionRiskLevel risk = classifyRisk(permission.id());
            summary.append('[')
                    .append(riskLabel(i18n, risk))
                    .append("] ")
                    .append(localizePermissionName(i18n, permission.id()));
        }
        return summary.toString();
    }

    /** Renders the permission confirmation view including plugin identity, trust source, and target version. */
    static JEditorPane permissions(
            final PluginLocalization i18n,
            final String pluginName,
            final boolean official,
            final CatalogRelease release,
            final String readmeUrl,
            final Consumer<String> openUrl) {
        final String safeName = pluginName == null ? "" : pluginName;
        return dynamicHtmlPane(
                dark -> {
                    final StringBuilder body = new StringBuilder();
                    final ShellThemeTokens.BadgeColors trustColors =
                            official ? ShellThemeTokens.officialBadge(dark) : ShellThemeTokens.thirdPartyBadge(dark);
                    final ShellThemeTokens.BadgeColors versionColors = ShellThemeTokens.neutralBadge(dark);
                    final String trustText = official ? i18n.text("market.official") : i18n.text("market.third-party");
                    body.append("<p style='margin-top:0;margin-bottom:6px;'>");
                    if (!safeName.isBlank()) {
                        body.append("<b>").append(escape(safeName)).append("</b> ");
                    }
                    body.append("<span style='background-color:")
                            .append(ShellThemeTokens.toHex(trustColors.background()))
                            .append(";color:")
                            .append(ShellThemeTokens.toHex(trustColors.foreground()))
                            .append(";font-weight:bold;'>&nbsp;")
                            .append(escape(trustText))
                            .append("&nbsp;</span> ");
                    body.append("<span style='background-color:")
                            .append(ShellThemeTokens.toHex(versionColors.background()))
                            .append(";color:")
                            .append(ShellThemeTokens.toHex(versionColors.foreground()))
                            .append(";'>&nbsp;v")
                            .append(escape(release.version()))
                            .append("&nbsp;</span></p>");
                    if (release.permissions() == null || release.permissions().isEmpty()) {
                        body.append("<p>")
                                .append(escape(i18n.text("market.permissions.none")))
                                .append("</p>");
                    } else {
                        final String introKey = official
                                ? "market.permission.confirm.message.official"
                                : "market.permission.confirm.message";
                        body.append("<p>").append(escape(i18n.text(introKey))).append("</p>");
                        appendPermissionList(body, i18n, release.permissions(), readmeUrl, dark, true);
                    }
                    return body.toString();
                },
                Set.of(readmeUrl),
                openUrl,
                UIManager.getColor("Panel.background"));
    }

    /** Renders a compact structured permission list for the Plugin Market detail pane prior to installation. */
    static JEditorPane detailPermissions(
            final PluginLocalization i18n,
            final CatalogRelease release,
            final String readmeUrl,
            final Consumer<String> openUrl,
            final Color background) {
        return dynamicHtmlPane(
                dark -> {
                    final StringBuilder body = new StringBuilder();
                    appendPermissionList(body, i18n, release.permissions(), readmeUrl, dark, false);
                    return body.toString();
                },
                Set.of(readmeUrl),
                openUrl,
                background);
    }

    /** One third-party plugin release whose permissions require confirmation in a bulk update. */
    record BulkPermissionItem(String pluginName, String version, CatalogRelease release, String readmeUrl) {}

    /** One plugin step shown in a merged dependency installation confirmation dialog. */
    record DependencyInstallItem(
            String pluginName,
            String version,
            boolean official,
            boolean dependency,
            CatalogRelease release,
            String readmeUrl) {}

    /** Builds a combined scrollable permission summary for all third-party updates in a bulk batch. */
    static JEditorPane bulkPermissions(
            final PluginLocalization i18n, final List<BulkPermissionItem> items, final Consumer<String> openUrl) {
        final Set<String> allowedUrls = new HashSet<>();
        for (BulkPermissionItem item : items) {
            allowedUrls.add(item.readmeUrl());
        }
        return dynamicHtmlPane(
                dark -> {
                    final StringBuilder body = new StringBuilder("<p>")
                            .append(escape(i18n.text("market.bulk.permissions.message")))
                            .append("</p>");
                    for (BulkPermissionItem item : items) {
                        body.append("<h3>")
                                .append(escape(item.pluginName()))
                                .append(" (v")
                                .append(escape(item.version()))
                                .append(")</h3>");
                        appendPermissionList(body, i18n, item.release().permissions(), item.readmeUrl(), dark, true);
                    }
                    return body.toString();
                },
                allowedUrls,
                openUrl,
                UIManager.getColor("Panel.background"));
    }

    /**
     * Builds a combined scrollable confirmation view listing required dependencies that will be
     * installed alongside a target plugin, plus declared permissions for non-official plugins (or
     * all plugins when {@code includeAllPermissions} is {@code true}).
     */
    static JEditorPane dependencyInstallConfirm(
            final PluginLocalization i18n,
            final String targetName,
            final String targetVersion,
            final List<DependencyInstallItem> items,
            final boolean includeAllPermissions,
            final Consumer<String> openUrl) {
        final Set<String> allowedUrls = new HashSet<>();
        for (DependencyInstallItem item : items) {
            allowedUrls.add(item.readmeUrl());
        }
        return dynamicHtmlPane(
                dark -> {
                    final StringBuilder body = new StringBuilder("<p>")
                            .append(escape(i18n.format("market.deps.confirm.message", targetName, targetVersion)))
                            .append("</p>");
                    body.append("<p><b>")
                            .append(escape(i18n.text("market.deps.confirm.list-title")))
                            .append("</b></p><ol style='margin-top:4px;margin-bottom:8px;padding-left:20px;'>");
                    for (DependencyInstallItem item : items) {
                        body.append("<li><b>")
                                .append(escape(item.pluginName()))
                                .append("</b> (v")
                                .append(escape(item.version()))
                                .append(") — ")
                                .append(escape(i18n.text(
                                        item.dependency()
                                                ? "market.deps.confirm.role.dependency"
                                                : "market.deps.confirm.role.target")))
                                .append(" · ")
                                .append(escape(i18n.text(item.official() ? "market.official" : "market.third-party")))
                                .append("</li>");
                    }
                    body.append("</ol>");
                    final List<DependencyInstallItem> permissionItems = items.stream()
                            .filter(item -> (includeAllPermissions || !item.official())
                                    && !item.release().permissions().isEmpty())
                            .toList();
                    if (!permissionItems.isEmpty()) {
                        body.append("<p><b>")
                                .append(escape(i18n.text("market.deps.confirm.permissions-title")))
                                .append("</b></p>");
                        for (DependencyInstallItem item : permissionItems) {
                            body.append("<h3>")
                                    .append(escape(item.pluginName()))
                                    .append(" (v")
                                    .append(escape(item.version()))
                                    .append(")</h3>");
                            appendPermissionList(
                                    body, i18n, item.release().permissions(), item.readmeUrl(), dark, true);
                        }
                    }
                    return body.toString();
                },
                allowedUrls,
                openUrl,
                UIManager.getColor("Panel.background"));
    }

    static JEditorPane truncationNotice(
            final PluginLocalization i18n, final String readmeUrl, final Consumer<String> openUrl) {
        return dynamicHtmlPane(
                ignored -> onlineLink(i18n, readmeUrl),
                Set.of(readmeUrl),
                openUrl,
                UIManager.getColor("Panel.background"));
    }

    private static void appendPermissionList(
            final StringBuilder body,
            final PluginLocalization i18n,
            final List<CatalogPermission> permissions,
            final String readmeUrl,
            final boolean dark,
            final boolean includeEmptyPlaceholder) {
        body.append("<ul style='margin-top:4px;margin-bottom:4px;padding-left:18px;'>");
        if (permissions == null || permissions.isEmpty()) {
            if (includeEmptyPlaceholder) {
                body.append("<li>").append(escape(i18n.text("common.none"))).append("</li>");
            }
            body.append("</ul>");
            return;
        }
        final String mutedHex = ShellThemeTokens.toHex(ShellThemeTokens.mutedForeground(dark));
        for (CatalogPermission permission : sortByRisk(permissions)) {
            final PermissionRiskLevel risk = classifyRisk(permission.id());
            final ShellThemeTokens.BadgeColors badge = riskBadgeColors(risk, dark);
            final String localizedName = localizePermissionName(i18n, permission.id());
            final String localizedScope = localizeScope(i18n, permission.scope());
            body.append("<li style='margin-bottom:4px;'>")
                    .append("<span style='background-color:")
                    .append(ShellThemeTokens.toHex(badge.background()))
                    .append(";color:")
                    .append(ShellThemeTokens.toHex(badge.foreground()))
                    .append(";font-weight:bold;'>&nbsp;")
                    .append(escape(riskLabel(i18n, risk)))
                    .append("&nbsp;</span> ")
                    .append("<b>")
                    .append(escape(localizedName))
                    .append("</b>");
            if (!localizedScope.isBlank()) {
                body.append(" (").append(escape(localizedScope)).append(")");
            }
            body.append(" <span style='color:")
                    .append(mutedHex)
                    .append(";'><code>")
                    .append(escape(permission.id()))
                    .append("</code></span>");
            if (!permission.reason().isBlank()) {
                body.append(": ").append(escape(permission.reason()));
            }
            if (permission.reasonTruncated()) {
                body.append(" ").append(onlineLink(i18n, readmeUrl));
            }
            body.append("</li>");
        }
        body.append("</ul>");
    }

    private static ShellThemeTokens.BadgeColors riskBadgeColors(final PermissionRiskLevel risk, final boolean dark) {
        return switch (risk) {
            case HIGH -> ShellThemeTokens.thirdPartyBadge(dark);
            case MEDIUM -> ShellThemeTokens.hotReloadRestartBadge(dark);
            case STANDARD -> ShellThemeTokens.neutralBadge(dark);
        };
    }

    private static String onlineLink(final PluginLocalization i18n, final String readmeUrl) {
        return "<a href=\"" + escape(readmeUrl) + "\">" + escape(i18n.text("market.reason.truncated")) + "</a>";
    }

    private static JEditorPane dynamicHtmlPane(
            final Function<Boolean, String> bodySupplier,
            final Set<String> allowedUrls,
            final Consumer<String> openUrl,
            final Color initialBackground) {
        final JEditorPane pane = new JEditorPane("text/html", "");
        pane.setEditable(false);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        pane.setFont(new JLabel().getFont());
        if (initialBackground != null) {
            pane.setBackground(initialBackground);
        }
        final Runnable render = () -> {
            final boolean dark = ShellThemeTokens.isDark(pane.getBackground());
            final String htmlBody = bodySupplier.apply(dark);
            pane.setText(PluginReadmeRenderer.render("", pane.getForeground(), pane.getBackground())
                    .replace("<body>", "<body>" + htmlBody));
            pane.setCaretPosition(0);
        };
        pane.addPropertyChangeListener("foreground", ignored -> render.run());
        pane.addPropertyChangeListener("background", ignored -> render.run());
        render.run();
        pane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED
                    && event.getURL() != null
                    && allowedUrls.contains(event.getURL().toExternalForm())) {
                openUrl.accept(event.getURL().toExternalForm());
            }
        });
        return pane;
    }

    private static String escape(final String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("\n", "<br>");
    }
}

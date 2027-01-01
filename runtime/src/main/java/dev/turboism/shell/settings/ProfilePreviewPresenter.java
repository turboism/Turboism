package dev.turboism.shell.settings;

import dev.turboism.config.ProfileBundle;
import dev.turboism.config.ProfileBundleService;
import dev.turboism.config.RuntimeConfigKeys;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.shell.shared.ShellThemeTokens;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

/** Builds the profile-import conflict preview dialog and formats localized diff summaries. */
final class ProfilePreviewPresenter {

    private static final String PREVIEW_NO_CHANGES_KEY = "settings.profile.preview.no-changes";
    private static final String PREVIEW_SECTION_SETTINGS_KEY = "settings.profile.preview.section.settings";
    private static final String PREVIEW_SECTION_KEYBINDINGS_KEY = "settings.profile.preview.section.keybindings";
    private static final String PREVIEW_SECTION_PLUGINS_KEY = "settings.profile.preview.section.plugins";
    private static final String PREVIEW_SECTION_PLUGIN_FILES_KEY = "settings.profile.preview.section.plugin-files";
    private static final String PREVIEW_SECTION_SKIPPED_PLUGIN_ITEMS_KEY =
            "settings.profile.preview.section.skipped-plugin-items";
    private static final String PREVIEW_SECTION_MISSING_KEY = "settings.profile.preview.section.missing-plugins";
    private static final String PREVIEW_SKIPPED_REASON_UNDECLARED_KEY =
            "settings.profile.preview.skipped-reason.undeclared-file";
    private static final String PREVIEW_SKIPPED_REASON_NON_PORTABLE_KEY =
            "settings.profile.preview.skipped-reason.non-portable-key";
    private static final String PREVIEW_SKIPPED_REASON_SENSITIVE_KEY =
            "settings.profile.preview.skipped-reason.sensitive-key";
    private static final String PREVIEW_SKIPPED_REASON_MALFORMED_KEY =
            "settings.profile.preview.skipped-reason.malformed-file";
    private static final String PREVIEW_STATE_ENABLED_KEY = "settings.profile.preview.state.enabled";
    private static final String PREVIEW_STATE_DISABLED_KEY = "settings.profile.preview.state.disabled";
    private static final String PREVIEW_UNSET_KEY = "settings.profile.preview.value.unset";
    private static final String PREVIEW_REDACTED_KEY = "settings.profile.preview.value.redacted";
    private static final String PREVIEW_FILE_ADD_KEY = "settings.profile.preview.file.add";
    private static final String PREVIEW_FILE_UPDATE_KEY = "settings.profile.preview.file.update";
    private static final int MAX_PREVIEW_TEXT_LENGTH = 120;
    private static final int PREVIEW_WIDTH = 640;
    private static final int PREVIEW_HEIGHT = 480;
    private static final String KEYBINDING_SCOPE_NATIVE_KEY = "keybindings.scope.native";
    private static final String KEYBINDING_DISABLED_KEY = "keybindings.disabled";
    private static final String BOUND_VALUE_PREFIX = "BOUND:";
    private static final String DISABLED_VALUE = "DISABLED";

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final KeybindingService keybindings;
    private final Map<String, String> settingKeyLabels;

    ProfilePreviewPresenter(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Map<String, String> settingKeyLabels) {
        this.i18n = i18n;
        this.plugins = plugins;
        this.keybindings = keybindings;
        this.settingKeyLabels = settingKeyLabels;
    }

    JDialog createPreviewDialog(
            final Window owner,
            final ProfileBundle.ImportPreview preview,
            final ProfileTransferController.PreviewDecision[] decision) {
        final JDialog dialog =
                TurboismWindowFactory.dialog(owner, text(ProfileTransferController.PREVIEW_TITLE_KEY), true);
        dialog.setLayout(new BorderLayout(0, 8));
        dialog.setSize(PREVIEW_WIDTH, PREVIEW_HEIGHT);
        dialog.setMinimumSize(new Dimension(520, 360));
        dialog.setResizable(true);

        final JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        if (preview.restartRequired()) {
            final ShellThemeTokens.BadgeColors restartColors = ShellThemeTokens.hotReloadRestartBadge();
            final JPanel banner = new JPanel(new BorderLayout());
            banner.setBackground(restartColors.background());
            banner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(restartColors.border()),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            final JLabel notice = new JLabel("<html><body style='width: 500px'>"
                    + TurboismCardPageView.escapeHtml(text(ProfileTransferController.PREVIEW_RESTART_NOTICE_KEY))
                    + "</body></html>");
            notice.setForeground(restartColors.foreground());
            notice.setFont(notice.getFont().deriveFont(Font.BOLD));
            banner.add(notice, BorderLayout.CENTER);
            content.add(banner, BorderLayout.NORTH);
        }

        final JTextArea summary = new JTextArea(formatPreviewSummary(preview));
        summary.setEditable(false);
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);
        summary.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        summary.setCaretPosition(0);
        final JScrollPane scroll = new JScrollPane(summary);
        scroll.setPreferredSize(new Dimension(PREVIEW_WIDTH - 40, PREVIEW_HEIGHT - 160));
        content.add(scroll, BorderLayout.CENTER);

        if (!preview.missingPlugins().isEmpty()) {
            final JPanel missingRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            final JButton marketButton = new JButton(text(ProfileTransferController.PREVIEW_OPEN_MARKET_KEY));
            marketButton.addActionListener(ignored -> {
                decision[0] = ProfileTransferController.PreviewDecision.OPEN_PLUGIN_MARKET;
                dialog.setVisible(false);
            });
            missingRow.add(marketButton);
            content.add(missingRow, BorderLayout.SOUTH);
        }

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        final JButton cancelButton = new JButton(text(ProfileTransferController.PREVIEW_CANCEL_KEY));
        cancelButton.addActionListener(ignored -> {
            decision[0] = ProfileTransferController.PreviewDecision.CANCEL;
            dialog.setVisible(false);
        });
        final JButton applyButton = new JButton(text(ProfileTransferController.PREVIEW_APPLY_KEY));
        applyButton.setEnabled(preview.hasChanges());
        applyButton.addActionListener(ignored -> {
            decision[0] = ProfileTransferController.PreviewDecision.APPLY;
            dialog.setVisible(false);
        });
        footer.add(cancelButton);
        footer.add(applyButton);

        dialog.add(content, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(preview.hasChanges() ? applyButton : cancelButton);
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    String formatPreviewSummary(final ProfileBundle.ImportPreview preview) {
        final StringBuilder out = new StringBuilder();
        if (!preview.hasChanges()
                && preview.missingPlugins().isEmpty()
                && preview.skippedPluginEntries().isEmpty()) {
            out.append(text(PREVIEW_NO_CHANGES_KEY));
            return out.toString();
        }
        if (!preview.settingChanges().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_SETTINGS_KEY) + " ("
                            + preview.settingChanges().size() + ")");
            for (ProfileBundle.SettingDiff diff : preview.settingChanges()) {
                out.append("  • ")
                        .append(sanitizePreviewText(localizeSettingKey(diff.key())))
                        .append(": ")
                        .append(displayValue(diff.currentValue()))
                        .append(" → ")
                        .append(displayValue(diff.incomingValue()))
                        .append('\n');
            }
            out.append('\n');
        }
        if (!preview.keybindingChanges().isEmpty()) {
            final KeybindingLabelResolver keybindingResolver = new KeybindingLabelResolver(preview);
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_KEYBINDINGS_KEY) + " ("
                            + preview.keybindingChanges().size() + ")");
            for (ProfileBundle.KeybindingDiff diff : preview.keybindingChanges()) {
                out.append("  • ")
                        .append(sanitizePreviewText(keybindingResolver.resolve(diff.key())))
                        .append(": ")
                        .append(displayKeybindingValue(diff.currentValue()))
                        .append(" → ")
                        .append(displayKeybindingValue(diff.incomingValue()))
                        .append('\n');
            }
            out.append('\n');
        }
        if (!preview.pluginStateChanges().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_PLUGINS_KEY) + " ("
                            + preview.pluginStateChanges().size() + ")");
            for (ProfileBundle.PluginStateDiff diff : preview.pluginStateChanges()) {
                out.append("  • ")
                        .append(sanitizePreviewText(diff.displayName()))
                        .append(" (")
                        .append(sanitizePreviewText(diff.pluginId()))
                        .append("): ")
                        .append(stateLabel(diff.currentEnabled()))
                        .append(" → ")
                        .append(stateLabel(diff.incomingEnabled()))
                        .append('\n');
            }
            out.append('\n');
        }
        if (!preview.pluginFileChanges().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_PLUGIN_FILES_KEY) + " ("
                            + preview.pluginFileChanges().size() + ")");
            for (ProfileBundle.PluginFileDiff diff : preview.pluginFileChanges()) {
                final String actionLabel = diff.action() == ProfileBundle.PluginFileAction.ADD
                        ? text(PREVIEW_FILE_ADD_KEY)
                        : text(PREVIEW_FILE_UPDATE_KEY);
                out.append("  • [")
                        .append(actionLabel)
                        .append("] ")
                        .append(sanitizePreviewText(diff.relativePath()))
                        .append('\n');
                for (ProfileBundle.PluginFileKeyDiff keyDiff : diff.keyChanges()) {
                    out.append("      - ")
                            .append(sanitizePreviewText(keyDiff.key()))
                            .append(": ")
                            .append(displayPluginKeyValue(keyDiff.key(), keyDiff.currentValue()))
                            .append(" → ")
                            .append(displayPluginKeyValue(keyDiff.key(), keyDiff.incomingValue()))
                            .append('\n');
                }
            }
            out.append('\n');
        }
        if (!preview.skippedPluginEntries().isEmpty()) {
            appendHeading(
                    out,
                    resolveLocalizedOrFallback(
                                    PREVIEW_SECTION_SKIPPED_PLUGIN_ITEMS_KEY, "Skipped Non-Portable / Sensitive Items")
                            + " ("
                            + preview.skippedPluginEntries().size()
                            + ")");
            for (ProfileBundle.SkippedPluginEntry skipped : preview.skippedPluginEntries()) {
                out.append("  • ").append(sanitizePreviewText(skipped.relativePath()));
                if (!skipped.key().isEmpty()) {
                    out.append(" [").append(sanitizePreviewText(skipped.key())).append(']');
                }
                out.append(" (").append(localizeSkippedReason(skipped.reason())).append(")\n");
            }
            out.append('\n');
        }
        if (!preview.missingPlugins().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_MISSING_KEY) + " ("
                            + preview.missingPlugins().size() + ")");
            for (String pluginId : preview.missingPlugins()) {
                out.append("  • ").append(sanitizePreviewText(pluginId)).append('\n');
            }
        }
        return out.toString().trim();
    }

    String localizeSettingKey(final String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return "";
        }
        final String directI18nKey = settingKeyLabels.get(rawKey);
        if (directI18nKey != null) {
            return resolveLocalizedOrFallback(directI18nKey, rawKey);
        }
        final String optimizationKey = rawKey.startsWith(RuntimeConfigKeys.LAUNCHER + ".")
                ? rawKey.substring(RuntimeConfigKeys.LAUNCHER.length() + 1)
                : rawKey;
        final Optional<Optimization> optimization = OptimizationCatalog.byKey(optimizationKey);
        if (optimization.isPresent() && !optimization.orElseThrow().labelKey().isBlank()) {
            return resolveLocalizedOrFallback(optimization.orElseThrow().labelKey(), rawKey);
        }
        return rawKey;
    }

    static String sanitizePreviewText(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        final StringBuilder escaped = new StringBuilder(Math.min(raw.length(), MAX_PREVIEW_TEXT_LENGTH + 8));
        for (int i = 0; i < raw.length(); i++) {
            final char ch = raw.charAt(i);
            if (ch == '\r') {
                escaped.append("\\r");
            } else if (ch == '\n') {
                escaped.append("\\n");
            } else if (ch == '\t') {
                escaped.append("\\t");
            } else if (Character.isISOControl(ch)) {
                escaped.append('?');
            } else {
                escaped.append(ch);
            }
            if (escaped.length() > MAX_PREVIEW_TEXT_LENGTH) {
                escaped.setLength(MAX_PREVIEW_TEXT_LENGTH);
                escaped.append('…');
                break;
            }
        }
        return escaped.toString();
    }

    private String stateLabel(final boolean enabled) {
        return text(enabled ? PREVIEW_STATE_ENABLED_KEY : PREVIEW_STATE_DISABLED_KEY);
    }

    private String displayValue(final String value) {
        return value == null || value.isBlank() ? text(PREVIEW_UNSET_KEY) : sanitizePreviewText(value);
    }

    private String displayPluginKeyValue(final String key, final String value) {
        if (value == null || value.isBlank()) {
            return text(PREVIEW_UNSET_KEY);
        }
        if (ProfileBundleService.isSecretKeyName(key)) {
            return resolveLocalizedOrFallback(PREVIEW_REDACTED_KEY, "[redacted]");
        }
        return sanitizePreviewText(value);
    }

    private String localizeSkippedReason(final String reason) {
        return switch (reason) {
            case ProfileBundle.SkippedPluginEntry.REASON_UNDECLARED_FILE ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_UNDECLARED_KEY, "undeclared non-portable file");
            case ProfileBundle.SkippedPluginEntry.REASON_NON_PORTABLE_KEY ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_NON_PORTABLE_KEY, "non-portable setting");
            case ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_SENSITIVE_KEY, "sensitive or high-risk setting");
            case ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_MALFORMED_KEY, "unreadable configuration file");
            default -> sanitizePreviewText(reason);
        };
    }

    private String displayKeybindingValue(final String value) {
        if (value == null || value.isBlank()) {
            return text(PREVIEW_UNSET_KEY);
        }
        if (DISABLED_VALUE.equals(value)) {
            return resolveLocalizedOrFallback(KEYBINDING_DISABLED_KEY, value);
        }
        if (value.startsWith(BOUND_VALUE_PREFIX) && value.length() > BOUND_VALUE_PREFIX.length()) {
            return sanitizePreviewText(value.substring(BOUND_VALUE_PREFIX.length()));
        }
        return sanitizePreviewText(value);
    }

    private String resolveLocalizedOrFallback(final String i18nKey, final String fallback) {
        final String localized = text(i18nKey);
        return localized == null || localized.isBlank() || localized.equals(i18nKey) ? fallback : localized;
    }

    private final class KeybindingLabelResolver {
        private final Map<String, KeybindingService.Row> rowsById = new HashMap<>();
        private final Map<String, KeybindingService.Row> pluginRowsByPair = new HashMap<>();
        private final Map<String, String> pluginNamesById = new HashMap<>();
        private final Map<String, String> customLabelsById = new HashMap<>();

        private KeybindingLabelResolver(final ProfileBundle.ImportPreview preview) {
            for (KeybindingService.Row row : keybindings.snapshot()) {
                rowsById.put(row.id(), row);
                if (row.scope() == KeybindingService.Scope.PLUGIN
                        && !row.pluginId().isBlank()
                        && !row.actionId().isBlank()) {
                    pluginRowsByPair.put(row.pluginId() + "/" + row.actionId(), row);
                }
            }
            for (CorePluginManagement.PluginInfo info : plugins.plugins()) {
                if (!info.id().isBlank() && !info.name().isBlank()) {
                    pluginNamesById.put(info.id(), info.name());
                }
            }
            for (ProfileBundle.CustomNativeEntry custom :
                    preview.bundle().keybindings().customs()) {
                if (!custom.id().isBlank() && !custom.label().isBlank()) {
                    customLabelsById.put(custom.id(), custom.label());
                }
            }
        }

        private String resolve(final String rawKey) {
            if (rawKey == null || rawKey.isBlank()) {
                return "";
            }
            if (rawKey.startsWith("plugin:")) {
                final String target = rawKey.substring("plugin:".length());
                final KeybindingService.Row row = pluginRowsByPair.get(target);
                if (row != null && !row.label().isBlank()) {
                    return row.owner().isBlank() ? row.label() : row.owner() + " / " + row.label();
                }
                final int slash = target.indexOf('/');
                if (slash > 0 && slash < target.length() - 1) {
                    final String pluginId = target.substring(0, slash);
                    final String actionId = target.substring(slash + 1);
                    final String pluginName = pluginNamesById.get(pluginId);
                    if (pluginName != null) {
                        return pluginName + " / " + actionId;
                    }
                }
                return rawKey;
            }
            if (rawKey.startsWith("native:") || rawKey.startsWith("nativeKey:")) {
                final String rowId = rawKey.substring(rawKey.indexOf(':') + 1);
                final KeybindingService.Row row = rowsById.get(rowId);
                if (row != null && !row.label().isBlank()) {
                    final String scopeLabel = resolveLocalizedOrFallback(KEYBINDING_SCOPE_NATIVE_KEY, "Native");
                    return scopeLabel + " / " + row.label();
                }
                return rawKey;
            }
            if (rawKey.startsWith("custom:")) {
                final String customId = rawKey.substring("custom:".length());
                final KeybindingService.Row row = rowsById.get(customId);
                final String label =
                        row != null && !row.label().isBlank() ? row.label() : customLabelsById.get(customId);
                if (label != null && !label.isBlank()) {
                    final String scopeLabel = resolveLocalizedOrFallback(KEYBINDING_SCOPE_NATIVE_KEY, "Native");
                    return scopeLabel + " / " + label;
                }
                return rawKey;
            }
            return rawKey;
        }
    }

    private static void appendHeading(final StringBuilder out, final String heading) {
        out.append(heading).append('\n');
    }

    private String text(final String key) {
        return i18n.text(key);
    }
}

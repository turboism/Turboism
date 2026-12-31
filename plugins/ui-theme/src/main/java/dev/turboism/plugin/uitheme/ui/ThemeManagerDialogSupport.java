package dev.turboism.plugin.uitheme.ui;

import dev.turboism.plugin.uitheme.service.ThemeManagerView.ThemeItem;
import dev.turboism.plugin.uitheme.service.ThemeManagerView.ThemeKind;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiHostColorMode;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ListCellRenderer;
import javax.swing.SwingConstants;
import javax.swing.border.Border;

/**
 * Shared Swing styling, palette, list renderer, and desktop/URL helpers for {@link ThemeManagerDialog}.
 */
final class ThemeManagerDialogSupport {

    static final String HTML_DISABLE = "html.disable";

    private ThemeManagerDialogSupport() {}

    static Optional<URI> parseHttpUri(final String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        final String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return Optional.empty();
        }
        try {
            final URI uri = URI.create(value);
            final String scheme = uri.getScheme();
            if (scheme == null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null
                    || uri.getHost().isBlank()) {
                return Optional.empty();
            }
            return Optional.of(uri);
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    static boolean defaultOpenUrl(final URI uri) {
        if (!Desktop.isDesktopSupported()) {
            return false;
        }
        final Desktop desktop = Desktop.getDesktop();
        if (!desktop.isSupported(Desktop.Action.BROWSE)) {
            return false;
        }
        try {
            desktop.browse(uri);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    static boolean defaultCopyToClipboard(final String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            return true;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    static String badgeText(final PluginLocalization localization, final ThemeKind kind) {
        return switch (kind) {
            case NATIVE -> localization.text("theme.badge.preset");
            case BUILTIN -> localization.text("theme.badge.builtin");
            case CUSTOM -> localization.text("theme.badge.custom");
        };
    }

    static void addMetaRow(
            final JPanel table,
            final Palette palette,
            final int rowIndex,
            final String labelText,
            final JComponent valueComponent,
            final boolean lastRow) {
        final int bottomBorder = lastRow ? 0 : 1;

        final JPanel keyCell = new JPanel(new BorderLayout());
        keyCell.setBackground(palette.tableKeyBg);
        keyCell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, bottomBorder, 1, palette.outlineVariant),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        keyCell.setPreferredSize(new Dimension(115, 28));
        final JLabel keyLabel = plainLabel(labelText);
        keyLabel.setForeground(palette.onSurfaceVariant);
        keyLabel.setFont(keyLabel.getFont().deriveFont(Font.BOLD, 11.5f));
        keyCell.add(keyLabel, BorderLayout.NORTH);

        final JPanel valueCell = new JPanel(new BorderLayout());
        valueCell.setBackground(palette.surfaceContainerLow);
        valueCell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, bottomBorder, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
        if (valueComponent instanceof JLabel label) {
            label.setForeground(palette.onSurface);
            label.setFont(label.getFont().deriveFont(12f));
        }
        valueCell.add(valueComponent, BorderLayout.CENTER);

        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = rowIndex;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        table.add(keyCell, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        table.add(valueCell, gbc);
    }

    static JButton createPrimaryButton(final Palette palette, final String text) {
        final JButton button = new JButton(text);
        button.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setBackground(palette.primaryContainer);
        button.setForeground(palette.onPrimaryButton);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 12f));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.primaryContainer, 1),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
        return button;
    }

    static JButton createSecondaryButton(final Palette palette, final String text) {
        final JButton button = new JButton(text);
        button.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setBackground(palette.surfaceContainerHigh);
        button.setForeground(palette.onSurface);
        button.setFont(button.getFont().deriveFont(Font.PLAIN, 12f));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.outlineVariant, 1),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        return button;
    }

    static JButton createDangerButton(final Palette palette, final String text) {
        final JButton button = createSecondaryButton(palette, text);
        updateDangerButtonStyle(palette, button, false);
        return button;
    }

    static void updateDangerButtonStyle(final Palette palette, final JButton button, final boolean enabled) {
        if (enabled) {
            button.setForeground(palette.dangerText);
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.dangerBorder, 1),
                    BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        } else {
            button.setForeground(palette.disabledText);
            button.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.outlineVariant, 1),
                    BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        }
    }

    static JButton createIconButton(final Palette palette, final String text, final String accessibleLabel) {
        final JButton button = new JButton(text);
        button.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        button.setToolTipText(accessibleLabel);
        button.getAccessibleContext().setAccessibleName(accessibleLabel);
        button.setFocusPainted(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setForeground(palette.onSurfaceVariant);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 13f));
        button.setMargin(new Insets(0, 4, 0, 4));
        return button;
    }

    static JLabel plainLabel(final String text) {
        final JLabel label = new JLabel(text);
        label.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        return label;
    }

    static JTextArea readOnlyTextArea(final String text, final Color foreground) {
        final JTextArea area = new JTextArea(text);
        area.putClientProperty(HTML_DISABLE, Boolean.TRUE);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setFocusable(false);
        area.setForeground(foreground);
        area.setFont(new JLabel().getFont().deriveFont(12f));
        area.setBorder(BorderFactory.createEmptyBorder());
        return area;
    }

    static JPanel buildNoticePanel(final PluginLocalization localization, final Palette palette) {
        final JPanel noticePanel = new JPanel(new BorderLayout(8, 0));
        noticePanel.setOpaque(false);
        final JTextArea noticeArea = readOnlyTextArea(localization.text("theme.notice"), palette.onSurfaceVariant);
        noticeArea.setFont(noticeArea.getFont().deriveFont(11.5f));
        noticePanel.add(noticeArea, BorderLayout.CENTER);
        return noticePanel;
    }

    static JPanel buildStatusBanner(
            final JLabel statusIconLabel, final JTextArea statusMessageArea, final JButton dismissBannerButton) {
        final JPanel banner = new JPanel(new BorderLayout(8, 0));
        banner.setOpaque(true);

        statusIconLabel.setFont(statusIconLabel.getFont().deriveFont(Font.BOLD, 12f));
        statusIconLabel.setVerticalAlignment(SwingConstants.TOP);

        statusMessageArea.setFont(statusMessageArea.getFont().deriveFont(Font.PLAIN, 12f));

        final JPanel dismissWrapper = new JPanel(new BorderLayout());
        dismissWrapper.setOpaque(false);
        dismissWrapper.add(dismissBannerButton, BorderLayout.NORTH);

        banner.add(statusIconLabel, BorderLayout.WEST);
        banner.add(statusMessageArea, BorderLayout.CENTER);
        banner.add(dismissWrapper, BorderLayout.EAST);
        return banner;
    }

    static JPanel buildLeftPane(
            final PluginLocalization localization,
            final Palette palette,
            final JButton reloadButton,
            final JList<ThemeItem> themeList) {
        final JPanel leftPane = new JPanel(new BorderLayout());
        leftPane.setPreferredSize(new Dimension(270, 340));
        leftPane.setBackground(palette.surfaceContainerLow);
        leftPane.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, palette.outlineVariant));

        final JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBackground(palette.surfaceContainerLow);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(8, 12, 8, 10)));
        final JLabel title = plainLabel(localization.text("theme.manager.listTitle"));
        title.setForeground(palette.onSurface);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12.5f));
        header.add(title, BorderLayout.WEST);
        header.add(reloadButton, BorderLayout.EAST);
        leftPane.add(header, BorderLayout.NORTH);

        final JScrollPane scrollPane = new JScrollPane(themeList);
        scrollPane.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        scrollPane.getViewport().setBackground(palette.surfaceContainerLow);
        scrollPane.setBackground(palette.surfaceContainerLow);
        leftPane.add(scrollPane, BorderLayout.CENTER);
        return leftPane;
    }

    static JPanel buildFooterBar(
            final Palette palette,
            final JButton openDirButton,
            final JLabel busyStatusLabel,
            final JButton closeButton,
            final JButton applyButton) {
        final JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(palette.surfaceContainerLow);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, palette.outlineVariant),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));

        footer.add(openDirButton, BorderLayout.WEST);
        footer.add(busyStatusLabel, BorderLayout.CENTER);

        final JPanel rightButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightButtons.setOpaque(false);
        rightButtons.add(closeButton);
        rightButtons.add(applyButton);
        footer.add(rightButtons, BorderLayout.EAST);
        return footer;
    }

    static final class ThemeCellRenderer implements ListCellRenderer<ThemeItem> {
        private final PluginLocalization localization;
        private final Palette palette;
        private final JPanel panel = new JPanel(new BorderLayout(8, 0));
        private final JLabel nameLabel = plainLabel("");
        private final JPanel rightBadges = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        private final JLabel activeLabel;
        private final JLabel kindLabel = plainLabel("");
        private final Border selectedBorder;
        private final Border normalBorder = BorderFactory.createEmptyBorder(4, 10, 4, 8);

        ThemeCellRenderer(final PluginLocalization localization, final Palette palette) {
            this.localization = localization;
            this.palette = palette;
            this.activeLabel = plainLabel(localization.text("theme.badge.active"));
            this.selectedBorder = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 3, 0, 0, palette.primaryContainer),
                    BorderFactory.createEmptyBorder(4, 7, 4, 8));
            panel.setOpaque(true);
            rightBadges.setOpaque(false);
            activeLabel.setOpaque(true);
            activeLabel.setBackground(palette.infoBannerBg);
            activeLabel.setForeground(palette.primaryText);
            activeLabel.setFont(activeLabel.getFont().deriveFont(Font.BOLD, 10f));
            activeLabel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(palette.infoBannerBorder, 1),
                    BorderFactory.createEmptyBorder(1, 5, 1, 5)));
            activeLabel.setVisible(false);
            kindLabel.setFont(kindLabel.getFont().deriveFont(Font.PLAIN, 10.5f));
            rightBadges.add(activeLabel);
            rightBadges.add(kindLabel);
            panel.add(nameLabel, BorderLayout.CENTER);
            panel.add(rightBadges, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends ThemeItem> list,
                final ThemeItem value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            if (value == null) {
                nameLabel.setText("");
                kindLabel.setText("");
                activeLabel.setVisible(false);
                panel.setBackground(palette.surfaceContainerLow);
                panel.setBorder(normalBorder);
                return panel;
            }
            nameLabel.setText(value.name());
            activeLabel.setVisible(value.active());
            kindLabel.setText(badgeText(localization, value.kind()));
            if (isSelected) {
                panel.setBackground(palette.selectionBg);
                panel.setBorder(selectedBorder);
                nameLabel.setForeground(palette.onSurface);
                nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 12f));
                kindLabel.setForeground(palette.primaryText);
            } else {
                panel.setBackground(palette.surfaceContainerLow);
                panel.setBorder(normalBorder);
                nameLabel.setForeground(palette.onSurfaceVariant);
                nameLabel.setFont(nameLabel.getFont().deriveFont(Font.PLAIN, 12f));
                kindLabel.setForeground(palette.outline);
            }
            return panel;
        }
    }

    static final class Palette {
        final Color surfaceContainerLow;
        final Color surfaceContainer;
        final Color surfaceContainerHigh;
        final Color tableKeyBg;
        final Color outlineVariant;
        final Color outline;
        final Color onSurface;
        final Color onSurfaceVariant;
        final Color disabledText;
        final Color primaryContainer;
        final Color primaryText;
        final Color onPrimaryButton;
        final Color selectionBg;
        final Color dangerText;
        final Color dangerBorder;
        final Color infoBannerBg;
        final Color infoBannerBorder;
        final Color infoAccent;
        final Color warningBannerBg;
        final Color warningBannerBorder;
        final Color warningAccent;
        final Color errorBannerBg;
        final Color errorBannerBorder;
        final Color errorAccent;

        Palette(
                final Color surfaceContainerLow,
                final Color surfaceContainer,
                final Color surfaceContainerHigh,
                final Color tableKeyBg,
                final Color outlineVariant,
                final Color outline,
                final Color onSurface,
                final Color onSurfaceVariant,
                final Color disabledText,
                final Color primaryContainer,
                final Color primaryText,
                final Color onPrimaryButton,
                final Color selectionBg,
                final Color dangerText,
                final Color dangerBorder,
                final Color infoBannerBg,
                final Color infoBannerBorder,
                final Color infoAccent,
                final Color warningBannerBg,
                final Color warningBannerBorder,
                final Color warningAccent,
                final Color errorBannerBg,
                final Color errorBannerBorder,
                final Color errorAccent) {
            this.surfaceContainerLow = surfaceContainerLow;
            this.surfaceContainer = surfaceContainer;
            this.surfaceContainerHigh = surfaceContainerHigh;
            this.tableKeyBg = tableKeyBg;
            this.outlineVariant = outlineVariant;
            this.outline = outline;
            this.onSurface = onSurface;
            this.onSurfaceVariant = onSurfaceVariant;
            this.disabledText = disabledText;
            this.primaryContainer = primaryContainer;
            this.primaryText = primaryText;
            this.onPrimaryButton = onPrimaryButton;
            this.selectionBg = selectionBg;
            this.dangerText = dangerText;
            this.dangerBorder = dangerBorder;
            this.infoBannerBg = infoBannerBg;
            this.infoBannerBorder = infoBannerBorder;
            this.infoAccent = infoAccent;
            this.warningBannerBg = warningBannerBg;
            this.warningBannerBorder = warningBannerBorder;
            this.warningAccent = warningAccent;
            this.errorBannerBg = errorBannerBg;
            this.errorBannerBorder = errorBannerBorder;
            this.errorAccent = errorAccent;
        }

        static Palette forMode(final UiHostColorMode mode) {
            if (mode == UiHostColorMode.LIGHT) {
                return new Palette(
                        new Color(0xF5F6F8),
                        new Color(0xFFFFFF),
                        new Color(0xEBEEF3),
                        new Color(0xF0F2F6),
                        new Color(0xD0D5DD),
                        new Color(0x667085),
                        new Color(0x181B22),
                        new Color(0x475467),
                        new Color(0x98A2B3),
                        new Color(0x2563EB),
                        new Color(0x1D4ED8),
                        new Color(0xFFFFFF),
                        new Color(0xDBEAFE),
                        new Color(0xB91C1C),
                        new Color(0xDC2626),
                        new Color(0xEFF6FF),
                        new Color(0x3B82F6),
                        new Color(0x2563EB),
                        new Color(0xFFFBEB),
                        new Color(0xD97706),
                        new Color(0xB45309),
                        new Color(0xFEF2F2),
                        new Color(0xEF4444),
                        new Color(0xDC2626));
            }
            return new Palette(
                    new Color(0x1A1B1E),
                    new Color(0x1F1F23),
                    new Color(0x292A2D),
                    new Color(0x222327),
                    new Color(0x424654),
                    new Color(0x8C90A0),
                    new Color(0xE3E2E6),
                    new Color(0xC2C6D6),
                    new Color(0x6E7282),
                    new Color(0x598CFF),
                    new Color(0xB1C5FF),
                    new Color(0xFFFFFF),
                    new Color(0x273452),
                    new Color(0xFFB3AF),
                    new Color(0xB84A4A),
                    new Color(0x1D2940),
                    new Color(0x598CFF),
                    new Color(0xB1C5FF),
                    new Color(0x332415),
                    new Color(0xA66114),
                    new Color(0xFFB77D),
                    new Color(0x3B1B1F),
                    new Color(0xC94C4C),
                    new Color(0xFFB4AB));
        }
    }
}

package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.Rectangle;
import java.util.Locale;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicTabbedPaneUI;

/** Package-private theme styling, banner, and formatting utilities for {@link WebDavBackupWindow}. */
final class WebDavBackupTheme {

    enum BannerKind {
        NONE,
        INFO,
        SUCCESS,
        ERROR
    }

    private WebDavBackupTheme() {}

    static JPanel createBannerPanel(final JLabel icon, final JTextArea text) {
        final JPanel banner = new JPanel(new BorderLayout(8, 0)) {
            @Override
            public Dimension getPreferredSize() {
                final int parentWidth = getParent() != null ? getParent().getWidth() : 0;
                final int width = getWidth() > 0 ? getWidth() : parentWidth;
                if (width > 40) {
                    final Insets insets = getInsets();
                    final int iconWidth = icon.getPreferredSize().width;
                    final int textWidth = Math.max(120, width - insets.left - insets.right - iconWidth - 8);
                    text.setSize(new Dimension(textWidth, Short.MAX_VALUE));
                }
                return super.getPreferredSize();
            }

            @Override
            public Dimension getMaximumSize() {
                final Dimension pref = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, pref.height);
            }
        };
        banner.setOpaque(true);
        banner.setVisible(false);
        banner.add(icon, BorderLayout.WEST);
        banner.add(text, BorderLayout.CENTER);
        return banner;
    }

    static void configureBannerComponents(
            final JPanel banner,
            final String name,
            final JLabel icon,
            final JTextArea text,
            final WebDavBackupWindow.ThemePalette palette) {
        banner.setName(name);
        banner.setOpaque(true);
        banner.setVisible(false);

        icon.setVerticalAlignment(SwingConstants.TOP);
        icon.setFont(icon.getFont().deriveFont(Font.BOLD, 13f));

        text.setEditable(false);
        text.setFocusable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setForeground(palette.textPrimary());
        text.setBorder(BorderFactory.createEmptyBorder());
        text.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    static void applyBannerStyle(
            final JPanel banner,
            final JLabel icon,
            final JTextArea text,
            final BannerKind kind,
            final WebDavBackupWindow.ThemePalette palette) {
        final TurboismThemeTokens.BannerColors colors;
        final String iconText;
        switch (kind) {
            case ERROR -> {
                colors = palette.errorBanner();
                iconText = "!";
            }
            case SUCCESS -> {
                colors = palette.successBanner();
                iconText = "\u2713";
            }
            case INFO -> {
                colors = palette.infoBanner();
                iconText = "\u2026";
            }
            default -> {
                return;
            }
        }
        banner.setBackground(colors.background());
        banner.setBorder(bannerBorder(colors.border()));
        icon.setText(iconText);
        icon.setForeground(colors.foreground());
        text.setForeground(colors.foreground());
    }

    static void updateBannerText(final JPanel banner, final JTextArea text, final String message) {
        text.setText(message);
        banner.setVisible(true);
        banner.revalidate();
        banner.repaint();
        if (banner.getParent() != null) {
            banner.getParent().revalidate();
            banner.getParent().repaint();
        }
    }

    static String formatSize(final long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    static Border bannerBorder(final Color borderColor) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor, 1), BorderFactory.createEmptyBorder(8, 10, 8, 10));
    }

    static JSeparator horizontalDivider(final WebDavBackupWindow.ThemePalette palette) {
        final JSeparator separator = new JSeparator(SwingConstants.HORIZONTAL);
        separator.setForeground(palette.border());
        separator.setBackground(palette.border());
        separator.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        return separator;
    }

    static void styleTextField(final JTextField field, final WebDavBackupWindow.ThemePalette palette) {
        field.setBackground(palette.inputBackground());
        field.setForeground(palette.textPrimary());
        field.setCaretColor(palette.textPrimary());
        field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        field.setPreferredSize(new Dimension(240, 28));
    }

    static void styleCheckBox(final JCheckBox box, final WebDavBackupWindow.ThemePalette palette) {
        box.setBackground(palette.leftBackground());
        box.setForeground(palette.textPrimary());
        box.setOpaque(false);
        box.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    static void styleSecondaryButton(final JButton button, final WebDavBackupWindow.ThemePalette palette) {
        button.setBackground(palette.secondaryButtonBackground());
        button.setForeground(palette.secondaryButtonForeground());
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(4, 12, 4, 12)));
    }

    static void stylePrimaryButton(final JButton button, final WebDavBackupWindow.ThemePalette palette) {
        button.setBackground(palette.primaryButtonBackground());
        button.setForeground(palette.primaryButtonForeground());
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        button.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
    }

    static BasicTabbedPaneUI createTabbedPaneUi(final Supplier<WebDavBackupWindow.ThemePalette> paletteSupplier) {
        return new BasicTabbedPaneUI() {
            @Override
            protected void installDefaults() {
                super.installDefaults();
                tabInsets = new Insets(6, 8, 6, 8);
                selectedTabPadInsets = new Insets(0, 0, 0, 0);
                tabAreaInsets = new Insets(0, 0, 0, 0);
                contentBorderInsets = new Insets(1, 0, 0, 0);
            }

            @Override
            protected void paintTabBackground(
                    final Graphics g,
                    final int tabPlacement,
                    final int tabIndex,
                    final int x,
                    final int y,
                    final int w,
                    final int h,
                    final boolean isSelected) {
                final WebDavBackupWindow.ThemePalette palette = paletteSupplier.get();
                g.setColor(isSelected ? palette.inputBackground() : palette.rightBackground());
                g.fillRect(x, y, w, h);
                if (isSelected) {
                    g.setColor(palette.primaryButtonBackground());
                    g.fillRect(x, y + h - 2, w, 2);
                }
            }

            @Override
            protected void paintTabBorder(
                    final Graphics g,
                    final int tabPlacement,
                    final int tabIndex,
                    final int x,
                    final int y,
                    final int w,
                    final int h,
                    final boolean isSelected) {
                if (isSelected) {
                    final WebDavBackupWindow.ThemePalette palette = paletteSupplier.get();
                    g.setColor(palette.border());
                    g.drawLine(x, y, x + w - 1, y);
                    g.drawLine(x, y, x, y + h - 1);
                    g.drawLine(x + w - 1, y, x + w - 1, y + h - 1);
                }
            }

            @Override
            protected void paintContentBorder(final Graphics g, final int tabPlacement, final int selectedIndex) {
                final WebDavBackupWindow.ThemePalette palette = paletteSupplier.get();
                final int tabAreaHeight = calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight);
                g.setColor(palette.border());
                g.drawLine(0, tabAreaHeight, tabPane.getWidth() - 1, tabAreaHeight);
            }

            @Override
            protected void paintFocusIndicator(
                    final Graphics g,
                    final int tabPlacement,
                    final Rectangle[] rects,
                    final int tabIndex,
                    final Rectangle iconRect,
                    final Rectangle textRect,
                    final boolean isSelected) {
                // Keep tab headers clean without Metal dotted focus box.
            }
        };
    }
}

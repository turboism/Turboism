package dev.turboism.shell;

import java.awt.Color;
import java.awt.Rectangle;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;

/**
 * Shared event-driven search matching, viewport scrolling, and component highlighting utilities
 * used by both {@link SettingsWindows} and {@link PluginSettingsWindow}.
 */
final class SettingsSearchSupport {

    static final String HIGHLIGHT_PROPERTY = PluginSettingsWindow.SEARCH_HIGHLIGHT_PROPERTY;
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private SettingsSearchSupport() {}

    static String normalizeQuery(final String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    static boolean containsIgnoreCase(final String value, final String normalizedQuery) {
        return value != null
                && !value.isBlank()
                && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    static String stripHtml(final String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        final String withoutTags = HTML_TAG_PATTERN.matcher(text).replaceAll(" ");
        return withoutTags
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .trim();
    }

    static JComponent firstScrollTarget(final List<JComponent> components) {
        if (components == null || components.isEmpty()) {
            return null;
        }
        for (JComponent component : components) {
            if (SearchHighlightState.isHighlightable(component)) {
                return component;
            }
        }
        return components.get(0);
    }

    static void scrollSettingIntoView(final JComponent target) {
        if (target == null) {
            return;
        }
        final Runnable scroll = () -> {
            if (target.isShowing() || target.getWidth() > 0 || target.getHeight() > 0) {
                target.scrollRectToVisible(
                        new Rectangle(0, 0, Math.max(1, target.getWidth()), Math.max(1, target.getHeight())));
            }
        };
        scroll.run();
        SwingUtilities.invokeLater(scroll);
    }

    private record OriginalStyle(boolean opaque, Color background, Border border, boolean borderPainted) {}

    /** Tracks and restores original component styling for search match highlights. */
    static final class SearchHighlightState {
        private final Map<JComponent, OriginalStyle> originals = new IdentityHashMap<>();

        void highlight(final List<JComponent> components) {
            if (components == null || components.isEmpty()) {
                return;
            }
            for (JComponent component : components) {
                if (!isHighlightable(component) || originals.containsKey(component)) {
                    continue;
                }
                final boolean originalBorderPainted =
                        component instanceof AbstractButton button && button.isBorderPainted();
                originals.put(
                        component,
                        new OriginalStyle(
                                component.isOpaque(),
                                component.getBackground(),
                                component.getBorder(),
                                originalBorderPainted));
                final ShellThemeTokens.BadgeColors badge =
                        ShellThemeTokens.segmentActiveBadge(ShellThemeTokens.isDark(component));
                component.setOpaque(true);
                component.setBackground(badge.background());
                final Border highlightLine = BorderFactory.createLineBorder(badge.border(), 1);
                final Border originalBorder = component.getBorder();
                component.setBorder(
                        originalBorder != null
                                ? BorderFactory.createCompoundBorder(highlightLine, originalBorder)
                                : BorderFactory.createCompoundBorder(
                                        highlightLine, BorderFactory.createEmptyBorder(1, 4, 1, 4)));
                if (component instanceof AbstractButton button) {
                    button.setBorderPainted(true);
                }
                component.putClientProperty(HIGHLIGHT_PROPERTY, Boolean.TRUE);
                component.repaint();
            }
        }

        void clear() {
            if (originals.isEmpty()) {
                return;
            }
            for (Map.Entry<JComponent, OriginalStyle> entry : originals.entrySet()) {
                final JComponent component = entry.getKey();
                final OriginalStyle style = entry.getValue();
                component.setOpaque(style.opaque());
                component.setBackground(style.background());
                component.setBorder(style.border());
                if (component instanceof AbstractButton button) {
                    button.setBorderPainted(style.borderPainted());
                }
                component.putClientProperty(HIGHLIGHT_PROPERTY, null);
                component.repaint();
            }
            originals.clear();
        }

        static boolean isHighlightable(final JComponent component) {
            if (component == null) {
                return false;
            }
            if (component instanceof JLabel label) {
                final String text = label.getText();
                return (text != null && !text.isEmpty()) || label.getIcon() != null;
            }
            return true;
        }
    }
}

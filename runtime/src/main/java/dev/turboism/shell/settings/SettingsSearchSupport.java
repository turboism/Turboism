package dev.turboism.shell.settings;

import dev.turboism.ui.host.EdtDispatch;
import java.awt.Color;
import java.awt.Rectangle;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.border.Border;

/**
 * Shared event-driven search matching, viewport scrolling, and component highlighting utilities
 * used by settings windows.
 */
public final class SettingsSearchSupport {

    /** Client property set to {@link Boolean#TRUE} on components currently highlighted by search. */
    public static final String HIGHLIGHT_PROPERTY = "turboism.plugin-settings.search-highlighted";

    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private SettingsSearchSupport() {}

    /**
     * Background and border colors applied to a highlighted search match component.
     *
     * @param background fill color for the highlighted component
     * @param border outline border color for the highlighted component
     */
    public record HighlightColors(Color background, Color border) {}

    /**
     * Normalizes a raw user search query by trimming and lowercasing using {@link Locale#ROOT}.
     *
     * @param raw raw search query text, possibly {@code null}
     * @return normalized lowercase query, or an empty string when {@code raw} is {@code null} or blank
     */
    public static String normalizeQuery(final String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Tests whether {@code value} contains {@code normalizedQuery} case-insensitively.
     *
     * @param value candidate haystack text, possibly {@code null}
     * @param normalizedQuery already-normalized lowercase query string
     * @return {@code true} when {@code value} is non-blank and contains {@code normalizedQuery}
     */
    public static boolean containsIgnoreCase(final String value, final String normalizedQuery) {
        return value != null
                && !value.isBlank()
                && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    /**
     * Strips simple HTML tags and common HTML entities from tooltip text for plain-text indexing.
     *
     * @param text raw text or HTML tooltip, possibly {@code null}
     * @return plain text with tags removed and common entities decoded
     */
    public static String stripHtml(final String text) {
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

    /**
     * Selects the preferred component to scroll into view from a list of matched row components.
     *
     * @param components components belonging to a matched setting row
     * @return first highlightable component, or the first element, or {@code null} when empty
     */
    public static JComponent firstScrollTarget(final List<JComponent> components) {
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

    /**
     * Scrolls {@code target} into view immediately and once more on the next EDT pass after layout.
     *
     * @param target component to reveal in its enclosing scroll viewport, possibly {@code null}
     */
    public static void scrollSettingIntoView(final JComponent target) {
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
        EdtDispatch.postDeferred("settings-search-support", scroll);
    }

    private record OriginalStyle(boolean opaque, Color background, Border border, boolean borderPainted) {}

    /** Tracks and restores original component styling for search match highlights. */
    public static final class SearchHighlightState {
        private final Function<JComponent, HighlightColors> highlightColorProvider;
        private final Map<JComponent, OriginalStyle> originals = new IdentityHashMap<>();

        /**
         * Creates a new highlight state backed by the given theme color resolver.
         *
         * @param highlightColorProvider resolves highlight colors for each highlighted component
         */
        public SearchHighlightState(final Function<JComponent, HighlightColors> highlightColorProvider) {
            this.highlightColorProvider = Objects.requireNonNull(highlightColorProvider, "highlightColorProvider");
        }

        /**
         * Highlights all highlightable components in {@code components}, saving their original styles.
         *
         * @param components components to highlight
         */
        public void highlight(final List<JComponent> components) {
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
                final HighlightColors colors = highlightColorProvider.apply(component);
                component.setOpaque(true);
                component.setBackground(colors.background());
                final Border highlightLine = BorderFactory.createLineBorder(colors.border(), 1);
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

        /** Restores original styling on every currently highlighted component and clears tracked state. */
        public void clear() {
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

        /**
         * Returns {@code true} when {@code component} is non-null and visually highlightable.
         *
         * @param component candidate Swing component
         * @return {@code true} when the component should receive a search highlight
         */
        public static boolean isHighlightable(final JComponent component) {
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

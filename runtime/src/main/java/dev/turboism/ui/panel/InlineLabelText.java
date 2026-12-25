package dev.turboism.ui.panel;

import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.font.FontRenderContext;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/**
 * Runtime-only read-only {@link JLabel} that paints a typed {@link UiInlineLabel} using
 * {@link java.awt.font.TextLayout} without HTML parsing or clickable controls.
 */
final class InlineLabelText extends JLabel {
    private static final int FALLBACK_FONT_SIZE = 12;
    private static final Font FALLBACK_FONT = new Font(Font.DIALOG, Font.PLAIN, FALLBACK_FONT_SIZE);

    private final UiInlineLabel label;
    private final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver;
    private final boolean centered;
    private final float fontScale;
    private boolean grayed;
    private List<InlineLabelLayout.ResolvedRun> runs;
    private boolean emphasizeObjectNames;

    InlineLabelText(
            final UiInlineLabel label,
            final boolean grayed,
            final boolean centered,
            final float fontScale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        super("");
        this.label = Objects.requireNonNull(label, "label");
        this.iconResolver = Objects.requireNonNull(iconResolver, "iconResolver");
        this.grayed = grayed;
        this.centered = centered;
        this.fontScale = fontScale;
        this.runs = InlineLabelLayout.resolveRuns(label, this.iconResolver, grayed);
        setHorizontalAlignment(centered ? SwingConstants.CENTER : SwingConstants.LEFT);
        setFocusable(false);
        if (grayed) {
            setForeground(InlineLabelCheckBox.disabledForeground());
        }
        final var accessible = getAccessibleContext();
        accessible.setAccessibleName(label.accessibleText());
        accessible.setAccessibleDescription(label.accessibleText());
    }

    /** Re-resolves bounded icon presentation and drops every previously retained icon handle. */
    void refreshPresentation() {
        runs = InlineLabelLayout.resolveRuns(label, iconResolver, grayed);
        if (grayed) {
            setForeground(InlineLabelCheckBox.disabledForeground());
        }
        revalidate();
        repaint();
    }

    /** Applies the history panel's literal object-name spans to this row. */
    void emphasizeObjectNames() {
        if (emphasizeObjectNames) {
            return;
        }
        emphasizeObjectNames = true;
        revalidate();
        repaint();
    }

    /** Updates grayed presentation state and re-resolves icon variants. */
    void setGrayed(final boolean grayed) {
        this.grayed = grayed;
        setForeground(grayed ? InlineLabelCheckBox.disabledForeground() : UIManager.getColor("Label.foreground"));
        refreshPresentation();
    }

    /** Package-visible observation hook for renderer tests; no SDK/API exposure. */
    boolean isGrayed() {
        return grayed;
    }

    /** Package-visible observation hook for renderer tests; no SDK/API exposure. */
    String accessibleLabel() {
        return label.accessibleText();
    }

    /** Package-visible observation hook for renderer tests; no SDK/API exposure. */
    String renderedFallbackText() {
        return runs.stream().map(InlineLabelLayout.ResolvedRun::fallbackText).reduce("", String::concat);
    }

    /** Package-visible observation hook for renderer tests; no SDK/API exposure. */
    int resolvedIconCount() {
        return (int) runs.stream().filter(run -> run.icon() != null).count();
    }

    @Override
    public Dimension getPreferredSize() {
        final Font font = labelFont();
        final FontMetrics metrics = getFontMetrics(font);
        final FontRenderContext fontRenderContext = metrics.getFontRenderContext();
        final Insets insets = getInsets();
        final InlineLabelLayout.LabelLayout natural = InlineLabelLayout.layout(
                runs, font, fontRenderContext, Integer.MAX_VALUE / 4, this, emphasizeObjectNames);
        final int naturalWidth = Math.min(InlineLabelLayout.MAX_NATURAL_WIDTH, Math.max(1, natural.width()));
        final boolean assignedWidth = getWidth() > 0;
        final int contentWidth = assignedWidth ? Math.max(1, getWidth() - insets.left - insets.right) : naturalWidth;
        final InlineLabelLayout.LabelLayout wrapped =
                InlineLabelLayout.layout(runs, font, fontRenderContext, contentWidth, this, emphasizeObjectNames);
        final int height = Math.max(1, insets.top + wrapped.height() + insets.bottom);
        final int preferredWidth = assignedWidth ? getWidth() : insets.left + naturalWidth + insets.right;
        return new Dimension(preferredWidth, height);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        super.paintComponent(graphics);

        final Graphics2D copy = (Graphics2D) graphics.create();
        try {
            final Font font = labelFont();
            final Insets insets = getInsets();
            final int availableWidth = Math.max(1, getWidth() - insets.left - insets.right);
            final InlineLabelLayout.LabelLayout wrapped = InlineLabelLayout.layout(
                    runs, font, copy.getFontRenderContext(), availableWidth, this, emphasizeObjectNames);
            final Color foreground =
                    grayed || !isEnabled() ? InlineLabelCheckBox.disabledForeground() : getForeground();
            copy.setColor(foreground == null ? Color.GRAY : foreground);
            copy.setFont(font);

            float y = insets.top;
            for (InlineLabelLayout.VisualLine line : wrapped.lines()) {
                if (line.layout() != null) {
                    final float x =
                            centered ? insets.left + Math.max(0f, (availableWidth - line.width()) / 2f) : insets.left;
                    line.layout().draw(copy, x, y + line.layout().getAscent());
                }
                y += line.height();
            }
        } finally {
            copy.dispose();
        }
    }

    private Font labelFont() {
        final Font current = getFont();
        Font font = current == null ? FALLBACK_FONT : current;
        if (fontScale != 1.0f) {
            font = font.deriveFont(font.getSize2D() * fontScale);
        }
        return emphasizeObjectNames && grayed ? font.deriveFont(font.getStyle() | Font.ITALIC) : font;
    }
}

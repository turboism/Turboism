package dev.turboism.ui.panel;

import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Stroke;
import java.awt.font.FontRenderContext;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.SwingConstants;
import javax.swing.UIManager;

/**
 * Runtime-only JCheckBox that paints a typed inline label without creating input-stealing child
 * components. The checkbox UI continues to paint the standard selection marker; the icon runs are
 * only label content and are never installed as the checkbox marker.
 *
 * <p>Text is shaped by {@link java.awt.font.TextLayout}; it is never split into individual code points. This
 * keeps combining marks, emoji ZWJ sequences, bidirectional text and mixed-script runs together
 * for the platform font engine while retaining literal text semantics.</p>
 */
final class InlineLabelCheckBox extends JCheckBox {
    static final int LOGICAL_ICON_SIZE = InlineLabelLayout.LOGICAL_ICON_SIZE;
    private static final int ICON_GAP = InlineLabelLayout.ICON_GAP;
    private static final int MAX_NATURAL_WIDTH = InlineLabelLayout.MAX_NATURAL_WIDTH;
    private static final int FALLBACK_FONT_SIZE = 12;
    private static final int MIN_FOCUS_BOX_SIZE = 4;
    private static final int FOCUS_INSET = 1;
    private static final int FOCUS_SPAN_TRIM = 3;
    private static final Color FALLBACK_FOCUS_COLOR = new Color(0x4A90E2);
    private static final Color FALLBACK_DISABLED_FOREGROUND = new Color(0x999999);
    private static final Stroke FOCUS_STROKE =
            new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {2f, 2f}, 0f);
    private static final Font FALLBACK_FONT = new Font(Font.DIALOG, Font.PLAIN, FALLBACK_FONT_SIZE);

    private UiInlineLabel label;
    private final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver;
    private boolean grayed;
    private List<InlineLabelLayout.ResolvedRun> runs;
    private boolean emphasizeObjectNames;

    InlineLabelCheckBox(
            final String id,
            final UiInlineLabel label,
            final boolean selected,
            final boolean grayed,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        super("", selected);
        this.label = Objects.requireNonNull(label, "label");
        this.iconResolver = Objects.requireNonNull(iconResolver, "iconResolver");
        this.grayed = grayed;
        this.runs = InlineLabelLayout.resolveRuns(label, this.iconResolver, grayed);
        setName(Objects.requireNonNull(id, "id"));
        setHorizontalAlignment(SwingConstants.LEFT);
        setFocusable(true);
        // Gray is presentation only. A redo row remains enabled and keeps the standard keyboard
        // action and full-row mouse target.
        if (grayed) {
            setForeground(disabledForeground());
        }
        final var accessible = getAccessibleContext();
        accessible.setAccessibleName(label.accessibleText());
        accessible.setAccessibleDescription(label.accessibleText());
    }

    /** Re-resolves bounded icon presentation and drops every previously retained icon handle. */
    void refreshPresentation() {
        runs = InlineLabelLayout.resolveRuns(label, iconResolver, grayed);
        if (grayed) {
            setForeground(disabledForeground());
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

    /** Updates the rendered inline label in place while keeping the checkbox component instance. */
    void setInlineLabel(final UiInlineLabel label) {
        this.label = Objects.requireNonNull(label, "label");
        final var accessible = getAccessibleContext();
        accessible.setAccessibleName(label.accessibleText());
        accessible.setAccessibleDescription(label.accessibleText());
        refreshPresentation();
    }

    /** Keeps the redo row selectable while updating its text and icon presentation. */
    void setGrayed(final boolean grayed) {
        this.grayed = grayed;
        setForeground(grayed ? disabledForeground() : UIManager.getColor("CheckBox.foreground"));
        refreshPresentation();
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

    /** Package-visible focus-paint hook used to verify the explicit row focus treatment. */
    void paintFocusIndicatorForTest(final Graphics2D graphics) {
        paintFocusIndicator(graphics);
    }

    @Override
    public Dimension getPreferredSize() {
        final Dimension marker = markerPreferredSize();
        final Font font = labelFont();
        final FontMetrics metrics = getFontMetrics(font);
        final FontRenderContext fontRenderContext = metrics.getFontRenderContext();
        final InlineLabelLayout.LabelLayout natural = InlineLabelLayout.layout(
                runs, font, fontRenderContext, Integer.MAX_VALUE / 4, this, emphasizeObjectNames);
        final int naturalWidth = Math.min(MAX_NATURAL_WIDTH, Math.max(1, natural.width()));
        final boolean assignedWidth = getWidth() > 0;
        final int contentWidth =
                assignedWidth ? Math.max(1, getWidth() - labelStart(marker) - getInsets().right) : naturalWidth;
        final InlineLabelLayout.LabelLayout wrapped =
                InlineLabelLayout.layout(runs, font, fontRenderContext, contentWidth, this, emphasizeObjectNames);
        final Insets insets = getInsets();
        final int height = Math.max(marker.height, insets.top + wrapped.height() + insets.bottom);
        final int preferredWidth = assignedWidth ? getWidth() : labelStart(marker) + naturalWidth;
        return new Dimension(preferredWidth, height);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        // With an empty Swing text value this paints the platform checkbox marker and focus state,
        // but no plugin-provided text. Inline runs are painted below as literal shaped text.
        super.paintComponent(graphics);

        final Graphics2D copy = (Graphics2D) graphics.create();
        try {
            final Font font = labelFont();
            final Dimension marker = markerPreferredSize();
            final int start = labelStart(marker);
            final int availableWidth = Math.max(1, getWidth() - start - getInsets().right);
            final InlineLabelLayout.LabelLayout wrapped = InlineLabelLayout.layout(
                    runs, font, copy.getFontRenderContext(), availableWidth, this, emphasizeObjectNames);
            final Insets insets = getInsets();
            final Color foreground = grayed || !isEnabled() ? disabledForeground() : getForeground();
            copy.setColor(foreground == null ? Color.GRAY : foreground);
            copy.setFont(font);

            float y = insets.top;
            for (InlineLabelLayout.VisualLine line : wrapped.lines()) {
                if (line.layout() != null) {
                    line.layout().draw(copy, start, y + line.layout().getAscent());
                }
                y += line.height();
            }
            if (isFocusOwner() && isFocusPainted()) {
                paintFocusIndicator(copy);
            }
        } finally {
            copy.dispose();
        }
    }

    private Font labelFont() {
        final Font current = getFont();
        final Font font = current == null ? FALLBACK_FONT : current;
        return emphasizeObjectNames && grayed ? font.deriveFont(font.getStyle() | Font.ITALIC) : font;
    }

    private Dimension markerPreferredSize() {
        return super.getPreferredSize();
    }

    private int labelStart(final Dimension marker) {
        return Math.max(1, marker.width) + ICON_GAP;
    }

    private void paintFocusIndicator(final Graphics2D graphics) {
        if (getWidth() < MIN_FOCUS_BOX_SIZE || getHeight() < MIN_FOCUS_BOX_SIZE) return;
        final Color oldColor = graphics.getColor();
        final Stroke oldStroke = graphics.getStroke();
        final Color focus = UIManager.getColor("Component.focusColor");
        graphics.setColor(focus == null ? FALLBACK_FOCUS_COLOR : focus);
        graphics.setStroke(FOCUS_STROKE);
        graphics.drawRect(FOCUS_INSET, FOCUS_INSET, getWidth() - FOCUS_SPAN_TRIM, getHeight() - FOCUS_SPAN_TRIM);
        graphics.setStroke(oldStroke);
        graphics.setColor(oldColor);
    }

    static Color disabledForeground() {
        final Color color = UIManager.getColor("Label.disabledForeground");
        return color == null ? FALLBACK_DISABLED_FOREGROUND : color;
    }
}

package dev.turboism.plugin.acp;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.Element;
import javax.swing.text.LabelView;
import javax.swing.text.ParagraphView;
import javax.swing.text.Position;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.ViewFactory;

/** Keeps messages selectable native text while painting user cards and per-span fade-in glyphs. */
final class AcpTranscriptEditorKit extends StyledEditorKit {
    static final String USER_BACKGROUND = "acp.user-background";
    static final String USER_CARD_FIRST = "acp.user-card-first";
    static final String USER_CARD_LAST = "acp.user-card-last";
    static final String ACTIVITY_SPINNER_COLOR = "acp.activity-spinner-color";
    static final String TABLE_GRID_OFFSETS = "acp.table-grid-offsets";
    static final String TABLE_GRID_CAP = "acp.table-grid-cap";
    static final int TABLE_GRID_CAP_NONE = 0;
    static final int TABLE_GRID_CAP_TOP = 1;
    static final int TABLE_GRID_CAP_BOTTOM = 2;
    private static final int USER_CARD_MARGIN_TOP = 8;
    private static final int USER_CARD_MARGIN_BOTTOM = 6;
    private static final int MESSAGE_ARC = 24;
    private static final int BUBBLE_PADDING = 28;
    private static final int CLIP_EDGE_PAD_PX = 2;
    private static final int SPINNER_DOT_COUNT = 6;
    private static final double SPINNER_COL_SPACING = 4.0;
    private static final double SPINNER_ROW_SPACING = 3.8;
    private static final double SPINNER_DOT_MIN_DIAMETER = 1.7;
    private static final double SPINNER_DOT_MAX_DIAMETER = 2.5;
    private static final double SPINNER_REDUCE_MOTION_DIAMETER_SCALE = 0.85;
    private static final double SPINNER_DOT_MIN_ALPHA = 0.18;
    private static final double SPINNER_DOT_MAX_ALPHA = 1.0;
    private static final double SPINNER_REDUCE_MOTION_ALPHA = 0.72;
    private static final double SPINNER_TEXT_GAP_PX = 6.0;
    // Clockwise perimeter order for a 2x3 vertical rectangle of dots: (col, row) centered at (0, 0).
    private static final double[][] SPINNER_DOT_OFFSETS = {
        {-0.5, -1.0},
        {0.5, -1.0},
        {0.5, 0.0},
        {0.5, 1.0},
        {-0.5, 1.0},
        {-0.5, 0.0}
    };

    private final AcpTextFadeTracker fadeTracker;
    private final DoubleSupplier spinnerPhase;

    AcpTranscriptEditorKit() {
        this(null, () -> 0.0);
    }

    AcpTranscriptEditorKit(final AcpTextFadeTracker fadeTracker) {
        this(fadeTracker, () -> 0.0);
    }

    AcpTranscriptEditorKit(final AcpTextFadeTracker fadeTracker, final DoubleSupplier spinnerPhase) {
        this.fadeTracker = fadeTracker;
        this.spinnerPhase = spinnerPhase == null ? () -> 0.0 : spinnerPhase;
    }

    @Override
    public ViewFactory getViewFactory() {
        final ViewFactory fallback = super.getViewFactory();
        return element -> {
            final String kind = element.getName();
            if (AbstractDocument.ParagraphElementName.equals(kind)) {
                return new MessageParagraphView(element, spinnerPhase);
            }
            if (fadeTracker != null && AbstractDocument.ContentElementName.equals(kind)) {
                return new FadingLabelView(element, fadeTracker);
            }
            return fallback.create(element);
        };
    }

    /** Paints a 2x3 vertical rectangle of dots whose highlight chases clockwise for {@code phase} in [0, 1). */
    static void paintVerticalDotSpinner(
            final Graphics graphics,
            final double centerX,
            final double centerY,
            final Color color,
            final double phase,
            final boolean reduceMotion) {
        final Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.setColor(color);
            final double normalizedPhase = phase - Math.floor(phase);
            final double head = normalizedPhase * SPINNER_DOT_COUNT;
            final float baseAlpha = g2.getComposite() instanceof AlphaComposite existing
                    ? existing.getAlpha()
                    : AcpTextFadeTracker.FULL_ALPHA;
            for (int index = 0; index < SPINNER_DOT_COUNT; index++) {
                final double lag = (head - index + SPINNER_DOT_COUNT) % SPINNER_DOT_COUNT;
                final double ratio = 1.0 - lag / SPINNER_DOT_COUNT;
                final double diameter = reduceMotion
                        ? SPINNER_DOT_MAX_DIAMETER * SPINNER_REDUCE_MOTION_DIAMETER_SCALE
                        : AcpMotion.lerp(SPINNER_DOT_MIN_DIAMETER, SPINNER_DOT_MAX_DIAMETER, ratio);
                final double dotAlpha = reduceMotion
                        ? SPINNER_REDUCE_MOTION_ALPHA
                        : AcpMotion.lerp(SPINNER_DOT_MIN_ALPHA, SPINNER_DOT_MAX_ALPHA, ratio);
                final float combinedAlpha = (float) AcpMotion.clamp01(baseAlpha * dotAlpha);
                g2.setComposite(AlphaComposite.SrcOver.derive(combinedAlpha));
                final double radius = diameter * 0.5;
                final double x = centerX + SPINNER_DOT_OFFSETS[index][0] * SPINNER_COL_SPACING - radius;
                final double y = centerY + SPINNER_DOT_OFFSETS[index][1] * SPINNER_ROW_SPACING - radius;
                g2.fill(new Ellipse2D.Double(x, y, diameter, diameter));
            }
        } finally {
            g2.dispose();
        }
    }

    private static final class FadingLabelView extends LabelView {
        private final AcpTextFadeTracker fadeTracker;

        private FadingLabelView(final Element element, final AcpTextFadeTracker fadeTracker) {
            super(element);
            this.fadeTracker = fadeTracker;
        }

        @Override
        public void paint(final Graphics graphics, final Shape allocation) {
            final int viewStart = getStartOffset();
            final int viewEnd = getEndOffset();
            if (viewEnd <= viewStart || allocation == null || !fadeTracker.intersects(viewStart, viewEnd)) {
                super.paint(graphics, allocation);
                return;
            }
            final List<AcpTextFadeTracker.FadeSegment> segments = new ArrayList<>();
            fadeTracker.collectSegments(viewStart, viewEnd, segments);
            if (segments.size() == 1) {
                paintUniform(graphics, allocation, segments.get(0).alpha());
                return;
            }
            final Rectangle bounds = allocation.getBounds();
            final double viewLeft = bounds.x;
            final double viewRight = bounds.x + bounds.width;
            for (AcpTextFadeTracker.FadeSegment segment : segments) {
                if (!AcpTextFadeTracker.isVisible(segment.alpha())) {
                    continue;
                }
                final boolean atLeftEdge = segment.startOffset() <= viewStart;
                final boolean atRightEdge = segment.endOffset() >= viewEnd;
                final double rawLeft = atLeftEdge ? viewLeft : offsetToX(segment.startOffset(), allocation, viewLeft);
                final double rawRight = atRightEdge ? viewRight : offsetToX(segment.endOffset(), allocation, viewRight);
                final int x0 = (int) Math.round(Math.min(rawLeft, rawRight)) - (atLeftEdge ? CLIP_EDGE_PAD_PX : 0);
                final int x1 = (int) Math.round(Math.max(rawLeft, rawRight)) + (atRightEdge ? CLIP_EDGE_PAD_PX : 0);
                if (x1 <= x0) {
                    continue;
                }
                final Graphics2D g2 = (Graphics2D) graphics.create();
                try {
                    g2.clipRect(x0, bounds.y - CLIP_EDGE_PAD_PX, x1 - x0, bounds.height + CLIP_EDGE_PAD_PX * 2);
                    applyAlpha(g2, segment.alpha());
                    super.paint(g2, allocation);
                } finally {
                    g2.dispose();
                }
            }
        }

        private void paintUniform(final Graphics graphics, final Shape allocation, final float alpha) {
            if (!AcpTextFadeTracker.isVisible(alpha)) {
                return;
            }
            if (alpha >= AcpTextFadeTracker.FULL_ALPHA) {
                super.paint(graphics, allocation);
                return;
            }
            final Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                applyAlpha(g2, alpha);
                super.paint(g2, allocation);
            } finally {
                g2.dispose();
            }
        }

        private double offsetToX(final int offset, final Shape allocation, final double fallbackX) {
            try {
                final Shape shape = modelToView(offset, allocation, Position.Bias.Forward);
                return shape == null ? fallbackX : shape.getBounds2D().getX();
            } catch (BadLocationException ignored) {
                return fallbackX;
            }
        }

        private static void applyAlpha(final Graphics2D g2, final float alpha) {
            if (alpha >= AcpTextFadeTracker.FULL_ALPHA) {
                return;
            }
            final float baseAlpha = g2.getComposite() instanceof AlphaComposite existing
                    ? existing.getAlpha()
                    : AcpTextFadeTracker.FULL_ALPHA;
            final float combined = (float) AcpMotion.clamp01(baseAlpha * alpha);
            g2.setComposite(AlphaComposite.SrcOver.derive(combined));
        }
    }

    private static final class MessageParagraphView extends ParagraphView {
        private final DoubleSupplier spinnerPhase;

        private MessageParagraphView(final Element element, final DoubleSupplier spinnerPhase) {
            super(element);
            this.spinnerPhase = spinnerPhase;
        }

        @Override
        public void paint(final Graphics graphics, final Shape allocation) {
            final var attrs = getElement().getAttributes();
            final Object background = attrs.getAttribute(USER_BACKGROUND);
            if (background instanceof Color fill) {
                final Rectangle bounds = allocation.getBounds();
                final int topInset =
                        Boolean.TRUE.equals(attrs.getAttribute(USER_CARD_FIRST)) ? USER_CARD_MARGIN_TOP : 0;
                final int bottomInset =
                        Boolean.TRUE.equals(attrs.getAttribute(USER_CARD_LAST)) ? USER_CARD_MARGIN_BOTTOM : 0;
                final int y = bounds.y + topInset;
                final int h = Math.max(0, bounds.height - topInset - bottomInset);
                if (topInset > 0 && bottomInset > 0 && getViewCount() == 1) {
                    final int text = (int) Math.ceil(getView(0).getPreferredSpan(X_AXIS));
                    final int spare = Math.max(0, bounds.width - text - BUBBLE_PADDING);
                    bounds.x += spare;
                    bounds.width -= spare;
                }
                if (h > 0) {
                    final var g = (java.awt.Graphics2D) graphics.create();
                    try {
                        g.setRenderingHint(
                                java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                        g.setColor(fill);
                        g.clipRect(bounds.x, y, bounds.width, h);
                        final int above = topInset == 0 ? MESSAGE_ARC : 0;
                        final int below = bottomInset == 0 ? MESSAGE_ARC : 0;
                        g.fillRoundRect(bounds.x, y - above, bounds.width, h + above + below, MESSAGE_ARC, MESSAGE_ARC);
                    } finally {
                        g.dispose();
                    }
                }
            }
            paintTableGrid(graphics, allocation, attrs);
            if (attrs.getAttribute(ACTIVITY_SPINNER_COLOR) instanceof Color spinnerColor) {
                paintActivitySpinner(graphics, allocation, spinnerColor);
            }
            super.paint(graphics, allocation);
        }

        private void paintTableGrid(
                final Graphics graphics, final Shape allocation, final javax.swing.text.AttributeSet attrs) {
            if (!(attrs.getAttribute(TABLE_GRID_OFFSETS) instanceof int[] offsets) || offsets.length == 0) {
                return;
            }
            final Rectangle bounds = allocation.getBounds();
            int top = bounds.y + getTopInset();
            int bottom = bounds.y + bounds.height - getBottomInset();
            if (bottom <= top) {
                return;
            }
            final Object capValue = attrs.getAttribute(TABLE_GRID_CAP);
            final int cap = capValue instanceof Integer value ? value : TABLE_GRID_CAP_NONE;
            final int center = top + (bottom - top) / 2;
            if (cap == TABLE_GRID_CAP_TOP) {
                top = center;
            } else if (cap == TABLE_GRID_CAP_BOTTOM) {
                bottom = center;
            }
            final int height = Math.max(1, bottom - top);
            final int left = bounds.x + getLeftInset();
            final Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                g2.setColor(AcpChatTheme.muted());
                for (int offset : offsets) {
                    g2.fillRect(left + offset, top, 1, height);
                }
            } finally {
                g2.dispose();
            }
        }

        private void paintActivitySpinner(final Graphics graphics, final Shape allocation, final Color color) {
            final Shape anchor =
                    getViewCount() > 0 ? getChildAllocation(0, allocation) : getInsideAllocation(allocation);
            if (anchor == null) {
                return;
            }
            final Rectangle lineBounds = anchor.getBounds();
            if (lineBounds.height <= 0) {
                return;
            }
            final double halfWidth = SPINNER_COL_SPACING * 0.5 + SPINNER_DOT_MAX_DIAMETER * 0.5;
            final double centerX = lineBounds.x - SPINNER_TEXT_GAP_PX - halfWidth;
            final double centerY = lineBounds.y + lineBounds.height * 0.5;
            paintVerticalDotSpinner(
                    graphics, centerX, centerY, color, spinnerPhase.getAsDouble(), AcpMotion.isReduceMotion());
        }
    }
}

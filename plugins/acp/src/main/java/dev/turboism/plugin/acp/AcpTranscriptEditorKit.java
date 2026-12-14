package dev.turboism.plugin.acp;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.util.ArrayList;
import java.util.List;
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
    private static final int USER_CARD_MARGIN_TOP = 8;
    private static final int USER_CARD_MARGIN_BOTTOM = 6;
    private static final int MESSAGE_ARC = 24;
    private static final int BUBBLE_PADDING = 28;
    private static final int CLIP_EDGE_PAD_PX = 2;

    private final AcpTextFadeTracker fadeTracker;

    AcpTranscriptEditorKit() {
        this(null);
    }

    AcpTranscriptEditorKit(final AcpTextFadeTracker fadeTracker) {
        this.fadeTracker = fadeTracker;
    }

    @Override
    public ViewFactory getViewFactory() {
        final ViewFactory fallback = super.getViewFactory();
        return element -> {
            final String kind = element.getName();
            if (AbstractDocument.ParagraphElementName.equals(kind)) {
                return new MessageParagraphView(element);
            }
            if (fadeTracker != null && AbstractDocument.ContentElementName.equals(kind)) {
                return new FadingLabelView(element, fadeTracker);
            }
            return fallback.create(element);
        };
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
        private MessageParagraphView(final Element element) {
            super(element);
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
            super.paint(graphics, allocation);
        }
    }
}

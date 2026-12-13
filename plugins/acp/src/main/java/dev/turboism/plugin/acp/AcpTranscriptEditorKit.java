package dev.turboism.plugin.acp;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.awt.Shape;
import javax.swing.text.AbstractDocument;
import javax.swing.text.Element;
import javax.swing.text.ParagraphView;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.ViewFactory;

/** Keeps messages selectable native text while painting user-message panels across the viewport. */
final class AcpTranscriptEditorKit extends StyledEditorKit {
    static final String USER_BACKGROUND = "acp.user-background";
    static final String USER_CARD_FIRST = "acp.user-card-first";
    static final String USER_CARD_LAST = "acp.user-card-last";
    private static final int USER_CARD_MARGIN_TOP = 8;
    private static final int USER_CARD_MARGIN_BOTTOM = 6;
    private static final int MESSAGE_ARC = 24;
    private static final int BUBBLE_PADDING = 28;

    @Override
    public ViewFactory getViewFactory() {
        final ViewFactory fallback = super.getViewFactory();
        return element -> AbstractDocument.ParagraphElementName.equals(element.getName())
                ? new MessageParagraphView(element)
                : fallback.create(element);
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

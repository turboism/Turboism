package dev.turboism.plugin.acp.ui.transcript;

import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.util.function.DoubleSupplier;
import javax.swing.text.AbstractDocument;
import javax.swing.text.Element;
import javax.swing.text.ParagraphView;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledEditorKit;
import javax.swing.text.View;
import javax.swing.text.ViewFactory;

/** Keeps messages selectable native text while painting user and tool cards. */
public final class AcpTranscriptEditorKit extends StyledEditorKit {
    /** Paragraph attribute: background color for a user message bubble. */
    public static final String USER_BACKGROUND = "acp.user-background";
    /** Paragraph attribute: marks the first paragraph of a user message bubble. */
    public static final String USER_CARD_FIRST = "acp.user-card-first";
    /** Paragraph attribute: marks the last paragraph of a user message bubble. */
    public static final String USER_CARD_LAST = "acp.user-card-last";
    /** Paragraph attribute: tint color for an inline activity spinner. */
    public static final String ACTIVITY_SPINNER_COLOR = "acp.activity-spinner-color";
    /** Paragraph attribute: column grid x-offsets for Markdown table rows. */
    public static final String TABLE_GRID_OFFSETS = "acp.table-grid-offsets";
    /** Paragraph attribute: top/bottom border cap mode for Markdown table rows. */
    public static final String TABLE_GRID_CAP = "acp.table-grid-cap";
    /** Table grid cap constant indicating no horizontal cap border. */
    public static final int TABLE_GRID_CAP_NONE = 0;
    /** Table grid cap constant indicating a top horizontal border. */
    public static final int TABLE_GRID_CAP_TOP = 1;
    /** Table grid cap constant indicating a bottom horizontal border. */
    public static final int TABLE_GRID_CAP_BOTTOM = 2;
    /** Paragraph attribute: card background color for a tool call row. */
    public static final String TOOL_CARD_BACKGROUND = "acp.tool-card-background";
    /** Paragraph attribute: card outline color, or {@code null} for no outline. */
    public static final String TOOL_CARD_BORDER = "acp.tool-card-border";
    /** Paragraph attribute: Boolean, marks the first line of a tool call card. */
    public static final String TOOL_CARD_FIRST = "acp.tool-card-first";
    /** Paragraph attribute: Boolean, marks the last line of a tool call card. */
    public static final String TOOL_CARD_LAST = "acp.tool-card-last";
    /** Paragraph attribute: AcpIcons.ToolStatus, which status glyph to paint on the title line. */
    public static final String TOOL_STATUS_ICON = "acp.tool-status-icon";
    /** Paragraph attribute: Color used to tint the status glyph and status label. */
    public static final String TOOL_STATUS_COLOR = "acp.tool-status-color";
    /** Paragraph attribute: String status label painted right-aligned on the title line. */
    public static final String TOOL_STATUS_TEXT = "acp.tool-status-text";
    /** Paragraph attribute: String raw MCP tool id painted muted beside the status label. */
    public static final String TOOL_CARD_RAW_NAME = "acp.tool-card-raw-name";
    /** Paragraph attribute: identity shared by every paragraph line of one tool card. */
    public static final String TOOL_CARD_ID = "acp.tool-card-id";
    /** Paragraph attribute: identity shared by every card of one activity group. */
    public static final String TOOL_GROUP_ID = "acp.tool-group-id";
    /** Paragraph attribute: Color rail painted beside an expanded group's cards. */
    public static final String TOOL_GROUP_RAIL = "acp.tool-group-rail";

    private static final int USER_CARD_MARGIN_TOP = 8;
    private static final int USER_CARD_MARGIN_BOTTOM = 6;
    private static final int MESSAGE_ARC = 24;
    private static final int BUBBLE_PADDING = 28;
    private static final float FULL_ALPHA = 1.0F;
    private static final int TOOL_CARD_PAD = 8;
    private static final int TOOL_CARD_ARC = 8;
    private static final int TOOL_CARD_ICON_SIZE = 15;
    private static final int TOOL_CARD_ICON_LEFT = 8;
    private static final int TOOL_CARD_RAIL_OFFSET = 4;
    private static final int TOOL_CARD_RAIL_WIDTH = 4;
    private static final int TOOL_CARD_STATUS_RIGHT_PAD = 8;
    private static final int TOOL_CARD_SEAM_OVERLAP = 2;
    private static final int TOOL_STATUS_FONT_SIZE = 11;
    private static final int TOOL_RAW_NAME_FONT_SIZE = 10;
    private static final int TOOL_RAW_NAME_GAP = 10;
    private static final int TOOL_RAW_NAME_MIN_WIDTH = 48;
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

    private final transient DoubleSupplier spinnerPhase;

    /** Creates an editor kit with a stationary default spinner phase. */
    public AcpTranscriptEditorKit() {
        this(() -> 0.0);
    }

    /**
     * Creates an editor kit backed by a spinner animation phase supplier.
     *
     * @param spinnerPhase supplier returning phase values in {@code [0, 1)}
     */
    public AcpTranscriptEditorKit(final DoubleSupplier spinnerPhase) {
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
            return fallback.create(element);
        };
    }

    /**
     * Paints a 2x3 vertical rectangle of dots whose highlight chases clockwise for {@code phase} in [0, 1).
     *
     * @param graphics target graphics context
     * @param centerX horizontal center in pixels
     * @param centerY vertical center in pixels
     * @param color dot tint color
     * @param phase normalized animation phase in {@code [0, 1)}
     * @param reduceMotion whether reduced-motion static styling is active
     */
    public static void paintVerticalDotSpinner(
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
            final float baseAlpha =
                    g2.getComposite() instanceof AlphaComposite existing ? existing.getAlpha() : FULL_ALPHA;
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

    private static final class MessageParagraphView extends ParagraphView {
        private final transient DoubleSupplier spinnerPhase;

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
            paintToolCard(graphics, allocation, attrs);
            paintTableGrid(graphics, allocation, attrs);
            if (attrs.getAttribute(ACTIVITY_SPINNER_COLOR) instanceof Color spinnerColor) {
                paintActivitySpinner(graphics, allocation, spinnerColor);
            }
            super.paint(graphics, allocation);
        }

        /**
         * Paints a tool call card line: rounded background, optional outline, and on the first line
         * the status glyph plus a right-aligned status label.
         *
         * <p>Lines of one card are separate paragraphs painted in document order, so a line must
         * never paint above its own allocation beyond a hairline seam: doing so would cover glyphs
         * the previous paragraph already drew. Outer corners stay rounded, inner edges stay square.</p>
         */
        private void paintToolCard(
                final Graphics graphics, final Shape allocation, final javax.swing.text.AttributeSet attrs) {
            if (!(attrs.getAttribute(TOOL_CARD_BACKGROUND) instanceof Color fill)) {
                return;
            }
            final Rectangle bounds = allocation.getBounds();
            final boolean first = Boolean.TRUE.equals(attrs.getAttribute(TOOL_CARD_FIRST));
            final boolean last = Boolean.TRUE.equals(attrs.getAttribute(TOOL_CARD_LAST));
            // spaceAbove/spaceBelow are allocation insets; they carry the inter-card gap and must
            // stay OUTSIDE the painted card, so the card covers the text lines plus pad only.
            final int topInset = first ? getTopInset() : 0;
            final int bottomInset = last ? getBottomInset() : 0;
            final int y = bounds.y + topInset;
            final int h = Math.max(0, bounds.height - topInset - bottomInset);
            if (h <= 0) {
                return;
            }
            // Paragraph allocations are tight line boxes; the card padding extends into the natural
            // inter-paragraph gaps. Nothing is ever painted above a line's own text, so later lines
            // cannot overwrite earlier glyphs (proven by the reference sizing pass).
            final int top = first ? y - TOOL_CARD_PAD : y - TOOL_CARD_SEAM_OVERLAP;
            final int bottom = last ? y + h + TOOL_CARD_PAD : y + h + TOOL_CARD_SEAM_OVERLAP;
            final int height = bottom - top;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.setColor(fill);
                fillToolCardSegment(g, bounds.x, top, bounds.width, height, first, last);
                if (attrs.getAttribute(TOOL_CARD_BORDER) instanceof Color border) {
                    g.setColor(border);
                    g.setStroke(new java.awt.BasicStroke(1.0F));
                    paintToolCardOutline(g, bounds.x, top, bounds.width, height, first, last);
                }
                if (first
                        && attrs.getAttribute(TOOL_GROUP_RAIL) instanceof Color railColor
                        && attrs.getAttribute(TOOL_GROUP_ID) != null) {
                    paintGroupRail(g, bounds, y - TOOL_CARD_PAD, attrs);
                }
                if (last) {
                    // Badges paint from the card's last line: earlier lines' backgrounds and text
                    // are already down, and no later sibling of this card paints over the card, so
                    // the glyph and state label can sit anywhere on the card — vertically centered
                    // on the whole card, matching the reference.
                    paintCardBadges(g, bounds, y + h, attrs);
                }
            } finally {
                g.dispose();
            }
        }

        /**
         * Paints the vertical rail that marks an expanded group: a rounded bar on the right of the
         * cards, spanning from this first card down to the group's last card. The rail lives in the
         * margin right of every card's background, so later paragraphs never paint over it.
         */
        private void paintGroupRail(
                final Graphics2D g,
                final Rectangle bounds,
                final int railTop,
                final javax.swing.text.AttributeSet attrs) {
            final View parent = getParent();
            final Object groupId = attrs.getAttribute(TOOL_GROUP_ID);
            if (parent == null || groupId == null) {
                return;
            }
            int self = -1;
            for (int index = 0; index < parent.getViewCount(); index++) {
                if (parent.getView(index) == this) {
                    self = index;
                    break;
                }
            }
            if (self < 0) {
                return;
            }
            int last = self;
            while (last < parent.getViewCount() - 1 && groupId.equals(groupOf(parent.getView(last + 1)))) {
                last++;
            }
            float span = 0F;
            for (int index = self; index <= last; index++) {
                span += parent.getView(index).getPreferredSpan(Y_AXIS);
            }
            float lastBottomInset = 0F;
            if (parent.getView(last) instanceof MessageParagraphView lastParagraph) {
                lastBottomInset = lastParagraph.getBottomInset();
            }
            final int railBottom = Math.round(bounds.y + span - lastBottomInset + TOOL_CARD_PAD);
            final int railX = bounds.x + bounds.width + TOOL_CARD_RAIL_OFFSET;
            final int railHeight = Math.max(TOOL_CARD_RAIL_WIDTH, railBottom - railTop);
            g.setColor((Color) attrs.getAttribute(TOOL_GROUP_RAIL));
            g.fillRoundRect(
                    railX, railTop, TOOL_CARD_RAIL_WIDTH, railHeight, TOOL_CARD_RAIL_WIDTH, TOOL_CARD_RAIL_WIDTH);
        }

        private static Object groupOf(final View view) {
            return view.getElement().getAttributes().getAttribute(TOOL_GROUP_ID);
        }

        /**
         * Paints the status glyph and state label centered on the whole card. The card's first
         * line (found by walking siblings that share {@link #TOOL_CARD_ID}) carries the badge
         * attributes and its text top; this line's text bottom closes the card.
         */
        private void paintCardBadges(
                final Graphics2D g,
                final Rectangle bounds,
                final int textBottom,
                final javax.swing.text.AttributeSet attrs) {
            final Object id = attrs.getAttribute(TOOL_CARD_ID);
            final View parent = getParent();
            if (id == null || parent == null) {
                return;
            }
            int self = -1;
            for (int index = 0; index < parent.getViewCount(); index++) {
                if (parent.getView(index) == this) {
                    self = index;
                    break;
                }
            }
            if (self < 0) {
                return;
            }
            int first = self;
            while (first > 0 && id.equals(cardId(parent.getView(first - 1)))) {
                first--;
            }
            float above = 0F;
            for (int index = first; index < self; index++) {
                above += parent.getView(index).getPreferredSpan(Y_AXIS);
            }
            final View firstView = parent.getView(first);
            float firstTopInset = 0F;
            if (firstView instanceof MessageParagraphView firstParagraph) {
                firstTopInset = firstParagraph.getTopInset();
            }
            final int cardTextTop = Math.round(bounds.y - above + firstTopInset);
            final int centerY = (cardTextTop + textBottom) / 2;
            final var firstAttrs = firstView.getElement().getAttributes();
            if (firstAttrs.getAttribute(TOOL_STATUS_ICON) instanceof AcpIcons.ToolStatus status
                    && firstAttrs.getAttribute(TOOL_STATUS_COLOR) instanceof Color iconColor) {
                // The event-driven spinner phase rotates the running ring as tool updates arrive;
                // reduced-motion settings freeze it at 0.
                AcpIcons.toolStatusIcon(status, iconColor, TOOL_CARD_ICON_SIZE, spinnerPhase.getAsDouble())
                        .paintIcon(null, g, bounds.x + TOOL_CARD_ICON_LEFT, centerY - TOOL_CARD_ICON_SIZE / 2);
            }
            int rightEdge = bounds.x + bounds.width - TOOL_CARD_STATUS_RIGHT_PAD;
            if (firstAttrs.getAttribute(TOOL_STATUS_TEXT) instanceof String statusText
                    && !statusText.isEmpty()
                    && firstAttrs.getAttribute(TOOL_STATUS_COLOR) instanceof Color statusColor) {
                rightEdge = paintStatusLabel(g, bounds, centerY, statusText, statusColor);
            }
            if (firstAttrs.getAttribute(TOOL_CARD_RAW_NAME) instanceof String rawName && !rawName.isBlank()) {
                paintRawToolName(g, bounds, centerY, rawName, rightEdge, firstAttrs, titleWidth(firstView));
            }
        }

        /** Width of the card title run: the only text the first line inserts before the badges. */
        private static float titleWidth(final View firstLine) {
            if (firstLine == null || firstLine.getViewCount() == 0) {
                return 0F;
            }
            return firstLine.getView(0).getPreferredSpan(X_AXIS);
        }

        /**
         * Paints the raw MCP tool id muted at the right of the title line, left of the status
         * label. The id is trimmed from the front — its trailing segments name the action — and the
         * painting is skipped when the line leaves no room beside the localized title.
         */
        private void paintRawToolName(
                final Graphics2D g,
                final Rectangle bounds,
                final int centerY,
                final String rawName,
                final int rightEdge,
                final javax.swing.text.AttributeSet firstAttrs,
                final float titleWidth) {
            final Font font = new Font(Font.MONOSPACED, Font.PLAIN, TOOL_RAW_NAME_FONT_SIZE);
            final var metrics = g.getFontMetrics(font);
            final int cardLeft = bounds.x
                    + Math.round(StyleConstants.getLeftIndent(firstAttrs))
                    + Math.round(titleWidth)
                    + TOOL_RAW_NAME_GAP;
            final int textRight = rightEdge - TOOL_RAW_NAME_GAP;
            if (textRight - cardLeft < TOOL_RAW_NAME_MIN_WIDTH) {
                return;
            }
            final String text = fittingTail(metrics, rawName, textRight - cardLeft);
            if (text.isEmpty()) {
                return;
            }
            final int width = metrics.stringWidth(text);
            final int baseline = centerY - metrics.getHeight() / 2 + metrics.getAscent();
            g.setFont(font);
            g.setColor(AcpChatTheme.toolCardDetail());
            g.drawString(text, textRight - width, baseline);
        }

        /** Shortens {@code text} from the front with a leading ellipsis until it fits the width. */
        private static String fittingTail(final java.awt.FontMetrics metrics, final String text, final int available) {
            if (metrics.stringWidth(text) <= available) {
                return text;
            }
            final String ellipsis = "…";
            int start = 0;
            while (start < text.length() && metrics.stringWidth(ellipsis + text.substring(start)) > available) {
                start += Character.charCount(text.codePointAt(start));
            }
            return start >= text.length() ? "" : ellipsis + text.substring(start);
        }

        private static Object cardId(final View view) {
            return view.getElement().getAttributes().getAttribute(TOOL_CARD_ID);
        }

        /** Fills one card line; outer corners rounded, inner edges squared off. */
        private static void fillToolCardSegment(
                final Graphics2D g,
                final int x,
                final int top,
                final int width,
                final int height,
                final boolean first,
                final boolean last) {
            if (first && last) {
                g.fillRoundRect(x, top, width, height, TOOL_CARD_ARC, TOOL_CARD_ARC);
            } else if (first) {
                g.fillRoundRect(x, top, width, height, TOOL_CARD_ARC, TOOL_CARD_ARC);
                g.fillRect(x, top + height / 2, width, height - height / 2);
            } else if (last) {
                g.fillRoundRect(x, top, width, height, TOOL_CARD_ARC, TOOL_CARD_ARC);
                g.fillRect(x, top, width, height / 2);
            } else {
                g.fillRect(x, top, width, height);
            }
        }

        /**
         * Outlines a card line without crossing glyphs: only the outer corners are rounded and only
         * outer horizontal edges are stroked. Inner seams get side rails alone.
         */
        private static void paintToolCardOutline(
                final Graphics2D g,
                final double x,
                final double y,
                final double width,
                final double height,
                final boolean first,
                final boolean last) {
            final double inset = 0.5;
            final double left = x + inset;
            final double right = x + width - inset;
            final double top = y + inset;
            final double bottom = y + height - inset;
            final double arc = Math.min(TOOL_CARD_ARC, Math.min(width / 2.0, height / 2.0));
            if (first && last) {
                g.draw(new java.awt.geom.RoundRectangle2D.Double(
                        left, top, right - left, bottom - top, arc * 2, arc * 2));
                return;
            }
            final double railTop = first ? top + arc : top - TOOL_CARD_SEAM_OVERLAP;
            final double railBottom = last ? bottom - arc : bottom + TOOL_CARD_SEAM_OVERLAP;
            g.draw(new java.awt.geom.Line2D.Double(left, railTop, left, railBottom));
            g.draw(new java.awt.geom.Line2D.Double(right, railTop, right, railBottom));
            if (first) {
                g.draw(new java.awt.geom.Line2D.Double(left + arc, top, right - arc, top));
                final var corner = new java.awt.geom.Path2D.Double();
                corner.moveTo(left, top + arc);
                corner.quadTo(left, top, left + arc, top);
                g.draw(corner);
                final var mirror = new java.awt.geom.Path2D.Double();
                mirror.moveTo(right - arc, top);
                mirror.quadTo(right, top, right, top + arc);
                g.draw(mirror);
            }
            if (last) {
                g.draw(new java.awt.geom.Line2D.Double(left + arc, bottom, right - arc, bottom));
                final var corner = new java.awt.geom.Path2D.Double();
                corner.moveTo(left, bottom - arc);
                corner.quadTo(left, bottom, left + arc, bottom);
                g.draw(corner);
                final var mirror = new java.awt.geom.Path2D.Double();
                mirror.moveTo(right - arc, bottom);
                mirror.quadTo(right, bottom, right, bottom - arc);
                g.draw(mirror);
            }
        }

        private int paintStatusLabel(
                final Graphics2D g, final Rectangle bounds, final int centerY, final String text, final Color color) {
            final Font font = statusFont();
            g.setFont(font);
            final var metrics = g.getFontMetrics(font);
            final int width = metrics.stringWidth(text);
            final int x = bounds.x + bounds.width - TOOL_CARD_STATUS_RIGHT_PAD - width;
            final int baseline = centerY - metrics.getHeight() / 2 + metrics.getAscent();
            g.setColor(color);
            g.drawString(text, x, baseline);
            return x;
        }

        private Font statusFont() {
            final Element element = getElement();
            final Object family = element.getAttributes().getAttribute(StyleConstants.FontFamily);
            final Object size = element.getAttributes().getAttribute(StyleConstants.FontSize);
            final String name = family instanceof String value ? value : Font.SANS_SERIF;
            final int pixels = size instanceof Number value ? value.intValue() : TOOL_STATUS_FONT_SIZE;
            return new Font(name, Font.PLAIN, Math.max(1, pixels));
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

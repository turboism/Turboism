package dev.turboism.plugin.acp.ui.session;

import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.SwingConstants;

/**
 * Renders one session row in the ACP sidebar with title, optional pin indicator, model, and
 * relative activity stamp while sharing one font family across CJK and Latin glyphs.
 */
public class AcpSessionRowRenderer extends JPanel implements ListCellRenderer<AcpSessionItem> {
    private static final int SESSION_ROW_VERTICAL_INSET = 3;
    private static final int SESSION_TITLE_PADDING = 8;
    private static final int HEADER_HORIZONTAL_GAP = 8;

    /** One family draws both scripts, so Chinese and Latin read at the same visual size. */
    private static final String[] CJK_FAMILIES = {
        "Microsoft YaHei UI",
        "Microsoft YaHei",
        "Microsoft JhengHei UI",
        "Yu Gothic UI",
        "Meiryo UI",
        "Malgun Gothic",
        "PingFang SC",
        "Noto Sans CJK SC",
        "Source Han Sans SC"
    };

    private final transient JLabel title = new JLabel();
    private final transient JLabel model = new JLabel();
    private final transient JLabel stamp = new JLabel();
    private final transient String pinnedBadge;
    private transient int swipeOffsetX;
    private transient float rowAlpha = 1.0F;

    /** Creates a session row renderer using the default pinned badge label. */
    public AcpSessionRowRenderer() {
        this("Pinned");
    }

    /**
     * Creates a session row renderer using a localized pinned badge label.
     *
     * @param pinnedBadge localized pinned tooltip text
     */
    public AcpSessionRowRenderer(final String pinnedBadge) {
        super(new GridLayout(2, 1, 0, 0));
        this.pinnedBadge = pinnedBadge == null || pinnedBadge.isBlank() ? "Pinned" : pinnedBadge;
        setBorder(BorderFactory.createEmptyBorder(
                SESSION_ROW_VERTICAL_INSET, SESSION_TITLE_PADDING, SESSION_ROW_VERTICAL_INSET, SESSION_TITLE_PADDING));
        for (JLabel label : List.of(title, model, stamp)) {
            label.putClientProperty("html.disable", true);
        }
        title.setIconTextGap(5);
        title.setVerticalAlignment(SwingConstants.CENTER);
        title.setFont(rowFont(title.getFont(), Font.PLAIN, title.getFont().getSize2D() + 0.5F));
        model.setVerticalAlignment(SwingConstants.CENTER);
        model.setFont(rowFont(
                model.getFont(), Font.PLAIN, Math.max(10.5F, model.getFont().getSize2D() - 0.5F)));
        stamp.setFont(rowFont(
                stamp.getFont(), Font.PLAIN, Math.max(10F, stamp.getFont().getSize2D() - 1F)));
        stamp.setHorizontalAlignment(SwingConstants.TRAILING);
        stamp.setVerticalAlignment(SwingConstants.CENTER);
        final JPanel topHalf = new JPanel(new BorderLayout(HEADER_HORIZONTAL_GAP, 0));
        topHalf.setOpaque(false);
        topHalf.add(title, BorderLayout.CENTER);
        topHalf.add(stamp, BorderLayout.EAST);
        final JPanel bottomHalf = new JPanel(new BorderLayout());
        bottomHalf.setOpaque(false);
        bottomHalf.add(model, BorderLayout.CENTER);
        add(topHalf);
        add(bottomHalf);
    }

    private static Font rowFont(final Font base, final int style, final float size) {
        if (drawsCjkNatively(base)) return base.deriveFont(style, size);
        for (String family : CJK_FAMILIES) {
            final Font candidate = new Font(family, style, 12).deriveFont(size);
            if (candidate.getFamily().equalsIgnoreCase(Font.DIALOG)) continue;
            if (candidate.canDisplayUpTo("猫") != -1) continue;
            return candidate;
        }
        return base.deriveFont(style, size);
    }

    private static boolean drawsCjkNatively(final Font font) {
        final String family = font.getFamily();
        if (family.equalsIgnoreCase(Font.DIALOG)
                || family.equalsIgnoreCase(Font.DIALOG_INPUT)
                || family.equalsIgnoreCase(Font.SANS_SERIF)
                || family.equalsIgnoreCase(Font.SERIF)
                || family.equalsIgnoreCase(Font.MONOSPACED)) {
            return false;
        }
        return font.canDisplayUpTo("猫") == -1;
    }

    /**
     * Returns the session title label component.
     *
     * @return title label
     */
    public JLabel titleLabel() {
        return title;
    }

    /**
     * Returns the session model subtitle label component.
     *
     * @return model label
     */
    public JLabel modelLabel() {
        return model;
    }

    /**
     * Returns the session timestamp label component.
     *
     * @return timestamp label
     */
    public JLabel stampLabel() {
        return stamp;
    }

    @Override
    public Component getListCellRendererComponent(
            final JList<? extends AcpSessionItem> list,
            final AcpSessionItem value,
            final int index,
            final boolean selected,
            final boolean focus) {
        if (list instanceof AcpAnimatedSessionList animated) {
            swipeOffsetX = animated.swipeOffsetForRow(index);
            rowAlpha = animated.alphaForRow(index);
        } else {
            swipeOffsetX = 0;
            rowAlpha = 1.0F;
        }
        final String modelName = value.model();
        final boolean hasModel = !modelName.isBlank();
        final Color titleColor = selected ? list.getSelectionForeground() : list.getForeground();
        final Color stampColor = selected ? list.getSelectionForeground() : AcpChatTheme.secondaryInk();
        final Color modelColor = selected ? list.getSelectionBackground() : AcpChatTheme.secondaryInk();
        title.setText(value.label());
        title.setIcon(value.pinned() ? AcpIcons.pin(selected ? titleColor : AcpChatTheme.accent()) : null);
        model.setVisible(hasModel);
        model.setText(hasModel ? modelName : "");
        stamp.setText(value.dateTime());
        setOpaque(!(list instanceof AcpAnimatedSessionList));
        setBackground(selected ? list.getSelectionBackground() : list.getBackground());
        title.setForeground(titleColor);
        model.setForeground(modelColor);
        stamp.setForeground(stampColor);
        setToolTipText((value.pinned() ? pinnedBadge + " · " : "")
                + value.label()
                + (hasModel ? " · " + modelName : "")
                + (value.stamp().isBlank() ? "" : " · " + value.stamp()));
        getAccessibleContext().setAccessibleName(getToolTipText());
        return this;
    }

    @Override
    protected void paintChildren(final Graphics graphics) {
        if (swipeOffsetX == 0 && rowAlpha >= 0.999F) {
            super.paintChildren(graphics);
            return;
        }
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            if (rowAlpha < 0.999F) {
                g.setComposite(
                        AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0.0F, Math.min(1.0F, rowAlpha))));
            }
            if (swipeOffsetX != 0) {
                g.translate(swipeOffsetX, 0);
            }
            super.paintChildren(g);
        } finally {
            g.dispose();
        }
    }
}

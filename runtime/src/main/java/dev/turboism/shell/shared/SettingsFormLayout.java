package dev.turboism.shell.shared;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Map;
import java.util.TreeMap;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JViewport;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;

/** Width-aware settings rows; narrow pages place inputs below their captions. */
public final class SettingsFormLayout extends GridBagLayout {
    private static final int GAP = 12;
    private static final int TRAILING_GAP = 6;
    private static final int MAX_COLUMNS = 3;
    private static final int SIDE_BY_SIDE_MIN_WIDTH = 480;
    private static final int CAPTION_WIDTH_NUMERATOR = 2;
    private static final int CAPTION_WIDTH_DENOMINATOR = 5;

    /** Row width assumed before the page viewport has been laid out once. */
    private static final int FALLBACK_WIDTH = 600;

    /**
     * Replaces every grid-bag form in the subtree, including the content panels nested inside
     * collapsible sections.
     *
     * <p>A plain grid bag squeezes the rows of a container narrower than its unwrapped minimum to
     * zero size, so one long caption inside a section hides every control next to it. The
     * width-aware layout keeps those rows readable.</p>
     * @param form the form
     */
    public static void install(final Container form) {
        if (form.getLayout() instanceof GridBagLayout previous) {
            final SettingsFormLayout layout = new SettingsFormLayout();
            for (Component child : form.getComponents()) {
                layout.setConstraints(child, previous.getConstraints(child));
            }
            form.setLayout(layout);
        }
        for (Component child : form.getComponents()) {
            if (child instanceof Container nested) install(nested);
        }
    }

    @Override
    public Dimension preferredLayoutSize(final Container parent) {
        return arrange(parent, widthOf(parent), false);
    }

    @Override
    public Dimension minimumLayoutSize(final Container parent) {
        return new Dimension(0, preferredLayoutSize(parent).height);
    }

    @Override
    public void layoutContainer(final Container parent) {
        arrange(parent, parent.getWidth(), true);
    }

    /**
     * The width this form lays its rows out at.
     *
     * <p>A form nested inside a collapsible section has no viewport as a direct parent, so the
     * walk continues up the ancestor chain and reserves the horizontal insets of every container
     * in between. Without that reservation the nested form would size itself from the full page
     * width and demand more room than the section can give.</p>
     */
    private static int widthOf(final Container parent) {
        if (parent.getWidth() > 0) return parent.getWidth();
        int reserved = 0;
        for (Container ancestor = parent.getParent(); ancestor != null; ancestor = ancestor.getParent()) {
            if (ancestor instanceof JViewport viewport) {
                final int extent = viewport.getExtentSize().width;
                if (extent > 0) return Math.max(1, extent - reserved);
                break;
            }
            final Insets insets = ancestor.getInsets();
            reserved += insets.left + insets.right;
        }
        return FALLBACK_WIDTH;
    }

    private Dimension arrange(final Container parent, final int width, final boolean place) {
        final Insets insets = parent.getInsets();
        final int available = Math.max(1, width - insets.left - insets.right - GAP);
        final Map<Integer, Component[]> rows = new TreeMap<>();
        for (Component child : parent.getComponents()) {
            final var constraints = getConstraints(child);
            if (constraints.weighty > 0 || !child.isVisible()) continue;
            final int column = Math.min(MAX_COLUMNS - 1, Math.max(0, constraints.gridx));
            rows.computeIfAbsent(constraints.gridy, ignored -> new Component[MAX_COLUMNS])[column] = child;
        }
        int y = insets.top + GAP / 2;
        for (Component[] row : rows.values()) {
            final Component caption = row[0];
            final Component input = row[1];
            final Component trailing = row[2];
            final boolean hasInput = input != null
                    && !(input instanceof JLabel label
                            && (label.getText() == null || label.getText().isEmpty()));
            final boolean hasTrailing = trailing != null;
            final boolean hasRight = hasInput || hasTrailing;
            final boolean sideBySide = hasRight && available >= SIDE_BY_SIDE_MIN_WIDTH;
            final int trailingWidth = hasTrailing ? Math.max(1, trailing.getPreferredSize().width) : 0;
            final int trailingReserve = hasTrailing ? trailingWidth + (hasInput ? TRAILING_GAP : 0) : 0;
            final int captionWidth;
            final int inputWidth;
            if (!sideBySide) {
                captionWidth = available;
                inputWidth = hasInput ? Math.max(1, available - trailingReserve) : 0;
            } else if (caption instanceof JCheckBox) {
                final int maxAccessoryWidth = available * CAPTION_WIDTH_NUMERATOR / CAPTION_WIDTH_DENOMINATOR;
                final int rawInputWidth = hasInput ? Math.max(1, input.getPreferredSize().width) : 0;
                final int rightWidth = Math.min(rawInputWidth + trailingReserve, maxAccessoryWidth);
                inputWidth = hasInput ? Math.max(1, rightWidth - trailingReserve) : 0;
                captionWidth = Math.max(1, available - rightWidth - GAP);
            } else {
                captionWidth = available * CAPTION_WIDTH_NUMERATOR / CAPTION_WIDTH_DENOMINATOR;
                final int rightArea = Math.max(1, available - captionWidth - GAP);
                inputWidth = hasInput ? Math.max(1, rightArea - trailingReserve) : 0;
            }
            final int captionHeight = heightAtWidth(caption, captionWidth);
            final int inputHeight = hasInput ? heightAtWidth(input, inputWidth) : 0;
            final int trailingHeight = hasTrailing ? trailing.getPreferredSize().height : 0;
            final int rightHeight = Math.max(inputHeight, trailingHeight);
            final int rowHeight = sideBySide
                    ? Math.max(captionHeight, rightHeight)
                    : captionHeight + (hasRight ? GAP / 2 + rightHeight : 0);
            if (place) {
                if (caption != null) caption.setBounds(insets.left + GAP / 2, y, captionWidth, captionHeight);
                final int rightStartX = insets.left + GAP / 2 + (sideBySide ? captionWidth + GAP : 0);
                final int rightY = y + (sideBySide ? 0 : captionHeight + GAP / 2);
                if (hasInput) {
                    input.setBounds(rightStartX, rightY, inputWidth, inputHeight);
                } else if (input != null) {
                    input.setBounds(0, y, 0, 0);
                }
                if (hasTrailing) {
                    final int trailingX = hasInput ? rightStartX + inputWidth + TRAILING_GAP : rightStartX;
                    final int trailingY = rightY + Math.max(0, (rightHeight - trailingHeight) / 2);
                    trailing.setBounds(trailingX, trailingY, trailingWidth, trailingHeight);
                }
            }
            y += rowHeight + GAP;
        }
        return new Dimension(width, y + insets.bottom);
    }

    private static int heightAtWidth(final Component child, final int width) {
        if (child == null) return 0;
        if (child instanceof JLabel || child instanceof JCheckBox) {
            final JComponent component = (JComponent) child;
            final String text = child instanceof JLabel label ? label.getText() : ((JCheckBox) child).getText();
            if (text != null && !text.isEmpty()) {
                if (component.getClientProperty(BasicHTML.propertyKey) == null) {
                    // Keep the original caption and accessible name, including literal <, > and &.
                    BasicHTML.updateRenderer(
                            component,
                            "<html>"
                                    + text.replace("&", "&amp;")
                                            .replace("<", "&lt;")
                                            .replace(">", "&gt;")
                                            .replace("\n", "<br>")
                                    + "</html>");
                }
                final Object renderer = component.getClientProperty(BasicHTML.propertyKey);
                if (renderer instanceof View view) {
                    final int overhead = Math.max(
                            0,
                            component.getPreferredSize().width - (int) Math.ceil(view.getPreferredSpan(View.X_AXIS)));
                    view.setSize(Math.max(1, width - overhead), 0);
                }
            }
        }
        return child.getPreferredSize().height;
    }
}

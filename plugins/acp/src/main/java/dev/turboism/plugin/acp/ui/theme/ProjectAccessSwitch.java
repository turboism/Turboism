package dev.turboism.plugin.acp.ui.theme;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JToggleButton;

/** Keeps the mode legible without color and reserves space for both localized labels. */
public final class ProjectAccessSwitch extends JToggleButton {
    private static final int SIDE_PADDING = 9;
    private static final int VERTICAL_PADDING = 4;
    private static final int DOT_GAP = 6;
    private static final int DOT_INSET = 6;
    private static final int FOCUS_INSET = 2;
    private final transient String read;
    private final transient String write;
    private final transient AcpMotion.Track position = new AcpMotion.Track(0.0);

    /**
     * Creates a toggle switch displaying localized read and write access labels.
     *
     * @param read label shown in read-only mode
     * @param write label shown in read-write mode
     */
    public ProjectAccessSwitch(final String read, final String write) {
        this.read = read;
        this.write = write;
        setContentAreaFilled(false);
        setOpaque(false);
        setBorderPainted(false);
        setFocusPainted(false);
        addItemListener(event -> updateMode());
        updateMode();
    }

    private void updateMode() {
        setText(isSelected() ? write : read);
        setBackground(isSelected() ? AcpChatTheme.accessWrite() : AcpChatTheme.accessRead());
        setForeground(Color.WHITE);
        final double target = isSelected() ? 1.0 : 0.0;
        if (!isShowing() || AcpMotion.isReduceMotion()) position.snapTo(target);
        else
            position.animateTo(
                    target, AcpMotion.TAB_PILL_KEYBOARD_MS, AcpMotion.EASE_IN_OUT, this::repaint, this::repaint);
    }

    @Override
    public Dimension getPreferredSize() {
        final var metrics = getFontMetrics(getFont());
        final int height = metrics.getHeight() + VERTICAL_PADDING * 2;
        final int textWidth = Math.max(metrics.stringWidth(read), metrics.stringWidth(write));
        return new Dimension(textWidth + SIDE_PADDING * 2 + DOT_GAP + height - DOT_INSET * 2, height);
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final int height = getHeight();
            final int width = getWidth();
            final int dot = height - DOT_INSET * 2;
            final Color modeColor = isSelected() ? AcpChatTheme.accessWrite() : AcpChatTheme.accessRead();
            g.setColor(getModel().isPressed() ? modeColor.darker() : modeColor);
            g.fillRoundRect(0, 0, width, height, height, height);
            g.setColor(Color.WHITE);
            if (hasFocus()) {
                g.drawRoundRect(
                        FOCUS_INSET, FOCUS_INSET, width - FOCUS_INSET * 2, height - FOCUS_INSET * 2, height, height);
            }
            final double progress = position.value();
            final int travel = width - SIDE_PADDING * 2 - dot;
            g.fillOval(SIDE_PADDING + (int) Math.round(progress * travel), DOT_INSET, dot, dot);
            final var metrics = g.getFontMetrics();
            final int offset = isSelected() ? -dot - DOT_GAP : dot + DOT_GAP;
            final float opacity = (float) (isSelected() ? progress : 1.0 - progress);
            g.setComposite(java.awt.AlphaComposite.SrcOver.derive(opacity * opacity));
            g.drawString(
                    getText(),
                    (width + offset - metrics.stringWidth(getText())) / 2,
                    (height - metrics.getHeight()) / 2 + metrics.getAscent());
        } finally {
            g.dispose();
        }
    }
}

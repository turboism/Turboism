package dev.turboism.plugin.acp;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JToggleButton;

/** Keeps the mode legible without color and reserves space for both localized labels. */
final class ProjectAccessSwitch extends JToggleButton {
    private static final Color READ_COLOR = new Color(0x16774C);
    private static final Color WRITE_COLOR = new Color(0xB74B06);
    private static final int SIDE_PADDING = 9;
    private static final int VERTICAL_PADDING = 4;
    private static final int DOT_GAP = 6;
    private static final int DOT_INSET = 6;
    private static final int FOCUS_INSET = 2;
    private final String read;
    private final String write;
    private final AcpMotion.Track position = new AcpMotion.Track(0.0);

    ProjectAccessSwitch(final String read, final String write) {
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
        setBackground(isSelected() ? WRITE_COLOR : READ_COLOR);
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
            final Color modeColor = isSelected() ? WRITE_COLOR : READ_COLOR;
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

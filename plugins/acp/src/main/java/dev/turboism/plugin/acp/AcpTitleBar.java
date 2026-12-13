package dev.turboism.plugin.acp;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Keeps window actions separate from conversation controls on the shared application surface. */
final class AcpTitleBar extends JPanel {
    private static final int EDGE = 5;
    private static final int CORNER = 12;
    private static final int HEIGHT = 46;
    private static final int CONTROL = 34;
    private static final int LOGO = 26;
    private static final float TITLE_SIZE = 15F;
    private static final int GAP = 8;
    private static final int DOUBLE_CLICK = 2;
    private static final String TITLE = "window.agent-title";
    private static final String NAME = "turboism-acp.title-bar";
    private static final String RESTORE = "window.restore";
    private final PluginLocalization localization;
    private final JButton maximize;
    private final JLabel title;

    AcpTitleBar(final PluginLocalization localization, final JButton reload, final JButton settings) {
        super(new BorderLayout());
        this.localization = localization;
        setName(NAME);
        setBorder(BorderFactory.createEmptyBorder(0, CORNER, 0, 0));
        title = new JLabel(localization.text(TITLE));
        title.setFont(title.getFont()
                .deriveFont(Font.BOLD, Math.max(TITLE_SIZE, title.getFont().getSize2D())));
        final Image logo = TurboismWindowFactory.windowIcon();
        if (logo != null) title.setIcon(new ImageIcon(logo.getScaledInstance(LOGO, LOGO, Image.SCALE_SMOOTH)));
        title.setIconTextGap(GAP);
        add(title, BorderLayout.CENTER);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, (HEIGHT - CONTROL) / 2));
        final Dimension size = new Dimension(CONTROL, CONTROL);
        reload.setPreferredSize(size);
        settings.setPreferredSize(size);
        actions.add(reload);
        actions.add(settings);
        actions.add(javax.swing.Box.createHorizontalStrut(GAP));
        actions.add(control(Glyph.MINIMIZE));
        maximize = control(Glyph.MAXIMIZE);
        actions.add(maximize);
        actions.add(control(Glyph.CLOSE));
        add(actions, BorderLayout.EAST);
    }

    void install(final JFrame frame, final JPanel content) {
        final MouseAdapter move = new Move(frame);
        title.addMouseListener(move);
        title.addMouseMotionListener(move);
        addMouseListener(move);
        addMouseMotionListener(move);
        final MouseAdapter resize = new Resize(frame);
        content.setBorder(BorderFactory.createEmptyBorder(EDGE, EDGE, EDGE, EDGE));
        content.addMouseListener(resize);
        content.addMouseMotionListener(resize);
        frame.addWindowStateListener(event -> {
            final boolean full = maximized(frame);
            maximize.setIcon(full ? Glyph.RESTORE : Glyph.MAXIMIZE);
            label(maximize, full ? RESTORE : Glyph.MAXIMIZE.key);
            content.setCursor(Cursor.getDefaultCursor());
        });
    }

    private JButton control(final Glyph glyph) {
        final JButton button = new JButton(glyph);
        AcpThemeControls.styleButton(button, AcpThemeControls.ButtonVariant.GHOST);
        button.setPreferredSize(new Dimension(HEIGHT, CONTROL));
        label(button, glyph.key);
        button.addActionListener(event -> {
            if (!(SwingUtilities.getWindowAncestor(this) instanceof JFrame frame)) return;
            switch (glyph) {
                case MINIMIZE -> frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED);
                case MAXIMIZE, RESTORE -> toggle(frame);
                case CLOSE -> frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
            }
        });
        return button;
    }

    private void label(final JButton button, final String key) {
        final String text = localization.text(key);
        button.setToolTipText(text);
        button.getAccessibleContext().setAccessibleName(text);
    }

    private static boolean maximized(final Frame frame) {
        return (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
    }

    private static void toggle(final JFrame frame) {
        frame.setExtendedState(maximized(frame) ? Frame.NORMAL : Frame.MAXIMIZED_BOTH);
    }

    private enum Glyph implements Icon {
        MINIMIZE("window.minimize"),
        MAXIMIZE("window.maximize"),
        RESTORE(AcpTitleBar.RESTORE),
        CLOSE("window.close");

        private static final int SIZE = 12;
        private static final int LAST = SIZE - 1;
        private static final int OFFSET = 3;
        private final String key;

        Glyph(final String key) {
            this.key = key;
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }

        @Override
        public void paintIcon(final Component owner, final Graphics graphics, final int x, final int y) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.translate(x, y);
                g.setColor(AcpChatTheme.foreground());
                switch (this) {
                    case MINIMIZE -> g.drawLine(0, SIZE / 2, LAST, SIZE / 2);
                    case MAXIMIZE -> g.drawRect(0, 0, LAST, LAST);
                    case RESTORE -> {
                        g.drawRect(0, OFFSET, LAST - OFFSET, LAST - OFFSET);
                        g.drawLine(OFFSET, OFFSET, OFFSET, 0);
                        g.drawLine(OFFSET, 0, LAST, 0);
                        g.drawLine(LAST, 0, LAST, LAST - OFFSET);
                        g.drawLine(LAST, LAST - OFFSET, LAST - OFFSET, LAST - OFFSET);
                    }
                    case CLOSE -> {
                        g.drawLine(0, 0, LAST, LAST);
                        g.drawLine(0, LAST, LAST, 0);
                    }
                }
            } finally {
                g.dispose();
            }
        }
    }

    private static final class Move extends MouseAdapter {
        private final JFrame frame;
        private Point offset;

        Move(final JFrame frame) {
            this.frame = frame;
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == DOUBLE_CLICK) toggle(frame);
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            if (SwingUtilities.isLeftMouseButton(event)) {
                offset = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), frame);
            }
        }

        @Override
        public void mouseDragged(final MouseEvent event) {
            if (offset == null || maximized(frame)) return;
            frame.setLocation(event.getXOnScreen() - offset.x, event.getYOnScreen() - offset.y);
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            offset = null;
        }
    }

    private static final class Resize extends MouseAdapter {
        private final JFrame frame;
        private Rectangle start;
        private Point press;
        private int cursor;

        Resize(final JFrame frame) {
            this.frame = frame;
        }

        private int direction(final MouseEvent event) {
            if (maximized(frame) || !frame.isResizable()) return Cursor.DEFAULT_CURSOR;
            final int x = event.getX();
            final int y = event.getY();
            final int right = event.getComponent().getWidth() - x;
            final int bottom = event.getComponent().getHeight() - y;
            if (x >= EDGE && right > EDGE && y >= EDGE && bottom > EDGE) return Cursor.DEFAULT_CURSOR;
            if (y < CORNER)
                return x < CORNER
                        ? Cursor.NW_RESIZE_CURSOR
                        : right <= CORNER ? Cursor.NE_RESIZE_CURSOR : Cursor.N_RESIZE_CURSOR;
            if (bottom <= CORNER)
                return x < CORNER
                        ? Cursor.SW_RESIZE_CURSOR
                        : right <= CORNER ? Cursor.SE_RESIZE_CURSOR : Cursor.S_RESIZE_CURSOR;
            return x < EDGE ? Cursor.W_RESIZE_CURSOR : Cursor.E_RESIZE_CURSOR;
        }

        @Override
        public void mouseMoved(final MouseEvent event) {
            event.getComponent().setCursor(Cursor.getPredefinedCursor(direction(event)));
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            if (start == null) event.getComponent().setCursor(Cursor.getDefaultCursor());
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            cursor = direction(event);
            if (cursor == Cursor.DEFAULT_CURSOR || !SwingUtilities.isLeftMouseButton(event)) return;
            start = frame.getBounds();
            press = event.getLocationOnScreen();
        }

        @Override
        public void mouseDragged(final MouseEvent event) {
            if (start == null) return;
            final int dx = event.getXOnScreen() - press.x;
            final int dy = event.getYOnScreen() - press.y;
            frame.setBounds(resized(start, frame.getMinimumSize(), cursor, dx, dy));
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            start = null;
            event.getComponent().setCursor(Cursor.getDefaultCursor());
        }
    }

    /** The opposite edge stays fixed when the window reaches its minimum size. */
    static Rectangle resized(final Rectangle start, final Dimension min, final int cursor, final int dx, final int dy) {
        final boolean west = cursor == Cursor.W_RESIZE_CURSOR
                || cursor == Cursor.NW_RESIZE_CURSOR
                || cursor == Cursor.SW_RESIZE_CURSOR;
        final boolean east = cursor == Cursor.E_RESIZE_CURSOR
                || cursor == Cursor.NE_RESIZE_CURSOR
                || cursor == Cursor.SE_RESIZE_CURSOR;
        final boolean north = cursor == Cursor.N_RESIZE_CURSOR
                || cursor == Cursor.NW_RESIZE_CURSOR
                || cursor == Cursor.NE_RESIZE_CURSOR;
        final boolean south = cursor == Cursor.S_RESIZE_CURSOR
                || cursor == Cursor.SW_RESIZE_CURSOR
                || cursor == Cursor.SE_RESIZE_CURSOR;
        final int width = Math.max(min.width, start.width + (west ? -dx : east ? dx : 0));
        final int height = Math.max(min.height, start.height + (north ? -dy : south ? dy : 0));
        return new Rectangle(
                west ? start.x + start.width - width : start.x,
                north ? start.y + start.height - height : start.y,
                width,
                height);
    }
}

package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Keeps window actions separate from conversation controls on the shared application surface. */
public final class AcpTitleBar extends JPanel {
    private static final int EDGE = 5;
    private static final int CORNER = 12;
    private static final int RESIZE_GRIP = 12;
    /** Title bar preferred height in pixels. */
    public static final int HEIGHT = 46;
    /** Square dimension in pixels for title bar icon controls. */
    public static final int CONTROL = 34;

    private static final int GAP = 8;
    private static final int DOUBLE_CLICK = 2;
    private static final String NAME = "turboism-acp.title-bar";
    private static final String PROJECT_LABEL_NAME = "turboism-acp.active-project";
    private static final String TARGET_PROJECT_KEY = "window.target-project";
    private static final String RESTORE = "window.restore";
    private static final String CONTROL_CHARS_REGEX = "[\\r\\n\\t]+";
    private static final String SPACE = " ";
    private static final String EMPTY = "";
    private static final int PROJECT_LEFT_INSET = 4;
    private final transient PluginLocalization localization;
    private final transient JLabel projectLabel = new JLabel();
    private final transient JButton minimize;
    private final transient JButton maximize;
    private final transient JButton close;
    private transient boolean hasActiveProject;

    /**
     * Creates a title bar with reload and settings buttons.
     *
     * @param localization plugin localization bundle
     * @param reload reload button
     * @param settings settings button
     */
    public AcpTitleBar(final PluginLocalization localization, final JButton reload, final JButton settings) {
        this(localization, null, reload, settings);
    }

    /**
     * Creates a title bar with optional export, reload, and settings buttons.
     *
     * @param localization plugin localization bundle
     * @param export optional export button
     * @param reload reload button
     * @param settings settings button
     */
    public AcpTitleBar(
            final PluginLocalization localization, final JButton export, final JButton reload, final JButton settings) {
        super(new BorderLayout());
        this.localization = localization;
        setName(NAME);
        setBorder(BorderFactory.createEmptyBorder(0, CORNER, 0, 0));
        setPreferredSize(new Dimension(0, HEIGHT));
        projectLabel.setName(PROJECT_LABEL_NAME);
        projectLabel.setBorder(BorderFactory.createEmptyBorder(0, PROJECT_LEFT_INSET, 0, GAP));
        setActiveProject(EMPTY);
        add(projectLabel, BorderLayout.CENTER);
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, (HEIGHT - CONTROL) / 2));
        final Dimension size = new Dimension(CONTROL, CONTROL);
        if (export != null) {
            export.setPreferredSize(size);
            actions.add(export);
        }
        reload.setPreferredSize(size);
        settings.setPreferredSize(size);
        actions.add(reload);
        actions.add(settings);
        actions.add(javax.swing.Box.createHorizontalStrut(GAP));
        minimize = control(Glyph.MINIMIZE);
        maximize = control(Glyph.MAXIMIZE);
        close = control(Glyph.CLOSE);
        actions.add(minimize);
        actions.add(maximize);
        actions.add(close);
        add(actions, BorderLayout.EAST);
    }

    /**
     * Updates the target Cubism project name displayed in the title bar.
     *
     * @param projectName active Cubism project name, or empty when none is open
     */
    public void setActiveProject(final String projectName) {
        final String cleaned = projectName == null
                ? EMPTY
                : projectName.replaceAll(CONTROL_CHARS_REGEX, SPACE).strip();
        hasActiveProject = !cleaned.isEmpty();
        final String display = hasActiveProject ? localization.format(TARGET_PROJECT_KEY, cleaned) : EMPTY;
        projectLabel.setText(display);
        projectLabel.setToolTipText(hasActiveProject ? display : null);
        projectLabel.getAccessibleContext().setAccessibleName(display);
        refreshTheme();
    }

    /** Refreshes theme-dependent colors on the title bar project indicator. */
    public void refreshTheme() {
        projectLabel.setForeground(hasActiveProject ? AcpChatTheme.ink() : AcpChatTheme.secondaryInk());
    }

    /**
     * Installs drag-to-move, edge-resize, and window-control listeners onto a frame.
     *
     * @param frame target undecorated frame
     * @param content inner content panel receiving edge resize borders
     * @param outer optional outer shadow container
     * @param extraDragTargets additional components that drag the frame
     */
    public void install(
            final JFrame frame, final JPanel content, final Component outer, final Component... extraDragTargets) {
        frame.setMaximizedBounds(
                dev.turboism.sdk.ui.window.TurboismWindowBounds.workArea(frame.getGraphicsConfiguration()));
        minimize.addActionListener(event -> frame.setExtendedState(frame.getExtendedState() | Frame.ICONIFIED));
        maximize.addActionListener(event -> toggle(frame));
        close.addActionListener(event -> frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING)));
        final MouseAdapter move = new Move(frame);
        addMouseListener(move);
        addMouseMotionListener(move);
        projectLabel.addMouseListener(move);
        projectLabel.addMouseMotionListener(move);
        for (Component target : extraDragTargets) {
            if (target != null) {
                target.addMouseListener(move);
                target.addMouseMotionListener(move);
            }
        }
        final MouseAdapter resize = new Resize(frame);
        content.setBorder(BorderFactory.createEmptyBorder(EDGE, EDGE, EDGE, EDGE));
        installResize(content, resize);
        if (outer != null) {
            installResize(outer, resize);
        }
        frame.addWindowStateListener(event -> {
            final boolean full = maximized(frame);
            maximize.setIcon(full ? Glyph.RESTORE : Glyph.MAXIMIZE);
            label(maximize, localization.text(full ? RESTORE : Glyph.MAXIMIZE.key));
            content.setCursor(Cursor.getDefaultCursor());
            if (outer != null) {
                outer.setCursor(Cursor.getDefaultCursor());
            }
        });
    }

    private static void installResize(final Component target, final MouseAdapter resize) {
        target.addMouseListener(resize);
        target.addMouseMotionListener(resize);
    }

    /**
     * Builds a draggable header bar with title and close button for a dialog.
     *
     * @param dialog target undecorated dialog
     * @param language plugin localization bundle
     * @return configured dialog header panel
     */
    public static JPanel dialogHeader(final JDialog dialog, final PluginLocalization language) {
        final JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(0, CORNER, 0, 0));
        header.setPreferredSize(new Dimension(0, HEIGHT));
        final JLabel heading = new JLabel(dialog.getTitle());
        heading.setFont(heading.getFont().deriveFont(java.awt.Font.BOLD));
        header.add(heading, BorderLayout.CENTER);
        final JButton dismiss = control(Glyph.CLOSE, language);
        dismiss.addActionListener(event -> dialog.dispose());
        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, (HEIGHT - CONTROL) / 2));
        actions.add(dismiss);
        header.add(actions, BorderLayout.EAST);
        final Move move = new Move(dialog);
        header.addMouseListener(move);
        header.addMouseMotionListener(move);
        return header;
    }

    private JButton control(final Glyph glyph) {
        return control(glyph, localization);
    }

    private static JButton control(final Glyph glyph, final PluginLocalization language) {
        final JButton button = new JButton(glyph);
        AcpThemeControls.styleButton(button, AcpThemeControls.ButtonVariant.GHOST);
        button.setPreferredSize(new Dimension(HEIGHT, CONTROL));
        label(button, language.text(glyph.key));
        return button;
    }

    private static void label(final JButton button, final String text) {
        button.setToolTipText(text);
        button.getAccessibleContext().setAccessibleName(text);
    }

    private static boolean maximized(final Frame frame) {
        return (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
    }

    /**
     * Keeps native maximize and restore behavior while confining the frame to the work area.
     *
     * @param frame target frame to toggle
     */
    public static void toggle(final JFrame frame) {
        if (maximized(frame)) {
            frame.setExtendedState(Frame.NORMAL);
            return;
        }
        frame.setMaximizedBounds(
                dev.turboism.sdk.ui.window.TurboismWindowBounds.workArea(frame.getGraphicsConfiguration()));
        frame.setExtendedState(Frame.MAXIMIZED_BOTH);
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
        private final Window frame;
        private Point offset;

        public Move(final Window frame) {
            this.frame = frame;
        }

        @Override
        public void mouseClicked(final MouseEvent event) {
            if (frame instanceof JFrame owner
                    && SwingUtilities.isLeftMouseButton(event)
                    && event.getClickCount() == DOUBLE_CLICK) toggle(owner);
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            if (SwingUtilities.isLeftMouseButton(event)) {
                offset = SwingUtilities.convertPoint(event.getComponent(), event.getPoint(), frame);
            }
        }

        @Override
        public void mouseDragged(final MouseEvent event) {
            if (offset == null || frame instanceof Frame owner && maximized(owner)) return;
            frame.setLocation(event.getXOnScreen() - offset.x, event.getYOnScreen() - offset.y);
        }

        @Override
        public void mouseReleased(final MouseEvent event) {
            final boolean dragged = offset != null;
            offset = null;
            if (dragged && frame instanceof JFrame owner && !maximized(owner)) {
                owner.setMaximizedBounds(
                        dev.turboism.sdk.ui.window.TurboismWindowBounds.workArea(owner.getGraphicsConfiguration()));
            }
        }
    }

    private static final class Resize extends MouseAdapter {
        private final JFrame frame;
        private Rectangle start;
        private Point press;
        private int cursor;

        public Resize(final JFrame frame) {
            this.frame = frame;
        }

        private int direction(final MouseEvent event) {
            if (maximized(frame) || !frame.isResizable()) return Cursor.DEFAULT_CURSOR;
            final int x = event.getX();
            final int y = event.getY();
            final int right = event.getComponent().getWidth() - x;
            final int bottom = event.getComponent().getHeight() - y;
            if (x >= RESIZE_GRIP && right > RESIZE_GRIP && y >= RESIZE_GRIP && bottom > RESIZE_GRIP)
                return Cursor.DEFAULT_CURSOR;
            if (y < CORNER)
                return x < CORNER
                        ? Cursor.NW_RESIZE_CURSOR
                        : right <= CORNER ? Cursor.NE_RESIZE_CURSOR : Cursor.N_RESIZE_CURSOR;
            if (bottom <= CORNER)
                return x < CORNER
                        ? Cursor.SW_RESIZE_CURSOR
                        : right <= CORNER ? Cursor.SE_RESIZE_CURSOR : Cursor.S_RESIZE_CURSOR;
            return x < RESIZE_GRIP ? Cursor.W_RESIZE_CURSOR : Cursor.E_RESIZE_CURSOR;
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

    /**
     * Computes resized bounds while keeping the opposite edge fixed at minimum size.
     *
     * @param start initial window bounds before dragging
     * @param min minimum allowed window dimensions
     * @param cursor active AWT resize cursor constant
     * @param dx horizontal drag delta in pixels
     * @param dy vertical drag delta in pixels
     * @return updated window bounds
     */
    public static Rectangle resized(
            final Rectangle start, final Dimension min, final int cursor, final int dx, final int dy) {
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

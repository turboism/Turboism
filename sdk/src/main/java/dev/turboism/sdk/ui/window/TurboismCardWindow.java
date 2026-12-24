package dev.turboism.sdk.ui.window;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.LayoutManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;

/**
 * Reusable frameless rounded card window for multi-page onboarding guides and release notes.
 *
 * <p>Corner chevron buttons and arrow keys switch pages, centered dots indicate position, and user
 * dismissals (close button, window close, Escape, or advancing past the last page) notify
 * {@code onDismissed} at most once per {@link #show()} cycle. Calling {@link #dispose()} tears down
 * the window without firing {@code onDismissed}. All operations degrade cleanly in headless JVMs.</p>
 */
public final class TurboismCardWindow {

    /** Default card width in pixels matching Turboism's startup guide. */
    public static final int CARD_WIDTH = 660;

    /** Default card height in pixels matching Turboism's startup guide. */
    public static final int CARD_HEIGHT = 510;

    private static final int CARD_ARC = 18;
    private static final int CARD_PADDING = 24;
    private static final int SECTION_GAP = 12;
    private static final int ARROW_SIZE = 40;
    private static final int CLOSE_SIZE = 28;
    private static final int DOT_DIAMETER = 7;
    private static final int DOT_GAP = 7;
    private static final float TITLE_FONT_SIZE = 16f;
    private static final float STROKE_WIDTH = 1.8f;
    private static final double GLYPH_RADIUS_DIVISOR = 6.0;
    private static final double CENTER_DIVISOR = 2.0;
    private static final Color CARD = new Color(0xFFFFFF);
    private static final Color CARD_BORDER = new Color(0xD8DEE8);
    private static final Color CARD_BACKDROP = new Color(0xF1F3F7);
    private static final Color TITLE_COLOR = new Color(0x1F2937);
    private static final Color MUTED_COLOR = new Color(0x6B7280);
    private static final Color ARROW_COLOR = new Color(0x44506A);
    private static final Color DISABLED_COLOR = new Color(0xC9CFDA);
    private static final Color DOT_COLOR = new Color(0x2F6FED);
    private static final Color DOT_IDLE_COLOR = new Color(0xD3D9E3);
    private static final Color HOVER_COLOR = new Color(47, 111, 237, 26);
    private static final Color TRANSPARENT = new Color(0, 0, 0, 0);
    private static final String ACTION_PREVIOUS = "turboism-card-previous";
    private static final String ACTION_NEXT = "turboism-card-next";
    private static final String ACTION_CLOSE = "turboism-card-close";

    /**
     * Localized tooltips and accessible names for card window controls.
     *
     * @param closeTooltip tooltip for the top-right close button
     * @param previousTooltip tooltip for the bottom-left previous-page button
     * @param nextTooltip tooltip for the bottom-right next-page button
     * @param finishTooltip tooltip for the bottom-right button on the final page
     */
    public record NavigationLabels(
            String closeTooltip, String previousTooltip, String nextTooltip, String finishTooltip) {
        /**
         * Validates that every navigation label is non-null.
         *
         * @param closeTooltip the close tooltip
         * @param previousTooltip the previous tooltip
         * @param nextTooltip the next tooltip
         * @param finishTooltip the finish tooltip
         */
        public NavigationLabels {
            Objects.requireNonNull(closeTooltip, "closeTooltip");
            Objects.requireNonNull(previousTooltip, "previousTooltip");
            Objects.requireNonNull(nextTooltip, "nextTooltip");
            Objects.requireNonNull(finishTooltip, "finishTooltip");
        }
    }

    private final NavigationLabels navigation;
    private final Runnable onDismissed;
    private final JDialog dialog;
    private final List<TurboismCardPageView> pages;
    private final CardLayout cards = new CardLayout();
    private final JPanel cardHolder = new JPanel(cards);
    private final JButton previous;
    private final JButton next;
    private final PageDots dots;
    private int index;
    private boolean dismissed;

    /**
     * Creates a multi-page frameless card window with default browser link handling.
     *
     * @param owner optional owner window; {@code null} selects the visible host frame or screen center
     * @param windowTitle localized title shown in the card header
     * @param navigation localized tooltips for navigation controls
     * @param pageFactory factory receiving the active link opener and returning one or more pages
     * @param onDismissed callback invoked at most once when the user closes or finishes the card
     */
    public TurboismCardWindow(
            final Window owner,
            final String windowTitle,
            final NavigationLabels navigation,
            final Function<Consumer<String>, List<TurboismCardPageView>> pageFactory,
            final Runnable onDismissed) {
        this(owner, windowTitle, navigation, pageFactory, TurboismCardWindow::openBrowserLink, onDismissed);
    }

    /**
     * Creates a multi-page frameless card window with a custom link-activation handler.
     *
     * @param owner optional owner window; {@code null} selects the visible host frame or screen center
     * @param windowTitle localized title shown in the card header
     * @param navigation localized tooltips for navigation controls
     * @param pageFactory factory receiving the active link opener and returning one or more pages
     * @param linkOpener callback invoked when the user activates an HTTP or HTTPS link
     * @param onDismissed callback invoked at most once when the user closes or finishes the card
     */
    public TurboismCardWindow(
            final Window owner,
            final String windowTitle,
            final NavigationLabels navigation,
            final Function<Consumer<String>, List<TurboismCardPageView>> pageFactory,
            final Consumer<String> linkOpener,
            final Runnable onDismissed) {
        Objects.requireNonNull(windowTitle, "windowTitle");
        this.navigation = Objects.requireNonNull(navigation, "navigation");
        Objects.requireNonNull(pageFactory, "pageFactory");
        final Consumer<String> checkedLinkOpener = Objects.requireNonNull(linkOpener, "linkOpener");
        this.onDismissed = Objects.requireNonNull(onDismissed, "onDismissed");

        this.dialog = createDialog(owner, windowTitle);
        this.pages = List.copyOf(Objects.requireNonNull(pageFactory.apply(checkedLinkOpener), "pages"));
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("card window requires at least one page");
        }
        this.dots = new PageDots(pages.size());
        if (dialog == null) {
            previous = new IconButton(IconButton.Kind.PREVIOUS, "");
            next = new IconButton(IconButton.Kind.NEXT, "");
        } else {
            dialog.setUndecorated(true);
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            dialog.getRootPane().setOpaque(false);
            dialog.setAutoRequestFocus(true);
            dialog.setBackground(supportsTranslucency() ? TRANSPARENT : CARD_BACKDROP);
            dialog.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(final WindowEvent event) {
                    close();
                }
            });
            previous = new IconButton(IconButton.Kind.PREVIOUS, navigation.previousTooltip());
            next = new IconButton(IconButton.Kind.NEXT, navigation.nextTooltip());
            final CardPanel content = new CardPanel(new BorderLayout(0, SECTION_GAP));
            content.setBorder(BorderFactory.createEmptyBorder(CARD_PADDING, CARD_PADDING, SECTION_GAP, CARD_PADDING));
            content.add(createHeader(windowTitle, navigation.closeTooltip()), BorderLayout.NORTH);
            cardHolder.setOpaque(false);
            for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
                cardHolder.add(pages.get(pageIndex), Integer.toString(pageIndex));
            }
            content.add(cardHolder, BorderLayout.CENTER);
            content.add(createFooter(), BorderLayout.SOUTH);
            dialog.setContentPane(content);
            installKeys(dialog);
            showPage(0);
        }
    }

    /** Opens the card on its first page and centers it inside usable desktop bounds. */
    public void show() {
        if (dialog == null) return;
        dismissed = false;
        showPage(0);
        final Window owner = dialog.getOwner();
        dialog.setLocationRelativeTo(owner != null && owner.isShowing() ? owner : null);
        fitIntoUsableArea(dialog);
        dialog.setVisible(true);
        dialog.toFront();
        dialog.requestFocus();
    }

    /** Brings an already open card to the front without resetting its current page. */
    public void focus() {
        if (dialog == null || !dialog.isVisible()) return;
        dialog.toFront();
        dialog.requestFocus();
    }

    /** Hides the card as a user dismissal and invokes {@code onDismissed} at most once per show cycle. */
    public void close() {
        if (dialog == null) return;
        dialog.setVisible(false);
        if (dismissed) return;
        dismissed = true;
        onDismissed.run();
    }

    /** Releases the native dialog during plugin teardown without recording a user dismissal. */
    public void dispose() {
        if (dialog == null) return;
        dialog.dispose();
    }

    /** Advances to the next page, or closes the card when already on the final page. */
    public void next() {
        if (dialog == null) return;
        if (index >= pages.size() - 1) {
            close();
            return;
        }
        showPage(index + 1);
    }

    /** Moves back to the previous page when not already on the first page. */
    public void previous() {
        if (dialog == null || index <= 0) return;
        showPage(index - 1);
    }

    /**
     * Switches directly to a zero-based page index, clamped to the available page range.
     *
     * @param page zero-based target page index
     */
    public void showPage(final int page) {
        if (dialog == null) return;
        index = Math.max(0, Math.min(page, pages.size() - 1));
        cards.show(cardHolder, Integer.toString(index));
        previous.setEnabled(index > 0);
        final boolean last = index == pages.size() - 1;
        final String nextTooltip = last ? navigation.finishTooltip() : navigation.nextTooltip();
        next.setToolTipText(nextTooltip);
        next.getAccessibleContext().setAccessibleName(nextTooltip);
        dots.setIndex(index);
    }

    /**
     * Returns the zero-based page index currently displayed.
     *
     * @return current zero-based page index
     */
    public int pageIndex() {
        return index;
    }

    /**
     * Returns the total number of pages in this card window.
     *
     * @return page count
     */
    public int pageCount() {
        return pages.size();
    }

    /**
     * Returns the immutable list of page views hosted by this card window.
     *
     * @return immutable page list
     */
    public List<TurboismCardPageView> pages() {
        return pages;
    }

    /**
     * Returns whether the underlying Swing dialog is currently visible on screen.
     *
     * @return {@code true} when visible on screen
     */
    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    /**
     * Returns the underlying Swing dialog when constructed in a non-headless JVM, or {@code null}.
     *
     * @return underlying dialog, or {@code null} when headless
     */
    public JDialog dialog() {
        return dialog;
    }

    private static JDialog createDialog(final Window owner, final String title) {
        final Window resolvedOwner = owner != null ? owner : firstVisibleFrame();
        final JDialog created = TurboismWindowFactory.dialog(resolvedOwner, title, false);
        if (created == null) return null;
        final Rectangle usable = usableBounds();
        final int fittedWidth = Math.min(CARD_WIDTH, usable.width);
        final int fittedHeight = Math.min(CARD_HEIGHT, usable.height);
        created.setSize(fittedWidth, fittedHeight);
        created.setLocation(
                usable.x + Math.max(0, (usable.width - fittedWidth) / 2),
                usable.y + Math.max(0, (usable.height - fittedHeight) / 2));
        return created;
    }

    private static Frame firstVisibleFrame() {
        for (final Frame frame : Frame.getFrames()) {
            if (frame.isVisible()) return frame;
        }
        return null;
    }

    private static void fitIntoUsableArea(final JDialog target) {
        final Rectangle usable = usableBounds();
        final Rectangle bounds = target.getBounds();
        final int width = Math.min(bounds.width, usable.width);
        final int height = Math.min(bounds.height, usable.height);
        final int x = Math.min(Math.max(bounds.x, usable.x), usable.x + usable.width - width);
        final int y = Math.min(Math.max(bounds.y, usable.y), usable.y + usable.height - height);
        if (!bounds.equals(new Rectangle(x, y, width, height))) {
            target.setBounds(x, y, width, height);
        }
    }

    private static Rectangle usableBounds() {
        final Rectangle usable =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (usable == null || usable.width <= 0 || usable.height <= 0) {
            return new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        }
        return usable;
    }

    private static void openBrowserLink(final String url) {
        if (!TurboismCardPageView.isAllowedHttpUrl(url)) return;
        if (!Desktop.isDesktopSupported()) return;
        final Desktop desktop = Desktop.getDesktop();
        if (!desktop.isSupported(Desktop.Action.BROWSE)) return;
        try {
            desktop.browse(URI.create(url));
        } catch (IOException | RuntimeException ignored) {
            // Best-effort external link launch; never throw into Swing event dispatch.
        }
    }

    private JComponent createHeader(final String windowTitle, final String closeTooltip) {
        final JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(0, 0, SECTION_GAP, 0));
        final JLabel title = new JLabel(windowTitle);
        title.setFont(title.getFont().deriveFont(Font.BOLD, TITLE_FONT_SIZE));
        title.setForeground(TITLE_COLOR);
        header.add(title, BorderLayout.WEST);
        final JButton close = new IconButton(IconButton.Kind.CLOSE, closeTooltip);
        close.addActionListener(event -> this.close());
        header.add(close, BorderLayout.EAST);
        installDrag(header);
        return header;
    }

    private JComponent createFooter() {
        final JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        previous.addActionListener(event -> this.previous());
        next.addActionListener(event -> this.next());
        footer.add(previous, BorderLayout.WEST);
        footer.add(dots, BorderLayout.CENTER);
        footer.add(next, BorderLayout.EAST);
        return footer;
    }

    private void installKeys(final JDialog window) {
        bind(window.getRootPane(), KeyEvent.VK_LEFT, ACTION_PREVIOUS, this::previous);
        bind(window.getRootPane(), KeyEvent.VK_RIGHT, ACTION_NEXT, this::next);
        bind(window.getRootPane(), KeyEvent.VK_ESCAPE, ACTION_CLOSE, this::close);
    }

    private static void bind(final JComponent component, final int keyCode, final String name, final Runnable action) {
        component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keyCode, 0), name);
        component.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                action.run();
            }
        });
    }

    private void installDrag(final JComponent handle) {
        final Point press = new Point();
        handle.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                press.setLocation(event.getLocationOnScreen());
            }
        });
        handle.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseDragged(final MouseEvent event) {
                if (dialog == null) return;
                final Point current = event.getLocationOnScreen();
                final Point origin = dialog.getLocation();
                dialog.setLocation(origin.x + current.x - press.x, origin.y + current.y - press.y);
                press.setLocation(current);
            }
        });
    }

    private static boolean supportsTranslucency() {
        if (GraphicsEnvironment.isHeadless()) return false;
        try {
            return GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice()
                    .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        } catch (RuntimeException unsupported) {
            return false;
        }
    }

    private static final class CardPanel extends JPanel {
        CardPanel(final LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            final Graphics2D painter = (Graphics2D) graphics.create();
            try {
                painter.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                final RoundRectangle2D card =
                        new RoundRectangle2D.Float(0f, 0f, getWidth() - 1f, getHeight() - 1f, CARD_ARC, CARD_ARC);
                painter.setColor(CARD);
                painter.fill(card);
                painter.setColor(CARD_BORDER);
                painter.setStroke(new BasicStroke(1f));
                painter.draw(card);
            } finally {
                painter.dispose();
            }
        }
    }

    private static final class IconButton extends JButton {
        private enum Kind {
            PREVIOUS,
            NEXT,
            CLOSE
        }

        private final Kind kind;

        IconButton(final Kind kind, final String tooltip) {
            this.kind = kind;
            setToolTipText(tooltip);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder());
            final int size = kind == Kind.CLOSE ? CLOSE_SIZE : ARROW_SIZE;
            setPreferredSize(new Dimension(size, size));
            setMinimumSize(new Dimension(size, size));
            getAccessibleContext().setAccessibleName(tooltip);
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            final Graphics2D painter = (Graphics2D) graphics.create();
            try {
                painter.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                painter.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                if (getModel().isRollover() || getModel().isPressed()) {
                    painter.setColor(HOVER_COLOR);
                    painter.fill(new RoundRectangle2D.Float(0f, 0f, getWidth(), getHeight(), getWidth(), getHeight()));
                }
                painter.setColor(isEnabled() ? (kind == Kind.CLOSE ? MUTED_COLOR : ARROW_COLOR) : DISABLED_COLOR);
                painter.setStroke(new BasicStroke(STROKE_WIDTH, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                final double centerX = getWidth() / CENTER_DIVISOR;
                final double centerY = getHeight() / CENTER_DIVISOR;
                final double radius = Math.min(getWidth(), getHeight()) / GLYPH_RADIUS_DIVISOR;
                if (kind == Kind.CLOSE) {
                    painter.draw(
                            new Line2D.Double(centerX - radius, centerY - radius, centerX + radius, centerY + radius));
                    painter.draw(
                            new Line2D.Double(centerX + radius, centerY - radius, centerX - radius, centerY + radius));
                } else {
                    drawChevron(painter, centerX, centerY, radius, kind == Kind.NEXT);
                }
            } finally {
                painter.dispose();
            }
        }

        private static void drawChevron(
                final Graphics2D painter,
                final double centerX,
                final double centerY,
                final double radius,
                final boolean forward) {
            final double direction = forward ? radius : -radius;
            final Path2D chevron = new Path2D.Double();
            chevron.moveTo(centerX - direction / CENTER_DIVISOR, centerY - radius);
            chevron.lineTo(centerX + direction / CENTER_DIVISOR, centerY);
            chevron.lineTo(centerX - direction / CENTER_DIVISOR, centerY + radius);
            painter.draw(chevron);
        }
    }

    private static final class PageDots extends JPanel {
        private final int count;
        private int index;

        PageDots(final int count) {
            this.count = count;
            setOpaque(false);
            setPreferredSize(new Dimension(Math.max(1, count) * (DOT_DIAMETER + DOT_GAP), ARROW_SIZE));
        }

        void setIndex(final int value) {
            index = value;
            repaint();
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            final Graphics2D painter = (Graphics2D) graphics.create();
            try {
                painter.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                final int total = count * DOT_DIAMETER + (count - 1) * DOT_GAP;
                int x = (getWidth() - total) / 2;
                final int y = (getHeight() - DOT_DIAMETER) / 2;
                for (int dot = 0; dot < count; dot++) {
                    painter.setColor(dot == index ? DOT_COLOR : DOT_IDLE_COLOR);
                    painter.fillOval(x, y, DOT_DIAMETER, DOT_DIAMETER);
                    x += DOT_DIAMETER + DOT_GAP;
                }
            } finally {
                painter.dispose();
            }
        }
    }
}
